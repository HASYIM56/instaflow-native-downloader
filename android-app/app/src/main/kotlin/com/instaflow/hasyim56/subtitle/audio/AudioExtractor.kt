package com.instaflow.hasyim56.subtitle.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

data class ExtractedAudio(
    val samples16kMono: FloatArray,
    val durationMs: Long,
    val sourceSampleRate: Int,
    val sourceChannels: Int
)

class AudioExtractionException(
    val code: String,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

class AudioExtractor(
    private val context: Context
) {
    companion object {
        private const val TAG = "SubtitleAudioExtractor"
        private const val DECODE_TIMEOUT_US = 10_000L
        private const val MAX_POST_EOS_DRAIN_RETRIES = 250
        private const val MAX_OUTPUT_SAMPLES = PcmResampler.TARGET_SAMPLE_RATE * PcmResampler.MAX_AUDIO_SECONDS
    }

    suspend fun extractMono16k(
        sourceUri: Uri,
        isCancelled: () -> Boolean = { false },
        onProgress: suspend (percent: Int) -> Unit = {}
    ): ExtractedAudio = withContext(Dispatchers.IO) {
        try {
            extractWithMediaCodec(sourceUri, isCancelled, onProgress)
        } catch (ce: CancellationException) {
            throw ce
        } catch (aee: AudioExtractionException) {
            if (aee.code == "UNREADABLE_SOURCE" || aee.code == "NO_AUDIO_TRACK") {
                throw aee
            }
            InstaFlowLog.w(
                TAG,
                "MediaCodec extraction failed (${aee.code}), falling back to FFmpeg PCM decoder: ${aee.message}"
            )
            extractViaFFmpeg(sourceUri, isCancelled, onProgress, aee)
        }
    }

    /**
     * Dedicated FFprobe + FFmpeg audio preparation path for TinyASR Lightweight.
     * Verifies audio stream presence and duration via FFprobe, then decodes, resamples,
     * and normalizes to mono 16 kHz float32 PCM in [-1.0, 1.0].
     * Falls back to [extractMono16k] if FFmpegKit is unavailable.
     */
    suspend fun extractMono16kForTinyAsr(
        sourceUri: Uri,
        isCancelled: () -> Boolean = { false },
        onProgress: suspend (percent: Int) -> Unit = {}
    ): ExtractedAudio = withContext(Dispatchers.IO) {
        val startedMs = System.currentTimeMillis()
        val baseDir = resolveFallbackWorkBaseDir()
        val workDir = File(baseDir, "tinyasr_${System.nanoTime()}").canonicalFile
        if (!workDir.exists() && !workDir.mkdirs() && !workDir.isDirectory) {
            return@withContext extractMono16k(sourceUri, isCancelled, onProgress)
        }
        var stagedInput: File? = null
        val outWav = File(workDir, "tinyasr_16k.wav").canonicalFile
        try {
            coroutineContext.ensureActive()
            if (isCancelled()) throw CancellationException("Ekstraksi audio dibatalkan")

            val inputPath = if (sourceUri.scheme.equals("file", ignoreCase = true) && !sourceUri.path.isNullOrBlank()) {
                val f = File(sourceUri.path!!).canonicalFile
                if (!f.exists() || !f.isFile || !f.canRead() || f.length() <= 0L) {
                    throw AudioExtractionException("UNREADABLE_SOURCE", "File media tidak dapat dibaca (${f.absolutePath}).")
                }
                f.absolutePath
            } else {
                val copy = File(workDir, "input_media").canonicalFile
                stagedInput = copy
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(copy).use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            if (isCancelled()) throw CancellationException("Ekstraksi audio dibatalkan")
                            val read = input.read(buf)
                            if (read == -1) break
                            output.write(buf, 0, read)
                        }
                        output.flush()
                    }
                } ?: throw AudioExtractionException("UNREADABLE_SOURCE", "Tidak dapat membuka URI sumber media.")
                copy.absolutePath
            }

            onProgress(10)
            var probedDurationMs = 0L
            var probedSampleRate = PcmResampler.TARGET_SAMPLE_RATE
            var probedChannels = 1
            var sawAudioStream = true

            runCatching {
                val probeSession = FFprobeKit.getMediaInformation(inputPath)
                val info = probeSession.mediaInformation
                if (info != null) {
                    val durSec = info.duration?.toDoubleOrNull()
                    if (durSec != null && durSec.isFinite() && durSec > 0.0) {
                        probedDurationMs = (durSec * 1000.0).toLong()
                    }
                    val streams = info.streams
                    if (!streams.isNullOrEmpty()) {
                        val audioStream = streams.firstOrNull { it.type.equals("audio", ignoreCase = true) }
                        if (audioStream == null) {
                            sawAudioStream = false
                        } else {
                            audioStream.sampleRate?.toIntOrNull()?.takeIf { it > 0 }?.let { probedSampleRate = it }
                            audioStream.allProperties?.optInt("channels", 0)?.takeIf { it > 0 }?.let { probedChannels = it }
                        }
                    }
                }
            }

            if (!sawAudioStream) {
                throw AudioExtractionException(
                    "NO_AUDIO_TRACK",
                    "Video ini tidak memiliki trek audio untuk ditranskripsi."
                )
            }

            onProgress(30)
            val session = FFmpegKit.executeWithArguments(
                arrayOf(
                    "-y",
                    "-i", inputPath,
                    "-vn",
                    "-map", "0:a:0",
                    "-af", "aresample=async=1:first_pts=0",
                    "-ac", "1",
                    "-ar", PcmResampler.TARGET_SAMPLE_RATE.toString(),
                    "-t", PcmResampler.MAX_AUDIO_SECONDS.toString(),
                    "-c:a", "pcm_s16le",
                    "-f", "wav",
                    outWav.absolutePath
                )
            )
            if (isCancelled() || ReturnCode.isCancel(session.returnCode)) {
                throw CancellationException("Ekstraksi audio dibatalkan")
            }
            if (!ReturnCode.isSuccess(session.returnCode) || !outWav.isFile || outWav.length() <= 44L) {
                InstaFlowLog.w(TAG, "TinyASR FFmpeg extraction failed; falling back to default extractor")
                return@withContext extractMono16k(sourceUri, isCancelled, onProgress)
            }

            onProgress(80)
            val samples = readWavPcm16Mono16kFloatStreaming(outWav, MAX_OUTPUT_SAMPLES)
                ?: return@withContext extractMono16k(sourceUri, isCancelled, onProgress)
            if (samples.isEmpty()) {
                throw AudioExtractionException("CORRUPT_AUDIO", "Audio tidak menghasilkan sampel PCM yang valid.")
            }

            onProgress(100)
            val sampleDurationMs = (samples.size * 1000L) / PcmResampler.TARGET_SAMPLE_RATE
            val finalDurationMs = if (probedDurationMs > 0L) probedDurationMs else sampleDurationMs
            InstaFlowLog.i(
                TAG,
                "TinyASR FFmpeg audio extracted: samples=${samples.size}, src=${probedSampleRate}Hz/${probedChannels}ch, " +
                    "durationMs=$finalDurationMs, elapsedMs=${System.currentTimeMillis() - startedMs}"
            )
            ExtractedAudio(
                samples16kMono = samples,
                durationMs = finalDurationMs,
                sourceSampleRate = probedSampleRate,
                sourceChannels = probedChannels
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (aee: AudioExtractionException) {
            throw aee
        } catch (t: Throwable) {
            InstaFlowLog.w(TAG, "TinyASR FFmpeg path threw unexpected error; falling back", t)
            extractMono16k(sourceUri, isCancelled, onProgress)
        } finally {
            runCatching { stagedInput?.delete() }
            runCatching { outWav.delete() }
            runCatching { workDir.deleteRecursively() }
        }
    }

    private suspend fun extractWithMediaCodec(
        sourceUri: Uri,
        isCancelled: () -> Boolean,
        onProgress: suspend (percent: Int) -> Unit
    ): ExtractedAudio {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        return try {
            try {
                if (sourceUri.scheme.equals("file", ignoreCase = true) && !sourceUri.path.isNullOrBlank()) {
                    val file = File(sourceUri.path!!).canonicalFile
                    if (!file.exists() || !file.isFile || !file.canRead() || file.length() <= 0L) {
                        throw AudioExtractionException(
                            "UNREADABLE_SOURCE",
                            "File video tidak ditemukan, kosong, atau tidak dapat dibaca (${file.absolutePath})."
                        )
                    }
                    extractor.setDataSource(file.absolutePath)
                } else {
                    try {
                        context.contentResolver.openAssetFileDescriptor(sourceUri, "r")?.use { afd ->
                            if (afd.length == 0L) {
                                throw AudioExtractionException("UNREADABLE_SOURCE", "File video kosong (0 byte).")
                            }
                        } ?: throw AudioExtractionException("UNREADABLE_SOURCE", "Tidak dapat membuka URI video.")
                    } catch (aee: AudioExtractionException) {
                        throw aee
                    } catch (t: Throwable) {
                        throw AudioExtractionException("UNREADABLE_SOURCE", "Gagal membaca sumber video: ${t.message}", t)
                    }
                    try {
                        extractor.setDataSource(context, sourceUri, null)
                    } catch (t: Throwable) {
                        throw AudioExtractionException(
                            "AUDIO_CONTAINER_ERROR",
                            "MediaExtractor gagal membuka kontainer video, mencoba fallback FFmpeg: ${t.message}",
                            t
                        )
                    }
                }
            } catch (e: AudioExtractionException) {
                throw e
            } catch (t: Throwable) {
                throw AudioExtractionException("AUDIO_CONTAINER_ERROR", "Gagal memproses sumber video: ${t.message}", t)
            }

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }

            if (audioTrackIndex < 0 || inputFormat == null) {
                throw AudioExtractionException(
                    "NO_AUDIO_TRACK",
                    "Video ini tidak memiliki trek audio untuk ditranskripsi."
                )
            }

            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw AudioExtractionException("UNSUPPORTED_AUDIO", "Format MIME audio tidak dikenal.")
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(0L)
            } else {
                0L
            }

            extractor.selectTrack(audioTrackIndex)
            codec = try {
                MediaCodec.createDecoderByType(mime).apply {
                    configure(inputFormat, null, null, 0)
                    start()
                }
            } catch (t: Throwable) {
                throw AudioExtractionException(
                    "AUDIO_CODEC_ERROR",
                    "Codec audio ($mime) tidak didukung pada perangkat ini.",
                    t
                )
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            var postEosDrainRetries = 0
            var currentSampleRate = inputFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44_100)
            var currentChannels = inputFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 1)
            var currentPcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var lastReportedPct = -1

            val floatChunks = ArrayList<FloatArray>()
            var totalSamplesAccumulated = 0
            val pcmScratch = ByteArrayOutputStream(64 * 1024)

            while (!sawOutputEos) {
                coroutineContext.ensureActive()
                if (isCancelled()) {
                    throw CancellationException("Ekstraksi audio dibatalkan")
                }

                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(DECODE_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inputBuffer = codec.getInputBuffer(inIdx)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                sawInputEos = true
                            } else {
                                val pts = extractor.sampleTime
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                                if (durationUs > 0L && pts > 0L) {
                                    val pct = ((pts * 100L) / durationUs).toInt().coerceIn(0, 95)
                                    if (pct - lastReportedPct >= 5) {
                                        lastReportedPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, DECODE_TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        currentSampleRate = outFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, currentSampleRate)
                        currentChannels = outFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, currentChannels)
                        currentPcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                    }
                    outIdx >= 0 -> {
                        postEosDrainRetries = 0
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val chunkBytes = ByteArray(bufferInfo.size)
                            outBuf.get(chunkBytes)

                            if (currentPcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                val floatChunk = decodeFloatBufferToMono16k(
                                    chunkBytes,
                                    currentSampleRate,
                                    currentChannels
                                )
                                if (floatChunk.isNotEmpty()) {
                                    appendChunkCapped(floatChunks, floatChunk, totalSamplesAccumulated)?.let {
                                        totalSamplesAccumulated = it
                                    }
                                }
                            } else {
                                pcmScratch.write(chunkBytes)
                                val frameByteSize = 2 * currentChannels.coerceAtLeast(1)
                                if (pcmScratch.size() >= 64 * 1024) {
                                    val raw = pcmScratch.toByteArray()
                                    val alignedLength = (raw.size / frameByteSize) * frameByteSize
                                    if (alignedLength > 0) {
                                        pcmScratch.reset()
                                        val remainder = raw.size - alignedLength
                                        if (remainder > 0) {
                                            pcmScratch.write(raw, alignedLength, remainder)
                                        }
                                        val converted = PcmResampler.pcm16LeToMono16kFloat(
                                            pcmBytes = raw,
                                            bytesLength = alignedLength,
                                            sourceSampleRate = currentSampleRate,
                                            channelCount = currentChannels
                                        )
                                        appendChunkCapped(floatChunks, converted, totalSamplesAccumulated)?.let {
                                            totalSamplesAccumulated = it
                                        }
                                    }
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && sawInputEos -> {
                        postEosDrainRetries++
                        if (postEosDrainRetries >= MAX_POST_EOS_DRAIN_RETRIES) {
                            InstaFlowLog.w(TAG, "MediaCodec output EOS timeout after $postEosDrainRetries retries; finalizing drained audio")
                            break
                        }
                    }
                }
            }

            if (pcmScratch.size() > 0) {
                val raw = pcmScratch.toByteArray()
                pcmScratch.reset()
                val frameByteSize = (2 * currentChannels).coerceAtLeast(2)
                val alignedLen = (raw.size / frameByteSize) * frameByteSize
                if (alignedLen > 0) {
                    val converted = PcmResampler.pcm16LeToMono16kFloat(
                        pcmBytes = raw,
                        bytesLength = alignedLen,
                        sourceSampleRate = currentSampleRate,
                        channelCount = currentChannels
                    )
                    appendChunkCapped(floatChunks, converted, totalSamplesAccumulated)?.let {
                        totalSamplesAccumulated = it
                    }
                }
            }

            if (totalSamplesAccumulated <= 0) {
                throw AudioExtractionException(
                    "CORRUPT_AUDIO",
                    "Audio tidak menghasilkan sampel PCM yang valid."
                )
            }

            val merged = FloatArray(totalSamplesAccumulated)
            var offset = 0
            for (chunk in floatChunks) {
                System.arraycopy(chunk, 0, merged, offset, chunk.size)
                offset += chunk.size
            }
            onProgress(100)

            val computedDurationMs = if (durationUs > 0L) {
                durationUs / 1000L
            } else {
                (totalSamplesAccumulated * 1000L) / PcmResampler.TARGET_SAMPLE_RATE
            }

            InstaFlowLog.i(
                TAG,
                "Extracted ${merged.size} samples (16kHz mono) from ${currentSampleRate}Hz/${currentChannels}ch, duration=${computedDurationMs}ms"
            )
            ExtractedAudio(
                samples16kMono = merged,
                durationMs = computedDurationMs,
                sourceSampleRate = currentSampleRate,
                sourceChannels = currentChannels
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (aee: AudioExtractionException) {
            throw aee
        } catch (t: Throwable) {
            throw AudioExtractionException("AUDIO_DECODE_ERROR", "Gagal mendekode audio: ${t.message}", t)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun resolveFallbackWorkBaseDir(): File {
        val candidates = listOfNotNull(
            runCatching { context.filesDir }.getOrNull(),
            runCatching { context.cacheDir }.getOrNull(),
            File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        )
        for (base in candidates) {
            if (base.path.isBlank()) continue
            val root = File(base, "instaflow_audio_work")
            if ((root.isDirectory || root.mkdirs()) && root.canWrite()) {
                return root.canonicalFile
            }
        }
        return File(System.getProperty("java.io.tmpdir") ?: "/tmp", "instaflow_audio_work").apply { mkdirs() }
    }

    private suspend fun extractViaFFmpeg(
        sourceUri: Uri,
        isCancelled: () -> Boolean,
        onProgress: suspend (percent: Int) -> Unit,
        primaryFailure: AudioExtractionException
    ): ExtractedAudio {
        val startedMs = System.currentTimeMillis()
        val baseDir = resolveFallbackWorkBaseDir()
        val workDir = File(baseDir, "fb_${System.nanoTime()}").canonicalFile
        if (!workDir.exists() && !workDir.mkdirs() && !workDir.isDirectory) {
            throw AudioExtractionException(
                "WORKSPACE_ERROR",
                "Gagal membuat direktori kerja ekstraksi audio: ${workDir.absolutePath}"
            )
        }
        var stagedInput: File? = null
        val outWav = File(workDir, "audio_16k.wav").canonicalFile
        try {
            coroutineContext.ensureActive()
            if (isCancelled()) throw CancellationException("Ekstraksi audio dibatalkan")

            val inputPath = if (sourceUri.scheme.equals("file", ignoreCase = true) && !sourceUri.path.isNullOrBlank()) {
                val f = File(sourceUri.path!!).canonicalFile
                if (!f.exists() || !f.isFile || !f.canRead() || f.length() <= 0L) throw primaryFailure
                f.absolutePath
            } else {
                val copy = File(workDir, "input_media").canonicalFile
                val part = File(workDir, "input_media.part").canonicalFile
                stagedInput = copy
                workDir.mkdirs()
                var copiedBytes = 0L
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(part).use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            if (isCancelled()) throw CancellationException("Ekstraksi audio dibatalkan")
                            val read = input.read(buf)
                            if (read == -1) break
                            output.write(buf, 0, read)
                            copiedBytes += read
                        }
                        output.flush()
                        runCatching { output.fd.sync() }
                    }
                } ?: throw primaryFailure
                if (copiedBytes <= 0L || !part.isFile || part.length() <= 0L) {
                    runCatching { part.delete() }
                    throw AudioExtractionException("UNREADABLE_SOURCE", "Salinan media sumber untuk ekstraksi audio kosong.")
                }
                val expectedPartLen = part.length()
                if (!part.renameTo(copy)) {
                    part.copyTo(copy, overwrite = true)
                    if (copy.length() != expectedPartLen) {
                        runCatching { copy.delete() }
                        runCatching { part.delete() }
                        throw AudioExtractionException("UNREADABLE_SOURCE", "Salinan media sumber tidak lengkap (${copy.length()} vs $expectedPartLen bytes).")
                    }
                    runCatching { part.delete() }
                }
                if (!copy.exists() || !copy.isFile || !copy.canRead() || copy.length() <= 0L) {
                    throw AudioExtractionException("UNREADABLE_SOURCE", "File salinan audio fallback tidak valid: ${copy.absolutePath}")
                }
                copy.absolutePath
            }

            val inputCheck = File(inputPath)
            InstaFlowLog.i(
                TAG,
                "FFmpeg audio fallback start: input=${inputCheck.absolutePath} exists=${inputCheck.exists()} size=${inputCheck.length()}"
            )

            onProgress(20)
            val session = FFmpegKit.executeWithArguments(
                arrayOf(
                    "-y",
                    "-i", inputPath,
                    "-vn",
                    "-ac", "1",
                    "-ar", PcmResampler.TARGET_SAMPLE_RATE.toString(),
                    "-t", PcmResampler.MAX_AUDIO_SECONDS.toString(),
                    "-c:a", "pcm_s16le",
                    "-f", "wav",
                    outWav.absolutePath
                )
            )
            if (isCancelled() || ReturnCode.isCancel(session.returnCode)) {
                throw CancellationException("Ekstraksi audio dibatalkan")
            }
            if (!ReturnCode.isSuccess(session.returnCode) || !outWav.isFile || outWav.length() <= 44L) {
                val rc = session.returnCode?.value ?: -1
                val tail = session.allLogsAsString?.takeLast(600).orEmpty().ifBlank { session.failStackTrace.orEmpty() }
                InstaFlowLog.e(TAG, "FFmpeg audio fallback failed rc=$rc outExists=${outWav.exists()} outSize=${outWav.length()} logs=$tail")
                throw primaryFailure
            }

            onProgress(75)
            val samples = readWavPcm16Mono16kFloatStreaming(outWav, MAX_OUTPUT_SAMPLES)
                ?: throw primaryFailure
            if (samples.isEmpty()) throw primaryFailure

            onProgress(100)
            val durationMs = (samples.size * 1000L) / PcmResampler.TARGET_SAMPLE_RATE
            val elapsedMs = System.currentTimeMillis() - startedMs
            InstaFlowLog.i(TAG, "FFmpeg audio fallback succeeded: ${samples.size} samples (${durationMs}ms) in ${elapsedMs}ms")
            return ExtractedAudio(
                samples16kMono = samples,
                durationMs = durationMs,
                sourceSampleRate = PcmResampler.TARGET_SAMPLE_RATE,
                sourceChannels = 1
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (aee: AudioExtractionException) {
            throw aee
        } catch (t: Throwable) {
            InstaFlowLog.w(TAG, "FFmpeg fallback decode failed", t)
            throw primaryFailure
        } finally {
            runCatching { stagedInput?.delete() }
            runCatching { outWav.delete() }
            runCatching { workDir.deleteRecursively() }
        }
    }

    private fun readWavPcm16Mono16kFloatStreaming(wavFile: File, maxSamples: Int): FloatArray? {
        if (!wavFile.isFile || wavFile.length() < 44L) return null
        java.io.RandomAccessFile(wavFile, "r").use { raf ->
            val fileLen = raf.length()
            val riffHeader = ByteArray(12)
            raf.readFully(riffHeader)
            if (riffHeader[0] != 'R'.code.toByte() || riffHeader[1] != 'I'.code.toByte() ||
                riffHeader[2] != 'F'.code.toByte() || riffHeader[3] != 'F'.code.toByte()
            ) {
                return null
            }
            var offset = 12L
            val chunkHeader = ByteArray(8)
            var dataOffset = -1L
            var dataSize = 0L
            while (offset + 8L <= fileLen) {
                raf.seek(offset)
                raf.readFully(chunkHeader)
                val isData = chunkHeader[0] == 'd'.code.toByte() &&
                    chunkHeader[1] == 'a'.code.toByte() &&
                    chunkHeader[2] == 't'.code.toByte() &&
                    chunkHeader[3] == 'a'.code.toByte()
                val size = ByteBuffer.wrap(chunkHeader, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                if (isData) {
                    dataOffset = offset + 8L
                    dataSize = if (size == 0L || dataOffset + size > fileLen) {
                        fileLen - dataOffset
                    } else {
                        size
                    }
                    break
                }
                val step = 8L + size + (size and 1L)
                if (step <= 8L) break
                offset += step
            }
            if (dataOffset < 0L || dataSize < 2L) return null
            val maxBytes = minOf(dataSize, maxSamples.toLong() * 2L)
            val totalSamples = (maxBytes / 2L).toInt()
            if (totalSamples <= 0) return null
            val output = FloatArray(totalSamples)
            val buf = ByteArray(16 * 1024)
            raf.seek(dataOffset)
            var sampleIdx = 0
            var bytesRemaining = totalSamples.toLong() * 2L
            while (bytesRemaining >= 2L && sampleIdx < totalSamples) {
                val toRead = minOf(buf.size.toLong(), bytesRemaining).toInt()
                val alignedToRead = (toRead / 2) * 2
                if (alignedToRead <= 0) break
                val read = raf.read(buf, 0, alignedToRead)
                if (read < 2) break
                val usable = (read / 2) * 2
                var i = 0
                while (i + 1 < usable && sampleIdx < totalSamples) {
                    val lo = buf[i].toInt() and 0xFF
                    val hi = buf[i + 1].toInt()
                    val sample16 = (hi shl 8) or lo
                    output[sampleIdx++] = (sample16 / 32768.0f).coerceIn(-1.0f, 1.0f)
                    i += 2
                }
                bytesRemaining -= usable.toLong()
            }
            return if (sampleIdx == totalSamples) output else output.copyOf(sampleIdx)
        }
    }

    private fun appendChunkCapped(
        list: MutableList<FloatArray>,
        chunk: FloatArray,
        currentTotal: Int
    ): Int? {
        if (chunk.isEmpty() || currentTotal >= MAX_OUTPUT_SAMPLES) return null
        val remaining = MAX_OUTPUT_SAMPLES - currentTotal
        val clipped = if (chunk.size <= remaining) chunk else chunk.copyOf(remaining)
        list.add(clipped)
        return currentTotal + clipped.size
    }

    private fun decodeFloatBufferToMono16k(
        bytes: ByteArray,
        sampleRate: Int,
        channels: Int
    ): FloatArray {
        val chCount = channels.coerceAtLeast(1)
        val frameBytes = 4 * chCount
        val frames = bytes.size / frameBytes
        if (frames <= 0) return FloatArray(0)
        val mono = FloatArray(frames)
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            var sum = 0f
            for (ch in 0 until chCount) {
                val sample = bb.getFloat()
                if (sample.isFinite()) {
                    sum += sample
                }
            }
            val avg = sum / chCount
            mono[i] = if (avg.isFinite()) avg.coerceIn(-1.0f, 1.0f) else 0.0f
        }
        return PcmResampler.resampleLinear(mono, sampleRate, PcmResampler.TARGET_SAMPLE_RATE)
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int {
        return if (containsKey(key)) getInteger(key) else default
    }
}
