package com.instaflow.hasyim56.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.instaflow.hasyim56.R
import com.instaflow.hasyim56.domain.model.AppTheme

val FredokaFontFamily = FontFamily(
    Font(R.font.fredoka_regular, FontWeight.Normal),
    Font(R.font.fredoka_medium, FontWeight.Medium),
    Font(R.font.fredoka_semibold, FontWeight.SemiBold),
    Font(R.font.fredoka_bold, FontWeight.Bold)
)

val PlusJakartaSansFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans_medium, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold)
)

val JetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium)
)

val PixelifySansFontFamily = FontFamily(
    Font(R.font.pixelify_sans_semibold, FontWeight.SemiBold),
    Font(R.font.pixelify_sans_bold, FontWeight.Bold)
)

val InterFontFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium)
)

// Veloris Obsidian Gold primary typeface (offline static TTFs: 400, 500, 600, 700, 800)
val BricolageGrotesqueFontFamily = FontFamily(
    Font(R.font.bricolage_grotesque_regular, FontWeight.Normal),
    Font(R.font.bricolage_grotesque_medium, FontWeight.Medium),
    Font(R.font.bricolage_grotesque_semibold, FontWeight.SemiBold),
    Font(R.font.bricolage_grotesque_bold, FontWeight.Bold),
    Font(R.font.bricolage_grotesque_extrabold, FontWeight.ExtraBold)
)

val SoraFontFamily = FontFamily(
    Font(R.font.sora_regular, FontWeight.Normal),
    Font(R.font.sora_medium, FontWeight.Medium),
    Font(R.font.sora_semibold, FontWeight.SemiBold),
    Font(R.font.sora_bold, FontWeight.Bold)
)

val ManropeFontFamily = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold)
)

val IbmPlexMonoFontFamily = FontFamily(
    Font(R.font.ibm_plex_mono_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium)
)

// Dark Smooth Mint UI display typeface (offline static TTFs: 400, 500, 600, 700)
val NunitoFontFamily = FontFamily(
    Font(R.font.nunito_regular, FontWeight.Normal),
    Font(R.font.nunito_medium, FontWeight.Medium),
    Font(R.font.nunito_semibold, FontWeight.SemiBold),
    Font(R.font.nunito_bold, FontWeight.Bold)
)

/**
 * Design tokens calibrated to all supported InstaFlow surfaces:
 * - Pitch Black (#080808 base, #101012 elevated, #151518 card, #FFFFFF accent)
 * - Soft Charcoal (#121215 base, #18181C elevated, #1E1E23 card, #FFFFFF accent)
 * - Minimal White (#FAFAFB base, #F1F1F4 elevated, #FFFFFF card, #09090B accent)
 * - Dark Silver (#0D0D10 smoky base, #141418 card, #E6E8ED metallic silver, pastel accents)
 * - Veloris Obsidian Gold (#070709 pure obsidian base, #101014 tonal surface, #E5BE5C/#C99A34 metallic gold accents, Bricolage Grotesque & IBM Plex Mono)
 * - Dark Smooth Mint (#000000 absolute black base, #0B0D0E/#111416/#171C1E soft dark tonal ladder, #8AD6BE controlled mint accent, Nunito & Plus Jakarta Sans)
 * - Matte Tactile (#131416 sunken, #161719 canvas, #1E2023 surface, #25272B elevated, #ECEEF0 matte pill accent, Nunito rounded typography, zero glow)
 */
data class MochiThemeTokens(
    val theme: AppTheme,
    val bgBase: Color,
    val bgElevated: Color,
    val bgCard: Color,
    val bgCardHover: Color,
    val bgPill: Color,
    val bgGlass: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val borderSubtle: Color,
    val borderMedium: Color,
    val borderStrong: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
    val blobTint: Color,
    val bgVoid: Color = bgBase,
    val accentBottomLip: Color = Color.Transparent,
    val cardShadowLip: Color = Color.Transparent,
    val pastelMint: Color = Color(0xFFA8E6CF),
    val pastelLilac: Color = Color(0xFFCBB4F5),
    val pastelPeach: Color = Color(0xFFF7C5A8),
    val pastelSky: Color = Color(0xFFA8D8F0),
    val isCartoonStyle: Boolean = false,
    val isVelorisStyle: Boolean = false,
    val isMintStyle: Boolean = false,
    val isMatteTactileStyle: Boolean = false,
    val badgeLabel: String = "Theme",
    val accentCream: Color = accentSoft,
    val accentGold: Color = accent,
    val accentMuted: Color = accentSoft,
    val accentTint: Color = accent.copy(alpha = 0.12f),
    val accentTintSoft: Color = accent.copy(alpha = 0.06f),
    val accentBorder: Color = accent.copy(alpha = 0.30f),
    val accentBorderSoft: Color = accent.copy(alpha = 0.16f),
    val bgGlassStrong: Color = bgGlass,
    val innerHighlight: Color = Color(0x14FFFFFF),
    val displayFontFamily: FontFamily = FredokaFontFamily,
    val bodyFontFamily: FontFamily = PlusJakartaSansFontFamily,
    val monoFontFamily: FontFamily = JetBrainsMonoFontFamily
) {
    val isDark: Boolean get() = theme.isDark
}

object MochiPalettes {
    val PitchBlack = MochiThemeTokens(
        theme = AppTheme.PITCH_BLACK,
        bgBase = Color(0xFF080808),
        bgElevated = Color(0xFF101012),
        bgCard = Color(0xFF151518),
        bgCardHover = Color(0xFF1B1B1F),
        bgPill = Color(0xFF1F1F24),
        bgGlass = Color(0xEB101012),
        accent = Color(0xFFFFFFFF),
        accentSoft = Color(0xFFF5F5F7),
        onAccent = Color(0xFF09090B),
        textPrimary = Color(0xFFF5F5F7),
        textSecondary = Color(0xFF9E9EA8),
        textTertiary = Color(0xFF686873),
        borderSubtle = Color(0x14FFFFFF),
        borderMedium = Color(0x29FFFFFF),
        borderStrong = Color(0x52FFFFFF),
        success = Color(0xFF7FD193),
        warning = Color(0xFFE8B86D),
        error = Color(0xFFEA7E7E),
        blobTint = Color(0x0BFFFFFF),
        bgVoid = Color(0xFF050506),
        accentBottomLip = Color(0x33FFFFFF),
        cardShadowLip = Color(0x99000000),
        pastelMint = Color(0xFF7FD193),
        pastelLilac = Color(0xFFCBB4F5),
        pastelPeach = Color(0xFFE8B86D),
        pastelSky = Color(0xFFA8D8F0),
        isCartoonStyle = false,
        badgeLabel = "OLED"
    )

    val SoftCharcoal = MochiThemeTokens(
        theme = AppTheme.SOFT_CHARCOAL,
        bgBase = Color(0xFF121215),
        bgElevated = Color(0xFF18181C),
        bgCard = Color(0xFF1E1E23),
        bgCardHover = Color(0xFF25252B),
        bgPill = Color(0xFF2A2A32),
        bgGlass = Color(0xEB18181C),
        accent = Color(0xFFFFFFFF),
        accentSoft = Color(0xFFF5F5F7),
        onAccent = Color(0xFF09090B),
        textPrimary = Color(0xFFF5F5F7),
        textSecondary = Color(0xFFA3A3AE),
        textTertiary = Color(0xFF6E6E7A),
        borderSubtle = Color(0x1CFFFFFF),
        borderMedium = Color(0x33FFFFFF),
        borderStrong = Color(0x52FFFFFF),
        success = Color(0xFF7FD193),
        warning = Color(0xFFE8B86D),
        error = Color(0xFFEA7E7E),
        blobTint = Color(0x0DFFFFFF),
        bgVoid = Color(0xFF0E0E11),
        accentBottomLip = Color(0x33FFFFFF),
        cardShadowLip = Color(0x88070709),
        pastelMint = Color(0xFF7FD193),
        pastelLilac = Color(0xFFCBB4F5),
        pastelPeach = Color(0xFFE8B86D),
        pastelSky = Color(0xFFA8D8F0),
        isCartoonStyle = false,
        badgeLabel = "Charcoal"
    )

    val MinimalWhite = MochiThemeTokens(
        theme = AppTheme.MINIMAL_WHITE,
        bgBase = Color(0xFFFAFAFB),
        bgElevated = Color(0xFFF1F1F4),
        bgCard = Color(0xFFFFFFFF),
        bgCardHover = Color(0xFFF6F6F9),
        bgPill = Color(0xFFEAEAEF),
        bgGlass = Color(0xEBFFFFFF),
        accent = Color(0xFF09090B),
        accentSoft = Color(0xFF1D1D22),
        onAccent = Color(0xFFFFFFFF),
        textPrimary = Color(0xFF09090B),
        textSecondary = Color(0xFF5A5A66),
        textTertiary = Color(0xFF8A8A96),
        borderSubtle = Color(0x1409090B),
        borderMedium = Color(0x2609090B),
        borderStrong = Color(0x4709090B),
        success = Color(0xFF247A4B),
        warning = Color(0xFFB4690E),
        error = Color(0xFFC53030),
        blobTint = Color(0x0A09090B),
        bgVoid = Color(0xFFF4F4F7),
        accentBottomLip = Color(0x2609090B),
        cardShadowLip = Color(0x1409090B),
        pastelMint = Color(0xFF247A4B),
        pastelLilac = Color(0xFF6B4FBB),
        pastelPeach = Color(0xFFB4690E),
        pastelSky = Color(0xFF1D6FA5),
        isCartoonStyle = false,
        badgeLabel = "Light"
    )

    val DarkSilver = MochiThemeTokens(
        theme = AppTheme.DARK_SILVER,
        bgBase = Color(0xFF0D0D10),
        bgElevated = Color(0xFF1C1D22),
        bgCard = Color(0xFF141418),
        bgCardHover = Color(0xFF23252C),
        bgPill = Color(0xFF23252C),
        bgGlass = Color(0xDB141419),
        accent = Color(0xFFE6E8ED),
        accentSoft = Color(0xFFB8BCC8),
        onAccent = Color(0xFF101115),
        textPrimary = Color(0xFFE6E8ED),
        textSecondary = Color(0xFF7F8494),
        textTertiary = Color(0xFF464A57),
        borderSubtle = Color(0x1CC8CEDC),
        borderMedium = Color(0x38DCE2F0),
        borderStrong = Color(0x66E6E8ED),
        success = Color(0xFFA8E6CF),
        warning = Color(0xFFF7C5A8),
        error = Color(0xFFEA7E7E),
        blobTint = Color(0x14B8BCC8),
        bgVoid = Color(0xFF070709),
        accentBottomLip = Color(0xFF5B606E),
        cardShadowLip = Color(0xFF050507),
        pastelMint = Color(0xFFA8E6CF),
        pastelLilac = Color(0xFFCBB4F5),
        pastelPeach = Color(0xFFF7C5A8),
        pastelSky = Color(0xFFA8D8F0),
        isCartoonStyle = true,
        badgeLabel = "Cartoon"
    )

    val Veloris = MochiThemeTokens(
        theme = AppTheme.VELORIS,
        // Pure Dark Obsidian tonal surface ladder (Material Design 3 dark containers)
        bgVoid = Color(0xFF030304),
        bgBase = Color(0xFF070709),
        bgElevated = Color(0xFF0C0C0F),
        bgCard = Color(0xFF111115),
        bgCardHover = Color(0xFF17161B),
        bgPill = Color(0xFF1D1B17),
        bgGlass = Color(0xCC0D0D10),
        bgGlassStrong = Color(0xF5050507),
        // Refined metallic Obsidian Gold accent palette (60-30-10 discipline)
        accent = Color(0xFFE5BE5C),
        accentSoft = Color(0xFFF5E2AA),
        accentCream = Color(0xFFFCF0CE),
        accentGold = Color(0xFFC99A34),
        accentMuted = Color(0xFFA68335),
        accentTint = Color(0x22E5BE5C),
        accentTintSoft = Color(0x11E5BE5C),
        accentBorder = Color(0x66E5BE5C),
        accentBorderSoft = Color(0x2EE5BE5C),
        onAccent = Color(0xFF0A0803),
        // Warm obsidian ivory typography for crisp contrast & reduced halation
        textPrimary = Color(0xFFF7F4EC),
        textSecondary = Color(0xFFB2AC9E),
        textTertiary = Color(0xFF7B766A),
        // Gold-whisper hairline borders and specular highlights
        borderSubtle = Color(0x16F5E2AA),
        borderMedium = Color(0x2BE5BE5C),
        borderStrong = Color(0x66E5BE5C),
        innerHighlight = Color(0x21FCF0CE),
        // Harmonized semantic colors
        success = Color(0xFF8FD4A4),
        warning = Color(0xFFE8B858),
        error = Color(0xFFEA8585),
        blobTint = Color(0x1CE5BE5C),
        accentBottomLip = Color(0x52C99A34),
        cardShadowLip = Color(0xCC000000),
        pastelMint = Color(0xFF8FD4A4),
        pastelLilac = Color(0xFFE5BE5C),
        pastelPeach = Color(0xFFF5E2AA),
        pastelSky = Color(0xFFC99A34),
        isCartoonStyle = false,
        isVelorisStyle = true,
        badgeLabel = "Obsidian Gold",
        displayFontFamily = BricolageGrotesqueFontFamily,
        bodyFontFamily = BricolageGrotesqueFontFamily,
        monoFontFamily = IbmPlexMonoFontFamily
    )

    val DarkSmoothMint = MochiThemeTokens(
        theme = AppTheme.DARK_SMOOTH_MINT,
        // Absolute black canvas with soft dark-gray tonal ladder (Material Design 3 dark containers)
        bgVoid = Color(0xFF000000),
        bgBase = Color(0xFF000000),
        bgElevated = Color(0xFF0B0D0E),
        bgCard = Color(0xFF111416),
        bgCardHover = Color(0xFF171C1E),
        bgPill = Color(0xFF1D2326),
        bgGlass = Color(0xE00B0D0E),
        bgGlassStrong = Color(0xF00F1213),
        // Restrained calm mint accent palette (no neon / excessive glow)
        accent = Color(0xFF8AD6BE),
        accentSoft = Color(0xFF9DE0CA),
        accentCream = Color(0xFFC8EFE2),
        accentGold = Color(0xFF6AB59E),
        accentMuted = Color(0xAD8AD6BE),
        accentTint = Color(0x248AD6BE),
        accentTintSoft = Color(0x148AD6BE),
        accentBorder = Color(0x478AD6BE),
        accentBorderSoft = Color(0x268AD6BE),
        onAccent = Color(0xFF0B1C17),
        // Calm sage-tinted neutral typography matching Dark Smooth Mint reference
        textPrimary = Color(0xFFE7ECEA),
        textSecondary = Color(0xFFA2B0AC),
        textTertiary = Color(0xFF73827E),
        // Subtle hairline borders and whisper inner highlight
        borderSubtle = Color(0x0DFFFFFF),
        borderMedium = Color(0x1FFFFFFF),
        borderStrong = Color(0x3D8AD6BE),
        innerHighlight = Color(0x0AFFFFFF),
        // Harmonized calm semantic colors
        success = Color(0xFF8AD6BE),
        warning = Color(0xFFE5C489),
        error = Color(0xFFE88C8C),
        blobTint = Color(0x0E8AD6BE),
        accentBottomLip = Color(0x24000000),
        cardShadowLip = Color(0x66000000),
        pastelMint = Color(0xFF8AD6BE),
        pastelLilac = Color(0xFF9DE0CA),
        pastelPeach = Color(0xFFC8EFE2),
        pastelSky = Color(0xFF6AB59E),
        isCartoonStyle = false,
        isVelorisStyle = false,
        isMintStyle = true,
        badgeLabel = "Mint",
        displayFontFamily = NunitoFontFamily,
        bodyFontFamily = PlusJakartaSansFontFamily,
        monoFontFamily = JetBrainsMonoFontFamily
    )

    val MatteTactile = MochiThemeTokens(
        theme = AppTheme.MATTE_TACTILE,
        // Strictly matte dark charcoal & graphite surface ladder — zero neon, zero glow
        bgVoid = Color(0xFF131416),       // --bg-sunken
        bgBase = Color(0xFF161719),       // --bg-canvas
        bgElevated = Color(0xFF25272B),   // --bg-elevated
        bgCard = Color(0xFF1E2023),       // --bg-surface
        bgCardHover = Color(0xFF2A2D32),  // --bg-elevated-hover
        bgPill = Color(0xFF25272B),       // --bg-elevated
        bgGlass = Color(0xE0161719),      // rgba(22, 23, 25, 0.88)
        bgGlassStrong = Color(0xF0161719),
        // High-contrast monochrome matte pill accents
        accent = Color(0xFFECEEF0),       // --bg-pill-active
        accentSoft = Color(0xFFD8DCE0),
        accentCream = Color(0xFFF5F6F7),  // primary pill hover
        accentGold = Color(0xFFA0A5AC),   // --text-secondary
        accentMuted = Color(0xFF8A9099),
        accentTint = Color(0x14ECEEF0),
        accentTintSoft = Color(0x0CECEEF0),
        accentBorder = Color(0x29ECEEF0),
        accentBorderSoft = Color(0x1CECEEF0),
        onAccent = Color(0xFF161719),     // --text-inverse
        // Calm matte neutral typography
        textPrimary = Color(0xFFECEEF0),  // --text-primary
        textSecondary = Color(0xFFA0A5AC), // --text-secondary
        textTertiary = Color(0xFF6C727A), // --text-muted
        // Crisp hairline borders & tactile inner highlight/shadow lips
        borderSubtle = Color(0x0FFFFFFF), // rgba(255, 255, 255, 0.06)
        borderMedium = Color(0x1CFFFFFF), // rgba(255, 255, 255, 0.11)
        borderStrong = Color(0x2EFFFFFF),
        innerHighlight = Color(0x14FFFFFF), // rgba(255, 255, 255, 0.08)
        // Muted matte semantic accents matching prototype toast dots (zero neon)
        success = Color(0xFFC7D1C9),
        warning = Color(0xFFC9C0AE),
        error = Color(0xFFD69A9A),
        blobTint = Color.Transparent,     // zero ambient glow/blobs
        accentBottomLip = Color(0x2E000000), // rgba(0, 0, 0, 0.18)
        cardShadowLip = Color(0x73000000),   // rgba(0, 0, 0, 0.45) --border-sunken
        pastelMint = Color(0xFFC7D1C9),
        pastelLilac = Color(0xFFA0A5AC),
        pastelPeach = Color(0xFFC9C0AE),
        pastelSky = Color(0xFFD8DCE0),
        isCartoonStyle = false,
        isVelorisStyle = false,
        isMintStyle = false,
        isMatteTactileStyle = true,
        badgeLabel = "Matte",
        // Uses bundled offline Nunito static TTFs (Quicksand TTF is not bundled in res/font/)
        displayFontFamily = NunitoFontFamily,
        bodyFontFamily = NunitoFontFamily,
        monoFontFamily = JetBrainsMonoFontFamily
    )

    fun forTheme(theme: AppTheme): MochiThemeTokens = when (theme) {
        AppTheme.PITCH_BLACK -> PitchBlack
        AppTheme.SOFT_CHARCOAL -> SoftCharcoal
        AppTheme.MINIMAL_WHITE -> MinimalWhite
        AppTheme.DARK_SILVER -> DarkSilver
        AppTheme.VELORIS -> Veloris
        AppTheme.DARK_SMOOTH_MINT -> DarkSmoothMint
        AppTheme.MATTE_TACTILE -> MatteTactile
    }
}

val LocalMochiTokens = staticCompositionLocalOf { MochiPalettes.PitchBlack }

object AppThemeTokens {
    val current: MochiThemeTokens
        @Composable get() = LocalMochiTokens.current
}

private fun MochiThemeTokens.toColorScheme() = if (isDark) {
    darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = when {
            isVelorisStyle -> accentTint
            isMintStyle -> accentTint
            isMatteTactileStyle -> bgElevated
            else -> bgPill
        },
        onPrimaryContainer = when {
            isVelorisStyle -> accentCream
            isMintStyle -> accent
            isMatteTactileStyle -> textPrimary
            else -> accentSoft
        },
        secondary = accentSoft,
        onSecondary = onAccent,
        secondaryContainer = if (isMintStyle || isMatteTactileStyle) bgCardHover else bgElevated,
        onSecondaryContainer = textPrimary,
        tertiary = accentGold,
        onTertiary = onAccent,
        tertiaryContainer = when {
            isVelorisStyle -> accentTintSoft
            isMintStyle -> accentTintSoft
            isMatteTactileStyle -> bgElevated
            else -> bgElevated
        },
        onTertiaryContainer = when {
            isMintStyle -> accentCream
            isMatteTactileStyle -> textSecondary
            else -> accentSoft
        },
        background = bgBase,
        onBackground = textPrimary,
        surface = bgCard,
        onSurface = textPrimary,
        surfaceVariant = bgElevated,
        onSurfaceVariant = textSecondary,
        surfaceTint = accent,
        surfaceContainerLowest = bgVoid,
        surfaceContainerLow = bgElevated,
        surfaceContainer = bgCard,
        surfaceContainerHigh = bgCardHover,
        surfaceContainerHighest = bgPill,
        outline = borderMedium,
        outlineVariant = borderSubtle,
        error = error,
        onError = onAccent
    )
} else {
    lightColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = bgPill,
        onPrimaryContainer = textPrimary,
        secondary = accentSoft,
        onSecondary = onAccent,
        secondaryContainer = bgElevated,
        onSecondaryContainer = textPrimary,
        background = bgBase,
        onBackground = textPrimary,
        surface = bgCard,
        onSurface = textPrimary,
        surfaceVariant = bgElevated,
        onSurfaceVariant = textSecondary,
        outline = borderSubtle,
        outlineVariant = borderMedium,
        error = error,
        onError = Color.White
    )
}

private val MochiTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FredokaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FredokaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 23.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FredokaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 23.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FredokaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FredokaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp
    )
)

private val VelorisTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 46.sp,
        letterSpacing = (-0.9).sp
    ),
    displayMedium = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.75).sp
    ),
    displaySmall = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 29.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.6).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.45).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.35).sp
    ),
    titleLarge = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.25).sp
    ),
    titleMedium = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.5.sp,
        lineHeight = 23.sp,
        letterSpacing = (-0.15).sp
    ),
    titleSmall = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.5.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.1).sp
    ),
    bodyLarge = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.05.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.1.sp
    ),
    bodySmall = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.5.sp,
        letterSpacing = 0.12.sp
    ),
    labelLarge = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.05.sp
    ),
    labelMedium = TextStyle(
        fontFamily = BricolageGrotesqueFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.15.sp
    ),
    labelSmall = TextStyle(
        fontFamily = IbmPlexMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.35.sp,
        fontFeatureSettings = "tnum"
    )
)

private val MochiShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

private val VelorisShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

private val DarkSmoothMintTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.6).sp
    ),
    displayMedium = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.45).sp
    ),
    displaySmall = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.35).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.25).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.15).sp
    ),
    titleMedium = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.5.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.5.sp,
        lineHeight = 23.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 21.5.sp
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    labelLarge = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.05.sp
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.25.sp,
        fontFeatureSettings = "tnum"
    )
)

// Soft bubble radii from Dark Smooth Mint reference (--radius-sm: 14, --radius-md: 20, --radius-lg: 26)
private val DarkSmoothMintShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

// Matte Tactile Soft UI typography: offline Nunito rounded family with prototype proportions
// (headings: -0.015em letter-spacing, ~1.22 line-height; body: ~1.6 line-height)
private val MatteTactileTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.45).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.33).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 24.5.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.27).sp
    ),
    titleMedium = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.24).sp
    ),
    titleSmall = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 14.5.sp,
        lineHeight = 18.sp,
        letterSpacing = (-0.2).sp
    ),
    bodyLarge = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.5.sp,
        lineHeight = 25.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 23.sp
    ),
    bodySmall = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 21.sp
    ),
    labelLarge = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.05.sp
    ),
    labelMedium = TextStyle(
        fontFamily = NunitoFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.25.sp,
        fontFeatureSettings = "tnum"
    )
)

// Matte Tactile Soft UI radii (--radius-sm: 14px, --radius-md: 20px, --radius-lg: 26px)
private val MatteTactileShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun InstaFlowTheme(
    darkTheme: Boolean = true,
    themeId: String? = null,
    content: @Composable () -> Unit
) {
    val resolvedTheme = if (themeId != null) {
        AppTheme.fromId(themeId, fallbackDark = darkTheme)
    } else {
        if (darkTheme) AppTheme.PITCH_BLACK else AppTheme.MINIMAL_WHITE
    }
    val tokens = MochiPalettes.forTheme(resolvedTheme)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context.findActivity() ?: return@SideEffect
            val window = activity.window
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(tokens.bgBase.toArgb()))
            @Suppress("DEPRECATION")
            window.statusBarColor = tokens.bgBase.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = when {
                tokens.isVelorisStyle -> tokens.bgGlassStrong.toArgb()
                tokens.isMintStyle -> tokens.bgGlassStrong.toArgb()
                tokens.isMatteTactileStyle -> tokens.bgBase.toArgb()
                else -> tokens.bgElevated.toArgb()
            }
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !tokens.isDark
            controller.isAppearanceLightNavigationBars = !tokens.isDark
        }
    }

    CompositionLocalProvider(LocalMochiTokens provides tokens) {
        MaterialTheme(
            colorScheme = tokens.toColorScheme(),
            typography = when {
                tokens.isVelorisStyle -> VelorisTypography
                tokens.isMintStyle -> DarkSmoothMintTypography
                tokens.isMatteTactileStyle -> MatteTactileTypography
                else -> MochiTypography
            },
            shapes = when {
                tokens.isVelorisStyle -> VelorisShapes
                tokens.isMintStyle -> DarkSmoothMintShapes
                tokens.isMatteTactileStyle -> MatteTactileShapes
                else -> MochiShapes
            },
            content = content
        )
    }
}
