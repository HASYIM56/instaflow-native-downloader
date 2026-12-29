package com.instaflow.hasyim56.subtitle.tinyasr

import com.instaflow.hasyim56.core.logging.InstaFlowLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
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
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.min

data class TinyAsrDownloadProgress(
    val artifactId: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val progressPercent: Int,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val retryAttempt: Int = 0,
    val maxRetries: Int = 0,
    val isResumed: Boolean = false,
    val verifying: Boolean = false,
    val statusMessage: String? = null
)

/**
 * Resilient downloader and integrity validator for the TinyASR Lightweight model bundle
 * (`id-ms.tzf.gz`, `en-es-it-pt.tzf.gz`, and `silero_vad.onnx.gz`).
 *
 * Keeps existing Whisper.cpp model paths and download behavior completely isolated.
 */
class TinyAsrBundleManager(
    val bundleDir: File,
    okHttpClient: OkHttpClient,
    private val availableStorageBytesProvider: (File) -> Long = { Long.MAX_VALUE },
    private val artifactsProvider: () -> List<TinyAsrSpec.ArtifactSpec> = { TinyAsrSpec.REQUIRED_ARTIFACTS },
    private val overrideUrlProvider: ((TinyAsrSpec.ArtifactSpec) -> String)? = null,
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val baseRetryDelayMs: Long = DEFAULT_BASE_RETRY_DELAY_MS,
    private val maxRetryDelayMs: Long = DEFAULT_MAX_RETRY_DELAY_MS,
    private val jitterProvider: (Long) -> Long = { bound ->
        if (bound <= 0L) 0L else ThreadLocalRandom.current().nextLong(0L, bound + 1L)
    },
    useDedicatedTimeouts: Boolean = true
) {
    companion object {
        private const val TAG = "TinyAsrBundleManager"
        private const val BUFFER_SIZE = 32 * 1024
        private const val STORAGE_HEADROOM_BYTES = 48L * 1024L * 1024L
        private const val PROGRESS_STEP_BYTES = 128L * 1024L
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

    private data class ResumeMeta(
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

    private class RetryableException(
        message: String,
        cause: Throwable? = null,
        val retryAfterMs: Long? = null,
        val resetPartial: Boolean = false
    ) : IOException(message, cause)

    private val downloadClient: OkHttpClient = okHttpClient.newBuilder()
        // Avoid short global call timeouts on slow mobile connections.
        .callTimeout(0L, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .apply {
            if (useDedicatedTimeouts) {
                connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
                readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
                writeTimeout(WRITE_TIMEOUT_SEC, TimeUnit.SECONDS)
            }
        }
        .build()

    private val downloadMutex = Mutex()
    private val activeCancelFlag = AtomicBoolean(false)
    private val activeCall = AtomicReference<Call?>(null)

    fun manifestFile(): File = File(bundleDir, TinyAsrSpec.BUNDLE_MANIFEST_FILE_NAME)

    fun extractedFile(artifact: TinyAsrSpec.ArtifactSpec): File = File(bundleDir, artifact.extractedFileName)

    private fun partArchiveFile(artifact: TinyAsrSpec.ArtifactSpec): File =
        File(bundleDir, "${artifact.archiveFileName}.part")

    private fun partMetaFile(artifact: TinyAsrSpec.ArtifactSpec): File =
        File(bundleDir, "${artifact.archiveFileName}.part.meta")

    private fun extractTempFile(artifact: TinyAsrSpec.ArtifactSpec): File =
        File(bundleDir, "${artifact.extractedFileName}.extract.tmp")

    fun isBundleReady(): Boolean {
        val manifest = manifestFile()
        if (!manifest.isFile || manifest.length() <= 0L) return false
        return artifactsProvider().all { artifact ->
            val f = extractedFile(artifact)
            f.isFile && f.length() >= artifact.minExtractedSizeBytes
        }
    }

    fun installedBytes(): Long {
        if (!bundleDir.isDirectory) return 0L
        return bundleDir.listFiles()
            ?.filter { it.isFile }
            ?.sumOf { it.length() }
            ?: 0L
    }

    fun partialBytes(): Long {
        if (!bundleDir.isDirectory) return 0L
        return artifactsProvider().sumOf { artifact ->
            val p = partArchiveFile(artifact)
            if (p.isFile) p.length() else 0L
        }
    }

    fun cancelDownload() {
        activeCancelFlag.set(true)
        activeCall.get()?.cancel()
    }

    suspend fun deleteBundle(): Boolean = withContext(Dispatchers.IO) {
        cancelDownload()
        if (!bundleDir.exists()) return@withContext true
        bundleDir.deleteRecursively()
    }

    suspend fun downloadBundle(
        onProgress: suspend (TinyAsrDownloadProgress) -> Unit = {}
    ): Result<File> = downloadMutex.withLock {
        withContext(Dispatchers.IO) {
            activeCancelFlag.set(false)
            if (!bundleDir.exists() && !bundleDir.mkdirs()) {
                return@withContext Result.failure(
                    IOException("Tidak dapat membuat direktori model TinyASR: ${bundleDir.absolutePath}")
                )
            }

            val artifacts = artifactsProvider()
            val expectedTotalDownload = artifacts.sumOf { it.approxArchiveSizeBytes }.coerceAtLeast(1L)

            // Reuse existing valid bundle without making any network requests.
            if (isBundleReady()) {
                cleanupAllTempFiles(artifacts)
                onProgress(
                    TinyAsrDownloadProgress(
                        artifactId = "bundle",
                        downloadedBytes = expectedTotalDownload,
                        totalBytes = expectedTotalDownload,
                        progressPercent = 100,
                        statusMessage = "Model TinyASR siap digunakan"
                    )
                )
                return@withContext Result.success(bundleDir)
            }

            // Compute already-present extracted + partial bytes for accurate storage preflight.
            val missingDownloadBytes = artifacts.sumOf { artifact ->
                val extracted = extractedFile(artifact)
                if (extracted.isFile && extracted.length() >= artifact.minExtractedSizeBytes) {
                    0L
                } else {
                    val part = partArchiveFile(artifact)
                    val already = if (part.isFile) part.length().coerceAtMost(artifact.approxArchiveSizeBytes) else 0L
                    (artifact.approxArchiveSizeBytes - already).coerceAtLeast(0L)
                }
            }
            val requiredBytes = missingDownloadBytes + STORAGE_HEADROOM_BYTES
            val availableBytes = availableStorageBytesProvider(bundleDir)
            if (availableBytes < requiredBytes) {
                val needMb = requiredBytes / (1024L * 1024L)
                val freeMb = availableBytes / (1024L * 1024L)
                return@withContext Result.failure(
                    IOException("STORAGE_FULL: Ruang penyimpanan tidak cukup (tersedia ${freeMb} MB, dibutuhkan ${needMb} MB).")
                )
            }

            var completedPriorBytes = 0L
            try {
                for (artifact in artifacts) {
                    coroutineContext.ensureActive()
                    if (activeCancelFlag.get()) {
                        throw CancellationException("Unduhan model TinyASR dibatalkan")
                    }

                    val existingExtracted = extractedFile(artifact)
                    if (existingExtracted.isFile && existingExtracted.length() >= artifact.minExtractedSizeBytes) {
                        completedPriorBytes += artifact.approxArchiveSizeBytes
                        continue
                    }

                    val url = overrideUrlProvider?.invoke(artifact) ?: artifact.downloadUrl
                    if (overrideUrlProvider == null && !url.startsWith("https://", ignoreCase = true)) {
                        throw SecurityException("Refusing non-HTTPS TinyASR model URL: $url")
                    }

                    downloadAndExtractArtifact(
                        artifact = artifact,
                        targetUrl = url,
                        priorBytes = completedPriorBytes,
                        grandTotalBytes = expectedTotalDownload,
                        onProgress = onProgress
                    )
                    completedPriorBytes += artifact.approxArchiveSizeBytes
                }

                writeBundleManifestAtomic(artifacts)
                cleanupAllTempFiles(artifacts)

                onProgress(
                    TinyAsrDownloadProgress(
                        artifactId = "bundle",
                        downloadedBytes = expectedTotalDownload,
                        totalBytes = expectedTotalDownload,
                        progressPercent = 100,
                        statusMessage = "TinyASR Lightweight siap digunakan secara offline"
                    )
                )
                Result.success(bundleDir)
            } catch (ce: CancellationException) {
                cleanupAllTempFiles(artifacts)
                Result.failure(ce)
            } catch (se: SecurityException) {
                cleanupAllTempFiles(artifacts)
                Result.failure(se)
            } catch (t: Throwable) {
                // Keep .part + .part.meta on transient network errors so next attempt resumes!
                InstaFlowLog.e(TAG, "TinyASR bundle download failed", t)
                Result.failure(t)
            } finally {
                activeCall.set(null)
            }
        }
    }

    private suspend fun downloadAndExtractArtifact(
        artifact: TinyAsrSpec.ArtifactSpec,
        targetUrl: String,
        priorBytes: Long,
        grandTotalBytes: Long,
        onProgress: suspend (TinyAsrDownloadProgress) -> Unit
    ) {
        val part = partArchiveFile(artifact)
        val meta = partMetaFile(artifact)
        val existingMeta = readResumeMeta(meta)
        if (part.exists()) {
            val compatible = existingMeta != null &&
                existingMeta.url == targetUrl &&
                part.length() > 0L
            if (!compatible) {
                cleanupArtifactTemp(artifact)
            }
        } else if (meta.exists()) {
            runCatching { meta.delete() }
        }

        var attempt = 0
        var restartedAfterCorruptGzip = false

        while (true) {
            coroutineContext.ensureActive()
            if (activeCancelFlag.get()) {
                throw CancellationException("Unduhan model TinyASR dibatalkan")
            }

            val savedMeta = readResumeMeta(meta)
            val expectedArtifactTotal = savedMeta?.totalBytes?.takeIf { it > 0L } ?: artifact.approxArchiveSizeBytes
            val canResume = part.isFile &&
                savedMeta != null &&
                savedMeta.url == targetUrl &&
                part.length() in 1L until expectedArtifactTotal
            val resumeOffset = if (canResume) part.length() else 0L

            // If a prior interrupted run already completed downloading the archive, go straight to verification.
            if (part.isFile && savedMeta != null && savedMeta.url == targetUrl && savedMeta.totalBytes > 0L && part.length() == savedMeta.totalBytes) {
                val ok = verifyAndExtractArchive(artifact, part, priorBytes, grandTotalBytes, onProgress)
                if (ok) {
                    cleanupArtifactTemp(artifact)
                    return
                }
                cleanupArtifactTemp(artifact)
                if (!restartedAfterCorruptGzip) {
                    restartedAfterCorruptGzip = true
                    continue
                }
                throw SecurityException("Validasi integritas arsip TinyASR gagal untuk ${artifact.archiveFileName}.")
            }

            val reqBuilder = Request.Builder().url(targetUrl).get()
            if (resumeOffset > 0L) {
                reqBuilder.header("Range", "bytes=$resumeOffset-")
                val ifRange = savedMeta?.etag?.takeIf { it.isNotBlank() }
                    ?: savedMeta?.lastModified?.takeIf { it.isNotBlank() }
                if (ifRange != null) {
                    reqBuilder.header("If-Range", ifRange)
                }
            }

            val startOverall = (priorBytes + resumeOffset).coerceAtMost(grandTotalBytes)
            onProgress(
                TinyAsrDownloadProgress(
                    artifactId = artifact.id,
                    downloadedBytes = startOverall,
                    totalBytes = grandTotalBytes,
                    progressPercent = computePct(startOverall, grandTotalBytes),
                    retryAttempt = attempt,
                    maxRetries = maxRetries,
                    isResumed = resumeOffset > 0L,
                    statusMessage = if (resumeOffset > 0L) {
                        "Melanjutkan ${artifact.archiveFileName}..."
                    } else {
                        "Mengunduh ${artifact.archiveFileName}..."
                    }
                )
            )

            val call = downloadClient.newCall(reqBuilder.build())
            activeCall.set(call)
            try {
                val usedResume = call.execute().use { response ->
                    streamResponseToPart(
                        artifact = artifact,
                        targetUrl = targetUrl,
                        response = response,
                        part = part,
                        meta = meta,
                        savedMeta = savedMeta,
                        resumeOffset = resumeOffset,
                        priorBytes = priorBytes,
                        grandTotalBytes = grandTotalBytes,
                        attempt = attempt,
                        onProgress = onProgress
                    )
                }

                val ok = verifyAndExtractArchive(artifact, part, priorBytes, grandTotalBytes, onProgress)
                if (ok) {
                    cleanupArtifactTemp(artifact)
                    return
                }

                cleanupArtifactTemp(artifact)
                if (usedResume && !restartedAfterCorruptGzip) {
                    restartedAfterCorruptGzip = true
                    InstaFlowLog.w(TAG, "Resumed archive failed integrity check (${artifact.archiveFileName}); restarting from 0")
                    continue
                }
                throw SecurityException("Validasi integritas atau dekompresi gzip gagal untuk ${artifact.archiveFileName}.")
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (activeCancelFlag.get()) {
                    throw CancellationException("Unduhan model TinyASR dibatalkan")
                }
                if (t is RetryableException && t.resetPartial) {
                    cleanupArtifactTemp(artifact)
                }
                if (!isRetryableError(t) || attempt >= maxRetries) {
                    throw t
                }
                attempt += 1
                val delayMs = (t as? RetryableException)?.retryAfterMs ?: computeRetryDelayMs(attempt)
                val delaySec = ((delayMs + 999L) / 1000L).coerceAtLeast(1L)
                val curPartBytes = if (part.isFile) part.length() else 0L
                val curOverall = (priorBytes + curPartBytes).coerceAtMost(grandTotalBytes)
                onProgress(
                    TinyAsrDownloadProgress(
                        artifactId = artifact.id,
                        downloadedBytes = curOverall,
                        totalBytes = grandTotalBytes,
                        progressPercent = computePct(curOverall, grandTotalBytes),
                        retryAttempt = attempt,
                        maxRetries = maxRetries,
                        isResumed = curPartBytes > 0L,
                        statusMessage = "${retryReason(t)} · Mencoba ulang ($attempt/$maxRetries) dalam ${delaySec} dtk..."
                    )
                )
                delay(delayMs)
            } finally {
                activeCall.compareAndSet(call, null)
            }
        }
    }

    private suspend fun streamResponseToPart(
        artifact: TinyAsrSpec.ArtifactSpec,
        targetUrl: String,
        response: Response,
        part: File,
        meta: File,
        savedMeta: ResumeMeta?,
        resumeOffset: Long,
        priorBytes: Long,
        grandTotalBytes: Long,
        attempt: Int,
        onProgress: suspend (TinyAsrDownloadProgress) -> Unit
    ): Boolean {
        val code = response.code
        if (code == 416 && resumeOffset > 0L) {
            if (part.isFile && savedMeta != null && part.length() == savedMeta.totalBytes) {
                return true
            }
            throw RetryableException("HTTP 416 Range mismatch; restarting", resetPartial = true)
        }
        if (code in RETRYABLE_HTTP_CODES) {
            throw RetryableException(
                message = "HTTP $code saat mengunduh ${artifact.archiveFileName}",
                retryAfterMs = parseRetryAfterMs(response.header("Retry-After"))
            )
        }
        if (!response.isSuccessful) {
            throw IOException("HTTP $code saat mengunduh ${artifact.archiveFileName}")
        }
        val body = response.body ?: throw RetryableException("Respons kosong untuk ${artifact.archiveFileName}")

        val responseEtag = response.header("ETag")
        val responseLastModified = response.header("Last-Modified")

        val appendMode: Boolean
        var downloaded: Long
        val artifactTotal: Long
        val hasKnownTotal: Boolean
        if (code == 206 && resumeOffset > 0L) {
            val range = parseContentRange(response.header("Content-Range"))
            val sourceChanged = !savedMeta?.etag.isNullOrBlank() &&
                !responseEtag.isNullOrBlank() &&
                savedMeta?.etag != responseEtag
            if (sourceChanged || range == null || range.start != resumeOffset) {
                throw RetryableException("Range atau ETag berubah; mengulang dari awal", resetPartial = true)
            }
            appendMode = true
            downloaded = resumeOffset
            val contentLen = body.contentLength()
            hasKnownTotal = (range.total != null && range.total > 0L) || contentLen > 0L
            artifactTotal = range.total?.takeIf { it > 0L } ?: (resumeOffset + contentLen.coerceAtLeast(0L))
        } else {
            appendMode = false
            downloaded = 0L
            val contentLen = body.contentLength()
            hasKnownTotal = contentLen > 0L
            artifactTotal = contentLen.takeIf { it > 0L } ?: artifact.approxArchiveSizeBytes
        }

        writeResumeMeta(
            meta,
            ResumeMeta(
                url = targetUrl,
                etag = responseEtag ?: savedMeta?.etag.takeIf { appendMode },
                lastModified = responseLastModified ?: savedMeta?.lastModified.takeIf { appendMode },
                totalBytes = if (hasKnownTotal) artifactTotal else 0L
            )
        )

        val sessionStartNs = System.nanoTime()
        var sessionBytes = 0L
        var lastReportNs = sessionStartNs
        var lastReportedBytes = downloaded
        var smoothedSpeed = 0L

        FileOutputStream(part, appendMode).use { out ->
            body.byteStream().use { input ->
                val buf = ByteArray(BUFFER_SIZE)
                while (true) {
                    coroutineContext.ensureActive()
                    if (activeCancelFlag.get()) {
                        throw CancellationException("Unduhan model TinyASR dibatalkan")
                    }
                    val read = input.read(buf)
                    if (read == -1) break
                    out.write(buf, 0, read)
                    downloaded += read
                    sessionBytes += read

                    val nowNs = System.nanoTime()
                    val elapsedMs = (nowNs - lastReportNs) / 1_000_000L
                    if (downloaded - lastReportedBytes >= PROGRESS_STEP_BYTES ||
                        elapsedMs >= PROGRESS_INTERVAL_MS ||
                        (hasKnownTotal && downloaded == artifactTotal)
                    ) {
                        val totalSec = ((nowNs - sessionStartNs) / 1_000_000_000.0).coerceAtLeast(0.001)
                        val instantSpeed = (sessionBytes / totalSec).toLong()
                        smoothedSpeed = if (smoothedSpeed <= 0L) {
                            instantSpeed
                        } else {
                            ((smoothedSpeed * 7L) + (instantSpeed * 3L)) / 10L
                        }
                        val overallDone = (priorBytes + downloaded).coerceAtMost(grandTotalBytes)
                        val etaSec = if (smoothedSpeed > 0L && grandTotalBytes > overallDone) {
                            (grandTotalBytes - overallDone + smoothedSpeed - 1L) / smoothedSpeed
                        } else {
                            null
                        }
                        lastReportedBytes = downloaded
                        lastReportNs = nowNs

                        onProgress(
                            TinyAsrDownloadProgress(
                                artifactId = artifact.id,
                                downloadedBytes = overallDone,
                                totalBytes = grandTotalBytes,
                                progressPercent = computePct(overallDone, grandTotalBytes),
                                speedBytesPerSec = smoothedSpeed,
                                etaSeconds = etaSec,
                                retryAttempt = attempt,
                                maxRetries = maxRetries,
                                isResumed = appendMode,
                                statusMessage = if (appendMode) {
                                    "Melanjutkan ${artifact.archiveFileName}..."
                                } else {
                                    "Mengunduh ${artifact.archiveFileName}..."
                                }
                            )
                        )
                    }
                }
                out.flush()
                runCatching { out.fd.sync() }
            }
        }

        if (hasKnownTotal && artifactTotal > 0L && downloaded < artifactTotal) {
            throw RetryableException("Koneksi terputus sebelum selesai ($downloaded / $artifactTotal bytes)")
        }
        return appendMode
    }

    private suspend fun verifyAndExtractArchive(
        artifact: TinyAsrSpec.ArtifactSpec,
        archiveFile: File,
        priorBytes: Long,
        grandTotalBytes: Long,
        onProgress: suspend (TinyAsrDownloadProgress) -> Unit
    ): Boolean {
        if (!archiveFile.isFile || archiveFile.length() < 18L) {
            return false
        }
        val overallNow = (priorBytes + archiveFile.length()).coerceAtMost(grandTotalBytes)
        onProgress(
            TinyAsrDownloadProgress(
                artifactId = artifact.id,
                downloadedBytes = overallNow,
                totalBytes = grandTotalBytes,
                progressPercent = computePct(overallNow, grandTotalBytes),
                verifying = true,
                statusMessage = "Memverifikasi & mengekstrak ${artifact.archiveFileName}..."
            )
        )

        // Verify optional SHA-256 checksum on archive when provided.
        val expectedSha = artifact.optionalSha256?.takeIf { it.isNotBlank() }
        if (expectedSha != null) {
            val actualSha = computeSha256(archiveFile)
            if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                InstaFlowLog.w(TAG, "SHA-256 mismatch for ${artifact.archiveFileName}")
                return false
            }
        }

        // Verify GZIP magic header (0x1F 0x8B).
        val magic = ByteArray(2)
        val headerRead = FileInputStream(archiveFile).use { it.read(magic) }
        if (headerRead < 2 || magic[0] != 0x1F.toByte() || magic[1] != 0x8B.toByte()) {
            InstaFlowLog.w(TAG, "Invalid GZIP magic header for ${artifact.archiveFileName}")
            return false
        }

        val tmpOut = extractTempFile(artifact)
        return try {
            // Streaming GZIPInputStream validates CRC32 + trailer on EOF.
            GZIPInputStream(FileInputStream(archiveFile), BUFFER_SIZE).use { gz ->
                FileOutputStream(tmpOut, false).use { out ->
                    val buf = ByteArray(BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        if (activeCancelFlag.get()) {
                            throw CancellationException("Unduhan model TinyASR dibatalkan")
                        }
                        val read = gz.read(buf)
                        if (read == -1) break
                        out.write(buf, 0, read)
                    }
                    out.flush()
                    runCatching { out.fd.sync() }
                }
            }
            if (!tmpOut.isFile || tmpOut.length() < artifact.minExtractedSizeBytes) {
                InstaFlowLog.w(TAG, "Extracted size too small for ${artifact.extractedFileName}: ${tmpOut.length()}")
                runCatching { tmpOut.delete() }
                return false
            }
            moveAtomically(tmpOut, extractedFile(artifact))
            true
        } catch (ce: CancellationException) {
            runCatching { tmpOut.delete() }
            throw ce
        } catch (t: Throwable) {
            InstaFlowLog.w(TAG, "GZIP extraction/integrity validation failed for ${artifact.archiveFileName}", t)
            runCatching { tmpOut.delete() }
            false
        }
    }

    private fun writeBundleManifestAtomic(artifacts: List<TinyAsrSpec.ArtifactSpec>) {
        val obj = JSONObject().apply {
            put("engine", TinyAsrSpec.ENGINE_ID)
            put("modelId", TinyAsrSpec.MODEL_ID)
            put("license", TinyAsrSpec.LICENSE_SPDX)
            put("licenseUrl", TinyAsrSpec.LICENSE_URL)
            put("repoUrl", TinyAsrSpec.REPO_URL)
            put("modelRepoUrl", TinyAsrSpec.MODEL_REPO_URL)
            put("updatedAtMs", System.currentTimeMillis())
            val filesObj = JSONObject()
            artifacts.forEach { artifact ->
                val f = extractedFile(artifact)
                filesObj.put(artifact.extractedFileName, f.length())
            }
            put("files", filesObj)
        }
        val tmpManifest = File(bundleDir, "${TinyAsrSpec.BUNDLE_MANIFEST_FILE_NAME}.tmp")
        tmpManifest.writeText(obj.toString(2), Charsets.UTF_8)
        moveAtomically(tmpManifest, manifestFile())
    }

    private fun cleanupArtifactTemp(artifact: TinyAsrSpec.ArtifactSpec) {
        runCatching { partArchiveFile(artifact).delete() }
        runCatching { partMetaFile(artifact).delete() }
        runCatching { extractTempFile(artifact).delete() }
    }

    private fun cleanupAllTempFiles(artifacts: List<TinyAsrSpec.ArtifactSpec>) {
        artifacts.forEach { cleanupArtifactTemp(it) }
        runCatching { File(bundleDir, "${TinyAsrSpec.BUNDLE_MANIFEST_FILE_NAME}.tmp").delete() }
    }

    private fun readResumeMeta(file: File): ResumeMeta? {
        if (!file.isFile) return null
        return runCatching {
            val props = Properties()
            FileInputStream(file).use { props.load(it) }
            val url = props.getProperty("url")?.takeIf { it.isNotBlank() } ?: return null
            ResumeMeta(
                url = url,
                etag = props.getProperty("etag")?.takeIf { it.isNotBlank() },
                lastModified = props.getProperty("lastModified")?.takeIf { it.isNotBlank() },
                totalBytes = props.getProperty("totalBytes")?.toLongOrNull() ?: 0L
            )
        }.getOrNull()
    }

    private fun writeResumeMeta(file: File, meta: ResumeMeta) {
        runCatching {
            val props = Properties().apply {
                setProperty("url", meta.url)
                if (!meta.etag.isNullOrBlank()) setProperty("etag", meta.etag)
                if (!meta.lastModified.isNullOrBlank()) setProperty("lastModified", meta.lastModified)
                setProperty("totalBytes", meta.totalBytes.toString())
            }
            FileOutputStream(file, false).use { out ->
                props.store(out, "tinyasr-model-resume")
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
            is RetryableException,
            is SocketTimeoutException,
            is InterruptedIOException -> true
            is IOException -> {
                val msg = t.message.orEmpty()
                !msg.contains("STORAGE_FULL", ignoreCase = true) &&
                    !Regex("\\bHTTP\\s+(400|401|403|404|410)\\b").containsMatchIn(msg)
            }
            else -> false
        }
    }

    private fun retryReason(t: Throwable): String = when (t) {
        is SocketTimeoutException -> "Koneksi timeout"
        is InterruptedIOException -> "Transfer terputus"
        else -> t.message?.takeIf { it.isNotBlank() && it.length < 80 } ?: "Gangguan koneksi"
    }

    private fun computePct(done: Long, total: Long): Int {
        if (total <= 0L) return 0
        return ((done * 100L) / total).toInt().coerceIn(0, 99)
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
            throw IOException("Gagal memindahkan file model TinyASR ke lokasi final")
        }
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
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
