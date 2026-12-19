package com.instaflow.hasyim56.subtitle.model

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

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
    private val expectedShaProvider: (WhisperModelId) -> String = { it.sha256 }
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
        private const val PROGRESS_STEP_BYTES = 512L * 1024L
    }

    private val downloadMutexes = ConcurrentHashMap<WhisperModelId, Mutex>()
    private val activeCalls = ConcurrentHashMap<WhisperModelId, Call>()
    private val activeCancelFlags = ConcurrentHashMap<WhisperModelId, AtomicBoolean>()

    private val _statuses = MutableStateFlow(buildInitialStatuses())
    val statuses: StateFlow<Map<WhisperModelId, ModelStatusInfo>> = _statuses.asStateFlow()

    private fun buildInitialStatuses(): Map<WhisperModelId, ModelStatusInfo> {
        val recommended = recommendModelForDevice()
        return WhisperModelId.entries.associateWith { model ->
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

    suspend fun refreshStatus(model: WhisperModelId, verifyHash: Boolean = false): ModelStatusInfo =
        withContext(Dispatchers.IO) {
            val existing = _statuses.value[model]
            if (existing?.state == ModelState.DOWNLOADING || existing?.state == ModelState.VERIFYING) {
                return@withContext existing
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
        val status = refreshStatus(model, verifyHash = true)
        if (status.state == ModelState.READY) modelFile(model) else null
    }

    suspend fun downloadModel(
        model: WhisperModelId,
        overrideUrl: String? = null,
        onProgress: suspend (ModelStatusInfo) -> Unit = {}
    ): Result<File> {
        val mutex = downloadMutexes.getOrPut(model) { Mutex() }
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val cancelFlag = AtomicBoolean(false)
                activeCancelFlags[model] = cancelFlag
                if (!modelsDir.exists() && !modelsDir.mkdirs()) {
                    val err = IOException("Cannot create model directory: ${modelsDir.absolutePath}")
                    updateStatus(
                        model,
                        ModelStatusInfo(
                            model = model,
                            state = ModelState.ERROR,
                            errorMessage = err.message,
                            isRecommendedForDevice = model == recommendModelForDevice()
                        )
                    )
                    return@withContext Result.failure(err)
                }

                val expectedSize = expectedSizeProvider(model)
                val expectedSha = expectedShaProvider(model)

                // Reuse already-verified model without re-downloading
                val existing = modelFile(model)
                if (existing.isFile && existing.length() == expectedSize && verifySha256(existing, expectedSha)) {
                    val readyInfo = ModelStatusInfo(
                        model = model,
                        state = ModelState.READY,
                        downloadedBytes = expectedSize,
                        totalBytes = expectedSize,
                        progressPercent = 100,
                        filePath = existing.absolutePath,
                        isRecommendedForDevice = model == recommendModelForDevice()
                    )
                    updateStatus(model, readyInfo)
                    onProgress(readyInfo)
                    return@withContext Result.success(existing)
                }

                // Delete corrupted final file if present before re-downloading
                if (existing.exists()) {
                    runCatching { existing.delete() }
                }

                // Preflight storage check
                val requiredBytes = expectedSize + STORAGE_HEADROOM_BYTES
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
                            totalBytes = expectedSize,
                            errorMessage = msg,
                            isRecommendedForDevice = model == recommendModelForDevice()
                        )
                    )
                    return@withContext Result.failure(IOException("STORAGE_FULL: $msg"))
                }

                val targetUrl = overrideUrl ?: model.downloadUrl
                if (!targetUrl.startsWith("https://", ignoreCase = true) && overrideUrl == null) {
                    val msg = "Refusing non-HTTPS model URL: $targetUrl"
                    updateStatus(
                        model,
                        ModelStatusInfo(
                            model = model,
                            state = ModelState.ERROR,
                            errorMessage = msg,
                            isRecommendedForDevice = model == recommendModelForDevice()
                        )
                    )
                    return@withContext Result.failure(SecurityException(msg))
                }

                val part = tempFile(model)
                runCatching { part.delete() }

                val request = Request.Builder()
                    .url(targetUrl)
                    .get()
                    .build()

                val call = okHttpClient.newCall(request)
                activeCalls[model] = call

                try {
                    val startInfo = ModelStatusInfo(
                        model = model,
                        state = ModelState.DOWNLOADING,
                        downloadedBytes = 0L,
                        totalBytes = model.sizeBytes,
                        progressPercent = 0,
                        isRecommendedForDevice = model == recommendModelForDevice()
                    )
                    updateStatus(model, startInfo)
                    onProgress(startInfo)

                    call.execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IOException("HTTP ${response.code} saat mengunduh model ${model.id}")
                        }
                        val body = response.body
                            ?: throw IOException("Respons server kosong saat mengunduh model ${model.id}")

                        val totalBytes = body.contentLength().takeIf { it > 0L } ?: model.sizeBytes
                        val digest = MessageDigest.getInstance("SHA-256")
                        var downloaded = 0L
                        var lastReportedBytes = 0L

                        FileOutputStream(part).use { out ->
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
                                    digest.update(buffer, 0, read)
                                    downloaded += read

                                    if (downloaded - lastReportedBytes >= PROGRESS_STEP_BYTES || downloaded == totalBytes) {
                                        lastReportedBytes = downloaded
                                        val pct = if (totalBytes > 0L) {
                                            ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                                        } else 0
                                        val tick = ModelStatusInfo(
                                            model = model,
                                            state = ModelState.DOWNLOADING,
                                            downloadedBytes = downloaded,
                                            totalBytes = totalBytes,
                                            progressPercent = pct,
                                            isRecommendedForDevice = model == recommendModelForDevice()
                                        )
                                        updateStatus(model, tick)
                                        onProgress(tick)
                                    }
                                }
                                out.flush()
                                out.fd.sync()
                            }
                        }

                        val verifyingInfo = ModelStatusInfo(
                            model = model,
                            state = ModelState.VERIFYING,
                            downloadedBytes = downloaded,
                            totalBytes = downloaded,
                            progressPercent = 99,
                            isRecommendedForDevice = model == recommendModelForDevice()
                        )
                        updateStatus(model, verifyingInfo)
                        onProgress(verifyingInfo)

                        val computedSha = digest.digest().toHexString()
                        if (!computedSha.equals(expectedSha, ignoreCase = true)) {
                            throw SecurityException(
                                "Validasi SHA-256 gagal untuk ${model.id}. " +
                                    "Diharapkan ${expectedSha.take(12)}..., diterima ${computedSha.take(12)}..."
                            )
                        }

                        if (part.length() != expectedSize) {
                            throw IOException(
                                "Ukuran file model tidak sesuai (${part.length()} vs $expectedSize bytes)"
                            )
                        }

                        moveAtomically(part, existing)

                        val readyInfo = ModelStatusInfo(
                            model = model,
                            state = ModelState.READY,
                            downloadedBytes = existing.length(),
                            totalBytes = existing.length(),
                            progressPercent = 100,
                            filePath = existing.absolutePath,
                            isRecommendedForDevice = model == recommendModelForDevice()
                        )
                        updateStatus(model, readyInfo)
                        onProgress(readyInfo)
                        Result.success(existing)
                    }
                } catch (ce: CancellationException) {
                    runCatching { part.delete() }
                    val resetInfo = ModelStatusInfo(
                        model = model,
                        state = ModelState.NOT_DOWNLOADED,
                        downloadedBytes = 0L,
                        totalBytes = model.sizeBytes,
                        progressPercent = 0,
                        errorMessage = "Download dibatalkan",
                        isRecommendedForDevice = model == recommendModelForDevice()
                    )
                    updateStatus(model, resetInfo)
                    onProgress(resetInfo)
                    Result.failure(ce)
                } catch (t: Throwable) {
                    runCatching { part.delete() }
                    val msg = t.message ?: "Gagal mengunduh model ${model.id}"
                    InstaFlowLog.e(TAG, "Model download failed for ${model.id}", t)
                    val errInfo = ModelStatusInfo(
                        model = model,
                        state = ModelState.ERROR,
                        downloadedBytes = 0L,
                        totalBytes = model.sizeBytes,
                        progressPercent = 0,
                        errorMessage = msg,
                        isRecommendedForDevice = model == recommendModelForDevice()
                    )
                    updateStatus(model, errInfo)
                    onProgress(errInfo)
                    Result.failure(t)
                } finally {
                    activeCalls.remove(model)
                    activeCancelFlags.remove(model, cancelFlag)
                }
            }
        }
    }

    fun cancelDownload(model: WhisperModelId) {
        activeCancelFlags[model]?.set(true)
        activeCalls[model]?.cancel()
    }

    suspend fun deleteModel(model: WhisperModelId): Boolean = withContext(Dispatchers.IO) {
        cancelDownload(model)
        val deletedMain = modelFile(model).let { !it.exists() || it.delete() }
        val deletedPart = tempFile(model).let { !it.exists() || it.delete() }
        val info = ModelStatusInfo(
            model = model,
            state = ModelState.NOT_DOWNLOADED,
            downloadedBytes = 0L,
            totalBytes = model.sizeBytes,
            progressPercent = 0,
            isRecommendedForDevice = model == recommendModelForDevice()
        )
        updateStatus(model, info)
        deletedMain && deletedPart
    }

    suspend fun getStorageUsageBytes(): Long = withContext(Dispatchers.IO) {
        if (!modelsDir.exists()) return@withContext 0L
        modelsDir.listFiles()
            ?.filter { it.isFile }
            ?.sumOf { it.length() }
            ?: 0L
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
