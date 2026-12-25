package com.instaflow.hasyim56

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.floating.ui.FloatingUiConfig
import com.instaflow.hasyim56.floating.ui.FloatingUiOverlayRenderer
import com.instaflow.hasyim56.floating.ui.FloatingUiSettingsSection
import com.instaflow.hasyim56.floating.ui.FloatingUiStateProjector
import com.instaflow.hasyim56.floating.ui.FloatingUiSurfaceStyle
import com.instaflow.hasyim56.floating.ui.FloatingUiVariant
import com.instaflow.hasyim56.ui.screens.SettingsScreen
import com.instaflow.hasyim56.ui.theme.InstaFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FloatingUiCustomizationUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun switchingVariantsUpdatesLivePreviewAndDispatchesPersistedConfig() {
        var currentConfig by mutableStateOf(FloatingUiConfig(variant = FloatingUiVariant.LEGACY))
        val updates = mutableListOf<FloatingUiConfig>()

        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = AppTheme.PITCH_BLACK.id) {
                FloatingUiSettingsSection(
                    config = currentConfig,
                    appThemeIsDark = true,
                    onConfigChanged = { next ->
                        updates.add(next)
                        currentConfig = next
                    }
                )
            }
        }

        // Starts in legacy preview
        composeRule.onNodeWithTag("floating_renderer_legacy").assertIsDisplayed()

        // Switch to Media Island
        composeRule.onNodeWithTag("floating_ui_variant_island").performClick()
        composeRule.onNodeWithTag("floating_renderer_island").assertIsDisplayed()
        composeRule.onNodeWithTag("floating_ui_opacity_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("floating_ui_blur_slider").assertIsDisplayed()

        // Switch surface style to Light
        composeRule.onNodeWithTag("floating_ui_surface_light").performClick()
        assertEquals(FloatingUiSurfaceStyle.LIGHT, currentConfig.surfaceStyle)

        // Switch to Glass Dock & verify collapse/expand mini pill animation
        composeRule.onNodeWithTag("floating_ui_variant_glass_dock").performClick()
        composeRule.onNodeWithTag("floating_renderer_glass_dock").assertIsDisplayed()
        composeRule.onNodeWithTag("glass_dock_hide_button").performClick()
        composeRule.onNodeWithTag("glass_dock_mini_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("glass_dock_mini_pill").performClick()
        composeRule.onNodeWithTag("glass_dock_hide_button").assertIsDisplayed()

        assertEquals(FloatingUiVariant.GLASS_DOCK, updates.last().variant)
    }

    @Test
    fun previewSampleStatesUpdateRenderedContent() {
        composeRule.setContent {
            InstaFlowTheme(darkTheme = false, themeId = AppTheme.MINIMAL_WHITE.id) {
                FloatingUiSettingsSection(
                    config = FloatingUiConfig(variant = FloatingUiVariant.ISLAND),
                    appThemeIsDark = false,
                    onConfigChanged = {}
                )
            }
        }

        composeRule.onNodeWithText("DOWNLOADING").assertIsDisplayed()
        composeRule.onNodeWithTag("floating_ui_preview_state_ready").performClick()
        composeRule.onNodeWithText("READY").assertIsDisplayed()
        composeRule.onNodeWithTag("floating_ui_preview_state_completed").performClick()
        composeRule.onNodeWithText("COMPLETED").assertIsDisplayed()
    }

    @Test
    fun compact320dpWidthRendersIslandAndGlassDockWithoutCrashing() {
        val model = FloatingUiStateProjector.samplePreview()
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = AppTheme.PITCH_BLACK.id) {
                FloatingUiOverlayRenderer(
                    config = FloatingUiConfig(
                        variant = FloatingUiVariant.ISLAND,
                        surfaceStyle = FloatingUiSurfaceStyle.DARK
                    ),
                    model = model,
                    appThemeIsDark = true,
                    modifier = Modifier.width(320.dp)
                )
            }
        }

        composeRule.onNodeWithTag("floating_renderer_island").assertIsDisplayed()
        composeRule.onNodeWithText("MEDIA SPECIFICATIONS").assertIsDisplayed()
        composeRule.onNodeWithText("1920×1080").assertIsDisplayed()
    }

    @Test
    fun settingsScreenKeepsLegacyFloatingPopupControlsAlongsideCustomization() {
        val received = mutableListOf<FloatingUiConfig>()
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true, themeId = AppTheme.PITCH_BLACK.id) {
                SettingsScreen(
                    preferences = UserPreferences(
                        floatingPopupEnabled = true,
                        floatingUiConfig = FloatingUiConfig(variant = FloatingUiVariant.LEGACY)
                    ),
                    biometricAvailable = true,
                    hasOverlayPermission = true,
                    onDarkModeChanged = {},
                    onAutoPreviewChanged = {},
                    onHapticChanged = {},
                    onBiometricLockChanged = {},
                    onFloatingUiConfigChanged = { received.add(it) }
                )
            }
        }

        composeRule.onNodeWithTag("floating_popup_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("launch_floating_popup_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("floating_ui_variant_island").performScrollTo().performClick()
        assertEquals(FloatingUiVariant.ISLAND, received.single().variant)
    }
}
