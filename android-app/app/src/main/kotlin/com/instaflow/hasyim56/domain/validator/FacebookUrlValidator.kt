package com.instaflow.hasyim56.domain.validator

import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder

data class ParsedFacebookUrl(
    val normalizedUrl: String,
    val mediaType: MediaType,
    val videoId: String,
    val platform: MediaPlatform = MediaPlatform.FACEBOOK,
    val isShortLink: Boolean = false
)

object FacebookUrlValidator {
    const val FACEBOOK_FOLDER_NAME = "Facebook"

    private val allowedHosts = setOf(
        "facebook.com",
        "www.facebook.com",
        "m.facebook.com",
        "mbasic.facebook.com",
        "web.facebook.com",
        "mobile.facebook.com",
        "touch.facebook.com",
        "fb.watch",
        "www.fb.watch",
        "fb.com",
        "www.fb.com"
    )

    private val shortHosts = setOf("fb.watch", "www.fb.watch")

    private val fbWatchCodeRegex = Regex("^/([A-Za-z0-9_-]{4,64})/?$")
    private val reelRegex = Regex("^/(?:reel|reels)/([A-Za-z0-9_-]{4,64})/?$", RegexOption.IGNORE_CASE)
    private val shareRegex = Regex("^/share/(?:(v|r)/)?([A-Za-z0-9_-]{4,64})/?$", RegexOption.IGNORE_CASE)
    private val directVideosRegex = Regex("^/videos/(\\d{4,32})/?$", RegexOption.IGNORE_CASE)
    private val userVideosRegex = Regex(
        "^/([A-Za-z0-9._-]{1,100})/videos/(?:[A-Za-z0-9._%-]+/)?(\\d{4,32})/?$",
        RegexOption.IGNORE_CASE
    )
    private val groupPostRegex = Regex(
        "^/groups/([A-Za-z0-9._-]{1,100})/(?:posts|permalink|videos)/(\\d{4,32})/?$",
        RegexOption.IGNORE_CASE
    )
    private val numericIdRegex = Regex("^\\d{4,32}$")
    private val safeIdRegex = Regex("^[A-Za-z0-9._-]{1,64}$")
    private val reservedSegments = setOf("share", "watch", "reel", "reels", "plugins", "login", "groups")

    private val ipLiteralRegex = Regex(
        "^(localhost|127\\.\\d+\\.\\d+\\.\\d+|10\\.\\d+\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+|169\\.254\\.\\d+\\.\\d+|172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+|\\[::1\\]|0\\.0\\.0\\.0)$",
        RegexOption.IGNORE_CASE
    )

    fun isFacebookUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        val host = runCatching { URI(trimmed).host?.lowercase() }.getOrNull() ?: return false
        return host in allowedHosts
    }

    fun validate(rawUrl: String, depth: Int = 0): Result<ParsedFacebookUrl> {
        if (depth > 2) {
            return Result.failure(IllegalArgumentException("Kedalaman tautan embed Facebook melebihi batas"))
        }

        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("URL Facebook tidak boleh kosong"))
        }
        if (trimmed.length > 2048) {
            return Result.failure(IllegalArgumentException("URL melebihi batas panjang maksimum"))
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("Format URL Facebook tidak valid"))
        }

        if (!uri.userInfo.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("Kredensial tertanam dalam URL tidak diizinkan"))
        }

        val scheme = uri.scheme?.lowercase()
        if (scheme != "https") {
            return Result.failure(IllegalArgumentException("Hanya URL Facebook HTTPS yang diizinkan"))
        }

        val host = uri.host?.lowercase()
        if (host.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("URL harus berasal dari domain resmi Facebook"))
        }

        if (ipLiteralRegex.matches(host) || isDirectIpLiteral(host)) {
            return Result.failure(IllegalArgumentException("Alamat IP langsung tidak diizinkan"))
        }

        if (host !in allowedHosts) {
            return Result.failure(IllegalArgumentException("URL harus berasal dari domain resmi Facebook"))
        }

        if (uri.port != -1 && uri.port != 443) {
            return Result.failure(IllegalArgumentException("Port non-standar tidak diizinkan"))
        }

        val path = uri.rawPath ?: ""
        if (path.contains("..")) {
            return Result.failure(IllegalArgumentException("Urutan path traversal tidak diizinkan"))
        }

        val queryParams = parseQueryParams(uri.rawQuery)

        if (host in shortHosts) {
            val match = fbWatchCodeRegex.matchEntire(path)
                ?: return Result.failure(IllegalArgumentException("Format tautan pendek fb.watch tidak valid"))
            val code = match.groupValues[1]
            return Result.success(
                ParsedFacebookUrl(
                    normalizedUrl = "https://fb.watch/$code/",
                    mediaType = MediaType.VIDEO,
                    videoId = code,
                    platform = MediaPlatform.FACEBOOK,
                    isShortLink = true
                )
            )
        }

        val lowerPath = path.lowercase()

        if (lowerPath == "/plugins/video.php" || lowerPath == "/plugins/video.php/") {
            val href = queryParams["href"]?.trim().orEmpty()
            if (href.isNotEmpty()) {
                return validate(href, depth = depth + 1)
            }
            return Result.failure(IllegalArgumentException("Parameter href pada URL embed Facebook tidak ditemukan"))
        }

        if (lowerPath in setOf("/watch", "/watch/", "/watch/live", "/watch/live/")) {
            val vid = queryParams["v"]?.trim().orEmpty()
            if (numericIdRegex.matches(vid)) {
                val normalized = if (lowerPath.contains("/live")) {
                    "https://www.facebook.com/watch/live/?v=$vid"
                } else {
                    "https://www.facebook.com/watch/?v=$vid"
                }
                return Result.success(
                    ParsedFacebookUrl(
                        normalizedUrl = normalized,
                        mediaType = MediaType.VIDEO,
                        videoId = vid,
                        platform = MediaPlatform.FACEBOOK
                    )
                )
            }
            return Result.failure(IllegalArgumentException("Parameter video ID (?v=) pada Facebook Watch tidak valid"))
        }

        if (lowerPath in setOf("/video.php", "/video/video.php")) {
            val vid = queryParams["v"]?.trim().orEmpty()
            if (numericIdRegex.matches(vid)) {
                return Result.success(
                    ParsedFacebookUrl(
                        normalizedUrl = "https://www.facebook.com/watch/?v=$vid",
                        mediaType = MediaType.VIDEO,
                        videoId = vid,
                        platform = MediaPlatform.FACEBOOK
                    )
                )
            }
            return Result.failure(IllegalArgumentException("Parameter video ID (?v=) pada video.php Facebook tidak valid"))
        }

        if (lowerPath in setOf("/story.php", "/permalink.php")) {
            val storyId = queryParams["story_fbid"]?.trim().orEmpty()
            val ownerId = queryParams["id"]?.trim().orEmpty()
            if (numericIdRegex.matches(storyId)) {
                val normalized = if (safeIdRegex.matches(ownerId)) {
                    "https://www.facebook.com$lowerPath?story_fbid=$storyId&id=$ownerId"
                } else {
                    "https://www.facebook.com/watch/?v=$storyId"
                }
                return Result.success(
                    ParsedFacebookUrl(
                        normalizedUrl = normalized,
                        mediaType = MediaType.VIDEO,
                        videoId = storyId,
                        platform = MediaPlatform.FACEBOOK
                    )
                )
            }
            return Result.failure(IllegalArgumentException("Parameter story_fbid pada tautan Facebook tidak valid"))
        }

        reelRegex.matchEntire(path)?.let { match ->
            val rid = match.groupValues[1]
            return Result.success(
                ParsedFacebookUrl(
                    normalizedUrl = "https://www.facebook.com/reel/$rid",
                    mediaType = MediaType.REEL,
                    videoId = rid,
                    platform = MediaPlatform.FACEBOOK
                )
            )
        }

        shareRegex.matchEntire(path)?.let { match ->
            val kind = match.groupValues[1].lowercase()
            val code = match.groupValues[2]
            return when (kind) {
                "r" -> Result.success(
                    ParsedFacebookUrl(
                        normalizedUrl = "https://www.facebook.com/share/r/$code/",
                        mediaType = MediaType.REEL,
                        videoId = code,
                        platform = MediaPlatform.FACEBOOK,
                        isShortLink = true
                    )
                )
                "v" -> Result.success(
                    ParsedFacebookUrl(
                        normalizedUrl = "https://www.facebook.com/share/v/$code/",
                        mediaType = MediaType.VIDEO,
                        videoId = code,
                        platform = MediaPlatform.FACEBOOK,
                        isShortLink = true
                    )
                )
                else -> Result.success(
                    ParsedFacebookUrl(
                        normalizedUrl = "https://www.facebook.com/share/$code/",
                        mediaType = MediaType.VIDEO,
                        videoId = code,
                        platform = MediaPlatform.FACEBOOK,
                        isShortLink = true
                    )
                )
            }
        }

        directVideosRegex.matchEntire(path)?.let { match ->
            val vid = match.groupValues[1]
            return Result.success(
                ParsedFacebookUrl(
                    normalizedUrl = "https://www.facebook.com/videos/$vid/",
                    mediaType = MediaType.VIDEO,
                    videoId = vid,
                    platform = MediaPlatform.FACEBOOK
                )
            )
        }

        groupPostRegex.matchEntire(path)?.let { match ->
            val gid = match.groupValues[1]
            val pid = match.groupValues[2]
            return Result.success(
                ParsedFacebookUrl(
                    normalizedUrl = "https://www.facebook.com/groups/$gid/posts/$pid/",
                    mediaType = MediaType.VIDEO,
                    videoId = pid,
                    platform = MediaPlatform.FACEBOOK
                )
            )
        }

        userVideosRegex.matchEntire(path)?.let { match ->
            val user = match.groupValues[1]
            val vid = match.groupValues[2]
            if (user.lowercase() !in reservedSegments) {
                return Result.success(
                    ParsedFacebookUrl(
                        normalizedUrl = "https://www.facebook.com/$user/videos/$vid/",
                        mediaType = MediaType.VIDEO,
                        videoId = vid,
                        platform = MediaPlatform.FACEBOOK
                    )
                )
            }
        }

        return Result.failure(
            IllegalArgumentException("URL harus mengarah ke video, Watch, Reel, share, atau fb.watch Facebook publik")
        )
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val rawVal = if (idx >= 0) pair.substring(idx + 1) else ""
            val decodedKey = runCatching { URLDecoder.decode(key, "UTF-8") }.getOrDefault(key)
            val decodedVal = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
            if (decodedKey.isNotEmpty() && !out.containsKey(decodedKey)) {
                out[decodedKey] = decodedVal
            }
        }
        return out
    }

    private fun isDirectIpLiteral(host: String): Boolean {
        val cleaned = host.removePrefix("[").removeSuffix("]")
        val looksLikeIp = cleaned.all { it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' || it in 'A'..'F' } &&
            (cleaned.contains(':') || cleaned.split('.').size == 4)
        if (!looksLikeIp) return false
        return runCatching { InetAddress.getByName(cleaned) }.isSuccess
    }
}
