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

// Veloris theme exclusive offline font pairing (100% distinct from all existing theme fonts)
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

/**
 * Design tokens calibrated to all supported InstaFlow surfaces:
 * - Pitch Black (#080808 base, #101012 elevated, #151518 card, #FFFFFF accent)
 * - Soft Charcoal (#121215 base, #18181C elevated, #1E1E23 card, #FFFFFF accent)
 * - Minimal White (#FAFAFB base, #F1F1F4 elevated, #FFFFFF card, #09090B accent)
 * - Dark Silver (#0D0D10 smoky base, #141418 card, #E6E8ED metallic silver, pastel accents)
 * - Veloris (#070709 obsidian base, #121218 glass surface, #F4E4A6/#EBD382 pale-gold accents, Sora/Manrope/IBM Plex Mono)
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
        bgBase = Color(0xFF070709),
        bgElevated = Color(0xFF0C0C10),
        bgCard = Color(0xFF121218),
        bgCardHover = Color(0xFF17171F),
        bgPill = Color(0xFF1B1B24),
        bgGlass = Color(0x9E121218),
        bgGlassStrong = Color(0xD60A0A0E),
        accent = Color(0xFFF4E4A6),
        accentSoft = Color(0xFFFFF8E1),
        accentCream = Color(0xFFFFF8E1),
        accentGold = Color(0xFFEBD382),
        accentMuted = Color(0xFFD4BA6A),
        accentTint = Color(0x1FF4E4A6),
        accentTintSoft = Color(0x0FF4E4A6),
        accentBorder = Color(0x4DF4E4A6),
        accentBorderSoft = Color(0x29F4E4A6),
        onAccent = Color(0xFF09090C),
        textPrimary = Color(0xFFF5F5F7),
        textSecondary = Color(0xFFA1A1AA),
        textTertiary = Color(0xFF71717A),
        borderSubtle = Color(0x12FFFFFF),
        borderMedium = Color(0x1FFFFFFF),
        borderStrong = Color(0x4DF4E4A6),
        innerHighlight = Color(0x14FFFFFF),
        success = Color(0xFFB9E4A0),
        warning = Color(0xFFEBD382),
        error = Color(0xFFEA8A8A),
        blobTint = Color(0x21F4E4A6),
        bgVoid = Color(0xFF050507),
        accentBottomLip = Color(0x38F4E4A6),
        cardShadowLip = Color(0xB3000000),
        pastelMint = Color(0xFFB9E4A0),
        pastelLilac = Color(0xFFEBD382),
        pastelPeach = Color(0xFFF4E4A6),
        pastelSky = Color(0xFFD4BA6A),
        isCartoonStyle = false,
        isVelorisStyle = true,
        badgeLabel = "Obsidian Gold",
        displayFontFamily = SoraFontFamily,
        bodyFontFamily = ManropeFontFamily,
        monoFontFamily = IbmPlexMonoFontFamily
    )

    fun forTheme(theme: AppTheme): MochiThemeTokens = when (theme) {
        AppTheme.PITCH_BLACK -> PitchBlack
        AppTheme.SOFT_CHARCOAL -> SoftCharcoal
        AppTheme.MINIMAL_WHITE -> MinimalWhite
        AppTheme.DARK_SILVER -> DarkSilver
        AppTheme.VELORIS -> Veloris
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
        primaryContainer = bgPill,
        onPrimaryContainer = accentSoft,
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
    displaySmall = TextStyle(
        fontFamily = SoraFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.9).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = SoraFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 23.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.5).sp
    ),
    titleMedium = TextStyle(
        fontFamily = SoraFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 23.sp,
        letterSpacing = (-0.3).sp
    ),
    titleSmall = TextStyle(
        fontFamily = SoraFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.2).sp
    ),
    bodyMedium = TextStyle(
        fontFamily = ManropeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp
    ),
    bodySmall = TextStyle(
        fontFamily = ManropeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = ManropeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.1).sp
    ),
    labelMedium = TextStyle(
        fontFamily = ManropeFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = IbmPlexMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.4.sp
    )
)

private val MochiShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

private val VelorisShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp)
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
            window.navigationBarColor = tokens.bgElevated.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !tokens.isDark
            controller.isAppearanceLightNavigationBars = !tokens.isDark
        }
    }

    CompositionLocalProvider(LocalMochiTokens provides tokens) {
        MaterialTheme(
            colorScheme = tokens.toColorScheme(),
            typography = if (tokens.isVelorisStyle) VelorisTypography else MochiTypography,
            shapes = if (tokens.isVelorisStyle) VelorisShapes else MochiShapes,
            content = content
        )
    }
}
