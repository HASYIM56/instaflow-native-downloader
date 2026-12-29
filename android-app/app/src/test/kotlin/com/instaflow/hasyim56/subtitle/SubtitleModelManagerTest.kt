package com.instaflow.hasyim56.subtitle

import com.instaflow.hasyim56.subtitle.model.ModelManager
import com.instaflow.hasyim56.subtitle.model.ModelState
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SubtitleModelManagerTest {

    private lateinit var tempDir: File
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "whisper_model_test_${System.nanoTime()}").apply {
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

    @Test
    fun `downloads model verifies SHA256 and reuses existing file without re-downloading`() = runTest {
        val payload = ByteArray(16_384) { (it % 251).toByte() }
        val expectedSha = sha256Hex(payload)
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            totalDeviceRamMbProvider = { 3072 },
            availableStorageBytesProvider = { 1024L * 1024L * 1024L },
            expectedSizeProvider = { payload.size.toLong() },
            expectedShaProvider = { expectedSha }
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
        )

        val progressStates = mutableListOf<ModelState>()
        val result = manager.downloadModel(
            model = WhisperModelId.BASE,
            overrideUrl = server.url("/ggml-base.bin").toString()
        ) { status ->
            progressStates.add(status.state)
        }

        assertTrue(result.isSuccess)
        val downloadedFile = result.getOrNull()
        assertNotNull(downloadedFile)
        assertTrue(downloadedFile!!.exists())
        assertEquals(payload.size.toLong(), downloadedFile.length())
        assertFalse(File(tempDir, "${WhisperModelId.BASE.fileName}.part").exists())
        assertTrue(progressStates.contains(ModelState.DOWNLOADING))
        assertTrue(progressStates.contains(ModelState.VERIFYING))
        assertEquals(ModelState.READY, manager.statuses.value[WhisperModelId.BASE]?.state)
        assertEquals(1, server.requestCount)

        // Calling download again should reuse the verified file with 0 additional HTTP requests
        val second = manager.downloadModel(
            model = WhisperModelId.BASE,
            overrideUrl = server.url("/ggml-base.bin").toString()
        )
        assertTrue(second.isSuccess)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `rejects corrupted SHA256 payload and cleans temporary part file`() = runTest {
        val payload = ByteArray(8_192) { 0x2A }
        val wrongSha = "0".repeat(64)
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 1024L * 1024L * 1024L },
            expectedSizeProvider = { payload.size.toLong() },
            expectedShaProvider = { wrongSha }
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
        )

        val res = manager.downloadModel(
            model = WhisperModelId.TINY,
            overrideUrl = server.url("/ggml-tiny.bin").toString()
        )

        assertTrue(res.isFailure)
        assertFalse(manager.modelFile(WhisperModelId.TINY).exists())
        assertFalse(File(tempDir, "${WhisperModelId.TINY.fileName}.part").exists())
        assertEquals(ModelState.ERROR, manager.statuses.value[WhisperModelId.TINY]?.state)
        assertNull(manager.getVerifiedModelFile(WhisperModelId.TINY))
    }

    @Test
    fun `detects tampered model on disk during hash verification`() = runTest {
        val valid = "valid-model-content".toByteArray()
        val expectedSha = sha256Hex(valid)
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            expectedSizeProvider = { valid.size.toLong() },
            expectedShaProvider = { expectedSha }
        )
        val file = manager.modelFile(WhisperModelId.TINY_EN)
        file.writeBytes("XXXXX-model-content".toByteArray()) // Same byte length, different SHA-256

        val status = manager.refreshStatus(WhisperModelId.TINY_EN, verifyHash = true)
        assertEquals(ModelState.CORRUPTED, status.state)
        assertNull(manager.getVerifiedModelFile(WhisperModelId.TINY_EN))
    }

    @Test
    fun `fails early when device storage is insufficient`() = runTest {
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 5L * 1024L * 1024L } // Only 5 MB free
        )

        val res = manager.downloadModel(
            model = WhisperModelId.SMALL,
            overrideUrl = server.url("/ggml-small.bin").toString()
        )

        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message?.contains("STORAGE_FULL") == true)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `cancelling model download aborts request and removes partial file`() = runTest {
        val chunk = ByteArray(1024 * 64) { 0x11 }
        val expectedSha = sha256Hex(chunk)
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 1024L * 1024L * 1024L },
            expectedSizeProvider = { chunk.size.toLong() },
            expectedShaProvider = { expectedSha }
        )

        // Drip response slowly so cancel can interrupt cleanly
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(chunk))
                .throttleBody(1024, 250, TimeUnit.MILLISECONDS)
        )

        val startedLatch = CountDownLatch(1)
        val deferred = async {
            manager.downloadModel(
                model = WhisperModelId.BASE,
                overrideUrl = server.url("/slow-base.bin").toString()
            ) { status ->
                if (status.state == ModelState.DOWNLOADING) {
                    startedLatch.countDown()
                }
            }
        }
        withContext(Dispatchers.IO) {
            assertTrue("Download did not enter DOWNLOADING state in time", startedLatch.await(5, TimeUnit.SECONDS))
        }
        manager.cancelDownload(WhisperModelId.BASE)

        val res = deferred.await()
        assertTrue(res.isFailure)
        assertFalse(manager.modelFile(WhisperModelId.BASE).exists())
        assertFalse(File(tempDir, "${WhisperModelId.BASE.fileName}.part").exists())
    }

    @Test
    fun `deleteModel removes ready model and resets storage usage`() = runTest {
        val payload = ByteArray(4096) { 0x7F }
        val sha = sha256Hex(payload)
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            expectedSizeProvider = { payload.size.toLong() },
            expectedShaProvider = { sha }
        )
        manager.modelFile(WhisperModelId.TINY).writeBytes(payload)
        assertEquals(ModelState.READY, manager.refreshStatus(WhisperModelId.TINY, verifyHash = true).state)
        assertEquals(payload.size.toLong(), manager.getStorageUsageBytes())

        assertTrue(manager.deleteModel(WhisperModelId.TINY))
        assertEquals(ModelState.NOT_DOWNLOADED, manager.statuses.value[WhisperModelId.TINY]?.state)
        assertEquals(0L, manager.getStorageUsageBytes())
    }

    @Test
    fun `recommendModelForDevice adapts to RAM thresholds`() {
        val lowRam = ModelManager(tempDir, client, totalDeviceRamMbProvider = { 1800 })
        val midRam = ModelManager(tempDir, client, totalDeviceRamMbProvider = { 3200 })

        assertEquals(WhisperModelId.TINY, lowRam.recommendModelForDevice(multilingualOnly = true))
        assertEquals(WhisperModelId.TINY_EN, lowRam.recommendModelForDevice(multilingualOnly = false))
        assertEquals(WhisperModelId.BASE, midRam.recommendModelForDevice(multilingualOnly = true))
        assertEquals(WhisperModelId.BASE_EN, midRam.recommendModelForDevice(multilingualOnly = false))
    }

    @Test
    fun `follows HTTP redirects and completes verification`() = runTest {
        val payload = ByteArray(12_288) { (it % 199).toByte() }
        val expectedSha = sha256Hex(payload)
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 1024L * 1024L * 1024L },
            expectedSizeProvider = { payload.size.toLong() },
            expectedShaProvider = { expectedSha },
            baseRetryDelayMs = 10L,
            jitterProvider = { 0L }
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", server.url("/cdn/ggml-base.bin").toString())
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-redirect-1\"")
                .setBody(Buffer().write(payload))
        )

        val res = manager.downloadModel(
            model = WhisperModelId.BASE,
            overrideUrl = server.url("/resolve/main/ggml-base.bin").toString()
        )
        assertTrue(res.isSuccess)
        assertEquals(2, server.requestCount)
        assertEquals(ModelState.READY, manager.statuses.value[WhisperModelId.BASE]?.state)
    }

    @Test
    fun `retries transient server 503 failure with backoff and succeeds`() = runTest {
        val payload = ByteArray(10_240) { (it % 127).toByte() }
        val expectedSha = sha256Hex(payload)
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 1024L * 1024L * 1024L },
            expectedSizeProvider = { payload.size.toLong() },
            expectedShaProvider = { expectedSha },
            maxRetries = 3,
            baseRetryDelayMs = 10L,
            maxRetryDelayMs = 50L,
            jitterProvider = { 0L }
        )

        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(502))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
        )

        val retryAttemptsSeen = mutableListOf<Int>()
        val res = manager.downloadModel(
            model = WhisperModelId.TINY,
            overrideUrl = server.url("/ggml-tiny.bin").toString()
        ) { status ->
            if (status.retryAttempt > 0) retryAttemptsSeen.add(status.retryAttempt)
        }

        assertTrue(res.isSuccess)
        assertEquals(3, server.requestCount)
        assertTrue(retryAttemptsSeen.contains(1))
        assertTrue(retryAttemptsSeen.contains(2))
        assertEquals(ModelState.READY, manager.statuses.value[WhisperModelId.TINY]?.state)
    }

    @Test
    fun `resumes truncated download using HTTP Range and If-Range headers`() = runTest {
        val payload = ByteArray(20_000) { (it % 251).toByte() }
        val splitPoint = 8_000
        val expectedSha = sha256Hex(payload)
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 1024L * 1024L * 1024L },
            expectedSizeProvider = { payload.size.toLong() },
            expectedShaProvider = { expectedSha },
            maxRetries = 2,
            baseRetryDelayMs = 10L,
            jitterProvider = { 0L }
        )

        // First response declares full Content-Length but sends only prefix bytes (disconnect mid-stream).
        // Set Content-Length AFTER setBody(...) because MockResponse.setBody overwrites Content-Length with buffer.size.
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-v1\"")
                .setBody(Buffer().write(payload, 0, splitPoint))
                .setHeader("Content-Length", payload.size.toString())
                .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END)
        )
        // Second response serves remaining bytes via HTTP 206 Partial Content
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("ETag", "\"etag-v1\"")
                .addHeader("Content-Range", "bytes $splitPoint-${payload.size - 1}/${payload.size}")
                .setBody(Buffer().write(payload, splitPoint, payload.size - splitPoint))
        )

        val sawResumedState = mutableListOf<Boolean>()
        val res = manager.downloadModel(
            model = WhisperModelId.BASE,
            overrideUrl = server.url("/ggml-base.bin").toString()
        ) { status ->
            if (status.isResumed) sawResumedState.add(true)
        }

        assertTrue(res.isSuccess)
        assertEquals(2, server.requestCount)
        server.takeRequest() // initial GET
        val resumeReq = server.takeRequest()
        assertEquals("bytes=$splitPoint-", resumeReq.getHeader("Range"))
        assertEquals("\"etag-v1\"", resumeReq.getHeader("If-Range"))
        assertTrue(sawResumedState.isNotEmpty())
        assertEquals(payload.size.toLong(), res.getOrNull()?.length())
        assertFalse(File(tempDir, "${WhisperModelId.BASE.fileName}.part").exists())
        assertFalse(File(tempDir, "${WhisperModelId.BASE.fileName}.part.meta").exists())
    }

    @Test
    fun `restarts cleanly when server ignores Range and returns 200 OK`() = runTest {
        val payload = ByteArray(16_000) { (it % 211).toByte() }
        val expectedSha = sha256Hex(payload)
        val url = server.url("/ggml-base.bin").toString()
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 1024L * 1024L * 1024L },
            expectedSizeProvider = { payload.size.toLong() },
            expectedShaProvider = { expectedSha },
            maxRetries = 1,
            baseRetryDelayMs = 10L,
            jitterProvider = { 0L }
        )

        // Seed partial file + matching sidecar metadata
        File(tempDir, "${WhisperModelId.BASE.fileName}.part").writeBytes(payload.copyOfRange(0, 4000))
        File(tempDir, "${WhisperModelId.BASE.fileName}.part.meta").writeText(
            "url=$url\netag=\"old-etag\"\ntotalBytes=${payload.size}\n"
        )

        // Server rejects Range / returns full 200 OK
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"new-etag\"")
                .setBody(Buffer().write(payload))
        )

        val res = manager.downloadModel(WhisperModelId.BASE, overrideUrl = url)
        assertTrue(res.isSuccess)
        assertEquals(payload.size.toLong(), res.getOrNull()?.length())
        assertEquals(expectedSha, sha256Hex(res.getOrNull()!!.readBytes()))
    }

    @Test
    fun `handles HTTP 416 when partial file already has full valid payload`() = runTest {
        val payload = ByteArray(8_192) { (it % 97).toByte() }
        val expectedSha = sha256Hex(payload)
        val url = server.url("/ggml-tiny.bin").toString()
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 1024L * 1024L * 1024L },
            expectedSizeProvider = { payload.size.toLong() },
            expectedShaProvider = { expectedSha }
        )

        // Pre-seed full .part file with matching .part.meta (simulating crash right before promotion)
        File(tempDir, "${WhisperModelId.TINY.fileName}.part").writeBytes(payload)
        File(tempDir, "${WhisperModelId.TINY.fileName}.part.meta").writeText(
            "url=$url\ntotalBytes=${payload.size}\n"
        )

        val res = manager.downloadModel(WhisperModelId.TINY, overrideUrl = url)
        assertTrue(res.isSuccess)
        assertEquals(0, server.requestCount)
        assertTrue(manager.modelFile(WhisperModelId.TINY).isFile)
        assertFalse(File(tempDir, "${WhisperModelId.TINY.fileName}.part").exists())
        assertFalse(File(tempDir, "${WhisperModelId.TINY.fileName}.part.meta").exists())
    }

    @Test
    fun `restarts cleanly on corrupt resumed partial file and succeeds`() = runTest {
        val payload = ByteArray(10_000) { (it % 151).toByte() }
        val expectedSha = sha256Hex(payload)
        val url = server.url("/ggml-base.bin").toString()
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 1024L * 1024L * 1024L },
            expectedSizeProvider = { payload.size.toLong() },
            expectedShaProvider = { expectedSha },
            maxRetries = 1,
            baseRetryDelayMs = 10L,
            jitterProvider = { 0L }
        )

        // Pre-seed corrupted prefix in .part
        val corruptPrefix = ByteArray(4_000) { 0x55 }
        File(tempDir, "${WhisperModelId.BASE.fileName}.part").writeBytes(corruptPrefix)
        File(tempDir, "${WhisperModelId.BASE.fileName}.part.meta").writeText(
            "url=$url\netag=\"etag-corrupt\"\ntotalBytes=${payload.size}\n"
        )

        // First response appends rest via 206 -> full SHA fails -> clean restart from 0
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("ETag", "\"etag-corrupt\"")
                .addHeader("Content-Range", "bytes 4000-${payload.size - 1}/${payload.size}")
                .setBody(Buffer().write(payload, 4000, payload.size - 4000))
        )
        // Second response sends clean full 200 payload
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-corrupt\"")
                .setBody(Buffer().write(payload))
        )

        val res = manager.downloadModel(WhisperModelId.BASE, overrideUrl = url)
        assertTrue(res.isSuccess)
        assertEquals(2, server.requestCount)
        assertEquals(expectedSha, sha256Hex(res.getOrNull()!!.readBytes()))
    }

    @Test
    fun `retries on socket timeout using custom test timeouts`() = runTest {
        val payload = ByteArray(4_096) { 0x33 }
        val expectedSha = sha256Hex(payload)
        val fastTimeoutClient = OkHttpClient.Builder()
            .connectTimeout(1, TimeUnit.SECONDS)
            .readTimeout(250, TimeUnit.MILLISECONDS)
            .build()
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = fastTimeoutClient,
            availableStorageBytesProvider = { 1024L * 1024L * 1024L },
            expectedSizeProvider = { payload.size.toLong() },
            expectedShaProvider = { expectedSha },
            maxRetries = 2,
            baseRetryDelayMs = 10L,
            jitterProvider = { 0L },
            useDedicatedTimeouts = false
        )

        // First response stalls past 250ms readTimeout
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
                .setHeadersDelay(600, TimeUnit.MILLISECONDS)
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
        )

        val res = manager.downloadModel(
            model = WhisperModelId.TINY_EN,
            overrideUrl = server.url("/ggml-tiny.en.bin").toString()
        )
        assertTrue(res.isSuccess)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `reports transfer speed and eta during slow download`() = runTest {
        val payload = ByteArray(32_768) { 0x42 }
        val expectedSha = sha256Hex(payload)
        val manager = ModelManager(
            modelsDir = tempDir,
            okHttpClient = client,
            availableStorageBytesProvider = { 1024L * 1024L * 1024L },
            expectedSizeProvider = { payload.size.toLong() },
            expectedShaProvider = { expectedSha }
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
                .throttleBody(4_096, 150, TimeUnit.MILLISECONDS)
        )

        var maxSpeed = 0L
        var sawEta = false
        val res = manager.downloadModel(
            model = WhisperModelId.BASE,
            overrideUrl = server.url("/slow-progress.bin").toString()
        ) { status ->
            if (status.speedBytesPerSec > maxSpeed) maxSpeed = status.speedBytesPerSec
            if ((status.etaSeconds ?: 0L) > 0L) sawEta = true
        }

        assertTrue(res.isSuccess)
        assertTrue("Expected positive transfer speed", maxSpeed > 0L)
        assertTrue("Expected ETA to be calculated on slow download", sawEta)
    }

    private fun sha256Hex(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
