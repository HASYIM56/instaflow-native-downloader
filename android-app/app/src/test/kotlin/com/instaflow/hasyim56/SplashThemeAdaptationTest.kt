package com.instaflow.hasyim56

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.ui.screens.resolveSplashPalette
import com.instaflow.hasyim56.ui.theme.MochiPalettes
import com.instaflow.hasyim56.ui.theme.ThemeSyncPrefs
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashThemeAdaptationTest {

    @Test
    fun `resolveSplashPalette adapts cleanly across all four InstaFlow themes`() {
        val pitch = resolveSplashPalette(MochiPalettes.PitchBlack)
        assertEquals(Color(0xFF080808), pitch.bgPure)
        assertEquals(Color(0xFFFFFFFF), pitch.instaText)
        assertTrue(pitch.flowGradient.size >= 4)

        val charcoal = resolveSplashPalette(MochiPalettes.SoftCharcoal)
        assertEquals(Color(0xFF121215), charcoal.bgPure)
        assertEquals(Color(0xFFF5F5F7), charcoal.instaText)

        val light = resolveSplashPalette(MochiPalettes.MinimalWhite)
        assertEquals(Color(0xFFFAFAFB), light.bgPure)
        assertEquals(Color(0xFF09090B), light.instaText)
        assertEquals(Color(0xFF09090B), light.creditLink)
        assertNotEquals(pitch.bgPure, light.bgPure)
        assertNotEquals(pitch.instaText, light.instaText)

        val silver = resolveSplashPalette(MochiPalettes.DarkSilver)
        assertEquals(Color(0xFF0D0D10), silver.bgPure)
        assertEquals(Color(0xFFE6E8ED), silver.instaText)
        assertEquals(Color(0xFFA8E6CF), silver.widgetAccent)

        val veloris = resolveSplashPalette(MochiPalettes.Veloris)
        assertEquals(Color(0xFF070709), veloris.bgPure)
        assertEquals(Color(0xFFF5F5F7), veloris.instaText)
        assertEquals(Color(0xFFF4E4A6), veloris.widgetAccent)
        assertEquals(Color(0xFFFFF8E1), veloris.creditLink)
        assertTrue(veloris.flowGradient.size >= 4)

        val mint = resolveSplashPalette(MochiPalettes.DarkSmoothMint)
        assertEquals(Color(0xFF000000), mint.bgPure)
        assertEquals(Color(0xFFE7ECEA), mint.instaText)
        assertEquals(Color(0xFF8AD6BE), mint.widgetAccent)
        assertEquals(Color(0xFF9DE0CA), mint.creditLink)
        assertTrue(mint.flowGradient.size >= 4)
    }

    @Test
    fun `ThemeSyncPrefs persists and resolves every theme synchronously`() {
        val map = mutableMapOf<String, Any?>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { editor.putString(any(), any()) } answers {
            map[firstArg()] = secondArg<String?>()
            editor
        }
        every { editor.putBoolean(any(), any()) } answers {
            map[firstArg()] = secondArg<Boolean>()
            editor
        }
        every { editor.commit() } returns true

        val prefs = mockk<SharedPreferences>(relaxed = true)
        every { prefs.edit() } returns editor
        every { prefs.getString(any(), any()) } answers {
            (map[firstArg()] as? String) ?: secondArg()
        }
        every { prefs.getBoolean(any(), any()) } answers {
            (map[firstArg()] as? Boolean) ?: secondArg()
        }

        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        every { context.getSharedPreferences("instaflow_theme_sync", Context.MODE_PRIVATE) } returns prefs

        AppTheme.entries.forEach { theme ->
            ThemeSyncPrefs.saveTheme(context, theme, commitSync = true)
            val loaded = ThemeSyncPrefs.getSavedTheme(context)
            assertEquals(theme, loaded)
        }
    }

    @Test
    fun `resolveBrandPalette matches cyan branding on dark themes and adapts cleanly on light theme`() {
        val pitch = com.instaflow.hasyim56.ui.components.resolveBrandPalette(MochiPalettes.PitchBlack)
        val light = com.instaflow.hasyim56.ui.components.resolveBrandPalette(MochiPalettes.MinimalWhite)
        val veloris = com.instaflow.hasyim56.ui.components.resolveBrandPalette(MochiPalettes.Veloris)
        val mint = com.instaflow.hasyim56.ui.components.resolveBrandPalette(MochiPalettes.DarkSmoothMint)
        assertEquals(Color(0xFF7DD3FC), pitch.flowGradient.first())
        assertEquals(Color(0xFF38BDF8), pitch.flowGradient.last())
        assertEquals(Color(0xFFFFFFFF), pitch.instaGradient.first())
        assertNotEquals(pitch.instaGradient.first(), light.instaGradient.first())
        assertNotEquals(pitch.flowGradient.first(), light.flowGradient.first())
        assertEquals(Color(0xFFFFF8E1), veloris.flowGradient.first())
        assertEquals(Color(0xFFEBD382), veloris.flowGradient.last())
        assertEquals(Color(0xFFC8EFE2), mint.flowGradient.first())
        assertEquals(Color(0xFF8AD6BE), mint.flowGradient.last())
    }

    @Test
    fun `Veloris theme uses completely distinct typography from legacy themes`() {
        val veloris = MochiPalettes.Veloris
        val pitch = MochiPalettes.PitchBlack
        assertTrue(veloris.isVelorisStyle)
        assertTrue(veloris.isDark)
        assertNotEquals(pitch.displayFontFamily, veloris.displayFontFamily)
        assertNotEquals(pitch.bodyFontFamily, veloris.bodyFontFamily)
        assertNotEquals(pitch.monoFontFamily, veloris.monoFontFamily)
    }

    @Test
    fun `Dark Smooth Mint theme uses absolute black base, mint accent, and isolated Nunito typography`() {
        val mint = MochiPalettes.DarkSmoothMint
        val pitch = MochiPalettes.PitchBlack
        val veloris = MochiPalettes.Veloris
        assertTrue(mint.isMintStyle)
        assertTrue(mint.isDark)
        assertEquals(Color(0xFF000000), mint.bgVoid)
        assertEquals(Color(0xFF000000), mint.bgBase)
        assertEquals(Color(0xFF8AD6BE), mint.accent)
        assertEquals(Color(0xFF0B1C17), mint.onAccent)
        assertNotEquals(pitch.displayFontFamily, mint.displayFontFamily)
        assertNotEquals(veloris.displayFontFamily, mint.displayFontFamily)
        assertEquals(pitch.bodyFontFamily, mint.bodyFontFamily)
        assertEquals(pitch.isMintStyle, false)
        assertEquals(veloris.isMintStyle, false)
    }
}
