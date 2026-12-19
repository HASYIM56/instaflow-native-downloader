package com.instaflow.hasyim56.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.ui.theme.AppThemeTokens

private val SwitcherEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Material 3 sliding platform switcher modeled after ui_switcher_a3e50abe.html.
 * Placed directly after the URL paste field to toggle between Instagram and YouTube.
 */
@Composable
fun PlatformSwitcher(
    selectedPlatform: MediaPlatform,
    onPlatformSelected: (MediaPlatform) -> Unit,
    modifier: Modifier = Modifier,
    hapticEnabled: Boolean = true
) {
    val tokens = AppThemeTokens.current
    val haptic = LocalHapticFeedback.current
    val isYouTube = selectedPlatform == MediaPlatform.YOUTUBE

    val trackColor = if (tokens.isDark) Color(0xFF202027) else tokens.bgElevated
    val trackBorder = if (tokens.isDark) Color(0x14FFFFFF) else tokens.borderSubtle
    val indicatorColor = if (tokens.isDark) Color(0xFF39334E) else tokens.bgCard
    val indicatorBorder = if (tokens.isDark) Color(0x2EC7B5FF) else tokens.accent.copy(alpha = 0.30f)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(trackColor)
            .border(1.dp, trackBorder, RoundedCornerShape(28.dp))
            .padding(6.dp)
    ) {
        val segmentWidth = maxWidth / 2
        val indicatorOffset by animateDpAsState(
            targetValue = if (isYouTube) segmentWidth else 0.dp,
            animationSpec = tween(durationMillis = 520, easing = SwitcherEasing),
            label = "platformSwitcherOffset"
        )

        // Sliding active pill indicator
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(23.dp))
                .background(indicatorColor)
                .border(1.dp, indicatorBorder, RoundedCornerShape(23.dp))
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlatformSegmentButton(
                label = "Instagram",
                isSelected = !isYouTube,
                activeTextColor = if (tokens.isDark) Color(0xFFF4F1FF) else tokens.textPrimary,
                inactiveTextColor = if (tokens.isDark) Color(0xFFAAA8BA) else tokens.textSecondary,
                onClick = {
                    if (selectedPlatform != MediaPlatform.INSTAGRAM) {
                        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPlatformSelected(MediaPlatform.INSTAGRAM)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                icon = {
                    InstagramBrandIcon(modifier = Modifier.size(22.dp))
                }
            )

            PlatformSegmentButton(
                label = "YouTube",
                isSelected = isYouTube,
                activeTextColor = if (tokens.isDark) Color(0xFFF4F1FF) else tokens.textPrimary,
                inactiveTextColor = if (tokens.isDark) Color(0xFFAAA8BA) else tokens.textSecondary,
                onClick = {
                    if (selectedPlatform != MediaPlatform.YOUTUBE) {
                        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPlatformSelected(MediaPlatform.YOUTUBE)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                icon = {
                    YouTubeBrandIcon(modifier = Modifier.size(width = 24.dp, height = 22.dp))
                }
            )
        }
    }
}

@Composable
private fun PlatformSegmentButton(
    label: String,
    isSelected: Boolean,
    activeTextColor: Color,
    inactiveTextColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "segmentScale_$label"
    )
    val contentColor by animateColorAsState(
        targetValue = if (isSelected) activeTextColor else inactiveTextColor,
        animationSpec = tween(durationMillis = 280),
        label = "segmentColor_$label"
    )

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(22.dp))
            .semantics { selected = isSelected }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            ),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                letterSpacing = (-0.14).sp
            ),
            color = contentColor,
            maxLines = 1
        )
    }
}

@Composable
private fun InstagramBrandIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        val brush = Brush.linearGradient(
            colorStops = arrayOf(
                0f to Color(0xFFFFB800),
                0.48f to Color(0xFFFF3040),
                1f to Color(0xFFC135E8)
            ),
            start = Offset(3f * sx, 21f * sy),
            end = Offset(21f * sx, 3f * sy)
        )
        val stroke = Stroke(
            width = 2.0f * minOf(sx, sy),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
        drawRoundRect(
            brush = brush,
            topLeft = Offset(3f * sx, 3f * sy),
            size = Size(18f * sx, 18f * sy),
            cornerRadius = CornerRadius(5.2f * sx, 5.2f * sy),
            style = stroke
        )
        drawCircle(
            brush = brush,
            radius = 4.1f * minOf(sx, sy),
            center = Offset(12f * sx, 12f * sy),
            style = stroke
        )
        drawCircle(
            color = Color(0xFFE95BBD),
            radius = 1.15f * minOf(sx, sy),
            center = Offset(17.5f * sx, 6.8f * sy)
        )
    }
}

@Composable
private fun YouTubeBrandIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        val bodyPath = Path().apply {
            moveTo(23.5f * sx, 6.2f * sy)
            cubicTo(23.2f * sx, 5.0f * sy, 22.3f * sx, 4.3f * sy, 21.4f * sx, 4.1f * sy)
            cubicTo(19.5f * sx, 3.6f * sy, 12.0f * sx, 3.6f * sy, 12.0f * sx, 3.6f * sy)
            cubicTo(12.0f * sx, 3.6f * sy, 4.5f * sx, 3.6f * sy, 2.6f * sx, 4.1f * sy)
            cubicTo(1.7f * sx, 4.3f * sy, 0.8f * sx, 5.0f * sy, 0.5f * sx, 6.2f * sy)
            cubicTo(0.0f * sx, 8.1f * sy, 0.0f * sx, 12.0f * sy, 0.0f * sx, 12.0f * sy)
            cubicTo(0.0f * sx, 12.0f * sy, 0.0f * sx, 15.9f * sy, 0.5f * sx, 17.8f * sy)
            cubicTo(0.8f * sx, 19.0f * sy, 1.7f * sx, 19.7f * sy, 2.6f * sx, 19.9f * sy)
            cubicTo(4.5f * sx, 20.4f * sy, 12.0f * sx, 20.4f * sy, 12.0f * sx, 20.4f * sy)
            cubicTo(12.0f * sx, 20.4f * sy, 19.5f * sx, 20.4f * sy, 21.4f * sx, 19.9f * sy)
            cubicTo(22.3f * sx, 19.7f * sy, 23.2f * sx, 19.0f * sy, 23.5f * sx, 17.8f * sy)
            cubicTo(24.0f * sx, 15.9f * sy, 24.0f * sx, 12.0f * sy, 24.0f * sx, 12.0f * sy)
            cubicTo(24.0f * sx, 12.0f * sy, 24.0f * sx, 8.1f * sy, 23.5f * sx, 6.2f * sy)
            close()
        }
        drawPath(path = bodyPath, color = Color(0xFFFF0033))

        val playTriangle = Path().apply {
            moveTo(9.6f * sx, 15.5f * sy)
            lineTo(15.9f * sx, 12.0f * sy)
            lineTo(9.6f * sx, 8.5f * sy)
            close()
        }
        drawPath(path = playTriangle, color = Color.White)
    }
}
