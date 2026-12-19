package com.instaflow.hasyim56.subtitle

import com.instaflow.hasyim56.subtitle.audio.PcmResampler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmResamplerTest {

    @Test
    fun `pcm16LeToMono16kFloat preserves mono 16k samples normalized to -1 to 1`() {
        val samples = shortArrayOf(0, 16384, -16384, 32767, -32768)
        val pcm = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { pcm.putShort(it) }

        val out = PcmResampler.pcm16LeToMono16kFloat(
            pcmBytes = pcm.array(),
            sourceSampleRate = 16_000,
            channelCount = 1
        )

        assertEquals(5, out.size)
        assertEquals(0.0f, out[0], 1e-4f)
        assertEquals(0.5f, out[1], 1e-4f)
        assertEquals(-0.5f, out[2], 1e-4f)
        assertTrue(out[3] in 0.99f..1.0f)
        assertEquals(-1.0f, out[4], 1e-4f)
    }

    @Test
    fun `pcm16LeToMono16kFloat downmixes stereo channels cleanly`() {
        // Left=+16384 (+0.5), Right=-16384 (-0.5) => average 0.0
        // Left=+32767 (+1.0), Right=0 (0.0) => average ~0.5
        val pcm = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(16384).putShort(-16384)
            .putShort(32767).putShort(0)

        val out = PcmResampler.pcm16LeToMono16kFloat(
            pcmBytes = pcm.array(),
            sourceSampleRate = 16_000,
            channelCount = 2
        )

        assertEquals(2, out.size)
        assertEquals(0.0f, out[0], 1e-4f)
        assertEquals(0.5f, out[1], 1e-3f)
    }

    @Test
    fun `resamples 48kHz audio down to 16kHz at 1-to-3 length ratio`() {
        val input = FloatArray(48_000) { idx -> (idx % 100) / 100f }
        val resampled = PcmResampler.resampleLinear(input, sourceSampleRate = 48_000, targetSampleRate = 16_000)
        assertEquals(16_000, resampled.size)
    }

    @Test
    fun `handles empty or invalid audio parameters without crashing`() {
        assertEquals(0, PcmResampler.pcm16LeToMono16kFloat(ByteArray(0), 0, 16_000, 1).size)
        assertEquals(0, PcmResampler.pcm16LeToMono16kFloat(ByteArray(4), 4, 0, 1).size)
        assertEquals(0, PcmResampler.pcm16LeToMono16kFloat(ByteArray(4), 4, 44_100, 0).size)
        assertEquals(0, PcmResampler.resampleLinear(FloatArray(0), 44_100, 16_000).size)
    }
}
