package com.instaflow.hasyim56.subtitle.ffmpeg

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.StatFs
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Collections
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

data class VideoProbeInfo(
    val durationMs: Long,
    val hasVideo: Boolean,
    val videoCodec: String?,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val hasAudio: Boolean,
    val audioCodec: String?,
    val hasSubtitleStream: Boolean = false,
    val bitrateBps: Long = 0L,
    val pixelFormat: String? = null,
    val fps: Double? = null,
    val formatName: String? = null
) {
    val displayWidth: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) height else width

    val displayHeight: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) width else height
}

data class FFmpegExecutionResult(
    val success: Boolean,
    val cancelled: Boolean,
    val returnCode: Int,
    val logsTail: String
)

data class FFmpegProcessOutput(
    val outputFile: File,
    val outputType: SubtitleOutputType,
    val encoderUsed: String,
    val audioPreserved: Boolean,
    val validatedDurationMs: Long,
    val outputSizeBytes: Long
)

class FFmpegProcessingException(
    val code: String,
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)

interface FFmpegBackend {
    fun ensureFontConfig(context: Context)
    fun probeMedia(filePath: String): VideoProbeInfo?
    suspend fun executeArguments(
        args: Array<String>,
        durationMs: Long,
        onProgressPercent: (Int) -> Unit
    ): FFmpegExecutionResult
    fun cancelActiveSession()
}

class FFmpegKitBackend : FFmpegBackend {
    private val activeSessionId = AtomicLong(0L)

    @Volatile
    private var fontConfigInitialized = false
    private val fontInitLock = Any()

    override fun ensureFontConfig(context: Context) {
        if (fontConfigInitialized) return
        synchronized(fontInitLock) {
            if (fontConfigInitialized) return
            runCatching {
                val appCtx = context.applicationContext
                val fontsDir = File(appCtx.filesDir, "ffmpeg_fonts").apply { mkdirs() }
                val fontFile = File(fontsDir, "PlusJakartaSans-SemiBold.ttf")
                if (!fontFile.isFile || fontFile.length() == 0L) {
                    appCtx.assets.open("public/fonts/plus-jakarta-sans-600.ttf").use { input ->
                        FileOutputStream(fontFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                }

                val fontConfigDir = File(appCtx.filesDir, "ffmpeg_fontconfig").apply { mkdirs() }
                val fontConfigFile = File(fontConfigDir, "fonts.conf")
                val fontsConf = """
                    <?xml version="1.0"?>
                    <!DOCTYPE fontconfig SYSTEM "fonts.dtd">
                    <fontconfig>
                        <dir>${fontsDir.absolutePath}</dir>
                        <dir>/system/fonts</dir>
                        <dir>/product/fonts</dir>
                        <dir>/system/product/fonts</dir>
                        <alias>
                            <family>Plus Jakarta Sans</family>
                            <prefer><family>Plus Jakarta Sans</family></prefer>
                            <default><family>sans-serif</family></default>
                        </alias>
                    </fontconfig>
                """.trimIndent()
                fontConfigFile.writeText(fontsConf, Charsets.UTF_8)

                FFmpegKitConfig.setFontconfigConfigurationPath(fontConfigDir.absolutePath)
                FFmpegKitConfig.setFontDirectoryList(
                    appCtx,
                    listOf(fontsDir.absolutePath, "/system/fonts"),
                    mapOf("Plus Jakarta Sans" to "Plus Jakarta Sans")
                )
                fontConfigInitialized = true
            }.onFailure { err ->
                InstaFlowLog.w(TAG, "Unable to initialize FFmpeg fontconfig; falling back to system defaults", err)
            }
        }
    }

    override fun probeMedia(filePath: String): VideoProbeInfo? {
        val ffprobeResult = probeWithFfprobe(filePath)
        if (ffprobeResult != null && ffprobeResult.hasVideo) {
            if (ffprobeResult.durationMs <= 0L || ffprobeResult.width <= 0 || ffprobeResult.height <= 0) {
                val extractorResult = probeWithMediaExtractor(filePath)
                if (extractorResult != null) {
                    return mergeProbeResults(ffprobeResult, extractorResult)
                }
            }
            return ffprobeResult
        }

        InstaFlowLog.w(
            TAG,
            "FFprobe did not detect a usable video stream for $filePath " +
                "(ffprobeNull=${ffprobeResult == null}, hasVideo=${ffprobeResult?.hasVideo}, " +
                "hasAudio=${ffprobeResult?.hasAudio}); verifying streams via Android MediaExtractor"
        )
        val extractorResult = probeWithMediaExtractor(filePath) ?: return ffprobeResult
        return if (ffprobeResult != null) {
            mergeProbeResults(ffprobeResult, extractorResult)
        } else {
            extractorResult
        }
    }

    private fun probeWithFfprobe(filePath: String): VideoProbeInfo? {
        val session = FFprobeKit.getMediaInformation(filePath)
        val info = session.mediaInformation
        val rc = session.returnCode?.value ?: -1
        if (info == null) {
            val logsTail = session.allLogsAsString?.takeLast(600).orEmpty().ifBlank {
                session.failStackTrace.orEmpty()
            }
            InstaFlowLog.w(TAG, "FFprobe failed for $filePath rc=$rc tail=$logsTail")
            return null
        }
        val durationSec = info.duration?.toDoubleOrNull() ?: 0.0
        val durationMs = (durationSec * 1000.0).toLong().coerceAtLeast(0L)
        val bitrateBps = info.bitrate?.toLongOrNull() ?: 0L
        val streamList = info.streams.orEmpty()

        var hasVideo = false
        var videoCodec: String? = null
        var width = 0
        var height = 0
        var rotation = 0
        var hasAudio = false
        var audioCodec: String? = null
        var hasSubtitle = false
        var pixelFormat: String? = null
        var fps: Double? = null
        val formatName = runCatching { info.format }.getOrNull()?.takeIf { it.isNotBlank() }

        streamList.forEachIndexed { idx, stream ->
            val streamType = stream.type?.lowercase(Locale.US)
            val allProps = runCatching { stream.allProperties }.getOrNull()
            val dispositionJson = runCatching { stream.getProperty("disposition") }.getOrNull()
                ?: allProps?.optJSONObject("disposition")
            val dispositionRaw = runCatching { stream.getStringProperty("disposition") }.getOrNull()
            val isAttachedPic = isAttachedPicDisposition(dispositionJson, dispositionRaw)

            InstaFlowLog.d(
                TAG,
                "FFprobe stream[$idx] path=$filePath type=$streamType codec=${stream.codec} " +
                    "size=${stream.width ?: 0}x${stream.height ?: 0} attachedPic=$isAttachedPic"
            )

            when (streamType) {
                "video" -> {
                    if (!hasVideo && !isAttachedPic) {
                        hasVideo = true
                        videoCodec = stream.codec
                        width = (stream.width ?: 0L).toInt().coerceAtLeast(0)
                        height = (stream.height ?: 0L).toInt().coerceAtLeast(0)
                        pixelFormat = runCatching { stream.getStringProperty("pix_fmt") }.getOrNull()
                            ?.takeIf { it.isNotBlank() && it != "null" }
                        val rawRate = runCatching { stream.averageFrameRate }.getOrNull()
                            ?.takeIf { it.isNotBlank() && it != "0/0" }
                            ?: runCatching { stream.realFrameRate }.getOrNull()
                                ?.takeIf { it.isNotBlank() && it != "0/0" }
                        if (rawRate != null) {
                            val parts = rawRate.split("/")
                            fps = if (parts.size == 2) {
                                val n = parts[0].toDoubleOrNull()
                                val d = parts[1].toDoubleOrNull()
                                if (n != null && d != null && d > 0.0 && n > 0.0) n / d else null
                            } else {
                                rawRate.toDoubleOrNull()?.takeIf { it > 0.0 }
                            }
                        }
                        val directRotStr = runCatching { stream.getStringProperty("rotation") }.getOrNull()
                        val directRotNum = runCatching { stream.getNumberProperty("rotation") }.getOrNull()
                        val tags = runCatching { stream.tags }.getOrNull()
                            ?: allProps?.optJSONObject("tags")
                        rotation = extractStreamRotation(allProps, tags, directRotStr, directRotNum)
                    }
                }
                "audio" -> {
                    if (!hasAudio) {
                        hasAudio = true
                        audioCodec = stream.codec
                    }
                }
                "subtitle", "data" -> {
                    if (stream.codec?.contains("mov_text") == true ||
                        stream.codec?.contains("sub") == true ||
                        stream.type.equals("subtitle", ignoreCase = true)
                    ) {
                        hasSubtitle = true
                    }
                }
            }
        }

        InstaFlowLog.i(
            TAG,
            "FFprobe summary path=$filePath rc=$rc format=$formatName streams=${streamList.size} " +
                "hasVideo=$hasVideo videoCodec=$videoCodec pixFmt=$pixelFormat fps=$fps ${width}x${height} " +
                "rot=$rotation hasAudio=$hasAudio audioCodec=$audioCodec durationMs=$durationMs bitrateBps=$bitrateBps"
        )

        return VideoProbeInfo(
            durationMs = durationMs,
            hasVideo = hasVideo,
            videoCodec = videoCodec,
            width = width,
            height = height,
            rotationDegrees = rotation,
            hasAudio = hasAudio,
            audioCodec = audioCodec,
            hasSubtitleStream = hasSubtitle,
            bitrateBps = bitrateBps,
            pixelFormat = pixelFormat,
            fps = fps,
            formatName = formatName
        )
    }

    private fun probeWithMediaExtractor(filePath: String): VideoProbeInfo? {
        val extractor = runCatching { MediaExtractor() }.getOrNull() ?: return null
        return try {
            extractor.setDataSource(filePath)
            val trackCount = extractor.trackCount
            var hasVideo = false
            var videoCodec: String? = null
            var width = 0
            var height = 0
            var rotation = 0
            var hasAudio = false
            var audioCodec: String? = null
            var maxDurationUs = 0L
            var totalBitrate = 0L

            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.US) ?: continue
                val trackDurUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    runCatching { format.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
                } else 0L
                if (trackDurUs > maxDurationUs) maxDurationUs = trackDurUs

                val trackBitrate = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                    runCatching { format.getInteger(MediaFormat.KEY_BIT_RATE).toLong() }.getOrDefault(0L)
                } else 0L
                if (trackBitrate > 0L) totalBitrate += trackBitrate

                InstaFlowLog.d(TAG, "MediaExtractor track[$i] path=$filePath mime=$mime durUs=$trackDurUs")

                when {
                    mime.startsWith("video/") && !hasVideo -> {
                        hasVideo = true
                        videoCodec = mapMimeToCodecName(mime)
                        width = if (format.containsKey(MediaFormat.KEY_WIDTH)) {
                            runCatching { format.getInteger(MediaFormat.KEY_WIDTH) }.getOrDefault(0)
                        } else 0
                        height = if (format.containsKey(MediaFormat.KEY_HEIGHT)) {
                            runCatching { format.getInteger(MediaFormat.KEY_HEIGHT) }.getOrDefault(0)
                        } else 0
                        val rawRot = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                            format.containsKey(MediaFormat.KEY_ROTATION)
                        ) {
                            runCatching { format.getInteger(MediaFormat.KEY_ROTATION) }.getOrDefault(0)
                        } else 0
                        rotation = ((rawRot % 360) + 360) % 360
                    }
                    mime.startsWith("audio/") && !hasAudio -> {
                        hasAudio = true
                        audioCodec = mapMimeToCodecName(mime)
                    }
                }
            }

            if (trackCount <= 0 && !hasVideo && !hasAudio) {
                return null
            }

            val result = VideoProbeInfo(
                durationMs = (maxDurationUs / 1000L).coerceAtLeast(0L),
                hasVideo = hasVideo,
                videoCodec = videoCodec,
                width = width.coerceAtLeast(0),
                height = height.coerceAtLeast(0),
                rotationDegrees = rotation,
                hasAudio = hasAudio,
                audioCodec = audioCodec,
                hasSubtitleStream = false,
                bitrateBps = totalBitrate.coerceAtLeast(0L)
            )
            InstaFlowLog.i(
                TAG,
                "MediaExtractor summary path=$filePath tracks=$trackCount hasVideo=$hasVideo " +
                    "videoCodec=$videoCodec ${width}x${height} rot=$rotation hasAudio=$hasAudio " +
                    "audioCodec=$audioCodec durationMs=${result.durationMs}"
            )
            result
        } catch (t: Throwable) {
            InstaFlowLog.w(TAG, "MediaExtractor probe failed for $filePath", t)
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    override suspend fun executeArguments(
        args: Array<String>,
        durationMs: Long,
        onProgressPercent: (Int) -> Unit
    ): FFmpegExecutionResult = suspendCancellableCoroutine { cont ->
        val logBuffer = Collections.synchronizedList(ArrayList<String>(MAX_LOG_LINES + 4))
        val lastPct = AtomicLong(-1L)

        val session = FFmpegKit.executeWithArgumentsAsync(
            args,
            { completedSession ->
                activeSessionId.compareAndSet(completedSession.sessionId, 0L)
                val rc = completedSession.returnCode
                val isSuccess = ReturnCode.isSuccess(rc)
                val isCancel = ReturnCode.isCancel(rc)
                val codeVal = rc?.value ?: -1
                val tail = synchronized(logBuffer) {
                    logBuffer.takeLast(30).joinToString("\n")
                }.ifBlank { completedSession.failStackTrace.orEmpty() }
                if (cont.isActive) {
                    cont.resume(
                        FFmpegExecutionResult(
                            success = isSuccess,
                            cancelled = isCancel,
                            returnCode = codeVal,
                            logsTail = tail
                        )
                    )
                }
            },
            { log ->
                val text = log.message?.trim()
                if (!text.isNullOrEmpty()) {
                    synchronized(logBuffer) {
                        if (logBuffer.size >= MAX_LOG_LINES) {
                            logBuffer.removeAt(0)
                        }
                        logBuffer.add(text)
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

        activeSessionId.set(session.sessionId)
        cont.invokeOnCancellation {
            runCatching { FFmpegKit.cancel(session.sessionId) }
            activeSessionId.compareAndSet(session.sessionId, 0L)
        }
    }

    override fun cancelActiveSession() {
        val sid = activeSessionId.get()
        if (sid != 0L) {
            runCatching { FFmpegKit.cancel(sid) }
        }
    }

    companion object {
        private const val TAG = "FFmpegKitBackend"
        private const val MAX_LOG_LINES = 80

        internal fun isAttachedPicDisposition(
            dispositionJson: JSONObject?,
            dispositionRaw: String?
        ): Boolean {
            if (dispositionJson != null) {
                return dispositionJson.optInt("attached_pic", 0) != 0 ||
                    dispositionJson.optBoolean("attached_pic", false) ||
                    dispositionJson.optString("attached_pic", "").trim() == "1"
            }
            val raw = dispositionRaw?.trim().orEmpty()
            if (raw.isEmpty()) return false
            if (raw.startsWith("{")) {
                val parsed = runCatching { JSONObject(raw) }.getOrNull()
                if (parsed != null) {
                    return parsed.optInt("attached_pic", 0) != 0 ||
                        parsed.optBoolean("attached_pic", false) ||
                        parsed.optString("attached_pic", "").trim() == "1"
                }
            }
            return raw.split(',', ';', ' ')
                .map { it.trim().lowercase(Locale.US) }
                .any { token ->
                    token == "attached_pic" ||
                        token == "attached_pic=1" ||
                        token == "attached_pic:1" ||
                        token == "attached_pic=true"
                }
        }

        internal fun extractStreamRotation(
            allProps: JSONObject?,
            tags: JSONObject?,
            directRotationStr: String?,
            directRotationNum: Long?
        ): Int {
            val sideDataRot = extractRotationFromSideData(allProps?.optJSONArray("side_data_list"))
            val tagRot = tags?.optString("rotate")?.takeIf { it.isNotBlank() }?.toDoubleOrNull()?.roundToInt()
            val directRot = directRotationStr?.toDoubleOrNull()?.roundToInt() ?: directRotationNum?.toInt()
            val raw = directRot ?: tagRot ?: sideDataRot ?: 0
            return ((raw % 360) + 360) % 360
        }

        private fun extractRotationFromSideData(sideData: JSONArray?): Int? {
            if (sideData == null) return null
            for (i in 0 until sideData.length()) {
                val item = sideData.optJSONObject(i) ?: continue
                if (item.has("rotation")) {
                    val rot = item.optDouble("rotation", Double.NaN)
                    if (rot.isFinite()) {
                        return rot.roundToInt()
                    }
                }
            }
            return null
        }

        internal fun mapMimeToCodecName(mime: String): String {
            return when (mime.lowercase(Locale.US)) {
                "video/avc" -> "h264"
                "video/hevc" -> "hevc"
                "video/mp4v-es" -> "mpeg4"
                "video/x-vnd.on2.vp9" -> "vp9"
                "video/x-vnd.on2.vp8" -> "vp8"
                "video/av01" -> "av1"
                "audio/mp4a-latm" -> "aac"
                "audio/mpeg" -> "mp3"
                "audio/opus" -> "opus"
                "audio/vorbis" -> "vorbis"
                "audio/flac" -> "flac"
                else -> mime.substringAfter('/')
            }
        }

        internal fun mergeProbeResults(primary: VideoProbeInfo, secondary: VideoProbeInfo): VideoProbeInfo {
            val useSecondaryVideo = !primary.hasVideo && secondary.hasVideo
            val usePrimaryAudio = primary.hasAudio || !secondary.hasAudio
            return VideoProbeInfo(
                durationMs = primary.durationMs.takeIf { it > 0L } ?: secondary.durationMs,
                hasVideo = primary.hasVideo || secondary.hasVideo,
                videoCodec = if (useSecondaryVideo) secondary.videoCodec else (primary.videoCodec ?: secondary.videoCodec),
                width = if (useSecondaryVideo) secondary.width else (primary.width.takeIf { it > 0 } ?: secondary.width),
                height = if (useSecondaryVideo) secondary.height else (primary.height.takeIf { it > 0 } ?: secondary.height),
                rotationDegrees = if (useSecondaryVideo) {
                    secondary.rotationDegrees
                } else {
                    primary.rotationDegrees.takeIf { it != 0 } ?: secondary.rotationDegrees
                },
                hasAudio = primary.hasAudio || secondary.hasAudio,
                audioCodec = if (usePrimaryAudio) (primary.audioCodec ?: secondary.audioCodec) else secondary.audioCodec,
                hasSubtitleStream = primary.hasSubtitleStream || secondary.hasSubtitleStream,
                bitrateBps = primary.bitrateBps.takeIf { it > 0L } ?: secondary.bitrateBps
            )
        }
    }
}

class FFmpegProcessor(
    private val context: Context,
    private val backend: FFmpegBackend = FFmpegKitBackend(),
    private val availableBytesProvider: (File) -> Long = { dir ->
        val stat = StatFs(dir.absolutePath)
        stat.availableBytes
    }
) {
    companion object {
        private const val TAG = "FFmpegProcessor"
        private const val MIN_REQUIRED_FREE_BYTES = 24L * 1024L * 1024L
        private const val DEFAULT_VIDEO_BITRATE = "3000k"
    }

    fun cancelActiveProcessing() {
        backend.cancelActiveSession()
    }

    private fun resolveStorageCheckDir(workDir: File): File {
        if (workDir.exists()) return workDir
        workDir.parentFile?.takeIf { it.path.isNotBlank() && it.exists() }?.let { return it }
        listOfNotNull(
            runCatching { context.filesDir }.getOrNull(),
            runCatching { context.cacheDir }.getOrNull(),
            File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        ).firstOrNull { it.path.isNotBlank() && it.exists() }?.let { return it }
        return File(System.getProperty("java.io.tmpdir") ?: "/tmp")
    }

    fun checkStorageAvailable(workDir: File, inputFileSize: Long, outputType: SubtitleOutputType) {
        val targetDir = resolveStorageCheckDir(workDir)
        val available = runCatching { availableBytesProvider(targetDir) }.getOrNull() ?: return
        val multiplier = if (outputType == SubtitleOutputType.HARD_SUBTITLE) 2.2 else 1.5
        val required = max(MIN_REQUIRED_FREE_BYTES, (inputFileSize * multiplier).toLong())
        if (available < required) {
            val needMb = (required / (1024 * 1024)).coerceAtLeast(1L)
            val freeMb = (available / (1024 * 1024)).coerceAtLeast(0L)
            throw FFmpegProcessingException(
                "STORAGE_FULL",
                "Penyimpanan tidak mencukupi untuk memproses video (tersedia ${freeMb} MB, dibutuhkan minimal ${needMb} MB)."
            )
        }
    }

    suspend fun probeVideo(videoFile: File): VideoProbeInfo = withContext(Dispatchers.IO) {
        val canonical = videoFile.canonicalFile
        val magicHex = readFileMagicHex(canonical)
        InstaFlowLog.i(
            TAG,
            "Probing video input: path=${canonical.absolutePath} exists=${canonical.exists()} " +
                "isFile=${canonical.isFile} canRead=${canonical.canRead()} size=${canonical.length()} magic=$magicHex"
        )
        if (!canonical.exists() || !canonical.isFile || !canonical.canRead() || canonical.length() <= 0L) {
            throw FFmpegProcessingException(
                "INVALID_SOURCE_VIDEO",
                "File video sumber tidak valid atau tidak dapat dibaca (${canonical.absolutePath})."
            )
        }
        val probed = backend.probeMedia(canonical.absolutePath)
            ?: throw FFmpegProcessingException("PROBE_FAILED", "Gagal membaca metadata stream video dengan FFprobe.")
        InstaFlowLog.i(
            TAG,
            "Probe outcome for ${canonical.name}: hasVideo=${probed.hasVideo} videoCodec=${probed.videoCodec} " +
                "res=${probed.width}x${probed.height} rot=${probed.rotationDegrees} hasAudio=${probed.hasAudio} " +
                "audioCodec=${probed.audioCodec} durationMs=${probed.durationMs} bitrateBps=${probed.bitrateBps}"
        )
        if (!probed.hasVideo) {
            throw FFmpegProcessingException(
                "NO_VIDEO_STREAM",
                "File media tidak memiliki trek video yang valid untuk diproses."
            )
        }
        probed
    }

    private fun readFileMagicHex(file: File): String {
        if (!file.isFile || !file.canRead() || file.length() <= 0L) return "unavailable"
        return runCatching {
            val buf = ByteArray(12)
            val read = FileInputStream(file).use { it.read(buf) }
            if (read <= 0) "empty" else buf.take(read).joinToString(" ") { String.format(Locale.US, "%02X", it) }
        }.getOrDefault("unreadable")
    }

    suspend fun processVideoWithSubtitle(
        inputVideoFile: File,
        subtitleSrtFile: File,
        subtitleAssFile: File,
        outputVideoFile: File,
        outputType: SubtitleOutputType,
        languageCode: String,
        probeInfo: VideoProbeInfo,
        cancellationFlag: AtomicBoolean,
        onProgressPercent: suspend (Int) -> Unit
    ): FFmpegProcessOutput = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        if (cancellationFlag.get()) throw CancellationException("Pemrosesan video FFmpeg dibatalkan")
        if (!outputType.producesVideo) {
            throw FFmpegProcessingException("INVALID_OUTPUT_TYPE", "Mode SUBTITLE_ONLY tidak memerlukan FFmpeg.")
        }

        val canonicalInput = inputVideoFile.canonicalFile
        if (!canonicalInput.exists() || !canonicalInput.isFile || !canonicalInput.canRead() || canonicalInput.length() <= 0L) {
            throw FFmpegProcessingException(
                "INVALID_SOURCE_VIDEO",
                "File video input FFmpeg tidak ditemukan atau kosong (${canonicalInput.absolutePath})."
            )
        }
        val canonicalSrt = subtitleSrtFile.canonicalFile
        val canonicalAss = subtitleAssFile.canonicalFile
        if (outputType == SubtitleOutputType.SOFT_SUBTITLE) {
            if (!canonicalSrt.exists() || !canonicalSrt.isFile || !canonicalSrt.canRead() || canonicalSrt.length() <= 0L) {
                throw FFmpegProcessingException(
                    "INVALID_SUBTITLE_FILE",
                    "File subtitle SRT untuk soft-mux tidak ditemukan atau kosong (${canonicalSrt.absolutePath})."
                )
            }
        } else if (outputType == SubtitleOutputType.HARD_SUBTITLE) {
            if (!canonicalAss.exists() || !canonicalAss.isFile || !canonicalAss.canRead() || canonicalAss.length() <= 0L) {
                throw FFmpegProcessingException(
                    "INVALID_SUBTITLE_FILE",
                    "File subtitle ASS untuk burn-in tidak ditemukan atau kosong (${canonicalAss.absolutePath})."
                )
            }
        }

        val canonicalOut = outputVideoFile.canonicalFile
        val workDir = canonicalOut.parentFile ?: resolveStorageCheckDir(canonicalInput)
        if (!workDir.exists() && !workDir.mkdirs() && !workDir.isDirectory) {
            throw FFmpegProcessingException(
                "WORKSPACE_ERROR",
                "Direktori kerja FFmpeg tidak dapat dibuat (${workDir.absolutePath})."
            )
        }
        checkStorageAvailable(workDir, canonicalInput.length(), outputType)

        if (outputType == SubtitleOutputType.HARD_SUBTITLE) {
            backend.ensureFontConfig(context)
        }

        var lastEmittedPct = -1
        val emitProgress: suspend (Int) -> Unit = { pct ->
            val clamped = pct.coerceIn(0, 100)
            if (clamped > lastEmittedPct) {
                lastEmittedPct = clamped
                onProgressPercent(clamped)
            }
        }
        emitProgress(0)

        val isoLang = toIso639Part2(languageCode)
        val plans = buildCommandPlans(
            inputVideoFile = canonicalInput,
            subtitleSrtFile = canonicalSrt,
            subtitleAssFile = canonicalAss,
            outputVideoFile = canonicalOut,
            outputType = outputType,
            isoLanguage = isoLang,
            probeInfo = probeInfo
        )

        var lastFailureLogs = ""
        var succeededEncoder: String? = null

        for (plan in plans) {
            coroutineContext.ensureActive()
            if (cancellationFlag.get()) throw CancellationException("Pemrosesan video FFmpeg dibatalkan")

            if (!workDir.exists() && !workDir.mkdirs() && !workDir.isDirectory) {
                throw FFmpegProcessingException(
                    "WORKSPACE_ERROR",
                    "Direktori output FFmpeg hilang sebelum eksekusi (${workDir.absolutePath})."
                )
            }
            if (canonicalOut.exists()) {
                canonicalOut.delete()
            }

            val planStartMs = System.currentTimeMillis()
            InstaFlowLog.i(
                TAG,
                "Starting FFmpeg [${plan.label}] mode=${outputType.id} audio=${probeInfo.hasAudio} " +
                    "input=${canonicalInput.absolutePath} inputSize=${canonicalInput.length()} output=${canonicalOut.absolutePath} " +
                    "cmd=${plan.args.joinToString(" ")}"
            )
            val execResult = coroutineScope {
                val progressChannel = Channel<Int>(Channel.CONFLATED)
                val progressJob = launch {
                    for (pct in progressChannel) {
                        emitProgress(pct)
                    }
                }
                try {
                    backend.executeArguments(
                        args = plan.args,
                        durationMs = probeInfo.durationMs,
                        onProgressPercent = { rawPct ->
                            progressChannel.trySend(rawPct.coerceIn(0, 99))
                        }
                    )
                } finally {
                    progressChannel.close()
                    progressJob.join()
                }
            }

            if (cancellationFlag.get() || execResult.cancelled) {
                runCatching { canonicalOut.delete() }
                throw CancellationException("Pemrosesan video FFmpeg dibatalkan")
            }

            val planElapsedMs = System.currentTimeMillis() - planStartMs
            if (execResult.success && canonicalOut.exists() && canonicalOut.isFile && canonicalOut.canRead() && canonicalOut.length() > 0L) {
                InstaFlowLog.i(
                    TAG,
                    "FFmpeg [${plan.label}] succeeded rc=${execResult.returnCode} outSize=${canonicalOut.length()} elapsedMs=$planElapsedMs"
                )
                succeededEncoder = plan.label
                break
            }

            lastFailureLogs = execResult.logsTail
            runCatching { canonicalOut.delete() }

            if (isStorageFullError(lastFailureLogs)) {
                throw FFmpegProcessingException(
                    "STORAGE_FULL",
                    "Penyimpanan perangkat penuh saat menulis video hasil subtitle."
                )
            }

            InstaFlowLog.w(
                TAG,
                "FFmpeg plan [${plan.label}] failed (rc=${execResult.returnCode}, elapsedMs=$planElapsedMs, " +
                    "outExists=${canonicalOut.exists()}, outSize=${canonicalOut.length()}), stderr=${lastFailureLogs.takeLast(1200)}"
            )
        }

        if (succeededEncoder == null || !canonicalOut.isFile || canonicalOut.length() <= 0L) {
            val detail = extractReadableError(lastFailureLogs)
            throw FFmpegProcessingException(
                "FFMPEG_FAILED",
                "FFmpeg gagal memproses video subtitle: $detail"
            )
        }

        emitProgress(100)
        FFmpegProcessOutput(
            outputFile = canonicalOut,
            outputType = outputType,
            encoderUsed = succeededEncoder,
            audioPreserved = probeInfo.hasAudio,
            validatedDurationMs = probeInfo.durationMs,
            outputSizeBytes = canonicalOut.length()
        )
    }

    fun validateProcessedOutput(
        outputVideoFile: File,
        expectedOutputType: SubtitleOutputType,
        expectedHasAudio: Boolean,
        expectedMinDurationMs: Long
    ): VideoProbeInfo {
        val canonicalOut = outputVideoFile.canonicalFile
        if (!canonicalOut.exists() || !canonicalOut.isFile || !canonicalOut.canRead() || canonicalOut.length() <= 0L) {
            throw FFmpegProcessingException(
                "OUTPUT_VALIDATION_FAILED",
                "File video hasil subtitle kosong atau tidak terbentuk (${canonicalOut.absolutePath})."
            )
        }
        val probed = backend.probeMedia(canonicalOut.absolutePath)
            ?: throw FFmpegProcessingException(
                "OUTPUT_VALIDATION_FAILED",
                "File video hasil tidak dapat diverifikasi oleh FFprobe."
            )
        if (!probed.hasVideo) {
            throw FFmpegProcessingException(
                "OUTPUT_VALIDATION_FAILED",
                "Stream video tidak ditemukan pada file output."
            )
        }
        if (expectedHasAudio && !probed.hasAudio) {
            throw FFmpegProcessingException(
                "AUDIO_LOST_IN_OUTPUT",
                "Trek audio asli hilang pada hasil pemrosesan video."
            )
        }
        if (expectedMinDurationMs > 2_000L && probed.durationMs <= 0L) {
            throw FFmpegProcessingException(
                "OUTPUT_VALIDATION_FAILED",
                "Durasi video output tidak valid."
            )
        }
        if (expectedOutputType == SubtitleOutputType.SOFT_SUBTITLE && !probed.hasSubtitleStream) {
            InstaFlowLog.w(TAG, "FFprobe did not detect mov_text subtitle stream flag explicitly; container still muxed")
        }
        return probed
    }

    internal data class CommandPlan(
        val label: String,
        val args: Array<String>
    )

    internal fun buildCommandPlans(
        inputVideoFile: File,
        subtitleSrtFile: File,
        subtitleAssFile: File,
        outputVideoFile: File,
        outputType: SubtitleOutputType,
        isoLanguage: String,
        probeInfo: VideoProbeInfo
    ): List<CommandPlan> {
        return when (outputType) {
            SubtitleOutputType.SOFT_SUBTITLE -> buildSoftSubtitlePlans(
                inputVideoFile = inputVideoFile,
                subtitleSrtFile = subtitleSrtFile,
                outputVideoFile = outputVideoFile,
                isoLanguage = isoLanguage,
                probeInfo = probeInfo
            )
            SubtitleOutputType.HARD_SUBTITLE -> buildHardSubtitlePlans(
                inputVideoFile = inputVideoFile,
                subtitleAssFile = subtitleAssFile,
                outputVideoFile = outputVideoFile,
                probeInfo = probeInfo
            )
            SubtitleOutputType.SUBTITLE_ONLY -> emptyList()
        }
    }

    private fun buildSoftSubtitlePlans(
        inputVideoFile: File,
        subtitleSrtFile: File,
        outputVideoFile: File,
        isoLanguage: String,
        probeInfo: VideoProbeInfo
    ): List<CommandPlan> {
        val audioLower = probeInfo.audioCodec?.lowercase(Locale.US).orEmpty()
        val copyCompatibleAudio = audioLower in setOf("aac", "mp3", "alac") || audioLower.startsWith("mp4a")
        val fastCopyArgs = buildList {
            add("-y")
            add("-i"); add(inputVideoFile.absolutePath)
            add("-sub_charenc"); add("UTF-8")
            add("-f"); add("srt")
            add("-i"); add(subtitleSrtFile.absolutePath)
            add("-map"); add("0:v:0")
            if (probeInfo.hasAudio) {
                add("-map"); add("0:a:0")
            }
            add("-map"); add("1:0")
            add("-c:v"); add("copy")
            if (probeInfo.hasAudio) {
                if (copyCompatibleAudio) {
                    add("-c:a"); add("copy")
                } else {
                    add("-c:a"); add("aac")
                    add("-b:a"); add("128k")
                }
            }
            add("-c:s"); add("mov_text")
            add("-metadata:s:s:0"); add("language=$isoLanguage")
            add("-metadata:s:s:0"); add("handler_name=InstaFlow AI Subtitle")
            add("-disposition:s:0"); add("default")
            add("-movflags"); add("+faststart")
            add(outputVideoFile.absolutePath)
        }.toTypedArray()

        val needsEvenScale = (probeInfo.displayWidth > 0 && probeInfo.displayWidth % 2 != 0) ||
            (probeInfo.displayHeight > 0 && probeInfo.displayHeight % 2 != 0)

        val reencodeAacFallback = buildList {
            add("-y")
            add("-i"); add(inputVideoFile.absolutePath)
            add("-sub_charenc"); add("UTF-8")
            add("-f"); add("srt")
            add("-i"); add(subtitleSrtFile.absolutePath)
            if (needsEvenScale) {
                add("-vf"); add("scale=trunc(iw/2)*2:trunc(ih/2)*2")
            }
            add("-map"); add("0:v:0")
            if (probeInfo.hasAudio) {
                add("-map"); add("0:a:0")
            }
            add("-map"); add("1:0")
            add("-c:v"); add("libopenh264")
            add("-b:v"); add(resolveVideoBitrate(probeInfo))
            add("-pix_fmt"); add("yuv420p")
            if (probeInfo.hasAudio) {
                add("-c:a"); add("aac")
                add("-b:a"); add("128k")
            }
            add("-c:s"); add("mov_text")
            add("-metadata:s:s:0"); add("language=$isoLanguage")
            add("-disposition:s:0"); add("default")
            add("-movflags"); add("+faststart")
            add(outputVideoFile.absolutePath)
        }.toTypedArray()

        return listOf(
            CommandPlan("mov_text_stream_copy", fastCopyArgs),
            CommandPlan("mov_text_libopenh264_fallback", reencodeAacFallback)
        )
    }

    private fun buildHardSubtitlePlans(
        inputVideoFile: File,
        subtitleAssFile: File,
        outputVideoFile: File,
        probeInfo: VideoProbeInfo
    ): List<CommandPlan> {
        val escapedAssPath = escapeLibAvFilterPath(subtitleAssFile.absolutePath)
        val needsEvenScale = (probeInfo.displayWidth > 0 && probeInfo.displayWidth % 2 != 0) ||
            (probeInfo.displayHeight > 0 && probeInfo.displayHeight % 2 != 0)
        val filterArg = if (needsEvenScale) {
            "ass=$escapedAssPath,scale=trunc(iw/2)*2:trunc(ih/2)*2"
        } else {
            "ass=$escapedAssPath"
        }
        val bitrate = resolveVideoBitrate(probeInfo)
        val hardAudioLower = probeInfo.audioCodec?.lowercase(Locale.US).orEmpty()
        val copyAudio = hardAudioLower == "aac" || hardAudioLower.startsWith("mp4a")

        fun createPlanArgs(videoEncoder: String): Array<String> = buildList {
            add("-y")
            add("-i"); add(inputVideoFile.absolutePath)
            add("-vf"); add(filterArg)
            add("-map"); add("0:v:0")
            if (probeInfo.hasAudio) {
                add("-map"); add("0:a:0")
            }
            add("-c:v"); add(videoEncoder)
            add("-b:v"); add(bitrate)
            add("-pix_fmt"); add("yuv420p")
            if (probeInfo.hasAudio) {
                if (copyAudio) {
                    add("-c:a"); add("copy")
                } else {
                    add("-c:a"); add("aac")
                    add("-b:a"); add("128k")
                }
            } else {
                add("-an")
            }
            add("-movflags"); add("+faststart")
            add(outputVideoFile.absolutePath)
        }.toTypedArray()

        return listOf(
            CommandPlan("h264_mediacodec", createPlanArgs("h264_mediacodec")),
            CommandPlan("libopenh264", createPlanArgs("libopenh264"))
        )
    }

    internal fun resolveVideoBitrate(probeInfo: VideoProbeInfo): String {
        val kbps = (probeInfo.bitrateBps / 1000L)
        return when {
            kbps in 600L..12_000L -> "${kbps}k"
            probeInfo.displayHeight >= 1080 || probeInfo.displayWidth >= 1080 -> "4000k"
            probeInfo.displayHeight >= 720 || probeInfo.displayWidth >= 720 -> "2500k"
            else -> DEFAULT_VIDEO_BITRATE
        }
    }

    internal fun escapeLibAvFilterPath(rawPath: String): String {
        return rawPath
            .replace("\\", "\\\\")
            .replace(":", "\\:")
            .replace("'", "\\'")
            .replace(",", "\\,")
            .replace("[", "\\[")
            .replace("]", "\\]")
            .replace(";", "\\;")
    }

    internal fun toIso639Part2(code: String?): String {
        return when (code?.lowercase(Locale.US)?.trim()) {
            "id", "ind" -> "ind"
            "en", "eng" -> "eng"
            else -> "und"
        }
    }

    internal fun isStorageFullError(logs: String): Boolean {
        val lower = logs.lowercase(Locale.US)
        return lower.contains("no space left on device") ||
            lower.contains("enospc") ||
            lower.contains("disk full")
    }

    internal fun extractReadableError(logs: String): String {
        val lines = logs.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        val prioritized = lines.lastOrNull { line ->
            val l = line.lowercase(Locale.US)
            l.contains("error") || l.contains("invalid") || l.contains("unable") || l.contains("failed")
        } ?: lines.lastOrNull()
        return prioritized?.take(220) ?: "Terjadi kesalahan saat menjalankan encoder FFmpeg."
    }
}
