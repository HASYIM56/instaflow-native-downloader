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

    private fun sha256Hex(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
