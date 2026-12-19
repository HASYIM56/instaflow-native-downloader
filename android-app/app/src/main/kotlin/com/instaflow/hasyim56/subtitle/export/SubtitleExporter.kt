package com.instaflow.hasyim56.subtitle.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StorageManager
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.subtitle.model.SubtitleFormat
import com.instaflow.hasyim56.subtitle.model.SubtitleSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale

data class SavedSubtitleFile(
    val uriString: String,
    val fileName: String,
    val format: SubtitleFormat,
    val byteCount: Long,
    val storageMode: String
)

object SubtitleFormatter {

    private fun singleLineText(seg: SubtitleSegment): String =
        seg.displayText.replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun sanitizeSegments(segments: List<SubtitleSegment>): List<SubtitleSegment> {
        val cleaned = segments
            .mapNotNull { seg ->
                val text = singleLineText(seg)
                if (text.isEmpty()) {
                    null
                } else {
                    val safeStart = seg.startMs.coerceAtLeast(0L)
                    val safeEnd = seg.endMs.coerceAtLeast(safeStart + 100L)
                    seg.copy(
                        startMs = safeStart,
                        endMs = safeEnd,
                        originalText = seg.originalText.trim(),
                        translatedText = seg.translatedText?.trim()
                    )
                }
            }
            .sortedWith(compareBy<SubtitleSegment> { it.startMs }.thenBy { it.endMs })

        return cleaned.mapIndexed { idx, seg ->
            seg.copy(index = idx + 1)
        }
    }

    fun format(segments: List<SubtitleSegment>, format: SubtitleFormat): String {
        val normalized = sanitizeSegments(segments)
        return when (format) {
            SubtitleFormat.SRT -> toSrt(normalized)
            SubtitleFormat.VTT -> toVtt(normalized)
        }
    }

    private val SRT_TIMESTAMP_LINE = Regex("""^\d{2}:\d{2}:\d{2},\d{3} --> \d{2}:\d{2}:\d{2},\d{3}$""")
    private val VTT_TIMESTAMP_LINE = Regex("""^\d{2}:\d{2}:\d{2}\.\d{3} --> \d{2}:\d{2}:\d{2}\.\d{3}$""")

    fun validateSubtitleContent(content: String, format: SubtitleFormat): String? {
        if (content.isBlank()) {
            return "Konten subtitle kosong."
        }
        val normalized = content.replace("\r\n", "\n").trim()
        return when (format) {
            SubtitleFormat.SRT -> {
                val blocks = normalized.split(Regex("""\n{2,}""")).filter { it.isNotBlank() }
                if (blocks.isEmpty()) return "Struktur SRT tidak memiliki blok cue."
                for ((idx, block) in blocks.withIndex()) {
                    val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    if (lines.size < 3) {
                        return "Blok SRT #${idx + 1} tidak lengkap (kurang dari 3 baris)."
                    }
                    val cueIndex = lines[0].toIntOrNull()
                    if (cueIndex == null || cueIndex <= 0) {
                        return "Indeks SRT tidak valid pada blok #${idx + 1}: '${lines[0]}'."
                    }
                    if (!SRT_TIMESTAMP_LINE.matches(lines[1])) {
                        return "Format timestamp SRT tidak valid pada blok #${idx + 1}: '${lines[1]}'."
                    }
                    val textLines = lines.drop(2).joinToString(" ").trim()
                    if (textLines.isEmpty()) {
                        return "Teks subtitle SRT kosong pada blok #${idx + 1}."
                    }
                }
                null
            }
            SubtitleFormat.VTT -> {
                val lines = normalized.lines()
                if (lines.firstOrNull()?.trim()?.startsWith("WEBVTT") != true) {
                    return "Header WEBVTT tidak ditemukan."
                }
                val body = lines.drop(1).joinToString("\n").trim()
                val blocks = body.split(Regex("""\n{2,}""")).filter { it.isNotBlank() }
                if (blocks.isEmpty()) return "Struktur WebVTT tidak memiliki blok cue."
                for ((idx, block) in blocks.withIndex()) {
                    val cueLines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    val tsLineIdx = cueLines.indexOfFirst { VTT_TIMESTAMP_LINE.matches(it) }
                    if (tsLineIdx < 0 || tsLineIdx == cueLines.lastIndex) {
                        return "Format timestamp/teks WebVTT tidak valid pada blok #${idx + 1}."
                    }
                }
                null
            }
        }
    }

    fun toSrt(segments: List<SubtitleSegment>): String {
        val normalized = sanitizeSegments(segments)
        if (normalized.isEmpty()) return ""
        return buildString {
            normalized.forEachIndexed { idx, seg ->
                if (idx > 0) append("\n")
                append(seg.index).append('\n')
                append(formatTimestamp(seg.startMs, comma = true))
                append(" --> ")
                append(formatTimestamp(seg.endMs, comma = true))
                append('\n')
                append(singleLineText(seg)).append('\n')
            }
        }
    }

    fun toVtt(segments: List<SubtitleSegment>): String {
        val normalized = sanitizeSegments(segments)
        return buildString {
            append("WEBVTT\n")
            if (normalized.isNotEmpty()) {
                append('\n')
                normalized.forEachIndexed { idx, seg ->
                    if (idx > 0) append('\n')
                    append(seg.index).append('\n')
                    append(formatTimestamp(seg.startMs, comma = false))
                    append(" --> ")
                    append(formatTimestamp(seg.endMs, comma = false))
                    append('\n')
                    append(singleLineText(seg)).append('\n')
                }
            }
        }
    }

    fun toAss(
        segments: List<SubtitleSegment>,
        playResX: Int = 1080,
        playResY: Int = 1920,
        fontName: String = "Plus Jakarta Sans"
    ): String {
        val normalized = sanitizeSegments(segments)
        val safeW = playResX.coerceAtLeast(320)
        val safeH = playResY.coerceAtLeast(320)
        val fontSize = ((minOf(safeW, safeH) * 0.048).toInt()).coerceIn(22, 64)
        val marginV = ((safeH * 0.08).toInt()).coerceIn(24, 180)
        val marginLR = ((safeW * 0.06).toInt()).coerceIn(20, 120)
        val outlinePx = ((fontSize * 0.08).toInt()).coerceIn(2, 4)

        return buildString {
            append("[Script Info]\n")
            append("Title: InstaFlow AI Subtitle\n")
            append("ScriptType: v4.00+\n")
            append("WrapStyle: 0\n")
            append("ScaledBorderAndShadow: yes\n")
            append("PlayResX: ").append(safeW).append('\n')
            append("PlayResY: ").append(safeH).append('\n')
            append('\n')
            append("[V4+ Styles]\n")
            append("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\n")
            append("Style: Default,")
                .append(fontName).append(',')
                .append(fontSize).append(',')
                .append("&H00FFFFFF,&H0000FFFF,&H00101010,&H80000000,")
                .append("-1,0,0,0,100,100,0,0,1,")
                .append(outlinePx).append(",1,2,")
                .append(marginLR).append(',').append(marginLR).append(',').append(marginV).append(",1\n")
            append('\n')
            append("[Events]\n")
            append("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n")
            normalized.forEach { seg ->
                append("Dialogue: 0,")
                append(formatAssTimestamp(seg.startMs)).append(',')
                append(formatAssTimestamp(seg.endMs)).append(',')
                append("Default,,0,0,0,,")
                append(escapeAssText(singleLineText(seg))).append('\n')
            }
        }
    }

    fun formatAssTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val minutes = (clamped % 3_600_000L) / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val centis = (clamped % 1_000L) / 10L
        return String.format(Locale.US, "%d:%02d:%02d.%02d", hours, minutes, seconds, centis)
    }

    fun escapeAssText(text: String): String {
        return text
            .replace("\\", "\\\\")
            .replace("{", "\\{")
            .replace("}", "\\}")
            .replace("\r\n", "\\N")
            .replace("\n", "\\N")
            .replace("\r", "\\N")
    }

    fun formatTimestamp(ms: Long, comma: Boolean): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val minutes = (clamped % 3_600_000L) / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val millis = clamped % 1_000L
        val sep = if (comma) ',' else '.'
        return String.format(Locale.US, "%02d:%02d:%02d%c%03d", hours, minutes, seconds, sep, millis)
    }

    fun buildSafeFileName(
        baseTitle: String,
        languageTag: String,
        format: SubtitleFormat,
        uniqueSuffix: String = ""
    ): String {
        val rawStem = baseTitle.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .ifBlank { "instaflow_subtitle" }
            .take(48)
        val lang = languageTag.replace(Regex("[^A-Za-z0-9_-]"), "").ifBlank { "sub" }
        val suffix = if (uniqueSuffix.isBlank()) "" else "_${uniqueSuffix.replace(Regex("[^A-Za-z0-9_-]"), "")}"
        return "${rawStem}_${lang}${suffix}.${format.ext}"
    }

    fun buildSafeVideoFileName(
        baseTitle: String,
        languageTag: String,
        outputTag: String,
        uniqueSuffix: String = ""
    ): String {
        val rawStem = baseTitle.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .ifBlank { "instaflow_video" }
            .take(44)
        val lang = languageTag.replace(Regex("[^A-Za-z0-9_-]"), "").ifBlank { "sub" }
        val mode = outputTag.replace(Regex("[^A-Za-z0-9_-]"), "").ifBlank { "subtitled" }
        val suffix = if (uniqueSuffix.isBlank()) "" else "_${uniqueSuffix.replace(Regex("[^A-Za-z0-9_-]"), "")}"
        return "${rawStem}_sub_${lang}_${mode}${suffix}.mp4"
    }
}

class SubtitleExporter(
    private val context: Context,
    private val storageManager: Hasyim56StorageManager
) {
    companion object {
        private const val TAG = "SubtitleExporter"
    }

    suspend fun exportSubtitle(
        segments: List<SubtitleSegment>,
        format: SubtitleFormat,
        baseTitle: String,
        languageTag: String
    ): SavedSubtitleFile = withContext(Dispatchers.IO) {
        val startedMs = System.currentTimeMillis()
        val content = SubtitleFormatter.format(segments, format)
        if (content.isBlank()) {
            throw IOException("Tidak ada teks subtitle yang dapat diekspor.")
        }
        val validationError = SubtitleFormatter.validateSubtitleContent(content, format)
        if (validationError != null) {
            throw IOException("Validasi struktur ${format.ext.uppercase(Locale.US)} gagal: $validationError")
        }

        val bytes = content.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) {
            throw IOException("Konten subtitle 0 byte tidak dapat diekspor.")
        }
        val uniqueStamp = (System.currentTimeMillis() % 100_000L).toString()
        val fileName = SubtitleFormatter.buildSafeFileName(
            baseTitle = baseTitle,
            languageTag = languageTag,
            format = format,
            uniqueSuffix = uniqueStamp
        )

        // 1. Save to user's persisted SAF directory if configured (never touching original video)
        val safTreeUri = storageManager.getPersistedTreeUri()
        if (safTreeUri != null) {
            val treeDoc = DocumentFile.fromTreeUri(context, safTreeUri)
            if (treeDoc != null && treeDoc.canWrite()) {
                val targetDoc = treeDoc.createFile(format.mimeType, fileName)
                if (targetDoc != null) {
                    try {
                        context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                            out.write(bytes)
                            out.flush()
                        } ?: throw IOException("Gagal membuka output stream SAF untuk subtitle")
                        verifyWrittenContentUri(targetDoc.uri)
                        val elapsed = System.currentTimeMillis() - startedMs
                        InstaFlowLog.i(TAG, "Exported subtitle via SAF: ${targetDoc.uri} ($fileName, bytes=${bytes.size}, ${elapsed}ms)")
                        return@withContext SavedSubtitleFile(
                            uriString = targetDoc.uri.toString(),
                            fileName = fileName,
                            format = format,
                            byteCount = bytes.size.toLong(),
                            storageMode = "storage_access_framework"
                        )
                    } catch (t: Throwable) {
                        InstaFlowLog.w(TAG, "SAF subtitle export failed, falling back to Downloads/app dir", t)
                        runCatching { targetDoc.delete() }
                    }
                }
            }
        }

        // 2. Android 10+ MediaStore.Downloads (Download/InstaFlow/Subtitles)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relativeDir = "${Environment.DIRECTORY_DOWNLOADS}/InstaFlow/Subtitles"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, format.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: throw IOException("Gagal membuka MediaStore output stream")
                    val doneValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                        put(MediaStore.MediaColumns.SIZE, bytes.size)
                    }
                    resolver.update(uri, doneValues, null, null)
                    verifyWrittenContentUri(uri)
                    val elapsed = System.currentTimeMillis() - startedMs
                    InstaFlowLog.i(TAG, "Exported subtitle to MediaStore Downloads: $uri ($fileName, bytes=${bytes.size}, ${elapsed}ms)")
                    return@withContext SavedSubtitleFile(
                        uriString = uri.toString(),
                        fileName = fileName,
                        format = format,
                        byteCount = bytes.size.toLong(),
                        storageMode = "mediastore_downloads"
                    )
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    InstaFlowLog.w(TAG, "MediaStore subtitle export failed, falling back to app external dir", t)
                }
            }
        }

        // 3. Safe internal/app-external fallback (never overwrites original video)
        val outDir = (context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir)
            .let { File(it, "subtitles").canonicalFile }
        if (!outDir.exists() && !outDir.mkdirs() && !outDir.isDirectory) {
            throw IOException("Tidak dapat membuat folder output subtitle: ${outDir.absolutePath}")
        }
        val outFile = File(outDir, fileName).canonicalFile
        FileOutputStream(outFile).use { out ->
            out.write(bytes)
            out.flush()
            runCatching { out.fd.sync() }
        }
        if (!outFile.exists() || !outFile.isFile || !outFile.canRead() || outFile.length() != bytes.size.toLong()) {
            runCatching { outFile.delete() }
            throw IOException("Verifikasi file subtitle gagal setelah penulisan (${outFile.absolutePath}, size=${outFile.length()} vs ${bytes.size}).")
        }
        val uriString = runCatching { Uri.fromFile(outFile)?.toString() }.getOrNull()
            ?: outFile.toURI().toString()
        val elapsed = System.currentTimeMillis() - startedMs
        InstaFlowLog.i(TAG, "Exported subtitle to app dir: $uriString (bytes=${bytes.size}, ${elapsed}ms)")
        SavedSubtitleFile(
            uriString = uriString,
            fileName = fileName,
            format = format,
            byteCount = outFile.length(),
            storageMode = "app_documents"
        )
    }

    private fun verifyWrittenContentUri(uri: Uri) {
        val afd = context.contentResolver.openAssetFileDescriptor(uri, "r")
            ?: throw IOException("File subtitle tersimpan tidak dapat dibuka kembali untuk verifikasi: $uri")
        afd.use { descriptor ->
            if (descriptor.length == 0L) {
                throw IOException("File subtitle tersimpan berukuran 0 byte: $uri")
            }
        }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val probe = ByteArray(16)
            val read = stream.read(probe)
            if (read <= 0) {
                throw IOException("Stream file subtitle tersimpan kosong: $uri")
            }
        } ?: throw IOException("Tidak dapat membaca ulang stream file subtitle: $uri")
    }
}
