package com.instaflow.hasyim56.subtitle.model

enum class AsrEngine(
    val id: String,
    val displayName: String
) {
    WHISPER_CPP("whisper.cpp", "Whisper.cpp"),
    TINY_ASR("tinyasr", "TinyASR Lightweight")
}

enum class WhisperModelId(
    val id: String,
    val fileName: String,
    val displayName: String,
    val sizeBytes: Long,
    val sha256: String,
    val isMultilingual: Boolean,
    val minRamMb: Int,
    val recommendedUse: String,
    val engine: AsrEngine = AsrEngine.WHISPER_CPP,
    val licenseSummary: String = "MIT",
    val licenseUrl: String? = null,
    val supportedLanguageCodes: Set<String> = emptySet()
) {
    TINY_EN(
        id = "tiny.en",
        fileName = "ggml-tiny.en.bin",
        displayName = "Tiny (English-Only)",
        sizeBytes = 77_704_715L,
        sha256 = "921e4cf8686fdd993dcd081a5da5b6c365bfde1162e72b08d75ac75289920b1f",
        isMultilingual = false,
        minRamMb = 1500,
        recommendedUse = "Fastest English-only transcription (~74.1 MB)"
    ),
    BASE_EN(
        id = "base.en",
        fileName = "ggml-base.en.bin",
        displayName = "Base (English-Only)",
        sizeBytes = 147_964_211L,
        sha256 = "a03779c86df3323075f5e796cb2ce5029f00ec8869eee3fdfb897afe36c6d002",
        isMultilingual = false,
        minRamMb = 2000,
        recommendedUse = "Balanced English-only accuracy (~141.1 MB)"
    ),
    TINY(
        id = "tiny",
        fileName = "ggml-tiny.bin",
        displayName = "Tiny (Multilingual)",
        sizeBytes = 77_691_713L,
        sha256 = "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21",
        isMultilingual = true,
        minRamMb = 1500,
        recommendedUse = "Lightweight multilingual & Indonesian (~74.1 MB)"
    ),
    BASE(
        id = "base",
        fileName = "ggml-base.bin",
        displayName = "Base (Multilingual)",
        sizeBytes = 147_951_465L,
        sha256 = "60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe",
        isMultilingual = true,
        minRamMb = 2500,
        recommendedUse = "Recommended for Auto-Detect & Indonesian (~141.1 MB)"
    ),
    SMALL(
        id = "small",
        fileName = "ggml-small.bin",
        displayName = "Small (Multilingual · Advanced)",
        sizeBytes = 487_601_967L,
        sha256 = "1be3a9b2063867b937e64e2ec7483364a79917e157fa98c5d94b5c1fffea987b",
        isMultilingual = true,
        minRamMb = 4000,
        recommendedUse = "Higher accuracy on 4+ GB RAM devices (~465.0 MB)"
    ),
    TINYASR_LIGHTWEIGHT(
        id = com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec.MODEL_ID,
        fileName = com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec.BUNDLE_MANIFEST_FILE_NAME,
        displayName = com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec.DISPLAY_NAME,
        sizeBytes = com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec.TOTAL_APPROX_DOWNLOAD_BYTES,
        sha256 = "",
        isMultilingual = true,
        minRamMb = com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec.MIN_RAM_MB,
        recommendedUse = "Ultra-lightweight offline ASR · ID & EN (~${com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec.ESTIMATED_RUNTIME_RAM_MB} MB RAM · Apache-2.0)",
        engine = AsrEngine.TINY_ASR,
        licenseSummary = com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec.LICENSE_SUMMARY,
        licenseUrl = com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec.LICENSE_URL,
        supportedLanguageCodes = com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec.SUPPORTED_LANGUAGE_CODES
    );

    val downloadUrl: String
        get() = when (engine) {
            AsrEngine.WHISPER_CPP -> "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$fileName"
            AsrEngine.TINY_ASR -> com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec.MODEL_REPO_URL
        }

    fun supportsSourceLanguage(language: SubtitleLanguage): Boolean {
        return when (engine) {
            AsrEngine.WHISPER_CPP -> if (isMultilingual) {
                true
            } else {
                language == SubtitleLanguage.ENGLISH
            }
            AsrEngine.TINY_ASR -> language == SubtitleLanguage.INDONESIAN ||
                language == SubtitleLanguage.ENGLISH ||
                language == SubtitleLanguage.AUTO
        }
    }

    companion object {
        fun fromId(id: String?): WhisperModelId {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: BASE
        }
    }
}

enum class SubtitleLanguage(
    val code: String,
    val displayName: String,
    val localizedName: String
) {
    AUTO("auto", "Auto Detect", "Deteksi Otomatis"),
    INDONESIAN("id", "Indonesian", "Bahasa Indonesia"),
    ENGLISH("en", "English", "Bahasa Inggris");

    companion object {
        fun fromCode(code: String?): SubtitleLanguage {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: AUTO
        }
    }
}

enum class SubtitleMode(
    val id: String,
    val title: String,
    val description: String
) {
    AUTO_DETECT(
        id = "auto_detect",
        title = "Deteksi Bahasa Otomatis",
        description = "Deteksi bahasa audio otomatis dengan opsi terjemahan"
    ),
    EN_TO_ID(
        id = "en_to_id",
        title = "Inggris ke Indonesia",
        description = "Transkripsi audio Inggris lalu terjemahkan ke Bahasa Indonesia"
    ),
    ID_TO_EN(
        id = "id_to_en",
        title = "Indonesia ke Inggris",
        description = "Transkripsi audio Indonesia lalu terjemahkan ke Bahasa Inggris"
    ),
    ORIGINAL_ONLY(
        id = "original_only",
        title = "Bahasa Asli / Tanpa Terjemahan",
        description = "Transkripsi sesuai bahasa audio tanpa menerjemahkan"
    ),
    MANUAL(
        id = "manual",
        title = "Pengaturan Bahasa Manual",
        description = "Pilih bahasa sumber dan target secara manual"
    );

    companion object {
        fun fromId(id: String?): SubtitleMode {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: AUTO_DETECT
        }
    }
}

enum class SubtitleFormat(
    val ext: String,
    val label: String,
    val mimeType: String
) {
    SRT("srt", "SRT (.srt)", "application/x-subrip"),
    VTT("vtt", "WebVTT (.vtt)", "text/vtt");

    companion object {
        fun fromExt(ext: String?): SubtitleFormat {
            return entries.firstOrNull { it.ext.equals(ext, ignoreCase = true) } ?: SRT
        }
    }
}

enum class SubtitleOutputType(
    val id: String,
    val label: String,
    val shortLabel: String,
    val description: String
) {
    HARD_SUBTITLE(
        id = "hard_subtitle",
        label = "Hard Subtitle (Burn-in MP4)",
        shortLabel = "Hard Subtitle",
        description = "Subtitle permanen menyatu dengan gambar video (tampil di semua pemutar)"
    ),
    SOFT_SUBTITLE(
        id = "soft_subtitle",
        label = "Soft Subtitle (Track MP4)",
        shortLabel = "Soft Subtitle",
        description = "Trek subtitle mov_text yang dapat diaktifkan/nonaktifkan di pemutar video"
    ),
    SUBTITLE_ONLY(
        id = "subtitle_only",
        label = "File Subtitle Saja (.srt/.vtt)",
        shortLabel = "Subtitle Saja",
        description = "Hanya mengekspor file teks SRT/VTT terpisah tanpa memproses video"
    );

    val producesVideo: Boolean
        get() = this != SUBTITLE_ONLY

    companion object {
        fun fromId(id: String?): SubtitleOutputType {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: HARD_SUBTITLE
        }
    }
}

data class ResolvedLanguagePlan(
    val sourceLanguage: SubtitleLanguage,
    val targetLanguage: SubtitleLanguage?,
    val translateRequested: Boolean,
    val requiresMultilingualModel: Boolean
)

data class SubtitleSettings(
    val enabled: Boolean = false,
    val modelId: WhisperModelId = WhisperModelId.BASE,
    val mode: SubtitleMode = SubtitleMode.AUTO_DETECT,
    val sourceLanguage: SubtitleLanguage = SubtitleLanguage.AUTO,
    val targetLanguage: SubtitleLanguage = SubtitleLanguage.INDONESIAN,
    val translateOutputInAutoMode: Boolean = false,
    val format: SubtitleFormat = SubtitleFormat.SRT,
    val outputType: SubtitleOutputType = SubtitleOutputType.HARD_SUBTITLE
) {
    fun resolveLanguagePlan(): ResolvedLanguagePlan {
        return when (mode) {
            SubtitleMode.EN_TO_ID -> ResolvedLanguagePlan(
                sourceLanguage = SubtitleLanguage.ENGLISH,
                targetLanguage = SubtitleLanguage.INDONESIAN,
                translateRequested = true,
                requiresMultilingualModel = false
            )
            SubtitleMode.ID_TO_EN -> ResolvedLanguagePlan(
                sourceLanguage = SubtitleLanguage.INDONESIAN,
                targetLanguage = SubtitleLanguage.ENGLISH,
                translateRequested = true,
                requiresMultilingualModel = true
            )
            SubtitleMode.ORIGINAL_ONLY -> ResolvedLanguagePlan(
                sourceLanguage = sourceLanguage,
                targetLanguage = null,
                translateRequested = false,
                requiresMultilingualModel = sourceLanguage != SubtitleLanguage.ENGLISH
            )
            SubtitleMode.AUTO_DETECT -> ResolvedLanguagePlan(
                sourceLanguage = SubtitleLanguage.AUTO,
                targetLanguage = if (translateOutputInAutoMode) targetLanguage else null,
                translateRequested = translateOutputInAutoMode && targetLanguage != SubtitleLanguage.AUTO,
                requiresMultilingualModel = true
            )
            SubtitleMode.MANUAL -> {
                val shouldTranslate = targetLanguage != SubtitleLanguage.AUTO &&
                    targetLanguage != sourceLanguage
                ResolvedLanguagePlan(
                    sourceLanguage = sourceLanguage,
                    targetLanguage = if (shouldTranslate) targetLanguage else null,
                    translateRequested = shouldTranslate,
                    requiresMultilingualModel = sourceLanguage != SubtitleLanguage.ENGLISH
                )
            }
        }
    }

    fun effectiveModel(): WhisperModelId {
        val plan = resolveLanguagePlan()
        if (plan.requiresMultilingualModel && !modelId.isMultilingual) {
            return when (modelId) {
                WhisperModelId.TINY_EN -> WhisperModelId.TINY
                WhisperModelId.BASE_EN -> WhisperModelId.BASE
                else -> WhisperModelId.BASE
            }
        }
        return modelId
    }
}

data class SubtitleSegment(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val originalText: String,
    val translatedText: String? = null
) {
    val displayText: String
        get() = translatedText?.takeIf { it.isNotBlank() } ?: originalText
}

enum class ModelState {
    NOT_DOWNLOADED,
    DOWNLOADING,
    VERIFYING,
    READY,
    CORRUPTED,
    ERROR
}

data class ModelStatusInfo(
    val model: WhisperModelId,
    val state: ModelState,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = model.sizeBytes,
    val progressPercent: Int = 0,
    val filePath: String? = null,
    val errorMessage: String? = null,
    val isRecommendedForDevice: Boolean = false,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val retryAttempt: Int = 0,
    val maxRetries: Int = 0,
    val statusMessage: String? = null,
    val isResumed: Boolean = false
)

enum class SubtitlePipelineStage(val label: String) {
    IDLE("Siap"),
    PREPARING_VIDEO("Menyiapkan video"),
    EXTRACTING_AUDIO("Mengekstrak audio"),
    LOADING_MODEL("Memuat model Whisper"),
    DETECTING_LANGUAGE("Mendeteksi bahasa"),
    TRANSCRIBING("Mentranskripsikan audio"),
    TRANSLATING("Menerjemahkan teks"),
    GENERATING_SUBTITLE("Membuat file subtitle"),
    PROCESSING_VIDEO("Memproses video dengan FFmpeg"),
    VALIDATING_OUTPUT("Memvalidasi hasil output"),
    SAVING_RESULT("Menyimpan hasil"),
    COMPLETED("Selesai"),
    FAILED("Gagal"),
    CANCELLED("Dibatalkan")
}

data class SubtitleJobResult(
    val jobId: String,
    val outputUri: String,
    val fileName: String,
    val format: SubtitleFormat,
    val detectedSourceLanguage: String,
    val languageConfidence: Float?,
    val lowConfidenceWarning: String?,
    val targetLanguage: String?,
    val segmentCount: Int,
    val translationApplied: Boolean,
    val translationProvider: String?,
    val outputType: SubtitleOutputType = SubtitleOutputType.SUBTITLE_ONLY,
    val videoOutputUri: String? = null,
    val videoFileName: String? = null,
    val subtitleOutputUri: String? = outputUri,
    val subtitleFileName: String? = fileName,
    val outputSizeBytes: Long = 0L,
    val audioPreserved: Boolean = false,
    val ffmpegEncoderUsed: String? = null
)

data class SubtitleJobState(
    val jobId: String = "",
    val mediaTitle: String = "",
    val sourceUri: String = "",
    val stage: SubtitlePipelineStage = SubtitlePipelineStage.IDLE,
    val progressPercent: Int? = null,
    val detectedLanguage: String? = null,
    val languageConfidence: Float? = null,
    val lowConfidenceWarning: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val result: SubtitleJobResult? = null
) {
    val isRunning: Boolean
        get() = stage in setOf(
            SubtitlePipelineStage.PREPARING_VIDEO,
            SubtitlePipelineStage.EXTRACTING_AUDIO,
            SubtitlePipelineStage.LOADING_MODEL,
            SubtitlePipelineStage.DETECTING_LANGUAGE,
            SubtitlePipelineStage.TRANSCRIBING,
            SubtitlePipelineStage.TRANSLATING,
            SubtitlePipelineStage.GENERATING_SUBTITLE,
            SubtitlePipelineStage.PROCESSING_VIDEO,
            SubtitlePipelineStage.VALIDATING_OUTPUT,
            SubtitlePipelineStage.SAVING_RESULT
        )
}
