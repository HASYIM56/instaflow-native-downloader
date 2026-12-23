package com.instaflow.hasyim56.floating

import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadStateAndHandlerTest {

    private fun igPageLink(id: String = "C8xYzDemo01") = DetectedSocialLink(
        platform = MediaPlatform.INSTAGRAM,
        originalUrl = "https://www.instagram.com/reel/$id/",
        normalizedUrl = "https://www.instagram.com/reel/$id/",
        mediaId = id,
        mediaType = MediaType.REEL,
        source = LinkSource.SHARE_INTENT,
        detectedAtMs = 1_000L,
        isDirectMediaUrl = false
    )

    private fun directYtLink() = DetectedSocialLink(
        platform = MediaPlatform.YOUTUBE,
        originalUrl = "https://cdn.example.org/videos/sample_clip.mp4",
        normalizedUrl = "https://cdn.example.org/videos/sample_clip.mp4",
        mediaId = "dQw4w9WgXcQ",
        mediaType = MediaType.VIDEO,
        source = LinkSource.MANUAL,
        detectedAtMs = 2_000L,
        isDirectMediaUrl = true
    )

    @Test
    fun `state manager enforces duplicate suppression, progress clamping, and retry counter`() {
        val manager = DownloadStateManager()
        val link = igPageLink()

        assertTrue(manager.showDetected(link))
        assertFalse(manager.showDetected(link))

        manager.markDownloading(link, downloadId = 7L, progressPercent = 140, bytesDownloaded = -10L, totalBytes = 100L)
        val dl = manager.state.value as FloatingPopupUiState.Downloading
        assertEquals(100, dl.progressPercent)
        assertEquals(0L, dl.bytesDownloaded)
        assertFalse(manager.showDetected(link))

        manager.markError(link, "ERROR_HTTP_DATA_ERROR", "Dropped", retryable = true)
        assertEquals(1, (manager.state.value as FloatingPopupUiState.Error).attempt)
        manager.markError(link, "ERROR_HTTP_DATA_ERROR", "Dropped again", retryable = true)
        assertEquals(2, (manager.state.value as FloatingPopupUiState.Error).attempt)

        manager.dismiss()
        assertTrue(manager.state.value is FloatingPopupUiState.Hidden)
    }

    @Test
    fun `handler refuses to send Instagram or YouTube webpage urls straight to DownloadManager`() = runTest {
        val stateManager = DownloadStateManager()
        var enqueueCalled = false
        val fakeGateway = object : DownloadGateway {
            override fun enqueue(request: DirectMediaDownloadRequest, subFolder: String): Result<Long> {
                enqueueCalled = true
                return Result.success(1L)
            }
            override fun query(downloadId: Long): ManagedDownloadSnapshot? = null
            override fun cancel(downloadId: Long): Boolean = true
        }
        val dispatcher = StandardTestDispatcher(testScheduler)
        val handler = MediaDownloadHandler(
            stateManager = stateManager,
            gateway = fakeGateway,
            pollIntervalMs = 10L,
            ioDispatcher = dispatcher,
            scope = this
        )

        handler.startDownload(igPageLink())
        runCurrent()

        assertFalse(enqueueCalled)
        val err = stateManager.state.value as FloatingPopupUiState.Error
        assertEquals("DIRECT_URL_REQUIRED", err.errorCode)
        assertFalse(err.retryable)
    }

    @Test
    fun `handler tracks direct authorized media download to success and uses Youtube subfolder`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val testScope = TestScope(dispatcher)
        val stateManager = DownloadStateManager()
        var recordedSubFolder: String? = null
        var queryCount = 0

        val fakeGateway = object : DownloadGateway {
            override fun enqueue(request: DirectMediaDownloadRequest, subFolder: String): Result<Long> {
                recordedSubFolder = subFolder
                return Result.success(42L)
            }
            override fun query(downloadId: Long): ManagedDownloadSnapshot {
                queryCount++
                return if (queryCount == 1) {
                    ManagedDownloadSnapshot(42L, ManagedDownloadState.RUNNING, 50L, 100L, 50)
                } else {
                    ManagedDownloadSnapshot(
                        downloadId = 42L,
                        state = ManagedDownloadState.SUCCESSFUL,
                        bytesDownloaded = 100L,
                        totalBytes = 100L,
                        progressPercent = 100,
                        localUri = "content://downloads/public_downloads/42"
                    )
                }
            }
            override fun cancel(downloadId: Long): Boolean = true
        }

        val handler = MediaDownloadHandler(
            stateManager = stateManager,
            gateway = fakeGateway,
            pollIntervalMs = 50L,
            ioDispatcher = dispatcher,
            scope = testScope
        )

        handler.startDownload(directYtLink())
        testScope.runCurrent()
        assertEquals("InstaFlow/Youtube", recordedSubFolder)
        assertTrue(stateManager.state.value is FloatingPopupUiState.Downloading)
        assertEquals(50, (stateManager.state.value as FloatingPopupUiState.Downloading).progressPercent)

        testScope.advanceTimeBy(60L)
        testScope.runCurrent()
        val success = stateManager.state.value as FloatingPopupUiState.Success
        assertEquals(42L, success.downloadId)
        assertEquals("Downloads/InstaFlow/Youtube", success.savedLocationLabel)
    }

    @Test
    fun `handler supports cancel, failure mapping, and retry via authorized resolver`() = runTest {
        val stateManager = DownloadStateManager()
        var cancelCalls = 0
        var shouldFail = true

        val fakeGateway = object : DownloadGateway {
            override fun enqueue(request: DirectMediaDownloadRequest, subFolder: String): Result<Long> {
                return Result.success(99L)
            }
            override fun query(downloadId: Long): ManagedDownloadSnapshot {
                return if (shouldFail) {
                    ManagedDownloadSnapshot(
                        downloadId = 99L,
                        state = ManagedDownloadState.FAILED,
                        bytesDownloaded = 0L,
                        totalBytes = 100L,
                        progressPercent = 0,
                        errorCode = "ERROR_HTTP_DATA_ERROR",
                        errorMessage = "Network transfer interrupted.",
                        retryable = true
                    )
                } else {
                    ManagedDownloadSnapshot(
                        downloadId = 99L,
                        state = ManagedDownloadState.RUNNING,
                        bytesDownloaded = 25L,
                        totalBytes = 100L,
                        progressPercent = 25
                    )
                }
            }
            override fun cancel(downloadId: Long): Boolean {
                cancelCalls++
                return true
            }
        }

        val link = igPageLink("Resolve01")
        val resolver = AuthorizedMediaResolver { detected ->
            AppResult.Success(
                DirectMediaDownloadRequest(
                    link = detected,
                    directMediaUrl = "https://cdn.example.org/authorized/reel.mp4",
                    fileName = "instaflow_Resolve01.mp4",
                    title = "InstaFlow",
                    description = "Authorized test media"
                )
            )
        }

        val dispatcher = StandardTestDispatcher(testScheduler)
        val handler = MediaDownloadHandler(
            stateManager = stateManager,
            gateway = fakeGateway,
            resolver = resolver,
            pollIntervalMs = 25L,
            ioDispatcher = dispatcher,
            scope = this
        )

        handler.startDownload(link)
        runCurrent()
        val failed = stateManager.state.value as FloatingPopupUiState.Error
        assertEquals("ERROR_HTTP_DATA_ERROR", failed.errorCode)
        assertTrue(failed.retryable)

        shouldFail = false
        handler.retryLast()
        runCurrent()
        assertTrue(stateManager.state.value is FloatingPopupUiState.Downloading)

        assertTrue(handler.cancelActive())
        assertEquals(1, cancelCalls)
        assertEquals("CANCELLED", (stateManager.state.value as FloatingPopupUiState.Error).errorCode)
    }
}
