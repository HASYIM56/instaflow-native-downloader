package com.instaflow.hasyim56

import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56TikTokMediaHelper
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.floating.FloatingPopupMediaController
import com.instaflow.hasyim56.floating.LinkDetectionResult
import com.instaflow.hasyim56.floating.LinkSource
import com.instaflow.hasyim56.floating.MediaDownloadHandler
import com.instaflow.hasyim56.floating.SocialLinkDetector
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TikTokDownloaderTest {

    @Test
    fun `parses full and partial tiktok metadata safely`() {
        val full = JSONObject()
            .put("videoId", "7106594312292453675")
            .put("title", "Demo Video")
            .put("description", "Deskripsi publik")
            .put("uploader", "kreator")
            .put("durationSec", 72.0)
            .put("viewCount", 50000L)
            .put("likeCount", 4200L)
            .put("commentCount", 120L)
            .put("repostCount", 19L)
            .put("tags", JSONArray().put("fyp").put("android"))
            .put("availability", "public")

        val parsed = Hasyim56TikTokMediaHelper.parseInspectionMetadata(full)
        assertNotNull(parsed)
        assertEquals("7106594312292453675", parsed!!.videoId)
        assertEquals("1:12", parsed.durationFormatted)
        assertEquals(50000L, parsed.viewCount)
        assertEquals(listOf("fyp", "android"), parsed.tags)

        val partial = Hasyim56TikTokMediaHelper.parseInspectionMetadata(JSONObject().put("videoId", JSONObject.NULL))
        assertNotNull(partial)
        assertNull(partial!!.videoId)
        assertNull(partial.durationFormatted)
        assertTrue(partial.tags.isEmpty())
    }

    @Test
    fun `sanitizes filenames avoids duplicates and rejects temp or html files`() {
        val tempDir = Files.createTempDirectory("tiktok_test_").toFile()
        try {
            val first = Hasyim56TikTokMediaHelper.sanitizeFileName("Video Keren! /\\:*?", "7106594", "mp4", tempDir)
            assertEquals("tiktok_video_keren_7106594.mp4", first)
            File(tempDir, first).writeBytes(byteArrayOf(1, 2, 3))
            val second = Hasyim56TikTokMediaHelper.sanitizeFileName("Video Keren! /\\:*?", "7106594", "mp4", tempDir)
            assertEquals("tiktok_video_keren_7106594_2.mp4", second)

            val partFile = File(tempDir, "abc.mp4.part").apply { writeText("partial") }
            assertFalse(Hasyim56TikTokMediaHelper.inspectFinalFile(partFile).valid)

            val htmlFile = File(tempDir, "bad.mp4").apply { writeText("<html>error</html>") }
            assertFalse(Hasyim56TikTokMediaHelper.inspectFinalFile(htmlFile).valid)

            val goodFile = File(tempDir, "ok.mp4").apply { writeBytes(ByteArray(128) { 0x42 }) }
            val result = Hasyim56TikTokMediaHelper.inspectFinalFile(goodFile)
            assertTrue(result.valid)
            assertEquals("video/mp4", result.mimeType)
            assertEquals(128L, result.sizeBytes)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `redacts tiktok signed url parameters`() {
        val raw = "https://v16.tiktok.com/media?x-signature=TOPSECRET&msToken=TOKEN123&a_bogus=BOGUS"
        val clean = Hasyim56TikTokMediaHelper.redactSensitiveText(raw)
        assertFalse(clean.contains("TOPSECRET"))
        assertFalse(clean.contains("TOKEN123"))
        assertFalse(clean.contains("BOGUS"))
        assertTrue(clean.contains("[REDACTED]"))
    }

    @Test
    fun `routes tiktok platform in models detector and download helpers without regressions`() {
        assertEquals(MediaPlatform.TIKTOK, MediaPlatform.fromId("tiktok"))
        assertEquals(MediaPlatform.YOUTUBE, MediaPlatform.fromId("youtube"))
        assertEquals(MediaPlatform.INSTAGRAM, MediaPlatform.fromId("instagram"))

        assertEquals("InstaFlow/TikTok", MediaDownloadHandler.subFolderFor(MediaPlatform.TIKTOK))
        assertEquals("InstaFlow/Youtube", MediaDownloadHandler.subFolderFor(MediaPlatform.YOUTUBE))
        assertEquals("InstaFlow", MediaDownloadHandler.subFolderFor(MediaPlatform.INSTAGRAM))
        assertEquals("Downloads/InstaFlow/TikTok", FloatingPopupMediaController.destinationLabelFor(MediaPlatform.TIKTOK))

        val record = DownloadRecord(
            id = "j1",
            postId = "7106594312292453675",
            normalizedUrl = "https://www.tiktok.com/@user/video/7106594312292453675",
            mediaType = MediaType.VIDEO,
            formatId = "tiktok_best",
            formatLabel = "Terbaik (1080p)",
            container = "mp4",
            authorHandle = "@user",
            caption = "demo",
            status = DownloadStatus.COMPLETED,
            progress = 100,
            bytesDownloaded = 1024L,
            totalBytes = 1024L,
            attempt = 1,
            localUri = "content://test",
            fileName = "tiktok_demo_7106594312292453675.mp4",
            errorCode = null,
            errorMessage = null,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 2L
        )
        assertEquals(MediaPlatform.TIKTOK, record.platform)
        assertEquals("TikTok", record.subFolder)

        val detector = SocialLinkDetector()
        val detected = detector.detectFromText("Cek video ini https://vt.tiktok.com/ZSNxYz123/ keren!", LinkSource.SHARE_INTENT)
        assertTrue(detected is LinkDetectionResult.Detected)
        assertEquals(MediaPlatform.TIKTOK, (detected as LinkDetectionResult.Detected).link.platform)
    }
}
