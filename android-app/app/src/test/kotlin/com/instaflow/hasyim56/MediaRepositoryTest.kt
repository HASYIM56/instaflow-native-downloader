package com.instaflow.hasyim56

import androidx.work.Operation
import androidx.work.WorkManager
import com.google.common.util.concurrent.ListenableFuture
import com.instaflow.hasyim56.core.database.DownloadHistoryDao
import com.instaflow.hasyim56.core.database.DownloadHistoryEntity
import com.instaflow.hasyim56.core.network.InstaFlowApi
import com.instaflow.hasyim56.data.repository.MediaRepositoryImpl
import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaType
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

class MediaRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var api: InstaFlowApi
    private lateinit var dao: DownloadHistoryDao
    private lateinit var workManager: WorkManager
    private lateinit var repo: MediaRepositoryImpl
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(InstaFlowApi::class.java)

        dao = mockk(relaxed = true)
        every { dao.observeAll() } returns flowOf(emptyList())
        workManager = mockk(relaxed = true)
        repo = MediaRepositoryImpl(api, dao, workManager, json)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `inspectMedia parses valid metadata and handles 403 access denied`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "postId": "Demo01",
                      "normalizedUrl": "https://www.instagram.com/reel/Demo01/",
                      "mediaType": "REEL",
                      "authorHandle": "@creator",
                      "authorName": "Creator",
                      "caption": "Test caption",
                      "formats": [
                        {
                          "id": "hd_1080p",
                          "label": "1080p Full HD MP4",
                          "container": "mp4",
                          "resolution": "1080x1920",
                          "codec": "H.264 + AAC",
                          "sizeBytes": 1024000,
                          "hasAudio": true,
                          "isAudioOnly": false
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )

        val ok = repo.inspectMedia("https://www.instagram.com/reel/Demo01/")
        assertTrue(ok is AppResult.Success)
        assertEquals("Demo01", (ok as AppResult.Success).data.postId)

        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"code":"ACCESS_DENIED","message":"Private content","retryable":false}""")
        )
        val denied = repo.inspectMedia("https://www.instagram.com/reel/Private01/")
        assertTrue(denied is AppResult.Error)
        assertEquals("ACCESS_DENIED", (denied as AppResult.Error).code)
    }

    @Test
    fun `cancelDownload cancels WorkManager and updates Room DAO`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"job_1","postId":"Demo01","normalizedUrl":"https://www.instagram.com/reel/Demo01/","mediaType":"REEL","formatId":"hd_1080p","formatLabel":"1080p","container":"mp4","status":"CANCELLED"}"""))
        val res = repo.cancelDownload("job_1")
        assertTrue(res is AppResult.Success)
        coVerify { dao.markFailedOrCancelled("job_1", "CANCELLED", "CANCELLED", any(), any()) }
    }

    @Test
    fun `observeHistory maps worker intermediate stages accurately instead of defaulting to QUEUED`() = runTest {
        val entities = listOf(
            DownloadHistoryEntity(
                id = "job_dl",
                postId = "Demo01",
                normalizedUrl = "https://www.instagram.com/reel/Demo01/",
                mediaType = "REEL",
                formatId = "hd_1080p",
                formatLabel = "1080p Full HD MP4",
                container = "mp4",
                authorHandle = "@creator",
                caption = "caption",
                status = "DOWNLOADING",
                progress = 42,
                bytesDownloaded = 420L,
                totalBytes = 1000L,
                attempt = 1,
                localUri = null,
                fileName = null,
                errorCode = null,
                errorMessage = null,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 2L
            ),
            DownloadHistoryEntity(
                id = "job_val",
                postId = "Demo02",
                normalizedUrl = "https://www.instagram.com/reel/Demo02/",
                mediaType = "REEL",
                formatId = "hd_1080p",
                formatLabel = "1080p Full HD MP4",
                container = "mp4",
                authorHandle = "@creator",
                caption = "caption",
                status = "VALIDATING",
                progress = 8,
                bytesDownloaded = 0L,
                totalBytes = 0L,
                attempt = 1,
                localUri = null,
                fileName = null,
                errorCode = null,
                errorMessage = null,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 2L
            )
        )
        every { dao.observeAll() } returns flowOf(entities)
        val localRepo = MediaRepositoryImpl(api, dao, workManager, json)
        var emittedStatuses: List<DownloadStatus> = emptyList()
        var emittedStages: List<String> = emptyList()
        localRepo.observeHistory().collect { records ->
            emittedStatuses = records.map { it.status }
            emittedStages = records.map { it.lifecycleStage }
        }
        assertEquals(listOf(DownloadStatus.PROCESSING, DownloadStatus.FETCHING), emittedStatuses)
        assertEquals(listOf("DOWNLOADING", "FETCHING"), emittedStages)
    }

    @Test
    fun `observeHistory preserves RUNNING and SAVING lifecycle stages without reverting to QUEUED`() = runTest {
        val base = DownloadHistoryEntity(
            id = "job_run",
            postId = "Demo03",
            normalizedUrl = "https://www.instagram.com/reel/Demo03/",
            mediaType = "REEL",
            formatId = "hd_1080p",
            formatLabel = "1080p Full HD MP4",
            container = "mp4",
            authorHandle = "@creator",
            caption = "caption",
            status = "RUNNING",
            progress = 15,
            bytesDownloaded = 0L,
            totalBytes = 1000L,
            attempt = 1,
            localUri = null,
            fileName = "instaflow_Demo03.mp4",
            errorCode = null,
            errorMessage = null,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 2L
        )
        val saving = base.copy(id = "job_save", status = "SAVING", progress = 88)
        every { dao.observeAll() } returns flowOf(listOf(base, saving))

        val localRepo = MediaRepositoryImpl(api, dao, workManager, json)
        var emittedStatuses: List<DownloadStatus> = emptyList()
        var emittedStages: List<String> = emptyList()
        localRepo.observeHistory().collect { records ->
            emittedStatuses = records.map { it.status }
            emittedStages = records.map { it.lifecycleStage }
        }
        assertEquals(listOf(DownloadStatus.PROCESSING, DownloadStatus.PROCESSING), emittedStatuses)
        assertEquals(listOf("RUNNING", "SAVING"), emittedStages)
    }

    @Test
    fun `enqueueDownload marks FAILED instead of QUEUED when WorkManager enqueue fails`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(202)
                .setBody("""{"id":"job_fail_wm","postId":"Demo04","normalizedUrl":"https://www.instagram.com/reel/Demo04/","mediaType":"REEL","formatId":"hd_1080p","formatLabel":"1080p","container":"mp4","status":"QUEUED"}""")
        )
        val failedOp = mockk<Operation>(relaxed = true)
        val failedFuture = mockk<ListenableFuture<Operation.State.SUCCESS>>(relaxed = true)
        every { failedFuture.get(any(), any()) } throws java.util.concurrent.ExecutionException(IllegalStateException("WorkManager DB error"))
        every { failedOp.result } returns failedFuture
        every { workManager.enqueueUniqueWork(any(), any(), any<androidx.work.OneTimeWorkRequest>()) } returns failedOp

        val meta = MediaMetadata(
            postId = "Demo04",
            normalizedUrl = "https://www.instagram.com/reel/Demo04/",
            mediaType = MediaType.REEL,
            authorHandle = "@creator",
            authorName = "Creator",
            caption = "caption",
            thumbnailUrl = null,
            durationSec = 10.0,
            publishedAt = "2026-01-01T00:00:00Z",
            sourceMode = "remote_api",
            requiresAuth = false,
            formats = listOf(
                MediaFormat("hd_1080p", "1080p", "mp4", "1080x1920", "H.264", 1000L, true, false)
            )
        )

        val result = repo.enqueueDownload(meta, "hd_1080p")
        assertTrue(result is AppResult.Error)
        assertEquals("ENQUEUE_FAILED", (result as AppResult.Error).code)
        coVerify { dao.markFailedOrCancelled("job_fail_wm", "FAILED", "ENQUEUE_FAILED", any(), any()) }
    }
}
