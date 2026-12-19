package com.instaflow.hasyim56.core.network

import kotlinx.serialization.Serializable
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Streaming

@Serializable
data class InspectRequestDto(val url: String)

@Serializable
data class DownloadRequestDto(
    val url: String,
    val formatId: String
)

@Serializable
data class MediaFormatDto(
    val id: String,
    val label: String,
    val container: String,
    val resolution: String,
    val codec: String,
    val sizeBytes: Long,
    val hasAudio: Boolean,
    val isAudioOnly: Boolean,
    val sizeEstimated: Boolean = false,
    val sizeSource: String = "unknown",
    val bitrateKbps: Int = 0,
    val verifiedBitrate: Boolean = false,
    val qualityTag: String = ""
)

@Serializable
data class MediaMetadataDto(
    val postId: String,
    val normalizedUrl: String,
    val mediaType: String,
    val authorHandle: String,
    val authorName: String,
    val caption: String,
    val thumbnailUrl: String? = null,
    val durationSec: Double = 0.0,
    val publishedAt: String = "",
    val sourceMode: String = "public_url_preview",
    val requiresAuth: Boolean = false,
    val formats: List<MediaFormatDto> = emptyList(),
    val embedUrl: String? = null,
    val availableMaxAudioKbps: Int = 0
)

@Serializable
data class DownloadJobDto(
    val id: String,
    val postId: String,
    val normalizedUrl: String,
    val mediaType: String,
    val formatId: String,
    val formatLabel: String,
    val container: String,
    val authorHandle: String = "",
    val caption: String = "",
    val status: String,
    val progress: Int = 0,
    val bytesDownloaded: Long = 0,
    val totalBytes: Long = 0,
    val attempt: Int = 1,
    val maxAttempts: Int = 3,
    val fileName: String? = null,
    val downloadUrl: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null
)

@Serializable
data class ApiErrorDto(
    val code: String,
    val message: String,
    val requestId: String? = null,
    val retryable: Boolean = false
)

@Serializable
data class BiometricRegisterRequestDto(
    val deviceId: String,
    val publicKeySpkiB64: String
)

@Serializable
data class BiometricRegisterResponseDto(
    val deviceId: String,
    val registered: Boolean,
    val algorithm: String,
    val registeredAt: String
)

@Serializable
data class BiometricChallengeRequestDto(
    val deviceId: String
)

@Serializable
data class BiometricChallengeResponseDto(
    val challengeId: String,
    val deviceId: String,
    val nonceB64: String,
    val expiresAt: String
)

@Serializable
data class BiometricVerifyRequestDto(
    val deviceId: String,
    val challengeId: String,
    val signatureB64: String
)

@Serializable
data class BiometricVerifyResponseDto(
    val verified: Boolean,
    val deviceId: String,
    val token: String,
    val tokenType: String,
    val expiresAt: String
)

interface InstaFlowApi {
    @POST("api/v1/media/inspect")
    suspend fun inspectMedia(@Body request: InspectRequestDto): Response<MediaMetadataDto>

    @POST("api/v1/downloads")
    suspend fun startDownload(@Body request: DownloadRequestDto): Response<DownloadJobDto>

    @GET("api/v1/downloads/{id}")
    suspend fun getDownloadStatus(@Path("id") id: String): Response<DownloadJobDto>

    @POST("api/v1/downloads/{id}/cancel")
    suspend fun cancelDownload(@Path("id") id: String): Response<DownloadJobDto>

    @POST("api/v1/downloads/{id}/retry")
    suspend fun retryDownload(@Path("id") id: String): Response<DownloadJobDto>

    @Streaming
    @GET("api/v1/downloads/{id}/file")
    suspend fun streamDownloadFile(@Path("id") id: String): Response<ResponseBody>

    @DELETE("api/v1/history/{id}")
    suspend fun deleteHistoryItem(@Path("id") id: String): Response<Unit>

    @DELETE("api/v1/history")
    suspend fun clearHistory(): Response<Unit>

    @POST("api/v1/auth/biometric/register")
    suspend fun registerBiometricKey(@Body request: BiometricRegisterRequestDto): Response<BiometricRegisterResponseDto>

    @POST("api/v1/auth/biometric/challenge")
    suspend fun requestBiometricChallenge(@Body request: BiometricChallengeRequestDto): Response<BiometricChallengeResponseDto>

    @POST("api/v1/auth/biometric/verify")
    suspend fun verifyBiometricChallenge(@Body request: BiometricVerifyRequestDto): Response<BiometricVerifyResponseDto>
}
