package com.instaflow.hasyim56.floating

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.domain.repository.MediaRepository
import com.instaflow.hasyim56.floating.ui.FloatingUiStateProjector
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FloatingCrossPlatformIntegrationTest {

    private class FakeRepository : MediaRepository {
        val historyFlow = MutableStateFlow<List<DownloadRecord>>(emptyList())
        val inspectHandlers = mutableMapOf<String, AppResult<MediaMetadata>>()
        var enqueueResult: AppResult<DownloadRecord>? = null
        var retryResult: AppResult<DownloadRecord>? = null

        val inspectedUrls = mutableListOf<String>()
        val retriedJobIds = mutableListOf<String>()
        val cancelledJobIds = mutableListOf<String>()

        override suspend fun inspectMedia(url: String): AppResult<MediaMetadata> {
            inspectedUrls.add(url)
            return inspectHandlers[url] ?: AppResult.Error("NETWORK_ERROR", "Inspect failed", retryable = true)
        }

        override suspend fun enqueueDownload(
            metadata: MediaMetadata,
            formatId: String,
            audioTrackId: String?
        ): AppResult<DownloadRecord> {
            return enqueueResult ?: AppResult.Error("ENQUEUE_ERROR", "Not configured", retryable = true)
        }

        override suspend fun cancelDownload(jobId: String): AppResult<Unit> {
            cancelledJobIds.add(jobId)
            return AppResult.Success(Unit)
        }

        override suspend fun retryDownload(jobId: String): AppResult<DownloadRecord> {
            retriedJobIds.add(jobId)
            return retryResult ?: AppResult.Error("RETRY_ERROR", "Not configured", retryable = true)
        }

        override fun observeHistory(): Flow<List<DownloadRecord>> = historyFlow

        override suspend fun getRecord(jobId: String): DownloadRecord? =
            historyFlow.value.firstOrNull { it.id == jobId }

        override suspend fun deleteRecord(jobId: String) {
            historyFlow.value = historyFlow.value.filterNot { it.id == jobId }
        }

        override suspend fun clearHistory() {
            historyFlow.value = emptyList()
        }
    }

    private fun noOpGateway(): DownloadGateway = object : DownloadGateway {
        override fun enqueue(request: DirectMediaDownloadRequest, subFolder: String): Result<Long> =
            Result.success(1L)

        override fun query(downloadId: Long): ManagedDownloadSnapshot? = null

        override fun cancel(downloadId: Long): Boolean = true
    }

    private fun sampleMetadata(
        platform: MediaPlatform,
        url: String,
        postId: String,
        mediaType: MediaType = MediaType.VIDEO,
        targetFolder: String? = null
    ) = MediaMetadata(
        postId = postId,
        normalizedUrl = url,
        mediaType = mediaType,
        authorHandle = "@${platform.id}_creator",
        authorName = "${platform.label} Creator",
        caption = "Sample ${platform.label} clip",
        thumbnailUrl = "https://cdn.example.org/${platform.id}.jpg",
        durationSec = 32.0,
        publishedAt = "2026-12-24T00:00:00Z",
        sourceMode = "embedded_ytdlp_chaquopy",
        requiresAuth = false,
        formats = listOf(
            MediaFormat(
                id = "hd_1080p",
                label = "1080p Full HD",
                container = "mp4",
                resolution = "1080x1920",
                codec = "h264/aac",
                sizeBytes = 10_485_760L,
                hasAudio = true,
                isAudioOnly = false
            ),
            MediaFormat(
                id = "audio_m4a",
                label = "Audio M4A",
                container = "m4a",
                resolution = "audio only",
                codec = "aac",
                sizeBytes = 1_048_576L,
                hasAudio = true,
                isAudioOnly = true
            )
        ),
        platform = platform,
        targetFolder = targetFolder
    )

    private fun sampleRecord(
        id: String,
        platform: MediaPlatform,
        url: String,
        postId: String,
        status: DownloadStatus,
        progress: Int = 50,
        errorCode: String? = null,
        updatedAtMs: Long = 1_000L
    ) = DownloadRecord(
        id = id,
        postId = postId,
        normalizedUrl = url,
        mediaType = MediaType.VIDEO,
        formatId = "hd_1080p",
        formatLabel = "1080p Full HD",
        container = "mp4",
        authorHandle = "@${platform.id}_creator",
        caption = "Sample ${platform.label} clip",
        status = status,
        progress = progress,
        bytesDownloaded = 5_000_000L,
        totalBytes = 10_000_000L,
        attempt = 1,
        localUri = if (status == DownloadStatus.COMPLETED) "content://media/external/video/media/99" else null,
        fileName = "${platform.id}_$postId.mp4",
        errorCode = errorCode,
        errorMessage = if (status == DownloadStatus.FAILED) "Network failed" else null,
        createdAtEpochMs = 1_000L,
        updatedAtEpochMs = updatedAtMs,
        thumbnailUrl = "https://cdn.example.org/${platform.id}.jpg",
        lifecycleStage = if (status == DownloadStatus.COMPLETED) "COMPLETED" else "DOWNLOADING"
    )

    @Test
    fun `detects Instagram, YouTube, TikTok, and Facebook links including TikTok Lite and Facebook share formats`() {
        var now = 10_000L
        val detector = SocialLinkDetector(dedupWindowMs = 5_000L, clock = { now })

        val cases = listOf(
            "Watch https://www.instagram.com/reel/C8xYzDemo01/?igsh=abc" to Triple(
                MediaPlatform.INSTAGRAM,
                "https://www.instagram.com/reel/C8xYzDemo01/",
                MediaType.REEL
            ),
            "Video https://youtu.be/dQw4w9WgXcQ?t=12" to Triple(
                MediaPlatform.YOUTUBE,
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                MediaType.VIDEO
            ),
            "Shorts https://www.youtube.com/shorts/shortID9876" to Triple(
                MediaPlatform.YOUTUBE,
                "https://www.youtube.com/shorts/shortID9876",
                MediaType.REEL
            ),
            "Check this out https://www.tiktok.com/@creator_id/video/7321987654321098765?is_from_webapp=1" to Triple(
                MediaPlatform.TIKTOK,
                "https://www.tiktok.com/@creator_id/video/7321987654321098765",
                MediaType.VIDEO
            ),
            "Photo slide https://www.tiktok.com/@creator_id/photo/7321987654321098765" to Triple(
                MediaPlatform.TIKTOK,
                "https://www.tiktok.com/@creator_id/photo/7321987654321098765",
                MediaType.POST
            ),
            "TikTok Lite share https://vt.tiktok.com/ZSYabc123/" to Triple(
                MediaPlatform.TIKTOK,
                "https://vt.tiktok.com/ZSYabc123/",
                MediaType.VIDEO
            ),
            "TikTok short https://vm.tiktok.com/ZMxyz9876/" to Triple(
                MediaPlatform.TIKTOK,
                "https://vm.tiktok.com/ZMxyz9876/",
                MediaType.VIDEO
            ),
            "TikTok /t/ share https://www.tiktok.com/t/ZT8abc123/" to Triple(
                MediaPlatform.TIKTOK,
                "https://www.tiktok.com/t/ZT8abc123/",
                MediaType.VIDEO
            ),
            "TikTok legacy https://m.tiktok.com/v/7321987654321098765.html" to Triple(
                MediaPlatform.TIKTOK,
                "https://www.tiktok.com/video/7321987654321098765",
                MediaType.VIDEO
            ),
            "FB Watch https://www.facebook.com/watch/?v=123456789012345" to Triple(
                MediaPlatform.FACEBOOK,
                "https://www.facebook.com/watch/?v=123456789012345",
                MediaType.VIDEO
            ),
            "FB Live https://www.facebook.com/watch/live/?v=123456789012346" to Triple(
                MediaPlatform.FACEBOOK,
                "https://www.facebook.com/watch/live/?v=123456789012346",
                MediaType.VIDEO
            ),
            "FB Reel https://www.facebook.com/reel/987654321012345/" to Triple(
                MediaPlatform.FACEBOOK,
                "https://www.facebook.com/reel/987654321012345",
                MediaType.REEL
            ),
            "FB Share Reel https://www.facebook.com/share/r/1AbCdEfGhI/" to Triple(
                MediaPlatform.FACEBOOK,
                "https://www.facebook.com/share/r/1AbCdEfGhI/",
                MediaType.REEL
            ),
            "FB Share Video https://www.facebook.com/share/v/1ZyXwVuTsR/" to Triple(
                MediaPlatform.FACEBOOK,
                "https://www.facebook.com/share/v/1ZyXwVuTsR/",
                MediaType.VIDEO
            ),
            "FB Short https://fb.watch/abCD1234EF/" to Triple(
                MediaPlatform.FACEBOOK,
                "https://fb.watch/abCD1234EF/",
                MediaType.VIDEO
            ),
            "FB Group https://m.facebook.com/groups/samplegroup/posts/555666777888/" to Triple(
                MediaPlatform.FACEBOOK,
                "https://www.facebook.com/groups/samplegroup/posts/555666777888/",
                MediaType.VIDEO
            ),
            "FB Embed https://www.facebook.com/plugins/video.php?href=https%3A%2F%2Fwww.facebook.com%2Freel%2F1122334455" to Triple(
                MediaPlatform.FACEBOOK,
                "https://www.facebook.com/reel/1122334455",
                MediaType.REEL
            )
        )

        cases.forEach { (raw, expected) ->
            now += 100L
            val res = detector.detectFromText(raw, LinkSource.SHARE_INTENT)
            assertTrue("Expected Detected for $raw, got $res", res is LinkDetectionResult.Detected)
            val link = (res as LinkDetectionResult.Detected).link
            assertEquals("Platform mismatch for $raw", expected.first, link.platform)
            assertEquals("Normalized URL mismatch for $raw", expected.second, link.normalizedUrl)
            assertEquals("MediaType mismatch for $raw", expected.third, link.mediaType)
            assertFalse(link.isDirectMediaUrl)
        }
    }

    @Test
    fun `strips invisible Unicode separators and smart punctuation from TikTok and Facebook share text`() {
        val detector = SocialLinkDetector()

        val tiktokZeroWidth = "Lihat video ini!\u00A0https://vt.tiktok.com/ZSYunicode1/\u200BLihat sekarang…"
        val ttRes = detector.detectFromText(tiktokZeroWidth, LinkSource.SHARE_INTENT, recordForDedup = false)
        assertTrue(ttRes is LinkDetectionResult.Detected)
        val ttLink = (ttRes as LinkDetectionResult.Detected).link
        assertEquals(MediaPlatform.TIKTOK, ttLink.platform)
        assertEquals("https://vt.tiktok.com/ZSYunicode1/", ttLink.normalizedUrl)

        val fbQuoted = "Tonton di sini “https://www.facebook.com/share/r/FbSmartQuote1/”。"
        val fbRes = detector.detectFromText(fbQuoted, LinkSource.SHARE_INTENT, recordForDedup = false)
        assertTrue(fbRes is LinkDetectionResult.Detected)
        val fbLink = (fbRes as LinkDetectionResult.Detected).link
        assertEquals(MediaPlatform.FACEBOOK, fbLink.platform)
        assertEquals("https://www.facebook.com/share/r/FbSmartQuote1/", fbLink.normalizedUrl)

        val singleWrapped = "\uFEFFhttps://www.tiktok.com/@user/video/7321987654321098765\u200B"
        val singleRes = detector.validateSingleUrl(singleWrapped, LinkSource.MANUAL, recordForDedup = false)
        assertTrue(singleRes is LinkDetectionResult.Detected)
        assertEquals(
            "https://www.tiktok.com/@user/video/7321987654321098765",
            (singleRes as LinkDetectionResult.Detected).link.normalizedUrl
        )
    }

    @Test
    fun `rejects insecure, spoofed, credentialed, ip literal, non-443, and traversal TikTok and Facebook urls`() {
        val detector = SocialLinkDetector()
        val invalid = listOf(
            "http://vt.tiktok.com/ZSYabc123/",
            "http://www.facebook.com/watch/?v=123456789012345",
            "https://tiktok.com.evil.example/video/1234567890",
            "https://facebook.com.evil.example/reel/1234567890",
            "https://user:pass@www.tiktok.com/@a/video/1234567890",
            "https://user:pass@www.facebook.com/reel/1234567890",
            "https://www.tiktok.com:8443/@a/video/1234567890",
            "https://www.facebook.com:8443/reel/1234567890",
            "https://www.tiktok.com/@a/video/../../secret",
            "https://www.facebook.com/reel/../../secret",
            "https://127.0.0.1/watch?v=123456789012345"
        )
        invalid.forEach { raw ->
            val res = detector.detectFromText(raw, LinkSource.SHARE_INTENT, recordForDedup = false)
            assertTrue("Expected Invalid for $raw, got $res", res is LinkDetectionResult.Invalid)
        }
        assertTrue(SocialLinkDetector.SUPPORTED_PLATFORMS_LABEL.contains("TikTok"))
        assertTrue(SocialLinkDetector.SUPPORTED_PLATFORMS_LABEL.contains("Facebook"))
        assertTrue(SocialLinkDetector.SUPPORTED_PLATFORMS_SUMMARY.contains("TikTok"))
        assertTrue(SocialLinkDetector.SUPPORTED_PLATFORMS_SUMMARY.contains("Facebook"))
    }

    @Test
    fun `share intent extractor falls back to ClipData text and HTTP(S) URI when extras are missing`() {
        val textItem = mockk<ClipData.Item>(relaxed = true)
        every { textItem.text } returns "https://vt.tiktok.com/ZSYclip01/"
        every { textItem.uri } returns null
        val textClip = mockk<ClipData>(relaxed = true)
        every { textClip.itemCount } returns 1
        every { textClip.getItemAt(0) } returns textItem

        val sendWithClipText = mockk<Intent>(relaxed = true)
        every { sendWithClipText.action } returns Intent.ACTION_SEND
        every { sendWithClipText.getStringExtra(Intent.EXTRA_TEXT) } returns null
        every { sendWithClipText.getCharSequenceExtra(Intent.EXTRA_TEXT) } returns null
        every { sendWithClipText.getStringExtra(Intent.EXTRA_SUBJECT) } returns null
        every { sendWithClipText.clipData } returns textClip
        assertEquals(
            "https://vt.tiktok.com/ZSYclip01/",
            ShareIntentReceiver.extractSharedText(sendWithClipText)
        )

        val fbUri = mockk<Uri>(relaxed = true)
        every { fbUri.toString() } returns "https://www.facebook.com/share/r/ClipUri01/"
        val uriItem = mockk<ClipData.Item>(relaxed = true)
        every { uriItem.text } returns null
        every { uriItem.uri } returns fbUri
        val uriClip = mockk<ClipData>(relaxed = true)
        every { uriClip.itemCount } returns 1
        every { uriClip.getItemAt(0) } returns uriItem

        val sendWithClipUri = mockk<Intent>(relaxed = true)
        every { sendWithClipUri.action } returns Intent.ACTION_SEND
        every { sendWithClipUri.getStringExtra(Intent.EXTRA_TEXT) } returns null
        every { sendWithClipUri.getCharSequenceExtra(Intent.EXTRA_TEXT) } returns null
        every { sendWithClipUri.getStringExtra(Intent.EXTRA_SUBJECT) } returns null
        every { sendWithClipUri.clipData } returns uriClip
        assertEquals(
            "https://www.facebook.com/share/r/ClipUri01/",
            ShareIntentReceiver.extractSharedText(sendWithClipUri)
        )

        val contentUri = mockk<Uri>(relaxed = true)
        every { contentUri.toString() } returns "content://com.example.provider/item/1"
        val nonHttpItem = mockk<ClipData.Item>(relaxed = true)
        every { nonHttpItem.text } returns null
        every { nonHttpItem.uri } returns contentUri
        val nonHttpClip = mockk<ClipData>(relaxed = true)
        every { nonHttpClip.itemCount } returns 1
        every { nonHttpClip.getItemAt(0) } returns nonHttpItem

        val sendWithContentUri = mockk<Intent>(relaxed = true)
        every { sendWithContentUri.action } returns Intent.ACTION_SEND
        every { sendWithContentUri.getStringExtra(Intent.EXTRA_TEXT) } returns null
        every { sendWithContentUri.getCharSequenceExtra(Intent.EXTRA_TEXT) } returns null
        every { sendWithContentUri.getStringExtra(Intent.EXTRA_SUBJECT) } returns null
        every { sendWithContentUri.clipData } returns nonHttpClip
        assertNull(ShareIntentReceiver.extractSharedText(sendWithContentUri))
    }

    @Test
    fun `clipboard handler handles sequential detection across all four platforms`() {
        var now = 1_000L
        val detector = SocialLinkDetector(dedupWindowMs = 60_000L, clock = { now })
        var clip = ""
        val handler = ClipboardLinkHandler(detector) { clip }

        val inputs = listOf(
            "https://www.instagram.com/reel/ClipIg0001/" to MediaPlatform.INSTAGRAM,
            "https://youtu.be/ClipYt00001" to MediaPlatform.YOUTUBE,
            "https://vt.tiktok.com/ZSYclipTT/" to MediaPlatform.TIKTOK,
            "https://fb.watch/ClipFb0001/" to MediaPlatform.FACEBOOK
        )

        inputs.forEach { (url, expectedPlatform) ->
            clip = url
            now += 100L
            val first = handler.checkClipboardOnce(skipIfPreviouslyHandled = true)
            assertTrue(first is LinkDetectionResult.Detected)
            assertEquals(expectedPlatform, (first as LinkDetectionResult.Detected).link.platform)

            val dup = handler.checkClipboardOnce(skipIfPreviouslyHandled = true)
            assertTrue(dup is LinkDetectionResult.Duplicate)

            val recheck = handler.checkClipboardOnce(skipIfPreviouslyHandled = false)
            assertTrue(recheck is LinkDetectionResult.Detected)
        }
    }

    @Test
    fun `state manager isolates activeRecordId, metadata, and formatId when switching platforms`() {
        val manager = DownloadStateManager()
        val igLink = DetectedSocialLink(
            platform = MediaPlatform.INSTAGRAM,
            originalUrl = "https://www.instagram.com/reel/IgLeak001/",
            normalizedUrl = "https://www.instagram.com/reel/IgLeak001/",
            mediaId = "IgLeak001",
            mediaType = MediaType.REEL,
            source = LinkSource.SHARE_INTENT,
            detectedAtMs = 1_000L
        )
        val ttLink = DetectedSocialLink(
            platform = MediaPlatform.TIKTOK,
            originalUrl = "https://vt.tiktok.com/ZSYnoLeak/",
            normalizedUrl = "https://vt.tiktok.com/ZSYnoLeak/",
            mediaId = "ZSYnoLeak",
            mediaType = MediaType.VIDEO,
            source = LinkSource.SHARE_INTENT,
            detectedAtMs = 2_000L
        )

        val igMeta = sampleMetadata(MediaPlatform.INSTAGRAM, igLink.normalizedUrl, igLink.mediaId, MediaType.REEL)
        val igFailed = sampleRecord(
            id = "ig_record_99",
            platform = MediaPlatform.INSTAGRAM,
            url = igLink.normalizedUrl,
            postId = igLink.mediaId,
            status = DownloadStatus.FAILED,
            errorCode = "NETWORK_TIMEOUT"
        )
        manager.updateFromDownloadRecord(igLink, igFailed, igMeta)

        // Switching to a TikTok error MUST NOT inherit Instagram's recordId/metadata/formatId
        manager.markError(ttLink, "NETWORK_ERROR", "TikTok inspect timeout", retryable = true)
        val ttErr = manager.state.value as FloatingPopupUiState.Error
        assertEquals(MediaPlatform.TIKTOK, ttErr.link.platform)
        assertEquals(1, ttErr.attempt)
        assertNull(ttErr.activeRecordId)
        assertNull(ttErr.metadata)
        assertNull(ttErr.selectedFormatId)

        // Same-link retry error increments attempt and retains metadata
        val fbLink = DetectedSocialLink(
            platform = MediaPlatform.FACEBOOK,
            originalUrl = "https://fb.watch/FbSame01/",
            normalizedUrl = "https://fb.watch/FbSame01/",
            mediaId = "FbSame01",
            mediaType = MediaType.VIDEO,
            source = LinkSource.SHARE_INTENT,
            detectedAtMs = 3_000L
        )
        val fbMeta = sampleMetadata(MediaPlatform.FACEBOOK, fbLink.normalizedUrl, fbLink.mediaId, targetFolder = "Facebook")
        manager.markReady(fbLink, fbMeta, "audio_m4a")
        manager.markError(fbLink, "TIMEOUT", "First failure", retryable = true)
        val fbErr1 = manager.state.value as FloatingPopupUiState.Error
        assertNotNull(fbErr1.metadata)
        assertEquals("audio_m4a", fbErr1.selectedFormatId)
        manager.markError(fbLink, "TIMEOUT", "Second failure", retryable = true)
        assertEquals(2, (manager.state.value as FloatingPopupUiState.Error).attempt)
    }

    @Test
    fun `controller runs full inspect, download, detach-resume, and isolated retry across all four platforms`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val repo = FakeRepository()
        val stateManager = DownloadStateManager()
        val detector = SocialLinkDetector()
        val directHandler = MediaDownloadHandler(
            stateManager = stateManager,
            gateway = noOpGateway(),
            ioDispatcher = dispatcher,
            scope = scope
        )
        val controller = FloatingPopupMediaController(
            repository = repo,
            stateManager = stateManager,
            directDownloadHandler = directHandler,
            linkDetector = detector,
            preferencesProvider = { UserPreferences(defaultFormatId = "hd_1080p") },
            ioDispatcher = dispatcher,
            scope = scope
        )

        val platforms = listOf(
            Triple(MediaPlatform.INSTAGRAM, "https://www.instagram.com/reel/RegIg001/", null to "Downloads/InstaFlow"),
            Triple(MediaPlatform.YOUTUBE, "https://www.youtube.com/watch?v=RegYt000001", "Youtube" to "Downloads/InstaFlow/Youtube"),
            Triple(MediaPlatform.TIKTOK, "https://www.tiktok.com/@demo/video/7321987654321098765", "TikTok" to "Downloads/InstaFlow/TikTok"),
            Triple(MediaPlatform.FACEBOOK, "https://www.facebook.com/reel/987654321012345", "Facebook" to "Downloads/InstaFlow/Facebook")
        )

        platforms.forEachIndexed { idx, (platform, url, folderPair) ->
            val (subFolder, expectedDest) = folderPair
            val postId = "id_$idx"
            val meta = sampleMetadata(platform, url, postId, targetFolder = subFolder)
            repo.inspectHandlers[url] = AppResult.Success(meta)
            val queued = sampleRecord(
                id = "rec_$idx",
                platform = platform,
                url = url,
                postId = postId,
                status = DownloadStatus.QUEUED,
                progress = 5,
                updatedAtMs = 100L + idx * 10
            )
            repo.enqueueResult = AppResult.Success(queued)

            val detected = controller.inspectRawInput(url)
            assertNotNull("Expected valid link for $platform", detected)
            runCurrent()

            val ready = stateManager.state.value as FloatingPopupUiState.Ready
            assertEquals(platform, ready.link.platform)
            assertEquals(expectedDest, FloatingPopupMediaController.destinationLabelFor(platform))

            controller.startSelectedDownload()
            runCurrent()
            assertTrue(stateManager.state.value is FloatingPopupUiState.Downloading)

            // Detach and resume tracking should continue synchronizing progress
            controller.onOverlayDetached(cancelDirectDownload = false)
            controller.resumeTrackingIfActive()
            runCurrent()

            val completed = queued.copy(
                status = DownloadStatus.COMPLETED,
                progress = 100,
                localUri = "content://media/external/video/media/${10 + idx}",
                lifecycleStage = "COMPLETED",
                updatedAtEpochMs = 200L + idx * 10
            )
            repo.historyFlow.value = listOf(completed)
            runCurrent()

            val success = stateManager.state.value as FloatingPopupUiState.Success
            assertEquals(platform, success.link.platform)
            assertEquals(expectedDest, success.savedLocationLabel)
        }

        // Verify retrying a failed TikTok inspection after an Instagram success re-inspects TikTok
        val failingTtUrl = "https://vt.tiktok.com/ZSYretryTT/"
        val ttLink = (detector.validateSingleUrl(failingTtUrl, LinkSource.SHARE_INTENT) as LinkDetectionResult.Detected).link
        controller.inspectLink(ttLink)
        runCurrent()
        assertTrue(stateManager.state.value is FloatingPopupUiState.Error)
        val beforeCalls = repo.inspectedUrls.size
        controller.retryLastAction()
        runCurrent()
        assertEquals(beforeCalls + 1, repo.inspectedUrls.size)
        assertEquals(failingTtUrl, repo.inspectedUrls.last())
        assertTrue(repo.retriedJobIds.isEmpty())

        // Verify cross-platform retry guard even if a stale Instagram FAILED record is followed directly by TikTok markError
        val staleIgUrl = "https://www.instagram.com/reel/StaleIg99/"
        val staleIgLink = (detector.validateSingleUrl(staleIgUrl, LinkSource.SHARE_INTENT) as LinkDetectionResult.Detected).link
        val staleIgMeta = sampleMetadata(MediaPlatform.INSTAGRAM, staleIgUrl, "StaleIg99", MediaType.REEL)
        val staleIgFailed = sampleRecord(
            id = "stale_ig_rec",
            platform = MediaPlatform.INSTAGRAM,
            url = staleIgUrl,
            postId = "StaleIg99",
            status = DownloadStatus.FAILED,
            errorCode = "NETWORK_TIMEOUT",
            updatedAtMs = 500L
        )
        stateManager.updateFromDownloadRecord(staleIgLink, staleIgFailed, staleIgMeta)
        stateManager.markError(ttLink, "NETWORK_ERROR", "Direct TikTok failure", retryable = true)
        val beforeGuardCalls = repo.inspectedUrls.size
        controller.retryLastAction()
        runCurrent()
        assertEquals(beforeGuardCalls + 1, repo.inspectedUrls.size)
        assertEquals(failingTtUrl, repo.inspectedUrls.last())
        assertTrue(repo.retriedJobIds.isEmpty())
    }

    @Test
    fun `state projector and MediaDownloadHandler subfolder mapping stay consistent across all platforms`() {
        assertEquals("InstaFlow", MediaDownloadHandler.subFolderFor(MediaPlatform.INSTAGRAM))
        assertEquals("InstaFlow/Youtube", MediaDownloadHandler.subFolderFor(MediaPlatform.YOUTUBE))
        assertEquals("InstaFlow/TikTok", MediaDownloadHandler.subFolderFor(MediaPlatform.TIKTOK))
        assertEquals("InstaFlow/Facebook", MediaDownloadHandler.subFolderFor(MediaPlatform.FACEBOOK))

        assertEquals(
            "instagram.com",
            FloatingUiStateProjector.project(FloatingPopupUiState.Hidden, MediaPlatform.INSTAGRAM).originDomain
        )
        assertEquals(
            "youtube.com",
            FloatingUiStateProjector.project(FloatingPopupUiState.Hidden, MediaPlatform.YOUTUBE).originDomain
        )
        assertEquals(
            "tiktok.com",
            FloatingUiStateProjector.project(FloatingPopupUiState.Hidden, MediaPlatform.TIKTOK).originDomain
        )
        assertEquals(
            "facebook.com",
            FloatingUiStateProjector.project(FloatingPopupUiState.Hidden, MediaPlatform.FACEBOOK).originDomain
        )
    }
}
