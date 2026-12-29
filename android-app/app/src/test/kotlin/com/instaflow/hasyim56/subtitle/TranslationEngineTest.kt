package com.instaflow.hasyim56.subtitle

import com.google.mlkit.common.MlKitException
import com.instaflow.hasyim56.subtitle.model.SubtitleSegment
import com.instaflow.hasyim56.subtitle.translation.MlKitBackend
import com.instaflow.hasyim56.subtitle.translation.MlKitTranslationEngine
import com.instaflow.hasyim56.subtitle.translation.TranslationDiagnostics
import com.instaflow.hasyim56.subtitle.translation.TranslationEnvironment
import com.instaflow.hasyim56.subtitle.translation.TranslationException
import com.instaflow.hasyim56.subtitle.translation.TranslatorSession
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicInteger

class TranslationEngineTest {

    private fun mockMlKitException(
        code: Int,
        msg: String?,
        innerCause: Throwable? = null
    ): MlKitException = mockk<MlKitException>(relaxed = true).apply {
        every { errorCode } returns code
        every { message } returns msg
        every { cause } returns innerCause
    }

    private fun fakeEnvironment(
        networkAvailable: Boolean? = true,
        freeBytes: Long? = 512L * 1024L * 1024L
    ): TranslationEnvironment = object : TranslationEnvironment {
        override fun isNetworkAvailable(): Boolean? = networkAvailable
        override fun availableStorageBytes(): Long? = freeBytes
    }

    @Test
    fun `translates EN segments to ID while preserving exact timestamps and indexes`() = runTest {
        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                assertEquals("en", mlKitSourceLang)
                assertEquals("id", mlKitTargetLang)
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {}
                    override suspend fun translateText(text: String): String = when (text) {
                        "Good morning" -> "Selamat pagi"
                        "Watch this reel" -> "Tonton reel ini"
                        else -> text
                    }
                    override fun close() {}
                }
            }
            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = true
            override suspend fun deleteModel(mlKitLang: String): Boolean = true
        }

        val engine = MlKitTranslationEngine(backend)
        val input = listOf(
            SubtitleSegment(1, 120L, 1450L, "Good morning"),
            SubtitleSegment(2, 1600L, 3890L, "Watch this reel")
        )
        val progress = mutableListOf<Pair<Int, Int>>()
        val out = engine.translateSegments(input, "en", "id") { done, total ->
            progress.add(done to total)
        }

        assertEquals(2, out.size)
        assertEquals(120L, out[0].startMs)
        assertEquals(1450L, out[0].endMs)
        assertEquals("Selamat pagi", out[0].displayText)
        assertEquals("Good morning", out[0].originalText)

        assertEquals(1600L, out[1].startMs)
        assertEquals(3890L, out[1].endMs)
        assertEquals("Tonton reel ini", out[1].displayText)
        assertEquals(listOf(1 to 2, 2 to 2), progress)
        assertFalse(engine.isRemote)
    }

    @Test
    fun `retries transient segment translation error before succeeding`() = runTest {
        var attempts = 0
        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {}
                    override suspend fun translateText(text: String): String {
                        attempts += 1
                        if (attempts == 1) throw IllegalStateException("Transient ML Kit error")
                        return "Terjemahan berhasil"
                    }
                    override fun close() {}
                }
            }
            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = true
            override suspend fun deleteModel(mlKitLang: String): Boolean = true
        }

        val engine = MlKitTranslationEngine(
            backend = backend,
            maxSegmentRetries = 2,
            delayFn = {}
        )
        val out = engine.translateSegments(
            listOf(SubtitleSegment(1, 0L, 1000L, "Translation retry")),
            "en",
            "id"
        )
        assertEquals(2, attempts)
        assertEquals("Terjemahan berhasil", out.first().displayText)
    }

    @Test
    fun `throws real TranslationException instead of fake text when model download fails`() = runTest {
        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {
                        throw RuntimeException("Offline - WiFi needed to download ML Kit ID pack")
                    }
                    override suspend fun translateText(text: String): String = text
                    override fun close() {}
                }
            }
            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = false
            override suspend fun deleteModel(mlKitLang: String): Boolean = true
        }

        val engine = MlKitTranslationEngine(backend = backend, delayFn = {})
        try {
            engine.translateSegments(
                listOf(SubtitleSegment(1, 0L, 1000L, "Hello")),
                "en",
                "id"
            )
            fail("Expected TranslationException")
        } catch (te: TranslationException) {
            assertEquals("TRANSLATION_MODEL_DOWNLOAD_FAILED", te.code)
            assertTrue(te.retryable)
        }
    }

    @Test
    fun `unwraps ExecutionException 1 out of 1 underlying tasks failed to surface MlKitException NETWORK_ISSUE and retries`() = runTest {
        val downloadAttempts = AtomicInteger(0)
        val deletedModels = mutableListOf<String>()
        val mlKitErr = mockMlKitException(MlKitException.NETWORK_ISSUE, "Connection reset by peer")
        val wrapped = ExecutionException("1 out of 1 underlying tasks failed", mlKitErr)

        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {
                        downloadAttempts.incrementAndGet()
                        throw wrapped
                    }
                    override suspend fun translateText(text: String): String = text
                    override fun close() {}
                }
            }
            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = mlKitLang == "en"
            override suspend fun deleteModel(mlKitLang: String): Boolean {
                deletedModels.add(mlKitLang)
                return true
            }
        }

        val engine = MlKitTranslationEngine(
            backend = backend,
            maxModelDownloadRetries = 2,
            environment = fakeEnvironment(networkAvailable = true),
            delayFn = {}
        )
        try {
            engine.translateSegments(listOf(SubtitleSegment(1, 0L, 1000L, "Hello")), "en", "id")
            fail("Expected TranslationException")
        } catch (te: TranslationException) {
            assertEquals("TRANSLATION_MODEL_DOWNLOAD_FAILED", te.code)
            assertTrue(te.retryable)
            assertEquals(3, downloadAttempts.get())
            assertTrue("Must surface NETWORK_ISSUE code", te.message!!.contains("NETWORK_ISSUE"))
            assertTrue("Must surface unwrapped root message", te.message!!.contains("Connection reset by peer"))
            assertFalse("Must NOT hide behind generic wrapper", te.message!!.contains("1 out of 1 underlying tasks failed"))
            assertTrue("Must NOT delete models on network error", deletedModels.isEmpty())
            assertNotNull(te.cause)
        }
    }

    @Test
    fun `does not retry non-retryable NOT_ENOUGH_SPACE wrapped inside ExecutionException`() = runTest {
        val downloadAttempts = AtomicInteger(0)
        val mlKitErr = mockMlKitException(MlKitException.NOT_ENOUGH_SPACE, "No space left on device")
        val wrapped = ExecutionException("1 out of 1 underlying tasks failed", mlKitErr)

        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {
                        downloadAttempts.incrementAndGet()
                        throw wrapped
                    }
                    override suspend fun translateText(text: String): String = text
                    override fun close() {}
                }
            }
            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = false
            override suspend fun deleteModel(mlKitLang: String): Boolean = true
        }

        val engine = MlKitTranslationEngine(
            backend = backend,
            maxModelDownloadRetries = 2,
            environment = fakeEnvironment(networkAvailable = true),
            delayFn = {}
        )
        try {
            engine.translateSegments(listOf(SubtitleSegment(1, 0L, 1000L, "Hello")), "en", "id")
            fail("Expected TranslationException")
        } catch (te: TranslationException) {
            assertEquals("TRANSLATION_MODEL_DOWNLOAD_FAILED", te.code)
            assertFalse("NOT_ENOUGH_SPACE must not be marked retryable", te.retryable)
            assertEquals("Must fail fast without retry loop", 1, downloadAttempts.get())
            assertTrue(te.message!!.contains("NOT_ENOUGH_SPACE"))
        }
    }

    @Test
    fun `analyzes suppressed exception when cause is null`() {
        val wrapper = ExecutionException("1 out of 1 underlying tasks failed", null)
        wrapper.addSuppressed(IOException("TLS handshake timed out"))

        val analysis = TranslationDiagnostics.analyze(wrapper)
        assertTrue(analysis.isGenericWrapper)
        assertTrue(analysis.isRetryable)
        assertEquals("TLS handshake timed out", analysis.actionableDetail)
        assertTrue(analysis.chainSummary.contains("TLS handshake timed out"))
    }

    @Test
    fun `fails fast offline when model missing but succeeds offline when both models already downloaded`() = runTest {
        val downloadAttempts = AtomicInteger(0)
        var downloaded = false
        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {
                        downloadAttempts.incrementAndGet()
                    }
                    override suspend fun translateText(text: String): String = "Halo"
                    override fun close() {}
                }
            }
            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = downloaded
            override suspend fun deleteModel(mlKitLang: String): Boolean = true
        }

        val engine = MlKitTranslationEngine(
            backend = backend,
            environment = fakeEnvironment(networkAvailable = false),
            delayFn = {}
        )

        // Missing model while offline -> fail fast without invoking ensureModelReady()
        try {
            engine.translateSegments(listOf(SubtitleSegment(1, 0L, 1000L, "Hello")), "en", "id")
            fail("Expected offline TranslationException")
        } catch (te: TranslationException) {
            assertEquals("TRANSLATION_MODEL_DOWNLOAD_FAILED", te.code)
            assertTrue(te.retryable)
            assertEquals(0, downloadAttempts.get())
            assertTrue(te.message!!.contains("Tidak ada koneksi internet"))
        }

        // Both models already downloaded -> offline translation succeeds!
        downloaded = true
        val out = engine.translateSegments(listOf(SubtitleSegment(1, 0L, 1000L, "Hello")), "en", "id")
        assertEquals("Halo", out.first().displayText)
        assertEquals(1, downloadAttempts.get())
    }

    @Test
    fun `fails fast when internal storage is below minimum threshold for missing model`() = runTest {
        val downloadAttempts = AtomicInteger(0)
        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {
                        downloadAttempts.incrementAndGet()
                    }
                    override suspend fun translateText(text: String): String = text
                    override fun close() {}
                }
            }
            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = false
            override suspend fun deleteModel(mlKitLang: String): Boolean = true
        }

        val engine = MlKitTranslationEngine(
            backend = backend,
            environment = fakeEnvironment(networkAvailable = true, freeBytes = 10L * 1024L * 1024L),
            delayFn = {}
        )
        try {
            engine.translateSegments(listOf(SubtitleSegment(1, 0L, 1000L, "Hello")), "en", "id")
            fail("Expected low storage TranslationException")
        } catch (te: TranslationException) {
            assertEquals("TRANSLATION_MODEL_DOWNLOAD_FAILED", te.code)
            assertFalse(te.retryable)
            assertEquals(0, downloadAttempts.get())
            assertTrue(te.message!!.contains("penyimpanan"))
        }
    }

    @Test
    fun `recovers from MODEL_HASH_MISMATCH by deleting only missing corrupted model before retry`() = runTest {
        val attempts = AtomicInteger(0)
        val deletedModels = mutableListOf<String>()
        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {
                        if (attempts.incrementAndGet() == 1) {
                            throw ExecutionException(
                                "1 out of 1 underlying tasks failed",
                                mockMlKitException(MlKitException.MODEL_HASH_MISMATCH, "Hash mismatch")
                            )
                        }
                    }
                    override suspend fun translateText(text: String): String = "Berhasil pulih"
                    override fun close() {}
                }
            }
            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = mlKitLang == "en"
            override suspend fun deleteModel(mlKitLang: String): Boolean {
                deletedModels.add(mlKitLang)
                return true
            }
        }

        val engine = MlKitTranslationEngine(
            backend = backend,
            maxModelDownloadRetries = 2,
            environment = fakeEnvironment(networkAvailable = true),
            delayFn = {}
        )
        val out = engine.translateSegments(listOf(SubtitleSegment(1, 0L, 1000L, "Recover")), "en", "id")
        assertEquals(2, attempts.get())
        assertEquals(listOf("id"), deletedModels)
        assertEquals("Berhasil pulih", out.first().displayText)
    }

    @Test
    fun `serializes concurrent downloads for opposite language pairs without deadlock`() = runTest {
        val inFlight = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val gate = CompletableDeferred<Unit>()
        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {
                        val active = inFlight.incrementAndGet()
                        maxConcurrent.updateAndGet { prev -> maxOf(prev, active) }
                        gate.await()
                        inFlight.decrementAndGet()
                    }
                    override suspend fun translateText(text: String): String = "ok:$text"
                    override fun close() {}
                }
            }
            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = true
            override suspend fun deleteModel(mlKitLang: String): Boolean = true
        }

        val engine = MlKitTranslationEngine(backend = backend, delayFn = {})
        val job1 = async {
            engine.translateSegments(listOf(SubtitleSegment(1, 0L, 1000L, "a")), "en", "id")
        }
        val job2 = async {
            engine.translateSegments(listOf(SubtitleSegment(1, 0L, 1000L, "b")), "id", "en")
        }
        gate.complete(Unit)
        val results = awaitAll(job1, job2)

        assertEquals(1, maxConcurrent.get())
        assertEquals("ok:a", results[0].first().displayText)
        assertEquals("ok:b", results[1].first().displayText)
    }

    @Test
    fun `propagates CancellationException and closes session immediately`() = runTest {
        var closed = false
        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {
                        throw CancellationException("Cancelled by user")
                    }
                    override suspend fun translateText(text: String): String = text
                    override fun close() {
                        closed = true
                    }
                }
            }
            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = false
            override suspend fun deleteModel(mlKitLang: String): Boolean = true
        }

        val engine = MlKitTranslationEngine(backend = backend, delayFn = {})
        try {
            engine.translateSegments(listOf(SubtitleSegment(1, 0L, 1000L, "Hello")), "en", "id")
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            assertTrue("Session must be closed on cancellation", closed)
        }
    }

    @Test
    fun `unwraps segment-level ExecutionException without leaking original transcript text`() = runTest {
        val secretPhrase = "SENSITIVE_TRANSCRIPT_LINE_999"
        val backend = object : MlKitBackend {
            override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
                return object : TranslatorSession {
                    override suspend fun ensureModelReady() {}
                    override suspend fun translateText(text: String): String {
                        throw ExecutionException(
                            "1 out of 1 underlying tasks failed",
                            mockMlKitException(MlKitException.INTERNAL, "Native translator crashed")
                        )
                    }
                    override fun close() {}
                }
            }
            override suspend fun isModelDownloaded(mlKitLang: String): Boolean = true
            override suspend fun deleteModel(mlKitLang: String): Boolean = true
        }

        val engine = MlKitTranslationEngine(
            backend = backend,
            maxSegmentRetries = 0,
            delayFn = {}
        )
        try {
            engine.translateSegments(listOf(SubtitleSegment(1, 0L, 1000L, secretPhrase)), "en", "id")
            fail("Expected TranslationException")
        } catch (te: TranslationException) {
            assertEquals("TRANSLATION_FAILED", te.code)
            assertTrue(te.message!!.contains("INTERNAL"))
            assertTrue(te.message!!.contains("Native translator crashed"))
            assertFalse("Must never leak transcript text in error message", te.message!!.contains(secretPhrase))
        }
    }
}
