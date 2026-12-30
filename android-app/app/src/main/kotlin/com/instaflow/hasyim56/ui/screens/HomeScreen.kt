package com.instaflow.hasyim56.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.instaflow.hasyim56.domain.model.AudioTrackOption
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.ui.components.InstaFlowBrandHeading
import com.instaflow.hasyim56.ui.components.PlatformSwitcher
import com.instaflow.hasyim56.ui.state.HomeUiState
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import com.instaflow.hasyim56.ui.theme.TactileActionButton
import com.instaflow.hasyim56.ui.theme.TactileSurfaceCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Computes the target scroll offset needed to bring the Download button fully into view
 * inside the scrollable Home viewport.
 *
 * Returns `null` when layout is unmeasured, the button is already completely visible
 * (including [bottomMarginPx]), or the target equals [currentScrollPx].
 */
internal fun computeDownloadAutoScrollTarget(
    currentScrollPx: Int,
    maxScrollPx: Int,
    viewportTopRootPx: Float,
    viewportHeightPx: Int,
    targetTopRootPx: Float,
    targetBottomRootPx: Float,
    bottomMarginPx: Int
): Int? {
    if (viewportHeightPx <= 0 || maxScrollPx <= 0) return null
    val viewportBottomRootPx = viewportTopRootPx + viewportHeightPx.toFloat()
    val requiredBottomPx = targetBottomRootPx + bottomMarginPx.toFloat()
    val isFullyVisible = targetTopRootPx >= viewportTopRootPx && requiredBottomPx <= viewportBottomRootPx
    if (isFullyVisible) return null

    val rawTarget = when {
        requiredBottomPx > viewportBottomRootPx -> {
            currentScrollPx + ceil(requiredBottomPx - viewportBottomRootPx).toInt()
        }
        targetTopRootPx < viewportTopRootPx -> {
            currentScrollPx - ceil(viewportTopRootPx - targetTopRootPx).toInt()
        }
        else -> return null
    }
    val clamped = rawTarget.coerceIn(0, maxScrollPx)
    return if (clamped == currentScrollPx) null else clamped
}

@Composable
fun HomeScreen(
    state: HomeUiState,
    autoPreview: Boolean,
    darkTheme: Boolean = true,
    hapticEnabled: Boolean = true,
    activeRecord: DownloadRecord? = null,
    onUrlChanged: (String) -> Unit,
    onPlatformSelected: (MediaPlatform) -> Unit = {},
    onInspectClicked: () -> Unit,
    onFormatSelected: (String) -> Unit,
    onAudioTrackSelected: (String?) -> Unit = {},
    onDownloadClicked: () -> Unit,
    onOpenDetails: () -> Unit,
    onCancelActive: (String) -> Unit = {},
    onRetryActive: (String) -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onConfirmDuplicateDownload: () -> Unit = {},
    onDismissDuplicatePrompt: () -> Unit = {},
    scrollToTopTrigger: Int = 0,
    onScrolledChange: (Boolean) -> Unit = {}
) {
    val tokens = AppThemeTokens.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val scrollState = rememberScrollState()
    val scrollScope = rememberCoroutineScope()
    val isScrolled by remember { derivedStateOf { scrollState.value > 8 } }
    val bottomMarginPx = remember(density) { with(density) { 20.dp.roundToPx() } }

    var viewportTopRootPx by remember { mutableFloatStateOf(0f) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var downloadBtnTopRootPx by remember { mutableStateOf<Float?>(null) }
    var downloadBtnBottomRootPx by remember { mutableStateOf<Float?>(null) }
    var lastAutoScrolledToken by rememberSaveable { mutableIntStateOf(0) }
    val autoScrollController = remember {
        object {
            var job: Job? = null
            var userDragged: Boolean = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            autoScrollController.job?.cancel()
            autoScrollController.job = null
        }
    }

    LaunchedEffect(scrollState.interactionSource) {
        scrollState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                autoScrollController.userDragged = true
                autoScrollController.job?.cancel()
                autoScrollController.job = null
            }
        }
    }

    LaunchedEffect(isScrolled) {
        onScrolledChange(isScrolled)
    }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            autoScrollController.job?.cancel()
            autoScrollController.job = null
            scrollState.animateScrollTo(0)
        }
    }
    LaunchedEffect(state.metadata != null) {
        if (state.metadata == null) {
            downloadBtnTopRootPx = null
            downloadBtnBottomRootPx = null
        }
    }
    LaunchedEffect(state.inspectSuccessToken, state.isInspecting, state.metadata != null) {
        if (state.isInspecting || state.metadata == null) {
            autoScrollController.job?.cancel()
            autoScrollController.job = null
            return@LaunchedEffect
        }
        val token = state.inspectSuccessToken
        if (token <= 0 || token == lastAutoScrolledToken) {
            return@LaunchedEffect
        }
        lastAutoScrolledToken = token
        autoScrollController.userDragged = false
        autoScrollController.job?.cancel()
        autoScrollController.job = scrollScope.launch {
            var lastBottom = Float.NaN
            var lastMaxScroll = -1
            var stableFrames = 0
            // Wait for layout & AnimatedVisibility vertical expansion to settle
            for (frame in 0 until 45) {
                withFrameNanos { }
                if (autoScrollController.userDragged) return@launch
                val top = downloadBtnTopRootPx
                val bottom = downloadBtnBottomRootPx
                val maxScroll = scrollState.maxValue
                if (top != null && bottom != null && viewportHeightPx > 0) {
                    if (bottom == lastBottom && maxScroll == lastMaxScroll) {
                        stableFrames++
                        if (stableFrames >= 3) break
                    } else {
                        lastBottom = bottom
                        lastMaxScroll = maxScroll
                        stableFrames = 0
                    }
                }
            }
            if (autoScrollController.userDragged) return@launch
            val top = downloadBtnTopRootPx ?: return@launch
            val bottom = downloadBtnBottomRootPx ?: return@launch
            val target = computeDownloadAutoScrollTarget(
                currentScrollPx = scrollState.value,
                maxScrollPx = scrollState.maxValue,
                viewportTopRootPx = viewportTopRootPx,
                viewportHeightPx = viewportHeightPx,
                targetTopRootPx = top,
                targetBottomRootPx = bottom,
                bottomMarginPx = bottomMarginPx
            ) ?: return@launch
            scrollState.animateScrollTo(target)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (tokens.isVelorisStyle) androidx.compose.ui.graphics.Color.Transparent else tokens.bgBase)
    ) {
        // Subtle organic background glow matching mochi.ui (suppressed in Veloris where ambient mesh renders globally)
        if (!tokens.isVelorisStyle) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = tokens.blobTint,
                    radius = size.width * 0.52f,
                    center = Offset(size.width * 0.08f, size.height * 0.04f)
                )
                drawCircle(
                    color = tokens.blobTint,
                    radius = size.width * 0.42f,
                    center = Offset(size.width * 0.94f, size.height * 0.62f)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("home_scroll_container")
                .onGloballyPositioned { coords ->
                    viewportTopRootPx = coords.positionInRoot().y
                    viewportHeightPx = coords.size.height
                }
                .verticalScroll(scrollState)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Official InstaFlow branding heading & expressive glossy orb
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                InstaFlowBrandHeading(subtext = "Native Downloader", isHero = false)
                TactileSurfaceCard(
                    cornerRadius = if (tokens.isVelorisStyle) 18.dp else 24.dp,
                    highlighted = false
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Save your favorite moments.",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = tokens.textPrimary
                        )
                        Text(
                            text = when (state.selectedPlatform) {
                                MediaPlatform.TIKTOK -> "Paste a public TikTok video or short link (vm/vt.tiktok.com) to inspect formats and download cleanly to TikTok."
                                MediaPlatform.FACEBOOK -> "Paste a public Facebook video, Watch, Reel, share, or fb.watch link to inspect formats and download cleanly to Facebook."
                                MediaPlatform.YOUTUBE -> "Paste a YouTube video, Shorts, or music link to preview formats and download cleanly to Youtube."
                                MediaPlatform.INSTAGRAM -> "Paste an Instagram post, reel, or video link to preview formats and download cleanly."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary
                        )
                    }
                }
            }

            // URL Input Bento Card
            TactileSurfaceCard(
                cornerRadius = when {
                    tokens.isVelorisStyle -> 18.dp
                    tokens.isMintStyle -> 26.dp
                    tokens.isMatteTactileStyle -> 26.dp
                    else -> 28.dp
                }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when (state.selectedPlatform) {
                                MediaPlatform.TIKTOK -> "TikTok Downloader"
                                MediaPlatform.FACEBOOK -> "Facebook Downloader"
                                MediaPlatform.YOUTUBE -> "YouTube Downloader"
                                MediaPlatform.INSTAGRAM -> "Instagram Downloader"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.textPrimary
                        )
                        val sampleShape = when {
                            tokens.isVelorisStyle -> RoundedCornerShape(10.dp)
                            tokens.isMintStyle -> RoundedCornerShape(14.dp)
                            else -> CircleShape
                        }
                        Text(
                            text = "Sample",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (tokens.isVelorisStyle || tokens.isMintStyle) FontWeight.SemiBold else FontWeight.Medium,
                            color = when {
                                tokens.isVelorisStyle -> tokens.accentSoft
                                tokens.isMintStyle -> tokens.accent
                                else -> tokens.textSecondary
                            },
                            modifier = Modifier
                                .clip(sampleShape)
                                .background(
                                    when {
                                        tokens.isVelorisStyle -> tokens.accentTintSoft
                                        tokens.isMintStyle -> tokens.accentTint
                                        tokens.isMatteTactileStyle -> tokens.bgElevated
                                        else -> tokens.bgPill
                                    }
                                )
                                .border(
                                    1.dp,
                                    when {
                                        tokens.isVelorisStyle -> tokens.accentBorderSoft
                                        tokens.isMintStyle -> tokens.borderSubtle
                                        else -> tokens.borderSubtle
                                    },
                                    sampleShape
                                )
                                .clickable {
                                    if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUrlChanged(
                                        when (state.selectedPlatform) {
                                            MediaPlatform.TIKTOK -> "https://www.tiktok.com/@tiktok/video/7106594312292453675"
                                            MediaPlatform.FACEBOOK -> "https://www.facebook.com/watch/?v=10153231379946729"
                                            MediaPlatform.YOUTUBE -> "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
                                            MediaPlatform.INSTAGRAM -> "https://www.instagram.com/reel/C8xYzDemo01/"
                                        }
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }

                OutlinedTextField(
                    value = state.urlInput,
                    onValueChange = onUrlChanged,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            when (state.selectedPlatform) {
                                MediaPlatform.TIKTOK -> "https://www.tiktok.com/@user/video/..."
                                MediaPlatform.FACEBOOK -> "https://www.facebook.com/watch/?v=..."
                                MediaPlatform.YOUTUBE -> "https://www.youtube.com/watch?v=..."
                                MediaPlatform.INSTAGRAM -> "https://www.instagram.com/reel/..."
                            },
                            color = tokens.textTertiary
                        )
                    },
                    singleLine = true,
                    shape = when {
                        tokens.isVelorisStyle -> RoundedCornerShape(12.dp)
                        tokens.isMintStyle -> RoundedCornerShape(20.dp)
                        else -> CircleShape
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = when {
                            tokens.isVelorisStyle -> tokens.bgVoid
                            tokens.isMintStyle -> tokens.bgCardHover
                            tokens.isMatteTactileStyle -> tokens.bgVoid
                            else -> tokens.bgElevated
                        },
                        unfocusedContainerColor = if (tokens.isVelorisStyle || tokens.isMatteTactileStyle) tokens.bgVoid else tokens.bgElevated,
                        focusedBorderColor = when {
                            tokens.isMintStyle -> tokens.accentBorder
                            tokens.isMatteTactileStyle -> tokens.borderMedium
                            else -> tokens.accent
                        },
                        unfocusedBorderColor = tokens.borderSubtle,
                        focusedTextColor = tokens.textPrimary,
                        unfocusedTextColor = tokens.textPrimary,
                        cursorColor = tokens.accent
                    ),
                    trailingIcon = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            if (state.urlInput.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onUrlChanged("")
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Clear,
                                        contentDescription = "Clear URL",
                                        tint = tokens.textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    clipboard.getText()?.text?.let { onUrlChanged(it.trim()) }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentPaste,
                                    contentDescription = "Paste URL",
                                    tint = tokens.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                )

                // Material 3 Platform Switcher directly after the paste link input
                PlatformSwitcher(
                    selectedPlatform = state.selectedPlatform,
                    onPlatformSelected = onPlatformSelected,
                    hapticEnabled = hapticEnabled
                )

                AnimatedVisibility(visible = state.errorMessage != null) {
                    if (state.errorMessage != null) {
                        val errorShape = RoundedCornerShape(if (tokens.isVelorisStyle) 12.dp else 16.dp)
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = tokens.error,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    tokens.error.copy(alpha = 0.12f),
                                    errorShape
                                )
                                .border(1.dp, tokens.error.copy(alpha = 0.3f), errorShape)
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }

                TactileActionButton(
                    onClick = {
                        if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onInspectClicked()
                    },
                    enabled = !state.isInspecting,
                    height = 52.dp
                ) {
                    if (state.isInspecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = tokens.onAccent
                        )
                        Spacer(modifier = Modifier.size(10.dp))
                        Text(
                            "Inspecting Media...",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else {
                        Text(
                            "Get Media Information",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                }
            }

            val meta = state.metadata
            AnimatedVisibility(
                visible = meta != null && autoPreview,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                if (meta != null) {
                    val videoFormats = meta.formats.filter { !it.isAudioOnly }
                    val audioFormats = meta.formats.filter { it.isAudioOnly }

                    val previewCardShape = RoundedCornerShape(if (tokens.isVelorisStyle) 18.dp else 28.dp)
                    val thumbBannerShape = RoundedCornerShape(if (tokens.isVelorisStyle) 14.dp else 20.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tokens.bgCard, previewCardShape)
                            .border(1.dp, if (tokens.isVelorisStyle) tokens.accentBorderSoft else tokens.borderMedium, previewCardShape)
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Thumbnail Preview Banner
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(thumbBannerShape)
                                .background(tokens.bgElevated)
                                .border(1.dp, tokens.borderSubtle, thumbBannerShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!meta.thumbnailUrl.isNullOrBlank()) {
                                SubcomposeAsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(meta.thumbnailUrl)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = "Media thumbnail for ${meta.postId}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                    loading = {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(24.dp),
                                                strokeWidth = 2.dp,
                                                color = tokens.accent
                                            )
                                        }
                                    },
                                    error = {
                                        ThumbnailFallback(authorName = meta.authorName, mediaType = meta.mediaType.name)
                                    }
                                )
                            } else {
                                ThumbnailFallback(authorName = meta.authorName, mediaType = meta.mediaType.name)
                            }

                            // Bottom overlay badge with clean duration & media type
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.BottomCenter)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.78f)
                                            )
                                        )
                                    )
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val badgePrefix = when (meta.platform) {
                                        MediaPlatform.TIKTOK -> "TIKTOK · "
                                        MediaPlatform.FACEBOOK -> "FACEBOOK · "
                                        MediaPlatform.YOUTUBE -> "YOUTUBE · "
                                        MediaPlatform.INSTAGRAM -> ""
                                    }
                                    Text(
                                        text = "$badgePrefix${meta.mediaType.name} · ${formatDurationSec(meta.durationSec)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White
                                    )
                                    Text(
                                        text = meta.postId,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.8f)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = meta.authorHandle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = tokens.textPrimary
                                )
                                if (meta.authorName.isNotBlank()) {
                                    Text(
                                        text = meta.authorName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val embedTarget = meta.embedUrl ?: meta.normalizedUrl
                                TextButton(
                                    onClick = {
                                        runCatching { uriHandler.openUri(embedTarget) }
                                    },
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.size(4.dp))
                                    Text("Open", style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(
                                    onClick = onOpenDetails,
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                                    )
                                ) {
                                    Text("Details", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        if (meta.caption.isNotBlank()) {
                            Text(
                                text = meta.caption,
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(tokens.bgElevated, RoundedCornerShape(if (tokens.isVelorisStyle) 14.dp else 16.dp))
                                    .border(1.dp, tokens.borderSubtle, RoundedCornerShape(if (tokens.isVelorisStyle) 14.dp else 16.dp))
                                    .padding(14.dp)
                            )
                        }

                        meta.tikTokDetails?.let { tt ->
                            val statsParts = buildList {
                                tt.viewCount?.let { add("${it} views") }
                                tt.likeCount?.let { add("${it} likes") }
                                tt.commentCount?.let { add("${it} comments") }
                                tt.repostCount?.let { add("${it} reposts") }
                                tt.availability?.let { add(it) }
                            }
                            if (statsParts.isNotEmpty() || tt.tags.isNotEmpty() || !tt.track.isNullOrBlank()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(tokens.bgElevated, RoundedCornerShape(if (tokens.isVelorisStyle) 14.dp else 16.dp))
                                        .border(1.dp, tokens.borderSubtle, RoundedCornerShape(if (tokens.isVelorisStyle) 14.dp else 16.dp))
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (statsParts.isNotEmpty()) {
                                        Text(
                                            text = statsParts.joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.textSecondary
                                        )
                                    }
                                    if (!tt.track.isNullOrBlank()) {
                                        val musicLine = listOfNotNull(tt.track, tt.artist).joinToString(" — ")
                                        Text(
                                            text = "Audio: $musicLine",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.textTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (tt.tags.isNotEmpty()) {
                                        Text(
                                            text = tt.tags.take(6).joinToString(" ") { "#$it" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.textTertiary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        meta.facebookDetails?.let { fb ->
                            val statsParts = buildList {
                                fb.qualityTierSummary?.let { add("Quality: $it") }
                                fb.viewCount?.let { add("${it} views") }
                                fb.likeCount?.let { add("${it} likes") }
                                fb.commentCount?.let { add("${it} comments") }
                                fb.repostCount?.let { add("${it} shares") }
                                fb.availability?.let { add(it) }
                            }
                            if (statsParts.isNotEmpty() || fb.tags.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(tokens.bgElevated, RoundedCornerShape(if (tokens.isVelorisStyle) 14.dp else 16.dp))
                                        .border(1.dp, tokens.borderSubtle, RoundedCornerShape(if (tokens.isVelorisStyle) 14.dp else 16.dp))
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (statsParts.isNotEmpty()) {
                                        Text(
                                            text = statsParts.joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.textSecondary
                                        )
                                    }
                                    if (fb.tags.isNotEmpty()) {
                                        Text(
                                            text = fb.tags.take(6).joinToString(" ") { "#$it" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.textTertiary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        if (videoFormats.isNotEmpty()) {
                            val isImageSelection = videoFormats.all { fmt ->
                                fmt.container.lowercase() in setOf("jpg", "jpeg", "png", "webp") ||
                                    fmt.id.lowercase() in setOf("original_image", "carousel_images", "carousel_all")
                            }
                            Text(
                                text = if (isImageSelection) "Image & Carousel" else "Video Quality",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.textPrimary
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                videoFormats.forEach { format ->
                                    FormatOptionRow(
                                        format = format,
                                        selected = format.id == state.selectedFormatId,
                                        onClick = {
                                            if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onFormatSelected(format.id)
                                        }
                                    )
                                }
                            }
                        }

                        if (audioFormats.isNotEmpty()) {
                            Text(
                                text = "Audio",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.textPrimary
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                audioFormats.forEach { format ->
                                    FormatOptionRow(
                                        format = format,
                                        selected = format.id == state.selectedFormatId,
                                        onClick = {
                                            if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onFormatSelected(format.id)
                                        }
                                    )
                                }
                            }
                        }

                        if (meta.audioTracks.size > 1 || (meta.platform == MediaPlatform.YOUTUBE && meta.audioTracks.isNotEmpty())) {
                            Text(
                                text = "Audio Track",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.textPrimary
                            )
                            if (meta.audioTracks.size > 1) {
                                Text(
                                    text = "Pilih track bahasa secara manual. Unduhan dikunci ke track terpilih tanpa berpindah otomatis.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.textTertiary
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                meta.audioTracks.forEach { track ->
                                    AudioTrackOptionRow(
                                        track = track,
                                        selected = track.id == state.selectedAudioTrackId,
                                        onClick = {
                                            if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onAudioTrackSelected(track.id)
                                        }
                                    )
                                }
                            }
                        }

                        TactileActionButton(
                            onClick = {
                                if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onDownloadClicked()
                            },
                            modifier = Modifier
                                .testTag("home_download_button")
                                .onGloballyPositioned { coords ->
                                    val topY = coords.positionInRoot().y
                                    downloadBtnTopRootPx = topY
                                    downloadBtnBottomRootPx = topY + coords.size.height.toFloat()
                                },
                            enabled = !state.isStartingDownload,
                            height = 52.dp
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = if (state.isStartingDownload) "Starting..." else "Download Media",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Quick download card when Auto Preview is disabled
            if (meta != null && !autoPreview) {
                val quickCardShape = RoundedCornerShape(if (tokens.isVelorisStyle) 18.dp else 28.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.bgCard, quickCardShape)
                        .border(1.dp, if (tokens.isVelorisStyle) tokens.accentBorderSoft else tokens.borderSubtle, quickCardShape)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "${meta.mediaType.name} · ${meta.postId}",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "Preview is hidden. Tap below to save using your default quality.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                    OutlinedButton(
                        onClick = onDownloadClicked,
                        enabled = !state.isStartingDownload,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("home_download_button")
                            .onGloballyPositioned { coords ->
                                val topY = coords.positionInRoot().y
                                downloadBtnTopRootPx = topY
                                downloadBtnBottomRootPx = topY + coords.size.height.toFloat()
                            },
                        shape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape,
                        border = if (tokens.isVelorisStyle) BorderStroke(1.dp, tokens.accentBorderSoft) else ButtonDefaults.outlinedButtonBorder(enabled = !state.isStartingDownload),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                        )
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(if (state.isStartingDownload) "Starting..." else "Download Media")
                    }
                }
            }

            if (activeRecord != null) {
                val animProgress by animateFloatAsState(
                    targetValue = (activeRecord.progress / 100f).coerceIn(0f, 1f),
                    label = "homeActiveProgress_${activeRecord.id}"
                )
                val isRunning = activeRecord.status == DownloadStatus.QUEUED ||
                    activeRecord.status == DownloadStatus.FETCHING ||
                    activeRecord.status == DownloadStatus.PROCESSING
                val stageColor = when (activeRecord.status) {
                    DownloadStatus.COMPLETED -> tokens.success
                    DownloadStatus.FAILED -> tokens.error
                    DownloadStatus.CANCELLED -> tokens.warning
                    else -> tokens.accent
                }

                val activeCardShape = RoundedCornerShape(if (tokens.isVelorisStyle) 18.dp else 28.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.bgCard, activeCardShape)
                        .border(1.dp, if (tokens.isVelorisStyle) tokens.accentBorderSoft else tokens.borderSubtle, activeCardShape)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeRecord.fileName ?: "${activeRecord.mediaType.name} · ${activeRecord.postId}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val bytesPart = if (activeRecord.totalBytes > 0L) {
                                " · ${formatMediaSize(activeRecord.bytesDownloaded.coerceAtLeast(0L), unknownLabel = "0 B")} / ${formatMediaSize(activeRecord.totalBytes)}"
                            } else {
                                ""
                            }
                            Text(
                                text = "${activeRecord.lifecycleStage} · ${activeRecord.progress}%$bytesPart",
                                style = MaterialTheme.typography.labelMedium,
                                color = stageColor
                            )
                        }
                        when (activeRecord.status) {
                            DownloadStatus.QUEUED,
                            DownloadStatus.FETCHING,
                            DownloadStatus.PROCESSING -> {
                                TextButton(onClick = { onCancelActive(activeRecord.id) }) {
                                    Text("Cancel")
                                }
                            }
                            DownloadStatus.FAILED,
                            DownloadStatus.CANCELLED -> {
                                TextButton(onClick = { onRetryActive(activeRecord.id) }) {
                                    Text("Retry")
                                }
                            }
                            DownloadStatus.COMPLETED -> {
                                TextButton(onClick = onOpenDetails) {
                                    Text("Open")
                                }
                            }
                        }
                    }

                    if (isRunning) {
                        LinearProgressIndicator(
                            progress = { animProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = tokens.accent,
                            trackColor = tokens.bgElevated
                        )
                    }

                    if (!activeRecord.errorMessage.isNullOrBlank()) {
                        Text(
                            text = activeRecord.errorMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (activeRecord.status == DownloadStatus.FAILED) tokens.error else tokens.textSecondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onOpenHistory) {
                            Text("View History")
                        }
                    }
                }
            } else if (state.statusMessage != null) {
                val statusPillShape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.bgCard, statusPillShape)
                        .border(1.dp, if (tokens.isVelorisStyle) tokens.accentBorderSoft else tokens.borderMedium, statusPillShape)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = tokens.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = state.statusMessage,
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textPrimary
                    )
                }
            }
        }
    }

    val duplicatePrompt = state.pendingDuplicatePrompt
    if (duplicatePrompt != null) {
        val match = duplicatePrompt.match
        val prev = match.record
        val formattedDate = remember(prev.updatedAtEpochMs) {
            runCatching {
                SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(prev.updatedAtEpochMs))
            }.getOrDefault("-")
        }
        val sizeText = match.previousFileSizeBytes?.takeIf { it > 0L }?.let { formatMediaSize(it) }
        val fileStateText = when {
            match.previousFileExists -> "File sebelumnya masih tersedia di perangkat."
            match.previousFileUnreadable -> "Lokasi file sebelumnya tidak dapat dibaca saat ini."
            else -> "File sebelumnya sudah tidak ditemukan / mungkin dipindahkan."
        }
        val reasonText = match.reasons.joinToString(", ") { it.label }
        val dialogShape = RoundedCornerShape(
            when {
                tokens.isVelorisStyle -> 18.dp
                tokens.isMintStyle -> 26.dp
                tokens.isMatteTactileStyle -> 26.dp
                else -> 28.dp
            }
        )
        AlertDialog(
            onDismissRequest = onDismissDuplicatePrompt,
            shape = dialogShape,
            containerColor = tokens.bgCard,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = {
                Text(
                    text = "Konten Sudah Pernah Diunduh",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Konten serupa terdeteksi di riwayat unduhan ($reasonText).",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textPrimary
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tokens.bgElevated, RoundedCornerShape(14.dp))
                            .border(1.dp, tokens.borderSubtle, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = prev.fileName ?: "${prev.platform.label} · ${prev.postId}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append(prev.formatLabel.ifBlank { prev.formatId })
                                if (sizeText != null) append(" · $sizeText")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.textSecondary
                        )
                        Text(
                            text = "Diunduh: $formattedDate",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.textSecondary
                        )
                        Text(
                            text = fileStateText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (match.previousFileExists) tokens.success else tokens.warning
                        )
                    }
                    Text(
                        text = "File lama tidak akan ditimpa atau dihapus jika Anda memilih Tetap Unduh.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textTertiary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onConfirmDuplicateDownload,
                    shape = if (tokens.isVelorisStyle) RoundedCornerShape(10.dp) else CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.accent,
                        contentColor = tokens.onAccent
                    )
                ) {
                    Text("Tetap Unduh")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDuplicatePrompt) {
                    Text("Batalkan", color = tokens.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun ThumbnailFallback(authorName: String, mediaType: String) {
    val tokens = AppThemeTokens.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .background(tokens.bgPill, CircleShape)
                .border(1.dp, tokens.borderSubtle, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.PlayCircleOutline,
                contentDescription = null,
                tint = tokens.accent,
                modifier = Modifier.size(28.dp)
            )
        }
        Text(
            text = "$mediaType · $authorName",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.textPrimary
        )
    }
}

@Composable
private fun FormatOptionRow(
    format: MediaFormat,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tokens = AppThemeTokens.current
    val rowShape = RoundedCornerShape(if (tokens.isVelorisStyle) 12.dp else 20.dp)
    val iconShape = RoundedCornerShape(if (tokens.isVelorisStyle) 10.dp else 12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(
                when {
                    selected && tokens.isVelorisStyle -> tokens.accentTint
                    selected -> tokens.bgPill
                    else -> tokens.bgElevated
                }
            )
            .border(
                width = 1.dp,
                color = when {
                    selected && tokens.isVelorisStyle -> tokens.accentBorder
                    selected -> tokens.borderStrong
                    else -> tokens.borderSubtle
                },
                shape = rowShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(
                        if (selected) tokens.accent else tokens.bgCard,
                        iconShape
                    )
                    .then(
                        if (!selected && tokens.isVelorisStyle) {
                            Modifier.border(1.dp, tokens.borderSubtle, iconShape)
                        } else Modifier
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (format.isAudioOnly) Icons.Outlined.AudioFile else Icons.Outlined.Movie,
                    contentDescription = null,
                    tint = if (selected) tokens.onAccent else tokens.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = format.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = tokens.textPrimary
                    )
                    if (format.verifiedBitrate && format.isAudioOnly) {
                        Icon(
                            imageVector = Icons.Outlined.Verified,
                            contentDescription = "Verified audio bitrate",
                            tint = tokens.accent,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                val subtitleParts = buildList {
                    if (format.resolution.isNotBlank()) add(format.resolution)
                    format.fps?.takeIf { it > 0 }?.let { add("${it.toInt()} fps") }
                    if (format.bitrateKbps > 0) add("${format.bitrateKbps} kbps")
                    format.audioSampleRate?.takeIf { it > 0 }?.let { add("${it / 1000} kHz") }
                    if (format.rawFormatId != null && format.codec.isNotBlank()) add(format.codec)
                }
                Text(
                    text = subtitleParts.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatMediaSize(format.sizeBytes, format.sizeEstimated),
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) tokens.textPrimary else tokens.textSecondary
            )
            if (format.qualityTag.isNotBlank()) {
                Text(
                    text = format.qualityTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary
                )
            }
        }
    }
}

@Composable
private fun AudioTrackOptionRow(
    track: AudioTrackOption,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tokens = AppThemeTokens.current
    val trackShape = RoundedCornerShape(if (tokens.isVelorisStyle) 12.dp else 16.dp)
    val borderColor = when {
        selected && tokens.isVelorisStyle -> tokens.accentBorder
        selected -> tokens.accent
        else -> tokens.borderSubtle
    }
    val bgColor = when {
        selected && tokens.isVelorisStyle -> tokens.accentTint
        selected -> tokens.bgCard
        else -> tokens.bgElevated
    }
    val titleText = buildString {
        append(track.languageName)
        if (track.language.isNotBlank()) {
            append(" (${track.language})")
        }
    }
    val flags = buildList {
        if (track.isOriginal) add("Original")
        if (track.isDefault && !track.isOriginal) add("Default")
        if (track.isAutoDubbed) add("Auto-dubbed")
    }
    val specs = buildList {
        if (track.codec.isNotBlank() && !track.codec.equals("none", ignoreCase = true)) {
            add(track.codec.uppercase(Locale.US))
        }
        if (track.container.isNotBlank()) {
            add(track.container.uppercase(Locale.US))
        }
        if (track.bitrateKbps > 0) {
            add("${track.bitrateKbps} kbps")
        }
        track.sampleRate?.let { if (it > 0) add("${it} Hz") }
        track.channels?.let { if (it > 0) add("${it}ch") }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(trackShape)
            .background(bgColor)
            .border(1.dp, borderColor, trackShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (flags.isNotEmpty()) {
                    Text(
                        text = flags.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.accent,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = specs.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (track.formatNote.isNotBlank()) {
                Text(
                    text = track.formatNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            text = if (selected) "Selected" else "Select",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) tokens.accent else tokens.textTertiary
        )
    }
}

internal fun formatDurationSec(durationSec: Double): String {
    val total = durationSec.toInt().coerceAtLeast(0)
    val mins = total / 60
    val secs = total % 60
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

internal fun formatMediaSize(
    bytes: Long,
    estimated: Boolean = false,
    unknownLabel: String = "Ukuran tidak tersedia"
): String {
    if (bytes <= 0L) return unknownLabel
    val prefix = if (estimated) "~" else ""
    return when {
        bytes < 1024L -> "$prefix$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%s%.1f KB", prefix, bytes / 1024.0)
        else -> String.format(Locale.US, "%s%.2f MB", prefix, bytes / (1024.0 * 1024.0))
    }
}
