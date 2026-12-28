package com.instaflow.hasyim56.capacitor.hasyim56

import android.content.Context
import com.instaflow.hasyim56.domain.validator.TikTokUrlValidator
import com.instaflow.hasyim56.domain.validator.YouTubeUrlValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class Hasyim56JobStage {
    QUEUED,
    INITIALIZING,
    VALIDATING,
    EXTRACTING,
    DOWNLOADING,
    SAVING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class Hasyim56JobSnapshot(
    val jobId: String,
    val url: String,
    val formatId: String,
    val stage: Hasyim56JobStage,
    val progress: Int,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val message: String = "",
    val outputUri: String? = null,
    val storageMode: String? = null,
    val fileName: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val pluginSignature: String = Hasyim56ChaquopyRuntime.PLUGIN_SIGNATURE,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val targetFolder: String? = null
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("pluginSignature", pluginSignature)
        put("jobId", jobId)
        put("url", url)
        put("formatId", formatId)
        put("stage", stage.name)
        put("status", stage.name)
        put("progress", progress)
        put("bytesDownloaded", bytesDownloaded)
        put("totalBytes", totalBytes)
        put("message", message)
        if (outputUri != null) put("outputUri", outputUri)
        if (storageMode != null) put("storageMode", storageMode)
        if (fileName != null) put("fileName", fileName)
        if (targetFolder != null) put("targetFolder", targetFolder)
        if (errorCode != null) put("errorCode", errorCode)
        if (errorMessage != null) put("errorMessage", errorMessage)
        put("updatedAtMs", updatedAtMs)
    }
}

interface Hasyim56EventSink {
    fun onStatus(snapshot: Hasyim56JobSnapshot)
    fun onProgress(snapshot: Hasyim56JobSnapshot)
    fun onStage(snapshot: Hasyim56JobSnapshot)
    fun onResult(snapshot: Hasyim56JobSnapshot)
    fun onError(snapshot: Hasyim56JobSnapshot)
}

class Hasyim56YtDlpService(
    private val appContext: Context,
    private val pythonBridge: Hasyim56PythonBridge = Hasyim56ChaquopyRuntime,
    private val storageManager: Hasyim56StorageManager = Hasyim56StorageManager(appContext),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxConcurrentJobs: Int = 2,
    private val defaultTimeoutMs: Long = Hasyim56LocalMediaEngine.DEFAULT_STALL_TIMEOUT_MS,
    private val streamMuxer: Hasyim56StreamMuxer = Hasyim56StreamMuxer(appContext),
    private val maxTotalTimeoutMs: Long = Hasyim56LocalMediaEngine.MAX_TOTAL_DOWNLOAD_TIMEOUT_MS
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val jobs = ConcurrentHashMap<String, Hasyim56JobSnapshot>()
    private val activeTasks = ConcurrentHashMap<String, Job>()
    private val activeCount = AtomicInteger(0)

    private val pythonExecutor: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "hasyim56-svc-py").apply { isDaemon = true }
    }

    @Volatile
    private var eventSink: Hasyim56EventSink? = null

    fun setEventSink(sink: Hasyim56EventSink?) {
        eventSink = sink
    }

    private suspend fun <T> callCancellable(
        jobId: String? = null,
        block: () -> T
    ): T = suspendCancellableCoroutine { cont ->
        val future = pythonExecutor.submit {
            try {
                val res = block()
                if (cont.isActive) cont.resume(res)
            } catch (t: Throwable) {
                if (cont.isActive) cont.resumeWithException(t)
            }
        }
        cont.invokeOnCancellation {
            if (!jobId.isNullOrBlank()) {
                runCatching {
                    if (pythonBridge.isStarted) {
                        pythonBridge.callEngine("cancel_job_hasyim56", jobId)
                    }
                }
            }
            future.cancel(true)
        }
    }

    suspend fun initialize(): JSONObject = withContext(ioDispatcher) {
        val started = pythonBridge.ensureStarted(appContext)
        val workDir = Hasyim56ChaquopyRuntime.resolveWorkDir(appContext).absolutePath
        val ffmpegPath = Hasyim56ChaquopyRuntime.resolveOptionalFfmpegPath(appContext)
        val raw = if (started) {
            pythonBridge.callEngine("initialize_engine_hasyim56", workDir, ffmpegPath, streamMuxer.isAvailable)
        } else {
            JSONObject().apply {
                put("ok", false)
                put("initialized", false)
                put("pluginSignature", Hasyim56ChaquopyRuntime.PLUGIN_SIGNATURE)
            }.toString()
        }
        JSONObject(raw)
    }

    suspend fun getEngineInfo(): JSONObject = withContext(ioDispatcher) {
        pythonBridge.ensureStarted(appContext)
        val workDir = Hasyim56ChaquopyRuntime.resolveWorkDir(appContext).absolutePath
        val ffmpegPath = Hasyim56ChaquopyRuntime.resolveOptionalFfmpegPath(appContext)
        val raw = pythonBridge.callEngine("get_engine_info_hasyim56", workDir, ffmpegPath, streamMuxer.isAvailable)
        JSONObject(raw).apply {
            put("activeJobs", activeCount.get())
            put("maxConcurrentJobs", maxConcurrentJobs)
            put("safTreeConfigured", storageManager.getPersistedTreeUri() != null)
        }
    }

    suspend fun validateEnvironment(): JSONObject = withContext(ioDispatcher) {
        pythonBridge.ensureStarted(appContext)
        val workDir = Hasyim56ChaquopyRuntime.resolveWorkDir(appContext).absolutePath
        val ffmpegPath = Hasyim56ChaquopyRuntime.resolveOptionalFfmpegPath(appContext)
        val raw = pythonBridge.callEngine("validate_environment_hasyim56", workDir, ffmpegPath, streamMuxer.isAvailable)
        JSONObject(raw).apply {
            put("safTreeUri", storageManager.getPersistedTreeUri()?.toString() ?: JSONObject.NULL)
            put("pluginClass", "Hasyim56YtDlpPlugin")
        }
    }

    suspend fun inspectMedia(url: String, timeoutMs: Long = 45_000L): JSONObject = withContext(ioDispatcher) {
        val effectiveTimeoutMs = timeoutMs.coerceIn(10_000L, 120_000L)
        val inspectJobId = "insp_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val pythonTimeoutSec = ((effectiveTimeoutMs - 1_000L).coerceAtLeast(5_000L) / 1000.0).coerceAtMost(35.0)
        try {
            withTimeout(effectiveTimeoutMs) {
                val raw = callCancellable(jobId = inspectJobId) {
                    pythonBridge.ensureStarted(appContext)
                    val workDir = Hasyim56ChaquopyRuntime.resolveWorkDir(appContext).absolutePath
                    val ffmpegPath = Hasyim56ChaquopyRuntime.resolveOptionalFfmpegPath(appContext)
                    pythonBridge.callEngine(
                        "inspect_media_hasyim56",
                        url,
                        workDir,
                        ffmpegPath,
                        streamMuxer.isAvailable,
                        inspectJobId,
                        pythonTimeoutSec
                    )
                }
                JSONObject(raw)
            }
        } catch (ce: CancellationException) {
            runCatching {
                if (pythonBridge.isStarted) {
                    pythonBridge.callEngine("cancel_job_hasyim56", inspectJobId)
                }
            }
            if (ce is TimeoutCancellationException) {
                JSONObject().apply {
                    put("ok", false)
                    put("pluginSignature", Hasyim56ChaquopyRuntime.PLUGIN_SIGNATURE)
                    put("errorCode", "TIMEOUT")
                    put("message", "Embedded yt-dlp inspection timed out after ${effectiveTimeoutMs / 1000}s.")
                    put("retryable", true)
                    put("stage", "INSPECTING")
                }
            } else {
                throw ce
            }
        }
    }

    fun startProcessing(
        url: String,
        formatId: String = "hd_1080p",
        timeoutMs: Long = defaultTimeoutMs,
        requestedJobId: String? = null
    ): Result<Hasyim56JobSnapshot> {
        if (url.isBlank()) {
            return Result.failure(IllegalArgumentException("URL is required"))
        }
        while (true) {
            val current = activeCount.get()
            if (current >= maxConcurrentJobs) {
                return Result.failure(IllegalStateException("CONCURRENCY_LIMIT: Maximum $maxConcurrentJobs concurrent jobs active"))
            }
            if (activeCount.compareAndSet(current, current + 1)) {
                break
            }
        }

        val jobId = requestedJobId?.takeIf { it.isNotBlank() } ?: "h56_${UUID.randomUUID().toString().take(12)}"
        val queued = Hasyim56JobSnapshot(
            jobId = jobId,
            url = url.trim(),
            formatId = formatId,
            stage = Hasyim56JobStage.QUEUED,
            progress = 0,
            message = "Queued in hasyim56 native executor"
        )
        jobs[jobId] = queued
        emitStageAndStatus(queued)

        val effectiveStallMs = timeoutMs.coerceIn(10_000L, 600_000L)
        val effectiveMaxTotalMs = maxOf(effectiveStallMs, maxTotalTimeoutMs)
        val currentStallMs = AtomicLong(effectiveStallMs)
        val lastActivityAtMs = AtomicLong(System.nanoTime() / 1_000_000L)
        val markActivity: (Boolean) -> Unit = { isMerging ->
            lastActivityAtMs.set(System.nanoTime() / 1_000_000L)
            currentStallMs.set(
                if (isMerging) maxOf(effectiveStallMs, Hasyim56LocalMediaEngine.MERGING_STALL_TIMEOUT_MS)
                else effectiveStallMs
            )
        }

        val task = try {
            scope.launch {
                try {
                    Hasyim56LocalMediaEngine.withActivityWatchdog(
                        stallTimeoutMsProvider = { currentStallMs.get() },
                        maxTotalTimeoutMs = effectiveMaxTotalMs,
                        lastActivityAtMs = lastActivityAtMs
                    ) {
                        runJobPipeline(jobId, url.trim(), formatId, markActivity)
                    }
                } catch (ste: DownloadStallTimeoutException) {
                    runCatching { streamMuxer.cancelJob(jobId) }
                    runCatching { pythonBridge.callEngine("cancel_job_hasyim56", jobId) }
                    val failed = updateJob(jobId) {
                        copy(
                            stage = Hasyim56JobStage.FAILED,
                            errorCode = "TIMEOUT",
                            errorMessage = ste.message ?: "Processing stalled with no progress",
                            message = "Processing timed out"
                        )
                    }
                    eventSink?.onStatus(failed)
                    eventSink?.onError(failed)
                } catch (_: TimeoutCancellationException) {
                    runCatching { streamMuxer.cancelJob(jobId) }
                    runCatching { pythonBridge.callEngine("cancel_job_hasyim56", jobId) }
                    val failed = updateJob(jobId) {
                        copy(
                            stage = Hasyim56JobStage.FAILED,
                            errorCode = "TIMEOUT",
                            errorMessage = "Processing timed out after ${effectiveStallMs}ms",
                            message = "Processing timed out"
                        )
                    }
                    eventSink?.onStatus(failed)
                    eventSink?.onError(failed)
                } catch (_: CancellationException) {
                    val cancelled = updateJob(jobId) {
                        copy(
                            stage = Hasyim56JobStage.CANCELLED,
                            errorCode = "CANCELLED",
                            errorMessage = "Processing cancelled",
                            message = "Cancelled"
                        )
                    }
                    eventSink?.onStatus(cancelled)
                } catch (t: Throwable) {
                    val failed = updateJob(jobId) {
                        copy(
                            stage = Hasyim56JobStage.FAILED,
                            errorCode = "INTERNAL_ERROR",
                            errorMessage = t.message ?: "Unexpected native processing error",
                            message = t.message ?: "Failed"
                        )
                    }
                    eventSink?.onStatus(failed)
                    eventSink?.onError(failed)
                } finally {
                    activeTasks.remove(jobId)
                    activeCount.decrementAndGet()
                }
            }
        } catch (t: Throwable) {
            activeCount.decrementAndGet()
            throw t
        }
        activeTasks[jobId] = task
        return Result.success(queued)
    }

    private suspend fun runJobPipeline(
        jobId: String,
        url: String,
        formatId: String,
        markActivity: (isMerging: Boolean) -> Unit
    ) {
        markActivity(false)
        val initSnap = updateJob(jobId) {
            copy(stage = Hasyim56JobStage.INITIALIZING, progress = 2, message = "Starting embedded Python runtime")
        }
        emitStageAndStatus(initSnap)

        pythonBridge.ensureStarted(appContext)
        markActivity(false)
        val workDir = Hasyim56ChaquopyRuntime.resolveWorkDir(appContext).absolutePath
        val ffmpegPath = Hasyim56ChaquopyRuntime.resolveOptionalFfmpegPath(appContext)

        val callback = object : Hasyim56ProgressCallback {
            override fun onProgress(payloadJson: String) {
                runCatching {
                    val obj = JSONObject(payloadJson)
                    val stageStr = obj.optString("stage", "DOWNLOADING")
                    markActivity(stageStr.equals("MERGING", ignoreCase = true))
                    val mappedStage = when (stageStr.uppercase()) {
                        "INITIALIZING" -> Hasyim56JobStage.INITIALIZING
                        "VALIDATING" -> Hasyim56JobStage.VALIDATING
                        "EXTRACTING", "PROCESSING" -> Hasyim56JobStage.EXTRACTING
                        "FINISHED_DOWNLOAD" -> Hasyim56JobStage.SAVING
                        else -> Hasyim56JobStage.DOWNLOADING
                    }
                    val pct = obj.optInt("progress", 0).coerceIn(0, 95)
                    val dl = obj.optLong("bytesDownloaded", 0L)
                    val total = obj.optLong("totalBytes", 0L)
                    val msg = if (stageStr.equals("MERGING", ignoreCase = true)) {
                        obj.optString("message", "").ifBlank { "Merging video and audio streams..." }
                    } else {
                        obj.optString("message", stageStr)
                    }

                    val snap = updateJob(jobId) {
                        copy(
                            stage = mappedStage,
                            progress = pct,
                            bytesDownloaded = if (dl > 0) dl else bytesDownloaded,
                            totalBytes = if (total > 0) total else totalBytes,
                            message = msg
                        )
                    }
                    eventSink?.onStage(snap)
                    eventSink?.onProgress(snap)
                }
            }
        }

        val rawResult = callCancellable(jobId = jobId) {
            pythonBridge.callEngine(
                "start_download_hasyim56",
                jobId,
                url,
                workDir,
                formatId,
                ffmpegPath,
                callback,
                streamMuxer.isAvailable
            )
        }
        val resultObj = JSONObject(rawResult)
        if (!resultObj.optBoolean("ok", false)) {
            val code = resultObj.optString("errorCode", "INTERNAL_ERROR")
            val msg = resultObj.optString("message", "yt-dlp failed")
            val nextStage = if (code == "CANCELLED") Hasyim56JobStage.CANCELLED else Hasyim56JobStage.FAILED
            val snap = updateJob(jobId) {
                copy(
                    stage = nextStage,
                    errorCode = code,
                    errorMessage = msg,
                    message = msg
                )
            }
            eventSink?.onStatus(snap)
            if (nextStage == Hasyim56JobStage.FAILED) {
                eventSink?.onError(snap)
            }
            return
        }

        val requiresMux = resultObj.optBoolean("requiresMux", false)
        val tempFile: File
        val container: String
        if (requiresMux) {
            val videoPath = resultObj.optString("videoFilePath", "")
            val audioPath = resultObj.optString("audioFilePath", "")
            val outputPath = resultObj.optString("filePath", "")
            val videoFile = if (videoPath.isNotBlank()) File(videoPath) else null
            val audioFile = if (audioPath.isNotBlank()) File(audioPath) else null
            if (videoFile == null || audioFile == null || outputPath.isBlank()) {
                runCatching { videoFile?.delete() }
                runCatching { audioFile?.delete() }
                val failed = updateJob(jobId) {
                    copy(
                        stage = Hasyim56JobStage.FAILED,
                        errorCode = "INPUT_INVALID",
                        errorMessage = "Missing separate video/audio stream paths for merge",
                        message = "Invalid stream paths"
                    )
                }
                eventSink?.onStatus(failed)
                eventSink?.onError(failed)
                return
            }
            val mergeStartSnap = updateJob(jobId) {
                copy(
                    stage = Hasyim56JobStage.DOWNLOADING,
                    progress = 89,
                    message = "Merging video and audio streams..."
                )
            }
            markActivity(true)
            eventSink?.onProgress(mergeStartSnap)
            val merged = try {
                streamMuxer.mergeVideoAndAudio(
                    jobId = jobId,
                    videoFile = videoFile,
                    audioFile = audioFile,
                    outputFile = File(outputPath),
                    cleanupInputs = true
                ) { muxPct ->
                    markActivity(true)
                    val mapped = (89 + (muxPct.coerceIn(0, 100) * 6) / 100).coerceIn(89, 95)
                    val snap = updateJob(jobId) {
                        copy(
                            stage = Hasyim56JobStage.DOWNLOADING,
                            progress = mapped,
                            message = "Merging video and audio streams..."
                        )
                    }
                    eventSink?.onProgress(snap)
                }
            } catch (e: Hasyim56MuxException) {
                val failed = updateJob(jobId) {
                    copy(
                        stage = Hasyim56JobStage.FAILED,
                        errorCode = e.code,
                        errorMessage = e.message ?: "Failed to merge video and audio streams",
                        message = e.message ?: "Merge failed"
                    )
                }
                eventSink?.onStatus(failed)
                eventSink?.onError(failed)
                return
            }
            tempFile = merged.outputFile
            container = "mp4"
        } else {
            tempFile = File(resultObj.getString("filePath"))
            container = resultObj.optString("container", "mp4")
        }

        val lowerTempName = tempFile.name.lowercase()
        val isTempArtifact = lowerTempName.endsWith(".part") ||
            lowerTempName.endsWith(".ytdl") ||
            lowerTempName.endsWith(".tmp") ||
            lowerTempName.endsWith(".aria2")
        val looksLikeHtml = runCatching {
            val head = ByteArray(128)
            val read = tempFile.inputStream().use { it.read(head) }
            if (read <= 0) false else {
                val prefix = String(head, 0, read, Charsets.UTF_8).trimStart().lowercase()
                prefix.startsWith("<!doctype html") || prefix.startsWith("<html")
            }
        }.getOrDefault(false)
        if (!tempFile.isFile || tempFile.length() <= 0L || isTempArtifact || looksLikeHtml) {
            val reason = when {
                isTempArtifact -> "Downloaded file is an incomplete temporary artifact"
                looksLikeHtml -> "Downloaded file contains HTML error content instead of media"
                else -> "Downloaded media file is empty or missing"
            }
            val failed = updateJob(jobId) {
                copy(
                    stage = Hasyim56JobStage.FAILED,
                    errorCode = "OUTPUT_INVALID",
                    errorMessage = reason,
                    message = "Invalid output file"
                )
            }
            eventSink?.onStatus(failed)
            eventSink?.onError(failed)
            return
        }
        val fileName = resultObj.optString("fileName", tempFile.name)
        val targetFolder = resultObj.optString("targetFolder", "").takeIf {
            it.isNotBlank() && it != "null"
        } ?: TikTokUrlValidator.targetFolderFor(url)
        val verifiedBytes = tempFile.length()

        val savingSnap = updateJob(jobId) {
            copy(
                stage = Hasyim56JobStage.SAVING,
                progress = 96,
                bytesDownloaded = verifiedBytes,
                totalBytes = verifiedBytes,
                targetFolder = targetFolder,
                message = if (targetFolder != null) "Saving artifact to $targetFolder" else "Saving artifact to scoped storage"
            )
        }
        emitStageAndStatus(savingSnap)

        val saveProgress: suspend (Long, Int) -> Unit = { written, pct ->
            markActivity(false)
            val combined = (96 + (pct * 0.04).toInt()).coerceIn(96, 99)
            val snap = updateJob(jobId) {
                copy(
                    stage = Hasyim56JobStage.SAVING,
                    progress = combined,
                    bytesDownloaded = written,
                    totalBytes = tempFile.length()
                )
            }
            eventSink?.onProgress(snap)
        }
        val saved = if (targetFolder != null) {
            storageManager.saveArtifactToSubFolder(tempFile, fileName, container, targetFolder, saveProgress)
        } else {
            storageManager.saveArtifact(tempFile, fileName, container, saveProgress)
        }

        val done = updateJob(jobId) {
            copy(
                stage = Hasyim56JobStage.COMPLETED,
                progress = 100,
                bytesDownloaded = saved.sizeBytes,
                totalBytes = saved.sizeBytes,
                outputUri = saved.uriString,
                storageMode = saved.storageMode,
                fileName = saved.fileName,
                targetFolder = targetFolder,
                message = if (targetFolder != null) "Saved via ${saved.storageMode} ($targetFolder)" else "Saved via ${saved.storageMode}"
            )
        }
        eventSink?.onStatus(done)
        eventSink?.onResult(done)
    }

    fun cancelProcessing(jobId: String): Hasyim56JobSnapshot? {
        runCatching { streamMuxer.cancelJob(jobId) }
        runCatching {
            if (pythonBridge.isStarted) {
                pythonBridge.callEngine("cancel_job_hasyim56", jobId)
            }
        }
        activeTasks[jobId]?.cancel()
        if (!jobs.containsKey(jobId)) return null
        val cancelled = updateJob(jobId) {
            copy(
                stage = Hasyim56JobStage.CANCELLED,
                errorCode = "CANCELLED",
                errorMessage = "Cancelled by user",
                message = "Cancelled"
            )
        }
        eventSink?.onStatus(cancelled)
        return cancelled
    }

    fun getJobStatus(jobId: String): Hasyim56JobSnapshot? = jobs[jobId]

    fun getAllJobs(): List<Hasyim56JobSnapshot> = jobs.values.sortedByDescending { it.updatedAtMs }

    fun shutdown() {
        activeTasks.values.forEach { it.cancel() }
        activeTasks.clear()
        scope.cancel()
        pythonExecutor.shutdownNow()
    }

    private fun updateJob(jobId: String, transform: Hasyim56JobSnapshot.() -> Hasyim56JobSnapshot): Hasyim56JobSnapshot {
        return jobs.compute(jobId) { _, current ->
            val base = current ?: Hasyim56JobSnapshot(
                jobId = jobId,
                url = "",
                formatId = "hd_1080p",
                stage = Hasyim56JobStage.QUEUED,
                progress = 0
            )
            base.transform().copy(updatedAtMs = System.currentTimeMillis())
        }!!
    }

    private fun emitStageAndStatus(snapshot: Hasyim56JobSnapshot) {
        eventSink?.onStage(snapshot)
        eventSink?.onStatus(snapshot)
    }
}
