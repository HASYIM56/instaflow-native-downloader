package com.instaflow.hasyim56.ui.state

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StorageManager
import com.instaflow.hasyim56.core.datastore.UserPreferencesStore
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.core.update.AppRepositoryMetadata
import com.instaflow.hasyim56.core.update.AppUpdateUiState
import com.instaflow.hasyim56.core.update.GitHubUpdateChecker
import com.instaflow.hasyim56.core.update.UpdateCheckResult
import com.instaflow.hasyim56.core.update.UpdateErrorKind
import com.instaflow.hasyim56.domain.duplicate.DuplicateCheckResult
import com.instaflow.hasyim56.domain.duplicate.DuplicateContentDetector
import com.instaflow.hasyim56.domain.duplicate.DuplicateMatch
import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.domain.repository.MediaRepository
import com.instaflow.hasyim56.domain.validator.FacebookUrlValidator
import com.instaflow.hasyim56.domain.validator.TikTokUrlValidator
import com.instaflow.hasyim56.domain.validator.YouTubeUrlValidator
import com.instaflow.hasyim56.floating.ui.FloatingUiConfig
import com.instaflow.hasyim56.floating.ui.FloatingUiSurfaceStyle
import com.instaflow.hasyim56.floating.ui.FloatingUiVariant
import com.instaflow.hasyim56.subtitle.SubtitleJobManager
import com.instaflow.hasyim56.subtitle.model.ModelManager
import com.instaflow.hasyim56.subtitle.model.ModelStatusInfo
import com.instaflow.hasyim56.subtitle.model.SubtitleJobState
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class DuplicatePromptState(
    val metadata: MediaMetadata,
    val formatId: String,
    val audioTrackId: String?,
    val match: DuplicateMatch
)

data class HomeUiState(
    val urlInput: String = "",
    val selectedPlatform: MediaPlatform = MediaPlatform.INSTAGRAM,
    val isInspecting: Boolean = false,
    val isStartingDownload: Boolean = false,
    val metadata: MediaMetadata? = null,
    val selectedFormatId: String = "hd_1080p",
    val selectedAudioTrackId: String? = null,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val pendingDuplicatePrompt: DuplicatePromptState? = null,
    val inspectSuccessToken: Int = 0
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val repository: MediaRepository,
    private val preferencesStore: UserPreferencesStore,
    private val storageManager: Hasyim56StorageManager,
    private val modelManager: ModelManager,
    private val subtitleJobManager: SubtitleJobManager,
    private val repoMetadata: AppRepositoryMetadata,
    private val updateChecker: GitHubUpdateChecker,
    private val duplicateDetector: DuplicateContentDetector
) : ViewModel() {

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    val history: StateFlow<List<DownloadRecord>> = repository.observeHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val initialTheme = preferencesStore.initialThemeSnapshot()
    private val initialFloatingUiConfig = preferencesStore.initialFloatingUiConfigSnapshot()

    val preferences: StateFlow<UserPreferences> = preferencesStore.preferences
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            UserPreferences(
                darkMode = initialTheme.isDark,
                themeId = initialTheme.id,
                floatingUiConfig = initialFloatingUiConfig
            )
        )

    val subtitleJobState: StateFlow<SubtitleJobState> = subtitleJobManager.currentJob
    val modelStatuses: StateFlow<Map<WhisperModelId, ModelStatusInfo>> = modelManager.statuses

    private val _modelStorageBytes = MutableStateFlow(0L)
    val modelStorageBytes: StateFlow<Long> = _modelStorageBytes.asStateFlow()

    private val _updateState = MutableStateFlow(
        AppUpdateUiState(
            repositoryFullName = repoMetadata.fullName,
            repositoryUrl = repoMetadata.repoUrl,
            currentVersion = repoMetadata.currentVersionName,
            dismissedTag = updateChecker.getDismissedTag(),
            lastCheckedEpochMs = updateChecker.getCachedSnapshot()?.checkedAtEpochMs ?: 0L
        )
    )
    val updateState: StateFlow<AppUpdateUiState> = _updateState.asStateFlow()

    private var inspectJob: Job? = null
    private var updateCheckJob: Job? = null
    private val modelDownloadJobs = mutableMapOf<WhisperModelId, Job>()

    init {
        viewModelScope.launch {
            runCatching { repository.recoverPendingDownloads() }
                .onFailure { InstaFlowLog.e("MainViewModel", "Failed recovering pending downloads", it) }
        }
    }

    fun onPlatformSelected(platform: MediaPlatform) {
        _homeState.update { it.copy(selectedPlatform = platform, errorMessage = null) }
    }

    fun onUrlChanged(newUrl: String) {
        val detected = when {
            TikTokUrlValidator.isTikTokUrl(newUrl) -> MediaPlatform.TIKTOK
            FacebookUrlValidator.isFacebookUrl(newUrl) -> MediaPlatform.FACEBOOK
            YouTubeUrlValidator.isYouTubeUrl(newUrl) -> MediaPlatform.YOUTUBE
            newUrl.contains("instagram.com", ignoreCase = true) ||
                newUrl.contains("instagr.am", ignoreCase = true) -> MediaPlatform.INSTAGRAM
            else -> null
        }
        _homeState.update {
            it.copy(
                urlInput = newUrl,
                selectedPlatform = detected ?: it.selectedPlatform,
                errorMessage = null
            )
        }
    }

    fun onFormatSelected(formatId: String) {
        _homeState.update { it.copy(selectedFormatId = formatId) }
    }

    fun onAudioTrackSelected(trackId: String?) {
        val cleaned = trackId?.trim()?.takeIf { it.isNotEmpty() }
        _homeState.update { it.copy(selectedAudioTrackId = cleaned) }
    }

    fun inspectCurrentUrl() {
        inspectJob?.cancel()
        val url = _homeState.value.urlInput
        inspectJob = viewModelScope.launch {
            _homeState.update { it.copy(isInspecting = true, errorMessage = null, statusMessage = null) }
            when (val res = repository.inspectMedia(url)) {
                is AppResult.Success -> {
                    val prefs = preferences.value
                    val defaultId = when {
                        prefs.outputFormat == "m4a" ->
                            res.data.formats.firstOrNull { it.isAudioOnly }?.id ?: prefs.defaultFormatId
                        else -> prefs.defaultFormatId
                    }
                    val picked = res.data.formats.firstOrNull { it.id == defaultId }?.id
                        ?: res.data.formats.firstOrNull()?.id
                        ?: "hd_1080p"
                    val shouldExposeAudioPicker = res.data.audioTracks.size > 1 ||
                        (res.data.platform == MediaPlatform.YOUTUBE && res.data.audioTracks.isNotEmpty())
                    val pickedAudioTrackId = when {
                        !shouldExposeAudioPicker -> null
                        res.data.audioTracks.size == 1 -> res.data.audioTracks.first().id
                        else -> res.data.audioTracks.firstOrNull { it.isOriginal }?.id
                            ?: res.data.audioTracks.firstOrNull { it.isDefault }?.id
                            ?: res.data.audioTracks.first().id
                    }
                    _homeState.update {
                        it.copy(
                            isInspecting = false,
                            metadata = res.data,
                            selectedFormatId = picked,
                            selectedAudioTrackId = pickedAudioTrackId,
                            statusMessage = "Media information loaded",
                            inspectSuccessToken = it.inspectSuccessToken + 1
                        )
                    }
                }
                is AppResult.Error -> {
                    _homeState.update {
                        it.copy(
                            isInspecting = false,
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    fun startDownload() {
        val meta = _homeState.value.metadata ?: return
        val formatId = _homeState.value.selectedFormatId
        val selectedFormat = meta.formats.firstOrNull { it.id == formatId }
        val shouldForwardAudioTrack = (
            meta.audioTracks.size > 1 ||
                (meta.platform == MediaPlatform.YOUTUBE && meta.audioTracks.isNotEmpty())
            ) && (selectedFormat == null || !selectedFormat.isAudioOnly || meta.audioTracks.size > 1)
        val audioTrackId = if (shouldForwardAudioTrack) {
            _homeState.value.selectedAudioTrackId
        } else {
            null
        }
        viewModelScope.launch {
            _homeState.update { it.copy(isStartingDownload = true, errorMessage = null, pendingDuplicatePrompt = null) }
            if (preferences.value.duplicateDetectionEnabled) {
                val snapshotHistory = history.value
                val checkResult = withContext(Dispatchers.IO) {
                    duplicateDetector.check(
                        metadata = meta,
                        formatId = formatId,
                        history = snapshotHistory
                    )
                }
                when (checkResult) {
                    is DuplicateCheckResult.DuplicateFound -> {
                        _homeState.update {
                            it.copy(
                                isStartingDownload = false,
                                pendingDuplicatePrompt = DuplicatePromptState(
                                    metadata = meta,
                                    formatId = formatId,
                                    audioTrackId = audioTrackId,
                                    match = checkResult.match
                                )
                            )
                        }
                        return@launch
                    }
                    is DuplicateCheckResult.CheckFailed -> {
                        InstaFlowLog.w("MainViewModel", "Duplicate check skipped after error: ${checkResult.message}", checkResult.cause)
                    }
                    DuplicateCheckResult.None -> Unit
                }
            }
            enqueueDownloadInternal(meta, formatId, audioTrackId)
        }
    }

    fun confirmDuplicateDownload() {
        val pending = _homeState.value.pendingDuplicatePrompt ?: return
        viewModelScope.launch {
            _homeState.update { it.copy(isStartingDownload = true, errorMessage = null, pendingDuplicatePrompt = null) }
            enqueueDownloadInternal(pending.metadata, pending.formatId, pending.audioTrackId)
        }
    }

    fun dismissDuplicatePrompt() {
        _homeState.update {
            it.copy(
                isStartingDownload = false,
                pendingDuplicatePrompt = null,
                statusMessage = "Unduhan dibatalkan"
            )
        }
    }

    private suspend fun enqueueDownloadInternal(
        meta: MediaMetadata,
        formatId: String,
        audioTrackId: String?
    ) {
        when (val res = repository.enqueueDownload(meta, formatId, audioTrackId)) {
            is AppResult.Success -> {
                _homeState.update {
                    it.copy(
                        isStartingDownload = false,
                        statusMessage = "Queued ${res.data.fileName}"
                    )
                }
            }
            is AppResult.Error -> {
                _homeState.update {
                    it.copy(
                        isStartingDownload = false,
                        errorMessage = res.message
                    )
                }
            }
        }
    }

    fun cancelDownload(jobId: String) {
        viewModelScope.launch { repository.cancelDownload(jobId) }
    }

    fun retryDownload(jobId: String) {
        viewModelScope.launch { repository.retryDownload(jobId) }
    }

    fun deleteHistoryItem(jobId: String) {
        viewModelScope.launch { repository.deleteRecord(jobId) }
    }

    fun clearHistory() {
        viewModelScope.launch { repository.clearHistory() }
    }

    fun setTheme(theme: AppTheme) {
        viewModelScope.launch { preferencesStore.setTheme(theme) }
    }

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setDarkMode(enabled) }
    }

    fun setAutoPreview(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setAutoPreview(enabled) }
    }

    fun setHapticFeedback(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setHapticFeedback(enabled) }
    }

    fun setBiometricLock(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setBiometricLock(enabled) }
    }

    fun setDefaultFormat(formatId: String) {
        viewModelScope.launch { preferencesStore.setDefaultFormat(formatId) }
    }

    fun setOutputFormat(format: String) {
        viewModelScope.launch { preferencesStore.setOutputFormat(format) }
    }

    fun setWifiOnlyDownloads(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setWifiOnlyDownloads(enabled) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setNotificationsEnabled(enabled) }
    }

    fun setVibrateOnComplete(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setVibrateOnComplete(enabled) }
    }

    fun setDuplicateDetectionEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setDuplicateDetectionEnabled(enabled) }
    }

    fun setCustomNotificationBarEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setCustomNotificationBarEnabled(enabled) }
    }

    fun setCustomStorageTreeUri(uri: Uri?) {
        viewModelScope.launch {
            if (uri != null) {
                storageManager.persistTreeUri(uri)
                preferencesStore.setCustomStorageUri(uri.toString())
            } else {
                storageManager.clearPersistedTreeUri()
                preferencesStore.setCustomStorageUri(null)
            }
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch { preferencesStore.setOnboardingCompleted(true) }
    }

    fun updateAiSubtitleSettings(settings: SubtitleSettings) {
        viewModelScope.launch {
            preferencesStore.updateAiSubtitleSettings(settings)
            if (settings.enabled) {
                refreshWhisperModels()
            }
        }
    }

    fun refreshWhisperModels() {
        viewModelScope.launch {
            modelManager.refreshAllStatuses(verifyHashes = false)
            _modelStorageBytes.value = modelManager.getStorageUsageBytes()
        }
    }

    fun downloadWhisperModel(model: WhisperModelId) {
        if (modelDownloadJobs[model]?.isActive == true) return
        modelDownloadJobs[model] = viewModelScope.launch {
            try {
                modelManager.downloadModel(model)
            } finally {
                _modelStorageBytes.value = modelManager.getStorageUsageBytes()
            }
        }
    }

    fun cancelWhisperModelDownload(model: WhisperModelId) {
        modelManager.cancelDownload(model)
        modelDownloadJobs.remove(model)?.cancel()
        viewModelScope.launch {
            _modelStorageBytes.value = modelManager.getStorageUsageBytes()
        }
    }

    fun deleteWhisperModel(model: WhisperModelId) {
        modelDownloadJobs.remove(model)?.cancel()
        viewModelScope.launch {
            modelManager.deleteModel(model)
            _modelStorageBytes.value = modelManager.getStorageUsageBytes()
        }
    }

    fun setSubtitleOutputType(outputType: SubtitleOutputType) {
        val updated = preferences.value.aiSubtitleSettings.copy(outputType = outputType)
        viewModelScope.launch {
            preferencesStore.updateAiSubtitleSettings(updated)
        }
    }

    fun startSubtitleForRecord(sourceUri: Uri, mediaTitle: String) {
        val subtitleSettings = preferences.value.aiSubtitleSettings
        subtitleJobManager.startSubtitleJob(
            sourceUri = sourceUri,
            mediaTitle = mediaTitle,
            settings = subtitleSettings
        )
    }

    fun cancelSubtitleJob(jobId: String) {
        subtitleJobManager.cancelJob(jobId)
    }

    fun setFloatingPopupEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setFloatingPopupEnabled(enabled) }
    }

    fun setClipboardDetectionEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setClipboardDetectionEnabled(enabled) }
    }

    fun updateFloatingUiConfig(config: FloatingUiConfig) {
        val safe = config.sanitized()
        viewModelScope.launch { preferencesStore.updateFloatingUiConfig(safe) }
    }

    fun setFloatingUiVariant(variant: FloatingUiVariant) {
        val current = preferences.value.floatingUiConfig
        updateFloatingUiConfig(current.copy(variant = variant))
    }

    fun setFloatingUiOpacity(opacity: Float) {
        val current = preferences.value.floatingUiConfig
        updateFloatingUiConfig(current.copy(opacity = opacity))
    }

    fun setFloatingUiBlur(blurRadiusDp: Int) {
        val current = preferences.value.floatingUiConfig
        updateFloatingUiConfig(current.copy(blurRadiusDp = blurRadiusDp))
    }

    fun setFloatingUiSurfaceStyle(surfaceStyle: FloatingUiSurfaceStyle) {
        val current = preferences.value.floatingUiConfig
        updateFloatingUiConfig(current.copy(surfaceStyle = surfaceStyle))
    }

    fun applyDetectedSocialUrl(normalizedUrl: String, statusNote: String = "Link detected and ready to inspect") {
        val detected = when {
            TikTokUrlValidator.isTikTokUrl(normalizedUrl) -> MediaPlatform.TIKTOK
            FacebookUrlValidator.isFacebookUrl(normalizedUrl) -> MediaPlatform.FACEBOOK
            YouTubeUrlValidator.isYouTubeUrl(normalizedUrl) -> MediaPlatform.YOUTUBE
            normalizedUrl.contains("instagram.com", ignoreCase = true) ||
                normalizedUrl.contains("instagr.am", ignoreCase = true) -> MediaPlatform.INSTAGRAM
            else -> return
        }
        _homeState.update {
            it.copy(
                urlInput = normalizedUrl,
                selectedPlatform = detected,
                errorMessage = null,
                statusMessage = statusNote
            )
        }
    }

    fun checkForUpdates(force: Boolean = false) {
        if (updateCheckJob?.isActive == true && !force) return
        updateCheckJob?.cancel()
        updateCheckJob = viewModelScope.launch {
            val cachedDismissed = updateChecker.getDismissedTag()
            _updateState.update {
                it.copy(
                    isChecking = true,
                    repositoryFullName = repoMetadata.fullName,
                    repositoryUrl = repoMetadata.repoUrl,
                    currentVersion = repoMetadata.currentVersionName,
                    isUpToDate = if (force) false else it.isUpToDate,
                    isRateLimited = if (force) false else it.isRateLimited,
                    dismissedTag = if (force) null else cachedDismissed,
                    statusMessage = if (force) "Memeriksa pembaruan di GitHub…" else it.statusMessage
                )
            }
            val result = try {
                updateChecker.checkForUpdate(force = force)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                InstaFlowLog.w("MainViewModel", "Unexpected update check failure", t)
                UpdateCheckResult.Unavailable(
                    reason = "Gagal memeriksa pembaruan.",
                    errorKind = UpdateErrorKind.UNKNOWN
                )
            }
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    val normalizedCurrent = com.instaflow.hasyim56.core.update.SemanticVersion
                        .normalizeTag(result.currentVersion)
                        .ifBlank { result.currentVersion }
                    _updateState.update {
                        it.copy(
                            isChecking = false,
                            availableRelease = result.release,
                            isUpToDate = false,
                            isLocalNewer = false,
                            latestReleaseTag = result.release.displayTag,
                            isRateLimited = false,
                            fromCache = result.fromCache,
                            errorKind = UpdateErrorKind.NONE,
                            dismissedTag = if (force) null else updateChecker.getDismissedTag(),
                            lastCheckedEpochMs = updateChecker.getCachedSnapshot()?.checkedAtEpochMs ?: System.currentTimeMillis(),
                            statusMessage = "New Update Available · ${result.release.displayTag} (Installed: v$normalizedCurrent)"
                        )
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    val normalizedCurrent = com.instaflow.hasyim56.core.update.SemanticVersion
                        .normalizeTag(result.currentVersion)
                        .ifBlank { result.currentVersion }
                    val message = if (result.isLocalNewer && !result.latestVersion.isNullOrBlank()) {
                        "Already Updated · Installed v$normalizedCurrent is newer than latest release (${result.latestVersion})."
                    } else {
                        "Already Updated · You are using the latest version (v$normalizedCurrent)."
                    }
                    _updateState.update {
                        it.copy(
                            isChecking = false,
                            availableRelease = null,
                            isUpToDate = true,
                            isLocalNewer = result.isLocalNewer,
                            latestReleaseTag = result.latestVersion,
                            isRateLimited = false,
                            fromCache = result.fromCache,
                            errorKind = UpdateErrorKind.NONE,
                            lastCheckedEpochMs = updateChecker.getCachedSnapshot()?.checkedAtEpochMs ?: System.currentTimeMillis(),
                            statusMessage = message
                        )
                    }
                }
                is UpdateCheckResult.Unavailable -> {
                    _updateState.update {
                        it.copy(
                            isChecking = false,
                            availableRelease = null,
                            isUpToDate = false,
                            isLocalNewer = false,
                            isRateLimited = result.rateLimited,
                            fromCache = false,
                            errorKind = result.errorKind,
                            statusMessage = result.reason
                        )
                    }
                }
            }
        }
    }

    fun dismissUpdateBanner() {
        val tag = _updateState.value.availableRelease?.displayTag ?: return
        updateChecker.dismissTag(tag)
        _updateState.update { it.copy(dismissedTag = tag) }
    }
}
