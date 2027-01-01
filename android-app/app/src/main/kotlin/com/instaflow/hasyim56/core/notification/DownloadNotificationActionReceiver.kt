package com.instaflow.hasyim56.core.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.UUID

/**
 * Internal (exported=false) BroadcastReceiver handling custom notification pill actions:
 * - Cancel active WorkManager download job
 * - Dismiss a finished/failed/cancelled status notification
 */
class DownloadNotificationActionReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface NotificationHelperEntryPoint {
        fun downloadNotificationHelper(): DownloadNotificationHelper
    }

    companion object {
        const val ACTION_CANCEL_JOB = "com.instaflow.hasyim56.action.CANCEL_DOWNLOAD_NOTIFICATION"
        const val ACTION_DISMISS_NOTIF = "com.instaflow.hasyim56.action.DISMISS_DOWNLOAD_NOTIFICATION"

        const val EXTRA_JOB_ID = "extra_job_id"
        const val EXTRA_WORK_ID = "extra_work_id"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
        const val EXTRA_TITLE = "extra_title"
    }

    private fun resolveHelper(context: Context): DownloadNotificationHelper {
        val appContext = context.applicationContext ?: context
        return runCatching {
            EntryPointAccessors.fromApplication(
                appContext,
                NotificationHelperEntryPoint::class.java
            ).downloadNotificationHelper()
        }.getOrElse {
            DownloadNotificationHelper(appContext)
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            ACTION_CANCEL_JOB -> {
                val workIdRaw = intent.getStringExtra(EXTRA_WORK_ID)
                val jobId = intent.getStringExtra(EXTRA_JOB_ID).orEmpty()
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                if (!workIdRaw.isNullOrBlank()) {
                    runCatching {
                        WorkManager.getInstance(context).cancelWorkById(UUID.fromString(workIdRaw))
                    }
                }
                if (jobId.isNotBlank()) {
                    val helper = resolveHelper(context)
                    helper.showCancelledNotification(
                        jobId = jobId,
                        title = title.ifBlank { jobId },
                        notificationsEnabled = true
                    )
                }
            }
            ACTION_DISMISS_NOTIF -> {
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, 0)
                if (notifId != 0) {
                    runCatching {
                        NotificationManagerCompat.from(context).cancel(notifId)
                    }
                }
            }
        }
    }
}
