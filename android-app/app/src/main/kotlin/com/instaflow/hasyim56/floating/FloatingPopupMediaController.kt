package com.instaflow.hasyim56.floating

import com.instaflow.hasyim56.core.datastore.UserPreferencesStore
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.domain.repository.MediaRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates end-to-end URL inspection, format selection, download execution, cancellation,
 * retry, and real-time progress synchronization directly inside the Floating Popup.
 *
 * Reuses the app's existing [MediaRepository] (backed by Room + WorkManager + embedded engines /
 * authorized API) so downloads started from the Floating Popup continue safely in the background,
 * emit standard notifications via `DownloadNotificationHelper`, and stay synchronized with the main
 * app's History & Detail views without modifying any repository or API contracts.
 */
class FloatingPopupMediaController(
    private val repository: MediaRepository,
    private val stateManager: DownloadStateManager,
    private val directDownloadHandler: MediaDownloadHandler,
    private val linkDetector: SocialLinkDetector,
    private val preferencesProvider: suspend () -> UserPreferences = { UserPreferences() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher)
) {
    constructor(
        repository: MediaRepository,
        preferencesStore: UserPreferencesStore,
        stateManager: DownloadStateManager,
        directDownloadHandler: MediaDownloadHandler,
        linkDetector: SocialLinkDetector
    ) : this(
        repository = repository,
        stateManager = stateManager,
        directDownloadHandler = directDownloadHandler,
        linkDetector = linkDetector,
        preferencesProvider = {
            try {
                preferencesStore.preferences.first()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                UserPreferences()
            }
        }
    )

    companion object {
        private const val TAG = "FloatingPopupController"

        fun resolveDefaultFormatId(metadata: MediaMetadata, prefs: UserPreferences): String {
            val preferred = when {
                prefs.outputFormat.equals("m4a", ignoreCase = true) ->
                    metadata.formats.firstOrNull { it.isAudioOnly }?.id ?: prefs.defaultFormatId
                else -> prefs.defaultFormatId
            }
            return metadata.formats.firstOrNull { it.id == preferred }?.id
                ?: metadata.formats.firstOrNull()?.id
                ?: preferred
        }

        fun buildDisplayTitle(metadata: MediaMetadata): String {
            val firstCaptionLine = metadata.caption
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
            if (!firstCaptionLine.isNullOrBlank()) {
                return firstCaptionLine.take(120)
            }
            if (metadata.authorName.isNotBlank()) {
                return "${metadata.authorName} · ${metadata.mediaType.name}"
            }
            return "${metadata.platform.label} ${metadata.mediaType.name} (${metadata.postId})"
        }

        fun destinationLabelFor(platform: MediaPlatform, format: MediaFormat? = null): String {
            return when {
                platform == MediaPlatform.TIKTOK -> "Downloads/InstaFlow/TikTok"
                platform == MediaPlatform.FACEBOOK -> "Downloads/InstaFlow/Facebook"
                platform == MediaPlatform.YOUTUBE -> "Downloads/InstaFlow/Youtube"
                format != null && (
                    format.container.lowercase(Locale.US) in setOf("jpg", "jpeg", "png", "webp") ||
                        format.id.lowercase(Locale.US) in setOf("original_image", "carousel_images", "carousel_all")
                    ) -> "Downloads/InstaFlow/InstaFlow_Images"
                else -> "Downloads/InstaFlow"
            }
        }

        fun formatDurationSec(durationSec: Double): String {
            val total = durationSec.toInt().coerceAtLeast(0)
            if (total <= 0) return ""
            val hours = total / 3600
            val mins = (total % 3600) / 60
            val secs = total % 60
            return if (hours > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
            } else {
                String.format(Locale.US, "%d:%02d", mins, secs)
            }
        }

        fun formatSizeBytes(bytes: Long, estimated: Boolean = false): String {
            if (bytes <= 0L) return "Size pending"
            val prefix = if (estimated) "~" else ""
            return when {
                bytes < 1024L -> "$prefix$bytes B"
                bytes < 1024L * 1024L -> String.format(Locale.US, "%s%.1f KB", prefix, bytes / 1024.0)
                else -> String.format(Locale.US, "%s%.2f MB", prefix, bytes / (1024.0 * 1024.0))
            }
        }
    }

    private var inspectJob: Job? = null
    private var actionJob: Job? = null
    private var historyObserverJob: Job? = null

    @Volatile
    private var trackedRecordId: String? = null

    @Volatile
    private var observedRecordId: String? = null

    @Volatile
    private var lastObservedUpdatedAtMs: Long = 0L

    @Volatile
    private var trackedLink: DetectedSocialLink? = null

    @Volatile
    private var trackedMetadata: MediaMetadata? = null

    private val inspectGeneration = AtomicLong(0L)

    /**
     * Validates raw user input / pasted text and immediately starts in-popup inspection.
     *
     * @return the validated [DetectedSocialLink] if valid, or null after placing an error state.
     */
    fun inspectRawInput(rawInput: String): DetectedSocialLink? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return null
        }
        return when (val result = linkDetector.detectFromText(trimmed, LinkSource.MANUAL, recordForDedup = false)) {
            is LinkDetectionResult.Detected -> {
                inspectLink(result.link)
                result.link
            }
            is LinkDetectionResult.Duplicate -> {
                val revalidated = linkDetector.validateSingleUrl(result.normalizedUrl, LinkSource.MANUAL, recordForDedup = false)
                if (revalidated is LinkDetectionResult.Detected) {
                    inspectLink(revalidated.link)
                    revalidated.link
                } else {
                    null
                }
            }
            is LinkDetectionResult.Invalid -> {
                null
            }
            is LinkDetectionResult.Empty -> null
        }
    }

    /**
     * Inspects an already validated [link] directly through [MediaRepository.inspectMedia]
     * without leaving the current app or opening `MainActivity`.
     */
    fun inspectLink(link: DetectedSocialLink) {
        if (link.isDirectMediaUrl) {
            stateManager.showDetected(link)
            return
        }

        inspectJob?.cancel()
        val generation = inspectGeneration.incrementAndGet()
        trackedLink = link
        trackedMetadata = null
        trackedRecordId = null
        stopHistoryObserver()

        stateManager.markInspecting(
            link = link,
            message = "Inspecting ${link.platform.label} metadata & available formats..."
        )

        inspectJob = scope.launch {
            try {
                when (val result = repository.inspectMedia(link.normalizedUrl)) {
                    is AppResult.Success -> {
                        if (inspectGeneration.get() != generation) return@launch
                        val metadata = result.data
                        val prefs = runCatching { preferencesProvider() }.getOrDefault(UserPreferences())
                        if (inspectGeneration.get() != generation) return@launch
                        val defaultFormat = resolveDefaultFormatId(metadata, prefs)
                        trackedMetadata = metadata
                        if (metadata.formats.isEmpty()) {
                            stateManager.markError(
                                link = link,
                                errorCode = "NO_FORMATS",
                                message = "No downloadable formats are available for this ${link.platform.label} link.",
                                retryable = true
                            )
                        } else {
                            stateManager.markReady(
                                link = link,
                                metadata = metadata,
                                selectedFormatId = defaultFormat
                            )
                        }
                    }
                    is AppResult.Error -> {
                        if (inspectGeneration.get() != generation) return@launch
                        stateManager.markError(
                            link = link,
                            errorCode = result.code,
                            message = result.message,
                            retryable = result.retryable
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (inspectGeneration.get() != generation) return@launch
                InstaFlowLog.e(TAG, "Unexpected error inspecting link in floating popup", t)
                stateManager.markError(
                    link = link,
                    errorCode = "INSPECT_ERROR",
                    message = t.message ?: "Unable to inspect media information.",
                    retryable = true
                )
            } finally {
                if (inspectGeneration.get() == generation) {
                    inspectJob = null
                }
            }
        }
    }

    /**
     * Safely cancels an in-flight media inspection and leaves the popup responsive for retry.
     */
    fun cancelInspection() {
        val hadActiveInspect = inspectJob?.isActive == true || stateManager.state.value is FloatingPopupUiState.Inspecting
        inspectGeneration.incrementAndGet()
        inspectJob?.cancel()
        inspectJob = null
        if (hadActiveInspect) {
            val link = stateManager.currentLink ?: trackedLink ?: return
            stateManager.markError(
                link = link,
                errorCode = "CANCELLED",
                message = "Media inspection cancelled. Tap Retry to inspect again.",
                retryable = true
            )
        }
    }

    /**
     * Changes the selected quality/format option directly inside the popup.
     */
    fun selectFormat(formatId: String): Boolean {
        return stateManager.selectFormat(formatId)
    }

    /**
     * Starts a download using the currently inspected [MediaMetadata] and selected format
     * via the app's background [MediaRepository.enqueueDownload] pipeline.
     */
    fun startSelectedDownload() {
        val current = stateManager.state.value
        when (current) {
            is FloatingPopupUiState.Ready -> {
                if (current.isStartingDownload) return
                enqueueViaRepository(current.link, current.metadata, current.selectedFormatId)
            }
            is FloatingPopupUiState.Detected -> {
                if (current.link.isDirectMediaUrl) {
                    directDownloadHandler.startDownload(current.link)
                } else {
                    inspectLink(current.link)
                }
            }
            else -> Unit
        }
    }

    /**
     * Cancels either an active background [MediaRepository] download or a legacy direct download.
     */
    fun cancelActiveDownload() {
        inspectGeneration.incrementAndGet()
        inspectJob?.cancel()
        inspectJob = null
        actionJob?.cancel()
        actionJob = null

        val currentLink = stateManager.currentLink
        val sameTrackedLink = currentLink != null && trackedLink?.normalizedUrl == currentLink.normalizedUrl
        val recordId = stateManager.currentRecordId ?: trackedRecordId?.takeIf { sameTrackedLink }
        if (!recordId.isNullOrBlank()) {
            scope.launch {
                runCatching { repository.cancelDownload(recordId) }
                    .onFailure { InstaFlowLog.e(TAG, "Failed cancelling recordId=$recordId from popup", it) }
            }
            return
        }
        directDownloadHandler.cancelActive()
    }

    /**
     * Retries the last failed/cancelled job, or re-inspects if metadata has not been fetched yet.
     */
    fun retryLastAction() {
        val current = stateManager.state.value
        val link = stateManager.currentLink ?: trackedLink ?: return
        val sameTrackedLink = trackedLink?.normalizedUrl == link.normalizedUrl
        val recordId = (current as? FloatingPopupUiState.Error)?.activeRecordId
            ?: trackedRecordId?.takeIf { sameTrackedLink }
        val metaForRetry = if (sameTrackedLink) trackedMetadata else stateManager.currentMetadata

        if (!recordId.isNullOrBlank()) {
            actionJob?.cancel()
            stateManager.markLoading(link, "Retrying download...")
            actionJob = scope.launch {
                try {
                    when (val result = repository.retryDownload(recordId)) {
                        is AppResult.Success -> {
                            trackedRecordId = result.data.id
                            trackedLink = link
                            trackedMetadata = metaForRetry
                            stateManager.updateFromDownloadRecord(link, result.data, metaForRetry)
                            ensureHistoryObserver(
                                recordId = result.data.id,
                                link = link,
                                minUpdatedAtMs = result.data.updatedAtEpochMs
                            )
                        }
                        is AppResult.Error -> {
                            stateManager.markError(
                                link = link,
                                errorCode = result.code,
                                message = result.message,
                                retryable = result.retryable
                            )
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    InstaFlowLog.e(TAG, "Failed retrying recordId=$recordId from popup", t)
                    stateManager.markError(
                        link = link,
                        errorCode = "RETRY_FAILED",
                        message = t.message ?: "Unable to retry download.",
                        retryable = true
                    )
                }
            }
            return
        }

        if (link.isDirectMediaUrl) {
            directDownloadHandler.retryLast()
        } else {
            inspectLink(link)
        }
    }

    /**
     * Resets inspection and observer state when closing the popup while allowing any active
     * background WorkManager download to continue uninterrupted.
     */
    fun onOverlayDetached(cancelDirectDownload: Boolean = false) {
        inspectGeneration.incrementAndGet()
        inspectJob?.cancel()
        inspectJob = null
        actionJob?.cancel()
        actionJob = null
        stopHistoryObserver()
        if (cancelDirectDownload) {
            directDownloadHandler.cancelActive()
        }
    }

    /**
     * Re-attaches the Room/history observer if the popup is re-opened while tracking a record.
     */
    fun resumeTrackingIfActive() {
        val link = stateManager.currentLink ?: trackedLink ?: return
        val sameTrackedLink = trackedLink?.normalizedUrl == link.normalizedUrl
        val recordId = stateManager.currentRecordId ?: trackedRecordId?.takeIf { sameTrackedLink } ?: return
        ensureHistoryObserver(recordId, link)
    }

    fun dispose() {
        onOverlayDetached(cancelDirectDownload = false)
        directDownloadHandler.dispose()
    }

    private fun enqueueViaRepository(
        link: DetectedSocialLink,
        metadata: MediaMetadata,
        formatId: String
    ) {
        actionJob?.cancel()
        stateManager.markStartingDownload(true)
        trackedLink = link
        trackedMetadata = metadata

        actionJob = scope.launch {
            try {
                when (val result = repository.enqueueDownload(metadata, formatId)) {
                    is AppResult.Success -> {
                        val record = result.data
                        trackedRecordId = record.id
                        stateManager.updateFromDownloadRecord(link, record, metadata)
                        ensureHistoryObserver(
                            recordId = record.id,
                            link = link,
                            forceRestart = true,
                            minUpdatedAtMs = record.updatedAtEpochMs
                        )
                    }
                    is AppResult.Error -> {
                        stateManager.markError(
                            link = link,
                            errorCode = result.code,
                            message = result.message,
                            retryable = result.retryable
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                InstaFlowLog.e(TAG, "Failed starting download from floating popup", t)
                stateManager.markError(
                    link = link,
                    errorCode = "ENQUEUE_FAILED",
                    message = t.message ?: "Unable to queue background download.",
                    retryable = true
                )
            }
        }
    }

    private fun ensureHistoryObserver(
        recordId: String,
        link: DetectedSocialLink,
        forceRestart: Boolean = false,
        minUpdatedAtMs: Long = 0L
    ) {
        if (!forceRestart && historyObserverJob?.isActive == true && observedRecordId == recordId) {
            if (minUpdatedAtMs > lastObservedUpdatedAtMs) {
                lastObservedUpdatedAtMs = minUpdatedAtMs
            }
            return
        }
        stopHistoryObserver()
        observedRecordId = recordId
        lastObservedUpdatedAtMs = minUpdatedAtMs
        historyObserverJob = scope.launch {
            repository.observeHistory()
                .catch { err ->
                    InstaFlowLog.w(TAG, "Floating popup history observer error for recordId=$recordId", err)
                }
                .collect { records ->
                    val matching = records.firstOrNull { it.id == recordId } ?: return@collect
                    if (matching.updatedAtEpochMs > 0L && matching.updatedAtEpochMs < lastObservedUpdatedAtMs) {
                        return@collect
                    }
                    if (matching.updatedAtEpochMs > lastObservedUpdatedAtMs) {
                        lastObservedUpdatedAtMs = matching.updatedAtEpochMs
                    }
                    stateManager.updateFromDownloadRecord(
                        link = link,
                        record = matching,
                        metadata = trackedMetadata
                    )
                }
        }
    }

    private fun stopHistoryObserver() {
        historyObserverJob?.cancel()
        historyObserverJob = null
        observedRecordId = null
        lastObservedUpdatedAtMs = 0L
    }
}
