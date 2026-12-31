package com.instaflow.hasyim56

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.core.app.NotificationManagerCompat
import com.instaflow.hasyim56.core.notification.CustomNotificationThemeResolver
import com.instaflow.hasyim56.core.notification.DownloadNotificationHelper
import com.instaflow.hasyim56.core.notification.NotificationDownloadState
import com.instaflow.hasyim56.core.notification.NotificationLayoutMode
import com.instaflow.hasyim56.core.notification.NotificationStylePrefs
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
    fun `palette adapts dynamically across all 7 native themes and all 4 download states with readable contrast`() {
        assertEquals(7, AppTheme.entries.size)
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
            "src/main/res/drawable/notif_island_pill_shape.xml"
        )
        required.forEach { rel ->
            assertTrue("Missing custom notification resource: $rel", resolveProjectFile(rel).isFile)
        }
    }
}
