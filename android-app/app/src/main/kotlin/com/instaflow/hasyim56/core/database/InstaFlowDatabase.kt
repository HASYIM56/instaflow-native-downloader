package com.instaflow.hasyim56.core.database

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "download_history")
data class DownloadHistoryEntity(
    @PrimaryKey val id: String,
    val postId: String,
    val normalizedUrl: String,
    val mediaType: String,
    val formatId: String,
    val formatLabel: String,
    val container: String,
    val authorHandle: String,
    val caption: String,
    val status: String,
    val progress: Int,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val attempt: Int,
    val localUri: String?,
    val fileName: String?,
    val errorCode: String?,
    val errorMessage: String?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val thumbnailUrl: String? = null,
    val storageMode: String? = null,
    val contentChecksum: String? = null
)

@Dao
interface DownloadHistoryDao {
    @Query("SELECT * FROM download_history ORDER BY createdAtEpochMs DESC")
    fun observeAll(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadHistoryEntity)

    @Query(
        "UPDATE download_history SET status = :status, progress = :progress, " +
            "bytesDownloaded = :bytesDownloaded, totalBytes = :totalBytes, " +
            "updatedAtEpochMs = :updatedAt WHERE id = :id"
    )
    suspend fun updateProgress(
        id: String,
        status: String,
        progress: Int,
        bytesDownloaded: Long,
        totalBytes: Long,
        updatedAt: Long
    )

    @Query(
        "UPDATE download_history SET status = :status, progress = 100, " +
            "localUri = :localUri, fileName = :fileName, errorCode = NULL, errorMessage = NULL, " +
            "updatedAtEpochMs = :updatedAt WHERE id = :id"
    )
    suspend fun markCompleted(
        id: String,
        status: String,
        localUri: String,
        fileName: String,
        updatedAt: Long
    )

    @Query(
        "UPDATE download_history SET status = :status, progress = 100, " +
            "bytesDownloaded = :bytesDownloaded, totalBytes = :totalBytes, " +
            "localUri = :localUri, fileName = :fileName, errorCode = NULL, errorMessage = NULL, " +
            "updatedAtEpochMs = :updatedAt WHERE id = :id"
    )
    suspend fun markCompletedWithSize(
        id: String,
        status: String,
        localUri: String,
        fileName: String,
        bytesDownloaded: Long,
        totalBytes: Long,
        updatedAt: Long
    )

    @Query(
        "UPDATE download_history SET status = :status, progress = 100, " +
            "bytesDownloaded = :bytesDownloaded, totalBytes = :totalBytes, " +
            "localUri = :localUri, fileName = :fileName, storageMode = :storageMode, " +
            "errorCode = NULL, errorMessage = NULL, updatedAtEpochMs = :updatedAt WHERE id = :id"
    )
    suspend fun markCompletedWithDetails(
        id: String,
        status: String,
        localUri: String,
        fileName: String,
        storageMode: String,
        bytesDownloaded: Long,
        totalBytes: Long,
        updatedAt: Long
    )

    @Query("UPDATE download_history SET contentChecksum = :checksum WHERE id = :id")
    suspend fun updateContentChecksum(id: String, checksum: String?)

    @Query(
        "UPDATE download_history SET status = :status, errorCode = :errorCode, " +
            "errorMessage = :errorMessage, updatedAtEpochMs = :updatedAt WHERE id = :id"
    )
    suspend fun markFailedOrCancelled(
        id: String,
        status: String,
        errorCode: String?,
        errorMessage: String?,
        updatedAt: Long
    )

    @Query("SELECT * FROM download_history WHERE status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')")
    suspend fun getUnfinished(): List<DownloadHistoryEntity>

    @Query(
        "UPDATE download_history SET status = :status, progress = :progress, attempt = :attempt, " +
            "errorCode = :errorCode, errorMessage = :errorMessage, updatedAtEpochMs = :updatedAt WHERE id = :id"
    )
    suspend fun updateRecoveryState(
        id: String,
        status: String,
        progress: Int,
        attempt: Int,
        errorCode: String?,
        errorMessage: String?,
        updatedAt: Long
    )

    @Query("DELETE FROM download_history WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM download_history")
    suspend fun clearAll()
}

@Database(entities = [DownloadHistoryEntity::class], version = 3, exportSchema = false)
abstract class InstaFlowDatabase : RoomDatabase() {
    abstract fun downloadHistoryDao(): DownloadHistoryDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_history ADD COLUMN thumbnailUrl TEXT")
                db.execSQL("ALTER TABLE download_history ADD COLUMN storageMode TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_history ADD COLUMN contentChecksum TEXT")
            }
        }
    }
}
