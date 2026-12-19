package com.instaflow.hasyim56.capacitor.hasyim56

import android.content.Context
import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.validator.YouTubeUrlValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class DownloadStallTimeoutException(message: String) : CancellationException(message)

data class Hasyim56LocalDownloadOutput(
    val file: File,
    val fileName: String,
    val container: String,
    val sizeBytes: Long,
    val platform: MediaPlatform = MediaPlatform.INSTAGRAM,
    val targetFolder: String? = null
)

class Hasyim56LocalMediaEngine(
    private val appContext: Context,
    private val pythonBridge: Hasyim56PythonBridge = Hasyim56ChaquopyRuntime,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val streamMuxer: Hasyim56StreamMuxer = Hasyim56StreamMuxer(appContext)
) {
    companion object {
        const val DEFAULT_STALL_TIMEOUT_MS = 180_000L
        const val MERGING_STALL_TIMEOUT_MS = 300_000L
        const val MAX_TOTAL_DOWNLOAD_TIMEOUT_MS = 3_600_000L

        private val threadSeq = AtomicInteger(1)
        private val pythonExecutor: ExecutorService = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "hasyim56-py-${threadSeq.getAndIncrement()}").apply {
                isDaemon = true
            }
        }

        internal suspend fun <T> withActivityWatchdog(
            stallTimeoutMsProvider: () -> Long,
            maxTotalTimeoutMs: Long,
            pollIntervalMs: Long = 1_000L,
            clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
            lastActivityAtMs: AtomicLong,
            block: suspend () -> T
        ): T = coroutineScope {
            val startedAt = clockMs()
            lastActivityAtMs.set(startedAt)
            val work = async { block() }
            val watchdog = launch {
                while (work.isActive) {
                    delay(pollIntervalMs.coerceAtLeast(10L))
                    if (!work.isActive) break
                    val now = clockMs()
                    val stallMs = stallTimeoutMsProvider().coerceAtLeast(10L)
                    val idleMs = now - lastActivityAtMs.get()
                    val elapsedMs = now - startedAt
                    if (idleMs >= stallMs) {
                        val idleSec = (stallMs / 1000L).coerceAtLeast(1L)
                        work.cancel(
                            DownloadStallTimeoutException(
                                "Embedded download stalled with no progress for ${idleSec}s"
                            )
                        )
                        break
                    }
                    if (elapsedMs >= maxTotalTimeoutMs.coerceAtLeast(stallMs)) {
                        val maxMin = (maxTotalTimeoutMs / 60_000L).coerceAtLeast(1L)
                        work.cancel(
                            DownloadStallTimeoutException(
                                "Embedded download exceeded maximum allowed duration (${maxMin}m)"
                            )
                        )
                        break
                    }
                }
            }
            try {
                work.await()
            } finally {
                watchdog.cancel()
            }
        }
    }

    private suspend fun <T> runCancellablePythonCall(
        jobId: String? = null,
        block: () -> T
    ): T = suspendCancellableCoroutine { cont ->
        val future = pythonExecutor.submit {
            try {
                val res = block()
                if (cont.isActive) {
                    cont.resume(res)
                }
            } catch (t: Throwable) {
                if (cont.isActive) {
                    cont.resumeWithException(t)
                }
            }
        }
        cont.invokeOnCancellation {
            if (!jobId.isNullOrBlank()) {
                cancelJob(jobId)
            }
            future.cancel(true)
        }
    }

    suspend fun inspectMedia(
        normalizedUrl: String,
        timeoutMs: Long = 45_000L
    ): AppResult<MediaMetadata> = withContext(ioDispatcher) {
        try {
            withTimeout(timeoutMs.coerceIn(10_000L, 120_000L)) {
                val rawJson = runCancellablePythonCall {
                    val started = pythonBridge.ensureStarted(appContext)
                    if (!started) {
                        return@runCancellablePythonCall """{"ok":false,"errorCode":"PYTHON_INIT_FAILED","message":"Embedded Python runtime failed to initialize on device.","retryable":true}"""
                    }
                    val workDir = Hasyim56ChaquopyRuntime.resolveWorkDir(appContext).absolutePath
                    val ffmpegPath = Hasyim56ChaquopyRuntime.resolveOptionalFfmpegPath(appContext)
                    pythonBridge.callEngine(
                        "inspect_media_hasyim56",
                        normalizedUrl,
                        workDir,
                        ffmpegPath,
                        streamMuxer.isAvailable
                    )
                }
                parseInspectResult(rawJson)
            }
        } catch (ce: CancellationException) {
            if (ce is TimeoutCancellationException) {
                AppResult.Error(
                    code = "TIMEOUT",
                    message = "Embedded yt-dlp inspection timed out after ${timeoutMs / 1000}s. Check network connectivity or retry.",
                    retryable = true
                )
            } else {
                throw ce
            }
        } catch (t: Throwable) {
            AppResult.Error(
                code = "INTERNAL_ERROR",
                message = t.message ?: "Embedded yt-dlp metadata inspection error",
                retryable = true
            )
        }
    }

    suspend fun downloadMedia(
        jobId: String,
        normalizedUrl: String,
        formatId: String,
        timeoutMs: Long = DEFAULT_STALL_TIMEOUT_MS,
        onProgress: (progress: Int, bytesDownloaded: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _, _ -> }
    ): Result<Hasyim56LocalDownloadOutput> = withContext(ioDispatcher) {
        val effectiveStallMs = timeoutMs.coerceIn(15_000L, 600_000L)
        val effectiveMaxTotalMs = maxOf(effectiveStallMs, MAX_TOTAL_DOWNLOAD_TIMEOUT_MS)
        val currentStallMs = AtomicLong(effectiveStallMs)
        val lastActivityAtMs = AtomicLong(System.nanoTime() / 1_000_000L)
        val markActivity: (String) -> Unit = { stage ->
            lastActivityAtMs.set(System.nanoTime() / 1_000_000L)
            if (stage.equals("MERGING", ignoreCase = true)) {
                currentStallMs.set(maxOf(effectiveStallMs, MERGING_STALL_TIMEOUT_MS))
            } else {
                currentStallMs.set(effectiveStallMs)
            }
        }
        try {
            withActivityWatchdog(
                stallTimeoutMsProvider = { currentStallMs.get() },
                maxTotalTimeoutMs = effectiveMaxTotalMs,
                lastActivityAtMs = lastActivityAtMs
            ) {
                val rawResult = runCancellablePythonCall(jobId = jobId) {
                    val started = pythonBridge.ensureStarted(appContext)
                    if (!started) {
                        throw IllegalStateException("PYTHON_INIT_FAILED: Embedded Python runtime failed to initialize")
                    }
                    markActivity("INITIALIZING")

                    val workDir = Hasyim56ChaquopyRuntime.resolveWorkDir(appContext).absolutePath
                    val ffmpegPath = Hasyim56ChaquopyRuntime.resolveOptionalFfmpegPath(appContext)

                    val callback = object : Hasyim56ProgressCallback {
                        override fun onProgress(payloadJson: String) {
                            runCatching {
                                val obj = JSONObject(payloadJson)
                                val stage = obj.optString("stage", "DOWNLOADING")
                                markActivity(stage)
                                onProgress(
                                    obj.optInt("progress", 0).coerceIn(0, 95),
                                    obj.optLong("bytesDownloaded", 0L),
                                    obj.optLong("totalBytes", 0L),
                                    stage
                                )
                            }
                        }
                    }

                    pythonBridge.callEngine(
                        "start_download_hasyim56",
                        jobId,
                        normalizedUrl,
                        workDir,
                        formatId,
                        ffmpegPath,
                        callback,
                        streamMuxer.isAvailable
                    )
                }
                val obj = JSONObject(rawResult)
                if (!obj.optBoolean("ok", false)) {
                    val code = obj.optString("errorCode", "INTERNAL_ERROR")
                    val msg = obj.optString("message", "Embedded yt-dlp download failed")
                    return@withActivityWatchdog Result.failure(IllegalStateException("$code: $msg"))
                }

                val defaultContainer = if (formatId.startsWith("audio_", ignoreCase = true)) "m4a" else "mp4"
                val parsedPlatform = obj.optString("platform", "").takeIf { it.isNotBlank() }?.let {
                    MediaPlatform.fromId(it)
                } ?: YouTubeUrlValidator.detectPlatform(normalizedUrl)
                val parsedFolder = obj.optString("targetFolder", "").takeIf {
                    it.isNotBlank() && it != "null"
                } ?: if (parsedPlatform == MediaPlatform.YOUTUBE) YouTubeUrlValidator.YOUTUBE_FOLDER_NAME else null

                if (obj.optBoolean("requiresMux", false)) {
                    val videoPath = obj.optString("videoFilePath", "")
                    val audioPath = obj.optString("audioFilePath", "")
                    val outputPath = obj.optString("filePath", "")
                    val videoFile = if (videoPath.isNotBlank()) File(videoPath) else null
                    val audioFile = if (audioPath.isNotBlank()) File(audioPath) else null
                    if (videoFile == null || audioFile == null || outputPath.isBlank()) {
                        runCatching { videoFile?.delete() }
                        runCatching { audioFile?.delete() }
                        return@withActivityWatchdog Result.failure(
                            IllegalStateException("INPUT_INVALID: Missing separate video/audio stream paths for merge")
                        )
                    }
                    val targetOutputFile = File(outputPath)
                    val combinedInputBytes = (videoFile.length() + audioFile.length())
                        .coerceAtLeast(obj.optLong("sizeBytes", 0L))
                    markActivity("MERGING")
                    onProgress(89, combinedInputBytes, combinedInputBytes, "MERGING")
                    val merged = try {
                        streamMuxer.mergeVideoAndAudio(
                            jobId = jobId,
                            videoFile = videoFile,
                            audioFile = audioFile,
                            outputFile = targetOutputFile,
                            cleanupInputs = true
                        ) { muxPct ->
                            markActivity("MERGING")
                            val mapped = (89 + (muxPct.coerceIn(0, 100) * 6) / 100).coerceIn(89, 95)
                            onProgress(mapped, combinedInputBytes, combinedInputBytes, "MERGING")
                        }
                    } catch (e: Hasyim56MuxException) {
                        return@withActivityWatchdog Result.failure(IllegalStateException("${e.code}: ${e.message}", e))
                    }
                    return@withActivityWatchdog Result.success(
                        Hasyim56LocalDownloadOutput(
                            file = merged.outputFile,
                            fileName = obj.optString("fileName", merged.outputFile.name),
                            container = "mp4",
                            sizeBytes = merged.sizeBytes,
                            platform = parsedPlatform,
                            targetFolder = parsedFolder
                        )
                    )
                }

                val tempFile = File(obj.getString("filePath"))
                if (!tempFile.isFile || !tempFile.canRead() || tempFile.length() <= 0L) {
                    return@withActivityWatchdog Result.failure(
                        IllegalStateException("OUTPUT_INVALID: Downloaded media file is empty or unreadable")
                    )
                }

                Result.success(
                    Hasyim56LocalDownloadOutput(
                        file = tempFile,
                        fileName = obj.optString("fileName", tempFile.name),
                        container = obj.optString("container", defaultContainer),
                        sizeBytes = obj.optLong("sizeBytes", tempFile.length()),
                        platform = parsedPlatform,
                        targetFolder = parsedFolder
                    )
                )
            }
        } catch (ce: CancellationException) {
            if (ce is DownloadStallTimeoutException) {
                cancelJob(jobId)
                Result.failure(IllegalStateException("TIMEOUT: ${ce.message}"))
            } else if (ce is TimeoutCancellationException) {
                cancelJob(jobId)
                Result.failure(IllegalStateException("TIMEOUT: Embedded download timed out after ${effectiveStallMs / 1000L}s"))
            } else {
                cancelJob(jobId)
                throw ce
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    fun cancelJob(jobId: String) {
        runCatching { streamMuxer.cancelJob(jobId) }
        runCatching {
            if (pythonBridge.isStarted) {
                pythonBridge.callEngine("cancel_job_hasyim56", jobId)
            }
        }
    }

    private fun parseInspectResult(rawJson: String): AppResult<MediaMetadata> {
        val obj = JSONObject(rawJson)
        if (!obj.optBoolean("ok", false)) {
            return AppResult.Error(
                code = obj.optString("errorCode", "INSPECT_ERROR"),
                message = obj.optString("message", "Unable to inspect media metadata"),
                retryable = obj.optBoolean("retryable", true)
            )
        }

        val mediaType = runCatching {
            MediaType.valueOf(obj.optString("mediaType", "REEL"))
        }.getOrDefault(MediaType.REEL)

        val thumbRaw = obj.optString("thumbnailUrl", "").takeIf {
            it.isNotBlank() && it != "null"
        }
        val embedRaw = obj.optString("embedUrl", "").takeIf {
            it.isNotBlank() && it != "null"
        }

        val formatsArr = obj.optJSONArray("formats") ?: JSONArray()
        val formats = buildList {
            for (i in 0 until formatsArr.length()) {
                val item = formatsArr.optJSONObject(i) ?: continue
                add(
                    MediaFormat(
                        id = item.optString("id", "hd_1080p"),
                        label = item.optString("label", "1080p Full HD MP4"),
                        container = item.optString("container", "mp4"),
                        resolution = item.optString("resolution", "1080x1920"),
                        codec = item.optString("codec", "H.264 + AAC"),
                        sizeBytes = item.optLong("sizeBytes", 0L),
                        hasAudio = item.optBoolean("hasAudio", true),
                        isAudioOnly = item.optBoolean("isAudioOnly", false),
                        sizeEstimated = item.optBoolean("sizeEstimated", false),
                        sizeSource = item.optString("sizeSource", "unknown"),
                        bitrateKbps = item.optInt("bitrateKbps", 0),
                        verifiedBitrate = item.optBoolean("verifiedBitrate", false),
                        qualityTag = item.optString("qualityTag", "")
                    )
                )
            }
        }

        val normalizedUrlOut = obj.getString("normalizedUrl")
        val parsedPlatform = obj.optString("platform", "").takeIf { it.isNotBlank() }?.let {
            MediaPlatform.fromId(it)
        } ?: YouTubeUrlValidator.detectPlatform(normalizedUrlOut)
        val parsedFolder = obj.optString("targetFolder", "").takeIf {
            it.isNotBlank() && it != "null"
        } ?: if (parsedPlatform == MediaPlatform.YOUTUBE) YouTubeUrlValidator.YOUTUBE_FOLDER_NAME else null
        val defaultHandle = if (parsedPlatform == MediaPlatform.YOUTUBE) "@youtube_creator" else "@instagram_creator"
        val defaultName = if (parsedPlatform == MediaPlatform.YOUTUBE) "YouTube Creator" else "Instagram Creator"

        return AppResult.Success(
            MediaMetadata(
                postId = obj.getString("postId"),
                normalizedUrl = normalizedUrlOut,
                mediaType = mediaType,
                authorHandle = obj.optString("authorHandle", defaultHandle),
                authorName = obj.optString("authorName", defaultName),
                caption = obj.optString("caption", ""),
                thumbnailUrl = thumbRaw,
                durationSec = obj.optDouble("durationSec", 0.0),
                publishedAt = obj.optString("publishedAt", ""),
                sourceMode = obj.optString("sourceMode", "embedded_ytdlp_chaquopy"),
                requiresAuth = obj.optBoolean("requiresAuth", false),
                formats = formats,
                embedUrl = embedRaw,
                availableMaxAudioKbps = obj.optInt("availableMaxAudioKbps", 0),
                platform = parsedPlatform,
                targetFolder = parsedFolder
            )
        )
    }
}
