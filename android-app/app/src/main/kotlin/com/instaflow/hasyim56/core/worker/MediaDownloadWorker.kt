package com.instaflow.hasyim56.core.worker

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.StatFs
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56LocalMediaEngine
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StorageManager
import com.instaflow.hasyim56.core.database.DownloadHistoryDao
import com.instaflow.hasyim56.core.datastore.UserPreferencesStore
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.core.media.MediaStoreSaver
import com.instaflow.hasyim56.core.network.InstaFlowApi
import com.instaflow.hasyim56.core.notification.CustomNotificationThemeResolver
import com.instaflow.hasyim56.core.notification.DownloadNotificationHelper
import com.instaflow.hasyim56.core.notification.NotificationDownloadState
import com.instaflow.hasyim56.core.notification.NotificationJobMetadata
import com.instaflow.hasyim56.core.notification.NotificationThumbnailLoader
import com.instaflow.hasyim56.domain.duplicate.FileSchemeLocalFileInspector
import com.instaflow.hasyim56.domain.validator.TikTokUrlValidator
import com.instaflow.hasyim56.domain.validator.YouTubeUrlValidator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

@HiltWorker
class MediaDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val api: InstaFlowApi,
    private val dao: DownloadHistoryDao,
    private val mediaStoreSaver: MediaStoreSaver,
    private val localEngine: Hasyim56LocalMediaEngine,
    private val storageManager: Hasyim56StorageManager,
    private val preferencesStore: UserPreferencesStore,
    private val notificationHelper: DownloadNotificationHelper
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "MediaDownloadWorker"
        private const val MIN_REQUIRED_STORAGE_BYTES = 16L * 1024L * 1024L
        private const val MAX_RETRY_ATTEMPTS = 3
        private const val REMOTE_STALL_TIMEOUT_MS = 180_000L
        private const val REMOTE_MAX_TOTAL_MS = 3_600_000L
        private const val NOTIF_MIN_INTERVAL_MS = 450L

        const val KEY_JOB_ID = "job_id"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_CONTAINER = "container"
        const val KEY_PROGRESS = "progress"
        const val KEY_MODE = "execution_mode"
        const val KEY_URL = "source_url"
        const val KEY_FORMAT_ID = "format_id"
        const val KEY_SUBFOLDER = "target_subfolder"
        const val KEY_AUDIO_TRACK_ID = "audio_track_id"
        const val MODE_LOCAL_CHAQUOPY = "local_chaquopy"
        const val MODE_REMOTE_API = "remote_api"
        const val CHANNEL_ID = DownloadNotificationHelper.CHANNEL_PROGRESS
    }

    private data class ProgressTick(
        val status: String,
        val progress: Int,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val statusText: String
    )

    @Volatile
    private var lastNotifPostMs = 0L

    @Volatile
    private var lastNotifState: NotificationDownloadState? = null

    override suspend fun getForegroundInfo(): ForegroundInfo {
        notificationHelper.ensureChannels()
        val jobId = inputData.getString(KEY_JOB_ID) ?: "instaflow"
        val fileName = inputData.getString(KEY_FILE_NAME) ?: "InstaFlow Media"
        return createForegroundInfo(
            jobId = jobId,
            fileName = fileName,
            statusText = "Initializing download...",
            progress = 0,
            state = NotificationDownloadState.PREPARING
        )
    }

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID) ?: run {
            InstaFlowLog.e(TAG, "Missing job_id in worker inputData")
            return Result.failure()
        }
        val fallbackFileName = inputData.getString(KEY_FILE_NAME) ?: "instaflow_$jobId.mp4"
        val container = inputData.getString(KEY_CONTAINER) ?: "mp4"
        val mode = inputData.getString(KEY_MODE) ?: MODE_REMOTE_API

        InstaFlowLog.i(TAG, "doWork started jobId=$jobId mode=$mode attempt=$runAttemptCount")

        notificationHelper.ensureChannels()
        notificationHelper.clearTerminalState(jobId)
        val notificationsEnabled = runCatching {
            preferencesStore.preferences.first().notificationsEnabled
        }.getOrDefault(true)

        // Preflight check: fail fast with clear error instead of hanging indefinitely in WorkManager QUEUED state
        val availableBytes = checkAvailableStorageBytes()
        if (availableBytes != null && availableBytes < MIN_REQUIRED_STORAGE_BYTES) {
            val mbFree = availableBytes / (1024 * 1024)
            val reason = "Insufficient device storage (${mbFree} MB free). Free up at least 16 MB and retry."
            InstaFlowLog.e(TAG, "Storage preflight failed for jobId=$jobId: $reason")
            dao.markFailedOrCancelled(
                id = jobId,
                status = "FAILED",
                errorCode = "STORAGE_FULL",
                errorMessage = reason,
                updatedAt = System.currentTimeMillis()
            )
            notifyFailure(jobId, fallbackFileName, reason)
            return Result.failure()
        }

        if (isStopped) {
            InstaFlowLog.i(TAG, "jobId=$jobId stopped after preflight before INITIALIZING")
            return Result.failure()
        }

        // Register real metadata from Room & InputData so notifications never use placeholders
        val thumbScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val registeredThumbUrl = registerJobNotificationMetadata(jobId, fallbackFileName, container)
        if (registeredThumbUrl != null) {
            thumbScope.launch {
                NotificationThumbnailLoader.fetchBlocking(registeredThumbUrl)
            }
        }

        // Transition immediately out of QUEUED -> INITIALIZING so UI and notifications reflect execution start
        try {
            dao.updateProgress(jobId, "INITIALIZING", 2, 0L, 0L, System.currentTimeMillis())
        } catch (ce: CancellationException) {
            thumbScope.cancel()
            throw ce
        } catch (t: Throwable) {
            InstaFlowLog.w(TAG, "Unable to persist INITIALIZING progress for jobId=$jobId", t)
        }
        publishProgressNotification(
            jobId = jobId,
            fileName = fallbackFileName,
            statusText = "Initializing download task...",
            progress = 2,
            notificationsEnabled = notificationsEnabled,
            state = NotificationDownloadState.PREPARING,
            force = true
        )

        if (mode == MODE_LOCAL_CHAQUOPY) {
            return try {
                runLocalChaquopyWork(jobId, fallbackFileName, container, notificationsEnabled)
            } finally {
                thumbScope.cancel()
            }
        }

        return try {
            var completedOnServer = false
            var resolvedFileName = fallbackFileName
            var totalBytes = 0L

            // Poll backend processing state with stall-aware window and cooperative cancellation
            val pollStartMs = System.nanoTime() / 1_000_000L
            var lastRemoteActivityMs = pollStartMs
            var lastRemoteStatus = ""
            var lastRemoteProgress = -1
            var lastRemoteBytes = -1L
            while (true) {
                val nowMs = System.nanoTime() / 1_000_000L
                if ((nowMs - lastRemoteActivityMs) >= REMOTE_STALL_TIMEOUT_MS ||
                    (nowMs - pollStartMs) >= REMOTE_MAX_TOTAL_MS
                ) {
                    break
                }
                if (isStopped) {
                    throw CancellationException("Worker stopped")
                }
                val statusResp = api.getDownloadStatus(jobId)
                if (!statusResp.isSuccessful) {
                    if (statusResp.code() in 500..599 && runAttemptCount < MAX_RETRY_ATTEMPTS) {
                        val reason = "Backend temporary error (HTTP ${statusResp.code()}), retrying..."
                        InstaFlowLog.w(TAG, "jobId=$jobId $reason")
                        dao.updateRecoveryState(
                            id = jobId,
                            status = "QUEUED",
                            progress = 0,
                            attempt = runAttemptCount + 1,
                            errorCode = "HTTP_${statusResp.code()}",
                            errorMessage = reason,
                            updatedAt = System.currentTimeMillis()
                        )
                        return Result.retry()
                    }
                    val reason = "Backend status check failed (HTTP ${statusResp.code()})"
                    InstaFlowLog.e(TAG, "jobId=$jobId $reason")
                    dao.markFailedOrCancelled(
                        jobId,
                        "FAILED",
                        "HTTP_${statusResp.code()}",
                        reason,
                        System.currentTimeMillis()
                    )
                    notifyFailure(jobId, resolvedFileName, reason)
                    return Result.failure()
                }

                val job = statusResp.body() ?: run {
                    val reason = "Backend returned an empty status payload"
                    dao.markFailedOrCancelled(
                        jobId,
                        "FAILED",
                        "EMPTY_RESPONSE",
                        reason,
                        System.currentTimeMillis()
                    )
                    notifyFailure(jobId, resolvedFileName, reason)
                    return Result.failure()
                }
                resolvedFileName = job.fileName ?: fallbackFileName
                totalBytes = job.totalBytes

                when (job.status) {
                    "COMPLETED" -> {
                        completedOnServer = true
                        break
                    }
                    "CANCELLED" -> {
                        notificationHelper.showCancelledNotification(
                            jobId = jobId,
                            title = resolvedFileName,
                            notificationsEnabled = notificationsEnabled
                        )
                        dao.markFailedOrCancelled(
                            jobId,
                            "CANCELLED",
                            "CANCELLED",
                            job.errorMessage ?: "Download cancelled",
                            System.currentTimeMillis()
                        )
                        return Result.failure()
                    }
                    "FAILED" -> {
                        val reason = job.errorMessage ?: "Media processing failed"
                        if (runAttemptCount < 2) {
                            InstaFlowLog.w(TAG, "jobId=$jobId server failed transiently, retrying: $reason")
                            dao.updateRecoveryState(
                                id = jobId,
                                status = "QUEUED",
                                progress = 0,
                                attempt = runAttemptCount + 1,
                                errorCode = job.errorCode ?: "SERVER_FAILED",
                                errorMessage = "Retrying: $reason",
                                updatedAt = System.currentTimeMillis()
                            )
                            return Result.retry()
                        }
                        dao.markFailedOrCancelled(
                            jobId,
                            "FAILED",
                            job.errorCode ?: "SERVER_FAILED",
                            reason,
                            System.currentTimeMillis()
                        )
                        notifyFailure(jobId, resolvedFileName, reason)
                        return Result.failure()
                    }
                    else -> {
                        val progressed = job.status != lastRemoteStatus ||
                            job.progress > lastRemoteProgress ||
                            job.bytesDownloaded > lastRemoteBytes
                        if (progressed) {
                            lastRemoteStatus = job.status
                            lastRemoteProgress = job.progress
                            lastRemoteBytes = job.bytesDownloaded
                            lastRemoteActivityMs = System.nanoTime() / 1_000_000L
                        }
                        val uiProgress = (job.progress * 0.6).toInt().coerceIn(5, 60)
                        dao.updateProgress(
                            jobId,
                            job.status,
                            uiProgress,
                            job.bytesDownloaded,
                            job.totalBytes,
                            System.currentTimeMillis()
                        )
                        setProgress(workDataOf(KEY_PROGRESS to uiProgress))
                        publishProgressNotification(
                            jobId = jobId,
                            fileName = resolvedFileName,
                            statusText = "Processing media ($uiProgress%)",
                            progress = uiProgress,
                            notificationsEnabled = notificationsEnabled,
                            state = mapStatusToNotificationState(job.status),
                            bytesDownloaded = job.bytesDownloaded,
                            totalBytes = job.totalBytes
                        )
                        val elapsedMs = (System.nanoTime() / 1_000_000L) - pollStartMs
                        delay(if (elapsedMs < 30_000L) 450L else 1_000L)
                    }
                }
            }

            if (!completedOnServer) {
                if (runAttemptCount < 2) {
                    dao.updateRecoveryState(
                        id = jobId,
                        status = "QUEUED",
                        progress = 0,
                        attempt = runAttemptCount + 1,
                        errorCode = "TIMEOUT",
                        errorMessage = "Backend processing timed out · Retrying...",
                        updatedAt = System.currentTimeMillis()
                    )
                    return Result.retry()
                }
                dao.markFailedOrCancelled(
                    jobId,
                    "FAILED",
                    "TIMEOUT",
                    "Backend processing timed out",
                    System.currentTimeMillis()
                )
                notifyFailure(jobId, resolvedFileName, "Backend processing timed out")
                return Result.failure()
            }

            // Stream final artifact from backend directly into Android MediaStore on Dispatchers.IO
            val fileResponse = api.streamDownloadFile(jobId)
            val body = fileResponse.body()
            if (!fileResponse.isSuccessful || body == null) {
                val msg = "Unable to stream media file (HTTP ${fileResponse.code()})"
                if (runAttemptCount < 2) {
                    dao.updateRecoveryState(
                        id = jobId,
                        status = "QUEUED",
                        progress = 60,
                        attempt = runAttemptCount + 1,
                        errorCode = "STREAM_ERROR",
                        errorMessage = "$msg · Retrying...",
                        updatedAt = System.currentTimeMillis()
                    )
                    return Result.retry()
                }
                dao.markFailedOrCancelled(
                    jobId,
                    "FAILED",
                    "STREAM_ERROR",
                    msg,
                    System.currentTimeMillis()
                )
                notifyFailure(jobId, resolvedFileName, msg)
                return Result.failure()
            }

            val contentLen = body.contentLength().takeIf { it > 0 } ?: totalBytes
            var writtenTotal = 0L
            var lastNotifPct = -1
            dao.updateProgress(jobId, "SAVING", 60, 0L, contentLen, System.currentTimeMillis())
            publishProgressNotification(
                jobId = jobId,
                fileName = resolvedFileName,
                statusText = "Saving to MediaStore (60%)",
                progress = 60,
                notificationsEnabled = notificationsEnabled,
                state = NotificationDownloadState.DOWNLOADING,
                bytesDownloaded = 0L,
                totalBytes = contentLen,
                force = true
            )

            val subFolder = inputData.getString(KEY_SUBFOLDER)?.takeIf { it.isNotBlank() }
                ?: inputData.getString(KEY_URL)?.let { TikTokUrlValidator.targetFolderFor(it) }
            val savedUri = body.byteStream().use { stream ->
                val onSaveProgress: suspend (Long, Int) -> Unit = { written, streamPct ->
                    writtenTotal = written
                    val combinedPct = (60 + (streamPct * 0.39)).toInt().coerceIn(60, 99)
                    dao.updateProgress(
                        jobId,
                        "SAVING",
                        combinedPct,
                        written,
                        contentLen.coerceAtLeast(written),
                        System.currentTimeMillis()
                    )
                    setProgress(workDataOf(KEY_PROGRESS to combinedPct))
                    if (written > 0L || contentLen > 0L) {
                        notificationHelper.recordDownloadSample(jobId, written, contentLen.coerceAtLeast(written))
                    }
                    if (combinedPct - lastNotifPct >= 2 || combinedPct >= 95) {
                        lastNotifPct = combinedPct
                        publishProgressNotification(
                            jobId = jobId,
                            fileName = resolvedFileName,
                            statusText = "Saving to MediaStore ($combinedPct%)",
                            progress = combinedPct,
                            notificationsEnabled = notificationsEnabled,
                            state = NotificationDownloadState.DOWNLOADING,
                            bytesDownloaded = written,
                            totalBytes = contentLen.coerceAtLeast(written)
                        )
                    }
                }
                if (subFolder != null) {
                    mediaStoreSaver.saveStreamToSubFolder(
                        inputStream = stream,
                        fileName = resolvedFileName,
                        container = container,
                        totalBytes = contentLen,
                        subFolder = subFolder,
                        onProgress = onSaveProgress
                    )
                } else {
                    mediaStoreSaver.saveStream(
                        inputStream = stream,
                        fileName = resolvedFileName,
                        container = container,
                        totalBytes = contentLen,
                        onProgress = onSaveProgress
                    )
                }
            }

            val finalBytes = writtenTotal.takeIf { it > 0L } ?: contentLen
            if (savedUri.toString().isBlank() || finalBytes <= 0L) {
                throw IllegalStateException("OUTPUT_INVALID: MediaStore save produced empty file or blank URI")
            }

            val baseStorageLabel = when {
                container.lowercase() in setOf("m4a", "mp3", "aac", "opus", "ogg", "flac") -> "Music/InstaFlow"
                container.lowercase() in setOf("jpg", "jpeg", "png", "webp") -> "Pictures/InstaFlow"
                else -> "Movies/InstaFlow"
            }
            val storageLabel = if (subFolder != null) "$baseStorageLabel/$subFolder" else baseStorageLabel
            if (isStopped) {
                throw CancellationException("Worker stopped before completion")
            }
            dao.markCompletedWithDetails(
                id = jobId,
                status = "COMPLETED",
                localUri = savedUri.toString(),
                fileName = resolvedFileName,
                storageMode = "scoped_mediastore",
                bytesDownloaded = finalBytes,
                totalBytes = finalBytes,
                updatedAt = System.currentTimeMillis()
            )
            InstaFlowLog.i(TAG, "jobId=$jobId COMPLETED uri=$savedUri bytes=$finalBytes")
            notifyCompletion(jobId, resolvedFileName, storageLabel)
            Result.success(Data.Builder().putString("local_uri", savedUri.toString()).build())
        } catch (ce: CancellationException) {
            val shouldRetry = handleCancellation(jobId, remoteCancel = true)
            if (shouldRetry) Result.retry() else Result.failure()
        } catch (e: Exception) {
            val msg = e.message ?: "Unexpected download error"
            InstaFlowLog.e(TAG, "jobId=$jobId failed in remote work", e)
            if (runAttemptCount < 2) {
                dao.updateRecoveryState(
                    id = jobId,
                    status = "QUEUED",
                    progress = 0,
                    attempt = runAttemptCount + 1,
                    errorCode = "WORKER_RETRY",
                    errorMessage = "Retrying after error: $msg",
                    updatedAt = System.currentTimeMillis()
                )
                Result.retry()
            } else {
                dao.markFailedOrCancelled(
                    jobId,
                    "FAILED",
                    "WORKER_ERROR",
                    msg,
                    System.currentTimeMillis()
                )
                notifyFailure(jobId, fallbackFileName, msg)
                Result.failure()
            }
        } finally {
            thumbScope.cancel()
        }
    }

    private suspend fun runLocalChaquopyWork(
        jobId: String,
        fallbackFileName: String,
        container: String,
        notificationsEnabled: Boolean
    ): Result {
        val url = inputData.getString(KEY_URL)?.takeIf { it.isNotBlank() }
        if (url == null) {
            dao.markFailedOrCancelled(
                jobId,
                "FAILED",
                "INVALID_URL",
                "Missing download source URL",
                System.currentTimeMillis()
            )
            notifyFailure(jobId, fallbackFileName, "Missing download source URL")
            return Result.failure()
        }
        val formatId = inputData.getString(KEY_FORMAT_ID)?.takeIf { it.isNotBlank() } ?: "hd_1080p"
        val audioTrackId = inputData.getString(KEY_AUDIO_TRACK_ID)?.trim()?.takeIf { it.isNotEmpty() }

        // Buffered channel drops only oldest ticks under saturation while preserving stage transitions
        val progressChannel = Channel<ProgressTick>(
            capacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
        val progressScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val collectorJob = progressScope.launch {
            var lastNotificationPct = -1
            var lastNotificationBytes = -1L
            var lastNotificationEmitMs = 0L
            var lastStage = ""
            for (tick in progressChannel) {
                try {
                    dao.updateProgress(
                        jobId,
                        tick.status,
                        tick.progress,
                        tick.bytesDownloaded,
                        tick.totalBytes,
                        System.currentTimeMillis()
                    )
                    setProgress(workDataOf(KEY_PROGRESS to tick.progress))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    InstaFlowLog.w(TAG, "Progress update failure for jobId=$jobId", t)
                }
                if (tick.bytesDownloaded > 0L || tick.totalBytes > 0L) {
                    notificationHelper.recordDownloadSample(jobId, tick.bytesDownloaded, tick.totalBytes)
                }
                val nowMs = System.nanoTime() / 1_000_000L
                val stageChanged = tick.status != lastStage
                val pctMoved = lastNotificationPct < 0 || kotlin.math.abs(tick.progress - lastNotificationPct) >= 2
                val byteHeartbeat = tick.bytesDownloaded > lastNotificationBytes &&
                    (nowMs - lastNotificationEmitMs) >= 800L
                if (stageChanged || pctMoved || byteHeartbeat || tick.progress >= 72) {
                    lastNotificationPct = tick.progress
                    lastNotificationBytes = tick.bytesDownloaded
                    lastNotificationEmitMs = nowMs
                    lastStage = tick.status
                    publishProgressNotification(
                        jobId = jobId,
                        fileName = fallbackFileName,
                        statusText = tick.statusText,
                        progress = tick.progress,
                        notificationsEnabled = notificationsEnabled,
                        state = mapStatusToNotificationState(tick.status),
                        bytesDownloaded = tick.bytesDownloaded,
                        totalBytes = tick.totalBytes,
                        force = stageChanged
                    )
                }
            }
        }

        return try {
            dao.updateProgress(jobId, "INITIALIZING", 3, 0L, 0L, System.currentTimeMillis())
            InstaFlowLog.i(TAG, "jobId=$jobId invoking localEngine.downloadMedia formatId=$formatId")

            val cancelSent = AtomicBoolean(false)
            val downloadResult = localEngine.downloadMedia(
                jobId = jobId,
                normalizedUrl = url,
                formatId = formatId,
                audioTrackId = audioTrackId
            ) { pct, dl, total, stage ->
                if (isStopped) {
                    if (cancelSent.compareAndSet(false, true)) {
                        localEngine.cancelJob(jobId)
                    }
                    return@downloadMedia
                }
                val upperStage = stage.uppercase()
                val mappedStatus = when (upperStage) {
                    "INITIALIZING" -> "INITIALIZING"
                    "VALIDATING", "EXTRACTING" -> "EXTRACTING"
                    "PROCESSING", "MERGING" -> "RUNNING"
                    "FINISHED_DOWNLOAD" -> "SAVING"
                    else -> "DOWNLOADING"
                }
                val uiPct = when (upperStage) {
                    "INITIALIZING" -> 3
                    "VALIDATING" -> 6
                    "EXTRACTING" -> 12
                    "PROCESSING" -> 16
                    "MERGING" -> (70 + ((pct - 89).coerceAtLeast(0) * 5) / 6).coerceIn(70, 75)
                    "FINISHED_DOWNLOAD" -> 75
                    else -> (18 + (pct * 0.57)).toInt().coerceIn(18, 74)
                }
                val labelText = when {
                    upperStage == "MERGING" -> "Merging video and audio ($uiPct%)"
                    mappedStatus == "INITIALIZING" -> "Initializing yt-dlp runtime..."
                    mappedStatus == "EXTRACTING" -> "Extracting media information ($uiPct%)"
                    mappedStatus == "RUNNING" -> "Preparing media stream ($uiPct%)"
                    mappedStatus == "SAVING" -> "Finalizing downloaded media..."
                    else -> "Downloading media ($uiPct%)"
                }
                progressChannel.trySend(
                    ProgressTick(
                        status = mappedStatus,
                        progress = uiPct,
                        bytesDownloaded = dl,
                        totalBytes = total,
                        statusText = labelText
                    )
                )
            }

            // Ensure all queued progress updates drain BEFORE final file validation & completion write
            progressChannel.close()
            collectorJob.join()

            val downloaded = downloadResult.getOrElse { err ->
                val raw = err.message ?: "Embedded yt-dlp download failed"
                val splitIdx = raw.indexOf(':')
                val parsedPrefix = if (splitIdx > 0) raw.substring(0, splitIdx).trim() else ""
                val code = if (parsedPrefix.isNotBlank() && !parsedPrefix.contains(' ')) parsedPrefix else "YTDLP_ERROR"
                val msg = if (splitIdx > 0 && parsedPrefix == code) raw.substring(splitIdx + 1).trim() else raw
                val retryable = code in setOf(
                    "TIMEOUT",
                    "NETWORK_ERROR",
                    "RATE_LIMITED",
                    "OUTPUT_INVALID",
                    "OUTPUT_MISSING",
                    "EXTRACTION_FAILED",
                    "PYTHON_INIT_FAILED"
                )
                InstaFlowLog.w(TAG, "jobId=$jobId engine failure code=$code retryable=$retryable msg=$msg")
                if (code != "CANCELLED" && retryable && runAttemptCount < 2) {
                    notificationHelper.cancelProgressNotification(jobId)
                    dao.updateRecoveryState(
                        id = jobId,
                        status = "QUEUED",
                        progress = 0,
                        attempt = runAttemptCount + 1,
                        errorCode = code,
                        errorMessage = "Retrying (${runAttemptCount + 1}/2): $msg",
                        updatedAt = System.currentTimeMillis()
                    )
                    return Result.retry()
                }
                val status = if (code == "CANCELLED") "CANCELLED" else "FAILED"
                dao.markFailedOrCancelled(jobId, status, code, msg, System.currentTimeMillis())
                if (status == "FAILED") {
                    notifyFailure(jobId, fallbackFileName, msg)
                } else {
                    notificationHelper.showCancelledNotification(
                        jobId = jobId,
                        title = fallbackFileName,
                        notificationsEnabled = notificationsEnabled
                    )
                }
                return Result.failure()
            }

            val actualFileSize = downloaded.file.length().coerceAtLeast(downloaded.sizeBytes)
            if (!downloaded.file.isFile || actualFileSize <= 0L) {
                runCatching { downloaded.file.delete() }
                if (runAttemptCount < 2) {
                    notificationHelper.cancelProgressNotification(jobId)
                    dao.updateRecoveryState(
                        id = jobId,
                        status = "QUEUED",
                        progress = 0,
                        attempt = runAttemptCount + 1,
                        errorCode = "OUTPUT_INVALID",
                        errorMessage = "Downloaded media file was empty · Retrying (${runAttemptCount + 1}/2)",
                        updatedAt = System.currentTimeMillis()
                    )
                    return Result.retry()
                }
                dao.markFailedOrCancelled(
                    jobId,
                    "FAILED",
                    "OUTPUT_INVALID",
                    "Downloaded media file is empty or missing",
                    System.currentTimeMillis()
                )
                notifyFailure(jobId, fallbackFileName, "Downloaded media file is empty or missing")
                return Result.failure()
            }

            val isMultiItem = downloaded.additionalFiles.isNotEmpty()
            val actualContainer = downloaded.container.ifBlank { container }
            val finalFileName = when {
                isMultiItem && downloaded.fileName.isNotBlank() -> downloaded.fileName
                fallbackFileName.endsWith(".$actualContainer", ignoreCase = true) -> fallbackFileName
                else -> fallbackFileName.substringBeforeLast('.') + ".$actualContainer"
            }

            dao.updateProgress(jobId, "SAVING", 76, 0L, actualFileSize, System.currentTimeMillis())
            publishProgressNotification(
                jobId = jobId,
                fileName = finalFileName,
                statusText = if (isMultiItem) {
                    "Saving ${downloaded.additionalFiles.size + 1} items to device (76%)"
                } else {
                    "Saving to device storage (76%)"
                },
                progress = 76,
                notificationsEnabled = notificationsEnabled,
                state = NotificationDownloadState.PROCESSING,
                bytesDownloaded = 0L,
                totalBytes = actualFileSize,
                force = true
            )

            val resolvedSubFolder = inputData.getString(KEY_SUBFOLDER)?.takeIf { it.isNotBlank() }
                ?: downloaded.targetFolder?.takeIf { it.isNotBlank() }
                ?: TikTokUrlValidator.targetFolderFor(url)
            var lastSaveNotifPct = -1
            var lastDbPct = -1
            val totalItemCount = 1 + downloaded.additionalFiles.size
            val onArtifactProgress: suspend (Long, Int) -> Unit = { written, streamPct ->
                val combinedPct = (76 + (streamPct * 0.23)).toInt().coerceIn(76, 99)
                if (combinedPct > lastDbPct) {
                    lastDbPct = combinedPct
                    dao.updateProgress(
                        jobId,
                        "SAVING",
                        combinedPct,
                        written,
                        actualFileSize,
                        System.currentTimeMillis()
                    )
                    setProgress(workDataOf(KEY_PROGRESS to combinedPct))
                }
                if (written > 0L || actualFileSize > 0L) {
                    notificationHelper.recordDownloadSample(jobId, written, actualFileSize)
                }
                if (lastSaveNotifPct < 0 || kotlin.math.abs(combinedPct - lastSaveNotifPct) >= 2 || combinedPct >= 98) {
                    lastSaveNotifPct = combinedPct
                    publishProgressNotification(
                        jobId = jobId,
                        fileName = finalFileName,
                        statusText = "Saving to device ($combinedPct%)",
                        progress = combinedPct,
                        notificationsEnabled = notificationsEnabled,
                        state = NotificationDownloadState.PROCESSING,
                        bytesDownloaded = written,
                        totalBytes = actualFileSize
                    )
                }
            }
            // Save primary artifact via Hasyim56StorageManager (supports SAF & Scoped MediaStore)
            val saved = if (resolvedSubFolder != null) {
                storageManager.saveArtifactToSubFolder(
                    sourceFile = downloaded.file,
                    desiredFileName = finalFileName,
                    container = actualContainer,
                    subFolder = resolvedSubFolder,
                    onProgress = { written, pct ->
                        val scaled = if (isMultiItem) (pct / totalItemCount) else pct
                        onArtifactProgress(written, scaled)
                    }
                )
            } else {
                storageManager.saveArtifact(
                    sourceFile = downloaded.file,
                    desiredFileName = finalFileName,
                    container = actualContainer,
                    onProgress = { written, pct ->
                        val scaled = if (isMultiItem) (pct / totalItemCount) else pct
                        onArtifactProgress(written, scaled)
                    }
                )
            }

            if (saved.uriString.isBlank() || saved.sizeBytes <= 0L) {
                throw IllegalStateException("Storage save returned invalid URI or 0-byte artifact")
            }

            var totalSavedBytes = saved.sizeBytes
            if (isMultiItem) {
                downloaded.additionalFiles.forEachIndexed { idx, extra ->
                    if (!extra.file.isFile || extra.file.length() <= 0L) return@forEachIndexed
                    val itemNumber = idx + 1
                    val extraProgress: suspend (Long, Int) -> Unit = { _, pct ->
                        val overallPct = (((itemNumber * 100) + pct) / totalItemCount).coerceIn(0, 100)
                        onArtifactProgress(totalSavedBytes, overallPct)
                    }
                    val savedExtra = if (resolvedSubFolder != null) {
                        storageManager.saveArtifactToSubFolder(
                            sourceFile = extra.file,
                            desiredFileName = extra.fileName,
                            container = extra.container,
                            subFolder = resolvedSubFolder,
                            onProgress = extraProgress
                        )
                    } else {
                        storageManager.saveArtifact(
                            sourceFile = extra.file,
                            desiredFileName = extra.fileName,
                            container = extra.container,
                            onProgress = extraProgress
                        )
                    }
                    totalSavedBytes += savedExtra.sizeBytes
                }
            }

            val storageLabel = when (saved.storageMode) {
                "storage_access_framework" -> if (resolvedSubFolder != null) "Selected Folder/$resolvedSubFolder" else "Selected Folder"
                else -> {
                    val base = when {
                        actualContainer.lowercase() in setOf("m4a", "mp3", "aac", "opus", "ogg", "flac") -> "Music/InstaFlow"
                        actualContainer.lowercase() in setOf("jpg", "jpeg", "png", "webp") -> "Pictures/InstaFlow"
                        else -> "Movies/InstaFlow"
                    }
                    if (resolvedSubFolder != null) "$base/$resolvedSubFolder" else base
                }
            }
            val displayFileName = if (isMultiItem) {
                "${saved.fileName} (+${downloaded.additionalFiles.size} more)"
            } else {
                saved.fileName
            }

            if (isStopped) {
                throw CancellationException("Worker stopped before completion")
            }
            dao.markCompletedWithDetails(
                id = jobId,
                status = "COMPLETED",
                localUri = saved.uriString,
                fileName = displayFileName,
                storageMode = saved.storageMode,
                bytesDownloaded = totalSavedBytes,
                totalBytes = totalSavedBytes,
                updatedAt = System.currentTimeMillis()
            )
            // Fail-safe content checksum for duplicate detection (never blocks or fails the download)
            if (!isMultiItem && downloaded.file.isFile && downloaded.file.length() in 1L..(100L * 1024L * 1024L)) {
                runCatching {
                    val sha = FileSchemeLocalFileInspector.sha256OfFile(downloaded.file)
                    dao.updateContentChecksum(jobId, sha)
                }.onFailure { err ->
                    InstaFlowLog.w(TAG, "Unable to compute optional content checksum for jobId=$jobId", err)
                }
            }
            InstaFlowLog.i(TAG, "jobId=$jobId COMPLETED mode=${saved.storageMode} uri=${saved.uriString} items=$totalItemCount bytes=$totalSavedBytes")
            notifyCompletion(jobId, displayFileName, storageLabel)
            Result.success(Data.Builder().putString("local_uri", saved.uriString).build())
        } catch (ce: CancellationException) {
            progressChannel.close()
            progressScope.cancel()
            localEngine.cancelJob(jobId)
            val shouldRetry = handleCancellation(jobId, remoteCancel = false)
            if (shouldRetry) Result.retry() else Result.failure()
        } catch (e: Throwable) {
            progressChannel.close()
            val msg = e.message ?: "Unexpected local download error"
            InstaFlowLog.e(TAG, "jobId=$jobId unexpected error in local worker", e)
            if (runAttemptCount < 1) {
                notificationHelper.cancelProgressNotification(jobId)
                dao.updateRecoveryState(
                    id = jobId,
                    status = "QUEUED",
                    progress = 0,
                    attempt = runAttemptCount + 1,
                    errorCode = "WORKER_RETRY",
                    errorMessage = "Retrying after error: $msg",
                    updatedAt = System.currentTimeMillis()
                )
                Result.retry()
            } else {
                dao.markFailedOrCancelled(
                    jobId,
                    "FAILED",
                    "WORKER_ERROR",
                    msg,
                    System.currentTimeMillis()
                )
                notifyFailure(jobId, fallbackFileName, msg)
                Result.failure()
            }
        } finally {
            progressChannel.close()
            progressScope.cancel()
        }
    }

    /**
     * Returns true if WorkManager stopped this worker due to OS preemption/constraints and should retry,
     * or false if the job was explicitly cancelled or exhausted retry attempts.
     */
    private suspend fun handleCancellation(jobId: String, remoteCancel: Boolean): Boolean {
        notificationHelper.cancelProgressNotification(jobId)
        val current = runCatching { dao.getById(jobId) }.getOrNull()
        val systemPreempted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            stopReason != WorkInfo.STOP_REASON_NOT_STOPPED &&
            stopReason != WorkInfo.STOP_REASON_CANCELLED_BY_APP &&
            current?.status?.uppercase() != "CANCELLED"

        if (systemPreempted) {
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                InstaFlowLog.w(TAG, "jobId=$jobId preempted by OS (stopReason=$stopReason); scheduling retry")
                dao.updateRecoveryState(
                    id = jobId,
                    status = "QUEUED",
                    progress = current?.progress ?: 0,
                    attempt = runAttemptCount + 1,
                    errorCode = "PAUSED_BY_SYSTEM",
                    errorMessage = "Paused by Android background limits · Resuming automatically",
                    updatedAt = System.currentTimeMillis()
                )
                return true
            }
            val msg = "Download interrupted repeatedly by Android background limits (reason=$stopReason)"
            InstaFlowLog.e(TAG, "jobId=$jobId $msg")
            dao.markFailedOrCancelled(
                jobId,
                "FAILED",
                "SYSTEM_PREEMPTED",
                msg,
                System.currentTimeMillis()
            )
            return false
        }

        InstaFlowLog.i(TAG, "jobId=$jobId cancelled (remoteCancel=$remoteCancel)")
        if (remoteCancel) {
            runCatching { api.cancelDownload(jobId) }
        }
        dao.markFailedOrCancelled(
            jobId,
            "CANCELLED",
            "CANCELLED",
            "Download cancelled",
            System.currentTimeMillis()
        )
        return false
    }

    private fun checkAvailableStorageBytes(): Long? {
        return runCatching {
            val dir = applicationContext.filesDir ?: return null
            if (!dir.exists()) return null
            val stat = StatFs(dir.absolutePath)
            if (stat.totalBytes <= 0L) return null
            stat.availableBytes
        }.getOrNull()
    }

    private suspend fun registerJobNotificationMetadata(
        jobId: String,
        fallbackFileName: String,
        container: String
    ): String? {
        val record = runCatching { dao.getById(jobId) }.getOrNull()
        val sourceUrl = inputData.getString(KEY_URL)?.takeIf { it.isNotBlank() } ?: record?.normalizedUrl
        val resolvedFile = record?.fileName?.takeIf { it.isNotBlank() } ?: fallbackFileName
        val resolvedTitle = record?.caption
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.lineSequence()
            ?.firstOrNull()
            ?.trim()
            ?.take(80)
            ?: resolvedFile
        val resolvedContainer = record?.container?.takeIf { it.isNotBlank() } ?: container
        val formatId = record?.formatId ?: inputData.getString(KEY_FORMAT_ID)
        val platformLabel = CustomNotificationThemeResolver.resolvePlatformLabel(
            sourceUrl,
            record?.authorHandle,
            resolvedFile
        )
        val formatBadge = CustomNotificationThemeResolver.resolveFormatBadge(
            resolvedFile,
            resolvedContainer
        )
        val resolutionBadge = CustomNotificationThemeResolver.parseResolutionBadge(
            record?.formatLabel,
            formatId
        )
        val codecBadge = CustomNotificationThemeResolver.parseCodecBadge(
            record?.formatLabel,
            resolvedContainer
        )
        val thumbUrl = record?.thumbnailUrl
            ?.trim()
            ?.takeIf { it.startsWith("https://", ignoreCase = true) }

        runCatching {
            notificationHelper.registerJobMetadata(
                NotificationJobMetadata(
                    jobId = jobId,
                    title = resolvedTitle,
                    fileName = resolvedFile,
                    platformLabel = platformLabel,
                    formatBadge = formatBadge,
                    resolutionBadge = resolutionBadge.takeIf { it.isNotBlank() },
                    codecBadge = codecBadge.takeIf { it.isNotBlank() },
                    thumbnailUrl = thumbUrl,
                    totalBytes = record?.totalBytes ?: 0L
                )
            )
        }
        return thumbUrl
    }

    private fun mapStatusToNotificationState(status: String): NotificationDownloadState {
        return when (status.trim().uppercase()) {
            "INITIALIZING", "QUEUED", "VALIDATING", "EXTRACTING" -> NotificationDownloadState.PREPARING
            "DOWNLOADING" -> NotificationDownloadState.DOWNLOADING
            "RUNNING", "MERGING", "SAVING", "PROCESSING", "FINISHED_DOWNLOAD" -> NotificationDownloadState.PROCESSING
            "PAUSED" -> NotificationDownloadState.PAUSED
            "COMPLETED" -> NotificationDownloadState.COMPLETED
            "FAILED" -> NotificationDownloadState.FAILED
            "CANCELLED" -> NotificationDownloadState.CANCELLED
            else -> NotificationDownloadState.DOWNLOADING
        }
    }

    private suspend fun publishProgressNotification(
        jobId: String,
        fileName: String,
        statusText: String,
        progress: Int,
        notificationsEnabled: Boolean,
        state: NotificationDownloadState = NotificationDownloadState.DOWNLOADING,
        bytesDownloaded: Long = 0L,
        totalBytes: Long = 0L,
        force: Boolean = false
    ) {
        if (isStopped || !state.isActive) return
        if (bytesDownloaded > 0L || totalBytes > 0L) {
            notificationHelper.recordDownloadSample(jobId, bytesDownloaded, totalBytes)
        }
        val nowMs = System.nanoTime() / 1_000_000L
        val stateChanged = state != lastNotifState
        val isFirstPost = lastNotifPostMs == 0L
        if (!force && !stateChanged && !isFirstPost && progress < 98 && (nowMs - lastNotifPostMs) < NOTIF_MIN_INTERVAL_MS) {
            return
        }
        lastNotifPostMs = nowMs
        lastNotifState = state

        val title = "InstaFlow · $fileName"
        notificationHelper.recordActiveSnapshot(
            jobId = jobId,
            workId = id,
            title = title,
            statusText = statusText,
            progress = progress,
            state = state,
            notificationsEnabled = notificationsEnabled
        )

        var foregroundError: Throwable? = null
        try {
            setForeground(createForegroundInfo(jobId, fileName, statusText, progress, state))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            foregroundError = t
        }
        if (foregroundError != null) {
            InstaFlowLog.w(
                TAG,
                "setForeground fallback to NotificationManagerCompat for jobId=$jobId: ${foregroundError.message}",
                foregroundError
            )
        }
        // Guarantee immediate in-place rendering on start/state transitions without waiting for
        // WorkManager's asynchronous SystemForegroundService dispatch (same notification ID).
        if (notificationsEnabled && (foregroundError != null || force || stateChanged || isFirstPost)) {
            notificationHelper.showOrUpdateProgressNotification(
                jobId = jobId,
                workId = id,
                title = title,
                statusText = statusText,
                progress = progress,
                notificationsEnabled = notificationsEnabled,
                state = state
            )
        }
    }

    private suspend fun notifyCompletion(jobId: String, fileName: String, storageLabel: String) {
        if (isStopped) return
        val current = runCatching { dao.getById(jobId) }.getOrNull()
        if (current?.status?.uppercase() == "CANCELLED" || current?.status?.uppercase() == "FAILED") {
            notificationHelper.cancelProgressNotification(jobId)
            return
        }
        val prefs = runCatching { preferencesStore.preferences.first() }.getOrNull()
        notificationHelper.showCompletionNotification(
            jobId = jobId,
            fileName = fileName,
            storageLabel = storageLabel,
            notificationsEnabled = prefs?.notificationsEnabled ?: true,
            vibrateOnComplete = prefs?.vibrateOnComplete ?: true
        )
    }

    private suspend fun notifyFailure(jobId: String, fileName: String, reason: String) {
        val prefs = runCatching { preferencesStore.preferences.first() }.getOrNull()
        notificationHelper.showFailureNotification(
            jobId = jobId,
            title = "Download failed · $fileName",
            reason = reason,
            notificationsEnabled = prefs?.notificationsEnabled ?: true
        )
    }

    private fun createForegroundInfo(
        jobId: String,
        fileName: String,
        statusText: String,
        progress: Int,
        state: NotificationDownloadState = NotificationDownloadState.DOWNLOADING
    ): ForegroundInfo {
        val notification = notificationHelper.buildProgressNotification(
            jobId = jobId,
            workId = id,
            title = "InstaFlow · $fileName",
            statusText = statusText,
            progress = progress,
            state = state
        )

        val notifId = DownloadNotificationHelper.progressNotificationId(jobId)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification)
        }
    }
}
