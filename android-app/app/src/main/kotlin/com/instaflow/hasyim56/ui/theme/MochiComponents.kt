package com.instaflow.hasyim56.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instaflow.hasyim56.domain.model.AppTheme

/**
 * Calm absolute-black backdrop with a restrained top radial mint wash
 * rendered strictly when the Dark Smooth Mint theme is active.
 */
@Composable
fun MintAmbientBackdrop(modifier: Modifier = Modifier) {
    val tokens = AppThemeTokens.current
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.bgVoid)
    ) {
        val w = size.width
        val h = size.height

        // Top-center restrained mint atmospheric wash matching reference body gradient
        drawRect(
            brush = Brush.radialGradient(
                0.0f to Color(0x108AD6BE),
                0.42f to Color(0x068AD6BE),
                0.78f to Color.Transparent,
                center = Offset(w * 0.50f, -h * 0.08f),
                radius = maxOf(w, h) * 0.68f
            )
        )
    }
}

/**
 * Ambient layered obsidian backdrop with pale-gold radial mesh lighting and subtle
 * architectural 64dp grid rendered strictly when the Veloris theme is active.
 */
@Composable
fun VelorisAmbientBackdrop(modifier: Modifier = Modifier) {
    val tokens = AppThemeTokens.current
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to tokens.bgBase,
                    0.55f to tokens.bgVoid,
                    1.0f to tokens.bgBase
                )
            )
    ) {
        val w = size.width
        val h = size.height

        // Top-center restrained champagne-gold atmospheric wash
        drawRect(
            brush = Brush.radialGradient(
                0.0f to Color(0x1EE5BE5C),
                0.38f to Color(0x09C99A34),
                0.74f to Color.Transparent,
                center = Offset(w * 0.50f, -h * 0.06f),
                radius = maxOf(w, h) * 0.62f
            )
        )

        // Subtle secondary burnished-gold rim light (upper right)
        drawRect(
            brush = Brush.radialGradient(
                0.0f to Color(0x0DC99A34),
                0.62f to Color.Transparent,
                center = Offset(w * 0.94f, h * 0.24f),
                radius = w * 0.54f
            )
        )

        // Whisper counterweight glow (lower left above navbar)
        drawRect(
            brush = Brush.radialGradient(
                0.0f to Color(0x09E5BE5C),
                0.68f to Color.Transparent,
                center = Offset(w * 0.08f, h * 0.78f),
                radius = w * 0.56f
            )
        )

        // Architectural 64dp warm-gold whisper grid fading downward
        val stepPx = 64.dp.toPx()
        val gridHeightLimit = h * 0.52f
        var x = 0f
        while (x <= w) {
            drawLine(
                brush = Brush.verticalGradient(
                    0.0f to Color(0x0CF5E2AA),
                    0.58f to Color(0x04F5E2AA),
                    1.0f to Color.Transparent,
                    startY = 0f,
                    endY = gridHeightLimit
                ),
                start = Offset(x, 0f),
                end = Offset(x, gridHeightLimit),
                strokeWidth = 1f
            )
            x += stepPx
        }
        var y = 0f
        while (y <= gridHeightLimit) {
            val fade = (1f - (y / gridHeightLimit)).coerceIn(0f, 1f)
            drawLine(
                color = Color(0xFFF5E2AA).copy(alpha = 0.028f * fade),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1f
            )
            y += stepPx
        }
    }
}

/**
 * Playful modern cartoon companion icon inspired by the Dark Silver reference template.
 * Adapts automatically to all 5 InstaFlow themes via AppThemeTokens.
 */
@Composable
fun CartoonMascotBadge(
    modifier: Modifier = Modifier,
    size: Dp = 84.dp,
    animate: Boolean = true
) {
    val tokens = AppThemeTokens.current
    val transition = rememberInfiniteTransition(label = "mascotFloat")
    val floatOffset by transition.animateFloat(
        initialValue = -2.5f,
        targetValue = 2.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mascotBob"
    )
    val yShift = if (animate) floatOffset.dp else 0.dp

    val headColor = if (tokens.isCartoonStyle) {
        Color(0xFFE6E8ED)
    } else if (tokens.isDark) {
        tokens.accentSoft
    } else {
        Color(0xFF141418)
    }
    val faceInk = if (tokens.isDark) Color(0xFF141418) else Color(0xFFFAFAFB)
    val earStroke = if (tokens.isDark) Color(0xFF0D0D10) else Color(0xFF09090B)
    val cheekColor = if (tokens.isCartoonStyle) tokens.pastelPeach else tokens.accent.copy(alpha = 0.25f)
    val sparkleColor = if (tokens.isCartoonStyle) tokens.pastelLilac else tokens.accentSoft
    val dotColor = if (tokens.isCartoonStyle) tokens.pastelMint else tokens.accent

    Box(
        modifier = modifier
            .size(size)
            .offset(y = yShift),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height

            // Outer ring halo
            drawCircle(
                color = tokens.bgElevated,
                radius = w * 0.37f,
                center = Offset(w * 0.50f, h * 0.53f)
            )
            drawCircle(
                color = tokens.borderMedium,
                radius = w * 0.37f,
                center = Offset(w * 0.50f, h * 0.53f),
                style = Stroke(width = (w * 0.022f))
            )

            // Left ear
            val leftEar = Path().apply {
                moveTo(w * 0.29f, h * 0.29f)
                lineTo(w * 0.22f, h * 0.13f)
                lineTo(w * 0.41f, h * 0.24f)
                close()
            }
            drawPath(leftEar, color = headColor)
            drawPath(
                leftEar,
                color = earStroke,
                style = Stroke(width = w * 0.028f, join = StrokeJoin.Round)
            )

            // Right ear
            val rightEar = Path().apply {
                moveTo(w * 0.71f, h * 0.29f)
                lineTo(w * 0.78f, h * 0.13f)
                lineTo(w * 0.59f, h * 0.24f)
                close()
            }
            drawPath(rightEar, color = headColor)
            drawPath(
                rightEar,
                color = earStroke,
                style = Stroke(width = w * 0.028f, join = StrokeJoin.Round)
            )

            // Rounded head
            drawRoundRect(
                color = headColor,
                topLeft = Offset(w * 0.19f, h * 0.25f),
                size = Size(w * 0.62f, h * 0.51f),
                cornerRadius = CornerRadius(w * 0.24f, w * 0.24f)
            )
            drawRoundRect(
                color = earStroke,
                topLeft = Offset(w * 0.19f, h * 0.25f),
                size = Size(w * 0.62f, h * 0.51f),
                cornerRadius = CornerRadius(w * 0.24f, w * 0.24f),
                style = Stroke(width = w * 0.028f)
            )

            // Eyes
            drawRoundRect(
                color = faceInk,
                topLeft = Offset(w * 0.34f, h * 0.40f),
                size = Size(w * 0.10f, h * 0.145f),
                cornerRadius = CornerRadius(w * 0.05f, w * 0.05f)
            )
            drawRoundRect(
                color = faceInk,
                topLeft = Offset(w * 0.56f, h * 0.40f),
                size = Size(w * 0.10f, h * 0.145f),
                cornerRadius = CornerRadius(w * 0.05f, w * 0.05f)
            )

            // Eye highlights
            val shineColor = if (tokens.isDark) Color.White else Color(0xFFA8E6CF)
            drawCircle(
                color = shineColor,
                radius = w * 0.022f,
                center = Offset(w * 0.375f, h * 0.445f)
            )
            drawCircle(
                color = shineColor,
                radius = w * 0.022f,
                center = Offset(w * 0.595f, h * 0.445f)
            )

            // Soft pastel cheeks
            drawOval(
                color = cheekColor.copy(alpha = 0.78f),
                topLeft = Offset(w * 0.26f, h * 0.545f),
                size = Size(w * 0.095f, h * 0.052f)
            )
            drawOval(
                color = cheekColor.copy(alpha = 0.78f),
                topLeft = Offset(w * 0.645f, h * 0.545f),
                size = Size(w * 0.095f, h * 0.052f)
            )

            // Happy smile
            val smile = Path().apply {
                moveTo(w * 0.42f, h * 0.595f)
                cubicTo(
                    w * 0.46f, h * 0.655f,
                    w * 0.54f, h * 0.655f,
                    w * 0.58f, h * 0.595f
                )
            }
            drawPath(
                path = smile,
                color = faceInk,
                style = Stroke(width = w * 0.032f, cap = StrokeCap.Round)
            )

            // Floating sparkle star (top right)
            val sparkle = Path().apply {
                moveTo(w * 0.85f, h * 0.16f)
                lineTo(w * 0.87f, h * 0.21f)
                lineTo(w * 0.92f, h * 0.23f)
                lineTo(w * 0.87f, h * 0.25f)
                lineTo(w * 0.85f, h * 0.30f)
                lineTo(w * 0.83f, h * 0.25f)
                lineTo(w * 0.78f, h * 0.23f)
                lineTo(w * 0.83f, h * 0.21f)
                close()
            }
            drawPath(sparkle, color = sparkleColor)

            // Accent floating dot (bottom left)
            drawCircle(
                color = dotColor,
                radius = w * 0.030f,
                center = Offset(w * 0.13f, h * 0.39f)
            )
        }
    }
}

/**
 * Tactile rounded surface card with crisp border, optional 3D bottom-lip depth in Dark Silver mode,
 * and layered obsidian glass + top specular hairline highlight in Veloris mode.
 */
@Composable
fun TactileSurfaceCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 28.dp,
    highlighted: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable () -> Unit
) {
    val tokens = AppThemeTokens.current
    val resolvedRadius = when {
        tokens.isVelorisStyle -> minOf(cornerRadius, 18.dp)
        tokens.isMintStyle -> minOf(cornerRadius, 26.dp)
        tokens.isMatteTactileStyle -> minOf(cornerRadius, 26.dp)
        else -> cornerRadius
    }
    val shape = RoundedCornerShape(resolvedRadius)
    val borderColor = when {
        tokens.isVelorisStyle && highlighted -> tokens.accentBorder
        tokens.isVelorisStyle -> tokens.borderSubtle
        tokens.isMintStyle && highlighted -> tokens.accentBorderSoft
        tokens.isMintStyle -> tokens.borderSubtle
        tokens.isMatteTactileStyle && highlighted -> tokens.borderMedium
        tokens.isMatteTactileStyle -> tokens.borderSubtle
        highlighted -> tokens.borderMedium
        else -> tokens.borderSubtle
    }
    val borderWidth = if (tokens.isCartoonStyle) 1.5.dp else 1.dp

    Box(modifier = modifier.fillMaxWidth()) {
        if (tokens.isCartoonStyle) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .offset(y = 4.dp)
                    .background(tokens.cardShadowLip, shape)
            )
        } else if (tokens.isMatteTactileStyle) {
            // Subtle sunken matte drop lip (--shadow-surface / --shadow-elevated)
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .offset(y = if (highlighted) 4.dp else 3.dp)
                    .background(
                        tokens.cardShadowLip.copy(alpha = if (highlighted) 0.48f else 0.36f),
                        shape
                    )
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(
                    brush = when {
                        tokens.isVelorisStyle && highlighted -> Brush.verticalGradient(
                            colors = listOf(Color(0x1EE5BE5C), tokens.bgCard, tokens.bgGlass)
                        )
                        tokens.isVelorisStyle -> Brush.verticalGradient(
                            colors = listOf(tokens.bgCardHover.copy(alpha = 0.92f), tokens.bgCard)
                        )
                        tokens.isMintStyle && highlighted -> Brush.verticalGradient(
                            colors = listOf(tokens.bgCardHover, tokens.bgCard)
                        )
                        tokens.isMintStyle -> Brush.verticalGradient(
                            colors = listOf(tokens.bgCard, tokens.bgCard)
                        )
                        tokens.isMatteTactileStyle && highlighted -> Brush.verticalGradient(
                            colors = listOf(tokens.bgElevated, tokens.bgElevated)
                        )
                        tokens.isMatteTactileStyle -> Brush.verticalGradient(
                            colors = listOf(tokens.bgCard, tokens.bgCard)
                        )
                        tokens.isCartoonStyle -> Brush.verticalGradient(
                            colors = listOf(tokens.bgCardHover.copy(alpha = 0.75f), tokens.bgCard)
                        )
                        else -> Brush.verticalGradient(colors = listOf(tokens.bgCard, tokens.bgCard))
                    },
                    shape = shape
                )
                .border(borderWidth, borderColor, shape)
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
                                    if (highlighted) tokens.accentBorder else tokens.innerHighlight,
                                    if (highlighted) tokens.accentCream.copy(alpha = 0.55f) else tokens.innerHighlight,
                                    if (highlighted) tokens.accentBorder else tokens.innerHighlight,
                                    Color.Transparent
                                )
                            )
                        )
                )
            } else if (tokens.isMatteTactileStyle) {
                // Crisp matte top inset highlight & subtle bottom inner rim matching prototype
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .align(Alignment.TopCenter)
                        .padding(horizontal = resolvedRadius / 2)
                        .background(
                            if (highlighted) Color(0x14FFFFFF) else Color(0x0EFFFFFF)
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = resolvedRadius / 2)
                        .background(Color(0x40000000))
                )
            }
            Box(modifier = Modifier.padding(contentPadding)) {
                content()
            }
        }
    }
}

/**
 * Primary action button with cartoon spring bounce (Dark Silver) or pale-gold gradient finish (Veloris).
 */
@Composable
fun TactileActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 52.dp,
    content: @Composable RowScope.() -> Unit
) {
    val tokens = AppThemeTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            pressed && enabled && tokens.isMatteTactileStyle -> 0.975f
            pressed && enabled -> 0.98f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "tactileBtnScale"
    )
    val buttonShape = when {
        tokens.isVelorisStyle -> RoundedCornerShape(12.dp)
        tokens.isMintStyle -> RoundedCornerShape(18.dp)
        else -> CircleShape
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
    ) {
        if (tokens.isCartoonStyle && enabled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
                    .offset(y = if (pressed) 1.dp else 4.dp)
                    .background(tokens.accentBottomLip, CircleShape)
            )
        } else if (tokens.isMatteTactileStyle && enabled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
                    .offset(y = if (pressed) 1.dp else 3.dp)
                    .background(tokens.cardShadowLip.copy(alpha = if (pressed) 0.25f else 0.55f), CircleShape)
            )
        }
        when {
            tokens.isVelorisStyle -> {
                val goldGradient = Brush.verticalGradient(
                    colors = if (enabled) {
                        listOf(tokens.accentCream, tokens.accent, tokens.accentGold)
                    } else {
                        listOf(Color(0xFF2B2619), Color(0xFF1F1C14))
                    }
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(height)
                        .clip(buttonShape)
                        .background(goldGradient, buttonShape)
                        .border(
                            width = 1.dp,
                            color = if (enabled) {
                                Color(0x80FCF0CE)
                            } else {
                                tokens.borderSubtle
                            },
                            shape = buttonShape
                        )
                        .clickable(
                            enabled = enabled,
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onClick
                        )
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (enabled) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            Color(0xB3FFFFFF),
                                            Color.Transparent
                                        )
                                    )
                                )
                        )
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.material3.LocalContentColor provides if (enabled) {
                            tokens.onAccent
                        } else {
                            tokens.textSecondary.copy(alpha = 0.72f)
                        }
                    ) {
                        androidx.compose.material3.ProvideTextStyle(
                            value = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.1.sp
                            )
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                                content = content
                            )
                        }
                    }
                }
            }
            tokens.isMatteTactileStyle -> {
                // Matte gummy pill button (--bg-pill-active: #eceef0, top specular inset, bottom lip, 0.42 disabled alpha)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(height)
                        .offset(y = if (pressed && enabled) 1.dp else 0.dp)
                        .alpha(if (enabled) 1f else 0.42f)
                        .clip(buttonShape)
                        .background(tokens.accent, buttonShape)
                        .border(
                            width = 1.dp,
                            color = if (pressed && enabled) tokens.accentBottomLip else Color.Transparent,
                            shape = buttonShape
                        )
                        .clickable(
                            enabled = enabled,
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onClick
                        )
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (enabled && !pressed) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 16.dp)
                                .background(Color(0xE6FFFFFF))
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .align(Alignment.BottomCenter)
                                .background(tokens.accentBottomLip)
                        )
                    } else if (enabled) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .align(Alignment.TopCenter)
                                .background(Color(0x59000000))
                        )
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.material3.LocalContentColor provides tokens.onAccent
                    ) {
                        androidx.compose.material3.ProvideTextStyle(
                            value = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = tokens.displayFontFamily,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.1).sp
                            )
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                                content = content
                            )
                        }
                    }
                }
            }
            else -> {
                Button(
                    onClick = onClick,
                    enabled = enabled,
                    interactionSource = interactionSource,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(height)
                        .offset(y = if (tokens.isCartoonStyle && pressed && enabled) 2.dp else 0.dp),
                    shape = buttonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.accent,
                        contentColor = tokens.onAccent,
                        disabledContainerColor = if (tokens.isMintStyle) tokens.bgPill else tokens.accent.copy(alpha = 0.55f),
                        disabledContentColor = if (tokens.isMintStyle) tokens.textTertiary else tokens.onAccent.copy(alpha = 0.7f)
                    ),
                    content = content
                )
            }
        }
    }
}

/**
 * Native 2x2 Theme Selector with live mini UI previews, clear visual identity,
 * pastel/metallic swatch indicators, and active state highlight for all 4 themes.
 */
@Composable
fun ThemeSelectorSection(
    selectedTheme: AppTheme,
    hapticEnabled: Boolean = true,
    onThemeSelected: (AppTheme) -> Unit
) {
    val tokens = AppThemeTokens.current
    val haptic = LocalHapticFeedback.current
    val rows = AppTheme.entries.chunked(2)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Color Theme",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary
                )
                Text(
                    text = "Preview and switch themes instantly. Saved across restarts.",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.textSecondary
                )
            }
            Spacer(modifier = Modifier.size(8.dp))
            Box(
                modifier = Modifier
                    .background(tokens.bgPill, CircleShape)
                    .border(1.dp, tokens.borderMedium, CircleShape)
                    .padding(horizontal = 11.dp, vertical = 5.dp)
            ) {
                Text(
                    text = selectedTheme.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.accent
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEach { theme ->
                        ThemePreviewCard(
                            theme = theme,
                            selected = theme == selectedTheme,
                            featured = pair.size == 1 && (theme == AppTheme.VELORIS || theme == AppTheme.MATTE_TACTILE),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (hapticEnabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onThemeSelected(theme)
                            }
                        )
                    }
                    if (pair.size == 1 && pair.first() != AppTheme.VELORIS && pair.first() != AppTheme.MATTE_TACTILE) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    theme: AppTheme,
    selected: Boolean,
    featured: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tokens = AppThemeTokens.current
    val preview = MochiPalettes.forTheme(theme)
    val borderColor by animateColorAsState(
        targetValue = when {
            selected -> tokens.accent
            theme == AppTheme.VELORIS -> preview.accentBorderSoft
            theme == AppTheme.DARK_SMOOTH_MINT -> preview.accentBorderSoft
            theme == AppTheme.MATTE_TACTILE -> preview.borderMedium
            else -> tokens.borderSubtle
        },
        label = "themeCardBorder_${theme.id}"
    )
    val cardBg by animateColorAsState(
        targetValue = when {
            selected && tokens.isMintStyle -> tokens.accentTint
            selected && tokens.isMatteTactileStyle -> tokens.bgElevated
            selected -> tokens.bgPill
            tokens.isMatteTactileStyle -> tokens.bgCard
            else -> tokens.bgElevated
        },
        label = "themeCardBg_${theme.id}"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.99f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "themeCardScale_${theme.id}"
    )
    val cardCorner = when {
        tokens.isVelorisStyle || theme == AppTheme.VELORIS -> 16.dp
        tokens.isMintStyle || theme == AppTheme.DARK_SMOOTH_MINT -> 24.dp
        tokens.isMatteTactileStyle || theme == AppTheme.MATTE_TACTILE -> 24.dp
        else -> 22.dp
    }

    Column(
        modifier = modifier
            .scale(scale)
            .testTag("theme_option_${theme.id}")
            .clip(RoundedCornerShape(cardCorner))
            .background(cardBg)
            .border(if (selected) 1.6.dp else 1.dp, borderColor, RoundedCornerShape(cardCorner))
            .clickable(onClick = onClick)
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Live mini app-shell preview rendered in the target theme's palette
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (featured) 86.dp else 74.dp)
                .clip(
                    RoundedCornerShape(
                        when {
                            preview.isVelorisStyle -> 12.dp
                            preview.isMintStyle -> 16.dp
                            else -> 15.dp
                        }
                    )
                )
                .background(
                    when {
                        preview.isVelorisStyle -> Brush.radialGradient(
                            colors = listOf(Color(0x36E5BE5C), preview.bgVoid),
                            center = Offset(140f, 0f),
                            radius = 320f
                        )
                        preview.isMintStyle -> Brush.radialGradient(
                            colors = listOf(Color(0x1E8AD6BE), preview.bgVoid),
                            center = Offset(140f, 0f),
                            radius = 340f
                        )
                        else -> Brush.verticalGradient(colors = listOf(preview.bgBase, preview.bgBase))
                    }
                )
                .border(
                    1.dp,
                    when {
                        preview.isVelorisStyle -> preview.accentBorder
                        preview.isMintStyle -> preview.accentBorderSoft
                        else -> preview.borderMedium
                    },
                    RoundedCornerShape(
                        when {
                            preview.isVelorisStyle -> 12.dp
                            preview.isMintStyle -> 16.dp
                            else -> 15.dp
                        }
                    )
                )
                .padding(if (featured) 10.dp else 8.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Mini top bar + swatches
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(preview.accent, CircleShape)
                        )
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(
                                    when {
                                        preview.isVelorisStyle -> preview.accentCream
                                        preview.isMatteTactileStyle -> Color(0xFF3A3E44)
                                        else -> preview.pastelMint
                                    },
                                    CircleShape
                                )
                        )
                        if (preview.isCartoonStyle || preview.isVelorisStyle || preview.isMatteTactileStyle) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(
                                        when {
                                            preview.isVelorisStyle -> preview.accentMuted
                                            preview.isMatteTactileStyle -> Color(0xFF3A3E44)
                                            else -> preview.pastelLilac
                                        },
                                        CircleShape
                                    )
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .background(
                                if (preview.isVelorisStyle || preview.isMintStyle) preview.accentTint else preview.bgPill,
                                CircleShape
                            )
                            .border(
                                0.8.dp,
                                if (preview.isVelorisStyle || preview.isMintStyle) preview.accentBorderSoft else preview.borderSubtle,
                                CircleShape
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = preview.badgeLabel,
                            fontFamily = preview.monoFontFamily,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = when {
                                preview.isVelorisStyle -> preview.accentCream
                                preview.isMintStyle -> preview.accent
                                else -> preview.textSecondary
                            }
                        )
                    }
                }

                // Mini card + CTA pill inside preview
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(preview.bgCard.copy(alpha = if (preview.isVelorisStyle) 0.85f else 1f), RoundedCornerShape(10.dp))
                        .border(0.8.dp, preview.borderSubtle, RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (featured && preview.isVelorisStyle) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Aa Bricolage Grotesque",
                                fontFamily = preview.displayFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = preview.textPrimary
                            )
                            Text(
                                text = "Obsidian Gold · IBM Plex Mono",
                                fontFamily = preview.monoFontFamily,
                                fontSize = 7.8.sp,
                                color = preview.accentSoft
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(preview.accentCream, preview.accent, preview.accentGold)
                                    )
                                )
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "Gold",
                                fontFamily = preview.bodyFontFamily,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = preview.onAccent
                            )
                        }
                    } else if (featured && preview.isMatteTactileStyle) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Aa Nunito · Matte",
                                fontFamily = preview.displayFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = preview.textPrimary
                            )
                            Text(
                                text = "Graphite · Soft UI · Zero Glow",
                                fontFamily = preview.monoFontFamily,
                                fontSize = 7.8.sp,
                                color = preview.textSecondary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(preview.accent, CircleShape)
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "Matte",
                                fontFamily = preview.displayFontFamily,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = preview.onAccent
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(width = 34.dp, height = 4.dp)
                                    .background(preview.textPrimary, CircleShape)
                            )
                            Box(
                                modifier = Modifier
                                    .size(width = 22.dp, height = 3.dp)
                                    .background(preview.textSecondary.copy(alpha = 0.7f), CircleShape)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(width = 22.dp, height = 11.dp)
                                .background(preview.accent, CircleShape)
                        )
                    }
                }
            }

            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(20.dp)
                        .background(tokens.accent, CircleShape)
                        .border(1.5.dp, preview.bgBase, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = "Selected theme",
                        tint = tokens.onAccent,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = theme.label,
                    fontFamily = when (theme) {
                        AppTheme.VELORIS, AppTheme.DARK_SMOOTH_MINT, AppTheme.MATTE_TACTILE -> preview.displayFontFamily
                        else -> MaterialTheme.typography.titleSmall.fontFamily
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (selected) {
                    Text(
                        text = "Active",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = tokens.success
                    )
                }
            }
            Text(
                text = theme.description,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                color = tokens.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
