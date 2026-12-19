package com.instaflow.hasyim56.subtitle

import android.net.Uri
import androidx.work.WorkManager
import com.instaflow.hasyim56.subtitle.model.ModelManager
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import com.instaflow.hasyim56.subtitle.model.SubtitlePipelineStage
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleJobManagerTest {

    private fun mockContentUri(uriString: String): Uri = mockk<Uri>(relaxed = true).apply {
        every { scheme } returns "content"
        every { path } returns uriString
        every { this@apply.toString() } returns uriString
    }

    @Test
    fun `prevents duplicate concurrent job for same URI and allows safe retry after failure`() {
        val workManager = mockk<WorkManager>(relaxed = true)
        val subtitleManager = mockk<SubtitleManager>(relaxed = true)
        val modelManager = mockk<ModelManager>(relaxed = true)
        val jobManager = SubtitleJobManager(workManager, subtitleManager, modelManager)

        val uri = mockContentUri("content://media/external/video/media/42")
        val settings = SubtitleSettings(enabled = true, outputType = SubtitleOutputType.HARD_SUBTITLE)

        val firstStart = jobManager.startSubtitleJob(uri, "reel_42.mp4", settings)
        assertTrue(firstStart.isSuccess)
        val firstJobId = firstStart.getOrThrow()

        val duplicate = jobManager.startSubtitleJob(uri, "reel_42.mp4", settings)
        assertTrue(duplicate.isFailure)

        jobManager.markJobFailedIfStillRunning(firstJobId, uri.toString(), "Simulated IO failure")
        assertEquals(SubtitlePipelineStage.FAILED, jobManager.currentJob.value.stage)

        val retryStart = jobManager.startSubtitleJob(uri, "reel_42.mp4", settings)
        assertTrue(retryStart.isSuccess)
        assertTrue(retryStart.getOrThrow() != firstJobId)
        assertEquals(SubtitlePipelineStage.PREPARING_VIDEO, jobManager.currentJob.value.stage)
    }

    @Test
    fun `cancelJob scopes cancellation cleanly to matching job and unblocks retry`() {
        val workManager = mockk<WorkManager>(relaxed = true)
        val subtitleManager = mockk<SubtitleManager>(relaxed = true)
        val modelManager = mockk<ModelManager>(relaxed = true)
        val jobManager = SubtitleJobManager(workManager, subtitleManager, modelManager)

        val uri = mockContentUri("content://media/external/video/media/77")
        val settings = SubtitleSettings(enabled = true)

        val jobId = jobManager.startSubtitleJob(uri, "reel_77.mp4", settings).getOrThrow()
        jobManager.cancelJob("unrelated_other_job")
        verify(exactly = 0) { subtitleManager.cancelActiveProcessing() }
        assertTrue(jobManager.currentJob.value.isRunning)

        jobManager.cancelJob(jobId)
        verify(exactly = 1) { subtitleManager.cancelActiveProcessing() }
        assertEquals(SubtitlePipelineStage.CANCELLED, jobManager.currentJob.value.stage)

        val restartAfterCancel = jobManager.startSubtitleJob(uri, "reel_77.mp4", settings)
        assertTrue(restartAfterCancel.isSuccess)
    }
}
