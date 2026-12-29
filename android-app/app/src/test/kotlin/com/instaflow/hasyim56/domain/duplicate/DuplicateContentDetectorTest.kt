package com.instaflow.hasyim56.domain.duplicate

import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class DuplicateContentDetectorTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "dup_detect_test_${System.nanoTime()}").apply {
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `returns None for brand new content with no history match`() {
        val detector = DuplicateContentDetector()
        val meta = sampleMetadata(
            postId = "NewPost999",
            url = "https://www.instagram.com/reel/NewPost999/",
            platform = MediaPlatform.INSTAGRAM
        )
        val history = listOf(
            sampleRecord(
                id = "job_1",
                postId = "OldPost111",
                url = "https://www.instagram.com/reel/OldPost111/",
                fileName = "instaflow_OldPost111.mp4"
            )
        )

        val result = detector.check(meta, "hd_1080p", history)
        assertTrue(result is DuplicateCheckResult.None)
    }

    @Test
    fun `detects duplicate across normalized URL variants and tracking params`() {
        val existingFile = File(tempDir, "youtube_dQw4w9WgXcQ.mp4").apply {
            writeBytes("video-bytes-123".toByteArray())
        }
        val detector = DuplicateContentDetector()
        val meta = sampleMetadata(
            postId = "dQw4w9WgXcQ",
            url = "https://youtu.be/dQw4w9WgXcQ?si=tracking123&t=45",
            platform = MediaPlatform.YOUTUBE
        )
        val history = listOf(
            sampleRecord(
                id = "yt_1",
                postId = "dQw4w9WgXcQ",
                url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                fileName = existingFile.name,
                localUri = existingFile.toURI().toString(),
                totalBytes = existingFile.length()
            )
        )

        val result = detector.check(meta, "hd_1080p", history)
        assertTrue(result is DuplicateCheckResult.DuplicateFound)
        val match = (result as DuplicateCheckResult.DuplicateFound).match
        assertTrue(match.reasons.contains(DuplicateMatchReason.NORMALIZED_URL))
        assertTrue(match.reasons.contains(DuplicateMatchReason.PLATFORM_CONTENT_ID))
        assertTrue(match.previousFileExists)
        assertEquals(existingFile.length(), match.previousFileSizeBytes)
    }

    @Test
    fun `detects duplicate when previous file is missing from device`() {
        val missingFile = File(tempDir, "deleted_file.mp4")
        val detector = DuplicateContentDetector()
        val meta = sampleMetadata(
            postId = "Deleted123",
            url = "https://www.instagram.com/reels/Deleted123/",
            platform = MediaPlatform.INSTAGRAM
        )
        val history = listOf(
            sampleRecord(
                id = "ig_del",
                postId = "Deleted123",
                url = "https://www.instagram.com/reel/Deleted123/",
                fileName = "instaflow_Deleted123.mp4",
                localUri = missingFile.toURI().toString(),
                totalBytes = 2048L
            )
        )

        val result = detector.check(meta, "hd_1080p", history)
        assertTrue(result is DuplicateCheckResult.DuplicateFound)
        val match = (result as DuplicateCheckResult.DuplicateFound).match
        assertFalse(match.previousFileExists)
        assertEquals(2048L, match.previousFileSizeBytes)
    }

    @Test
    fun `ignores failed cancelled and queued history items`() {
        val detector = DuplicateContentDetector()
        val meta = sampleMetadata(
            postId = "RetryMe123",
            url = "https://www.instagram.com/reel/RetryMe123/",
            platform = MediaPlatform.INSTAGRAM
        )
        val history = listOf(
            sampleRecord("j1", "RetryMe123", "https://www.instagram.com/reel/RetryMe123/", status = DownloadStatus.FAILED),
            sampleRecord("j2", "RetryMe123", "https://www.instagram.com/reel/RetryMe123/", status = DownloadStatus.CANCELLED),
            sampleRecord("j3", "RetryMe123", "https://www.instagram.com/reel/RetryMe123/", status = DownloadStatus.QUEUED)
        )

        val result = detector.check(meta, "hd_1080p", history)
        assertTrue(result is DuplicateCheckResult.None)
    }

    @Test
    fun `does not flag same filename when content ID URL and checksum differ`() {
        val prevFile = File(tempDir, "same_name.mp4").apply { writeBytes("content-alpha".toByteArray()) }
        val newFile = File(tempDir, "same_name_copy.mp4").apply { writeBytes("content-beta-different".toByteArray()) }
        val detector = DuplicateContentDetector()
        val meta = sampleMetadata(
            postId = "PostBeta",
            url = "https://www.instagram.com/reel/PostBeta/",
            platform = MediaPlatform.INSTAGRAM
        )
        val history = listOf(
            sampleRecord(
                id = "job_alpha",
                postId = "PostAlpha",
                url = "https://www.instagram.com/reel/PostAlpha/",
                fileName = "same_name.mp4",
                localUri = prevFile.toURI().toString(),
                totalBytes = prevFile.length(),
                contentChecksum = sha256(prevFile.readBytes())
            )
        )

        val result = detector.check(
            metadata = meta,
            formatId = "hd_1080p",
            history = history,
            candidateLocalUri = newFile.toURI().toString()
        )
        assertTrue(result is DuplicateCheckResult.None)
    }

    @Test
    fun `detects duplicate by checksum and size even when URL and postId differ`() {
        val payload = "identical-media-bytes".toByteArray()
        val sha = sha256(payload)
        val prevFile = File(tempDir, "orig.mp4").apply { writeBytes(payload) }
        val detector = DuplicateContentDetector()
        val meta = sampleMetadata(
            postId = "MirrorPost",
            url = "https://www.instagram.com/reel/MirrorPost/",
            platform = MediaPlatform.INSTAGRAM
        )
        val history = listOf(
            sampleRecord(
                id = "orig_1",
                postId = "OrigPost",
                url = "https://www.instagram.com/reel/OrigPost/",
                fileName = "instaflow_OrigPost.mp4",
                localUri = prevFile.toURI().toString(),
                totalBytes = payload.size.toLong(),
                contentChecksum = sha
            )
        )

        val result = detector.check(
            metadata = meta,
            formatId = "hd_1080p",
            history = history,
            candidateFileSizeBytes = payload.size.toLong(),
            candidateSha256 = sha
        )
        assertTrue(result is DuplicateCheckResult.DuplicateFound)
        val match = (result as DuplicateCheckResult.DuplicateFound).match
        assertTrue(match.checksumVerified)
        assertTrue(match.reasons.contains(DuplicateMatchReason.CHECKSUM_AND_SIZE))
    }

    @Test
    fun `does not flag when verified checksum differs despite matching URL and postId`() {
        val prevSha = sha256("old-version-content".toByteArray())
        val newSha = sha256("new-version-content".toByteArray())
        val detector = DuplicateContentDetector()
        val meta = sampleMetadata(
            postId = "SameId123",
            url = "https://www.instagram.com/reel/SameId123/",
            platform = MediaPlatform.INSTAGRAM
        )
        val history = listOf(
            sampleRecord(
                id = "old_1",
                postId = "SameId123",
                url = "https://www.instagram.com/reel/SameId123/",
                contentChecksum = prevSha
            )
        )

        val result = detector.check(
            metadata = meta,
            formatId = "hd_1080p",
            history = history,
            candidateSha256 = newSha
        )
        assertTrue(result is DuplicateCheckResult.None)
    }

    @Test
    fun `prefers matching format and newest timestamp when multiple duplicates exist`() {
        val detector = DuplicateContentDetector()
        val meta = sampleMetadata(
            postId = "MultiFmt1",
            url = "https://www.instagram.com/reel/MultiFmt1/",
            platform = MediaPlatform.INSTAGRAM
        )
        val history = listOf(
            sampleRecord("older_hd", "MultiFmt1", "https://www.instagram.com/reel/MultiFmt1/", formatId = "hd_1080p", updatedAt = 100L),
            sampleRecord("newer_audio", "MultiFmt1", "https://www.instagram.com/reel/MultiFmt1/", formatId = "audio_m4a", updatedAt = 300L),
            sampleRecord("newer_hd", "MultiFmt1", "https://www.instagram.com/reel/MultiFmt1/", formatId = "hd_1080p", updatedAt = 250L)
        )

        val result = detector.check(meta, "hd_1080p", history)
        assertTrue(result is DuplicateCheckResult.DuplicateFound)
        assertEquals("newer_hd", (result as DuplicateCheckResult.DuplicateFound).match.record.id)
    }

    @Test
    fun `fails safely when local file inspector throws exception`() {
        val throwingInspector = object : LocalFileInspector {
            override fun inspect(localUri: String, computeChecksum: Boolean): LocalFileInspection {
                throw SecurityException("Permission revoked on URI")
            }
        }
        val detector = DuplicateContentDetector(fileInspector = throwingInspector)
        val meta = sampleMetadata(
            postId = "SafeFail1",
            url = "https://www.instagram.com/reel/SafeFail1/",
            platform = MediaPlatform.INSTAGRAM
        )
        val history = listOf(
            sampleRecord(
                id = "sf_1",
                postId = "SafeFail1",
                url = "https://www.instagram.com/reel/SafeFail1/",
                localUri = "content://media/external/video/999"
            )
        )

        // Inspector exception is isolated inside check() and still returns safe informative result without crashing
        val result = detector.check(meta, "hd_1080p", history)
        assertTrue(result is DuplicateCheckResult.DuplicateFound)
        assertFalse((result as DuplicateCheckResult.DuplicateFound).match.previousFileExists)
    }

    @Test
    fun `safeNormalizeUrl strips tracking params cleanly without breaking IDs`() {
        val detector = DuplicateContentDetector()
        val a = detector.safeNormalizeUrl("https://www.instagram.com/reel/AbCd1234/?igsh=xyz&utm_source=ig_web_copy_link")
        val b = detector.safeNormalizeUrl("https://instagram.com/reels/AbCd1234/")
        assertEquals(a, b)

        val ytA = detector.safeNormalizeUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ&feature=youtu.be&si=abc")
        val ytB = detector.safeNormalizeUrl("https://youtu.be/dQw4w9WgXcQ")
        assertEquals(ytA, ytB)
    }

    private fun sampleMetadata(
        postId: String,
        url: String,
        platform: MediaPlatform
    ) = MediaMetadata(
        postId = postId,
        normalizedUrl = url,
        mediaType = MediaType.REEL,
        authorHandle = "@creator",
        authorName = "Creator",
        caption = "Test caption",
        thumbnailUrl = null,
        durationSec = 10.0,
        publishedAt = "2026-12-01",
        sourceMode = "local",
        requiresAuth = false,
        formats = listOf(
            MediaFormat(
                id = "hd_1080p",
                label = "1080p HD",
                container = "mp4",
                resolution = "1080x1920",
                codec = "h264",
                sizeBytes = 1024L,
                hasAudio = true,
                isAudioOnly = false
            )
        ),
        platform = platform
    )

    private fun sampleRecord(
        id: String,
        postId: String,
        url: String,
        formatId: String = "hd_1080p",
        fileName: String = "instaflow_$postId.mp4",
        localUri: String? = null,
        status: DownloadStatus = DownloadStatus.COMPLETED,
        totalBytes: Long = 1024L,
        updatedAt: Long = 1000L,
        contentChecksum: String? = null
    ) = DownloadRecord(
        id = id,
        postId = postId,
        normalizedUrl = url,
        mediaType = MediaType.REEL,
        formatId = formatId,
        formatLabel = "1080p HD",
        container = "mp4",
        authorHandle = "@creator",
        caption = "Caption",
        status = status,
        progress = if (status == DownloadStatus.COMPLETED) 100 else 0,
        bytesDownloaded = totalBytes,
        totalBytes = totalBytes,
        attempt = 1,
        localUri = localUri,
        fileName = fileName,
        errorCode = null,
        errorMessage = null,
        createdAtEpochMs = updatedAt,
        updatedAtEpochMs = updatedAt,
        contentChecksum = contentChecksum
    )

    private fun sha256(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }
}
