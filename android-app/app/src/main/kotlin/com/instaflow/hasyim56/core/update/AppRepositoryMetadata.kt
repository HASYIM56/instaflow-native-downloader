package com.instaflow.hasyim56.core.update

import com.instaflow.hasyim56.BuildConfig

/**
 * Centralized, dynamically populated repository and build metadata used by the
 * GitHub-based update checker and Settings screen.
 *
 * All values are injected at build time from `BuildConfig` via dynamic detection
 * (CI `GITHUB_REPOSITORY`, `git remote get-url origin`, `package.json`, or repo
 * metadata files) without hardcoding URLs, repository names, or version numbers.
 */
data class AppRepositoryMetadata(
    val owner: String,
    val repoName: String,
    val repoUrl: String,
    val buildConfigPath: String,
    val workflowDir: String,
    val currentVersionName: String,
    val currentVersionCode: Int,
    val allowPrerelease: Boolean = false,
    val apiBaseUrl: String = DEFAULT_GITHUB_API_BASE_URL,
    val platformAssetSuffixes: List<String> = DEFAULT_ANDROID_ASSET_SUFFIXES
) {
    val fullName: String
        get() = if (owner.isNotBlank() && repoName.isNotBlank()) "$owner/$repoName" else ""

    val isConfigured: Boolean
        get() = owner.isNotBlank() &&
            repoName.isNotBlank() &&
            REPO_PART_REGEX.matches(owner) &&
            REPO_PART_REGEX.matches(repoName)

    val releasesPageUrl: String
        get() = if (repoUrl.isNotBlank()) {
            "${repoUrl.trimEnd('/')}/releases"
        } else if (isConfigured) {
            "https://github.com/$fullName/releases"
        } else {
            ""
        }

    val latestReleasePageUrl: String
        get() = if (releasesPageUrl.isNotBlank()) "$releasesPageUrl/latest" else ""

    fun releaseTagPageUrl(tag: String): String {
        val cleanTag = tag.trim()
        return if (releasesPageUrl.isNotBlank() && cleanTag.isNotBlank()) {
            "$releasesPageUrl/tag/$cleanTag"
        } else {
            releasesPageUrl
        }
    }

    companion object {
        const val DEFAULT_GITHUB_API_BASE_URL = "https://api.github.com/"
        val DEFAULT_ANDROID_ASSET_SUFFIXES = listOf(".apk")
        private val REPO_PART_REGEX = Regex("^[A-Za-z0-9_.-]+$")
        private val GITHUB_URL_REGEX = Regex(
            pattern = "^(?:https?://github\\.com/|git@github\\.com:|ssh://git@github\\.com/)([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?/?$",
            option = RegexOption.IGNORE_CASE
        )

        /** Parses an owner/repo pair from HTTPS, SSH, or `owner/repo` syntax. */
        fun parseRepositorySpec(raw: String?): Pair<String, String>? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            val urlMatch = GITHUB_URL_REGEX.matchEntire(trimmed)
            if (urlMatch != null) {
                val owner = urlMatch.groupValues[1]
                val repo = urlMatch.groupValues[2]
                return if (owner.isNotBlank() && repo.isNotBlank()) owner to repo else null
            }
            val slashParts = trimmed.split('/')
            if (slashParts.size == 2 &&
                REPO_PART_REGEX.matches(slashParts[0]) &&
                REPO_PART_REGEX.matches(slashParts[1])
            ) {
                val repo = slashParts[1].removeSuffix(".git")
                return if (repo.isNotBlank()) slashParts[0] to repo else null
            }
            return null
        }

        /** Constructs metadata dynamically from generated `BuildConfig` fields. */
        fun fromBuildConfig(): AppRepositoryMetadata {
            val owner = BuildConfig.GITHUB_REPO_OWNER.trim()
            val name = BuildConfig.GITHUB_REPO_NAME.trim()
            val url = BuildConfig.GITHUB_REPO_URL.trim().ifBlank {
                if (owner.isNotBlank() && name.isNotBlank()) {
                    "https://github.com/$owner/$name"
                } else {
                    ""
                }
            }
            return AppRepositoryMetadata(
                owner = owner,
                repoName = name,
                repoUrl = url,
                buildConfigPath = BuildConfig.BUILD_CONFIG_PATH.trim(),
                workflowDir = BuildConfig.WORKFLOW_DIR.trim(),
                currentVersionName = BuildConfig.VERSION_NAME.trim(),
                currentVersionCode = BuildConfig.VERSION_CODE,
                allowPrerelease = BuildConfig.ALLOW_PRERELEASE_UPDATES
            )
        }
    }
}
