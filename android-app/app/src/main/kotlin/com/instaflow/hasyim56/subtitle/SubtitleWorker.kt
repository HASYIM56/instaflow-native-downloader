package com.instaflow.hasyim56.subtitle

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.instaflow.hasyim56.core.datastore.UserPreferencesStore
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.core.notification.DownloadNotificationHelper
import com.instaflow.hasyim56.subtitle.model.SubtitleFormat
import com.instaflow.hasyim56.subtitle.model.SubtitleJobState
import com.instaflow.hasyim56.subtitle.model.SubtitleLanguage
import com.instaflow.hasyim56.subtitle.model.SubtitleMode
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import com.instaflow.hasyim56.subtitle.model.SubtitlePipelineStage
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.atomic.AtomicBoolean

@HiltWorker
class SubtitleWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val subtitleJobManager: SubtitleJobManager,
    private val preferencesStore: UserPreferencesStore,
    private val notificationHelper: DownloadNotificationHelper
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "SubtitleWorker"
        const val KEY_JOB_ID = "subtitle_job_id"
        const val KEY_SOURCE_URI = "subtitle_source_uri"
        const val KEY_MEDIA_TITLE = "subtitle_media_title"
        const val KEY_MODEL_ID = "subtitle_model_id"
        const val KEY_MODE = "subtitle_mode"
        const val KEY_SOURCE_LANG = "subtitle_source_lang"
        const val KEY_TARGET_LANG = "subtitle_target_lang"
        const val KEY_AUTO_TRANSLATE = "subtitle_auto_translate"
        const val KEY_FORMAT = "subtitle_format"
        const val KEY_OUTPUT_TYPE = "subtitle_output_type"
        const val KEY_PROGRESS = "subtitle_progress"
        const val KEY_STAGE = "subtitle_stage"
        private const val WORKER_IPC_THROTTLE_MS = 350L
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        notificationHelper.ensureChannels()
        val jobId = inputData.getString(KEY_JOB_ID) ?: "subtitle"
        val title = inputData.getString(KEY_MEDIA_TITLE) ?: "AI Subtitle"
        return createForegroundInfo(jobId, title, "Menyiapkan video...", 0)
    }

    override suspend fun doWork(): Result {
        val startedAtMs = System.currentTimeMillis()
        val jobId = inputData.getString(KEY_JOB_ID)
        val rawUri = inputData.getString(KEY_SOURCE_URI)
        if (jobId == null || rawUri == null) {
            subtitleJobManager.releaseSourceUri(rawUri, "Parameter tugas AI Subtitle tidak lengkap.", jobId)
            return Result.failure()
        }
        val mediaTitle = inputData.getString(KEY_MEDIA_TITLE) ?: "InstaFlow Video"
        val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: run {
            subtitleJobManager.releaseSourceUri(rawUri, "URI video tidak valid.", jobId)
            return Result.failure()
        }

        val prefs = runCatching { preferencesStore.preferences.first() }.getOrNull()
        val fallbackOutputType = prefs?.aiSubtitleSettings?.outputType ?: SubtitleOutputType.HARD_SUBTITLE
        val outputTypeRaw = inputData.getString(KEY_OUTPUT_TYPE)
        val settings = SubtitleSettings(
            enabled = prefs?.aiSubtitleSettings?.enabled ?: true,
            modelId = WhisperModelId.fromId(inputData.getString(KEY_MODEL_ID)),
            mode = SubtitleMode.fromId(inputData.getString(KEY_MODE)),
            sourceLanguage = SubtitleLanguage.fromCode(inputData.getString(KEY_SOURCE_LANG)),
            targetLanguage = SubtitleLanguage.fromCode(inputData.getString(KEY_TARGET_LANG)),
            translateOutputInAutoMode = inputData.getBoolean(KEY_AUTO_TRANSLATE, false),
            format = SubtitleFormat.fromExt(inputData.getString(KEY_FORMAT)),
            outputType = if (outputTypeRaw != null) {
                SubtitleOutputType.fromId(outputTypeRaw)
            } else {
                fallbackOutputType
            }
        )

        if (!settings.enabled) {
            InstaFlowLog.i(TAG, "AI Subtitle disabled; aborting worker jobId=$jobId")
            subtitleJobManager.releaseSourceUri(rawUri, "Fitur AI Subtitle sedang nonaktif.", jobId)
            return Result.failure()
        }

        InstaFlowLog.i(
            TAG,
            "SubtitleWorker start jobId=$jobId attempt=$runAttemptCount outputType=${settings.outputType.id} uri=$rawUri"
        )
        notificationHelper.ensureChannels()
        val notificationsEnabled = prefs?.notificationsEnabled ?: true
        val cancelFlag = AtomicBoolean(false)
        subtitleJobManager.registerCancellationFlag(jobId, cancelFlag)

        val cancelHook = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null || isStopped) {
                cancelFlag.set(true)
                subtitleJobManager.cancelActiveEngine()
            }
        }

        var lastIpcStage: SubtitlePipelineStage? = null
        var lastIpcPct = -1
        var lastIpcAtMs = 0L

        return try {
            val result = subtitleJobManager.executeFromWorker(
                jobId = jobId,
                sourceUri = uri,
                mediaTitle = mediaTitle,
                settings = settings,
                cancellationFlag = cancelFlag,
                onState = { state: SubtitleJobState ->
                    if (isStopped) {
                        cancelFlag.set(true)
                        subtitleJobManager.cancelActiveEngine()
                    }
                    val pct = state.progressPercent ?: 0
                    val now = System.currentTimeMillis()
                    val stageChanged = state.stage != lastIpcStage
                    val pctDelta = kotlin.math.abs(pct - lastIpcPct) >= 3
                    val elapsed = now - lastIpcAtMs >= WORKER_IPC_THROTTLE_MS

                    if (stageChanged || pctDelta || elapsed || !state.isRunning) {
                        lastIpcStage = state.stage
                        lastIpcPct = pct
                        lastIpcAtMs = now
                        runCatching {
                            setProgress(
                                workDataOf(
                                    KEY_PROGRESS to pct,
                                    KEY_STAGE to state.stage.name
                                )
                            )
                        }
                        if (state.isRunning) {
                            publishNotification(
                                jobId = jobId,
                                title = mediaTitle,
                                statusText = state.stage.label,
                                progress = pct,
                                notificationsEnabled = notificationsEnabled
                            )
                        }
                    }
                }
            )
            notificationHelper.cancelProgressNotification("sub_$jobId")
            if (isStopped || cancelFlag.get()) {
                InstaFlowLog.w(TAG, "SubtitleWorker stopped before returning success jobId=$jobId elapsedMs=${System.currentTimeMillis() - startedAtMs}")
                subtitleJobManager.markJobCancelledIfStillRunning(jobId, rawUri)
                return Result.failure()
            }
            InstaFlowLog.i(
                TAG,
                "SubtitleWorker success jobId=$jobId outputUri=${result.outputUri} elapsedMs=${System.currentTimeMillis() - startedAtMs}"
            )
            Result.success(
                workDataOf(
                    "subtitle_uri" to result.outputUri,
                    "subtitle_file_name" to result.fileName,
                    "video_output_uri" to result.videoOutputUri,
                    "subtitle_output_uri" to result.subtitleOutputUri,
                    "output_type" to result.outputType.id
                )
            )
        } catch (_: CancellationException) {
            InstaFlowLog.w(TAG, "SubtitleWorker cancelled jobId=$jobId elapsedMs=${System.currentTimeMillis() - startedAtMs}")
            subtitleJobManager.markJobCancelledIfStillRunning(jobId, rawUri)
            notificationHelper.cancelProgressNotification("sub_$jobId")
            Result.failure()
        } catch (t: Throwable) {
            val errMsg = t.message ?: "Proses AI Subtitle gagal."
            InstaFlowLog.e(TAG, "SubtitleWorker failed jobId=$jobId elapsedMs=${System.currentTimeMillis() - startedAtMs}", t)
            subtitleJobManager.markJobFailedIfStillRunning(jobId, rawUri, errMsg)
            notificationHelper.cancelProgressNotification("sub_$jobId")
            Result.failure(workDataOf("error" to errMsg))
        } finally {
            cancelHook?.dispose()
            subtitleJobManager.releaseSourceUri(rawUri, jobId = jobId)
            subtitleJobManager.unregisterCancellationFlag(jobId)
        }
    }

    private suspend fun publishNotification(
        jobId: String,
        title: String,
        statusText: String,
        progress: Int,
        notificationsEnabled: Boolean
    ) {
        var fgFailed = false
        try {
            setForeground(createForegroundInfo(jobId, title, statusText, progress))
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            fgFailed = true
        }
        if (fgFailed) {
            notificationHelper.showOrUpdateProgressNotification(
                jobId = "sub_$jobId",
                workId = id,
                title = "AI Subtitle · $title",
                statusText = statusText,
                progress = progress,
                notificationsEnabled = notificationsEnabled
            )
        }
    }

    private fun createForegroundInfo(
        jobId: String,
        title: String,
        statusText: String,
        progress: Int
    ): ForegroundInfo {
        val notification = notificationHelper.buildProgressNotification(
            jobId = jobId,
            workId = id,
            title = "AI Subtitle · $title",
            statusText = statusText,
            progress = progress
        )
        val notifId = ("sub_$jobId").hashCode()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification)
        }
    }
}
