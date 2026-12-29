package com.instaflow.hasyim56.subtitle.translation

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.subtitle.model.SubtitleSegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min

class TranslationException(
    val code: String,
    message: String,
    val retryable: Boolean = false,
    cause: Throwable? = null
) : RuntimeException(message, cause)

interface TranslationEngine {
    val providerId: String
    val providerDisplayName: String
    val isRemote: Boolean

    suspend fun isLanguagePairSupported(sourceCode: String, targetCode: String): Boolean
    suspend fun isLanguageModelDownloaded(languageCode: String): Boolean
    suspend fun deleteLanguageModel(languageCode: String): Boolean
    suspend fun translateSegments(
        segments: List<SubtitleSegment>,
        sourceLanguageCode: String,
        targetLanguageCode: String,
        onProgress: suspend (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): List<SubtitleSegment>
}

interface TranslatorSession : AutoCloseable {
    suspend fun ensureModelReady()
    suspend fun translateText(text: String): String
}

interface MlKitBackend {
    fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession
    suspend fun isModelDownloaded(mlKitLang: String): Boolean
    suspend fun deleteModel(mlKitLang: String): Boolean
}

interface TranslationEnvironment {
    fun isNetworkAvailable(): Boolean?
    fun availableStorageBytes(): Long?
}

object NoOpTranslationEnvironment : TranslationEnvironment {
    override fun isNetworkAvailable(): Boolean? = null
    override fun availableStorageBytes(): Long? = null
}

class AndroidTranslationEnvironment(
    private val context: Context
) : TranslationEnvironment {
    override fun isNetworkAvailable(): Boolean? {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            val activeNetwork = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrNull()
    }

    override fun availableStorageBytes(): Long? {
        return runCatching {
            val dir = context.filesDir ?: return null
            if (!dir.exists()) dir.mkdirs()
            StatFs(dir.absolutePath).availableBytes
        }.getOrNull()
    }
}

internal data class TranslationFailureAnalysis(
    val rootCause: Throwable,
    val mlKitErrorCode: Int?,
    val mlKitErrorName: String?,
    val chainSummary: String,
    val actionableDetail: String,
    val isGenericWrapper: Boolean,
    val isLikelyOffline: Boolean,
    val isStorageError: Boolean,
    val isHashMismatch: Boolean,
    val isRetryable: Boolean
)

internal object TranslationDiagnostics {
    private const val MAX_CHAIN_DEPTH = 8
    private const val MAX_MSG_LENGTH = 180
    private val GENERIC_TASKS_WRAPPER_RE = Regex(
        pattern = """\d+\s+out\s+of\s+\d+\s+underlying\s+tasks?\s+failed""",
        option = RegexOption.IGNORE_CASE
    )

    fun isGenericWrapperMessage(message: String?): Boolean {
        val trimmed = message?.trim().orEmpty()
        return trimmed.isEmpty() || GENERIC_TASKS_WRAPPER_RE.containsMatchIn(trimmed)
    }

    fun mlKitErrorCodeName(code: Int): String {
        return when (code) {
            MlKitException.UNKNOWN -> "UNKNOWN"
            MlKitException.CANCELLED -> "CANCELLED"
            MlKitException.INVALID_ARGUMENT -> "INVALID_ARGUMENT"
            MlKitException.DEADLINE_EXCEEDED -> "DEADLINE_EXCEEDED"
            MlKitException.NOT_FOUND -> "NOT_FOUND"
            MlKitException.ALREADY_EXISTS -> "ALREADY_EXISTS"
            MlKitException.PERMISSION_DENIED -> "PERMISSION_DENIED"
            MlKitException.RESOURCE_EXHAUSTED -> "RESOURCE_EXHAUSTED"
            MlKitException.FAILED_PRECONDITION -> "FAILED_PRECONDITION"
            MlKitException.ABORTED -> "ABORTED"
            MlKitException.OUT_OF_RANGE -> "OUT_OF_RANGE"
            MlKitException.UNIMPLEMENTED -> "UNIMPLEMENTED"
            MlKitException.INTERNAL -> "INTERNAL"
            MlKitException.UNAVAILABLE -> "UNAVAILABLE"
            MlKitException.DATA_LOSS -> "DATA_LOSS"
            MlKitException.UNAUTHENTICATED -> "UNAUTHENTICATED"
            MlKitException.NETWORK_ISSUE -> "NETWORK_ISSUE"
            MlKitException.NOT_ENOUGH_SPACE -> "NOT_ENOUGH_SPACE"
            MlKitException.MODEL_HASH_MISMATCH -> "MODEL_HASH_MISMATCH"
            else -> "CODE_$code"
        }
    }

    fun analyze(error: Throwable): TranslationFailureAnalysis {
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        val nodes = ArrayList<Throwable>(MAX_CHAIN_DEPTH)
        val queue = ArrayDeque<Throwable>()
        queue.addLast(error)

        while (queue.isNotEmpty() && nodes.size < MAX_CHAIN_DEPTH) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue
            nodes.add(current)
            val nextCause = current.cause
            if (nextCause != null && nextCause !in visited) {
                queue.addLast(nextCause)
            }
            val suppressedList = runCatching { current.suppressed }.getOrNull().orEmpty()
            for (sup in suppressedList) {
                if (sup != null && sup !in visited) {
                    queue.addLast(sup)
                }
            }
        }

        val mlKitNode = nodes.firstOrNull { it is MlKitException } as? MlKitException
        val mlKitCode = mlKitNode?.errorCode
        val mlKitName = mlKitCode?.let { mlKitErrorCodeName(it) }

        val nonGenericNode = nodes.lastOrNull { node ->
            node is MlKitException || !isGenericWrapperMessage(node.message)
        } ?: nodes.last()

        val rootCause = mlKitNode ?: nonGenericNode
        val topGeneric = isGenericWrapperMessage(error.message)

        val chainSummary = nodes.joinToString(" -> ") { node ->
            val cls = node.javaClass.simpleName.ifBlank { node.javaClass.name }
            val codeTag = if (node is MlKitException) {
                "[${mlKitErrorCodeName(node.errorCode)}(${node.errorCode})]"
            } else {
                ""
            }
            val msg = sanitizeMessage(node.message)
            if (msg.isNotEmpty()) "$cls$codeTag('$msg')" else "$cls$codeTag"
        }

        val combinedLower = nodes.joinToString(" ") {
            "${it.javaClass.simpleName} ${it.message.orEmpty()}"
        }.lowercase()

        val isLikelyOffline = mlKitCode == MlKitException.NETWORK_ISSUE &&
            (combinedLower.contains("offline") ||
                combinedLower.contains("no internet") ||
                combinedLower.contains("unknownhost") ||
                combinedLower.contains("unable to resolve host")) ||
            nodes.any { it is UnknownHostException } ||
            combinedLower.contains("offline") ||
            combinedLower.contains("no internet") ||
            combinedLower.contains("tidak ada koneksi")

        val isStorageError = mlKitCode == MlKitException.NOT_ENOUGH_SPACE ||
            mlKitCode == MlKitException.RESOURCE_EXHAUSTED ||
            combinedLower.contains("enospc") ||
            combinedLower.contains("not enough space") ||
            combinedLower.contains("no space left") ||
            combinedLower.contains("failed to create directory")

        val isHashMismatch = mlKitCode == MlKitException.MODEL_HASH_MISMATCH ||
            combinedLower.contains("hash mismatch") ||
            combinedLower.contains("checksum")

        val isRetryable = when (mlKitCode) {
            MlKitException.INVALID_ARGUMENT,
            MlKitException.PERMISSION_DENIED,
            MlKitException.UNAUTHENTICATED,
            MlKitException.UNIMPLEMENTED,
            MlKitException.NOT_FOUND,
            MlKitException.ALREADY_EXISTS,
            MlKitException.FAILED_PRECONDITION,
            MlKitException.OUT_OF_RANGE,
            MlKitException.NOT_ENOUGH_SPACE,
            MlKitException.RESOURCE_EXHAUSTED,
            MlKitException.CANCELLED -> false

            MlKitException.NETWORK_ISSUE,
            MlKitException.UNAVAILABLE,
            MlKitException.DEADLINE_EXCEEDED,
            MlKitException.ABORTED,
            MlKitException.MODEL_HASH_MISMATCH,
            MlKitException.DATA_LOSS,
            MlKitException.INTERNAL,
            MlKitException.UNKNOWN -> true

            null -> !isStorageError || combinedLower.contains("failed to create directory")
            else -> false
        }

        val rootMsg = sanitizeMessage(rootCause.message)
        val actionableDetail = when {
            rootMsg.isNotEmpty() && !isGenericWrapperMessage(rootMsg) -> rootMsg
            mlKitName != null -> "ML Kit error $mlKitName ($mlKitCode)"
            else -> rootCause.javaClass.simpleName.ifBlank { "Kesalahan tidak diketahui" }
        }

        return TranslationFailureAnalysis(
            rootCause = rootCause,
            mlKitErrorCode = mlKitCode,
            mlKitErrorName = mlKitName,
            chainSummary = chainSummary,
            actionableDetail = actionableDetail,
            isGenericWrapper = topGeneric,
            isLikelyOffline = isLikelyOffline,
            isStorageError = isStorageError,
            isHashMismatch = isHashMismatch,
            isRetryable = isRetryable
        )
    }

    fun formatModelDownloadUserMessage(
        sourceCode: String,
        targetCode: String,
        analysis: TranslationFailureAnalysis,
        srcDownloaded: Boolean?,
        dstDownloaded: Boolean?
    ): String {
        val pair = "$sourceCode -> $targetCode"
        val codeSuffix = if (analysis.mlKitErrorName != null && analysis.mlKitErrorCode != null) {
            " [${analysis.mlKitErrorName}/${analysis.mlKitErrorCode}]"
        } else {
            ""
        }
        val missingHint = buildMissingModelHint(sourceCode, targetCode, srcDownloaded, dstDownloaded)

        return when {
            analysis.isStorageError && analysis.mlKitErrorCode == MlKitException.NOT_ENOUGH_SPACE ->
                "Gagal mengunduh paket bahasa terjemahan ($pair)$codeSuffix: ruang penyimpanan internal tidak mencukupi (~30-60 MB dibutuhkan). Kosongkan penyimpanan lalu coba lagi."
            analysis.isHashMismatch ->
                "Gagal mengunduh paket bahasa terjemahan ($pair)$codeSuffix: verifikasi integritas paket gagal (korup). Periksa koneksi lalu ketuk 'Ulangi Proses Subtitle'."
            analysis.isLikelyOffline ->
                "Tidak ada koneksi internet untuk mengunduh paket bahasa terjemahan ($pair)$missingHint$codeSuffix. Sambungkan ke Wi-Fi atau data seluler lalu ketuk 'Ulangi Proses Subtitle'."
            analysis.mlKitErrorCode == MlKitException.NETWORK_ISSUE ||
                analysis.rootCause is SocketTimeoutException ||
                analysis.rootCause is IOException ->
                "Gagal mengunduh paket bahasa terjemahan ($pair)$codeSuffix: gangguan jaringan (${analysis.actionableDetail}). Periksa koneksi internet, VPN, atau firewall lalu coba lagi."
            analysis.mlKitErrorCode == MlKitException.UNAVAILABLE ->
                "Gagal mengunduh paket bahasa terjemahan ($pair)$codeSuffix: layanan Google ML Kit/Play services sementara tidak tersedia (${analysis.actionableDetail}). Pastikan Google Play services aktif lalu coba lagi."
            analysis.mlKitErrorCode == MlKitException.DEADLINE_EXCEEDED ->
                "Gagal mengunduh paket bahasa terjemahan ($pair)$codeSuffix: waktu unduh habis (${analysis.actionableDetail}). Coba lagi dengan koneksi lebih stabil."
            analysis.isGenericWrapper && analysis.rootCause.message == null && analysis.mlKitErrorCode == null ->
                "Gagal mengunduh paket bahasa terjemahan ($pair)$missingHint: layanan ML Kit gagal tanpa detail tambahan (kemungkinan koneksi terputus, penyimpanan penuh, atau Google Play services dibatasi)."
            else ->
                "Gagal mengunduh paket bahasa terjemahan ($pair)$codeSuffix: ${analysis.actionableDetail}"
        }
    }

    fun formatSegmentUserMessage(analysis: TranslationFailureAnalysis): String {
        val codeSuffix = if (analysis.mlKitErrorName != null && analysis.mlKitErrorCode != null) {
            " [${analysis.mlKitErrorName}/${analysis.mlKitErrorCode}]"
        } else {
            ""
        }
        return "Terjemahan segmen gagal$codeSuffix: ${analysis.actionableDetail}"
    }

    private fun buildMissingModelHint(
        sourceCode: String,
        targetCode: String,
        srcDownloaded: Boolean?,
        dstDownloaded: Boolean?
    ): String {
        val missing = buildList {
            if (srcDownloaded == false) add(sourceCode.uppercase())
            if (dstDownloaded == false) add(targetCode.uppercase())
        }
        return if (missing.isNotEmpty()) " (belum terunduh: ${missing.joinToString(", ")})" else ""
    }

    private fun sanitizeMessage(raw: String?): String {
        return raw
            ?.replace(Regex("""[\r\n\t]+"""), " ")
            ?.trim()
            ?.take(MAX_MSG_LENGTH)
            .orEmpty()
    }
}

class DefaultMlKitBackend : MlKitBackend {
    override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(mlKitSourceLang)
            .setTargetLanguage(mlKitTargetLang)
            .build()
        val translator: Translator = Translation.getClient(options)
        return object : TranslatorSession {
            override suspend fun ensureModelReady() {
                // Allow both Wi-Fi and cellular data so downloads do not fail silently on mobile networks.
                val conditions = DownloadConditions.Builder().build()
                translator.downloadModelIfNeeded(conditions).awaitResult()
            }

            override suspend fun translateText(text: String): String {
                return translator.translate(text).awaitResult()
            }

            override fun close() {
                runCatching { translator.close() }
            }
        }
    }

    override suspend fun isModelDownloaded(mlKitLang: String): Boolean {
        val model = TranslateRemoteModel.Builder(mlKitLang).build()
        return RemoteModelManager.getInstance().isModelDownloaded(model).awaitResult()
    }

    override suspend fun deleteModel(mlKitLang: String): Boolean {
        val model = TranslateRemoteModel.Builder(mlKitLang).build()
        RemoteModelManager.getInstance().deleteDownloadedModel(model).awaitResult()
        return true
    }
}

class MlKitTranslationEngine(
    private val backend: MlKitBackend = DefaultMlKitBackend(),
    private val maxSegmentRetries: Int = 2,
    private val maxModelDownloadRetries: Int = 2,
    private val environment: TranslationEnvironment = NoOpTranslationEnvironment,
    private val baseRetryDelayMs: Long = 500L,
    private val delayFn: suspend (Long) -> Unit = { delay(it) }
) : TranslationEngine {

    override val providerId: String = "mlkit_on_device"
    override val providerDisplayName: String = "ML Kit On-Device Translation"
    override val isRemote: Boolean = false

    // Per-language locks acquired in sorted order to prevent duplicate parallel downloads without deadlocks.
    private val languageMutexes = ConcurrentHashMap<String, Mutex>()

    override suspend fun isLanguagePairSupported(sourceCode: String, targetCode: String): Boolean {
        return mapToMlKitLanguage(sourceCode) != null && mapToMlKitLanguage(targetCode) != null
    }

    override suspend fun isLanguageModelDownloaded(languageCode: String): Boolean {
        val mapped = mapToMlKitLanguage(languageCode) ?: return false
        return runCatching { backend.isModelDownloaded(mapped) }.getOrDefault(false)
    }

    override suspend fun deleteLanguageModel(languageCode: String): Boolean {
        val mapped = mapToMlKitLanguage(languageCode) ?: return false
        return runCatching { backend.deleteModel(mapped) }.getOrDefault(false)
    }

    override suspend fun translateSegments(
        segments: List<SubtitleSegment>,
        sourceLanguageCode: String,
        targetLanguageCode: String,
        onProgress: suspend (completed: Int, total: Int) -> Unit
    ): List<SubtitleSegment> = withContext<List<SubtitleSegment>>(Dispatchers.IO) {
        val normalizedSrc = sourceLanguageCode.trim().lowercase()
        val normalizedDst = targetLanguageCode.trim().lowercase()

        if (segments.isEmpty()) return@withContext emptyList()
        if (normalizedSrc == normalizedDst) {
            return@withContext segments.map { it.copy(translatedText = it.originalText) }
        }

        val mlSrc = mapToMlKitLanguage(normalizedSrc)
            ?: throw TranslationException(
                "UNSUPPORTED_SOURCE_LANGUAGE",
                "Bahasa sumber '$sourceLanguageCode' belum didukung oleh mesin terjemahan."
            )
        val mlDst = mapToMlKitLanguage(normalizedDst)
            ?: throw TranslationException(
                "UNSUPPORTED_TARGET_LANGUAGE",
                "Bahasa target '$targetLanguageCode' belum didukung oleh mesin terjemahan."
            )

        val session = backend.openSession(mlSrc, mlDst)
        try {
            ensureModelsReadyWithGuard(
                session = session,
                mlSrc = mlSrc,
                mlDst = mlDst,
                normalizedSrc = normalizedSrc,
                normalizedDst = normalizedDst
            )

            val total = segments.size
            val translated = ArrayList<SubtitleSegment>(total)
            for ((idx, seg) in segments.withIndex()) {
                coroutineContext.ensureActive()
                val rawOriginal = seg.originalText.trim()
                if (rawOriginal.isEmpty()) {
                    translated.add(seg)
                    onProgress(idx + 1, total)
                    continue
                }

                val translatedText = translateWithRetry(
                    session = session,
                    text = rawOriginal,
                    sourceCode = normalizedSrc,
                    targetCode = normalizedDst,
                    segmentIndex = seg.index
                )
                translated.add(
                    seg.copy(
                        index = seg.index,
                        startMs = seg.startMs,
                        endMs = seg.endMs,
                        originalText = seg.originalText,
                        translatedText = translatedText
                    )
                )
                onProgress(idx + 1, total)
            }
            translated
        } finally {
            runCatching { session.close() }
        }
    }

    private suspend fun ensureModelsReadyWithGuard(
        session: TranslatorSession,
        mlSrc: String,
        mlDst: String,
        normalizedSrc: String,
        normalizedDst: String
    ) {
        withLanguagePairLock(mlSrc, mlDst) {
            coroutineContext.ensureActive()
            val srcDownloaded = safeCheckDownloaded(mlSrc)
            val dstDownloaded = safeCheckDownloaded(mlDst)
            coroutineContext.ensureActive()

            val needsDownload = srcDownloaded != true || dstDownloaded != true
            val networkAvailable = runCatching { environment.isNetworkAvailable() }.getOrNull()
            val availableBytes = runCatching { environment.availableStorageBytes() }.getOrNull()

            if (needsDownload) {
                val missingCount = listOf(srcDownloaded, dstDownloaded).count { it != true }.coerceAtLeast(1)
                val requiredBytes = missingCount * MIN_MODEL_STORAGE_BYTES
                if (networkAvailable == false) {
                    val missingHint = buildList {
                        if (srcDownloaded == false) add(normalizedSrc.uppercase())
                        if (dstDownloaded == false) add(normalizedDst.uppercase())
                    }.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "$normalizedSrc, $normalizedDst"
                    val msg = "Tidak ada koneksi internet untuk mengunduh paket bahasa terjemahan " +
                        "($normalizedSrc -> $normalizedDst, belum terunduh: $missingHint). " +
                        "Sambungkan ke Wi-Fi atau data seluler lalu ketuk 'Ulangi Proses Subtitle'."
                    InstaFlowLog.w(
                        TAG,
                        "stage=translation_model_check provider=$providerId pair=$normalizedSrc->$normalizedDst " +
                            "srcDownloaded=$srcDownloaded dstDownloaded=$dstDownloaded network=false " +
                            "availableBytes=$availableBytes reason=OFFLINE"
                    )
                    throw TranslationException(
                        code = "TRANSLATION_MODEL_DOWNLOAD_FAILED",
                        message = msg,
                        retryable = true
                    )
                }
                if (availableBytes != null && availableBytes < requiredBytes) {
                    val needMb = requiredBytes / (1024L * 1024L)
                    val freeMb = availableBytes / (1024L * 1024L)
                    val msg = "Ruang penyimpanan internal tidak cukup untuk mengunduh paket bahasa terjemahan " +
                        "($normalizedSrc -> $normalizedDst). Tersedia ${freeMb} MB, dibutuhkan sekitar ${needMb} MB."
                    InstaFlowLog.w(
                        TAG,
                        "stage=translation_model_check provider=$providerId pair=$normalizedSrc->$normalizedDst " +
                            "srcDownloaded=$srcDownloaded dstDownloaded=$dstDownloaded network=$networkAvailable " +
                            "availableBytes=$availableBytes requiredBytes=$requiredBytes reason=LOW_STORAGE"
                    )
                    throw TranslationException(
                        code = "TRANSLATION_MODEL_DOWNLOAD_FAILED",
                        message = msg,
                        retryable = false
                    )
                }
            }

            var lastError: Throwable? = null
            var lastAnalysis: TranslationFailureAnalysis? = null
            var hashCleanupPerformed = false

            for (attempt in 0..maxModelDownloadRetries.coerceAtLeast(0)) {
                coroutineContext.ensureActive()
                try {
                    session.ensureModelReady()
                    InstaFlowLog.i(
                        TAG,
                        "stage=translation_model_ready provider=$providerId pair=$normalizedSrc->$normalizedDst " +
                            "attempt=$attempt srcDownloaded=$srcDownloaded dstDownloaded=$dstDownloaded"
                    )
                    return@withLanguagePairLock
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    val analysis = TranslationDiagnostics.analyze(t)
                    lastError = t
                    lastAnalysis = analysis

                    InstaFlowLog.w(
                        TAG,
                        "stage=translation_model_download provider=$providerId pair=$normalizedSrc->$normalizedDst " +
                            "attempt=${attempt + 1}/${maxModelDownloadRetries + 1} " +
                            "srcDownloaded=$srcDownloaded dstDownloaded=$dstDownloaded " +
                            "network=$networkAvailable availableBytes=$availableBytes " +
                            "mlKitCode=${analysis.mlKitErrorName ?: "none"}(${analysis.mlKitErrorCode ?: -1}) " +
                            "retryable=${analysis.isRetryable} offline=${analysis.isLikelyOffline} " +
                            "causeChain=${analysis.chainSummary}"
                    )

                    val canRetry = analysis.isRetryable &&
                        !analysis.isLikelyOffline &&
                        attempt < maxModelDownloadRetries
                    if (!canRetry) {
                        break
                    }

                    // Only clean up corrupted language pack when ML Kit explicitly reports a hash mismatch.
                    if (analysis.isHashMismatch && !hashCleanupPerformed) {
                        hashCleanupPerformed = true
                        if (srcDownloaded != true) {
                            runCatching { backend.deleteModel(mlSrc) }
                        }
                        if (dstDownloaded != true) {
                            runCatching { backend.deleteModel(mlDst) }
                        }
                        if (srcDownloaded == true && dstDownloaded == true) {
                            runCatching { backend.deleteModel(mlSrc) }
                            runCatching { backend.deleteModel(mlDst) }
                        }
                        InstaFlowLog.i(
                            TAG,
                            "stage=translation_model_corrupt_reset pair=$normalizedSrc->$normalizedDst " +
                                "srcDownloaded=$srcDownloaded dstDownloaded=$dstDownloaded"
                        )
                    }

                    val delayMs = computeBackoffMs(attempt)
                    delayFn(delayMs)
                }
            }

            val finalError = lastError
            val finalAnalysis = lastAnalysis ?: finalError?.let { TranslationDiagnostics.analyze(it) }
            val userMsg = if (finalAnalysis != null) {
                TranslationDiagnostics.formatModelDownloadUserMessage(
                    sourceCode = normalizedSrc,
                    targetCode = normalizedDst,
                    analysis = finalAnalysis,
                    srcDownloaded = srcDownloaded,
                    dstDownloaded = dstDownloaded
                )
            } else {
                "Gagal mengunduh paket bahasa terjemahan ($normalizedSrc -> $normalizedDst)."
            }

            if (finalError != null) {
                InstaFlowLog.e(
                    TAG,
                    "stage=translation_model_download_failed provider=$providerId pair=$normalizedSrc->$normalizedDst " +
                        "srcDownloaded=$srcDownloaded dstDownloaded=$dstDownloaded " +
                        "network=$networkAvailable availableBytes=$availableBytes " +
                        "causeChain=${finalAnalysis?.chainSummary}",
                    finalError
                )
            }

            throw TranslationException(
                code = "TRANSLATION_MODEL_DOWNLOAD_FAILED",
                message = userMsg,
                retryable = finalAnalysis?.isRetryable ?: true,
                cause = finalError
            )
        }
    }

    private suspend fun safeCheckDownloaded(mlKitLang: String): Boolean? {
        return try {
            backend.isModelDownloaded(mlKitLang)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun <T> withLanguagePairLock(
        langA: String,
        langB: String,
        block: suspend () -> T
    ): T {
        val firstKey = if (langA <= langB) langA else langB
        val secondKey = if (langA <= langB) langB else langA
        val firstMutex = languageMutexes.getOrPut(firstKey) { Mutex() }
        val secondMutex = languageMutexes.getOrPut(secondKey) { Mutex() }
        return firstMutex.withLock {
            if (firstKey == secondKey) {
                block()
            } else {
                secondMutex.withLock { block() }
            }
        }
    }

    private fun computeBackoffMs(attempt: Int): Long {
        val expFactor = 1L shl attempt.coerceIn(0, 4)
        return min(MAX_MODEL_RETRY_DELAY_MS, baseRetryDelayMs.coerceAtLeast(0L) * expFactor)
    }

    private suspend fun translateWithRetry(
        session: TranslatorSession,
        text: String,
        sourceCode: String,
        targetCode: String,
        segmentIndex: Int
    ): String {
        var lastError: Throwable? = null
        var lastAnalysis: TranslationFailureAnalysis? = null
        for (attempt in 0..maxSegmentRetries.coerceAtLeast(0)) {
            coroutineContext.ensureActive()
            try {
                val out = session.translateText(text).trim()
                if (out.isNotEmpty()) return out
                throw TranslationException("EMPTY_TRANSLATION", "Hasil terjemahan kosong.", retryable = true)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val analysis = TranslationDiagnostics.analyze(t)
                lastError = t
                lastAnalysis = analysis
                // Never log raw transcript text.
                InstaFlowLog.w(
                    TAG,
                    "stage=translation_segment_error provider=$providerId pair=$sourceCode->$targetCode " +
                        "segmentIndex=$segmentIndex attempt=${attempt + 1}/${maxSegmentRetries + 1} " +
                        "mlKitCode=${analysis.mlKitErrorName ?: "none"}(${analysis.mlKitErrorCode ?: -1}) " +
                        "causeChain=${analysis.chainSummary}"
                )
                if (!analysis.isRetryable || attempt >= maxSegmentRetries) {
                    break
                }
                delayFn(150L * (attempt + 1))
            }
        }
        val finalMessage = if (lastAnalysis != null) {
            TranslationDiagnostics.formatSegmentUserMessage(lastAnalysis)
        } else {
            "Terjemahan segmen gagal: unknown error"
        }
        throw TranslationException(
            code = "TRANSLATION_FAILED",
            message = finalMessage,
            retryable = lastAnalysis?.isRetryable ?: true,
            cause = lastError
        )
    }

    companion object {
        private const val TAG = "MlKitTranslation"
        private const val MIN_MODEL_STORAGE_BYTES = 40L * 1024L * 1024L
        private const val MAX_MODEL_RETRY_DELAY_MS = 4_000L

        fun mapToMlKitLanguage(code: String): String? {
            return when (code.trim().lowercase()) {
                "en", "english" -> TranslateLanguage.ENGLISH
                "id", "in", "indonesian" -> TranslateLanguage.INDONESIAN
                else -> null
            }
        }
    }
}

private val DIRECT_EXECUTOR = Executor { runnable -> runnable.run() }

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener(DIRECT_EXECUTOR) { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener(DIRECT_EXECUTOR) { exc ->
        if (cont.isActive) cont.resumeWithException(exc)
    }
    addOnCanceledListener(DIRECT_EXECUTOR) {
        if (cont.isActive) cont.cancel()
    }
}
