package com.instaflow.hasyim56

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.ui.components.resolveBrandPalette
import com.instaflow.hasyim56.ui.screens.resolveSplashPalette
import com.instaflow.hasyim56.ui.theme.JetBrainsMonoFontFamily
import com.instaflow.hasyim56.ui.theme.MochiPalettes
import com.instaflow.hasyim56.ui.theme.NunitoFontFamily
import com.instaflow.hasyim56.ui.theme.ThemeSyncPrefs
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatteTactileThemeTest {

    @Test
    fun `AppTheme registers MATTE_TACTILE cleanly alongside all six existing themes`() {
        assertEquals(7, AppTheme.entries.size)
        assertEquals("matte_tactile", AppTheme.MATTE_TACTILE.id)
        assertEquals("Matte Tactile", AppTheme.MATTE_TACTILE.label)
        assertTrue(AppTheme.MATTE_TACTILE.isDark)
        assertEquals(AppTheme.MATTE_TACTILE, AppTheme.fromId("matte_tactile"))

        // Existing theme IDs and polarity must remain unchanged
        assertEquals(AppTheme.PITCH_BLACK, AppTheme.fromId("pitch"))
        assertEquals(AppTheme.SOFT_CHARCOAL, AppTheme.fromId("charcoal"))
        assertEquals(AppTheme.MINIMAL_WHITE, AppTheme.fromId("light"))
        assertEquals(AppTheme.DARK_SILVER, AppTheme.fromId("dark_silver"))
        assertEquals(AppTheme.VELORIS, AppTheme.fromId("veloris"))
        assertEquals(AppTheme.DARK_SMOOTH_MINT, AppTheme.fromId("dark_smooth_mint"))
    }

    @Test
    fun `MatteTactile tokens match prototype palette with strictly zero glow`() {
        val matte = MochiPalettes.forTheme(AppTheme.MATTE_TACTILE)
        assertEquals(AppTheme.MATTE_TACTILE, matte.theme)
        assertTrue(matte.isMatteTactileStyle)
        assertFalse(matte.isCartoonStyle)
        assertFalse(matte.isVelorisStyle)
        assertFalse(matte.isMintStyle)
        assertEquals("Matte", matte.badgeLabel)

        // Exact surface ladder from Matte Tactile Soft UI prototype
        assertEquals(Color(0xFF131416), matte.bgVoid)
        assertEquals(Color(0xFF161719), matte.bgBase)
        assertEquals(Color(0xFF1E2023), matte.bgCard)
        assertEquals(Color(0xFF25272B), matte.bgElevated)
        assertEquals(Color(0xFF2A2D32), matte.bgCardHover)
        assertEquals(Color(0xFF25272B), matte.bgPill)
        assertEquals(Color(0xE0161719), matte.bgGlass)

        // Text & monochrome pill accent colors
        assertEquals(Color(0xFFECEEF0), matte.accent)
        assertEquals(Color(0xFFF5F6F7), matte.accentCream)
        assertEquals(Color(0xFF161719), matte.onAccent)
        assertEquals(Color(0xFFECEEF0), matte.textPrimary)
        assertEquals(Color(0xFFA0A5AC), matte.textSecondary)
        assertEquals(Color(0xFF6C727A), matte.textTertiary)

        // Hairline borders, sunken shadows, muted semantic dots & zero ambient glow
        assertEquals(Color(0x0FFFFFFF), matte.borderSubtle)
        assertEquals(Color(0x1CFFFFFF), matte.borderMedium)
        assertEquals(Color(0x73000000), matte.cardShadowLip)
        assertEquals(Color(0x2E000000), matte.accentBottomLip)
        assertEquals(Color(0xFFC7D1C9), matte.success)
        assertEquals(Color(0xFFC9C0AE), matte.warning)
        assertEquals(Color(0xFFD69A9A), matte.error)
        assertEquals(Color.Transparent, matte.blobTint)
    }

    @Test
    fun `MatteTactile uses bundled offline Nunito and JetBrains Mono typography`() {
        val matte = MochiPalettes.MatteTactile
        val pitch = MochiPalettes.PitchBlack
        val veloris = MochiPalettes.Veloris
        assertEquals(NunitoFontFamily, matte.displayFontFamily)
        assertEquals(NunitoFontFamily, matte.bodyFontFamily)
        assertEquals(JetBrainsMonoFontFamily, matte.monoFontFamily)
        assertNotEquals(pitch.displayFontFamily, matte.displayFontFamily)
        assertNotEquals(veloris.displayFontFamily, matte.displayFontFamily)
        assertNotEquals(pitch.bodyFontFamily, matte.bodyFontFamily)
    }

    @Test
    fun `isMatteTactileStyle flag is strictly isolated from all six legacy themes`() {
        val legacyThemes = AppTheme.entries.filter { it != AppTheme.MATTE_TACTILE }
        assertEquals(6, legacyThemes.size)
        legacyThemes.forEach { theme ->
            val tokens = MochiPalettes.forTheme(theme)
            assertFalse(
                "Expected isMatteTactileStyle=false for ${theme.name}",
                tokens.isMatteTactileStyle
            )
            assertNotEquals(MochiPalettes.MatteTactile.bgBase, tokens.bgBase)
        }
    }

    @Test
    fun `invalid theme ids fall back to legacy defaults without throwing`() {
        assertEquals(AppTheme.PITCH_BLACK, AppTheme.fromId("unknown_theme", fallbackDark = true))
        assertEquals(AppTheme.MINIMAL_WHITE, AppTheme.fromId("unknown_theme", fallbackDark = false))
        assertEquals(AppTheme.PITCH_BLACK, AppTheme.fromId(null, fallbackDark = true))
        assertEquals(AppTheme.MINIMAL_WHITE, AppTheme.fromId(null, fallbackDark = false))
    }

    @Test
    fun `ThemeSyncPrefs saves restores and switches between MatteTactile and legacy themes`() {
        val store = mutableMapOf<String, Any?>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { editor.putString(any(), any()) } answers {
            store[firstArg()] = secondArg<String?>()
            editor
        }
        every { editor.putBoolean(any(), any()) } answers {
            store[firstArg()] = secondArg<Boolean>()
            editor
        }
        every { editor.commit() } returns true

        val prefs = mockk<SharedPreferences>(relaxed = true)
        every { prefs.edit() } returns editor
        every { prefs.getString(any(), any()) } answers {
            (store[firstArg()] as? String) ?: secondArg()
        }
        every { prefs.getBoolean(any(), any()) } answers {
            (store[firstArg()] as? Boolean) ?: secondArg()
        }

        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        every { context.getSharedPreferences("instaflow_theme_sync", Context.MODE_PRIVATE) } returns prefs

        // Switch sequence: new -> legacy -> new -> restart restore
        val sequence = listOf(
            AppTheme.MATTE_TACTILE,
            AppTheme.PITCH_BLACK,
            AppTheme.MINIMAL_WHITE,
            AppTheme.DARK_SILVER,
            AppTheme.SOFT_CHARCOAL,
            AppTheme.VELORIS,
            AppTheme.DARK_SMOOTH_MINT,
            AppTheme.MATTE_TACTILE
        )
        sequence.forEach { theme ->
            ThemeSyncPrefs.saveTheme(context, theme, commitSync = true)
            assertEquals(theme, ThemeSyncPrefs.getSavedTheme(context))
        }

        // Corrupted persisted ID falls back cleanly according to stored darkMode boolean
        store["theme_id"] = "removed_theme_id"
        store["dark_mode"] = true
        assertEquals(AppTheme.PITCH_BLACK, ThemeSyncPrefs.getSavedTheme(context))
        store["dark_mode"] = false
        assertEquals(AppTheme.MINIMAL_WHITE, ThemeSyncPrefs.getSavedTheme(context))
    }

    @Test
    fun `resolveSplashPalette and resolveBrandPalette adapt MatteTactile with zero neon glow`() {
        val splashMatte = resolveSplashPalette(MochiPalettes.MatteTactile)
        assertEquals(Color(0xFF161719), splashMatte.bgPure)
        assertEquals(Color(0xFFECEEF0), splashMatte.instaText)
        assertEquals(Color(0xFFECEEF0), splashMatte.widgetAccent)
        assertEquals(Color(0xFF6C727A), splashMatte.creditMuted)
        assertEquals(Color(0xFFECEEF0), splashMatte.creditLink)
        assertTrue(splashMatte.flowGradient.size >= 4)

        val brandMatte = resolveBrandPalette(MochiPalettes.MatteTactile)
        assertEquals(Color.Transparent, brandMatte.instaGlow)
        assertEquals(Color.Transparent, brandMatte.flowGlow)
        assertEquals(Color.Transparent, brandMatte.ambientCore)
        assertEquals(Color.Transparent, brandMatte.ambientMid)
        assertEquals(Color.Transparent, brandMatte.orbHalo)
        assertEquals(Color(0xFFECEEF0), brandMatte.instaGradient.first())

        // Legacy brand palettes remain untouched
        val brandPitch = resolveBrandPalette(MochiPalettes.PitchBlack)
        assertEquals(Color(0xFF7DD3FC), brandPitch.flowGradient.first())
        val brandMint = resolveBrandPalette(MochiPalettes.DarkSmoothMint)
        assertEquals(Color(0xFF8AD6BE), brandMint.flowGradient.last())
    }
}
