package com.instaflow.hasyim56

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56LocalMediaEngine
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56PythonBridge
import com.instaflow.hasyim56.core.database.DownloadHistoryDao
import com.instaflow.hasyim56.core.datastore.UserPreferencesStore
import com.instaflow.hasyim56.core.network.InstaFlowApi
import com.instaflow.hasyim56.data.repository.MediaRepositoryImpl
import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.model.UserPreferences
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

class InstaFlowEnhancementsTest {

    @Test
    fun `user preferences defaults enable notifications and completion vibration`() {
        val prefs = UserPreferences()
        assertTrue(prefs.darkMode)
        assertEquals("pitch", prefs.themeId)
        assertEquals(com.instaflow.hasyim56.domain.model.AppTheme.PITCH_BLACK, com.instaflow.hasyim56.domain.model.AppTheme.fromId(prefs.themeId))
        assertEquals(com.instaflow.hasyim56.domain.model.AppTheme.SOFT_CHARCOAL, com.instaflow.hasyim56.domain.model.AppTheme.fromId("charcoal"))
        assertEquals(com.instaflow.hasyim56.domain.model.AppTheme.MINIMAL_WHITE, com.instaflow.hasyim56.domain.model.AppTheme.fromId("light"))
        assertEquals(com.instaflow.hasyim56.domain.model.AppTheme.DARK_SILVER, com.instaflow.hasyim56.domain.model.AppTheme.fromId("dark_silver"))
        assertEquals(com.instaflow.hasyim56.domain.model.AppTheme.VELORIS, com.instaflow.hasyim56.domain.model.AppTheme.fromId("veloris"))
        assertEquals(com.instaflow.hasyim56.domain.model.AppTheme.DARK_SMOOTH_MINT, com.instaflow.hasyim56.domain.model.AppTheme.fromId("dark_smooth_mint"))
        assertTrue(prefs.notificationsEnabled)
        assertTrue(prefs.vibrateOnComplete)
        assertEquals("auto", prefs.outputFormat)
        assertEquals("hd_1080p", prefs.defaultFormatId)
    }

    @Test
    fun `enqueueDownload applies UNMETERED network constraint when wifiOnlyDownloads is enabled`() = runTest {
        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        every { context.filesDir } returns File(checkNotNull(System.getProperty("java.io.tmpdir")) { "java.io.tmpdir is not set" })
        every { context.applicationInfo } returns android.content.pm.ApplicationInfo().apply {
            nativeLibraryDir = System.getProperty("java.io.tmpdir")
        }

        val api = mockk<InstaFlowApi>(relaxed = true)
        val dao = mockk<DownloadHistoryDao>(relaxed = true)
        every { dao.observeAll() } returns flowOf(emptyList())
        val workManager = mockk<WorkManager>(relaxed = true)
        val prefsStore = mockk<UserPreferencesStore>(relaxed = true)
        every { prefsStore.preferences } returns flowOf(UserPreferences(wifiOnlyDownloads = true))

        val bridge = object : Hasyim56PythonBridge {
            override val isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String = """{"ok":true}"""
        }
        val localEngine = Hasyim56LocalMediaEngine(context, bridge)
        val repo = MediaRepositoryImpl(api, dao, workManager, Json { ignoreUnknownKeys = true }, localEngine, prefsStore)

        val meta = MediaMetadata(
            postId = "Wifi01",
            normalizedUrl = "https://www.instagram.com/reel/Wifi01/",
            mediaType = MediaType.REEL,
            authorHandle = "@creator",
            authorName = "Creator",
            caption = "Wifi constraint test",
            thumbnailUrl = "https://cdn.example.com/thumb.jpg",
            durationSec = 10.0,
            publishedAt = "2026-01-01T00:00:00Z",
            sourceMode = "embedded_ytdlp_chaquopy",
            requiresAuth = false,
            formats = listOf(
                MediaFormat(
                    id = "video_480p",
                    label = "480p Standard MP4",
                    container = "mp4",
                    resolution = "480x854",
                    codec = "avc1 + mp4a",
                    sizeBytes = 2048L,
                    hasAudio = true,
                    isAudioOnly = false,
                    qualityTag = "480p"
                )
            )
        )

        val res = repo.enqueueDownload(meta, "video_480p")
        assertTrue(res is AppResult.Success)

        val requestSlot = slot<OneTimeWorkRequest>()
        coVerify {
            workManager.enqueueUniqueWork(any(), ExistingWorkPolicy.REPLACE, capture(requestSlot))
        }
        assertEquals(NetworkType.UNMETERED, requestSlot.captured.workSpec.constraints.requiredNetworkType)
        assertFalse(requestSlot.captured.workSpec.constraints.requiresStorageNotLow())
    }

    @Test
    fun `recoverPendingDownloads reschedules orphaned tasks and fails exhausted ones`() = runTest {
        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        val api = mockk<InstaFlowApi>(relaxed = true)
        val dao = mockk<DownloadHistoryDao>(relaxed = true)
        val workManager = mockk<WorkManager>(relaxed = true)

        val orphan = com.instaflow.hasyim56.core.database.DownloadHistoryEntity(
            id = "h56_orphan1",
            postId = "Orphan1",
            normalizedUrl = "https://www.instagram.com/reel/Orphan1/",
            mediaType = "REEL",
            formatId = "hd_1080p",
            formatLabel = "1080p Full HD MP4",
            container = "mp4",
            authorHandle = "@creator",
            caption = "Orphaned task",
            status = "DOWNLOADING",
            progress = 45,
            bytesDownloaded = 512L,
            totalBytes = 1024L,
            attempt = 1,
            localUri = null,
            fileName = "instaflow_Orphan1.mp4",
            errorCode = null,
            errorMessage = null,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 2L
        )
        val exhausted = orphan.copy(id = "h56_exhaust1", postId = "Exhaust1", attempt = 3)
        io.mockk.coEvery { dao.getUnfinished() } returns listOf(orphan, exhausted)

        val emptyFuture = mockk<com.google.common.util.concurrent.ListenableFuture<List<androidx.work.WorkInfo>>>(relaxed = true)
        every { emptyFuture.get() } returns emptyList()
        every { emptyFuture.get(any(), any()) } returns emptyList()
        every { workManager.getWorkInfosForUniqueWork(any()) } returns emptyFuture
        every { workManager.getWorkInfosByTagFlow(any()) } returns flowOf(emptyList())

        val bridge = object : Hasyim56PythonBridge {
            override val isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String = """{"ok":true}"""
        }
        val repo = MediaRepositoryImpl(api, dao, workManager, Json { ignoreUnknownKeys = true }, Hasyim56LocalMediaEngine(context, bridge))

        repo.recoverPendingDownloads()

        coVerify {
            dao.updateRecoveryState("h56_orphan1", "QUEUED", 0, 2, null, any(), any())
            workManager.enqueueUniqueWork("download_h56_orphan1", ExistingWorkPolicy.KEEP, any<OneTimeWorkRequest>())
            dao.markFailedOrCancelled("h56_exhaust1", "FAILED", "RECOVERY_EXHAUSTED", any(), any())
        }
    }

    @Test
    fun `localEngine triggers cooperative python cancel promptly on download timeout`() = runTest {
        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        every { context.filesDir } returns File(checkNotNull(System.getProperty("java.io.tmpdir")) { "java.io.tmpdir is not set" })
        every { context.applicationInfo } returns android.content.pm.ApplicationInfo().apply {
            nativeLibraryDir = System.getProperty("java.io.tmpdir")
        }

        val startedLatch = java.util.concurrent.CountDownLatch(1)
        val cancelledIds = CopyOnWriteArrayList<String>()
        val bridge = object : Hasyim56PythonBridge {
            override val isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String {
                if (methodName == "cancel_job_hasyim56") {
                    cancelledIds.add(args[0].toString())
                    return """{"ok":true,"cancelled":true}"""
                }
                startedLatch.countDown()
                Thread.sleep(4_000L)
                return """{"ok":true}"""
            }
        }
        val engine = Hasyim56LocalMediaEngine(context, bridge)
        var cancelled = false
        val scope = CoroutineScope(Dispatchers.IO)
        val running = scope.launch {
            try {
                engine.downloadMedia("job_abort_1", "https://www.instagram.com/reel/Abort01/", "hd_1080p")
            } catch (_: CancellationException) {
                cancelled = true
            }
        }
        withContext(Dispatchers.IO) {
            assertTrue(startedLatch.await(3, java.util.concurrent.TimeUnit.SECONDS))
        }
        running.cancel()
        running.join()
        assertTrue(cancelled)
        assertTrue(cancelledIds.contains("job_abort_1"))
    }

    @Test
    fun `recoverPendingDownloads diagnoses ENQUEUED wifi constraint and reconciles SUCCEEDED work`() = runTest {
        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        val api = mockk<InstaFlowApi>(relaxed = true)
        val dao = mockk<DownloadHistoryDao>(relaxed = true)
        val workManager = mockk<WorkManager>(relaxed = true)
        val prefsStore = mockk<UserPreferencesStore>(relaxed = true)
        every { prefsStore.preferences } returns flowOf(UserPreferences(wifiOnlyDownloads = true))

        val enqueuedRow = com.instaflow.hasyim56.core.database.DownloadHistoryEntity(
            id = "h56_wait1",
            postId = "Wait1",
            normalizedUrl = "https://www.instagram.com/reel/Wait1/",
            mediaType = "REEL",
            formatId = "hd_1080p",
            formatLabel = "1080p Full HD MP4",
            container = "mp4",
            authorHandle = "@creator",
            caption = "Waiting task",
            status = "QUEUED",
            progress = 0,
            bytesDownloaded = 0L,
            totalBytes = 1024L,
            attempt = 1,
            localUri = null,
            fileName = "instaflow_Wait1.mp4",
            errorCode = null,
            errorMessage = null,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 2L
        )
        val succeededRow = enqueuedRow.copy(id = "h56_done1", postId = "Done1", fileName = "instaflow_Done1.mp4")
        io.mockk.coEvery { dao.getUnfinished() } returns listOf(enqueuedRow, succeededRow)

        val enqueuedInfo = mockk<WorkInfo>(relaxed = true) {
            every { state } returns WorkInfo.State.ENQUEUED
            every { id } returns UUID.randomUUID()
        }
        val succeededInfo = mockk<WorkInfo>(relaxed = true) {
            every { state } returns WorkInfo.State.SUCCEEDED
            every { id } returns UUID.randomUUID()
            every { outputData } returns workDataOf("local_uri" to "content://media/external/video/media/77")
        }

        val waitFuture = mockk<com.google.common.util.concurrent.ListenableFuture<List<WorkInfo>>>(relaxed = true)
        every { waitFuture.get(any(), any()) } returns listOf(enqueuedInfo)
        val doneFuture = mockk<com.google.common.util.concurrent.ListenableFuture<List<WorkInfo>>>(relaxed = true)
        every { doneFuture.get(any(), any()) } returns listOf(succeededInfo)

        every { workManager.getWorkInfosForUniqueWork("download_h56_wait1") } returns waitFuture
        every { workManager.getWorkInfosForUniqueWork("download_h56_done1") } returns doneFuture
        every { workManager.getWorkInfosByTagFlow(any()) } returns flowOf(emptyList())

        val bridge = object : Hasyim56PythonBridge {
            override val isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String = """{"ok":true}"""
        }
        val repo = MediaRepositoryImpl(api, dao, workManager, Json { ignoreUnknownKeys = true }, Hasyim56LocalMediaEngine(context, bridge), prefsStore)

        repo.recoverPendingDownloads()

        coVerify {
            dao.updateRecoveryState(
                "h56_wait1",
                "QUEUED",
                0,
                1,
                "WAITING_CONSTRAINTS",
                match { it.contains("Wi-Fi", ignoreCase = true) },
                any()
            )
            dao.markCompletedWithDetails(
                "h56_done1",
                "COMPLETED",
                "content://media/external/video/media/77",
                "instaflow_Done1.mp4",
                "scoped_mediastore",
                any(),
                any(),
                any()
            )
        }
    }
}

