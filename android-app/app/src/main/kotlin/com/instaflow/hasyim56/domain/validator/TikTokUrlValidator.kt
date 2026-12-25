package com.instaflow.hasyim56.domain.validator

import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import java.net.InetAddress
import java.net.URI

data class ParsedTikTokUrl(
    val normalizedUrl: String,
    val mediaType: MediaType,
    val videoId: String,
    val platform: MediaPlatform = MediaPlatform.TIKTOK,
    val isShortLink: Boolean = false
)

object TikTokUrlValidator {
    const val TIKTOK_FOLDER_NAME = "TikTok"

    private val allowedHosts = setOf(
        "tiktok.com",
        "www.tiktok.com",
        "m.tiktok.com",
        "vm.tiktok.com",
        "vt.tiktok.com",
        "v.tiktok.com"
    )

    private val shortHosts = setOf("vm.tiktok.com", "vt.tiktok.com", "v.tiktok.com")

    private val userVideoRegex = Regex("^/@([A-Za-z0-9._-]{1,64})/video/(\\d{5,25})/?$")
    private val userPhotoRegex = Regex("^/@([A-Za-z0-9._-]{1,64})/photo/(\\d{5,25})/?$")
    private val legacyVRegex = Regex("^/v/(\\d{5,25})(?:\\.html)?/?$")
    private val directVideoRegex = Regex("^/video/(\\d{5,25})/?$")
    private val embedRegex = Regex("^/embed/(?:v2/)?(\\d{5,25})/?$")
    private val shareTRegex = Regex("^/t/([A-Za-z0-9_-]{4,32})/?$")
    private val shortCodeRegex = Regex("^/([A-Za-z0-9_-]{4,32})/?$")
    private val ipLiteralRegex = Regex(
        "^(localhost|127\\.\\d+\\.\\d+\\.\\d+|10\\.\\d+\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+|169\\.254\\.\\d+\\.\\d+|172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+|\\[::1\\]|0\\.0\\.0\\.0)$",
        RegexOption.IGNORE_CASE
    )

    fun isTikTokUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        val host = runCatching { URI(trimmed).host?.lowercase() }.getOrNull() ?: return false
        return host in allowedHosts
    }

    fun detectPlatform(rawUrl: String): MediaPlatform {
        return when {
            isTikTokUrl(rawUrl) -> MediaPlatform.TIKTOK
            FacebookUrlValidator.isFacebookUrl(rawUrl) -> MediaPlatform.FACEBOOK
            YouTubeUrlValidator.isYouTubeUrl(rawUrl) -> MediaPlatform.YOUTUBE
            else -> MediaPlatform.INSTAGRAM
        }
    }

    fun targetFolderFor(rawUrl: String): String? {
        return when {
            isTikTokUrl(rawUrl) -> TIKTOK_FOLDER_NAME
            FacebookUrlValidator.isFacebookUrl(rawUrl) -> FacebookUrlValidator.FACEBOOK_FOLDER_NAME
            YouTubeUrlValidator.isYouTubeUrl(rawUrl) -> YouTubeUrlValidator.YOUTUBE_FOLDER_NAME
            else -> null
        }
    }

    fun validate(rawUrl: String): Result<ParsedTikTokUrl> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("URL TikTok tidak boleh kosong"))
        }
        if (trimmed.length > 2048) {
            return Result.failure(IllegalArgumentException("URL melebihi batas panjang maksimum"))
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("Format URL TikTok tidak valid"))
        }

        if (!uri.userInfo.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("Kredensial tertanam dalam URL tidak diizinkan"))
        }

        val scheme = uri.scheme?.lowercase()
        if (scheme != "https") {
            return Result.failure(IllegalArgumentException("Hanya URL TikTok HTTPS yang diizinkan"))
        }

        val host = uri.host?.lowercase()
        if (host.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("URL harus berasal dari domain resmi TikTok"))
        }

        if (ipLiteralRegex.matches(host) || isDirectIpLiteral(host)) {
            return Result.failure(IllegalArgumentException("Alamat IP langsung tidak diizinkan"))
        }

        if (host !in allowedHosts) {
            return Result.failure(IllegalArgumentException("URL harus berasal dari domain resmi TikTok"))
        }

        if (uri.port != -1 && uri.port != 443) {
            return Result.failure(IllegalArgumentException("Port non-standar tidak diizinkan"))
        }

        val path = uri.rawPath ?: ""
        if (path.contains("..")) {
            return Result.failure(IllegalArgumentException("Urutan path traversal tidak diizinkan"))
        }

        if (host in shortHosts) {
            val shortMatch = shortCodeRegex.matchEntire(path)
                ?: return Result.failure(IllegalArgumentException("Format tautan pendek TikTok tidak valid"))
            val code = shortMatch.groupValues[1]
            return Result.success(
                ParsedTikTokUrl(
                    normalizedUrl = "https://$host/$code/",
                    mediaType = MediaType.VIDEO,
                    videoId = code,
                    platform = MediaPlatform.TIKTOK,
                    isShortLink = true
                )
            )
        }

        userVideoRegex.matchEntire(path)?.let { match ->
            val user = match.groupValues[1]
            val vid = match.groupValues[2]
            return Result.success(
                ParsedTikTokUrl(
                    normalizedUrl = "https://www.tiktok.com/@$user/video/$vid",
                    mediaType = MediaType.VIDEO,
                    videoId = vid,
                    platform = MediaPlatform.TIKTOK
                )
            )
        }

        userPhotoRegex.matchEntire(path)?.let { match ->
            val user = match.groupValues[1]
            val pid = match.groupValues[2]
            return Result.success(
                ParsedTikTokUrl(
                    normalizedUrl = "https://www.tiktok.com/@$user/photo/$pid",
                    mediaType = MediaType.POST,
                    videoId = pid,
                    platform = MediaPlatform.TIKTOK
                )
            )
        }

        legacyVRegex.matchEntire(path)?.let { match ->
            val vid = match.groupValues[1]
            return Result.success(
                ParsedTikTokUrl(
                    normalizedUrl = "https://www.tiktok.com/video/$vid",
                    mediaType = MediaType.VIDEO,
                    videoId = vid,
                    platform = MediaPlatform.TIKTOK
                )
            )
        }

        directVideoRegex.matchEntire(path)?.let { match ->
            val vid = match.groupValues[1]
            return Result.success(
                ParsedTikTokUrl(
                    normalizedUrl = "https://www.tiktok.com/video/$vid",
                    mediaType = MediaType.VIDEO,
                    videoId = vid,
                    platform = MediaPlatform.TIKTOK
                )
            )
        }

        embedRegex.matchEntire(path)?.let { match ->
            val vid = match.groupValues[1]
            return Result.success(
                ParsedTikTokUrl(
                    normalizedUrl = "https://www.tiktok.com/embed/v2/$vid",
                    mediaType = MediaType.VIDEO,
                    videoId = vid,
                    platform = MediaPlatform.TIKTOK
                )
            )
        }

        shareTRegex.matchEntire(path)?.let { match ->
            val code = match.groupValues[1]
            return Result.success(
                ParsedTikTokUrl(
                    normalizedUrl = "https://www.tiktok.com/t/$code/",
                    mediaType = MediaType.VIDEO,
                    videoId = code,
                    platform = MediaPlatform.TIKTOK,
                    isShortLink = true
                )
            )
        }

        return Result.failure(
            IllegalArgumentException("URL harus mengarah ke video, photo, embed, atau tautan pendek TikTok publik")
        )
    }

    private fun isDirectIpLiteral(host: String): Boolean {
        val cleaned = host.removePrefix("[").removeSuffix("]")
        val looksLikeIp = cleaned.all { it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' || it in 'A'..'F' } &&
            (cleaned.contains(':') || cleaned.split('.').size == 4)
        if (!looksLikeIp) return false
        return runCatching { InetAddress.getByName(cleaned) }.isSuccess
    }
}
