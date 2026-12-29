package com.instaflow.hasyim56.subtitle.tinyasr

import com.instaflow.hasyim56.subtitle.model.SubtitleSegment
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToLong

data class TinyAsrTimedToken(
    val text: String,
    val startMs: Long,
    val endMs: Long
)

data class TinyAsrParseResult(
    val ok: Boolean,
    val cancelled: Boolean,
    val errorCode: String?,
    val errorMessage: String?,
    val segments: List<SubtitleSegment>
)

/**
 * Parses JSON output returned by TinyASR's `tinyasr_file_next()` stream into
 * timestamp-synchronized [SubtitleSegment] cues compatible with existing SRT/VTT/ASS formatters.
 *
 * Supports both:
 * - Word-level arrays: `[{"text":"Halo","start":0.12,"end":0.45}, ...]`
 * - Segment/object chunks: `{"text":"...","start":0.0,"end":2.1,"words":[...]}`
 */
object TinyAsrSegmentParser {
    private const val DEFAULT_MAX_CUE_DURATION_MS = 4_500L
    private const val DEFAULT_MAX_CUE_CHARS = 76
    private const val DEFAULT_PAUSE_SPLIT_MS = 650L
    private const val MIN_SEGMENT_DURATION_MS = 100L

    fun parseNativeResponse(
        rawJson: String,
        mediaDurationMs: Long = 0L,
        maxCueDurationMs: Long = DEFAULT_MAX_CUE_DURATION_MS,
        maxCueChars: Int = DEFAULT_MAX_CUE_CHARS,
        pauseSplitMs: Long = DEFAULT_PAUSE_SPLIT_MS
    ): TinyAsrParseResult {
        val root = runCatching { JSONObject(rawJson) }.getOrElse { err ->
            return TinyAsrParseResult(
                ok = false,
                cancelled = false,
                errorCode = "TINYASR_INVALID_JSON",
                errorMessage = "Format output TinyASR tidak valid: ${err.message}",
                segments = emptyList()
            )
        }

        if (root.optBoolean("cancelled", false)) {
            return TinyAsrParseResult(
                ok = false,
                cancelled = true,
                errorCode = "CANCELLED",
                errorMessage = "Transkripsi TinyASR dibatalkan.",
                segments = emptyList()
            )
        }

        if (!root.optBoolean("ok", false)) {
            return TinyAsrParseResult(
                ok = false,
                cancelled = false,
                errorCode = root.optString("code", "TINYASR_TRANSCRIPTION_FAILED").ifBlank {
                    "TINYASR_TRANSCRIPTION_FAILED"
                },
                errorMessage = root.optString("error", "Transkripsi TinyASR gagal.").ifBlank {
                    "Transkripsi TinyASR gagal."
                },
                segments = emptyList()
            )
        }

        val chunks = root.optJSONArray("chunks") ?: JSONArray()
        val tokens = ArrayList<TinyAsrTimedToken>()
        collectTokensFromArray(chunks, tokens)

        if (tokens.isEmpty()) {
            return TinyAsrParseResult(
                ok = true,
                cancelled = false,
                errorCode = null,
                errorMessage = null,
                segments = emptyList()
            )
        }

        val normalized = normalizeAndClampTokens(tokens, mediaDurationMs)
        val merged = groupTokensIntoSegments(
            tokens = normalized,
            mediaDurationMs = mediaDurationMs,
            maxCueDurationMs = maxCueDurationMs,
            maxCueChars = maxCueChars,
            pauseSplitMs = pauseSplitMs
        )

        return TinyAsrParseResult(
            ok = true,
            cancelled = false,
            errorCode = null,
            errorMessage = null,
            segments = merged
        )
    }

    private fun collectTokensFromArray(arr: JSONArray, out: MutableList<TinyAsrTimedToken>) {
        for (i in 0 until arr.length()) {
            val item = arr.opt(i) ?: continue
            when (item) {
                is JSONArray -> collectTokensFromArray(item, out)
                is JSONObject -> collectTokensFromObject(item, out)
            }
        }
    }

    private fun collectTokensFromObject(obj: JSONObject, out: MutableList<TinyAsrTimedToken>) {
        val nestedWords = obj.optJSONArray("words")
        if (nestedWords != null && nestedWords.length() > 0) {
            collectTokensFromArray(nestedWords, out)
            return
        }
        val nestedSegments = obj.optJSONArray("segments")
        if (nestedSegments != null && nestedSegments.length() > 0) {
            collectTokensFromArray(nestedSegments, out)
            return
        }

        val text = obj.optString("text", "").trim()
        if (text.isEmpty()) return

        val startSec = readFiniteDouble(obj, "start", "t0", "from")
        val endSec = readFiniteDouble(obj, "end", "t1", "to")

        val startMs = if (startSec != null) (startSec * 1000.0).roundToLong() else -1L
        val endMs = if (endSec != null) (endSec * 1000.0).roundToLong() else -1L

        val safeStart = if (startMs >= 0L) startMs else (out.lastOrNull()?.endMs ?: 0L)
        val safeEnd = if (endMs > safeStart) endMs else safeStart + MIN_SEGMENT_DURATION_MS

        out.add(TinyAsrTimedToken(text = text, startMs = safeStart, endMs = safeEnd))
    }

    private fun readFiniteDouble(obj: JSONObject, vararg keys: String): Double? {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = obj.optDouble(key, Double.NaN)
            if (value.isFinite() && value >= 0.0) {
                return value
            }
        }
        return null
    }

    internal fun normalizeAndClampTokens(
        tokens: List<TinyAsrTimedToken>,
        mediaDurationMs: Long
    ): List<TinyAsrTimedToken> {
        val sorted = tokens.sortedWith(compareBy<TinyAsrTimedToken> { it.startMs }.thenBy { it.endMs })
        val hasLimit = mediaDurationMs > 0L
        var lastEnd = 0L
        val result = ArrayList<TinyAsrTimedToken>(sorted.size)

        for (tok in sorted) {
            val rawStart = tok.startMs.coerceAtLeast(0L)
            val rawEnd = tok.endMs.coerceAtLeast(rawStart + 1L)
            if (hasLimit && (lastEnd >= mediaDurationMs || rawStart >= mediaDurationMs)) {
                continue
            }
            val start = maxOf(rawStart, lastEnd)
            val desiredEnd = maxOf(rawEnd, start + 1L)
            val end = if (hasLimit) desiredEnd.coerceAtMost(mediaDurationMs) else desiredEnd
            if (end <= start) continue
            lastEnd = end
            result.add(tok.copy(startMs = start, endMs = end))
        }
        return result
    }

    private fun groupTokensIntoSegments(
        tokens: List<TinyAsrTimedToken>,
        mediaDurationMs: Long,
        maxCueDurationMs: Long,
        maxCueChars: Int,
        pauseSplitMs: Long
    ): List<SubtitleSegment> {
        val segments = ArrayList<SubtitleSegment>()
        var currentStart = 0L
        var currentEnd = 0L
        val textBuilder = StringBuilder()

        fun flush() {
            val text = textBuilder.toString().replace(Regex("\\s+"), " ").trim()
            if (text.isNotEmpty()) {
                val safeEnd = if (mediaDurationMs > 0L) {
                    currentEnd.coerceAtLeast(currentStart + 1L).coerceAtMost(mediaDurationMs)
                } else {
                    currentEnd.coerceAtLeast(currentStart + MIN_SEGMENT_DURATION_MS)
                }
                val safeStart = if (mediaDurationMs > 0L && currentStart >= safeEnd) {
                    (safeEnd - MIN_SEGMENT_DURATION_MS).coerceAtLeast(0L)
                } else {
                    currentStart
                }
                segments.add(
                    SubtitleSegment(
                        index = segments.size + 1,
                        startMs = safeStart,
                        endMs = safeEnd,
                        originalText = text
                    )
                )
            }
            textBuilder.clear()
        }

        for (tok in tokens) {
            if (textBuilder.isEmpty()) {
                currentStart = tok.startMs
                currentEnd = tok.endMs
                textBuilder.append(tok.text)
                continue
            }

            val gapMs = tok.startMs - currentEnd
            val nextDurationMs = tok.endMs - currentStart
            val nextLen = textBuilder.length + 1 + tok.text.length
            val prevEndsSentence = textBuilder.isNotEmpty() &&
                textBuilder[textBuilder.length - 1] in setOf('.', '?', '!')

            val shouldSplit = gapMs >= pauseSplitMs ||
                nextDurationMs > maxCueDurationMs ||
                nextLen > maxCueChars ||
                (prevEndsSentence && (tok.endMs - currentStart) >= 1_200L)

            if (shouldSplit) {
                flush()
                currentStart = tok.startMs
                currentEnd = tok.endMs
                textBuilder.append(tok.text)
            } else {
                val needsSpace = !startsWithClosingPunctuation(tok.text)
                if (needsSpace) textBuilder.append(' ')
                textBuilder.append(tok.text)
                currentEnd = maxOf(currentEnd, tok.endMs)
            }
        }
        flush()

        return segments
    }

    private fun startsWithClosingPunctuation(text: String): Boolean {
        val first = text.firstOrNull() ?: return false
        return first in setOf('.', ',', '!', '?', ';', ':', ')', ']')
    }
}
