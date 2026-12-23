package com.instaflow.hasyim56.floating

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context

/**
 * Abstraction for reading plain text from the system clipboard on explicit user trigger.
 */
fun interface ClipboardTextProvider {
    fun readPlainText(): String?
}

/**
 * Privacy-compliant, foreground-only clipboard link handler.
 *
 * Strictly complies with Android 10–16 clipboard privacy rules:
 * - Never registers background clipboard listeners.
 * - Never polls the clipboard silently.
 * - Only inspects the clipboard when explicitly triggered by the user or on foreground resume
 *   after the user has opted into clipboard detection in Settings.
 */
class ClipboardLinkHandler(
    private val detector: SocialLinkDetector,
    private val textProvider: ClipboardTextProvider
) {
    constructor(
        context: Context,
        detector: SocialLinkDetector = SocialLinkDetector()
    ) : this(
        detector = detector,
        textProvider = ClipboardTextProvider {
            readClipboardPlainTextSafely(context)
        }
    )

    private var lastHandledNormalizedUrl: String? = null

    /**
     * Reads the current clipboard text once and validates whether it holds a supported link.
     *
     * @param skipIfPreviouslyHandled When true, avoids re-prompting for the exact same URL
     *   already surfaced during this session (e.g., on foreground resume).
     */
    fun checkClipboardOnce(skipIfPreviouslyHandled: Boolean = true): LinkDetectionResult {
        val text = runCatching { textProvider.readPlainText() }.getOrNull()
        if (text.isNullOrBlank()) return LinkDetectionResult.Empty

        val result = detector.detectFromText(
            rawText = text,
            source = LinkSource.CLIPBOARD,
            recordForDedup = skipIfPreviouslyHandled
        )
        return when (result) {
            is LinkDetectionResult.Detected -> {
                if (skipIfPreviouslyHandled && result.link.normalizedUrl == lastHandledNormalizedUrl) {
                    LinkDetectionResult.Duplicate(result.link.normalizedUrl, result.link.detectedAtMs)
                } else {
                    lastHandledNormalizedUrl = result.link.normalizedUrl
                    result
                }
            }
            else -> result
        }
    }

    fun resetSessionCache() {
        lastHandledNormalizedUrl = null
    }

    companion object {
        internal fun readClipboardPlainTextSafely(context: Context): String? {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return null
            if (!clipboard.hasPrimaryClip()) return null
            val desc = clipboard.primaryClipDescription ?: return null
            val isTextMime = desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
            if (!isTextMime) return null
            val item = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return null
            return item.coerceToText(context)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        }
    }
}
