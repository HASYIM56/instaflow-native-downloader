package com.instaflow.hasyim56

import android.content.Context
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56ChaquopyRuntime
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56FacebookMediaHelper
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56InstaloaderBridge
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56TikTokMediaHelper
import com.instaflow.hasyim56.core.update.CachedUpdateSnapshot
import com.instaflow.hasyim56.core.update.InMemoryUpdateCacheStore
import com.instaflow.hasyim56.core.update.UpdateReleaseInfo
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.validator.FacebookUrlValidator
import com.instaflow.hasyim56.domain.validator.TikTokUrlValidator
import com.instaflow.hasyim56.domain.validator.YouTubeUrlValidator
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class FileStoragePathRegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun mockContextWithDirs(filesDir: File, cacheDir: File): Context {
        return mockk<Context>(relaxed = true).also {
            every { it.filesDir } returns filesDir
            every { it.cacheDir } returns cacheDir
        }
    }

    private fun sampleRecord(
        id: String,
        url: String,
        fileName: String?,
        container: String = "mp4",
        formatId: String = "hd_1080p"
    ) = DownloadRecord(
        id = id,
        postId = "post_$id",
        normalizedUrl = url,
        mediaType = MediaType.VIDEO,
        formatId = formatId,
        formatLabel = "1080p",
        container = container,
        authorHandle = "@tester",
        caption = "Test caption",
        status = DownloadStatus.COMPLETED,
        progress = 100,
        bytesDownloaded = 1024L,
        totalBytes = 1024L,
        attempt = 1,
        localUri = null,
        fileName = fileName,
        errorCode = null,
        errorMessage = null,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L
    )

    @Test
    fun `work directories stay consistent across repeated calls and auto-create when missing`() {
        val filesDir = File(tempFolder.root, "missing_files_dir")
        val cacheDir = File(tempFolder.root, "missing_cache_dir")
        val context = mockContextWithDirs(filesDir, cacheDir)

        assertFalse(filesDir.exists())

        val yt1 = Hasyim56ChaquopyRuntime.resolveWorkDir(context)
        val yt2 = Hasyim56ChaquopyRuntime.resolveWorkDir(context)
        assertEquals(yt1.absolutePath, yt2.absolutePath)
        assertEquals("hasyim56_ytdlp_work", yt1.name)
        assertTrue(yt1.isDirectory)

        val ig1 = Hasyim56InstaloaderBridge.resolveWorkDir(context)
        val ig2 = Hasyim56InstaloaderBridge.resolveWorkDir(context)
        assertEquals(ig1.absolutePath, ig2.absolutePath)
        assertEquals("hasyim56_instaloader_work", ig1.name)
        assertTrue(ig1.isDirectory)
        assertNotEquals(yt1.absolutePath, ig1.absolutePath)
    }

    @Test
    fun `ytdlp work dir falls back cleanly to cacheDir when primary parent is unusable`() {
        val blockerFile = File(tempFolder.root, "not_a_dir").apply { writeText("blocker") }
        val cacheDir = tempFolder.newFolder("fallback_cache")
        val context = mockContextWithDirs(blockerFile, cacheDir)

        val resolved = Hasyim56ChaquopyRuntime.resolveWorkDir(context)
        assertEquals(File(cacheDir, "hasyim56_ytdlp_work").absolutePath, resolved.absolutePath)
        assertTrue(resolved.isDirectory)
    }

    @Test
    fun `all four platforms resolve expected folder names consistently`() {
        assertEquals("Youtube", YouTubeUrlValidator.YOUTUBE_FOLDER_NAME)
        assertEquals("TikTok", TikTokUrlValidator.TIKTOK_FOLDER_NAME)
        assertEquals("Facebook", FacebookUrlValidator.FACEBOOK_FOLDER_NAME)

        val yt = sampleRecord("1", "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "youtube_vid.mp4")
        val tt = sampleRecord("2", "https://www.tiktok.com/@user/video/7399123456", "tiktok_vid.mp4")
        val fb = sampleRecord("3", "https://www.facebook.com/watch/?v=1234567890", "facebook_vid.mp4")
        val igVideo = sampleRecord("4", "https://www.instagram.com/reel/AbCd1234/", "insta_reel.mp4")
        val igImage = sampleRecord(
            "5",
            "https://www.instagram.com/p/AbCd1234/",
            "insta_photo.jpg",
            container = "jpg",
            formatId = "original_image"
        )

        assertEquals(MediaPlatform.YOUTUBE, yt.platform)
        assertEquals("Youtube", yt.subFolder)

        assertEquals(MediaPlatform.TIKTOK, tt.platform)
        assertEquals("TikTok", tt.subFolder)

        assertEquals(MediaPlatform.FACEBOOK, fb.platform)
        assertEquals("Facebook", fb.subFolder)

        assertEquals(MediaPlatform.INSTAGRAM, igVideo.platform)
        assertNull(igVideo.subFolder)

        assertEquals(MediaPlatform.INSTAGRAM, igImage.platform)
        assertEquals("InstaFlow_Images", igImage.subFolder)
    }

    @Test
    fun `temp file artifacts are rejected across TikTok and Facebook helpers`() {
        val dir = tempFolder.newFolder("temp_artifacts")
        listOf(".part", ".ytdl", ".tmp", ".aria2").forEach { ext ->
            val file = File(dir, "clip$ext").apply { writeBytes(ByteArray(128) { 1 }) }
            assertTrue("Expected TikTok temp check for $ext", Hasyim56TikTokMediaHelper.isTempFile(file))
            assertTrue("Expected Facebook temp check for $ext", Hasyim56FacebookMediaHelper.isTempFile(file))
            assertFalse(Hasyim56TikTokMediaHelper.inspectFinalFile(file).valid)
            assertFalse(Hasyim56FacebookMediaHelper.inspectFinalFile(file).valid)
        }

        val emptyMp4 = File(dir, "empty.mp4").apply { createNewFile() }
        assertFalse(Hasyim56TikTokMediaHelper.inspectFinalFile(emptyMp4).valid)
        assertFalse(Hasyim56FacebookMediaHelper.inspectFinalFile(emptyMp4).valid)
    }

    @Test
    fun `update cache store handles empty cache expiry metadata and targeted clear`() {
        val cache = InMemoryUpdateCacheStore()
        val repoA = "owner/repo-a"
        val repoB = "owner/repo-b"

        assertNull(cache.loadSnapshot(repoA))

        val releaseA = UpdateReleaseInfo(
            tagName = "v1.2.1",
            normalizedVersion = "1.2.1",
            displayTag = "v1.2.1",
            title = "1.2.1",
            description = "Notes",
            publishedAt = "2026-12-30T00:00:00Z",
            htmlUrl = "https://github.com/owner/repo-a/releases/tag/v1.2.1"
        )
        val releaseB = releaseA.copy(
            tagName = "v2.0.0",
            normalizedVersion = "2.0.0",
            displayTag = "v2.0.0",
            title = "2.0.0",
            htmlUrl = "https://github.com/owner/repo-b/releases/tag/v2.0.0"
        )
        val snapA = CachedUpdateSnapshot(
            repositoryFullName = repoA,
            checkedAtEpochMs = 1_000L,
            etag = "etag-a",
            release = releaseA,
            etagSource = "latest",
            allowPrerelease = false,
            checkedVersionName = "1.2.0"
        )
        val snapB = snapA.copy(repositoryFullName = repoB, release = releaseB)
        cache.saveSnapshot(snapA)
        cache.saveSnapshot(snapB)
        cache.setDismissedTag(repoA, "v1.2.1")

        assertEquals("v1.2.1", cache.loadSnapshot(repoA)?.release?.tagName)
        assertEquals("v1.2.1", cache.loadSnapshot(repoA)?.release?.displayTag)
        assertEquals("latest", cache.loadSnapshot(repoA)?.etagSource)
        assertEquals("v1.2.1", cache.getDismissedTag(repoA))

        cache.clear(repoA)
        assertNull(cache.loadSnapshot(repoA))
        assertNull(cache.getDismissedTag(repoA))
        // Clearing one repo must not affect another
        assertEquals("v2.0.0", cache.loadSnapshot(repoB)?.release?.tagName)
        assertEquals("2.0.0", cache.loadSnapshot(repoB)?.release?.normalizedVersion)
    }

    @Test
    fun `concurrent platform jobs keep temp and final files isolated`() {
        val context = mockContextWithDirs(
            tempFolder.newFolder("files"),
            tempFolder.newFolder("cache")
        )
        val workDir = Hasyim56ChaquopyRuntime.resolveWorkDir(context)
        val tmpDir = File(workDir, ".tmp").apply { mkdirs() }
        val platforms = listOf("youtube", "tiktok", "facebook", "instagram")
        val pool = Executors.newFixedThreadPool(4)
        val latch = CountDownLatch(platforms.size)
        val createdFiles = java.util.Collections.synchronizedList(mutableListOf<File>())

        try {
            platforms.forEachIndexed { idx, platform ->
                pool.submit {
                    try {
                        val partFile = File(tmpDir, "${platform}_job_$idx.mp4.part")
                        partFile.writeText("temp-$platform-$idx")
                        if (platform == "facebook") {
                            // Simulate failed/cancelled download cleanup
                            assertTrue(partFile.delete())
                        } else {
                            val finalFile = File(workDir, "${platform}_job_$idx.mp4")
                            assertTrue(partFile.renameTo(finalFile))
                            createdFiles.add(finalFile)
                        }
                    } finally {
                        latch.countDown()
                    }
                }
            }
            assertTrue(latch.await(5, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
        }

        assertEquals(3, createdFiles.size)
        assertTrue(tmpDir.listFiles().orEmpty().isEmpty())
        assertFalse(File(workDir, "facebook_job_2.mp4").exists())
    }
}
