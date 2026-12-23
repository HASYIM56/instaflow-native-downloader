package com.instaflow.hasyim56.floating

import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialLinkDetectorTest {

    @Test
    fun `extracts and normalizes Instagram and YouTube links from shared text`() {
        var now = 1_000L
        val detector = SocialLinkDetector(dedupWindowMs = 10_000L, clock = { now })

        val igText = "Watch this reel! https://www.instagram.com/reel/C8xYzDemo01/?igsh=abc123). #cool"
        val igRes = detector.detectFromText(igText, LinkSource.SHARE_INTENT)
        assertTrue(igRes is LinkDetectionResult.Detected)
        val igLink = (igRes as LinkDetectionResult.Detected).link
        assertEquals(MediaPlatform.INSTAGRAM, igLink.platform)
        assertEquals(MediaType.REEL, igLink.mediaType)
        assertEquals("C8xYzDemo01", igLink.mediaId)
        assertEquals("https://www.instagram.com/reel/C8xYzDemo01/", igLink.normalizedUrl)
        assertFalse(igLink.isDirectMediaUrl)

        now += 100L
        val ytText = "Great video\nhttps://youtu.be/dQw4w9WgXcQ?t=42!"
        val ytRes = detector.detectFromText(ytText, LinkSource.CLIPBOARD)
        assertTrue(ytRes is LinkDetectionResult.Detected)
        val ytLink = (ytRes as LinkDetectionResult.Detected).link
        assertEquals(MediaPlatform.YOUTUBE, ytLink.platform)
        assertEquals(MediaType.VIDEO, ytLink.mediaType)
        assertEquals("dQw4w9WgXcQ", ytLink.mediaId)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", ytLink.normalizedUrl)
        assertFalse(ytLink.isDirectMediaUrl)

        now += 100L
        val shortRes = detector.detectFromText("https://www.youtube.com/shorts/shortID9876,", LinkSource.SHARE_INTENT)
        assertTrue(shortRes is LinkDetectionResult.Detected)
        assertEquals(MediaType.REEL, (shortRes as LinkDetectionResult.Detected).link.mediaType)
    }

    @Test
    fun `prevents duplicate detection inside window and allows after expiry`() {
        var now = 5_000L
        val detector = SocialLinkDetector(dedupWindowMs = 10_000L, clock = { now })

        val url = "https://www.instagram.com/reel/DedupTest01/"
        assertTrue(detector.detectFromText(url, LinkSource.SHARE_INTENT) is LinkDetectionResult.Detected)

        now += 4_000L
        val dup = detector.detectFromText("https://instagram.com/reel/DedupTest01/?utm=1", LinkSource.CLIPBOARD)
        assertTrue(dup is LinkDetectionResult.Duplicate)

        now += 10_000L
        assertTrue(detector.detectFromText(url, LinkSource.SHARE_INTENT) is LinkDetectionResult.Detected)
    }

    @Test
    fun `rejects insecure, spoofed, credentialed, ip literal, non-443, and traversal urls`() {
        val detector = SocialLinkDetector()
        val invalidInputs = listOf(
            "http://www.instagram.com/reel/C8xYzDemo01/",
            "https://instagram.com.evil.com/reel/C8xYzDemo01/",
            "https://youtube.com.evil.com/watch?v=dQw4w9WgXcQ",
            "https://user:pass@www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://127.0.0.1/watch?v=dQw4w9WgXcQ",
            "https://localhost/reel/C8xYzDemo01/",
            "https://www.youtube.com:8443/watch?v=dQw4w9WgXcQ",
            "https://www.instagram.com/reel/../../etc/passwd",
            "just plain text without any url"
        )
        invalidInputs.forEach { input ->
            val result = detector.detectFromText(input, LinkSource.SHARE_INTENT)
            assertTrue("Expected Invalid for $input but got $result", result is LinkDetectionResult.Invalid)
        }
        assertTrue(detector.detectFromText("   ", LinkSource.CLIPBOARD) is LinkDetectionResult.Empty)
    }

    @Test
    fun `isValidDirectMediaUrl strictly separates direct files from social page urls`() {
        assertTrue(SocialLinkDetector.isValidDirectMediaUrl("https://cdn.example.org/media/clip_1080p.mp4?sig=ok"))
        assertTrue(SocialLinkDetector.isValidDirectMediaUrl("https://media.example.org/audio/track.m4a"))
        assertTrue(SocialLinkDetector.isValidDirectMediaUrl("https://media.example.org/photos/photo.jpg"))

        assertFalse(SocialLinkDetector.isValidDirectMediaUrl("https://www.instagram.com/reel/C8xYzDemo01/"))
        assertFalse(SocialLinkDetector.isValidDirectMediaUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(SocialLinkDetector.isValidDirectMediaUrl("https://www.instagram.com/reel/C8xYzDemo01/video.mp4"))
        assertFalse(SocialLinkDetector.isValidDirectMediaUrl("http://cdn.example.org/media/clip.mp4"))
        assertFalse(SocialLinkDetector.isValidDirectMediaUrl("https://192.168.1.10/media/clip.mp4"))
        assertFalse(SocialLinkDetector.isValidDirectMediaUrl("https://user:pass@cdn.example.org/media/clip.mp4"))
        assertFalse(SocialLinkDetector.isValidDirectMediaUrl("https://cdn.example.org/../secret.mp4"))
        assertFalse(SocialLinkDetector.isValidDirectMediaUrl("https://cdn.example.org/page.html"))
    }
}
