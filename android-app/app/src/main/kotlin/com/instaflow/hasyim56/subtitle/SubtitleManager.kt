package com.instaflow.hasyim56.subtitle

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StorageManager
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.subtitle.audio.AudioExtractionException
import com.instaflow.hasyim56.subtitle.audio.AudioExtractor
import com.instaflow.hasyim56.subtitle.export.SubtitleExporter
import com.instaflow.hasyim56.subtitle.export.SubtitleFormatter
import com.instaflow.hasyim56.subtitle.ffmpeg.FFmpegProcessingException
import com.instaflow.hasyim56.subtitle.ffmpeg.FFmpegProcessor
import com.instaflow.hasyim56.subtitle.model.AsrEngine
import com.instaflow.hasyim56.subtitle.model.ModelManager
import com.instaflow.hasyim56.subtitle.model.SubtitleFormat
import com.instaflow.hasyim56.subtitle.model.SubtitleJobResult
import com.instaflow.hasyim56.subtitle.model.SubtitleJobState
import com.instaflow.hasyim56.subtitle.model.SubtitleLanguage
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import com.instaflow.hasyim56.subtitle.model.SubtitlePipelineStage
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrEngine
import com.instaflow.hasyim56.subtitle.translation.TranslationEngine
import com.instaflow.hasyim56.subtitle.translation.TranslationException
import com.instaflow.hasyim56.subtitle.whisper.WhisperEngine
import com.instaflow.hasyim56.subtitle.whisper.WhisperEngineException
import com.instaflow.hasyim56.subtitle.whisper.WhisperTranscriptionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

interface SubtitleProgressSink {
    suspend fun onStateChanged(state: SubtitleJobState)
    suspend fun onTranslationProgress(jobId: String, completed: Int, total: Int) {}
}

class SubtitlePipelineException(
    val code: String,
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)

class SubtitleManager(
    private val modelManager: ModelManager,
    private val audioExtractor: AudioExtractor,
    private val whisperEngine: WhisperEngine,
    private val translationEngine: TranslationEngine,
    private val subtitleExporter: SubtitleExporter,
    private val ffmpegProcessor: FFmpegProcessor? = null,
    private val storageManager: Hasyim56StorageManager? = null,
    private val appContext: Context? = null,
    private val tinyAsrEngine: TinyAsrEngine? = null
) {
    companion object {
        private const val TAG = "SubtitleManager"
        private const val WORK_ROOT_DIR = "instaflow_sub_work"
        private const val STALE_WORK_MS = 24L * 60L * 60L * 1000L
        private const val MAX_PRESERVED_TRANSCRIPTIONS = 4
    }

    private data class PreservedTranscription(
        val sourceSize: Long,
        val sourceLastModified: Long,
        val transcription: WhisperTranscriptionResult
    )

    private val activeWorkJobIds = ConcurrentHashMap.newKeySet<String>()
    private val preservedTranscriptionsLock = Any()
    private val preservedTranscriptions = object : LinkedHashMap<String, PreservedTranscription>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PreservedTranscription>?): Boolean {
            return size > MAX_PRESERVED_TRANSCRIPTIONS
        }
    }

    suspend fun runPipeline(
        jobId: String,
        sourceUri: Uri,
        mediaTitle: String,
        settings: SubtitleSettings,
        cancellationFlag: AtomicBoolean,
        sink: SubtitleProgressSink
    ): SubtitleJobResult {
        if (!settings.enabled) {
            throw SubtitlePipelineException(
                "AI_SUBTITLE_DISABLED",
                "Fitur AI Subtitle sedang nonaktif."
            )
        }

        val pipelineStartMs = System.currentTimeMillis()
        val plan = settings.resolveLanguagePlan()
        val chosenModel = settings.effectiveModel()
        val workDir = createJobWorkDir(jobId)

        var state = SubtitleJobState(
            jobId = jobId,
            mediaTitle = mediaTitle,
            sourceUri = sourceUri.toString(),
            stage = SubtitlePipelineStage.PREPARING_VIDEO,
            progressPercent = null
        )
        sink.onStateChanged(state)

        try {
            InstaFlowLog.i(
                TAG,
                "Pipeline start: jobId=$jobId sourceUri=$sourceUri workDir=${workDir.absolutePath} " +
                    "exists=${workDir.exists()} writable=${workDir.canWrite()} mode=${settings.mode.id} " +
                    "outputType=${settings.outputType.id} model=${chosenModel.id}"
            )

            currentCoroutineContext().ensureActive()
            if (cancellationFlag.get()) throw CancellationException("Dibatalkan")

            // Verify model availability on disk (never auto-download silently inside pipeline)
            val modelFile = modelManager.getVerifiedModelFile(chosenModel)
                ?: throw SubtitlePipelineException(
                    "MODEL_NOT_READY",
                    "Model Whisper '${chosenModel.displayName}' belum tersedia atau rusak. Unduh model terlebih dahulu."
                )

            // Stage 1: For content:// URIs when producing video, stage source into persistent workspace early
            // while Storage Access Framework / MediaStore permissions are active.
            var earlyStagedVideo: File? = null
            if (settings.outputType.producesVideo &&
                appContext != null &&
                sourceUri.scheme.equals("content", ignoreCase = true)
            ) {
                earlyStagedVideo = resolveReadOnlyLocalVideoFile(
                    sourceUri = sourceUri,
                    workDir = workDir,
                    jobId = jobId,
                    cancellationFlag = cancellationFlag
                )
            }
            val extractionSourceUri = if (earlyStagedVideo != null) {
                runCatching { Uri.fromFile(earlyStagedVideo) }.getOrNull() ?: sourceUri
            } else {
                sourceUri
            }

            val cacheKey = buildTranscriptionCacheKey(sourceUri, chosenModel.id, plan.sourceLanguage.code)
            val cachedTranscription = loadPreservedTranscription(cacheKey, sourceUri)
            val transcription: WhisperTranscriptionResult

            if (cachedTranscription != null) {
                transcription = cachedTranscription
                InstaFlowLog.i(
                    TAG,
                    "Reusing preserved Whisper transcription after prior translation failure: " +
                        "jobId=$jobId model=${chosenModel.id} lang=${transcription.detectedLanguage} " +
                        "segments=${transcription.segments.size}"
                )
                state = state.copy(
                    detectedLanguage = transcription.detectedLanguage,
                    languageConfidence = transcription.languageConfidence,
                    lowConfidenceWarning = transcription.lowConfidenceWarning
                )
                sink.onStateChanged(state)
            } else {
                // Stage 2: Extract 16 kHz Mono PCM float array
                val stage2StartMs = System.currentTimeMillis()
                state = state.copy(stage = SubtitlePipelineStage.EXTRACTING_AUDIO, progressPercent = 0)
                sink.onStateChanged(state)

                val isTinyAsr = chosenModel.engine == AsrEngine.TINY_ASR
                val extracted = try {
                    if (isTinyAsr) {
                        audioExtractor.extractMono16kForTinyAsr(
                            sourceUri = extractionSourceUri,
                            isCancelled = { cancellationFlag.get() },
                            onProgress = { pct ->
                                state = state.copy(
                                    stage = SubtitlePipelineStage.EXTRACTING_AUDIO,
                                    progressPercent = pct
                                )
                                sink.onStateChanged(state)
                            }
                        )
                    } else {
                        audioExtractor.extractMono16k(
                            sourceUri = extractionSourceUri,
                            isCancelled = { cancellationFlag.get() },
                            onProgress = { pct ->
                                state = state.copy(
                                    stage = SubtitlePipelineStage.EXTRACTING_AUDIO,
                                    progressPercent = pct
                                )
                                sink.onStateChanged(state)
                            }
                        )
                    }
                } catch (aee: AudioExtractionException) {
                    throw SubtitlePipelineException(aee.code, aee.message ?: "Gagal mengekstrak audio.", aee)
                }
                InstaFlowLog.i(
                    TAG,
                    "Stage EXTRACTING_AUDIO done: jobId=$jobId samples=${extracted.samples16kMono.size} " +
                        "durationMs=${extracted.durationMs} elapsedMs=${System.currentTimeMillis() - stage2StartMs}"
                )

                currentCoroutineContext().ensureActive()
                if (cancellationFlag.get()) throw CancellationException("Dibatalkan")

                // Stage 3: Load ASR Model
                state = state.copy(stage = SubtitlePipelineStage.LOADING_MODEL, progressPercent = null)
                sink.onStateChanged(state)

                // Stage 4 & 5: Language detection + Transcription (runs ONCE per job)
                val whisperStartMs = System.currentTimeMillis()
                transcription = try {
                    if (isTinyAsr) {
                        val engine = tinyAsrEngine ?: run {
                            InstaFlowLog.w(TAG, "TinyASR engine instance is null in SubtitleManager; jobId=$jobId")
                            throw SubtitlePipelineException(
                                "TINYASR_UNAVAILABLE",
                                com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec.USER_UNAVAILABLE_MESSAGE
                            )
                        }
                        engine.transcribe(
                            bundleDir = modelFile,
                            samples16kMono = extracted.samples16kMono,
                            sourceLanguage = plan.sourceLanguage,
                            mediaDurationMs = extracted.durationMs,
                            onStageDetectingLanguage = {
                                state = state.copy(
                                    stage = SubtitlePipelineStage.DETECTING_LANGUAGE,
                                    progressPercent = null
                                )
                                sink.onStateChanged(state)
                            },
                            onLanguageDetected = { det ->
                                state = state.copy(
                                    detectedLanguage = det.languageCode,
                                    languageConfidence = det.probability,
                                    lowConfidenceWarning = det.warningMessage
                                )
                                sink.onStateChanged(state)
                            },
                            onProgress = { pct ->
                                state = state.copy(
                                    stage = SubtitlePipelineStage.TRANSCRIBING,
                                    progressPercent = pct
                                )
                                sink.onStateChanged(state)
                            }
                        )
                    } else {
                        whisperEngine.transcribe(
                            modelFile = modelFile,
                            modelSpec = chosenModel,
                            samples16kMono = extracted.samples16kMono,
                            sourceLanguage = plan.sourceLanguage,
                            onStageDetectingLanguage = {
                                state = state.copy(
                                    stage = SubtitlePipelineStage.DETECTING_LANGUAGE,
                                    progressPercent = null
                                )
                                sink.onStateChanged(state)
                            },
                            onLanguageDetected = { det ->
                                state = state.copy(
                                    detectedLanguage = det.languageCode,
                                    languageConfidence = det.probability,
                                    lowConfidenceWarning = det.warningMessage
                                )
                                sink.onStateChanged(state)
                            },
                            onProgress = { pct ->
                                state = state.copy(
                                    stage = SubtitlePipelineStage.TRANSCRIBING,
                                    progressPercent = pct
                                )
                                sink.onStateChanged(state)
                            }
                        )
                    }
                } catch (wee: WhisperEngineException) {
                    throw SubtitlePipelineException(wee.code, wee.message ?: "Transkripsi gagal.", wee)
                }
                InstaFlowLog.i(
                    TAG,
                    "Stage TRANSCRIBING done: jobId=$jobId lang=${transcription.detectedLanguage} " +
                        "segments=${transcription.segments.size} elapsedMs=${System.currentTimeMillis() - whisperStartMs}"
                )
            }

            currentCoroutineContext().ensureActive()
            if (cancellationFlag.get()) throw CancellationException("Dibatalkan")

            if (transcription.segments.isEmpty()) {
                throw SubtitlePipelineException(
                    "NO_SPEECH_DETECTED",
                    "Tidak ditemukan ucapan yang dapat ditranskripsikan pada audio."
                )
            }

            val detectedLang = transcription.detectedLanguage.lowercase(Locale.US)
            val targetLang = plan.targetLanguage
            val shouldTranslate = plan.translateRequested &&
                targetLang != null &&
                targetLang != SubtitleLanguage.AUTO &&
                !detectedLang.equals(targetLang.code, ignoreCase = true)

            var finalSegments = transcription.segments
            var translationApplied = false
            var translationProvider: String? = null

            val resolvedTargetLang = if (shouldTranslate) targetLang else null

            // Stage 6: Translation (when requested and source != target)
            if (resolvedTargetLang != null) {
                val translateStartMs = System.currentTimeMillis()
                state = state.copy(
                    stage = SubtitlePipelineStage.TRANSLATING,
                    progressPercent = 0,
                    detectedLanguage = detectedLang,
                    languageConfidence = transcription.languageConfidence,
                    lowConfidenceWarning = transcription.lowConfidenceWarning
                )
                sink.onStateChanged(state)

                finalSegments = try {
                    translationEngine.translateSegments(
                        segments = transcription.segments,
                        sourceLanguageCode = detectedLang,
                        targetLanguageCode = resolvedTargetLang.code
                    ) { completed, total ->
                        val pct = if (total > 0) ((completed * 100) / total).coerceIn(0, 100) else 0
                        state = state.copy(
                            stage = SubtitlePipelineStage.TRANSLATING,
                            progressPercent = pct
                        )
                        sink.onStateChanged(state)
                        sink.onTranslationProgress(jobId, completed, total)
                    }
                } catch (te: TranslationException) {
                    // Preserve original Whisper transcription so retry skips redundant ASR without faking success.
                    savePreservedTranscription(cacheKey, sourceUri, transcription)
                    InstaFlowLog.w(
                        TAG,
                        "Stage TRANSLATING failed; original transcription preserved for retry: " +
                            "jobId=$jobId code=${te.code} pair=$detectedLang->${resolvedTargetLang.code} " +
                            "originalSegmentsPreserved=${transcription.segments.size}"
                    )
                    throw SubtitlePipelineException(
                        te.code,
                        te.message ?: "Terjemahan subtitle gagal.",
                        te
                    )
                }
                clearPreservedTranscription(cacheKey)
                translationApplied = true
                translationProvider = translationEngine.providerDisplayName
                InstaFlowLog.i(
                    TAG,
                    "Stage TRANSLATING done: jobId=$jobId $detectedLang->${resolvedTargetLang.code} " +
                        "segments=${finalSegments.size} elapsedMs=${System.currentTimeMillis() - translateStartMs}"
                )
            } else {
                clearPreservedTranscription(cacheKey)
            }

            currentCoroutineContext().ensureActive()
            if (cancellationFlag.get()) throw CancellationException("Dibatalkan")

            // Stage 7: Format subtitle & export sidecar SRT/VTT (separate from original video)
            val exportStartMs = System.currentTimeMillis()
            state = state.copy(
                stage = SubtitlePipelineStage.GENERATING_SUBTITLE,
                progressPercent = null,
                detectedLanguage = detectedLang
            )
            sink.onStateChanged(state)

            val langTag = if (translationApplied && targetLang != null) {
                "${detectedLang}_${targetLang.code}"
            } else {
                detectedLang
            }
            val savedSubtitle = try {
                subtitleExporter.exportSubtitle(
                    segments = finalSegments,
                    format = settings.format,
                    baseTitle = mediaTitle,
                    languageTag = langTag
                )
            } catch (ioe: IOException) {
                throw SubtitlePipelineException(
                    "SUBTITLE_EXPORT_FAILED",
                    ioe.message ?: "Gagal menyimpan atau memvalidasi file subtitle.",
                    ioe
                )
            }
            if (savedSubtitle.uriString.isBlank() || savedSubtitle.byteCount <= 0L) {
                throw SubtitlePipelineException(
                    "SUBTITLE_VALIDATION_FAILED",
                    "File subtitle hasil ekspor kosong atau URI tidak valid."
                )
            }
            InstaFlowLog.i(
                TAG,
                "Stage GENERATING_SUBTITLE done: jobId=$jobId file=${savedSubtitle.fileName} " +
                    "uri=${savedSubtitle.uriString} bytes=${savedSubtitle.byteCount} mode=${savedSubtitle.storageMode} " +
                    "elapsedMs=${System.currentTimeMillis() - exportStartMs}"
            )

            // Subtitle-only path finishes cleanly with exported sidecar file
            if (!settings.outputType.producesVideo) {
                state = state.copy(stage = SubtitlePipelineStage.SAVING_RESULT, progressPercent = 100)
                sink.onStateChanged(state)

                val result = SubtitleJobResult(
                    jobId = jobId,
                    outputUri = savedSubtitle.uriString,
                    fileName = savedSubtitle.fileName,
                    format = savedSubtitle.format,
                    detectedSourceLanguage = detectedLang,
                    languageConfidence = transcription.languageConfidence,
                    lowConfidenceWarning = transcription.lowConfidenceWarning,
                    targetLanguage = if (translationApplied) targetLang?.code else null,
                    segmentCount = finalSegments.size,
                    translationApplied = translationApplied,
                    translationProvider = translationProvider,
                    outputType = SubtitleOutputType.SUBTITLE_ONLY,
                    videoOutputUri = null,
                    videoFileName = null,
                    subtitleOutputUri = savedSubtitle.uriString,
                    subtitleFileName = savedSubtitle.fileName,
                    outputSizeBytes = savedSubtitle.byteCount,
                    audioPreserved = false,
                    ffmpegEncoderUsed = null
                )

                state = state.copy(
                    stage = SubtitlePipelineStage.COMPLETED,
                    progressPercent = 100,
                    detectedLanguage = detectedLang,
                    languageConfidence = transcription.languageConfidence,
                    lowConfidenceWarning = transcription.lowConfidenceWarning,
                    result = result
                )
                sink.onStateChanged(state)
                InstaFlowLog.i(
                    TAG,
                    "Subtitle-only jobId=$jobId completed: ${savedSubtitle.fileName} " +
                        "bytes=${savedSubtitle.byteCount} totalMs=${System.currentTimeMillis() - pipelineStartMs}"
                )
                return result
            }

            // Stage 8: FFmpeg Video Processing (Soft or Hard Subtitle)
            val processor = ffmpegProcessor ?: throw SubtitlePipelineException(
                "FFMPEG_UNAVAILABLE",
                "Modul pemrosesan video FFmpeg belum terpasang."
            )

            state = state.copy(
                stage = SubtitlePipelineStage.PROCESSING_VIDEO,
                progressPercent = 0
            )
            sink.onStateChanged(state)

            ensureDirReady(workDir)
            val inputVideoFile = if (earlyStagedVideo != null &&
                earlyStagedVideo.exists() &&
                earlyStagedVideo.isFile &&
                earlyStagedVideo.canRead() &&
                earlyStagedVideo.length() > 0L
            ) {
                InstaFlowLog.i(
                    TAG,
                    "Stage PROCESSING_VIDEO reusing staged input: jobId=$jobId path=${earlyStagedVideo.absolutePath} " +
                        "size=${earlyStagedVideo.length()}"
                )
                earlyStagedVideo
            } else {
                resolveReadOnlyLocalVideoFile(
                    sourceUri = sourceUri,
                    workDir = workDir,
                    jobId = jobId,
                    cancellationFlag = cancellationFlag
                )
            }

            InstaFlowLog.i(
                TAG,
                "Stage PROCESSING_VIDEO input ready: jobId=$jobId sourceUri=$sourceUri " +
                    "path=${inputVideoFile.absolutePath} exists=${inputVideoFile.exists()} " +
                    "canRead=${inputVideoFile.canRead()} size=${inputVideoFile.length()}"
            )

            val probeInfo = try {
                processor.probeVideo(inputVideoFile)
            } catch (fpe: FFmpegProcessingException) {
                throw SubtitlePipelineException(fpe.code, fpe.message ?: "Gagal memeriksa stream video.", fpe)
            }
            InstaFlowLog.i(
                TAG,
                "Stage PROCESSING_VIDEO probed: jobId=$jobId hasVideo=${probeInfo.hasVideo} " +
                    "codec=${probeInfo.videoCodec} res=${probeInfo.width}x${probeInfo.height} " +
                    "rot=${probeInfo.rotationDegrees} hasAudio=${probeInfo.hasAudio} " +
                    "audioCodec=${probeInfo.audioCodec} durationMs=${probeInfo.durationMs}"
            )

            // Prepare temp UTF-8 SRT (for mov_text soft track) & resolution-scaled ASS (for hard burn-in)
            ensureDirReady(workDir)
            val srtText = SubtitleFormatter.toSrt(finalSegments)
            val srtValidationError = SubtitleFormatter.validateSubtitleContent(srtText, SubtitleFormat.SRT)
            if (srtValidationError != null) {
                throw SubtitlePipelineException(
                    "SUBTITLE_VALIDATION_FAILED",
                    "Track SRT sementara tidak valid: $srtValidationError"
                )
            }
            val tempSrtFile = File(workDir, "track.srt").canonicalFile.apply {
                writeText(srtText, Charsets.UTF_8)
            }
            if (!tempSrtFile.isFile || !tempSrtFile.canRead() || tempSrtFile.length() <= 0L) {
                throw SubtitlePipelineException(
                    "SUBTITLE_VALIDATION_FAILED",
                    "File track.srt sementara gagal ditulis atau kosong (${tempSrtFile.absolutePath})."
                )
            }

            val displayW = probeInfo.displayWidth.takeIf { it > 0 } ?: 1080
            val displayH = probeInfo.displayHeight.takeIf { it > 0 } ?: 1920
            val assText = SubtitleFormatter.toAss(
                segments = finalSegments,
                playResX = displayW,
                playResY = displayH
            )
            if (assText.isBlank()) {
                throw SubtitlePipelineException(
                    "SUBTITLE_VALIDATION_FAILED",
                    "Konten ASS sementara kosong."
                )
            }
            val tempAssFile = File(workDir, "burn.ass").canonicalFile.apply {
                writeText(assText, Charsets.UTF_8)
            }
            if (!tempAssFile.isFile || !tempAssFile.canRead() || tempAssFile.length() <= 0L) {
                throw SubtitlePipelineException(
                    "SUBTITLE_VALIDATION_FAILED",
                    "File burn.ass sementara gagal ditulis atau kosong (${tempAssFile.absolutePath})."
                )
            }

            if (!inputVideoFile.exists() || !inputVideoFile.isFile || !inputVideoFile.canRead() || inputVideoFile.length() <= 0L) {
                throw SubtitlePipelineException(
                    "UNREADABLE_SOURCE",
                    "File input video tidak tersedia sebelum FFmpeg dijalankan (${inputVideoFile.absolutePath})."
                )
            }
            val tempOutMp4 = File(workDir, "out_${jobId}.mp4").canonicalFile

            InstaFlowLog.i(
                TAG,
                "Stage PROCESSING_VIDEO pre-FFmpeg: jobId=$jobId input=${inputVideoFile.absolutePath} " +
                    "exists=${inputVideoFile.exists()} size=${inputVideoFile.length()} " +
                    "srtBytes=${tempSrtFile.length()} assBytes=${tempAssFile.length()} output=${tempOutMp4.absolutePath}"
            )

            val effectiveSubLang = if (translationApplied && targetLang != null) {
                targetLang.code
            } else {
                detectedLang
            }

            val ffmpegStartMs = System.currentTimeMillis()
            val ffmpegOutput = try {
                processor.processVideoWithSubtitle(
                    inputVideoFile = inputVideoFile,
                    subtitleSrtFile = tempSrtFile,
                    subtitleAssFile = tempAssFile,
                    outputVideoFile = tempOutMp4,
                    outputType = settings.outputType,
                    languageCode = effectiveSubLang,
                    probeInfo = probeInfo,
                    cancellationFlag = cancellationFlag,
                    onProgressPercent = { pct ->
                        state = state.copy(
                            stage = SubtitlePipelineStage.PROCESSING_VIDEO,
                            progressPercent = pct
                        )
                        sink.onStateChanged(state)
                    }
                )
            } catch (fpe: FFmpegProcessingException) {
                throw SubtitlePipelineException(
                    fpe.code,
                    fpe.message ?: "Gagal memproses video subtitle dengan FFmpeg.",
                    fpe
                )
            }
            InstaFlowLog.i(
                TAG,
                "Stage PROCESSING_VIDEO done: jobId=$jobId encoder=${ffmpegOutput.encoderUsed} " +
                    "outSize=${ffmpegOutput.outputSizeBytes} elapsedMs=${System.currentTimeMillis() - ffmpegStartMs}"
            )

            currentCoroutineContext().ensureActive()
            if (cancellationFlag.get()) throw CancellationException("Dibatalkan")

            // Stage 9: Validate processed video output before saving to public storage
            state = state.copy(
                stage = SubtitlePipelineStage.VALIDATING_OUTPUT,
                progressPercent = null
            )
            sink.onStateChanged(state)

            try {
                processor.validateProcessedOutput(
                    outputVideoFile = ffmpegOutput.outputFile,
                    expectedOutputType = settings.outputType,
                    expectedHasAudio = probeInfo.hasAudio,
                    expectedMinDurationMs = probeInfo.durationMs
                )
            } catch (fpe: FFmpegProcessingException) {
                throw SubtitlePipelineException(
                    fpe.code,
                    fpe.message ?: "Validasi output video subtitle gagal.",
                    fpe
                )
            }

            currentCoroutineContext().ensureActive()
            if (cancellationFlag.get()) throw CancellationException("Dibatalkan")

            // Stage 10: Save final subtitled MP4 with a brand-new filename (never overwrite original)
            val saveStartMs = System.currentTimeMillis()
            state = state.copy(
                stage = SubtitlePipelineStage.SAVING_RESULT,
                progressPercent = 0
            )
            sink.onStateChanged(state)

            val outputModeTag = if (settings.outputType == SubtitleOutputType.SOFT_SUBTITLE) "soft" else "hard"
            val uniqueStamp = (System.currentTimeMillis() % 100_000L).toString()
            val finalVideoName = SubtitleFormatter.buildSafeVideoFileName(
                baseTitle = mediaTitle,
                languageTag = langTag,
                outputTag = outputModeTag,
                uniqueSuffix = uniqueStamp
            )

            val savedVideo = saveProcessedVideoFile(
                tempVideoFile = ffmpegOutput.outputFile,
                desiredFileName = finalVideoName,
                subFolder = if (mediaTitle.startsWith("youtube_", ignoreCase = true)) {
                    com.instaflow.hasyim56.domain.validator.YouTubeUrlValidator.YOUTUBE_FOLDER_NAME
                } else {
                    null
                },
                onProgress = { pct ->
                    state = state.copy(
                        stage = SubtitlePipelineStage.SAVING_RESULT,
                        progressPercent = pct
                    )
                    sink.onStateChanged(state)
                }
            )
            if (savedVideo.uriString.isBlank() || savedVideo.sizeBytes <= 0L) {
                throw SubtitlePipelineException(
                    "OUTPUT_VALIDATION_FAILED",
                    "Video hasil subtitle tidak berhasil diverifikasi setelah disimpan."
                )
            }
            InstaFlowLog.i(
                TAG,
                "Stage SAVING_RESULT done: jobId=$jobId uri=${savedVideo.uriString} " +
                    "size=${savedVideo.sizeBytes} elapsedMs=${System.currentTimeMillis() - saveStartMs}"
            )

            val result = SubtitleJobResult(
                jobId = jobId,
                outputUri = savedVideo.uriString,
                fileName = savedVideo.fileName,
                format = savedSubtitle.format,
                detectedSourceLanguage = detectedLang,
                languageConfidence = transcription.languageConfidence,
                lowConfidenceWarning = transcription.lowConfidenceWarning,
                targetLanguage = if (translationApplied) targetLang?.code else null,
                segmentCount = finalSegments.size,
                translationApplied = translationApplied,
                translationProvider = translationProvider,
                outputType = settings.outputType,
                videoOutputUri = savedVideo.uriString,
                videoFileName = savedVideo.fileName,
                subtitleOutputUri = savedSubtitle.uriString,
                subtitleFileName = savedSubtitle.fileName,
                outputSizeBytes = savedVideo.sizeBytes,
                audioPreserved = ffmpegOutput.audioPreserved,
                ffmpegEncoderUsed = ffmpegOutput.encoderUsed
            )

            state = state.copy(
                stage = SubtitlePipelineStage.COMPLETED,
                progressPercent = 100,
                detectedLanguage = detectedLang,
                languageConfidence = transcription.languageConfidence,
                lowConfidenceWarning = transcription.lowConfidenceWarning,
                result = result
            )
            sink.onStateChanged(state)
            InstaFlowLog.i(
                TAG,
                "Subtitle+FFmpeg jobId=$jobId completed: ${savedVideo.fileName} mode=${settings.outputType.id} " +
                    "encoder=${ffmpegOutput.encoderUsed} totalMs=${System.currentTimeMillis() - pipelineStartMs}"
            )
            return result
        } catch (ce: CancellationException) {
            clearPreservedTranscription(
                buildTranscriptionCacheKey(sourceUri, chosenModel.id, plan.sourceLanguage.code)
            )
            InstaFlowLog.w(
                TAG,
                "Pipeline cancelled: jobId=$jobId stage=${state.stage.name} elapsedMs=${System.currentTimeMillis() - pipelineStartMs}"
            )
            state = state.copy(
                stage = SubtitlePipelineStage.CANCELLED,
                progressPercent = null,
                errorCode = "CANCELLED",
                errorMessage = "Proses AI Subtitle dibatalkan."
            )
            sink.onStateChanged(state)
            throw ce
        } catch (spe: SubtitlePipelineException) {
            InstaFlowLog.e(
                TAG,
                "Pipeline failed: jobId=$jobId stage=${state.stage.name} code=${spe.code} msg=${spe.message}",
                spe
            )
            state = state.copy(
                stage = SubtitlePipelineStage.FAILED,
                progressPercent = null,
                errorCode = spe.code,
                errorMessage = spe.message ?: "Proses AI Subtitle gagal."
            )
            sink.onStateChanged(state)
            throw spe
        } catch (t: Throwable) {
            val msg = t.message ?: "Kesalahan tidak terduga pada pipeline AI Subtitle."
            InstaFlowLog.e(
                TAG,
                "Pipeline unexpected error: jobId=$jobId stage=${state.stage.name} msg=$msg",
                t
            )
            state = state.copy(
                stage = SubtitlePipelineStage.FAILED,
                progressPercent = null,
                errorCode = "SUBTITLE_INTERNAL_ERROR",
                errorMessage = msg
            )
            sink.onStateChanged(state)
            throw SubtitlePipelineException("SUBTITLE_INTERNAL_ERROR", msg, t)
        } finally {
            activeWorkJobIds.remove(jobId)
            runCatching { workDir.deleteRecursively() }
        }
    }

    fun cancelActiveProcessing() {
        whisperEngine.cancelActiveTranscription()
        tinyAsrEngine?.cancelActiveTranscription()
        ffmpegProcessor?.cancelActiveProcessing()
    }

    private fun buildTranscriptionCacheKey(
        sourceUri: Uri,
        modelId: String,
        sourceLanguageCode: String
    ): String = "${sourceUri}|$modelId|$sourceLanguageCode"

    private fun readSourceFingerprint(sourceUri: Uri): Pair<Long, Long> {
        if (sourceUri.scheme.equals("file", ignoreCase = true) && !sourceUri.path.isNullOrBlank()) {
            val file = runCatching { File(sourceUri.path!!).canonicalFile }.getOrNull()
            if (file != null && file.isFile) {
                return file.length() to file.lastModified()
            }
        }
        return -1L to -1L
    }

    private fun savePreservedTranscription(
        key: String,
        sourceUri: Uri,
        transcription: WhisperTranscriptionResult
    ) {
        if (transcription.segments.isEmpty()) return
        val (size, mtime) = readSourceFingerprint(sourceUri)
        synchronized(preservedTranscriptionsLock) {
            preservedTranscriptions[key] = PreservedTranscription(
                sourceSize = size,
                sourceLastModified = mtime,
                transcription = transcription
            )
        }
    }

    private fun loadPreservedTranscription(
        key: String,
        sourceUri: Uri
    ): WhisperTranscriptionResult? {
        val (size, mtime) = readSourceFingerprint(sourceUri)
        synchronized(preservedTranscriptionsLock) {
            val entry = preservedTranscriptions[key] ?: return null
            if (entry.sourceSize != size || entry.sourceLastModified != mtime) {
                preservedTranscriptions.remove(key)
                return null
            }
            return entry.transcription
        }
    }

    private fun clearPreservedTranscription(key: String) {
        synchronized(preservedTranscriptionsLock) {
            preservedTranscriptions.remove(key)
        }
    }

    @Deprecated("Use cancelActiveProcessing()", ReplaceWith("cancelActiveProcessing()"))
    fun cancelActiveWhisper() {
        cancelActiveProcessing()
    }

    private fun resolveWorkRootBaseDir(): File {
        val candidates = listOfNotNull(
            runCatching { appContext?.filesDir }.getOrNull(),
            runCatching { appContext?.cacheDir }.getOrNull(),
            File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        )
        for (base in candidates) {
            if (base.path.isBlank()) continue
            val root = File(base, WORK_ROOT_DIR)
            if ((root.isDirectory || root.mkdirs()) && root.canWrite()) {
                return root.canonicalFile
            }
        }
        throw SubtitlePipelineException(
            "WORKSPACE_ERROR",
            "Tidak dapat menyiapkan direktori kerja internal untuk AI Subtitle."
        )
    }

    private fun createJobWorkDir(jobId: String): File {
        activeWorkJobIds.add(jobId)
        val root = resolveWorkRootBaseDir()
        val cutoff = System.currentTimeMillis() - STALE_WORK_MS
        sweepStaleWorkDirs(root, cutoff)
        val legacyCache = runCatching { appContext?.cacheDir }.getOrNull()
        if (legacyCache != null && legacyCache.path.isNotBlank()) {
            val legacyRoot = File(legacyCache, WORK_ROOT_DIR)
            if (legacyRoot.exists() && legacyRoot.canonicalFile != root) {
                sweepStaleWorkDirs(legacyRoot, cutoff)
            }
        }
        val jobDir = File(root, jobId).canonicalFile
        ensureDirReady(jobDir)
        return jobDir
    }

    private fun sweepStaleWorkDirs(root: File, cutoffMs: Long) {
        root.listFiles()?.forEach { child ->
            if (child.isDirectory &&
                !activeWorkJobIds.contains(child.name) &&
                child.lastModified() < cutoffMs
            ) {
                runCatching { child.deleteRecursively() }
            }
        }
    }

    private fun ensureDirReady(dir: File) {
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
            throw SubtitlePipelineException(
                "WORKSPACE_ERROR",
                "Direktori kerja tidak dapat dibuat: ${dir.absolutePath}"
            )
        }
        if (!dir.isDirectory || !dir.canWrite()) {
            throw SubtitlePipelineException(
                "WORKSPACE_ERROR",
                "Direktori kerja tidak dapat ditulis: ${dir.absolutePath}"
            )
        }
    }

    private suspend fun resolveReadOnlyLocalVideoFile(
        sourceUri: Uri,
        workDir: File,
        jobId: String,
        cancellationFlag: AtomicBoolean
    ): File = withContext(Dispatchers.IO) {
        if (sourceUri.scheme.equals("file", ignoreCase = true) && !sourceUri.path.isNullOrBlank()) {
            val rawFile = File(sourceUri.path!!).canonicalFile
            InstaFlowLog.i(
                TAG,
                "Resolved local file source: jobId=$jobId path=${rawFile.absolutePath} " +
                    "exists=${rawFile.exists()} isFile=${rawFile.isFile} canRead=${rawFile.canRead()} size=${rawFile.length()}"
            )
            if (!rawFile.exists() || !rawFile.isFile || !rawFile.canRead() || rawFile.length() <= 0L) {
                throw SubtitlePipelineException(
                    "UNREADABLE_SOURCE",
                    "File video asli tidak ditemukan atau tidak dapat dibaca (${rawFile.absolutePath})."
                )
            }
            // Used strictly read-only (-i); FFmpeg outputs to workDir/out_<jobId>.mp4
            return@withContext rawFile
        }

        val ctx = appContext ?: throw SubtitlePipelineException(
            "UNREADABLE_SOURCE",
            "Context tidak tersedia untuk membaca content URI video."
        )
        val safeWorkDir = workDir.canonicalFile
        ensureDirReady(safeWorkDir)

        val stagedInput = File(safeWorkDir, "input_source.mp4").canonicalFile
        if (stagedInput.exists() && stagedInput.isFile && stagedInput.canRead() && stagedInput.length() > 0L) {
            return@withContext stagedInput
        }

        val partFile = File(safeWorkDir, "input_source.mp4.part").canonicalFile
        val resolver = ctx.contentResolver
        val expectedLength = runCatching {
            resolver.openAssetFileDescriptor(sourceUri, "r")?.use { it.length }
        }.getOrNull() ?: -1L
        if (expectedLength == 0L) {
            throw SubtitlePipelineException("UNREADABLE_SOURCE", "File video sumber kosong (0 byte).")
        }

        val copyStartedMs = System.currentTimeMillis()
        var copiedBytes = 0L
        try {
            ensureDirReady(safeWorkDir)
            if (partFile.exists()) {
                runCatching { partFile.delete() }
            }
            resolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        if (cancellationFlag.get()) throw CancellationException("Dibatalkan")
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        copiedBytes += read
                    }
                    output.flush()
                    runCatching { output.fd.sync() }
                }
            } ?: throw SubtitlePipelineException(
                "UNREADABLE_SOURCE",
                "Tidak dapat membuka stream file video dari penyimpanan."
            )

            if (copiedBytes <= 0L || !partFile.exists() || !partFile.isFile || partFile.length() != copiedBytes) {
                throw SubtitlePipelineException(
                    "UNREADABLE_SOURCE",
                    "Salinan file video sementara tidak valid (copied=$copiedBytes, fileSize=${partFile.length()})."
                )
            }
            if (expectedLength > 0L && copiedBytes < expectedLength) {
                throw SubtitlePipelineException(
                    "UNREADABLE_SOURCE",
                    "Salinan file video tidak lengkap ($copiedBytes dari $expectedLength byte)."
                )
            }

            if (stagedInput.exists()) {
                runCatching { stagedInput.delete() }
            }
            if (!partFile.renameTo(stagedInput)) {
                partFile.copyTo(stagedInput, overwrite = true)
                runCatching { partFile.delete() }
            }
        } catch (ce: CancellationException) {
            runCatching { partFile.delete() }
            runCatching { stagedInput.delete() }
            throw ce
        } catch (spe: SubtitlePipelineException) {
            runCatching { partFile.delete() }
            runCatching { stagedInput.delete() }
            throw spe
        } catch (ioe: IOException) {
            runCatching { partFile.delete() }
            runCatching { stagedInput.delete() }
            val lower = ioe.message?.lowercase(Locale.US).orEmpty()
            val code = if (lower.contains("space") || lower.contains("enospc")) "STORAGE_FULL" else "UNREADABLE_SOURCE"
            throw SubtitlePipelineException(code, ioe.message ?: "Gagal menyalin video sumber sementara.", ioe)
        }

        if (!stagedInput.exists() || !stagedInput.isFile || !stagedInput.canRead() || stagedInput.length() <= 0L) {
            throw SubtitlePipelineException(
                "UNREADABLE_SOURCE",
                "File video sumber sementara tidak ditemukan atau kosong (${stagedInput.absolutePath})."
            )
        }
        InstaFlowLog.i(
            TAG,
            "Staged content video input: jobId=$jobId path=${stagedInput.absolutePath} " +
                "exists=${stagedInput.exists()} size=${stagedInput.length()} elapsedMs=${System.currentTimeMillis() - copyStartedMs}"
        )
        stagedInput
    }

    private data class SavedVideoDestination(
        val uriString: String,
        val fileName: String,
        val sizeBytes: Long
    )

    private suspend fun saveProcessedVideoFile(
        tempVideoFile: File,
        desiredFileName: String,
        subFolder: String? = null,
        onProgress: suspend (Int) -> Unit
    ): SavedVideoDestination = withContext(Dispatchers.IO) {
        val canonicalTemp = tempVideoFile.canonicalFile
        if (!canonicalTemp.exists() || !canonicalTemp.isFile || !canonicalTemp.canRead() || canonicalTemp.length() <= 0L) {
            throw SubtitlePipelineException("OUTPUT_VALIDATION_FAILED", "File video hasil FFmpeg tidak ditemukan.")
        }
        if (storageManager != null) {
            try {
                val saved = if (subFolder != null) {
                    storageManager.saveArtifactToSubFolder(
                        sourceFile = canonicalTemp,
                        desiredFileName = desiredFileName,
                        container = "mp4",
                        subFolder = subFolder,
                        onProgress = { _, pct -> onProgress(pct) }
                    )
                } else {
                    storageManager.saveArtifact(
                        sourceFile = canonicalTemp,
                        desiredFileName = desiredFileName,
                        container = "mp4",
                        onProgress = { _, pct -> onProgress(pct) }
                    )
                }
                return@withContext SavedVideoDestination(
                    uriString = saved.uriString,
                    fileName = saved.fileName,
                    sizeBytes = saved.sizeBytes
                )
            } catch (ioe: IOException) {
                val lower = ioe.message?.lowercase(Locale.US).orEmpty()
                if (lower.contains("space") || lower.contains("enospc") || lower.contains("full")) {
                    throw SubtitlePipelineException("STORAGE_FULL", "Penyimpanan penuh saat menyimpan video subtitle.", ioe)
                }
                throw SubtitlePipelineException("SAVE_FAILED", ioe.message ?: "Gagal menyimpan video subtitle.", ioe)
            }
        }

        // Unit-test or fallback destination when Hasyim56StorageManager is omitted
        val outBase = appContext?.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: canonicalTemp.parentFile?.parentFile
            ?: File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        val outDir = File(outBase, "instaflow_subtitled_videos").canonicalFile
        ensureDirReady(outDir)
        val finalFile = File(outDir, desiredFileName).canonicalFile
        val expectedBytes = canonicalTemp.length()
        canonicalTemp.copyTo(finalFile, overwrite = true)
        if (!finalFile.exists() || !finalFile.isFile || !finalFile.canRead() || finalFile.length() != expectedBytes) {
            runCatching { finalFile.delete() }
            throw SubtitlePipelineException(
                "SAVE_FAILED",
                "Verifikasi file video hasil gagal setelah penyalinan (${finalFile.absolutePath})."
            )
        }
        runCatching { canonicalTemp.delete() }
        onProgress(100)
        val outUriString = runCatching { Uri.fromFile(finalFile)?.toString() }.getOrNull()
            ?: finalFile.toURI().toString()
        SavedVideoDestination(
            uriString = outUriString,
            fileName = finalFile.name,
            sizeBytes = finalFile.length()
        )
    }
}
