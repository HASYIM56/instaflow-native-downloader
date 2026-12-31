package com.instaflow.hasyim56

import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StorageManager
import com.instaflow.hasyim56.core.datastore.UserPreferencesStore
import com.instaflow.hasyim56.core.update.AppRepositoryMetadata
import com.instaflow.hasyim56.core.update.GitHubUpdateChecker
import com.instaflow.hasyim56.domain.duplicate.DuplicateContentDetector
import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.domain.repository.MediaRepository
import com.instaflow.hasyim56.floating.ui.FloatingUiConfig
import com.instaflow.hasyim56.subtitle.SubtitleJobManager
import com.instaflow.hasyim56.subtitle.model.ModelManager
import com.instaflow.hasyim56.subtitle.model.SubtitleJobState
import com.instaflow.hasyim56.ui.screens.computeDownloadAutoScrollTarget
import com.instaflow.hasyim56.ui.state.MainViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeInspectAutoScrollTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // -------------------------------------------------------------------------
    // Scroll target geometry tests
    // -------------------------------------------------------------------------

    @Test
    fun `computeDownloadAutoScrollTarget scrolls down when button is off-screen below viewport`() {
        val target = computeDownloadAutoScrollTarget(
            currentScrollPx = 0,
            maxScrollPx = 900,
            viewportTopRootPx = 100f,
            viewportHeightPx = 800,
            targetTopRootPx = 1120f,
            targetBottomRootPx = 1172f,
            bottomMarginPx = 20
        )
        // viewportBottom = 900, requiredBottom = 1192 -> delta = 292
        assertEquals(292, target)
    }

    @Test
    fun `computeDownloadAutoScrollTarget returns null when button is already fully visible`() {
        val target = computeDownloadAutoScrollTarget(
            currentScrollPx = 0,
            maxScrollPx = 500,
            viewportTopRootPx = 100f,
            viewportHeightPx = 800,
            targetTopRootPx = 700f,
            targetBottomRootPx = 752f,
            bottomMarginPx = 20
        )
        assertNull(target)
    }

    @Test
    fun `computeDownloadAutoScrollTarget scrolls just enough when bottom is partially clipped`() {
        val target = computeDownloadAutoScrollTarget(
            currentScrollPx = 120,
            maxScrollPx = 800,
            viewportTopRootPx = 100f,
            viewportHeightPx = 800,
            targetTopRootPx = 860f,
            targetBottomRootPx = 912f,
            bottomMarginPx = 20
        )
        // viewportBottom = 900, requiredBottom = 932 -> delta = 32 -> 152
        assertEquals(152, target)
    }

    @Test
    fun `computeDownloadAutoScrollTarget clamps to maxScrollPx`() {
        val target = computeDownloadAutoScrollTarget(
            currentScrollPx = 50,
            maxScrollPx = 300,
            viewportTopRootPx = 0f,
            viewportHeightPx = 800,
            targetTopRootPx = 1400f,
            targetBottomRootPx = 1452f,
            bottomMarginPx = 20
        )
        assertEquals(300, target)
    }

    @Test
    fun `computeDownloadAutoScrollTarget returns null when viewport unmeasured or already at max`() {
        assertNull(
            computeDownloadAutoScrollTarget(
                currentScrollPx = 0,
                maxScrollPx = 400,
                viewportTopRootPx = 0f,
                viewportHeightPx = 0,
                targetTopRootPx = 900f,
                targetBottomRootPx = 952f,
                bottomMarginPx = 20
            )
        )
        assertNull(
            computeDownloadAutoScrollTarget(
                currentScrollPx = 400,
                maxScrollPx = 400,
                viewportTopRootPx = 0f,
                viewportHeightPx = 800,
                targetTopRootPx = 900f,
                targetBottomRootPx = 952f,
                bottomMarginPx = 20
            )
        )
        assertNull(
            computeDownloadAutoScrollTarget(
                currentScrollPx = 0,
                maxScrollPx = 0,
                viewportTopRootPx = 0f,
                viewportHeightPx = 800,
                targetTopRootPx = 200f,
                targetBottomRootPx = 252f,
                bottomMarginPx = 20
            )
        )
    }

    @Test
    fun `computeDownloadAutoScrollTarget scrolls up when button is above viewport top`() {
        val target = computeDownloadAutoScrollTarget(
            currentScrollPx = 500,
            maxScrollPx = 900,
            viewportTopRootPx = 100f,
            viewportHeightPx = 800,
            targetTopRootPx = 40f,
            targetBottomRootPx = 92f,
            bottomMarginPx = 20
        )
        // delta = 100 - 40 = 60 -> 440
        assertEquals(440, target)
    }

    // -------------------------------------------------------------------------
    // MainViewModel inspection state token tests
    // -------------------------------------------------------------------------

    @Test
    fun `successful inspection increments inspectSuccessToken once and never auto-downloads`() = runTest(testDispatcher) {
        val repo = mockk<MediaRepository>(relaxed = true)
        val meta = sampleMetadata("Post01")
        coEvery { repo.inspectMedia(any()) } returns AppResult.Success(meta)

        val vm = buildViewModel(repo)
        vm.onUrlChanged(meta.normalizedUrl)
        assertEquals(0, vm.homeState.value.inspectSuccessToken)

        vm.inspectCurrentUrl()
        advanceUntilIdle()

        val state = vm.homeState.value
        assertFalse(state.isInspecting)
        assertNotNull(state.metadata)
        assertEquals("Post01", state.metadata?.postId)
        assertEquals(1, state.inspectSuccessToken)
        assertNull(state.errorMessage)
        coVerify(exactly = 0) { repo.enqueueDownload(any(), any(), any()) }
    }

    @Test
    fun `failed inspection does not increment inspectSuccessToken`() = runTest(testDispatcher) {
        val repo = mockk<MediaRepository>(relaxed = true)
        coEvery { repo.inspectMedia(any()) } returns AppResult.Error(
            code = "NETWORK_ERROR",
            message = "Unable to load metadata"
        )

        val vm = buildViewModel(repo)
        vm.onUrlChanged("https://www.instagram.com/reel/Fail01/")
        vm.inspectCurrentUrl()
        advanceUntilIdle()

        val state = vm.homeState.value
        assertFalse(state.isInspecting)
        assertNull(state.metadata)
        assertEquals(0, state.inspectSuccessToken)
        assertEquals("Unable to load metadata", state.errorMessage)
        coVerify(exactly = 0) { repo.enqueueDownload(any(), any(), any()) }
    }

    @Test
    fun `reloading metadata increments token again while failed reload leaves token unchanged`() = runTest(testDispatcher) {
        val repo = mockk<MediaRepository>(relaxed = true)
        val meta = sampleMetadata("Reload01")
        coEvery { repo.inspectMedia(any()) } returnsMany listOf(
            AppResult.Success(meta),
            AppResult.Error(code = "TIMEOUT", message = "Timed out"),
            AppResult.Success(meta)
        )

        val vm = buildViewModel(repo)
        vm.onUrlChanged(meta.normalizedUrl)

        vm.inspectCurrentUrl()
        advanceUntilIdle()
        assertEquals(1, vm.homeState.value.inspectSuccessToken)

        vm.inspectCurrentUrl()
        advanceUntilIdle()
        assertEquals(1, vm.homeState.value.inspectSuccessToken)
        assertEquals("Timed out", vm.homeState.value.errorMessage)

        vm.inspectCurrentUrl()
        advanceUntilIdle()
        assertEquals(2, vm.homeState.value.inspectSuccessToken)
        assertNull(vm.homeState.value.errorMessage)
        coVerify(exactly = 0) { repo.enqueueDownload(any(), any(), any()) }
    }

    @Test
    fun `cancelled inspection does not increment inspectSuccessToken`() = runTest(testDispatcher) {
        val repo = mockk<MediaRepository>(relaxed = true)
        val firstDeferred = CompletableDeferred<AppResult<MediaMetadata>>()
        val secondMeta = sampleMetadata("Second02")
        var firstCancelled = false

        coEvery { repo.inspectMedia("https://www.instagram.com/reel/First01/") } coAnswers {
            try {
                firstDeferred.await()
            } catch (ce: CancellationException) {
                firstCancelled = true
                throw ce
            }
        }
        coEvery { repo.inspectMedia("https://www.instagram.com/reel/Second02/") } returns AppResult.Success(secondMeta)

        val vm = buildViewModel(repo)
        vm.onUrlChanged("https://www.instagram.com/reel/First01/")
        vm.inspectCurrentUrl()
        // Advance only enough to start the first coroutine without completing it
        testDispatcher.scheduler.runCurrent()
        assertTrue(vm.homeState.value.isInspecting)
        assertEquals(0, vm.homeState.value.inspectSuccessToken)

        // Start a second inspection, cancelling the first
        vm.onUrlChanged("https://www.instagram.com/reel/Second02/")
        vm.inspectCurrentUrl()
        advanceUntilIdle()

        assertTrue(firstCancelled)
        assertEquals("Second02", vm.homeState.value.metadata?.postId)
        assertEquals(1, vm.homeState.value.inspectSuccessToken)
        coVerify(exactly = 0) { repo.enqueueDownload(any(), any(), any()) }
    }

    private fun buildViewModel(repo: MediaRepository): MainViewModel {
        every { repo.observeHistory() } returns flowOf(emptyList())
        coEvery { repo.recoverPendingDownloads() } returns Unit

        val prefsStore = mockk<UserPreferencesStore>(relaxed = true)
        every { prefsStore.initialThemeSnapshot() } returns AppTheme.PITCH_BLACK
        every { prefsStore.initialFloatingUiConfigSnapshot() } returns FloatingUiConfig()
        every { prefsStore.preferences } returns flowOf(UserPreferences())

        val storageManager = mockk<Hasyim56StorageManager>(relaxed = true)
        val modelManager = mockk<ModelManager>(relaxed = true)
        every { modelManager.statuses } returns MutableStateFlow(emptyMap())

        val subtitleJobManager = mockk<SubtitleJobManager>(relaxed = true)
        every { subtitleJobManager.currentJob } returns MutableStateFlow(SubtitleJobState())

        val repoMetadata = AppRepositoryMetadata(
            owner = "HASYIM56",
            repoName = "instaflow-native-downloader",
            repoUrl = "https://github.com/HASYIM56/instaflow-native-downloader",
            buildConfigPath = "android-app/app/build.gradle.kts",
            workflowDir = ".github/workflows",
            currentVersionName = "1.2.1.h56",
            currentVersionCode = 2
        )
        val updateChecker = mockk<GitHubUpdateChecker>(relaxed = true)
        every { updateChecker.getDismissedTag() } returns null
        every { updateChecker.getCachedSnapshot() } returns null

        val duplicateDetector = mockk<DuplicateContentDetector>(relaxed = true)

        return MainViewModel(
            repository = repo,
            preferencesStore = prefsStore,
            storageManager = storageManager,
            modelManager = modelManager,
            subtitleJobManager = subtitleJobManager,
            repoMetadata = repoMetadata,
            updateChecker = updateChecker,
            duplicateDetector = duplicateDetector
        )
    }

    private fun sampleMetadata(postId: String): MediaMetadata = MediaMetadata(
        postId = postId,
        normalizedUrl = "https://www.instagram.com/reel/$postId/",
        mediaType = MediaType.REEL,
        authorHandle = "@creator",
        authorName = "Creator",
        caption = "Sample media caption",
        thumbnailUrl = null,
        durationSec = 15.0,
        publishedAt = "2026-12-30T00:00:00Z",
        sourceMode = "native_ytdlp",
        requiresAuth = false,
        platform = MediaPlatform.INSTAGRAM,
        formats = listOf(
            MediaFormat(
                id = "hd_1080p",
                label = "1080p Full HD MP4",
                container = "mp4",
                resolution = "1080x1920",
                codec = "h264",
                sizeBytes = 4_000_000L,
                hasAudio = true,
                isAudioOnly = false
            )
        )
    )
}
