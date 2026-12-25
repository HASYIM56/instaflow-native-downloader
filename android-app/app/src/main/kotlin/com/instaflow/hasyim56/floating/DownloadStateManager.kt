package com.instaflow.hasyim56.floating

import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaMetadata
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lifecycle state for the floating popup downloader UI.
 *
 * Existing states and constructor parameters are preserved for full backward compatibility.
 * [Inspecting] and [Ready] power in-popup URL inspection, metadata preview, and format selection.
 */
sealed interface FloatingPopupUiState {
    data object Hidden : FloatingPopupUiState

    data class Detected(
        val link: DetectedSocialLink
    ) : FloatingPopupUiState

    data class Inspecting(
        val link: DetectedSocialLink,
        val message: String = "Inspecting media information..."
    ) : FloatingPopupUiState

    data class Ready(
        val link: DetectedSocialLink,
        val metadata: MediaMetadata,
        val selectedFormatId: String,
        val isStartingDownload: Boolean = false
    ) : FloatingPopupUiState

    data class Loading(
        val link: DetectedSocialLink,
        val message: String = "Preparing download..."
    ) : FloatingPopupUiState

    data class Downloading(
        val link: DetectedSocialLink,
        val downloadId: Long,
        val progressPercent: Int,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val statusMessage: String = "Downloading...",
        val activeRecordId: String? = null,
        val title: String? = null,
        val thumbnailUrl: String? = null,
        val formatLabel: String? = null,
        val lifecycleStage: String? = null,
        val metadata: MediaMetadata? = null,
        val selectedFormatId: String? = null
    ) : FloatingPopupUiState

    data class Success(
        val link: DetectedSocialLink,
        val downloadId: Long,
        val fileName: String,
        val outputUri: String?,
        val savedLocationLabel: String,
        val activeRecordId: String? = null,
        val title: String? = null,
        val thumbnailUrl: String? = null,
        val formatLabel: String? = null,
        val totalBytes: Long = 0L,
        val metadata: MediaMetadata? = null
    ) : FloatingPopupUiState

    data class Error(
        val link: DetectedSocialLink,
        val errorCode: String,
        val message: String,
        val retryable: Boolean = true,
        val attempt: Int = 1,
        val activeRecordId: String? = null,
        val metadata: MediaMetadata? = null,
        val selectedFormatId: String? = null
    ) : FloatingPopupUiState
}

/**
 * Centralized, thread-safe state machine for floating popup lifecycle, metadata inspection,
 * format selection, and real-time download progress synchronization.
 */
class DownloadStateManager {
    private val _state = MutableStateFlow<FloatingPopupUiState>(FloatingPopupUiState.Hidden)
    val state: StateFlow<FloatingPopupUiState> = _state.asStateFlow()

    val currentLink: DetectedSocialLink?
        get() = when (val current = _state.value) {
            is FloatingPopupUiState.Hidden -> null
            is FloatingPopupUiState.Detected -> current.link
            is FloatingPopupUiState.Inspecting -> current.link
            is FloatingPopupUiState.Ready -> current.link
            is FloatingPopupUiState.Loading -> current.link
            is FloatingPopupUiState.Downloading -> current.link
            is FloatingPopupUiState.Success -> current.link
            is FloatingPopupUiState.Error -> current.link
        }

    val currentMetadata: MediaMetadata?
        get() = when (val current = _state.value) {
            is FloatingPopupUiState.Ready -> current.metadata
            is FloatingPopupUiState.Downloading -> current.metadata
            is FloatingPopupUiState.Success -> current.metadata
            is FloatingPopupUiState.Error -> current.metadata
            else -> null
        }

    val currentRecordId: String?
        get() = when (val current = _state.value) {
            is FloatingPopupUiState.Downloading -> current.activeRecordId
            is FloatingPopupUiState.Success -> current.activeRecordId
            is FloatingPopupUiState.Error -> current.activeRecordId
            else -> null
        }

    val activeDownloadId: Long?
        get() = (_state.value as? FloatingPopupUiState.Downloading)?.downloadId

    fun isDownloadActive(): Boolean {
        return _state.value is FloatingPopupUiState.Downloading
    }

    fun showDetected(link: DetectedSocialLink): Boolean {
        val current = _state.value
        if (current is FloatingPopupUiState.Downloading &&
            current.link.normalizedUrl == link.normalizedUrl
        ) {
            return false
        }
        if (current is FloatingPopupUiState.Inspecting &&
            current.link.normalizedUrl == link.normalizedUrl
        ) {
            return false
        }
        if (current is FloatingPopupUiState.Ready &&
            current.link.normalizedUrl == link.normalizedUrl
        ) {
            return false
        }
        if (current is FloatingPopupUiState.Detected &&
            current.link.normalizedUrl == link.normalizedUrl
        ) {
            return false
        }
        _state.value = FloatingPopupUiState.Detected(link)
        return true
    }

    fun markInspecting(
        link: DetectedSocialLink,
        message: String = "Inspecting ${link.platform.label} link..."
    ) {
        _state.value = FloatingPopupUiState.Inspecting(link = link, message = message)
    }

    fun markReady(
        link: DetectedSocialLink,
        metadata: MediaMetadata,
        selectedFormatId: String,
        isStartingDownload: Boolean = false
    ) {
        val resolvedFormat = metadata.formats.firstOrNull { it.id == selectedFormatId }?.id
            ?: metadata.formats.firstOrNull()?.id
            ?: selectedFormatId
        _state.value = FloatingPopupUiState.Ready(
            link = link,
            metadata = metadata,
            selectedFormatId = resolvedFormat,
            isStartingDownload = isStartingDownload
        )
    }

    fun selectFormat(formatId: String): Boolean {
        val current = _state.value
        if (current is FloatingPopupUiState.Ready) {
            if (current.isStartingDownload) return false
            val valid = current.metadata.formats.any { it.id == formatId }
            if (!valid) return false
            if (current.selectedFormatId == formatId) return true
            _state.value = current.copy(selectedFormatId = formatId)
            return true
        }
        return false
    }

    fun markStartingDownload(starting: Boolean) {
        val current = _state.value
        if (current is FloatingPopupUiState.Ready) {
            _state.value = current.copy(isStartingDownload = starting)
        }
    }

    fun markLoading(link: DetectedSocialLink, message: String = "Preparing download...") {
        _state.value = FloatingPopupUiState.Loading(link = link, message = message)
    }

    fun markDownloading(
        link: DetectedSocialLink,
        downloadId: Long,
        progressPercent: Int,
        bytesDownloaded: Long,
        totalBytes: Long,
        statusMessage: String = "Downloading..."
    ) {
        val clamped = progressPercent.coerceIn(0, 100)
        val prev = _state.value
        val sameLink = currentLink?.normalizedUrl == link.normalizedUrl
        val prevMeta = if (sameLink) {
            (prev as? FloatingPopupUiState.Ready)?.metadata
                ?: (prev as? FloatingPopupUiState.Downloading)?.metadata
        } else {
            null
        }
        val prevFormatId = if (sameLink) {
            (prev as? FloatingPopupUiState.Ready)?.selectedFormatId
                ?: (prev as? FloatingPopupUiState.Downloading)?.selectedFormatId
        } else {
            null
        }
        _state.value = FloatingPopupUiState.Downloading(
            link = link,
            downloadId = downloadId,
            progressPercent = clamped,
            bytesDownloaded = bytesDownloaded.coerceAtLeast(0L),
            totalBytes = totalBytes.coerceAtLeast(0L),
            statusMessage = statusMessage,
            metadata = prevMeta,
            selectedFormatId = prevFormatId
        )
    }

    fun markSuccess(
        link: DetectedSocialLink,
        downloadId: Long,
        fileName: String,
        outputUri: String?,
        savedLocationLabel: String = "Downloads/InstaFlow"
    ) {
        val prevMeta = if (currentLink?.normalizedUrl == link.normalizedUrl) currentMetadata else null
        _state.value = FloatingPopupUiState.Success(
            link = link,
            downloadId = downloadId,
            fileName = fileName,
            outputUri = outputUri,
            savedLocationLabel = savedLocationLabel,
            metadata = prevMeta
        )
    }

    fun markError(
        link: DetectedSocialLink,
        errorCode: String,
        message: String,
        retryable: Boolean = true
    ) {
        val sameLink = currentLink?.normalizedUrl == link.normalizedUrl
        val nextAttempt = when (val prev = _state.value) {
            is FloatingPopupUiState.Error -> if (prev.link.normalizedUrl == link.normalizedUrl) {
                prev.attempt + 1
            } else {
                1
            }
            else -> 1
        }
        val prevRecordId = if (sameLink) currentRecordId else null
        val prevMeta = if (sameLink) currentMetadata else null
        val prevFormatId = if (sameLink) {
            when (val prev = _state.value) {
                is FloatingPopupUiState.Ready -> prev.selectedFormatId
                is FloatingPopupUiState.Downloading -> prev.selectedFormatId
                is FloatingPopupUiState.Error -> prev.selectedFormatId
                else -> null
            }
        } else {
            null
        }
        _state.value = FloatingPopupUiState.Error(
            link = link,
            errorCode = errorCode,
            message = message,
            retryable = retryable,
            attempt = nextAttempt,
            activeRecordId = prevRecordId,
            metadata = prevMeta,
            selectedFormatId = prevFormatId
        )
    }

    /**
     * Synchronizes the floating popup directly with a [DownloadRecord] from the shared Room
     * database / WorkManager pipeline so both the floating popup and main app stay consistent.
     */
    fun updateFromDownloadRecord(
        link: DetectedSocialLink,
        record: DownloadRecord,
        metadata: MediaMetadata? = currentMetadata
    ) {
        val syntheticId = record.id.hashCode().toLong() and 0x7FFFFFFFL
        val folderLabel = when (val sub = record.subFolder) {
            null, "" -> "Downloads/InstaFlow"
            else -> if (sub.startsWith("InstaFlow", ignoreCase = true)) {
                "Downloads/$sub"
            } else {
                "Downloads/InstaFlow/$sub"
            }
        }
        val displayTitle = metadata?.let { meta ->
            meta.caption.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
                ?: meta.authorName.takeIf { it.isNotBlank() }
        } ?: record.caption.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
            ?: record.fileName
            ?: "${record.platform.label} ${record.mediaType.name}"

        val thumb = record.thumbnailUrl ?: metadata?.thumbnailUrl

        when (record.status) {
            DownloadStatus.QUEUED,
            DownloadStatus.FETCHING,
            DownloadStatus.PROCESSING -> {
                val stageText = when (record.lifecycleStage.uppercase()) {
                    "INITIALIZING" -> "Initializing download task..."
                    "VALIDATING", "EXTRACTING", "FETCHING" -> "Preparing media stream..."
                    "MERGING" -> "Merging video & audio streams..."
                    "SAVING" -> "Saving to $folderLabel..."
                    "QUEUED" -> record.errorMessage ?: "Queued in background..."
                    else -> {
                        if (record.progress > 0) {
                            "Downloading · ${record.progress}%"
                        } else {
                            "Starting download..."
                        }
                    }
                }
                _state.value = FloatingPopupUiState.Downloading(
                    link = link,
                    downloadId = syntheticId,
                    progressPercent = record.progress.coerceIn(0, 100),
                    bytesDownloaded = record.bytesDownloaded.coerceAtLeast(0L),
                    totalBytes = record.totalBytes.coerceAtLeast(0L),
                    statusMessage = stageText,
                    activeRecordId = record.id,
                    title = displayTitle,
                    thumbnailUrl = thumb,
                    formatLabel = record.formatLabel,
                    lifecycleStage = record.lifecycleStage,
                    metadata = metadata,
                    selectedFormatId = record.formatId
                )
            }
            DownloadStatus.COMPLETED -> {
                _state.value = FloatingPopupUiState.Success(
                    link = link,
                    downloadId = syntheticId,
                    fileName = record.fileName ?: "${record.platform.id}_${record.postId}.${record.container}",
                    outputUri = record.localUri,
                    savedLocationLabel = folderLabel,
                    activeRecordId = record.id,
                    title = displayTitle,
                    thumbnailUrl = thumb,
                    formatLabel = record.formatLabel,
                    totalBytes = record.totalBytes.coerceAtLeast(record.bytesDownloaded),
                    metadata = metadata
                )
            }
            DownloadStatus.FAILED -> {
                val nextAttempt = record.attempt.coerceAtLeast(1)
                val errorCode = record.errorCode ?: "DOWNLOAD_FAILED"
                val isRetryable = errorCode !in setOf(
                    "INVALID_URL",
                    "UNSUPPORTED_URL",
                    "ACCESS_DENIED",
                    "MEDIA_UNAVAILABLE",
                    "NO_VIDEO_MEDIA",
                    "STORAGE_FULL",
                    "INVALID_ARGUMENT"
                )
                _state.value = FloatingPopupUiState.Error(
                    link = link,
                    errorCode = errorCode,
                    message = record.errorMessage ?: "Download failed. Please retry.",
                    retryable = isRetryable,
                    attempt = nextAttempt,
                    activeRecordId = record.id,
                    metadata = metadata,
                    selectedFormatId = record.formatId
                )
            }
            DownloadStatus.CANCELLED -> {
                _state.value = FloatingPopupUiState.Error(
                    link = link,
                    errorCode = "CANCELLED",
                    message = record.errorMessage ?: "Download cancelled.",
                    retryable = true,
                    attempt = record.attempt.coerceAtLeast(1),
                    activeRecordId = record.id,
                    metadata = metadata,
                    selectedFormatId = record.formatId
                )
            }
        }
    }

    fun dismiss() {
        _state.value = FloatingPopupUiState.Hidden
    }
}

