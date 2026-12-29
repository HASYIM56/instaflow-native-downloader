package com.instaflow.hasyim56.subtitle.tinyasr

import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.subtitle.model.SubtitleLanguage
import com.instaflow.hasyim56.subtitle.whisper.LanguageDetectionResult
import com.instaflow.hasyim56.subtitle.whisper.WhisperEngineException
import com.instaflow.hasyim56.subtitle.whisper.WhisperTranscriptionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight local offline ASR engine adapter for TinyASR (Indonesian "id" & English "en").
 *
 * Returns [WhisperTranscriptionResult] so it integrates seamlessly with existing
 * SubtitleManager, TranslationEngine, SubtitleExporter (SRT/VTT/ASS), and FFmpegProcessor.
 */
class TinyAsrEngine(
    private val backend: TinyAsrBackend = TinyAsrNativeBridge,
    private val threadCountProvider: () -> Int = { preferredThreads() }
) {
    companion object {
        private const val TAG = "TinyAsrEngine"

        /**
         * Prioritize low CPU contention and memory efficiency on mobile devices.
         */
        fun preferredThreads(): Int {
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            return when {
                cores <= 2 -> 1
                cores <= 4 -> 2
                else -> 3
            }
        }

        internal fun sanitizeAudioSamples(samples: FloatArray): FloatArray {
            var hasOutOfRange = false
            for (s in samples) {
                if (!s.isFinite() || s < -1.0f || s > 1.0f) {
                    hasOutOfRange = true
                    break
                }
            }
            if (!hasOutOfRange) return samples
            return FloatArray(samples.size) { idx ->
                val v = samples[idx]
                if (v.isFinite()) v.coerceIn(-1.0f, 1.0f) else 0.0f
            }
        }
    }

    private val nativeDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "InstaFlow-TinyASR-Native").apply { isDaemon = true }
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

    internal data class LidParseResult(
        val ok: Boolean,
        val language: String? = null,
        val probability: Float? = null,
        val errorCode: String? = null
    )

    internal fun parseLidResponse(rawJson: String): LidParseResult {
        val okMatch = Regex(""""ok"\s*:\s*(true|false)""").find(rawJson)
        val ok = okMatch?.groupValues?.get(1) == "true"
        if (!ok) {
            val code = Regex(""""code"\s*:\s*"([^"]+)"""").find(rawJson)?.groupValues?.get(1)
            return LidParseResult(ok = false, errorCode = code)
        }
        val lang = Regex(""""language"\s*:\s*"([^"]+)"""").find(rawJson)
            ?.groupValues?.get(1)?.trim()?.lowercase(Locale.US)
        val prob = Regex(""""probability"\s*:\s*([0-9]+(?:\.[0-9]+)?)""").find(rawJson)
            ?.groupValues?.get(1)?.toFloatOrNull()?.coerceIn(0.0f, 1.0f)
        return LidParseResult(ok = !lang.isNullOrBlank(), language = lang, probability = prob)
    }

    suspend fun transcribe(
        bundleDir: File,
        samples16kMono: FloatArray,
        sourceLanguage: SubtitleLanguage,
        mediaDurationMs: Long = 0L,
        beamSize: Int = TinyAsrSpec.DEFAULT_BEAM_SIZE,
        onStageDetectingLanguage: suspend () -> Unit = {},
        onLanguageDetected: suspend (LanguageDetectionResult) -> Unit = {},
        onProgress: suspend (Int) -> Unit = {}
    ): WhisperTranscriptionResult {
        if (!backend.isAvailable) {
            val abiSummary = backend.supportedAbis.ifEmpty { listOf("unknown") }.joinToString(",")
            InstaFlowLog.w(
                TAG,
                "TinyASR native engine unavailable: lib=${backend.libraryName} abis=[$abiSummary] " +
                    "reason=${backend.unavailableReason ?: "library not found"}"
            )
            throw WhisperEngineException(
                "TINYASR_NATIVE_UNAVAILABLE",
                TinyAsrSpec.USER_UNAVAILABLE_MESSAGE
            )
        }
        if (backend.supportedAbis.isNotEmpty() && backend.supportedAbis.none { it in TinyAsrSpec.SUPPORTED_ABIS }) {
            InstaFlowLog.w(
                TAG,
                "TinyASR ABI mismatch: deviceAbis=${backend.supportedAbis} supportedAbis=${TinyAsrSpec.SUPPORTED_ABIS}"
            )
            throw WhisperEngineException(
                "UNSUPPORTED_ABI",
                TinyAsrSpec.USER_UNAVAILABLE_MESSAGE
            )
        }
        if (samples16kMono.isEmpty()) {
            throw WhisperEngineException("EMPTY_AUDIO", "Data audio kosong.")
        }

        val vadFile = File(bundleDir, TinyAsrSpec.ARTIFACT_SILERO_VAD.extractedFileName)
        if (!vadFile.isFile || !vadFile.canRead() || vadFile.length() <= 0L) {
            throw WhisperEngineException(
                if (vadFile.exists()) "MODEL_CORRUPTED" else "MODEL_MISSING",
                "File Silero VAD (${TinyAsrSpec.ARTIFACT_SILERO_VAD.extractedFileName}) tidak ditemukan atau rusak."
            )
        }

        val safeSamples = sanitizeAudioSamples(samples16kMono)

        // Resolve requested language: TinyASR Lightweight supports Indonesian ("id") & English ("en").
        val resolvedLangCode: String
        val confidence: Float?
        val lowConfWarning: String?
        when (sourceLanguage) {
            SubtitleLanguage.INDONESIAN -> {
                resolvedLangCode = "id"
                confidence = 1.0f
                lowConfWarning = null
            }
            SubtitleLanguage.ENGLISH -> {
                resolvedLangCode = "en"
                confidence = 1.0f
                lowConfWarning = null
            }
            SubtitleLanguage.AUTO -> {
                onStageDetectingLanguage()
                val lidFile = File(bundleDir, TinyAsrSpec.ARTIFACT_TINYLID.extractedFileName)
                val lidResult = if (lidFile.isFile && lidFile.canRead() && lidFile.length() > 0L) {
                    val rawLid = withContext(nativeDispatcher) {
                        backend.detectLanguage(
                            lidPath = lidFile.absolutePath,
                            vadPath = vadFile.absolutePath,
                            audioData = safeSamples,
                            candidates = "id,en"
                        )
                    }
                    parseLidResponse(rawLid)
                } else {
                    null
                }

                if (lidResult != null && lidResult.ok && TinyAsrSpec.isSupportedLanguage(lidResult.language)) {
                    resolvedLangCode = lidResult.language!!
                    confidence = lidResult.probability ?: 0.8f
                    lowConfWarning = if (confidence < 0.6f) {
                        "Keyakinan deteksi bahasa otomatis rendah (${(confidence * 100).toInt()}%). " +
                            "Hasil menggunakan '$resolvedLangCode'; pilih manual jika kurang akurat."
                    } else {
                        null
                    }
                    onLanguageDetected(
                        LanguageDetectionResult(
                            languageCode = resolvedLangCode,
                            probability = confidence,
                            isLowConfidence = confidence < 0.6f,
                            warningMessage = lowConfWarning
                        )
                    )
                } else {
                    resolvedLangCode = "id"
                    confidence = 0.5f
                    lowConfWarning = when (lidResult?.errorCode) {
                        "NO_SPEECH_DETECTED" ->
                            "Tidak cukup ucapan untuk deteksi bahasa otomatis; menggunakan Bahasa Indonesia ('id')."
                        null ->
                            "TinyASR Lightweight tidak menyertakan modul deteksi bahasa otomatis; menggunakan Bahasa Indonesia ('id'). Pilih 'id' atau 'en' secara manual untuk akurasi terbaik."
                        else ->
                            "Deteksi bahasa otomatis gagal (${lidResult.errorCode}); menggunakan Bahasa Indonesia ('id'). Pilih 'id' atau 'en' secara manual untuk akurasi terbaik."
                    }
                    onLanguageDetected(
                        LanguageDetectionResult(
                            languageCode = resolvedLangCode,
                            probability = confidence,
                            isLowConfidence = true,
                            warningMessage = lowConfWarning
                        )
                    )
                }
            }
        }

        val artifact = TinyAsrSpec.artifactForLanguage(resolvedLangCode)
            ?: throw WhisperEngineException(
                "MODEL_LANGUAGE_MISMATCH",
                "TinyASR Lightweight hanya mendukung Bahasa Indonesia ('id') dan Bahasa Inggris ('en')."
            )

        val modelFile = File(bundleDir, artifact.extractedFileName)
        if (!modelFile.isFile || !modelFile.canRead() || modelFile.length() <= 0L) {
            throw WhisperEngineException(
                if (modelFile.exists()) "MODEL_CORRUPTED" else "MODEL_MISSING",
                "File model TinyASR (${artifact.extractedFileName}) tidak ditemukan atau rusak."
            )
        }

        val computedDurationMs = if (mediaDurationMs > 0L) {
            mediaDurationMs
        } else {
            (safeSamples.size * 1000L) / TinyAsrSpec.REQUIRED_SAMPLE_RATE_HZ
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
                        val threads = threadCountProvider().coerceIn(1, 4)
                        contextPtr = backend.initContext(
                            modelPath = modelFile.absolutePath,
                            vadPath = vadFile.absolutePath,
                            numThreads = threads
                        )
                        if (contextPtr == 0L) {
                            throw WhisperEngineException(
                                "MODEL_LOAD_FAILED",
                                "Gagal memuat model TinyASR (${artifact.extractedFileName}). Pastikan file tidak rusak."
                            )
                        }

                        cancelTokenPtr = backend.createCancelToken()
                        synchronized(cancelLock) {
                            activeCancelTokenPtr.set(cancelTokenPtr)
                        }

                        val progressListener = object : TinyAsrProgressListener {
                            override fun onProgress(progress: Int) {
                                progressChannel.trySend(progress.coerceIn(0, 100))
                            }
                        }

                        transcribingStarted.complete(Unit)
                        val startedAt = System.currentTimeMillis()
                        InstaFlowLog.i(
                            TAG,
                            "Starting TinyASR inference: lang=$resolvedLangCode, threads=$threads, " +
                                "samples=${safeSamples.size}, durationMs=$computedDurationMs, pack=${artifact.extractedFileName}"
                        )

                        val rawJson = backend.transcribeFile(
                            contextPtr = contextPtr,
                            language = resolvedLangCode,
                            audioData = safeSamples,
                            beamSize = beamSize,
                            cancelTokenPtr = cancelTokenPtr,
                            callback = progressListener
                        )

                        val parsed = TinyAsrSegmentParser.parseNativeResponse(
                            rawJson = rawJson,
                            mediaDurationMs = computedDurationMs
                        )
                        if (parsed.cancelled) {
                            throw CancellationException("Transkripsi TinyASR dibatalkan oleh pengguna")
                        }
                        if (!parsed.ok) {
                            throw WhisperEngineException(
                                parsed.errorCode ?: "TINYASR_TRANSCRIPTION_FAILED",
                                parsed.errorMessage ?: "Transkripsi TinyASR gagal."
                            )
                        }

                        InstaFlowLog.i(
                            TAG,
                            "TinyASR transcribed ${parsed.segments.size} segments in " +
                                "${System.currentTimeMillis() - startedAt}ms (lang=${resolvedLangCode.uppercase(Locale.US)})"
                        )

                        WhisperTranscriptionResult(
                            segments = parsed.segments,
                            detectedLanguage = resolvedLangCode,
                            languageConfidence = confidence,
                            lowConfidenceWarning = lowConfWarning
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

    fun shutdown() {
        cancelActiveTranscription()
        runCatching { nativeDispatcher.close() }
    }
}
