package com.instaflow.hasyim56.domain.repository

import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.MediaMetadata
import kotlinx.coroutines.flow.Flow

interface MediaRepository {
    suspend fun inspectMedia(url: String): AppResult<MediaMetadata>
    suspend fun enqueueDownload(
        metadata: MediaMetadata,
        formatId: String,
        audioTrackId: String? = null
    ): AppResult<DownloadRecord>
    suspend fun cancelDownload(jobId: String): AppResult<Unit>
    suspend fun retryDownload(jobId: String): AppResult<DownloadRecord>
    fun observeHistory(): Flow<List<DownloadRecord>>
    suspend fun getRecord(jobId: String): DownloadRecord?
    suspend fun deleteRecord(jobId: String)
    suspend fun clearHistory()
    suspend fun recoverPendingDownloads() {}
}
