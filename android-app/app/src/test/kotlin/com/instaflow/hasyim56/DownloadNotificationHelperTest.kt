package com.instaflow.hasyim56

import android.content.Context
import com.instaflow.hasyim56.core.notification.DownloadNotificationHelper
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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
}
