package com.instaflow.hasyim56.floating

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.instaflow.hasyim56.MainActivity
import com.instaflow.hasyim56.core.datastore.UserPreferencesStore
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Lightweight, transparent trampoline Activity that receives Android Share Intents
 * (`ACTION_SEND`, MIME `text/plain`, `Intent.EXTRA_TEXT`).
 *
 * Behavior:
 * - Validates and deduplicates the shared URL via [SocialLinkDetector].
 * - If floating popup is enabled and `SYSTEM_ALERT_WINDOW` permission is granted,
 *   displays the floating overlay and finishes immediately without leaving the current app.
 * - Otherwise, forwards the validated URL directly to [MainActivity] so the user can
 *   inspect and download cleanly inside InstaFlow.
 */
@AndroidEntryPoint
class ShareIntentReceiver : ComponentActivity() {

    @Inject
    lateinit var floatingPopupManager: FloatingPopupManager

    @Inject
    lateinit var preferencesStore: UserPreferencesStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
        finish()
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming == null || incoming.action != Intent.ACTION_SEND) return
        val mime = incoming.type?.lowercase().orEmpty()
        if (mime.isNotEmpty() && !mime.startsWith("text/")) {
            return
        }

        val sharedText = extractSharedText(incoming)
        when (val result = floatingPopupManager.socialLinkDetector.detectFromText(sharedText, LinkSource.SHARE_INTENT)) {
            is LinkDetectionResult.Detected -> {
                val popupEnabled = runCatching {
                    runBlocking {
                        withTimeoutOrNull(800L) {
                            preferencesStore.preferences.first().floatingPopupEnabled
                        } ?: true
                    }
                }.getOrDefault(true)

                val shownOverlay = popupEnabled && floatingPopupManager.showForLink(
                    link = result.link,
                    autoInspect = true
                )
                if (!shownOverlay) {
                    forwardToMainActivity(result.link)
                }
            }
            is LinkDetectionResult.Duplicate -> {
                InstaFlowLog.d("ShareIntentReceiver", "Duplicate share ignored for ${result.normalizedUrl}")
            }
            is LinkDetectionResult.Invalid -> {
                Toast.makeText(this, result.reason, Toast.LENGTH_SHORT).show()
            }
            is LinkDetectionResult.Empty -> {
                Toast.makeText(this, "No link found in shared text.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun forwardToMainActivity(link: DetectedSocialLink) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(FloatingPopupManager.EXTRA_SHARED_URL, link.normalizedUrl)
            putExtra(FloatingPopupManager.EXTRA_OPEN_FROM_POPUP, false)
        }
        runCatching { startActivity(intent) }
            .onFailure { err ->
                InstaFlowLog.e("ShareIntentReceiver", "Failed forwarding shared URL to MainActivity", err)
            }
    }

    companion object {
        fun extractSharedText(intent: Intent?): String? {
            if (intent == null || intent.action != Intent.ACTION_SEND) return null
            val textExtra = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            if (!textExtra.isNullOrEmpty()) return textExtra
            val charSeqExtra = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()
            if (!charSeqExtra.isNullOrEmpty()) return charSeqExtra
            val subjectExtra = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()
            if (!subjectExtra.isNullOrEmpty()) return subjectExtra
            val clipData = intent.clipData ?: return null
            for (i in 0 until clipData.itemCount) {
                val item = clipData.getItemAt(i) ?: continue
                val itemText = item.text?.toString()?.trim()
                if (!itemText.isNullOrEmpty()) return itemText
                val itemUri = item.uri?.toString()?.trim()
                if (!itemUri.isNullOrEmpty() && (
                        itemUri.startsWith("https://", ignoreCase = true) ||
                            itemUri.startsWith("http://", ignoreCase = true)
                        )
                ) {
                    return itemUri
                }
            }
            return null
        }
    }
}
