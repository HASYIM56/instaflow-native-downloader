package com.instaflow.hasyim56.capacitor.hasyim56

import com.instaflow.hasyim56.domain.model.FacebookFinalFileInfo
import com.instaflow.hasyim56.domain.model.FacebookFormatInfo
import com.instaflow.hasyim56.domain.model.FacebookInspectionMetadata
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Helper terisolasi untuk parsing metadata Facebook dari payload JSON Python yt-dlp,
 * sanitasi nama file aman (menghindari duplikasi), inspeksi file final, dan redaksi log.
 * Tidak mengubah perilaku extractor Instagram, YouTube, maupun TikTok.
 */
object Hasyim56FacebookMediaHelper {

    private val tempSuffixes = listOf(".part", ".ytdl", ".tmp", ".aria2")
    private val nonSlugRegex = Regex("[^a-zA-Z0-9]+")
    private val safeIdRegex = Regex("[^a-zA-Z0-9_-]+")
    private val htmlPrefixes = listOf("<!doctype html", "<html", "<?xml")
    private val signedQueryRegex = Regex(
        "(?i)([?&])(oh|oe|_nc_ohc|_nc_sid|_nc_ht|_nc_gid|_nc_cat|efg|signature|" +
            "token|access_token|c_user|xs|datr|fr|sb|fb_dtsg|lsd|h|hash)=([^&\\s\"'#]+)"
    )

    fun redactSensitiveText(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        return signedQueryRegex.replace(raw) { m -> "${m.groupValues[1]}${m.groupValues[2]}=[REDACTED]" }
    }

    fun isTempFile(file: File): Boolean {
        val lower = file.name.lowercase(Locale.US)
        return tempSuffixes.any { lower.endsWith(it) }
    }

    fun formatDurationHuman(durationSec: Double?): String? {
        if (durationSec == null || durationSec < 0.0 || durationSec.isNaN() || durationSec.isInfinite()) {
            return null
        }
        val total = kotlin.math.round(durationSec).toLong()
        val hours = total / 3600L
        val minutes = (total % 3600L) / 60L
        val seconds = total % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun sanitizeFileName(
        title: String?,
        videoId: String?,
        extension: String = "mp4",
        existingDir: File? = null,
        maxTitleLength: Int = 48
    ): String {
        val safeExt = extension.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "").ifEmpty { "mp4" }
        val safeId = safeIdRegex.replace(videoId.orEmpty(), "").trim('.', '_', '-').ifEmpty { "media" }
        var slug = nonSlugRegex.replace(title.orEmpty().trim(), "_").trim('_').lowercase(Locale.US)
        if (slug.length > maxTitleLength) {
            slug = slug.take(maxTitleLength).trimEnd('_')
        }
        val base = if (slug.isNotEmpty()) "facebook_${slug}_$safeId" else "facebook_$safeId"
        var candidate = "$base.$safeExt"
        if (existingDir == null || !existingDir.isDirectory) return candidate
        var counter = 2
        while (File(existingDir, candidate).exists() && counter <= 999) {
            candidate = "${base}_$counter.$safeExt"
            counter++
        }
        return candidate
    }

    fun parseInspectionMetadata(obj: JSONObject?): FacebookInspectionMetadata? {
        if (obj == null) return null
        val categories = parseStringList(obj.optJSONArray("categories"))
        val tags = parseStringList(obj.optJSONArray("tags"))
        val extra = mutableMapOf<String, String>()
        val extraObj = obj.optJSONObject("extraMetadata")
        if (extraObj != null) {
            val keys = extraObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (!extraObj.isNull(key)) {
                    extra[key] = extraObj.opt(key)?.toString().orEmpty()
                }
            }
        }
        val durationSec = obj.optDoubleOrNull("durationSec")
        return FacebookInspectionMetadata(
            videoId = obj.optNullableString("videoId"),
            title = obj.optNullableString("title"),
            description = obj.optNullableString("description"),
            uploader = obj.optNullableString("uploader"),
            uploaderId = obj.optNullableString("uploaderId"),
            creator = obj.optNullableString("creator"),
            channel = obj.optNullableString("channel"),
            channelId = obj.optNullableString("channelId"),
            webpageUrl = obj.optNullableString("webpageUrl"),
            originalUrl = obj.optNullableString("originalUrl"),
            extractor = obj.optNullableString("extractor"),
            extractorKey = obj.optNullableString("extractorKey"),
            thumbnailUrl = obj.optNullableString("thumbnailUrl"),
            thumbnailWidth = obj.optIntOrNull("thumbnailWidth"),
            thumbnailHeight = obj.optIntOrNull("thumbnailHeight"),
            uploadDate = obj.optNullableString("uploadDate"),
            timestamp = obj.optLongOrNull("timestamp"),
            durationSec = durationSec,
            durationFormatted = obj.optNullableString("durationFormatted") ?: formatDurationHuman(durationSec),
            categories = categories,
            tags = tags,
            viewCount = obj.optLongOrNull("viewCount"),
            likeCount = obj.optLongOrNull("likeCount"),
            commentCount = obj.optLongOrNull("commentCount"),
            repostCount = obj.optLongOrNull("repostCount"),
            availability = obj.optNullableString("availability"),
            qualityTierSummary = obj.optNullableString("qualityTierSummary"),
            hasHd = obj.optBoolean("hasHd", false),
            hasSd = obj.optBoolean("hasSd", false),
            extraMetadata = extra
        )
    }

    fun parseRawFormats(arr: JSONArray?): List<FacebookFormatInfo> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = mutableListOf<FacebookFormatInfo>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val fid = item.optNullableString("formatId") ?: continue
            val ext = item.optNullableString("ext") ?: "mp4"
            out.add(
                FacebookFormatInfo(
                    formatId = fid,
                    formatNote = item.optNullableString("formatNote"),
                    qualityTier = item.optNullableString("qualityTier"),
                    resolution = item.optNullableString("resolution"),
                    width = item.optIntOrNull("width"),
                    height = item.optIntOrNull("height"),
                    aspectRatio = item.optNullableString("aspectRatio"),
                    fps = item.optDoubleOrNull("fps"),
                    vcodec = item.optNullableString("vcodec"),
                    acodec = item.optNullableString("acodec"),
                    audioSampleRate = item.optIntOrNull("audioSampleRate"),
                    audioChannels = item.optIntOrNull("audioChannels"),
                    vbr = item.optDoubleOrNull("vbr"),
                    abr = item.optDoubleOrNull("abr"),
                    tbr = item.optDoubleOrNull("tbr"),
                    filesize = item.optLongOrNull("filesize"),
                    filesizeApprox = item.optLongOrNull("filesizeApprox"),
                    sizeBytes = item.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                    sizeEstimated = item.optBoolean("sizeEstimated", false),
                    sizeSource = item.optString("sizeSource", "unknown"),
                    ext = ext,
                    protocol = item.optNullableString("protocol"),
                    dynamicRange = item.optNullableString("dynamicRange"),
                    qualityEstimate = item.optString("qualityEstimate", ext.uppercase(Locale.US)),
                    hasVideo = item.optBoolean("hasVideo", true),
                    hasAudio = item.optBoolean("hasAudio", true),
                    isAudioOnly = item.optBoolean("isAudioOnly", false)
                )
            )
        }
        return out
    }

    fun parseFinalFileInfo(obj: JSONObject?): FacebookFinalFileInfo? {
        if (obj == null) return null
        val durationSec = obj.optDoubleOrNull("durationSec")
        return FacebookFinalFileInfo(
            filePath = obj.optString("filePath", ""),
            fileName = obj.optString("fileName", ""),
            sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
            extension = obj.optString("extension", ""),
            mimeType = obj.optString("mimeType", "application/octet-stream"),
            resolution = obj.optNullableString("resolution"),
            width = obj.optIntOrNull("width"),
            height = obj.optIntOrNull("height"),
            videoCodec = obj.optNullableString("videoCodec"),
            audioCodec = obj.optNullableString("audioCodec"),
            durationSec = durationSec,
            durationFormatted = obj.optNullableString("durationFormatted") ?: formatDurationHuman(durationSec),
            valid = obj.optBoolean("valid", false),
            validationMessage = obj.optString("validationMessage", "")
        )
    }

    fun inspectFinalFile(
        file: File,
        fallbackInfo: FacebookFinalFileInfo? = null,
        probeBackend: Hasyim56StreamMuxBackend? = null
    ): FacebookFinalFileInfo {
        val ext = file.extension.lowercase(Locale.US).ifEmpty { fallbackInfo?.extension.orEmpty() }
        val mime = when (ext) {
            "mp4" -> "video/mp4"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "opus" -> "audio/opus"
            "ogg" -> "audio/ogg"
            "aac" -> "audio/aac"
            else -> fallbackInfo?.mimeType ?: "application/octet-stream"
        }

        if (!file.exists() || !file.isFile) {
            return FacebookFinalFileInfo(
                filePath = file.absolutePath,
                fileName = file.name,
                sizeBytes = 0L,
                extension = ext,
                mimeType = mime,
                resolution = fallbackInfo?.resolution,
                width = fallbackInfo?.width,
                height = fallbackInfo?.height,
                videoCodec = fallbackInfo?.videoCodec,
                audioCodec = fallbackInfo?.audioCodec,
                durationSec = fallbackInfo?.durationSec,
                durationFormatted = fallbackInfo?.durationFormatted,
                valid = false,
                validationMessage = "File final Facebook tidak ditemukan."
            )
        }
        if (isTempFile(file)) {
            return FacebookFinalFileInfo(
                filePath = file.absolutePath,
                fileName = file.name,
                sizeBytes = file.length(),
                extension = ext,
                mimeType = mime,
                resolution = fallbackInfo?.resolution,
                width = fallbackInfo?.width,
                height = fallbackInfo?.height,
                videoCodec = fallbackInfo?.videoCodec,
                audioCodec = fallbackInfo?.audioCodec,
                durationSec = fallbackInfo?.durationSec,
                durationFormatted = fallbackInfo?.durationFormatted,
                valid = false,
                validationMessage = "File masih berupa file sementara (.part/.ytdl/.tmp/.aria2)."
            )
        }
        val size = file.length()
        if (size <= 0L) {
            return FacebookFinalFileInfo(
                filePath = file.absolutePath,
                fileName = file.name,
                sizeBytes = 0L,
                extension = ext,
                mimeType = mime,
                resolution = fallbackInfo?.resolution,
                width = fallbackInfo?.width,
                height = fallbackInfo?.height,
                videoCodec = fallbackInfo?.videoCodec,
                audioCodec = fallbackInfo?.audioCodec,
                durationSec = fallbackInfo?.durationSec,
                durationFormatted = fallbackInfo?.durationFormatted,
                valid = false,
                validationMessage = "Ukuran file hasil download Facebook 0 byte."
            )
        }
        val isHtmlPayload = runCatching {
            file.inputStream().use { input ->
                val buf = ByteArray(64)
                val read = input.read(buf)
                if (read <= 0) false else {
                    val head = String(buf, 0, read, Charsets.UTF_8).trimStart().lowercase(Locale.US)
                    htmlPrefixes.any { head.startsWith(it) }
                }
            }
        }.getOrDefault(false)
        if (isHtmlPayload) {
            return FacebookFinalFileInfo(
                filePath = file.absolutePath,
                fileName = file.name,
                sizeBytes = size,
                extension = ext,
                mimeType = mime,
                resolution = fallbackInfo?.resolution,
                width = fallbackInfo?.width,
                height = fallbackInfo?.height,
                videoCodec = fallbackInfo?.videoCodec,
                audioCodec = fallbackInfo?.audioCodec,
                durationSec = fallbackInfo?.durationSec,
                durationFormatted = fallbackInfo?.durationFormatted,
                valid = false,
                validationMessage = "Server mengembalikan dokumen HTML, bukan file media Facebook valid."
            )
        }

        val probe = runCatching { probeBackend?.probeMedia(file.absolutePath) }.getOrNull()
        val width = probe?.displayWidth?.takeIf { it > 0 } ?: fallbackInfo?.width
        val height = probe?.displayHeight?.takeIf { it > 0 } ?: fallbackInfo?.height
        val resolution = if (width != null && height != null) "${width}x$height" else fallbackInfo?.resolution
        val durSec = probe?.durationMs?.takeIf { it > 0L }?.let { it / 1000.0 } ?: fallbackInfo?.durationSec

        if (probe != null && !probe.hasVideo && !probe.hasAudio) {
            return FacebookFinalFileInfo(
                filePath = file.absolutePath,
                fileName = file.name,
                sizeBytes = size,
                extension = ext,
                mimeType = mime,
                resolution = resolution,
                width = width,
                height = height,
                videoCodec = probe.videoCodec ?: fallbackInfo?.videoCodec,
                audioCodec = probe.audioCodec ?: fallbackInfo?.audioCodec,
                durationSec = durSec,
                durationFormatted = formatDurationHuman(durSec) ?: fallbackInfo?.durationFormatted,
                valid = false,
                validationMessage = "File hasil download Facebook tidak memiliki stream video maupun audio yang dapat dibaca."
            )
        }
        if (probe != null && probe.hasVideo && (probe.displayWidth <= 0 || probe.displayHeight <= 0)) {
            return FacebookFinalFileInfo(
                filePath = file.absolutePath,
                fileName = file.name,
                sizeBytes = size,
                extension = ext,
                mimeType = mime,
                resolution = resolution,
                width = width,
                height = height,
                videoCodec = probe.videoCodec ?: fallbackInfo?.videoCodec,
                audioCodec = probe.audioCodec ?: fallbackInfo?.audioCodec,
                durationSec = durSec,
                durationFormatted = formatDurationHuman(durSec) ?: fallbackInfo?.durationFormatted,
                valid = false,
                validationMessage = "Stream video Facebook rusak atau memiliki dimensi 0x0."
            )
        }

        return FacebookFinalFileInfo(
            filePath = file.absolutePath,
            fileName = file.name,
            sizeBytes = size,
            extension = ext,
            mimeType = mime,
            resolution = resolution,
            width = width,
            height = height,
            videoCodec = probe?.videoCodec ?: fallbackInfo?.videoCodec,
            audioCodec = probe?.audioCodec ?: fallbackInfo?.audioCodec,
            durationSec = durSec,
            durationFormatted = formatDurationHuman(durSec) ?: fallbackInfo?.durationFormatted,
            valid = true,
            validationMessage = "File valid"
        )
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null || arr.length() == 0) return emptyList()
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i).trim()
            if (s.isNotEmpty() && s !in list) {
                list.add(s)
            }
        }
        return list
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (isNull(key)) return null
        val s = optString(key).trim()
        return s.ifEmpty { null }
    }

    private fun JSONObject.optIntOrNull(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key)
        return when (raw) {
            is Number -> raw.toInt().takeIf { it >= 0 }
            is String -> raw.toIntOrNull()?.takeIf { it >= 0 }
            else -> null
        }
    }

    private fun JSONObject.optLongOrNull(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key)
        return when (raw) {
            is Number -> raw.toLong().takeIf { it >= 0L }
            is String -> raw.toLongOrNull()?.takeIf { it >= 0L }
            else -> null
        }
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key)
        return when (raw) {
            is Number -> raw.toDouble().takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 }
            is String -> raw.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 }
            else -> null
        }
    }
}
