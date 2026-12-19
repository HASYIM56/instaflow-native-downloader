package com.instaflow.hasyim56.subtitle.translation

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.instaflow.hasyim56.subtitle.model.SubtitleSegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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

class DefaultMlKitBackend : MlKitBackend {
    override fun openSession(mlKitSourceLang: String, mlKitTargetLang: String): TranslatorSession {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(mlKitSourceLang)
            .setTargetLanguage(mlKitTargetLang)
            .build()
        val translator: Translator = Translation.getClient(options)
        return object : TranslatorSession {
            override suspend fun ensureModelReady() {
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
    private val maxSegmentRetries: Int = 2
) : TranslationEngine {

    override val providerId: String = "mlkit_on_device"
    override val providerDisplayName: String = "ML Kit On-Device Translation"
    override val isRemote: Boolean = false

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
    ): List<SubtitleSegment> = withContext(Dispatchers.IO) {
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
            try {
                session.ensureModelReady()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                throw TranslationException(
                    "TRANSLATION_MODEL_DOWNLOAD_FAILED",
                    "Gagal mengunduh paket bahasa terjemahan ($normalizedSrc -> $normalizedDst): ${t.message}",
                    retryable = true,
                    cause = t
                )
            }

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

                val translatedText = translateWithRetry(session, rawOriginal)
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

    private suspend fun translateWithRetry(session: TranslatorSession, text: String): String {
        var lastError: Throwable? = null
        for (attempt in 0..maxSegmentRetries) {
            coroutineContext.ensureActive()
            try {
                val out = session.translateText(text).trim()
                if (out.isNotEmpty()) return out
                throw TranslationException("EMPTY_TRANSLATION", "Hasil terjemahan kosong.", retryable = true)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                if (attempt < maxSegmentRetries) {
                    delay(150L * (attempt + 1))
                }
            }
        }
        throw TranslationException(
            "TRANSLATION_FAILED",
            "Terjemahan segmen gagal: ${lastError?.message ?: "unknown error"}",
            retryable = true,
            cause = lastError
        )
    }

    companion object {
        fun mapToMlKitLanguage(code: String): String? {
            return when (code.trim().lowercase()) {
                "en", "english" -> TranslateLanguage.ENGLISH
                "id", "in", "indonesian" -> TranslateLanguage.INDONESIAN
                else -> null
            }
        }
    }
}

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { exc ->
        if (cont.isActive) cont.resumeWithException(exc)
    }
    addOnCanceledListener {
        if (cont.isActive) cont.cancel()
    }
}
