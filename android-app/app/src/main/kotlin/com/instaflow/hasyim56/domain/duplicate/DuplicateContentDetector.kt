package com.instaflow.hasyim56.domain.duplicate

import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.validator.FacebookUrlValidator
import com.instaflow.hasyim56.domain.validator.InstagramUrlValidator
import com.instaflow.hasyim56.domain.validator.TikTokUrlValidator
import com.instaflow.hasyim56.domain.validator.YouTubeUrlValidator
import java.io.File
import java.io.FileInputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

enum class DuplicateMatchReason(val label: String) {
    NORMALIZED_URL("URL konten yang sama"),
    PLATFORM_CONTENT_ID("ID konten & sumber yang sama"),
    CHECKSUM_AND_SIZE("Checksum & ukuran file identik")
}

data class LocalFileInspection(
    val exists: Boolean,
    val sizeBytes: Long? = null,
    val sha256: String? = null,
    val unreadable: Boolean = false
)

interface LocalFileInspector {
    fun inspect(localUri: String, computeChecksum: Boolean = false): LocalFileInspection
}

object FileSchemeLocalFileInspector : LocalFileInspector {
    private const val MAX_HASH_BYTES = 100L * 1024L * 1024L
    private const val BUFFER_SIZE = 32 * 1024

    override fun inspect(localUri: String, computeChecksum: Boolean): LocalFileInspection {
        val trimmed = localUri.trim()
        if (trimmed.isEmpty()) return LocalFileInspection(exists = false)
        return try {
            val file = when {
                trimmed.startsWith("file:", ignoreCase = true) -> File(URI(trimmed))
                trimmed.startsWith("/") -> File(trimmed)
                else -> return LocalFileInspection(exists = false, unreadable = true)
            }
            if (!file.isFile) {
                return LocalFileInspection(exists = false)
            }
            val size = file.length()
            val sha = if (computeChecksum && size in 1L..MAX_HASH_BYTES) {
                sha256OfFile(file)
            } else {
                null
            }
            LocalFileInspection(exists = true, sizeBytes = size, sha256 = sha)
        } catch (_: Throwable) {
            LocalFileInspection(exists = false, unreadable = true)
        }
    }

    internal fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

data class DuplicateMatch(
    val record: DownloadRecord,
    val reasons: Set<DuplicateMatchReason>,
    val previousFileExists: Boolean,
    val previousFileSizeBytes: Long?,
    val previousFileChecksum: String?,
    val checksumVerified: Boolean,
    val previousFileUnreadable: Boolean = false
)

sealed interface DuplicateCheckResult {
    data object None : DuplicateCheckResult
    data class DuplicateFound(val match: DuplicateMatch) : DuplicateCheckResult
    data class CheckFailed(val message: String, val cause: Throwable? = null) : DuplicateCheckResult
}

/**
 * Modular, non-blocking, fail-safe duplicate content detector.
 *
 * Uses layered signals:
 *  1. Safely normalized URL
 *  2. Platform/source + unique content ID (postId)
 *  3. Optional file size + SHA-256 checksum (when available)
 *
 * Never relies on filename alone and never modifies, deletes, moves, or overwrites existing files.
 */
class DuplicateContentDetector(
    private val fileInspector: LocalFileInspector = FileSchemeLocalFileInspector
) {
    companion object {
        private const val TAG = "DuplicateDetector"
        private val IGNORED_QUERY_PARAMS = setOf(
            "igsh", "igshid", "fbclid", "si", "feature", "ref", "ref_src",
            "ref_url", "source", "src", "sender_device", "sender_web_id",
            "is_from_webapp", "is_copy_url", "web_id", "s", "t", "app"
        )
    }

    fun check(
        metadata: MediaMetadata,
        formatId: String,
        history: List<DownloadRecord>,
        candidateLocalUri: String? = null,
        candidateFileSizeBytes: Long? = null,
        candidateSha256: String? = null,
        recordChecksumsById: Map<String, String?> = emptyMap()
    ): DuplicateCheckResult {
        return try {
            val completed = history.filter { it.status == DownloadStatus.COMPLETED }
            if (completed.isEmpty()) return DuplicateCheckResult.None

            val candidateUrl = safeNormalizeUrl(metadata.normalizedUrl)
            val candidatePostId = metadata.postId.trim()
            val candidatePlatform = resolvePlatform(metadata.platform, candidateUrl)

            val candidateInspection = if (candidateSha256.isNullOrBlank() && !candidateLocalUri.isNullOrBlank()) {
                runCatching { fileInspector.inspect(candidateLocalUri, computeChecksum = true) }.getOrNull()
            } else {
                null
            }
            val effectiveCandidateSha = candidateSha256?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
                ?: candidateInspection?.sha256?.lowercase(Locale.US)
            val effectiveCandidateSize = candidateFileSizeBytes?.takeIf { it > 0L }
                ?: candidateInspection?.sizeBytes?.takeIf { it > 0L }

            val matches = mutableListOf<ScoredCandidate>()

            for (record in completed) {
                val reasons = linkedSetOf<DuplicateMatchReason>()
                val recordUrl = safeNormalizeUrl(record.normalizedUrl)
                val recordPostId = record.postId.trim()
                val recordPlatform = resolvePlatform(record.platform, recordUrl)

                val urlMatched = candidateUrl.isNotEmpty() &&
                    recordUrl.isNotEmpty() &&
                    candidateUrl.equals(recordUrl, ignoreCase = true)
                if (urlMatched) {
                    reasons.add(DuplicateMatchReason.NORMALIZED_URL)
                }

                val platformIdMatched = candidatePostId.isNotEmpty() &&
                    recordPostId.isNotEmpty() &&
                    candidatePlatform == recordPlatform &&
                    candidatePostId.equals(recordPostId, ignoreCase = true)
                if (platformIdMatched) {
                    reasons.add(DuplicateMatchReason.PLATFORM_CONTENT_ID)
                }

                val storedChecksum = (recordChecksumsById[record.id] ?: record.contentChecksum)
                    ?.trim()
                    ?.lowercase(Locale.US)
                    ?.takeIf { it.isNotEmpty() }

                val shouldComputeRecordChecksum = effectiveCandidateSha != null && storedChecksum == null
                val inspection = record.localUri
                    ?.takeIf { it.isNotBlank() }
                    ?.let { uri ->
                        runCatching { fileInspector.inspect(uri, computeChecksum = shouldComputeRecordChecksum) }
                            .getOrNull()
                    }
                    ?: LocalFileInspection(exists = false)

                val effectiveRecordChecksum = storedChecksum ?: inspection.sha256?.lowercase(Locale.US)
                val effectiveRecordSize = inspection.sizeBytes?.takeIf { it > 0L }
                    ?: record.totalBytes.takeIf { it > 0L }
                    ?: record.bytesDownloaded.takeIf { it > 0L }

                val checksumCompared = effectiveCandidateSha != null && effectiveRecordChecksum != null
                val checksumMatched = checksumCompared && effectiveCandidateSha == effectiveRecordChecksum

                if (checksumCompared && !checksumMatched) {
                    // Explicit different content checksum — do NOT falsely flag as duplicate
                    // even if filename, URL, or postId happened to collide.
                    continue
                }

                if (checksumMatched) {
                    val sizesCompatible = effectiveCandidateSize == null ||
                        effectiveRecordSize == null ||
                        effectiveCandidateSize == effectiveRecordSize
                    if (sizesCompatible) {
                        reasons.add(DuplicateMatchReason.CHECKSUM_AND_SIZE)
                    }
                }

                // Never match on filename alone — require at least one strong content signal.
                if (reasons.isNotEmpty()) {
                    val sameFormat = record.formatId.equals(formatId, ignoreCase = true)
                    matches.add(
                        ScoredCandidate(
                            record = record,
                            reasons = reasons,
                            sameFormat = sameFormat,
                            previousFileExists = inspection.exists,
                            previousFileSizeBytes = effectiveRecordSize,
                            previousFileChecksum = effectiveRecordChecksum,
                            checksumVerified = checksumMatched,
                            previousFileUnreadable = inspection.unreadable
                        )
                    )
                }
            }

            val best = matches.maxWithOrNull(
                compareBy<ScoredCandidate>(
                    { it.checksumVerified },
                    { it.reasons.size },
                    { it.sameFormat },
                    { it.previousFileExists },
                    { it.record.updatedAtEpochMs }
                )
            ) ?: return DuplicateCheckResult.None

            DuplicateCheckResult.DuplicateFound(
                DuplicateMatch(
                    record = best.record,
                    reasons = best.reasons,
                    previousFileExists = best.previousFileExists,
                    previousFileSizeBytes = best.previousFileSizeBytes,
                    previousFileChecksum = best.previousFileChecksum,
                    checksumVerified = best.checksumVerified,
                    previousFileUnreadable = best.previousFileUnreadable
                )
            )
        } catch (t: Throwable) {
            InstaFlowLog.w(TAG, "Duplicate content check failed safely; allowing download to proceed", t)
            DuplicateCheckResult.CheckFailed(
                message = t.message ?: "Gagal memeriksa duplikat",
                cause = t
            )
        }
    }

    fun safeNormalizeUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""

        when {
            TikTokUrlValidator.isTikTokUrl(trimmed) -> {
                TikTokUrlValidator.validate(trimmed).getOrNull()?.normalizedUrl?.let { return it }
            }
            FacebookUrlValidator.isFacebookUrl(trimmed) -> {
                FacebookUrlValidator.validate(trimmed).getOrNull()?.normalizedUrl?.let { return it }
            }
            YouTubeUrlValidator.isYouTubeUrl(trimmed) -> {
                YouTubeUrlValidator.validate(trimmed).getOrNull()?.normalizedUrl?.let { return it }
            }
            trimmed.contains("instagram.com", ignoreCase = true) ||
                trimmed.contains("instagr.am", ignoreCase = true) -> {
                InstagramUrlValidator.validate(trimmed).getOrNull()?.normalizedUrl?.let { return it }
            }
        }

        return runCatching {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return trimmed
            val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.") ?: return trimmed
            val rawPath = (uri.rawPath ?: "").trimEnd('/').ifEmpty { "" }
            val filteredQuery = uri.rawQuery
                ?.split('&')
                ?.mapNotNull { part ->
                    if (part.isBlank()) return@mapNotNull null
                    val key = part.substringBefore('=').lowercase(Locale.US)
                    if (key.startsWith("utm_") || key in IGNORED_QUERY_PARAMS) null else part
                }
                ?.sorted()
                ?.takeIf { it.isNotEmpty() }
                ?.joinToString("&")
            buildString {
                append(scheme).append("://").append(host).append(rawPath)
                if (filteredQuery != null) append('?').append(filteredQuery)
            }
        }.getOrDefault(trimmed.substringBefore('#').trimEnd('/'))
    }

    private fun resolvePlatform(declared: MediaPlatform, normalizedUrl: String): MediaPlatform {
        return when {
            TikTokUrlValidator.isTikTokUrl(normalizedUrl) -> MediaPlatform.TIKTOK
            FacebookUrlValidator.isFacebookUrl(normalizedUrl) -> MediaPlatform.FACEBOOK
            YouTubeUrlValidator.isYouTubeUrl(normalizedUrl) -> MediaPlatform.YOUTUBE
            normalizedUrl.contains("instagram.com", ignoreCase = true) ||
                normalizedUrl.contains("instagr.am", ignoreCase = true) -> MediaPlatform.INSTAGRAM
            else -> declared
        }
    }

    private data class ScoredCandidate(
        val record: DownloadRecord,
        val reasons: Set<DuplicateMatchReason>,
        val sameFormat: Boolean,
        val previousFileExists: Boolean,
        val previousFileSizeBytes: Long?,
        val previousFileChecksum: String?,
        val checksumVerified: Boolean,
        val previousFileUnreadable: Boolean
    )
}
