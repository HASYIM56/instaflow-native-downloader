package com.instaflow.hasyim56.domain.validator

import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import java.net.InetAddress
import java.net.URI

data class ParsedYouTubeUrl(
    val normalizedUrl: String,
    val mediaType: MediaType,
    val videoId: String,
    val platform: MediaPlatform = MediaPlatform.YOUTUBE
)

object YouTubeUrlValidator {
    const val YOUTUBE_FOLDER_NAME = "Youtube"

    private val allowedHosts = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtu.be",
        "www.youtu.be",
        "youtube-nocookie.com",
        "www.youtube-nocookie.com"
    )

    private val videoIdRegex = Regex("^[A-Za-z0-9_-]{11}$")
    private val pathRegex = Regex("^/(shorts|live|embed|v)/([A-Za-z0-9_-]{11})/?$")
    private val shortHostRegex = Regex("^/([A-Za-z0-9_-]{11})/?$")
    private val ipLiteralRegex = Regex(
        "^(localhost|127\\.\\d+\\.\\d+\\.\\d+|10\\.\\d+\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+|169\\.254\\.\\d+\\.\\d+|172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+|\\[::1\\]|0\\.0\\.0\\.0)$",
        RegexOption.IGNORE_CASE
    )

    fun isYouTubeUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        val host = runCatching { URI(trimmed).host?.lowercase() }.getOrNull() ?: return false
        return host in allowedHosts
    }

    fun detectPlatform(rawUrl: String): MediaPlatform {
        return if (isYouTubeUrl(rawUrl)) MediaPlatform.YOUTUBE else MediaPlatform.INSTAGRAM
    }

    fun targetFolderFor(rawUrl: String): String? {
        return if (isYouTubeUrl(rawUrl)) YOUTUBE_FOLDER_NAME else null
    }

    fun validate(rawUrl: String): Result<ParsedYouTubeUrl> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Please enter a YouTube URL"))
        }
        if (trimmed.length > 2048) {
            return Result.failure(IllegalArgumentException("URL exceeds maximum length"))
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("Invalid URL syntax"))
        }

        if (!uri.userInfo.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("Embedded credentials are not permitted"))
        }

        val scheme = uri.scheme?.lowercase()
        if (scheme != "https") {
            return Result.failure(IllegalArgumentException("Only HTTPS YouTube URLs are allowed"))
        }

        val host = uri.host?.lowercase()
        if (host.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("URL must belong to an official YouTube domain"))
        }

        if (ipLiteralRegex.matches(host) || isDirectIpLiteral(host)) {
            return Result.failure(IllegalArgumentException("Direct IP literal hosts are blocked"))
        }

        if (host !in allowedHosts) {
            return Result.failure(IllegalArgumentException("URL must belong to an official YouTube domain"))
        }

        if (uri.port != -1 && uri.port != 443) {
            return Result.failure(IllegalArgumentException("Non-standard ports are not allowed"))
        }

        val path = uri.rawPath ?: ""
        if (path.contains("..")) {
            return Result.failure(IllegalArgumentException("Path traversal sequences are blocked"))
        }

        var isShorts = false
        val videoId = if (host == "youtu.be" || host == "www.youtu.be") {
            shortHostRegex.matchEntire(path)?.groupValues?.get(1)
        } else if (path == "/watch" || path == "/watch/") {
            extractQueryParam(uri.rawQuery, "v")?.takeIf { videoIdRegex.matches(it) }
        } else {
            val match = pathRegex.matchEntire(path)
            isShorts = match?.groupValues?.get(1)?.equals("shorts", ignoreCase = true) == true
            match?.groupValues?.get(2)
        }

        if (videoId.isNullOrEmpty() || !videoIdRegex.matches(videoId)) {
            return Result.failure(
                IllegalArgumentException("URL must reference a YouTube watch, Shorts, live, embed, or youtu.be video")
            )
        }

        val normalizedUrl = if (isShorts) {
            "https://www.youtube.com/shorts/$videoId"
        } else {
            "https://www.youtube.com/watch?v=$videoId"
        }
        val mediaType = if (isShorts) MediaType.REEL else MediaType.VIDEO

        return Result.success(
            ParsedYouTubeUrl(
                normalizedUrl = normalizedUrl,
                mediaType = mediaType,
                videoId = videoId,
                platform = MediaPlatform.YOUTUBE
            )
        )
    }

    private fun extractQueryParam(rawQuery: String?, key: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        return rawQuery.split('&')
            .asSequence()
            .map { it.split('=', limit = 2) }
            .firstOrNull { it.isNotEmpty() && it[0] == key }
            ?.getOrNull(1)
            ?.trim()
    }

    private fun isDirectIpLiteral(host: String): Boolean {
        val cleaned = host.removePrefix("[").removeSuffix("]")
        val looksLikeIp = cleaned.all { it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' || it in 'A'..'F' } &&
            (cleaned.contains(':') || cleaned.split('.').size == 4)
        if (!looksLikeIp) return false
        return runCatching { InetAddress.getByName(cleaned) }.isSuccess
    }
}
