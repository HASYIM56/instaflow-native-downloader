package com.instaflow.hasyim56

import android.content.Context
import com.instaflow.hasyim56.core.notification.DownloadNotificationHelper
import com.instaflow.hasyim56.core.notification.NotificationDownloadState
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

class DownloadNotificationHelperTest {

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("app/$relativePath"),
            File("android-app/app/$relativePath")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate $relativePath from ${File(".").absolutePath}")
    }

    @Test
    fun `completion channels use distinct IDs for fresh IMPORTANCE_HIGH registration`() {
        assertNotEquals(DownloadNotificationHelper.CHANNEL_STATUS, DownloadNotificationHelper.CHANNEL_COMPLETION)
        assertNotEquals(DownloadNotificationHelper.CHANNEL_PROGRESS, DownloadNotificationHelper.CHANNEL_COMPLETION)
        assertNotEquals(
            DownloadNotificationHelper.CHANNEL_COMPLETION,
            DownloadNotificationHelper.CHANNEL_COMPLETION_NO_VIBRATE
        )
        assertEquals(
            DownloadNotificationHelper.CHANNEL_COMPLETION,
            DownloadNotificationHelper.completionChannelId(vibrateOnComplete = true)
        )
        assertEquals(
            DownloadNotificationHelper.CHANNEL_COMPLETION_NO_VIBRATE,
            DownloadNotificationHelper.completionChannelId(vibrateOnComplete = false)
        )
    }

    @Test
    fun `markCompletedOnce deduplicates repeated notifications and supports bounded eviction`() {
        val helper = DownloadNotificationHelper(mockk<Context>(relaxed = true))

        assertTrue(helper.markCompletedOnce("job_alpha"))
        assertFalse(helper.markCompletedOnce("job_alpha"))
        assertTrue(helper.markCompletedOnce("job_beta"))

        helper.clearCompletionGuard("job_alpha")
        assertTrue(helper.markCompletedOnce("job_alpha"))

        for (i in 0 until DownloadNotificationHelper.MAX_DEDUP_ENTRIES + 5) {
            assertTrue(helper.markCompletedOnce("job_evict_$i"))
        }
        // Oldest entry ("job_beta") should have been evicted once capacity was exceeded
        assertTrue(helper.markCompletedOnce("job_beta"))
    }

    @Test
    fun `stableRequestCode returns non-negative distinct codes per job and suffix`() {
        val progress = DownloadNotificationHelper.stableRequestCode("job_123", "progress")
        val done = DownloadNotificationHelper.stableRequestCode("job_123", "done")
        val fail = DownloadNotificationHelper.stableRequestCode("job_123", "fail")
        val otherJobDone = DownloadNotificationHelper.stableRequestCode("job_456", "done")

        assertTrue(progress >= 0)
        assertTrue(done >= 0)
        assertTrue(fail >= 0)
        assertTrue(otherJobDone >= 0)
        assertNotEquals(progress, done)
        assertNotEquals(done, fail)
        assertNotEquals(done, otherJobDone)
        assertEquals(done, DownloadNotificationHelper.stableRequestCode("job_123", "done"))
    }

    @Test
    fun `manifest and helper satisfy heads-up notification policy without full-screen intent`() {
        val manifestText = resolveProjectFile("src/main/AndroidManifest.xml").readText()
        assertTrue(manifestText.contains("android.permission.POST_NOTIFICATIONS"))
        assertTrue(manifestText.contains("android.permission.VIBRATE"))
        assertTrue(manifestText.contains("android:launchMode=\"singleTop\""))
        assertFalse(
            "Download completion must not declare USE_FULL_SCREEN_INTENT",
            manifestText.contains("USE_FULL_SCREEN_INTENT")
        )

        val helperText = resolveProjectFile(
            "src/main/kotlin/com/instaflow/hasyim56/core/notification/DownloadNotificationHelper.kt"
        ).readText()
        assertTrue(helperText.contains("NotificationManager.IMPORTANCE_HIGH"))
        assertTrue(helperText.contains("NotificationCompat.PRIORITY_HIGH"))
        assertTrue(helperText.contains("NotificationCompat.CATEGORY_STATUS"))
        assertTrue(helperText.contains("NotificationCompat.VISIBILITY_PRIVATE"))
        assertTrue(helperText.contains(".setPublicVersion("))
        assertTrue(helperText.contains(".setWhen("))
        assertTrue(helperText.contains(".setShowWhen(true)"))
        assertTrue(helperText.contains("PendingIntent.FLAG_IMMUTABLE"))
        assertTrue(helperText.contains("putExtra(\"record_id\", jobId)"))
        assertFalse(
            "Download completion must not call setFullScreenIntent",
            helperText.contains("setFullScreenIntent")
        )
    }

    @Test
    fun `string resources include completion channel labels and action button`() {
        val stringsText = resolveProjectFile("src/main/res/values/strings.xml").readText()
        assertTrue(stringsText.contains("name=\"download_complete_channel_name\""))
        assertTrue(stringsText.contains("name=\"download_complete_channel_desc\""))
        assertTrue(stringsText.contains("name=\"download_complete_no_vib_channel_name\""))
        assertTrue(stringsText.contains("name=\"download_complete_no_vib_channel_desc\""))
        assertTrue(stringsText.contains("name=\"notification_action_view_details\""))
        assertTrue(stringsText.contains("name=\"notification_public_complete_text\""))
    }

    @Test
    fun `progress notification uses bounded bitmap scaling caching and active snapshot tracking`() {
        val helper = DownloadNotificationHelper(mockk<Context>(relaxed = true))
        val workId = UUID.randomUUID()
        helper.recordActiveSnapshot(
            jobId = "job_active_snapshot",
            workId = workId,
            title = "InstaFlow · clip.mp4",
            statusText = "Downloading (42%)",
            progress = 42,
            state = NotificationDownloadState.DOWNLOADING
        )
        helper.clearJobTracking("job_active_snapshot")

        val helperText = resolveProjectFile(
            "src/main/kotlin/com/instaflow/hasyim56/core/notification/DownloadNotificationHelper.kt"
        ).readText()
        assertTrue(helperText.contains("MAX_EXPANDED_CARD_SCALE"))
        assertTrue(helperText.contains("MAX_COMPACT_CARD_SCALE"))
        assertTrue(helperText.contains("fun recordActiveSnapshot("))
        assertTrue(helperText.contains("private fun bitmapPx("))
        assertTrue(helperText.contains("Custom progress RemoteViews failed"))
        assertTrue(helperText.contains("Failed to post progress notification"))

        val workerText = resolveProjectFile(
            "src/main/kotlin/com/instaflow/hasyim56/core/worker/MediaDownloadWorker.kt"
        ).readText()
        val snapshotIdx = workerText.indexOf("notificationHelper.recordActiveSnapshot(")
        val foregroundIdx = workerText.indexOf("setForeground(createForegroundInfo(")
        assertTrue("Worker must record active snapshot before setForeground", snapshotIdx in 1 until foregroundIdx)
        assertTrue(workerText.contains("setForeground fallback to NotificationManagerCompat"))

        val rendererText = resolveProjectFile(
            "src/main/kotlin/com/instaflow/hasyim56/core/notification/NotificationGraphicsRenderer.kt"
        ).readText()
        assertTrue(rendererText.contains("bgCache[cacheKey]"))
        assertTrue(rendererText.contains("bgCache[cacheKey] = bmp"))
    }

    @Test
    fun `progress and status notification IDs are stable positive and never collide`() {
        val sampleJobs = listOf(
            "job_alpha",
            "job_beta",
            "h56_1234567890",
            "",
            "0",
            "a",
            "job_with_very_long_identifier_1234567890_abcdef"
        )
        val seenProgressIds = mutableSetOf<Int>()
        for (jobId in sampleJobs) {
            val progressId = DownloadNotificationHelper.progressNotificationId(jobId)
            val statusId = DownloadNotificationHelper.statusNotificationId(jobId)
            assertTrue("progressNotificationId must be > 0 for '$jobId'", progressId > 0)
            assertTrue("statusNotificationId must be > 0 for '$jobId'", statusId > 0)
            assertNotEquals("Progress and status IDs must differ for '$jobId'", progressId, statusId)
            assertEquals(progressId, DownloadNotificationHelper.progressNotificationId(jobId))
            assertEquals(statusId, DownloadNotificationHelper.statusNotificationId(jobId))
            assertTrue("Concurrent jobs should produce distinct progress IDs", seenProgressIds.add(progressId))
        }
    }

    @Test
    fun `terminal state guards prevent duplicate terminal notifications and resurrecting progress updates`() {
        val helper = DownloadNotificationHelper(mockk<Context>(relaxed = true))
        val workId = UUID.randomUUID()

        assertFalse(helper.isTerminal("job_term"))
        helper.recordActiveSnapshot(
            jobId = "job_term",
            workId = workId,
            title = "clip.mp4",
            statusText = "Downloading 45%",
            progress = 45,
            state = NotificationDownloadState.DOWNLOADING
        )

        // First terminal transition succeeds, repeated terminal transitions are blocked
        assertTrue(helper.markTerminal("job_term"))
        assertTrue(helper.isTerminal("job_term"))
        assertFalse(helper.markTerminal("job_term"))

        // Concurrent job remains unaffected
        assertFalse(helper.isTerminal("job_other"))
        assertTrue(helper.markTerminal("job_other"))
        assertTrue(helper.isTerminal("job_other"))

        // Late completion after failure/cancel is blocked; retry clears terminal state cleanly
        helper.clearTerminalState("job_term")
        assertFalse(helper.isTerminal("job_term"))
        assertTrue(helper.markCompletedOnce("job_term"))
        assertTrue(helper.isTerminal("job_term"))
        assertFalse(helper.markCompletedOnce("job_term"))
        assertFalse(helper.markTerminal("job_term"))
    }

    @Test
    fun `markTerminal enforces bounded eviction consistent with MAX_DEDUP_ENTRIES`() {
        val helper = DownloadNotificationHelper(mockk<Context>(relaxed = true))
        assertTrue(helper.markTerminal("term_first"))
        for (i in 0 until DownloadNotificationHelper.MAX_DEDUP_ENTRIES + 5) {
            assertTrue(helper.markTerminal("term_evict_$i"))
        }
        assertFalse("Oldest terminal guard should have been evicted", helper.isTerminal("term_first"))
        assertTrue(helper.markTerminal("term_first"))
    }

    @Test
    fun `progress notification uses FOREGROUND_SERVICE_IMMEDIATE static icon native ProgressBar and slim IPC payload`() {
        val helperText = resolveProjectFile(
            "src/main/kotlin/com/instaflow/hasyim56/core/notification/DownloadNotificationHelper.kt"
        ).readText()
        assertTrue(
            "Progress notification must show immediately on Android 12+ foreground services",
            helperText.contains("NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE")
        )
        assertTrue(
            "Progress notification small icon must use static monochrome vector instead of animation-list",
            helperText.contains(".setSmallIcon(R.drawable.ic_stat_h56_dl_00)")
        )
        assertFalse(
            "Progress notification must not pass animation-list to setSmallIcon",
            helperText.contains(".setSmallIcon(R.drawable.ic_stat_h56_download_anim)")
        )
        assertTrue(
            "Progress bar must use native RemoteViews setProgressBar",
            helperText.contains("views.setProgressBar(")
        )
        assertFalse(
            "Determinate progress must not swap to per-tick bitmap artwork",
            helperText.contains("renderProgressBarArtwork(")
        )
        assertTrue(
            "showOrUpdateProgressNotification must guard terminal and inactive states",
            helperText.contains("if (!state.isActive || isTerminal(jobId)) return")
        )
        assertTrue(
            "recordActiveSnapshot must guard terminal and inactive states",
            helperText.contains("if (cleanId.isEmpty() || !state.isActive || isTerminal(cleanId)) return")
        )
        assertTrue(
            "showOrUpdateProgressNotification must verify progress channel importance",
            helperText.contains("isChannelEnabled(CHANNEL_PROGRESS)")
        )
        assertTrue(
            "bitmapPx must guard coerceIn bounds safely when maxScale < 0.75",
            helperText.contains("val safeMin = kotlin.math.min(0.75f, safeMax)")
        )

        val receiverText = resolveProjectFile(
            "src/main/kotlin/com/instaflow/hasyim56/core/notification/DownloadNotificationActionReceiver.kt"
        ).readText()
        assertTrue(
            "Action receiver must resolve Hilt singleton helper to share terminal/snapshot state",
            receiverText.contains("EntryPointAccessors.fromApplication(")
        )

        val workerText = resolveProjectFile(
            "src/main/kotlin/com/instaflow/hasyim56/core/worker/MediaDownloadWorker.kt"
        ).readText()
        assertTrue(
            "Worker must clear terminal guard at the start of doWork for retries",
            workerText.contains("notificationHelper.clearTerminalState(jobId)")
        )
        assertTrue(
            "Worker must use shared progressNotificationId instead of raw hashCode",
            workerText.contains("DownloadNotificationHelper.progressNotificationId(jobId)")
        )
        assertTrue(
            "Worker must guard publishProgressNotification when stopped",
            workerText.contains("if (isStopped || !state.isActive) return")
        )
    }

    @Test
    fun `progress tracker keeps totalBytes zero when server file size is unknown`() {
        val tracker = com.instaflow.hasyim56.core.notification.DownloadProgressTracker()
        val unknown = tracker.recordSample(
            jobId = "job_unknown_size",
            bytesDownloaded = 512_000L,
            totalBytes = 0L,
            nowMs = 2_000L
        )
        assertEquals(512_000L, unknown.bytesDownloaded)
        assertEquals(0L, unknown.totalBytes)
        assertEquals(-1L, unknown.etaSeconds)
    }
}
