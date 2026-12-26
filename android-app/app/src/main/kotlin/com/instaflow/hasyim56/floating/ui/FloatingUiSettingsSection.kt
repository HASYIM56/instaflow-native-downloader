package com.instaflow.hasyim56.floating.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Settings section for customizing the floating overlay design.
 *
 * Uses the EXACT shared [FloatingUiOverlayRenderer] inside the interactive live preview box so
 * users inspect genuine rendered Compose components (never static mock images) before applying.
 */
@Composable
fun FloatingUiSettingsSection(
    config: FloatingUiConfig,
    appThemeIsDark: Boolean,
    onConfigChanged: (FloatingUiConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = AppThemeTokens.current
    val safeConfig = config.sanitized()
    var sampleState by remember { mutableStateOf(FloatingPreviewSampleState.DOWNLOADING) }
    var dockCollapsed by remember { mutableStateOf(false) }
    val previewIsDark = safeConfig.resolveIsDark(appThemeIsDark)
    val previewModel = remember(sampleState) {
        FloatingUiStateProjector.samplePreview(
            sampleState = sampleState,
            platform = MediaPlatform.INSTAGRAM
        )
    }
    val supportsNativeBlur = remember {
        FloatingUiConfig.supportsCrossWindowBlur(Build.VERSION.SDK_INT)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("floating_ui_customization_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Section header
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Floating UI Design",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary
            )
            Text(
                text = "Choose between the classic overlay and clean glass designs",
                style = MaterialTheme.typography.labelMedium,
                color = tokens.textSecondary
            )
        }

        // Variant selector chips (Legacy preserved untouched)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FloatingUiVariant.entries.forEach { variant ->
                val selected = safeConfig.variant == variant
                val bgColor by animateColorAsState(
                    targetValue = if (selected) tokens.accent else tokens.bgElevated,
                    animationSpec = tween(180),
                    label = "floatingVariantBg_${variant.id}"
                )
                val borderColor by animateColorAsState(
                    targetValue = if (selected) tokens.accent else tokens.borderSubtle,
                    animationSpec = tween(180),
                    label = "floatingVariantBorder_${variant.id}"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(bgColor)
                        .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                        .clickable(role = Role.RadioButton) {
                            dockCollapsed = false
                            onConfigChanged(safeConfig.copy(variant = variant))
                        }
                        .padding(horizontal = 8.dp, vertical = 10.dp)
                        .testTag("floating_ui_variant_${variant.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = variant.shortLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) tokens.onAccent else tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Text(
            text = safeConfig.variant.description,
            style = MaterialTheme.typography.labelSmall,
            color = tokens.textTertiary
        )

        // Interactive live preview stage powered by real Compose renderers
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .border(1.dp, tokens.borderMedium, RoundedCornerShape(22.dp))
                .testTag("floating_ui_preview_container")
        ) {
            PreviewBackdropCanvas(
                isDark = previewIsDark,
                modifier = Modifier.matchParentSize()
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (safeConfig.variant == FloatingUiVariant.GLASS_DOCK) 0.dp else 12.dp,
                        vertical = 12.dp
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                FloatingUiOverlayRenderer(
                    config = safeConfig,
                    model = previewModel,
                    appThemeIsDark = appThemeIsDark,
                    isCollapsed = dockCollapsed && safeConfig.variant == FloatingUiVariant.GLASS_DOCK,
                    onToggleCollapse = if (safeConfig.variant == FloatingUiVariant.GLASS_DOCK) {
                        { dockCollapsed = !dockCollapsed }
                    } else {
                        null
                    },
                    onPrimaryAction = {
                        sampleState = when (sampleState) {
                            FloatingPreviewSampleState.IDLE -> FloatingPreviewSampleState.READY
                            FloatingPreviewSampleState.READY -> FloatingPreviewSampleState.DOWNLOADING
                            FloatingPreviewSampleState.DOWNLOADING -> FloatingPreviewSampleState.COMPLETED
                            FloatingPreviewSampleState.COMPLETED -> FloatingPreviewSampleState.DOWNLOADING
                        }
                    },
                    onSecondaryAction = {}
                )
            }
        }

        // Interactive preview state switcher + Glass Dock collapse toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FloatingPreviewSampleState.entries.forEach { stateOption ->
                val selected = sampleState == stateOption
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) tokens.bgPill else Color.Transparent)
                        .border(
                            1.dp,
                            if (selected) tokens.borderStrong else tokens.borderSubtle,
                            CircleShape
                        )
                        .clickable(role = Role.Button) { sampleState = stateOption }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("floating_ui_preview_state_${stateOption.name.lowercase(Locale.US)}")
                ) {
                    Text(
                        text = stateOption.label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) tokens.textPrimary else tokens.textSecondary,
                        maxLines = 1
                    )
                }
            }
            if (safeConfig.variant == FloatingUiVariant.GLASS_DOCK) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tokens.bgElevated)
                        .border(1.dp, tokens.borderMedium, CircleShape)
                        .clickable(role = Role.Button) { dockCollapsed = !dockCollapsed }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("floating_ui_preview_toggle_collapse")
                ) {
                    Text(
                        text = if (dockCollapsed) "Expand Dock" else "Collapse Pill",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                        maxLines = 1
                    )
                }
            }
        }

        // Surface style & glass sliders (apply cleanly to Island & Glass Dock)
        val glassEnabled = safeConfig.variant != FloatingUiVariant.LEGACY
        if (glassEnabled) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Surface Style",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FloatingUiSurfaceStyle.entries.forEach { style ->
                        val selected = safeConfig.surfaceStyle == style
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(if (selected) tokens.accent else tokens.bgElevated)
                                .border(
                                    1.dp,
                                    if (selected) tokens.accent else tokens.borderSubtle,
                                    CircleShape
                                )
                                .clickable(role = Role.RadioButton) {
                                    onConfigChanged(safeConfig.copy(surfaceStyle = style))
                                }
                                .padding(vertical = 8.dp)
                                .testTag("floating_ui_surface_${style.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = style.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) tokens.onAccent else tokens.textSecondary
                            )
                        }
                    }
                }
            }

            // Transparency slider
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Surface Opacity",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "${safeConfig.effectiveOpacityPercent()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary
                    )
                }
                Slider(
                    value = safeConfig.opacity,
                    onValueChange = { next ->
                        onConfigChanged(safeConfig.copy(opacity = next).sanitized())
                    },
                    valueRange = FloatingUiConfig.MIN_OPACITY..FloatingUiConfig.MAX_OPACITY,
                    colors = SliderDefaults.colors(
                        thumbColor = tokens.accent,
                        activeTrackColor = tokens.accent,
                        inactiveTrackColor = tokens.bgPill
                    ),
                    modifier = Modifier.testTag("floating_ui_opacity_slider")
                )
            }

            // Blur slider
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Glass Blur Intensity",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "${safeConfig.blurRadiusDp} dp",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary
                    )
                }
                Slider(
                    value = safeConfig.blurRadiusDp.toFloat(),
                    onValueChange = { next ->
                        onConfigChanged(safeConfig.copy(blurRadiusDp = next.roundToInt()).sanitized())
                    },
                    valueRange = FloatingUiConfig.MIN_BLUR_DP.toFloat()..FloatingUiConfig.MAX_BLUR_DP.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = tokens.accent,
                        activeTrackColor = tokens.accent,
                        inactiveTrackColor = tokens.bgPill
                    ),
                    modifier = Modifier.testTag("floating_ui_blur_slider")
                )
                Text(
                    text = if (supportsNativeBlur) {
                        "Glass blur is isolated strictly to the floating container on Android 12+ (never blurs the full screen)."
                    } else {
                        "Hardware blur requires Android 12+; layered translucent frosted glass is used on this device."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary
                )
            }
        } else {
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Legacy mode preserves the original floating window layout with full inline URL input and format list.",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textTertiary
            )
        }
    }
}

@Composable
private fun PreviewBackdropCanvas(
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val colors = if (isDark) {
            listOf(Color(0xFF262629), Color(0xFF101012), Color(0xFF060607))
        } else {
            listOf(Color(0xFFFFFFFF), Color(0xFFECECF1), Color(0xFFDFE0E8))
        }
        drawRect(
            brush = Brush.verticalGradient(colors = colors),
            size = size
        )
        // Subtle ambient orbs so translucency & opacity slider changes are immediately perceptible
        drawCircle(
            color = if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFF2B2B33).copy(alpha = 0.09f),
            radius = size.minDimension * 0.42f,
            center = Offset(size.width * 0.18f, size.height * 0.25f)
        )
        drawCircle(
            color = if (isDark) Color.White.copy(alpha = 0.06f) else Color(0xFF2B2B33).copy(alpha = 0.07f),
            radius = size.minDimension * 0.36f,
            center = Offset(size.width * 0.84f, size.height * 0.72f)
        )
    }
}
