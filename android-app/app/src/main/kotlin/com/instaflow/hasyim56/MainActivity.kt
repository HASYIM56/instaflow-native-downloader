package com.instaflow.hasyim56

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.instaflow.hasyim56.core.notification.DownloadNotificationHelper
import com.instaflow.hasyim56.core.security.BiometricAuthManager
import com.instaflow.hasyim56.core.security.BiometricCapability
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.floating.ClipboardLinkHandler
import com.instaflow.hasyim56.floating.FloatingPopupManager
import com.instaflow.hasyim56.floating.LinkDetectionResult
import com.instaflow.hasyim56.floating.LinkSource
import com.instaflow.hasyim56.floating.OverlayPermissionManager
import com.instaflow.hasyim56.floating.SocialLinkDetector
import com.instaflow.hasyim56.ui.components.UpdateNotificationBanner
import com.instaflow.hasyim56.ui.navigation.AppDestination
import com.instaflow.hasyim56.ui.navigation.AppTab
import com.instaflow.hasyim56.ui.navigation.InstaFlowBottomNavBar
import com.instaflow.hasyim56.ui.navigation.InstaFlowDetailTopBar
import com.instaflow.hasyim56.ui.navigation.InstaFlowTopAppBar
import com.instaflow.hasyim56.ui.navigation.M3EmphasizedEasing
import com.instaflow.hasyim56.ui.navigation.M3StandardEasing
import com.instaflow.hasyim56.ui.navigation.rememberInstaFlowNavigator
import com.instaflow.hasyim56.ui.screens.DetailScreen
import com.instaflow.hasyim56.ui.screens.HistoryScreen
import com.instaflow.hasyim56.ui.screens.HomeScreen
import com.instaflow.hasyim56.ui.screens.NativeSplashScreen
import com.instaflow.hasyim56.ui.screens.OnboardingScreen
import com.instaflow.hasyim56.ui.screens.SettingsScreen
import com.instaflow.hasyim56.ui.state.MainViewModel
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import com.instaflow.hasyim56.ui.theme.InstaFlowTheme
import com.instaflow.hasyim56.ui.theme.MintAmbientBackdrop
import com.instaflow.hasyim56.ui.theme.MochiPalettes
import com.instaflow.hasyim56.ui.theme.ThemeSyncPrefs
import com.instaflow.hasyim56.ui.theme.VelorisAmbientBackdrop
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject
    lateinit var biometricAuthManager: BiometricAuthManager

    @Inject
    lateinit var overlayPermissionManager: OverlayPermissionManager

    @Inject
    lateinit var socialLinkDetector: SocialLinkDetector

    @Inject
    lateinit var clipboardLinkHandler: ClipboardLinkHandler

    @Inject
    lateinit var floatingPopupManager: FloatingPopupManager

    @Inject
    lateinit var notificationHelper: DownloadNotificationHelper

    private var pendingExternalTab by mutableStateOf<String?>(null)
    private var pendingExternalRecordId by mutableStateOf<String?>(null)
    private var pendingSharedUrl by mutableStateOf<String?>(null)
    private var pendingIntentNonce by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tab = intent.getStringExtra("navigate_tab")
        val recordId = intent.getStringExtra("record_id")
        val sharedUrl = intent.getStringExtra(FloatingPopupManager.EXTRA_SHARED_URL)
        if (!tab.isNullOrBlank() || !recordId.isNullOrBlank() || !sharedUrl.isNullOrBlank()) {
            pendingExternalTab = tab ?: if (!sharedUrl.isNullOrBlank()) AppTab.HOME.route else null
            pendingExternalRecordId = recordId
            pendingSharedUrl = sharedUrl
            pendingIntentNonce++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val initialTheme = ThemeSyncPrefs.getSavedTheme(this)
        val initialTokens = MochiPalettes.forTheme(initialTheme)
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        window.setBackgroundDrawable(ColorDrawable(initialTokens.bgBase.toArgb()))
        @Suppress("DEPRECATION")
        window.statusBarColor = initialTokens.bgBase.toArgb()
        @Suppress("DEPRECATION")
        window.navigationBarColor = initialTokens.bgElevated.toArgb()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !initialTokens.isDark
            isAppearanceLightNavigationBars = !initialTokens.isDark
        }

        splashScreen.setOnExitAnimationListener { splashProvider ->
            val splashView = splashProvider.view
            splashView.setBackgroundColor(initialTokens.bgBase.toArgb())
            splashView.animate()
                .alpha(0f)
                .setDuration(180L)
                .withEndAction { splashProvider.remove() }
                .start()
        }

        if (savedInstanceState == null) {
            val startTab = intent?.getStringExtra("navigate_tab")
            val startRecordId = intent?.getStringExtra("record_id")
            val startSharedUrl = intent?.getStringExtra(FloatingPopupManager.EXTRA_SHARED_URL)
            if (!startTab.isNullOrBlank() || !startRecordId.isNullOrBlank() || !startSharedUrl.isNullOrBlank()) {
                pendingExternalTab = startTab ?: if (!startSharedUrl.isNullOrBlank()) AppTab.HOME.route else null
                pendingExternalRecordId = startRecordId
                pendingSharedUrl = startSharedUrl
                pendingIntentNonce = 1
            }
        }

        setContent {
            val viewModel: MainViewModel = hiltViewModel()
            val prefs by viewModel.preferences.collectAsState()
            val lifecycleOwner = LocalLifecycleOwner.current

            var showSplash by rememberSaveable { mutableStateOf(savedInstanceState == null) }
            var isSplashPreview by rememberSaveable { mutableStateOf(false) }
            var isUnlocked by remember { mutableStateOf(false) }
            var authError by remember { mutableStateOf<String?>(null) }
            var settingsBioError by remember { mutableStateOf<String?>(null) }
            var bioCapability by remember {
                mutableStateOf(biometricAuthManager.checkCapability(this))
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        bioCapability = biometricAuthManager.checkCapability(this@MainActivity)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val triggerUnlock: () -> Unit = {
                authError = null
                biometricAuthManager.authenticate(
                    activity = this@MainActivity,
                    title = "Verifikasi Sidik Jari",
                    subtitle = "Gunakan sidik jari Anda untuk membuka InstaFlow",
                    allowDeviceCredentialFallback = true,
                    onSuccess = {
                        isUnlocked = true
                        authError = null
                    },
                    onError = { msg ->
                        authError = msg
                    }
                )
            }

            LaunchedEffect(prefs.biometricLockEnabled, showSplash) {
                if (!prefs.biometricLockEnabled) {
                    isUnlocked = true
                    authError = null
                } else if (!showSplash && !isUnlocked && bioCapability.canAuthenticateAny) {
                    triggerUnlock()
                }
            }

            LaunchedEffect(prefs.themeId, prefs.darkMode, prefs.customNotificationBarEnabled) {
                notificationHelper.refreshActiveNotifications()
            }

            InstaFlowTheme(
                darkTheme = prefs.darkMode,
                themeId = prefs.themeId
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (prefs.biometricLockEnabled && !isUnlocked) {
                        BiometricGateScreen(
                            error = authError,
                            canUseDeviceCredentialFallback = bioCapability.deviceCredentialAvailable,
                            onUnlock = triggerUnlock,
                            onUseDeviceCredential = {
                                authError = null
                                biometricAuthManager.authenticateWithDeviceCredential(
                                    activity = this@MainActivity,
                                    onSuccess = {
                                        isUnlocked = true
                                        authError = null
                                    },
                                    onError = { msg -> authError = msg }
                                )
                            }
                        )
                    } else {
                        InstaFlowRoot(
                            viewModel = viewModel,
                            biometricCapability = bioCapability,
                            biometricSubtitle = biometricAuthManager.statusMessage(bioCapability),
                            biometricError = settingsBioError,
                            onRequestBiometricToggle = { targetEnabled ->
                                settingsBioError = null
                                biometricAuthManager.authenticateForSettingsToggle(
                                    activity = this@MainActivity,
                                    enabling = targetEnabled,
                                    onSuccess = {
                                        settingsBioError = null
                                        viewModel.setBiometricLock(targetEnabled)
                                    },
                                    onError = { msg ->
                                        settingsBioError = msg
                                    }
                                )
                            },
                            onPreviewSplash = {
                                isSplashPreview = true
                                showSplash = true
                            },
                            externalTab = pendingExternalTab,
                            externalRecordId = pendingExternalRecordId,
                            externalSharedUrl = pendingSharedUrl,
                            externalIntentNonce = pendingIntentNonce,
                            overlayPermissionManager = overlayPermissionManager,
                            socialLinkDetector = socialLinkDetector,
                            clipboardLinkHandler = clipboardLinkHandler,
                            floatingPopupManager = floatingPopupManager,
                            onExternalIntentConsumed = {
                                pendingExternalTab = null
                                pendingExternalRecordId = null
                                pendingSharedUrl = null
                            }
                        )
                    }

                    AnimatedVisibility(
                        visible = showSplash,
                        enter = fadeIn(animationSpec = tween(220, easing = FastOutSlowInEasing)),
                        exit = fadeOut(animationSpec = tween(520, easing = FastOutSlowInEasing))
                    ) {
                        NativeSplashScreen(
                            isPreview = isSplashPreview,
                            onFinished = {
                                showSplash = false
                                isSplashPreview = false
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BiometricGateScreen(
    error: String?,
    canUseDeviceCredentialFallback: Boolean = false,
    onUnlock: () -> Unit,
    onUseDeviceCredential: () -> Unit = {}
) {
    val tokens = AppThemeTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.bgBase)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .background(tokens.bgCard, RoundedCornerShape(36.dp))
                .border(1.dp, tokens.borderMedium, RoundedCornerShape(36.dp))
                .padding(horizontal = 24.dp, vertical = 40.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(136.dp)
                    .background(tokens.bgElevated, CircleShape)
                    .border(1.dp, tokens.borderSubtle, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                FingerprintVectorIcon(
                    strokeColor = tokens.textSecondary,
                    modifier = Modifier
                        .size(110.dp)
                        .semantics { contentDescription = "Ketuk untuk verifikasi sidik jari" }
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            role = Role.Button,
                            onClick = onUnlock
                        )
                )
            }
            Spacer(modifier = Modifier.height(28.dp))
            Text(
                text = "Verifikasi dengan sidik jari Anda",
                style = MaterialTheme.typography.titleMedium,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
                textAlign = TextAlign.Center
            )
            if (!error.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = error,
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.error,
                    textAlign = TextAlign.Center
                )
                if (canUseDeviceCredentialFallback) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = onUseDeviceCredential) {
                        Text(
                            text = "Gunakan PIN perangkat",
                            color = tokens.textSecondary,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FingerprintVectorIcon(
    modifier: Modifier = Modifier,
    strokeColor: Color = Color(0xFFBDBDBD)
) {
    Canvas(modifier = modifier) {
        val sx = size.width / 100f
        val sy = size.height / 100f
        val stroke = Stroke(
            width = 2.2.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )

        val paths = listOf(
            Path().apply {
                moveTo(50f * sx, 10f * sy)
                cubicTo(28f * sx, 10f * sy, 14f * sx, 27f * sy, 14f * sx, 49f * sy)
            },
            Path().apply {
                moveTo(50f * sx, 20f * sy)
                cubicTo(34f * sx, 20f * sy, 24f * sx, 33f * sy, 24f * sx, 49f * sy)
            },
            Path().apply {
                moveTo(50f * sx, 30f * sy)
                cubicTo(40f * sx, 30f * sy, 34f * sx, 39f * sy, 34f * sx, 51f * sy)
            },
            Path().apply {
                moveTo(50f * sx, 40f * sy)
                cubicTo(44f * sx, 40f * sy, 42f * sx, 46f * sy, 42f * sx, 54f * sy)
            },
            Path().apply {
                moveTo(50f * sx, 10f * sy)
                cubicTo(72f * sx, 10f * sy, 86f * sx, 27f * sy, 86f * sx, 49f * sy)
            },
            Path().apply {
                moveTo(50f * sx, 20f * sy)
                cubicTo(66f * sx, 20f * sy, 76f * sx, 33f * sy, 76f * sx, 49f * sy)
            },
            Path().apply {
                moveTo(50f * sx, 30f * sy)
                cubicTo(60f * sx, 30f * sy, 66f * sx, 39f * sy, 66f * sx, 51f * sy)
            },
            Path().apply {
                moveTo(50f * sx, 40f * sy)
                cubicTo(56f * sx, 40f * sy, 58f * sx, 46f * sy, 58f * sx, 54f * sy)
            },
            Path().apply {
                moveTo(14f * sx, 54f * sy)
                cubicTo(14f * sx, 73f * sy, 25f * sx, 88f * sy, 38f * sx, 95f * sy)
            },
            Path().apply {
                moveTo(24f * sx, 57f * sy)
                cubicTo(24f * sx, 74f * sy, 32f * sx, 84f * sy, 43f * sx, 90f * sy)
            },
            Path().apply {
                moveTo(34f * sx, 59f * sy)
                cubicTo(34f * sx, 70f * sy, 40f * sx, 79f * sy, 48f * sx, 84f * sy)
            },
            Path().apply {
                moveTo(86f * sx, 54f * sy)
                cubicTo(86f * sx, 73f * sy, 75f * sx, 88f * sy, 62f * sx, 95f * sy)
            },
            Path().apply {
                moveTo(76f * sx, 57f * sy)
                cubicTo(76f * sx, 74f * sy, 68f * sx, 84f * sy, 57f * sx, 90f * sy)
            },
            Path().apply {
                moveTo(66f * sx, 59f * sy)
                cubicTo(66f * sx, 70f * sy, 60f * sx, 79f * sy, 52f * sx, 84f * sy)
            },
            Path().apply {
                moveTo(50f * sx, 52f * sy)
                cubicTo(50f * sx, 66f * sy, 50f * sx, 80f * sy, 50f * sx, 93f * sy)
            }
        )

        paths.forEach { path ->
            drawPath(path = path, color = strokeColor, style = stroke)
        }
    }
}

@Composable
private fun InstaFlowRoot(
    viewModel: MainViewModel,
    biometricCapability: BiometricCapability,
    biometricSubtitle: String,
    biometricError: String?,
    onRequestBiometricToggle: (Boolean) -> Unit,
    onPreviewSplash: () -> Unit = {},
    externalTab: String? = null,
    externalRecordId: String? = null,
    externalSharedUrl: String? = null,
    externalIntentNonce: Int = 0,
    overlayPermissionManager: OverlayPermissionManager? = null,
    socialLinkDetector: SocialLinkDetector? = null,
    clipboardLinkHandler: ClipboardLinkHandler? = null,
    floatingPopupManager: FloatingPopupManager? = null,
    onExternalIntentConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val tokens = AppThemeTokens.current
    val navigator = rememberInstaFlowNavigator()
    val navState = navigator.state
    val homeState by viewModel.homeState.collectAsState()
    val history by viewModel.history.collectAsState()
    val prefs by viewModel.preferences.collectAsState()
    val subtitleJobState by viewModel.subtitleJobState.collectAsState()
    val modelStatuses by viewModel.modelStatuses.collectAsState()
    val modelStorageUsageBytes by viewModel.modelStorageBytes.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current

    var isContentScrolled by remember { mutableStateOf(false) }
    var lastDarkThemeId by rememberSaveable { mutableStateOf(AppTheme.PITCH_BLACK.id) }

    LaunchedEffect(prefs.themeId) {
        val theme = AppTheme.fromId(prefs.themeId, fallbackDark = prefs.darkMode)
        if (theme.isDark) {
            lastDarkThemeId = theme.id
        }
    }

    LaunchedEffect(navState.currentTab, navState.activeDetailRecordId) {
        isContentScrolled = false
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val checkNotifPermissionState: () -> Boolean = {
        val osEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        osEnabled && runtimeGranted
    }

    var hasNotifPermission by remember {
        mutableStateOf(checkNotifPermissionState())
    }
    var hasOverlayPermission by remember {
        mutableStateOf(overlayPermissionManager?.canDrawOverlays() ?: false)
    }
    var notifPermissionRequestedOnce by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, context, prefs.clipboardDetectionEnabled, prefs.onboardingCompleted) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotifPermission = checkNotifPermissionState()
                hasOverlayPermission = overlayPermissionManager?.canDrawOverlays() ?: false
                if (prefs.onboardingCompleted && prefs.clipboardDetectionEnabled) {
                    when (val detected = clipboardLinkHandler?.checkClipboardOnce(skipIfPreviouslyHandled = true)) {
                        is LinkDetectionResult.Detected -> {
                            viewModel.applyDetectedSocialUrl(
                                normalizedUrl = detected.link.normalizedUrl,
                                statusNote = "${detected.link.platform.label} link detected from clipboard"
                            )
                            navigator.selectTab(AppTab.HOME)
                        }
                        else -> Unit
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        notifPermissionRequestedOnce = true
        hasNotifPermission = checkNotifPermissionState()
    }

    val openNotificationSettings: () -> Unit = {
        val settingsIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        val opened = runCatching { context.startActivity(settingsIntent) }.isSuccess
        if (!opened) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                )
            }
        }
    }

    val legacyWritePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.setCustomStorageTreeUri(uri)
        }
    }

    LaunchedEffect(prefs.onboardingCompleted) {
        if (prefs.onboardingCompleted &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasNotifPermission &&
            prefs.notificationsEnabled
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (prefs.onboardingCompleted &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            legacyWritePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (prefs.onboardingCompleted) {
            viewModel.checkForUpdates(force = false)
        }
    }

    // Handle cold-launch, notification taps, and shared URLs directly without pushing history entries.
    LaunchedEffect(externalIntentNonce, prefs.onboardingCompleted) {
        if (prefs.onboardingCompleted &&
            (!externalTab.isNullOrBlank() || !externalRecordId.isNullOrBlank() || !externalSharedUrl.isNullOrBlank())
        ) {
            if (!externalSharedUrl.isNullOrBlank()) {
                val detection = socialLinkDetector?.validateSingleUrl(externalSharedUrl, LinkSource.SHARE_INTENT)
                if (detection is LinkDetectionResult.Detected) {
                    viewModel.applyDetectedSocialUrl(
                        normalizedUrl = detection.link.normalizedUrl,
                        statusNote = "${detection.link.platform.label} link received from Share"
                    )
                    navigator.selectTab(AppTab.HOME)
                }
            } else {
                navigator.applyExternalIntent(
                    tabRoute = externalTab ?: AppTab.HISTORY.route,
                    recordId = externalRecordId
                )
            }
            onExternalIntentConsumed()
        }
    }

    // Zero back stack on main tabs: Back only closes the single active Detail view.
    // On Home, History, or Settings, Back is disabled here so Android exits cleanly.
    BackHandler(enabled = prefs.onboardingCompleted && navState.hasDetailOpen) {
        navigator.handleBack()
    }

    val activeDownloadCount = history.count {
        it.status == DownloadStatus.QUEUED ||
            it.status == DownloadStatus.FETCHING ||
            it.status == DownloadStatus.PROCESSING
    }

    val toggleThemeQuick: () -> Unit = {
        if (prefs.hapticFeedback) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        val current = AppTheme.fromId(prefs.themeId, fallbackDark = prefs.darkMode)
        if (current.isDark) {
            viewModel.setTheme(AppTheme.MINIMAL_WHITE)
        } else {
            val restoreDark = AppTheme.fromId(lastDarkThemeId, fallbackDark = true)
            viewModel.setTheme(if (restoreDark.isDark) restoreDark else AppTheme.PITCH_BLACK)
        }
    }

    val selectTab: (AppTab) -> Unit = { tab ->
        if (prefs.hapticFeedback && (tab != navState.currentTab || navState.hasDetailOpen)) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        navigator.selectTab(tab)
    }

    if (!prefs.onboardingCompleted) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.bgBase)
        ) {
            if (tokens.isVelorisStyle) {
                VelorisAmbientBackdrop()
            } else if (tokens.isMintStyle) {
                MintAmbientBackdrop()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
            ) {
                OnboardingScreen(
                    darkTheme = prefs.darkMode,
                    onContinue = {
                        viewModel.completeOnboarding()
                        navigator.selectTab(AppTab.HOME)
                    }
                )
            }
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.bgBase)
    ) {
        if (tokens.isVelorisStyle) {
            VelorisAmbientBackdrop()
        } else if (tokens.isMintStyle) {
            MintAmbientBackdrop()
        }
        Scaffold(
            containerColor = if (tokens.isVelorisStyle || tokens.isMintStyle) androidx.compose.ui.graphics.Color.Transparent else tokens.bgBase,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (navState.hasDetailOpen) {
                InstaFlowDetailTopBar(
                    title = "Media Detail",
                    scrolled = isContentScrolled,
                    onBack = { navigator.handleBack() }
                )
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    InstaFlowTopAppBar(
                        title = navState.currentTab.topBarTitle,
                        scrolled = isContentScrolled,
                        onToggleTheme = toggleThemeQuick,
                        onOpenSettings = { selectTab(AppTab.SETTINGS) }
                    )
                    UpdateNotificationBanner(
                        visible = updateState.shouldShowBanner,
                        release = updateState.availableRelease,
                        onViewUpdate = { url ->
                            runCatching { uriHandler.openUri(url) }
                        },
                        onDismiss = viewModel::dismissUpdateBanner
                    )
                }
            }
        },
        bottomBar = {
            if (navState.isBottomBarVisible) {
                InstaFlowBottomNavBar(
                    currentTab = navState.currentTab,
                    activeDownloadCount = activeDownloadCount,
                    onSelectTab = selectTab
                )
            }
        }
    ) { innerPadding ->
        AnimatedContent(
            targetState = navState.currentDestination,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            transitionSpec = {
                val isEnteringDetail = targetState is AppDestination.Detail
                val isExitingDetail = initialState is AppDestination.Detail
                when {
                    isEnteringDetail -> {
                        (fadeIn(tween(220, easing = M3EmphasizedEasing)) +
                            slideInHorizontally(tween(240, easing = M3EmphasizedEasing)) { it / 14 }) togetherWith
                            fadeOut(tween(140, easing = M3StandardEasing))
                    }
                    isExitingDetail -> {
                        fadeIn(tween(200, easing = M3StandardEasing)) togetherWith
                            (fadeOut(tween(150, easing = M3StandardEasing)) +
                                slideOutHorizontally(tween(180, easing = M3StandardEasing)) { it / 14 })
                    }
                    else -> {
                        (fadeIn(tween(240, easing = M3EmphasizedEasing)) +
                            slideInVertically(tween(260, easing = M3EmphasizedEasing)) { 20 }) togetherWith
                            fadeOut(tween(120, easing = M3StandardEasing))
                    }
                }
            },
            label = "instaFlowDestination"
        ) { destination ->
            when (destination) {
                is AppDestination.Tab -> when (destination.tab) {
                    AppTab.HOME -> {
                        val activeRecord = history.firstOrNull { rec ->
                            homeState.metadata != null && rec.postId == homeState.metadata?.postId
                        } ?: history.firstOrNull { rec ->
                            rec.status == DownloadStatus.QUEUED ||
                                rec.status == DownloadStatus.FETCHING ||
                                rec.status == DownloadStatus.PROCESSING
                        } ?: history.firstOrNull()

                        HomeScreen(
                            state = homeState,
                            autoPreview = prefs.autoPreview,
                            darkTheme = prefs.darkMode,
                            hapticEnabled = prefs.hapticFeedback,
                            activeRecord = activeRecord,
                            onUrlChanged = viewModel::onUrlChanged,
                            onPlatformSelected = viewModel::onPlatformSelected,
                            onInspectClicked = viewModel::inspectCurrentUrl,
                            onFormatSelected = viewModel::onFormatSelected,
                            onAudioTrackSelected = viewModel::onAudioTrackSelected,
                            onDownloadClicked = viewModel::startDownload,
                            onOpenDetails = {
                                val target = activeRecord ?: history.firstOrNull()
                                target?.let { latest ->
                                    navigator.openDetail(latest.id)
                                }
                            },
                            onCancelActive = viewModel::cancelDownload,
                            onRetryActive = viewModel::retryDownload,
                            onOpenHistory = { selectTab(AppTab.HISTORY) },
                            onConfirmDuplicateDownload = viewModel::confirmDuplicateDownload,
                            onDismissDuplicatePrompt = viewModel::dismissDuplicatePrompt,
                            scrollToTopTrigger = if (navState.currentTab == AppTab.HOME) navState.tabReselectNonce else 0,
                            onScrolledChange = { isContentScrolled = it }
                        )
                    }

                    AppTab.HISTORY -> {
                        HistoryScreen(
                            records = history,
                            onCancel = viewModel::cancelDownload,
                            onRetry = viewModel::retryDownload,
                            onDelete = viewModel::deleteHistoryItem,
                            onClearAll = viewModel::clearHistory,
                            onSelectRecord = { id -> navigator.openDetail(id) },
                            showInlineTitle = false,
                            scrollToTopTrigger = if (navState.currentTab == AppTab.HISTORY) navState.tabReselectNonce else 0,
                            onScrolledChange = { isContentScrolled = it }
                        )
                    }

                    AppTab.SETTINGS -> {
                        val canToggleBiometric = biometricCapability.canUseBiometric ||
                            (prefs.biometricLockEnabled && biometricCapability.deviceCredentialAvailable)
                        LaunchedEffect(prefs.aiSubtitleSettings.enabled) {
                            if (prefs.aiSubtitleSettings.enabled) {
                                viewModel.refreshWhisperModels()
                            }
                        }
                        SettingsScreen(
                            preferences = prefs,
                            biometricAvailable = canToggleBiometric,
                            biometricSubtitle = biometricSubtitle,
                            biometricError = biometricError,
                            hasNotificationPermission = hasNotifPermission,
                            onDarkModeChanged = viewModel::setDarkMode,
                            onThemeChanged = viewModel::setTheme,
                            onAutoPreviewChanged = viewModel::setAutoPreview,
                            onHapticChanged = viewModel::setHapticFeedback,
                            onBiometricLockChanged = onRequestBiometricToggle,
                            onDefaultFormatChanged = viewModel::setDefaultFormat,
                            onOutputFormatChanged = viewModel::setOutputFormat,
                            onWifiOnlyChanged = viewModel::setWifiOnlyDownloads,
                            onNotificationsChanged = viewModel::setNotificationsEnabled,
                            onCustomNotificationBarChanged = viewModel::setCustomNotificationBarEnabled,
                            onVibrateOnCompleteChanged = viewModel::setVibrateOnComplete,
                            onDuplicateDetectionChanged = viewModel::setDuplicateDetectionEnabled,
                            onPickStorageFolder = { safFolderLauncher.launch(null) },
                            onResetStorageFolder = { viewModel.setCustomStorageTreeUri(null) },
                            onRequestNotificationPermission = {
                                val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) == PackageManager.PERMISSION_GRANTED
                                } else {
                                    true
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !runtimeGranted) {
                                    val activity = context as? FragmentActivity
                                    val shouldShowRationale = activity != null &&
                                        ActivityCompat.shouldShowRequestPermissionRationale(
                                            activity,
                                            Manifest.permission.POST_NOTIFICATIONS
                                        )
                                    if (!notifPermissionRequestedOnce || shouldShowRationale) {
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        openNotificationSettings()
                                    }
                                } else {
                                    openNotificationSettings()
                                }
                            },
                            modelStatuses = modelStatuses,
                            modelStorageUsageBytes = modelStorageUsageBytes,
                            onAiSubtitleSettingsChanged = viewModel::updateAiSubtitleSettings,
                            onDownloadWhisperModel = viewModel::downloadWhisperModel,
                            onCancelWhisperModelDownload = viewModel::cancelWhisperModelDownload,
                            onDeleteWhisperModel = viewModel::deleteWhisperModel,
                            onPreviewSplash = onPreviewSplash,
                            hasOverlayPermission = hasOverlayPermission,
                            onFloatingPopupEnabledChanged = viewModel::setFloatingPopupEnabled,
                            onClipboardDetectionEnabledChanged = viewModel::setClipboardDetectionEnabled,
                            onRequestOverlayPermission = {
                                overlayPermissionManager?.openOverlayPermissionSettings()
                            },
                            onLaunchFloatingPopup = {
                                val launched = floatingPopupManager?.showControlCenter(
                                    initialUrl = homeState.urlInput,
                                    platformFallback = homeState.selectedPlatform
                                ) ?: false
                                if (!launched) {
                                    android.widget.Toast.makeText(
                                        context,
                                        "Allow Display Over Other Apps to launch the Floating Control Center.",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            onCheckClipboardNow = {
                                when (val detected = clipboardLinkHandler?.checkClipboardOnce(skipIfPreviouslyHandled = false)) {
                                    is LinkDetectionResult.Detected -> {
                                        viewModel.applyDetectedSocialUrl(
                                            normalizedUrl = detected.link.normalizedUrl,
                                            statusNote = "${detected.link.platform.label} link detected from clipboard"
                                        )
                                        navigator.selectTab(AppTab.HOME)
                                    }
                                    is LinkDetectionResult.Invalid -> {
                                        android.widget.Toast.makeText(context, detected.reason, android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                    is LinkDetectionResult.Empty -> {
                                        android.widget.Toast.makeText(context, "Clipboard is empty.", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                    else -> Unit
                                }
                            },
                            onFloatingUiConfigChanged = { updatedConfig ->
                                com.instaflow.hasyim56.floating.ui.FloatingUiSyncPrefs.saveConfig(
                                    context,
                                    updatedConfig,
                                    commitSync = false
                                )
                                viewModel.updateFloatingUiConfig(updatedConfig)
                                floatingPopupManager?.refreshOverlayStyle()
                            },
                            updateState = updateState,
                            onCheckForUpdates = { viewModel.checkForUpdates(force = true) },
                            onOpenUpdateUrl = { url -> runCatching { uriHandler.openUri(url) } },
                            showInlineTitle = false,
                            scrollToTopTrigger = if (navState.currentTab == AppTab.SETTINGS) navState.tabReselectNonce else 0,
                            onScrolledChange = { isContentScrolled = it }
                        )
                    }
                }

                is AppDestination.Detail -> {
                    val rec = history.firstOrNull { it.id == destination.recordId }
                    LaunchedEffect(destination.recordId, prefs.aiSubtitleSettings.enabled) {
                        if (prefs.aiSubtitleSettings.enabled) {
                            viewModel.refreshWhisperModels()
                        }
                    }
                    DetailScreen(
                        record = rec,
                        onBack = { navigator.handleBack() },
                        aiSubtitleSettings = prefs.aiSubtitleSettings,
                        modelStatuses = modelStatuses,
                        subtitleJobState = subtitleJobState,
                        onDownloadWhisperModel = viewModel::downloadWhisperModel,
                        onCancelWhisperModelDownload = viewModel::cancelWhisperModelDownload,
                        onSelectSubtitleOutputType = viewModel::setSubtitleOutputType,
                        onStartSubtitle = viewModel::startSubtitleForRecord,
                        onCancelSubtitle = viewModel::cancelSubtitleJob,
                        showInlineHeader = false,
                        onScrolledChange = { isContentScrolled = it }
                    )
                }
            }
        }
        }
    }
}

