package com.instaflow.hasyim56.update

import com.instaflow.hasyim56.core.update.AppRepositoryMetadata
import com.instaflow.hasyim56.core.update.GitHubUpdateChecker
import com.instaflow.hasyim56.core.update.InMemoryUpdateCacheStore
import com.instaflow.hasyim56.core.update.UpdateCheckResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GitHubUpdateCheckerTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testMetadata(
        currentVersion: String = "1.0.0",
        allowPrerelease: Boolean = false
    ) = AppRepositoryMetadata(
        owner = "example-owner",
        repoName = "example-repo",
        repoUrl = "https://github.com/example-owner/example-repo",
        buildConfigPath = "android-app/app/build.gradle.kts",
        workflowDir = ".github/workflows",
        currentVersionName = currentVersion,
        currentVersionCode = 1,
        allowPrerelease = allowPrerelease,
        apiBaseUrl = server.url("/").toString()
    )

    @Test
    fun `detects newer stable release and extracts APK asset and summary`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("ETag", "\"etag-123\"")
                .setBody(
                    """
                    {
                      "tag_name": "v1.2.0",
                      "name": "Stability Release",
                      "body": "## Highlights\n[![dl](https://img.shields.io/badge/x)]\n- Faster extraction\n- Fixed theme bug\n- SHA-256: abcdef",
                      "draft": false,
                      "prerelease": false,
                      "published_at": "2026-12-20T10:00:00Z",
                      "html_url": "https://github.com/example-owner/example-repo/releases/tag/v1.2.0",
                      "assets": [
                        {
                          "name": "debug.apk",
                          "size": 12582912,
                          "content_type": "application/vnd.android.package-archive",
                          "browser_download_url": "https://github.com/example-owner/example-repo/releases/download/v1.2.0/debug.apk"
                        },
                        {
                          "name": "checksums.txt",
                          "size": 128,
                          "content_type": "text/plain",
                          "browser_download_url": "https://github.com/example-owner/example-repo/releases/download/v1.2.0/checksums.txt"
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )

        val cache = InMemoryUpdateCacheStore()
        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.0.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = cache
        )

        val result = checker.checkForUpdate(force = false)
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val avail = result as UpdateCheckResult.UpdateAvailable
        assertEquals("v1.2.0", avail.release.displayTag)
        assertEquals("Stability Release", avail.release.title)
        assertEquals("Faster extraction · Fixed theme bug", avail.release.description)
        assertEquals(1, avail.release.assets.size)
        assertEquals("debug.apk", avail.release.assets.first().name)
        assertFalse(avail.fromCache)
    }

    @Test
    fun `returns up to date when remote matches or is lower`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"1.0.0","name":"Current","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/1.0.0"}""")
        )
        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.0.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore()
        )
        val same = checker.checkForUpdate(force = true)
        assertTrue(same is UpdateCheckResult.UpToDate)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"v0.9.5","name":"Older","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v0.9.5"}""")
        )
        val lower = checker.checkForUpdate(force = true)
        assertTrue(lower is UpdateCheckResult.UpToDate)
    }

    @Test
    fun `falls back from latest prerelease to releases list for stable channel`() = runTest {
        // /releases/latest returns a CI prerelease build tag
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"v1.1.0-build.42","name":"CI Build","draft":false,"prerelease":true}""")
        )
        // Fallback /releases returns a valid stable release v1.0.5
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    [
                      {"tag_name":"v1.1.0-build.42","name":"CI Build","draft":false,"prerelease":true},
                      {"tag_name":"v1.0.5","name":"Patch Release","body":"Bug fixes","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.0.5"}
                    ]
                    """.trimIndent()
                )
        )

        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.0.0", allowPrerelease = false),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore()
        )
        val res = checker.checkForUpdate(force = true)
        assertTrue(res is UpdateCheckResult.UpdateAvailable)
        assertEquals("v1.0.5", (res as UpdateCheckResult.UpdateAvailable).release.displayTag)
    }

    @Test
    fun `falls back to tags when releases endpoints return 404`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""[{"name":"v1.2.0"},{"name":"v1.10.0"},{"name":"nightly"}]""")
        )

        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.9.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore()
        )
        val res = checker.checkForUpdate(force = true)
        assertTrue(res is UpdateCheckResult.UpdateAvailable)
        val avail = res as UpdateCheckResult.UpdateAvailable
        assertEquals("v1.10.0", avail.release.displayTag)
        assertEquals("tag", avail.release.source)
    }

    @Test
    fun `uses TTL cache and ETag 304 without discarding release`() = runTest {
        var now = 1_000_000L
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("ETag", "\"v2-etag\"")
                .setBody("""{"tag_name":"v2.0.0","name":"Major","body":"New engine","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v2.0.0"}""")
        )
        server.enqueue(MockResponse().setResponseCode(304))

        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.0.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore(),
            checkIntervalMs = 60_000L,
            clockMs = { now }
        )

        val first = checker.checkForUpdate(force = false)
        assertTrue(first is UpdateCheckResult.UpdateAvailable)
        assertFalse((first as UpdateCheckResult.UpdateAvailable).fromCache)
        assertEquals(1, server.requestCount)

        // Within TTL: serves cache without hitting network
        now += 10_000L
        val cached = checker.checkForUpdate(force = false)
        assertTrue(cached is UpdateCheckResult.UpdateAvailable)
        assertTrue((cached as UpdateCheckResult.UpdateAvailable).fromCache)
        assertEquals(1, server.requestCount)

        // After TTL expires: sends If-None-Match and receives 304
        now += 60_000L
        val revalidated = checker.checkForUpdate(force = false)
        assertTrue(revalidated is UpdateCheckResult.UpdateAvailable)
        assertEquals(2, server.requestCount)
        val req2 = server.takeRequest()
        req2.toString() // discard first
        val actualReq2 = server.takeRequest()
        assertEquals("\"v2-etag\"", actualReq2.getHeader("If-None-Match"))
    }

    @Test
    fun `handles rate limit 403 and backs off gracefully`() = runTest {
        val now = 2_000_000L
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setHeader("X-RateLimit-Remaining", "0")
                .setHeader("Retry-After", "120")
        )
        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.0.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore(),
            clockMs = { now }
        )

        val first = checker.checkForUpdate(force = true)
        assertTrue(first is UpdateCheckResult.Unavailable)
        assertTrue((first as UpdateCheckResult.Unavailable).rateLimited)
        assertEquals(1, server.requestCount)

        // Subsequent call during backoff window must not hit GitHub again
        val second = checker.checkForUpdate(force = true)
        assertTrue(second is UpdateCheckResult.Unavailable)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `handles unconfigured repository metadata safely`() = runTest {
        val unconfigured = testMetadata().copy(owner = "", repoName = "", repoUrl = "")
        val checker = GitHubUpdateChecker(
            metadata = unconfigured,
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore()
        )
        val res = checker.checkForUpdate(force = true)
        assertTrue(res is UpdateCheckResult.Unavailable)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `never reports up to date when only prerelease builds exist on stable channel`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"v1.2.0-build.58","name":"InstaFlow v1.2.0-build.58","draft":false,"prerelease":false}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""[{"tag_name":"v1.2.0-build.58","draft":false,"prerelease":false}]""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""[{"name":"v1.2.0-build.58"}]""")
        )

        val cache = InMemoryUpdateCacheStore()
        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.0", allowPrerelease = false),
            baseHttpClient = OkHttpClient(),
            cacheStore = cache,
            retryDelayMs = 0L
        )
        val res = checker.checkForUpdate(force = true)
        assertTrue(res is UpdateCheckResult.Unavailable)
        assertEquals(null, cache.loadSnapshot("example-owner/example-repo"))
    }

    @Test
    fun `never reports up to date from empty tags or malformed JSON responses`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("not-json"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))

        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore(),
            retryDelayMs = 0L
        )
        val res = checker.checkForUpdate(force = true)
        assertTrue(res is UpdateCheckResult.Unavailable)
    }

    @Test
    fun `never returns up to date on failure even when older or equal release is cached`() = runTest {
        var now = 1_000_000L
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("ETag", "\"etag-120\"")
                .setBody("""{"tag_name":"v1.2.0","name":"Current","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.2.0"}""")
        )
        server.enqueue(MockResponse().setResponseCode(500))

        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore(),
            checkIntervalMs = 60_000L,
            clockMs = { now },
            retryDelayMs = 0L
        )
        assertTrue(checker.checkForUpdate(force = false) is UpdateCheckResult.UpToDate)

        now += 70_000L
        val afterError = checker.checkForUpdate(force = true)
        assertTrue(afterError is UpdateCheckResult.Unavailable)
    }

    @Test
    fun `force check bypasses cache and ETag to detect newly published release`() = runTest {
        var now = 1_000_000L
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("ETag", "\"etag-old\"")
                .setBody("""{"tag_name":"v1.2.0","name":"Current","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.2.0"}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("ETag", "\"etag-new\"")
                .setBody("""{"tag_name":"v1.3.0","name":"New Release","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.3.0"}""")
        )

        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore(),
            checkIntervalMs = 60_000L,
            clockMs = { now },
            retryDelayMs = 0L
        )
        assertTrue(checker.checkForUpdate(force = false) is UpdateCheckResult.UpToDate)

        now += 1_000L
        val forced = checker.checkForUpdate(force = true)
        assertTrue(forced is UpdateCheckResult.UpdateAvailable)
        assertEquals("v1.3.0", (forced as UpdateCheckResult.UpdateAvailable).release.displayTag)

        server.takeRequest() // discard first
        val secondReq = server.takeRequest()
        assertEquals(null, secondReq.getHeader("If-None-Match"))
    }

    @Test
    fun `bypasses poisoned null snapshot inside TTL and does not reuse fallback ETag`() = runTest {
        val now = 5_000_000L
        val cache = InMemoryUpdateCacheStore()
        cache.saveSnapshot(
            com.instaflow.hasyim56.core.update.CachedUpdateSnapshot(
                repositoryFullName = "example-owner/example-repo",
                checkedAtEpochMs = now - 1_000L,
                etag = "\"tags-etag\"",
                release = null
            )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"v1.4.0","name":"Stable","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.4.0"}""")
        )

        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = cache,
            checkIntervalMs = 60_000L,
            clockMs = { now },
            retryDelayMs = 0L
        )
        val res = checker.checkForUpdate(force = false)
        assertTrue(res is UpdateCheckResult.UpdateAvailable)
        assertEquals("v1.4.0", (res as UpdateCheckResult.UpdateAvailable).release.displayTag)
        val req = server.takeRequest()
        assertEquals(null, req.getHeader("If-None-Match"))
    }

    @Test
    fun `paginates releases list when page 1 only contains prereleases`() = runTest {
        val page1Items = (1..30).joinToString(",") { i ->
            """{"tag_name":"v1.2.0-build.$i","draft":false,"prerelease":false}"""
        }
        val page2Url = server.url("/repos/example-owner/example-repo/releases?per_page=30&page=2").toString()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"v1.2.0-build.30","draft":false,"prerelease":false}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Link", "<$page2Url>; rel=\"next\"")
                .setBody("[$page1Items]")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""[{"tag_name":"v1.3.0","name":"Major Stable","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.3.0"}]""")
        )

        val cache = InMemoryUpdateCacheStore()
        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.0", allowPrerelease = false),
            baseHttpClient = OkHttpClient(),
            cacheStore = cache,
            retryDelayMs = 0L
        )
        val res = checker.checkForUpdate(force = true)
        assertTrue(res is UpdateCheckResult.UpdateAvailable)
        assertEquals("v1.3.0", (res as UpdateCheckResult.UpdateAvailable).release.displayTag)
        assertEquals(null, cache.loadSnapshot("example-owner/example-repo")?.etag)
    }

    @Test
    fun `retries once on transient 503 error and succeeds`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"v1.2.5","name":"Patch","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.2.5"}""")
        )

        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore(),
            retryDelayMs = 0L
        )
        val res = checker.checkForUpdate(force = true)
        assertTrue(res is UpdateCheckResult.UpdateAvailable)
        assertEquals("v1.2.5", (res as UpdateCheckResult.UpdateAvailable).release.displayTag)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `handles disconnected network cleanly as unavailable`() = runTest {
        server.shutdown()
        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore(),
            retryDelayMs = 0L
        )
        val res = checker.checkForUpdate(force = true)
        assertTrue(res is UpdateCheckResult.Unavailable)
    }

    @Test
    fun `distinguishes equal version from local newer version via isLocalNewer`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"v1.2.0","name":"Same","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.2.0"}""")
        )
        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore()
        )
        val equal = checker.checkForUpdate(force = true) as UpdateCheckResult.UpToDate
        assertFalse(equal.isLocalNewer)
        assertEquals("v1.2.0", equal.latestVersion)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"v1.1.0","name":"Older","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.1.0"}""")
        )
        val localNewer = checker.checkForUpdate(force = true) as UpdateCheckResult.UpToDate
        assertTrue(localNewer.isLocalNewer)
        assertEquals("v1.1.0", localNewer.latestVersion)
    }

    @Test
    fun `preserves full sanitized releaseNotesMarkdown while keeping summary description and apkAsset`() = runTest {
        val rawBody = "<!-- comment -->\r\n## Changes\r\n- **Faster** downloads\r\n- Fixed `cacheDir`\r\n\r\n```kotlin\r\nval ok = true\r\n```"
        val jsonBody = rawBody.replace("\r", "\\r").replace("\n", "\\n")
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v2",
                      "name": "Major v2",
                      "body": "$jsonBody",
                      "draft": false,
                      "prerelease": false,
                      "published_at": "2026-12-30T12:00:00Z",
                      "html_url": "https://github.com/example-owner/example-repo/releases/tag/v2",
                      "assets": [
                        {
                          "name": "InstaFlow-v2.0.0.apk",
                          "size": 20971520,
                          "content_type": "application/vnd.android.package-archive",
                          "browser_download_url": "https://github.com/example-owner/example-repo/releases/download/v2/InstaFlow-v2.0.0.apk"
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )
        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.1.h56"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore()
        )
        val res = checker.checkForUpdate(force = true) as UpdateCheckResult.UpdateAvailable
        assertEquals("v2.0.0", res.release.displayTag)
        assertEquals("Faster downloads · Fixed cacheDir", res.release.description)
        val md = res.release.releaseNotesMarkdown ?: ""
        assertFalse(md.contains("<!-- comment -->"))
        assertFalse(md.contains("\r"))
        assertTrue(md.contains("## Changes"))
        assertTrue(md.contains("```kotlin"))
        assertEquals("InstaFlow-v2.0.0.apk", res.release.apkAsset?.name)
    }

    @Test
    fun `returns unavailable when remote release tag is invalid SemVer`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"release-2026","name":"Invalid","draft":false,"prerelease":false}""")
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))

        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore(),
            retryDelayMs = 0L
        )
        val res = checker.checkForUpdate(force = true)
        assertTrue(res is UpdateCheckResult.Unavailable)
    }

    @Test
    fun `compares CI build suffix against currentVersionCode when allowPrerelease is true`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"v1.2.1.h56-build.15","name":"CI Build 15","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.2.1.h56-build.15"}""")
        )
        val newerBuildChecker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.1.h56", allowPrerelease = true).copy(currentVersionCode = 10),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore()
        )
        val newer = newerBuildChecker.checkForUpdate(force = true)
        assertTrue(newer is UpdateCheckResult.UpdateAvailable)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"v1.2.1.h56-build.10","name":"CI Build 10","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.2.1.h56-build.10"}""")
        )
        val sameBuildChecker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.1.h56", allowPrerelease = true).copy(currentVersionCode = 10),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore()
        )
        val same = sameBuildChecker.checkForUpdate(force = true)
        assertTrue(same is UpdateCheckResult.UpToDate)
        assertFalse((same as UpdateCheckResult.UpToDate).isLocalNewer)
    }

    @Test
    fun `invalidates cached snapshot when currentVersionCode changes`() = runTest {
        val now = 2_000_000L
        val cache = InMemoryUpdateCacheStore()
        cache.saveSnapshot(
            com.instaflow.hasyim56.core.update.CachedUpdateSnapshot(
                repositoryFullName = "example-owner/example-repo",
                checkedAtEpochMs = now - 1_000L,
                allowPrerelease = true,
                checkedVersionName = "1.2.1.h56",
                checkedVersionCode = 10,
                release = com.instaflow.hasyim56.core.update.UpdateReleaseInfo(
                    tagName = "v1.2.1.h56-build.12",
                    normalizedVersion = "1.2.1-build.12",
                    displayTag = "v1.2.1-build.12",
                    title = "Build 12",
                    description = "Cached",
                    publishedAt = null,
                    htmlUrl = "https://github.com/example-owner/example-repo/releases/tag/v1.2.1.h56-build.12"
                )
            )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"tag_name":"v1.2.1.h56-build.12","name":"Build 12","draft":false,"prerelease":false,"html_url":"https://github.com/example-owner/example-repo/releases/tag/v1.2.1.h56-build.12"}""")
        )
        val checker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.2.1.h56", allowPrerelease = true).copy(currentVersionCode = 12),
            baseHttpClient = OkHttpClient(),
            cacheStore = cache,
            checkIntervalMs = 60_000L,
            clockMs = { now }
        )
        val res = checker.checkForUpdate(force = false)
        assertTrue(res is UpdateCheckResult.UpToDate)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `classifies unconfigured, parse error, and HTTP error kinds accurately`() = runTest {
        val unconfigured = GitHubUpdateChecker(
            metadata = testMetadata().copy(owner = "", repoName = "", repoUrl = ""),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore()
        )
        val unconfRes = unconfigured.checkForUpdate(force = true) as UpdateCheckResult.Unavailable
        assertEquals(com.instaflow.hasyim56.core.update.UpdateErrorKind.REPO_UNCONFIGURED, unconfRes.errorKind)

        server.enqueue(MockResponse().setResponseCode(500))
        val httpChecker = GitHubUpdateChecker(
            metadata = testMetadata(currentVersion = "1.0.0"),
            baseHttpClient = OkHttpClient(),
            cacheStore = InMemoryUpdateCacheStore(),
            retryDelayMs = 0L
        )
        val httpRes = httpChecker.checkForUpdate(force = true) as UpdateCheckResult.Unavailable
        assertEquals(com.instaflow.hasyim56.core.update.UpdateErrorKind.HTTP_ERROR, httpRes.errorKind)
    }

    @Test
    fun `selectApkForAbis picks matching split APK and falls back to universal`() = runTest {
        val release = com.instaflow.hasyim56.core.update.UpdateReleaseInfo(
            tagName = "v1.2.2",
            normalizedVersion = "1.2.2",
            displayTag = "v1.2.2",
            title = "Split Release",
            description = "ABI split APKs",
            publishedAt = null,
            htmlUrl = "https://github.com/example-owner/example-repo/releases/tag/v1.2.2",
            assets = listOf(
                com.instaflow.hasyim56.core.update.UpdateAssetInfo("instaflow_arm64_release.apk", "https://example.com/arm64.apk"),
                com.instaflow.hasyim56.core.update.UpdateAssetInfo("instaflow_arm32_release.apk", "https://example.com/arm32.apk"),
                com.instaflow.hasyim56.core.update.UpdateAssetInfo("instaflow_x86_64_release.apk", "https://example.com/x86_64.apk"),
                com.instaflow.hasyim56.core.update.UpdateAssetInfo("instaflow_universal_release.apk", "https://example.com/universal.apk")
            )
        )
        assertEquals("instaflow_arm64_release.apk", release.selectApkForAbis(listOf("arm64-v8a", "armeabi-v7a"))?.name)
        assertEquals("instaflow_arm32_release.apk", release.selectApkForAbis(listOf("armeabi-v7a"))?.name)
        assertEquals("instaflow_x86_64_release.apk", release.selectApkForAbis(listOf("x86_64"))?.name)
        assertEquals("instaflow_universal_release.apk", release.selectApkForAbis(listOf("mips"))?.name)
    }
}


