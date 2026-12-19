package com.instaflow.hasyim56.subtitle

import com.instaflow.hasyim56.subtitle.model.SubtitleSegment
import com.instaflow.hasyim56.subtitle.translation.MlKitBackend
import com.instaflow.hasyim56.subtitle.translation.MlKitTranslationEngine
import com.instaflow.hasyim56.subtitle.translation.TranslationException
import com.instaflow.hasyim56.subtitle.translation.TranslatorSession
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TranslationEngineTest {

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

        val engine = MlKitTranslationEngine(backend, maxSegmentRetries = 2)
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

        val engine = MlKitTranslationEngine(backend)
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
}
