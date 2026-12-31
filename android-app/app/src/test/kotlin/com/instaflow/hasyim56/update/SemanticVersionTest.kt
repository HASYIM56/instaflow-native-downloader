package com.instaflow.hasyim56.update

import com.instaflow.hasyim56.core.update.AppRepositoryMetadata
import com.instaflow.hasyim56.core.update.SemanticVersion
import com.instaflow.hasyim56.core.update.VersionComparisonStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticVersionTest {

    @Test
    fun `parses and normalizes v-prefixed and bare SemVer tags`() {
        val withV = SemanticVersion.parse("v1.2.3")
        val withUpperV = SemanticVersion.parse("V1.2.3")
        val bare = SemanticVersion.parse("1.2.3")
        val shortTwoPart = SemanticVersion.parse("v2.5")

        assertNotNull(withV)
        assertEquals(withV, withUpperV)
        assertEquals(withV, bare)
        assertEquals("1.2.3", withV?.toCanonicalString())
        assertEquals("v1.2.3", bare?.toDisplayTag())
        assertEquals("v2.5.0", shortTwoPart?.toDisplayTag())
        assertEquals("1.2.3", SemanticVersion.normalizeTag("  v1.2.3  "))
        assertEquals("1.2.3", SemanticVersion.normalizeTag("1.2.3"))
    }

    @Test
    fun `compares numerically instead of alphabetically`() {
        assertTrue(SemanticVersion.isNewer("v1.10.0", "1.2.0"))
        assertTrue(SemanticVersion.isNewer("2.0.0", "v1.99.99"))
        assertFalse(SemanticVersion.isNewer("v1.2.0", "1.10.0"))
        assertFalse(SemanticVersion.isNewer("v1.2.3", "1.2.3"))
        assertFalse(SemanticVersion.isNewer("1.2.3", "v1.2.3"))
        assertFalse(SemanticVersion.isNewer("v0.9.9", "1.0.0"))
    }

    @Test
    fun `handles prerelease and build metadata per SemVer 2_0_0`() {
        // Stable ignores prerelease by default
        assertFalse(SemanticVersion.isNewer("v1.1.0-build.10", "1.0.0", allowPrerelease = false))
        assertFalse(SemanticVersion.isNewer("v2.0.0-beta.1", "1.0.0", allowPrerelease = false))

        // Allowed when prerelease channel is enabled
        assertTrue(SemanticVersion.isNewer("v1.1.0-build.10", "1.0.0", allowPrerelease = true))
        assertFalse(SemanticVersion.isNewer("v1.0.0-build.42", "1.0.0", allowPrerelease = true))

        val b2 = SemanticVersion.parse("v1.0.0-build.2")!!
        val b10 = SemanticVersion.parse("v1.0.0-build.10")!!
        val stable = SemanticVersion.parse("v1.0.0")!!
        assertTrue(b10 > b2)
        assertTrue(stable > b10)

        // Build metadata does not affect precedence
        val m1 = SemanticVersion.parse("v1.2.3+build.1")!!
        val m2 = SemanticVersion.parse("1.2.3+build.999")!!
        assertEquals(0, m1.compareTo(m2))

        // Huge numeric prerelease identifiers and leading-zero tie-breaking
        val h1 = SemanticVersion.parse("1.0.0-99999999999999999999991")!!
        val h2 = SemanticVersion.parse("1.0.0-99999999999999999999992")!!
        assertTrue(h2 > h1)

        val z1 = SemanticVersion.parse("1.0.0-build.02.1")!!
        val z2 = SemanticVersion.parse("1.0.0-build.2.9")!!
        assertTrue(z2 > z1)
    }

    @Test
    fun `rejects invalid tags safely`() {
        assertNull(SemanticVersion.parse(null))
        assertNull(SemanticVersion.parse(""))
        assertNull(SemanticVersion.parse("latest"))
        assertNull(SemanticVersion.parse("release-2026"))
        assertNull(SemanticVersion.parse("vv1.2.3"))
        assertNull(SemanticVersion.parse("1.2.1.4"))
        assertNull(SemanticVersion.parse("1.2.h56"))
        assertFalse(SemanticVersion.isNewer("invalid", "1.0.0"))
        assertFalse(SemanticVersion.isNewer("v2.0.0", "bad"))
    }

    @Test
    fun `parses and compares vendor dot-suffix version like 1_2_1_h56`() {
        val local = SemanticVersion.parse("1.2.1.h56")
        val tagged = SemanticVersion.parse("v1.2.1.h56")
        val withBuild = SemanticVersion.parse("v1.2.1.h56-build.12")
        val withMeta = SemanticVersion.parse("1.2.1.h56+meta")

        assertNotNull(local)
        assertEquals(local, tagged)
        assertEquals("h56", local?.buildMetadata)
        assertEquals("1.2.1+h56", local?.toCanonicalString())
        assertEquals("v1.2.1", local?.toDisplayTag())
        assertEquals(listOf("build", "12"), withBuild?.preRelease)
        assertEquals("h56.meta", withMeta?.buildMetadata)

        assertTrue(SemanticVersion.isNewer("v1.2.2", "1.2.1.h56"))
        assertTrue(SemanticVersion.isNewer("v1.3.0", "v1.2.1.h56"))
        assertFalse(SemanticVersion.isNewer("v1.2.1", "1.2.1.h56"))
        assertFalse(SemanticVersion.isNewer("v1.2.0", "1.2.1.h56"))
    }

    @Test
    fun `parses GitHub repository spec from HTTPS SSH and slug`() {
        assertEquals("octo" to "app", AppRepositoryMetadata.parseRepositorySpec("octo/app"))
        assertEquals(
            "octo" to "app",
            AppRepositoryMetadata.parseRepositorySpec("https://github.com/octo/app.git")
        )
        assertEquals(
            "octo" to "app",
            AppRepositoryMetadata.parseRepositorySpec("git@github.com:octo/app.git")
        )
        assertNull(AppRepositoryMetadata.parseRepositorySpec("https://example.com/octo/app"))
        assertNull(AppRepositoryMetadata.parseRepositorySpec("invalid"))
    }

    @Test
    fun `parses single-digit major versions and buildNumber suffix`() {
        val singleMajor = SemanticVersion.parse("v2")
        assertNotNull(singleMajor)
        assertEquals(2, singleMajor?.major)
        assertEquals(0, singleMajor?.minor)
        assertEquals(0, singleMajor?.patch)
        assertEquals("v2.0.0", singleMajor?.toDisplayTag())

        val bareMajor = SemanticVersion.parse("3")
        assertEquals("3.0.0", bareMajor?.toCanonicalString())

        val vendorBuild = SemanticVersion.parse("1.2.1.h56-build.63")
        assertNotNull(vendorBuild)
        assertEquals(63, vendorBuild?.buildNumber)
        assertEquals("h56", vendorBuild?.buildMetadata)
        assertEquals(listOf("build", "63"), vendorBuild?.preRelease)

        val nonBuildPre = SemanticVersion.parse("1.2.1-beta.4")
        assertNull(nonBuildPre?.buildNumber)
    }

    @Test
    fun `compareStatus distinguishes newer remote equal local newer and invalid cases`() {
        assertEquals(
            VersionComparisonStatus.NEW_UPDATE_AVAILABLE,
            SemanticVersion.compareStatus("v2", "1.9.9")
        )
        assertEquals(
            VersionComparisonStatus.NEW_UPDATE_AVAILABLE,
            SemanticVersion.compareStatus("v1.2.1", "1.2.1.h56-build.63")
        )
        assertEquals(
            VersionComparisonStatus.NEW_UPDATE_AVAILABLE,
            SemanticVersion.compareStatus("v1.2.1.h56-build.64", "1.2.1.h56-build.63", allowPrerelease = true)
        )
        assertEquals(
            VersionComparisonStatus.INVALID_VERSION,
            SemanticVersion.compareStatus("v1.2.1.h56-build.64", "1.2.1.h56-build.63", allowPrerelease = false)
        )
        assertEquals(
            VersionComparisonStatus.ALREADY_UPDATED,
            SemanticVersion.compareStatus("v1.2.1", "1.2.1")
        )
        assertEquals(
            VersionComparisonStatus.ALREADY_UPDATED,
            SemanticVersion.compareStatus("1.2", "v1.2.0")
        )
        assertEquals(
            VersionComparisonStatus.INSTALLED_NEWER,
            SemanticVersion.compareStatus("v1.2.0", "1.3.0")
        )
        assertEquals(
            VersionComparisonStatus.INSTALLED_NEWER,
            SemanticVersion.compareStatus("v1.2.0", "1.2.1.h56")
        )
        assertEquals(
            VersionComparisonStatus.INVALID_VERSION,
            SemanticVersion.compareStatus("release-next", "1.2.1")
        )
        assertEquals(
            VersionComparisonStatus.INVALID_VERSION,
            SemanticVersion.compareStatus("v1.2.1", "bad-local")
        )
    }
}
