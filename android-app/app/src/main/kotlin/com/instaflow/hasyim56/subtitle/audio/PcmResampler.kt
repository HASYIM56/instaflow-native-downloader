package com.instaflow.hasyim56.subtitle.audio

import kotlin.math.roundToInt

/**
 * Pure Kotlin PCM conversion utilities (16-bit signed little-endian PCM -> 16 kHz Mono Float32 in [-1.0, 1.0]).
 * Isolated from Android MediaCodec so conversion math can be unit-tested deterministically on JVM.
 */
object PcmResampler {
    const val TARGET_SAMPLE_RATE = 16_000
    const val MAX_AUDIO_SECONDS = 1800 // 30 minutes upper bound (~115 MB FloatArray safety limit)

    fun pcm16LeToMono16kFloat(
        pcmBytes: ByteArray,
        bytesLength: Int = pcmBytes.size,
        sourceSampleRate: Int,
        channelCount: Int
    ): FloatArray {
        if (bytesLength <= 0 || sourceSampleRate <= 0 || channelCount <= 0) {
            return FloatArray(0)
        }
        val frameByteSize = 2 * channelCount
        val frameCount = bytesLength / frameByteSize
        if (frameCount <= 0) return FloatArray(0)

        val mono = FloatArray(frameCount)
        var byteIdx = 0
        for (frame in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until channelCount) {
                val lo = pcmBytes[byteIdx].toInt() and 0xFF
                val hi = pcmBytes[byteIdx + 1].toInt()
                val sample16 = (hi shl 8) or lo
                sum += sample16 / 32768.0f
                byteIdx += 2
            }
            mono[frame] = (sum / channelCount).coerceIn(-1.0f, 1.0f)
        }

        return resampleLinear(mono, sourceSampleRate, TARGET_SAMPLE_RATE)
    }

    fun resampleLinear(
        monoInput: FloatArray,
        sourceSampleRate: Int,
        targetSampleRate: Int = TARGET_SAMPLE_RATE
    ): FloatArray {
        if (monoInput.isEmpty() || sourceSampleRate <= 0 || targetSampleRate <= 0) {
            return FloatArray(0)
        }
        if (sourceSampleRate == targetSampleRate) {
            return monoInput
        }

        val ratio = sourceSampleRate.toDouble() / targetSampleRate.toDouble()
        val outputLength = (monoInput.size / ratio).roundToInt().coerceAtLeast(1)
        val output = FloatArray(outputLength)

        for (i in 0 until outputLength) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, monoInput.lastIndex)
            val idx1 = (idx0 + 1).coerceAtMost(monoInput.lastIndex)
            val frac = (srcPos - idx0).toFloat()
            output[i] = (monoInput[idx0] * (1.0f - frac) + monoInput[idx1] * frac)
                .coerceIn(-1.0f, 1.0f)
        }
        return output
    }
}
