package com.instaflow.hasyim56.subtitle

import android.content.Context
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StorageManager
import com.instaflow.hasyim56.subtitle.export.SubtitleExporter
import com.instaflow.hasyim56.subtitle.export.SubtitleFormatter
import com.instaflow.hasyim56.subtitle.model.SubtitleFormat
import com.instaflow.hasyim56.subtitle.model.SubtitleSegment
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException

class SubtitleExporterTest {

    @Test
    fun `formats SRT with comma milliseconds sequential indexes and UTF-8 characters`() {
        val segments = listOf(
            SubtitleSegment(1, 500L, 2345L, "Halo, apa kabar?", "Halo — apa kabar? 😊"),
            SubtitleSegment(2, 2400L, 5120L, "Welcome", "Selamat datang di InstaFlow")
        )
        val srt = SubtitleFormatter.toSrt(segments)
        val expected = """
            1
            00:00:00,500 --> 00:00:02,345
            Halo — apa kabar? 😊

            2
            00:00:02,400 --> 00:00:05,120
            Selamat datang di InstaFlow
        """.trimIndent() + "\n"
        assertEquals(expected, srt)
        assertNull(SubtitleFormatter.validateSubtitleContent(srt, SubtitleFormat.SRT))
    }

    @Test
    fun `formats WebVTT with WEBVTT header and dot milliseconds`() {
        val segments = listOf(
            SubtitleSegment(1, 61_050L, 65_200L, "One minute mark")
        )
        val vtt = SubtitleFormatter.toVtt(segments)
        assertTrue(vtt.startsWith("WEBVTT\n\n1\n00:01:01.050 --> 00:01:05.200\nOne minute mark\n"))
        assertNull(SubtitleFormatter.validateSubtitleContent(vtt, SubtitleFormat.VTT))
    }

    @Test
    fun `sanitizes negative unsorted blank and inverted timestamps`() {
        val messy = listOf(
            SubtitleSegment(9, 4000L, 3500L, "Late line"),
            SubtitleSegment(1, -200L, -50L, "   "), // Blank should be removed
            SubtitleSegment(3, 500L, 500L, "Early\nline")
        )

        val cleaned = SubtitleFormatter.sanitizeSegments(messy)
        assertEquals(2, cleaned.size)
        assertEquals(1, cleaned[0].index)
        assertEquals(500L, cleaned[0].startMs)
        assertEquals(600L, cleaned[0].endMs)
        assertEquals("Early\nline", cleaned[0].originalText)

        assertEquals(2, cleaned[1].index)
        assertEquals(4000L, cleaned[1].startMs)
        assertEquals(4100L, cleaned[1].endMs)

        val srt = SubtitleFormatter.toSrt(messy)
        assertTrue(srt.contains("Early line"))
    }

    @Test
    fun `buildSafeFileName strips special chars and differentiates language and format`() {
        val name = SubtitleFormatter.buildSafeFileName(
            baseTitle = "Reel/@creator #123.mp4",
            languageTag = "en_id",
            format = SubtitleFormat.SRT,
            uniqueSuffix = "12345"
        )
        assertEquals("Reel__creator__123_en_id_12345.srt", name)
    }

    @Test
    fun `formats ASS with UTF-8 Indonesian characters, safe escaping, and distinct video filename`() {
        val segments = listOf(
            SubtitleSegment(1, 1_250L, 3_780L, "Hello {friend}\\path", "Halo, saudara — tetap semangat!")
        )
        val ass = SubtitleFormatter.toAss(segments, playResX = 1080, playResY = 1920)
        assertTrue(ass.contains("PlayResX: 1080"))
        assertTrue(ass.contains("PlayResY: 1920"))
        assertTrue(ass.contains("Dialogue: 0,0:00:01.25,0:00:03.78,Default,,0,0,0,,Halo, saudara — tetap semangat!"))

        val escapedAss = SubtitleFormatter.toAss(
            listOf(SubtitleSegment(1, 0L, 1_000L, "A {tag} \\ test"))
        )
        assertTrue(escapedAss.contains("A \\{tag\\} \\\\ test"))

        val videoName = SubtitleFormatter.buildSafeVideoFileName(
            baseTitle = "clip/@user.mp4",
            languageTag = "en_id",
            outputTag = "hard",
            uniqueSuffix = "98765"
        )
        assertEquals("clip__user_sub_en_id_hard_98765.mp4", videoName)
    }

    @Test
    fun `validateSubtitleContent rejects empty or malformed SRT and VTT structures`() {
        assertNotNull(SubtitleFormatter.validateSubtitleContent("", SubtitleFormat.SRT))
        assertNotNull(SubtitleFormatter.validateSubtitleContent("1\n00:00:00.000 --> 00:00:01.000\nWrong dot", SubtitleFormat.SRT))
        assertNotNull(SubtitleFormatter.validateSubtitleContent("abc\n00:00:00,000 --> 00:00:01,000\nBad index", SubtitleFormat.SRT))
        assertNotNull(SubtitleFormatter.validateSubtitleContent("1\n00:00:00,000 --> 00:00:01,000", SubtitleFormat.SRT))
        assertNotNull(SubtitleFormatter.validateSubtitleContent("1\n00:00:00.000 --> 00:00:01.000\nMissing header", SubtitleFormat.VTT))
    }

    @Test
    fun `exportSubtitle rejects blank segments instead of writing empty SRT file`() = runTest {
        val tempOut = File(System.getProperty("java.io.tmpdir"), "sub_exp_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            val ctx = mockk<Context>(relaxed = true)
            every { ctx.filesDir } returns tempOut
            every { ctx.getExternalFilesDir(any()) } returns tempOut
            val storage = mockk<Hasyim56StorageManager>(relaxed = true)
            every { storage.getPersistedTreeUri() } returns null
            val exporter = SubtitleExporter(ctx, storage)

            try {
                exporter.exportSubtitle(
                    segments = listOf(SubtitleSegment(1, 0L, 1000L, "   ")),
                    format = SubtitleFormat.SRT,
                    baseTitle = "blank",
                    languageTag = "id"
                )
                fail("Expected IOException for blank subtitle export")
            } catch (_: IOException) {
                // expected
            }
        } finally {
            tempOut.deleteRecursively()
        }
    }
}
