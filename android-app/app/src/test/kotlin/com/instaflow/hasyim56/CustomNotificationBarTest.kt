package com.instaflow.hasyim56

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.core.app.NotificationManagerCompat
import com.instaflow.hasyim56.core.notification.CustomNotificationThemeResolver
import com.instaflow.hasyim56.core.notification.DownloadNotificationHelper
import com.instaflow.hasyim56.core.notification.DownloadProgressTracker
import com.instaflow.hasyim56.core.notification.NotificationDownloadState
import com.instaflow.hasyim56.core.notification.NotificationJobMetadata
import com.instaflow.hasyim56.core.notification.NotificationLayoutMode
import com.instaflow.hasyim56.core.notification.NotificationStylePrefs
import com.instaflow.hasyim56.core.notification.NotificationThumbnailLoader
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.ui.theme.MochiPalettes
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CustomNotificationBarTest {

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("app/$relativePath"),
            File("android-app/app/$relativePath")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate $relativePath from ${File(".").absolutePath}")
    }

    private fun inMemorySharedPrefs(): Pair<SharedPreferences, MutableMap<String, Any?>> {
        val data = mutableMapOf<String, Any?>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { editor.putBoolean(any(), any()) } answers {
            data[firstArg()] = secondArg<Boolean>()
            editor
        }
        every { editor.remove(any()) } answers {
            data.remove(firstArg())
            editor
        }
        every { editor.clear() } answers {
            data.clear()
            editor
        }
        every { editor.commit() } returns true
        every { editor.apply() } answers { }

        val prefs = mockk<SharedPreferences>(relaxed = true)
        every { prefs.getBoolean(any(), any()) } answers {
            (data[firstArg()] as? Boolean) ?: secondArg()
        }
        every { prefs.edit() } returns editor
        return prefs to data
    }

    @Test
    fun `custom notification bar preference persists across simulated restarts`() {
        val (prefs, backing) = inMemorySharedPrefs()
        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        every {
            context.getSharedPreferences(NotificationStylePrefs.PREFS_NAME, Context.MODE_PRIVATE)
        } returns prefs

        // Default ON
        assertTrue(NotificationStylePrefs.isCustomNotificationBarEnabled(context))
        assertTrue(UserPreferences().customNotificationBarEnabled)

        // Switch OFF synchronously
        NotificationStylePrefs.setCustomNotificationBarEnabled(context, false, commitSync = true)
        assertFalse(NotificationStylePrefs.isCustomNotificationBarEnabled(context))
        assertEquals(false, backing[NotificationStylePrefs.KEY_CUSTOM_BAR_ENABLED])

        // Simulated restart with new Context reading same backing store
        val restartedContext = mockk<Context>(relaxed = true)
        every { restartedContext.applicationContext } returns restartedContext
        every {
            restartedContext.getSharedPreferences(NotificationStylePrefs.PREFS_NAME, Context.MODE_PRIVATE)
        } returns prefs
        assertFalse(NotificationStylePrefs.isCustomNotificationBarEnabled(restartedContext))

        // Switch back ON
        NotificationStylePrefs.setCustomNotificationBarEnabled(restartedContext, true, commitSync = true)
        assertTrue(NotificationStylePrefs.isCustomNotificationBarEnabled(context))
    }

    @Test
    fun `layout mode switches cleanly between custom island and standard system notification`() {
        assertEquals(
            NotificationLayoutMode.CUSTOM_ISLAND,
            CustomNotificationThemeResolver.resolveLayoutMode(customEnabled = true, remoteViewsAvailable = true)
        )
        assertEquals(
            NotificationLayoutMode.SYSTEM_STANDARD,
            CustomNotificationThemeResolver.resolveLayoutMode(customEnabled = false, remoteViewsAvailable = true)
        )
        // Safety fallback if RemoteViews fails on OEM ROM
        assertEquals(
            NotificationLayoutMode.SYSTEM_STANDARD,
            CustomNotificationThemeResolver.resolveLayoutMode(customEnabled = true, remoteViewsAvailable = false)
        )
    }

    @Test
    fun `palette adapts dynamically across all 7 native themes and all 7 download states with readable contrast`() {
        assertEquals(7, AppTheme.entries.size)
        assertEquals(7, NotificationDownloadState.entries.size)
        val seenIslandColors = mutableSetOf<Int>()

        for (theme in AppTheme.entries) {
            val tokens = MochiPalettes.forTheme(theme)
            for (state in NotificationDownloadState.entries) {
                val palette = CustomNotificationThemeResolver.resolvePalette(tokens, state)
                assertEquals(theme, palette.theme)
                assertEquals(state, palette.state)
                assertEquals(theme.isDark, palette.isDark)

                val primaryContrast = CustomNotificationThemeResolver.contrastRatio(
                    palette.textPrimary,
                    palette.islandBg
                )
                assertTrue(
                    "Low primary text contrast (${primaryContrast}) for ${theme.id}/${state.name}",
                    primaryContrast >= 4.5
                )

                val accentContrast = CustomNotificationThemeResolver.contrastRatio(
                    palette.stateAccent,
                    palette.islandBg
                )
                assertTrue(
                    "Low accent contrast (${accentContrast}) for ${theme.id}/${state.name}",
                    accentContrast >= 3.0
                )

                seenIslandColors.add(palette.islandBg)
            }
        }

        // Light vs dark polarity must produce distinctly different surfaces
        val lightPalette = CustomNotificationThemeResolver.resolvePalette(
            AppTheme.MINIMAL_WHITE,
            NotificationDownloadState.DOWNLOADING
        )
        val darkPalette = CustomNotificationThemeResolver.resolvePalette(
            AppTheme.PITCH_BLACK,
            NotificationDownloadState.DOWNLOADING
        )
        assertNotEquals(lightPalette.islandBg, darkPalette.islandBg)
        assertTrue(
            CustomNotificationThemeResolver.relativeLuminance(lightPalette.islandBg) >
                CustomNotificationThemeResolver.relativeLuminance(darkPalette.islandBg)
        )
        assertTrue("Expected distinct surface colors across native themes", seenIslandColors.size >= 6)
    }

    @Test
    fun `app name resolves dynamically from PackageManager without hardcoding`() {
        val pm = mockk<PackageManager>(relaxed = true)
        val appInfo = mockk<ApplicationInfo>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        every { context.packageManager } returns pm
        every { context.applicationInfo } returns appInfo
        every { pm.getApplicationLabel(appInfo) } returns "CustomBrandApp"

        val resolved = CustomNotificationThemeResolver.resolveAppName(context)
        assertEquals("CustomBrandApp", resolved)

        // When PackageManager label is blank, fall back to string resource (never hardcoded)
        every { pm.getApplicationLabel(appInfo) } returns "   "
        every { context.getString(R.string.app_name) } returns "ResourceAppName"
        assertEquals("ResourceAppName", CustomNotificationThemeResolver.resolveAppName(context))

        val stripped = CustomNotificationThemeResolver.stripAppPrefix(
            rawTitle = "CustomBrandApp · video_clip.mp4",
            appName = resolved
        )
        assertEquals("video_clip.mp4", stripped)

        // Layouts must NOT hardcode "InstaFlow" in header text
        listOf(
            "src/main/res/layout/notification_island_collapsed.xml",
            "src/main/res/layout/notification_island_expanded.xml",
            "src/main/res/layout/notification_island_status.xml"
        ).forEach { rel ->
            val xml = resolveProjectFile(rel).readText()
            assertFalse("Found hardcoded app name in $rel", xml.contains("android:text=\"InstaFlow\""))
            assertTrue("Missing dynamic island_app_name view in $rel", xml.contains("island_app_name"))
        }
    }

    @Test
    fun `canPostNotifications returns false when system notifications are disabled`() {
        val context = mockk<Context>(relaxed = true)
        val managerCompat = mockk<NotificationManagerCompat>(relaxed = true)
        every { managerCompat.areNotificationsEnabled() } returns false

        mockkStatic(NotificationManagerCompat::class)
        try {
            every { NotificationManagerCompat.from(context) } returns managerCompat
            val helper = DownloadNotificationHelper(context)
            assertFalse(helper.canPostNotifications())
        } finally {
            unmockkStatic(NotificationManagerCompat::class)
        }
    }

    @Test
    fun `display metadata formatting handles bytes eta platforms and indeterminate progress`() {
        assertEquals("—", CustomNotificationThemeResolver.formatBytes(0L))
        assertEquals("512 B", CustomNotificationThemeResolver.formatBytes(512L))
        assertEquals("12.5 MB", CustomNotificationThemeResolver.formatBytes((12.5 * 1024 * 1024).toLong()))

        assertEquals("—", CustomNotificationThemeResolver.formatEta(0L))
        assertEquals("45d", CustomNotificationThemeResolver.formatEta(45L))
        assertEquals("2m 15d", CustomNotificationThemeResolver.formatEta(135L))
        assertEquals("1j 5m", CustomNotificationThemeResolver.formatEta(3900L))

        assertEquals("YouTube", CustomNotificationThemeResolver.resolvePlatformLabel("youtube_demo.mp4"))
        assertEquals("TikTok", CustomNotificationThemeResolver.resolvePlatformLabel("https://www.tiktok.com/@a/video/1"))
        assertEquals("Facebook", CustomNotificationThemeResolver.resolvePlatformLabel("https://fb.watch/abc/"))
        assertEquals("Instagram", CustomNotificationThemeResolver.resolvePlatformLabel("instagram reel"))

        val indeterminate = CustomNotificationThemeResolver.buildDisplayMeta(
            appName = "InstaFlow",
            rawTitle = "InstaFlow · demo_clip.mp4",
            statusText = "Menyiapkan...",
            progress = 0,
            state = NotificationDownloadState.DOWNLOADING
        )
        assertTrue(indeterminate.isIndeterminate)
        assertEquals("•••", indeterminate.percentLabel)
        assertEquals("demo_clip.mp4", indeterminate.mediaTitle)
        assertEquals("MP4", indeterminate.formatBadge)

        val completed = CustomNotificationThemeResolver.buildDisplayMeta(
            appName = "InstaFlow",
            rawTitle = "youtube_clip.mp4",
            statusText = "Saved to Movies/InstaFlow/Youtube",
            progress = 85,
            state = NotificationDownloadState.COMPLETED
        )
        assertEquals(100, completed.progress)
        assertEquals("100%", completed.percentLabel)
        assertEquals("YouTube", completed.platformLabel)
    }

    @Test
    fun `custom island notification resources and drawables all exist`() {
        val required = listOf(
            "src/main/res/layout/notification_island_collapsed.xml",
            "src/main/res/layout/notification_island_expanded.xml",
            "src/main/res/layout/notification_island_status.xml",
            "src/main/res/drawable/ic_notif_island_download.xml",
            "src/main/res/drawable/ic_notif_island_pause.xml",
            "src/main/res/drawable/ic_notif_island_done.xml",
            "src/main/res/drawable/ic_notif_island_error.xml",
            "src/main/res/drawable/ic_notif_island_play.xml",
            "src/main/res/drawable/notif_island_progress_bar.xml",
            "src/main/res/drawable/notif_island_surface_shape.xml",
            "src/main/res/drawable/notif_island_surface_stroke.xml",
            "src/main/res/drawable/notif_island_box_shape.xml",
            "src/main/res/drawable/notif_island_badge_shape.xml",
            "src/main/res/drawable/notif_island_pill_shape.xml",
            "src/main/res/drawable/ic_notif_island_processing.xml",
            "src/main/res/drawable/ic_notif_island_cancelled.xml",
            "src/main/res/drawable/ic_notif_meta_size.xml",
            "src/main/res/drawable/ic_notif_meta_source.xml",
            "src/main/res/drawable/ic_notif_meta_speed.xml",
            "src/main/res/drawable/ic_notif_meta_clock.xml",
            "src/main/res/drawable/ic_notif_btn_cancel.xml",
            "src/main/res/drawable/ic_notif_btn_retry.xml",
            "src/main/res/drawable/ic_notif_btn_open.xml",
            "src/main/res/drawable/notif_island_badge_chip.xml",
            "src/main/res/drawable/notif_island_control_shape.xml",
            "src/main/res/drawable/notif_island_control_stroke.xml"
        )
        required.forEach { rel ->
            assertTrue("Missing custom notification resource: $rel", resolveProjectFile(rel).isFile)
        }
    }

    @Test
    fun `progress tracker computes real ema speed eta history cap and stage resets`() {
        val tracker = DownloadProgressTracker(maxEntries = 3, maxHistoryPoints = 4, emaAlpha = 0.5)
        tracker.registerMetadata(
            NotificationJobMetadata(
                jobId = "job_1",
                title = "Night Drive",
                fileName = "yt_night_drive.mp4",
                platformLabel = "YouTube",
                formatBadge = "MP4",
                resolutionBadge = "1080p",
                codecBadge = "H.264",
                totalBytes = 10_000_000L
            ),
            nowMs = 1_000L
        )

        // First sample after 1s with 1 MB downloaded => ~1 MB/s
        val s1 = tracker.recordSample("job_1", bytesDownloaded = 1_000_000L, totalBytes = 10_000_000L, nowMs = 2_000L)
        assertEquals(1_000_000L, s1.speedBytesPerSec)
        assertEquals(9L, s1.etaSeconds)
        assertEquals(listOf(1_000_000L), s1.speedHistory)

        // Second sample after 1s with +2 MB => EMA(0.5 * 2MB + 0.5 * 1MB) = 1.5 MB/s
        val s2 = tracker.recordSample("job_1", bytesDownloaded = 3_000_000L, totalBytes = 10_000_000L, nowMs = 3_000L)
        assertEquals(1_500_000L, s2.speedBytesPerSec)
        assertEquals(2, s2.speedHistory.size)
        assertTrue(s2.etaSeconds in 4L..6L)

        // Cap sparkline history at maxHistoryPoints = 4
        tracker.recordSample("job_1", 4_000_000L, 10_000_000L, 4_000L)
        tracker.recordSample("job_1", 5_000_000L, 10_000_000L, 5_000L)
        val s5 = tracker.recordSample("job_1", 6_000_000L, 10_000_000L, 6_000L)
        assertEquals(4, s5.speedHistory.size)

        // Stage reset (bytes drop) does not produce negative speed or crash
        val reset = tracker.recordSample("job_1", bytesDownloaded = 100_000L, totalBytes = 10_000_000L, nowMs = 7_000L)
        assertTrue(reset.speedBytesPerSec >= 0L)

        // Eviction respects maxEntries = 3
        tracker.recordSample("job_2", 10L, 100L, 8_000L)
        tracker.recordSample("job_3", 10L, 100L, 9_000L)
        tracker.recordSample("job_4", 10L, 100L, 10_000L)
        assertEquals(null, tracker.snapshot("job_1"))
        assertTrue(tracker.snapshot("job_4") != null)
    }

    @Test
    fun `v2 speed resolution codec duration and https thumbnail helpers behave safely`() {
        assertEquals("0" to "KB/s", CustomNotificationThemeResolver.formatSpeedParts(0L))
        assertEquals("512" to "KB/s", CustomNotificationThemeResolver.formatSpeedParts(512L * 1024L))
        assertEquals("4.2" to "MB/s", CustomNotificationThemeResolver.formatSpeedParts((4.2 * 1024 * 1024).toLong()))

        assertEquals("—", CustomNotificationThemeResolver.formatEtaNatural(-1.0))
        assertEquals("< 1 dtk", CustomNotificationThemeResolver.formatEtaNatural(0.4))
        assertEquals("12 dtk", CustomNotificationThemeResolver.formatEtaNatural(11.2))
        assertEquals("1 mnt 05 dtk", CustomNotificationThemeResolver.formatEtaNatural(65.0))

        assertEquals("4K", CustomNotificationThemeResolver.parseResolutionBadge("2160p Ultra HD", null))
        assertEquals("1080p", CustomNotificationThemeResolver.parseResolutionBadge("Full HD", "hd_1080p"))
        assertEquals("AUDIO", CustomNotificationThemeResolver.parseResolutionBadge("Audio 320 kbps M4A", "audio_320k"))
        assertEquals("AV1", CustomNotificationThemeResolver.parseCodecBadge("1080p AV1", "mp4"))
        assertEquals("H.264", CustomNotificationThemeResolver.parseCodecBadge("1080p AVC", "mp4"))
        assertEquals("AAC", CustomNotificationThemeResolver.parseCodecBadge("Source Audio", "m4a"))

        assertEquals("4:18", CustomNotificationThemeResolver.formatDurationLabel(258.0))
        assertEquals("1:02:05", CustomNotificationThemeResolver.formatDurationLabel(3725.0))
        assertEquals("", CustomNotificationThemeResolver.formatDurationLabel(null))

        assertEquals(
            "https://i.ytimg.com/vi/abc/hqdefault.jpg",
            NotificationThumbnailLoader.normalizeHttpsUrl("  https://i.ytimg.com/vi/abc/hqdefault.jpg ")
        )
        assertEquals(null, NotificationThumbnailLoader.normalizeHttpsUrl("http://insecure.example.com/a.jpg"))
        assertEquals(null, NotificationThumbnailLoader.normalizeHttpsUrl("file:///sdcard/a.jpg"))
        assertEquals(null, NotificationThumbnailLoader.normalizeHttpsUrl(""))

        val cancelledMeta = CustomNotificationThemeResolver.buildDisplayMeta(
            appName = "InstaFlow",
            rawTitle = "tiktok_clip.mp4",
            statusText = "",
            progress = 28,
            state = NotificationDownloadState.CANCELLED
        )
        assertEquals("BATAL", cancelledMeta.percentLabel)
        assertEquals("TikTok", cancelledMeta.platformLabel)
        assertFalse(cancelledMeta.isIndeterminate)

        val preparingMeta = CustomNotificationThemeResolver.buildDisplayMeta(
            appName = "InstaFlow",
            rawTitle = "fb_clip.mp4",
            statusText = "",
            progress = 0,
            state = NotificationDownloadState.PREPARING
        )
        assertTrue(preparingMeta.isIndeterminate)
        assertEquals("•••", preparingMeta.percentLabel)
        assertEquals("Facebook", preparingMeta.platformLabel)
    }

    @Test
    fun `resolvePlatformLabel supports shorthand prefixes precedence and avoids false positives`() {
        // Boundary-safe shorthand prefixes
        assertEquals("Facebook", CustomNotificationThemeResolver.resolvePlatformLabel("fb_clip.mp4"))
        assertEquals("Facebook", CustomNotificationThemeResolver.resolvePlatformLabel("fb-reel-123.mp4"))
        assertEquals("Facebook", CustomNotificationThemeResolver.resolvePlatformLabel("2026_fb_clip.mp4"))
        assertEquals("Facebook", CustomNotificationThemeResolver.resolvePlatformLabel("FB_20261231.mp4"))
        assertEquals("YouTube", CustomNotificationThemeResolver.resolvePlatformLabel("yt_night_drive.mp4"))
        assertEquals("TikTok", CustomNotificationThemeResolver.resolvePlatformLabel("tt_sound.m4a"))
        assertEquals("Instagram", CustomNotificationThemeResolver.resolvePlatformLabel("ig_reel_42.mp4"))

        // Explicit URL domain beats caption/title mentioning another platform
        assertEquals(
            "TikTok",
            CustomNotificationThemeResolver.resolvePlatformLabel(
                "YouTube reaction clip",
                "https://www.tiktok.com/@creator/video/12345"
            )
        )
        // Candidate priority beats global keyword order
        assertEquals(
            "TikTok",
            CustomNotificationThemeResolver.resolvePlatformLabel(
                "tiktok_clip.mp4",
                "Mentioned youtube in caption"
            )
        )
        assertEquals(
            "TikTok",
            CustomNotificationThemeResolver.resolvePlatformLabel("tiktok_vs_youtube.mp4")
        )

        // Avoid false positives on ordinary words, app brand name, spoofed hosts, and shared Meta CDN
        assertEquals("Media", CustomNotificationThemeResolver.resolvePlatformLabel("big_cat.mp4"))
        assertEquals("Media", CustomNotificationThemeResolver.resolvePlatformLabel("byte_test.mp4"))
        assertEquals("Media", CustomNotificationThemeResolver.resolvePlatformLabel("butter_clip.mp4"))
        assertEquals("Media", CustomNotificationThemeResolver.resolvePlatformLabel("cfb_clip.mp4"))
        assertEquals("Media", CustomNotificationThemeResolver.resolvePlatformLabel("InstaFlow · demo_clip.mp4"))
        assertEquals("Media", CustomNotificationThemeResolver.resolvePlatformLabel("https://notfacebook.com/video"))
        assertEquals("Media", CustomNotificationThemeResolver.resolvePlatformLabel("https://facebook.com.evil.example/v"))
        assertEquals("Media", CustomNotificationThemeResolver.resolvePlatformLabel("https://scontent.xx.fbcdn.net/v/a.jpg"))
        assertEquals("Media", CustomNotificationThemeResolver.resolvePlatformLabel(null, "   "))

        // Ensure 59.x seconds rolls over cleanly instead of rendering "60 dtk"
        assertEquals("1 mnt 00 dtk", CustomNotificationThemeResolver.formatEtaNatural(59.2))
    }

    @Test
    fun `display metadata handles clamping unknown size zero hundred percent and all state transitions`() {
        // Negative and >100% progress must clamp cleanly into 0..100
        val clampedLow = CustomNotificationThemeResolver.buildDisplayMeta(
            appName = "InstaFlow",
            rawTitle = "sample.mp4",
            statusText = "Downloading",
            progress = -15,
            state = NotificationDownloadState.DOWNLOADING
        )
        assertEquals(0, clampedLow.progress)
        assertTrue(clampedLow.isIndeterminate)
        assertEquals("•••", clampedLow.percentLabel)

        val clampedHigh = CustomNotificationThemeResolver.buildDisplayMeta(
            appName = "InstaFlow",
            rawTitle = "sample.mp4",
            statusText = "Downloading",
            progress = 140,
            state = NotificationDownloadState.DOWNLOADING
        )
        assertEquals(100, clampedHigh.progress)
        assertFalse(clampedHigh.isIndeterminate)
        assertEquals("100%", clampedHigh.percentLabel)

        // Unknown totalBytes with real bytesDownloaded must NOT print misleading "X / X"
        val unknownSize = CustomNotificationThemeResolver.buildDisplayMeta(
            appName = "InstaFlow",
            rawTitle = "chunked_stream.mp4",
            statusText = "Downloading",
            progress = 25,
            state = NotificationDownloadState.DOWNLOADING,
            bytesDownloaded = 2L * 1024L * 1024L,
            totalBytes = 0L
        )
        assertEquals("2.0 MB", unknownSize.sizeLabel)
        assertFalse(unknownSize.sizeLabel.contains("/"))

        // Paused state preserves progress without indeterminate flag
        val paused = CustomNotificationThemeResolver.buildDisplayMeta(
            appName = "InstaFlow",
            rawTitle = "sample.mp4",
            statusText = "Paused",
            progress = 48,
            state = NotificationDownloadState.PAUSED
        )
        assertTrue(NotificationDownloadState.PAUSED.isActive)
        assertFalse(paused.isIndeterminate)
        assertEquals("48%", paused.percentLabel)

        // Terminal states report isActive = false
        assertFalse(NotificationDownloadState.COMPLETED.isActive)
        assertFalse(NotificationDownloadState.FAILED.isActive)
        assertFalse(NotificationDownloadState.CANCELLED.isActive)
        assertTrue(NotificationDownloadState.PREPARING.isActive)
        assertTrue(NotificationDownloadState.DOWNLOADING.isActive)
        assertTrue(NotificationDownloadState.PROCESSING.isActive)
    }
}
