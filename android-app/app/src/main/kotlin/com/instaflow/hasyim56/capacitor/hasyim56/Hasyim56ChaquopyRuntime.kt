package com.instaflow.hasyim56.capacitor.hasyim56

import android.content.Context
import com.chaquo.python.PyException
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File

interface Hasyim56ProgressCallback {
    fun onProgress(payloadJson: String)
}

interface Hasyim56PythonBridge {
    val isStarted: Boolean
    fun ensureStarted(context: Context): Boolean
    fun callEngine(methodName: String, vararg args: Any?): String
}

object Hasyim56ChaquopyRuntime : Hasyim56PythonBridge {
    const val PLUGIN_SIGNATURE = "hasyim56"
    const val PLUGIN_NAME = "Hasyim56YtDlp"
    private const val PYTHON_MODULE = "hasyim56_ytdlp.engine_hasyim56"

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

    override fun callEngine(methodName: String, vararg args: Any?): String {
        if (!Python.isStarted()) {
            throw IllegalStateException("Chaquopy Python runtime is not initialized ($PLUGIN_SIGNATURE)")
        }
        return try {
            val py = Python.getInstance()
            val module = py.getModule(PYTHON_MODULE)
            val result = module.callAttr(methodName, *args)
            result.toString()
        } catch (pyEx: PyException) {
            throw IllegalStateException(
                "Python execution error in $methodName ($PLUGIN_SIGNATURE): ${pyEx.message}",
                pyEx
            )
        }
    }

    fun resolveOptionalFfmpegPath(context: Context): String? {
        val nativeFfmpeg = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (nativeFfmpeg.isFile && nativeFfmpeg.canExecute()) {
            return nativeFfmpeg.absolutePath
        }
        val localFfmpeg = File(context.filesDir, "hasyim56_bin/ffmpeg")
        if (localFfmpeg.isFile && localFfmpeg.canExecute()) {
            return localFfmpeg.absolutePath
        }
        return null
    }

    fun resolveWorkDir(context: Context): File {
        val primary = File(context.filesDir, "hasyim56_ytdlp_work")
        if ((primary.isDirectory || primary.mkdirs()) && primary.canWrite()) {
            return primary
        }
        val fallback = File(context.cacheDir ?: context.filesDir, "hasyim56_ytdlp_work")
        if (!fallback.exists()) {
            fallback.mkdirs()
        }
        return fallback
    }
}
