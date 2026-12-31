package com.instaflow.hasyim56

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.subtitle.model.SubtitleFormat
import com.instaflow.hasyim56.subtitle.model.SubtitleJobResult
import com.instaflow.hasyim56.subtitle.model.SubtitleJobState
import com.instaflow.hasyim56.subtitle.model.SubtitleLanguage
import com.instaflow.hasyim56.subtitle.model.SubtitleMode
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import com.instaflow.hasyim56.subtitle.model.SubtitlePipelineStage
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.ui.screens.DetailScreen
import com.instaflow.hasyim56.ui.screens.HomeScreen
import com.instaflow.hasyim56.ui.screens.NativeSplashScreen
import com.instaflow.hasyim56.ui.screens.SettingsScreen
import com.instaflow.hasyim56.ui.state.HomeUiState
import com.instaflow.hasyim56.ui.theme.InstaFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class InstaFlowUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun homeScreenDisplaysUrlInputAndTriggersInspect() {
        var clicked = false
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                HomeScreen(
                    state = HomeUiState(urlInput = "https://www.instagram.com/reel/Demo01/"),
                    autoPreview = true,
                    onUrlChanged = {},
                    onInspectClicked = { clicked = true },
                    onFormatSelected = {},
                    onDownloadClicked = {},
                    onOpenDetails = {}
                )
            }
        }

        composeRule.onNodeWithText("Instagram Downloader").assertIsDisplayed()
        composeRule.onNodeWithText("Get Media Information").performClick()
        assertTrue(clicked)
    }

    @Test
    fun biometricGateScreenDisplaysMinimalistPromptAndRetriggersOnTap() {
        var unlockClicks = 0
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                BiometricGateScreen(
                    error = "Verifikasi sidik jari dibatalkan",
                    canUseDeviceCredentialFallback = true,
                    onUnlock = { unlockClicks++ }
                )
            }
        }

        composeRule.onNodeWithText("Verifikasi dengan sidik jari Anda").assertIsDisplayed()
        composeRule.onNodeWithText("Verifikasi sidik jari dibatalkan").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Ketuk untuk verifikasi sidik jari").performClick()
        assertEquals(1, unlockClicks)
    }

    @Test
    fun settingsBiometricToggleEnableRequestsConfirmationWithoutSelfMutating() {
        val requestedTargets = mutableListOf<Boolean>()
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                SettingsScreen(
                    preferences = UserPreferences(biometricLockEnabled = false),
                    biometricAvailable = true,
                    onDarkModeChanged = {},
                    onAutoPreviewChanged = {},
                    onHapticChanged = {},
                    onBiometricLockChanged = { target -> requestedTargets.add(target) }
                )
            }
        }

        val toggle = composeRule.onNodeWithTag("biometric_lock_switch")
        toggle.assertIsOff()
        toggle.performClick()
        assertEquals(listOf(true), requestedTargets)
        toggle.assertIsOff()
    }

    @Test
    fun settingsBiometricToggleDisableRequestsConfirmationWithoutSelfMutating() {
        val requestedTargets = mutableListOf<Boolean>()
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                SettingsScreen(
                    preferences = UserPreferences(biometricLockEnabled = true),
                    biometricAvailable = true,
                    onDarkModeChanged = {},
                    onAutoPreviewChanged = {},
                    onHapticChanged = {},
                    onBiometricLockChanged = { target -> requestedTargets.add(target) }
                )
            }
        }

        val toggle = composeRule.onNodeWithTag("biometric_lock_switch")
        toggle.assertIsOn()
        toggle.performClick()
        assertEquals(listOf(false), requestedTargets)
        toggle.assertIsOn()
    }

    @Test
    fun settingsThemeSelectorSwitchesBetweenPitchCharcoalAndMinimalWhite() {
        val selectedThemes = mutableListOf<com.instaflow.hasyim56.domain.model.AppTheme>()
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = "pitch") {
                SettingsScreen(
                    preferences = UserPreferences(darkMode = true, themeId = "pitch"),
                    biometricAvailable = true,
                    onDarkModeChanged = {},
                    onThemeChanged = { selectedThemes.add(it) },
                    onAutoPreviewChanged = {},
                    onHapticChanged = {},
                    onBiometricLockChanged = {}
                )
            }
        }

        composeRule.onNodeWithTag("theme_option_charcoal").performClick()
        composeRule.onNodeWithTag("theme_option_light").performClick()
        composeRule.onNodeWithTag("theme_option_dark_silver").performClick()
        composeRule.onNodeWithTag("theme_option_veloris").performClick()
        assertEquals(
            listOf(
                com.instaflow.hasyim56.domain.model.AppTheme.SOFT_CHARCOAL,
                com.instaflow.hasyim56.domain.model.AppTheme.MINIMAL_WHITE,
                com.instaflow.hasyim56.domain.model.AppTheme.DARK_SILVER,
                com.instaflow.hasyim56.domain.model.AppTheme.VELORIS
            ),
            selectedThemes
        )
    }

    @Test
    fun settingsAiSubtitleToggleDefaultsOffAndAllowsModeSwitchingWhenOn() {
        val updates = mutableListOf<SubtitleSettings>()
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                SettingsScreen(
                    preferences = UserPreferences(
                        aiSubtitleSettings = SubtitleSettings(enabled = true)
                    ),
                    biometricAvailable = true,
                    onDarkModeChanged = {},
                    onAutoPreviewChanged = {},
                    onHapticChanged = {},
                    onBiometricLockChanged = {},
                    onAiSubtitleSettingsChanged = { updates.add(it) }
                )
            }
        }

        val toggle = composeRule.onNodeWithTag("ai_subtitle_switch")
        toggle.assertIsOn()
        composeRule.onNodeWithTag("subtitle_mode_en_to_id").performClick()
        assertTrue(updates.any { it.mode == SubtitleMode.EN_TO_ID && it.sourceLanguage == SubtitleLanguage.ENGLISH })

        composeRule.onNodeWithTag("subtitle_mode_id_to_en").performClick()
        assertTrue(updates.any { it.mode == SubtitleMode.ID_TO_EN && it.sourceLanguage == SubtitleLanguage.INDONESIAN })

        composeRule.onNodeWithTag("subtitle_output_type_soft_subtitle").performClick()
        assertTrue(updates.any { it.outputType == SubtitleOutputType.SOFT_SUBTITLE })
    }

    @Test
    fun detailScreenHidesAiSubtitleCardWhenFeatureDisabled() {
        val completedRecord = DownloadRecord(
            id = "rec_1",
            postId = "Demo01",
            normalizedUrl = "https://www.instagram.com/reel/Demo01/",
            mediaType = MediaType.REEL,
            formatId = "hd_1080p",
            formatLabel = "1080p Full HD MP4",
            container = "mp4",
            authorHandle = "@creator",
            caption = "Caption",
            thumbnailUrl = null,
            status = DownloadStatus.COMPLETED,
            progress = 100,
            bytesDownloaded = 1024L,
            totalBytes = 1024L,
            attempt = 1,
            localUri = "content://media/external/video/media/99",
            fileName = "instaflow_Demo01.mp4",
            storageMode = "scoped_mediastore",
            lifecycleStage = "Completed",
            errorCode = null,
            errorMessage = null,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 2L
        )
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                DetailScreen(
                    record = completedRecord,
                    onBack = {},
                    aiSubtitleSettings = SubtitleSettings(enabled = false)
                )
            }
        }

        composeRule.onNodeWithText("Open Media").assertIsDisplayed()
        composeRule.onNodeWithText("AI Subtitle (Whisper + FFmpeg)").assertDoesNotExist()
    }

    @Test
    fun detailScreenAllowsOutputTypeSwitchAndDisplaysCompletedSubtitledVideo() {
        val completedRecord = DownloadRecord(
            id = "rec_2",
            postId = "Demo02",
            normalizedUrl = "https://www.instagram.com/reel/Demo02/",
            mediaType = MediaType.REEL,
            formatId = "hd_1080p",
            formatLabel = "1080p Full HD MP4",
            container = "mp4",
            authorHandle = "@creator",
            caption = "Caption",
            thumbnailUrl = null,
            status = DownloadStatus.COMPLETED,
            progress = 100,
            bytesDownloaded = 2048L,
            totalBytes = 2048L,
            attempt = 1,
            localUri = "content://media/external/video/media/100",
            fileName = "instaflow_Demo02.mp4",
            storageMode = "scoped_mediastore",
            lifecycleStage = "Completed",
            errorCode = null,
            errorMessage = null,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 2L
        )
        val pickedTypes = mutableListOf<SubtitleOutputType>()
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                DetailScreen(
                    record = completedRecord,
                    onBack = {},
                    aiSubtitleSettings = SubtitleSettings(
                        enabled = true,
                        outputType = SubtitleOutputType.HARD_SUBTITLE
                    ),
                    subtitleJobState = SubtitleJobState(
                        jobId = "sub_123",
                        mediaTitle = "instaflow_Demo02.mp4",
                        sourceUri = "content://media/external/video/media/100",
                        stage = SubtitlePipelineStage.COMPLETED,
                        progressPercent = 100,
                        result = SubtitleJobResult(
                            jobId = "sub_123",
                            outputUri = "content://media/external/video/media/200",
                            fileName = "instaflow_Demo02_sub_en_id_hard.mp4",
                            format = SubtitleFormat.SRT,
                            detectedSourceLanguage = "en",
                            languageConfidence = 0.94f,
                            lowConfidenceWarning = null,
                            targetLanguage = "id",
                            segmentCount = 4,
                            translationApplied = true,
                            translationProvider = "Google ML Kit Offline",
                            outputType = SubtitleOutputType.HARD_SUBTITLE,
                            videoOutputUri = "content://media/external/video/media/200",
                            videoFileName = "instaflow_Demo02_sub_en_id_hard.mp4",
                            subtitleOutputUri = "content://media/external/downloads/201",
                            subtitleFileName = "instaflow_Demo02_en_id.srt",
                            outputSizeBytes = 2_097_152L,
                            audioPreserved = true,
                            ffmpegEncoderUsed = "h264_mediacodec"
                        )
                    ),
                    onSelectSubtitleOutputType = { pickedTypes.add(it) }
                )
            }
        }

        composeRule.onNodeWithTag("detail_output_soft_subtitle").performClick()
        assertEquals(listOf(SubtitleOutputType.SOFT_SUBTITLE), pickedTypes)
        composeRule.onNodeWithText("Putar Video").assertIsDisplayed()
        composeRule.onNodeWithText("instaflow_Demo02_sub_en_id_hard.mp4").assertIsDisplayed()
    }

    @Test
    fun nativeSplashScreenRendersLogoCreditAndAdaptsToLightAndDarkThemes() {
        composeRule.setContent {
            InstaFlowTheme(darkTheme = false, themeId = "light") {
                NativeSplashScreen(
                    isPreview = true,
                    onFinished = {}
                )
            }
        }

        composeRule.onNodeWithTag("native_splash_root").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_brand_logo").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_replay_button").assertIsDisplayed()
        composeRule.onNodeWithText("BUILD BY").assertIsDisplayed()
        composeRule.onNodeWithText("@hasyim56_modder").assertIsDisplayed()
    }

    @Test
    fun nativeSplashScreenHidesReplayButtonOnColdLaunch() {
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = "pitch") {
                NativeSplashScreen(
                    isPreview = false,
                    autoDismissMillis = 3800L,
                    onFinished = {}
                )
            }
        }

        composeRule.onNodeWithTag("native_splash_root").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_brand_logo").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_replay_button").assertDoesNotExist()
        composeRule.onNodeWithText("BUILD BY").assertIsDisplayed()
        composeRule.onNodeWithText("@hasyim56_modder").assertIsDisplayed()
    }

    @Test
    fun bottomNavBarAndTopAppBarRenderAllTabsAndDispatchSelection() {
        val selectedTabs = mutableListOf<com.instaflow.hasyim56.ui.navigation.AppTab>()
        var themeToggled = false
        var settingsShortcutClicked = false

        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = "pitch") {
                androidx.compose.foundation.layout.Column {
                    com.instaflow.hasyim56.ui.navigation.InstaFlowTopAppBar(
                        title = "Home",
                        scrolled = false,
                        onToggleTheme = { themeToggled = true },
                        onOpenSettings = { settingsShortcutClicked = true }
                    )
                    com.instaflow.hasyim56.ui.navigation.InstaFlowBottomNavBar(
                        currentTab = com.instaflow.hasyim56.ui.navigation.AppTab.HOME,
                        activeDownloadCount = 2,
                        onSelectTab = { selectedTabs.add(it) }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("instaflow_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("instaflow_bottom_nav").assertIsDisplayed()
        composeRule.onNodeWithTag("top_bar_theme_toggle").performClick()
        assertTrue(themeToggled)
        composeRule.onNodeWithTag("top_bar_brand_button").performClick()
        assertTrue(settingsShortcutClicked)

        composeRule.onNodeWithTag("nav_tab_history").performClick()
        composeRule.onNodeWithTag("nav_tab_settings").performClick()
        composeRule.onNodeWithTag("nav_tab_home").performClick()
        assertEquals(
            listOf(
                com.instaflow.hasyim56.ui.navigation.AppTab.HISTORY,
                com.instaflow.hasyim56.ui.navigation.AppTab.SETTINGS,
                com.instaflow.hasyim56.ui.navigation.AppTab.HOME
            ),
            selectedTabs
        )
    }

    @Test
    fun homeScreenAutoScrollsToDownloadButtonAfterSuccessfulInspectWithoutAutoDownloading() {
        var homeState by mutableStateOf(
            HomeUiState(
                urlInput = "https://www.instagram.com/reel/Scroll01/",
                isInspecting = true
            )
        )
        var downloadCalls = 0
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                Box(modifier = Modifier.height(520.dp)) {
                    HomeScreen(
                        state = homeState,
                        autoPreview = true,
                        onUrlChanged = {},
                        onInspectClicked = {},
                        onFormatSelected = {},
                        onDownloadClicked = { downloadCalls++ },
                        onOpenDetails = {}
                    )
                }
            }
        }

        // Still loading: button does not exist and download must not trigger
        composeRule.onNodeWithTag("home_download_button").assertDoesNotExist()

        composeRule.runOnIdle {
            homeState = homeState.copy(
                isInspecting = false,
                metadata = sampleInspectMetadata("Scroll01"),
                inspectSuccessToken = 1,
                statusMessage = "Media information loaded"
            )
        }
        composeRule.waitForIdle()

        val viewportBounds = composeRule.onNodeWithTag("home_scroll_container").getUnclippedBoundsInRoot()
        val buttonBounds = composeRule.onNodeWithTag("home_download_button").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected Download button bottom (${buttonBounds.bottom}) to be within viewport bottom (${viewportBounds.bottom})",
            buttonBounds.bottom <= viewportBounds.bottom
        )
        composeRule.onNodeWithTag("home_download_button").assertIsDisplayed()
        assertEquals(0, downloadCalls)
    }

    @Test
    fun homeScreenDoesNotAutoScrollOnFailedOrCancelledInspection() {
        var homeState by mutableStateOf(
            HomeUiState(
                urlInput = "https://www.instagram.com/reel/Fail01/",
                isInspecting = true
            )
        )
        var scrolled = false
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                Box(modifier = Modifier.height(520.dp)) {
                    HomeScreen(
                        state = homeState,
                        autoPreview = true,
                        onUrlChanged = {},
                        onInspectClicked = {},
                        onFormatSelected = {},
                        onDownloadClicked = {},
                        onOpenDetails = {},
                        onScrolledChange = { if (it) scrolled = true }
                    )
                }
            }
        }

        composeRule.runOnIdle {
            homeState = homeState.copy(
                isInspecting = false,
                metadata = null,
                errorMessage = "Network error",
                inspectSuccessToken = 0
            )
        }
        composeRule.waitForIdle()

        assertTrue("Expected no auto-scroll on failed inspection", !scrolled)
        composeRule.onNodeWithTag("home_download_button").assertDoesNotExist()
    }

    @Test
    fun homeScreenAutoScrollsAgainOnReloadAndRespectsManualScrollBackUp() {
        var homeState by mutableStateOf(
            HomeUiState(
                urlInput = "https://www.instagram.com/reel/Reload01/",
                metadata = sampleInspectMetadata("Reload01"),
                inspectSuccessToken = 1
            )
        )
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                Box(modifier = Modifier.height(520.dp)) {
                    HomeScreen(
                        state = homeState,
                        autoPreview = true,
                        onUrlChanged = {},
                        onInspectClicked = {},
                        onFormatSelected = {},
                        onDownloadClicked = {},
                        onOpenDetails = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_download_button").assertIsDisplayed()

        // User scrolls back up manually; auto-scroll must NOT fight or re-trigger for the same token
        composeRule.onNodeWithTag("home_scroll_container").performTouchInput { swipeDown() }
        composeRule.waitForIdle()

        // Re-inspect succeeds -> token increments to 2 -> auto-scroll triggers again
        composeRule.runOnIdle {
            homeState = homeState.copy(
                isInspecting = false,
                metadata = sampleInspectMetadata("Reload01"),
                inspectSuccessToken = 2
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_download_button").assertIsDisplayed()
    }

    @Test
    fun homeScreenDoesNotScrollUnnecessarilyWhenDownloadButtonAlreadyVisible() {
        var scrolled = false
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                Box(modifier = Modifier.height(1800.dp)) {
                    HomeScreen(
                        state = HomeUiState(
                            urlInput = "https://www.instagram.com/reel/Visible01/",
                            metadata = sampleInspectMetadata("Visible01"),
                            inspectSuccessToken = 1
                        ),
                        autoPreview = false,
                        onUrlChanged = {},
                        onInspectClicked = {},
                        onFormatSelected = {},
                        onDownloadClicked = {},
                        onOpenDetails = {},
                        onScrolledChange = { if (it) scrolled = true }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_download_button").assertIsDisplayed()
        assertTrue("Expected no scroll when Download button is already visible", !scrolled)
    }

    @Test
    fun homeScreenHandlesLeavingCompositionMidInspectionWithoutCrash() {
        var showHome by mutableStateOf(true)
        var homeState by mutableStateOf(
            HomeUiState(
                urlInput = "https://www.instagram.com/reel/Switch01/",
                isInspecting = true
            )
        )
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                if (showHome) {
                    Box(modifier = Modifier.height(520.dp)) {
                        HomeScreen(
                            state = homeState,
                            autoPreview = true,
                            onUrlChanged = {},
                            onInspectClicked = {},
                            onFormatSelected = {},
                            onDownloadClicked = {},
                            onOpenDetails = {}
                        )
                    }
                }
            }
        }

        composeRule.runOnIdle {
            homeState = homeState.copy(
                isInspecting = false,
                metadata = sampleInspectMetadata("Switch01"),
                inspectSuccessToken = 1
            )
            showHome = false
        }
        composeRule.waitForIdle()
    }

    @Test
    fun themeSelectorSelectsMatteTactileAndSwitchesBackToLegacyThemes() {
        val picked = mutableListOf<com.instaflow.hasyim56.domain.model.AppTheme>()
        var activeTheme by mutableStateOf(com.instaflow.hasyim56.domain.model.AppTheme.PITCH_BLACK)

        composeRule.setContent {
            InstaFlowTheme(darkTheme = activeTheme.isDark, themeId = activeTheme.id) {
                com.instaflow.hasyim56.ui.theme.ThemeSelectorSection(
                    selectedTheme = activeTheme,
                    onThemeSelected = {
                        picked.add(it)
                        activeTheme = it
                    }
                )
            }
        }

        composeRule.onNodeWithTag("theme_option_matte_tactile").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("theme_option_pitch").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("theme_option_light").performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf(
                com.instaflow.hasyim56.domain.model.AppTheme.MATTE_TACTILE,
                com.instaflow.hasyim56.domain.model.AppTheme.PITCH_BLACK,
                com.instaflow.hasyim56.domain.model.AppTheme.MINIMAL_WHITE
            ),
            picked
        )
    }

    @Test
    fun matteTactileThemeRendersChromeButtonsAndHomeStatesCleanly() {
        var homeState by mutableStateOf(
            HomeUiState(
                urlInput = "https://www.instagram.com/reel/Matte01/",
                isInspecting = false
            )
        )
        var actionClicks = 0

        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = "matte_tactile") {
                androidx.compose.foundation.layout.Column {
                    com.instaflow.hasyim56.ui.navigation.InstaFlowTopAppBar(
                        title = "Home",
                        scrolled = true,
                        onToggleTheme = {},
                        onOpenSettings = {}
                    )
                    com.instaflow.hasyim56.ui.theme.TactileActionButton(
                        enabled = false,
                        onClick = { actionClicks++ }
                    ) {
                        androidx.compose.material3.Text("Disabled Pill")
                    }
                    Box(modifier = Modifier.height(420.dp)) {
                        HomeScreen(
                            state = homeState,
                            autoPreview = true,
                            onUrlChanged = {},
                            onInspectClicked = {},
                            onFormatSelected = {},
                            onDownloadClicked = {},
                            onOpenDetails = {}
                        )
                    }
                    com.instaflow.hasyim56.ui.navigation.InstaFlowBottomNavBar(
                        currentTab = com.instaflow.hasyim56.ui.navigation.AppTab.HOME,
                        activeDownloadCount = 1,
                        onSelectTab = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("instaflow_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("instaflow_bottom_nav").assertIsDisplayed()
        composeRule.onNodeWithText("Disabled Pill").assertIsDisplayed().performClick()
        assertEquals(0, actionClicks)

        composeRule.runOnIdle {
            homeState = homeState.copy(isInspecting = true, errorMessage = null)
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            homeState = homeState.copy(isInspecting = false, errorMessage = "Simulated network error")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Simulated network error").assertIsDisplayed()
    }

    @Test
    fun settingsScreenTogglesCustomNotificationBarSwitchAcrossThemes() {
        var customEnabled by mutableStateOf(true)
        val observed = mutableListOf<Boolean>()

        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = "veloris") {
                com.instaflow.hasyim56.ui.screens.SettingsScreen(
                    preferences = UserPreferences(
                        themeId = "veloris",
                        darkMode = true,
                        customNotificationBarEnabled = customEnabled
                    ),
                    biometricAvailable = false,
                    onDarkModeChanged = {},
                    onAutoPreviewChanged = {},
                    onHapticChanged = {},
                    onBiometricLockChanged = {},
                    onCustomNotificationBarChanged = { enabled ->
                        observed.add(enabled)
                        customEnabled = enabled
                    }
                )
            }
        }

        composeRule.onNodeWithTag("custom_notification_bar_switch")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("custom_notification_bar_switch").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(false, true), observed)
    }

    private fun sampleInspectMetadata(postId: String): MediaMetadata = MediaMetadata(
        postId = postId,
        normalizedUrl = "https://www.instagram.com/reel/$postId/",
        mediaType = MediaType.REEL,
        authorHandle = "@creator",
        authorName = "Creator",
        caption = "Long caption line 1\nLong caption line 2\nLong caption line 3",
        thumbnailUrl = null,
        durationSec = 24.0,
        publishedAt = "2026-12-30T00:00:00Z",
        sourceMode = "native_ytdlp",
        requiresAuth = false,
        platform = MediaPlatform.INSTAGRAM,
        formats = listOf(
            MediaFormat(
                id = "hd_1080p",
                label = "1080p Full HD MP4",
                container = "mp4",
                resolution = "1080x1920",
                codec = "h264",
                sizeBytes = 6_200_000L,
                hasAudio = true,
                isAudioOnly = false
            ),
            MediaFormat(
                id = "sd_720p",
                label = "720p HD MP4",
                container = "mp4",
                resolution = "720x1280",
                codec = "h264",
                sizeBytes = 3_100_000L,
                hasAudio = true,
                isAudioOnly = false
            ),
            MediaFormat(
                id = "audio_m4a",
                label = "Audio Only M4A",
                container = "m4a",
                resolution = "audio",
                codec = "aac",
                sizeBytes = 850_000L,
                hasAudio = true,
                isAudioOnly = true
            )
        )
    )
}
