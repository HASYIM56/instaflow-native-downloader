package com.instaflow.hasyim56

import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.validator.FacebookUrlValidator
import com.instaflow.hasyim56.domain.validator.TikTokUrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FacebookUrlValidatorTest {

    @Test
    fun `validates watch, live, reel, share, video php, story, groups, embed, and fb watch urls`() {
        val watch = FacebookUrlValidator.validate(
            "https://www.facebook.com/watch/?v=10153231379946729&fbclid=ABC123&mibextid=XYZ"
        )
        assertTrue(watch.isSuccess)
        assertEquals("https://www.facebook.com/watch/?v=10153231379946729", watch.getOrThrow().normalizedUrl)
        assertEquals("10153231379946729", watch.getOrThrow().videoId)
        assertEquals(MediaType.VIDEO, watch.getOrThrow().mediaType)
        assertFalse(watch.getOrThrow().isShortLink)

        val live = FacebookUrlValidator.validate("https://m.facebook.com/watch/live/?v=10153231379946729")
        assertTrue(live.isSuccess)
        assertEquals("https://www.facebook.com/watch/live/?v=10153231379946729", live.getOrThrow().normalizedUrl)

        val reel = FacebookUrlValidator.validate("https://www.facebook.com/reel/987654321012345?s=single_unit")
        assertTrue(reel.isSuccess)
        assertEquals("https://www.facebook.com/reel/987654321012345", reel.getOrThrow().normalizedUrl)
        assertEquals(MediaType.REEL, reel.getOrThrow().mediaType)

        val shareV = FacebookUrlValidator.validate("https://www.facebook.com/share/v/1AbCdEfGhI/")
        assertTrue(shareV.isSuccess)
        assertEquals(MediaType.VIDEO, shareV.getOrThrow().mediaType)
        assertTrue(shareV.getOrThrow().isShortLink)

        val shareR = FacebookUrlValidator.validate("https://www.facebook.com/share/r/1ZyXwVuTsR/")
        assertTrue(shareR.isSuccess)
        assertEquals(MediaType.REEL, shareR.getOrThrow().mediaType)
        assertTrue(shareR.getOrThrow().isShortLink)

        val shareGeneric = FacebookUrlValidator.validate("https://www.facebook.com/share/1ShareCode/")
        assertTrue(shareGeneric.isSuccess)
        assertTrue(shareGeneric.getOrThrow().isShortLink)

        val userVideo = FacebookUrlValidator.validate("https://www.facebook.com/MetaDevelopers/videos/10153231379946729/")
        assertTrue(userVideo.isSuccess)
        assertEquals("10153231379946729", userVideo.getOrThrow().videoId)

        val videoPhp = FacebookUrlValidator.validate("https://mbasic.facebook.com/video.php?v=10153231379946729")
        assertTrue(videoPhp.isSuccess)
        assertEquals("https://www.facebook.com/watch/?v=10153231379946729", videoPhp.getOrThrow().normalizedUrl)

        val storyPhp = FacebookUrlValidator.validate("https://web.facebook.com/story.php?story_fbid=10153231379946729&id=19292868552")
        assertTrue(storyPhp.isSuccess)
        assertEquals("10153231379946729", storyPhp.getOrThrow().videoId)

        val groupPost = FacebookUrlValidator.validate("https://www.facebook.com/groups/kotlinid/posts/123456789012345/")
        assertTrue(groupPost.isSuccess)
        assertEquals("123456789012345", groupPost.getOrThrow().videoId)

        val embed = FacebookUrlValidator.validate(
            "https://www.facebook.com/plugins/video.php?href=https%3A%2F%2Fwww.facebook.com%2Fwatch%2F%3Fv%3D10153231379946729"
        )
        assertTrue(embed.isSuccess)
        assertEquals("https://www.facebook.com/watch/?v=10153231379946729", embed.getOrThrow().normalizedUrl)

        val fbWatch = FacebookUrlValidator.validate("https://fb.watch/abc123XYZ/?mibextid=fbwatch")
        assertTrue(fbWatch.isSuccess)
        assertEquals("https://fb.watch/abc123XYZ/", fbWatch.getOrThrow().normalizedUrl)
        assertEquals("abc123XYZ", fbWatch.getOrThrow().videoId)
        assertTrue(fbWatch.getOrThrow().isShortLink)
    }

    @Test
    fun `detects platform and target folder without breaking existing platforms`() {
        val fbUrl = "https://fb.watch/abc123XYZ/"
        val ttUrl = "https://vt.tiktok.com/ZSNxYz123/"
        val ytUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        val igUrl = "https://www.instagram.com/reel/C8xYzDemo01/"

        assertTrue(FacebookUrlValidator.isFacebookUrl(fbUrl))
        assertFalse(FacebookUrlValidator.isFacebookUrl(ttUrl))
        assertFalse(FacebookUrlValidator.isFacebookUrl(ytUrl))
        assertFalse(FacebookUrlValidator.isFacebookUrl(igUrl))

        assertEquals(MediaPlatform.FACEBOOK, TikTokUrlValidator.detectPlatform(fbUrl))
        assertEquals(MediaPlatform.TIKTOK, TikTokUrlValidator.detectPlatform(ttUrl))
        assertEquals(MediaPlatform.YOUTUBE, TikTokUrlValidator.detectPlatform(ytUrl))
        assertEquals(MediaPlatform.INSTAGRAM, TikTokUrlValidator.detectPlatform(igUrl))

        assertEquals("Facebook", TikTokUrlValidator.targetFolderFor(fbUrl))
        assertEquals("TikTok", TikTokUrlValidator.targetFolderFor(ttUrl))
        assertEquals("Youtube", TikTokUrlValidator.targetFolderFor(ytUrl))
        assertNull(TikTokUrlValidator.targetFolderFor(igUrl))
    }

    @Test
    fun `rejects invalid, non-https, spoofed, redirector, credentialed, ip, port, and traversal urls`() {
        val invalid = listOf(
            "",
            "http://www.facebook.com/watch/?v=10153231379946729",
            "https://facebook.com.evil.com/watch/?v=10153231379946729",
            "https://l.facebook.com/l.php?u=https://evil.com",
            "https://user:pass@www.facebook.com/watch/?v=10153231379946729",
            "https://127.0.0.1/watch/?v=10153231379946729",
            "https://www.facebook.com:8443/watch/?v=10153231379946729",
            "https://www.facebook.com/user/videos/../../etc/passwd",
            "https://www.facebook.com/MetaDevelopers",
            "https://www.facebook.com/watch/",
            "https://www.facebook.com/watch/?v=abc",
            "https://www.facebook.com/plugins/video.php?href=https%3A%2F%2Fevil.com%2Fwatch%2F%3Fv%3D12345",
            "https://fb.watch/",
            "https://www.facebook.com/"
        )
        invalid.forEach { url ->
            assertTrue("Expected failure for $url", FacebookUrlValidator.validate(url).isFailure)
        }
    }
}
