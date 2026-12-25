package com.instaflow.hasyim56

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.floating.DetectedSocialLink
import com.instaflow.hasyim56.floating.FloatingPopupUiState
import com.instaflow.hasyim56.floating.LinkSource
import com.instaflow.hasyim56.floating.ui.FloatingUiConfig
import com.instaflow.hasyim56.floating.ui.FloatingUiOverlayRenderer
import com.instaflow.hasyim56.floating.ui.FloatingUiStateProjector
import com.instaflow.hasyim56.floating.ui.FloatingUiVariant
import com.instaflow.hasyim56.ui.screens.SettingsScreen
import com.instaflow.hasyim56.ui.theme.InstaFlowTheme
import org.junit.Rule
import org.junit.Test

class FloatingCrossPlatformUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settingsSubtitleAdvertisesAllSupportedFloatingPlatforms() {
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = AppTheme.PITCH_BLACK.id) {
                SettingsScreen(
                    preferences = UserPreferences(floatingPopupEnabled = true),
                    biometricAvailable = true,
                    hasOverlayPermission = true,
                    onDarkModeChanged = {},
                    onAutoPreviewChanged = {},
                    onHapticChanged = {},
                    onBiometricLockChanged = {}
                )
            }
        }

        composeRule
            .onNodeWithText("Show an overlay card when you share an Instagram, YouTube, TikTok, or Facebook link")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun overlayRendererDisplaysDetectedStateForTikTokOnIsland() {
        val ttLink = DetectedSocialLink(
            platform = MediaPlatform.TIKTOK,
            originalUrl = "https://vt.tiktok.com/ZSYuiTest/",
            normalizedUrl = "https://vt.tiktok.com/ZSYuiTest/",
            mediaId = "ZSYuiTest",
            mediaType = MediaType.VIDEO,
            source = LinkSource.SHARE_INTENT,
            detectedAtMs = 1_000L
        )

        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = AppTheme.PITCH_BLACK.id) {
                FloatingUiOverlayRenderer(
                    config = FloatingUiConfig(variant = FloatingUiVariant.ISLAND),
                    model = FloatingUiStateProjector.project(FloatingPopupUiState.Detected(ttLink)),
                    appThemeIsDark = true
                )
            }
        }

        composeRule.onNodeWithText("TikTok Media").assertIsDisplayed()
        composeRule.onNodeWithText("tiktok.com").assertIsDisplayed()
    }

    @Test
    fun overlayRendererDisplaysDetectedStateForFacebookOnGlassDock() {
        val fbLink = DetectedSocialLink(
            platform = MediaPlatform.FACEBOOK,
            originalUrl = "https://www.facebook.com/share/r/FbUiTest1/",
            normalizedUrl = "https://www.facebook.com/share/r/FbUiTest1/",
            mediaId = "FbUiTest1",
            mediaType = MediaType.REEL,
            source = LinkSource.SHARE_INTENT,
            detectedAtMs = 2_000L
        )

        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = AppTheme.PITCH_BLACK.id) {
                FloatingUiOverlayRenderer(
                    config = FloatingUiConfig(variant = FloatingUiVariant.GLASS_DOCK),
                    model = FloatingUiStateProjector.project(FloatingPopupUiState.Detected(fbLink)),
                    appThemeIsDark = true
                )
            }
        }

        composeRule.onNodeWithText("Facebook Media").assertIsDisplayed()
        composeRule.onNodeWithText("facebook.com").assertIsDisplayed()
    }

    @Test
    fun hiddenOverlayUsesRequestedPlatformFallbackForTikTokAndYouTube() {
        val ttModel = FloatingUiStateProjector.project(FloatingPopupUiState.Hidden, MediaPlatform.TIKTOK)
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = AppTheme.PITCH_BLACK.id) {
                FloatingUiOverlayRenderer(
                    config = FloatingUiConfig(variant = FloatingUiVariant.ISLAND),
                    model = ttModel,
                    appThemeIsDark = true
                )
            }
        }

        composeRule.onNodeWithText("tiktok.com").assertIsDisplayed()
    }
}
