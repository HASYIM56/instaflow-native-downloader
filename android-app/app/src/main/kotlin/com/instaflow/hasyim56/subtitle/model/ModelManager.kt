package com.instaflow.hasyim56.subtitle.model

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrBundleManager
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext
import kotlin.math.min

class ModelManager(
    private val modelsDir: File,
    private val okHttpClient: OkHttpClient,
    private val totalDeviceRamMbProvider: () -> Int = { 3072 },
    private val availableStorageBytesProvider: (File) -> Long = { dir ->
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            StatFs(dir.absolutePath).availableBytes
        }.getOrDefault(Long.MAX_VALUE)
    },
    private val expectedSizeProvider: (WhisperModelId) -> Long = { it.sizeBytes },
    private val expectedShaProvider: (WhisperModelId) -> String = { it.sha256 },
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val baseRetryDelayMs: Long = DEFAULT_BASE_RETRY_DELAY_MS,
    private val maxRetryDelayMs: Long = DEFAULT_MAX_RETRY_DELAY_MS,
    private val jitterProvider: (Long) -> Long = { bound ->
        if (bound <= 0L) 0L else ThreadLocalRandom.current().nextLong(0L, bound + 1L)
    },
    private val useDedicatedTimeouts: Boolean = true,
    private val tinyAsrBundleManagerOverride: TinyAsrBundleManager? = null
) {
    constructor(
        appContext: Context,
        okHttpClient: OkHttpClient
    ) : this(
        modelsDir = File(appContext.filesDir, "models/whisper"),
        okHttpClient = okHttpClient,
        totalDeviceRamMbProvider = {
            try {
                val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val memInfo = ActivityManager.MemoryInfo()
                am?.getMemoryInfo(memInfo)
                (memInfo.totalMem / (1024L * 1024L)).toInt()
            } catch (_: Throwable) {
                3072
            }
        }
    )

    companion object {
        private const val TAG = "WhisperModelManager"
        private const val STORAGE_HEADROOM_BYTES = 64L * 1024L * 1024L
        private const val BUFFER_SIZE = 32 * 1024
        private const val PROGRESS_STEP_BYTES = 256L * 1024L
        private const val PROGRESS_INTERVAL_MS = 250L
        const val DEFAULT_MAX_RETRIES = 4
        const val DEFAULT_BASE_RETRY_DELAY_MS = 1_500L
        const val DEFAULT_MAX_RETRY_DELAY_MS = 20_000L
        private const val CONNECT_TIMEOUT_SEC = 30L
        private const val READ_TIMEOUT_SEC = 60L
        private const val WRITE_TIMEOUT_SEC = 30L
        private val RETRYABLE_HTTP_CODES = setOf(408, 429, 500, 502, 503, 504)
        private val CONTENT_RANGE_RE = Regex("^bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)$", RegexOption.IGNORE_CASE)
    }

    private data class ResumeMetadata(
        val url: String,
        val etag: String?,
        val lastModified: String?,
        val totalBytes: Long
    )

    private data class RangeParseResult(
        val start: Long,
        val end: Long,
        val total: Long?
    )

    private class RetryableDownloadException(
        message: String,
        cause: Throwable? = null,
        val retryAfterMs: Long? = null,
        val resetPartial: Boolean = false
    ) : IOException(message, cause)

    private val downloadClient: OkHttpClient by lazy {
        buildModelDownloadClient(okHttpClient, useDedicatedTimeouts)
    }

    val tinyAsrBundleManager: TinyAsrBundleManager by lazy {
        tinyAsrBundleManagerOverride ?: TinyAsrBundleManager(
            bundleDir = File(modelsDir, TinyAsrSpec.BUNDLE_SUBDIR),
            okHttpClient = okHttpClient,
            availableStorageBytesProvider = availableStorageBytesProvider,
            maxRetries = maxRetries,
            baseRetryDelayMs = baseRetryDelayMs,
            maxRetryDelayMs = maxRetryDelayMs,
            jitterProvider = jitterProvider,
            useDedicatedTimeouts = useDedicatedTimeouts
        )
    }

    private val downloadMutexes = ConcurrentHashMap<WhisperModelId, Mutex>()
    private val activeCalls = ConcurrentHashMap<WhisperModelId, Call>()
    private val activeCancelFlags = ConcurrentHashMap<WhisperModelId, AtomicBoolean>()

    private val _statuses = MutableStateFlow(buildInitialStatuses())
    val statuses: StateFlow<Map<WhisperModelId, ModelStatusInfo>> = _statuses.asStateFlow()

    private fun buildModelDownloadClient(base: OkHttpClient, applyLargeTimeouts: Boolean): OkHttpClient {
        val builder = base.newBuilder()
            // Disable global callTimeout so large GGML models (148-488 MB) do not fail at 180s on slower links.
            .callTimeout(0L, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
        if (applyLargeTimeouts) {
            builder
                .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
                .writeTimeout(WRITE_TIMEOUT_SEC, TimeUnit.SECONDS)
        }
        return builder.build()
    }

    private fun buildInitialStatuses(): Map<WhisperModelId, ModelStatusInfo> {
        val recommended = recommendModelForDevice()
        return WhisperModelId.entries.associateWith { model ->
            if (model.engine == AsrEngine.TINY_ASR) {
                val ready = tinyAsrBundleManager.isBundleReady()
                val installed = if (ready) tinyAsrBundleManager.installedBytes() else tinyAsrBundleManager.partialBytes()
                val total = model.sizeBytes
                ModelStatusInfo(
                    model = model,
                    state = if (ready) ModelState.READY else ModelState.NOT_DOWNLOADED,
                    downloadedBytes = installed,
                    totalBytes = total,
                    progressPercent = if (ready) 100 else 0,
                    filePath = if (ready) tinyAsrBundleManager.bundleDir.absolutePath else null,
                    isRecommendedForDevice = false
                )
            } else {
                val expectedSize = expectedSizeProvider(model)
                val file = modelFile(model)
                val state = when {
                    !file.exists() -> ModelState.NOT_DOWNLOADED
                    file.length() != expectedSize -> ModelState.CORRUPTED
                    else -> ModelState.READY
                }
                ModelStatusInfo(
                    model = model,
                    state = state,
                    downloadedBytes = if (state == ModelState.READY) expectedSize else 0L,
                    totalBytes = expectedSize,
                    progressPercent = if (state == ModelState.READY) 100 else 0,
                    filePath = if (state == ModelState.READY) file.absolutePath else null,
                    errorMessage = if (state == ModelState.CORRUPTED) "Model file size mismatch; re-download required." else null,
                    isRecommendedForDevice = model == recommended
                )
            }
        }
    }

    fun recommendModelForDevice(multilingualOnly: Boolean = true): WhisperModelId {
        val ramMb = totalDeviceRamMbProvider()
        return if (multilingualOnly) {
            when {
                ramMb >= 4000 -> WhisperModelId.BASE
                ramMb >= 2500 -> WhisperModelId.BASE
                else -> WhisperModelId.TINY
            }
        } else {
            if (ramMb >= 2500) WhisperModelId.BASE_EN else WhisperModelId.TINY_EN
        }
    }

    fun modelFile(model: WhisperModelId): File = File(modelsDir, model.fileName)

    private fun tempFile(model: WhisperModelId): File = File(modelsDir, "${model.fileName}.part")

    private fun metaFile(model: WhisperModelId): File = File(modelsDir, "${model.fileName}.part.meta")

    suspend fun refreshStatus(model: WhisperModelId, verifyHash: Boolean = false): ModelStatusInfo =
        withContext(Dispatchers.IO) {
            val existing = _statuses.value[model]
            if (existing?.state == ModelState.DOWNLOADING || existing?.state == ModelState.VERIFYING) {
                return@withContext existing
            }
            if (model.engine == AsrEngine.TINY_ASR) {
                val ready = tinyAsrBundleManager.isBundleReady()
                val installed = if (ready) tinyAsrBundleManager.installedBytes() else tinyAsrBundleManager.partialBytes()
                val updated = ModelStatusInfo(
                    model = model,
                    state = if (ready) ModelState.READY else ModelState.NOT_DOWNLOADED,
                    downloadedBytes = installed,
                    totalBytes = if (ready) installed else model.sizeBytes,
                    progressPercent = if (ready) 100 else 0,
                    filePath = if (ready) tinyAsrBundleManager.bundleDir.absolutePath else null,
                    isRecommendedForDevice = false
                )
                updateStatus(model, updated)
                return@withContext updated
            }
            val file = modelFile(model)
            val expectedSize = expectedSizeProvider(model)
            val expectedSha = expectedShaProvider(model)
            val recommended = recommendModelForDevice()
            val updated = if (!file.isFile) {
                ModelStatusInfo(
                    model = model,
                    state = ModelState.NOT_DOWNLOADED,
                    downloadedBytes = 0L,
                    totalBytes = expectedSize,
                    progressPercent = 0,
                    isRecommendedForDevice = model == recommended
                )
            } else if (file.length() != expectedSize) {
                ModelStatusInfo(
                    model = model,
                    state = ModelState.CORRUPTED,
                    downloadedBytes = file.length(),
                    totalBytes = expectedSize,
                    progressPercent = 0,
                    errorMessage = "Model file is incomplete or corrupted.",
                    isRecommendedForDevice = model == recommended
                )
            } else if (verifyHash && !verifySha256(file, expectedSha)) {
                ModelStatusInfo(
                    model = model,
                    state = ModelState.CORRUPTED,
                    downloadedBytes = file.length(),
                    totalBytes = expectedSize,
                    progressPercent = 0,
                    errorMessage = "Model SHA-256 verification failed.",
                    isRecommendedForDevice = model == recommended
                )
            } else {
                ModelStatusInfo(
                    model = model,
                    state = ModelState.READY,
                    downloadedBytes = expectedSize,
                    totalBytes = expectedSize,
                    progressPercent = 100,
                    filePath = file.absolutePath,
                    isRecommendedForDevice = model == recommended
                )
            }
            updateStatus(model, updated)
            updated
        }

    suspend fun refreshAllStatuses(verifyHashes: Boolean = false) {
        WhisperModelId.entries.forEach { refreshStatus(it, verifyHash = verifyHashes) }
    }

    suspend fun getVerifiedModelFile(model: WhisperModelId): File? = withContext(Dispatchers.IO) {
        if (model.engine == AsrEngine.TINY_ASR) {
            return@withContext if (tinyAsrBundleManager.isBundleReady()) tinyAsrBundleManager.bundleDir else null
        }
        val status = refreshStatus(model, verifyHash = true)
        if (status.state == ModelState.READY) modelFile(model) else null
    }

    suspend fun downloadModel(
        model: WhisperModelId,
        overrideUrl: String? = null,
        onProgress: suspend (ModelStatusInfo) -> Unit = {}
    ): Result<File> {
        if (model.engine == AsrEngine.TINY_ASR) {
            val mutex = downloadMutexes.getOrPut(model) { Mutex() }
            return mutex.withLock {
                val res = tinyAsrBundleManager.downloadBundle { p ->
                    val info = ModelStatusInfo(
                        model = model,
                        state = if (p.verifying) ModelState.VERIFYING else ModelState.DOWNLOADING,
                        downloadedBytes = p.downloadedBytes,
                        totalBytes = p.totalBytes,
                        progressPercent = p.progressPercent,
                        speedBytesPerSec = p.speedBytesPerSec,
                        etaSeconds = p.etaSeconds,
                        retryAttempt = p.retryAttempt,
                        maxRetries = p.maxRetries,
                        statusMessage = p.statusMessage,
                        isResumed = p.isResumed,
                        isRecommendedForDevice = false
                    )
                    updateStatus(model, info)
                    onProgress(info)
                }
                res.onSuccess { dir ->
                    val readyBytes = tinyAsrBundleManager.installedBytes()
                    val ready = ModelStatusInfo(
                        model = model,
                        state = ModelState.READY,
                        downloadedBytes = readyBytes,
                        totalBytes = readyBytes.coerceAtLeast(1L),
                        progressPercent = 100,
                        filePath = dir.absolutePath,
                        statusMessage = "TinyASR Lightweight siap digunakan secara offline",
                        isRecommendedForDevice = false
                    )
                    updateStatus(model, ready)
                    onProgress(ready)
                }.onFailure { err ->
                    val cancelled = err is CancellationException
                    val preserved = if (cancelled) 0L else tinyAsrBundleManager.partialBytes()
                    val failInfo = ModelStatusInfo(
                        model = model,
                        state = if (cancelled) ModelState.NOT_DOWNLOADED else ModelState.ERROR,
                        downloadedBytes = preserved,
                        totalBytes = model.sizeBytes,
                        progressPercent = if (preserved > 0L) computeProgressPercent(preserved, model.sizeBytes) else 0,
                        errorMessage = err.message ?: "Gagal mengunduh model TinyASR",
                        statusMessage = err.message,
                        isResumed = preserved > 0L,
                        isRecommendedForDevice = false
                    )
                    updateStatus(model, failInfo)
                    onProgress(failInfo)
                }
                res
            }
        }
        val mutex = downloadMutexes.getOrPut(model) { Mutex() }
        return mutex.withLock {
            withContext<Result<File>>(Dispatchers.IO) {
                val cancelFlag = AtomicBoolean(false)
                activeCancelFlags[model] = cancelFlag
                val recommended = model == recommendModelForDevice()
                val expectedSize = expectedSizeProvider(model)
                val expectedSha = expectedShaProvider(model)

                if (!modelsDir.exists() && !modelsDir.mkdirs()) {
                    val err = IOException("Cannot create model directory: ${modelsDir.absolutePath}")
                    updateStatus(
                        model,
                        ModelStatusInfo(
                            model = model,
                            state = ModelState.ERROR,
                            totalBytes = expectedSize,
                            errorMessage = err.message,
                            isRecommendedForDevice = recommended
                        )
                    )
                    return@withContext Result.failure<File>(err)
                }

                // Reuse already-verified model without re-downloading.
                // Never delete an already-installed model file before a replacement finishes verifying.
                val existing = modelFile(model)
                if (existing.isFile && existing.length() == expectedSize && verifySha256(existing, expectedSha)) {
                    cleanupPartial(model)
                    val readyInfo = ModelStatusInfo(
                        model = model,
                        state = ModelState.READY,
                        downloadedBytes = expectedSize,
                        totalBytes = expectedSize,
                        progressPercent = 100,
                        filePath = existing.absolutePath,
                        isRecommendedForDevice = recommended
                    )
                    updateStatus(model, readyInfo)
                    onProgress(readyInfo)
                    return@withContext Result.success(existing)
                }

                val targetUrl = overrideUrl ?: model.downloadUrl
                if (!targetUrl.startsWith("https://", ignoreCase = true) && overrideUrl == null) {
                    val msg = "Refusing non-HTTPS model URL: $targetUrl"
                    updateStatus(
                        model,
                        ModelStatusInfo(
                            model = model,
                            state = ModelState.ERROR,
                            totalBytes = expectedSize,
                            errorMessage = msg,
                            isRecommendedForDevice = recommended
                        )
                    )
                    return@withContext Result.failure<File>(SecurityException(msg))
                }

                val part = tempFile(model)
                val meta = metaFile(model)

                // Preflight storage check accounts for bytes already saved in a matching partial file.
                val existingMeta = readResumeMeta(meta)
                val reusablePartBytes = if (part.isFile && existingMeta != null && existingMeta.url == targetUrl && part.length() in 1L..expectedSize) {
                    part.length()
                } else {
                    0L
                }
                val remainingBytes = (expectedSize - reusablePartBytes).coerceAtLeast(0L)
                val requiredBytes = remainingBytes + STORAGE_HEADROOM_BYTES
                val availableBytes = availableStorageBytesProvider(modelsDir)
                if (availableBytes < requiredBytes) {
                    val needMb = requiredBytes / (1024L * 1024L)
                    val freeMb = availableBytes / (1024L * 1024L)
                    val msg = "Ruang penyimpanan tidak cukup (tersedia ${freeMb} MB, dibutuhkan ${needMb} MB)."
                    updateStatus(
                        model,
                        ModelStatusInfo(
                            model = model,
                            state = ModelState.ERROR,
                            downloadedBytes = reusablePartBytes,
                            totalBytes = expectedSize,
                            progressPercent = computeProgressPercent(reusablePartBytes, expectedSize),
                            errorMessage = msg,
                            isRecommendedForDevice = recommended
                        )
                    )
                    return@withContext Result.failure<File>(IOException("STORAGE_FULL: $msg"))
                }

                // Clean incompatible or oversized partial files before starting.
                if (part.exists()) {
                    val compatible = existingMeta != null &&
                        existingMeta.url == targetUrl &&
                        part.length() in 1L..expectedSize
                    if (!compatible) {
                        cleanupPartial(model)
                    }
                } else if (meta.exists()) {
                    runCatching { meta.delete() }
                }

                var attempt = 0
                var restartedAfterCorruptResume = false

                var completedFile: File? = null
                try {
                    while (completedFile == null) {
                        coroutineContext.ensureActive()
                        if (cancelFlag.get()) {
                            throw CancellationException("Download model dibatalkan")
                        }

                        // If a previous interrupted run already downloaded all bytes, verify immediately.
                        if (part.isFile && part.length() == expectedSize) {
                            val verified = tryPromoteVerifiedPart(
                                model = model,
                                part = part,
                                destination = existing,
                                expectedSize = expectedSize,
                                expectedSha = expectedSha,
                                recommended = recommended,
                                onProgress = onProgress
                            )
                            if (verified) {
                                completedFile = existing
                                break
                            }
                            cleanupPartial(model)
                            if (!restartedAfterCorruptResume) {
                                restartedAfterCorruptResume = true
                                continue
                            } else {
                                throw SecurityException("Validasi SHA-256 gagal untuk ${model.id} setelah unduhan ulang.")
                            }
                        }

                        val savedMeta = readResumeMeta(meta)
                        val canResume = part.isFile &&
                            savedMeta != null &&
                            savedMeta.url == targetUrl &&
                            part.length() in 1L until expectedSize
                        val resumeOffset = if (canResume) part.length() else 0L
                        val ifRangeToken = if (canResume) {
                            savedMeta?.etag?.takeIf { it.isNotBlank() }
                                ?: savedMeta?.lastModified?.takeIf { it.isNotBlank() }
                        } else {
                            null
                        }

                        val requestBuilder = Request.Builder()
                            .url(targetUrl)
                            .get()
                        if (resumeOffset > 0L) {
                            requestBuilder.header("Range", "bytes=$resumeOffset-")
                            if (ifRangeToken != null) {
                                requestBuilder.header("If-Range", ifRangeToken)
                            }
                        }

                        val startInfo = ModelStatusInfo(
                            model = model,
                            state = ModelState.DOWNLOADING,
                            downloadedBytes = resumeOffset,
                            totalBytes = expectedSize,
                            progressPercent = computeProgressPercent(resumeOffset, expectedSize),
                            retryAttempt = attempt,
                            maxRetries = maxRetries,
                            statusMessage = if (resumeOffset > 0L) {
                                "Melanjutkan unduhan (${formatProgressMb(resumeOffset)} / ${formatProgressMb(expectedSize)})..."
                            } else {
                                "Memulai unduhan..."
                            },
                            isResumed = resumeOffset > 0L,
                            isRecommendedForDevice = recommended
                        )
                        updateStatus(model, startInfo)
                        onProgress(startInfo)

                        val call = downloadClient.newCall(requestBuilder.build())
                        activeCalls[model] = call

                        try {
                            val usedResume = call.execute().use { response ->
                                handleDownloadResponse(
                                    model = model,
                                    targetUrl = targetUrl,
                                    response = response,
                                    part = part,
                                    meta = meta,
                                    savedMeta = savedMeta,
                                    resumeOffset = resumeOffset,
                                    expectedSize = expectedSize,
                                    attempt = attempt,
                                    recommended = recommended,
                                    cancelFlag = cancelFlag,
                                    onProgress = onProgress
                                )
                            }

                            // Verify exact size + SHA-256 over the complete .part file before atomic move.
                            val verified = tryPromoteVerifiedPart(
                                model = model,
                                part = part,
                                destination = existing,
                                expectedSize = expectedSize,
                                expectedSha = expectedSha,
                                recommended = recommended,
                                onProgress = onProgress
                            )
                            if (verified) {
                                completedFile = existing
                                break
                            }

                            cleanupPartial(model)
                            if (usedResume && !restartedAfterCorruptResume) {
                                restartedAfterCorruptResume = true
                                InstaFlowLog.w(TAG, "Resumed partial file failed verification for ${model.id}; restarting cleanly from 0")
                                val restartInfo = ModelStatusInfo(
                                    model = model,
                                    state = ModelState.DOWNLOADING,
                                    downloadedBytes = 0L,
                                    totalBytes = expectedSize,
                                    progressPercent = 0,
                                    retryAttempt = attempt,
                                    maxRetries = maxRetries,
                                    statusMessage = "File parsial tidak cocok, mengulang dari awal...",
                                    isRecommendedForDevice = recommended
                                )
                                updateStatus(model, restartInfo)
                                onProgress(restartInfo)
                                continue
                            }

                            throw SecurityException(
                                "Validasi SHA-256 atau ukuran file gagal untuk ${model.id}."
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            if (cancelFlag.get()) {
                                throw CancellationException("Download model dibatalkan")
                            }
                            if (t is RetryableDownloadException && t.resetPartial) {
                                cleanupPartial(model)
                            }
                            val retryable = isRetryableError(t)
                            if (!retryable || attempt >= maxRetries) {
                                throw t
                            }
                            attempt += 1
                            val delayMs = (t as? RetryableDownloadException)?.retryAfterMs
                                ?: computeRetryDelayMs(attempt)
                            val delaySec = ((delayMs + 999L) / 1000L).coerceAtLeast(1L)
                            val currentBytes = if (part.isFile) part.length().coerceAtMost(expectedSize) else 0L
                            val reasonLabel = humanReadableRetryReason(t)
                            val retryMsg = "$reasonLabel · Mencoba ulang ($attempt/$maxRetries) dalam ${delaySec} dtk..."
                            InstaFlowLog.w(TAG, "Model ${model.id} retry $attempt/$maxRetries after ${delayMs}ms: ${t.message}")
                            val retryInfo = ModelStatusInfo(
                                model = model,
                                state = ModelState.DOWNLOADING,
                                downloadedBytes = currentBytes,
                                totalBytes = expectedSize,
                                progressPercent = computeProgressPercent(currentBytes, expectedSize),
                                retryAttempt = attempt,
                                maxRetries = maxRetries,
                                statusMessage = retryMsg,
                                isResumed = currentBytes > 0L,
                                isRecommendedForDevice = recommended
                            )
                            updateStatus(model, retryInfo)
                            onProgress(retryInfo)
                            delay(delayMs)
                        } finally {
                            activeCalls.remove(model, call)
                        }
                    }
                    Result.success(
                        requireNotNull(completedFile) { "Model download completed without a file." }
                    )
                } catch (ce: CancellationException) {
                    // Explicit user cancellation discards partial temp files so nothing partial is kept as ready.
                    cleanupPartial(model)
                    val resetInfo = ModelStatusInfo(
                        model = model,
                        state = ModelState.NOT_DOWNLOADED,
                        downloadedBytes = 0L,
                        totalBytes = expectedSize,
                        progressPercent = 0,
                        errorMessage = "Download dibatalkan",
                        statusMessage = "Download dibatalkan",
                        isRecommendedForDevice = recommended
                    )
                    updateStatus(model, resetInfo)
                    onProgress(resetInfo)
                    Result.failure<File>(ce)
                } catch (t: Throwable) {
                    if (t is SecurityException) {
                        cleanupPartial(model)
                    }
                    val preservedBytes = if (part.isFile) part.length().coerceAtMost(expectedSize) else 0L
                    val msg = humanReadableErrorMessage(model, t, preservedBytes)
                    InstaFlowLog.e(TAG, "Model download failed for ${model.id}", t)
                    val errInfo = ModelStatusInfo(
                        model = model,
                        state = ModelState.ERROR,
                        downloadedBytes = preservedBytes,
                        totalBytes = expectedSize,
                        progressPercent = computeProgressPercent(preservedBytes, expectedSize),
                        retryAttempt = attempt,
                        maxRetries = maxRetries,
                        errorMessage = msg,
                        statusMessage = msg,
                        isResumed = preservedBytes > 0L,
                        isRecommendedForDevice = recommended
                    )
                    updateStatus(model, errInfo)
                    onProgress(errInfo)
                    Result.failure<File>(t)
                } finally {
                    activeCalls.remove(model)
                    activeCancelFlags.remove(model, cancelFlag)
                }
            }
        }
    }

    private suspend fun handleDownloadResponse(
        model: WhisperModelId,
        targetUrl: String,
        response: Response,
        part: File,
        meta: File,
        savedMeta: ResumeMetadata?,
        resumeOffset: Long,
        expectedSize: Long,
        attempt: Int,
        recommended: Boolean,
        cancelFlag: AtomicBoolean,
        onProgress: suspend (ModelStatusInfo) -> Unit
    ): Boolean {
        val code = response.code

        if (code == 416 && resumeOffset > 0L) {
            if (part.isFile && part.length() == expectedSize) {
                return true
            }
            throw RetryableDownloadException(
                message = "Range tidak dapat dipenuhi (HTTP 416); mengulang dari awal",
                resetPartial = true
            )
        }

        if (code in RETRYABLE_HTTP_CODES) {
            val retryAfterMs = parseRetryAfterMs(response.header("Retry-After"))
            throw RetryableDownloadException(
                message = "HTTP $code saat mengunduh model ${model.id}",
                retryAfterMs = retryAfterMs
            )
        }

        if (!response.isSuccessful) {
            throw IOException("HTTP $code saat mengunduh model ${model.id}")
        }

        val body = response.body
            ?: throw RetryableDownloadException("Respons server kosong saat mengunduh model ${model.id}")

        val responseEtag = response.header("ETag")
        val responseLastModified = response.header("Last-Modified")

        val appendMode: Boolean
        var downloaded: Long
        val totalBytes: Long

        if (code == 206 && resumeOffset > 0L) {
            val parsedRange = parseContentRange(response.header("Content-Range"))
            val sourceChanged = !savedMeta?.etag.isNullOrBlank() &&
                !responseEtag.isNullOrBlank() &&
                savedMeta?.etag != responseEtag

            if (sourceChanged || parsedRange == null || parsedRange.start != resumeOffset) {
                throw RetryableDownloadException(
                    message = "File sumber berubah atau offset Range tidak cocok; mengulang dari awal",
                    resetPartial = true
                )
            }
            appendMode = true
            downloaded = resumeOffset
            totalBytes = parsedRange.total?.takeIf { it > 0L }
                ?: expectedSize.takeIf { it > 0L }
                ?: (resumeOffset + body.contentLength().coerceAtLeast(0L))
        } else {
            // 200 OK (either fresh download or server ignored Range / If-Range mismatch)
            appendMode = false
            downloaded = 0L
            totalBytes = body.contentLength().takeIf { it > 0L } ?: expectedSize
        }

        writeResumeMeta(
            meta,
            ResumeMetadata(
                url = targetUrl,
                etag = responseEtag ?: savedMeta?.etag.takeIf { appendMode },
                lastModified = responseLastModified ?: savedMeta?.lastModified.takeIf { appendMode },
                totalBytes = totalBytes
            )
        )

        val sessionStartNs = System.nanoTime()
        var sessionBytes = 0L
        var lastReportedBytes = downloaded
        var lastReportNs = sessionStartNs
        var smoothedSpeed = 0L

        FileOutputStream(part, appendMode).use { out ->
            body.byteStream().use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    coroutineContext.ensureActive()
                    if (cancelFlag.get()) {
                        throw CancellationException("Download model dibatalkan")
                    }
                    val read = input.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    downloaded += read
                    sessionBytes += read

                    val nowNs = System.nanoTime()
                    val elapsedSinceLastMs = (nowNs - lastReportNs) / 1_000_000L
                    val bytesSinceLast = downloaded - lastReportedBytes
                    if (bytesSinceLast >= PROGRESS_STEP_BYTES ||
                        elapsedSinceLastMs >= PROGRESS_INTERVAL_MS ||
                        downloaded == totalBytes
                    ) {
                        val totalElapsedSec = ((nowNs - sessionStartNs) / 1_000_000_000.0).coerceAtLeast(0.001)
                        val instantSpeed = (sessionBytes / totalElapsedSec).toLong()
                        smoothedSpeed = if (smoothedSpeed <= 0L) {
                            instantSpeed
                        } else {
                            ((smoothedSpeed * 7L) + (instantSpeed * 3L)) / 10L
                        }
                        val etaSec = if (smoothedSpeed > 0L && totalBytes > downloaded) {
                            val remaining = totalBytes - downloaded
                            (remaining + smoothedSpeed - 1L) / smoothedSpeed
                        } else {
                            null
                        }
                        lastReportedBytes = downloaded
                        lastReportNs = nowNs

                        val tick = ModelStatusInfo(
                            model = model,
                            state = ModelState.DOWNLOADING,
                            downloadedBytes = downloaded,
                            totalBytes = totalBytes,
                            progressPercent = computeProgressPercent(downloaded, totalBytes),
                            speedBytesPerSec = smoothedSpeed,
                            etaSeconds = etaSec,
                            retryAttempt = attempt,
                            maxRetries = maxRetries,
                            statusMessage = if (appendMode) "Melanjutkan unduhan..." else "Mengunduh model...",
                            isResumed = appendMode,
                            isRecommendedForDevice = recommended
                        )
                        updateStatus(model, tick)
                        onProgress(tick)
                    }
                }
                out.flush()
                out.fd.sync()
            }
        }

        if (totalBytes > 0L && downloaded < totalBytes) {
            throw RetryableDownloadException(
                "Koneksi terputus sebelum selesai ($downloaded / $totalBytes bytes)"
            )
        }
        return appendMode
    }

    private suspend fun tryPromoteVerifiedPart(
        model: WhisperModelId,
        part: File,
        destination: File,
        expectedSize: Long,
        expectedSha: String,
        recommended: Boolean,
        onProgress: suspend (ModelStatusInfo) -> Unit
    ): Boolean {
        val currentLen = part.length()
        val verifyingInfo = ModelStatusInfo(
            model = model,
            state = ModelState.VERIFYING,
            downloadedBytes = currentLen,
            totalBytes = expectedSize,
            progressPercent = 99,
            statusMessage = "Memverifikasi ukuran & SHA-256...",
            isRecommendedForDevice = recommended
        )
        updateStatus(model, verifyingInfo)
        onProgress(verifyingInfo)

        if (currentLen != expectedSize) {
            InstaFlowLog.w(TAG, "Size mismatch for ${model.id}: got $currentLen, expected $expectedSize")
            return false
        }

        val computedSha = computeSha256(part)
        if (!computedSha.equals(expectedSha, ignoreCase = true)) {
            InstaFlowLog.w(
                TAG,
                "SHA-256 mismatch for ${model.id}: expected ${expectedSha.take(12)}..., got ${computedSha.take(12)}..."
            )
            return false
        }

        moveAtomically(part, destination)
        runCatching { metaFile(model).delete() }

        val readyInfo = ModelStatusInfo(
            model = model,
            state = ModelState.READY,
            downloadedBytes = destination.length(),
            totalBytes = destination.length(),
            progressPercent = 100,
            filePath = destination.absolutePath,
            statusMessage = "Model siap digunakan",
            isRecommendedForDevice = recommended
        )
        updateStatus(model, readyInfo)
        onProgress(readyInfo)
        return true
    }

    fun cancelDownload(model: WhisperModelId) {
        if (model.engine == AsrEngine.TINY_ASR) {
            tinyAsrBundleManager.cancelDownload()
            return
        }
        activeCancelFlags[model]?.set(true)
        activeCalls[model]?.cancel()
    }

    suspend fun deleteModel(model: WhisperModelId): Boolean = withContext(Dispatchers.IO) {
        if (model.engine == AsrEngine.TINY_ASR) {
            val deleted = tinyAsrBundleManager.deleteBundle()
            val info = ModelStatusInfo(
                model = model,
                state = ModelState.NOT_DOWNLOADED,
                downloadedBytes = 0L,
                totalBytes = model.sizeBytes,
                progressPercent = 0,
                isRecommendedForDevice = false
            )
            updateStatus(model, info)
            return@withContext deleted
        }
        cancelDownload(model)
        val expectedSize = expectedSizeProvider(model)
        val deletedMain = modelFile(model).let { !it.exists() || it.delete() }
        val deletedPart = tempFile(model).let { !it.exists() || it.delete() }
        val deletedMeta = metaFile(model).let { !it.exists() || it.delete() }
        val info = ModelStatusInfo(
            model = model,
            state = ModelState.NOT_DOWNLOADED,
            downloadedBytes = 0L,
            totalBytes = expectedSize,
            progressPercent = 0,
            isRecommendedForDevice = model == recommendModelForDevice()
        )
        updateStatus(model, info)
        deletedMain && deletedPart && deletedMeta
    }

    suspend fun getStorageUsageBytes(): Long = withContext(Dispatchers.IO) {
        if (!modelsDir.exists()) return@withContext 0L
        val directBytes = modelsDir.listFiles()
            ?.filter { it.isFile }
            ?.sumOf { it.length() }
            ?: 0L
        directBytes + tinyAsrBundleManager.installedBytes()
    }

    private fun cleanupPartial(model: WhisperModelId) {
        runCatching { tempFile(model).delete() }
        runCatching { metaFile(model).delete() }
    }

    private fun readResumeMeta(file: File): ResumeMetadata? {
        if (!file.isFile) return null
        return runCatching {
            val props = Properties()
            FileInputStream(file).use { props.load(it) }
            val url = props.getProperty("url")?.takeIf { it.isNotBlank() } ?: return null
            ResumeMetadata(
                url = url,
                etag = props.getProperty("etag")?.takeIf { it.isNotBlank() },
                lastModified = props.getProperty("lastModified")?.takeIf { it.isNotBlank() },
                totalBytes = props.getProperty("totalBytes")?.toLongOrNull() ?: 0L
            )
        }.getOrNull()
    }

    private fun writeResumeMeta(file: File, meta: ResumeMetadata) {
        runCatching {
            val props = Properties().apply {
                setProperty("url", meta.url)
                if (!meta.etag.isNullOrBlank()) setProperty("etag", meta.etag)
                if (!meta.lastModified.isNullOrBlank()) setProperty("lastModified", meta.lastModified)
                setProperty("totalBytes", meta.totalBytes.toString())
            }
            FileOutputStream(file, false).use { out ->
                props.store(out, "whisper-model-resume")
            }
        }
    }

    private fun parseContentRange(header: String?): RangeParseResult? {
        if (header.isNullOrBlank()) return null
        val match = CONTENT_RANGE_RE.matchEntire(header.trim()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].takeIf { it != "*" }?.toLongOrNull()
        return RangeParseResult(start, end, total)
    }

    private fun parseRetryAfterMs(header: String?): Long? {
        val seconds = header?.trim()?.toLongOrNull() ?: return null
        if (seconds <= 0L) return null
        return min(maxRetryDelayMs, seconds * 1_000L)
    }

    private fun computeRetryDelayMs(attempt: Int): Long {
        val expFactor = 1L shl (attempt - 1).coerceIn(0, 6)
        val base = min(maxRetryDelayMs, baseRetryDelayMs * expFactor)
        val jitterBound = (base / 3L).coerceAtLeast(0L)
        return min(maxRetryDelayMs, base + jitterProvider(jitterBound))
    }

    private fun isRetryableError(t: Throwable): Boolean {
        return when (t) {
            is RetryableDownloadException -> true
            is SocketTimeoutException -> true
            is InterruptedIOException -> true
            is IOException -> {
                val msg = t.message.orEmpty()
                !msg.contains("STORAGE_FULL", ignoreCase = true) &&
                    !Regex("\\bHTTP\\s+(400|401|403|404|410)\\b").containsMatchIn(msg)
            }
            else -> false
        }
    }

    private fun humanReadableRetryReason(t: Throwable): String {
        return when (t) {
            is SocketTimeoutException -> "Koneksi timeout"
            is InterruptedIOException -> "Transfer terputus"
            else -> t.message?.takeIf { it.isNotBlank() && it.length < 80 } ?: "Gangguan koneksi"
        }
    }

    private fun humanReadableErrorMessage(
        model: WhisperModelId,
        t: Throwable,
        preservedBytes: Long
    ): String {
        val base = when (t) {
            is SocketTimeoutException -> "Koneksi timeout saat mengunduh model ${model.id}."
            is SecurityException -> t.message ?: "Validasi keamanan model ${model.id} gagal."
            else -> t.message ?: "Gagal mengunduh model ${model.id}."
        }
        return if (preservedBytes > 0L && t !is SecurityException) {
            "$base Progres tersimpan (${formatProgressMb(preservedBytes)}) untuk dilanjutkan nanti."
        } else {
            base
        }
    }

    private fun computeProgressPercent(downloaded: Long, total: Long): Int {
        if (total <= 0L) return 0
        return ((downloaded * 100L) / total).toInt().coerceIn(0, 99)
    }

    private fun formatProgressMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) String.format("%.1f MB", mb) else String.format("%.0f KB", bytes / 1024.0)
    }

    private fun moveAtomically(source: File, destination: File) {
        val moved = runCatching {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
            true
        }.getOrElse {
            runCatching {
                Files.move(
                    source.toPath(),
                    destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
                true
            }.getOrDefault(false)
        }
        if (!moved && !source.renameTo(destination)) {
            throw IOException("Gagal memindahkan file model ke lokasi final")
        }
    }

    private fun updateStatus(model: WhisperModelId, info: ModelStatusInfo) {
        _statuses.update { current ->
            current.toMutableMap().apply { put(model, info) }
        }
    }

    fun verifySha256(file: File, expectedHex: String): Boolean {
        if (!file.isFile) return false
        val actual = computeSha256(file)
        return actual.equals(expectedHex, ignoreCase = true)
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().toHexString()
    }

    private fun ByteArray.toHexString(): String =
        joinToString(separator = "") { b -> "%02x".format(b) }
}
