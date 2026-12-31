package com.instaflow.hasyim56.core.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GitHubAssetDto(
    val name: String? = null,
    val size: Long? = 0L,
    @SerialName("content_type")
    val contentType: String? = null,
    @SerialName("browser_download_url")
    val browserDownloadUrl: String? = null
)

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name")
    val tagName: String? = null,
    val name: String? = null,
    val body: String? = null,
    val draft: Boolean? = false,
    val prerelease: Boolean? = false,
    @SerialName("published_at")
    val publishedAt: String? = null,
    @SerialName("html_url")
    val htmlUrl: String? = null,
    val assets: List<GitHubAssetDto>? = null
)

@Serializable
data class GitHubTagDto(
    val name: String? = null
)

@Serializable
data class UpdateAssetInfo(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long = 0L,
    val contentType: String = ""
)

@Serializable
data class UpdateReleaseInfo(
    val tagName: String,
    val normalizedVersion: String,
    val displayTag: String,
    val title: String,
    val description: String,
    val publishedAt: String?,
    val htmlUrl: String,
    val isPrerelease: Boolean = false,
    val assets: List<UpdateAssetInfo> = emptyList(),
    val source: String = "release",
    val releaseNotesMarkdown: String? = null
) {
    /** Formatted concise summary suitable for the update banner. */
    val primaryAsset: UpdateAssetInfo?
        get() = assets.firstOrNull { it.name.equals("instaflow_universal_release.apk", ignoreCase = true) }
            ?: assets.firstOrNull { it.name.equals("instaflow_release.apk", ignoreCase = true) }
            ?: assets.firstOrNull { it.name.equals("debug.apk", ignoreCase = true) }
            ?: assets.firstOrNull()

    /** Preferred downloadable APK asset when attached to the GitHub release. */
    val apkAsset: UpdateAssetInfo?
        get() = assets.firstOrNull { it.name.equals("instaflow_universal_release.apk", ignoreCase = true) }
            ?: assets.firstOrNull { it.name.equals("instaflow_release.apk", ignoreCase = true) }
            ?: assets.firstOrNull { it.name.equals("debug.apk", ignoreCase = true) }
            ?: assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
            ?: primaryAsset

    /**
     * Selects the best matching APK asset for the device's ordered CPU ABIs
     * (e.g. `Build.SUPPORTED_ABIS`), falling back cleanly to universal/legacy APKs.
     */
    fun selectApkForAbis(supportedAbis: Collection<String>): UpdateAssetInfo? {
        for (abi in supportedAbis) {
            val expectedName = ABI_APK_NAMES[abi.trim().lowercase()] ?: continue
            assets.firstOrNull { it.name.equals(expectedName, ignoreCase = true) }?.let { return it }
        }
        return apkAsset
    }

    companion object {
        private val ABI_APK_NAMES = mapOf(
            "arm64-v8a" to "instaflow_arm64_release.apk",
            "armeabi-v7a" to "instaflow_arm32_release.apk",
            "x86_64" to "instaflow_x86_64_release.apk"
        )
    }
}

enum class UpdateErrorKind {
    NONE,
    REPO_UNCONFIGURED,
    NO_INTERNET,
    TIMEOUT,
    SSL_ERROR,
    RATE_LIMITED,
    HTTP_ERROR,
    INVALID_RESPONSE,
    PARSE_ERROR,
    PRERELEASE_ONLY,
    UNKNOWN
}

@Serializable
data class CachedUpdateSnapshot(
    val repositoryFullName: String,
    val checkedAtEpochMs: Long,
    val etag: String? = null,
    val rateLimitResetEpochMs: Long = 0L,
    val release: UpdateReleaseInfo? = null,
    val etagSource: String? = null,
    val allowPrerelease: Boolean? = null,
    val checkedVersionName: String? = null,
    val checkedVersionCode: Int? = null
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(
        val release: UpdateReleaseInfo,
        val currentVersion: String,
        val fromCache: Boolean = false,
        val allReleases: List<UpdateReleaseInfo> = emptyList()
    ) : UpdateCheckResult

    data class UpToDate(
        val currentVersion: String,
        val latestVersion: String?,
        val release: UpdateReleaseInfo? = null,
        val fromCache: Boolean = false,
        val isLocalNewer: Boolean = false,
        val allReleases: List<UpdateReleaseInfo> = emptyList()
    ) : UpdateCheckResult

    data class Unavailable(
        val reason: String,
        val rateLimited: Boolean = false,
        val retryAfterEpochMs: Long = 0L,
        val fallbackRelease: UpdateReleaseInfo? = null,
        val errorKind: UpdateErrorKind = if (rateLimited) UpdateErrorKind.RATE_LIMITED else UpdateErrorKind.UNKNOWN
    ) : UpdateCheckResult
}

data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val repositoryFullName: String = "",
    val repositoryUrl: String = "",
    val currentVersion: String = "",
    val availableRelease: UpdateReleaseInfo? = null,
    val dismissedTag: String? = null,
    val statusMessage: String? = null,
    val lastCheckedEpochMs: Long = 0L,
    val isRateLimited: Boolean = false,
    val isUpToDate: Boolean = false,
    val isLocalNewer: Boolean = false,
    val latestReleaseTag: String? = null,
    val fromCache: Boolean = false,
    val errorKind: UpdateErrorKind = UpdateErrorKind.NONE,
    val allReleases: List<UpdateReleaseInfo> = emptyList()
) {
    /** Banner is shown strictly when a newer valid release exists and hasn't been dismissed. */
    val shouldShowBanner: Boolean
        get() = availableRelease != null &&
            availableRelease.displayTag.isNotBlank() &&
            availableRelease.displayTag != dismissedTag
}
