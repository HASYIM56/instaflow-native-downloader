package com.instaflow.hasyim56.floating.ui

import android.content.Context

/**
 * Synchronous SharedPreferences mirror for [FloatingUiConfig], following the same
 * architecture as `ThemeSyncPrefs`. Ensures `WindowManager` overlays attach with the
 * user's chosen variant, opacity, blur, and surface style on frame 0 without blocking.
 */
object FloatingUiSyncPrefs {
    private const val PREFS_NAME = "instaflow_floating_ui_sync"
    private const val KEY_VARIANT = "variant_id"
    private const val KEY_OPACITY = "opacity"
    private const val KEY_BLUR_DP = "blur_dp"
    private const val KEY_SURFACE_STYLE = "surface_style"

    fun getSavedConfig(context: Context): FloatingUiConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val variant = FloatingUiVariant.fromId(prefs.getString(KEY_VARIANT, null))
        val opacity = prefs.getFloat(KEY_OPACITY, FloatingUiConfig.DEFAULT_OPACITY)
        val blurDp = prefs.getInt(KEY_BLUR_DP, FloatingUiConfig.DEFAULT_BLUR_DP)
        val style = FloatingUiSurfaceStyle.fromId(prefs.getString(KEY_SURFACE_STYLE, null))
        return FloatingUiConfig(
            variant = variant,
            opacity = opacity,
            blurRadiusDp = blurDp,
            surfaceStyle = style
        ).sanitized()
    }

    fun saveConfig(context: Context, config: FloatingUiConfig, commitSync: Boolean = false) {
        val safe = config.sanitized()
        val editor = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VARIANT, safe.variant.id)
            .putFloat(KEY_OPACITY, safe.opacity)
            .putInt(KEY_BLUR_DP, safe.blurRadiusDp)
            .putString(KEY_SURFACE_STYLE, safe.surfaceStyle.id)
        if (commitSync) {
            editor.commit()
        } else {
            editor.apply()
        }
    }
}
