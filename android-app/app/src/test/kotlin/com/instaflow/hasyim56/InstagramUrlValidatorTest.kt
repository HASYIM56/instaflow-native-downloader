package com.instaflow.hasyim56

import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.validator.InstagramUrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramUrlValidatorTest {

    @Test
    fun `validates standard reel, post, and tv urls`() {
        val reel = InstagramUrlValidator.validate("https://www.instagram.com/reel/C8xYzDemo01/?igsh=123")
        assertTrue(reel.isSuccess)
        assertEquals(MediaType.REEL, reel.getOrThrow().mediaType)
        assertEquals("C8xYzDemo01", reel.getOrThrow().postId)

        val post = InstagramUrlValidator.validate("https://instagram.com/p/PostCode99/")
        assertTrue(post.isSuccess)
        assertEquals(MediaType.POST, post.getOrThrow().mediaType)

        val tv = InstagramUrlValidator.validate("https://instagr.am/tv/VideoTv07/")
        assertTrue(tv.isSuccess)
        assertEquals(MediaType.VIDEO, tv.getOrThrow().mediaType)
    }

    @Test
    fun `rejects non-https, non-instagram hosts, embedded credentials, and traversal`() {
        val invalid = listOf(
            "",
            "http://www.instagram.com/reel/C8xYzDemo01/",
            "https://evil.com/reel/C8xYzDemo01/",
            "https://user:pass@www.instagram.com/reel/C8xYzDemo01/",
            "https://127.0.0.1/reel/C8xYzDemo01/",
            "https://www.instagram.com/reel/../../etc/passwd"
        )
        invalid.forEach { url ->
            assertTrue("Expected failure for $url", InstagramUrlValidator.validate(url).isFailure)
        }
    }
}
