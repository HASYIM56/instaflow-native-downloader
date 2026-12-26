package com.instaflow.hasyim56.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56InstaloaderBridge
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56LocalMediaEngine
import com.instaflow.hasyim56.core.database.DownloadHistoryDao
import com.instaflow.hasyim56.core.database.DownloadHistoryEntity
import com.instaflow.hasyim56.core.datastore.UserPreferencesStore
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.core.network.ApiErrorDto
import com.instaflow.hasyim56.core.network.DownloadRequestDto
import com.instaflow.hasyim56.core.network.InspectRequestDto
import com.instaflow.hasyim56.core.network.InstaFlowApi
import com.instaflow.hasyim56.core.network.MediaMetadataDto
import com.instaflow.hasyim56.core.worker.MediaDownloadWorker
import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.repository.MediaRepository
import com.instaflow.hasyim56.domain.validator.FacebookUrlValidator
import com.instaflow.hasyim56.domain.validator.InstagramUrlValidator
import com.instaflow.hasyim56.domain.validator.TikTokUrlValidator
import com.instaflow.hasyim56.domain.validator.YouTubeUrlValidator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaRepositoryImpl private constructor(
    private val api: InstaFlowApi,
    private val dao: DownloadHistoryDao,
    private val workManager: WorkManager,
    private val json: Json,
    private val localEngine: Hasyim56LocalMediaEngine?,
    private val preferencesStore: UserPreferencesStore?,
    private val appContext: Context?,
    @Suppress("UNUSED_PARAMETER") marker: Unit
) : MediaRepository {

    companion object {
        private const val TAG = "MediaRepositoryImpl"
        private const val MAX_RECOVERY_ATTEMPTS = 3
        private const val TAG_JOB_PREFIX = "job_"
    }

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recoveryMutex = Mutex()
    private val monitorStarted = AtomicBoolean(false)

    @Inject
    constructor(
        api: InstaFlowApi,
        dao: DownloadHistoryDao,
        workManager: WorkManager,
        json: Json,
        localEngine: Hasyim56LocalMediaEngine,
        preferencesStore: UserPreferencesStore,
        @ApplicationContext appContext: Context
    ) : this(api, dao, workManager, json, localEngine, preferencesStore, appContext, Unit)

    constructor(
        api: InstaFlowApi,
        dao: DownloadHistoryDao,
        workManager: WorkManager,
        json: Json,
        localEngine: Hasyim56LocalMediaEngine,
        preferencesStore: UserPreferencesStore
    ) : this(api, dao, workManager, json, localEngine, preferencesStore, null, Unit)

    constructor(
        api: InstaFlowApi,
        dao: DownloadHistoryDao,
        workManager: WorkManager,
        json: Json
    ) : this(api, dao, workManager, json, null, null, null, Unit)

    constructor(
        api: InstaFlowApi,
        dao: DownloadHistoryDao,
        workManager: WorkManager,
        json: Json,
        localEngine: Hasyim56LocalMediaEngine?
    ) : this(api, dao, workManager, json, localEngine, null, null, Unit)

    override suspend fun inspectMedia(url: String): AppResult<MediaMetadata> = withContext(Dispatchers.IO) {
        val normalizedUrl = when {
            TikTokUrlValidator.isTikTokUrl(url) -> {
                TikTokUrlValidator.validate(url).getOrElse { err ->
                    return@withContext AppResult.Error("INVALID_URL", err.message ?: "URL TikTok tidak valid", false)
                }.normalizedUrl
            }
            FacebookUrlValidator.isFacebookUrl(url) -> {
                FacebookUrlValidator.validate(url).getOrElse { err ->
                    return@withContext AppResult.Error("INVALID_URL", err.message ?: "URL Facebook tidak valid", false)
                }.normalizedUrl
            }
            YouTubeUrlValidator.isYouTubeUrl(url) -> {
                YouTubeUrlValidator.validate(url).getOrElse { err ->
                    return@withContext AppResult.Error("INVALID_URL", err.message ?: "Invalid YouTube URL", false)
                }.normalizedUrl
            }
            else -> {
                InstagramUrlValidator.validate(url).getOrElse { err ->
                    return@withContext AppResult.Error("INVALID_URL", err.message ?: "Invalid URL", false)
                }.normalizedUrl
            }
        }
        if (localEngine != null) {
            return@withContext localEngine.inspectMedia(normalizedUrl)
        }
        try {
            val response = api.inspectMedia(InspectRequestDto(normalizedUrl))
            if (response.isSuccessful) {
                val body = response.body()
                    ?: return@withContext AppResult.Error("EMPTY_RESPONSE", "Empty server response", true)
                AppResult.Success(body.toDomain())
            } else {
                parseApiError(response.errorBody()?.string(), response.code())
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: SocketTimeoutException) {
            AppResult.Error("TIMEOUT", "Request timed out while inspecting media", true)
        } catch (_: UnknownHostException) {
            AppResult.Error("NETWORK_ERROR", "DNS lookup failed while resolving the media server host. Check Private DNS or VPN settings.", true)
        } catch (_: ConnectException) {
            AppResult.Error("NETWORK_ERROR", "Connection was refused or unreachable while contacting the media server.", true)
        } catch (_: SSLException) {
            AppResult.Error("NETWORK_ERROR", "SSL/TLS handshake failed while contacting the media server.", false)
        } catch (_: IOException) {
            AppResult.Error("NETWORK_ERROR", "Network I/O error while inspecting media. Check host connectivity and retry.", true)
        } catch (e: Exception) {
            AppResult.Error("INTERNAL_ERROR", e.message ?: "Unexpected error", true)
        }
    }

    override suspend fun enqueueDownload(
        metadata: MediaMetadata,
        formatId: String,
        audioTrackId: String?
    ): AppResult<DownloadRecord> = withContext(Dispatchers.IO) {
        if (localEngine != null) {
            val chosenFormat = metadata.formats.firstOrNull { it.id == formatId }
                ?: metadata.formats.firstOrNull()
            val container = chosenFormat?.container
                ?: if (formatId.startsWith("audio_", ignoreCase = true)) "m4a" else "mp4"
            val formatLabel = chosenFormat?.label ?: formatId
            val jobId = "h56_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val now = System.currentTimeMillis()
            val isTikTok = metadata.platform == MediaPlatform.TIKTOK ||
                TikTokUrlValidator.isTikTokUrl(metadata.normalizedUrl)
            val isFacebook = !isTikTok && (
                metadata.platform == MediaPlatform.FACEBOOK ||
                    FacebookUrlValidator.isFacebookUrl(metadata.normalizedUrl)
                )
            val isYouTube = !isTikTok && !isFacebook && (
                metadata.platform == MediaPlatform.YOUTUBE ||
                    YouTubeUrlValidator.isYouTubeUrl(metadata.normalizedUrl)
                )
            val filePrefix = when {
                isTikTok -> "tiktok"
                isFacebook -> "facebook"
                isYouTube -> "youtube"
                else -> "instaflow"
            }
            val subFolder = metadata.targetFolder ?: when {
                isTikTok -> TikTokUrlValidator.TIKTOK_FOLDER_NAME
                isFacebook -> FacebookUrlValidator.FACEBOOK_FOLDER_NAME
                isYouTube -> YouTubeUrlValidator.YOUTUBE_FOLDER_NAME
                else -> null
            }
            val fileName = "${filePrefix}_${metadata.postId}.$container"

            val entity = DownloadHistoryEntity(
                id = jobId,
                postId = metadata.postId,
                normalizedUrl = metadata.normalizedUrl,
                mediaType = metadata.mediaType.name,
                formatId = formatId,
                formatLabel = formatLabel,
                container = container,
                authorHandle = metadata.authorHandle,
                caption = metadata.caption,
                status = DownloadStatus.QUEUED.name,
                progress = 0,
                bytesDownloaded = 0L,
                totalBytes = chosenFormat?.sizeBytes ?: 0L,
                attempt = 1,
                localUri = null,
                fileName = fileName,
                errorCode = null,
                errorMessage = null,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                thumbnailUrl = metadata.thumbnailUrl
            )
            dao.upsert(entity)
            val scheduleErr = scheduleWorker(
                jobId = jobId,
                fileName = fileName,
                container = container,
                mode = MediaDownloadWorker.MODE_LOCAL_CHAQUOPY,
                url = metadata.normalizedUrl,
                formatId = formatId,
                subFolder = subFolder,
                audioTrackId = audioTrackId
            )
            if (scheduleErr != null) {
                dao.markFailedOrCancelled(
                    id = jobId,
                    status = DownloadStatus.FAILED.name,
                    errorCode = "ENQUEUE_FAILED",
                    errorMessage = scheduleErr,
                    updatedAt = System.currentTimeMillis()
                )
                return@withContext AppResult.Error("ENQUEUE_FAILED", scheduleErr, true)
            }
            ensureWorkManagerMonitorStarted()
            return@withContext AppResult.Success(entity.toDomain())
        }

        try {
            val response = api.startDownload(DownloadRequestDto(metadata.normalizedUrl, formatId))
            if (!response.isSuccessful) {
                return@withContext parseApiError(response.errorBody()?.string(), response.code())
            }
            val job = response.body()
                ?: return@withContext AppResult.Error("EMPTY_RESPONSE", "Empty job payload", true)

            val now = System.currentTimeMillis()
            val isTikTok = metadata.platform == MediaPlatform.TIKTOK ||
                TikTokUrlValidator.isTikTokUrl(job.normalizedUrl)
            val isFacebook = !isTikTok && (
                metadata.platform == MediaPlatform.FACEBOOK ||
                    FacebookUrlValidator.isFacebookUrl(job.normalizedUrl)
                )
            val isYouTube = !isTikTok && !isFacebook && (
                metadata.platform == MediaPlatform.YOUTUBE ||
                    YouTubeUrlValidator.isYouTubeUrl(job.normalizedUrl)
                )
            val filePrefix = when {
                isTikTok -> "tiktok"
                isFacebook -> "facebook"
                isYouTube -> "youtube"
                else -> "instaflow"
            }
            val subFolder = metadata.targetFolder ?: when {
                isTikTok -> TikTokUrlValidator.TIKTOK_FOLDER_NAME
                isFacebook -> FacebookUrlValidator.FACEBOOK_FOLDER_NAME
                isYouTube -> YouTubeUrlValidator.YOUTUBE_FOLDER_NAME
                else -> null
            }
            val resolvedName = "${filePrefix}_${job.postId}.${job.container}"
            val entity = DownloadHistoryEntity(
                id = job.id,
                postId = job.postId,
                normalizedUrl = job.normalizedUrl,
                mediaType = job.mediaType,
                formatId = job.formatId,
                formatLabel = job.formatLabel,
                container = job.container,
                authorHandle = metadata.authorHandle,
                caption = metadata.caption,
                status = job.status,
                progress = job.progress,
                bytesDownloaded = job.bytesDownloaded,
                totalBytes = job.totalBytes,
                attempt = job.attempt,
                localUri = null,
                fileName = resolvedName,
                errorCode = null,
                errorMessage = null,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                thumbnailUrl = metadata.thumbnailUrl
            )
            dao.upsert(entity)
            val scheduleErr = scheduleWorker(
                jobId = job.id,
                fileName = entity.fileName ?: resolvedName,
                container = job.container,
                url = job.normalizedUrl,
                subFolder = subFolder
            )
            if (scheduleErr != null) {
                dao.markFailedOrCancelled(
                    id = job.id,
                    status = DownloadStatus.FAILED.name,
                    errorCode = "ENQUEUE_FAILED",
                    errorMessage = scheduleErr,
                    updatedAt = System.currentTimeMillis()
                )
                return@withContext AppResult.Error("ENQUEUE_FAILED", scheduleErr, true)
            }
            ensureWorkManagerMonitorStarted()
            AppResult.Success(entity.toDomain())
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: SocketTimeoutException) {
            AppResult.Error("TIMEOUT", "Connection timed out starting download", true)
        } catch (_: IOException) {
            AppResult.Error("OFFLINE", "Network unavailable. Cannot start download.", true)
        } catch (e: Exception) {
            AppResult.Error("INTERNAL_ERROR", e.message ?: "Failed to queue download", true)
        }
    }

    override suspend fun cancelDownload(jobId: String): AppResult<Unit> = withContext(Dispatchers.IO) {
        // Persist CANCELLED intent in Room before stopping WorkManager so Worker does not treat it as OS preemption
        dao.markFailedOrCancelled(
            id = jobId,
            status = DownloadStatus.CANCELLED.name,
            errorCode = "CANCELLED",
            errorMessage = "Cancelled by user",
            updatedAt = System.currentTimeMillis()
        )
        workManager.cancelUniqueWork("download_$jobId")
        if (localEngine != null) {
            localEngine.cancelJob(jobId)
        } else {
            runCatching { api.cancelDownload(jobId) }
        }
        AppResult.Success(Unit)
    }

    override suspend fun retryDownload(jobId: String): AppResult<DownloadRecord> = withContext(Dispatchers.IO) {
        val existing = dao.getById(jobId)
            ?: return@withContext AppResult.Error("NOT_FOUND", "Download record not found", false)
        if (localEngine != null) {
            val updated = existing.copy(
                status = DownloadStatus.QUEUED.name,
                progress = 0,
                bytesDownloaded = 0,
                attempt = existing.attempt + 1,
                errorCode = null,
                errorMessage = null,
                updatedAtEpochMs = System.currentTimeMillis()
            )
            dao.upsert(updated)
            val isImageJob = Hasyim56LocalMediaEngine.isInstaloaderFormatId(updated.formatId) ||
                updated.container.lowercase() in setOf("jpg", "jpeg", "png", "webp")
            val retrySubFolder = TikTokUrlValidator.targetFolderFor(updated.normalizedUrl)
                ?: if (isImageJob) Hasyim56InstaloaderBridge.DEFAULT_SUBFOLDER else null
            val retryPrefix = when {
                TikTokUrlValidator.isTikTokUrl(updated.normalizedUrl) -> "tiktok"
                FacebookUrlValidator.isFacebookUrl(updated.normalizedUrl) -> "facebook"
                YouTubeUrlValidator.isYouTubeUrl(updated.normalizedUrl) -> "youtube"
                else -> "instaflow"
            }
            val scheduleErr = scheduleWorker(
                jobId = updated.id,
                fileName = updated.fileName ?: "${retryPrefix}_${updated.postId}.${updated.container}",
                container = updated.container,
                mode = MediaDownloadWorker.MODE_LOCAL_CHAQUOPY,
                url = updated.normalizedUrl,
                formatId = updated.formatId,
                subFolder = retrySubFolder
            )
            if (scheduleErr != null) {
                dao.markFailedOrCancelled(
                    id = updated.id,
                    status = DownloadStatus.FAILED.name,
                    errorCode = "ENQUEUE_FAILED",
                    errorMessage = scheduleErr,
                    updatedAt = System.currentTimeMillis()
                )
                return@withContext AppResult.Error("ENQUEUE_FAILED", scheduleErr, true)
            }
            ensureWorkManagerMonitorStarted()
            return@withContext AppResult.Success(updated.toDomain())
        }

        try {
            val response = api.retryDownload(jobId)
            if (!response.isSuccessful) {
                return@withContext parseApiError(response.errorBody()?.string(), response.code())
            }
            val job = response.body()
                ?: return@withContext AppResult.Error("EMPTY_RESPONSE", "Empty retry payload", true)

            val updated = existing.copy(
                status = job.status,
                progress = 0,
                bytesDownloaded = 0,
                attempt = job.attempt,
                errorCode = null,
                errorMessage = null,
                updatedAtEpochMs = System.currentTimeMillis()
            )
            dao.upsert(updated)
            val scheduleErr = scheduleWorker(job.id, updated.fileName ?: "instaflow_${job.postId}.mp4", job.container)
            if (scheduleErr != null) {
                dao.markFailedOrCancelled(
                    id = job.id,
                    status = DownloadStatus.FAILED.name,
                    errorCode = "ENQUEUE_FAILED",
                    errorMessage = scheduleErr,
                    updatedAt = System.currentTimeMillis()
                )
                return@withContext AppResult.Error("ENQUEUE_FAILED", scheduleErr, true)
            }
            ensureWorkManagerMonitorStarted()
            AppResult.Success(updated.toDomain())
        } catch (e: IOException) {
            AppResult.Error("OFFLINE", "Network unavailable during retry", true)
        }
    }

    override suspend fun recoverPendingDownloads() = withContext(Dispatchers.IO) {
        recoveryMutex.withLock {
            ensureWorkManagerMonitorStarted()
            val unfinished = runCatching { dao.getUnfinished() }
                .onFailure { InstaFlowLog.e(TAG, "Failed reading unfinished downloads from Room", it) }
                .getOrDefault(emptyList())
            if (unfinished.isEmpty()) return@withLock

            val wifiOnly = runCatching {
                preferencesStore?.preferences?.first()?.wifiOnlyDownloads ?: false
            }.getOrDefault(false)

            for (row in unfinished) {
                val workInfos = runCatching {
                    workManager.getWorkInfosForUniqueWork("download_${row.id}")
                        .get(2, TimeUnit.SECONDS)
                }.getOrNull().orEmpty()

                val isRunning = workInfos.any { it.state == WorkInfo.State.RUNNING }
                if (isRunning) continue

                val succeededInfo = workInfos.firstOrNull { it.state == WorkInfo.State.SUCCEEDED }
                if (succeededInfo != null) {
                    val outputUri = succeededInfo.outputData.getString("local_uri")?.takeIf { it.isNotBlank() }
                    if (outputUri != null) {
                        dao.markCompletedWithDetails(
                            id = row.id,
                            status = DownloadStatus.COMPLETED.name,
                            localUri = outputUri,
                            fileName = row.fileName ?: "instaflow_${row.postId}.${row.container}",
                            storageMode = row.storageMode ?: "scoped_mediastore",
                            bytesDownloaded = row.bytesDownloaded.coerceAtLeast(row.totalBytes),
                            totalBytes = row.totalBytes.coerceAtLeast(row.bytesDownloaded),
                            updatedAt = System.currentTimeMillis()
                        )
                    } else {
                        dao.markFailedOrCancelled(
                            id = row.id,
                            status = DownloadStatus.FAILED.name,
                            errorCode = "WORKER_SYNC_ERROR",
                            errorMessage = "Background download finished without persisting media URI",
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                    continue
                }

                val isScheduled = workInfos.any {
                    it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED
                }
                if (isScheduled) {
                    val waitingReason = diagnoseConstraintWaitReason(wifiOnly, workInfos)
                    if (row.status.uppercase() != "QUEUED" || waitingReason != null) {
                        dao.updateRecoveryState(
                            id = row.id,
                            status = DownloadStatus.QUEUED.name,
                            progress = row.progress,
                            attempt = row.attempt,
                            errorCode = if (waitingReason != null) "WAITING_CONSTRAINTS" else null,
                            errorMessage = waitingReason,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                    continue
                }

                val wasCancelled = workInfos.any { it.state == WorkInfo.State.CANCELLED }
                if (wasCancelled) {
                    dao.markFailedOrCancelled(
                        id = row.id,
                        status = DownloadStatus.CANCELLED.name,
                        errorCode = "CANCELLED",
                        errorMessage = "Cancelled",
                        updatedAt = System.currentTimeMillis()
                    )
                    continue
                }

                // Orphaned unfinished row (process killed or worker failed unexpectedly): recover up to MAX_RECOVERY_ATTEMPTS
                if (row.attempt < MAX_RECOVERY_ATTEMPTS) {
                    val nextAttempt = row.attempt + 1
                    dao.updateRecoveryState(
                        id = row.id,
                        status = DownloadStatus.QUEUED.name,
                        progress = 0,
                        attempt = nextAttempt,
                        errorCode = null,
                        errorMessage = "Recovered queued task after restart (attempt $nextAttempt/$MAX_RECOVERY_ATTEMPTS)",
                        updatedAt = System.currentTimeMillis()
                    )
                    val mode = if (localEngine != null || row.id.startsWith("h56_")) {
                        MediaDownloadWorker.MODE_LOCAL_CHAQUOPY
                    } else {
                        MediaDownloadWorker.MODE_REMOTE_API
                    }
                    val isImageJob = Hasyim56LocalMediaEngine.isInstaloaderFormatId(row.formatId) ||
                        row.container.lowercase() in setOf("jpg", "jpeg", "png", "webp")
                    val recoverSubFolder = TikTokUrlValidator.targetFolderFor(row.normalizedUrl)
                        ?: if (isImageJob) Hasyim56InstaloaderBridge.DEFAULT_SUBFOLDER else null
                    val recoverPrefix = when {
                        TikTokUrlValidator.isTikTokUrl(row.normalizedUrl) -> "tiktok"
                        FacebookUrlValidator.isFacebookUrl(row.normalizedUrl) -> "facebook"
                        YouTubeUrlValidator.isYouTubeUrl(row.normalizedUrl) -> "youtube"
                        else -> "instaflow"
                    }
                    val scheduleErr = scheduleWorker(
                        jobId = row.id,
                        fileName = row.fileName ?: "${recoverPrefix}_${row.postId}.${row.container}",
                        container = row.container,
                        mode = mode,
                        url = row.normalizedUrl,
                        formatId = row.formatId,
                        policy = ExistingWorkPolicy.KEEP,
                        subFolder = recoverSubFolder
                    )
                    if (scheduleErr != null) {
                        dao.markFailedOrCancelled(
                            id = row.id,
                            status = DownloadStatus.FAILED.name,
                            errorCode = "ENQUEUE_FAILED",
                            errorMessage = scheduleErr,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                } else {
                    dao.markFailedOrCancelled(
                        id = row.id,
                        status = DownloadStatus.FAILED.name,
                        errorCode = "RECOVERY_EXHAUSTED",
                        errorMessage = "Download did not finish after $MAX_RECOVERY_ATTEMPTS attempts",
                        updatedAt = System.currentTimeMillis()
                    )
                }
            }
        }
    }

    private fun ensureWorkManagerMonitorStarted() {
        if (!monitorStarted.compareAndSet(false, true)) return
        repoScope.launch {
            runCatching {
                workManager.getWorkInfosByTagFlow("instaflow_download")
                    .catch { err ->
                        InstaFlowLog.w(TAG, "WorkManager tag flow error", err)
                    }
                    .collect { infos ->
                        for (info in infos) {
                            val jobTag = info.tags.firstOrNull { it.startsWith(TAG_JOB_PREFIX) } ?: continue
                            val jobId = jobTag.removePrefix(TAG_JOB_PREFIX)
                            val row = runCatching { dao.getById(jobId) }.getOrNull() ?: continue
                            val upper = row.status.uppercase()
                            if (upper in setOf("COMPLETED", "FAILED", "CANCELLED")) continue

                            when (info.state) {
                                WorkInfo.State.RUNNING -> {
                                    if (upper == "QUEUED") {
                                        dao.updateProgress(
                                            id = jobId,
                                            status = "RUNNING",
                                            progress = row.progress.coerceAtLeast(1),
                                            bytesDownloaded = row.bytesDownloaded,
                                            totalBytes = row.totalBytes,
                                            updatedAt = System.currentTimeMillis()
                                        )
                                    }
                                }
                                WorkInfo.State.ENQUEUED,
                                WorkInfo.State.BLOCKED -> {
                                    val wifiOnly = runCatching {
                                        preferencesStore?.preferences?.first()?.wifiOnlyDownloads ?: false
                                    }.getOrDefault(false)
                                    val reason = diagnoseConstraintWaitReason(wifiOnly, listOf(info))
                                    if (reason != null && row.errorMessage != reason) {
                                        InstaFlowLog.i(TAG, "jobId=$jobId waiting in ${info.state}: $reason")
                                        dao.updateRecoveryState(
                                            id = jobId,
                                            status = DownloadStatus.QUEUED.name,
                                            progress = row.progress,
                                            attempt = row.attempt,
                                            errorCode = "WAITING_CONSTRAINTS",
                                            errorMessage = reason,
                                            updatedAt = System.currentTimeMillis()
                                        )
                                    }
                                }
                                WorkInfo.State.SUCCEEDED -> {
                                    val outputUri = info.outputData.getString("local_uri")?.takeIf { it.isNotBlank() }
                                    if (outputUri != null) {
                                        InstaFlowLog.i(TAG, "Reconciling SUCCEEDED WorkInfo into COMPLETED for jobId=$jobId")
                                        dao.markCompletedWithDetails(
                                            id = jobId,
                                            status = DownloadStatus.COMPLETED.name,
                                            localUri = outputUri,
                                            fileName = row.fileName ?: "instaflow_${row.postId}.${row.container}",
                                            storageMode = row.storageMode ?: "scoped_mediastore",
                                            bytesDownloaded = row.bytesDownloaded.coerceAtLeast(row.totalBytes),
                                            totalBytes = row.totalBytes.coerceAtLeast(row.bytesDownloaded),
                                            updatedAt = System.currentTimeMillis()
                                        )
                                    } else {
                                        InstaFlowLog.e(TAG, "WorkInfo SUCCEEDED without local_uri for jobId=$jobId")
                                        dao.markFailedOrCancelled(
                                            id = jobId,
                                            status = DownloadStatus.FAILED.name,
                                            errorCode = "WORKER_SYNC_ERROR",
                                            errorMessage = "Background download worker finished without saving media URI",
                                            updatedAt = System.currentTimeMillis()
                                        )
                                    }
                                }
                                WorkInfo.State.FAILED -> {
                                    InstaFlowLog.e(TAG, "WorkInfo FAILED for jobId=$jobId")
                                    dao.markFailedOrCancelled(
                                        id = jobId,
                                        status = DownloadStatus.FAILED.name,
                                        errorCode = "WORKER_FAILED",
                                        errorMessage = "Background download worker stopped unexpectedly",
                                        updatedAt = System.currentTimeMillis()
                                    )
                                }
                                WorkInfo.State.CANCELLED -> {
                                    InstaFlowLog.i(TAG, "WorkInfo CANCELLED for jobId=$jobId")
                                    dao.markFailedOrCancelled(
                                        id = jobId,
                                        status = DownloadStatus.CANCELLED.name,
                                        errorCode = "CANCELLED",
                                        errorMessage = "Download cancelled",
                                        updatedAt = System.currentTimeMillis()
                                    )
                                }
                            }
                        }
                    }
            }
        }
    }

    private fun diagnoseConstraintWaitReason(wifiOnly: Boolean, workInfos: List<WorkInfo>): String? {
        if (workInfos.any { it.state == WorkInfo.State.BLOCKED }) {
            return if (wifiOnly) {
                "Waiting for Wi-Fi connection (Wi-Fi only enabled)"
            } else {
                "Waiting for prerequisite background task"
            }
        }

        if (wifiOnly) {
            if (appContext == null || !hasActiveNetwork(requireUnmetered = true)) {
                return "Waiting for Wi-Fi connection (Wi-Fi only enabled)"
            }
        } else if (appContext != null && !hasActiveNetwork(requireUnmetered = false)) {
            return "Waiting for active internet connection"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val stoppedInfo = workInfos.firstOrNull { it.stopReason != WorkInfo.STOP_REASON_NOT_STOPPED }
            if (stoppedInfo != null) {
                return when (stoppedInfo.stopReason) {
                    WorkInfo.STOP_REASON_CONSTRAINT_CONNECTIVITY ->
                        if (wifiOnly) "Waiting for Wi-Fi connection (Wi-Fi only enabled)" else "Waiting for internet connection"
                    WorkInfo.STOP_REASON_CONSTRAINT_STORAGE_NOT_LOW ->
                        "Waiting for device storage availability"
                    WorkInfo.STOP_REASON_QUOTA,
                    WorkInfo.STOP_REASON_APP_STANDBY ->
                        "Paused by Android background limits · Resuming shortly"
                    else -> "Waiting in background queue · Resuming shortly"
                }
            }
        }
        return null
    }

    private fun hasActiveNetwork(requireUnmetered: Boolean): Boolean {
        val ctx = appContext ?: return true
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (!hasInternet) return false
            if (requireUnmetered) caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) else true
        }.getOrDefault(true)
    }

    override fun observeHistory(): Flow<List<DownloadRecord>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun getRecord(jobId: String): DownloadRecord? =
        withContext(Dispatchers.IO) { dao.getById(jobId)?.toDomain() }

    override suspend fun deleteRecord(jobId: String) = withContext(Dispatchers.IO) {
        workManager.cancelUniqueWork("download_$jobId")
        if (localEngine != null) {
            localEngine.cancelJob(jobId)
        } else {
            runCatching { api.deleteHistoryItem(jobId) }
        }
        dao.deleteById(jobId)
    }

    override suspend fun clearHistory() = withContext(Dispatchers.IO) {
        workManager.cancelAllWorkByTag("instaflow_download")
        if (localEngine == null) {
            runCatching { api.clearHistory() }
        }
        dao.clearAll()
    }

    private suspend fun scheduleWorker(
        jobId: String,
        fileName: String,
        container: String,
        mode: String = MediaDownloadWorker.MODE_REMOTE_API,
        url: String = "",
        formatId: String = "hd_1080p",
        policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE,
        subFolder: String? = null,
        audioTrackId: String? = null
    ): String? {
        val wifiOnly = runCatching { preferencesStore?.preferences?.first()?.wifiOnlyDownloads ?: false }.getOrDefault(false)
        val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()

        val resolvedSubFolder = subFolder ?: TikTokUrlValidator.targetFolderFor(url)
        val request = OneTimeWorkRequestBuilder<MediaDownloadWorker>()
            .setConstraints(constraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .setInputData(
                workDataOf(
                    MediaDownloadWorker.KEY_JOB_ID to jobId,
                    MediaDownloadWorker.KEY_FILE_NAME to fileName,
                    MediaDownloadWorker.KEY_CONTAINER to container,
                    MediaDownloadWorker.KEY_MODE to mode,
                    MediaDownloadWorker.KEY_URL to url,
                    MediaDownloadWorker.KEY_FORMAT_ID to formatId,
                    MediaDownloadWorker.KEY_SUBFOLDER to (resolvedSubFolder ?: ""),
                    MediaDownloadWorker.KEY_AUDIO_TRACK_ID to (audioTrackId ?: "")
                )
            )
            .addTag("instaflow_download")
            .addTag("$TAG_JOB_PREFIX$jobId")
            .build()

        InstaFlowLog.i(TAG, "Enqueueing worker download_$jobId mode=$mode network=$networkType policy=$policy")
        return try {
            val operation = workManager.enqueueUniqueWork(
                "download_$jobId",
                policy,
                request
            )
            val state = runCatching {
                operation.result.get(1_500L, TimeUnit.MILLISECONDS)
            }.getOrElse { err ->
                val root = (err as? ExecutionException)?.cause ?: err
                if (err is ExecutionException) {
                    InstaFlowLog.e(TAG, "WorkManager enqueue failed for jobId=$jobId", root)
                    return root.message ?: "Unable to schedule background download task"
                }
                null
            }
            if (state is Operation.State.FAILURE) {
                InstaFlowLog.e(TAG, "WorkManager Operation.State.FAILURE for jobId=$jobId", state.throwable)
                state.throwable.message ?: "Unable to schedule background download task"
            } else {
                null
            }
        } catch (t: Throwable) {
            InstaFlowLog.e(TAG, "Failed calling enqueueUniqueWork for jobId=$jobId", t)
            t.message ?: "Unable to enqueue background download task"
        }
    }

    private fun parseApiError(rawBody: String?, httpCode: Int): AppResult.Error {
        val parsed = rawBody?.let {
            runCatching { json.decodeFromString<ApiErrorDto>(it) }.getOrNull()
        }
        return if (parsed != null) {
            AppResult.Error(parsed.code, parsed.message, parsed.retryable)
        } else {
            AppResult.Error("HTTP_$httpCode", "Server returned status $httpCode", httpCode >= 500)
        }
    }

    private fun MediaMetadataDto.toDomain() = MediaMetadata(
        postId = postId,
        normalizedUrl = normalizedUrl,
        mediaType = runCatching { MediaType.valueOf(mediaType) }.getOrDefault(MediaType.REEL),
        authorHandle = authorHandle,
        authorName = authorName,
        caption = caption,
        thumbnailUrl = thumbnailUrl,
        durationSec = durationSec,
        publishedAt = publishedAt,
        sourceMode = sourceMode,
        requiresAuth = requiresAuth,
        formats = formats.map {
            MediaFormat(
                id = it.id,
                label = it.label,
                container = it.container,
                resolution = it.resolution,
                codec = it.codec,
                sizeBytes = it.sizeBytes,
                hasAudio = it.hasAudio,
                isAudioOnly = it.isAudioOnly,
                sizeEstimated = it.sizeEstimated,
                sizeSource = it.sizeSource,
                bitrateKbps = it.bitrateKbps,
                verifiedBitrate = it.verifiedBitrate,
                qualityTag = it.qualityTag
            )
        },
        embedUrl = embedUrl,
        availableMaxAudioKbps = availableMaxAudioKbps,
        platform = TikTokUrlValidator.detectPlatform(normalizedUrl),
        targetFolder = TikTokUrlValidator.targetFolderFor(normalizedUrl)
    )

    private fun DownloadHistoryEntity.toDomain(): DownloadRecord {
        val upper = status.uppercase()
        val domainStatus = when (upper) {
            "RUNNING", "DOWNLOADING", "SAVING", "FINISHED_DOWNLOAD" -> DownloadStatus.PROCESSING
            "VALIDATING", "EXTRACTING", "INITIALIZING" -> DownloadStatus.FETCHING
            else -> runCatching { DownloadStatus.valueOf(upper) }.getOrDefault(DownloadStatus.QUEUED)
        }
        val stageLabel = when (upper) {
            "QUEUED" -> "QUEUED"
            "INITIALIZING" -> "INITIALIZING"
            "RUNNING" -> "RUNNING"
            "VALIDATING", "EXTRACTING", "FETCHING" -> "FETCHING"
            "PROCESSING", "FINISHED_DOWNLOAD" -> "PROCESSING"
            "DOWNLOADING" -> "DOWNLOADING"
            "SAVING" -> "SAVING"
            "COMPLETED" -> "COMPLETED"
            "FAILED" -> "FAILED"
            "CANCELLED" -> "CANCELLED"
            else -> domainStatus.name
        }
        return DownloadRecord(
            id = id,
            postId = postId,
            normalizedUrl = normalizedUrl,
            mediaType = runCatching { MediaType.valueOf(mediaType) }.getOrDefault(MediaType.REEL),
            formatId = formatId,
            formatLabel = formatLabel,
            container = container,
            authorHandle = authorHandle,
            caption = caption,
            status = domainStatus,
            progress = progress,
            bytesDownloaded = bytesDownloaded,
            totalBytes = totalBytes,
            attempt = attempt,
            localUri = localUri,
            fileName = fileName,
            errorCode = errorCode,
            errorMessage = errorMessage,
            createdAtEpochMs = createdAtEpochMs,
            updatedAtEpochMs = updatedAtEpochMs,
            thumbnailUrl = thumbnailUrl,
            storageMode = storageMode,
            lifecycleStage = stageLabel
        )
    }
}
