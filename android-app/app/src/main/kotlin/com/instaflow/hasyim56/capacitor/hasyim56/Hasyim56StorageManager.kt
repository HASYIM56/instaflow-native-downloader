package com.instaflow.hasyim56.capacitor.hasyim56

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.core.media.MediaStoreSaver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

data class Hasyim56SavedArtifact(
    val uriString: String,
    val storageMode: String,
    val fileName: String,
    val sizeBytes: Long
)

class Hasyim56StorageManager(
    private val context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mediaStoreSaver = MediaStoreSaver(context.applicationContext)

    fun getPersistedTreeUri(): Uri? {
        val raw = prefs.getString(KEY_SAF_TREE_URI, null) ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()?.takeIf { uri ->
            context.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isWritePermission
            }
        }
    }

    fun persistTreeUri(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, flags)
        }.onFailure {
            InstaFlowLog.w(TAG, "Unable to take persistable URI permission for $uri", it)
        }
        prefs.edit().putString(KEY_SAF_TREE_URI, uri.toString()).apply()
    }

    fun clearPersistedTreeUri() {
        val current = getPersistedTreeUri()
        if (current != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.releasePersistableUriPermission(current, flags)
            }
        }
        prefs.edit().remove(KEY_SAF_TREE_URI).apply()
    }

    suspend fun saveArtifact(
        sourceFile: File,
        desiredFileName: String,
        container: String,
        onProgress: suspend (written: Long, pct: Int) -> Unit
    ): Hasyim56SavedArtifact = saveArtifactInternal(
        sourceFile = sourceFile,
        desiredFileName = desiredFileName,
        container = container,
        subFolder = null,
        onProgress = onProgress
    )

    suspend fun saveArtifactToSubFolder(
        sourceFile: File,
        desiredFileName: String,
        container: String,
        subFolder: String?,
        onProgress: suspend (written: Long, pct: Int) -> Unit
    ): Hasyim56SavedArtifact {
        val safeSub = sanitizeSubFolder(subFolder)
        return if (safeSub == null) {
            saveArtifact(sourceFile, desiredFileName, container, onProgress)
        } else {
            saveArtifactInternal(
                sourceFile = sourceFile,
                desiredFileName = desiredFileName,
                container = container,
                subFolder = safeSub,
                onProgress = onProgress
            )
        }
    }

    private fun sanitizeSubFolder(raw: String?): String? {
        val cleaned = raw?.trim()?.replace(Regex("[^A-Za-z0-9_-]"), "") ?: return null
        return cleaned.takeIf { it.isNotEmpty() && it != "." && it != ".." }
    }

    private fun resolveMimeType(container: String): String = when (container.lowercase()) {
        "m4a" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "opus" -> "audio/ogg"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "txt" -> "text/plain"
        "json" -> "application/json"
        else -> "video/mp4"
    }

    private suspend fun saveArtifactInternal(
        sourceFile: File,
        desiredFileName: String,
        container: String,
        subFolder: String?,
        onProgress: suspend (written: Long, pct: Int) -> Unit
    ): Hasyim56SavedArtifact = withContext(Dispatchers.IO) {
        if (!sourceFile.isFile || !sourceFile.canRead() || sourceFile.length() <= 0L) {
            throw IOException("Processed media file is missing or empty: ${sourceFile.name}")
        }

        val rawBase = File(desiredFileName).name
        val dotIdx = rawBase.lastIndexOf('.')
        val stem = (if (dotIdx > 0) rawBase.substring(0, dotIdx) else rawBase)
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_', '.', ' ')
            .ifBlank { "instaflow_media" }
            .take(160)
        val ext = (if (dotIdx > 0 && dotIdx < rawBase.lastIndex) rawBase.substring(dotIdx + 1) else container)
            .replace(Regex("[^A-Za-z0-9]"), "")
            .lowercase()
            .take(12)
        val cleanName = if (ext.isNotEmpty()) "$stem.$ext" else stem
        val safeSub = sanitizeSubFolder(subFolder)
        val totalBytes = sourceFile.length()
        val safTreeUri = getPersistedTreeUri()

        if (safTreeUri != null) {
            val treeDoc = DocumentFile.fromTreeUri(context, safTreeUri)
            if (treeDoc != null && treeDoc.canWrite()) {
                val parentDoc = if (safeSub != null) {
                    treeDoc.findFile(safeSub)?.takeIf { it.isDirectory && it.canWrite() }
                        ?: treeDoc.createDirectory(safeSub)
                        ?: throw IOException("Failed to create subfolder '$safeSub' in selected SAF directory")
                } else {
                    treeDoc
                }
                val mimeType = resolveMimeType(container)
                val targetDoc = parentDoc.createFile(mimeType, cleanName)
                    ?: throw IOException("Failed to create SAF document in selected directory")

                try {
                    var written = 0L
                    context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                        sourceFile.inputStream().use { input ->
                            val buf = ByteArray(16 * 1024)
                            var lastPct = -1
                            var lastEmitMs = 0L
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buf)
                                if (read == -1) break
                                out.write(buf, 0, read)
                                written += read
                                val pct = if (totalBytes > 0) ((written * 100) / totalBytes).toInt().coerceIn(0, 99) else 50
                                val now = System.currentTimeMillis()
                                if (pct - lastPct >= 2 || now - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS) {
                                    lastPct = pct
                                    lastEmitMs = now
                                    onProgress(written, pct)
                                }
                            }
                            out.flush()
                        }
                    } ?: throw IOException("Failed to open SAF output stream for ${targetDoc.uri}")

                    if (written <= 0L) {
                        throw IOException("SAF write produced 0 bytes; aborting save")
                    }
                    onProgress(written, 100)

                    context.contentResolver.openAssetFileDescriptor(targetDoc.uri, "r")?.use { afd ->
                        if (afd.length == 0L) {
                            throw IOException("Saved SAF file is empty (0 bytes)")
                        }
                    }

                    sourceFile.delete()
                    InstaFlowLog.i(TAG, "Saved media artifact to SAF URI=${targetDoc.uri} subFolder=${safeSub ?: "root"} bytes=$written")
                    return@withContext Hasyim56SavedArtifact(
                        uriString = targetDoc.uri.toString(),
                        storageMode = "storage_access_framework",
                        fileName = cleanName,
                        sizeBytes = written
                    )
                } catch (t: Throwable) {
                    InstaFlowLog.e(TAG, "Failed writing SAF artifact ${targetDoc.uri}", t)
                    runCatching { targetDoc.delete() }
                    throw t
                }
            } else {
                InstaFlowLog.w(TAG, "Persisted SAF tree URI $safTreeUri is not writable; falling back to MediaStore")
            }
        }

        val mediaUri = sourceFile.inputStream().use { stream ->
            if (safeSub != null) {
                mediaStoreSaver.saveStreamToSubFolder(
                    inputStream = stream,
                    fileName = cleanName,
                    container = container,
                    totalBytes = totalBytes,
                    subFolder = safeSub,
                    onProgress = onProgress
                )
            } else {
                mediaStoreSaver.saveStream(
                    inputStream = stream,
                    fileName = cleanName,
                    container = container,
                    totalBytes = totalBytes,
                    onProgress = onProgress
                )
            }
        }
        sourceFile.delete()
        InstaFlowLog.i(TAG, "Saved media artifact to MediaStore URI=$mediaUri subFolder=${safeSub ?: "root"} bytes=$totalBytes")

        Hasyim56SavedArtifact(
            uriString = mediaUri.toString(),
            storageMode = "scoped_mediastore",
            fileName = cleanName,
            sizeBytes = totalBytes
        )
    }

    companion object {
        private const val TAG = "Hasyim56Storage"
        private const val PREFS_NAME = "hasyim56_ytdlp_storage_prefs"
        private const val KEY_SAF_TREE_URI = "hasyim56_saf_tree_uri"
        private const val PROGRESS_EMIT_INTERVAL_MS = 150L
    }
}
