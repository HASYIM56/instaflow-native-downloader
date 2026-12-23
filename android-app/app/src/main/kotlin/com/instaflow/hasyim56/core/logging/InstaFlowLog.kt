package com.instaflow.hasyim56.core.logging

import android.util.Log

/**
 * Safe wrapper around android.util.Log so production builds emit full Logcat diagnostics
 * while pure JVM unit tests (without mocked android.util.Log) do not throw RuntimeException.
 */
internal object InstaFlowLog {
    private val SECRET_HEADER_RE = Regex("(?i)(cookie|set-cookie|authorization)\\s*[:=]\\s*[^\\r\\n;]+")
    private val SECRET_PARAM_RE = Regex("(?i)\\b(sessionid|csrftoken|ds_user_id|mid|ig_did|rur|token|access_token|password|api_key|apikey)=([^&\\s;\"']+)")
    private val BEARER_RE = Regex("(?i)\\bBearer\\s+[A-Za-z0-9._\\-+/=]+")
    private val GITHUB_TOKEN_RE = Regex("\\b(?:gh[pousr]_[A-Za-z0-9_]{16,}|github_pat_[A-Za-z0-9_]{20,})\\b")

    internal fun redact(raw: String): String {
        if (raw.isEmpty()) return raw
        var out = SECRET_HEADER_RE.replace(raw, "$1=[REDACTED]")
        out = SECRET_PARAM_RE.replace(out, "$1=[REDACTED]")
        out = BEARER_RE.replace(out, "Bearer [REDACTED]")
        out = GITHUB_TOKEN_RE.replace(out, "[REDACTED_TOKEN]")
        return out
    }

    fun d(tag: String, message: String) {
        runCatching { Log.d(tag, redact(message)) }
    }

    fun i(tag: String, message: String) {
        runCatching { Log.i(tag, redact(message)) }
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        runCatching {
            val safe = redact(message)
            if (throwable != null) Log.w(tag, safe, throwable) else Log.w(tag, safe)
        }
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        runCatching {
            val safe = redact(message)
            if (throwable != null) Log.e(tag, safe, throwable) else Log.e(tag, safe)
        }
    }
}
