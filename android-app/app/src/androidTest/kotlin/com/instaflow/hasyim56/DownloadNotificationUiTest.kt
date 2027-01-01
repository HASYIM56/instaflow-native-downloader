package com.instaflow.hasyim56

import android.app.Notification
import android.content.Context
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.instaflow.hasyim56.core.notification.DownloadNotificationHelper
import com.instaflow.hasyim56.core.notification.NotificationDownloadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * Instrumentation tests verifying real Android RemoteViews inflation, ProgressBar updates,
 * foreground-service notification flags, and state transitions across API 26–35 SystemUI contracts.
 */
@RunWith(AndroidJUnit4::class)
@Suppress("DEPRECATION")
class DownloadNotificationUiTest {

    private fun targetContext(): Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun buildProgressNotification_attachesInflatableCollapsedAndExpandedRemoteViewsWithNativeProgressBar() {
        val context = targetContext()
        val helper = DownloadNotificationHelper(context)
        val workId = UUID.randomUUID()

        val notification = helper.buildProgressNotification(
            jobId = "ui_test_job_1",
            workId = workId,
            title = "InstaFlow · test_clip.mp4",
            statusText = "Downloading media (42%)",
            progress = 42,
            customBarEnabled = true,
            state = NotificationDownloadState.DOWNLOADING,
            platformLabel = "Instagram",
            formatBadge = "MP4"
        )

        assertTrue(
            "Ongoing flag must be set during active download",
            (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        )
        assertTrue(
            "Only-alert-once flag must be set for smooth progress updates",
            (notification.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0
        )
        assertEquals(NotificationCompat.CATEGORY_PROGRESS, notification.category)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertEquals(
                Notification.FOREGROUND_SERVICE_IMMEDIATE,
                notification.foregroundServiceBehavior
            )
        }

        val compactRemoteViews = notification.contentView
        val bigRemoteViews = notification.bigContentView
        assertNotNull("Collapsed custom RemoteViews must be attached", compactRemoteViews)
        assertNotNull("Expanded custom RemoteViews must be attached", bigRemoteViews)

        val parent = FrameLayout(context)
        val compactRoot = compactRemoteViews!!.apply(context, parent)
        val compactBar = compactRoot.findViewById<ProgressBar>(R.id.island_progress_bar)
        val compactPercent = compactRoot.findViewById<TextView>(R.id.island_percent)
        assertNotNull(compactBar)
        assertEquals(View.VISIBLE, compactBar.visibility)
        assertEquals(42, compactBar.progress)
        assertEquals("42%", compactPercent.text.toString())

        val expandedRoot = bigRemoteViews!!.apply(context, parent)
        val expandedBar = expandedRoot.findViewById<ProgressBar>(R.id.island_progress_bar)
        val expandedPercent = expandedRoot.findViewById<TextView>(R.id.island_percent)
        assertNotNull(expandedBar)
        assertEquals(View.VISIBLE, expandedBar.visibility)
        assertEquals(42, expandedBar.progress)
        assertEquals("42%", expandedPercent.text.toString())
    }

    @Test
    fun buildProgressNotification_handlesIndeterminateAndStandardFallbackCleanly() {
        val context = targetContext()
        val helper = DownloadNotificationHelper(context)
        val workId = UUID.randomUUID()

        val indeterminate = helper.buildProgressNotification(
            jobId = "ui_test_job_indet",
            workId = workId,
            title = "InstaFlow · stream.mp4",
            statusText = "Initializing...",
            progress = 0,
            customBarEnabled = true,
            state = NotificationDownloadState.PREPARING
        )
        val root = indeterminate.contentView!!.apply(context, FrameLayout(context))
        val bar = root.findViewById<ProgressBar>(R.id.island_progress_bar)
        assertEquals(View.VISIBLE, bar.visibility)
        assertTrue("Preparing state at 0% must be indeterminate", bar.isIndeterminate)

        val standard = helper.buildProgressNotification(
            jobId = "ui_test_job_std",
            workId = workId,
            title = "InstaFlow · std.mp4",
            statusText = "Downloading media (65%)",
            progress = 65,
            customBarEnabled = false,
            state = NotificationDownloadState.DOWNLOADING
        )
        assertEquals(65, standard.extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals(100, standard.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(false, standard.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertNotEquals(
            DownloadNotificationHelper.progressNotificationId("ui_test_job_std"),
            DownloadNotificationHelper.statusNotificationId("ui_test_job_std")
        )
    }

    @Test
    fun buildProgressNotification_incrementalUpdatesStayDistinctForConcurrentJobs() {
        val context = targetContext()
        val helper = DownloadNotificationHelper(context)
        val workA = UUID.randomUUID()
        val workB = UUID.randomUUID()

        val idA = DownloadNotificationHelper.progressNotificationId("concurrent_a")
        val idB = DownloadNotificationHelper.progressNotificationId("concurrent_b")
        assertNotEquals(idA, idB)

        val notifA20 = helper.buildProgressNotification(
            jobId = "concurrent_a",
            workId = workA,
            title = "Clip A",
            statusText = "Downloading (20%)",
            progress = 20,
            customBarEnabled = true
        )
        val notifB80 = helper.buildProgressNotification(
            jobId = "concurrent_b",
            workId = workB,
            title = "Clip B",
            statusText = "Downloading (80%)",
            progress = 80,
            customBarEnabled = true
        )

        val rootA = notifA20.contentView!!.apply(context, FrameLayout(context))
        val rootB = notifB80.contentView!!.apply(context, FrameLayout(context))
        assertEquals(20, rootA.findViewById<ProgressBar>(R.id.island_progress_bar).progress)
        assertEquals(80, rootB.findViewById<ProgressBar>(R.id.island_progress_bar).progress)
    }
}
