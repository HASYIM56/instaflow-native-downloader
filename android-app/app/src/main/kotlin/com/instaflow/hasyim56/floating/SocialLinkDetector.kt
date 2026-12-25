package com.instaflow.hasyim56.floating

import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.validator.FacebookUrlValidator
import com.instaflow.hasyim56.domain.validator.InstagramUrlValidator
import com.instaflow.hasyim56.domain.validator.TikTokUrlValidator
import com.instaflow.hasyim56.domain.validator.YouTubeUrlValidator
import java.net.InetAddress
import java.net.URI

/**
 * Origin of a detected social media link.
 */
enum class LinkSource {
    SHARE_INTENT,
    CLIPBOARD,
    MANUAL
}

/**
 * Validated, normalized social media link (or explicitly verified direct HTTPS media URL).
 */
data class DetectedSocialLink(
    val platform: MediaPlatform,
    val originalUrl: String,
    val normalizedUrl: String,
    val mediaId: String,
    val mediaType: MediaType,
    val source: LinkSource,
    val detectedAtMs: Long,
    val isDirectMediaUrl: Boolean = false
)

/**
 * Result of analyzing shared text or clipboard contents.
 */
sealed interface LinkDetectionResult {
    data class Detected(val link: DetectedSocialLink) : LinkDetectionResult
    data class Duplicate(val normalizedUrl: String, val lastDetectedAtMs: Long) : LinkDetectionResult
    data class Invalid(val reason: String) : LinkDetectionResult
    data object Empty : LinkDetectionResult
}

/**
 * Secure social media URL extractor, domain validator, and duplicate-detection guard.
 *
 * Security & privacy invariants:
 * - Only accepts HTTPS URLs on official Instagram, YouTube, TikTok, or Facebook domains (reusing existing validators).
 * - Never assumes a social media webpage URL is a direct downloadable video file.
 * - Rejects embedded credentials, non-443 ports, IP literals, localhost, and path traversal.
 * - Bounded LRU deduplication prevents duplicate popups without unbounded memory growth.
 */
class SocialLinkDetector(
    private val dedupWindowMs: Long = DEFAULT_DEDUP_WINDOW_MS,
    private val maxDedupEntries: Int = DEFAULT_MAX_DEDUP_ENTRIES,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val DEFAULT_DEDUP_WINDOW_MS = 10_000L
        const val DEFAULT_MAX_DEDUP_ENTRIES = 64
        const val MAX_INPUT_LENGTH = 4096
        const val MAX_URL_LENGTH = 2048

        val SUPPORTED_PLATFORMS_LABEL: String = run {
            val labels = MediaPlatform.entries.map { it.label }
            when (labels.size) {
                0 -> "supported platforms"
                1 -> labels[0]
                2 -> "${labels[0]} or ${labels[1]}"
                else -> "${labels.dropLast(1).joinToString(", ")}, or ${labels.last()}"
            }
        }

        val SUPPORTED_PLATFORMS_SUMMARY: String = run {
            val labels = MediaPlatform.entries.map { it.label }
            when (labels.size) {
                0 -> "Supported platforms"
                1 -> labels[0]
                2 -> "${labels[0]} & ${labels[1]}"
                else -> "${labels.dropLast(1).joinToString(", ")} & ${labels.last()}"
            }
        }

        private val invisibleSeparatorChars = setOf(
            '\u00A0', // NBSP
            '\u200B', // zero-width space
            '\u200C', // zero-width non-joiner
            '\u200D', // zero-width joiner
            '\u200E', // LTR mark
            '\u200F', // RTL mark
            '\u202A', // LRE
            '\u202B', // RLE
            '\u202C', // PDF
            '\u202D', // LRO
            '\u202E', // RLO
            '\u2060', // word joiner
            '\uFEFF'  // BOM / ZWNBSP
        )
        private val invisibleSeparatorRegex = Regex("""[\u00A0\u200B-\u200F\u202A-\u202E\u2060\uFEFF]+""")
        private val urlCandidateRegex = Regex(
            """https?://[^\s<>"'()\[\]{}“”‘’»«。，！？；：（）【】「」『』]+""",
            RegexOption.IGNORE_CASE
        )
        private val trailingPunctuation = charArrayOf(
            '.', ',', ';', ':', '!', '?', ')', ']', '}', '>', '"', '\'',
            '…', '”', '’', '»', '。', '，', '！', '？', '；', '：', '）', '】', '」', '』', '،', '؛', '؟'
        )

        private val directMediaExtensions = setOf(
            "mp4", "m4v", "mov", "webm", "m4a", "mp3", "aac", "jpg", "jpeg", "png", "webp"
        )

        private val ipLiteralRegex = Regex(
            """^(localhost|127\.\d+\.\d+\.\d+|10\.\d+\.\d+\.\d+|192\.168\.\d+\.\d+|169\.254\.\d+\.\d+|172\.(1[6-9]|2\d|3[01])\.\d+\.\d+|\[::1\]|0\.0\.0\.0)$""",
            RegexOption.IGNORE_CASE
        )

        private val socialPageHosts = setOf(
            "instagram.com",
            "www.instagram.com",
            "m.instagram.com",
            "instagr.am",
            "www.instagr.am",
            "youtube.com",
            "www.youtube.com",
            "m.youtube.com",
            "music.youtube.com",
            "youtu.be",
            "www.youtu.be",
            "youtube-nocookie.com",
            "www.youtube-nocookie.com",
            "tiktok.com",
            "www.tiktok.com",
            "m.tiktok.com",
            "vm.tiktok.com",
            "vt.tiktok.com",
            "v.tiktok.com",
            "facebook.com",
            "www.facebook.com",
            "m.facebook.com",
            "mbasic.facebook.com",
            "web.facebook.com",
            "mobile.facebook.com",
            "touch.facebook.com",
            "fb.watch",
            "www.fb.watch",
            "fb.com",
            "www.fb.com"
        )

        /**
         * Returns true only when [rawUrl] is a well-formed public HTTPS URL pointing directly to a
         * downloadable media file resource (never a webpage such as /reel/... or /watch?v=...).
         */
        fun isValidDirectMediaUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_URL_LENGTH) return false
            val uri = try {
                URI(trimmed)
            } catch (_: Exception) {
                return false
            }
            if (!uri.userInfo.isNullOrEmpty()) return false
            if (uri.scheme?.lowercase() != "https") return false
            if (uri.port != -1 && uri.port != 443) return false
            val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
            if (isBlockedHost(host)) return false
            if (host in socialPageHosts) return false
            val path = uri.rawPath ?: return false
            if (path.contains("..")) return false
            val ext = path.substringAfterLast('/', "").substringAfterLast('.', "").lowercase()
            return ext in directMediaExtensions
        }

        private fun isBlockedHost(host: String): Boolean {
            if (ipLiteralRegex.matches(host)) return true
            val cleaned = host.removePrefix("[").removeSuffix("]")
            val looksLikeIp = cleaned.all {
                it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' || it in 'A'..'F'
            } && (cleaned.contains(':') || cleaned.split('.').size == 4)
            if (!looksLikeIp) return false
            return runCatching { InetAddress.getByName(cleaned) }.isSuccess
        }
    }

    private val lock = Any()
    private val recentDetections = LinkedHashMap<String, Long>(maxDedupEntries, 0.75f, true)

    /**
     * Extracts and validates the first supported URL (Instagram, YouTube, TikTok, or Facebook) from [rawText].
     */
    fun detectFromText(
        rawText: String?,
        source: LinkSource,
        recordForDedup: Boolean = true
    ): LinkDetectionResult {
        if (rawText.isNullOrBlank()) return LinkDetectionResult.Empty
        val bounded = rawText.trim().take(MAX_INPUT_LENGTH)
        val candidates = extractCandidateUrls(bounded)
        if (candidates.isEmpty()) {
            return LinkDetectionResult.Invalid("No supported HTTPS URL found in shared text.")
        }

        var lastFailureReason = "URL must belong to an official $SUPPORTED_PLATFORMS_LABEL domain."
        for (candidate in candidates) {
            val parsed = parseSupportedUrl(candidate, source, clock())
            if (parsed != null) {
                if (recordForDedup) {
                    val dupTime = checkAndRecord(parsed.normalizedUrl, parsed.detectedAtMs)
                    if (dupTime != null) {
                        return LinkDetectionResult.Duplicate(parsed.normalizedUrl, dupTime)
                    }
                }
                return LinkDetectionResult.Detected(parsed)
            } else {
                lastFailureReason = diagnoseRejection(candidate)
            }
        }
        return LinkDetectionResult.Invalid(lastFailureReason)
    }

    /**
     * Validates a single URL directly without scanning surrounding prose.
     */
    fun validateSingleUrl(
        rawUrl: String?,
        source: LinkSource = LinkSource.MANUAL,
        recordForDedup: Boolean = false
    ): LinkDetectionResult {
        if (rawUrl.isNullOrBlank()) return LinkDetectionResult.Empty
        val cleaned = rawUrl.trim { it.isWhitespace() || it in invisibleSeparatorChars }
            .trimEnd(*trailingPunctuation)
        val parsed = parseSupportedUrl(cleaned, source, clock())
            ?: return LinkDetectionResult.Invalid(diagnoseRejection(cleaned))
        if (recordForDedup) {
            val dupTime = checkAndRecord(parsed.normalizedUrl, parsed.detectedAtMs)
            if (dupTime != null) {
                return LinkDetectionResult.Duplicate(parsed.normalizedUrl, dupTime)
            }
        }
        return LinkDetectionResult.Detected(parsed)
    }

    fun clearHistory() {
        synchronized(lock) {
            recentDetections.clear()
        }
    }

    fun extractCandidateUrls(text: String): List<String> {
        val sanitized = invisibleSeparatorRegex.replace(text, " ")
        return urlCandidateRegex.findAll(sanitized)
            .map { match -> match.value.trimEnd(*trailingPunctuation) }
            .filter { it.isNotBlank() && it.length <= MAX_URL_LENGTH }
            .distinct()
            .toList()
    }

    private fun parseSupportedUrl(
        candidate: String,
        source: LinkSource,
        nowMs: Long
    ): DetectedSocialLink? {
        val uri = try {
            URI(candidate)
        } catch (_: Exception) {
            return null
        }

        if (!uri.userInfo.isNullOrEmpty()) return null
        if (uri.scheme?.lowercase() != "https") return null
        if (uri.port != -1 && uri.port != 443) return null
        val host = uri.host?.lowercase() ?: return null
        if (isBlockedHost(host)) return null

        val igResult = InstagramUrlValidator.validate(candidate)
        if (igResult.isSuccess) {
            val parsed = igResult.getOrThrow()
            return DetectedSocialLink(
                platform = MediaPlatform.INSTAGRAM,
                originalUrl = candidate,
                normalizedUrl = parsed.normalizedUrl,
                mediaId = parsed.postId,
                mediaType = parsed.mediaType,
                source = source,
                detectedAtMs = nowMs,
                isDirectMediaUrl = false
            )
        }

        val ytResult = YouTubeUrlValidator.validate(candidate)
        if (ytResult.isSuccess) {
            val parsed = ytResult.getOrThrow()
            return DetectedSocialLink(
                platform = MediaPlatform.YOUTUBE,
                originalUrl = candidate,
                normalizedUrl = parsed.normalizedUrl,
                mediaId = parsed.videoId,
                mediaType = parsed.mediaType,
                source = source,
                detectedAtMs = nowMs,
                isDirectMediaUrl = false
            )
        }

        val ttResult = TikTokUrlValidator.validate(candidate)
        if (ttResult.isSuccess) {
            val parsed = ttResult.getOrThrow()
            return DetectedSocialLink(
                platform = MediaPlatform.TIKTOK,
                originalUrl = candidate,
                normalizedUrl = parsed.normalizedUrl,
                mediaId = parsed.videoId,
                mediaType = parsed.mediaType,
                source = source,
                detectedAtMs = nowMs,
                isDirectMediaUrl = false
            )
        }

        val fbResult = FacebookUrlValidator.validate(candidate)
        if (fbResult.isSuccess) {
            val parsed = fbResult.getOrThrow()
            return DetectedSocialLink(
                platform = MediaPlatform.FACEBOOK,
                originalUrl = candidate,
                normalizedUrl = parsed.normalizedUrl,
                mediaId = parsed.videoId,
                mediaType = parsed.mediaType,
                source = source,
                detectedAtMs = nowMs,
                isDirectMediaUrl = false
            )
        }

        return null
    }

    private fun diagnoseRejection(candidate: String): String {
        val uri = try {
            URI(candidate)
        } catch (_: Exception) {
            return "Invalid URL syntax."
        }
        if (!uri.userInfo.isNullOrEmpty()) return "Embedded credentials are not permitted."
        if (uri.scheme?.lowercase() != "https") return "Only HTTPS $SUPPORTED_PLATFORMS_LABEL URLs are supported."
        val host = uri.host?.lowercase().orEmpty()
        if (host.isEmpty()) return "URL host is missing."
        if (isBlockedHost(host)) return "Direct IP literal or localhost URLs are blocked."
        if (uri.port != -1 && uri.port != 443) return "Non-standard ports are not allowed."
        return "URL must reference a supported $SUPPORTED_PLATFORMS_LABEL post, reel, short, or video."
    }

    private fun checkAndRecord(normalizedUrl: String, nowMs: Long): Long? {
        synchronized(lock) {
            val previous = recentDetections[normalizedUrl]
            if (previous != null && nowMs - previous in 0L until dedupWindowMs) {
                return previous
            }
            recentDetections[normalizedUrl] = nowMs
            while (recentDetections.size > maxDedupEntries) {
                val eldest = recentDetections.entries.iterator()
                if (eldest.hasNext()) {
                    eldest.next()
                    eldest.remove()
                }
            }
            return null
        }
    }
}
