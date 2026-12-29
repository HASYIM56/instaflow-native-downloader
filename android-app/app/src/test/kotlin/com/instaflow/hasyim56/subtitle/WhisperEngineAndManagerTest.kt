package com.instaflow.hasyim56.subtitle

import android.content.Context
import android.net.Uri
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StorageManager
import com.instaflow.hasyim56.subtitle.audio.AudioExtractionException
import com.instaflow.hasyim56.subtitle.audio.AudioExtractor
import com.instaflow.hasyim56.subtitle.audio.ExtractedAudio
import com.instaflow.hasyim56.subtitle.export.SubtitleExporter
import com.instaflow.hasyim56.subtitle.ffmpeg.FFmpegBackend
import com.instaflow.hasyim56.subtitle.ffmpeg.FFmpegExecutionResult
import com.instaflow.hasyim56.subtitle.ffmpeg.FFmpegProcessor
import com.instaflow.hasyim56.subtitle.ffmpeg.VideoProbeInfo
import com.instaflow.hasyim56.subtitle.model.ModelManager
import com.instaflow.hasyim56.subtitle.model.SubtitleFormat
import com.instaflow.hasyim56.subtitle.model.SubtitleJobState
import com.instaflow.hasyim56.subtitle.model.SubtitleLanguage
import com.instaflow.hasyim56.subtitle.model.SubtitleMode
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import com.instaflow.hasyim56.subtitle.model.SubtitlePipelineStage
import com.instaflow.hasyim56.subtitle.model.SubtitleSegment
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import com.instaflow.hasyim56.subtitle.translation.MlKitBackend
import com.instaflow.hasyim56.subtitle.translation.MlKitTranslationEngine
import com.instaflow.hasyim56.subtitle.translation.TranslatorSession
import com.instaflow.hasyim56.subtitle.whisper.WhisperBackend
import com.instaflow.hasyim56.subtitle.whisper.WhisperEngine
import com.instaflow.hasyim56.subtitle.whisper.WhisperProgressListener
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

class WhisperEngineAndManagerTest {

    private lateinit var tempDir: File
    private lateinit var modelsDir: File
    private lateinit var docsDir: File
    private lateinit var modelPayload: ByteArray
    private lateinit var modelSha: String

    @Before
    fun setUp() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "subtitle_mgr_test_${System.nanoTime()}").apply {
            mkdirs()
        }
        modelsDir = File(tempDir, "models").apply { mkdirs() }
        docsDir = File(tempDir, "docs").apply { mkdirs() }
        modelPayload = "fake-ggml-binary-content".toByteArray()
        modelSha = MessageDigest.getInstance("SHA-256")
            .digest(modelPayload)
            .joinToString("") { "%02x".format(it) }
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun readyModelManager(): ModelManager {
        val mgr = ModelManager(
            modelsDir = modelsDir,
            okHttpClient = OkHttpClient(),
            expectedSizeProvider = { modelPayload.size.toLong() },
            expectedShaProvider = { modelSha }
        )
        mgr.modelFile(WhisperModelId.BASE).writeBytes(modelPayload)
        mgr.modelFile(WhisperModelId.TINY_EN).writeBytes(modelPayload)
        return mgr
    }

    private fun createExporter(): SubtitleExporter {
        val context = mockk<Context>(relaxed = true)
        every { context.filesDir } returns docsDir
        every { context.getExternalFilesDir(any()) } returns docsDir
        val storageManager = mockk<Hasyim56StorageManager>(relaxed = true)
        every { storageManager.getPersistedTreeUri() } returns null
        return SubtitleExporter(context, storageManager)
    }

    private fun mockFileUri(filePath: String): Uri = mockk<Uri>(relaxed = true).apply {
        every { scheme } returns "file"
        every { path } returns filePath
        every { this@apply.toString() } returns "file://$filePath"
    }

    private class FakeWhisperBackend(
        private val multilingual: Boolean = true,
        private val detectedJson: String = """{"ok":true,"language":"en","probability":0.92}""",
        private val finalLang: String = "en",
        private val segments: List<Triple<Long, Long, String>> = listOf(
            Triple(0L, 180L, "Hello InstaFlow world"),
            Triple(200L, 410L, "Whisper works offline")
        ),
        private val onTranscribeHook: ((cancelTokenPtr: Long, backend: FakeWhisperBackend) -> Unit)? = null
    ) : WhisperBackend {
        override val isAvailable: Boolean = true
        override val unavailableReason: String? = null
        var lastRequestedLanguage: String? = null
        var transcribeInvocationCount: Int = 0
        var detectInvocationCount: Int = 0
        var lastTranscribedAudio: FloatArray? = null
        private var cancelled = false

        override fun initContext(modelPath: String): Long = 1001L
        override fun freeContext(contextPtr: Long) {}
        override fun isMultilingual(contextPtr: Long): Boolean = multilingual
        override fun createCancelToken(): Long = 2002L
        override fun cancel(tokenPtr: Long) {
            cancelled = true
        }
        override fun freeCancelToken(tokenPtr: Long) {}
        override fun detectLanguage(contextPtr: Long, numThreads: Int, audioData: FloatArray): String {
            detectInvocationCount++
            return detectedJson
        }

        override fun detectLanguageWithCancel(
            contextPtr: Long,
            numThreads: Int,
            audioData: FloatArray,
            cancelTokenPtr: Long
        ): String {
            detectInvocationCount++
            return if (cancelled) {
                """{"ok":false,"cancelled":true,"error":"cancelled"}"""
            } else {
                detectedJson
            }
        }

        override fun transcribe(
            contextPtr: Long,
            numThreads: Int,
            language: String,
            translateToEnglish: Boolean,
            audioData: FloatArray,
            cancelTokenPtr: Long,
            callback: WhisperProgressListener?
        ): Int {
            transcribeInvocationCount++
            lastRequestedLanguage = language
            lastTranscribedAudio = audioData
            callback?.onProgress(15)
            callback?.onProgress(50)
            callback?.onProgress(10) // out-of-order regression guard
            onTranscribeHook?.invoke(cancelTokenPtr, this)
            if (cancelled) return -2
            callback?.onProgress(100)
            return 0
        }

        override fun getDetectedLanguage(contextPtr: Long): String = finalLang
        override fun getSegmentCount(contextPtr: Long): Int = segments.size
        override fun getSegmentT0(contextPtr: Long, index: Int): Long = segments[index].first
        override fun getSegmentT1(contextPtr: Long, index: Int): Long = segments[index].second
        override fun getSegmentText(contextPtr: Long, index: Int): String = segments[index].third
        override fun getSegmentNoSpeechProb(contextPtr: Long, index: Int): Float = 0.05f
        override fun getSystemInfo(): String = "NEON = 1"
    }

    private fun fakeMlKitEngine(prefix: String = "ID"): MlKitTranslationEngine {
        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {}
                    override suspend fun translateText(text: String): String = "[$prefix] $text"
                    override fun close() {}
                }
            }

            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = true
            override suspend fun deleteModel(mlKitLang: String): Boolean = true
        }
        return MlKitTranslationEngine(backend)
    }

    @Test
    fun `rejects pipeline when AI Subtitle toggle is OFF`() = runTest {
        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = mockk(relaxed = true),
            whisperEngine = WhisperEngine(FakeWhisperBackend()),
            translationEngine = fakeMlKitEngine(),
            subtitleExporter = createExporter()
        )
        val states = mutableListOf<SubtitleJobState>()
        try {
            manager.runPipeline(
                jobId = "job_off",
                sourceUri = mockk(relaxed = true),
                mediaTitle = "demo.mp4",
                settings = SubtitleSettings(enabled = false),
                cancellationFlag = AtomicBoolean(false),
                sink = object : SubtitleProgressSink {
                    override suspend fun onStateChanged(state: SubtitleJobState) {
                        states.add(state)
                    }
                }
            )
            fail("Expected pipeline to reject when AI Subtitle is OFF")
        } catch (spe: SubtitlePipelineException) {
            assertEquals("AI_SUBTITLE_DISABLED", spe.code)
        }
    }

    @Test
    fun `fails cleanly when required Whisper model is not downloaded`() = runTest {
        val emptyModelMgr = ModelManager(
            modelsDir = File(tempDir, "empty_models"),
            okHttpClient = OkHttpClient(),
            expectedSizeProvider = { modelPayload.size.toLong() },
            expectedShaProvider = { modelSha }
        )
        val manager = SubtitleManager(
            modelManager = emptyModelMgr,
            audioExtractor = mockk(relaxed = true),
            whisperEngine = WhisperEngine(FakeWhisperBackend()),
            translationEngine = fakeMlKitEngine(),
            subtitleExporter = createExporter()
        )

        val states = mutableListOf<SubtitleJobState>()
        try {
            manager.runPipeline(
                jobId = "job_nomodel",
                sourceUri = mockk(relaxed = true),
                mediaTitle = "demo.mp4",
                settings = SubtitleSettings(enabled = true, modelId = WhisperModelId.BASE),
                cancellationFlag = AtomicBoolean(false),
                sink = object : SubtitleProgressSink {
                    override suspend fun onStateChanged(state: SubtitleJobState) {
                        states.add(state)
                    }
                }
            )
            fail("Expected MODEL_NOT_READY")
        } catch (spe: SubtitlePipelineException) {
            assertEquals("MODEL_NOT_READY", spe.code)
            assertEquals(SubtitlePipelineStage.FAILED, states.last().stage)
        }
    }

    @Test
    fun `enforces EN_TO_ID pipeline with translation and saves separate SRT file`() = runTest {
        val audioExtractor = mockk<AudioExtractor>()
        coEvery { audioExtractor.extractMono16k(any(), any(), any()) } returns ExtractedAudio(
            samples16kMono = FloatArray(16_000) { 0.1f },
            durationMs = 4500L,
            sourceSampleRate = 48_000,
            sourceChannels = 2
        )

        val backend = FakeWhisperBackend(finalLang = "en")
        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = audioExtractor,
            whisperEngine = WhisperEngine(backend),
            translationEngine = fakeMlKitEngine("ID"),
            subtitleExporter = createExporter()
        )

        val stages = mutableListOf<SubtitlePipelineStage>()
        val result = manager.runPipeline(
            jobId = "job_en_id",
            sourceUri = mockFileUri("/tmp/sample_reel.mp4"),
            mediaTitle = "sample_reel.mp4",
            settings = SubtitleSettings(
                enabled = true,
                modelId = WhisperModelId.BASE,
                mode = SubtitleMode.EN_TO_ID,
                format = SubtitleFormat.SRT,
                outputType = SubtitleOutputType.SUBTITLE_ONLY
            ),
            cancellationFlag = AtomicBoolean(false),
            sink = object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {
                    stages.add(state.stage)
                }
            }
        )

        assertEquals("en", backend.lastRequestedLanguage)
        assertTrue(result.translationApplied)
        assertEquals("id", result.targetLanguage)
        assertEquals(2, result.segmentCount)
        assertTrue(result.fileName.endsWith(".srt"))
        assertTrue(stages.contains(SubtitlePipelineStage.TRANSLATING))
        assertEquals(SubtitlePipelineStage.COMPLETED, stages.last())

        val savedFile = File(URI(result.outputUri).path)
        assertTrue(savedFile.exists())
        val content = savedFile.readText()
        assertTrue(content.contains("[ID] Hello InstaFlow world"))
    }

    @Test
    fun `auto detect emits low confidence warning and skips translation in ORIGINAL_ONLY`() = runTest {
        val audioExtractor = mockk<AudioExtractor>()
        coEvery { audioExtractor.extractMono16k(any(), any(), any()) } returns ExtractedAudio(
            samples16kMono = FloatArray(16_000) { 0.05f },
            durationMs = 2000L,
            sourceSampleRate = 16_000,
            sourceChannels = 1
        )

        val lowConfBackend = FakeWhisperBackend(
            detectedJson = """{"ok":true,"language":"id","probability":0.31}""",
            finalLang = "id",
            segments = listOf(Triple(0L, 150L, "Halo semua"))
        )
        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = audioExtractor,
            whisperEngine = WhisperEngine(lowConfBackend),
            translationEngine = fakeMlKitEngine(),
            subtitleExporter = createExporter()
        )

        val transcribingPcts = mutableListOf<Int?>()
        val result = manager.runPipeline(
            jobId = "job_auto_warn",
            sourceUri = mockFileUri("/tmp/id_video.mp4"),
            mediaTitle = "id_video.mp4",
            settings = SubtitleSettings(
                enabled = true,
                modelId = WhisperModelId.BASE,
                mode = SubtitleMode.AUTO_DETECT,
                translateOutputInAutoMode = false,
                format = SubtitleFormat.VTT,
                outputType = SubtitleOutputType.SUBTITLE_ONLY
            ),
            cancellationFlag = AtomicBoolean(false),
            sink = object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {
                    if (state.stage == SubtitlePipelineStage.TRANSCRIBING) {
                        transcribingPcts.add(state.progressPercent)
                    }
                }
            }
        )

        // Low-confidence detected language ("id", 0.31) must still be forwarded cleanly to avoid redundant "auto" pass
        assertEquals("id", lowConfBackend.lastRequestedLanguage)
        assertEquals(1, lowConfBackend.detectInvocationCount)
        assertEquals(1, lowConfBackend.transcribeInvocationCount)
        assertTrue(transcribingPcts.contains(0))
        assertTrue(transcribingPcts.contains(100))
        assertEquals(transcribingPcts.filterNotNull().sorted(), transcribingPcts.filterNotNull())
        assertFalse(result.translationApplied)
        assertNull(result.targetLanguage)
        assertNotNull(result.lowConfidenceWarning)
        assertTrue(result.fileName.endsWith(".vtt"))
        val savedContent = File(URI(result.outputUri).path).readText()
        assertTrue(savedContent.startsWith("WEBVTT"))
        assertTrue(savedContent.contains("Halo semua"))
    }

    @Test
    fun `propagates NO_AUDIO_TRACK cleanly without hanging`() = runTest {
        val audioExtractor = mockk<AudioExtractor>()
        coEvery { audioExtractor.extractMono16k(any(), any(), any()) } throws
            AudioExtractionException("NO_AUDIO_TRACK", "Video ini tidak memiliki trek audio.")

        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = audioExtractor,
            whisperEngine = WhisperEngine(FakeWhisperBackend()),
            translationEngine = fakeMlKitEngine(),
            subtitleExporter = createExporter()
        )

        try {
            manager.runPipeline(
                jobId = "job_noaudio",
                sourceUri = mockFileUri("/tmp/silent.mp4"),
                mediaTitle = "silent.mp4",
                settings = SubtitleSettings(enabled = true, modelId = WhisperModelId.BASE),
                cancellationFlag = AtomicBoolean(false),
                sink = object : SubtitleProgressSink {
                    override suspend fun onStateChanged(state: SubtitleJobState) {}
                }
            )
            fail("Expected NO_AUDIO_TRACK")
        } catch (spe: SubtitlePipelineException) {
            assertEquals("NO_AUDIO_TRACK", spe.code)
        }
    }

    @Test
    fun `supports cooperative cancellation during native Whisper execution`() = runTest {
        val audioExtractor = mockk<AudioExtractor>()
        coEvery { audioExtractor.extractMono16k(any(), any(), any()) } returns ExtractedAudio(
            samples16kMono = FloatArray(16_000) { 0.1f },
            durationMs = 1000L,
            sourceSampleRate = 16_000,
            sourceChannels = 1
        )
        val flag = AtomicBoolean(false)
        val cancellableBackend = FakeWhisperBackend(
            onTranscribeHook = { ptr, b ->
                flag.set(true)
                b.cancel(ptr)
            }
        )
        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = audioExtractor,
            whisperEngine = WhisperEngine(cancellableBackend),
            translationEngine = fakeMlKitEngine(),
            subtitleExporter = createExporter()
        )

        val states = mutableListOf<SubtitleJobState>()
        try {
            manager.runPipeline(
                jobId = "job_cancel",
                sourceUri = mockFileUri("/tmp/cancel.mp4"),
                mediaTitle = "cancel.mp4",
                settings = SubtitleSettings(enabled = true, modelId = WhisperModelId.BASE),
                cancellationFlag = flag,
                sink = object : SubtitleProgressSink {
                    override suspend fun onStateChanged(state: SubtitleJobState) {
                        states.add(state)
                    }
                }
            )
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            assertEquals(SubtitlePipelineStage.CANCELLED, states.last().stage)
        }
    }

    @Test
    fun `effectiveModel upgrades English-only model to multilingual when mode requires Indonesian or Auto`() {
        val enToId = SubtitleSettings(
            enabled = true,
            modelId = WhisperModelId.TINY_EN,
            mode = SubtitleMode.EN_TO_ID
        )
        assertEquals(WhisperModelId.TINY_EN, enToId.effectiveModel())

        val idToEn = SubtitleSettings(
            enabled = true,
            modelId = WhisperModelId.TINY_EN,
            mode = SubtitleMode.ID_TO_EN
        )
        assertEquals(WhisperModelId.TINY, idToEn.effectiveModel())

        val autoDetect = SubtitleSettings(
            enabled = true,
            modelId = WhisperModelId.BASE_EN,
            mode = SubtitleMode.AUTO_DETECT
        )
        assertEquals(WhisperModelId.BASE, autoDetect.effectiveModel())
    }

    @Test
    fun `completes end to end pipeline through FFmpeg hard and soft subtitle once without overwriting source video`() = runTest {
        val sourceBytes = ByteArray(1024) { 0x55 }
        val sourceVideo = File(tempDir, "original_source_video.mp4").apply { writeBytes(sourceBytes) }

        val audioExtractor = mockk<AudioExtractor>()
        coEvery { audioExtractor.extractMono16k(any(), any(), any()) } returns ExtractedAudio(
            samples16kMono = FloatArray(16_000) { 0.1f },
            durationMs = 5_000L,
            sourceSampleRate = 48_000,
            sourceChannels = 2
        )

        val ctx = mockk<Context>(relaxed = true)
        every { ctx.cacheDir } returns tempDir
        every { ctx.filesDir } returns docsDir
        every { ctx.getExternalFilesDir(any()) } returns docsDir

        val probeInput = VideoProbeInfo(
            durationMs = 5_000L,
            hasVideo = true,
            videoCodec = "h264",
            width = 1080,
            height = 1920,
            rotationDegrees = 0,
            hasAudio = true,
            audioCodec = "aac",
            bitrateBps = 2_400_000L
        )

        val backend = object : FFmpegBackend {
            override fun ensureFontConfig(context: Context) {}
            override fun probeMedia(filePath: String): VideoProbeInfo {
                return if (filePath.endsWith("out_job_hard.mp4") || filePath.endsWith("out_job_soft.mp4")) {
                    probeInput.copy(hasSubtitleStream = filePath.contains("soft"))
                } else {
                    probeInput
                }
            }

            override suspend fun executeArguments(
                args: Array<String>,
                durationMs: Long,
                onProgressPercent: (Int) -> Unit
            ): FFmpegExecutionResult {
                onProgressPercent(50)
                val outFile = File(args.last())
                outFile.writeBytes(ByteArray(3072) { 0x7A })
                onProgressPercent(95)
                return FFmpegExecutionResult(success = true, cancelled = false, returnCode = 0, logsTail = "")
            }

            override fun cancelActiveSession() {}
        }

        val whisperBackend = FakeWhisperBackend(finalLang = "en")
        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = audioExtractor,
            whisperEngine = WhisperEngine(whisperBackend),
            translationEngine = fakeMlKitEngine("ID"),
            subtitleExporter = createExporter(),
            ffmpegProcessor = FFmpegProcessor(ctx, backend) { 500_000_000L },
            storageManager = null,
            appContext = ctx
        )

        val hardStages = mutableListOf<SubtitlePipelineStage>()
        val hardResult = manager.runPipeline(
            jobId = "job_hard",
            sourceUri = mockFileUri(sourceVideo.absolutePath),
            mediaTitle = "original_source_video.mp4",
            settings = SubtitleSettings(
                enabled = true,
                modelId = WhisperModelId.BASE,
                mode = SubtitleMode.EN_TO_ID,
                format = SubtitleFormat.SRT,
                outputType = SubtitleOutputType.HARD_SUBTITLE
            ),
            cancellationFlag = AtomicBoolean(false),
            sink = object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {
                    hardStages.add(state.stage)
                }
            }
        )

        assertEquals(1, whisperBackend.transcribeInvocationCount)
        assertTrue(hardStages.contains(SubtitlePipelineStage.PROCESSING_VIDEO))
        assertTrue(hardStages.contains(SubtitlePipelineStage.VALIDATING_OUTPUT))
        assertTrue(hardStages.contains(SubtitlePipelineStage.SAVING_RESULT))
        assertEquals(SubtitlePipelineStage.COMPLETED, hardStages.last())
        assertEquals(SubtitleOutputType.HARD_SUBTITLE, hardResult.outputType)
        assertNotNull(hardResult.videoOutputUri)
        assertNotNull(hardResult.subtitleOutputUri)
        assertTrue(hardResult.audioPreserved)
        assertTrue(hardResult.videoFileName!!.contains("_hard_"))
        assertTrue(hardResult.videoFileName!!.endsWith(".mp4"))
        assertEquals(sourceBytes.toList(), sourceVideo.readBytes().toList())

        val hardSavedFile = File(URI(hardResult.videoOutputUri!!).path)
        assertTrue(hardSavedFile.exists())
        assertFalse(hardSavedFile.absolutePath == sourceVideo.absolutePath)
        assertFalse(File(tempDir, "instaflow_sub_work/job_hard").exists())

        val softResult = manager.runPipeline(
            jobId = "job_soft",
            sourceUri = mockFileUri(sourceVideo.absolutePath),
            mediaTitle = "original_source_video.mp4",
            settings = SubtitleSettings(
                enabled = true,
                modelId = WhisperModelId.BASE,
                mode = SubtitleMode.EN_TO_ID,
                format = SubtitleFormat.VTT,
                outputType = SubtitleOutputType.SOFT_SUBTITLE
            ),
            cancellationFlag = AtomicBoolean(false),
            sink = object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {}
            }
        )

        assertEquals(2, whisperBackend.transcribeInvocationCount)
        assertEquals(SubtitleOutputType.SOFT_SUBTITLE, softResult.outputType)
        assertTrue(softResult.videoFileName!!.contains("_soft_"))
        assertTrue(File(URI(softResult.videoOutputUri!!).path).exists())
        assertFalse(File(tempDir, "instaflow_sub_work/job_soft").exists())
    }

    @Test
    fun `sanitizes non-finite NaN and Inf PCM samples before native Whisper inference`() = runTest {
        val backend = FakeWhisperBackend(finalLang = "id")
        val engine = WhisperEngine(backend)
        val modelMgr = readyModelManager()
        val dirtySamples = floatArrayOf(0.25f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 2.5f, -3.0f)

        engine.transcribe(
            modelFile = modelMgr.modelFile(WhisperModelId.BASE),
            modelSpec = WhisperModelId.BASE,
            samples16kMono = dirtySamples,
            sourceLanguage = SubtitleLanguage.INDONESIAN
        )

        val passed = backend.lastTranscribedAudio
        assertNotNull(passed)
        assertTrue(passed!!.all { it.isFinite() && it in -1.0f..1.0f })
        assertEquals(0.25f, passed[0], 0.0001f)
        assertEquals(0.0f, passed[1], 0.0001f)
        assertEquals(0.0f, passed[2], 0.0001f)
        assertEquals(0.0f, passed[3], 0.0001f)
        assertEquals(1.0f, passed[4], 0.0001f)
        assertEquals(-1.0f, passed[5], 0.0001f)
    }

    @Test
    fun `cancels cleanly when native detectLanguageWithCancel returns cancelled`() = runTest {
        val backend = object : WhisperBackend {
            override val isAvailable: Boolean = true
            override val unavailableReason: String? = null
            override fun initContext(modelPath: String): Long = 1001L
            override fun freeContext(contextPtr: Long) {}
            override fun isMultilingual(contextPtr: Long): Boolean = true
            override fun createCancelToken(): Long = 99L
            override fun cancel(tokenPtr: Long) {}
            override fun freeCancelToken(tokenPtr: Long) {}
            override fun detectLanguage(contextPtr: Long, numThreads: Int, audioData: FloatArray): String =
                """{"ok":false,"cancelled":true,"error":"cancelled"}"""
            override fun detectLanguageWithCancel(
                contextPtr: Long,
                numThreads: Int,
                audioData: FloatArray,
                cancelTokenPtr: Long
            ): String = """{"ok":false,"cancelled":true,"error":"cancelled"}"""
            override fun transcribe(
                contextPtr: Long,
                numThreads: Int,
                language: String,
                translateToEnglish: Boolean,
                audioData: FloatArray,
                cancelTokenPtr: Long,
                callback: WhisperProgressListener?
            ): Int {
                fail("transcribe should not be called after detectLanguage cancellation")
                return 0
            }
            override fun getDetectedLanguage(contextPtr: Long): String = ""
            override fun getSegmentCount(contextPtr: Long): Int = 0
            override fun getSegmentT0(contextPtr: Long, index: Int): Long = 0L
            override fun getSegmentT1(contextPtr: Long, index: Int): Long = 0L
            override fun getSegmentText(contextPtr: Long, index: Int): String = ""
            override fun getSegmentNoSpeechProb(contextPtr: Long, index: Int): Float = 0f
            override fun getSystemInfo(): String = "NEON = 1"
        }

        val engine = WhisperEngine(backend)
        val modelMgr = readyModelManager()
        try {
            engine.transcribe(
                modelFile = modelMgr.modelFile(WhisperModelId.BASE),
                modelSpec = WhisperModelId.BASE,
                samples16kMono = FloatArray(16_000) { 0.1f },
                sourceLanguage = SubtitleLanguage.AUTO
            )
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // expected
        }
    }

    @Test
    fun `stages content URI into persistent workspace and survives cacheDir wipe mid-job`() = runTest {
        val sourceBytes = ByteArray(2048) { 0x3C }
        val cacheDir = File(tempDir, "ephemeral_cache").apply { mkdirs() }
        val filesDir = File(tempDir, "persistent_files").apply { mkdirs() }

        val contentUri = mockk<Uri>(relaxed = true).apply {
            every { scheme } returns "content"
            every { path } returns "/external/video/media/901"
            every { this@apply.toString() } returns "content://media/external/video/media/901"
        }

        val resolver = mockk<android.content.ContentResolver>(relaxed = true)
        every { resolver.openAssetFileDescriptor(contentUri, "r") } returns null
        every { resolver.openInputStream(contentUri) } answers { java.io.ByteArrayInputStream(sourceBytes) }

        val ctx = mockk<Context>(relaxed = true)
        every { ctx.cacheDir } returns cacheDir
        every { ctx.filesDir } returns filesDir
        every { ctx.getExternalFilesDir(any()) } returns filesDir
        every { ctx.contentResolver } returns resolver

        val audioExtractor = mockk<AudioExtractor>()
        coEvery { audioExtractor.extractMono16k(any(), any(), any()) } coAnswers {
            // Simulate Android OS clearing cacheDir while Whisper / audio stage is active
            cacheDir.deleteRecursively()
            ExtractedAudio(
                samples16kMono = FloatArray(16_000) { 0.1f },
                durationMs = 4_000L,
                sourceSampleRate = 48_000,
                sourceChannels = 2
            )
        }

        val probeInput = VideoProbeInfo(
            durationMs = 4_000L,
            hasVideo = true,
            videoCodec = "h264",
            width = 1080,
            height = 1920,
            rotationDegrees = 0,
            hasAudio = true,
            audioCodec = "aac",
            bitrateBps = 2_000_000L
        )
        var capturedFfmpegInput: File? = null
        val backend = object : FFmpegBackend {
            override fun ensureFontConfig(context: Context) {}
            override fun probeMedia(filePath: String): VideoProbeInfo = probeInput
            override suspend fun executeArguments(
                args: Array<String>,
                durationMs: Long,
                onProgressPercent: (Int) -> Unit
            ): FFmpegExecutionResult {
                val inputIdx = args.indexOf("-i")
                if (inputIdx >= 0 && inputIdx + 1 < args.size) {
                    capturedFfmpegInput = File(args[inputIdx + 1])
                    assertTrue(capturedFfmpegInput!!.exists())
                    assertEquals(sourceBytes.size.toLong(), capturedFfmpegInput!!.length())
                }
                File(args.last()).writeBytes(ByteArray(3072) { 0x6A })
                return FFmpegExecutionResult(success = true, cancelled = false, returnCode = 0, logsTail = "")
            }
            override fun cancelActiveSession() {}
        }

        val storageManager = mockk<Hasyim56StorageManager>(relaxed = true)
        every { storageManager.getPersistedTreeUri() } returns null

        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = audioExtractor,
            whisperEngine = WhisperEngine(FakeWhisperBackend(finalLang = "en")),
            translationEngine = fakeMlKitEngine("ID"),
            subtitleExporter = SubtitleExporter(ctx, storageManager),
            ffmpegProcessor = FFmpegProcessor(ctx, backend) { 500_000_000L },
            storageManager = null,
            appContext = ctx
        )

        val result = manager.runPipeline(
            jobId = "sub_cache_survive",
            sourceUri = contentUri,
            mediaTitle = "cache_survive.mp4",
            settings = SubtitleSettings(
                enabled = true,
                modelId = WhisperModelId.BASE,
                mode = SubtitleMode.EN_TO_ID,
                format = SubtitleFormat.SRT,
                outputType = SubtitleOutputType.HARD_SUBTITLE
            ),
            cancellationFlag = AtomicBoolean(false),
            sink = object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {}
            }
        )

        assertNotNull(capturedFfmpegInput)
        assertTrue(capturedFfmpegInput!!.canonicalPath.startsWith(filesDir.canonicalPath))
        assertEquals("input_source.mp4", capturedFfmpegInput!!.name)
        assertNotNull(result.videoOutputUri)
        assertTrue(result.outputSizeBytes > 0L)
        assertFalse(File(filesDir, "instaflow_sub_work/sub_cache_survive").exists())
    }

    @Test
    fun `recreates workspace if deleted mid-job before Stage 8 instead of failing with ENOENT`() = runTest {
        val sourceBytes = ByteArray(1536) { 0x22 }
        val cacheDir = File(tempDir, "cache_fallback").apply { mkdirs() }
        val filesDir = File(tempDir, "files_work").apply { mkdirs() }

        val contentUri = mockk<Uri>(relaxed = true).apply {
            every { scheme } returns "content"
            every { path } returns "/external/video/media/902"
            every { this@apply.toString() } returns "content://media/external/video/media/902"
        }

        val resolver = mockk<android.content.ContentResolver>(relaxed = true)
        every { resolver.openAssetFileDescriptor(contentUri, "r") } returns null
        every { resolver.openInputStream(contentUri) } answers { java.io.ByteArrayInputStream(sourceBytes) }

        val ctx = mockk<Context>(relaxed = true)
        every { ctx.cacheDir } returns cacheDir
        every { ctx.filesDir } returns filesDir
        every { ctx.getExternalFilesDir(any()) } returns filesDir
        every { ctx.contentResolver } returns resolver

        val audioExtractor = mockk<AudioExtractor>()
        coEvery { audioExtractor.extractMono16k(any(), any(), any()) } coAnswers {
            // Simulate external deletion of the entire job work directory mid-job
            File(filesDir, "instaflow_sub_work").deleteRecursively()
            ExtractedAudio(
                samples16kMono = FloatArray(16_000) { 0.1f },
                durationMs = 3_000L,
                sourceSampleRate = 44_100,
                sourceChannels = 1
            )
        }

        val probeInput = VideoProbeInfo(
            durationMs = 3_000L,
            hasVideo = true,
            videoCodec = "h264",
            width = 720,
            height = 1280,
            rotationDegrees = 0,
            hasAudio = true,
            audioCodec = "aac",
            bitrateBps = 1_500_000L
        )
        val backend = object : FFmpegBackend {
            override fun ensureFontConfig(context: Context) {}
            override fun probeMedia(filePath: String): VideoProbeInfo = probeInput
            override suspend fun executeArguments(
                args: Array<String>,
                durationMs: Long,
                onProgressPercent: (Int) -> Unit
            ): FFmpegExecutionResult {
                val inputFile = File(args[args.indexOf("-i") + 1])
                assertTrue("input_source.mp4 must be re-staged safely", inputFile.isFile && inputFile.length() == sourceBytes.size.toLong())
                File(args.last()).writeBytes(ByteArray(2048) { 0x44 })
                return FFmpegExecutionResult(success = true, cancelled = false, returnCode = 0, logsTail = "")
            }
            override fun cancelActiveSession() {}
        }

        val storageManager = mockk<Hasyim56StorageManager>(relaxed = true)
        every { storageManager.getPersistedTreeUri() } returns null

        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = audioExtractor,
            whisperEngine = WhisperEngine(FakeWhisperBackend(finalLang = "en")),
            translationEngine = fakeMlKitEngine("ID"),
            subtitleExporter = SubtitleExporter(ctx, storageManager),
            ffmpegProcessor = FFmpegProcessor(ctx, backend) { 500_000_000L },
            storageManager = null,
            appContext = ctx
        )

        val result = manager.runPipeline(
            jobId = "sub_recreate_work",
            sourceUri = contentUri,
            mediaTitle = "recreate_work.mp4",
            settings = SubtitleSettings(
                enabled = true,
                modelId = WhisperModelId.BASE,
                mode = SubtitleMode.EN_TO_ID,
                format = SubtitleFormat.SRT,
                outputType = SubtitleOutputType.SOFT_SUBTITLE
            ),
            cancellationFlag = AtomicBoolean(false),
            sink = object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {}
            }
        )

        assertEquals(SubtitleOutputType.SOFT_SUBTITLE, result.outputType)
        assertTrue(result.outputSizeBytes > 0L)
    }

    @Test
    fun `fails with UNREADABLE_SOURCE and FAILED state when content URI cannot be opened`() = runTest {
        val resolver = mockk<android.content.ContentResolver>(relaxed = true)
        every { resolver.openAssetFileDescriptor(any(), any()) } returns null
        every { resolver.openInputStream(any()) } returns null

        val ctx = mockk<Context>(relaxed = true)
        every { ctx.cacheDir } returns tempDir
        every { ctx.filesDir } returns docsDir
        every { ctx.getExternalFilesDir(any()) } returns docsDir
        every { ctx.contentResolver } returns resolver

        val contentUri = mockk<Uri>(relaxed = true).apply {
            every { scheme } returns "content"
            every { path } returns "/missing/999"
            every { this@apply.toString() } returns "content://media/external/video/media/999"
        }

        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = mockk(relaxed = true),
            whisperEngine = WhisperEngine(FakeWhisperBackend()),
            translationEngine = fakeMlKitEngine(),
            subtitleExporter = createExporter(),
            ffmpegProcessor = FFmpegProcessor(ctx, mockk(relaxed = true)) { 500_000_000L },
            storageManager = null,
            appContext = ctx
        )

        val states = mutableListOf<SubtitleJobState>()
        try {
            manager.runPipeline(
                jobId = "sub_unreadable",
                sourceUri = contentUri,
                mediaTitle = "missing.mp4",
                settings = SubtitleSettings(enabled = true, outputType = SubtitleOutputType.HARD_SUBTITLE),
                cancellationFlag = AtomicBoolean(false),
                sink = object : SubtitleProgressSink {
                    override suspend fun onStateChanged(state: SubtitleJobState) {
                        states.add(state)
                    }
                }
            )
            fail("Expected UNREADABLE_SOURCE")
        } catch (spe: SubtitlePipelineException) {
            assertEquals("UNREADABLE_SOURCE", spe.code)
            assertEquals(SubtitlePipelineStage.FAILED, states.last().stage)
            assertFalse(states.any { it.stage == SubtitlePipelineStage.COMPLETED })
        }
    }

    @Test
    fun `isolates workspaces for two adjacent subtitle jobs`() = runTest {
        val video1 = File(tempDir, "clip_one.mp4").apply { writeBytes(ByteArray(1024) { 0x11 }) }
        val video2 = File(tempDir, "clip_two.mp4").apply { writeBytes(ByteArray(1024) { 0x22 }) }

        val ctx = mockk<Context>(relaxed = true)
        every { ctx.cacheDir } returns tempDir
        every { ctx.filesDir } returns docsDir
        every { ctx.getExternalFilesDir(any()) } returns docsDir

        val audioExtractor = mockk<AudioExtractor>()
        coEvery { audioExtractor.extractMono16k(any(), any(), any()) } returns ExtractedAudio(
            samples16kMono = FloatArray(16_000) { 0.1f },
            durationMs = 2_000L,
            sourceSampleRate = 48_000,
            sourceChannels = 2
        )

        val probeInput = VideoProbeInfo(
            durationMs = 2_000L,
            hasVideo = true,
            videoCodec = "h264",
            width = 720,
            height = 1280,
            rotationDegrees = 0,
            hasAudio = true,
            audioCodec = "aac",
            bitrateBps = 1_500_000L
        )
        val backend = object : FFmpegBackend {
            override fun ensureFontConfig(context: Context) {}
            override fun probeMedia(filePath: String): VideoProbeInfo = probeInput
            override suspend fun executeArguments(
                args: Array<String>,
                durationMs: Long,
                onProgressPercent: (Int) -> Unit
            ): FFmpegExecutionResult {
                File(args.last()).writeBytes(ByteArray(2048) { 0x55 })
                return FFmpegExecutionResult(success = true, cancelled = false, returnCode = 0, logsTail = "")
            }
            override fun cancelActiveSession() {}
        }

        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = audioExtractor,
            whisperEngine = WhisperEngine(FakeWhisperBackend(finalLang = "en")),
            translationEngine = fakeMlKitEngine("ID"),
            subtitleExporter = createExporter(),
            ffmpegProcessor = FFmpegProcessor(ctx, backend) { 500_000_000L },
            storageManager = null,
            appContext = ctx
        )

        val res1 = manager.runPipeline(
            jobId = "sub_adj_1",
            sourceUri = mockFileUri(video1.absolutePath),
            mediaTitle = "clip_one.mp4",
            settings = SubtitleSettings(enabled = true, outputType = SubtitleOutputType.HARD_SUBTITLE),
            cancellationFlag = AtomicBoolean(false),
            sink = object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {}
            }
        )
        val res2 = manager.runPipeline(
            jobId = "sub_adj_2",
            sourceUri = mockFileUri(video2.absolutePath),
            mediaTitle = "clip_two.mp4",
            settings = SubtitleSettings(enabled = true, outputType = SubtitleOutputType.SOFT_SUBTITLE),
            cancellationFlag = AtomicBoolean(false),
            sink = object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {}
            }
        )

        assertEquals("sub_adj_1", res1.jobId)
        assertEquals("sub_adj_2", res2.jobId)
        assertTrue(res1.outputUri != res2.outputUri)
        assertTrue(File(URI(res1.videoOutputUri!!).path).exists())
        assertTrue(File(URI(res2.videoOutputUri!!).path).exists())
    }

    @Test
    fun `translation failure preserves FAILED state and retry reuses original Whisper transcription without re-downloading model`() = runTest {
        val video = File(tempDir, "en_talk.mp4").apply { writeBytes(ByteArray(1024) { 0x33 }) }
        val videoUri = mockFileUri(video.absolutePath)

        val extractCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val audioExtractor = mockk<AudioExtractor>()
        coEvery { audioExtractor.extractMono16k(any(), any(), any()) } answers {
            extractCalls.incrementAndGet()
            ExtractedAudio(
                samples16kMono = FloatArray(16_000) { 0.1f },
                durationMs = 4_200L,
                sourceSampleRate = 48_000,
                sourceChannels = 1
            )
        }

        val whisperBackend = FakeWhisperBackend(
            finalLang = "en",
            detectedJson = """{"ok":true,"language":"en","probability":0.96}""",
            segments = listOf(
                Triple(10L, 190L, "Hello world"),
                Triple(220L, 410L, "Testing subtitle retry")
            )
        )

        var failTranslation = true
        val translationEngine = MlKitTranslationEngine(
            backend = object : MlKitBackend {
                override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                    return object : TranslatorSession {
                        override suspend fun ensureModelReady() {
                            if (failTranslation) {
                                throw java.util.concurrent.ExecutionException(
                                    "1 out of 1 underlying tasks failed",
                                    IOException("Temporary network drop")
                                )
                            }
                        }

                        override suspend fun translateText(text: String): String = when (text) {
                            "Hello world" -> "Halo dunia"
                            "Testing subtitle retry" -> "Menguji ulang subtitle"
                            else -> text
                        }

                        override fun close() {}
                    }
                }

                override suspend fun isModelDownloaded(mlKitLang: String): Boolean = mlKitLang == "en"
                override suspend fun deleteModel(mlKitLang: String): Boolean = true
            },
            maxModelDownloadRetries = 0,
            delayFn = {}
        )

        val modelMgr = readyModelManager()
        val manager = SubtitleManager(
            modelManager = modelMgr,
            audioExtractor = audioExtractor,
            whisperEngine = WhisperEngine(whisperBackend),
            translationEngine = translationEngine,
            subtitleExporter = createExporter()
        )

        val settings = SubtitleSettings(
            enabled = true,
            modelId = WhisperModelId.BASE,
            mode = SubtitleMode.EN_TO_ID,
            format = SubtitleFormat.SRT,
            outputType = SubtitleOutputType.SUBTITLE_ONLY
        )

        // First run fails during Stage 6 translation; must NOT fake success or write an SRT file
        val failedStates = mutableListOf<SubtitleJobState>()
        try {
            manager.runPipeline(
                jobId = "sub_tr_fail_1",
                sourceUri = videoUri,
                mediaTitle = "en_talk.mp4",
                settings = settings,
                cancellationFlag = AtomicBoolean(false),
                sink = object : SubtitleProgressSink {
                    override suspend fun onStateChanged(state: SubtitleJobState) {
                        failedStates.add(state)
                    }
                }
            )
            fail("Expected SubtitlePipelineException on translation failure")
        } catch (spe: SubtitlePipelineException) {
            assertEquals("TRANSLATION_MODEL_DOWNLOAD_FAILED", spe.code)
            assertTrue("Must surface real unwrapped IO cause", spe.message!!.contains("Temporary network drop"))
            assertFalse("Must NOT show generic wrapper", spe.message!!.contains("1 out of 1 underlying tasks failed"))
        }

        val lastFailed = failedStates.last()
        assertEquals(SubtitlePipelineStage.FAILED, lastFailed.stage)
        assertEquals("en", lastFailed.detectedLanguage)
        assertEquals(1, extractCalls.get())
        assertEquals(1, whisperBackend.transcribeInvocationCount)
        assertNull(lastFailed.result)
        val srtFilesAfterFail = docsDir.walkTopDown().filter { it.isFile && it.extension == "srt" }.toList()
        assertTrue("No fake SRT file should be written when translation fails", srtFilesAfterFail.isEmpty())

        // Second run ("Ulangi Proses Subtitle") succeeds and MUST reuse preserved Whisper transcription
        failTranslation = false
        val retryResult = manager.runPipeline(
            jobId = "sub_tr_retry_2",
            sourceUri = videoUri,
            mediaTitle = "en_talk.mp4",
            settings = settings,
            cancellationFlag = AtomicBoolean(false),
            sink = object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {}
            }
        )

        assertTrue(retryResult.translationApplied)
        assertEquals("en", retryResult.detectedSourceLanguage)
        assertEquals("id", retryResult.targetLanguage)
        assertEquals(2, retryResult.segmentCount)
        assertEquals("Must skip redundant audio extraction on retry", 1, extractCalls.get())
        assertEquals("Must skip redundant Whisper inference on retry", 1, whisperBackend.transcribeInvocationCount)
        assertTrue("Existing Whisper model must remain intact", modelMgr.modelFile(WhisperModelId.BASE).isFile)

        val srtFilesAfterRetry = docsDir.walkTopDown().filter { it.isFile && it.extension == "srt" }.toList()
        assertEquals("Retry must produce exactly one SRT file with no duplicates", 1, srtFilesAfterRetry.size)
        val srtText = srtFilesAfterRetry.first().readText(Charsets.UTF_8)
        assertTrue(srtText.contains("1\n00:00:00,100 --> 00:00:01,900\nHalo dunia"))
        assertTrue(srtText.contains("2\n00:00:02,200 --> 00:00:04,100\nMenguji ulang subtitle"))
    }

    @Test
    fun `clears preserved transcription when retry is cancelled`() = runTest {
        val video = File(tempDir, "cancel_retry.mp4").apply { writeBytes(ByteArray(1024) { 0x44 }) }
        val videoUri = mockFileUri(video.absolutePath)

        val audioExtractor = mockk<AudioExtractor>()
        coEvery { audioExtractor.extractMono16k(any(), any(), any()) } returns ExtractedAudio(
            samples16kMono = FloatArray(16_000) { 0.1f },
            durationMs = 2_000L,
            sourceSampleRate = 48_000,
            sourceChannels = 1
        )
        val whisperBackend = FakeWhisperBackend(finalLang = "en")
        var mode = 0 // 0=fail, 1=cancel, 2=succeed
        val translationEngine = MlKitTranslationEngine(
            backend = object : MlKitBackend {
                override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                    return object : TranslatorSession {
                        override suspend fun ensureModelReady() {
                            when (mode) {
                                0 -> throw IOException("Network hiccup")
                                1 -> throw CancellationException("User cancelled")
                            }
                        }

                        override suspend fun translateText(text: String): String = "[ID] $text"
                        override fun close() {}
                    }
                }

                override suspend fun isModelDownloaded(mlKitLang: String): Boolean = false
                override suspend fun deleteModel(mlKitLang: String): Boolean = true
            },
            maxModelDownloadRetries = 0,
            delayFn = {}
        )
        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = audioExtractor,
            whisperEngine = WhisperEngine(whisperBackend),
            translationEngine = translationEngine,
            subtitleExporter = createExporter()
        )
        val settings = SubtitleSettings(
            enabled = true,
            modelId = WhisperModelId.BASE,
            mode = SubtitleMode.EN_TO_ID,
            outputType = SubtitleOutputType.SUBTITLE_ONLY
        )

        try {
            manager.runPipeline("sub_c_1", videoUri, "cancel_retry.mp4", settings, AtomicBoolean(false), object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {}
            })
            fail("Expected failure")
        } catch (_: SubtitlePipelineException) {
        }
        assertEquals(1, whisperBackend.transcribeInvocationCount)

        mode = 1
        try {
            manager.runPipeline("sub_c_2", videoUri, "cancel_retry.mp4", settings, AtomicBoolean(false), object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {}
            })
            fail("Expected cancellation")
        } catch (_: CancellationException) {
        }
        // Retry 2 reused preserved cache
        assertEquals(1, whisperBackend.transcribeInvocationCount)

        // After cancellation, cache was cleared so next run transcribes cleanly again
        mode = 2
        val okResult = manager.runPipeline("sub_c_3", videoUri, "cancel_retry.mp4", settings, AtomicBoolean(false), object : SubtitleProgressSink {
            override suspend fun onStateChanged(state: SubtitleJobState) {}
        })
        assertTrue(okResult.translationApplied)
        assertEquals(2, whisperBackend.transcribeInvocationCount)
    }

    @Test
    fun `does not cache transcription when Whisper fails before translation`() = runTest {
        val video = File(tempDir, "whisper_err.mp4").apply { writeBytes(ByteArray(1024) { 0x55 }) }
        val videoUri = mockFileUri(video.absolutePath)

        val audioExtractor = mockk<AudioExtractor>()
        coEvery { audioExtractor.extractMono16k(any(), any(), any()) } returns ExtractedAudio(
            samples16kMono = FloatArray(16_000) { 0.1f },
            durationMs = 2_000L,
            sourceSampleRate = 48_000,
            sourceChannels = 1
        )
        var failWhisper = true
        val whisperBackend = object : WhisperBackend by FakeWhisperBackend(finalLang = "en") {
            override fun transcribe(
                contextPtr: Long,
                numThreads: Int,
                language: String,
                translateToEnglish: Boolean,
                audioData: FloatArray,
                cancelTokenPtr: Long,
                callback: WhisperProgressListener?
            ): Int = if (failWhisper) -9 else 0
        }
        val manager = SubtitleManager(
            modelManager = readyModelManager(),
            audioExtractor = audioExtractor,
            whisperEngine = WhisperEngine(whisperBackend),
            translationEngine = fakeMlKitEngine("ID"),
            subtitleExporter = createExporter()
        )
        val settings = SubtitleSettings(
            enabled = true,
            modelId = WhisperModelId.BASE,
            mode = SubtitleMode.EN_TO_ID,
            outputType = SubtitleOutputType.SUBTITLE_ONLY
        )

        try {
            manager.runPipeline("sub_w_1", videoUri, "whisper_err.mp4", settings, AtomicBoolean(false), object : SubtitleProgressSink {
                override suspend fun onStateChanged(state: SubtitleJobState) {}
            })
            fail("Expected Whisper failure")
        } catch (spe: SubtitlePipelineException) {
            assertEquals("TRANSCRIPTION_FAILED", spe.code)
        }

        failWhisper = false
        val okResult = manager.runPipeline("sub_w_2", videoUri, "whisper_err.mp4", settings, AtomicBoolean(false), object : SubtitleProgressSink {
            override suspend fun onStateChanged(state: SubtitleJobState) {}
        })
        assertTrue(okResult.translationApplied)
        assertEquals(2, okResult.segmentCount)
    }
}
