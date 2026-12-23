package com.instaflow.hasyim56

import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.validator.TikTokUrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokUrlValidatorTest {

    @Test
    fun `validates standard video, photo, legacy v, embed, and short tiktok urls`() {
        val video = TikTokUrlValidator.validate(
            "https://www.tiktok.com/@creator/video/7106594312292453675?is_from_webapp=1"
        )
        assertTrue(video.isSuccess)
        assertEquals(
            "https://www.tiktok.com/@creator/video/7106594312292453675",
            video.getOrThrow().normalizedUrl
        )
        assertEquals("7106594312292453675", video.getOrThrow().videoId)
        assertEquals(MediaType.VIDEO, video.getOrThrow().mediaType)
        assertFalse(video.getOrThrow().isShortLink)

        val photo = TikTokUrlValidator.validate("https://www.tiktok.com/@creator/photo/7200000000000000001")
        assertTrue(photo.isSuccess)
        assertEquals(MediaType.POST, photo.getOrThrow().mediaType)

        val legacyV = TikTokUrlValidator.validate("https://m.tiktok.com/v/7106594312292453675.html")
        assertTrue(legacyV.isSuccess)
        assertEquals("7106594312292453675", legacyV.getOrThrow().videoId)

        val embed = TikTokUrlValidator.validate("https://www.tiktok.com/embed/v2/7106594312292453675")
        assertTrue(embed.isSuccess)
        assertEquals("7106594312292453675", embed.getOrThrow().videoId)

        val shortVm = TikTokUrlValidator.validate("https://vm.tiktok.com/ZM8AbCdEf/")
        assertTrue(shortVm.isSuccess)
        assertTrue(shortVm.getOrThrow().isShortLink)
        assertEquals("ZM8AbCdEf", shortVm.getOrThrow().videoId)

        val shortT = TikTokUrlValidator.validate("https://www.tiktok.com/t/ZT8AbCdEf/")
        assertTrue(shortT.isSuccess)
        assertTrue(shortT.getOrThrow().isShortLink)
    }

    @Test
    fun `detects platform and TikTok target folder without breaking instagram or youtube`() {
        val ttUrl = "https://vt.tiktok.com/ZSNxYz123/"
        val ytUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        val igUrl = "https://www.instagram.com/reel/C8xYzDemo01/"

        assertTrue(TikTokUrlValidator.isTikTokUrl(ttUrl))
        assertFalse(TikTokUrlValidator.isTikTokUrl(ytUrl))
        assertFalse(TikTokUrlValidator.isTikTokUrl(igUrl))
        assertEquals(MediaPlatform.TIKTOK, TikTokUrlValidator.detectPlatform(ttUrl))
        assertEquals(MediaPlatform.YOUTUBE, TikTokUrlValidator.detectPlatform(ytUrl))
        assertEquals(MediaPlatform.INSTAGRAM, TikTokUrlValidator.detectPlatform(igUrl))
        assertEquals("TikTok", TikTokUrlValidator.targetFolderFor(ttUrl))
        assertEquals("Youtube", TikTokUrlValidator.targetFolderFor(ytUrl))
        assertNull(TikTokUrlValidator.targetFolderFor(igUrl))
    }

    @Test
    fun `rejects non-https, non-tiktok hosts, credentials, ip literals, traversal, and profile urls`() {
        val invalid = listOf(
            "",
            "http://www.tiktok.com/@user/video/7106594312292453675",
            "https://evil.com/@user/video/7106594312292453675",
            "https://user:pass@www.tiktok.com/@user/video/7106594312292453675",
            "https://127.0.0.1/@user/video/7106594312292453675",
            "https://www.tiktok.com:8443/@user/video/7106594312292453675",
            "https://www.tiktok.com/@user/video/../../etc/passwd",
            "https://www.tiktok.com/@onlyprofile",
            "https://www.tiktok.com/"
        )
        invalid.forEach { url ->
            assertTrue("Expected failure for $url", TikTokUrlValidator.validate(url).isFailure)
        }
    }
}
