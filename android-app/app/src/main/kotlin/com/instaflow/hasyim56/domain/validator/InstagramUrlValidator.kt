package com.instaflow.hasyim56.domain.validator

import com.instaflow.hasyim56.domain.model.MediaType
import java.net.URI

data class ParsedInstagramUrl(
    val normalizedUrl: String,
    val mediaType: MediaType,
    val postId: String
)

object InstagramUrlValidator {
    private val allowedHosts = setOf(
        "instagram.com",
        "www.instagram.com",
        "m.instagram.com",
        "instagr.am",
        "www.instagr.am"
    )

    private val pathRegex = Regex("^/(?:[A-Za-z0-9._]{1,30}/)?(p|reel|reels|tv)/([A-Za-z0-9_-]{4,64})/?$")

    fun validate(rawUrl: String): Result<ParsedInstagramUrl> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Please enter an Instagram URL"))
        }
        if (trimmed.length > 2048) {
            return Result.failure(IllegalArgumentException("URL exceeds maximum length"))
        }

        val uri = try {
            URI(trimmed)
        } catch (e: Exception) {
            return Result.failure(IllegalArgumentException("Invalid URL syntax"))
        }

        if (!uri.userInfo.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("Embedded credentials are not permitted"))
        }

        val scheme = uri.scheme?.lowercase()
        if (scheme != "https") {
            return Result.failure(IllegalArgumentException("Only HTTPS Instagram URLs are allowed"))
        }

        val host = uri.host?.lowercase()
        if (host.isNullOrEmpty() || host !in allowedHosts) {
            return Result.failure(IllegalArgumentException("URL must belong to an official Instagram domain"))
        }

        if (uri.port != -1 && uri.port != 443) {
            return Result.failure(IllegalArgumentException("Non-standard ports are not allowed"))
        }

        val path = uri.rawPath ?: ""
        val match = pathRegex.matchEntire(path)
            ?: return Result.failure(IllegalArgumentException("URL must reference a post, reel, or video"))

        val segment = match.groupValues[1].lowercase()
        val postId = match.groupValues[2]
        if (postId.contains("..")) {
            return Result.failure(IllegalArgumentException("Invalid post identifier"))
        }

        val mediaType = when (segment) {
            "p" -> MediaType.POST
            "reel", "reels" -> MediaType.REEL
            "tv" -> MediaType.VIDEO
            else -> return Result.failure(IllegalArgumentException("Unsupported Instagram content type"))
        }

        val canonicalSegment = if (segment == "reels") "reel" else segment
        return Result.success(
            ParsedInstagramUrl(
                normalizedUrl = "https://www.instagram.com/$canonicalSegment/$postId/",
                mediaType = mediaType,
                postId = postId
            )
        )
    }
}
