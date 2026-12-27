package com.instaflow.hasyim56.core.update

import com.instaflow.hasyim56.core.logging.InstaFlowLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Asynchronous GitHub API release checker with:
 * - SemVer 2.0.0 tag normalization & prerelease filtering
 * - Persistent TTL caching + HTTP ETag (`If-None-Match` / 304)
 * - Rate-limit backoff (`Retry-After`, `X-RateLimit-Remaining`, `X-RateLimit-Reset`)
 * - Graceful fallbacks: `/releases/latest` -> `/releases` -> `/tags` -> cached snapshot
 * - Tight network timeouts so background checks never stall app behavior
 */
class GitHubUpdateChecker(
    private val metadata: AppRepositoryMetadata,
    baseHttpClient: OkHttpClient,
    private val cacheStore: UpdateCacheStore,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val checkIntervalMs: Long = DEFAULT_CHECK_INTERVAL_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val httpClient: OkHttpClient = baseHttpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val requestMutex = Mutex()

    suspend fun checkForUpdate(force: Boolean = false): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            if (!metadata.isConfigured) {
                return@withContext UpdateCheckResult.Unavailable(
                    reason = "Metadata repositori GitHub belum tersedia pada build ini."
                )
            }
            val currentSemVer = SemanticVersion.parse(metadata.currentVersionName)
                ?: return@withContext UpdateCheckResult.Unavailable(
                    reason = "Versi aplikasi lokal tidak valid: ${metadata.currentVersionName}"
                )

            requestMutex.withLock {
                val now = clockMs()
                val cached = cacheStore.loadSnapshot(metadata.fullName)

                // Respect active GitHub API rate-limit window
                if (cached != null && cached.rateLimitResetEpochMs > now) {
                    val cachedResult = evaluateRelease(cached.release, currentSemVer, fromCache = true)
                    return@withLock cachedResult ?: UpdateCheckResult.Unavailable(
                        reason = "Batas permintaan GitHub API tercapai. Coba lagi nanti.",
                        rateLimited = true,
                        retryAfterEpochMs = cached.rateLimitResetEpochMs,
                        fallbackRelease = cached.release
                    )
                }

                // Serve fresh cache without hitting network unless forced
                if (!force && cached != null && (now - cached.checkedAtEpochMs) < checkIntervalMs) {
                    val cachedResult = evaluateRelease(cached.release, currentSemVer, fromCache = true)
                    if (cachedResult != null) {
                        return@withLock cachedResult
                    }
                    return@withLock UpdateCheckResult.UpToDate(
                        currentVersion = metadata.currentVersionName,
                        latestVersion = null,
                        fromCache = true
                    )
                }

                val fetchResult = fetchLatestCandidate(existingEtag = cached?.etag)
                return@withLock when (fetchResult) {
                    is FetchOutcome.NotModified -> {
                        val updatedSnapshot = (cached ?: CachedUpdateSnapshot(
                            repositoryFullName = metadata.fullName,
                            checkedAtEpochMs = now
                        )).copy(checkedAtEpochMs = now, rateLimitResetEpochMs = 0L)
                        cacheStore.saveSnapshot(updatedSnapshot)
                        evaluateRelease(updatedSnapshot.release, currentSemVer, fromCache = true)
                            ?: UpdateCheckResult.UpToDate(
                                currentVersion = metadata.currentVersionName,
                                latestVersion = null,
                                fromCache = true
                            )
                    }

                    is FetchOutcome.Success -> {
                        cacheStore.saveSnapshot(
                            CachedUpdateSnapshot(
                                repositoryFullName = metadata.fullName,
                                checkedAtEpochMs = now,
                                etag = fetchResult.etag ?: cached?.etag,
                                rateLimitResetEpochMs = 0L,
                                release = fetchResult.release
                            )
                        )
                        evaluateRelease(fetchResult.release, currentSemVer, fromCache = false)
                            ?: UpdateCheckResult.UpToDate(
                                currentVersion = metadata.currentVersionName,
                                latestVersion = null,
                                fromCache = false
                            )
                    }

                    is FetchOutcome.RateLimited -> {
                        val retryAt = if (fetchResult.retryAfterEpochMs > now) {
                            fetchResult.retryAfterEpochMs
                        } else {
                            now + DEFAULT_RATE_LIMIT_BACKOFF_MS
                        }
                        cacheStore.saveSnapshot(
                            (cached ?: CachedUpdateSnapshot(
                                repositoryFullName = metadata.fullName,
                                checkedAtEpochMs = now
                            )).copy(rateLimitResetEpochMs = retryAt)
                        )
                        val fallbackEval = evaluateRelease(cached?.release, currentSemVer, fromCache = true)
                        if (fallbackEval is UpdateCheckResult.UpdateAvailable) {
                            fallbackEval
                        } else {
                            UpdateCheckResult.Unavailable(
                                reason = "Batas permintaan GitHub API tercapai. Silakan coba beberapa saat lagi.",
                                rateLimited = true,
                                retryAfterEpochMs = retryAt,
                                fallbackRelease = cached?.release
                            )
                        }
                    }

                    is FetchOutcome.Failure -> {
                        InstaFlowLog.w(TAG, "Update check failed: ${fetchResult.reason}")
                        val fallbackEval = evaluateRelease(cached?.release, currentSemVer, fromCache = true)
                        fallbackEval ?: UpdateCheckResult.Unavailable(
                            reason = fetchResult.reason
                        )
                    }
                }
            }
        }

    fun getDismissedTag(): String? =
        if (metadata.isConfigured) cacheStore.getDismissedTag(metadata.fullName) else null

    fun dismissTag(tag: String) {
        if (metadata.isConfigured && tag.isNotBlank()) {
            cacheStore.setDismissedTag(metadata.fullName, tag.trim())
        }
    }

    fun getCachedSnapshot(): CachedUpdateSnapshot? =
        if (metadata.isConfigured) cacheStore.loadSnapshot(metadata.fullName) else null

    private fun evaluateRelease(
        release: UpdateReleaseInfo?,
        currentSemVer: SemanticVersion,
        fromCache: Boolean
    ): UpdateCheckResult? {
        if (release == null) return null
        val remoteSemVer = SemanticVersion.parse(release.tagName) ?: return null
        if (remoteSemVer.isPreRelease && !metadata.allowPrerelease) {
            return UpdateCheckResult.UpToDate(
                currentVersion = metadata.currentVersionName,
                latestVersion = null,
                release = null,
                fromCache = fromCache
            )
        }
        return if (remoteSemVer > currentSemVer) {
            UpdateCheckResult.UpdateAvailable(
                release = release,
                currentVersion = metadata.currentVersionName,
                fromCache = fromCache
            )
        } else {
            UpdateCheckResult.UpToDate(
                currentVersion = metadata.currentVersionName,
                latestVersion = release.displayTag,
                release = release,
                fromCache = fromCache
            )
        }
    }

    private fun fetchLatestCandidate(existingEtag: String?): FetchOutcome {
        val base = metadata.apiBaseUrl.trimEnd('/')
        val latestUrl = "$base/repos/${metadata.owner}/${metadata.repoName}/releases/latest"

        val latestReq = buildGitHubRequest(latestUrl, existingEtag)
        try {
            httpClient.newCall(latestReq).execute().use { resp ->
                if (resp.code == 304) return FetchOutcome.NotModified
                if (isRateLimited(resp.code, resp.header("X-RateLimit-Remaining"))) {
                    return FetchOutcome.RateLimited(parseRetryAfterEpochMs(resp))
                }
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val dto = runCatching { json.decodeFromString<GitHubReleaseDto>(body) }.getOrNull()
                    val etag = resp.header("ETag")
                    if (dto != null && !dto.draft) {
                        val candidate = mapReleaseDto(dto)
                        if (candidate != null) {
                            return FetchOutcome.Success(candidate, etag)
                        }
                        // If /releases/latest points to a prerelease (e.g. CI build tag) while
                        // stable channel is configured, fall through to scan /releases.
                    }
                } else if (resp.code != 404) {
                    return FetchOutcome.Failure("Gagal memeriksa rilis GitHub (HTTP ${resp.code}).")
                }
            }
        } catch (e: IOException) {
            return FetchOutcome.Failure("Tidak dapat terhubung ke GitHub API. Periksa koneksi internet Anda.")
        } catch (e: Exception) {
            return FetchOutcome.Failure("Gagal membaca metadata rilis GitHub.")
        }

        // Fallback 1: Scan releases list (handles 404 on /releases/latest or prerelease marked latest)
        val releasesOutcome = fetchBestFromReleasesList("$base/repos/${metadata.owner}/${metadata.repoName}/releases?per_page=20")
        when (releasesOutcome) {
            is FetchOutcome.Success -> return releasesOutcome
            is FetchOutcome.RateLimited -> return releasesOutcome
            else -> Unit
        }

        // Fallback 2: Scan tags list when releases are unavailable
        return fetchBestFromTagsList("$base/repos/${metadata.owner}/${metadata.repoName}/tags?per_page=30")
    }

    private fun fetchBestFromReleasesList(url: String): FetchOutcome {
        return try {
            httpClient.newCall(buildGitHubRequest(url, null)).execute().use { resp ->
                if (isRateLimited(resp.code, resp.header("X-RateLimit-Remaining"))) {
                    return FetchOutcome.RateLimited(parseRetryAfterEpochMs(resp))
                }
                if (!resp.isSuccessful) {
                    return FetchOutcome.Failure("Rilis tidak tersedia (HTTP ${resp.code}).")
                }
                val body = resp.body?.string().orEmpty()
                val list = runCatching { json.decodeFromString<List<GitHubReleaseDto>>(body) }
                    .getOrNull() ?: return FetchOutcome.Failure("Format daftar rilis GitHub tidak valid.")

                val best = list
                    .filter { !it.draft }
                    .mapNotNull { dto ->
                        val info = mapReleaseDto(dto) ?: return@mapNotNull null
                        val semVer = SemanticVersion.parse(info.tagName) ?: return@mapNotNull null
                        semVer to info
                    }
                    .maxByOrNull { it.first }
                    ?.second

                if (best != null) {
                    FetchOutcome.Success(best, resp.header("ETag"))
                } else {
                    FetchOutcome.Failure("Belum ada rilis versi valid di repositori GitHub.")
                }
            }
        } catch (_: IOException) {
            FetchOutcome.Failure("Koneksi ke daftar rilis GitHub gagal.")
        } catch (_: Exception) {
            FetchOutcome.Failure("Metadata daftar rilis tidak valid.")
        }
    }

    private fun fetchBestFromTagsList(url: String): FetchOutcome {
        return try {
            httpClient.newCall(buildGitHubRequest(url, null)).execute().use { resp ->
                if (isRateLimited(resp.code, resp.header("X-RateLimit-Remaining"))) {
                    return FetchOutcome.RateLimited(parseRetryAfterEpochMs(resp))
                }
                if (!resp.isSuccessful) {
                    return FetchOutcome.Failure("Tag versi tidak tersedia (HTTP ${resp.code}).")
                }
                val body = resp.body?.string().orEmpty()
                val tags = runCatching { json.decodeFromString<List<GitHubTagDto>>(body) }
                    .getOrNull() ?: return FetchOutcome.Failure("Format daftar tag GitHub tidak valid.")

                val bestPair = tags
                    .mapNotNull { tag ->
                        val semVer = SemanticVersion.parse(tag.name) ?: return@mapNotNull null
                        if (semVer.isPreRelease && !metadata.allowPrerelease) return@mapNotNull null
                        Triple(semVer, tag.name.trim(), semVer)
                    }
                    .maxByOrNull { it.first }

                if (bestPair == null) {
                    FetchOutcome.Success(null, resp.header("ETag"))
                } else {
                    val (_, rawTag, semVer) = bestPair
                    val displayTag = semVer.toDisplayTag()
                    FetchOutcome.Success(
                        release = UpdateReleaseInfo(
                            tagName = rawTag,
                            normalizedVersion = semVer.toCanonicalString(),
                            displayTag = displayTag,
                            title = "Rilis $displayTag",
                            description = "Tag versi terbaru terdeteksi dari repositori GitHub.",
                            publishedAt = null,
                            htmlUrl = metadata.releaseTagPageUrl(rawTag),
                            isPrerelease = semVer.isPreRelease,
                            assets = emptyList(),
                            source = "tag"
                        ),
                        etag = resp.header("ETag")
                    )
                }
            }
        } catch (_: IOException) {
            FetchOutcome.Failure("Koneksi ke daftar tag GitHub gagal.")
        } catch (_: Exception) {
            FetchOutcome.Failure("Metadata daftar tag tidak valid.")
        }
    }

    private fun mapReleaseDto(dto: GitHubReleaseDto): UpdateReleaseInfo? {
        val semVer = SemanticVersion.parse(dto.tagName) ?: return null
        val isPre = dto.prerelease || semVer.isPreRelease
        if (isPre && !metadata.allowPrerelease) return null

        val relevantAssets = dto.assets
            .filter { asset ->
                asset.name.isNotBlank() &&
                    asset.browserDownloadUrl.startsWith("https://", ignoreCase = true) &&
                    metadata.platformAssetSuffixes.any { suffix ->
                        asset.name.endsWith(suffix, ignoreCase = true)
                    }
            }
            .map { asset ->
                UpdateAssetInfo(
                    name = asset.name,
                    downloadUrl = asset.browserDownloadUrl,
                    sizeBytes = asset.size.coerceAtLeast(0L),
                    contentType = asset.contentType
                )
            }

        val displayTag = semVer.toDisplayTag()
        val safeUrl = dto.htmlUrl.trim()
            .takeIf { it.startsWith("https://github.com/", ignoreCase = true) }
            ?: metadata.releaseTagPageUrl(dto.tagName)

        val resolvedTitle = dto.name?.trim().takeUnless { it.isNullOrBlank() } ?: "Rilis $displayTag"
        val resolvedSummary = summarizeReleaseBody(dto.body, relevantAssets)

        return UpdateReleaseInfo(
            tagName = dto.tagName.trim(),
            normalizedVersion = semVer.toCanonicalString(),
            displayTag = displayTag,
            title = resolvedTitle,
            description = resolvedSummary,
            publishedAt = dto.publishedAt?.trim()?.takeIf { it.isNotEmpty() },
            htmlUrl = safeUrl,
            isPrerelease = isPre,
            assets = relevantAssets,
            source = "release"
        )
    }

    private fun buildGitHubRequest(url: String, etag: String?): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "${metadata.repoName.ifBlank { "App" }}-UpdateChecker/${metadata.currentVersionName}")
        if (!etag.isNullOrBlank()) {
            builder.header("If-None-Match", etag.trim())
        }
        return builder.build()
    }

    private fun isRateLimited(code: Int, remainingHeader: String?): Boolean {
        if (code == 429) return true
        return code == 403 && remainingHeader?.trim() == "0"
    }

    private fun parseRetryAfterEpochMs(resp: okhttp3.Response): Long {
        val now = clockMs()
        val retryAfterSec = resp.header("Retry-After")?.trim()?.toLongOrNull()
        if (retryAfterSec != null && retryAfterSec > 0) {
            return now + (retryAfterSec * 1000L).coerceAtMost(MAX_RATE_LIMIT_BACKOFF_MS)
        }
        val resetEpochSec = resp.header("X-RateLimit-Reset")?.trim()?.toLongOrNull()
        if (resetEpochSec != null && resetEpochSec > 0) {
            val resetMs = resetEpochSec * 1000L
            if (resetMs > now) {
                return resetMs.coerceAtMost(now + MAX_RATE_LIMIT_BACKOFF_MS)
            }
        }
        return now + DEFAULT_RATE_LIMIT_BACKOFF_MS
    }

    private sealed interface FetchOutcome {
        data object NotModified : FetchOutcome
        data class Success(val release: UpdateReleaseInfo?, val etag: String?) : FetchOutcome
        data class RateLimited(val retryAfterEpochMs: Long) : FetchOutcome
        data class Failure(val reason: String) : FetchOutcome
    }

    companion object {
        private const val TAG = "GitHubUpdateChecker"
        const val DEFAULT_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours
        private const val DEFAULT_RATE_LIMIT_BACKOFF_MS = 15L * 60L * 1000L // 15 minutes
        private const val MAX_RATE_LIMIT_BACKOFF_MS = 60L * 60L * 1000L // 1 hour

        /**
         * Cleans markdown badges, headings, HTML comments, and verbose metadata
         * from GitHub release notes into a concise single-paragraph summary.
         */
        fun summarizeReleaseBody(
            rawBody: String?,
            assets: List<UpdateAssetInfo> = emptyList(),
            maxLength: Int = 180
        ): String {
            if (!rawBody.isNullOrBlank()) {
                val cleanedLines = rawBody
                    .replace(Regex("<!--[\\s\\S]*?-->"), "")
                    .lineSequence()
                    .map { it.trim() }
                    .filter { line ->
                        line.isNotEmpty() &&
                            !line.startsWith("[![") &&
                            !line.startsWith("![") &&
                            !line.startsWith("#") &&
                            !line.startsWith("---")
                    }
                    .map { line ->
                        line
                            .replace(Regex("^[-*]\\s+"), "")
                            .replace(Regex("\\[([^]]+)]\\([^)]+\\)"), "$1")
                            .replace(Regex("[*_`]+"), "")
                            .replace(Regex("\\s+"), " ")
                            .trim()
                    }
                    .filter { it.isNotEmpty() && !it.startsWith("SHA-256", ignoreCase = true) }
                    .toList()

                val joined = cleanedLines.take(2).joinToString(" · ")
                if (joined.isNotBlank()) {
                    return if (joined.length > maxLength) {
                        joined.take(maxLength - 1).trimEnd() + "…"
                    } else {
                        joined
                    }
                }
            }
            val primaryAsset = assets.firstOrNull()
            return if (primaryAsset != null) {
                "Tersedia aset pembaruan ${primaryAsset.name}."
            } else {
                "Lihat halaman rilis GitHub untuk detail perubahan terbaru."
            }
        }
    }
}
