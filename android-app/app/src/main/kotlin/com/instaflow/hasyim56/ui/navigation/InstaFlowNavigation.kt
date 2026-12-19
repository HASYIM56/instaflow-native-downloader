package com.instaflow.hasyim56.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * Top-level destinations of InstaFlow.
 *
 * Navigation between primary tabs is strictly replacement-based: switching tabs
 * never pushes entries onto a back stack or accumulates navigation history.
 */
enum class AppTab(
    val route: String,
    val label: String,
    val topBarTitle: String
) {
    HOME(
        route = "home",
        label = "Home",
        topBarTitle = "Home"
    ),
    HISTORY(
        route = "history",
        label = "History",
        topBarTitle = "History"
    ),
    SETTINGS(
        route = "settings",
        label = "Settings",
        topBarTitle = "Settings"
    );

    companion object {
        fun fromRoute(route: String?): AppTab? {
            if (route.isNullOrBlank()) return null
            val normalized = route.trim().lowercase()
            return entries.firstOrNull { it.route == normalized }
        }
    }
}

/**
 * Represents the single active destination at any point in time.
 */
sealed interface AppDestination {
    data class Tab(val tab: AppTab) : AppDestination
    data class Detail(val recordId: String, val parentTab: AppTab) : AppDestination
}

/**
 * Immutable navigation state with zero history / zero back-stack storage.
 *
 * Invariants:
 * - Only one primary tab is active at a time (`currentTab`).
 * - At most one detail overlay can be active at a time (`activeDetailRecordId`).
 * - Switching tabs always clears any active detail screen instead of stacking.
 * - Re-selecting the active tab increments `tabReselectNonce` so the host screen
 *   can smoothly scroll back to the top without recreating or duplicating entries.
 */
data class NavigationState(
    val currentTab: AppTab = AppTab.HOME,
    val activeDetailRecordId: String? = null,
    val tabReselectNonce: Int = 0
) {
    val currentDestination: AppDestination
        get() = activeDetailRecordId?.let { id ->
            AppDestination.Detail(recordId = id, parentTab = currentTab)
        } ?: AppDestination.Tab(currentTab)

    val isBottomBarVisible: Boolean
        get() = activeDetailRecordId == null

    val hasDetailOpen: Boolean
        get() = activeDetailRecordId != null

    /**
     * Replaces the active tab with [tab] without recording previous tabs.
     * Clears any open detail view and signals scroll-to-top on re-selection.
     */
    fun selectTab(tab: AppTab): NavigationState {
        return if (tab == currentTab && activeDetailRecordId == null) {
            copy(tabReselectNonce = tabReselectNonce + 1)
        } else {
            copy(
                currentTab = tab,
                activeDetailRecordId = null
            )
        }
    }

    /**
     * Opens [recordId] in the single detail slot, replacing any currently open detail.
     * Duplicate rapid taps for the same [recordId] are idempotent no-ops.
     */
    fun openDetail(recordId: String): NavigationState {
        val cleanId = recordId.trim()
        if (cleanId.isEmpty() || cleanId == activeDetailRecordId) return this
        return copy(activeDetailRecordId = cleanId)
    }

    /**
     * Closes the active detail slot and returns directly to [currentTab].
     * Returns unchanged state when already on a primary tab.
     */
    fun closeDetail(): NavigationState {
        if (activeDetailRecordId == null) return this
        return copy(activeDetailRecordId = null)
    }

    /**
     * Resolves an external launch or notification intent directly without pushing history.
     */
    fun applyExternalIntent(tabRoute: String?, recordId: String? = null): NavigationState {
        val resolvedTab = AppTab.fromRoute(tabRoute) ?: currentTab
        val cleanRecordId = recordId?.trim()?.takeIf { it.isNotEmpty() }
        return copy(
            currentTab = resolvedTab,
            activeDetailRecordId = cleanRecordId
        )
    }
}

/**
 * Controlled single-destination navigation holder for Jetpack Compose.
 *
 * Unlike `NavHost`, this controller holds no `NavBackStackEntry` graph and keeps
 * zero historical entries, ensuring constant O(1) memory and predictable Back behavior:
 * - On Detail: Back closes Detail and returns straight to the active tab.
 * - On Home / History / Settings: Back is unhandled so Android exits the app cleanly.
 */
@Stable
class InstaFlowNavigator(
    initialState: NavigationState = NavigationState()
) {
    var state by mutableStateOf(initialState)
        private set

    fun selectTab(tab: AppTab) {
        state = state.selectTab(tab)
    }

    fun selectRoute(route: String) {
        AppTab.fromRoute(route)?.let(::selectTab)
    }

    fun openDetail(recordId: String) {
        state = state.openDetail(recordId)
    }

    /**
     * Closes the active detail screen if open.
     * Returns `true` when navigation consumed the back event, `false` otherwise.
     */
    fun handleBack(): Boolean {
        if (!state.hasDetailOpen) return false
        state = state.closeDetail()
        return true
    }

    fun applyExternalIntent(tabRoute: String?, recordId: String? = null) {
        state = state.applyExternalIntent(tabRoute = tabRoute, recordId = recordId)
    }

    companion object {
        val Saver: Saver<InstaFlowNavigator, Any> = listSaver(
            save = { navigator ->
                listOf(
                    navigator.state.currentTab.route,
                    navigator.state.activeDetailRecordId ?: ""
                )
            },
            restore = { saved ->
                val tab = AppTab.fromRoute(saved.getOrNull(0) as? String) ?: AppTab.HOME
                val detailId = (saved.getOrNull(1) as? String)?.takeIf { it.isNotBlank() }
                InstaFlowNavigator(
                    NavigationState(
                        currentTab = tab,
                        activeDetailRecordId = detailId
                    )
                )
            }
        )
    }
}

@Composable
fun rememberInstaFlowNavigator(
    initialTab: AppTab = AppTab.HOME,
    initialDetailRecordId: String? = null
): InstaFlowNavigator {
    return rememberSaveable(saver = InstaFlowNavigator.Saver) {
        InstaFlowNavigator(
            NavigationState(
                currentTab = initialTab,
                activeDetailRecordId = initialDetailRecordId?.trim()?.takeIf { it.isNotEmpty() }
            )
        )
    }
}
