package com.instaflow.hasyim56.floating

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.MediaPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Snapshot returned while tracking an Android DownloadManager transfer.
 */
data class ManagedDownloadSnapshot(
    val downloadId: Long,
    val state: ManagedDownloadState,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val progressPercent: Int,
    val localUri: String? = null,
    val fileName: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val retryable: Boolean = false
)

enum class ManagedDownloadState {
    PENDING,
    RUNNING,
    PAUSED,
    SUCCESSFUL,
    FAILED
}

/**
 * Request describing a validated, authorized direct HTTPS media file download.
 */
data class DirectMediaDownloadRequest(
    val link: DetectedSocialLink,
    val directMediaUrl: String,
    val fileName: String,
    val title: String,
    val description: String,
    val mimeType: String? = null,
    val wifiOnly: Boolean = false
)

/**
 * Optional resolver hook for obtaining an authorized direct media URL for a social page link.
 * Never bypasses authentication, DRM, paywalls, or private content restrictions.
 */
fun interface AuthorizedMediaResolver {
    suspend fun resolveDirectUrl(link: DetectedSocialLink): AppResult<DirectMediaDownloadRequest>
}

/**
 * Low-level gateway abstracting Android's [DownloadManager] for clean unit testing.
 */
interface DownloadGateway {
    fun enqueue(request: DirectMediaDownloadRequest, subFolder: String): Result<Long>
    fun query(downloadId: Long): ManagedDownloadSnapshot?
    fun cancel(downloadId: Long): Boolean
}

/**
 * Coordinates authorized direct media downloads with progress tracking, retry, cancellation,
 * and structured error mapping using Android [DownloadManager].
 *
 * Strictly rejects social page URLs (Instagram Reel/Post, YouTube Watch/Shorts) unless a
 * validated direct HTTPS media URL is explicitly provided by an authorized resolver.
 */
class MediaDownloadHandler(
    private val stateManager: DownloadStateManager,
    private val gateway: DownloadGateway,
    private val resolver: AuthorizedMediaResolver = AuthorizedMediaResolver { link ->
        AppResult.Error(
            code = "DIRECT_URL_REQUIRED",
            message = "Open InstaFlow to inspect this ${link.platform.label} link before downloading.",
            retryable = false
        )
    },
    private val pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher)
) {
    companion object {
        private const val TAG = "MediaDownloadHandler"
        const val DEFAULT_POLL_INTERVAL_MS = 500L
        const val BASE_SUBFOLDER = "InstaFlow"
        const val YOUTUBE_SUBFOLDER = "InstaFlow/Youtube"
        const val TIKTOK_SUBFOLDER = "InstaFlow/TikTok"
        const val FACEBOOK_SUBFOLDER = "InstaFlow/Facebook"

        private val safeFileNameRegex = Regex("[^A-Za-z0-9._-]")

        fun sanitizeFileName(rawName: String, fallbackId: String, defaultExt: String = "mp4"): String {
            val cleaned = rawName.trim()
                .replace(safeFileNameRegex, "_")
                .replace("..", "_")
                .trim('_')
            if (cleaned.isNotEmpty()) {
                return if (cleaned.contains('.')) cleaned.take(120) else "${cleaned.take(110)}.$defaultExt"
            }
            val safeId = fallbackId.replace(safeFileNameRegex, "_").take(64).ifEmpty { "media" }
            return "instaflow_${safeId}.$defaultExt"
        }

        fun subFolderFor(platform: MediaPlatform): String {
            return when (platform) {
                MediaPlatform.TIKTOK -> TIKTOK_SUBFOLDER
                MediaPlatform.FACEBOOK -> FACEBOOK_SUBFOLDER
                MediaPlatform.YOUTUBE -> YOUTUBE_SUBFOLDER
                MediaPlatform.INSTAGRAM -> BASE_SUBFOLDER
            }
        }

        fun mapFailureReason(reason: Int): Triple<String, String, Boolean> = when (reason) {
            DownloadManager.ERROR_CANNOT_RESUME ->
                Triple("ERROR_CANNOT_RESUME", "Download could not be resumed. Please retry.", true)
            DownloadManager.ERROR_DEVICE_NOT_FOUND ->
                Triple("ERROR_DEVICE_NOT_FOUND", "Storage is unavailable on this device.", false)
            DownloadManager.ERROR_FILE_ALREADY_EXISTS ->
                Triple("ERROR_FILE_ALREADY_EXISTS", "A file with the same name already exists.", false)
            DownloadManager.ERROR_FILE_ERROR ->
                Triple("ERROR_FILE_ERROR", "Unable to write downloaded file to storage.", false)
            DownloadManager.ERROR_HTTP_DATA_ERROR ->
                Triple("ERROR_HTTP_DATA_ERROR", "Network transfer interrupted. Please retry.", true)
            DownloadManager.ERROR_INSUFFICIENT_SPACE ->
                Triple("ERROR_INSUFFICIENT_SPACE", "Not enough storage space available.", false)
            DownloadManager.ERROR_TOO_MANY_REDIRECTS ->
                Triple("ERROR_TOO_MANY_REDIRECTS", "Too many redirects from media server.", false)
            DownloadManager.ERROR_UNHANDLED_HTTP_CODE ->
                Triple("ERROR_UNHANDLED_HTTP_CODE", "Media server returned an unsupported response.", false)
            else ->
                Triple("DOWNLOAD_FAILED", "Download failed due to a network or server error.", true)
        }

        fun mapPausedReason(reason: Int): String = when (reason) {
            DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Waiting for Wi-Fi connection..."
            DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Waiting for network connection..."
            DownloadManager.PAUSED_WAITING_TO_RETRY -> "Connection dropped. Retrying..."
            else -> "Paused..."
        }
    }

    private var activeTrackingJob: Job? = null
    private var lastRequest: DirectMediaDownloadRequest? = null

    /**
     * Initiates download handling for [link]. If [link] is a social page URL rather than an
     * authorized direct media file URL, invokes [resolver] first and fails gracefully with a
     * clear user-facing error instead of passing a webpage URL to DownloadManager.
     */
    fun startDownload(
        link: DetectedSocialLink,
        explicitDirectRequest: DirectMediaDownloadRequest? = null,
        wifiOnly: Boolean = false
    ) {
        activeTrackingJob?.cancel()
        stateManager.markLoading(link, "Checking download source...")

        activeTrackingJob = scope.launch {
            try {
                val request = when {
                    explicitDirectRequest != null -> explicitDirectRequest.copy(wifiOnly = wifiOnly)
                    link.isDirectMediaUrl && SocialLinkDetector.isValidDirectMediaUrl(link.normalizedUrl) -> {
                        val ext = link.normalizedUrl.substringAfterLast('/', "")
                            .substringAfterLast('.', "mp4")
                            .substringBefore('?')
                            .lowercase()
                        val fileName = sanitizeFileName(
                            rawName = "${link.platform.id}_${link.mediaId}.$ext",
                            fallbackId = link.mediaId,
                            defaultExt = ext
                        )
                        DirectMediaDownloadRequest(
                            link = link,
                            directMediaUrl = link.normalizedUrl,
                            fileName = fileName,
                            title = "InstaFlow · ${link.platform.label}",
                            description = fileName,
                            wifiOnly = wifiOnly
                        )
                    }
                    else -> {
                        when (val resolved = resolver.resolveDirectUrl(link)) {
                            is AppResult.Success -> resolved.data.copy(wifiOnly = wifiOnly)
                            is AppResult.Error -> {
                                stateManager.markError(
                                    link = link,
                                    errorCode = resolved.code,
                                    message = resolved.message,
                                    retryable = resolved.retryable
                                )
                                return@launch
                            }
                        }
                    }
                }

                // Never allow a webpage URL (Reel, Post, Watch, Shorts) into DownloadManager.
                if (!SocialLinkDetector.isValidDirectMediaUrl(request.directMediaUrl)) {
                    stateManager.markError(
                        link = link,
                        errorCode = "DIRECT_URL_REQUIRED",
                        message = "Open InstaFlow to inspect this ${link.platform.label} link before downloading.",
                        retryable = false
                    )
                    return@launch
                }

                val safeName = sanitizeFileName(request.fileName, link.mediaId)
                val safeRequest = request.copy(fileName = safeName)
                val subFolder = subFolderFor(link.platform)
                lastRequest = safeRequest

                val enqueueResult = gateway.enqueue(safeRequest, subFolder)
                val downloadId = enqueueResult.getOrElse { err ->
                    InstaFlowLog.e(TAG, "DownloadManager enqueue failed", err)
                    stateManager.markError(
                        link = link,
                        errorCode = "ENQUEUE_FAILED",
                        message = err.message ?: "Unable to start download.",
                        retryable = true
                    )
                    return@launch
                }

                stateManager.markDownloading(
                    link = link,
                    downloadId = downloadId,
                    progressPercent = 0,
                    bytesDownloaded = 0L,
                    totalBytes = 0L,
                    statusMessage = "Queued in DownloadManager..."
                )

                trackDownloadProgress(link, downloadId, safeName, subFolder)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                InstaFlowLog.e(TAG, "Unexpected download error", t)
                stateManager.markError(
                    link = link,
                    errorCode = "INTERNAL_ERROR",
                    message = t.message ?: "Unexpected error while downloading.",
                    retryable = true
                )
            }
        }
    }

    fun retryLast() {
        val prev = lastRequest
        val link = prev?.link ?: stateManager.currentLink ?: return
        startDownload(
            link = link,
            explicitDirectRequest = prev,
            wifiOnly = prev?.wifiOnly ?: false
        )
    }

    fun cancelActive(): Boolean {
        activeTrackingJob?.cancel()
        activeTrackingJob = null
        val activeId = stateManager.activeDownloadId ?: return false
        val removed = runCatching { gateway.cancel(activeId) }.getOrDefault(false)
        stateManager.currentLink?.let { link ->
            stateManager.markError(
                link = link,
                errorCode = "CANCELLED",
                message = "Download cancelled.",
                retryable = true
            )
        }
        return removed
    }

    fun dispose() {
        activeTrackingJob?.cancel()
        activeTrackingJob = null
    }

    private suspend fun trackDownloadProgress(
        link: DetectedSocialLink,
        downloadId: Long,
        fileName: String,
        subFolder: String
    ) {
        withContext(ioDispatcher) {
            while (isActive) {
                val snapshot = gateway.query(downloadId)
                if (snapshot == null) {
                    stateManager.markError(
                        link = link,
                        errorCode = "DOWNLOAD_NOT_FOUND",
                        message = "Download task was removed or cancelled.",
                        retryable = true
                    )
                    return@withContext
                }

                when (snapshot.state) {
                    ManagedDownloadState.PENDING -> {
                        stateManager.markDownloading(
                            link = link,
                            downloadId = downloadId,
                            progressPercent = snapshot.progressPercent,
                            bytesDownloaded = snapshot.bytesDownloaded,
                            totalBytes = snapshot.totalBytes,
                            statusMessage = "Queued..."
                        )
                    }
                    ManagedDownloadState.RUNNING -> {
                        stateManager.markDownloading(
                            link = link,
                            downloadId = downloadId,
                            progressPercent = snapshot.progressPercent,
                            bytesDownloaded = snapshot.bytesDownloaded,
                            totalBytes = snapshot.totalBytes,
                            statusMessage = if (snapshot.progressPercent > 0) {
                                "Downloading · ${snapshot.progressPercent}%"
                            } else {
                                "Downloading..."
                            }
                        )
                    }
                    ManagedDownloadState.PAUSED -> {
                        stateManager.markDownloading(
                            link = link,
                            downloadId = downloadId,
                            progressPercent = snapshot.progressPercent,
                            bytesDownloaded = snapshot.bytesDownloaded,
                            totalBytes = snapshot.totalBytes,
                            statusMessage = snapshot.errorMessage ?: "Paused..."
                        )
                    }
                    ManagedDownloadState.SUCCESSFUL -> {
                        stateManager.markSuccess(
                            link = link,
                            downloadId = downloadId,
                            fileName = snapshot.fileName ?: fileName,
                            outputUri = snapshot.localUri,
                            savedLocationLabel = "Downloads/$subFolder"
                        )
                        return@withContext
                    }
                    ManagedDownloadState.FAILED -> {
                        stateManager.markError(
                            link = link,
                            errorCode = snapshot.errorCode ?: "DOWNLOAD_FAILED",
                            message = snapshot.errorMessage ?: "Download failed.",
                            retryable = snapshot.retryable
                        )
                        return@withContext
                    }
                }
                delay(pollIntervalMs)
            }
        }
    }
}

/**
 * Production [DownloadGateway] backed by Android's system [DownloadManager].
 * Saves into public Downloads without requiring legacy WRITE_EXTERNAL_STORAGE on API 29–36.
 */
class AndroidDownloadManagerGateway(
    private val context: Context
) : DownloadGateway {

    private val downloadManager: DownloadManager?
        get() = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager

    override fun enqueue(request: DirectMediaDownloadRequest, subFolder: String): Result<Long> {
        val dm = downloadManager
            ?: return Result.failure(IllegalStateException("Android DownloadManager service unavailable."))
        return runCatching {
            val dmRequest = DownloadManager.Request(Uri.parse(request.directMediaUrl)).apply {
                setTitle(request.title)
                setDescription(request.description)
                setAllowedOverMetered(!request.wifiOnly)
                setAllowedOverRoaming(false)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                request.mimeType?.takeIf { it.isNotBlank() }?.let { setMimeType(it) }
                setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    "$subFolder/${request.fileName}"
                )
            }
            dm.enqueue(dmRequest)
        }
    }

    override fun query(downloadId: Long): ManagedDownloadSnapshot? {
        val dm = downloadManager ?: return null
        val cursor = runCatching {
            dm.query(DownloadManager.Query().setFilterById(downloadId))
        }.getOrNull() ?: return null

        cursor.use { c ->
            if (!c.moveToFirst()) return null
            val statusIdx = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val reasonIdx = c.getColumnIndex(DownloadManager.COLUMN_REASON)
            val bytesIdx = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalIdx = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val uriIdx = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)

            val status = if (statusIdx >= 0) c.getInt(statusIdx) else DownloadManager.STATUS_PENDING
            val reason = if (reasonIdx >= 0) c.getInt(reasonIdx) else 0
            val bytesDownloaded = if (bytesIdx >= 0) c.getLong(bytesIdx).coerceAtLeast(0L) else 0L
            val totalBytes = if (totalIdx >= 0) c.getLong(totalIdx).coerceAtLeast(0L) else 0L
            val localUri = if (uriIdx >= 0) c.getString(uriIdx) else null
            val progress = if (totalBytes > 0L) {
                ((bytesDownloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
            } else {
                0
            }

            return when (status) {
                DownloadManager.STATUS_PENDING -> ManagedDownloadSnapshot(
                    downloadId = downloadId,
                    state = ManagedDownloadState.PENDING,
                    bytesDownloaded = bytesDownloaded,
                    totalBytes = totalBytes,
                    progressPercent = progress
                )
                DownloadManager.STATUS_RUNNING -> ManagedDownloadSnapshot(
                    downloadId = downloadId,
                    state = ManagedDownloadState.RUNNING,
                    bytesDownloaded = bytesDownloaded,
                    totalBytes = totalBytes,
                    progressPercent = progress
                )
                DownloadManager.STATUS_PAUSED -> ManagedDownloadSnapshot(
                    downloadId = downloadId,
                    state = ManagedDownloadState.PAUSED,
                    bytesDownloaded = bytesDownloaded,
                    totalBytes = totalBytes,
                    progressPercent = progress,
                    errorMessage = MediaDownloadHandler.mapPausedReason(reason)
                )
                DownloadManager.STATUS_SUCCESSFUL -> ManagedDownloadSnapshot(
                    downloadId = downloadId,
                    state = ManagedDownloadState.SUCCESSFUL,
                    bytesDownloaded = bytesDownloaded.coerceAtLeast(totalBytes),
                    totalBytes = totalBytes.coerceAtLeast(bytesDownloaded),
                    progressPercent = 100,
                    localUri = localUri
                )
                DownloadManager.STATUS_FAILED -> {
                    val (code, message, retryable) = MediaDownloadHandler.mapFailureReason(reason)
                    ManagedDownloadSnapshot(
                        downloadId = downloadId,
                        state = ManagedDownloadState.FAILED,
                        bytesDownloaded = bytesDownloaded,
                        totalBytes = totalBytes,
                        progressPercent = progress,
                        errorCode = code,
                        errorMessage = message,
                        retryable = retryable
                    )
                }
                else -> ManagedDownloadSnapshot(
                    downloadId = downloadId,
                    state = ManagedDownloadState.PENDING,
                    bytesDownloaded = bytesDownloaded,
                    totalBytes = totalBytes,
                    progressPercent = progress
                )
            }
        }
    }

    override fun cancel(downloadId: Long): Boolean {
        val dm = downloadManager ?: return false
        return runCatching { dm.remove(downloadId) > 0 }.getOrDefault(false)
    }
}
