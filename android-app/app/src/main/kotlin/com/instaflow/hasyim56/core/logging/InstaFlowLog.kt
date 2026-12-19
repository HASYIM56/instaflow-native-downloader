package com.instaflow.hasyim56.core.logging

import android.util.Log

/**
 * Safe wrapper around android.util.Log so production builds emit full Logcat diagnostics
 * while pure JVM unit tests (without mocked android.util.Log) do not throw RuntimeException.
 */
internal object InstaFlowLog {
    fun d(tag: String, message: String) {
        runCatching { Log.d(tag, message) }
    }

    fun i(tag: String, message: String) {
        runCatching { Log.i(tag, message) }
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        runCatching {
            if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
        }
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        runCatching {
            if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
        }
    }
}
