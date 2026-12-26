package com.instaflow.hasyim56.floating

import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.domain.repository.MediaRepository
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
class FloatingPopupMediaControllerTest {

    private open class FakeMediaRepository : MediaRepository {
        val historyFlow = MutableStateFlow<List<DownloadRecord>>(emptyList())
        var inspectResult: AppResult<MediaMetadata>? = null
        var enqueueResult: AppResult<DownloadRecord>? = null
        var retryResult: AppResult<DownloadRecord>? = null
        var cancelResult: AppResult<Unit> = AppResult.Success(Unit)

        var inspectCalls = 0
        var lastInspectedUrl: String? = null
        var enqueueCalls = 0
        var lastEnqueuedFormatId: String? = null
        val cancelledJobIds = mutableListOf<String>()
        val retriedJobIds = mutableListOf<String>()

        open override suspend fun inspectMedia(url: String): AppResult<MediaMetadata> {
            inspectCalls++
            lastInspectedUrl = url
            return inspectResult ?: AppResult.Error("NOT_CONFIGURED", "No inspect result configured")
        }

        override suspend fun enqueueDownload(
            metadata: MediaMetadata,
            formatId: String,
            audioTrackId: String?
        ): AppResult<DownloadRecord> {
            enqueueCalls++
            lastEnqueuedFormatId = formatId
            return enqueueResult ?: AppResult.Error("NOT_CONFIGURED", "No enqueue result configured")
        }

        override suspend fun cancelDownload(jobId: String): AppResult<Unit> {
            cancelledJobIds.add(jobId)
            return cancelResult
        }

        override suspend fun retryDownload(jobId: String): AppResult<DownloadRecord> {
            retriedJobIds.add(jobId)
            return retryResult ?: AppResult.Error("NOT_CONFIGURED", "No retry result configured")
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

    private fun noOpGateway(onEnqueue: () -> Unit = {}): DownloadGateway = object : DownloadGateway {
        override fun enqueue(request: DirectMediaDownloadRequest, subFolder: String): Result<Long> {
            onEnqueue()
            return Result.success(1L)
        }
        override fun query(downloadId: Long): ManagedDownloadSnapshot? = null
        override fun cancel(downloadId: Long): Boolean = true
    }

    private fun sampleFormats() = listOf(
        MediaFormat(
            id = "hd_1080p",
            label = "1080p Full HD",
            container = "mp4",
            resolution = "1080x1920",
            codec = "h264",
            sizeBytes = 12_500_000L,
            hasAudio = true,
            isAudioOnly = false
        ),
        MediaFormat(
            id = "sd_480p",
            label = "480p SD",
            container = "mp4",
            resolution = "480x854",
            codec = "h264",
            sizeBytes = 4_200_000L,
            hasAudio = true,
            isAudioOnly = false,
            sizeEstimated = true
        ),
        MediaFormat(
            id = "audio_m4a",
            label = "Audio M4A",
            container = "m4a",
            resolution = "audio",
            codec = "aac",
            sizeBytes = 1_800_000L,
            hasAudio = true,
            isAudioOnly = true
        )
    )

    private fun sampleMetadata(
        platform: MediaPlatform = MediaPlatform.YOUTUBE,
        formats: List<MediaFormat> = sampleFormats(),
        caption: String = "Amazing Demo Video\nSecond line caption"
    ) = MediaMetadata(
        postId = if (platform == MediaPlatform.YOUTUBE) "dQw4w9WgXcQ" else "C8xYzDemo01",
        normalizedUrl = if (platform == MediaPlatform.YOUTUBE) {
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        } else {
            "https://www.instagram.com/reel/C8xYzDemo01/"
        },
        mediaType = if (platform == MediaPlatform.YOUTUBE) MediaType.VIDEO else MediaType.REEL,
        authorHandle = "@creator",
        authorName = "Creator Channel",
        caption = caption,
        thumbnailUrl = "https://cdn.example.org/thumb.jpg",
        durationSec = 125.0,
        publishedAt = "2026-01-01",
        sourceMode = "embedded",
        requiresAuth = false,
        formats = formats,
        platform = platform
    )

    private fun sampleRecord(
        id: String = "job-101",
        normalizedUrl: String = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
        status: DownloadStatus = DownloadStatus.QUEUED,
        progress: Int = 0,
        lifecycleStage: String = status.name,
        formatId: String = "hd_1080p",
        container: String = "mp4",
        localUri: String? = null,
        fileName: String? = null,
        errorCode: String? = null,
        errorMessage: String? = null
    ) = DownloadRecord(
        id = id,
        postId = "dQw4w9WgXcQ",
        normalizedUrl = normalizedUrl,
        mediaType = MediaType.VIDEO,
        formatId = formatId,
        formatLabel = "1080p Full HD",
        container = container,
        authorHandle = "@creator",
        caption = "Amazing Demo Video",
        status = status,
        progress = progress,
        bytesDownloaded = if (progress > 0) 1_000_000L else 0L,
        totalBytes = 10_000_000L,
        attempt = 1,
        localUri = localUri,
        fileName = fileName,
        errorCode = errorCode,
        errorMessage = errorMessage,
        createdAtEpochMs = 1000L,
        updatedAtEpochMs = 2000L,
        thumbnailUrl = "https://cdn.example.org/thumb.jpg",
        lifecycleStage = lifecycleStage
    )

    private fun igLink(id: String = "C8xYzDemo01") = DetectedSocialLink(
        platform = MediaPlatform.INSTAGRAM,
        originalUrl = "https://www.instagram.com/reel/$id/",
        normalizedUrl = "https://www.instagram.com/reel/$id/",
        mediaId = id,
        mediaType = MediaType.REEL,
        source = LinkSource.SHARE_INTENT,
        detectedAtMs = 100L,
        isDirectMediaUrl = false
    )

    private fun ytLink(id: String = "dQw4w9WgXcQ") = DetectedSocialLink(
        platform = MediaPlatform.YOUTUBE,
        originalUrl = "https://youtu.be/$id",
        normalizedUrl = "https://www.youtube.com/watch?v=$id",
        mediaId = id,
        mediaType = MediaType.VIDEO,
        source = LinkSource.MANUAL,
        detectedAtMs = 200L,
        isDirectMediaUrl = false
    )

    @Test
    fun `inspectRawInput validates YouTube url and populates Ready state with preferred m4a format`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val stateManager = DownloadStateManager()
        val repo = FakeMediaRepository().apply {
            inspectResult = AppResult.Success(sampleMetadata(MediaPlatform.YOUTUBE))
        }
        val handler = MediaDownloadHandler(stateManager, noOpGateway(), ioDispatcher = dispatcher, scope = scope)
        val controller = FloatingPopupMediaController(
            repository = repo,
            stateManager = stateManager,
            directDownloadHandler = handler,
            linkDetector = SocialLinkDetector(),
            preferencesProvider = { UserPreferences(outputFormat = "m4a", defaultFormatId = "hd_1080p") },
            ioDispatcher = dispatcher,
            scope = scope
        )

        val detected = controller.inspectRawInput("https://youtu.be/dQw4w9WgXcQ")
        assertNotNull(detected)
        assertEquals(MediaPlatform.YOUTUBE, detected!!.platform)
        assertTrue(stateManager.state.value is FloatingPopupUiState.Inspecting)

        scope.runCurrent()

        val ready = stateManager.state.value as FloatingPopupUiState.Ready
        assertEquals("audio_m4a", ready.selectedFormatId)
        assertEquals(3, ready.metadata.formats.size)
        assertEquals(1, repo.inspectCalls)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", repo.lastInspectedUrl)

        controller.dispose()
    }

    @Test
    fun `inspectRawInput rejects invalid text without calling repository`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val stateManager = DownloadStateManager()
        val repo = FakeMediaRepository()
        val handler = MediaDownloadHandler(stateManager, noOpGateway(), ioDispatcher = dispatcher, scope = scope)
        val controller = FloatingPopupMediaController(
            repository = repo,
            stateManager = stateManager,
            directDownloadHandler = handler,
            linkDetector = SocialLinkDetector(),
            ioDispatcher = dispatcher,
            scope = scope
        )

        assertNull(controller.inspectRawInput("   "))
        assertNull(controller.inspectRawInput("https://example.org/not-social"))
        scope.runCurrent()
        assertEquals(0, repo.inspectCalls)

        controller.dispose()
    }

    @Test
    fun `selectFormat enforces valid format ids and locks while starting download`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val stateManager = DownloadStateManager()
        val repo = FakeMediaRepository().apply {
            inspectResult = AppResult.Success(sampleMetadata(MediaPlatform.INSTAGRAM))
        }
        val handler = MediaDownloadHandler(stateManager, noOpGateway(), ioDispatcher = dispatcher, scope = scope)
        val controller = FloatingPopupMediaController(
            repository = repo,
            stateManager = stateManager,
            directDownloadHandler = handler,
            linkDetector = SocialLinkDetector(),
            ioDispatcher = dispatcher,
            scope = scope
        )

        controller.inspectLink(igLink())
        scope.runCurrent()

        assertTrue(controller.selectFormat("sd_480p"))
        assertEquals("sd_480p", (stateManager.state.value as FloatingPopupUiState.Ready).selectedFormatId)

        assertFalse(controller.selectFormat("nonexistent_format"))
        assertEquals("sd_480p", (stateManager.state.value as FloatingPopupUiState.Ready).selectedFormatId)

        stateManager.markStartingDownload(true)
        assertFalse(controller.selectFormat("hd_1080p"))
        assertEquals("sd_480p", (stateManager.state.value as FloatingPopupUiState.Ready).selectedFormatId)

        controller.dispose()
    }

    @Test
    fun `startSelectedDownload enqueues via repository and syncs history progress through completion`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val stateManager = DownloadStateManager()
        var directGatewayEnqueued = false
        val initialRecord = sampleRecord(status = DownloadStatus.QUEUED, progress = 0, lifecycleStage = "QUEUED")
        val repo = FakeMediaRepository().apply {
            inspectResult = AppResult.Success(sampleMetadata(MediaPlatform.YOUTUBE))
            enqueueResult = AppResult.Success(initialRecord)
        }
        val handler = MediaDownloadHandler(
            stateManager = stateManager,
            gateway = noOpGateway { directGatewayEnqueued = true },
            ioDispatcher = dispatcher,
            scope = scope
        )
        val controller = FloatingPopupMediaController(
            repository = repo,
            stateManager = stateManager,
            directDownloadHandler = handler,
            linkDetector = SocialLinkDetector(),
            ioDispatcher = dispatcher,
            scope = scope
        )

        controller.inspectLink(ytLink())
        scope.runCurrent()
        assertTrue(controller.selectFormat("sd_480p"))

        controller.startSelectedDownload()
        scope.runCurrent()

        assertFalse(directGatewayEnqueued)
        assertEquals(1, repo.enqueueCalls)
        assertEquals("sd_480p", repo.lastEnqueuedFormatId)
        val queued = stateManager.state.value as FloatingPopupUiState.Downloading
        assertEquals("job-101", queued.activeRecordId)

        repo.historyFlow.value = listOf(
            sampleRecord(status = DownloadStatus.FETCHING, progress = 42, lifecycleStage = "FETCHING")
        )
        scope.runCurrent()
        val fetching = stateManager.state.value as FloatingPopupUiState.Downloading
        assertEquals(42, fetching.progressPercent)

        repo.historyFlow.value = listOf(
            sampleRecord(status = DownloadStatus.PROCESSING, progress = 88, lifecycleStage = "MERGING")
        )
        scope.runCurrent()
        val merging = stateManager.state.value as FloatingPopupUiState.Downloading
        assertEquals("Merging video & audio streams...", merging.statusMessage)

        repo.historyFlow.value = listOf(
            sampleRecord(
                status = DownloadStatus.COMPLETED,
                progress = 100,
                lifecycleStage = "COMPLETED",
                localUri = "content://media/external/video/media/999",
                fileName = "youtube_dQw4w9WgXcQ.mp4"
            )
        )
        scope.runCurrent()
        val success = stateManager.state.value as FloatingPopupUiState.Success
        assertEquals("Downloads/InstaFlow/Youtube", success.savedLocationLabel)
        assertEquals("youtube_dQw4w9WgXcQ.mp4", success.fileName)
        assertEquals("content://media/external/video/media/999", success.outputUri)

        controller.dispose()
    }

    @Test
    fun `cancelActiveDownload and retryLastAction delegate to repository for tracked record`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val stateManager = DownloadStateManager()
        val failedRecord = sampleRecord(
            status = DownloadStatus.FAILED,
            progress = 10,
            errorCode = "TIMEOUT",
            errorMessage = "Connection timed out"
        )
        val repo = FakeMediaRepository().apply {
            inspectResult = AppResult.Success(sampleMetadata(MediaPlatform.YOUTUBE))
            enqueueResult = AppResult.Success(sampleRecord(status = DownloadStatus.FETCHING, progress = 10))
            retryResult = AppResult.Success(sampleRecord(status = DownloadStatus.QUEUED, progress = 0))
        }
        val handler = MediaDownloadHandler(stateManager, noOpGateway(), ioDispatcher = dispatcher, scope = scope)
        val controller = FloatingPopupMediaController(
            repository = repo,
            stateManager = stateManager,
            directDownloadHandler = handler,
            linkDetector = SocialLinkDetector(),
            ioDispatcher = dispatcher,
            scope = scope
        )

        controller.inspectLink(ytLink())
        scope.runCurrent()
        controller.startSelectedDownload()
        scope.runCurrent()

        controller.cancelActiveDownload()
        scope.runCurrent()
        assertEquals(listOf("job-101"), repo.cancelledJobIds)

        repo.historyFlow.value = listOf(failedRecord)
        scope.runCurrent()
        val err = stateManager.state.value as FloatingPopupUiState.Error
        assertEquals("TIMEOUT", err.errorCode)
        assertEquals("job-101", err.activeRecordId)

        controller.retryLastAction()
        scope.runCurrent()
        assertEquals(listOf("job-101"), repo.retriedJobIds)
        assertTrue(stateManager.state.value is FloatingPopupUiState.Downloading)

        controller.dispose()
    }

    @Test
    fun `inspectLink reports NO_FORMATS when metadata has no downloadable formats`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val stateManager = DownloadStateManager()
        val repo = FakeMediaRepository().apply {
            inspectResult = AppResult.Success(sampleMetadata(MediaPlatform.INSTAGRAM, formats = emptyList()))
        }
        val handler = MediaDownloadHandler(stateManager, noOpGateway(), ioDispatcher = dispatcher, scope = scope)
        val controller = FloatingPopupMediaController(
            repository = repo,
            stateManager = stateManager,
            directDownloadHandler = handler,
            linkDetector = SocialLinkDetector(),
            ioDispatcher = dispatcher,
            scope = scope
        )

        controller.inspectLink(igLink())
        scope.runCurrent()

        val err = stateManager.state.value as FloatingPopupUiState.Error
        assertEquals("NO_FORMATS", err.errorCode)
        assertTrue(err.retryable)

        controller.dispose()
    }

    @Test
    fun `onOverlayDetached detaches observer without cancelling active WorkManager download`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val stateManager = DownloadStateManager()
        val repo = FakeMediaRepository().apply {
            inspectResult = AppResult.Success(sampleMetadata(MediaPlatform.YOUTUBE))
            enqueueResult = AppResult.Success(sampleRecord(status = DownloadStatus.FETCHING, progress = 20))
        }
        val handler = MediaDownloadHandler(stateManager, noOpGateway(), ioDispatcher = dispatcher, scope = scope)
        val controller = FloatingPopupMediaController(
            repository = repo,
            stateManager = stateManager,
            directDownloadHandler = handler,
            linkDetector = SocialLinkDetector(),
            ioDispatcher = dispatcher,
            scope = scope
        )

        controller.inspectLink(ytLink())
        scope.runCurrent()
        controller.startSelectedDownload()
        scope.runCurrent()

        controller.onOverlayDetached(cancelDirectDownload = false)
        assertTrue(repo.cancelledJobIds.isEmpty())

        repo.historyFlow.value = listOf(sampleRecord(status = DownloadStatus.FETCHING, progress = 65))
        scope.runCurrent()
        // Observer was detached, so popup state remains at last observed value until re-attached.
        assertEquals(20, (stateManager.state.value as FloatingPopupUiState.Downloading).progressPercent)

        controller.resumeTrackingIfActive()
        scope.runCurrent()
        assertEquals(65, (stateManager.state.value as FloatingPopupUiState.Downloading).progressPercent)

        controller.dispose()
    }

    @Test
    fun `destination labels and formatting helpers produce consistent user facing strings`() {
        val imageFormat = MediaFormat(
            id = "original_image",
            label = "Original JPG",
            container = "jpg",
            resolution = "1080x1350",
            codec = "jpeg",
            sizeBytes = 512_000L,
            hasAudio = false,
            isAudioOnly = false
        )
        assertEquals("Downloads/InstaFlow/Youtube", FloatingPopupMediaController.destinationLabelFor(MediaPlatform.YOUTUBE))
        assertEquals("Downloads/InstaFlow/InstaFlow_Images", FloatingPopupMediaController.destinationLabelFor(MediaPlatform.INSTAGRAM, imageFormat))
        assertEquals("Downloads/InstaFlow", FloatingPopupMediaController.destinationLabelFor(MediaPlatform.INSTAGRAM, sampleFormats().first()))

        assertEquals("2:05", FloatingPopupMediaController.formatDurationSec(125.0))
        assertEquals("1:01:01", FloatingPopupMediaController.formatDurationSec(3661.0))
        assertEquals("", FloatingPopupMediaController.formatDurationSec(0.0))

        assertEquals("Size pending", FloatingPopupMediaController.formatSizeBytes(0L))
        assertEquals("512 B", FloatingPopupMediaController.formatSizeBytes(512L))
        assertEquals("~2.0 KB", FloatingPopupMediaController.formatSizeBytes(2048L, estimated = true))
        assertEquals("1.50 MB", FloatingPopupMediaController.formatSizeBytes((1.5 * 1024 * 1024).toLong()))

        assertEquals("Amazing Demo Video", FloatingPopupMediaController.buildDisplayTitle(sampleMetadata()))
        assertEquals(
            "Creator Channel · REEL",
            FloatingPopupMediaController.buildDisplayTitle(sampleMetadata(MediaPlatform.INSTAGRAM, caption = "   "))
        )
    }

    @Test
    fun `cancelInspection transitions Inspecting state to retryable CANCELLED and ignores stale completion`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val stateManager = DownloadStateManager()
        val deferred = kotlinx.coroutines.CompletableDeferred<AppResult<MediaMetadata>>()
        val repo = object : FakeMediaRepository() {
            override suspend fun inspectMedia(url: String): AppResult<MediaMetadata> {
                inspectCalls += 1
                lastInspectedUrl = url
                return deferred.await()
            }
        }
        val handler = MediaDownloadHandler(stateManager, noOpGateway(), ioDispatcher = dispatcher, scope = scope)
        val controller = FloatingPopupMediaController(
            repository = repo,
            stateManager = stateManager,
            directDownloadHandler = handler,
            linkDetector = SocialLinkDetector(),
            ioDispatcher = dispatcher,
            scope = scope
        )

        controller.inspectLink(igLink())
        assertTrue(stateManager.state.value is FloatingPopupUiState.Inspecting)

        controller.cancelInspection()
        val err = stateManager.state.value as FloatingPopupUiState.Error
        assertEquals("CANCELLED", err.errorCode)
        assertTrue(err.retryable)

        // Late completion from cancelled call must NOT overwrite CANCELLED state
        deferred.complete(AppResult.Success(sampleMetadata(MediaPlatform.INSTAGRAM)))
        scope.runCurrent()
        assertTrue(stateManager.state.value is FloatingPopupUiState.Error)
        assertEquals("CANCELLED", (stateManager.state.value as FloatingPopupUiState.Error).errorCode)

        controller.dispose()
    }

    @Test
    fun `DownloadStateManager marks terminal error codes as non-retryable`() {
        val stateManager = DownloadStateManager()
        val link = igLink()

        stateManager.updateFromDownloadRecord(
            link = link,
            record = sampleRecord(status = DownloadStatus.FAILED, errorCode = "ACCESS_DENIED", errorMessage = "Private post")
        )
        val denied = stateManager.state.value as FloatingPopupUiState.Error
        assertFalse(denied.retryable)

        stateManager.updateFromDownloadRecord(
            link = link,
            record = sampleRecord(status = DownloadStatus.FAILED, errorCode = "TIMEOUT", errorMessage = "Connection timed out")
        )
        val timeout = stateManager.state.value as FloatingPopupUiState.Error
        assertTrue(timeout.retryable)
    }
}
