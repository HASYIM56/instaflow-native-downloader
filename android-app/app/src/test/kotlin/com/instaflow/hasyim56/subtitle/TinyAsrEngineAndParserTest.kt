package com.instaflow.hasyim56.subtitle

import com.instaflow.hasyim56.subtitle.model.SubtitleLanguage
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrBackend
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrEngine
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrProgressListener
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSegmentParser
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec
import com.instaflow.hasyim56.subtitle.whisper.LanguageDetectionResult
import com.instaflow.hasyim56.subtitle.whisper.WhisperEngineException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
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

class TinyAsrEngineAndParserTest {

    private lateinit var bundleDir: File

    @Before
    fun setUp() {
        bundleDir = File(System.getProperty("java.io.tmpdir"), "tinyasr_engine_test_${System.nanoTime()}").apply {
            mkdirs()
        }
        File(bundleDir, TinyAsrSpec.ARTIFACT_ID_MS.extractedFileName).writeBytes(ByteArray(128) { 0x01 })
        File(bundleDir, TinyAsrSpec.ARTIFACT_EN.extractedFileName).writeBytes(ByteArray(128) { 0x02 })
        File(bundleDir, TinyAsrSpec.ARTIFACT_SILERO_VAD.extractedFileName).writeBytes(ByteArray(64) { 0x03 })
    }

    @After
    fun tearDown() {
        bundleDir.deleteRecursively()
    }

    private class FakeTinyAsrBackend(
        override val isAvailable: Boolean = true,
        override val unavailableReason: String? = null,
        override val supportedAbis: List<String> = listOf("arm64-v8a"),
        private val detectLanguageJson: String = """{"ok":false,"code":"LID_UNAVAILABLE"}""",
        private val responseJsonProvider: (lang: String, audio: FloatArray, cancelTokenPtr: Long) -> String = { _, _, _ ->
            """{"ok":true,"chunks":[[{"text":"Halo","start":0.0,"end":0.4},{"text":"dunia","start":0.45,"end":0.9},{"text":".","start":0.9,"end":0.95}]]}"""
        },
        private val emitProgressSteps: List<Int> = listOf(20, 60, 100),
        private val initReturnsZero: Boolean = false
    ) : TinyAsrBackend {
        var lastModelPath: String? = null
        var lastVadPath: String? = null
        var lastNumThreads: Int = 0
        var lastLanguage: String? = null
        var lastAudio: FloatArray? = null
        var lastBeamSize: Int = -1
        var detectLanguageCalled: Boolean = false
        var cancelled: Boolean = false
        var freedContextCount: Int = 0
        var freedTokenCount: Int = 0

        override fun detectLanguage(
            lidPath: String,
            vadPath: String?,
            audioData: FloatArray,
            candidates: String
        ): String {
            detectLanguageCalled = true
            return detectLanguageJson
        }

        override fun getVersion(): Int = 0x000100

        override fun initContext(modelPath: String, vadPath: String, numThreads: Int): Long {
            lastModelPath = modelPath
            lastVadPath = vadPath
            lastNumThreads = numThreads
            return if (initReturnsZero) 0L else 101L
        }

        override fun freeContext(contextPtr: Long) {
            if (contextPtr != 0L) freedContextCount += 1
        }

        override fun createCancelToken(): Long = 202L

        override fun cancel(tokenPtr: Long) {
            cancelled = true
        }

        override fun freeCancelToken(tokenPtr: Long) {
            if (tokenPtr != 0L) freedTokenCount += 1
        }

        override fun transcribeFile(
            contextPtr: Long,
            language: String,
            audioData: FloatArray,
            beamSize: Int,
            cancelTokenPtr: Long,
            callback: TinyAsrProgressListener?
        ): String {
            lastLanguage = language
            lastAudio = audioData.copyOf()
            lastBeamSize = beamSize
            emitProgressSteps.forEach { callback?.onProgress(it) }
            return responseJsonProvider(language, audioData, cancelTokenPtr)
        }
    }

    @Test
    fun `transcribes Indonesian audio using id-ms pack and releases native resources`() = runTest {
        val backend = FakeTinyAsrBackend()
        val engine = TinyAsrEngine(backend = backend, threadCountProvider = { 2 })
        val progressUpdates = mutableListOf<Int>()

        val result = engine.transcribe(
            bundleDir = bundleDir,
            samples16kMono = FloatArray(16_000) { 0.1f },
            sourceLanguage = SubtitleLanguage.INDONESIAN,
            mediaDurationMs = 1_000L,
            onProgress = { progressUpdates.add(it) }
        )

        assertEquals("id", result.detectedLanguage)
        assertEquals(1.0f, result.languageConfidence)
        assertNull(result.lowConfidenceWarning)
        assertEquals("id", backend.lastLanguage)
        assertTrue(backend.lastModelPath!!.endsWith("id-ms.tzf"))
        assertTrue(backend.lastVadPath!!.endsWith("silero_vad.onnx"))
        assertEquals(2, backend.lastNumThreads)
        assertEquals(TinyAsrSpec.DEFAULT_BEAM_SIZE, backend.lastBeamSize)
        assertEquals(1, result.segments.size)
        assertEquals("Halo dunia.", result.segments[0].originalText)
        assertTrue(result.segments[0].startMs >= 0L)
        assertTrue(result.segments[0].endMs <= 1_000L)
        assertEquals(1, backend.freedContextCount)
        assertEquals(1, backend.freedTokenCount)
        assertTrue(progressUpdates.contains(0))
        assertTrue(progressUpdates.last() == 100)
    }

    @Test
    fun `transcribes English audio using en-es-it-pt pack`() = runTest {
        val backend = FakeTinyAsrBackend(
            responseJsonProvider = { _, _, _ ->
                """{"ok":true,"chunks":[{"text":"Hello","start":0.1,"end":0.4},{"text":"world","start":0.45,"end":0.9},{"text":"from","start":1.8,"end":2.0},{"text":"TinyASR","start":2.05,"end":2.6}]}"""
            }
        )
        val engine = TinyAsrEngine(backend = backend, threadCountProvider = { 3 })

        val result = engine.transcribe(
            bundleDir = bundleDir,
            samples16kMono = FloatArray(48_000) { -0.05f },
            sourceLanguage = SubtitleLanguage.ENGLISH,
            mediaDurationMs = 3_000L
        )

        assertEquals("en", result.detectedLanguage)
        assertEquals("en", backend.lastLanguage)
        assertTrue(backend.lastModelPath!!.endsWith("en-es-it-pt.tzf"))
        assertEquals(2, result.segments.size)
        assertEquals("Hello world", result.segments[0].originalText)
        assertEquals("from TinyASR", result.segments[1].originalText)
        assertTrue(result.segments[0].endMs <= result.segments[1].startMs)
        assertTrue(result.segments[1].endMs <= 3_000L)
    }

    @Test
    fun `auto language falls back transparently to Indonesian with advisory warning`() = runTest {
        val backend = FakeTinyAsrBackend()
        val engine = TinyAsrEngine(backend = backend)
        var detectingCalled = false
        var detectedEvent: LanguageDetectionResult? = null

        val result = engine.transcribe(
            bundleDir = bundleDir,
            samples16kMono = FloatArray(16_000) { 0.0f },
            sourceLanguage = SubtitleLanguage.AUTO,
            mediaDurationMs = 1_000L,
            onStageDetectingLanguage = { detectingCalled = true },
            onLanguageDetected = { detectedEvent = it }
        )

        assertTrue(detectingCalled)
        assertNotNull(detectedEvent)
        assertEquals("id", detectedEvent!!.languageCode)
        assertTrue(detectedEvent!!.isLowConfidence)
        assertEquals("id", result.detectedLanguage)
        assertNotNull(result.lowConfidenceWarning)
    }

    @Test
    fun `sanitizes NaN, Infinity, and out-of-range PCM samples before passing to native`() = runTest {
        val backend = FakeTinyAsrBackend()
        val engine = TinyAsrEngine(backend = backend)
        val dirtySamples = floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 2.5f, -3.0f, 0.25f)

        engine.transcribe(
            bundleDir = bundleDir,
            samples16kMono = dirtySamples,
            sourceLanguage = SubtitleLanguage.INDONESIAN,
            mediaDurationMs = 500L
        )

        val passed = backend.lastAudio!!
        assertEquals(0.0f, passed[0], 0.0001f)
        assertEquals(0.0f, passed[1], 0.0001f)
        assertEquals(0.0f, passed[2], 0.0001f)
        assertEquals(1.0f, passed[3], 0.0001f)
        assertEquals(-1.0f, passed[4], 0.0001f)
        assertEquals(0.25f, passed[5], 0.0001f)
    }

    @Test
    fun `propagates cooperative cancellation cleanly and frees native resources`() = runTest {
        val backend = FakeTinyAsrBackend(
            responseJsonProvider = { _, _, _ -> """{"ok":false,"cancelled":true}""" }
        )
        val engine = TinyAsrEngine(backend = backend)

        try {
            engine.transcribe(
                bundleDir = bundleDir,
                samples16kMono = FloatArray(8_000) { 0.1f },
                sourceLanguage = SubtitleLanguage.ENGLISH
            )
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // expected
        }
        assertEquals(1, backend.freedContextCount)
        assertEquals(1, backend.freedTokenCount)
    }

    @Test
    fun `auto language uses tinylid when present and falls back on NO_SPEECH_DETECTED`() = runTest {
        File(bundleDir, TinyAsrSpec.ARTIFACT_TINYLID.extractedFileName).writeBytes(ByteArray(64) { 0x05 })

        val enBackend = FakeTinyAsrBackend(
            detectLanguageJson = """{"ok":true,"language":"en","probability":0.92}""",
            responseJsonProvider = { _, _, _ ->
                """{"ok":true,"chunks":[{"text":"Hello","start":0.0,"end":0.5}]}"""
            }
        )
        val enResult = TinyAsrEngine(backend = enBackend).transcribe(
            bundleDir = bundleDir,
            samples16kMono = FloatArray(16_000) { 0.1f },
            sourceLanguage = SubtitleLanguage.AUTO,
            mediaDurationMs = 1_000L
        )
        assertTrue(enBackend.detectLanguageCalled)
        assertEquals("en", enResult.detectedLanguage)
        assertEquals(0.92f, enResult.languageConfidence!!, 0.001f)
        assertNull(enResult.lowConfidenceWarning)
        assertTrue(enBackend.lastModelPath!!.endsWith("en-es-it-pt.tzf"))

        val noSpeechBackend = FakeTinyAsrBackend(
            detectLanguageJson = """{"ok":false,"code":"NO_SPEECH_DETECTED"}"""
        )
        val fallbackResult = TinyAsrEngine(backend = noSpeechBackend).transcribe(
            bundleDir = bundleDir,
            samples16kMono = FloatArray(16_000) { 0.0f },
            sourceLanguage = SubtitleLanguage.AUTO,
            mediaDurationMs = 1_000L
        )
        assertTrue(noSpeechBackend.detectLanguageCalled)
        assertEquals("id", fallbackResult.detectedLanguage)
        assertNotNull(fallbackResult.lowConfidenceWarning)
    }

    @Test
    fun `reports explicit errors for unavailable native library, unsupported ABI, empty audio, missing files, and failed init`() = runTest {
        val unavailable = TinyAsrEngine(backend = FakeTinyAsrBackend(isAvailable = false, unavailableReason = "dlopen failed: library \"libinstaflow_tinyasr.so\" not found"))
        try {
            unavailable.transcribe(bundleDir, FloatArray(16), SubtitleLanguage.INDONESIAN)
            fail("Expected TINYASR_NATIVE_UNAVAILABLE")
        } catch (ex: WhisperEngineException) {
            assertEquals("TINYASR_NATIVE_UNAVAILABLE", ex.code)
            assertEquals(TinyAsrSpec.USER_UNAVAILABLE_MESSAGE, ex.message)
            assertFalse(ex.message!!.contains("dlopen"))
            assertFalse(ex.message!!.contains("libinstaflow_tinyasr.so"))
        }

        val badAbi = TinyAsrEngine(backend = FakeTinyAsrBackend(supportedAbis = listOf("mips64")))
        try {
            badAbi.transcribe(bundleDir, FloatArray(16), SubtitleLanguage.INDONESIAN)
            fail("Expected UNSUPPORTED_ABI")
        } catch (ex: WhisperEngineException) {
            assertEquals("UNSUPPORTED_ABI", ex.code)
            assertEquals(TinyAsrSpec.USER_UNAVAILABLE_MESSAGE, ex.message)
        }

        val engine = TinyAsrEngine(backend = FakeTinyAsrBackend())
        try {
            engine.transcribe(bundleDir, FloatArray(0), SubtitleLanguage.INDONESIAN)
            fail("Expected EMPTY_AUDIO")
        } catch (ex: WhisperEngineException) {
            assertEquals("EMPTY_AUDIO", ex.code)
        }

        val emptyDir = File(bundleDir, "empty").apply { mkdirs() }
        try {
            engine.transcribe(emptyDir, FloatArray(160), SubtitleLanguage.INDONESIAN)
            fail("Expected MODEL_MISSING")
        } catch (ex: WhisperEngineException) {
            assertEquals("MODEL_MISSING", ex.code)
        }

        val badInit = TinyAsrEngine(backend = FakeTinyAsrBackend(initReturnsZero = true))
        try {
            badInit.transcribe(bundleDir, FloatArray(160), SubtitleLanguage.INDONESIAN)
            fail("Expected MODEL_LOAD_FAILED")
        } catch (ex: WhisperEngineException) {
            assertEquals("MODEL_LOAD_FAILED", ex.code)
        }
    }

    @Test
    fun `parser clamps out-of-range timestamps, handles nested words, and rejects invalid JSON`() {
        val invalid = TinyAsrSegmentParser.parseNativeResponse("{not-json", mediaDurationMs = 5_000L)
        assertFalse(invalid.ok)
        assertEquals("TINYASR_INVALID_JSON", invalid.errorCode)

        val errResp = TinyAsrSegmentParser.parseNativeResponse("""{"ok":false,"code":"LOAD_ERR","error":"bad model"}""")
        assertFalse(errResp.ok)
        assertEquals("LOAD_ERR", errResp.errorCode)
        assertEquals("bad model", errResp.errorMessage)

        val nested = TinyAsrSegmentParser.parseNativeResponse(
            """
            {
              "ok": true,
              "chunks": [
                {
                  "words": [
                    {"text": "Test", "t0": 0.0, "t1": 0.5},
                    {"text": "sync", "t0": 0.6, "t1": 2.9}
                  ]
                }
              ]
            }
            """.trimIndent(),
            mediaDurationMs = 2_000L
        )
        assertTrue(nested.ok)
        assertEquals(1, nested.segments.size)
        assertEquals("Test sync", nested.segments[0].originalText)
        assertEquals(0L, nested.segments[0].startMs)
        assertEquals(2_000L, nested.segments[0].endMs)
    }

    @Test
    fun `preferredThreads stays bounded for low CPU contention`() {
        val threads = TinyAsrEngine.preferredThreads()
        assertTrue("Expected threads in 1..3, got $threads", threads in 1..3)
    }
}
