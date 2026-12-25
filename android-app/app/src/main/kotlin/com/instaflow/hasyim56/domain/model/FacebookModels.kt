package com.instaflow.hasyim56.domain.model

enum class FacebookLifecycleState {
    QUEUED,
    INITIALIZING,
    VALIDATING,
    EXTRACTING,
    READY,
    DOWNLOADING,
    PROCESSING,
    SAVING,
    COMPLETED,
    FAILED,
    CANCELLED
}

enum class FacebookQualityTier {
    BEST,
    HD,
    SD,
    LOW,
    AUDIO,
    MANUAL
}

/**
 * Metadata hasil inspeksi Facebook dari extractor resmi yt-dlp (`extract_info(url, download=False)`).
 * Dipisahkan secara eksplisit dari daftar format yang dapat diunduh dan info file final.
 */
data class FacebookInspectionMetadata(
    val videoId: String?,
    val title: String?,
    val description: String?,
    val uploader: String?,
    val uploaderId: String?,
    val creator: String?,
    val channel: String?,
    val channelId: String?,
    val webpageUrl: String?,
    val originalUrl: String?,
    val extractor: String?,
    val extractorKey: String?,
    val thumbnailUrl: String?,
    val thumbnailWidth: Int?,
    val thumbnailHeight: Int?,
    val uploadDate: String?,
    val timestamp: Long?,
    val durationSec: Double?,
    val durationFormatted: String?,
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val viewCount: Long?,
    val likeCount: Long?,
    val commentCount: Long?,
    val repostCount: Long?,
    val availability: String?,
    val qualityTierSummary: String? = null,
    val hasHd: Boolean = false,
    val hasSd: Boolean = false,
    val extraMetadata: Map<String, String> = emptyMap()
)

/**
 * Detail teknis satu format stream Facebook yang benar-benar tersedia dari extractor yt-dlp.
 */
data class FacebookFormatInfo(
    val formatId: String,
    val formatNote: String?,
    val qualityTier: String?,
    val resolution: String?,
    val width: Int?,
    val height: Int?,
    val aspectRatio: String?,
    val fps: Double?,
    val vcodec: String?,
    val acodec: String?,
    val audioSampleRate: Int?,
    val audioChannels: Int?,
    val vbr: Double?,
    val abr: Double?,
    val tbr: Double?,
    val filesize: Long?,
    val filesizeApprox: Long?,
    val sizeBytes: Long,
    val sizeEstimated: Boolean,
    val sizeSource: String,
    val ext: String,
    val protocol: String?,
    val dynamicRange: String?,
    val qualityEstimate: String,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val isAudioOnly: Boolean
)

/**
 * Informasi file final Facebook setelah unduhan selesai dan terverifikasi.
 */
data class FacebookFinalFileInfo(
    val filePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val extension: String,
    val mimeType: String,
    val resolution: String?,
    val width: Int?,
    val height: Int?,
    val videoCodec: String?,
    val audioCodec: String?,
    val durationSec: Double?,
    val durationFormatted: String?,
    val valid: Boolean,
    val validationMessage: String
)
