package com.instaflow.hasyim56

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.ui.screens.SettingsScreen
import com.instaflow.hasyim56.ui.theme.InstaFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FloatingPopupSettingsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settingsFloatingPopupSectionRequestsOverlayPermissionAndDispatchesOptInCallbacks() {
        val popupToggles = mutableListOf<Boolean>()
        val clipboardToggles = mutableListOf<Boolean>()
        var requestedOverlay = false
        var checkedClipboard = false

        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
                SettingsScreen(
                    preferences = UserPreferences(
                        floatingPopupEnabled = true,
                        clipboardDetectionEnabled = false
                    ),
                    biometricAvailable = true,
                    hasOverlayPermission = false,
                    onDarkModeChanged = {},
                    onAutoPreviewChanged = {},
                    onHapticChanged = {},
                    onBiometricLockChanged = {},
                    onFloatingPopupEnabledChanged = { popupToggles.add(it) },
                    onClipboardDetectionEnabledChanged = { clipboardToggles.add(it) },
                    onRequestOverlayPermission = { requestedOverlay = true },
                    onCheckClipboardNow = { checkedClipboard = true }
                )
            }
        }

        val popupSwitch = composeRule.onNodeWithTag("floating_popup_switch")
        popupSwitch.performScrollTo().assertIsOn().performClick()
        assertEquals(listOf(false), popupToggles)

        val grantBtn = composeRule.onNodeWithTag("grant_overlay_permission_button")
        grantBtn.performScrollTo().assertIsDisplayed().performClick()
        assertTrue(requestedOverlay)

        val clipboardSwitch = composeRule.onNodeWithTag("clipboard_detection_switch")
        clipboardSwitch.performScrollTo().assertIsOff().performClick()
        assertEquals(listOf(true), clipboardToggles)

        val checkClipboardBtn = composeRule.onNodeWithTag("check_clipboard_now_button")
        checkClipboardBtn.performScrollTo().assertIsDisplayed().performClick()
        assertTrue(checkedClipboard)
    }

    @Test
    fun settingsFloatingPopupSectionHidesGrantButtonWhenOverlayPermissionGranted() {
        composeRule.setContent {
            InstaFlowTheme(darkTheme = true) {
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

        composeRule.onNodeWithText("Overlay permission granted").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("grant_overlay_permission_button").assertDoesNotExist()
    }
}
