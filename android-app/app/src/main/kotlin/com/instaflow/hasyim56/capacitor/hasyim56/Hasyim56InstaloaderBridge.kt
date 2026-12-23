package com.instaflow.hasyim56.capacitor.hasyim56

import android.content.Context
import com.chaquo.python.PyException
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File

/**
 * Isolated Chaquopy bridge adapter for the hasyim56_instaloader Python module.
 * Kept separate from Hasyim56ChaquopyRuntime so existing yt-dlp video downloads are unaffected.
 */
interface Hasyim56InstaloaderPythonBridge {
    val isStarted: Boolean
    fun ensureStarted(context: Context): Boolean
    fun callInstaloader(methodName: String, vararg args: Any?): String
}

object Hasyim56InstaloaderBridge : Hasyim56InstaloaderPythonBridge {
    const val PLUGIN_SIGNATURE = "hasyim56"
    const val PLUGIN_NAME = "Hasyim56Instaloader"
    const val ENGINE_ID = "hasyim56-instaloader-v1"
    const val DEFAULT_SUBFOLDER = "InstaFlow_Images"
    private const val PYTHON_MODULE = "hasyim56_instaloader.engine_instaloader"

    private val initLock = Any()

    override val isStarted: Boolean
        get() = Python.isStarted()

    override fun ensureStarted(context: Context): Boolean {
        if (Python.isStarted()) return true
        synchronized(initLock) {
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(context.applicationContext))
            }
            return Python.isStarted()
        }
    }

    override fun callInstaloader(methodName: String, vararg args: Any?): String {
        if (!Python.isStarted()) {
            throw IllegalStateException("Chaquopy Python runtime is not initialized ($PLUGIN_NAME)")
        }
        return try {
            val py = Python.getInstance()
            val module = py.getModule(PYTHON_MODULE)
            module.callAttr(methodName, *args).toString()
        } catch (pyEx: PyException) {
            throw IllegalStateException(
                "Instaloader execution error in $methodName ($PLUGIN_SIGNATURE): ${pyEx.message}",
                pyEx
            )
        }
    }

    fun resolveWorkDir(context: Context): File {
        return File(context.filesDir, "hasyim56_instaloader_work").apply {
            if (!exists()) mkdirs()
        }
    }

    fun resolveMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "jpg", "jpeg" -> "image/jpeg"
        "mp4" -> "video/mp4"
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        "m4a" -> "audio/mp4"
        "txt" -> "text/plain"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }

    fun isValidInstagramShortcodeUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("https://")) return false
        val regex = Regex("^https://(www\\.|m\\.)?(instagram\\.com|instagr\\.am)/(?:[A-Za-z0-9._]{1,30}/)?(p|reel|reels|tv)/[A-Za-z0-9_-]{4,64}/?(?:[?#].*)?$")
        return regex.matches(trimmed)
    }
}
