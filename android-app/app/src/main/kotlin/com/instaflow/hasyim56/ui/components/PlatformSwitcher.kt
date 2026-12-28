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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    val selectedIndex = when (selectedPlatform) {
        MediaPlatform.INSTAGRAM -> 0
        MediaPlatform.YOUTUBE -> 1
        MediaPlatform.TIKTOK -> 2
        MediaPlatform.FACEBOOK -> 3
    }

    val trackColor = when {
        tokens.isVelorisStyle -> tokens.bgVoid
        tokens.isMintStyle -> tokens.bgElevated
        tokens.isDark -> Color(0xFF202027)
        else -> tokens.bgElevated
    }
    val trackBorder = when {
        tokens.isVelorisStyle -> tokens.borderSubtle
        tokens.isMintStyle -> tokens.borderSubtle
        tokens.isDark -> Color(0x14FFFFFF)
        else -> tokens.borderSubtle
    }
    val indicatorColor = when {
        tokens.isVelorisStyle -> tokens.accentTint
        tokens.isMintStyle -> tokens.accentTint
        tokens.isDark -> Color(0xFF39334E)
        else -> tokens.bgCard
    }
    val indicatorBorder = when {
        tokens.isVelorisStyle -> tokens.accentBorder
        tokens.isMintStyle -> tokens.accentBorderSoft
        tokens.isDark -> Color(0x2EC7B5FF)
        else -> tokens.accent.copy(alpha = 0.30f)
    }
    val outerShape = RoundedCornerShape(
        when {
            tokens.isVelorisStyle -> 14.dp
            tokens.isMintStyle -> 20.dp
            else -> 28.dp
        }
    )
    val pillShape = RoundedCornerShape(
        when {
            tokens.isVelorisStyle -> 10.dp
            tokens.isMintStyle -> 15.dp
            else -> 23.dp
        }
    )
    val activeLabelColor = when {
        tokens.isVelorisStyle -> tokens.accentCream
        tokens.isMintStyle -> tokens.accent
        tokens.isDark -> Color(0xFFF4F1FF)
        else -> tokens.textPrimary
    }
    val inactiveLabelColor = when {
        tokens.isVelorisStyle -> tokens.textSecondary.copy(alpha = 0.85f)
        tokens.isMintStyle -> tokens.textSecondary
        tokens.isDark -> Color(0xFFAAA8BA)
        else -> tokens.textSecondary
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(outerShape)
            .background(trackColor)
            .border(1.dp, trackBorder, outerShape)
            .padding(5.dp)
    ) {
        val segmentWidth = maxWidth / 4
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = tween(durationMillis = 420, easing = SwitcherEasing),
            label = "platformSwitcherOffset"
        )

        // Sliding active pill indicator
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(pillShape)
                .then(
                    if (tokens.isVelorisStyle) {
                        Modifier.background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0x2EE5BE5C), Color(0x14C99A34))
                            )
                        )
                    } else {
                        Modifier.background(indicatorColor)
                    }
                )
                .border(1.dp, indicatorBorder, pillShape)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlatformSegmentButton(
                label = "Instagram",
                isSelected = selectedPlatform == MediaPlatform.INSTAGRAM,
                activeTextColor = activeLabelColor,
                inactiveTextColor = inactiveLabelColor,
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
                    InstagramBrandIcon(modifier = Modifier.size(15.dp))
                }
            )

            PlatformSegmentButton(
                label = "YouTube",
                isSelected = selectedPlatform == MediaPlatform.YOUTUBE,
                activeTextColor = activeLabelColor,
                inactiveTextColor = inactiveLabelColor,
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
                    YouTubeBrandIcon(modifier = Modifier.size(width = 16.dp, height = 14.dp))
                }
            )

            PlatformSegmentButton(
                label = "TikTok",
                isSelected = selectedPlatform == MediaPlatform.TIKTOK,
                activeTextColor = activeLabelColor,
                inactiveTextColor = inactiveLabelColor,
                onClick = {
                    if (selectedPlatform != MediaPlatform.TIKTOK) {
                        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPlatformSelected(MediaPlatform.TIKTOK)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                icon = {
                    TikTokBrandIcon(
                        mainColor = if (tokens.isDark) Color.White else tokens.textPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            )

            PlatformSegmentButton(
                label = "Facebook",
                isSelected = selectedPlatform == MediaPlatform.FACEBOOK,
                activeTextColor = activeLabelColor,
                inactiveTextColor = inactiveLabelColor,
                onClick = {
                    if (selectedPlatform != MediaPlatform.FACEBOOK) {
                        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPlatformSelected(MediaPlatform.FACEBOOK)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                icon = {
                    FacebookBrandIcon(modifier = Modifier.size(15.dp))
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

    val tokens = AppThemeTokens.current
    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(
                RoundedCornerShape(
                    when {
                        tokens.isVelorisStyle -> 10.dp
                        tokens.isMintStyle -> 15.dp
                        else -> 22.dp
                    }
                )
            )
            .semantics { selected = isSelected }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            ),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 11.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                letterSpacing = (-0.2).sp
            ),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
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

/**
 * TikTok glitch note icon modeled directly after tiktok_icon_content_83d51f35.html
 * (viewBox 0 0 512 512, cyan #25F4EE offset (-2.5, 1.5), red #FE2C55 offset (2.5, -1.5)).
 */
@Composable
private fun TikTokBrandIcon(
    mainColor: Color = Color.White,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val sx = size.width / 512f
        val sy = size.height / 512f
        val notePath = Path().apply {
            // Exact translation of SVG path (viewBox 0 0 512 512) from tiktok_icon_content_83d51f35.html
            moveTo(448f * sx, 180.5f * sy)
            relativeCubicTo(-38.7f * sx, 0f, -74.4f * sx, -12.4f * sy, -103.6f * sx, -33.5f * sy)
            relativeLineTo(0f, 165.2f * sy)
            relativeCubicTo(0f, 91.1f * sy, -73.9f * sx, 165f * sy, -165f * sx, 165f * sy)
            // S 14.4 403.3 14.4 312.2 (reflected cp1 = (88.3, 477.2))
            cubicTo(88.3f * sx, 477.2f * sy, 14.4f * sx, 403.3f * sy, 14.4f * sx, 312.2f * sy)
            // s 73.9 -165 165 -165 (reflected cp1 = (14.4, 221.1))
            cubicTo(14.4f * sx, 221.1f * sy, 88.3f * sx, 147.2f * sy, 179.4f * sx, 147.2f * sy)
            relativeCubicTo(9.3f * sx, 0f, 18.4f * sx, 0.8f * sy, 27.3f * sx, 2.3f * sy)
            relativeLineTo(0f, 89.1f * sy)
            relativeCubicTo(-8.4f * sx, -3.3f * sy, -17.6f * sx, -5.1f * sy, -27.3f * sx, -5.1f * sy)
            relativeCubicTo(-43.5f * sx, 0f, -78.7f * sx, 35.2f * sy, -78.7f * sx, 78.7f * sy)
            // s 35.2 78.7 78.7 78.7 (reflected cp1 = (100.7, 355.7))
            cubicTo(100.7f * sx, 355.7f * sy, 135.9f * sx, 390.9f * sy, 179.4f * sx, 390.9f * sy)
            relativeCubicTo(43.5f * sx, 0f, 78.7f * sx, -35.2f * sy, 78.7f * sx, -78.7f * sy)
            lineTo(258.1f * sx, 0f)
            relativeLineTo(86.3f * sx, 0f)
            relativeCubicTo(0f, 9.1f * sy, 0.9f * sx, 18.1f * sy, 2.7f * sx, 26.9f * sy)
            relativeCubicTo(8.6f * sx, 41.9f * sy, 41.7f * sx, 75f * sy, 83.6f * sx, 83.6f * sy)
            relativeCubicTo(5.6f * sx, 1.2f * sy, 11.3f * sx, 1.8f * sy, 17.3f * sx, 2f * sy)
            relativeLineTo(0f, 68f * sy)
            close()
        }
        val dx = 2.5f * (size.width / 65f)
        val dy = 1.5f * (size.height / 65f)
        withTransform({ translate(left = -dx, top = dy) }) {
            drawPath(path = notePath, color = Color(0xFF25F4EE))
        }
        withTransform({ translate(left = dx, top = -dy) }) {
            drawPath(path = notePath, color = Color(0xFFFE2C55))
        }
        drawPath(path = notePath, color = mainColor)
    }
}

/**
 * Facebook brand icon modeled directly after facebook_icon_content_b001103d.html
 * (viewBox 0 0 48 48, fill #0866FF).
 */
@Composable
private fun FacebookBrandIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / 48f
        val sy = size.height / 48f
        val fbPath = Path().apply {
            moveTo(24f * sx, 0f * sy)
            cubicTo(10.745f * sx, 0f * sy, 0f * sx, 10.745f * sy, 0f * sx, 24f * sy)
            relativeCubicTo(0f, 11.977f * sy, 8.777f * sx, 21.903f * sy, 20.25f * sx, 23.704f * sy)
            lineTo(20.25f * sx, 30.938f * sy)
            relativeLineTo(-6.094f * sx, 0f)
            lineTo(14.156f * sx, 24f * sy)
            relativeLineTo(6.094f * sx, 0f)
            relativeLineTo(0f, -5.288f * sy)
            relativeCubicTo(0f, -6.014f * sy, 3.583f * sx, -9.337f * sy, 9.065f * sx, -9.337f * sy)
            relativeCubicTo(2.627f * sx, 0f, 5.375f * sx, 0.469f * sy, 5.375f * sx, 0.469f * sy)
            relativeLineTo(0f, 5.906f * sy)
            relativeLineTo(-3.03f * sx, 0f)
            relativeCubicTo(-2.983f * sx, 0f, -3.91f * sx, 1.851f * sy, -3.91f * sx, 3.75f * sy)
            lineTo(27.75f * sx, 24f * sy)
            relativeLineTo(6.656f * sx, 0f)
            relativeLineTo(-1.064f * sx, 6.938f * sy)
            lineTo(27.75f * sx, 30.938f * sy)
            relativeLineTo(0f, 16.766f * sy)
            cubicTo(39.223f * sx, 45.903f * sy, 48f * sx, 35.977f * sy, 48f * sx, 24f * sy)
            cubicTo(48f * sx, 10.745f * sy, 37.255f * sx, 0f * sy, 24f * sx, 0f * sy)
            close()
        }
        drawPath(path = fbPath, color = Color(0xFF0866FF))
    }
}
