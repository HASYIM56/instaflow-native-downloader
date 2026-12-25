package com.instaflow.hasyim56.floating

import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.floating.ui.FloatingGlassPalette
import com.instaflow.hasyim56.floating.ui.FloatingPreviewSampleState
import com.instaflow.hasyim56.floating.ui.FloatingUiConfig
import com.instaflow.hasyim56.floating.ui.FloatingUiStateProjector
import com.instaflow.hasyim56.floating.ui.FloatingUiSurfaceStyle
import com.instaflow.hasyim56.floating.ui.FloatingUiVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingUiCustomizationTest {

    private fun sampleLink(
        platform: MediaPlatform = MediaPlatform.INSTAGRAM,
        url: String = "https://www.instagram.com/reel/C8xYzDemo01/",
        id: String = "C8xYzDemo01",
        direct: Boolean = false
    ) = DetectedSocialLink(
        platform = platform,
        originalUrl = url,
        normalizedUrl = url,
        mediaId = id,
        mediaType = MediaType.REEL,
        source = LinkSource.SHARE_INTENT,
        detectedAtMs = 10_000L,
        isDirectMediaUrl = direct
    )

    private fun sampleMetadata(platform: MediaPlatform = MediaPlatform.FACEBOOK) = MediaMetadata(
        postId = "fb_1234567890",
        normalizedUrl = "https://www.facebook.com/watch/?v=1234567890",
        mediaType = MediaType.VIDEO,
        authorHandle = "@instaflow_demo",
        authorName = "InstaFlow Demo",
        caption = "Sample high definition watch video\nSecond line ignored",
        thumbnailUrl = "https://example.org/thumb.jpg",
        durationSec = 42.0,
        publishedAt = "2026-01-01",
        sourceMode = "yt-dlp",
        requiresAuth = false,
        formats = listOf(
            MediaFormat(
                id = "hd_1080p",
                label = "1080p Full HD MP4",
                container = "mp4",
                resolution = "1920x1080",
                codec = "h264/aac",
                sizeBytes = 19_503_513L,
                hasAudio = true,
                isAudioOnly = false,
                bitrateKbps = 3400,
                qualityTag = "1080P FHD",
                fps = 30.0
            ),
            MediaFormat(
                id = "sd_720p",
                label = "720p HD MP4",
                container = "mp4",
                resolution = "1280x720",
                codec = "h264/aac",
                sizeBytes = 9_500_000L,
                hasAudio = true,
                isAudioOnly = false,
                bitrateKbps = 1800,
                qualityTag = "720P HD",
                fps = 30.0
            )
        ),
        platform = platform
    )

    @Test
    fun `default UserPreferences preserves legacy floating UI for upgrade safety`() {
        val prefs = UserPreferences()
        assertEquals(FloatingUiVariant.LEGACY, prefs.floatingUiConfig.variant)
        assertEquals(FloatingUiSurfaceStyle.AUTO, prefs.floatingUiConfig.surfaceStyle)
        assertEquals(FloatingUiConfig.DEFAULT_OPACITY, prefs.floatingUiConfig.opacity, 0.0001f)
        assertEquals(FloatingUiConfig.DEFAULT_BLUR_DP, prefs.floatingUiConfig.blurRadiusDp)
        assertTrue(prefs.floatingPopupEnabled)
        assertFalse(prefs.clipboardDetectionEnabled)
    }

    @Test
    fun `variant and surface style fromId parse cleanly and fall back safely`() {
        assertEquals(FloatingUiVariant.LEGACY, FloatingUiVariant.fromId("legacy"))
        assertEquals(FloatingUiVariant.ISLAND, FloatingUiVariant.fromId("ISLAND"))
        assertEquals(FloatingUiVariant.GLASS_DOCK, FloatingUiVariant.fromId("  glass_dock  "))
        assertEquals(FloatingUiVariant.LEGACY, FloatingUiVariant.fromId("unknown_future_variant"))
        assertEquals(FloatingUiVariant.LEGACY, FloatingUiVariant.fromId(null))

        assertEquals(FloatingUiSurfaceStyle.AUTO, FloatingUiSurfaceStyle.fromId("auto"))
        assertEquals(FloatingUiSurfaceStyle.DARK, FloatingUiSurfaceStyle.fromId("DARK"))
        assertEquals(FloatingUiSurfaceStyle.LIGHT, FloatingUiSurfaceStyle.fromId(" light "))
        assertEquals(FloatingUiSurfaceStyle.AUTO, FloatingUiSurfaceStyle.fromId("invalid"))
        assertEquals(FloatingUiSurfaceStyle.AUTO, FloatingUiSurfaceStyle.fromId(null))
    }

    @Test
    fun `FloatingUiConfig sanitizes NaN, infinite, and out-of-range values`() {
        val low = FloatingUiConfig(opacity = 0.05f, blurRadiusDp = -12).sanitized()
        assertEquals(FloatingUiConfig.MIN_OPACITY, low.opacity, 0.0001f)
        assertEquals(FloatingUiConfig.MIN_BLUR_DP, low.blurRadiusDp)
        assertEquals(45, low.effectiveOpacityPercent())

        val high = FloatingUiConfig(opacity = 2.5f, blurRadiusDp = 999).sanitized()
        assertEquals(FloatingUiConfig.MAX_OPACITY, high.opacity, 0.0001f)
        assertEquals(FloatingUiConfig.MAX_BLUR_DP, high.blurRadiusDp)
        assertEquals(98, high.effectiveOpacityPercent())

        val nan = FloatingUiConfig(opacity = Float.NaN, blurRadiusDp = 16).sanitized()
        assertEquals(FloatingUiConfig.DEFAULT_OPACITY, nan.opacity, 0.0001f)

        val inf = FloatingUiConfig(opacity = Float.POSITIVE_INFINITY, blurRadiusDp = 16).sanitized()
        assertEquals(FloatingUiConfig.DEFAULT_OPACITY, inf.opacity, 0.0001f)
    }

    @Test
    fun `surface style resolves dark mode and Android cross-window blur SDK boundary`() {
        val auto = FloatingUiConfig(surfaceStyle = FloatingUiSurfaceStyle.AUTO)
        assertTrue(auto.resolveIsDark(appThemeIsDark = true))
        assertFalse(auto.resolveIsDark(appThemeIsDark = false))

        val dark = FloatingUiConfig(surfaceStyle = FloatingUiSurfaceStyle.DARK)
        assertTrue(dark.resolveIsDark(appThemeIsDark = false))

        val light = FloatingUiConfig(surfaceStyle = FloatingUiSurfaceStyle.LIGHT)
        assertFalse(light.resolveIsDark(appThemeIsDark = true))

        assertFalse(FloatingUiConfig.supportsCrossWindowBlur(30))
        assertTrue(FloatingUiConfig.supportsCrossWindowBlur(31))
        assertTrue(FloatingUiConfig.supportsCrossWindowBlur(35))

        val cfg = FloatingUiConfig(blurRadiusDp = 32)
        assertEquals(96, cfg.effectiveBlurRadiusPx(density = 3.0f))
        assertEquals(32, cfg.effectiveBlurRadiusPx(density = -1.0f))
        assertEquals(32, cfg.effectiveBlurRadiusPx(density = Float.NaN))
        assertEquals(32, cfg.effectiveBlurRadiusPx(density = Float.POSITIVE_INFINITY))
        assertEquals(0, cfg.effectiveBlurRadiusPx(density = 3.0f, maxBlurPx = -5))
        assertEquals(120, FloatingUiConfig(blurRadiusDp = 48).effectiveBlurRadiusPx(density = 4.0f))

        for (pct in 45..98) {
            assertEquals(pct, FloatingUiConfig(opacity = pct / 100f).effectiveOpacityPercent())
        }
    }

    @Test
    fun `glass palette produces distinct dark and light surfaces respecting opacity`() {
        val darkCfg = FloatingUiConfig(
            variant = FloatingUiVariant.GLASS_DOCK,
            opacity = 0.72f,
            blurRadiusDp = 36,
            surfaceStyle = FloatingUiSurfaceStyle.DARK
        )
        val lightCfg = darkCfg.copy(surfaceStyle = FloatingUiSurfaceStyle.LIGHT)

        val darkPalette = FloatingGlassPalette.resolve(darkCfg, appThemeIsDark = false)
        val lightPalette = FloatingGlassPalette.resolve(lightCfg, appThemeIsDark = true)

        assertTrue(darkPalette.isDark)
        assertFalse(lightPalette.isDark)
        assertEquals(0.72f, darkPalette.surfaceFill.alpha, 0.005f)
        assertEquals(0.72f, lightPalette.surfaceFill.alpha, 0.005f)
        assertNotEquals(darkPalette.textPrimary, lightPalette.textPrimary)
    }

    @Test
    fun `state projector maps all FloatingPopupUiState variants accurately across IG, YT, TT, FB`() {
        val hidden = FloatingUiStateProjector.project(FloatingPopupUiState.Hidden)
        assertEquals("READY", hidden.statusBadge)
        assertFalse(hidden.showProgressSection)

        val ytLink = sampleLink(
            platform = MediaPlatform.YOUTUBE,
            url = "https://youtu.be/dQw4w9WgXcQ",
            id = "dQw4w9WgXcQ"
        )
        val detected = FloatingUiStateProjector.project(FloatingPopupUiState.Detected(ytLink))
        assertEquals("DETECTED", detected.statusBadge)
        assertEquals("youtube.com", detected.originDomain)
        assertEquals("Inspect", detected.primaryActionLabel)

        val ttLink = sampleLink(
            platform = MediaPlatform.TIKTOK,
            url = "https://www.tiktok.com/@demo/video/12345",
            id = "12345"
        )
        val inspecting = FloatingUiStateProjector.project(FloatingPopupUiState.Inspecting(ttLink))
        assertEquals("INSPECTING", inspecting.statusBadge)
        assertEquals("tiktok.com", inspecting.originDomain)
        assertTrue(inspecting.isIndeterminate)

        val fbLink = sampleLink(
            platform = MediaPlatform.FACEBOOK,
            url = "https://www.facebook.com/watch/?v=1234567890",
            id = "1234567890"
        )
        val meta = sampleMetadata(MediaPlatform.FACEBOOK)
        val ready = FloatingUiStateProjector.project(
            FloatingPopupUiState.Ready(fbLink, meta, selectedFormatId = "hd_1080p")
        )
        assertEquals("READY", ready.statusBadge)
        assertEquals("facebook.com", ready.originDomain)
        assertEquals("0:42", ready.durationBadge)
        assertTrue(ready.qualityChips.contains("MP4"))
        assertTrue(ready.qualityChips.contains("1080P FHD"))
        assertEquals(6, ready.specs.size)

        val zeroDurationReady = FloatingUiStateProjector.project(
            FloatingPopupUiState.Ready(fbLink, meta.copy(durationSec = 0.0), selectedFormatId = "hd_1080p")
        )
        assertEquals("", zeroDurationReady.durationBadge)

        val longDurationReady = FloatingUiStateProjector.project(
            FloatingPopupUiState.Ready(fbLink, meta.copy(durationSec = 3661.0), selectedFormatId = "hd_1080p")
        )
        assertEquals("1:01:01", longDurationReady.durationBadge)

        val downloading = FloatingUiStateProjector.project(
            FloatingPopupUiState.Downloading(
                link = fbLink,
                downloadId = 7L,
                progressPercent = 140,
                bytesDownloaded = 12_800_000L,
                totalBytes = 18_600_000L,
                statusMessage = "Downloading...",
                metadata = meta,
                selectedFormatId = "hd_1080p"
            )
        )
        assertEquals(100, downloading.progressPercent)
        assertTrue(downloading.isActiveDownload)
        assertEquals("DOWNLOAD ACTIVE", downloading.bulgeCaption)
        assertEquals("Cancel", downloading.primaryActionLabel)

        val success = FloatingUiStateProjector.project(
            FloatingPopupUiState.Success(
                link = fbLink,
                downloadId = 7L,
                fileName = "facebook_1234567890.mp4",
                outputUri = "content://downloads/7",
                savedLocationLabel = "Downloads/InstaFlow/Facebook",
                totalBytes = 19_503_513L,
                metadata = meta
            )
        )
        assertEquals("COMPLETED", success.statusBadge)
        assertEquals(100, success.progressPercent)
        assertTrue(success.isSuccess)
        assertEquals("Open File", success.primaryActionLabel)

        val error = FloatingUiStateProjector.project(
            FloatingPopupUiState.Error(
                link = fbLink,
                errorCode = "NETWORK_TIMEOUT",
                message = "Connection timed out",
                retryable = true,
                attempt = 2
            )
        )
        assertEquals("ERROR", error.statusBadge)
        assertTrue(error.isError)
        assertEquals("Retry", error.primaryActionLabel)

        val cancelled = FloatingUiStateProjector.project(
            FloatingPopupUiState.Error(
                link = fbLink,
                errorCode = "CANCELLED",
                message = "Cancelled by user",
                retryable = true
            )
        )
        assertEquals("CANCELLED", cancelled.statusBadge)
        assertFalse(cancelled.isError)
    }

    @Test
    fun `sample preview models stay aligned with reference states`() {
        val downloading = FloatingUiStateProjector.samplePreview(FloatingPreviewSampleState.DOWNLOADING)
        assertEquals(68, downloading.progressPercent)
        assertEquals("DOWNLOAD ACTIVE", downloading.bulgeCaption)
        assertEquals(6, downloading.specs.size)
        assertEquals(listOf("MP4", "H.264", "1080P FHD", "30 FPS"), downloading.qualityChips)

        val ready = FloatingUiStateProjector.samplePreview(FloatingPreviewSampleState.READY)
        assertEquals("READY", ready.statusBadge)
        assertEquals("Download", ready.primaryActionLabel)

        val saved = FloatingUiStateProjector.samplePreview(FloatingPreviewSampleState.COMPLETED)
        assertEquals("COMPLETED", saved.statusBadge)
        assertEquals(100, saved.progressPercent)
        assertTrue(saved.isSuccess)

        val idle = FloatingUiStateProjector.samplePreview(FloatingPreviewSampleState.IDLE)
        assertEquals("IDLE", idle.statusBadge)
        assertFalse(idle.showProgressSection)
    }

    @Test
    fun `existing DownloadStateManager transitions remain regression-free with customization present`() {
        val stateManager = DownloadStateManager()
        val link = sampleLink()
        val meta = sampleMetadata(MediaPlatform.INSTAGRAM)

        assertTrue(stateManager.showDetected(link))
        stateManager.markReady(link, meta, "hd_1080p")
        assertTrue(stateManager.selectFormat("sd_720p"))
        val ready = stateManager.state.value as FloatingPopupUiState.Ready
        assertEquals("sd_720p", ready.selectedFormatId)

        val model = FloatingUiStateProjector.project(ready)
        assertEquals("720P HD", model.qualityChips.firstOrNull { it.contains("720") })

        stateManager.dismiss()
        assertTrue(stateManager.state.value is FloatingPopupUiState.Hidden)
    }
}
