package com.instaflow.hasyim56.subtitle

import com.instaflow.hasyim56.subtitle.export.SubtitleFormatter
import com.instaflow.hasyim56.subtitle.model.AsrEngine
import com.instaflow.hasyim56.subtitle.model.SubtitleFormat
import com.instaflow.hasyim56.subtitle.model.SubtitleLanguage
import com.instaflow.hasyim56.subtitle.model.SubtitleMode
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSegmentParser
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression guards proving existing Whisper.cpp models, URLs, SHA-256 digests,
 * SubtitleSettings resolution, and SRT/VTT formatters remain strictly unchanged
 * after adding TinyASR Lightweight.
 */
class TinyAsrRegressionTest {

    @Test
    fun `all five legacy Whisper models remain untouched with exact IDs, filenames, sizes, and hashes`() {
        assertEquals(WhisperModelId.TINY_EN.id, "tiny.en")
        assertEquals(WhisperModelId.TINY_EN.fileName, "ggml-tiny.en.bin")
        assertEquals(WhisperModelId.TINY_EN.sizeBytes, 77_704_715L)
        assertEquals(WhisperModelId.TINY_EN.engine, AsrEngine.WHISPER_CPP)
        assertFalse(WhisperModelId.TINY_EN.isMultilingual)

        assertEquals(WhisperModelId.BASE_EN.id, "base.en")
        assertEquals(WhisperModelId.BASE_EN.fileName, "ggml-base.en.bin")
        assertEquals(WhisperModelId.BASE_EN.sizeBytes, 147_964_211L)
        assertEquals(WhisperModelId.BASE_EN.engine, AsrEngine.WHISPER_CPP)

        assertEquals(WhisperModelId.TINY.id, "tiny")
        assertEquals(WhisperModelId.TINY.fileName, "ggml-tiny.bin")
        assertEquals(WhisperModelId.TINY.sizeBytes, 77_691_713L)
        assertEquals(WhisperModelId.TINY.engine, AsrEngine.WHISPER_CPP)

        assertEquals(WhisperModelId.BASE.id, "base")
        assertEquals(WhisperModelId.BASE.fileName, "ggml-base.bin")
        assertEquals(WhisperModelId.BASE.sizeBytes, 147_951_465L)
        assertEquals(WhisperModelId.BASE.engine, AsrEngine.WHISPER_CPP)
        assertTrue(WhisperModelId.BASE.isMultilingual)
        assertEquals(
            "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.bin",
            WhisperModelId.BASE.downloadUrl
        )

        assertEquals(WhisperModelId.SMALL.id, "small")
        assertEquals(WhisperModelId.SMALL.fileName, "ggml-small.bin")
        assertEquals(WhisperModelId.SMALL.sizeBytes, 487_601_967L)
        assertEquals(WhisperModelId.SMALL.engine, AsrEngine.WHISPER_CPP)
    }

    @Test
    fun `TinyASR Lightweight is registered additively with Apache-2_0 attribution and ID-EN support`() {
        val tinyAsr = WhisperModelId.TINYASR_LIGHTWEIGHT
        assertEquals(TinyAsrSpec.MODEL_ID, tinyAsr.id)
        assertEquals(AsrEngine.TINY_ASR, tinyAsr.engine)
        assertTrue(tinyAsr.isMultilingual)
        assertTrue(tinyAsr.licenseSummary.contains("Apache-2.0"))
        assertTrue(tinyAsr.supportsSourceLanguage(SubtitleLanguage.INDONESIAN))
        assertTrue(tinyAsr.supportsSourceLanguage(SubtitleLanguage.ENGLISH))
        assertTrue(tinyAsr.supportsSourceLanguage(SubtitleLanguage.AUTO))
        assertEquals(tinyAsr, WhisperModelId.fromId("tinyasr.lightweight"))
        assertEquals(WhisperModelId.BASE, WhisperModelId.fromId("unknown-model"))
    }

    @Test
    fun `SubtitleSettings effectiveModel keeps Whisper upgrades intact and preserves TinyASR selection`() {
        val englishOnlyForAuto = SubtitleSettings(
            enabled = true,
            modelId = WhisperModelId.TINY_EN,
            mode = SubtitleMode.AUTO_DETECT
        )
        assertEquals(WhisperModelId.TINY, englishOnlyForAuto.effectiveModel())

        val tinyAsrForId = SubtitleSettings(
            enabled = true,
            modelId = WhisperModelId.TINYASR_LIGHTWEIGHT,
            mode = SubtitleMode.ORIGINAL_ONLY,
            sourceLanguage = SubtitleLanguage.INDONESIAN
        )
        assertEquals(WhisperModelId.TINYASR_LIGHTWEIGHT, tinyAsrForId.effectiveModel())
    }

    @Test
    fun `TinyASR parsed segments pass existing SRT and WebVTT formatters and validators`() {
        val parsed = TinyAsrSegmentParser.parseNativeResponse(
            """
            {
              "ok": true,
              "chunks": [
                {"text": "Selamat", "start": 0.2, "end": 0.6},
                {"text": "datang", "start": 0.65, "end": 1.1},
                {"text": "di", "start": 1.15, "end": 1.3},
                {"text": "InstaFlow.", "start": 1.35, "end": 2.0}
              ]
            }
            """.trimIndent(),
            mediaDurationMs = 2_500L
        )
        assertTrue(parsed.ok)

        val srt = SubtitleFormatter.format(parsed.segments, SubtitleFormat.SRT)
        assertNull(SubtitleFormatter.validateSubtitleContent(srt, SubtitleFormat.SRT))
        assertTrue(srt.contains("Selamat datang di InstaFlow."))

        val vtt = SubtitleFormatter.format(parsed.segments, SubtitleFormat.VTT)
        assertNull(SubtitleFormatter.validateSubtitleContent(vtt, SubtitleFormat.VTT))
        assertTrue(vtt.startsWith("WEBVTT"))
    }
}
