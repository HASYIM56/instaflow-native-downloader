package com.instaflow.hasyim56.subtitle

import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrBundleManager
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrDownloadProgress
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

class TinyAsrBundleManagerTest {

    private lateinit var tempDir: File
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "tinyasr_bundle_test_${System.nanoTime()}").apply {
            mkdirs()
        }
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
        tempDir.deleteRecursively()
    }

    private fun gzipBytes(raw: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(raw) }
        return baos.toByteArray()
    }

    private fun testArtifact(
        id: String = "id-ms",
        name: String = "id-ms.tzf",
        archiveLen: Long = 64L,
        minExtracted: Long = 32L,
        sha256: String? = null
    ) = TinyAsrSpec.ArtifactSpec(
        id = id,
        remotePath = "models/$name.gz",
        archiveFileName = "$name.gz",
        extractedFileName = name,
        approxArchiveSizeBytes = archiveLen,
        minExtractedSizeBytes = minExtracted,
        optionalSha256 = sha256,
        description = "test artifact $id"
    )

    @Test
    fun `downloads, verifies gzip, promotes manifest atomically, and reuses valid bundle`() = runTest {
        val raw = ByteArray(4_096) { (it % 251).toByte() }
        val gz = gzipBytes(raw)
        val art = testArtifact(archiveLen = gz.size.toLong(), minExtracted = 1_024L)
        val manager = TinyAsrBundleManager(
            bundleDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 512L * 1024L * 1024L },
            artifactsProvider = { listOf(art) },
            overrideUrlProvider = { server.url("/models/${it.archiveFileName}").toString() },
            baseRetryDelayMs = 10L,
            jitterProvider = { 0L }
        )

        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(gz)))
        val events = mutableListOf<TinyAsrDownloadProgress>()

        val first = manager.downloadBundle { events.add(it) }
        assertTrue(first.isSuccess)
        assertTrue(manager.isBundleReady())
        assertTrue(manager.manifestFile().isFile)
        assertEquals(raw.size.toLong(), manager.extractedFile(art).length())
        assertTrue(events.any { it.verifying })
        assertEquals(100, events.last().progressPercent)
        assertEquals(1, server.requestCount)

        // Reuse without any network calls
        val second = manager.downloadBundle()
        assertTrue(second.isSuccess)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `resumes truncated download using HTTP Range and If-Range headers`() = runTest {
        val raw = ByteArray(6_144) { (it * 7 % 253).toByte() }
        val gz = gzipBytes(raw)
        val split = gz.size / 2
        val art = testArtifact(archiveLen = gz.size.toLong(), minExtracted = 1_024L)
        val manager = TinyAsrBundleManager(
            bundleDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 512L * 1024L * 1024L },
            artifactsProvider = { listOf(art) },
            overrideUrlProvider = { server.url("/models/${it.archiveFileName}").toString() },
            maxRetries = 2,
            baseRetryDelayMs = 10L,
            jitterProvider = { 0L },
            useDedicatedTimeouts = false
        )

        // Set Content-Length AFTER setBody(...) because MockResponse.setBody overwrites it with buffer.size.
        // Use DISCONNECT_AT_END (not DISCONNECT_DURING_RESPONSE_BODY, which cuts the buffer in half to split / 2).
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("ETag", "\"etag-v1\"")
                .setBody(Buffer().write(gz, 0, split))
                .setHeader("Content-Length", gz.size.toString())
                .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END)
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("ETag", "\"etag-v1\"")
                .setHeader("Content-Range", "bytes $split-${gz.size - 1}/${gz.size}")
                .setBody(Buffer().write(gz, split, gz.size - split))
        )

        val events = mutableListOf<TinyAsrDownloadProgress>()
        val result = manager.downloadBundle { events.add(it) }
        assertTrue(result.isSuccess)
        assertTrue(manager.isBundleReady())
        assertEquals(2, server.requestCount)

        server.takeRequest() // initial
        val resumeReq = server.takeRequest()
        assertEquals("bytes=$split-", resumeReq.getHeader("Range"))
        assertEquals("\"etag-v1\"", resumeReq.getHeader("If-Range"))
        assertTrue(events.any { it.isResumed })
    }

    @Test
    fun `retries transient HTTP 503 with exponential backoff and succeeds`() = runTest {
        val raw = ByteArray(2_048) { 0x42 }
        val gz = gzipBytes(raw)
        val art = testArtifact(archiveLen = gz.size.toLong(), minExtracted = 512L)
        val manager = TinyAsrBundleManager(
            bundleDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 512L * 1024L * 1024L },
            artifactsProvider = { listOf(art) },
            overrideUrlProvider = { server.url("/models/${it.archiveFileName}").toString() },
            maxRetries = 3,
            baseRetryDelayMs = 5L,
            jitterProvider = { 0L }
        )

        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(502))
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(gz)))

        val events = mutableListOf<TinyAsrDownloadProgress>()
        val result = manager.downloadBundle { events.add(it) }
        assertTrue(result.isSuccess)
        assertEquals(3, server.requestCount)
        assertTrue(events.any { it.retryAttempt == 1 })
        assertTrue(events.any { it.retryAttempt == 2 })
    }

    @Test
    fun `rejects corrupt gzip header and leaves bundle not ready`() = runTest {
        val badBytes = "not-a-valid-gzip-archive-content-1234567890".toByteArray()
        val art = testArtifact(archiveLen = badBytes.size.toLong(), minExtracted = 10L)
        val manager = TinyAsrBundleManager(
            bundleDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 512L * 1024L * 1024L },
            artifactsProvider = { listOf(art) },
            overrideUrlProvider = { server.url("/models/${it.archiveFileName}").toString() },
            maxRetries = 0,
            baseRetryDelayMs = 5L,
            jitterProvider = { 0L }
        )

        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(badBytes)))
        val result = manager.downloadBundle()
        assertTrue(result.isFailure)
        assertFalse(manager.isBundleReady())
        assertFalse(manager.extractedFile(art).exists())
    }

    @Test
    fun `preflight blocks download when storage is insufficient`() = runTest {
        val art = testArtifact(archiveLen = 10_000_000L, minExtracted = 1_000_000L)
        val manager = TinyAsrBundleManager(
            bundleDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 1024L },
            artifactsProvider = { listOf(art) },
            overrideUrlProvider = { server.url("/models/${it.archiveFileName}").toString() }
        )

        val result = manager.downloadBundle()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("STORAGE_FULL") == true)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `duplicate concurrent downloads are serialized and hit network only once`() = runTest {
        val raw = ByteArray(2_048) { 0x33 }
        val gz = gzipBytes(raw)
        val art = testArtifact(archiveLen = gz.size.toLong(), minExtracted = 512L)
        val manager = TinyAsrBundleManager(
            bundleDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 512L * 1024L * 1024L },
            artifactsProvider = { listOf(art) },
            overrideUrlProvider = { server.url("/models/${it.archiveFileName}").toString() },
            baseRetryDelayMs = 5L,
            jitterProvider = { 0L }
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(gz))
                .setBodyDelay(100, TimeUnit.MILLISECONDS)
        )

        val d1 = async { manager.downloadBundle() }
        val d2 = async { manager.downloadBundle() }
        assertTrue(d1.await().isSuccess)
        assertTrue(d2.await().isSuccess)
        assertEquals(1, server.requestCount)
    }
}
