package com.instaflow.hasyim56.floating

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import coil.Coil
import coil.request.Disposable
import coil.request.ImageRequest
import com.instaflow.hasyim56.MainActivity
import com.instaflow.hasyim56.R
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.floating.ui.FloatingUiConfig
import com.instaflow.hasyim56.floating.ui.FloatingUiOverlayRenderer
import com.instaflow.hasyim56.floating.ui.FloatingUiStateProjector
import com.instaflow.hasyim56.floating.ui.FloatingUiSyncPrefs
import com.instaflow.hasyim56.floating.ui.FloatingUiVariant
import com.instaflow.hasyim56.floating.ui.OverlayLifecycleOwner
import com.instaflow.hasyim56.ui.theme.MochiPalettes
import com.instaflow.hasyim56.ui.theme.MochiThemeTokens
import com.instaflow.hasyim56.ui.theme.ThemeSyncPrefs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Manages the native Android [WindowManager] floating popup overlay (`TYPE_APPLICATION_OVERLAY`).
 *
 * Enhanced as a self-contained control center for Instagram, YouTube, TikTok & Facebook URL inspection,
 * metadata/thumbnail preview, quality/format selection, background download execution,
 * real-time progress tracking, minimize-to-chip mode, cancellation, retry, and file opening —
 * without requiring users to switch to or open [MainActivity].
 *
 * Lifecycle & safety guarantees:
 * - Always uses `@ApplicationContext` so the overlay survives short-lived share trampoline activities.
 * - Requires explicit `SYSTEM_ALERT_WINDOW` permission via [OverlayPermissionManager] before attaching.
 * - Keeps `FLAG_NOT_FOCUSABLE` by default so background apps stay interactive; dynamically toggles
 *   focusability only while the user edits the URL input field.
 * - Cancels Coil image requests and coroutine observers on detach/release to prevent memory leaks.
 * - Re-applies the active InstaFlow theme palette (`Pitch Black`, `Soft Charcoal`, `Minimal White`,
 *   `Dark Silver`) on every attach and state render.
 */
@Singleton
class FloatingPopupManager @Inject constructor(
    @ApplicationContext private val appContext: Context,
    val socialLinkDetector: SocialLinkDetector,
    val permissionManager: OverlayPermissionManager,
    val stateManager: DownloadStateManager,
    val downloadHandler: MediaDownloadHandler,
    val mediaController: FloatingPopupMediaController
) {
    companion object {
        private const val TAG = "FloatingPopupManager"
        const val EXTRA_SHARED_URL = "extra_shared_url"
        const val EXTRA_OPEN_FROM_POPUP = "extra_open_from_popup"
        private const val DEFAULT_TOP_OFFSET_DP = 64
        private const val HORIZONTAL_MARGIN_DP = 14
        private const val MAX_POPUP_WIDTH_DP = 420
        private const val MAX_FORMATS_HEIGHT_DP = 168
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val windowManager: WindowManager?
        get() = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private var overlayView: View? = null
    private var composeOverlayView: ComposeView? = null
    private var composeLifecycleOwner: OverlayLifecycleOwner? = null
    private var activeOverlayVariant: FloatingUiVariant = FloatingUiVariant.LEGACY
    private val composeConfigState = mutableStateOf(FloatingUiConfig())
    private val composeModelState = mutableStateOf(FloatingUiStateProjector.project(FloatingPopupUiState.Hidden))
    private val composeAppDarkState = mutableStateOf(true)
    private val composeCollapsedState = mutableStateOf(false)
    private var layoutParams: WindowManager.LayoutParams? = null
    private var stateObserverJob: Job? = null
    private var thumbnailDisposable: Disposable? = null
    private var loadedThumbnailUrl: String? = null
    private var isAttached: Boolean = false
    private var isMinimized: Boolean = false
    private var isInputFocused: Boolean = false
    private var inlineFeedbackMessage: String? = null
    private var inlineFeedbackIsError: Boolean = false
    private var lastRenderedFormatsSignature: String = ""
    private var lastAppliedThemeId: String? = null
    private var currentPlatformFallback: MediaPlatform = MediaPlatform.INSTAGRAM

    /**
     * Shows the floating popup for [link] if overlay permission is granted.
     *
     * @param autoInspect When true, immediately starts in-popup metadata inspection so the user
     *   sees title, thumbnail, author, and selectable formats without opening [MainActivity].
     * @return true if the overlay was displayed (or updated), false if permission is missing.
     */
    fun showForLink(link: DetectedSocialLink, autoInspect: Boolean = false): Boolean {
        if (!permissionManager.canDrawOverlays()) {
            InstaFlowLog.w(TAG, "Overlay permission not granted; skipping floating popup")
            return false
        }
        inlineFeedbackMessage = null
        inlineFeedbackIsError = false
        isMinimized = false
        currentPlatformFallback = link.platform
        val accepted = stateManager.showDetected(link)
        attachOverlayOnMainThread()
        if (autoInspect && !link.isDirectMediaUrl) {
            val current = stateManager.state.value
            if (accepted || current is FloatingPopupUiState.Detected) {
                mediaController.inspectLink(link)
            } else {
                mediaController.resumeTrackingIfActive()
            }
        } else if (!accepted && isAttached) {
            mediaController.resumeTrackingIfActive()
            return true
        }
        return true
    }

    /**
     * Opens the Floating Popup Control Center directly (e.g., from Settings or quick shortcut)
     * so users can paste or type a supported HTTPS URL (Instagram, YouTube, TikTok, or Facebook)
     * without switching apps.
     */
    fun showControlCenter(
        initialUrl: String? = null,
        platformFallback: MediaPlatform? = null
    ): Boolean {
        if (!permissionManager.canDrawOverlays()) {
            InstaFlowLog.w(TAG, "Overlay permission not granted; cannot launch floating control center")
            return false
        }
        isMinimized = false
        inlineFeedbackMessage = null
        inlineFeedbackIsError = false
        if (platformFallback != null) {
            currentPlatformFallback = platformFallback
        }
        if (!initialUrl.isNullOrBlank()) {
            when (val detection = socialLinkDetector.detectFromText(initialUrl, LinkSource.MANUAL, recordForDedup = false)) {
                is LinkDetectionResult.Detected -> {
                    return showForLink(detection.link, autoInspect = true)
                }
                is LinkDetectionResult.Duplicate -> {
                    val revalidated = socialLinkDetector.validateSingleUrl(
                        detection.normalizedUrl,
                        LinkSource.MANUAL,
                        recordForDedup = false
                    )
                    if (revalidated is LinkDetectionResult.Detected) {
                        return showForLink(revalidated.link, autoInspect = true)
                    }
                }
                is LinkDetectionResult.Invalid -> {
                    inlineFeedbackMessage = detection.reason
                    inlineFeedbackIsError = true
                }
                is LinkDetectionResult.Empty -> Unit
            }
        }
        if (stateManager.state.value is FloatingPopupUiState.Hidden) {
            attachOverlayOnMainThread()
        } else {
            attachOverlayOnMainThread()
            mediaController.resumeTrackingIfActive()
        }
        return true
    }

    /**
     * Closes the floating overlay.
     *
     * Active WorkManager background downloads continue running safely with system notifications;
     * only transient inspection/observers are detached. Use the Cancel button to stop a transfer.
     */
    fun dismissPopup() {
        val activeRecord = stateManager.currentRecordId
        val activeDownload = stateManager.isDownloadActive()
        if (activeDownload && !activeRecord.isNullOrBlank()) {
            mediaController.onOverlayDetached(cancelDirectDownload = false)
            mainHandler.post {
                Toast.makeText(appContext, "Download continues in background notification.", Toast.LENGTH_SHORT).show()
            }
        } else {
            mediaController.onOverlayDetached(cancelDirectDownload = true)
            downloadHandler.cancelActive()
        }
        isInputFocused = false
        isMinimized = false
        inlineFeedbackMessage = null
        inlineFeedbackIsError = false
        stateManager.dismiss()
        detachOverlayOnMainThread()
    }

    fun release() {
        stateObserverJob?.cancel()
        stateObserverJob = null
        cancelThumbnailLoad()
        mediaController.dispose()
        detachOverlayOnMainThread()
    }

    /**
     * Applies updated floating UI customization settings immediately if an overlay is currently open.
     */
    fun refreshOverlayStyle() {
        val action = {
            if (isAttached) {
                val desiredConfig = FloatingUiSyncPrefs.getSavedConfig(appContext)
                if (desiredConfig.variant != activeOverlayVariant) {
                    detachInternal()
                    attachInternal()
                } else if (activeOverlayVariant != FloatingUiVariant.LEGACY) {
                    composeConfigState.value = desiredConfig
                    composeAppDarkState.value = ThemeSyncPrefs.getSavedTheme(appContext).isDark
                    updateWindowBlur(desiredConfig)
                } else {
                    overlayView?.let { applyThemePalette(it, resolveTokens(), force = true) }
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    fun openMainApp(link: DetectedSocialLink?) {
        val activeRecordId = stateManager.currentRecordId
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!activeRecordId.isNullOrBlank()) {
                putExtra("navigate_tab", "history")
                putExtra("record_id", activeRecordId)
            } else if (link != null) {
                putExtra(EXTRA_SHARED_URL, link.normalizedUrl)
            }
            putExtra(EXTRA_OPEN_FROM_POPUP, true)
        }
        val launched = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = ActivityOptions.makeBasic()
                appContext.startActivity(intent, options.toBundle())
            } else {
                appContext.startActivity(intent)
            }
        }.onFailure { err ->
            InstaFlowLog.e(TAG, "Failed launching MainActivity from floating popup", err)
        }.isSuccess
        if (launched) {
            mediaController.onOverlayDetached(cancelDirectDownload = false)
            stateManager.dismiss()
            detachOverlayOnMainThread()
        }
    }

    fun openSavedFile(outputUri: String?) {
        if (outputUri.isNullOrBlank()) {
            Toast.makeText(appContext, "Saved file location is unavailable.", Toast.LENGTH_SHORT).show()
            return
        }
        val parsed = runCatching { Uri.parse(outputUri) }.getOrNull() ?: return
        val mime = when {
            outputUri.endsWith(".m4a", ignoreCase = true) ||
                outputUri.endsWith(".mp3", ignoreCase = true) -> "audio/*"
            outputUri.endsWith(".jpg", ignoreCase = true) ||
                outputUri.endsWith(".jpeg", ignoreCase = true) ||
                outputUri.endsWith(".png", ignoreCase = true) ||
                outputUri.endsWith(".webp", ignoreCase = true) -> "image/*"
            else -> "video/*"
        }
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(parsed, mime)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val opened = runCatching { appContext.startActivity(viewIntent) }
            .onFailure { InstaFlowLog.w(TAG, "Unable to open saved media URI directly", it) }
            .isSuccess
        if (!opened) {
            openMainApp(stateManager.currentLink)
        }
    }

    private fun attachOverlayOnMainThread() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            attachInternal()
        } else {
            mainHandler.post { attachInternal() }
        }
    }

    private fun detachOverlayOnMainThread() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            detachInternal()
        } else {
            mainHandler.post { detachInternal() }
        }
    }

    private fun attachInternal() {
        if (!permissionManager.canDrawOverlays()) {
            detachInternal()
            return
        }
        val wm = windowManager ?: return
        val uiConfig = FloatingUiSyncPrefs.getSavedConfig(appContext)
        if (isAttached && overlayView != null) {
            if (uiConfig.variant != activeOverlayVariant) {
                detachInternal()
            } else if (uiConfig.variant == FloatingUiVariant.LEGACY) {
                applyThemePalette(overlayView!!)
                renderState(stateManager.state.value)
                return
            } else {
                composeConfigState.value = uiConfig
                composeAppDarkState.value = ThemeSyncPrefs.getSavedTheme(appContext).isDark
                composeModelState.value = FloatingUiStateProjector.project(
                    state = stateManager.state.value,
                    platformFallback = currentPlatformFallback
                )
                updateWindowBlur(uiConfig)
                return
            }
        }

        if (uiConfig.variant != FloatingUiVariant.LEGACY) {
            attachComposeOverlayInternal(wm, uiConfig)
            return
        }

        val density = appContext.resources.displayMetrics.density
        val screenW = appContext.resources.displayMetrics.widthPixels
        val horizontalMarginPx = (HORIZONTAL_MARGIN_DP * density).toInt()
        val maxCapPx = (MAX_POPUP_WIDTH_DP * density).toInt()
        val popupWidthPx = (screenW - horizontalMarginPx * 2)
            .coerceIn((260 * density).toInt(), maxCapPx.coerceAtLeast((260 * density).toInt()))
        val topOffsetPx = (DEFAULT_TOP_OFFSET_DP * density).toInt()

        val params = WindowManager.LayoutParams(
            popupWidthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = topOffsetPx
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            clearWindowBlurAndDimFlags(this)
        }

        val inflater = LayoutInflater.from(appContext)
        val root = inflater.inflate(R.layout.view_floating_popup, null)
        lastRenderedFormatsSignature = ""
        lastAppliedThemeId = null
        loadedThumbnailUrl = null
        applyThemePalette(root, resolveTokens(), force = true)
        wireInteractions(root, params)

        val added = runCatching {
            wm.addView(root, params)
            true
        }.onFailure { err ->
            InstaFlowLog.e(TAG, "Unable to add TYPE_APPLICATION_OVERLAY view", err)
        }.getOrDefault(false)

        if (!added) return

        overlayView = root
        composeOverlayView = null
        activeOverlayVariant = FloatingUiVariant.LEGACY
        layoutParams = params
        isAttached = true
        startObservingState()
        renderState(stateManager.state.value)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachComposeOverlayInternal(wm: WindowManager, uiConfig: FloatingUiConfig) {
        val isDock = uiConfig.variant == FloatingUiVariant.GLASS_DOCK
        val density = appContext.resources.displayMetrics.density
        val screenW = appContext.resources.displayMetrics.widthPixels
        val islandHorizontalMarginPx = (12 * density).toInt()
        val islandMaxPx = (350 * density).toInt()
        val widthPx = if (isDock) {
            WindowManager.LayoutParams.MATCH_PARENT
        } else {
            (screenW - islandHorizontalMarginPx * 2)
                .coerceIn((260 * density).toInt(), islandMaxPx.coerceAtLeast((260 * density).toInt()))
        }
        val topOffsetPx = if (isDock) 0 else (18 * density).toInt()

        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        val params = WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            baseFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = topOffsetPx
            applyWindowBlurFlags(this, uiConfig, density)
        }

        composeConfigState.value = uiConfig
        composeAppDarkState.value = ThemeSyncPrefs.getSavedTheme(appContext).isDark
        composeCollapsedState.value = isMinimized
        composeModelState.value = FloatingUiStateProjector.project(
            state = stateManager.state.value,
            platformFallback = currentPlatformFallback
        )

        val owner = OverlayLifecycleOwner()
        val composeView = ComposeView(appContext).apply {
            // Keep blur/glass strictly isolated inside the Compose card/dock containers;
            // never blur the underlying WindowManager surface or full screen.
            clipChildren = true
            clipToOutline = false
            setLayerType(View.LAYER_TYPE_NONE, null)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val activeConfig = composeConfigState.value
                val activeModel = composeModelState.value
                val appDark = composeAppDarkState.value
                val collapsed = composeCollapsedState.value
                FloatingUiOverlayRenderer(
                    config = activeConfig,
                    model = activeModel,
                    appThemeIsDark = appDark,
                    isCollapsed = collapsed,
                    onToggleCollapse = {
                        val next = !composeCollapsedState.value
                        composeCollapsedState.value = next
                        isMinimized = next
                    },
                    onPrimaryAction = { handlePrimaryOverlayAction() },
                    onSecondaryAction = { handleSecondaryOverlayAction() },
                    onDismiss = { dismissPopup() },
                    onOpenApp = { openMainApp(stateManager.currentLink) }
                )
            }
        }

        if (!isDock) {
            val touchSlop = ViewConfiguration.get(appContext).scaledTouchSlop
            var initialY = 0
            var initialTouchY = 0f
            var dragging = false
            composeView.setOnTouchListener { v, event ->
                val activeWm = windowManager ?: return@setOnTouchListener false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        initialY = params.y
                        initialTouchY = event.rawY
                        dragging = false
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val deltaY = (event.rawY - initialTouchY).toInt()
                        if (abs(deltaY) > touchSlop) {
                            dragging = true
                        }
                        if (dragging) {
                            val maxY = (appContext.resources.displayMetrics.heightPixels - v.height - 48)
                                .coerceAtLeast(24)
                            params.y = (initialY + deltaY).coerceIn(12, maxY)
                            runCatching { activeWm.updateViewLayout(v, params) }
                            true
                        } else {
                            false
                        }
                    }
                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_CANCEL -> {
                        val consumed = dragging
                        dragging = false
                        consumed
                    }
                    else -> false
                }
            }
        }

        owner.attachTo(composeView)

        val added = runCatching {
            wm.addView(composeView, params)
            true
        }.onFailure { err ->
            InstaFlowLog.e(TAG, "Unable to add Compose TYPE_APPLICATION_OVERLAY view", err)
            owner.detach()
        }.getOrDefault(false)

        if (!added) return

        overlayView = composeView
        composeOverlayView = composeView
        composeLifecycleOwner = owner
        activeOverlayVariant = uiConfig.variant
        layoutParams = params
        isAttached = true
        startObservingState()
    }

    private fun clearWindowBlurAndDimFlags(params: WindowManager.LayoutParams) {
        // Explicitly prevent SurfaceFlinger cross-window blur or dim behind the overlay window.
        // FLAG_BLUR_BEHIND blurs the entire screen area behind the window on API 31+ OEM builds
        // instead of scoping blur strictly to the Floating Island / Glass Dock card bounds.
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
            params.blurBehindRadius = 0
        }
    }

    private fun applyWindowBlurFlags(
        params: WindowManager.LayoutParams,
        @Suppress("UNUSED_PARAMETER") config: FloatingUiConfig,
        @Suppress("UNUSED_PARAMETER") density: Float
    ) {
        clearWindowBlurAndDimFlags(params)
    }

    private fun updateWindowBlur(config: FloatingUiConfig) {
        val view = composeOverlayView ?: return
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        val density = appContext.resources.displayMetrics.density
        val previousFlags = params.flags
        val previousRadius = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.blurBehindRadius else 0
        applyWindowBlurFlags(params, config, density)
        val newRadius = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.blurBehindRadius else 0
        if (params.flags != previousFlags || newRadius != previousRadius) {
            runCatching { wm.updateViewLayout(view, params) }
        }
    }

    private fun handlePrimaryOverlayAction() {
        when (val current = stateManager.state.value) {
            is FloatingPopupUiState.Hidden -> openMainApp(null)
            is FloatingPopupUiState.Detected -> {
                if (current.link.isDirectMediaUrl) {
                    downloadHandler.startDownload(current.link)
                } else {
                    mediaController.inspectLink(current.link)
                }
            }
            is FloatingPopupUiState.Ready -> mediaController.startSelectedDownload()
            is FloatingPopupUiState.Downloading -> mediaController.cancelActiveDownload()
            is FloatingPopupUiState.Inspecting -> mediaController.cancelInspection()
            is FloatingPopupUiState.Success -> {
                if (!current.outputUri.isNullOrBlank()) {
                    openSavedFile(current.outputUri)
                } else {
                    dismissPopup()
                }
            }
            is FloatingPopupUiState.Error -> {
                if (current.retryable) {
                    mediaController.retryLastAction()
                } else if (!current.link.isDirectMediaUrl) {
                    mediaController.inspectLink(current.link)
                } else {
                    openMainApp(current.link)
                }
            }
            is FloatingPopupUiState.Loading -> Unit
        }
    }

    private fun handleSecondaryOverlayAction() {
        when (stateManager.state.value) {
            is FloatingPopupUiState.Ready,
            is FloatingPopupUiState.Downloading -> openMainApp(stateManager.currentLink)
            else -> dismissPopup()
        }
    }

    private fun detachInternal() {
        stateObserverJob?.cancel()
        stateObserverJob = null
        cancelThumbnailLoad()
        loadedThumbnailUrl = null
        lastRenderedFormatsSignature = ""
        lastAppliedThemeId = null
        isInputFocused = false

        val view = overlayView ?: return
        val wm = windowManager
        if (isAttached && wm != null) {
            runCatching { hideSoftKeyboard(view) }
            runCatching { wm.removeViewImmediate(view) }
                .onFailure {
                    runCatching { wm.removeView(view) }
                }
        }
        composeLifecycleOwner?.detach()
        composeLifecycleOwner = null
        composeOverlayView = null
        activeOverlayVariant = FloatingUiVariant.LEGACY
        overlayView = null
        layoutParams = null
        isAttached = false
    }

    private fun startObservingState() {
        stateObserverJob?.cancel()
        stateObserverJob = scope.launch {
            stateManager.state.collectLatest { state ->
                if (!isAttached) return@collectLatest
                if (state is FloatingPopupUiState.Hidden) {
                    // Keep control center visible when launched directly with no active link
                    renderState(state)
                } else {
                    renderState(state)
                }
            }
        }
    }

    private fun setWindowFocusable(focusable: Boolean) {
        val root = overlayView ?: return
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        if (isInputFocused == focusable) return
        isInputFocused = focusable
        if (focusable) {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        runCatching { wm.updateViewLayout(root, params) }
    }

    private fun showSoftKeyboard(target: View) {
        target.requestFocus()
        val imm = appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideSoftKeyboard(target: View) {
        val imm = appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(target.windowToken, 0)
        target.clearFocus()
    }

    private fun readClipboardTextSafely(): String? {
        return ClipboardLinkHandler.readClipboardPlainTextSafely(appContext)
    }

    private fun submitUrlInput(inputView: EditText?) {
        val raw = inputView?.text?.toString()?.trim().orEmpty()
        if (inputView != null) {
            hideSoftKeyboard(inputView)
        }
        setWindowFocusable(false)
        if (raw.isEmpty()) {
            inlineFeedbackMessage = "Paste a supported HTTPS URL (${SocialLinkDetector.SUPPORTED_PLATFORMS_LABEL}) first."
            inlineFeedbackIsError = true
            renderState(stateManager.state.value)
            return
        }
        val detection = socialLinkDetector.detectFromText(raw, LinkSource.MANUAL, recordForDedup = false)
        when (detection) {
            is LinkDetectionResult.Detected -> {
                inlineFeedbackMessage = null
                inlineFeedbackIsError = false
                currentPlatformFallback = detection.link.platform
                mediaController.inspectLink(detection.link)
            }
            is LinkDetectionResult.Duplicate -> {
                val reval = socialLinkDetector.validateSingleUrl(detection.normalizedUrl, LinkSource.MANUAL, recordForDedup = false)
                if (reval is LinkDetectionResult.Detected) {
                    inlineFeedbackMessage = null
                    inlineFeedbackIsError = false
                    currentPlatformFallback = reval.link.platform
                    mediaController.inspectLink(reval.link)
                }
            }
            is LinkDetectionResult.Invalid -> {
                inlineFeedbackMessage = detection.reason
                inlineFeedbackIsError = true
                renderState(stateManager.state.value)
            }
            is LinkDetectionResult.Empty -> {
                inlineFeedbackMessage = "Paste a supported HTTPS URL (${SocialLinkDetector.SUPPORTED_PLATFORMS_LABEL}) first."
                inlineFeedbackIsError = true
                renderState(stateManager.state.value)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun wireInteractions(root: View, params: WindowManager.LayoutParams) {
        val touchSlop = ViewConfiguration.get(appContext).scaledTouchSlop
        val dragHandle = root.findViewById<View>(R.id.h56_popup_header)
        var initialY = 0
        var initialTouchY = 0f
        var dragging = false

        dragHandle?.setOnTouchListener { _, event ->
            val wm = windowManager ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = params.y
                    initialTouchY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaY = (event.rawY - initialTouchY).toInt()
                    if (abs(deltaY) > touchSlop) {
                        dragging = true
                    }
                    if (dragging) {
                        val maxY = (appContext.resources.displayMetrics.heightPixels - root.height - 48)
                            .coerceAtLeast(24)
                        params.y = (initialY + deltaY).coerceIn(24, maxY)
                        runCatching { wm.updateViewLayout(root, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    false
                }
                else -> false
            }
        }

        val urlInput = root.findViewById<EditText>(R.id.h56_popup_url_input)
        urlInput?.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                setWindowFocusable(true)
                mainHandler.post { showSoftKeyboard(v) }
            }
            false
        }
        urlInput?.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus && isInputFocused) {
                setWindowFocusable(false)
            }
        }
        urlInput?.setOnEditorActionListener { v, actionId, keyEvent ->
            val isGo = actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_SEARCH ||
                (keyEvent != null && keyEvent.keyCode == KeyEvent.KEYCODE_ENTER && keyEvent.action == KeyEvent.ACTION_DOWN)
            if (isGo) {
                submitUrlInput(v as? EditText)
                true
            } else {
                false
            }
        }

        root.findViewById<TextView>(R.id.h56_popup_btn_paste)?.setOnClickListener {
            val clip = readClipboardTextSafely()
            if (clip.isNullOrBlank()) {
                inlineFeedbackMessage = "Clipboard is empty or has no text."
                inlineFeedbackIsError = true
                renderState(stateManager.state.value)
            } else {
                urlInput?.setText(clip)
                urlInput?.setSelection(clip.length.coerceAtMost(urlInput.text?.length ?: 0))
                submitUrlInput(urlInput)
            }
        }

        root.findViewById<TextView>(R.id.h56_popup_btn_inspect)?.setOnClickListener {
            submitUrlInput(urlInput)
        }

        root.findViewById<ImageButton>(R.id.h56_popup_minimize)?.setOnClickListener {
            if (urlInput != null) {
                hideSoftKeyboard(urlInput)
            }
            setWindowFocusable(false)
            isMinimized = !isMinimized
            renderState(stateManager.state.value)
        }

        root.findViewById<ImageButton>(R.id.h56_popup_close)?.setOnClickListener {
            dismissPopup()
        }

        root.findViewById<TextView>(R.id.h56_popup_btn_dismiss)?.setOnClickListener {
            dismissPopup()
        }

        root.findViewById<TextView>(R.id.h56_popup_btn_open_app)?.setOnClickListener {
            openMainApp(stateManager.currentLink)
        }

        root.findViewById<TextView>(R.id.h56_popup_btn_open_file)?.setOnClickListener {
            val uri = (stateManager.state.value as? FloatingPopupUiState.Success)?.outputUri
            openSavedFile(uri)
        }

        root.findViewById<TextView>(R.id.h56_popup_btn_download)?.setOnClickListener {
            when (val current = stateManager.state.value) {
                is FloatingPopupUiState.Hidden -> {
                    submitUrlInput(urlInput)
                }
                is FloatingPopupUiState.Detected -> {
                    if (current.link.isDirectMediaUrl) {
                        downloadHandler.startDownload(current.link)
                    } else {
                        mediaController.inspectLink(current.link)
                    }
                }
                is FloatingPopupUiState.Ready -> {
                    mediaController.startSelectedDownload()
                }
                is FloatingPopupUiState.Downloading -> {
                    mediaController.cancelActiveDownload()
                }
                is FloatingPopupUiState.Error -> {
                    if (current.retryable) {
                        mediaController.retryLastAction()
                    } else if (!current.link.isDirectMediaUrl) {
                        mediaController.inspectLink(current.link)
                    } else {
                        openMainApp(current.link)
                    }
                }
                is FloatingPopupUiState.Success -> {
                    dismissPopup()
                }
                is FloatingPopupUiState.Inspecting -> {
                    mediaController.cancelInspection()
                }
                is FloatingPopupUiState.Loading -> Unit
            }
        }
    }

    private fun renderState(state: FloatingPopupUiState) {
        if (activeOverlayVariant != FloatingUiVariant.LEGACY && composeOverlayView != null) {
            composeConfigState.value = FloatingUiSyncPrefs.getSavedConfig(appContext)
            composeAppDarkState.value = ThemeSyncPrefs.getSavedTheme(appContext).isDark
            composeModelState.value = FloatingUiStateProjector.project(
                state = state,
                platformFallback = currentPlatformFallback
            )
            return
        }
        val root = overlayView ?: return
        val tokens = resolveTokens()
        applyThemePalette(root, tokens)

        val platformView = root.findViewById<TextView>(R.id.h56_popup_platform)
        val statusView = root.findViewById<TextView>(R.id.h56_popup_status)
        val minimizeBtn = root.findViewById<ImageButton>(R.id.h56_popup_minimize)
        val bodyContainer = root.findViewById<LinearLayout>(R.id.h56_popup_body)
        val miniRow = root.findViewById<LinearLayout>(R.id.h56_popup_mini_row)
        val miniProgress = root.findViewById<ProgressBar>(R.id.h56_popup_mini_progress)
        val miniLabel = root.findViewById<TextView>(R.id.h56_popup_mini_label)
        val urlInput = root.findViewById<EditText>(R.id.h56_popup_url_input)
        val urlView = root.findViewById<TextView>(R.id.h56_popup_url)
        val mediaCard = root.findViewById<LinearLayout>(R.id.h56_popup_media_card)
        val thumbView = root.findViewById<ImageView>(R.id.h56_popup_thumbnail)
        val badgeView = root.findViewById<TextView>(R.id.h56_popup_media_badge)
        val titleView = root.findViewById<TextView>(R.id.h56_popup_media_title)
        val authorView = root.findViewById<TextView>(R.id.h56_popup_media_author)
        val destView = root.findViewById<TextView>(R.id.h56_popup_destination)
        val messageView = root.findViewById<TextView>(R.id.h56_popup_message)
        val formatsHeading = root.findViewById<TextView>(R.id.h56_popup_formats_heading)
        val formatsScroll = root.findViewById<ScrollView>(R.id.h56_popup_formats_scroll)
        val formatsContainer = root.findViewById<LinearLayout>(R.id.h56_popup_formats_container)
        val progressBar = root.findViewById<ProgressBar>(R.id.h56_popup_progress)
        val progressLabel = root.findViewById<TextView>(R.id.h56_popup_progress_label)
        val primaryBtn = root.findViewById<TextView>(R.id.h56_popup_btn_download)
        val openFileBtn = root.findViewById<TextView>(R.id.h56_popup_btn_open_file)

        val primaryTextColor = tokens.textPrimary.toArgb()
        val secondaryColor = tokens.textSecondary.toArgb()
        val successColor = tokens.success.toArgb()
        val errorColor = tokens.error.toArgb()
        val warningColor = tokens.warning.toArgb()

        // Minimize / expand toggle rendering
        minimizeBtn?.setImageResource(
            if (isMinimized) android.R.drawable.arrow_down_float else android.R.drawable.arrow_up_float
        )
        minimizeBtn?.contentDescription = appContext.getString(
            if (isMinimized) R.string.floating_popup_expand else R.string.floating_popup_minimize
        )
        bodyContainer?.visibility = if (isMinimized) View.GONE else View.VISIBLE
        miniRow?.visibility = if (isMinimized) View.VISIBLE else View.GONE

        // Update mini status strip
        when (state) {
            is FloatingPopupUiState.Downloading -> {
                miniProgress?.isIndeterminate = state.progressPercent <= 0
                miniProgress?.progress = state.progressPercent
                miniLabel?.text = "${state.progressPercent}%"
            }
            is FloatingPopupUiState.Inspecting,
            is FloatingPopupUiState.Loading -> {
                miniProgress?.isIndeterminate = true
                miniLabel?.text = "..."
            }
            is FloatingPopupUiState.Success -> {
                miniProgress?.isIndeterminate = false
                miniProgress?.progress = 100
                miniLabel?.text = "100%"
            }
            else -> {
                miniProgress?.isIndeterminate = false
                miniProgress?.progress = 0
                miniLabel?.text = if (state is FloatingPopupUiState.Ready) "Ready" else "Idle"
            }
        }

        // Sync URL input only when user isn't actively typing
        val stateUrl = stateManager.currentLink?.normalizedUrl
        if (!isInputFocused && !stateUrl.isNullOrBlank() && urlInput?.text?.toString() != stateUrl) {
            urlInput?.setText(stateUrl)
        }

        // Default visibility resets
        openFileBtn?.visibility = View.GONE
        formatsHeading?.visibility = View.GONE
        formatsScroll?.visibility = View.GONE
        mediaCard?.visibility = View.GONE
        progressBar?.visibility = View.GONE
        progressLabel?.visibility = View.GONE

        when (state) {
            is FloatingPopupUiState.Hidden -> {
                platformView?.text = "INSTAFLOW"
                statusView?.text = "Control Center"
                statusView?.setTextColor(secondaryColor)
                urlView?.text = "${SocialLinkDetector.SUPPORTED_PLATFORMS_SUMMARY} direct floating downloader"
                messageView?.text = inlineFeedbackMessage
                    ?: "Paste a link above and tap Inspect to view title, thumbnail, and qualities."
                messageView?.setTextColor(if (inlineFeedbackIsError) errorColor else secondaryColor)
                messageView?.visibility = View.VISIBLE
                primaryBtn?.text = appContext.getString(R.string.floating_popup_inspect)
                primaryBtn?.isEnabled = true
                cancelThumbnailLoad()
            }

            is FloatingPopupUiState.Detected -> {
                platformView?.text = state.link.platform.label.uppercase(Locale.US)
                statusView?.text = "Link detected"
                statusView?.setTextColor(secondaryColor)
                urlView?.text = state.link.normalizedUrl
                messageView?.text = inlineFeedbackMessage ?: if (state.link.isDirectMediaUrl) {
                    "Authorized direct media URL detected. Tap Download to save immediately."
                } else {
                    "Tap Inspect to load metadata, thumbnail, and supported qualities right here."
                }
                messageView?.setTextColor(if (inlineFeedbackIsError) errorColor else secondaryColor)
                messageView?.visibility = View.VISIBLE
                primaryBtn?.text = if (state.link.isDirectMediaUrl) {
                    appContext.getString(R.string.floating_popup_download)
                } else {
                    appContext.getString(R.string.floating_popup_inspect)
                }
                primaryBtn?.isEnabled = true
                cancelThumbnailLoad()
            }

            is FloatingPopupUiState.Inspecting -> {
                platformView?.text = state.link.platform.label.uppercase(Locale.US)
                statusView?.text = "Inspecting..."
                statusView?.setTextColor(primaryTextColor)
                urlView?.text = state.link.normalizedUrl
                messageView?.text = state.message
                messageView?.setTextColor(secondaryColor)
                messageView?.visibility = View.VISIBLE
                progressBar?.visibility = View.VISIBLE
                progressBar?.isIndeterminate = true
                primaryBtn?.text = appContext.getString(R.string.floating_popup_cancel)
                primaryBtn?.isEnabled = true
                cancelThumbnailLoad()
            }

            is FloatingPopupUiState.Ready -> {
                val meta = state.metadata
                val chosenFormat = meta.formats.firstOrNull { it.id == state.selectedFormatId }
                    ?: meta.formats.firstOrNull()
                val durationLabel = FloatingPopupMediaController.formatDurationSec(meta.durationSec)
                val badgeText = buildString {
                    append(meta.mediaType.name)
                    if (durationLabel.isNotEmpty()) {
                        append(" · ")
                        append(durationLabel)
                    }
                }
                val destLabel = FloatingPopupMediaController.destinationLabelFor(meta.platform, chosenFormat)

                platformView?.text = meta.platform.label.uppercase(Locale.US)
                statusView?.text = if (state.isStartingDownload) "Starting..." else "Ready"
                statusView?.setTextColor(successColor)
                urlView?.text = meta.normalizedUrl

                mediaCard?.visibility = View.VISIBLE
                badgeView?.text = badgeText
                titleView?.text = FloatingPopupMediaController.buildDisplayTitle(meta)
                authorView?.text = buildAuthorLine(meta.authorHandle, meta.authorName)
                destView?.text = destLabel
                loadThumbnail(thumbView, meta.thumbnailUrl, meta.platform)

                if (inlineFeedbackMessage != null) {
                    messageView?.text = inlineFeedbackMessage
                    messageView?.setTextColor(if (inlineFeedbackIsError) errorColor else secondaryColor)
                    messageView?.visibility = View.VISIBLE
                } else if (chosenFormat != null) {
                    val sizeText = FloatingPopupMediaController.formatSizeBytes(
                        chosenFormat.sizeBytes,
                        chosenFormat.sizeEstimated
                    )
                    val bitratePart = if (chosenFormat.bitrateKbps > 0) " · ${chosenFormat.bitrateKbps} kbps" else ""
                    messageView?.text = "${chosenFormat.label} (${chosenFormat.resolution}$bitratePart) · $sizeText"
                    messageView?.setTextColor(secondaryColor)
                    messageView?.visibility = View.VISIBLE
                } else {
                    messageView?.visibility = View.GONE
                }

                // Render selectable format rows inside bounded ScrollView
                val isImageSet = meta.formats.all { fmt ->
                    fmt.container.lowercase(Locale.US) in setOf("jpg", "jpeg", "png", "webp") ||
                        fmt.id.lowercase(Locale.US) in setOf("original_image", "carousel_images", "carousel_all")
                }
                formatsHeading?.text = if (isImageSet) "Image & Carousel Options" else "Available Qualities & Formats"
                formatsHeading?.visibility = View.VISIBLE
                formatsScroll?.visibility = View.VISIBLE
                renderFormatOptions(
                    container = formatsContainer,
                    scrollView = formatsScroll,
                    formats = meta.formats,
                    selectedFormatId = state.selectedFormatId,
                    tokens = tokens
                )

                primaryBtn?.text = if (state.isStartingDownload) {
                    "Starting..."
                } else {
                    appContext.getString(R.string.floating_popup_download)
                }
                primaryBtn?.isEnabled = !state.isStartingDownload
            }

            is FloatingPopupUiState.Loading -> {
                platformView?.text = state.link.platform.label.uppercase(Locale.US)
                statusView?.text = "Loading"
                statusView?.setTextColor(secondaryColor)
                urlView?.text = state.link.normalizedUrl
                messageView?.text = state.message
                messageView?.setTextColor(secondaryColor)
                messageView?.visibility = View.VISIBLE
                progressBar?.visibility = View.VISIBLE
                progressBar?.isIndeterminate = true
                primaryBtn?.text = "Please wait"
                primaryBtn?.isEnabled = false
            }

            is FloatingPopupUiState.Downloading -> {
                platformView?.text = state.link.platform.label.uppercase(Locale.US)
                statusView?.text = state.lifecycleStage?.uppercase(Locale.US) ?: "DOWNLOADING"
                statusView?.setTextColor(primaryTextColor)
                urlView?.text = state.link.normalizedUrl

                if (!state.title.isNullOrBlank() || !state.thumbnailUrl.isNullOrBlank()) {
                    mediaCard?.visibility = View.VISIBLE
                    badgeView?.text = "${state.progressPercent}%"
                    titleView?.text = state.title ?: state.link.mediaId
                    authorView?.text = state.formatLabel ?: state.link.platform.label
                    val chosenFormat = state.metadata?.formats?.firstOrNull { it.id == state.selectedFormatId }
                    destView?.text = FloatingPopupMediaController.destinationLabelFor(state.link.platform, chosenFormat)
                    loadThumbnail(thumbView, state.thumbnailUrl, state.link.platform)
                }

                messageView?.text = state.statusMessage
                messageView?.setTextColor(secondaryColor)
                messageView?.visibility = View.VISIBLE
                progressBar?.visibility = View.VISIBLE
                progressBar?.isIndeterminate = state.progressPercent <= 0
                progressBar?.progress = state.progressPercent
                progressLabel?.visibility = View.VISIBLE
                progressLabel?.text = formatProgressText(
                    state.progressPercent,
                    state.bytesDownloaded,
                    state.totalBytes
                )
                primaryBtn?.text = appContext.getString(R.string.floating_popup_cancel)
                primaryBtn?.isEnabled = true
            }

            is FloatingPopupUiState.Success -> {
                platformView?.text = state.link.platform.label.uppercase(Locale.US)
                statusView?.text = "Completed"
                statusView?.setTextColor(successColor)
                urlView?.text = state.fileName

                if (!state.title.isNullOrBlank() || !state.thumbnailUrl.isNullOrBlank()) {
                    mediaCard?.visibility = View.VISIBLE
                    badgeView?.text = "SAVED"
                    titleView?.text = state.title ?: state.fileName
                    authorView?.text = buildString {
                        if (!state.formatLabel.isNullOrBlank()) append(state.formatLabel)
                        if (state.totalBytes > 0L) {
                            if (isNotEmpty()) append(" · ")
                            append(FloatingPopupMediaController.formatSizeBytes(state.totalBytes))
                        }
                    }.ifBlank { state.link.platform.label }
                    destView?.text = state.savedLocationLabel
                    loadThumbnail(thumbView, state.thumbnailUrl, state.link.platform)
                }

                messageView?.text = "Saved to ${state.savedLocationLabel}"
                messageView?.setTextColor(successColor)
                messageView?.visibility = View.VISIBLE
                progressBar?.visibility = View.VISIBLE
                progressBar?.isIndeterminate = false
                progressBar?.progress = 100
                progressLabel?.visibility = View.VISIBLE
                progressLabel?.text = "100%"
                if (!state.outputUri.isNullOrBlank()) {
                    openFileBtn?.visibility = View.VISIBLE
                }
                primaryBtn?.text = appContext.getString(R.string.floating_popup_done)
                primaryBtn?.isEnabled = true
            }

            is FloatingPopupUiState.Error -> {
                val isCancelled = state.errorCode == "CANCELLED"
                platformView?.text = state.link.platform.label.uppercase(Locale.US)
                statusView?.text = when {
                    isCancelled -> "Cancelled"
                    state.errorCode == "DIRECT_URL_REQUIRED" -> "Inspect Ready"
                    else -> "Error (${state.attempt})"
                }
                statusView?.setTextColor(if (isCancelled) warningColor else errorColor)
                urlView?.text = state.link.normalizedUrl
                messageView?.text = state.message
                messageView?.setTextColor(if (isCancelled) warningColor else errorColor)
                messageView?.visibility = View.VISIBLE
                primaryBtn?.text = when {
                    state.retryable -> appContext.getString(R.string.floating_popup_retry)
                    !state.link.isDirectMediaUrl -> appContext.getString(R.string.floating_popup_inspect)
                    else -> appContext.getString(R.string.floating_popup_open_app)
                }
                primaryBtn?.isEnabled = true
            }
        }
    }

    private fun renderFormatOptions(
        container: LinearLayout?,
        scrollView: ScrollView?,
        formats: List<MediaFormat>,
        selectedFormatId: String,
        tokens: MochiThemeTokens
    ) {
        if (container == null || scrollView == null) return
        val density = appContext.resources.displayMetrics.density
        val maxHeightPx = (MAX_FORMATS_HEIGHT_DP * density).toInt()
        scrollView.layoutParams = scrollView.layoutParams?.apply {
            height = if (formats.size > 3) maxHeightPx else ViewGroup.LayoutParams.WRAP_CONTENT
        }

        val signature = buildString {
            append(tokens.theme.id)
            append('|')
            append(selectedFormatId)
            append('|')
            formats.forEach { f ->
                append(f.id)
                append(':')
                append(f.sizeBytes)
                append(',')
            }
        }
        if (signature == lastRenderedFormatsSignature && container.childCount == formats.size) {
            return
        }
        lastRenderedFormatsSignature = signature
        container.removeAllViews()

        val primaryText = tokens.textPrimary.toArgb()
        val secondaryText = tokens.textSecondary.toArgb()
        val selectedBg = tokens.bgPill.toArgb()
        val normalBg = tokens.bgElevated.toArgb()
        val selectedBorder = tokens.borderStrong.toArgb()
        val normalBorder = tokens.borderSubtle.toArgb()
        val accentBg = tokens.accent.toArgb()
        val onAccentText = tokens.onAccent.toArgb()

        formats.forEachIndexed { idx, format ->
            val isSelected = format.id == selectedFormatId
            val row = LinearLayout(appContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(
                    (12 * density).toInt(),
                    (9 * density).toInt(),
                    (12 * density).toInt(),
                    (9 * density).toInt()
                )
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 14f * density
                    setColor(if (isSelected) selectedBg else normalBg)
                    setStroke(
                        (1f * density).toInt().coerceAtLeast(1),
                        if (isSelected) selectedBorder else normalBorder
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = (6 * density).toInt()
                }
                setOnClickListener {
                    inlineFeedbackMessage = null
                    inlineFeedbackIsError = false
                    mediaController.selectFormat(format.id)
                }
            }

            val typeTag = TextView(appContext).apply {
                text = if (format.isAudioOnly) "AUD" else format.container.uppercase(Locale.US).take(4)
                textSize = 9f
                setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                setTextColor(if (isSelected) onAccentText else secondaryText)
                setPadding(
                    (6 * density).toInt(),
                    (3 * density).toInt(),
                    (6 * density).toInt(),
                    (3 * density).toInt()
                )
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 8f * density
                    setColor(if (isSelected) accentBg else tokens.bgCard.toArgb())
                }
            }

            val leftCol = LinearLayout(appContext).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = (10 * density).toInt()
                    marginEnd = (8 * density).toInt()
                }
            }

            val labelView = TextView(appContext).apply {
                text = format.label
                textSize = 12f
                setTypeface(typeface, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(primaryText)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

            val bitratePart = if (format.bitrateKbps > 0) " · ${format.bitrateKbps} kbps" else ""
            val metaLine = TextView(appContext).apply {
                text = "${format.resolution}$bitratePart"
                textSize = 10f
                setTextColor(secondaryText)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            leftCol.addView(labelView)
            leftCol.addView(metaLine)

            val rightCol = LinearLayout(appContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
            }

            val sizeView = TextView(appContext).apply {
                text = FloatingPopupMediaController.formatSizeBytes(format.sizeBytes, format.sizeEstimated)
                textSize = 10f
                setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                setTextColor(if (isSelected) primaryText else secondaryText)
            }
            rightCol.addView(sizeView)

            if (format.qualityTag.isNotBlank()) {
                val tagView = TextView(appContext).apply {
                    text = format.qualityTag
                    textSize = 9f
                    setTypeface(Typeface.MONOSPACE, Typeface.NORMAL)
                    setTextColor(tokens.textTertiary.toArgb())
                }
                rightCol.addView(tagView)
            }

            row.addView(typeTag)
            row.addView(leftCol)
            row.addView(rightCol)
            container.addView(row)
        }
    }

    private fun loadThumbnail(imageView: ImageView?, url: String?, platform: MediaPlatform) {
        if (imageView == null) return
        if (url.isNullOrBlank()) {
            cancelThumbnailLoad()
            loadedThumbnailUrl = null
            imageView.setImageResource(android.R.drawable.ic_media_play)
            return
        }
        if (url == loadedThumbnailUrl) return
        cancelThumbnailLoad()
        loadedThumbnailUrl = url

        val referer = when (platform) {
            MediaPlatform.TIKTOK -> "https://www.tiktok.com/"
            MediaPlatform.FACEBOOK -> "https://www.facebook.com/"
            MediaPlatform.YOUTUBE -> "https://www.youtube.com/"
            MediaPlatform.INSTAGRAM -> "https://www.instagram.com/"
        }

        val request = ImageRequest.Builder(appContext)
            .data(url)
            .setHeader("Referer", referer)
            .crossfade(true)
            .target(
                onStart = {
                    imageView.setImageResource(android.R.drawable.ic_media_play)
                },
                onSuccess = { drawable ->
                    imageView.setImageDrawable(drawable)
                },
                onError = {
                    imageView.setImageResource(android.R.drawable.ic_media_play)
                }
            )
            .build()
        thumbnailDisposable = Coil.imageLoader(appContext).enqueue(request)
    }

    private fun cancelThumbnailLoad() {
        thumbnailDisposable?.dispose()
        thumbnailDisposable = null
        loadedThumbnailUrl = null
    }

    private fun resolveTokens(): MochiThemeTokens {
        val savedTheme = ThemeSyncPrefs.getSavedTheme(appContext)
        return MochiPalettes.forTheme(savedTheme)
    }

    private fun applyThemePalette(
        root: View,
        tokens: MochiThemeTokens = resolveTokens(),
        force: Boolean = false
    ) {
        if (!force && lastAppliedThemeId == tokens.theme.id) {
            return
        }
        lastAppliedThemeId = tokens.theme.id
        val cardColor = tokens.bgCard.copy(alpha = 0.96f).toArgb()
        val elevatedColor = tokens.bgElevated.toArgb()
        val borderColor = tokens.borderMedium.toArgb()
        val subtleBorder = tokens.borderSubtle.toArgb()
        val badgeBg = tokens.bgPill.toArgb()
        val primaryText = tokens.textPrimary.toArgb()
        val secondaryText = tokens.textSecondary.toArgb()
        val tertiaryText = tokens.textTertiary.toArgb()
        val primaryBtnBg = tokens.accent.toArgb()
        val primaryBtnFg = tokens.onAccent.toArgb()
        val secondaryBtnBg = tokens.bgPill.toArgb()

        val density = appContext.resources.displayMetrics.density
        root.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 24f * density
            setColor(cardColor)
            setStroke((1f * density).toInt().coerceAtLeast(1), borderColor)
        }

        root.findViewById<TextView>(R.id.h56_popup_platform)?.apply {
            setTextColor(primaryText)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f * density
                setColor(badgeBg)
                setStroke((1f * density).toInt().coerceAtLeast(1), subtleBorder)
            }
        }
        root.findViewById<LinearLayout>(R.id.h56_popup_url_input_row)?.apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f * density
                setColor(elevatedColor)
                setStroke((1f * density).toInt().coerceAtLeast(1), subtleBorder)
            }
            setPadding((2 * density).toInt(), (2 * density).toInt(), (4 * density).toInt(), (2 * density).toInt())
        }
        root.findViewById<EditText>(R.id.h56_popup_url_input)?.apply {
            setTextColor(primaryText)
            setHintTextColor(tertiaryText)
        }
        root.findViewById<TextView>(R.id.h56_popup_btn_paste)?.apply {
            setTextColor(primaryText)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f * density
                setColor(secondaryBtnBg)
            }
        }
        root.findViewById<TextView>(R.id.h56_popup_btn_inspect)?.apply {
            setTextColor(primaryBtnFg)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f * density
                setColor(primaryBtnBg)
            }
        }
        root.findViewById<LinearLayout>(R.id.h56_popup_media_card)?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 16f * density
            setColor(elevatedColor)
            setStroke((1f * density).toInt().coerceAtLeast(1), subtleBorder)
        }
        root.findViewById<ImageView>(R.id.h56_popup_thumbnail)?.apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f * density
                setColor(badgeBg)
            }
            clipToOutline = true
        }
        root.findViewById<TextView>(R.id.h56_popup_media_badge)?.apply {
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 6f * density
                setColor(Color.parseColor("#CC000000"))
            }
        }
        root.findViewById<TextView>(R.id.h56_popup_media_title)?.setTextColor(primaryText)
        root.findViewById<TextView>(R.id.h56_popup_media_author)?.setTextColor(secondaryText)
        root.findViewById<TextView>(R.id.h56_popup_destination)?.setTextColor(tertiaryText)
        root.findViewById<TextView>(R.id.h56_popup_url)?.setTextColor(primaryText)
        root.findViewById<TextView>(R.id.h56_popup_message)?.setTextColor(secondaryText)
        root.findViewById<TextView>(R.id.h56_popup_formats_heading)?.setTextColor(primaryText)
        root.findViewById<TextView>(R.id.h56_popup_progress_label)?.setTextColor(secondaryText)
        root.findViewById<TextView>(R.id.h56_popup_mini_label)?.setTextColor(secondaryText)

        root.findViewById<ProgressBar>(R.id.h56_popup_progress)?.apply {
            progressTintList = ColorStateList.valueOf(primaryBtnBg)
            indeterminateTintList = ColorStateList.valueOf(primaryBtnBg)
            progressBackgroundTintList = ColorStateList.valueOf(badgeBg)
        }
        root.findViewById<ProgressBar>(R.id.h56_popup_mini_progress)?.apply {
            progressTintList = ColorStateList.valueOf(primaryBtnBg)
            indeterminateTintList = ColorStateList.valueOf(primaryBtnBg)
            progressBackgroundTintList = ColorStateList.valueOf(badgeBg)
        }

        root.findViewById<ImageButton>(R.id.h56_popup_minimize)?.setColorFilter(secondaryText)
        root.findViewById<ImageButton>(R.id.h56_popup_close)?.setColorFilter(secondaryText)

        root.findViewById<TextView>(R.id.h56_popup_btn_download)?.apply {
            setTextColor(primaryBtnFg)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f * density
                setColor(primaryBtnBg)
            }
        }
        root.findViewById<TextView>(R.id.h56_popup_btn_open_file)?.apply {
            setTextColor(primaryText)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f * density
                setColor(secondaryBtnBg)
                setStroke((1f * density).toInt().coerceAtLeast(1), borderColor)
            }
        }
        root.findViewById<TextView>(R.id.h56_popup_btn_open_app)?.apply {
            setTextColor(primaryText)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f * density
                setColor(secondaryBtnBg)
                setStroke((1f * density).toInt().coerceAtLeast(1), borderColor)
            }
        }
        root.findViewById<TextView>(R.id.h56_popup_btn_dismiss)?.setTextColor(secondaryText)
    }

    private fun buildAuthorLine(handle: String, name: String): String {
        val cleanHandle = handle.trim()
        val cleanName = name.trim()
        return when {
            cleanHandle.isNotEmpty() && cleanName.isNotEmpty() && !cleanName.equals(cleanHandle, ignoreCase = true) ->
                "$cleanHandle · $cleanName"
            cleanHandle.isNotEmpty() -> cleanHandle
            cleanName.isNotEmpty() -> cleanName
            else -> "Public Media"
        }
    }

    private fun formatProgressText(percent: Int, bytesDownloaded: Long, totalBytes: Long): String {
        if (totalBytes <= 0L) return "${percent.coerceIn(0, 100)}%"
        val dlMb = bytesDownloaded / (1024.0 * 1024.0)
        val totalMb = totalBytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%d%% · %.2f / %.2f MB", percent.coerceIn(0, 100), dlMb, totalMb)
    }
}
