package com.instaflow.hasyim56.core.notification

import android.content.Context

/**
 * Synchronous SharedPreferences mirror for the user's "Custom Notification Bar" preference.
 * Mirrors [com.instaflow.hasyim56.ui.theme.ThemeSyncPrefs] so background workers and
 * notification builders can read the current mode instantaneously without waiting for DataStore.
 */
object NotificationStylePrefs {
    internal const val PREFS_NAME = "instaflow_notification_style"
    internal const val KEY_CUSTOM_BAR_ENABLED = "custom_notification_bar_enabled"
    const val DEFAULT_CUSTOM_BAR_ENABLED = true

    fun isCustomNotificationBarEnabled(context: Context): Boolean {
        val appContext = context.applicationContext ?: context
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_CUSTOM_BAR_ENABLED, DEFAULT_CUSTOM_BAR_ENABLED)
    }

    fun setCustomNotificationBarEnabled(
        context: Context,
        enabled: Boolean,
        commitSync: Boolean = false
    ) {
        val appContext = context.applicationContext ?: context
        val editor = appContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CUSTOM_BAR_ENABLED, enabled)
        if (commitSync) {
            editor.commit()
        } else {
            editor.apply()
        }
    }
}
