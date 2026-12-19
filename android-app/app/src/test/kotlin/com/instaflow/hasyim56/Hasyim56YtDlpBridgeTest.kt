package com.instaflow.hasyim56

import android.content.Context
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56ChaquopyRuntime
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56EventSink
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56JobSnapshot
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56JobStage
import com.instaflow.hasyim56.capacitor.hasyim56.DownloadStallTimeoutException
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56LocalMediaEngine
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56ProgressCallback
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56PythonBridge
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56SavedArtifact
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StorageManager
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56YtDlpPlugin
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56YtDlpService
import com.instaflow.hasyim56.core.database.DownloadHistoryDao
import com.instaflow.hasyim56.core.network.InstaFlowApi
import com.instaflow.hasyim56.data.repository.MediaRepositoryImpl
import com.instaflow.hasyim56.domain.model.AppResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class Hasyim56YtDlpBridgeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var storageManager: Hasyim56StorageManager

    @Before
    fun setup() {
        context = mockk(relaxed = true)
        every { context.applicationContext } returns context
        every { context.filesDir } returns tempFolder.root
        every { context.applicationInfo } returns android.content.pm.ApplicationInfo().apply {
            nativeLibraryDir = tempFolder.root.absolutePath
        }
        storageManager = mockk(relaxed = true)
        every { storageManager.getPersistedTreeUri() } returns null
    }

    @Test
    fun `hasyim56 signature constants are enforced across plugin and runtime`() {
        assertEquals("hasyim56", Hasyim56ChaquopyRuntime.PLUGIN_SIGNATURE)
        assertEquals("Hasyim56YtDlp", Hasyim56ChaquopyRuntime.PLUGIN_NAME)
        assertEquals("hasyim56", Hasyim56YtDlpPlugin.PLUGIN_SIGNATURE)
        assertEquals("hasyim56_status", Hasyim56YtDlpPlugin.EVENT_STATUS)
        assertEquals("hasyim56_progress", Hasyim56YtDlpPlugin.EVENT_PROGRESS)
        assertEquals("hasyim56_stage", Hasyim56YtDlpPlugin.EVENT_STAGE)
        assertEquals("hasyim56_result", Hasyim56YtDlpPlugin.EVENT_RESULT)
        assertEquals("hasyim56_error", Hasyim56YtDlpPlugin.EVENT_ERROR)
    }

    @Test
    fun `service initializes once, emits realtime progress and saves via scoped storage`() = runTest {
        val sampleMedia = File(tempFolder.root, "sample.mp4").apply {
            writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03))
        }
        val fakeBridge = object : Hasyim56PythonBridge {
            override var isStarted: Boolean = false
            override fun ensureStarted(context: Context): Boolean {
                isStarted = true
                return true
            }

            override fun callEngine(methodName: String, vararg args: Any?): String {
                return when (methodName) {
                    "initialize_engine_hasyim56" ->
                        """{"ok":true,"initialized":true,"engineId":"hasyim56-chaquopy-ytdlp-v1","pluginSignature":"hasyim56","workDir":"${tempFolder.root.absolutePath}","pythonVersion":"3.11.0","ytDlpVersion":"2026.12.12","ffmpegAvailable":false}"""
                    "start_download_hasyim56" -> {
                        val cb = args[5] as Hasyim56ProgressCallback
                        cb.onProgress("""{"pluginSignature":"hasyim56","jobId":"${args[0]}","stage":"DOWNLOADING","progress":50,"bytesDownloaded":512,"totalBytes":1024}""")
                        """{"ok":true,"pluginSignature":"hasyim56","filePath":"${sampleMedia.absolutePath}","fileName":"instaflow_Demo01.mp4","container":"mp4","sizeBytes":4}"""
                    }
                    else -> """{"ok":true,"pluginSignature":"hasyim56"}"""
                }
            }
        }

        coEvery {
            storageManager.saveArtifact(any(), any(), any(), any())
        } returns Hasyim56SavedArtifact(
            uriString = "content://media/external/video/media/99",
            storageMode = "scoped_mediastore",
            fileName = "instaflow_Demo01.mp4",
            sizeBytes = 4L
        )

        val service = Hasyim56YtDlpService(
            appContext = context,
            pythonBridge = fakeBridge,
            storageManager = storageManager
        )

        val doneLatch = CountDownLatch(1)
        val observedStages = CopyOnWriteArrayList<Hasyim56JobStage>()
        service.setEventSink(object : Hasyim56EventSink {
            override fun onStatus(snapshot: Hasyim56JobSnapshot) {
                observedStages.add(snapshot.stage)
                if (snapshot.stage == Hasyim56JobStage.COMPLETED) doneLatch.countDown()
            }

            override fun onProgress(snapshot: Hasyim56JobSnapshot) {
                observedStages.add(snapshot.stage)
            }

            override fun onStage(snapshot: Hasyim56JobSnapshot) {}
            override fun onResult(snapshot: Hasyim56JobSnapshot) {}
            override fun onError(snapshot: Hasyim56JobSnapshot) {}
        })

        val initObj = service.initialize()
        assertTrue(initObj.getBoolean("initialized"))
        assertEquals("hasyim56", initObj.getString("pluginSignature"))

        val started = service.startProcessing("https://www.instagram.com/reel/Demo01/", "hd_1080p", requestedJobId = "h56_test_1")
        assertTrue(started.isSuccess)
        assertTrue(doneLatch.await(5, TimeUnit.SECONDS))

        val finalSnap = service.getJobStatus("h56_test_1")!!
        assertEquals(Hasyim56JobStage.COMPLETED, finalSnap.stage)
        assertEquals(100, finalSnap.progress)
        assertEquals("content://media/external/video/media/99", finalSnap.outputUri)
        assertTrue(observedStages.contains(Hasyim56JobStage.DOWNLOADING))
        service.shutdown()
    }

    @Test
    fun `concurrent request limit and cancellation work reliably`() = runTest {
        val blocker = CountDownLatch(1)
        val fakeBridge = object : Hasyim56PythonBridge {
            override val isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String {
                if (methodName == "start_download_hasyim56") {
                    blocker.await(2, TimeUnit.SECONDS)
                    return """{"ok":false,"errorCode":"CANCELLED","message":"Cancelled"}"""
                }
                return """{"ok":true,"cancelled":true}"""
            }
        }

        val service = Hasyim56YtDlpService(
            appContext = context,
            pythonBridge = fakeBridge,
            storageManager = storageManager,
            maxConcurrentJobs = 1
        )

        val first = service.startProcessing("https://www.instagram.com/reel/Demo01/", requestedJobId = "job_a")
        assertTrue(first.isSuccess)
        delay(50)
        val second = service.startProcessing("https://www.instagram.com/reel/Demo02/", requestedJobId = "job_b")
        assertTrue(second.isFailure)
        assertTrue(second.exceptionOrNull()?.message?.contains("CONCURRENCY_LIMIT") == true)

        val cancelled = service.cancelProcessing("job_a")
        assertEquals(Hasyim56JobStage.CANCELLED, cancelled?.stage)
        blocker.countDown()
        service.shutdown()
    }

    @Test
    fun `native repository uses embedded chaquopy engine for inspect without hitting remote timeout`() = runTest {
        val fakeBridge = object : Hasyim56PythonBridge {
            override var isStarted: Boolean = false
            override fun ensureStarted(context: Context): Boolean {
                isStarted = true
                return true
            }

            override fun callEngine(methodName: String, vararg args: Any?): String {
                assertEquals("inspect_media_hasyim56", methodName)
                return """
                    {
                      "ok": true,
                      "pluginSignature": "hasyim56",
                      "postId": "Demo01",
                      "normalizedUrl": "https://www.instagram.com/reel/Demo01/",
                      "mediaType": "REEL",
                      "authorHandle": "@hasyim_creator",
                      "authorName": "Hasyim Creator",
                      "caption": "Embedded local extraction",
                      "durationSec": 12.5,
                      "sourceMode": "embedded_ytdlp_chaquopy",
                      "requiresAuth": false,
                      "formats": [
                        {
                          "id": "hd_1080p",
                          "label": "1080p Full HD MP4",
                          "container": "mp4",
                          "resolution": "1080x1920",
                          "codec": "avc1 + mp4a",
                          "sizeBytes": 4096,
                          "hasAudio": true,
                          "isAudioOnly": false
                        }
                      ]
                    }
                """.trimIndent()
            }
        }

        val api = mockk<InstaFlowApi>(relaxed = true)
        val dao = mockk<DownloadHistoryDao>(relaxed = true)
        every { dao.observeAll() } returns flowOf(emptyList())
        val workManager = mockk<androidx.work.WorkManager>(relaxed = true)
        val localEngine = Hasyim56LocalMediaEngine(context, fakeBridge)
        val repo = MediaRepositoryImpl(api, dao, workManager, Json { ignoreUnknownKeys = true }, localEngine)

        val res = repo.inspectMedia("https://www.instagram.com/reel/Demo01/")
        assertTrue(res is AppResult.Success)
        val meta = (res as AppResult.Success).data
        assertEquals("Demo01", meta.postId)
        assertEquals("embedded_ytdlp_chaquopy", meta.sourceMode)
        assertEquals(1, meta.formats.size)
        coVerify(exactly = 0) { api.inspectMedia(any()) }
    }

    @Test
    fun `service maps FINISHED_DOWNLOAD to SAVING and rejects zero-byte output`() = runTest {
        val emptyMedia = File(tempFolder.root, "empty.mp4").apply {
            writeBytes(ByteArray(0))
        }
        val fakeBridge = object : Hasyim56PythonBridge {
            override var isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true

            override fun callEngine(methodName: String, vararg args: Any?): String {
                return when (methodName) {
                    "start_download_hasyim56" -> {
                        val cb = args[5] as Hasyim56ProgressCallback
                        cb.onProgress("""{"pluginSignature":"hasyim56","jobId":"${args[0]}","stage":"FINISHED_DOWNLOAD","progress":92,"bytesDownloaded":0,"totalBytes":0}""")
                        """{"ok":true,"pluginSignature":"hasyim56","filePath":"${emptyMedia.absolutePath}","fileName":"empty.mp4","container":"mp4","sizeBytes":0}"""
                    }
                    else -> """{"ok":true,"pluginSignature":"hasyim56"}"""
                }
            }
        }

        val service = Hasyim56YtDlpService(
            appContext = context,
            pythonBridge = fakeBridge,
            storageManager = storageManager
        )

        val doneLatch = CountDownLatch(1)
        val observedStages = CopyOnWriteArrayList<Hasyim56JobStage>()
        service.setEventSink(object : Hasyim56EventSink {
            override fun onStatus(snapshot: Hasyim56JobSnapshot) {
                observedStages.add(snapshot.stage)
                if (snapshot.stage == Hasyim56JobStage.FAILED) doneLatch.countDown()
            }

            override fun onProgress(snapshot: Hasyim56JobSnapshot) {
                observedStages.add(snapshot.stage)
            }

            override fun onStage(snapshot: Hasyim56JobSnapshot) {
                observedStages.add(snapshot.stage)
            }

            override fun onResult(snapshot: Hasyim56JobSnapshot) {}
            override fun onError(snapshot: Hasyim56JobSnapshot) {}
        })

        val started = service.startProcessing("https://www.instagram.com/reel/Empty01/", "hd_1080p", requestedJobId = "h56_empty_1")
        assertTrue(started.isSuccess)
        assertTrue(doneLatch.await(5, TimeUnit.SECONDS))

        val finalSnap = service.getJobStatus("h56_empty_1")!!
        assertEquals(Hasyim56JobStage.FAILED, finalSnap.stage)
        assertEquals("OUTPUT_INVALID", finalSnap.errorCode)
        assertTrue(observedStages.contains(Hasyim56JobStage.SAVING))
        service.shutdown()
    }

    @Test
    fun `activity watchdog permits active download past stall window and times out when stalled`() = runBlocking {
        // 1. Active download exceeding stallTimeoutMs (120ms) succeeds when progress refreshes activity
        val activeClock = AtomicLong(0L)
        val activeResult = Hasyim56LocalMediaEngine.withActivityWatchdog(
            stallTimeoutMsProvider = { 120L },
            maxTotalTimeoutMs = 1_000L,
            pollIntervalMs = 25L,
            lastActivityAtMs = activeClock
        ) {
            repeat(6) {
                delay(45L)
                activeClock.set(System.nanoTime() / 1_000_000L)
            }
            "completed-active"
        }
        assertEquals("completed-active", activeResult)

        // 2. Stalled download with zero progress triggers DownloadStallTimeoutException
        val stalledClock = AtomicLong(0L)
        try {
            Hasyim56LocalMediaEngine.withActivityWatchdog(
                stallTimeoutMsProvider = { 100L },
                maxTotalTimeoutMs = 1_000L,
                pollIntervalMs = 25L,
                lastActivityAtMs = stalledClock
            ) {
                delay(2_000L)
                "should-not-finish"
            }
            fail("Expected DownloadStallTimeoutException for stalled download")
        } catch (ste: DownloadStallTimeoutException) {
            assertTrue(ste.message?.contains("stalled") == true)
        }
    }
}
