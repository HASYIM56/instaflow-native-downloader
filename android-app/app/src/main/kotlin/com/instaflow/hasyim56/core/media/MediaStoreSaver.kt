package com.instaflow.hasyim56.core.media

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

@Singleton
class MediaStoreSaver @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "MediaStoreSaver"
        private const val PROGRESS_EMIT_INTERVAL_MS = 150L
    }

    /**
     * Streams downloaded media into Android MediaStore using scoped storage (API 29+)
     * with IS_PENDING atomic commit so partial files never appear in gallery apps.
     * On API 26-28, writes to public directory if WRITE_EXTERNAL_STORAGE is granted
     * (and scans into MediaStore), or falls back safely to app external media directory.
     */
    suspend fun saveStream(
        inputStream: InputStream,
        fileName: String,
        container: String,
        totalBytes: Long,
        onProgress: suspend (bytesWritten: Long, percent: Int) -> Unit
    ): Uri = saveStreamInternal(
        inputStream = inputStream,
        fileName = fileName,
        container = container,
        totalBytes = totalBytes,
        subFolder = null,
        onProgress = onProgress
    )

    suspend fun saveStreamToSubFolder(
        inputStream: InputStream,
        fileName: String,
        container: String,
        totalBytes: Long,
        subFolder: String?,
        onProgress: suspend (bytesWritten: Long, percent: Int) -> Unit
    ): Uri = saveStreamInternal(
        inputStream = inputStream,
        fileName = fileName,
        container = container,
        totalBytes = totalBytes,
        subFolder = sanitizeSubFolder(subFolder),
        onProgress = onProgress
    )

    private fun sanitizeSubFolder(raw: String?): String? {
        val cleaned = raw?.trim()?.replace(Regex("[^A-Za-z0-9_-]"), "") ?: return null
        return cleaned.takeIf { it.isNotEmpty() && it != "." && it != ".." }
    }

    private fun resolveMimeType(container: String): String = when (container.lowercase()) {
        "m4a", "mp4a" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "aac" -> "audio/aac"
        "opus", "ogg" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> "video/mp4"
    }

    private fun isAudioContainer(container: String): Boolean =
        container.lowercase() in setOf("m4a", "mp3", "aac", "opus", "ogg", "flac")

    private fun isImageContainer(container: String): Boolean =
        container.lowercase() in setOf("jpg", "jpeg", "png", "webp")

    private suspend fun saveStreamInternal(
        inputStream: InputStream,
        fileName: String,
        container: String,
        totalBytes: Long,
        subFolder: String?,
        onProgress: suspend (bytesWritten: Long, percent: Int) -> Unit
    ): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val isAudio = isAudioContainer(container)
        val isImage = isImageContainer(container)
        val mimeType = resolveMimeType(container)
        val safeSub = sanitizeSubFolder(subFolder)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext saveLegacyMediaStoreOrAppExternal(
                inputStream = inputStream,
                fileName = fileName,
                isAudio = isAudio,
                isImage = isImage,
                mimeType = mimeType,
                totalBytes = totalBytes,
                subFolder = safeSub,
                onProgress = onProgress
            )
        }

        val collection = when {
            isAudio -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            isImage -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }

        val baseDir = when {
            isAudio -> Environment.DIRECTORY_MUSIC + "/InstaFlow"
            isImage -> Environment.DIRECTORY_PICTURES + "/InstaFlow"
            else -> Environment.DIRECTORY_MOVIES + "/InstaFlow"
        }
        val relativeDir = if (safeSub != null) "$baseDir/$safeSub" else baseDir

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = resolver.insert(collection, values)
            ?: throw IOException("Unable to allocate MediaStore entry in $relativeDir (storage may be full)")

        InstaFlowLog.d(TAG, "Allocated pending MediaStore URI=$uri dir=$relativeDir mime=$mimeType")

        try {
            var written = 0L
            resolver.openOutputStream(uri)?.use { out ->
                val buffer = ByteArray(16 * 1024)
                var lastPct = -1
                var lastEmitMs = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val read = inputStream.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    written += read
                    val pct = if (totalBytes > 0) {
                        ((written * 100) / totalBytes).toInt().coerceIn(0, 99)
                    } else {
                        50
                    }
                    val now = System.currentTimeMillis()
                    if (pct - lastPct >= 2 || now - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS) {
                        lastPct = pct
                        lastEmitMs = now
                        onProgress(written, pct)
                    }
                }
                out.flush()
            } ?: throw IOException("Failed to open MediaStore output stream for $uri")

            if (written <= 0L) {
                throw IOException("Media stream produced 0 bytes; aborting MediaStore commit")
            }

            onProgress(written, 100)

            val finalizeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
                put(MediaStore.MediaColumns.SIZE, written)
            }
            val updatedRows = resolver.update(uri, finalizeValues, null, null)
            if (updatedRows <= 0) {
                InstaFlowLog.w(TAG, "MediaStore finalize update returned $updatedRows rows for $uri")
            }

            verifyReadableUri(uri)
            InstaFlowLog.i(TAG, "Committed MediaStore URI=$uri bytes=$written")
            uri
        } catch (e: Throwable) {
            InstaFlowLog.e(TAG, "Failed saving to MediaStore URI=$uri; cleaning up pending row", e)
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun saveLegacyMediaStoreOrAppExternal(
        inputStream: InputStream,
        fileName: String,
        isAudio: Boolean,
        isImage: Boolean,
        mimeType: String,
        totalBytes: Long,
        subFolder: String? = null,
        onProgress: suspend (bytesWritten: Long, percent: Int) -> Unit
    ): Uri {
        val dirType = when {
            isAudio -> Environment.DIRECTORY_MUSIC
            isImage -> Environment.DIRECTORY_PICTURES
            else -> Environment.DIRECTORY_MOVIES
        }
        val hasLegacyWritePerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED

        val baseDir = if (hasLegacyWritePerm) {
            File(Environment.getExternalStoragePublicDirectory(dirType), "InstaFlow")
        } else {
            InstaFlowLog.w(
                TAG,
                "WRITE_EXTERNAL_STORAGE not granted on API ${Build.VERSION.SDK_INT}; saving to app external media dir"
            )
            File(context.getExternalFilesDir(dirType) ?: context.filesDir, "InstaFlow")
        }
        val targetDir = if (subFolder != null) File(baseDir, subFolder) else baseDir

        if (!targetDir.exists() && !targetDir.mkdirs() && !targetDir.isDirectory) {
            throw IOException("Unable to create media output directory: ${targetDir.absolutePath}")
        }

        val safeFileName = File(fileName).name
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "instaflow_media" }
            .take(180)
        val targetFile = File(targetDir, safeFileName)
        var written = 0L
        try {
            FileOutputStream(targetFile).use { out ->
                val buffer = ByteArray(16 * 1024)
                var lastPct = -1
                var lastEmitMs = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val read = inputStream.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    written += read
                    val pct = if (totalBytes > 0) {
                        ((written * 100) / totalBytes).toInt().coerceIn(0, 99)
                    } else {
                        50
                    }
                    val now = System.currentTimeMillis()
                    if (pct - lastPct >= 2 || now - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS) {
                        lastPct = pct
                        lastEmitMs = now
                        onProgress(written, pct)
                    }
                }
                out.flush()
            }

            if (written <= 0L || !targetFile.isFile || targetFile.length() <= 0L) {
                throw IOException("Saved legacy media file is empty (0 bytes)")
            }
            onProgress(written, 100)

            val scannedUri = scanFileToMediaStore(targetFile.absolutePath, mimeType)
            if (scannedUri != null) {
                InstaFlowLog.i(TAG, "Scanned legacy media to MediaStore URI=$scannedUri bytes=$written")
                return scannedUri
            }

            if (hasLegacyWritePerm) {
                val collection = when {
                    isAudio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    isImage -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.DATA, targetFile.absolutePath)
                    put(MediaStore.MediaColumns.SIZE, written)
                }
                val inserted = runCatching { context.contentResolver.insert(collection, values) }.getOrNull()
                if (inserted != null) {
                    InstaFlowLog.i(TAG, "Inserted legacy MediaStore URI=$inserted bytes=$written")
                    return inserted
                }
            }

            val fallbackUri = Uri.fromFile(targetFile)
            InstaFlowLog.i(TAG, "Saved legacy media file URI=$fallbackUri bytes=$written")
            return fallbackUri
        } catch (t: Throwable) {
            runCatching { targetFile.delete() }
            throw t
        }
    }

    private suspend fun scanFileToMediaStore(path: String, mimeType: String): Uri? =
        suspendCancellableCoroutine { cont ->
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(path),
                    arrayOf(mimeType)
                ) { _, uri ->
                    if (cont.isActive) cont.resume(uri)
                }
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }

    private fun verifyReadableUri(uri: Uri) {
        val afd = context.contentResolver.openAssetFileDescriptor(uri, "r")
            ?: throw IOException("MediaStore URI verification failed (cannot open $uri)")
        afd.use { descriptor ->
            if (descriptor.length == 0L) {
                throw IOException("MediaStore URI points to empty 0-byte entry ($uri)")
            }
        }
    }
}
