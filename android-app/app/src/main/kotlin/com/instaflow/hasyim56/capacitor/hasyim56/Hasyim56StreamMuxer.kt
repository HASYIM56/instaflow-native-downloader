package com.instaflow.hasyim56.capacitor.hasyim56

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.StatFs
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.subtitle.ffmpeg.FFmpegExecutionResult
import com.instaflow.hasyim56.subtitle.ffmpeg.FFmpegKitBackend
import com.instaflow.hasyim56.subtitle.ffmpeg.VideoProbeInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class Hasyim56MuxResult(
    val outputFile: File,
    val sizeBytes: Long,
    val durationMs: Long,
    val videoCodec: String?,
    val audioCodec: String?,
    val engineUsed: String,
    val planUsed: String
)

class Hasyim56MuxException(
    val code: String,
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)

interface Hasyim56StreamMuxBackend {
    val isAvailable: Boolean
    val isFFmpegKitPresent: Boolean
    fun probeMedia(filePath: String): VideoProbeInfo?
    suspend fun executeFFmpegArgs(
        jobId: String,
        args: Array<String>,
        durationMs: Long,
        onProgressPercent: (Int) -> Unit
    ): FFmpegExecutionResult
    suspend fun muxWithMediaMuxer(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        onProgressPercent: (Int) -> Unit
    ): Hasyim56MuxResult
    fun cancelJob(jobId: String)
}

class DefaultHasyim56StreamMuxBackend : Hasyim56StreamMuxBackend {
    private val activeSessionIds = ConcurrentHashMap<String, Long>()

    override val isFFmpegKitPresent: Boolean
        get() = runCatching {
            Class.forName("com.arthenica.ffmpegkit.FFmpegKit")
            true
        }.getOrDefault(false)

    override val isAvailable: Boolean
        get() = isFFmpegKitPresent || Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    override fun probeMedia(filePath: String): VideoProbeInfo? {
        val ffprobeInfo = if (isFFmpegKitPresent) {
            runCatching { probeWithFfprobe(filePath) }.getOrNull()
        } else {
            null
        }
        if (ffprobeInfo != null && (ffprobeInfo.hasVideo || ffprobeInfo.hasAudio) && ffprobeInfo.durationMs > 0L) {
            return ffprobeInfo
        }
        val extractorInfo = probeWithMediaExtractor(filePath) ?: return ffprobeInfo
        return if (ffprobeInfo != null) {
            FFmpegKitBackend.mergeProbeResults(ffprobeInfo, extractorInfo)
        } else {
            extractorInfo
        }
    }

    private fun probeWithFfprobe(filePath: String): VideoProbeInfo? {
        val session = FFprobeKit.getMediaInformation(filePath)
        val info = session.mediaInformation ?: return null
        val durationSec = info.duration?.toDoubleOrNull() ?: 0.0
        val durationMs = (durationSec * 1000.0).toLong().coerceAtLeast(0L)
        val bitrateBps = info.bitrate?.toLongOrNull() ?: 0L
        var hasVideo = false
        var videoCodec: String? = null
        var width = 0
        var height = 0
        var rotation = 0
        var hasAudio = false
        var audioCodec: String? = null

        for (stream in info.streams.orEmpty()) {
            val type = stream.type?.lowercase(Locale.US)
            val allProps = runCatching { stream.allProperties }.getOrNull()
            val dispJson = runCatching { stream.getProperty("disposition") }.getOrNull()
                ?: allProps?.optJSONObject("disposition")
            val dispRaw = runCatching { stream.getStringProperty("disposition") }.getOrNull()
            val isAttachedPic = FFmpegKitBackend.isAttachedPicDisposition(dispJson, dispRaw)
            when (type) {
                "video" -> if (!hasVideo && !isAttachedPic) {
                    hasVideo = true
                    videoCodec = stream.codec
                    width = (stream.width ?: 0L).toInt().coerceAtLeast(0)
                    height = (stream.height ?: 0L).toInt().coerceAtLeast(0)
                    val directRotStr = runCatching { stream.getStringProperty("rotation") }.getOrNull()
                    val directRotNum = runCatching { stream.getNumberProperty("rotation") }.getOrNull()
                    val tags = runCatching { stream.tags }.getOrNull() ?: allProps?.optJSONObject("tags")
                    rotation = FFmpegKitBackend.extractStreamRotation(allProps, tags, directRotStr, directRotNum)
                }
                "audio" -> if (!hasAudio) {
                    hasAudio = true
                    audioCodec = stream.codec
                }
            }
        }
        return VideoProbeInfo(
            durationMs = durationMs,
            hasVideo = hasVideo,
            videoCodec = videoCodec,
            width = width,
            height = height,
            rotationDegrees = rotation,
            hasAudio = hasAudio,
            audioCodec = audioCodec,
            bitrateBps = bitrateBps
        )
    }

    private fun probeWithMediaExtractor(filePath: String): VideoProbeInfo? {
        val extractor = runCatching { MediaExtractor() }.getOrNull() ?: return null
        return try {
            extractor.setDataSource(filePath)
            var hasVideo = false
            var videoCodec: String? = null
            var width = 0
            var height = 0
            var rotation = 0
            var hasAudio = false
            var audioCodec: String? = null
            var maxDurUs = 0L
            var totalBitrate = 0L

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: continue
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    val dur = runCatching { format.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
                    if (dur > maxDurUs) maxDurUs = dur
                }
                if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                    val br = runCatching { format.getInteger(MediaFormat.KEY_BIT_RATE).toLong() }.getOrDefault(0L)
                    if (br > 0L) totalBitrate += br
                }
                when {
                    mime.startsWith("video/") && !hasVideo -> {
                        hasVideo = true
                        videoCodec = FFmpegKitBackend.mapMimeToCodecName(mime)
                        width = if (format.containsKey(MediaFormat.KEY_WIDTH)) {
                            runCatching { format.getInteger(MediaFormat.KEY_WIDTH) }.getOrDefault(0)
                        } else 0
                        height = if (format.containsKey(MediaFormat.KEY_HEIGHT)) {
                            runCatching { format.getInteger(MediaFormat.KEY_HEIGHT) }.getOrDefault(0)
                        } else 0
                        rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) {
                            ((runCatching { format.getInteger(MediaFormat.KEY_ROTATION) }.getOrDefault(0) % 360) + 360) % 360
                        } else 0
                    }
                    mime.startsWith("audio/") && !hasAudio -> {
                        hasAudio = true
                        audioCodec = FFmpegKitBackend.mapMimeToCodecName(mime)
                    }
                }
            }
            if (!hasVideo && !hasAudio) return null
            VideoProbeInfo(
                durationMs = (maxDurUs / 1000L).coerceAtLeast(0L),
                hasVideo = hasVideo,
                videoCodec = videoCodec,
                width = width,
                height = height,
                rotationDegrees = rotation,
                hasAudio = hasAudio,
                audioCodec = audioCodec,
                bitrateBps = totalBitrate
            )
        } catch (t: Throwable) {
            InstaFlowLog.w(TAG, "MediaExtractor probe failed for $filePath", t)
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    override suspend fun executeFFmpegArgs(
        jobId: String,
        args: Array<String>,
        durationMs: Long,
        onProgressPercent: (Int) -> Unit
    ): FFmpegExecutionResult = suspendCancellableCoroutine { cont ->
        val logBuffer = Collections.synchronizedList(ArrayList<String>(MAX_LOG_LINES + 4))
        val lastPct = AtomicLong(-1L)

        val session = try {
            FFmpegKit.executeWithArgumentsAsync(
                args,
                { completed ->
                    activeSessionIds.remove(jobId, completed.sessionId)
                    val rc = completed.returnCode
                    val tail = synchronized(logBuffer) {
                        logBuffer.takeLast(30).joinToString("\n")
                    }.ifBlank { completed.failStackTrace.orEmpty() }
                    if (cont.isActive) {
                        cont.resume(
                            FFmpegExecutionResult(
                                success = ReturnCode.isSuccess(rc),
                                cancelled = ReturnCode.isCancel(rc),
                                returnCode = rc?.value ?: -1,
                                logsTail = tail
                            )
                        )
                    }
                },
                { log ->
                    val line = log.message?.trim()
                    if (!line.isNullOrEmpty()) {
                        synchronized(logBuffer) {
                            if (logBuffer.size >= MAX_LOG_LINES) logBuffer.removeAt(0)
                            logBuffer.add(line)
                        }
                    }
                },
                { stats ->
                    if (durationMs > 0L) {
                        val timeMs = stats.time.toLong().coerceAtLeast(0L)
                        val pct = ((timeMs * 100L) / durationMs).toInt().coerceIn(0, 99)
                        val prev = lastPct.get()
                        if (pct > prev && lastPct.compareAndSet(prev, pct.toLong())) {
                            onProgressPercent(pct)
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            if (cont.isActive) {
                cont.resume(
                    FFmpegExecutionResult(
                        success = false,
                        cancelled = false,
                        returnCode = -1,
                        logsTail = "${t::class.java.simpleName}: ${t.message}"
                    )
                )
            }
            return@suspendCancellableCoroutine
        }

        activeSessionIds[jobId] = session.sessionId
        cont.invokeOnCancellation {
            activeSessionIds.remove(jobId, session.sessionId)
            runCatching { FFmpegKit.cancel(session.sessionId) }
        }
    }

    override suspend fun muxWithMediaMuxer(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        onProgressPercent: (Int) -> Unit
    ): Hasyim56MuxResult {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val videoTrack = findFirstTrack(videoExtractor, "video/")
                ?: throw Hasyim56MuxException("NO_VIDEO_STREAM", "Video stream track not found for MediaMuxer.")
            val audioTrack = findFirstTrack(audioExtractor, "audio/")
                ?: throw Hasyim56MuxException("NO_AUDIO_STREAM", "Audio stream track not found for MediaMuxer.")

            val videoMime = videoTrack.second.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US).orEmpty()
            val audioMime = audioTrack.second.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US).orEmpty()

            if (!Hasyim56StreamMuxer.isMediaMuxerCompatibleVideoMime(videoMime, Build.VERSION.SDK_INT)) {
                throw Hasyim56MuxException(
                    "CODEC_UNSUPPORTED",
                    "Video codec ($videoMime) is not supported by Android MediaMuxer for MP4 output."
                )
            }
            if (!Hasyim56StreamMuxer.isMediaMuxerCompatibleAudioMime(audioMime)) {
                throw Hasyim56MuxException(
                    "CODEC_UNSUPPORTED",
                    "Audio codec ($audioMime) is not supported by Android MediaMuxer for MP4 output."
                )
            }

            videoExtractor.selectTrack(videoTrack.first)
            audioExtractor.selectTrack(audioTrack.first)

            val vFormat = videoTrack.second
            val aFormat = audioTrack.second
            val vDurUs = if (vFormat.containsKey(MediaFormat.KEY_DURATION)) {
                runCatching { vFormat.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
            } else 0L
            val aDurUs = if (aFormat.containsKey(MediaFormat.KEY_DURATION)) {
                runCatching { aFormat.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
            } else 0L
            val totalDurUs = max(vDurUs, aDurUs)

            val rotation = if (vFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                ((runCatching { vFormat.getInteger(MediaFormat.KEY_ROTATION) }.getOrDefault(0) % 360) + 360) % 360
            } else 0

            val vBufSize = resolveMuxBufferSize(vFormat, defaultBytes = 1024 * 1024)
            val aBufSize = resolveMuxBufferSize(aFormat, defaultBytes = 256 * 1024)
            val vBuffer = ByteBuffer.allocate(vBufSize)
            val aBuffer = ByteBuffer.allocate(aBufSize)
            val vInfo = MediaCodec.BufferInfo()
            val aInfo = MediaCodec.BufferInfo()

            val outParent = outputFile.parentFile
            if (outParent != null && !outParent.exists() && !outParent.mkdirs() && !outParent.isDirectory) {
                throw Hasyim56MuxException(
                    "STORAGE_ERROR",
                    "Cannot create mux output directory: ${outParent.absolutePath}"
                )
            }
            if (outputFile.exists()) outputFile.delete()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation in setOf(0, 90, 180, 270)) {
                muxer.setOrientationHint(rotation)
            }
            val muxVideoIdx = muxer.addTrack(vFormat)
            val muxAudioIdx = muxer.addTrack(aFormat)
            muxer.start()
            muxerStarted = true

            var vSize = readSampleIntoBuffer(videoExtractor, vBuffer, vInfo)
            var aSize = readSampleIntoBuffer(audioExtractor, aBuffer, aInfo)

            val basePtsUs = when {
                vSize >= 0 && aSize >= 0 -> min(vInfo.presentationTimeUs, aInfo.presentationTimeUs)
                vSize >= 0 -> vInfo.presentationTimeUs
                aSize >= 0 -> aInfo.presentationTimeUs
                else -> 0L
            }.coerceAtLeast(0L)

            var lastVPtsUs = -1L
            var lastAPtsUs = -1L
            var lastPct = -1
            var sampleCounter = 0

            while (vSize >= 0 || aSize >= 0) {
                if ((sampleCounter++ and 0x3F) == 0) {
                    coroutineContext.ensureActive()
                }
                val pickVideo = when {
                    vSize < 0 -> false
                    aSize < 0 -> true
                    else -> vInfo.presentationTimeUs <= aInfo.presentationTimeUs
                }
                if (pickVideo) {
                    var pts = (vInfo.presentationTimeUs - basePtsUs).coerceAtLeast(0L)
                    if (pts <= lastVPtsUs) pts = lastVPtsUs + 1L
                    lastVPtsUs = pts
                    vInfo.presentationTimeUs = pts
                    vInfo.offset = 0
                    vInfo.size = vSize
                    if (vInfo.size > 0) {
                        muxer.writeSampleData(muxVideoIdx, vBuffer, vInfo)
                    }
                    emitMuxProgress(pts, totalDurUs, lastPct) { p ->
                        lastPct = p
                        onProgressPercent(p)
                    }
                    vSize = readSampleIntoBuffer(videoExtractor, vBuffer, vInfo)
                } else {
                    var pts = (aInfo.presentationTimeUs - basePtsUs).coerceAtLeast(0L)
                    if (pts <= lastAPtsUs) pts = lastAPtsUs + 1L
                    lastAPtsUs = pts
                    aInfo.presentationTimeUs = pts
                    aInfo.offset = 0
                    aInfo.size = aSize
                    if (aInfo.size > 0) {
                        muxer.writeSampleData(muxAudioIdx, aBuffer, aInfo)
                    }
                    emitMuxProgress(pts, totalDurUs, lastPct) { p ->
                        lastPct = p
                        onProgressPercent(p)
                    }
                    aSize = readSampleIntoBuffer(audioExtractor, aBuffer, aInfo)
                }
            }

            muxer.stop()
            muxerStarted = false
            muxer.release()
            muxer = null

            val durMs = (max(max(lastVPtsUs, lastAPtsUs), totalDurUs) / 1000L).coerceAtLeast(0L)
            return Hasyim56MuxResult(
                outputFile = outputFile,
                sizeBytes = outputFile.length(),
                durationMs = durMs,
                videoCodec = FFmpegKitBackend.mapMimeToCodecName(videoMime),
                audioCodec = FFmpegKitBackend.mapMimeToCodecName(audioMime),
                engineUsed = "android_mediamuxer",
                planUsed = "mediamuxer_interleaved_copy"
            )
        } finally {
            if (muxer != null) {
                if (muxerStarted) runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun findFirstTrack(extractor: MediaExtractor, mimePrefix: String): Pair<Int, MediaFormat>? {
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: continue
            if (mime.startsWith(mimePrefix)) return i to fmt
        }
        return null
    }

    private fun resolveMuxBufferSize(format: MediaFormat, defaultBytes: Int): Int {
        val reported = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            runCatching { format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
        } else 0
        return max(reported, defaultBytes).coerceAtMost(MAX_MUX_BUFFER_BYTES)
    }

    private fun readSampleIntoBuffer(
        extractor: MediaExtractor,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo
    ): Int {
        buffer.clear()
        val size = extractor.readSampleData(buffer, 0)
        if (size < 0) return -1
        info.offset = 0
        info.size = size
        info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
        val sampleFlags = extractor.sampleFlags
        info.flags = if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            MediaCodec.BUFFER_FLAG_KEY_FRAME
        } else {
            0
        }
        extractor.advance()
        return size
    }

    private fun emitMuxProgress(ptsUs: Long, totalDurUs: Long, lastPct: Int, onNewPct: (Int) -> Unit) {
        if (totalDurUs <= 0L) return
        val pct = ((ptsUs * 100L) / totalDurUs).toInt().coerceIn(0, 99)
        if (pct > lastPct) {
            onNewPct(pct)
        }
    }

    override fun cancelJob(jobId: String) {
        val sid = activeSessionIds.remove(jobId)
        if (sid != null) {
            runCatching { FFmpegKit.cancel(sid) }
        }
    }

    companion object {
        private const val TAG = "Hasyim56StreamMuxer"
        private const val MAX_LOG_LINES = 80
        private const val MAX_MUX_BUFFER_BYTES = 8 * 1024 * 1024
    }
}

/**
 * Merges separate adaptive (DASH) video-only and audio-only streams into a single
 * synchronized MP4 artifact on Android.
 *
 * Execution order:
 * 1. Bundled FFmpegKit (16KB page-size safe): lossless stream copy -> video copy + AAC ->
 *    h264_mediacodec + AAC -> libopenh264 + AAC.
 * 2. Native Android MediaExtractor + MediaMuxer fallback when FFmpegKit is unavailable
 *    and both streams are MP4-compatible (H.264/HEVC/MPEG4 + AAC).
 */
class Hasyim56StreamMuxer(
    private val context: Context,
    private val backend: Hasyim56StreamMuxBackend = DefaultHasyim56StreamMuxBackend(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val availableBytesProvider: (File) -> Long = { dir ->
        val stat = StatFs(dir.absolutePath)
        stat.availableBytes
    }
) {
    private val muxMutex = Mutex()

    internal val probeBackend: Hasyim56StreamMuxBackend
        get() = backend

    val isAvailable: Boolean
        get() = backend.isAvailable

    fun cancelJob(jobId: String) {
        backend.cancelJob(jobId)
    }

    suspend fun mergeVideoAndAudio(
        jobId: String,
        videoFile: File,
        audioFile: File,
        outputFile: File,
        cleanupInputs: Boolean = true,
        onProgressPercent: suspend (Int) -> Unit = {}
    ): Hasyim56MuxResult = withContext(ioDispatcher) {
        val canonicalVideo = videoFile.canonicalFile
        val canonicalAudio = audioFile.canonicalFile
        val canonicalOut = outputFile.canonicalFile
        if (canonicalOut == canonicalVideo || canonicalOut == canonicalAudio) {
            throw Hasyim56MuxException(
                "INPUT_INVALID",
                "Merged output path must be distinct from input video/audio stream paths."
            )
        }

        try {
            coroutineContext.ensureActive()
            validateInputFile(canonicalVideo, "video")
            validateInputFile(canonicalAudio, "audio")

            val outDir = canonicalOut.parentFile
                ?: throw Hasyim56MuxException("WORKSPACE_ERROR", "Output directory for merged media is invalid.")
            if (!outDir.exists() && !outDir.mkdirs() && !outDir.isDirectory) {
                throw Hasyim56MuxException("WORKSPACE_ERROR", "Unable to create merge workspace directory.")
            }

            val videoProbe = backend.probeMedia(canonicalVideo.absolutePath)
            val audioProbe = backend.probeMedia(canonicalAudio.absolutePath)

            InstaFlowLog.i(
                TAG,
                "[$jobId] Starting stream merge: video=${canonicalVideo.name} (${canonicalVideo.length()}B, " +
                    "codec=${videoProbe?.videoCodec}, ${videoProbe?.width}x${videoProbe?.height}, rot=${videoProbe?.rotationDegrees}, " +
                    "durMs=${videoProbe?.durationMs}) + audio=${canonicalAudio.name} (${canonicalAudio.length()}B, " +
                    "codec=${audioProbe?.audioCodec}, durMs=${audioProbe?.durationMs})"
            )

            if (videoProbe != null && !videoProbe.hasVideo) {
                throw Hasyim56MuxException("NO_VIDEO_STREAM", "Downloaded video track contains no valid video stream.")
            }
            if (audioProbe != null && !audioProbe.hasAudio) {
                throw Hasyim56MuxException("NO_AUDIO_STREAM", "Downloaded audio track contains no valid audio stream.")
            }

            val canCopyVideo = isMp4CopyCompatibleVideoCodec(videoProbe?.videoCodec)
            val playerCompatibleVideo = videoProbe == null || isPlayerCompatibleVideoStream(
                codec = videoProbe.videoCodec,
                pixelFormat = videoProbe.pixelFormat
            )
            val needsTranscodeEstimate = videoProbe != null && (!canCopyVideo || !playerCompatibleVideo)
            checkStorageAvailable(outDir, canonicalVideo.length() + canonicalAudio.length(), needsTranscodeEstimate)

            val expectedDurationMs = max(videoProbe?.durationMs ?: 0L, audioProbe?.durationMs ?: 0L)
            val applyShortest = shouldUseShortestFlag(videoProbe?.durationMs ?: 0L, audioProbe?.durationMs ?: 0L)

            onProgressPercent(5)

            val result = coroutineScope {
                val progressChannel = Channel<Int>(Channel.CONFLATED)
                val progressJob = launch {
                    var lastEmitted = 5
                    for (rawPct in progressChannel) {
                        val mapped = (5 + (rawPct.coerceIn(0, 99) * 90) / 100).coerceIn(5, 95)
                        if (mapped > lastEmitted) {
                            lastEmitted = mapped
                            onProgressPercent(mapped)
                        }
                    }
                }
                val emitRawProgress: (Int) -> Unit = { pct ->
                    progressChannel.trySend(pct)
                }
                try {
                    muxMutex.withLock {
                        coroutineContext.ensureActive()
                        if (backend.isFFmpegKitPresent) {
                            val ffmpegOutcome = tryMergeWithFFmpegPlans(
                                jobId = jobId,
                                videoFile = canonicalVideo,
                                audioFile = canonicalAudio,
                                outputFile = canonicalOut,
                                videoProbe = videoProbe,
                                audioProbe = audioProbe,
                                applyShortest = applyShortest,
                                expectedDurationMs = expectedDurationMs,
                                preferPlayerCompatibleTranscode = !playerCompatibleVideo,
                                onProgressPercent = emitRawProgress
                            )
                            if (ffmpegOutcome != null) {
                                ffmpegOutcome
                            } else {
                                InstaFlowLog.w(TAG, "[$jobId] All FFmpegKit plans failed; trying native MediaMuxer fallback")
                                runCatching { canonicalOut.delete() }
                                backend.muxWithMediaMuxer(
                                    videoFile = canonicalVideo,
                                    audioFile = canonicalAudio,
                                    outputFile = canonicalOut,
                                    onProgressPercent = emitRawProgress
                                )
                            }
                        } else {
                            InstaFlowLog.i(TAG, "[$jobId] FFmpegKit unavailable; using native Android MediaMuxer")
                            backend.muxWithMediaMuxer(
                                videoFile = canonicalVideo,
                                audioFile = canonicalAudio,
                                outputFile = canonicalOut,
                                onProgressPercent = emitRawProgress
                            )
                        }
                    }
                } finally {
                    progressChannel.close()
                    progressJob.join()
                }
            }

            val validatedProbe = validateMergedOutput(
                jobId = jobId,
                outputFile = canonicalOut,
                expectedVideoDurationMs = videoProbe?.durationMs ?: 0L
            )
            onProgressPercent(100)

            val finalResult = result.copy(
                outputFile = canonicalOut,
                sizeBytes = canonicalOut.length(),
                durationMs = validatedProbe.durationMs.takeIf { it > 0L } ?: result.durationMs,
                videoCodec = validatedProbe.videoCodec ?: result.videoCodec,
                audioCodec = validatedProbe.audioCodec ?: result.audioCodec
            )
            InstaFlowLog.i(
                TAG,
                "[$jobId] Stream merge COMPLETED engine=${finalResult.engineUsed} plan=${finalResult.planUsed} " +
                    "size=${finalResult.sizeBytes}B durMs=${finalResult.durationMs} " +
                    "v=${finalResult.videoCodec} a=${finalResult.audioCodec}"
            )
            finalResult
        } catch (ce: CancellationException) {
            backend.cancelJob(jobId)
            runCatching { canonicalOut.delete() }
            InstaFlowLog.i(TAG, "[$jobId] Stream merge cancelled; cleaned partial output")
            throw ce
        } catch (t: Throwable) {
            runCatching { canonicalOut.delete() }
            InstaFlowLog.e(TAG, "[$jobId] Stream merge failed", t)
            if (t is Hasyim56MuxException) throw t
            throw Hasyim56MuxException(
                "MUX_FAILED",
                "Failed to merge video and audio streams: ${t.message ?: t::class.java.simpleName}",
                t
            )
        } finally {
            if (cleanupInputs) {
                if (canonicalVideo != canonicalOut) runCatching { canonicalVideo.delete() }
                if (canonicalAudio != canonicalOut) runCatching { canonicalAudio.delete() }
            }
        }
    }

    private suspend fun tryMergeWithFFmpegPlans(
        jobId: String,
        videoFile: File,
        audioFile: File,
        outputFile: File,
        videoProbe: VideoProbeInfo?,
        audioProbe: VideoProbeInfo?,
        applyShortest: Boolean,
        expectedDurationMs: Long,
        preferPlayerCompatibleTranscode: Boolean = false,
        onProgressPercent: (Int) -> Unit
    ): Hasyim56MuxResult? {
        val plans = buildMuxCommandPlans(
            videoFile = videoFile,
            audioFile = audioFile,
            outputFile = outputFile,
            videoProbe = videoProbe,
            audioProbe = audioProbe,
            applyShortest = applyShortest,
            preferPlayerCompatibleTranscode = preferPlayerCompatibleTranscode
        )
        var lastErrorTail = ""

        for (plan in plans) {
            coroutineContext.ensureActive()
            if (outputFile.exists()) outputFile.delete()
            val startMs = System.currentTimeMillis()
            InstaFlowLog.i(
                TAG,
                "[$jobId] Trying FFmpeg mux plan [${plan.label}] shortest=$applyShortest " +
                    "cmd=${plan.args.joinToString(" ")}"
            )
            val exec = backend.executeFFmpegArgs(
                jobId = jobId,
                args = plan.args,
                durationMs = expectedDurationMs,
                onProgressPercent = onProgressPercent
            )
            if (exec.cancelled) {
                runCatching { outputFile.delete() }
                throw CancellationException("Stream merge cancelled")
            }
            val elapsed = System.currentTimeMillis() - startMs
            if (exec.success && outputFile.isFile && outputFile.canRead() && outputFile.length() > 0L) {
                onProgressPercent(99)
                InstaFlowLog.i(
                    TAG,
                    "[$jobId] FFmpeg mux plan [${plan.label}] succeeded rc=${exec.returnCode} " +
                        "size=${outputFile.length()}B elapsedMs=$elapsed"
                )
                return Hasyim56MuxResult(
                    outputFile = outputFile,
                    sizeBytes = outputFile.length(),
                    durationMs = expectedDurationMs,
                    videoCodec = videoProbe?.videoCodec,
                    audioCodec = audioProbe?.audioCodec,
                    engineUsed = "ffmpeg_kit",
                    planUsed = plan.label
                )
            }
            lastErrorTail = exec.logsTail
            runCatching { outputFile.delete() }
            if (isStorageFullError(lastErrorTail)) {
                throw Hasyim56MuxException(
                    "STORAGE_FULL",
                    "Insufficient device storage while merging video and audio streams."
                )
            }
            InstaFlowLog.w(
                TAG,
                "[$jobId] FFmpeg mux plan [${plan.label}] failed rc=${exec.returnCode} elapsedMs=$elapsed " +
                    "stderr=${lastErrorTail.takeLast(800)}"
            )
        }
        InstaFlowLog.w(TAG, "[$jobId] FFmpegKit failed all merge plans; last stderr=${lastErrorTail.takeLast(500)}")
        return null
    }

    internal data class MuxCommandPlan(
        val label: String,
        val args: Array<String>
    )

    internal fun buildMuxCommandPlans(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        videoProbe: VideoProbeInfo?,
        audioProbe: VideoProbeInfo?,
        applyShortest: Boolean,
        preferPlayerCompatibleTranscode: Boolean = false
    ): List<MuxCommandPlan> {
        val vCodec = videoProbe?.videoCodec
        val aCodec = audioProbe?.audioCodec
        val canCopyVideo = !preferPlayerCompatibleTranscode && (vCodec == null || isMp4CopyCompatibleVideoCodec(vCodec))
        val canCopyAudio = aCodec == null || isMp4CopyCompatibleAudioCodec(aCodec)
        val plans = mutableListOf<MuxCommandPlan>()

        // Plan 1: Lossless fast stream copy (both codecs compatible with MP4)
        if (canCopyVideo && canCopyAudio) {
            plans.add(
                MuxCommandPlan(
                    label = "stream_copy",
                    args = buildList {
                        add("-y")
                        add("-fflags"); add("+genpts")
                        add("-i"); add(videoFile.absolutePath)
                        add("-i"); add(audioFile.absolutePath)
                        add("-map"); add("0:v:0")
                        add("-map"); add("1:a:0")
                        add("-map_metadata"); add("0")
                        add("-c:v"); add("copy")
                        add("-c:a"); add("copy")
                        if (applyShortest) add("-shortest")
                        add("-avoid_negative_ts"); add("make_zero")
                        add("-movflags"); add("+faststart")
                        add(outputFile.absolutePath)
                    }.toTypedArray()
                )
            )
        }

        // Plan 2: Lossless video copy + transcode audio (e.g. Opus/Vorbis from WebM) to AAC 128k
        if (canCopyVideo) {
            plans.add(
                MuxCommandPlan(
                    label = "video_copy_aac",
                    args = buildList {
                        add("-y")
                        add("-fflags"); add("+genpts")
                        add("-i"); add(videoFile.absolutePath)
                        add("-i"); add(audioFile.absolutePath)
                        add("-map"); add("0:v:0")
                        add("-map"); add("1:a:0")
                        add("-map_metadata"); add("0")
                        add("-c:v"); add("copy")
                        add("-c:a"); add("aac")
                        add("-b:a"); add("128k")
                        add("-ar"); add("48000")
                        add("-af"); add("aresample=async=1:first_pts=0")
                        if (applyShortest) add("-shortest")
                        add("-avoid_negative_ts"); add("make_zero")
                        add("-movflags"); add("+faststart")
                        add(outputFile.absolutePath)
                    }.toTypedArray()
                )
            )
        }

        // Plan 3 & 4: Full compatibility MP4 transcode (hardware h264_mediacodec, then software libopenh264)
        val dispW = videoProbe?.displayWidth ?: 0
        val dispH = videoProbe?.displayHeight ?: 0
        val needsEvenScale = (dispW > 0 && dispW % 2 != 0) || (dispH > 0 && dispH % 2 != 0)
        val bitrate = resolveVideoBitrate(videoProbe)

        for (encoder in listOf("h264_mediacodec", "libopenh264")) {
            plans.add(
                MuxCommandPlan(
                    label = "${encoder}_aac",
                    args = buildList {
                        add("-y")
                        add("-fflags"); add("+genpts")
                        add("-i"); add(videoFile.absolutePath)
                        add("-i"); add(audioFile.absolutePath)
                        if (needsEvenScale) {
                            add("-vf"); add("scale=trunc(iw/2)*2:trunc(ih/2)*2")
                        }
                        add("-map"); add("0:v:0")
                        add("-map"); add("1:a:0")
                        add("-map_metadata"); add("0")
                        add("-c:v"); add(encoder)
                        add("-b:v"); add(bitrate)
                        add("-pix_fmt"); add("yuv420p")
                        add("-c:a"); add("aac")
                        add("-b:a"); add("128k")
                        add("-ar"); add("48000")
                        add("-af"); add("aresample=async=1:first_pts=0")
                        if (applyShortest) add("-shortest")
                        add("-avoid_negative_ts"); add("make_zero")
                        add("-movflags"); add("+faststart")
                        add(outputFile.absolutePath)
                    }.toTypedArray()
                )
            )
        }

        return plans
    }

    internal fun validateMergedOutput(
        jobId: String,
        outputFile: File,
        expectedVideoDurationMs: Long
    ): VideoProbeInfo {
        if (!outputFile.exists() || !outputFile.isFile || !outputFile.canRead() || outputFile.length() <= 0L) {
            throw Hasyim56MuxException(
                "OUTPUT_VALIDATION_FAILED",
                "Merged MP4 output file is missing or empty."
            )
        }
        val probed = backend.probeMedia(outputFile.absolutePath)
            ?: throw Hasyim56MuxException(
                "OUTPUT_VALIDATION_FAILED",
                "Merged MP4 output file could not be probed for stream verification."
            )
        if (!probed.hasVideo) {
            throw Hasyim56MuxException(
                "OUTPUT_VALIDATION_FAILED",
                "Merged MP4 output is missing its video stream."
            )
        }
        if (probed.displayWidth <= 0 || probed.displayHeight <= 0) {
            throw Hasyim56MuxException(
                "OUTPUT_VALIDATION_FAILED",
                "Merged MP4 output has invalid video dimensions (${probed.width}x${probed.height})."
            )
        }
        if (!probed.hasAudio) {
            throw Hasyim56MuxException(
                "AUDIO_LOST_IN_OUTPUT",
                "Merged MP4 output is missing its audio stream."
            )
        }
        if (expectedVideoDurationMs > 1_000L && probed.durationMs <= 0L) {
            throw Hasyim56MuxException(
                "OUTPUT_VALIDATION_FAILED",
                "Merged MP4 output has an invalid duration (0 ms)."
            )
        }
        if (expectedVideoDurationMs > 3_000L && probed.durationMs < expectedVideoDurationMs / 2L) {
            throw Hasyim56MuxException(
                "OUTPUT_TRUNCATED",
                "Merged MP4 duration (${probed.durationMs}ms) is much shorter than source (${expectedVideoDurationMs}ms)."
            )
        }
        if (expectedVideoDurationMs > 0L && abs(probed.durationMs - expectedVideoDurationMs) > 2_000L) {
            InstaFlowLog.w(
                TAG,
                "[$jobId] Merged MP4 duration drift: output=${probed.durationMs}ms vs source=${expectedVideoDurationMs}ms"
            )
        }
        return probed
    }

    private fun validateInputFile(file: File, kind: String) {
        if (!file.exists() || !file.isFile || !file.canRead() || file.length() <= 0L) {
            throw Hasyim56MuxException(
                "INPUT_INVALID",
                "Downloaded $kind stream file is missing, unreadable, or empty (${file.name})."
            )
        }
    }

    private fun checkStorageAvailable(workDir: File, combinedInputBytes: Long, needsTranscode: Boolean) {
        val available = runCatching { availableBytesProvider(workDir) }.getOrNull() ?: return
        val multiplier = if (needsTranscode) 2.2 else 1.35
        val required = max(MIN_REQUIRED_FREE_BYTES, (combinedInputBytes * multiplier).toLong())
        if (available < required) {
            val needMb = (required / (1024L * 1024L)).coerceAtLeast(1L)
            val freeMb = (available / (1024L * 1024L)).coerceAtLeast(0L)
            throw Hasyim56MuxException(
                "STORAGE_FULL",
                "Insufficient storage to merge video and audio (${freeMb} MB free, need at least ${needMb} MB)."
            )
        }
    }

    private fun resolveVideoBitrate(videoProbe: VideoProbeInfo?): String {
        val kbps = ((videoProbe?.bitrateBps ?: 0L) / 1000L)
        return when {
            kbps in 600L..12_000L -> "${kbps}k"
            (videoProbe?.displayHeight ?: 0) >= 1080 || (videoProbe?.displayWidth ?: 0) >= 1080 -> "4000k"
            (videoProbe?.displayHeight ?: 0) >= 720 || (videoProbe?.displayWidth ?: 0) >= 720 -> "2500k"
            else -> DEFAULT_VIDEO_BITRATE
        }
    }

    private fun isStorageFullError(logs: String): Boolean {
        val lower = logs.lowercase(Locale.US)
        return lower.contains("no space left on device") ||
            lower.contains("enospc") ||
            lower.contains("disk full")
    }

    companion object {
        private const val TAG = "Hasyim56StreamMuxer"
        private const val MIN_REQUIRED_FREE_BYTES = 16L * 1024L * 1024L
        private const val DEFAULT_VIDEO_BITRATE = "3000k"

        internal fun isMp4CopyCompatibleVideoCodec(codec: String?): Boolean {
            val norm = codec?.trim()?.lowercase(Locale.US) ?: return false
            return norm.startsWith("h264") ||
                norm.startsWith("avc") ||
                norm.startsWith("hevc") ||
                norm.startsWith("h265") ||
                norm.startsWith("hev") ||
                norm.startsWith("hvc") ||
                norm.startsWith("mpeg4") ||
                norm.startsWith("mp4v") ||
                norm.startsWith("vp9") ||
                norm.startsWith("av1") ||
                norm.startsWith("av01")
        }

        internal fun isMp4CopyCompatibleAudioCodec(codec: String?): Boolean {
            val norm = codec?.trim()?.lowercase(Locale.US) ?: return false
            return norm.startsWith("aac") ||
                norm.startsWith("mp4a") ||
                norm == "mp3" ||
                norm == "alac"
        }

        internal fun isMediaMuxerCompatibleVideoMime(mime: String, sdkInt: Int): Boolean {
            val norm = mime.lowercase(Locale.US)
            if (norm in setOf("video/avc", "video/hevc", "video/mp4v-es")) return true
            if (sdkInt >= 34 && norm == "video/av01") return true
            return false
        }

        internal fun isMediaMuxerCompatibleAudioMime(mime: String): Boolean {
            return mime.lowercase(Locale.US) == "audio/mp4a-latm"
        }

        internal fun isPlayerCompatibleVideoStream(
            codec: String?,
            pixelFormat: String? = null,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): Boolean {
            val normCodec = codec?.trim()?.lowercase(Locale.US).orEmpty()
            if (normCodec.isEmpty()) return true
            if (normCodec.startsWith("vp8") || normCodec.startsWith("vp9")) {
                return false
            }
            if ((normCodec.startsWith("av01") || normCodec.startsWith("av1")) && sdkInt in 1..33) {
                return false
            }
            val normPix = pixelFormat?.trim()?.lowercase(Locale.US).orEmpty()
            if (normPix.isNotEmpty()) {
                val isHighBitDepth = normPix.contains("10le") ||
                    normPix.contains("10be") ||
                    normPix.contains("p010") ||
                    normPix.contains("yuv420p10") ||
                    normPix.contains("yuv422p10") ||
                    normPix.contains("yuv444p10")
                if (isHighBitDepth) return false
            }
            return true
        }

        internal fun shouldUseShortestFlag(videoDurationMs: Long, audioDurationMs: Long): Boolean {
            if (videoDurationMs <= 0L || audioDurationMs <= 0L) return false
            val minDur = min(videoDurationMs, audioDurationMs)
            val tolerance = max(2_000L, (minDur * 15L) / 100L)
            return abs(videoDurationMs - audioDurationMs) <= tolerance
        }
    }
}
