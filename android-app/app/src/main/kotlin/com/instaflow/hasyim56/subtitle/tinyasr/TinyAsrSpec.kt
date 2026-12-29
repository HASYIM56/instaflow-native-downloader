package com.instaflow.hasyim56.subtitle.tinyasr

/**
 * Verified specification constants for TinyASR Lightweight.
 *
 * Official sources:
 * - GitHub: https://github.com/dkaraush/tinyasr (pinned commit c2e03f26442ab2e4b9e14c3919a85eede2f86d84)
 * - Native C API headers: https://github.com/dkaraush/tinyasr/blob/main/include/tinyasr.h
 * - Language ID header: https://github.com/dkaraush/tinyasr/blob/main/include/tinylid.h
 * - Hugging Face models: https://huggingface.co/TelegramMessenger/TinyASR
 * - Benchmarks: https://dkaraush.github.io/tinyasr/benchmark.html
 * - License: Apache-2.0 (models & library); Silero VAD (MIT); training corpus YODAS v3 (CC BY 3.0)
 */
object TinyAsrSpec {
    const val ENGINE_ID = "tinyasr"
    const val MODEL_ID = "tinyasr.lightweight"
    const val DISPLAY_NAME = "TinyASR Lightweight (ID & EN)"
    const val BUNDLE_MANIFEST_FILE_NAME = "tinyasr-lightweight.bundle"
    const val BUNDLE_SUBDIR = "tinyasr_lightweight"

    const val UPSTREAM_COMMIT_SHA = "c2e03f26442ab2e4b9e14c3919a85eede2f86d84"
    const val LICENSE_SPDX = "Apache-2.0"
    const val LICENSE_SUMMARY = "Apache-2.0 (TinyASR) · Silero VAD (MIT)"
    const val REPO_URL = "https://github.com/dkaraush/tinyasr"
    const val LICENSE_URL = "https://www.apache.org/licenses/LICENSE-2.0"
    const val MODEL_REPO_URL = "https://huggingface.co/TelegramMessenger/TinyASR"

    /** ABIs packaged by android-app/app/build.gradle.kts. */
    val SUPPORTED_ABIS: Set<String> = setOf("arm64-v8a", "armeabi-v7a", "x86_64")

    /** User-facing message when native library libinstaflow_tinyasr.so is unavailable. */
    const val USER_UNAVAILABLE_MESSAGE =
        "Mesin AI Subtitle tidak tersedia pada versi aplikasi ini. Perbarui aplikasi atau hubungi pengembang."

    /** Verified input audio requirements from TinyASR C API documentation. */
    const val REQUIRED_SAMPLE_RATE_HZ = 16_000
    const val REQUIRED_CHANNELS = 1
    const val REQUIRED_PCM_FORMAT = "f32le_normalized_-1_to_1"

    /** Recommended runtime RAM footprint (~120 MiB per upstream README; minimal streaming buffer). */
    const val MIN_RAM_MB = 512
    const val ESTIMATED_RUNTIME_RAM_MB = 120

    /** Supported ISO language codes for this lightweight pack. */
    val SUPPORTED_LANGUAGE_CODES: Set<String> = setOf("id", "en")

    /** Default beam size (0 delegates to upstream TinyASR default beam = 4). */
    const val DEFAULT_BEAM_SIZE = 0

    data class ArtifactSpec(
        val id: String,
        val remotePath: String,
        val archiveFileName: String,
        val extractedFileName: String,
        val approxArchiveSizeBytes: Long,
        val minExtractedSizeBytes: Long,
        val optionalSha256: String? = null,
        val description: String
    ) {
        val downloadUrl: String
            get() = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/$remotePath"
    }

    val ARTIFACT_ID_MS = ArtifactSpec(
        id = "id-ms",
        remotePath = "models/id-ms.tzf.gz",
        archiveFileName = "id-ms.tzf.gz",
        extractedFileName = "id-ms.tzf",
        approxArchiveSizeBytes = 31_307_736L, // Verified Hugging Face LFS size
        minExtractedSizeBytes = 10_000_000L,
        optionalSha256 = "5f4dc3a9a59b4ffbac3dfcef3cbd487c1859cb3967f38c1400e7a85230ae7eac",
        description = "Indonesian (id) & Malay (ms) INT4 Zipformer pack"
    )

    val ARTIFACT_EN = ArtifactSpec(
        id = "en-es-it-pt",
        remotePath = "models/en-es-it-pt.tzf.gz",
        archiveFileName = "en-es-it-pt.tzf.gz",
        extractedFileName = "en-es-it-pt.tzf",
        approxArchiveSizeBytes = 32_201_841L, // Verified Hugging Face LFS size
        minExtractedSizeBytes = 10_000_000L,
        optionalSha256 = "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20",
        description = "English (en) INT4 Zipformer pack (en-es-it-pt)"
    )

    val ARTIFACT_SILERO_VAD = ArtifactSpec(
        id = "silero-vad",
        remotePath = "models/silero_vad.onnx.gz",
        archiveFileName = "silero_vad.onnx.gz",
        extractedFileName = "silero_vad.onnx",
        approxArchiveSizeBytes = 1_936_861L, // Verified Hugging Face LFS size
        minExtractedSizeBytes = 100_000L,
        optionalSha256 = "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13",
        description = "Silero Voice Activity Detection (ONNX)"
    )

    /** Optional spoken language identification pack (tinylid, 78 languages, ~3.7 MiB gzipped). */
    val ARTIFACT_TINYLID = ArtifactSpec(
        id = "tinylid",
        remotePath = "models/tinylid.bin.gz",
        archiveFileName = "tinylid.bin.gz",
        extractedFileName = "tinylid.bin",
        approxArchiveSizeBytes = 3_877_996L,
        minExtractedSizeBytes = 1_000_000L,
        optionalSha256 = "40237963d6012b31ac8a62a3efe887f0a1a1a07ed6dd99bf0b3e48b739029876",
        description = "TinyLID spoken language identification model (optional)"
    )

    val REQUIRED_ARTIFACTS: List<ArtifactSpec> = listOf(
        ARTIFACT_ID_MS,
        ARTIFACT_EN,
        ARTIFACT_SILERO_VAD
    )

    val TOTAL_APPROX_DOWNLOAD_BYTES: Long = REQUIRED_ARTIFACTS.sumOf { it.approxArchiveSizeBytes }

    fun artifactForLanguage(languageCode: String): ArtifactSpec? {
        return when (languageCode.trim().lowercase()) {
            "id" -> ARTIFACT_ID_MS
            "en" -> ARTIFACT_EN
            else -> null
        }
    }

    fun isSupportedLanguage(languageCode: String?): Boolean {
        if (languageCode.isNullOrBlank()) return false
        return SUPPORTED_LANGUAGE_CODES.contains(languageCode.trim().lowercase())
    }
}
