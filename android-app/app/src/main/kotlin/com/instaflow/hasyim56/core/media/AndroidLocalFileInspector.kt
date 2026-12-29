package com.instaflow.hasyim56.core.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.instaflow.hasyim56.domain.duplicate.FileSchemeLocalFileInspector
import com.instaflow.hasyim56.domain.duplicate.LocalFileInspection
import com.instaflow.hasyim56.domain.duplicate.LocalFileInspector
import java.io.File
import java.security.MessageDigest

/**
 * Android-aware read-only file inspector supporting both file:// and content:// (MediaStore/SAF) URIs.
 * Never throws and never modifies, moves, deletes, or overwrites inspected files.
 */
class AndroidLocalFileInspector(
    private val context: Context
) : LocalFileInspector {

    companion object {
        private const val MAX_HASH_BYTES = 100L * 1024L * 1024L
        private const val BUFFER_SIZE = 32 * 1024
    }

    override fun inspect(localUri: String, computeChecksum: Boolean): LocalFileInspection {
        val trimmed = localUri.trim()
        if (trimmed.isEmpty()) return LocalFileInspection(exists = false)

        if (trimmed.startsWith("file:", ignoreCase = true) || trimmed.startsWith("/")) {
            return FileSchemeLocalFileInspector.inspect(trimmed, computeChecksum)
        }

        return try {
            val uri = Uri.parse(trimmed)
            if (uri.scheme.equals("content", ignoreCase = true)) {
                val resolver = context.contentResolver
                val sizeFromQuery = resolver.query(
                    uri,
                    arrayOf(OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
                    } else {
                        null
                    }
                }

                val streamCheck = resolver.openInputStream(uri)
                if (streamCheck == null) {
                    return LocalFileInspection(exists = false)
                }

                streamCheck.use { input ->
                    val shouldHash = computeChecksum &&
                        (sizeFromQuery == null || sizeFromQuery in 1L..MAX_HASH_BYTES)
                    if (!shouldHash) {
                        return LocalFileInspection(
                            exists = true,
                            sizeBytes = sizeFromQuery?.takeIf { it > 0L }
                        )
                    }
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buf = ByteArray(BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        total += read
                        if (total > MAX_HASH_BYTES) {
                            return LocalFileInspection(
                                exists = true,
                                sizeBytes = sizeFromQuery?.takeIf { it > 0L } ?: total
                            )
                        }
                        digest.update(buf, 0, read)
                    }
                    LocalFileInspection(
                        exists = true,
                        sizeBytes = sizeFromQuery?.takeIf { it > 0L } ?: total.takeIf { it > 0L },
                        sha256 = digest.digest().joinToString("") { "%02x".format(it) }
                    )
                }
            } else {
                val path = uri.path?.takeIf { it.isNotBlank() } ?: return LocalFileInspection(exists = false)
                FileSchemeLocalFileInspector.inspect(File(path).absolutePath, computeChecksum)
            }
        } catch (_: Throwable) {
            LocalFileInspection(exists = false, unreadable = true)
        }
    }
}
