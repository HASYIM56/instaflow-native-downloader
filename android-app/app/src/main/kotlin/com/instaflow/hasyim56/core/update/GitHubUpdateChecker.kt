package com.instaflow.hasyim56.core.update

import com.instaflow.hasyim56.core.logging.InstaFlowLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * Asynchronous GitHub API release checker with:
 * - SemVer 2.0.0 tag normalization & prerelease filtering
 * - Persistent TTL caching + endpoint-scoped HTTP ETag (`If-None-Match` / 304)
 * - Rate-limit backoff (`Retry-After`, `X-RateLimit-Remaining`, `X-RateLimit-Reset`)
 * - Bounded transient retry (max 1 retry on IOException or HTTP 502/503/504)
 * - Strict status distinction: never reports UpToDate without verified remote metadata
 * - Graceful fallbacks: `/releases/latest` -> `/releases` (up to 3 pages) -> `/tags`
 */
class GitHubUpdateChecker(
    private val metadata: AppRepositoryMetadata,
    baseHttpClient: OkHttpClient,
    private val cacheStore: UpdateCacheStore,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val checkIntervalMs: Long = DEFAULT_CHECK_INTERVAL_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS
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
                    reason = "Metadata repositori GitHub belum tersedia pada build ini.",
                    errorKind = UpdateErrorKind.REPO_UNCONFIGURED
                )
            }
            val currentSemVer = SemanticVersion.parse(metadata.currentVersionName)
                ?: return@withContext UpdateCheckResult.Unavailable(
                    reason = "Versi aplikasi lokal tidak valid: ${metadata.currentVersionName}",
                    errorKind = UpdateErrorKind.INVALID_RESPONSE
                )

            requestMutex.withLock {
                val now = clockMs()
                val cached = cacheStore.loadSnapshot(metadata.fullName)
                val cachePolicyMatches = cached != null &&
                    (cached.allowPrerelease == null || cached.allowPrerelease == metadata.allowPrerelease) &&
                    (cached.checkedVersionName == null || cached.checkedVersionName == metadata.currentVersionName) &&
                    (cached.checkedVersionCode == null || cached.checkedVersionCode == metadata.currentVersionCode)

                // Respect active GitHub API rate-limit window; never report UpToDate while blocked.
                if (cached != null && cached.rateLimitResetEpochMs > now) {
                    val cachedResult = if (cachePolicyMatches) {
                        evaluateRelease(cached.release, currentSemVer, fromCache = true)
                    } else {
                        null
                    }
                    return@withLock if (cachedResult is UpdateCheckResult.UpdateAvailable) {
                        cachedResult
                    } else {
                        UpdateCheckResult.Unavailable(
                            reason = "Batas permintaan GitHub API tercapai. Coba lagi nanti.",
                            rateLimited = true,
                            retryAfterEpochMs = cached.rateLimitResetEpochMs,
                            fallbackRelease = if (cachePolicyMatches) cached.release else null,
                            errorKind = UpdateErrorKind.RATE_LIMITED
                        )
                    }
                }

                // Serve fresh verified cache without hitting network unless forced.
                // Never serve UpToDate from an empty/null or incompatible cached snapshot.
                if (!force &&
                    cachePolicyMatches &&
                    cached.release != null &&
                    cached.checkedAtEpochMs <= now &&
                    (now - cached.checkedAtEpochMs) < checkIntervalMs
                ) {
                    val cachedResult = evaluateRelease(cached.release, currentSemVer, fromCache = true)
                    if (cachedResult != null) {
                        return@withLock cachedResult
                    }
                }

                val usableEtag = if (
                    !force &&
                    cachePolicyMatches &&
                    cached?.release != null &&
                    !cached.etag.isNullOrBlank() &&
                    cached.etagSource == ETAG_SOURCE_LATEST
                ) {
                    cached.etag
                } else {
                    null
                }

                var fetchResult = fetchLatestCandidate(existingEtag = usableEtag)
                if (fetchResult is FetchOutcome.NotModified) {
                    val cachedEval = if (cachePolicyMatches) {
                        evaluateRelease(cached?.release, currentSemVer, fromCache = true)
                    } else {
                        null
                    }
                    if (cachedEval != null && cached != null) {
                        cacheStore.saveSnapshot(
                            cached.copy(
                                checkedAtEpochMs = now,
                                rateLimitResetEpochMs = 0L,
                                allowPrerelease = metadata.allowPrerelease,
                                checkedVersionName = metadata.currentVersionName,
                                checkedVersionCode = metadata.currentVersionCode
                            )
                        )
                        return@withLock cachedEval
                    }
                    // Defensive re-fetch without ETag if 304 arrived with missing/incompatible cache.
                    fetchResult = fetchLatestCandidate(existingEtag = null)
                }

                return@withLock when (fetchResult) {
                    is FetchOutcome.Success -> {
                        val evaluated = evaluateRelease(fetchResult.release, currentSemVer, fromCache = false)
                        if (evaluated == null) {
                            UpdateCheckResult.Unavailable(
                                reason = "Belum ada rilis versi valid yang terverifikasi di repositori GitHub.",
                                errorKind = UpdateErrorKind.INVALID_RESPONSE
                            )
                        } else {
                            val saveEtag = if (
                                fetchResult.etagSource == ETAG_SOURCE_LATEST &&
                                !fetchResult.etag.isNullOrBlank()
                            ) {
                                fetchResult.etag
                            } else {
                                null
                            }
                            cacheStore.saveSnapshot(
                                CachedUpdateSnapshot(
                                    repositoryFullName = metadata.fullName,
                                    checkedAtEpochMs = now,
                                    etag = saveEtag,
                                    rateLimitResetEpochMs = 0L,
                                    release = fetchResult.release,
                                    etagSource = if (saveEtag != null) ETAG_SOURCE_LATEST else null,
                                    allowPrerelease = metadata.allowPrerelease,
                                    checkedVersionName = metadata.currentVersionName,
                                    checkedVersionCode = metadata.currentVersionCode
                                )
                            )
                            evaluated
                        }
                    }

                    is FetchOutcome.NotModified -> {
                        UpdateCheckResult.Unavailable(
                            reason = "Respons GitHub tidak memuat metadata rilis untuk diverifikasi.",
                            errorKind = UpdateErrorKind.INVALID_RESPONSE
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
                                checkedAtEpochMs = 0L
                            )).copy(rateLimitResetEpochMs = retryAt)
                        )
                        val fallbackEval = if (cachePolicyMatches) {
                            evaluateRelease(cached?.release, currentSemVer, fromCache = true)
                        } else {
                            null
                        }
                        if (fallbackEval is UpdateCheckResult.UpdateAvailable) {
                            fallbackEval
                        } else {
                            UpdateCheckResult.Unavailable(
                                reason = "Batas permintaan GitHub API tercapai. Silakan coba beberapa saat lagi.",
                                rateLimited = true,
                                retryAfterEpochMs = retryAt,
                                fallbackRelease = if (cachePolicyMatches) cached?.release else null,
                                errorKind = UpdateErrorKind.RATE_LIMITED
                            )
                        }
                    }

                    is FetchOutcome.Failure -> {
                        InstaFlowLog.w(TAG, "Update check failed (${fetchResult.errorKind}): ${fetchResult.reason}")
                        val fallbackEval = if (cachePolicyMatches) {
                            evaluateRelease(cached?.release, currentSemVer, fromCache = true)
                        } else {
                            null
                        }
                        if (fallbackEval is UpdateCheckResult.UpdateAvailable) {
                            fallbackEval
                        } else {
                            UpdateCheckResult.Unavailable(
                                reason = fetchResult.reason,
                                errorKind = fetchResult.errorKind
                            )
                        }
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

    /**
     * Fetches all non-draft releases from GitHub (`/releases?per_page=100`) matching the HTML schema
     * selector flow. Returns an empty list on error without affecting the primary update status.
     */
    suspend fun fetchAllReleases(maxPages: Int = MAX_RELEASE_PAGES): List<UpdateReleaseInfo> =
        withContext(Dispatchers.IO) {
            if (!metadata.isConfigured) return@withContext emptyList()
            val base = metadata.apiBaseUrl.trimEnd('/')
            var nextUrl: String? = "$base/repos/${metadata.owner}/${metadata.repoName}/releases?per_page=$RELEASES_PAGE_SIZE"
            val visited = mutableSetOf<String>()
            val collected = mutableListOf<UpdateReleaseInfo>()
            var pages = 0
            while (nextUrl != null && pages < maxPages) {
                if (!visited.add(nextUrl)) break
                pages++
                try {
                    executeWithRetry(buildGitHubRequest(nextUrl, null)).use { resp ->
                        if (isRateLimited(resp.code, resp.header("X-RateLimit-Remaining")) || !resp.isSuccessful) {
                            return@withContext collected
                        }
                        val body = resp.body?.string().orEmpty()
                        if (body.isBlank()) return@withContext collected
                        val list = runCatching { json.decodeFromString<List<GitHubReleaseDto>>(body) }.getOrNull()
                            ?: return@withContext collected
                        for (dto in list) {
                            if (dto.draft == true) continue
                            mapReleaseDto(dto)?.let { collected.add(it) }
                        }
                        val linkNext = parseNextLinkUrl(resp.header("Link"), base)
                        nextUrl = linkNext
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    return@withContext collected
                }
            }
            collected
        }

    private fun evaluateRelease(
        release: UpdateReleaseInfo?,
        currentSemVer: SemanticVersion,
        fromCache: Boolean
    ): UpdateCheckResult? {
        if (release == null) return null
        val remoteSemVer = SemanticVersion.parse(release.tagName) ?: return null
        if ((release.isPrerelease || remoteSemVer.isPreRelease) && !metadata.allowPrerelease) {
            return null
        }

        // HTML schema alignment: CI releases use `-build.<N>` with the same major.minor.patch
        // while the installed build's versionName omits `-build.<N>` and carries `<N>` in versionCode.
        val remoteBuild = remoteSemVer.buildNumber
        val sameCoreVersion = remoteSemVer.major == currentSemVer.major &&
            remoteSemVer.minor == currentSemVer.minor &&
            remoteSemVer.patch == currentSemVer.patch
        val status = if (
            metadata.allowPrerelease &&
            remoteBuild != null &&
            currentSemVer.buildNumber == null &&
            !currentSemVer.isPreRelease &&
            sameCoreVersion &&
            metadata.currentVersionCode > 0
        ) {
            when {
                remoteBuild > metadata.currentVersionCode -> VersionComparisonStatus.NEW_UPDATE_AVAILABLE
                remoteBuild < metadata.currentVersionCode -> VersionComparisonStatus.INSTALLED_NEWER
                else -> VersionComparisonStatus.ALREADY_UPDATED
            }
        } else {
            SemanticVersion.compareStatus(
                remoteTag = release.tagName,
                localVersion = currentSemVer.toCanonicalString(),
                allowPrerelease = metadata.allowPrerelease
            )
        }
        return when (status) {
            VersionComparisonStatus.NEW_UPDATE_AVAILABLE -> UpdateCheckResult.UpdateAvailable(
                release = release,
                currentVersion = metadata.currentVersionName,
                fromCache = fromCache
            )
            VersionComparisonStatus.ALREADY_UPDATED -> UpdateCheckResult.UpToDate(
                currentVersion = metadata.currentVersionName,
                latestVersion = release.displayTag,
                release = release,
                fromCache = fromCache,
                isLocalNewer = false
            )
            VersionComparisonStatus.INSTALLED_NEWER -> UpdateCheckResult.UpToDate(
                currentVersion = metadata.currentVersionName,
                latestVersion = release.displayTag,
                release = release,
                fromCache = fromCache,
                isLocalNewer = true
            )
            VersionComparisonStatus.INVALID_VERSION -> null
        }
    }

    private suspend fun fetchLatestCandidate(existingEtag: String?): FetchOutcome {
        val base = metadata.apiBaseUrl.trimEnd('/')
        val latestUrl = "$base/repos/${metadata.owner}/${metadata.repoName}/releases/latest"
        var primaryFailure: String? = null
        var primaryErrorKind = UpdateErrorKind.UNKNOWN
        var onlyPrereleaseSeen = false

        val latestReq = buildGitHubRequest(latestUrl, existingEtag)
        try {
            executeWithRetry(latestReq).use { resp ->
                if (resp.code == 304) return FetchOutcome.NotModified
                if (isRateLimited(resp.code, resp.header("X-RateLimit-Remaining"))) {
                    return FetchOutcome.RateLimited(parseRetryAfterEpochMs(resp))
                }
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val dto = if (body.isBlank()) {
                        primaryFailure = "Respons metadata rilis GitHub kosong."
                        primaryErrorKind = UpdateErrorKind.INVALID_RESPONSE
                        null
                    } else {
                        runCatching { json.decodeFromString<GitHubReleaseDto>(body) }
                            .onFailure {
                                primaryFailure = "Respons metadata rilis GitHub tidak dapat diparse."
                                primaryErrorKind = UpdateErrorKind.PARSE_ERROR
                            }
                            .getOrNull()
                    }
                    val etag = resp.header("ETag")
                    when {
                        dto == null -> Unit
                        dto.draft == true -> Unit
                        else -> {
                            val candidate = mapReleaseDto(dto)
                            if (candidate != null) {
                                return FetchOutcome.Success(candidate, etag, ETAG_SOURCE_LATEST)
                            }
                            val parsed = SemanticVersion.parse(dto.tagName)
                            if (dto.prerelease == true || parsed?.isPreRelease == true) {
                                onlyPrereleaseSeen = true
                            } else {
                                primaryFailure = "Format tag rilis GitHub tidak valid."
                                primaryErrorKind = UpdateErrorKind.INVALID_RESPONSE
                            }
                        }
                    }
                } else if (resp.code != 404) {
                    return FetchOutcome.Failure(
                        reason = "Gagal memeriksa rilis GitHub (HTTP ${resp.code}).",
                        errorKind = UpdateErrorKind.HTTP_ERROR
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (io: IOException) {
            val (kind, msg) = classifyIoException(io, "Tidak dapat terhubung ke GitHub API.")
            return FetchOutcome.Failure(msg, errorKind = kind)
        } catch (_: Exception) {
            return FetchOutcome.Failure(
                reason = "Gagal membaca metadata rilis GitHub.",
                errorKind = UpdateErrorKind.PARSE_ERROR
            )
        }

        // Fallback 1: Scan releases list (handles 404 on /releases/latest, draft, or prerelease marked latest)
        val releasesOutcome = fetchBestFromReleasesList(
            initialUrl = "$base/repos/${metadata.owner}/${metadata.repoName}/releases?per_page=$RELEASES_PAGE_SIZE",
            allowedBasePrefix = base
        )
        var releasesFailure: String? = null
        var releasesErrorKind: UpdateErrorKind? = null
        when (releasesOutcome) {
            is FetchOutcome.Success -> return releasesOutcome
            is FetchOutcome.RateLimited -> return releasesOutcome
            is FetchOutcome.Failure -> {
                if (releasesOutcome.prereleaseOnly) {
                    onlyPrereleaseSeen = true
                } else {
                    releasesFailure = releasesOutcome.reason
                    releasesErrorKind = releasesOutcome.errorKind
                }
            }
            is FetchOutcome.NotModified -> Unit
        }

        // Fallback 2: Scan tags list when releases are unavailable
        val tagsOutcome = fetchBestFromTagsList(
            url = "$base/repos/${metadata.owner}/${metadata.repoName}/tags?per_page=$TAGS_PAGE_SIZE",
            sawPrerelease = onlyPrereleaseSeen
        )
        return when (tagsOutcome) {
            is FetchOutcome.Success -> tagsOutcome
            is FetchOutcome.RateLimited -> tagsOutcome
            is FetchOutcome.Failure -> {
                val combinedPrerelease = tagsOutcome.prereleaseOnly || onlyPrereleaseSeen
                val combinedReason = when {
                    releasesFailure != null -> releasesFailure
                    primaryFailure != null -> primaryFailure
                    else -> tagsOutcome.reason
                }
                val combinedKind = when {
                    releasesErrorKind != null -> releasesErrorKind
                    primaryFailure != null -> primaryErrorKind
                    combinedPrerelease -> UpdateErrorKind.PRERELEASE_ONLY
                    else -> tagsOutcome.errorKind
                }
                FetchOutcome.Failure(combinedReason, combinedPrerelease, combinedKind)
            }
            is FetchOutcome.NotModified -> FetchOutcome.Failure(
                reason = primaryFailure ?: releasesFailure ?: "Belum ada rilis versi valid di repositori GitHub.",
                errorKind = if (primaryFailure != null) primaryErrorKind else (releasesErrorKind ?: UpdateErrorKind.INVALID_RESPONSE)
            )
        }
    }

    private suspend fun fetchBestFromReleasesList(
        initialUrl: String,
        allowedBasePrefix: String
    ): FetchOutcome {
        var nextUrl: String? = initialUrl
        val visitedUrls = mutableSetOf<String>()
        var pageCount = 0
        var sawPrerelease = false

        while (nextUrl != null && pageCount < MAX_RELEASE_PAGES) {
            if (!visitedUrls.add(nextUrl)) break
            pageCount++
            try {
                executeWithRetry(buildGitHubRequest(nextUrl, null)).use { resp ->
                    if (isRateLimited(resp.code, resp.header("X-RateLimit-Remaining"))) {
                        return FetchOutcome.RateLimited(parseRetryAfterEpochMs(resp))
                    }
                    if (!resp.isSuccessful) {
                        return FetchOutcome.Failure(
                            reason = "Rilis tidak tersedia (HTTP ${resp.code}).",
                            errorKind = UpdateErrorKind.HTTP_ERROR
                        )
                    }
                    val body = resp.body?.string().orEmpty()
                    val list = if (body.isBlank()) {
                        return FetchOutcome.Failure(
                            reason = "Respons daftar rilis GitHub kosong.",
                            errorKind = UpdateErrorKind.INVALID_RESPONSE
                        )
                    } else {
                        runCatching { json.decodeFromString<List<GitHubReleaseDto>>(body) }.getOrNull()
                            ?: return FetchOutcome.Failure(
                                reason = "Format daftar rilis GitHub tidak valid.",
                                errorKind = UpdateErrorKind.PARSE_ERROR
                            )
                    }

                    var best: Pair<SemanticVersion, UpdateReleaseInfo>? = null
                    for (dto in list) {
                        if (dto.draft == true) continue
                        val parsed = SemanticVersion.parse(dto.tagName)
                        if (dto.prerelease == true || parsed?.isPreRelease == true) {
                            if (!metadata.allowPrerelease) {
                                sawPrerelease = true
                                continue
                            }
                        }
                        val info = mapReleaseDto(dto) ?: continue
                        val semVer = SemanticVersion.parse(info.tagName) ?: continue
                        if (best == null || semVer > best.first) {
                            best = semVer to info
                        }
                    }

                    if (best != null) {
                        // Do not persist list ETag for reuse against /releases/latest.
                        return FetchOutcome.Success(best.second, etag = null, etagSource = null)
                    }

                    // Follow explicit GitHub Link rel="next" header regardless of page size.
                    nextUrl = parseNextLinkUrl(resp.header("Link"), allowedBasePrefix)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (io: IOException) {
                val (kind, msg) = classifyIoException(io, "Koneksi ke daftar rilis GitHub gagal.")
                return FetchOutcome.Failure(msg, errorKind = kind)
            } catch (_: Exception) {
                return FetchOutcome.Failure(
                    reason = "Metadata daftar rilis tidak valid.",
                    errorKind = UpdateErrorKind.PARSE_ERROR
                )
            }
        }

        val preOnly = sawPrerelease && !metadata.allowPrerelease
        return FetchOutcome.Failure(
            reason = if (preOnly) {
                "Belum ada rilis stabil di repositori GitHub (hanya build prarilis)."
            } else {
                "Belum ada rilis versi valid di repositori GitHub."
            },
            prereleaseOnly = preOnly,
            errorKind = if (preOnly) UpdateErrorKind.PRERELEASE_ONLY else UpdateErrorKind.INVALID_RESPONSE
        )
    }

    private suspend fun fetchBestFromTagsList(
        url: String,
        sawPrerelease: Boolean
    ): FetchOutcome {
        return try {
            executeWithRetry(buildGitHubRequest(url, null)).use { resp ->
                if (isRateLimited(resp.code, resp.header("X-RateLimit-Remaining"))) {
                    return FetchOutcome.RateLimited(parseRetryAfterEpochMs(resp))
                }
                if (!resp.isSuccessful) {
                    return FetchOutcome.Failure(
                        reason = "Tag versi tidak tersedia (HTTP ${resp.code}).",
                        errorKind = UpdateErrorKind.HTTP_ERROR
                    )
                }
                val body = resp.body?.string().orEmpty()
                val tags = if (body.isBlank()) {
                    return FetchOutcome.Failure(
                        reason = "Respons daftar tag GitHub kosong.",
                        errorKind = UpdateErrorKind.INVALID_RESPONSE
                    )
                } else {
                    runCatching { json.decodeFromString<List<GitHubTagDto>>(body) }.getOrNull()
                        ?: return FetchOutcome.Failure(
                            reason = "Format daftar tag GitHub tidak valid.",
                            errorKind = UpdateErrorKind.PARSE_ERROR
                        )
                }

                var sawTagPrerelease = sawPrerelease
                val bestPair = tags
                    .mapNotNull { tag ->
                        val rawName = tag.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                        val semVer = SemanticVersion.parse(rawName) ?: return@mapNotNull null
                        if (semVer.isPreRelease && !metadata.allowPrerelease) {
                            sawTagPrerelease = true
                            return@mapNotNull null
                        }
                        semVer to rawName
                    }
                    .maxByOrNull { it.first }

                if (bestPair == null) {
                    val preOnly = sawTagPrerelease && !metadata.allowPrerelease
                    FetchOutcome.Failure(
                        reason = if (preOnly) {
                            "Belum ada rilis stabil di repositori GitHub (hanya build prarilis)."
                        } else {
                            "Belum ada rilis atau tag versi valid di repositori GitHub."
                        },
                        prereleaseOnly = preOnly,
                        errorKind = if (preOnly) UpdateErrorKind.PRERELEASE_ONLY else UpdateErrorKind.INVALID_RESPONSE
                    )
                } else {
                    val (semVer, rawTag) = bestPair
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
                        etag = null,
                        etagSource = null
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (io: IOException) {
            val (kind, msg) = classifyIoException(io, "Koneksi ke daftar tag GitHub gagal.")
            FetchOutcome.Failure(msg, errorKind = kind)
        } catch (_: Exception) {
            FetchOutcome.Failure(
                reason = "Metadata daftar tag tidak valid.",
                errorKind = UpdateErrorKind.PARSE_ERROR
            )
        }
    }

    private fun classifyIoException(io: IOException, fallbackPrefix: String): Pair<UpdateErrorKind, String> =
        when (io) {
            is SocketTimeoutException, is InterruptedIOException ->
                UpdateErrorKind.TIMEOUT to "Permintaan ke GitHub API melebihi batas waktu. Coba lagi."
            is SSLException ->
                UpdateErrorKind.SSL_ERROR to "Koneksi HTTPS ke GitHub gagal diverifikasi."
            is UnknownHostException, is ConnectException ->
                UpdateErrorKind.NO_INTERNET to "$fallbackPrefix Periksa koneksi internet Anda."
            else ->
                UpdateErrorKind.NO_INTERNET to "$fallbackPrefix Periksa koneksi internet Anda."
        }

    private suspend fun executeWithRetry(
        request: Request,
        maxRetries: Int = MAX_TRANSIENT_RETRIES
    ): Response {
        var attempt = 0
        while (true) {
            try {
                val resp = httpClient.newCall(request).execute()
                if (resp.code in TRANSIENT_HTTP_CODES && attempt < maxRetries) {
                    resp.close()
                    attempt++
                    if (retryDelayMs > 0L) delay(retryDelayMs)
                    continue
                }
                return resp
            } catch (e: IOException) {
                if (attempt >= maxRetries) throw e
                attempt++
                if (retryDelayMs > 0L) delay(retryDelayMs)
            }
        }
    }

    private fun parseNextLinkUrl(linkHeader: String?, allowedBasePrefix: String): String? {
        if (linkHeader.isNullOrBlank()) return null
        val match = NEXT_LINK_REGEX.find(linkHeader) ?: return null
        val url = match.groupValues[1].trim()
        return url.takeIf { it.startsWith(allowedBasePrefix, ignoreCase = true) }
    }

    private fun mapReleaseDto(dto: GitHubReleaseDto): UpdateReleaseInfo? {
        if (dto.draft == true) return null
        val rawTag = dto.tagName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val semVer = SemanticVersion.parse(rawTag) ?: return null
        val isPre = (dto.prerelease == true) || semVer.isPreRelease
        if (isPre && !metadata.allowPrerelease) return null

        val relevantAssets = dto.assets.orEmpty()
            .mapNotNull { asset ->
                val name = asset.name?.trim().orEmpty()
                val downloadUrl = asset.browserDownloadUrl?.trim().orEmpty()
                if (name.isBlank() ||
                    !downloadUrl.startsWith("https://", ignoreCase = true) ||
                    metadata.platformAssetSuffixes.none { suffix -> name.endsWith(suffix, ignoreCase = true) }
                ) {
                    return@mapNotNull null
                }
                UpdateAssetInfo(
                    name = name,
                    downloadUrl = downloadUrl,
                    sizeBytes = (asset.size ?: 0L).coerceAtLeast(0L),
                    contentType = asset.contentType.orEmpty()
                )
            }

        val displayTag = semVer.toDisplayTag()
        val rawHtmlUrl = dto.htmlUrl?.trim().orEmpty()
        val safeUrl = rawHtmlUrl
            .takeIf { it.startsWith("https://github.com/", ignoreCase = true) }
            ?: metadata.releaseTagPageUrl(rawTag)

        val resolvedTitle = dto.name?.trim().takeUnless { it.isNullOrBlank() } ?: "Rilis $displayTag"
        val resolvedSummary = summarizeReleaseBody(dto.body, relevantAssets)
        val rawMarkdown = sanitizeRawReleaseMarkdown(dto.body)

        return UpdateReleaseInfo(
            tagName = rawTag,
            normalizedVersion = semVer.toCanonicalString(),
            displayTag = displayTag,
            title = resolvedTitle,
            description = resolvedSummary,
            publishedAt = dto.publishedAt?.trim()?.takeIf { it.isNotEmpty() },
            htmlUrl = safeUrl,
            isPrerelease = isPre,
            assets = relevantAssets,
            source = "release",
            releaseNotesMarkdown = rawMarkdown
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

    private fun parseRetryAfterEpochMs(resp: Response): Long {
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
        data class Success(
            val release: UpdateReleaseInfo,
            val etag: String?,
            val etagSource: String?
        ) : FetchOutcome
        data class RateLimited(val retryAfterEpochMs: Long) : FetchOutcome
        data class Failure(
            val reason: String,
            val prereleaseOnly: Boolean = false,
            val errorKind: UpdateErrorKind = if (prereleaseOnly) UpdateErrorKind.PRERELEASE_ONLY else UpdateErrorKind.UNKNOWN
        ) : FetchOutcome
    }

    companion object {
        private const val TAG = "GitHubUpdateChecker"
        private const val ETAG_SOURCE_LATEST = "latest_release"
        private const val RELEASES_PAGE_SIZE = 100
        private const val TAGS_PAGE_SIZE = 30
        private const val MAX_RELEASE_PAGES = 10
        private const val MAX_TRANSIENT_RETRIES = 1
        private const val DEFAULT_RETRY_DELAY_MS = 250L
        private val TRANSIENT_HTTP_CODES = setOf(502, 503, 504)
        private val NEXT_LINK_REGEX = Regex("<([^>]+)>;\\s*rel=\"next\"", RegexOption.IGNORE_CASE)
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

        /**
         * Preserves full GitHub Release Markdown while stripping HTML comments and normalizing
         * line endings so the native Compose Markdown renderer can display structured notes safely.
         */
        fun sanitizeRawReleaseMarkdown(rawBody: String?): String? {
            if (rawBody.isNullOrBlank()) return null
            val cleaned = rawBody
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace(Regex("<!--[\\s\\S]*?-->"), "")
                .trim()
            return cleaned.takeIf { it.isNotEmpty() }
        }
    }
}
