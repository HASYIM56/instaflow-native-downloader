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
 * Playful modern cartoon companion icon inspired by the Dark Silver reference template.
 * Adapts automatically to all 4 InstaFlow themes via AppThemeTokens.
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
 * Tactile rounded surface card with crisp border and optional 3D bottom-lip depth in Dark Silver mode.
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
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = if (highlighted) tokens.borderMedium else tokens.borderSubtle
    val borderWidth = if (tokens.isCartoonStyle) 1.5.dp else 1.dp

    Box(modifier = modifier.fillMaxWidth()) {
        if (tokens.isCartoonStyle) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .offset(y = 4.dp)
                    .background(tokens.cardShadowLip, shape)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(
                    brush = if (tokens.isCartoonStyle) {
                        Brush.verticalGradient(
                            colors = listOf(tokens.bgCardHover.copy(alpha = 0.75f), tokens.bgCard)
                        )
                    } else {
                        Brush.verticalGradient(colors = listOf(tokens.bgCard, tokens.bgCard))
                    },
                    shape = shape
                )
                .border(borderWidth, borderColor, shape)
                .padding(contentPadding)
        ) {
            content()
        }
    }
}

/**
 * Primary pill action button with cartoon spring bounce and tactile bottom lip when Dark Silver is active.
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
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "tactileBtnScale"
    )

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
        }
        Button(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interactionSource,
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .offset(y = if (tokens.isCartoonStyle && pressed && enabled) 2.dp else 0.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = tokens.accent,
                contentColor = tokens.onAccent,
                disabledContainerColor = tokens.accent.copy(alpha = 0.55f),
                disabledContentColor = tokens.onAccent.copy(alpha = 0.7f)
            ),
            content = content
        )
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
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (hapticEnabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onThemeSelected(theme)
                            }
                        )
                    }
                    if (pair.size == 1) {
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
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tokens = AppThemeTokens.current
    val preview = MochiPalettes.forTheme(theme)
    val borderColor by animateColorAsState(
        targetValue = if (selected) tokens.accent else tokens.borderSubtle,
        label = "themeCardBorder_${theme.id}"
    )
    val cardBg by animateColorAsState(
        targetValue = if (selected) tokens.bgPill else tokens.bgElevated,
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

    Column(
        modifier = modifier
            .scale(scale)
            .testTag("theme_option_${theme.id}")
            .clip(RoundedCornerShape(22.dp))
            .background(cardBg)
            .border(if (selected) 1.8.dp else 1.dp, borderColor, RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Live mini app-shell preview rendered in the target theme's palette
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(preview.bgBase)
                .border(1.dp, preview.borderMedium, RoundedCornerShape(15.dp))
                .padding(8.dp)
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
                                .background(preview.pastelMint, CircleShape)
                        )
                        if (preview.isCartoonStyle) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(preview.pastelLilac, CircleShape)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .background(preview.bgPill, CircleShape)
                            .border(0.8.dp, preview.borderSubtle, CircleShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = preview.badgeLabel,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = preview.textSecondary
                        )
                    }
                }

                // Mini card + CTA pill inside preview
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(preview.bgCard, RoundedCornerShape(10.dp))
                        .border(0.8.dp, preview.borderSubtle, RoundedCornerShape(10.dp))
                        .padding(horizontal = 7.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
                    style = MaterialTheme.typography.titleSmall,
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
