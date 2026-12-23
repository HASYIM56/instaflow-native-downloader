package com.instaflow.hasyim56.floating

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Result of checking or requesting SYSTEM_ALERT_WINDOW overlay permission.
 */
enum class OverlayPermissionStatus {
    GRANTED,
    DENIED,
    SETTINGS_UNAVAILABLE
}

/**
 * Abstraction for checking overlay draw capability in JVM unit tests.
 */
fun interface OverlayPermissionChecker {
    fun canDrawOverlays(): Boolean
}

/**
 * Manages explicit user authorization for Android's SYSTEM_ALERT_WINDOW overlay permission
 * via [Settings.ACTION_MANAGE_OVERLAY_PERMISSION].
 */
class OverlayPermissionManager(
    private val context: Context,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val permissionChecker: OverlayPermissionChecker = OverlayPermissionChecker {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }
) {
    fun canDrawOverlays(): Boolean {
        return runCatching { permissionChecker.canDrawOverlays() }.getOrDefault(false)
    }

    fun status(): OverlayPermissionStatus {
        return if (canDrawOverlays()) {
            OverlayPermissionStatus.GRANTED
        } else {
            OverlayPermissionStatus.DENIED
        }
    }

    internal fun resolvedOverlayPermissionAction(): String {
        return if (sdkInt >= Build.VERSION_CODES.M) {
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION
        } else {
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        }
    }

    internal fun resolvedOverlayPermissionUri(): String {
        return "package:${context.packageName}"
    }

    /**
     * Builds an Intent pointing directly to the app's "Display over other apps" settings screen.
     */
    fun buildManageOverlayPermissionIntent(): Intent {
        return Intent(resolvedOverlayPermissionAction()).apply {
            data = Uri.parse(resolvedOverlayPermissionUri())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Opens the overlay permission screen, falling back to app details settings if unavailable.
     */
    fun openOverlayPermissionSettings(): OverlayPermissionStatus {
        if (canDrawOverlays()) return OverlayPermissionStatus.GRANTED

        val primary = buildManageOverlayPermissionIntent()
        val openedPrimary = runCatching { context.startActivity(primary) }.isSuccess
        if (openedPrimary) return OverlayPermissionStatus.DENIED

        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val openedFallback = runCatching { context.startActivity(fallback) }.isSuccess
        return if (openedFallback) {
            OverlayPermissionStatus.DENIED
        } else {
            OverlayPermissionStatus.SETTINGS_UNAVAILABLE
        }
    }
}
