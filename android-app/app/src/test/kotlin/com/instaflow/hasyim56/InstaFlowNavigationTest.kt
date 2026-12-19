package com.instaflow.hasyim56

import com.instaflow.hasyim56.ui.navigation.AppDestination
import com.instaflow.hasyim56.ui.navigation.AppTab
import com.instaflow.hasyim56.ui.navigation.InstaFlowNavigator
import com.instaflow.hasyim56.ui.navigation.NavigationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstaFlowNavigationTest {

    @Test
    fun `initial state starts on home without detail or back history`() {
        val navigator = InstaFlowNavigator()

        assertEquals(AppTab.HOME, navigator.state.currentTab)
        assertEquals(AppDestination.Tab(AppTab.HOME), navigator.state.currentDestination)
        assertNull(navigator.state.activeDetailRecordId)
        assertTrue(navigator.state.isBottomBarVisible)
        assertFalse(navigator.state.hasDetailOpen)
        assertFalse(navigator.handleBack())
    }

    @Test
    fun `switching between primary tabs never accumulates back stack history`() {
        val navigator = InstaFlowNavigator()

        navigator.selectTab(AppTab.HISTORY)
        assertEquals(AppTab.HISTORY, navigator.state.currentTab)
        assertFalse(navigator.handleBack())
        assertEquals(AppTab.HISTORY, navigator.state.currentTab)

        navigator.selectTab(AppTab.SETTINGS)
        assertEquals(AppTab.SETTINGS, navigator.state.currentTab)
        assertFalse(navigator.handleBack())
        assertEquals(AppTab.SETTINGS, navigator.state.currentTab)

        navigator.selectTab(AppTab.HOME)
        assertEquals(AppTab.HOME, navigator.state.currentTab)
        assertFalse(navigator.handleBack())
        assertEquals(AppTab.HOME, navigator.state.currentTab)
    }

    @Test
    fun `reselecting active tab signals scroll-to-top without changing destination`() {
        val navigator = InstaFlowNavigator()
        val initialNonce = navigator.state.tabReselectNonce

        navigator.selectTab(AppTab.HOME)
        assertEquals(initialNonce + 1, navigator.state.tabReselectNonce)
        assertEquals(AppTab.HOME, navigator.state.currentTab)

        navigator.selectTab(AppTab.HISTORY)
        assertEquals(initialNonce + 1, navigator.state.tabReselectNonce)

        navigator.selectTab(AppTab.HISTORY)
        assertEquals(initialNonce + 2, navigator.state.tabReselectNonce)
        assertEquals(AppTab.HISTORY, navigator.state.currentTab)
    }

    @Test
    fun `detail slot is deduplicated and back returns straight to active tab`() {
        val navigator = InstaFlowNavigator(NavigationState(currentTab = AppTab.HISTORY))

        navigator.openDetail("rec_100")
        assertEquals(
            AppDestination.Detail(recordId = "rec_100", parentTab = AppTab.HISTORY),
            navigator.state.currentDestination
        )
        assertFalse(navigator.state.isBottomBarVisible)
        assertTrue(navigator.state.hasDetailOpen)

        // Rapid duplicate tap for the same record stays idempotent
        val afterDuplicate = navigator.state.openDetail("rec_100")
        assertEquals(navigator.state, afterDuplicate)

        // Opening another record replaces the single detail slot (never stacks)
        navigator.openDetail("rec_200")
        assertEquals("rec_200", navigator.state.activeDetailRecordId)

        // First Back closes the single detail slot directly back to History
        assertTrue(navigator.handleBack())
        assertEquals(AppDestination.Tab(AppTab.HISTORY), navigator.state.currentDestination)
        assertTrue(navigator.state.isBottomBarVisible)

        // Second Back is not consumed (exits app cleanly with no tab history)
        assertFalse(navigator.handleBack())
    }

    @Test
    fun `switching tab while detail is open clears detail immediately`() {
        val navigator = InstaFlowNavigator(NavigationState(currentTab = AppTab.HOME))
        navigator.openDetail("rec_1")
        assertTrue(navigator.state.hasDetailOpen)

        navigator.selectTab(AppTab.SETTINGS)
        assertEquals(AppTab.SETTINGS, navigator.state.currentTab)
        assertNull(navigator.state.activeDetailRecordId)
        assertTrue(navigator.state.isBottomBarVisible)
        assertFalse(navigator.handleBack())
    }

    @Test
    fun `external intent routes directly to tab and optional detail without stacking`() {
        val navigator = InstaFlowNavigator()

        navigator.applyExternalIntent(tabRoute = "HISTORY", recordId = " h56_done_9 ")
        assertEquals(AppTab.HISTORY, navigator.state.currentTab)
        assertEquals("h56_done_9", navigator.state.activeDetailRecordId)

        // Closing detail returns straight to History; next Back exits cleanly
        assertTrue(navigator.handleBack())
        assertEquals(AppTab.HISTORY, navigator.state.currentTab)
        assertFalse(navigator.handleBack())

        // Unknown tab route preserves current tab safely
        navigator.applyExternalIntent(tabRoute = "nonexistent", recordId = null)
        assertEquals(AppTab.HISTORY, navigator.state.currentTab)
        assertNull(navigator.state.activeDetailRecordId)
    }

    @Test
    fun `AppTab fromRoute normalizes valid routes and rejects invalid inputs`() {
        assertEquals(AppTab.HOME, AppTab.fromRoute("home"))
        assertEquals(AppTab.HISTORY, AppTab.fromRoute(" History "))
        assertEquals(AppTab.SETTINGS, AppTab.fromRoute("SETTINGS"))
        assertNull(AppTab.fromRoute(null))
        assertNull(AppTab.fromRoute(""))
        assertNull(AppTab.fromRoute("onboarding"))
        assertNull(AppTab.fromRoute("detail/123"))
    }
}
