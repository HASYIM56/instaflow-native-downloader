package com.instaflow.hasyim56.floating

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardAndPermissionTest {

    @Test
    fun `clipboard handler detects link once, suppresses duplicate on resume, and allows manual recheck`() {
        var now = 1_000L
        val detector = SocialLinkDetector(dedupWindowMs = 60_000L, clock = { now })
        var clipboardText: String? = "https://www.instagram.com/p/ClipDemo12/"
        val handler = ClipboardLinkHandler(detector) { clipboardText }

        val first = handler.checkClipboardOnce(skipIfPreviouslyHandled = true)
        assertTrue(first is LinkDetectionResult.Detected)

        now += 500L
        val duplicate = handler.checkClipboardOnce(skipIfPreviouslyHandled = true)
        assertTrue(duplicate is LinkDetectionResult.Duplicate)

        val explicitRecheck = handler.checkClipboardOnce(skipIfPreviouslyHandled = false)
        assertTrue(explicitRecheck is LinkDetectionResult.Detected)

        handler.resetSessionCache()
        clipboardText = "   "
        assertTrue(handler.checkClipboardOnce() is LinkDetectionResult.Empty)

        clipboardText = "https://evil.example.net/video"
        assertTrue(handler.checkClipboardOnce() is LinkDetectionResult.Invalid)
    }

    @Test
    fun `overlay permission manager reports granted and denied accurately`() {
        val context = mockk<Context>(relaxed = true)
        every { context.packageName } returns "com.instaflow.hasyim56"

        val deniedManager = OverlayPermissionManager(
            context = context,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            permissionChecker = { false }
        )
        assertFalse(deniedManager.canDrawOverlays())
        assertEquals(OverlayPermissionStatus.DENIED, deniedManager.status())
        assertEquals(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            deniedManager.resolvedOverlayPermissionAction()
        )
        assertEquals(
            "package:com.instaflow.hasyim56",
            deniedManager.resolvedOverlayPermissionUri()
        )

        val grantedManager = OverlayPermissionManager(
            context = context,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            permissionChecker = { true }
        )
        assertTrue(grantedManager.canDrawOverlays())
        assertEquals(OverlayPermissionStatus.GRANTED, grantedManager.status())
    }

    @Test
    fun `share intent extractor reads EXTRA_TEXT, falls back to EXTRA_SUBJECT, and ignores other actions`() {
        val sendWithText = mockk<Intent>(relaxed = true)
        every { sendWithText.action } returns Intent.ACTION_SEND
        every { sendWithText.getStringExtra(Intent.EXTRA_TEXT) } returns " https://youtu.be/dQw4w9WgXcQ "
        assertEquals("https://youtu.be/dQw4w9WgXcQ", ShareIntentReceiver.extractSharedText(sendWithText))

        val sendWithSubject = mockk<Intent>(relaxed = true)
        every { sendWithSubject.action } returns Intent.ACTION_SEND
        every { sendWithSubject.getStringExtra(Intent.EXTRA_TEXT) } returns null
        every { sendWithSubject.getCharSequenceExtra(Intent.EXTRA_TEXT) } returns null
        every { sendWithSubject.getStringExtra(Intent.EXTRA_SUBJECT) } returns "https://www.instagram.com/reel/Subj01/"
        assertEquals("https://www.instagram.com/reel/Subj01/", ShareIntentReceiver.extractSharedText(sendWithSubject))

        val viewIntent = mockk<Intent>(relaxed = true)
        every { viewIntent.action } returns Intent.ACTION_VIEW
        assertNull(ShareIntentReceiver.extractSharedText(viewIntent))
    }
}
