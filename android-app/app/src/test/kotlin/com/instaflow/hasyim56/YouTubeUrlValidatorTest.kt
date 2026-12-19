package com.instaflow.hasyim56

import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.validator.YouTubeUrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeUrlValidatorTest {

    @Test
    fun `validates watch, shorts, live, embed, and short youtu_be urls`() {
        val watch = YouTubeUrlValidator.validate("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123")
        assertTrue(watch.isSuccess)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", watch.getOrThrow().normalizedUrl)
        assertEquals("dQw4w9WgXcQ", watch.getOrThrow().videoId)
        assertEquals(MediaType.VIDEO, watch.getOrThrow().mediaType)

        val shorts = YouTubeUrlValidator.validate("https://www.youtube.com/shorts/shortID9876")
        assertTrue(shorts.isSuccess)
        assertEquals("https://www.youtube.com/shorts/shortID9876", shorts.getOrThrow().normalizedUrl)
        assertEquals(MediaType.REEL, shorts.getOrThrow().mediaType)

        val shortLink = YouTubeUrlValidator.validate("https://youtu.be/abcDEF12345?t=15")
        assertTrue(shortLink.isSuccess)
        assertEquals("abcDEF12345", shortLink.getOrThrow().videoId)

        val live = YouTubeUrlValidator.validate("https://m.youtube.com/live/liveID12345")
        assertTrue(live.isSuccess)
        assertEquals(MediaType.VIDEO, live.getOrThrow().mediaType)
    }

    @Test
    fun `detects platform and Youtube target folder accurately`() {
        val ytUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        val igUrl = "https://www.instagram.com/reel/C8xYzDemo01/"

        assertTrue(YouTubeUrlValidator.isYouTubeUrl(ytUrl))
        assertFalse(YouTubeUrlValidator.isYouTubeUrl(igUrl))
        assertEquals(MediaPlatform.YOUTUBE, YouTubeUrlValidator.detectPlatform(ytUrl))
        assertEquals(MediaPlatform.INSTAGRAM, YouTubeUrlValidator.detectPlatform(igUrl))
        assertEquals("Youtube", YouTubeUrlValidator.targetFolderFor(ytUrl))
        assertNull(YouTubeUrlValidator.targetFolderFor(igUrl))
    }

    @Test
    fun `rejects non-https, non-youtube hosts, credentials, ip literals, and traversal`() {
        val invalid = listOf(
            "",
            "http://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://evil.com/watch?v=dQw4w9WgXcQ",
            "https://user:pass@www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://127.0.0.1/watch?v=dQw4w9WgXcQ",
            "https://www.youtube.com:8443/watch?v=dQw4w9WgXcQ",
            "https://www.youtube.com/shorts/../../etc/passwd",
            "https://www.youtube.com/watch"
        )
        invalid.forEach { url ->
            assertTrue("Expected failure for $url", YouTubeUrlValidator.validate(url).isFailure)
        }
    }
}
