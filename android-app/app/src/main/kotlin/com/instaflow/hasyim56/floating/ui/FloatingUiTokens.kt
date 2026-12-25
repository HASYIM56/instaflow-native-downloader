package com.instaflow.hasyim56.floating.ui

import androidx.compose.ui.graphics.Color

/**
 * Minimalist dark/white liquid glass design tokens derived from the attached HTML references:
 * - Ref 1: `instaflow_floating_ui1_de48f75e.html` (Media Download Island)
 * - Ref 2: `instaflow_ui_floating2_efe11a14.html` (InstaFlow Glass Dock)
 *
 * Strictly neutral monochrome palette with subtle specular highlights, hairline borders,
 * and configurable translucency & blur intensity.
 */
data class FloatingGlassTokens(
    val isDark: Boolean,
    val opacity: Float,
    val blurRadiusDp: Int,
    val surfaceFill: Color,
    val bulgeFill: Color,
    val miniPillFill: Color,
    val nestedCardFill: Color,
    val chipFill: Color,
    val borderHairline: Color,
    val borderSubtle: Color,
    val specularTopHighlight: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accentDot: Color,
    val progressTrack: Color,
    val progressBar: Color,
    val progressGlow: Color,
    val thumbnailGradientTop: Color,
    val thumbnailGradientMid: Color,
    val thumbnailGradientBottom: Color,
    val playRingFill: Color,
    val playRingBorder: Color,
    val badgeScrim: Color,
    val shadowAmbient: Color,
    val shadowSpot: Color,
    val statusSuccess: Color,
    val statusError: Color
)

object FloatingGlassPalette {
    fun resolve(config: FloatingUiConfig, appThemeIsDark: Boolean): FloatingGlassTokens {
        val safe = config.sanitized()
        val isDark = safe.resolveIsDark(appThemeIsDark)
        val alpha = safe.opacity
        val blurRatio = safe.blurRadiusDp / FloatingUiConfig.MAX_BLUR_DP.toFloat()
        // Subtle frost sheen increases slightly when user raises blur intensity.
        val sheenBoost = 0.04f * blurRatio

        return if (isDark) {
            FloatingGlassTokens(
                isDark = true,
                opacity = alpha,
                blurRadiusDp = safe.blurRadiusDp,
                surfaceFill = Color(0xFF161618).copy(alpha = alpha),
                bulgeFill = Color(0xFF19191B).copy(alpha = (alpha + 0.08f).coerceAtMost(0.98f)),
                miniPillFill = Color(0xFF19191B).copy(alpha = (alpha + 0.04f).coerceAtMost(0.96f)),
                nestedCardFill = Color(0xFFFFFFFF).copy(alpha = 0.045f + sheenBoost * 0.5f),
                chipFill = Color(0xFFFFFFFF).copy(alpha = 0.068f + sheenBoost * 0.5f),
                borderHairline = Color(0xFFFFFFFF).copy(alpha = 0.13f + sheenBoost),
                borderSubtle = Color(0xFFFFFFFF).copy(alpha = 0.075f),
                specularTopHighlight = Color(0xFFFFFFFF).copy(alpha = 0.34f + sheenBoost),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFFB8B8BE),
                textMuted = Color(0xFF7D7D84),
                accentDot = Color(0xFFFFFFFF),
                progressTrack = Color(0xFF3A3A3E),
                progressBar = Color(0xFFF5F5F5),
                progressGlow = Color(0x55FFFFFF),
                thumbnailGradientTop = Color(0xFF424246),
                thumbnailGradientMid = Color(0xFF19191C),
                thumbnailGradientBottom = Color(0xFF0B0B0D),
                playRingFill = Color(0x2BFFFFFF),
                playRingBorder = Color(0x4DFFFFFF),
                badgeScrim = Color(0xBF000000),
                shadowAmbient = Color(0x99000000),
                shadowSpot = Color(0xB3000000),
                statusSuccess = Color(0xFF9BE3AE),
                statusError = Color(0xFFF09696)
            )
        } else {
            FloatingGlassTokens(
                isDark = false,
                opacity = alpha,
                blurRadiusDp = safe.blurRadiusDp,
                surfaceFill = Color(0xFFF8F8FA).copy(alpha = alpha),
                bulgeFill = Color(0xFFFFFFFF).copy(alpha = (alpha + 0.08f).coerceAtMost(0.98f)),
                miniPillFill = Color(0xFFFFFFFF).copy(alpha = (alpha + 0.04f).coerceAtMost(0.96f)),
                nestedCardFill = Color(0xFF09090B).copy(alpha = 0.042f),
                chipFill = Color(0xFF09090B).copy(alpha = 0.062f),
                borderHairline = Color(0xFF09090B).copy(alpha = 0.12f),
                borderSubtle = Color(0xFF09090B).copy(alpha = 0.07f),
                specularTopHighlight = Color(0xFFFFFFFF).copy(alpha = 0.85f),
                textPrimary = Color(0xFF09090B),
                textSecondary = Color(0xFF4F4F58),
                textMuted = Color(0xFF7B7B86),
                accentDot = Color(0xFF09090B),
                progressTrack = Color(0xFFDADAE0),
                progressBar = Color(0xFF111114),
                progressGlow = Color(0x22000000),
                thumbnailGradientTop = Color(0xFFD4D4DB),
                thumbnailGradientMid = Color(0xFFB5B5BE),
                thumbnailGradientBottom = Color(0xFF8C8C96),
                playRingFill = Color(0x88FFFFFF),
                playRingBorder = Color(0xCCFFFFFF),
                badgeScrim = Color(0xBF09090B),
                shadowAmbient = Color(0x28000000),
                shadowSpot = Color(0x38000000),
                statusSuccess = Color(0xFF1F7A47),
                statusError = Color(0xFFB92E2E)
            )
        }
    }
}
