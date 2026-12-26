package com.instaflow.hasyim56.floating.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import android.os.Build
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.util.Locale

private val IslandEase = CubicBezierEasing(0.20f, 0.80f, 0.20f, 1.0f)
private val DockEase = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

/**
 * Unified dispatcher rendering the selected [FloatingUiVariant].
 *
 * Used identically inside both the live `WindowManager` `ComposeView` overlay and the
 * Settings interactive preview so visual output is guaranteed 1:1.
 *
 * Adding future variants only requires adding a branch here without altering existing renderers.
 */
@Composable
fun FloatingUiOverlayRenderer(
    config: FloatingUiConfig,
    model: FloatingUiRenderModel,
    appThemeIsDark: Boolean,
    modifier: Modifier = Modifier,
    isCollapsed: Boolean = false,
    onToggleCollapse: (() -> Unit)? = null,
    onPrimaryAction: (() -> Unit)? = null,
    onSecondaryAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    onOpenApp: (() -> Unit)? = null
) {
    val safeConfig = config.sanitized()
    val palette = FloatingGlassPalette.resolve(safeConfig, appThemeIsDark)
    when (safeConfig.variant) {
        FloatingUiVariant.LEGACY -> FloatingLegacyPreviewCard(
            model = model,
            palette = palette,
            onPrimaryAction = onPrimaryAction,
            onSecondaryAction = onSecondaryAction,
            onDismiss = onDismiss,
            onOpenApp = onOpenApp,
            modifier = modifier
        )

        FloatingUiVariant.ISLAND -> FloatingIslandRenderer(
            model = model,
            palette = palette,
            onPrimaryAction = onPrimaryAction,
            onSecondaryAction = onSecondaryAction,
            modifier = modifier
        )

        FloatingUiVariant.GLASS_DOCK -> FloatingGlassDockRenderer(
            model = model,
            palette = palette,
            isCollapsed = isCollapsed,
            onToggleCollapse = onToggleCollapse,
            onPrimaryAction = onPrimaryAction,
            onSecondaryAction = onSecondaryAction,
            modifier = modifier
        )
    }
}

/**
 * Ref 1 — "Media Download Island" (`instaflow_floating_ui1_de48f75e.html`).
 *
 * Rounded top-centered floating card (`max-width: 350dp`, `23dp` radius) with subtle hairline
 * border, top specular reflection, concentric geometric thumbnail, quality chips, 3x2 specs grid,
 * progress card with 4dp bar & glow, and quiet footer.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FloatingIslandRenderer(
    model: FloatingUiRenderModel,
    palette: FloatingGlassTokens,
    modifier: Modifier = Modifier,
    onPrimaryAction: (() -> Unit)? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    val cardShape = RoundedCornerShape(23.dp)
    val pulseAlpha = rememberPulseAlpha(enabled = model.isLivePulsing)
    val showActions = (onPrimaryAction != null && !model.primaryActionLabel.isNullOrBlank()) ||
        (onSecondaryAction != null && !model.secondaryActionLabel.isNullOrBlank())

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("floating_renderer_island"),
        contentAlignment = Alignment.TopCenter
    ) {
        val compact = maxWidth < 370.dp
        val narrow = maxWidth < 310.dp
        val outerPad = if (compact) 10.dp else 13.dp
        val mediaPad = if (compact) 9.dp else 12.dp
        val thumbW = if (compact) 67.dp else 77.dp
        val thumbH = if (compact) 79.dp else 86.dp
        val columns = if (narrow) 2 else 3

        Box(
            modifier = Modifier
                .widthIn(max = 350.dp)
                .fillMaxWidth()
                .shadow(
                    elevation = 24.dp,
                    shape = cardShape,
                    ambientColor = palette.shadowAmbient,
                    spotColor = palette.shadowSpot
                )
                .graphicsLayer {
                    shape = cardShape
                    clip = true
                }
                .border(1.dp, palette.borderHairline, cardShape)
        ) {
            // Isolated container-only glassmorphism & optional API 31+ RenderEffect backdrop
            GlassContainerBackdrop(
                baseFill = palette.surfaceFill,
                palette = palette,
                shape = cardShape,
                modifier = Modifier.matchParentSize()
            )

            // Top horizontal gradient specular highlight (70% width)
            TopSpecularHighlight(
                color = palette.specularTopHighlight,
                widthFraction = 0.70f,
                modifier = Modifier.align(Alignment.TopCenter)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(outerPad)
            ) {
                // Header / Brand identity
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 1.dp, end = 1.dp, top = 1.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(29.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.chipFill)
                                .border(1.dp, palette.borderHairline, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            DownloadArrowIcon(
                                color = palette.textPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "InstaFlow Downloader",
                                color = palette.textPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.2).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "MEDIA DOWNLOAD ENGINE",
                                color = palette.textMuted,
                                fontSize = 8.sp,
                                letterSpacing = 1.sp,
                                maxLines = 1
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    StatusBadgePill(
                        text = model.statusBadge,
                        palette = palette,
                        pulseAlpha = pulseAlpha,
                        showGlow = false,
                        isSuccess = model.isSuccess,
                        isError = model.isError
                    )
                }

                // Media preview section
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(17.dp))
                        .background(palette.nestedCardFill)
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(17.dp))
                        .padding(mediaPad),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MediaThumbnailTile(
                        thumbnailUrl = model.thumbnailUrl,
                        durationBadge = model.durationBadge,
                        originDomain = model.originDomain,
                        palette = palette,
                        width = thumbW,
                        height = thumbH,
                        cornerRadius = 12.dp
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MediaFrameGlyph(
                                color = palette.textSecondary,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = model.mediaTypeLabel,
                                color = palette.textSecondary,
                                fontSize = 8.sp,
                                letterSpacing = 1.sp,
                                maxLines = 1
                            )
                        }
                        Text(
                            text = model.title,
                            color = palette.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.3).sp,
                            lineHeight = 16.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = model.subtitle,
                            color = palette.textSecondary,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(1.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .background(palette.accentDot, CircleShape)
                            )
                            Text(
                                text = model.originDomain,
                                color = palette.textSecondary,
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Quality chips
                if (model.qualityChips.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        model.qualityChips.forEach { chip ->
                            QualityChipTile(text = chip, palette = palette)
                        }
                    }
                }

                // Hairline divider
                Spacer(Modifier.height(13.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(palette.borderSubtle)
                )
                Spacer(Modifier.height(13.dp))

                // Technical metadata specs grid
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 11.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "MEDIA SPECIFICATIONS",
                        color = palette.textSecondary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        text = "STREAM INFO",
                        color = palette.textMuted,
                        fontSize = 8.sp
                    )
                }

                SpecsGrid(
                    specs = model.specs,
                    columns = columns,
                    palette = palette,
                    gap = if (compact) 5.dp else 7.dp,
                    compact = compact
                )

                // Progress card
                if (model.showProgressSection) {
                    Spacer(Modifier.height(13.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(palette.borderSubtle)
                    )
                    Spacer(Modifier.height(13.dp))
                    GlassProgressCard(
                        model = model,
                        palette = palette,
                        trackHeight = 4.dp,
                        cornerRadius = 14.dp
                    )
                }

                if (showActions) {
                    Spacer(Modifier.height(10.dp))
                    SubtleActionRow(
                        primaryLabel = if (onPrimaryAction != null) model.primaryActionLabel else null,
                        secondaryLabel = if (onSecondaryAction != null) model.secondaryActionLabel else null,
                        palette = palette,
                        onPrimaryAction = onPrimaryAction,
                        onSecondaryAction = onSecondaryAction
                    )
                }

                // Quiet footer
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 2.dp, end = 2.dp, top = 11.dp, bottom = 1.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        DownloadArrowIcon(
                            color = palette.textMuted,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = model.footerDestination,
                            color = palette.textMuted,
                            fontSize = 8.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = model.footerCode,
                        color = palette.textMuted.copy(alpha = 0.78f),
                        fontSize = 8.sp,
                        letterSpacing = 0.4.sp
                    )
                }
            }
        }
    }
}

/**
 * Ref 2 — "InstaFlow Glass Dock" (`instaflow_ui_floating2_efe11a14.html`).
 *
 * Full-width edge-attached top dock (`0 0 30dp 30dp` bottom radius, border-top omitted) with:
 * - top reflection highlight
 * - circular `—` hide button animating upward into a centered top-edge mini pill
 * - centered bottom bulge tab (`185dp x 36dp`) displaying mini progress line + `DOWNLOAD ACTIVE`
 * - tap mini pill to expand back smoothly
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FloatingGlassDockRenderer(
    model: FloatingUiRenderModel,
    palette: FloatingGlassTokens,
    modifier: Modifier = Modifier,
    isCollapsed: Boolean = false,
    onToggleCollapse: (() -> Unit)? = null,
    onPrimaryAction: (() -> Unit)? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    val pulseAlpha = rememberPulseAlpha(enabled = model.isLivePulsing || model.isActiveDownload)
    val animatedProgress by animateFloatAsState(
        targetValue = (model.progressPercent.coerceIn(0, 100) / 100f),
        animationSpec = tween(durationMillis = 550, easing = DockEase),
        label = "glassDockProgress"
    )
    val indeterminateOffset = rememberIndeterminateOffset(enabled = model.isIndeterminate)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("floating_renderer_glass_dock"),
        contentAlignment = Alignment.TopCenter
    ) {
        val compact = maxWidth < 360.dp
        val narrow = maxWidth < 290.dp
        val hPad = if (compact) 12.dp else 17.dp
        val thumbW = if (compact) 58.dp else 66.dp
        val thumbH = if (compact) 68.dp else 72.dp
        val columns = if (narrow) 2 else 3
        val showActions = (onPrimaryAction != null && !model.primaryActionLabel.isNullOrBlank()) ||
            (onSecondaryAction != null && !model.secondaryActionLabel.isNullOrBlank())

        AnimatedContent(
            targetState = isCollapsed,
            transitionSpec = {
                if (targetState) {
                    (fadeIn(tween(260, easing = DockEase)) +
                        slideInVertically(tween(340, easing = DockEase)) { -it / 2 } +
                        scaleIn(tween(320, easing = DockEase), initialScale = 0.88f)) togetherWith
                        (fadeOut(tween(220, easing = FastOutSlowInEasing)) +
                            slideOutVertically(tween(320, easing = DockEase)) { -it / 3 } +
                            scaleOut(tween(280, easing = DockEase), targetScale = 0.94f))
                } else {
                    (fadeIn(tween(280, easing = DockEase)) +
                        slideInVertically(tween(380, easing = DockEase)) { -it / 3 } +
                        scaleIn(tween(340, easing = DockEase), initialScale = 0.95f)) togetherWith
                        (fadeOut(tween(200, easing = FastOutSlowInEasing)) +
                            slideOutVertically(tween(260, easing = DockEase)) { -it / 2 } +
                            scaleOut(tween(260, easing = DockEase), targetScale = 0.86f))
                }
            },
            label = "glassDockCollapseTransition"
        ) { collapsed ->
            if (collapsed) {
                GlassDockMiniPill(
                    caption = model.bulgeCaption,
                    palette = palette,
                    pulseAlpha = pulseAlpha,
                    progressFraction = animatedProgress,
                    isIndeterminate = model.isIndeterminate,
                    indeterminateOffset = indeterminateOffset,
                    onClick = { onToggleCollapse?.invoke() }
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val bulgeInteractionSource = remember { MutableInteractionSource() }
                    val dockShape = RoundedCornerShape(
                        topStart = 0.dp,
                        topEnd = 0.dp,
                        bottomStart = 30.dp,
                        bottomEnd = 30.dp
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(
                                elevation = 22.dp,
                                shape = dockShape,
                                ambientColor = palette.shadowAmbient,
                                spotColor = palette.shadowSpot
                            )
                            .graphicsLayer {
                                shape = dockShape
                                clip = true
                            }
                            .drawNoTopRoundedBorder(
                                color = palette.borderHairline,
                                strokeWidth = 1.dp,
                                bottomRadius = 30.dp
                            )
                    ) {
                        // Isolated container-only glassmorphism & optional API 31+ RenderEffect backdrop
                        GlassContainerBackdrop(
                            baseFill = palette.surfaceFill,
                            palette = palette,
                            shape = dockShape,
                            modifier = Modifier.matchParentSize()
                        )

                        // Top reflection hairline (64% width)
                        TopSpecularHighlight(
                            color = palette.specularTopHighlight,
                            widthFraction = 0.64f,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = hPad,
                                    end = hPad,
                                    top = 13.dp,
                                    bottom = 18.dp
                                )
                        ) {
                            // Header with divider
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 13.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(37.dp)
                                            .clip(RoundedCornerShape(13.dp))
                                            .background(palette.chipFill)
                                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(13.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        DownloadArrowIcon(
                                            color = palette.textPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = "InstaFlow Downloader",
                                            color = palette.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = (-0.3).sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "MEDIA DOWNLOAD ENGINE",
                                            color = palette.textMuted,
                                            fontSize = 8.sp,
                                            letterSpacing = 1.sp,
                                            maxLines = 1
                                        )
                                    }
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StatusBadgePill(
                                        text = model.statusBadge,
                                        palette = palette,
                                        pulseAlpha = pulseAlpha,
                                        showGlow = true,
                                        isSuccess = model.isSuccess,
                                        isError = model.isError
                                    )
                                    if (onToggleCollapse != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(29.dp)
                                                .clip(CircleShape)
                                                .background(palette.chipFill)
                                                .border(1.dp, palette.borderSubtle, CircleShape)
                                                .clickable(
                                                    role = Role.Button,
                                                    onClick = onToggleCollapse
                                                )
                                                .semantics { contentDescription = "Hide download panel" }
                                                .testTag("glass_dock_hide_button"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            MinusLineIcon(
                                                color = palette.textSecondary,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(palette.borderSubtle)
                            )

                            // Media info row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MediaThumbnailTile(
                                    thumbnailUrl = model.thumbnailUrl,
                                    durationBadge = model.durationBadge,
                                    originDomain = model.originDomain,
                                    palette = palette,
                                    width = thumbW,
                                    height = thumbH,
                                    cornerRadius = 13.dp,
                                    showBorder = true
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = model.mediaTypeLabel,
                                        color = palette.textSecondary,
                                        fontSize = 8.sp,
                                        letterSpacing = 1.sp,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = model.title,
                                        color = palette.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = model.subtitle,
                                        color = palette.textSecondary,
                                        fontSize = 9.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(1.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .background(palette.accentDot, CircleShape)
                                        )
                                        Text(
                                            text = model.originDomain,
                                            color = palette.textSecondary,
                                            fontSize = 9.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // Quality band with hairline dividers
                            if (model.qualityChips.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(palette.borderSubtle)
                                )
                                FlowRow(
                                    modifier = Modifier.padding(vertical = 11.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    model.qualityChips.forEach { chip ->
                                        QualityChipTile(text = chip, palette = palette)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(palette.borderSubtle)
                                )
                            }

                            // Metadata header + grid
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 13.dp, bottom = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "MEDIA SPECIFICATIONS",
                                    color = palette.textPrimary,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                )
                                Text(
                                    text = "STREAM INFO",
                                    color = palette.textMuted,
                                    fontSize = 8.sp
                                )
                            }

                            SpecsGrid(
                                specs = model.specs,
                                columns = columns,
                                palette = palette,
                                gap = if (compact) 4.dp else 6.dp,
                                compact = compact
                            )

                            // Progress card
                            if (model.showProgressSection) {
                                Spacer(Modifier.height(12.dp))
                                GlassProgressCard(
                                    model = model,
                                    palette = palette,
                                    trackHeight = 3.dp,
                                    cornerRadius = 12.dp
                                )
                            }

                            if (showActions) {
                                Spacer(Modifier.height(10.dp))
                                SubtleActionRow(
                                    primaryLabel = if (onPrimaryAction != null) model.primaryActionLabel else null,
                                    secondaryLabel = if (onSecondaryAction != null) model.secondaryActionLabel else null,
                                    palette = palette,
                                    onPrimaryAction = onPrimaryAction,
                                    onSecondaryAction = onSecondaryAction
                                )
                            }

                            // Footer
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "↓  ${model.footerDestination}",
                                    color = palette.textMuted,
                                    fontSize = 8.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = model.footerCode,
                                    color = palette.textSecondary,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    // Bottom bulge tab (`185dp x 36dp`, rounded bottom 100dp)
                    val bulgeShape = RoundedCornerShape(
                        topStart = 0.dp,
                        topEnd = 0.dp,
                        bottomStart = 100.dp,
                        bottomEnd = 100.dp
                    )
                    Box(
                        modifier = Modifier
                            .width(185.dp)
                            .height(36.dp)
                            .shadow(
                                elevation = 12.dp,
                                shape = bulgeShape,
                                ambientColor = palette.shadowAmbient,
                                spotColor = palette.shadowSpot
                            )
                            .graphicsLayer {
                                shape = bulgeShape
                                clip = true
                            }
                            .drawNoTopRoundedBorder(
                                color = palette.borderHairline,
                                strokeWidth = 1.dp,
                                bottomRadius = 18.dp
                            )
                            .then(
                                if (onToggleCollapse != null) {
                                    Modifier.clickable(
                                        interactionSource = bulgeInteractionSource,
                                        indication = null,
                                        role = Role.Button,
                                        onClick = onToggleCollapse
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .semantics { contentDescription = model.bulgeCaption }
                    ) {
                        GlassContainerBackdrop(
                            baseFill = palette.bulgeFill,
                            palette = palette,
                            shape = bulgeShape,
                            modifier = Modifier.matchParentSize()
                        )
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            MiniProgressLine(
                                width = 32.dp,
                                height = 3.dp,
                                fraction = animatedProgress,
                                isIndeterminate = model.isIndeterminate,
                                indeterminateOffset = indeterminateOffset,
                                palette = palette
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = model.bulgeCaption,
                                color = palette.textSecondary,
                                fontSize = 7.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.4.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassDockMiniPill(
    caption: String,
    palette: FloatingGlassTokens,
    pulseAlpha: Float,
    progressFraction: Float,
    isIndeterminate: Boolean,
    indeterminateOffset: Float,
    onClick: () -> Unit
) {
    val pillShape = RoundedCornerShape(
        topStart = 0.dp,
        topEnd = 0.dp,
        bottomStart = 24.dp,
        bottomEnd = 24.dp
    )
    Box(
        modifier = Modifier
            .width(190.dp)
            .height(39.dp)
            .shadow(
                elevation = 16.dp,
                shape = pillShape,
                ambientColor = palette.shadowAmbient,
                spotColor = palette.shadowSpot
            )
            .graphicsLayer {
                shape = pillShape
                clip = true
            }
            .drawNoTopRoundedBorder(
                color = palette.borderHairline,
                strokeWidth = 1.dp,
                bottomRadius = 24.dp
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Show download details" }
            .testTag("glass_dock_mini_pill")
    ) {
        GlassContainerBackdrop(
            baseFill = palette.miniPillFill,
            palette = palette,
            shape = pillShape,
            modifier = Modifier.matchParentSize()
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .alpha(pulseAlpha)
                    .background(palette.accentDot, CircleShape)
            )
            Text(
                text = caption,
                color = palette.textPrimary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.3.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            MiniProgressLine(
                width = 24.dp,
                height = 2.dp,
                fraction = progressFraction,
                isIndeterminate = isIndeterminate,
                indeterminateOffset = indeterminateOffset,
                palette = palette
            )
        }
    }
}

/**
 * Faithful Compose mirror of `res/layout/view_floating_popup.xml` used strictly for the
 * interactive Settings preview when [FloatingUiVariant.LEGACY] is selected.
 *
 * The live legacy floating overlay continues to inflate the untouched XML layout directly.
 */
@Composable
fun FloatingLegacyPreviewCard(
    model: FloatingUiRenderModel,
    palette: FloatingGlassTokens,
    modifier: Modifier = Modifier,
    onPrimaryAction: (() -> Unit)? = null,
    onSecondaryAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    onOpenApp: (() -> Unit)? = null
) {
    val cardShape = RoundedCornerShape(24.dp)
    val bgCard = if (palette.isDark) Color(0xFF1A1A1D) else Color(0xFFF6F6F8)
    val bgElevated = if (palette.isDark) Color(0xFF232327) else Color(0xFFECECF0)
    val bgPill = if (palette.isDark) Color(0xFF2D2D32) else Color(0xFFE0E0E6)
    val accent = if (palette.isDark) Color(0xFFFFFFFF) else Color(0xFF111114)
    val onAccent = if (palette.isDark) Color(0xFF111114) else Color(0xFFFFFFFF)
    val border = if (palette.isDark) Color(0x33FFFFFF) else Color(0x26000000)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("floating_renderer_legacy")
            .shadow(14.dp, cardShape, ambientColor = palette.shadowAmbient, spotColor = palette.shadowSpot)
            .clip(cardShape)
            .background(bgCard, cardShape)
            .border(1.dp, border, cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Legacy header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "INSTAFLOW",
                color = palette.textPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                modifier = Modifier
                    .background(bgPill, CircleShape)
                    .border(1.dp, border, CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            )
            Text(
                text = model.statusBadge.lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) },
                color = palette.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "▲",
                color = palette.textSecondary,
                fontSize = 10.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Text(
                text = "✕",
                color = palette.textSecondary,
                fontSize = 11.sp,
                modifier = Modifier
                    .then(
                        if (onDismiss != null) Modifier.clickable(onClick = onDismiss) else Modifier
                    )
                    .padding(horizontal = 4.dp)
            )
        }

        // Legacy URL input row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(bgElevated, CircleShape)
                .border(1.dp, border, CircleShape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "https://${model.originDomain}/...",
                color = palette.textMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Paste",
                color = palette.textPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(bgPill, CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            )
            Text(
                text = "Inspect",
                color = onAccent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(accent, CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            )
        }

        // Legacy media card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(bgElevated, RoundedCornerShape(16.dp))
                .border(1.dp, border, RoundedCornerShape(16.dp))
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MediaThumbnailTile(
                thumbnailUrl = model.thumbnailUrl,
                durationBadge = model.durationBadge,
                originDomain = model.originDomain,
                palette = palette,
                width = 58.dp,
                height = 58.dp,
                cornerRadius = 12.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = model.title,
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = model.subtitle,
                    color = palette.textSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = model.footerDestination,
                    color = palette.textMuted,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1
                )
            }
        }

        if (model.showProgressSection) {
            LinearGlassProgressBar(
                percent = model.progressPercent,
                isIndeterminate = model.isIndeterminate,
                palette = palette,
                height = 6.dp
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    text = if (model.progressDetail.isNotBlank()) {
                        "${model.progressPercent}% · ${model.progressDetail}"
                    } else {
                        "${model.progressPercent}%"
                    },
                    color = palette.textSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // Legacy button bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(accent)
                    .then(if (onPrimaryAction != null) Modifier.clickable(onClick = onPrimaryAction) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = model.primaryActionLabel ?: "Download",
                    color = onAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(bgPill)
                    .border(1.dp, border, CircleShape)
                    .then(
                        (onOpenApp ?: onSecondaryAction)?.let { action ->
                            Modifier.clickable(onClick = action)
                        } ?: Modifier
                    )
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Open App",
                    color = palette.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            Text(
                text = "Dismiss",
                color = palette.textSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .then(if (onDismiss != null) Modifier.clickable(onClick = onDismiss) else Modifier)
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun StatusBadgePill(
    text: String,
    palette: FloatingGlassTokens,
    pulseAlpha: Float,
    showGlow: Boolean,
    isSuccess: Boolean,
    isError: Boolean
) {
    val dotColor = when {
        isError -> palette.statusError
        isSuccess -> palette.statusSuccess
        else -> palette.accentDot
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(palette.chipFill)
            .border(1.dp, palette.borderHairline, CircleShape)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(if (showGlow) 8.dp else 5.dp),
            contentAlignment = Alignment.Center
        ) {
            if (showGlow) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .alpha(pulseAlpha * 0.35f)
                        .background(dotColor, CircleShape)
                )
            }
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .alpha(pulseAlpha)
                    .background(dotColor, CircleShape)
            )
        }
        Text(
            text = text,
            color = palette.textPrimary,
            fontSize = 8.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.5.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun MediaThumbnailTile(
    thumbnailUrl: String?,
    durationBadge: String,
    originDomain: String,
    palette: FloatingGlassTokens,
    width: Dp,
    height: Dp,
    cornerRadius: Dp,
    showBorder: Boolean = false
) {
    val shape = RoundedCornerShape(cornerRadius)
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        palette.thumbnailGradientTop,
                        palette.thumbnailGradientMid,
                        palette.thumbnailGradientBottom
                    )
                )
            )
            .then(
                if (showBorder) Modifier.border(1.dp, palette.borderHairline, shape) else Modifier
            )
    ) {
        // Concentric decorative rings echoing both reference designs
        Canvas(modifier = Modifier.fillMaxSize()) {
            val ringColor = Color.White.copy(alpha = if (palette.isDark) 0.15f else 0.30f)
            val ringColorSoft = Color.White.copy(alpha = if (palette.isDark) 0.09f else 0.18f)
            drawCircle(
                color = ringColor,
                radius = 50.dp.toPx(),
                center = Offset(-12.dp.toPx(), -10.dp.toPx()),
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(
                color = ringColorSoft,
                radius = 40.dp.toPx(),
                center = Offset(size.width + 6.dp.toPx(), size.height + 10.dp.toPx()),
                style = Stroke(width = 1.dp.toPx())
            )
        }

        if (!thumbnailUrl.isNullOrBlank()) {
            val referer = when {
                originDomain.contains("tiktok", ignoreCase = true) -> "https://www.tiktok.com/"
                originDomain.contains("facebook", ignoreCase = true) -> "https://www.facebook.com/"
                originDomain.contains("youtube", ignoreCase = true) -> "https://www.youtube.com/"
                else -> "https://www.instagram.com/"
            }
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(thumbnailUrl)
                    .setHeader("Referer", referer)
                    .crossfade(true)
                    .build(),
                contentDescription = "Media thumbnail",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Centered frosted play ring
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(29.dp)
                    .clip(CircleShape)
                    .background(palette.playRingFill)
                    .border(1.dp, palette.playRingBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                PlayTriangleIcon(
                    color = if (palette.isDark) Color.White else Color(0xFF111114),
                    modifier = Modifier
                        .size(11.dp)
                        .padding(start = 1.dp)
                )
            }
        }

        if (durationBadge.isNotBlank()) {
            Text(
                text = durationBadge,
                color = Color.White,
                fontSize = 8.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .background(palette.badgeScrim, RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun QualityChipTile(text: String, palette: FloatingGlassTokens) {
    Text(
        text = text,
        color = palette.textPrimary,
        fontSize = 9.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(palette.chipFill)
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    )
}

@Composable
private fun SpecsGrid(
    specs: List<FloatingSpecItem>,
    columns: Int,
    palette: FloatingGlassTokens,
    gap: Dp,
    compact: Boolean
) {
    val rows = remember(specs, columns) { specs.chunked(columns.coerceAtLeast(1)) }
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                rowItems.forEach { item ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.nestedCardFill)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                            .padding(
                                horizontal = if (compact) 6.dp else 8.dp,
                                vertical = if (compact) 7.dp else 9.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = item.label.uppercase(Locale.US),
                            color = palette.textMuted,
                            fontSize = 7.5.sp,
                            letterSpacing = 0.4.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = item.value,
                                color = palette.textPrimary,
                                fontSize = if (compact) 9.sp else 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (item.unit.isNotBlank()) {
                                Text(
                                    text = item.unit,
                                    color = palette.textMuted,
                                    fontSize = 7.5.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                repeat((columns - rowItems.size).coerceAtLeast(0)) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun GlassProgressCard(
    model: FloatingUiRenderModel,
    palette: FloatingGlassTokens,
    trackHeight: Dp,
    cornerRadius: Dp
) {
    val shape = RoundedCornerShape(cornerRadius)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.nestedCardFill)
            .border(1.dp, palette.borderSubtle, shape)
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = model.progressLabel,
                color = palette.textPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (model.isIndeterminate) "..." else "${model.progressPercent.coerceIn(0, 100)}%",
                color = palette.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp
            )
        }
        Spacer(Modifier.height(10.dp))
        LinearGlassProgressBar(
            percent = model.progressPercent,
            isIndeterminate = model.isIndeterminate,
            palette = palette,
            height = trackHeight
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = model.progressDetail,
                color = palette.textMuted,
                fontSize = 8.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (model.progressSpeed.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = model.progressSpeed,
                    color = palette.textSecondary,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun LinearGlassProgressBar(
    percent: Int,
    isIndeterminate: Boolean,
    palette: FloatingGlassTokens,
    height: Dp
) {
    val animatedFraction by animateFloatAsState(
        targetValue = percent.coerceIn(0, 100) / 100f,
        animationSpec = tween(durationMillis = 650, easing = IslandEase),
        label = "glassBarFraction"
    )
    val indeterminateOffset = rememberIndeterminateOffset(enabled = isIndeterminate)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(color = palette.progressTrack, cornerRadius = radius)
        if (isIndeterminate) {
            val barW = size.width * 0.36f
            val startX = -barW + (size.width + barW) * indeterminateOffset
            drawRoundRect(
                color = palette.progressBar,
                topLeft = Offset(startX, 0f),
                size = Size(barW, size.height),
                cornerRadius = radius
            )
        } else {
            val fillW = size.width * animatedFraction
            if (fillW > 0f) {
                drawRoundRect(
                    color = palette.progressGlow,
                    topLeft = Offset(0f, 0f),
                    size = Size(fillW, size.height),
                    cornerRadius = radius
                )
                drawRoundRect(
                    color = palette.progressBar,
                    topLeft = Offset(0f, 0f),
                    size = Size(fillW, size.height),
                    cornerRadius = radius
                )
            }
        }
    }
}

@Composable
private fun MiniProgressLine(
    width: Dp,
    height: Dp,
    fraction: Float,
    isIndeterminate: Boolean,
    indeterminateOffset: Float,
    palette: FloatingGlassTokens
) {
    Canvas(
        modifier = Modifier
            .size(width = width, height = height)
            .clip(CircleShape)
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = palette.progressTrack,
            cornerRadius = radius
        )
        if (isIndeterminate) {
            val segW = size.width * 0.42f
            val x = -segW + (size.width + segW) * indeterminateOffset
            drawRoundRect(
                color = palette.progressBar,
                topLeft = Offset(x, 0f),
                size = Size(segW, size.height),
                cornerRadius = radius
            )
        } else if (fraction > 0f) {
            drawRoundRect(
                color = palette.progressBar,
                topLeft = Offset.Zero,
                size = Size(size.width * fraction.coerceIn(0f, 1f), size.height),
                cornerRadius = radius
            )
        }
    }
}

@Composable
private fun SubtleActionRow(
    primaryLabel: String?,
    secondaryLabel: String?,
    palette: FloatingGlassTokens,
    onPrimaryAction: (() -> Unit)?,
    onSecondaryAction: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!primaryLabel.isNullOrBlank() && onPrimaryAction != null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(palette.progressBar)
                    .clickable(role = Role.Button, onClick = onPrimaryAction),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = primaryLabel,
                    color = if (palette.isDark) Color(0xFF0A0A0C) else Color(0xFFFFFFFF),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
        if (!secondaryLabel.isNullOrBlank() && onSecondaryAction != null) {
            Box(
                modifier = Modifier
                    .weight(if (primaryLabel.isNullOrBlank()) 1f else 0.72f)
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(palette.chipFill)
                    .border(1.dp, palette.borderHairline, CircleShape)
                    .clickable(role = Role.Button, onClick = onSecondaryAction),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = secondaryLabel,
                    color = palette.textPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Container-scoped liquid-glass backdrop strictly bounded to [shape].
 *
 * Applies an optional GPU-bounded `RenderEffect` (`BlurEffect`) on Android 12+ (`API 31+`)
 * hardware-accelerated canvases strictly to an internal diffused frost sheen layer behind
 * the container's content — never blurring text/icons, the root view, the activity window,
 * or the screen behind a `TYPE_APPLICATION_OVERLAY` window.
 *
 * Falls back cleanly to layered translucent frosted tint gradients on API < 31, software
 * rendering, or when `blurRadiusDp == 0`.
 */
@Composable
private fun GlassContainerBackdrop(
    baseFill: Color,
    palette: FloatingGlassTokens,
    shape: Shape,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val blurRatio = (palette.blurRadiusDp / FloatingUiConfig.MAX_BLUR_DP.toFloat()).coerceIn(0f, 1f)
    val canApplyRenderEffect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        palette.blurRadiusDp > 0 &&
        view.isHardwareAccelerated
    val blurRadiusPx = remember(palette.blurRadiusDp, density.density) {
        with(density) { (palette.blurRadiusDp * 0.55f).dp.toPx() }.coerceIn(0f, 48f)
    }
    val frostTopColor = if (palette.isDark) {
        Color.White.copy(alpha = 0.045f + 0.065f * blurRatio)
    } else {
        Color.White.copy(alpha = 0.22f + 0.24f * blurRatio)
    }
    val frostBottomColor = if (palette.isDark) {
        Color.Black.copy(alpha = 0.06f + 0.08f * blurRatio)
    } else {
        Color(0xFFD8D8E2).copy(alpha = 0.08f + 0.12f * blurRatio)
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                this.shape = shape
                clip = true
            }
            .background(baseFill)
    ) {
        if (blurRatio > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (canApplyRenderEffect && blurRadiusPx >= 1f) {
                            Modifier.graphicsLayer {
                                renderEffect = BlurEffect(
                                    radiusX = blurRadiusPx,
                                    radiusY = blurRadiusPx,
                                    edgeTreatment = TileMode.Clamp
                                )
                            }
                        } else {
                            Modifier
                        }
                    )
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(frostTopColor, Color.Transparent, frostBottomColor)
                        )
                    )
                    // Subtle internal ambient frost blooms kept well inside container bounds.
                    drawCircle(
                        color = if (palette.isDark) {
                            Color.White.copy(alpha = 0.055f + 0.045f * blurRatio)
                        } else {
                            Color.White.copy(alpha = 0.34f + 0.20f * blurRatio)
                        },
                        radius = size.minDimension * 0.72f,
                        center = Offset(size.width * 0.22f, size.height * 0.06f)
                    )
                    drawCircle(
                        color = if (palette.isDark) {
                            Color.White.copy(alpha = 0.03f + 0.03f * blurRatio)
                        } else {
                            Color.White.copy(alpha = 0.18f + 0.12f * blurRatio)
                        },
                        radius = size.minDimension * 0.58f,
                        center = Offset(size.width * 0.84f, size.height * 0.92f)
                    )
                }
            }
        }
    }
}

@Composable
private fun TopSpecularHighlight(
    color: Color,
    widthFraction: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth(widthFraction)
            .height(1.dp)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, color, Color.Transparent)
                )
            )
    )
}

private fun Modifier.drawNoTopRoundedBorder(
    color: Color,
    strokeWidth: Dp,
    bottomRadius: Dp
): Modifier = drawBehind {
    val sw = strokeWidth.toPx()
    val half = sw / 2f
    val r = bottomRadius.toPx().coerceAtMost(minOf(size.width / 2f, size.height))
    val path = Path().apply {
        moveTo(half, 0f)
        lineTo(half, size.height - r)
        arcTo(
            rect = Rect(
                left = half,
                top = size.height - 2f * r + half,
                right = 2f * r - half,
                bottom = size.height - half
            ),
            startAngleDegrees = 180f,
            sweepAngleDegrees = -90f,
            forceMoveTo = false
        )
        lineTo(size.width - r, size.height - half)
        arcTo(
            rect = Rect(
                left = size.width - 2f * r + half,
                top = size.height - 2f * r + half,
                right = size.width - half,
                bottom = size.height - half
            ),
            startAngleDegrees = 90f,
            sweepAngleDegrees = -90f,
            forceMoveTo = false
        )
        lineTo(size.width - half, 0f)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = sw, cap = StrokeCap.Butt, join = StrokeJoin.Round)
    )
}

@Composable
private fun DownloadArrowIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        val stroke = Stroke(width = 1.9f * sx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(color, Offset(12f * sx, 3f * sy), Offset(12f * sx, 15f * sy), stroke.width, StrokeCap.Round)
        val chevron = Path().apply {
            moveTo(7f * sx, 10f * sy)
            lineTo(12f * sx, 15f * sy)
            lineTo(17f * sx, 10f * sy)
        }
        drawPath(chevron, color, style = stroke)
        val tray = Path().apply {
            moveTo(5f * sx, 17f * sy)
            lineTo(5f * sx, 20f * sy)
            lineTo(19f * sx, 20f * sy)
            lineTo(19f * sx, 17f * sy)
        }
        drawPath(tray, color, style = stroke)
    }
}

@Composable
private fun PlayTriangleIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        val path = Path().apply {
            moveTo(7f * sx, 4.5f * sy)
            lineTo(19f * sx, 12f * sy)
            lineTo(7f * sx, 19.5f * sy)
            close()
        }
        drawPath(path, color)
    }
}

@Composable
private fun MediaFrameGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        val stroke = Stroke(width = 1.7f * sx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(3f * sx, 4f * sy),
            size = Size(18f * sx, 16f * sy),
            cornerRadius = CornerRadius(3f * sx, 3f * sy),
            style = stroke
        )
        val play = Path().apply {
            moveTo(10f * sx, 9f * sy)
            lineTo(15f * sx, 12f * sy)
            lineTo(10f * sx, 15f * sy)
            close()
        }
        drawPath(play, color, style = stroke)
    }
}

@Composable
private fun MinusLineIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeW = (2f * (size.width / 24f)).coerceAtLeast(1.6f)
        drawLine(
            color = color,
            start = Offset(size.width * 0.2f, size.height / 2f),
            end = Offset(size.width * 0.8f, size.height / 2f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun rememberPulseAlpha(enabled: Boolean): Float {
    if (!enabled) return 1f
    val transition = rememberInfiniteTransition(label = "floatingPulse")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "floatingPulseAlpha"
    )
    return alpha
}

@Composable
private fun rememberIndeterminateOffset(enabled: Boolean): Float {
    if (!enabled) return 0f
    val transition = rememberInfiniteTransition(label = "floatingIndeterminate")
    val offset by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "floatingIndeterminateOffset"
    )
    return offset
}
