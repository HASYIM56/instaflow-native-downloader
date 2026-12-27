package com.instaflow.hasyim56.subtitle.whisper

import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.subtitle.model.SubtitleLanguage
import com.instaflow.hasyim56.subtitle.model.SubtitleSegment
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

data class LanguageDetectionResult(
    val languageCode: String,
    val probability: Float?,
    val isLowConfidence: Boolean,
    val warningMessage: String?
)

data class WhisperTranscriptionResult(
    val segments: List<SubtitleSegment>,
    val detectedLanguage: String,
    val languageConfidence: Float?,
    val lowConfidenceWarning: String?
)

class WhisperEngineException(
    val code: String,
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)

class WhisperEngine(
    private val backend: WhisperBackend = WhisperNativeBridge,
    private val threadCountProvider: () -> Int = { preferredThreads() }
) {
    companion object {
        private const val TAG = "WhisperEngine"
        private const val LOW_CONFIDENCE_THRESHOLD = 0.45f
        private const val CANCEL_RETURN_CODE = -2

        fun preferredThreads(): Int {
            val highPerfCores = countHighPerfCores()
            if (highPerfCores >= 2) {
                return highPerfCores.coerceIn(2, 4)
            }
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
            return (cores / 2).coerceIn(2, 4)
        }

        private fun countHighPerfCores(): Int {
            return runCatching {
                val freqs = ArrayList<Long>()
                var idx = 0
                while (idx < 64) {
                    val file = File("/sys/devices/system/cpu/cpu$idx/cpufreq/cpuinfo_max_freq")
                    if (!file.exists()) break
                    val freq = file.readText().trim().toLongOrNull()
                    if (freq != null && freq > 0L) {
                        freqs.add(freq)
                    }
                    idx++
                }
                if (freqs.size < 2) return 0
                freqs.sort()
                val minFreq = freqs.first()
                // Prefer non-LITTLE cores to avoid ggml_barrier spinlock stalls on asymmetric SoCs
                val perfCount = freqs.count { it > minFreq }
                if (perfCount > 0) perfCount else 0
            }.getOrDefault(0)
        }

        private fun sanitizeAudioSamples(samples: FloatArray): FloatArray {
            var hasNonFinite = false
            for (s in samples) {
                if (!s.isFinite()) {
                    hasNonFinite = true
                    break
                }
            }
            if (!hasNonFinite) return samples
            return FloatArray(samples.size) { idx ->
                val v = samples[idx]
                if (v.isFinite()) v.coerceIn(-1.0f, 1.0f) else 0.0f
            }
        }
    }

    // Whisper C++ context is NOT thread-safe across concurrent callers; serialize all native calls here.
    private val nativeDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "InstaFlow-Whisper-Native").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private val cancelLock = Any()
    private val activeCancelTokenPtr = AtomicLong(0L)

    fun cancelActiveTranscription() {
        synchronized(cancelLock) {
            val ptr = activeCancelTokenPtr.get()
            if (ptr != 0L && backend.isAvailable) {
                runCatching { backend.cancel(ptr) }
            }
        }
    }

    suspend fun transcribe(
        modelFile: File,
        modelSpec: WhisperModelId,
        samples16kMono: FloatArray,
        sourceLanguage: SubtitleLanguage,
        onStageDetectingLanguage: suspend () -> Unit = {},
        onLanguageDetected: suspend (LanguageDetectionResult) -> Unit = {},
        onProgress: suspend (Int) -> Unit = {}
    ): WhisperTranscriptionResult {
        if (!backend.isAvailable) {
            throw WhisperEngineException(
                "NATIVE_UNAVAILABLE",
                "Mesin transkripsi Whisper.cpp tidak tersedia: ${backend.unavailableReason ?: "library not loaded"}"
            )
        }
        if (!modelFile.isFile || modelFile.length() <= 0L) {
            throw WhisperEngineException(
                "MODEL_MISSING",
                "File model Whisper tidak ditemukan atau rusak: ${modelFile.name}"
            )
        }
        if (!modelSpec.supportsSourceLanguage(sourceLanguage)) {
            throw WhisperEngineException(
                "MODEL_LANGUAGE_MISMATCH",
                "Model ${modelSpec.displayName} hanya mendukung Bahasa Inggris. Pilih model multilingual (tiny/base/small)."
            )
        }
        if (samples16kMono.isEmpty()) {
            throw WhisperEngineException("EMPTY_AUDIO", "Data audio kosong.")
        }

        return coroutineScope {
            val progressChannel = Channel<Int>(Channel.CONFLATED)
            val transcribingStarted = CompletableDeferred<Unit>()
            val progressCollector = launch {
                try {
                    transcribingStarted.await()
                } catch (_: CancellationException) {
                    return@launch
                }
                var lastPct = 0
                onProgress(0)
                for (pct in progressChannel) {
                    val clamped = pct.coerceIn(0, 100)
                    if (clamped > lastPct) {
                        lastPct = clamped
                        onProgress(clamped)
                    }
                }
            }
            val callerJob = coroutineContext[Job]
            val cancelHook = callerJob?.invokeOnCompletion { cause ->
                if (cause != null) {
                    cancelActiveTranscription()
                }
            }

            try {
                withContext(nativeDispatcher) {
                    var contextPtr = 0L
                    var cancelTokenPtr = 0L
                    try {
                        contextPtr = backend.initContext(modelFile.absolutePath)
                        if (contextPtr == 0L) {
                            throw WhisperEngineException(
                                "MODEL_LOAD_FAILED",
                                "Gagal memuat model Whisper (${modelSpec.fileName}). File mungkin rusak atau RAM tidak mencukupi."
                            )
                        }

                        val threads = threadCountProvider().coerceAtLeast(1)
                        val isMultilingual = backend.isMultilingual(contextPtr)
                        if (sourceLanguage != SubtitleLanguage.ENGLISH && !isMultilingual) {
                            throw WhisperEngineException(
                                "MODEL_LANGUAGE_MISMATCH",
                                "Model yang dimuat bukan model multilingual."
                            )
                        }

                        val safeSamples = sanitizeAudioSamples(samples16kMono)
                        cancelTokenPtr = backend.createCancelToken()
                        synchronized(cancelLock) {
                            activeCancelTokenPtr.set(cancelTokenPtr)
                        }

                        var detectedLangCode = sourceLanguage.code
                        var detectedProb: Float? = null
                        var lowConfidenceWarning: String? = null

                        if (sourceLanguage == SubtitleLanguage.AUTO) {
                            onStageDetectingLanguage()
                            val detectSampleCount = minOf(safeSamples.size, 16_000 * 30)
                            val detectSlice = if (detectSampleCount == safeSamples.size) {
                                safeSamples
                            } else {
                                safeSamples.copyOf(detectSampleCount)
                            }
                            val rawJson = backend.detectLanguageWithCancel(
                                contextPtr = contextPtr,
                                numThreads = threads,
                                audioData = detectSlice,
                                cancelTokenPtr = cancelTokenPtr
                            )
                            val cancelledByNative = runCatching {
                                JSONObject(rawJson).optBoolean("cancelled", false)
                            }.getOrDefault(false)
                            if (cancelledByNative) {
                                throw CancellationException("Deteksi bahasa dibatalkan oleh pengguna")
                            }
                            val parsed = parseLanguageDetectionJson(rawJson)
                            detectedLangCode = parsed.languageCode
                            detectedProb = parsed.probability
                            lowConfidenceWarning = parsed.warningMessage
                            onLanguageDetected(parsed)
                        }

                        val progressListener = object : WhisperProgressListener {
                            override fun onProgress(progress: Int) {
                                // Invoked synchronously on native worker thread: never block with runBlocking
                                progressChannel.trySend(progress.coerceIn(0, 100))
                            }
                        }

                        val langArg = when {
                            sourceLanguage == SubtitleLanguage.AUTO &&
                                detectedLangCode.isNotBlank() &&
                                detectedLangCode != "unknown" -> detectedLangCode
                            sourceLanguage == SubtitleLanguage.AUTO -> "auto"
                            else -> sourceLanguage.code
                        }

                        transcribingStarted.complete(Unit)
                        val transcribeStartMs = System.currentTimeMillis()
                        InstaFlowLog.i(
                            TAG,
                            "Starting Whisper inference: model=${modelSpec.id}, lang=$langArg, threads=$threads, samples=${safeSamples.size}"
                        )

                        val rc = backend.transcribe(
                            contextPtr = contextPtr,
                            numThreads = threads,
                            language = langArg,
                            translateToEnglish = false,
                            audioData = safeSamples,
                            cancelTokenPtr = cancelTokenPtr,
                            callback = progressListener
                        )

                        if (rc == CANCEL_RETURN_CODE) {
                            throw CancellationException("Transkripsi dibatalkan oleh pengguna")
                        }
                        if (rc != 0) {
                            throw WhisperEngineException(
                                "TRANSCRIPTION_FAILED",
                                "Whisper.cpp gagal memproses audio (kode=$rc)."
                            )
                        }

                        val finalDetectedLang = backend.getDetectedLanguage(contextPtr)
                            .ifBlank { detectedLangCode }
                            .ifBlank { sourceLanguage.code }

                        val count = backend.getSegmentCount(contextPtr)
                        val segments = ArrayList<SubtitleSegment>(max(0, count))
                        var segIndex = 1
                        for (i in 0 until count) {
                            val rawText = backend.getSegmentText(contextPtr, i).trim()
                            if (rawText.isEmpty()) continue
                            val t0Ms = (backend.getSegmentT0(contextPtr, i) * 10L).coerceAtLeast(0L)
                            val t1Ms = (backend.getSegmentT1(contextPtr, i) * 10L).coerceAtLeast(t0Ms + 100L)
                            segments.add(
                                SubtitleSegment(
                                    index = segIndex++,
                                    startMs = t0Ms,
                                    endMs = t1Ms,
                                    originalText = rawText
                                )
                            )
                        }

                        val elapsedMs = System.currentTimeMillis() - transcribeStartMs
                        InstaFlowLog.i(
                            TAG,
                            "Transcribed ${segments.size} segments in ${elapsedMs}ms, lang=$finalDetectedLang, model=${modelSpec.id}"
                        )

                        WhisperTranscriptionResult(
                            segments = segments,
                            detectedLanguage = finalDetectedLang,
                            languageConfidence = detectedProb,
                            lowConfidenceWarning = lowConfidenceWarning
                        )
                    } finally {
                        synchronized(cancelLock) {
                            val token = activeCancelTokenPtr.getAndSet(0L)
                            if (token != 0L) {
                                runCatching { backend.freeCancelToken(token) }
                            } else if (cancelTokenPtr != 0L) {
                                runCatching { backend.freeCancelToken(cancelTokenPtr) }
                            }
                        }
                        if (contextPtr != 0L) {
                            runCatching { backend.freeContext(contextPtr) }
                        }
                    }
                }
            } finally {
                cancelHook?.dispose()
                transcribingStarted.cancel()
                progressChannel.close()
                progressCollector.join()
            }
        }
    }

    internal fun parseLanguageDetectionJson(rawJson: String): LanguageDetectionResult {
        return runCatching {
            val obj = JSONObject(rawJson)
            if (!obj.optBoolean("ok", false)) {
                val err = obj.optString("error", "Bahasa tidak dapat dipastikan.")
                return LanguageDetectionResult(
                    languageCode = "unknown",
                    probability = null,
                    isLowConfidence = true,
                    warningMessage = "$err Pilih bahasa sumber secara manual untuk hasil lebih akurat."
                )
            }
            val lang = obj.optString("language", "unknown").ifBlank { "unknown" }
            val prob = obj.optDouble("probability", 0.0).toFloat()
            val lowConf = lang == "unknown" || prob < LOW_CONFIDENCE_THRESHOLD
            val warning = if (lowConf) {
                val pct = (prob * 100f).toInt()
                "Tingkat keyakinan deteksi bahasa rendah ($pct% · $lang). Anda dapat memilih bahasa sumber secara manual di pengaturan."
            } else {
                null
            }
            LanguageDetectionResult(
                languageCode = lang,
                probability = prob,
                isLowConfidence = lowConf,
                warningMessage = warning
            )
        }.getOrElse {
            LanguageDetectionResult(
                languageCode = "unknown",
                probability = null,
                isLowConfidence = true,
                warningMessage = "Deteksi bahasa tidak pasti. Pilih bahasa sumber secara manual."
            )
        }
    }

    fun shutdown() {
        cancelActiveTranscription()
        runCatching { nativeDispatcher.close() }
    }
}
