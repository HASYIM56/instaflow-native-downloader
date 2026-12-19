package com.instaflow.hasyim56.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import com.instaflow.hasyim56.domain.model.AppTheme

/**
 * Synchronous SharedPreferences mirror for the user's selected [AppTheme].
 * Ensures cold-start native splash screen, window decor, and OS night mode
 * match the exact active app theme on frame 0 without waiting for DataStore.
 */
object ThemeSyncPrefs {
    private const val PREFS_NAME = "instaflow_theme_sync"
    private const val KEY_THEME_ID = "theme_id"
    private const val KEY_DARK_MODE = "dark_mode"

    fun getSavedTheme(context: Context): AppTheme {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val themeId = prefs.getString(KEY_THEME_ID, null)
        val darkMode = prefs.getBoolean(KEY_DARK_MODE, true)
        return AppTheme.fromId(themeId, fallbackDark = darkMode)
    }

    fun saveTheme(context: Context, theme: AppTheme, commitSync: Boolean = false) {
        val editor = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_ID, theme.id)
            .putBoolean(KEY_DARK_MODE, theme.isDark)
        if (commitSync) {
            editor.commit()
        } else {
            editor.apply()
        }
    }

    fun applySystemNightMode(context: Context, theme: AppTheme) {
        val delegateMode = if (theme.isDark) {
            AppCompatDelegate.MODE_NIGHT_YES
        } else {
            AppCompatDelegate.MODE_NIGHT_NO
        }
        if (AppCompatDelegate.getDefaultNightMode() != delegateMode) {
            AppCompatDelegate.setDefaultNightMode(delegateMode)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val uiModeManager = context.applicationContext.getSystemService(UiModeManager::class.java)
                val targetOsMode = if (theme.isDark) {
                    UiModeManager.MODE_NIGHT_YES
                } else {
                    UiModeManager.MODE_NIGHT_NO
                }
                uiModeManager?.setApplicationNightMode(targetOsMode)
            }
        }
    }
}
