package com.instaflow.hasyim56.core.notification

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max

/**
 * Lightweight, HTTPS-only, memory-bounded thumbnail fetcher for RemoteViews notifications.
 * Never throws, never blocks past short timeouts, and caches up to 16 downsampled bitmaps.
 */
object NotificationThumbnailLoader {

    private const val MAX_CACHE_ITEMS = 16
    private const val MAX_BYTES = 2 * 1024 * 1024 // 2 MB strict cap
    private const val CONNECT_TIMEOUT_MS = 3_000
    private const val READ_TIMEOUT_MS = 4_000
    private const val TARGET_WIDTH_PX = 204
    private const val TARGET_HEIGHT_PX = 115

    private val cacheLock = Any()
    private val bitmapCache: LruCache<String, Bitmap> by lazy {
        object : LruCache<String, Bitmap>(MAX_CACHE_ITEMS) {
            override fun sizeOf(key: String, value: Bitmap): Int = 1
        }
    }

    fun getCached(url: String?): Bitmap? {
        val clean = normalizeHttpsUrl(url) ?: return null
        return runCatching {
            synchronized(cacheLock) {
                bitmapCache.get(clean)?.takeIf { !it.isRecycled }
            }
        }.getOrNull()
    }

    /**
     * Fetches and downsamples a remote HTTPS thumbnail synchronously (call only from Dispatchers.IO).
     */
    fun fetchBlocking(url: String?): Bitmap? {
        val clean = normalizeHttpsUrl(url) ?: return null
        getCached(clean)?.let { return it }

        val bytes = runCatching {
            val conn = (URL(clean).openConnection() as? HttpURLConnection) ?: return null
            conn.instanceFollowRedirects = true
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.requestMethod = "GET"
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            try {
                if (conn.responseCode !in 200..299) return null
                // Validate final redirected URL remains HTTPS
                val finalProtocol = conn.url?.protocol?.lowercase()
                if (finalProtocol != "https") return null
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                conn.inputStream.use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_BYTES) return null
                        out.write(buf, 0, read)
                    }
                }
                out.toByteArray()
            } finally {
                conn.disconnect()
            }
        }.getOrNull() ?: return null

        val decoded = decodeDownsampled(bytes, TARGET_WIDTH_PX, TARGET_HEIGHT_PX) ?: return null
        runCatching {
            synchronized(cacheLock) {
                bitmapCache.put(clean, decoded)
            }
        }
        return decoded
    }

    internal fun normalizeHttpsUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("https://", ignoreCase = true)) trimmed else null
    }

    private fun decodeDownsampled(bytes: ByteArray, reqW: Int, reqH: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            val halfW = bounds.outWidth / 2
            val halfH = bounds.outHeight / 2
            while ((halfW / sample) >= reqW && (halfH / sample) >= reqH) {
                sample *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = max(1, sample)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }.getOrNull()
    }
}
