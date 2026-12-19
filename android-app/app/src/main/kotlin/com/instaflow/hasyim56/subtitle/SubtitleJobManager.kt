package com.instaflow.hasyim56.subtitle

import android.net.Uri
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.subtitle.model.ModelManager
import com.instaflow.hasyim56.subtitle.model.ModelStatusInfo
import com.instaflow.hasyim56.subtitle.model.SubtitleJobResult
import com.instaflow.hasyim56.subtitle.model.SubtitleJobState
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import com.instaflow.hasyim56.subtitle.model.SubtitlePipelineStage
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

interface SubtitleEventListener {
    fun onTranscriptionState(state: SubtitleJobState)
    fun onTranslationProgress(jobId: String, completed: Int, total: Int)
}

class SubtitleJobManager(
    private val workManager: WorkManager,
    private val subtitleManager: SubtitleManager,
    private val modelManager: ModelManager
) {
    companion object {
        private const val TAG = "SubtitleJobManager"
        private const val UNIQUE_WORK_PREFIX = "subtitle_job_"
    }

    private val _currentJob = MutableStateFlow(SubtitleJobState())
    val currentJob: StateFlow<SubtitleJobState> = _currentJob.asStateFlow()

    val modelStatuses: StateFlow<Map<WhisperModelId, ModelStatusInfo>>
        get() = modelManager.statuses

    private val stateLock = Any()
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val activeSourceUris = ConcurrentHashMap.newKeySet<String>()
    private val activeJobUris = ConcurrentHashMap<String, String>()

    @Volatile
    private var eventListener: SubtitleEventListener? = null

    fun setEventListener(listener: SubtitleEventListener?) {
        eventListener = listener
    }

    fun startSubtitleJob(
        sourceUri: Uri,
        mediaTitle: String,
        settings: SubtitleSettings,
        outputTypeOverride: SubtitleOutputType? = null
    ): Result<String> {
        if (!settings.enabled) {
            return Result.failure(IllegalStateException("AI_SUBTITLE_DISABLED: Aktifkan fitur AI Subtitle terlebih dahulu."))
        }

        val effectiveSettings = if (outputTypeOverride != null) {
            settings.copy(outputType = outputTypeOverride)
        } else {
            settings
        }

        val uriStr = sourceUri.toString()
        val jobId: String
        val initialState: SubtitleJobState
        synchronized(stateLock) {
            val current = _currentJob.value
            if (!current.isRunning && activeJobUris.isEmpty()) {
                activeSourceUris.clear()
            } else if ((current.isRunning && current.sourceUri == uriStr) || activeSourceUris.contains(uriStr)) {
                return Result.failure(IllegalStateException("JOB_ALREADY_RUNNING: Proses subtitle untuk video ini sudah berjalan."))
            }

            jobId = "sub_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            activeSourceUris.add(uriStr)
            activeJobUris[jobId] = uriStr

            initialState = SubtitleJobState(
                jobId = jobId,
                mediaTitle = mediaTitle,
                sourceUri = uriStr,
                stage = SubtitlePipelineStage.PREPARING_VIDEO,
                progressPercent = null
            )
            _currentJob.value = initialState
        }
        eventListener?.onTranscriptionState(initialState)

        val workRequest = OneTimeWorkRequestBuilder<SubtitleWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                workDataOf(
                    SubtitleWorker.KEY_JOB_ID to jobId,
                    SubtitleWorker.KEY_SOURCE_URI to uriStr,
                    SubtitleWorker.KEY_MEDIA_TITLE to mediaTitle,
                    SubtitleWorker.KEY_MODEL_ID to effectiveSettings.effectiveModel().id,
                    SubtitleWorker.KEY_MODE to effectiveSettings.mode.id,
                    SubtitleWorker.KEY_SOURCE_LANG to effectiveSettings.sourceLanguage.code,
                    SubtitleWorker.KEY_TARGET_LANG to effectiveSettings.targetLanguage.code,
                    SubtitleWorker.KEY_AUTO_TRANSLATE to effectiveSettings.translateOutputInAutoMode,
                    SubtitleWorker.KEY_FORMAT to effectiveSettings.format.ext,
                    SubtitleWorker.KEY_OUTPUT_TYPE to effectiveSettings.outputType.id
                )
            )
            .addTag("instaflow_ai_subtitle")
            .addTag("subtitle_$jobId")
            .build()

        val uniqueName = "$UNIQUE_WORK_PREFIX${uriStr.hashCode()}"
        return runCatching {
            workManager.enqueueUniqueWork(uniqueName, ExistingWorkPolicy.REPLACE, workRequest)
            InstaFlowLog.i(
                TAG,
                "Enqueued AI Subtitle jobId=$jobId work=$uniqueName outputType=${effectiveSettings.outputType.id} uri=$uriStr"
            )
            jobId
        }.onFailure { err ->
            var failedState: SubtitleJobState? = null
            synchronized(stateLock) {
                activeJobUris.remove(jobId)
                activeSourceUris.remove(uriStr)
                if (_currentJob.value.jobId == jobId) {
                    failedState = initialState.copy(
                        stage = SubtitlePipelineStage.FAILED,
                        errorCode = "ENQUEUE_FAILED",
                        errorMessage = err.message ?: "Gagal menjadwalkan tugas AI Subtitle."
                    )
                    _currentJob.value = failedState!!
                }
            }
            failedState?.let { eventListener?.onTranscriptionState(it) }
        }
    }

    fun cancelJob(jobId: String? = null) {
        val targetId = synchronized(stateLock) {
            jobId?.takeIf { it.isNotBlank() } ?: _currentJob.value.jobId
        }
        if (targetId.isBlank()) return

        cancelFlags[targetId]?.set(true)
        val isKnownActive = targetId == _currentJob.value.jobId ||
            cancelFlags.containsKey(targetId) ||
            activeJobUris.containsKey(targetId)
        if (isKnownActive) {
            subtitleManager.cancelActiveProcessing()
        }
        workManager.cancelAllWorkByTag("subtitle_$targetId")

        var cancelledState: SubtitleJobState? = null
        synchronized(stateLock) {
            val mappedUri = activeJobUris.remove(targetId)
            if (mappedUri != null) {
                activeSourceUris.remove(mappedUri)
            }
            val cur = _currentJob.value
            if (cur.jobId == targetId) {
                activeSourceUris.remove(cur.sourceUri)
                if (cur.isRunning) {
                    cancelledState = cur.copy(
                        stage = SubtitlePipelineStage.CANCELLED,
                        progressPercent = null,
                        errorCode = "CANCELLED",
                        errorMessage = "Proses AI Subtitle dibatalkan."
                    )
                    _currentJob.value = cancelledState!!
                }
            }
        }
        cancelledState?.let { eventListener?.onTranscriptionState(it) }
    }

    internal fun registerCancellationFlag(jobId: String, flag: AtomicBoolean) {
        cancelFlags[jobId] = flag
    }

    internal fun unregisterCancellationFlag(jobId: String) {
        cancelFlags.remove(jobId)
    }

    internal fun markJobCancelledIfStillRunning(jobId: String, sourceUri: String?) {
        var cancelledState: SubtitleJobState? = null
        synchronized(stateLock) {
            activeJobUris.remove(jobId)?.let { activeSourceUris.remove(it) }
            if (!sourceUri.isNullOrBlank()) {
                activeSourceUris.remove(sourceUri)
            }
            val cur = _currentJob.value
            if (cur.jobId == jobId && cur.isRunning) {
                cancelledState = cur.copy(
                    stage = SubtitlePipelineStage.CANCELLED,
                    progressPercent = null,
                    errorCode = "CANCELLED",
                    errorMessage = "Proses AI Subtitle dibatalkan."
                )
                _currentJob.value = cancelledState!!
            }
        }
        cancelledState?.let { eventListener?.onTranscriptionState(it) }
    }

    internal fun markJobFailedIfStillRunning(jobId: String, sourceUri: String?, failureMessage: String) {
        var failedState: SubtitleJobState? = null
        synchronized(stateLock) {
            activeJobUris.remove(jobId)?.let { activeSourceUris.remove(it) }
            if (!sourceUri.isNullOrBlank()) {
                activeSourceUris.remove(sourceUri)
            }
            val cur = _currentJob.value
            if (cur.jobId == jobId && cur.isRunning) {
                failedState = cur.copy(
                    stage = SubtitlePipelineStage.FAILED,
                    progressPercent = null,
                    errorCode = "WORKER_ABORTED",
                    errorMessage = failureMessage
                )
                _currentJob.value = failedState!!
            }
        }
        failedState?.let { eventListener?.onTranscriptionState(it) }
    }

    internal fun releaseSourceUri(sourceUri: String?, failureMessage: String? = null, jobId: String? = null) {
        var failedState: SubtitleJobState? = null
        synchronized(stateLock) {
            if (!jobId.isNullOrBlank()) {
                activeJobUris.remove(jobId)?.let { activeSourceUris.remove(it) }
            }
            if (!sourceUri.isNullOrBlank()) {
                activeSourceUris.remove(sourceUri)
            }
            if (failureMessage != null) {
                val cur = _currentJob.value
                val matchesJob = jobId == null || cur.jobId == jobId
                val matchesUri = sourceUri == null || cur.sourceUri == sourceUri
                if (cur.isRunning && matchesJob && matchesUri) {
                    failedState = cur.copy(
                        stage = SubtitlePipelineStage.FAILED,
                        progressPercent = null,
                        errorCode = "WORKER_ABORTED",
                        errorMessage = failureMessage
                    )
                    _currentJob.value = failedState!!
                }
            }
        }
        failedState?.let { eventListener?.onTranscriptionState(it) }
    }

    internal fun cancelActiveEngine() {
        subtitleManager.cancelActiveProcessing()
    }

    internal suspend fun executeFromWorker(
        jobId: String,
        sourceUri: Uri,
        mediaTitle: String,
        settings: SubtitleSettings,
        cancellationFlag: AtomicBoolean,
        onState: suspend (SubtitleJobState) -> Unit
    ): SubtitleJobResult {
        val uriStr = sourceUri.toString()
        synchronized(stateLock) {
            activeJobUris[jobId] = uriStr
            activeSourceUris.add(uriStr)
        }
        try {
            return subtitleManager.runPipeline(
                jobId = jobId,
                sourceUri = sourceUri,
                mediaTitle = mediaTitle,
                settings = settings,
                cancellationFlag = cancellationFlag,
                sink = object : SubtitleProgressSink {
                    override suspend fun onStateChanged(state: SubtitleJobState) {
                        val shouldPublish = synchronized(stateLock) {
                            val cur = _currentJob.value
                            if (cur.jobId == jobId || cur.jobId.isBlank() || !cur.isRunning) {
                                _currentJob.value = state
                                true
                            } else {
                                false
                            }
                        }
                        if (shouldPublish) {
                            eventListener?.onTranscriptionState(state)
                        }
                        onState(state)
                    }

                    override suspend fun onTranslationProgress(jobId: String, completed: Int, total: Int) {
                        eventListener?.onTranslationProgress(jobId, completed, total)
                    }
                }
            )
        } finally {
            synchronized(stateLock) {
                activeJobUris.remove(jobId)
                activeSourceUris.remove(uriStr)
            }
        }
    }
}
