package com.instaflow.hasyim56

import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56FacebookMediaHelper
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

class FacebookDownloaderTest {

    @Test
    fun `parses full and partial facebook metadata safely`() {
        val full = JSONObject()
            .put("videoId", "10153231379946729")
            .put("title", "Demo Facebook Video")
            .put("description", "Deskripsi publik")
            .put("uploader", "Meta Developers")
            .put("durationSec", 95.0)
            .put("viewCount", 250000L)
            .put("likeCount", 8400L)
            .put("commentCount", 410L)
            .put("repostCount", 120L)
            .put("tags", JSONArray().put("facebook").put("video"))
            .put("availability", "public")
            .put("qualityTierSummary", "HD & SD")
            .put("hasHd", true)
            .put("hasSd", true)

        val parsed = Hasyim56FacebookMediaHelper.parseInspectionMetadata(full)
        assertNotNull(parsed)
        assertEquals("10153231379946729", parsed!!.videoId)
        assertEquals("1:35", parsed.durationFormatted)
        assertEquals(250000L, parsed.viewCount)
        assertEquals(listOf("facebook", "video"), parsed.tags)
        assertEquals("HD & SD", parsed.qualityTierSummary)
        assertTrue(parsed.hasHd)
        assertTrue(parsed.hasSd)

        val partial = Hasyim56FacebookMediaHelper.parseInspectionMetadata(JSONObject().put("videoId", JSONObject.NULL))
        assertNotNull(partial)
        assertNull(partial!!.videoId)
        assertNull(partial.durationFormatted)
        assertNull(partial.qualityTierSummary)
        assertFalse(partial.hasHd)
        assertFalse(partial.hasSd)
        assertTrue(partial.tags.isEmpty())
    }

    @Test
    fun `sanitizes filenames avoids duplicates and rejects temp empty or html files`() {
        val tempDir = Files.createTempDirectory("facebook_test_").toFile()
        try {
            val first = Hasyim56FacebookMediaHelper.sanitizeFileName("Video Keren! /\\:*?", "10153231", "mp4", tempDir)
            assertEquals("facebook_video_keren_10153231.mp4", first)
            File(tempDir, first).writeBytes(byteArrayOf(1, 2, 3))
            val second = Hasyim56FacebookMediaHelper.sanitizeFileName("Video Keren! /\\:*?", "10153231", "mp4", tempDir)
            assertEquals("facebook_video_keren_10153231_2.mp4", second)

            val partFile = File(tempDir, "abc.mp4.part").apply { writeText("partial") }
            assertFalse(Hasyim56FacebookMediaHelper.inspectFinalFile(partFile).valid)

            val emptyFile = File(tempDir, "empty.mp4").apply { createNewFile() }
            assertFalse(Hasyim56FacebookMediaHelper.inspectFinalFile(emptyFile).valid)

            val htmlFile = File(tempDir, "bad.mp4").apply { writeText("<!DOCTYPE html><html>error</html>") }
            assertFalse(Hasyim56FacebookMediaHelper.inspectFinalFile(htmlFile).valid)

            val goodFile = File(tempDir, "ok.mp4").apply { writeBytes(ByteArray(128) { 0x42 }) }
            val result = Hasyim56FacebookMediaHelper.inspectFinalFile(goodFile)
            assertTrue(result.valid)
            assertEquals("video/mp4", result.mimeType)
            assertEquals(128L, result.sizeBytes)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `redacts facebook signed url parameters`() {
        val raw = "https://video.fbcdn.net/v?oh=OHSECRET&oe=OESECRET&_nc_ohc=OHC123&access_token=TOK123&fb_dtsg=DTSG"
        val clean = Hasyim56FacebookMediaHelper.redactSensitiveText(raw)
        assertFalse(clean.contains("OHSECRET"))
        assertFalse(clean.contains("OESECRET"))
        assertFalse(clean.contains("OHC123"))
        assertFalse(clean.contains("TOK123"))
        assertFalse(clean.contains("DTSG"))
        assertTrue(clean.contains("[REDACTED]"))
    }

    @Test
    fun `routes facebook platform in models detector and download helpers without regressions`() {
        assertEquals(MediaPlatform.FACEBOOK, MediaPlatform.fromId("facebook"))
        assertEquals(MediaPlatform.TIKTOK, MediaPlatform.fromId("tiktok"))
        assertEquals(MediaPlatform.YOUTUBE, MediaPlatform.fromId("youtube"))
        assertEquals(MediaPlatform.INSTAGRAM, MediaPlatform.fromId("instagram"))

        assertEquals("InstaFlow/Facebook", MediaDownloadHandler.subFolderFor(MediaPlatform.FACEBOOK))
        assertEquals("InstaFlow/TikTok", MediaDownloadHandler.subFolderFor(MediaPlatform.TIKTOK))
        assertEquals("InstaFlow/Youtube", MediaDownloadHandler.subFolderFor(MediaPlatform.YOUTUBE))
        assertEquals("InstaFlow", MediaDownloadHandler.subFolderFor(MediaPlatform.INSTAGRAM))
        assertEquals("Downloads/InstaFlow/Facebook", FloatingPopupMediaController.destinationLabelFor(MediaPlatform.FACEBOOK))

        val record = DownloadRecord(
            id = "fb1",
            postId = "10153231379946729",
            normalizedUrl = "https://www.facebook.com/watch/?v=10153231379946729",
            mediaType = MediaType.VIDEO,
            formatId = "facebook_best",
            formatLabel = "Terbaik (HD · 720p)",
            container = "mp4",
            authorHandle = "Meta Developers",
            caption = "demo",
            status = DownloadStatus.COMPLETED,
            progress = 100,
            bytesDownloaded = 1024L,
            totalBytes = 1024L,
            attempt = 1,
            localUri = "content://test",
            fileName = "facebook_demo_10153231379946729.mp4",
            errorCode = null,
            errorMessage = null,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 2L
        )
        assertEquals(MediaPlatform.FACEBOOK, record.platform)
        assertEquals("Facebook", record.subFolder)

        val detector = SocialLinkDetector()
        val fbShort = detector.detectFromText("Lihat video ini https://fb.watch/abc123XYZ/ bagus!", LinkSource.SHARE_INTENT)
        assertTrue(fbShort is LinkDetectionResult.Detected)
        assertEquals(MediaPlatform.FACEBOOK, (fbShort as LinkDetectionResult.Detected).link.platform)

        val fbReel = detector.detectFromText("https://www.facebook.com/reel/987654321012345", LinkSource.CLIPBOARD)
        assertTrue(fbReel is LinkDetectionResult.Detected)
        assertEquals(MediaPlatform.FACEBOOK, (fbReel as LinkDetectionResult.Detected).link.platform)

        val igCheck = detector.detectFromText("https://www.instagram.com/reel/C8xYzDemo01/", LinkSource.CLIPBOARD)
        assertTrue(igCheck is LinkDetectionResult.Detected)
        assertEquals(MediaPlatform.INSTAGRAM, (igCheck as LinkDetectionResult.Detected).link.platform)
    }
}
