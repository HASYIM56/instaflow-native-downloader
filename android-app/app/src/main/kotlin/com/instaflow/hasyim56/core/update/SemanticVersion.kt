package com.instaflow.hasyim56.core.update

/**
 * Explicit semantic comparison outcome between a remote GitHub release tag and
 * the currently installed application version.
 */
enum class VersionComparisonStatus {
    NEW_UPDATE_AVAILABLE,
    ALREADY_UPDATED,
    INSTALLED_NEWER,
    INVALID_VERSION
}

/**
 * Semantic Versioning (SemVer 2.0.0) parser, normalizer, and comparator.
 *
 * Supports tags such as `v2`, `v1.2.3`, `V1.2.3`, `1.2.3`, `1.2`,
 * vendor dot-suffixes (`1.2.1.h56`), build suffixes (`1.2.1.h56-build.63`),
 * prereleases (`1.2.3-beta.1`), and build metadata (`1.2.3+20261227`).
 * Build metadata is ignored when comparing precedence per SemVer 2.0.0 §10.
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: List<String> = emptyList(),
    val buildMetadata: String? = null
) : Comparable<SemanticVersion> {

    val isPreRelease: Boolean
        get() = preRelease.isNotEmpty()

    /**
     * Optional numeric build counter when the prerelease uses the `build.<N>` pattern
     * (e.g. `1.2.1.h56-build.63` -> `63`), otherwise null.
     */
    val buildNumber: Int?
        get() = if (preRelease.size == 2 && preRelease[0].equals("build", ignoreCase = true)) {
            preRelease[1].toIntOrNull()
        } else {
            null
        }

    /** Canonical version without leading 'v', e.g. `1.2.3` or `1.0.0-build.42`. */
    fun toCanonicalString(): String {
        val core = "$major.$minor.$patch"
        val pre = if (preRelease.isNotEmpty()) "-${preRelease.joinToString(".")}" else ""
        val build = if (!buildMetadata.isNullOrBlank()) "+$buildMetadata" else ""
        return "$core$pre$build"
    }

    /** Normalized display tag guaranteed to start with a single lowercase `v`. */
    fun toDisplayTag(): String {
        val core = "$major.$minor.$patch"
        val pre = if (preRelease.isNotEmpty()) "-${preRelease.joinToString(".")}" else ""
        return "v$core$pre"
    }

    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        val thisHasPre = preRelease.isNotEmpty()
        val otherHasPre = other.preRelease.isNotEmpty()
        if (!thisHasPre && !otherHasPre) return 0
        if (!thisHasPre) return 1 // 1.0.0 > 1.0.0-alpha
        if (!otherHasPre) return -1 // 1.0.0-alpha < 1.0.0

        val minSize = minOf(preRelease.size, other.preRelease.size)
        for (i in 0 until minSize) {
            val a = preRelease[i]
            val b = other.preRelease[i]
            if (a == b) continue

            val aIsNum = a.isNotEmpty() && a.all { it.isDigit() }
            val bIsNum = b.isNotEmpty() && b.all { it.isDigit() }
            val cmp = when {
                aIsNum && bIsNum -> compareNumericStrings(a, b)
                aIsNum -> -1 // numeric identifiers have lower precedence than non-numeric
                bIsNum -> 1
                else -> a.compareTo(b)
            }
            if (cmp != 0) return cmp
        }
        return preRelease.size.compareTo(other.preRelease.size)
    }

    private fun compareNumericStrings(a: String, b: String): Int {
        val normA = a.trimStart('0').ifEmpty { "0" }
        val normB = b.trimStart('0').ifEmpty { "0" }
        return if (normA.length != normB.length) {
            normA.length.compareTo(normB.length)
        } else {
            normA.compareTo(normB)
        }
    }

    companion object {
        // Allows: v2, 1.2, 1.2.3, 1.2.1.h56, 1.2.1.h56-build.63, 1.2.3-alpha.1+meta
        // Rejects: vv1.2.3, 1.2.1.4, 1.2.h56, latest, release-2026
        private val SEMVER_REGEX = Regex(
            pattern = "^[vV]?(\\d+)(?:\\.(\\d+)(?:\\.(\\d+)(?:\\.([A-Za-z][0-9A-Za-z-]*))?)?)?(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?(?:\\+([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?$"
        )

        /**
         * Normalizes a version tag by trimming whitespace and stripping a single leading `v`/`V`.
         * Returns empty string when input is null or blank.
         */
        fun normalizeTag(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            val trimmed = raw.trim()
            return if (trimmed.startsWith("v", ignoreCase = true) && trimmed.length > 1 && trimmed[1].isDigit()) {
                trimmed.substring(1)
            } else {
                trimmed
            }
        }

        /** Formats any valid SemVer tag into `vX.Y.Z[-prerelease]`, or returns null if invalid. */
        fun formatDisplayTag(raw: String?): String? = parse(raw)?.toDisplayTag()

        /** Parses a raw tag or version string into [SemanticVersion], or null if invalid. */
        fun parse(raw: String?): SemanticVersion? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            val match = SEMVER_REGEX.matchEntire(trimmed) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: return null
            val patch = match.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: return null
            val vendorRaw = match.groupValues[4].ifBlank { null }
            val preRaw = match.groupValues[5]
            val metaRaw = match.groupValues[6].ifBlank { null }
            val buildRaw = listOfNotNull(vendorRaw, metaRaw)
                .joinToString(".")
                .ifBlank { null }

            val preParts = if (preRaw.isEmpty()) {
                emptyList()
            } else {
                preRaw.split('.').also { parts ->
                    if (parts.any { it.isBlank() }) return null
                }
            }

            return SemanticVersion(
                major = major,
                minor = minor,
                patch = patch,
                preRelease = preParts,
                buildMetadata = buildRaw
            )
        }

        /**
         * Compares [remoteTag] against [localVersion] using SemVer 2.0.0 rules and returns an
         * explicit [VersionComparisonStatus] distinguishing equal, newer remote, newer local,
         * and invalid/disallowed prerelease cases.
         */
        fun compareStatus(
            remoteTag: String?,
            localVersion: String?,
            allowPrerelease: Boolean = false
        ): VersionComparisonStatus {
            val remote = parse(remoteTag) ?: return VersionComparisonStatus.INVALID_VERSION
            val local = parse(localVersion) ?: return VersionComparisonStatus.INVALID_VERSION
            if (remote.isPreRelease && !allowPrerelease) {
                return VersionComparisonStatus.INVALID_VERSION
            }
            val cmp = remote.compareTo(local)
            return when {
                cmp > 0 -> VersionComparisonStatus.NEW_UPDATE_AVAILABLE
                cmp < 0 -> VersionComparisonStatus.INSTALLED_NEWER
                else -> VersionComparisonStatus.ALREADY_UPDATED
            }
        }

        /**
         * Returns true if [remoteTag] is strictly newer than [localVersion] under SemVer 2.0.0.
         * When [allowPrerelease] is false, prerelease remote versions are never considered newer.
         */
        fun isNewer(
            remoteTag: String?,
            localVersion: String?,
            allowPrerelease: Boolean = false
        ): Boolean = compareStatus(
            remoteTag = remoteTag,
            localVersion = localVersion,
            allowPrerelease = allowPrerelease
        ) == VersionComparisonStatus.NEW_UPDATE_AVAILABLE
    }
}
