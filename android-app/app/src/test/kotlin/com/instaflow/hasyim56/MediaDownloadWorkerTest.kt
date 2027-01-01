package com.instaflow.hasyim56

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.ProgressUpdater
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.common.util.concurrent.ListenableFuture
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56LocalMediaEngine
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56ProgressCallback
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56PythonBridge
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56SavedArtifact
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StorageManager
import com.instaflow.hasyim56.core.database.DownloadHistoryDao
import com.instaflow.hasyim56.core.datastore.UserPreferencesStore
import com.instaflow.hasyim56.core.media.MediaStoreSaver
import com.instaflow.hasyim56.core.network.InstaFlowApi
import com.instaflow.hasyim56.core.notification.DownloadNotificationHelper
import com.instaflow.hasyim56.core.worker.MediaDownloadWorker
import com.instaflow.hasyim56.domain.model.UserPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

class MediaDownloadWorkerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var api: InstaFlowApi
    private lateinit var dao: DownloadHistoryDao
    private lateinit var mediaStoreSaver: MediaStoreSaver
    private lateinit var storageManager: Hasyim56StorageManager
    private lateinit var preferencesStore: UserPreferencesStore
    private lateinit var notificationHelper: DownloadNotificationHelper

    private class ImmediateVoidFuture : ListenableFuture<Void> {
        override fun cancel(mayInterruptIfRunning: Boolean): Boolean = false
        override fun isCancelled(): Boolean = false
        override fun isDone(): Boolean = true
        override fun get(): Void? = null
        override fun get(timeout: Long, unit: TimeUnit): Void? = null
        override fun addListener(listener: Runnable, executor: Executor) {
            executor.execute(listener)
        }
    }

    @Before
    fun setup() {
        context = mockk(relaxed = true)
        every { context.applicationContext } returns context
        every { context.filesDir } returns tempFolder.root
        every { context.applicationInfo } returns ApplicationInfo().apply {
            nativeLibraryDir = tempFolder.root.absolutePath
        }
        api = mockk(relaxed = true)
        dao = mockk(relaxed = true)
        mediaStoreSaver = mockk(relaxed = true)
        storageManager = mockk(relaxed = true)
        preferencesStore = mockk(relaxed = true)
        every { preferencesStore.preferences } returns flowOf(UserPreferences(notificationsEnabled = false))
        notificationHelper = mockk(relaxed = true)
    }

    private fun buildWorkerParams(
        jobId: String,
        url: String = "https://www.instagram.com/reel/Test01/",
        runAttemptCount: Int = 0
    ): WorkerParameters {
        val progressUpdater = ProgressUpdater { _, _, _ -> ImmediateVoidFuture() }
        val foregroundUpdater = ForegroundUpdater { _, _, _ -> ImmediateVoidFuture() }
        return mockk(relaxed = true) {
            every { id } returns UUID.randomUUID()
            every { this@mockk.runAttemptCount } returns runAttemptCount
            every { inputData } returns workDataOf(
                MediaDownloadWorker.KEY_JOB_ID to jobId,
                MediaDownloadWorker.KEY_FILE_NAME to "instaflow_Test01.mp4",
                MediaDownloadWorker.KEY_CONTAINER to "mp4",
                MediaDownloadWorker.KEY_MODE to MediaDownloadWorker.MODE_LOCAL_CHAQUOPY,
                MediaDownloadWorker.KEY_URL to url,
                MediaDownloadWorker.KEY_FORMAT_ID to "hd_1080p"
            )
            every { this@mockk.progressUpdater } returns progressUpdater
            every { this@mockk.foregroundUpdater } returns foregroundUpdater
        }
    }

    @Test
    fun `doWork transitions QUEUED through SAVING to COMPLETED with populated MediaStore URI`() = runTest {
        val tempFile = File(tempFolder.root, "downloaded_test.mp4").apply {
            writeBytes(ByteArray(2048) { 0x2A })
        }
        val bridge = object : Hasyim56PythonBridge {
            override val isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String {
                val cb = args[5] as Hasyim56ProgressCallback
                cb.onProgress("""{"pluginSignature":"hasyim56","jobId":"${args[0]}","stage":"EXTRACTING","progress":12}""")
                cb.onProgress("""{"pluginSignature":"hasyim56","jobId":"${args[0]}","stage":"DOWNLOADING","progress":55,"bytesDownloaded":1024,"totalBytes":2048}""")
                cb.onProgress("""{"pluginSignature":"hasyim56","jobId":"${args[0]}","stage":"FINISHED_DOWNLOAD","progress":95,"bytesDownloaded":2048,"totalBytes":2048}""")
                return """{"ok":true,"pluginSignature":"hasyim56","filePath":"${tempFile.absolutePath}","fileName":"instaflow_Test01.mp4","container":"mp4","sizeBytes":2048}"""
            }
        }
        val localEngine = Hasyim56LocalMediaEngine(context, bridge)
        val observedStatuses = mutableListOf<String>()
        coEvery { dao.updateProgress(any(), any(), any(), any(), any(), any()) } answers {
            observedStatuses.add(secondArg())
        }
        coEvery { storageManager.saveArtifact(any(), any(), any(), any()) } coAnswers {
            val cb = arg<suspend (Long, Int) -> Unit>(3)
            cb(2048L, 100)
            Hasyim56SavedArtifact(
                uriString = "content://media/external/video/media/404",
                storageMode = "scoped_mediastore",
                fileName = "instaflow_Test01.mp4",
                sizeBytes = 2048L
            )
        }

        val worker = MediaDownloadWorker(
            appContext = context,
            workerParams = buildWorkerParams("h56_job_ok"),
            api = api,
            dao = dao,
            mediaStoreSaver = mediaStoreSaver,
            localEngine = localEngine,
            storageManager = storageManager,
            preferencesStore = preferencesStore,
            notificationHelper = notificationHelper
        )

        val result = worker.doWork()
        assertEquals(
            ListenableWorker.Result.success(workDataOf("local_uri" to "content://media/external/video/media/404")),
            result
        )
        assertTrue(observedStatuses.contains("INITIALIZING"))
        assertTrue(observedStatuses.contains("EXTRACTING"))
        assertTrue(observedStatuses.contains("DOWNLOADING"))
        assertTrue(observedStatuses.contains("SAVING"))

        coVerify {
            dao.markCompletedWithDetails(
                id = "h56_job_ok",
                status = "COMPLETED",
                localUri = "content://media/external/video/media/404",
                fileName = "instaflow_Test01.mp4",
                storageMode = "scoped_mediastore",
                bytesDownloaded = 2048L,
                totalBytes = 2048L,
                updatedAt = any()
            )
        }
        coVerify(exactly = 1) {
            notificationHelper.showCompletionNotification(
                jobId = "h56_job_ok",
                fileName = "instaflow_Test01.mp4",
                storageLabel = any(),
                notificationsEnabled = any(),
                vibrateOnComplete = any()
            )
        }
        coVerify(exactly = 0) {
            notificationHelper.showFailureNotification(any(), any(), any(), any())
        }
    }

    @Test
    fun `doWork keeps Room status QUEUED instead of FAILED when returning Result_retry on transient error`() = runTest {
        val bridge = object : Hasyim56PythonBridge {
            override val isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String {
                return """{"ok":false,"errorCode":"NETWORK_ERROR","message":"Temporary socket reset"}"""
            }
        }
        val localEngine = Hasyim56LocalMediaEngine(context, bridge)
        val worker = MediaDownloadWorker(
            appContext = context,
            workerParams = buildWorkerParams("h56_job_retry", runAttemptCount = 0),
            api = api,
            dao = dao,
            mediaStoreSaver = mediaStoreSaver,
            localEngine = localEngine,
            storageManager = storageManager,
            preferencesStore = preferencesStore,
            notificationHelper = notificationHelper
        )

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.retry(), result)
        coVerify {
            dao.updateRecoveryState(
                id = "h56_job_retry",
                status = "QUEUED",
                progress = 0,
                attempt = 1,
                errorCode = "NETWORK_ERROR",
                errorMessage = any(),
                updatedAt = any()
            )
        }
        coVerify(exactly = 0) { dao.markFailedOrCancelled(any(), "FAILED", any(), any(), any()) }
        coVerify(exactly = 0) {
            notificationHelper.showCompletionNotification(any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `doWork clears terminal state posts progress from start through saving and completes with notifications enabled`() = runTest {
        every { preferencesStore.preferences } returns flowOf(UserPreferences(notificationsEnabled = true))
        val tempFile = File(tempFolder.root, "prog_test.mp4").apply {
            writeBytes(ByteArray(4096) { 0x1B })
        }
        val bridge = object : Hasyim56PythonBridge {
            override val isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String {
                val cb = args[5] as Hasyim56ProgressCallback
                // Unknown total size (totalBytes = 0) followed by determinate update
                cb.onProgress("""{"pluginSignature":"hasyim56","jobId":"${args[0]}","stage":"DOWNLOADING","progress":0,"bytesDownloaded":512,"totalBytes":0}""")
                cb.onProgress("""{"pluginSignature":"hasyim56","jobId":"${args[0]}","stage":"DOWNLOADING","progress":60,"bytesDownloaded":2048,"totalBytes":4096}""")
                cb.onProgress("""{"pluginSignature":"hasyim56","jobId":"${args[0]}","stage":"FINISHED_DOWNLOAD","progress":95,"bytesDownloaded":4096,"totalBytes":4096}""")
                return """{"ok":true,"pluginSignature":"hasyim56","filePath":"${tempFile.absolutePath}","fileName":"instaflow_Test01.mp4","container":"mp4","sizeBytes":4096}"""
            }
        }
        val localEngine = Hasyim56LocalMediaEngine(context, bridge)
        coEvery { storageManager.saveArtifact(any(), any(), any(), any()) } coAnswers {
            val cb = arg<suspend (Long, Int) -> Unit>(3)
            cb(4096L, 100)
            Hasyim56SavedArtifact(
                uriString = "content://media/external/video/media/777",
                storageMode = "scoped_mediastore",
                fileName = "instaflow_Test01.mp4",
                sizeBytes = 4096L
            )
        }

        val worker = MediaDownloadWorker(
            appContext = context,
            workerParams = buildWorkerParams("h56_job_notif_live"),
            api = api,
            dao = dao,
            mediaStoreSaver = mediaStoreSaver,
            localEngine = localEngine,
            storageManager = storageManager,
            preferencesStore = preferencesStore,
            notificationHelper = notificationHelper
        )

        val result = worker.doWork()
        assertEquals(
            ListenableWorker.Result.success(workDataOf("local_uri" to "content://media/external/video/media/777")),
            result
        )
        coVerify(exactly = 1) { notificationHelper.clearTerminalState("h56_job_notif_live") }
        coVerify(atLeast = 2) {
            notificationHelper.showOrUpdateProgressNotification(
                jobId = "h56_job_notif_live",
                workId = any(),
                title = any(),
                statusText = any(),
                progress = any(),
                notificationsEnabled = true,
                state = any()
            )
        }
        coVerify(exactly = 1) {
            notificationHelper.showCompletionNotification(
                jobId = "h56_job_notif_live",
                fileName = "instaflow_Test01.mp4",
                storageLabel = any(),
                notificationsEnabled = true,
                vibrateOnComplete = any()
            )
        }
    }

    @Test
    fun `doWork posts cancelled notification on CANCELLED engine error and failure notification on non-retryable error`() = runTest {
        every { preferencesStore.preferences } returns flowOf(UserPreferences(notificationsEnabled = true))

        val cancelBridge = object : Hasyim56PythonBridge {
            override val isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String {
                return """{"ok":false,"errorCode":"CANCELLED","message":"Cancelled by user"}"""
            }
        }
        val cancelWorker = MediaDownloadWorker(
            appContext = context,
            workerParams = buildWorkerParams("h56_job_cancelled", runAttemptCount = 0),
            api = api,
            dao = dao,
            mediaStoreSaver = mediaStoreSaver,
            localEngine = Hasyim56LocalMediaEngine(context, cancelBridge),
            storageManager = storageManager,
            preferencesStore = preferencesStore,
            notificationHelper = notificationHelper
        )
        assertEquals(ListenableWorker.Result.failure(), cancelWorker.doWork())
        coVerify(exactly = 1) {
            notificationHelper.showCancelledNotification(
                jobId = "h56_job_cancelled",
                title = any(),
                notificationsEnabled = true
            )
        }

        val failBridge = object : Hasyim56PythonBridge {
            override val isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String {
                return """{"ok":false,"errorCode":"MEDIA_UNAVAILABLE","message":"Video unavailable"}"""
            }
        }
        val failWorker = MediaDownloadWorker(
            appContext = context,
            workerParams = buildWorkerParams("h56_job_failed", runAttemptCount = 0),
            api = api,
            dao = dao,
            mediaStoreSaver = mediaStoreSaver,
            localEngine = Hasyim56LocalMediaEngine(context, failBridge),
            storageManager = storageManager,
            preferencesStore = preferencesStore,
            notificationHelper = notificationHelper
        )
        assertEquals(ListenableWorker.Result.failure(), failWorker.doWork())
        coVerify(exactly = 1) {
            notificationHelper.showFailureNotification(
                jobId = "h56_job_failed",
                title = any(),
                reason = "Video unavailable",
                notificationsEnabled = true
            )
        }
    }
}
