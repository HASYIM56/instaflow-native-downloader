package com.instaflow.hasyim56.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import com.instaflow.hasyim56.ui.theme.FredokaFontFamily
import com.instaflow.hasyim56.ui.theme.InterFontFamily
import com.instaflow.hasyim56.ui.theme.MochiThemeTokens
import com.instaflow.hasyim56.ui.theme.PixelifySansFontFamily

private val GazeEasing = CubicBezierEasing(0.42f, 0f, 0.2f, 1f)

@Immutable
data class InstaFlowBrandPalette(
    val instaGradient: List<Color>,
    val instaGlow: Color,
    val flowGradient: List<Color>,
    val flowGlow: Color,
    val subtextMuted: Color,
    val ambientCore: Color,
    val ambientMid: Color,
    val orbBorder: Color,
    val orbHalo: Color
)

/**
 * Resolves branding heading tokens calibrated to instaflow_branding_heading reference
 * while adapting cleanly for contrast on Minimal White (light) surface.
 */
fun resolveBrandPalette(tokens: MochiThemeTokens): InstaFlowBrandPalette = when {
    tokens.isVelorisStyle -> InstaFlowBrandPalette(
        instaGradient = listOf(Color(0xFFFAF6EC), Color(0xFFE7E1D3), Color(0xFFCFC7B6)),
        instaGlow = Color(0x1FE5BE5C),
        flowGradient = listOf(Color(0xFFFFF8E1), Color(0xFFEBD382)),
        flowGlow = Color(0x36E5BE5C),
        subtextMuted = Color(0xFFB2AC9E),
        ambientCore = Color(0x24E5BE5C),
        ambientMid = Color(0x0DC99A34),
        orbBorder = Color(0x5CE5BE5C),
        orbHalo = Color(0x26E5BE5C)
    )
    tokens.isMintStyle -> InstaFlowBrandPalette(
        instaGradient = listOf(Color(0xFFE7ECEA), Color(0xFFD5E1DD), Color(0xFFB5C7C1)),
        instaGlow = Color(0x148AD6BE),
        flowGradient = listOf(Color(0xFFC8EFE2), Color(0xFF8AD6BE)),
        flowGlow = Color(0x268AD6BE),
        subtextMuted = Color(0xFFA2B0AC),
        ambientCore = Color(0x188AD6BE),
        ambientMid = Color(0x098AD6BE),
        orbBorder = Color(0x368AD6BE),
        orbHalo = Color(0x188AD6BE)
    )
    tokens.isMatteTactileStyle -> InstaFlowBrandPalette(
        instaGradient = listOf(Color(0xFFECEEF0), Color(0xFFD8DCE0), Color(0xFFA0A5AC)),
        instaGlow = Color.Transparent,
        flowGradient = listOf(Color(0xFFECEEF0), Color(0xFFA0A5AC)),
        flowGlow = Color.Transparent,
        subtextMuted = Color(0xFF6C727A),
        ambientCore = Color.Transparent,
        ambientMid = Color.Transparent,
        orbBorder = Color(0x1CFFFFFF),
        orbHalo = Color.Transparent
    )
    tokens.isDark -> InstaFlowBrandPalette(
        instaGradient = listOf(Color(0xFFFFFFFF), Color(0xFFEEF1F6), Color(0xFFD4D8E0)),
        instaGlow = Color(0x1FFFFFFF),
        flowGradient = listOf(Color(0xFF7DD3FC), Color(0xFF38BDF8)),
        flowGlow = Color(0x247DD3FC),
        subtextMuted = Color(0xFF9CA3AF),
        ambientCore = Color(0x177DD3FC),
        ambientMid = Color(0x0838BDF8),
        orbBorder = Color(0x1AFFFFFF),
        orbHalo = Color(0x177DD3FC)
    )
    else ->
    InstaFlowBrandPalette(
        instaGradient = listOf(Color(0xFF09090B), Color(0xFF1F232B), Color(0xFF3F4552)),
        instaGlow = Color(0x1409090B),
        flowGradient = listOf(Color(0xFF0284C7), Color(0xFF0369A1)),
        flowGlow = Color(0x290284C7),
        subtextMuted = Color(0xFF5A5A66),
        ambientCore = Color(0x2438BDF8),
        ambientMid = Color(0x0D7DD3FC),
        orbBorder = Color(0x2909090B),
        orbHalo = Color(0x2638BDF8)
    )
}

/**
 * Official InstaFlow visual branding lockup matching instaflow_branding_heading reference:
 * - "Insta" in bundled offline Fredoka SemiBold with white-to-silver gradient
 * - "Flow" in bundled offline Pixelify Sans Bold with cyan gradient & glow
 * - "NATIVE DOWNLOADER" subtext in bundled offline Inter Regular uppercase with 0.35em tracking
 * - Expressive glossy dark-graphite orb character with ambient pulse, float, gaze & blink animations
 */
@Composable
fun InstaFlowBrandHeading(
    modifier: Modifier = Modifier,
    subtext: String = "Native Downloader",
    isHero: Boolean = false
) {
    val tokens = AppThemeTokens.current
    val brand = remember(tokens) { resolveBrandPalette(tokens) }

    val glowTransition = rememberInfiniteTransition(label = "brandGlow")
    val glowScale by glowTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "brandGlowScale"
    )
    val glowAlpha by glowTransition.animateFloat(
        initialValue = 0.65f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "brandGlowAlpha"
    )

    val wordmarkSize = if (isHero) 40.sp else 33.sp
    val flowSize = if (isHero) 41.2.sp else 34.sp
    val subSize = if (isHero) 10.sp else 9.sp
    val orbSize = if (isHero) 78.dp else 64.dp

    val instaStyle = TextStyle(
        fontFamily = if (tokens.isVelorisStyle || tokens.isMintStyle) tokens.displayFontFamily else FredokaFontFamily,
        fontWeight = if (tokens.isMintStyle) FontWeight.Bold else FontWeight.SemiBold,
        fontSize = wordmarkSize,
        letterSpacing = if (tokens.isVelorisStyle || tokens.isMintStyle) (-0.03f).em else (-0.02f).em,
        brush = Brush.verticalGradient(colors = brand.instaGradient),
        shadow = Shadow(
            color = brand.instaGlow,
            offset = Offset.Zero,
            blurRadius = 14f
        )
    )
    val flowStyle = TextStyle(
        fontFamily = if (tokens.isVelorisStyle || tokens.isMintStyle) tokens.displayFontFamily else PixelifySansFontFamily,
        fontWeight = if (tokens.isVelorisStyle || tokens.isMintStyle) FontWeight.Bold else FontWeight.Bold,
        fontSize = flowSize,
        letterSpacing = if (tokens.isVelorisStyle || tokens.isMintStyle) (-0.025f).em else (-0.01f).em,
        brush = Brush.verticalGradient(colors = brand.flowGradient),
        shadow = Shadow(
            color = brand.flowGlow,
            offset = Offset.Zero,
            blurRadius = if (tokens.isMintStyle) 14f else 22f
        )
    )

    val shape = RoundedCornerShape(
        when {
            tokens.isVelorisStyle && isHero -> 18.dp
            tokens.isVelorisStyle -> 16.dp
            tokens.isMintStyle && isHero -> 26.dp
            tokens.isMintStyle -> 22.dp
            isHero -> 24.dp
            else -> 20.dp
        }
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.radialGradient(
                    colors = when {
                        tokens.isVelorisStyle -> listOf(Color(0xFF161410), Color(0xF008080A))
                        tokens.isMintStyle -> listOf(Color(0xFF131917), Color(0xFF0A0D0C))
                        tokens.isDark -> listOf(Color(0xFF14161A), Color(0xFF0A0A0C))
                        else -> listOf(tokens.bgElevated, tokens.bgCard)
                    }
                )
            )
            .border(
                1.dp,
                when {
                    tokens.isVelorisStyle -> tokens.accentBorderSoft
                    tokens.isMintStyle -> tokens.accentBorderSoft
                    else -> tokens.borderSubtle
                },
                shape
            )
            .testTag("instaflow_brand_heading")
            .semantics { contentDescription = "InstaFlow Native Downloader" }
    ) {
        if (tokens.isVelorisStyle) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                tokens.accentBorderSoft,
                                tokens.accentCream.copy(alpha = 0.45f),
                                tokens.accentBorderSoft,
                                Color.Transparent
                            )
                        )
                    )
            )
        }
        // Subtle ambient cyan glow pulse behind wordmark and orb
        Canvas(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = glowScale
                    scaleY = glowScale
                    alpha = glowAlpha
                }
        ) {
            drawOval(
                brush = Brush.radialGradient(
                    0.0f to brand.ambientCore,
                    0.44f to brand.ambientMid,
                    0.76f to Color.Transparent,
                    center = center,
                    radius = size.maxDimension * 0.65f
                )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (isHero) 20.dp else 16.dp,
                    vertical = if (isHero) 20.dp else 14.dp
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "Insta",
                        style = instaStyle,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.width(1.5.dp))
                    Text(
                        text = "Flow",
                        style = flowStyle,
                        maxLines = 1
                    )
                }
                Spacer(modifier = Modifier.height(if (isHero) 7.dp else 5.dp))
                Text(
                    text = subtext.uppercase(),
                    fontFamily = when {
                        tokens.isVelorisStyle -> tokens.monoFontFamily
                        tokens.isMintStyle -> tokens.bodyFontFamily
                        else -> InterFontFamily
                    },
                    fontWeight = when {
                        tokens.isVelorisStyle || tokens.isMintStyle -> FontWeight.Medium
                        else -> FontWeight.Normal
                    },
                    fontSize = subSize,
                    letterSpacing = when {
                        tokens.isVelorisStyle -> 0.16f.em
                        tokens.isMintStyle -> 0.18f.em
                        else -> 0.35f.em
                    },
                    color = if (tokens.isVelorisStyle || tokens.isMintStyle) tokens.accent else brand.subtextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            InstaFlowGlossyOrb(
                size = orbSize,
                animate = true,
                borderColor = brand.orbBorder,
                haloColor = brand.orbHalo,
                isVeloris = tokens.isVelorisStyle,
                isMint = tokens.isMintStyle
            )
        }
    }
}

/**
 * Expressive glossy dark-graphite orb character with specular highlight, cyan (or gold in Veloris) rim glow,
 * vertical floating, natural gaze shifts, and organic single/double blinking.
 */
@Composable
fun InstaFlowGlossyOrb(
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    animate: Boolean = true,
    borderColor: Color = Color(0x1AFFFFFF),
    haloColor: Color = Color(0x177DD3FC),
    isVeloris: Boolean = false,
    isMint: Boolean = false
) {
    val density = LocalDensity.current
    val floatAmpPx = with(density) { 4.5.dp.toPx() }
    val gazeUnitPx = with(density) { (size.value * 0.055f).dp.toPx() }

    val transition = rememberInfiniteTransition(label = "glossyOrb")
    val floatY by transition.animateFloat(
        initialValue = 0f,
        targetValue = -floatAmpPx,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbFloatY"
    )
    val gazeX by transition.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 9600
                0f at 0 using GazeEasing
                0f at 1344 using GazeEasing
                -gazeUnitPx at 2112 using GazeEasing
                -gazeUnitPx at 3264 using GazeEasing
                (gazeUnitPx * 0.82f) at 4032 using GazeEasing
                (gazeUnitPx * 0.82f) at 5184 using GazeEasing
                0f at 5952 using GazeEasing
                0f at 7104 using GazeEasing
                gazeUnitPx at 7872 using GazeEasing
                gazeUnitPx at 8832 using GazeEasing
                0f at 9600
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "orbGazeX"
    )
    val gazeY by transition.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 9600
                0f at 0 using GazeEasing
                0f at 1344 using GazeEasing
                (gazeUnitPx * 0.18f) at 2112 using GazeEasing
                (gazeUnitPx * 0.18f) at 3264 using GazeEasing
                (-gazeUnitPx * 0.64f) at 4032 using GazeEasing
                (-gazeUnitPx * 0.64f) at 5184 using GazeEasing
                0f at 5952 using GazeEasing
                0f at 7104 using GazeEasing
                (gazeUnitPx * 0.27f) at 7872 using GazeEasing
                (gazeUnitPx * 0.27f) at 8832 using GazeEasing
                0f at 9600
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "orbGazeY"
    )
    val blinkScaleY by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 7400
                1f at 0 using LinearEasing
                1f at 1924 using FastOutSlowInEasing
                0.08f at 2072 using FastOutSlowInEasing
                1f at 2220 using LinearEasing
                1f at 4736 using FastOutSlowInEasing
                0.08f at 4865 using FastOutSlowInEasing
                1f at 4995 using LinearEasing
                1f at 5180 using FastOutSlowInEasing
                0.08f at 5310 using FastOutSlowInEasing
                1f at 5440 using LinearEasing
                1f at 7400
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "orbBlinkY"
    )

    val eyeWidth = size * 0.085f
    val eyeHeight = size * 0.178f
    val eyeGap = size * 0.14f

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                translationY = if (animate) floatY else 0f
            }
            .semantics { contentDescription = "InstaFlow glossy orb mascot" },
        contentAlignment = Alignment.Center
    ) {
        // Sphere body with soft outer halo, specular reflection, and bottom-right cyan rim glow
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val r = w * 0.45f
            val c = Offset(w * 0.5f, h * 0.5f)

            // Outer ambient cyan rim halo
            drawCircle(
                brush = Brush.radialGradient(
                    0.55f to haloColor,
                    1.0f to Color.Transparent,
                    center = c,
                    radius = w * 0.5f
                ),
                radius = w * 0.5f,
                center = c
            )

            // Dark graphite / pure obsidian sphere base
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to when {
                        isVeloris -> Color(0xFF28241C)
                        isMint -> Color(0xFF1D2824)
                        else -> Color(0xFF242830)
                    },
                    0.60f to when {
                        isVeloris -> Color(0xFF14120F)
                        isMint -> Color(0xFF0E1311)
                        else -> Color(0xFF14161B)
                    },
                    1.0f to when {
                        isVeloris -> Color(0xFF070709)
                        isMint -> Color(0xFF000000)
                        else -> Color(0xFF090A0D)
                    },
                    center = Offset(w * 0.5f, h * 0.42f),
                    radius = r * 1.15f
                ),
                radius = r,
                center = c
            )

            // Top-left white specular glow
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to when {
                        isVeloris -> Color(0x36FCF0CE)
                        isMint -> Color(0x2EC8EFE2)
                        else -> Color(0x2EFFFFFF)
                    },
                    0.35f to when {
                        isVeloris -> Color(0x0DE5BE5C)
                        isMint -> Color(0x0D8AD6BE)
                        else -> Color(0x08FFFFFF)
                    },
                    0.75f to Color.Transparent,
                    center = Offset(w * 0.30f, h * 0.25f),
                    radius = r * 0.72f
                ),
                radius = r,
                center = c
            )

            // Bottom-right rim reflection (gold in Veloris, mint in Dark Smooth Mint, cyan in default themes)
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to when {
                        isVeloris -> Color(0x47E5BE5C)
                        isMint -> Color(0x3D8AD6BE)
                        else -> Color(0x387DD3FC)
                    },
                    0.45f to when {
                        isVeloris -> Color(0x12C99A34)
                        isMint -> Color(0x126AB59E)
                        else -> Color(0x0A38BDF8)
                    },
                    0.82f to Color.Transparent,
                    center = Offset(w * 0.72f, h * 0.80f),
                    radius = r * 0.70f
                ),
                radius = r,
                center = c
            )

            // Glossy rotated specular pill reflection
            rotate(degrees = -22f, pivot = Offset(w * 0.38f, h * 0.22f)) {
                drawOval(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0x40FFFFFF), Color.Transparent),
                        startY = h * 0.14f,
                        endY = h * 0.30f
                    ),
                    topLeft = Offset(w * 0.21f, h * 0.14f),
                    size = Size(w * 0.34f, h * 0.15f)
                )
            }

            // Crisp hairline rim border
            drawCircle(
                color = borderColor,
                radius = r,
                center = c,
                style = Stroke(width = 1.dp.toPx())
            )
        }

        // Isolated twin pill eyes layer (gaze translation + organic blink scaleY)
        Row(
            modifier = Modifier
                .graphicsLayer {
                    if (animate) {
                        translationX = gazeX
                        translationY = gazeY
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(eyeGap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(2) {
                Canvas(
                    modifier = Modifier
                        .size(width = eyeWidth, height = eyeHeight)
                        .graphicsLayer {
                            scaleY = if (animate) blinkScaleY else 1f
                        }
                ) {
                    // Subtle luminous glow behind eye
                    drawRoundRect(
                        color = if (isVeloris) Color(0x73E5BE5C) else Color(0x667DD3FC),
                        topLeft = Offset(-2.dp.toPx(), -1.dp.toPx()),
                        size = Size(
                            this.size.width + 4.dp.toPx(),
                            this.size.height + 2.dp.toPx()
                        ),
                        cornerRadius = CornerRadius(this.size.width, this.size.width)
                    )
                    // Crisp vertical white-to-gold (Veloris) or white-to-cyan eye pill
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0.0f to if (isVeloris) Color(0xFFFFFCF3) else Color(0xFFFFFFFF),
                            0.74f to if (isVeloris) Color(0xFFFCF0CE) else Color(0xFFE0F2FE),
                            1.0f to if (isVeloris) Color(0xFFE5BE5C) else Color(0xFF7DD3FC)
                        ),
                        cornerRadius = CornerRadius(this.size.width, this.size.width)
                    )
                }
            }
        }
    }
}
