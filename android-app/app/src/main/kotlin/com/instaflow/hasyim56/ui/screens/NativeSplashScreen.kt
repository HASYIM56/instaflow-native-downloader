package com.instaflow.hasyim56.ui.screens

import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import com.instaflow.hasyim56.ui.theme.FredokaFontFamily
import com.instaflow.hasyim56.ui.theme.MochiThemeTokens
import com.instaflow.hasyim56.ui.theme.PlusJakartaSansFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private val EaseElastic = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)
private val EaseSmooth = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Immutable
data class SplashPalette(
    val bgPure: Color,
    val instaText: Color,
    val instaShadow: Color,
    val flowGradient: List<Color>,
    val glowColor: Color,
    val cardTop: Color,
    val cardBottom: Color,
    val cardBorder: Color,
    val labelMuted: Color,
    val textStrong: Color,
    val skeletonStrong: Color,
    val skeletonSoft: Color,
    val mediaBgTop: Color,
    val mediaBgBottom: Color,
    val mediaBorder: Color,
    val glassBg: Color,
    val glassBorder: Color,
    val creditMuted: Color,
    val creditLink: Color,
    val particleColor: Color,
    val rippleColor: Color,
    val widgetAccent: Color,
    val storyRingColors: List<Color>,
    val storyCoreBg: Color,
    val storyCoreBorder: Color,
    val playBg: Color,
    val playBorder: Color
)

fun resolveSplashPalette(tokens: MochiThemeTokens): SplashPalette = when (tokens.theme) {
    AppTheme.PITCH_BLACK -> SplashPalette(
        bgPure = Color(0xFF080808),
        instaText = Color(0xFFFFFFFF),
        instaShadow = Color(0x47FFFFFF),
        flowGradient = listOf(
            Color(0xFFFFFFFF),
            Color(0xFFD4D4D8),
            Color(0xFF94A3B8),
            Color(0xFFF4F4F5),
            Color(0xFFCBD5E1)
        ),
        glowColor = Color(0xFFFFFFFF),
        cardTop = Color(0xB8181818),
        cardBottom = Color(0x8C0E0E0E),
        cardBorder = Color(0x14FFFFFF),
        labelMuted = Color(0x8CFFFFFF),
        textStrong = Color(0xD9FFFFFF),
        skeletonStrong = Color(0x24FFFFFF),
        skeletonSoft = Color(0x14FFFFFF),
        mediaBgTop = Color(0x14FFFFFF),
        mediaBgBottom = Color(0x05FFFFFF),
        mediaBorder = Color(0x10FFFFFF),
        glassBg = Color(0x0AFFFFFF),
        glassBorder = Color(0x1CFFFFFF),
        creditMuted = Color(0x80FFFFFF),
        creditLink = Color(0xFFFFFFFF),
        particleColor = Color(0xFFFFFFFF),
        rippleColor = Color(0x52FFFFFF),
        widgetAccent = Color(0xFFFFFFFF),
        storyRingColors = listOf(
            Color(0xFFFFFFFF),
            Color(0xFF52525B),
            Color(0x26FFFFFF),
            Color(0xFFE4E4E7),
            Color(0xFFFFFFFF)
        ),
        storyCoreBg = Color(0xFF121212),
        storyCoreBorder = Color(0xFF0A0A0A),
        playBg = Color(0x1AFFFFFF),
        playBorder = Color(0x40FFFFFF)
    )

    AppTheme.SOFT_CHARCOAL -> SplashPalette(
        bgPure = Color(0xFF121215),
        instaText = Color(0xFFF5F5F7),
        instaShadow = Color(0x3DFFFFFF),
        flowGradient = listOf(
            Color(0xFFFFFFFF),
            Color(0xFFD8D8E0),
            Color(0xFFA3A3AE),
            Color(0xFFF5F5F7),
            Color(0xFFC4C4D0)
        ),
        glowColor = Color(0xFFFFFFFF),
        cardTop = Color(0xC725252B),
        cardBottom = Color(0x9E18181C),
        cardBorder = Color(0x1CFFFFFF),
        labelMuted = Color(0x99F5F5F7),
        textStrong = Color(0xE6F5F5F7),
        skeletonStrong = Color(0x26FFFFFF),
        skeletonSoft = Color(0x16FFFFFF),
        mediaBgTop = Color(0x14FFFFFF),
        mediaBgBottom = Color(0x08FFFFFF),
        mediaBorder = Color(0x14FFFFFF),
        glassBg = Color(0x0DFFFFFF),
        glassBorder = Color(0x24FFFFFF),
        creditMuted = Color(0xFFA3A3AE),
        creditLink = Color(0xFFF5F5F7),
        particleColor = Color(0xFFF5F5F7),
        rippleColor = Color(0x4DFFFFFF),
        widgetAccent = Color(0xFFF5F5F7),
        storyRingColors = listOf(
            Color(0xFFF5F5F7),
            Color(0xFF5A5A66),
            Color(0x28FFFFFF),
            Color(0xFFD4D4DC),
            Color(0xFFF5F5F7)
        ),
        storyCoreBg = Color(0xFF18181C),
        storyCoreBorder = Color(0xFF121215),
        playBg = Color(0x1EFFFFFF),
        playBorder = Color(0x44FFFFFF)
    )

    AppTheme.MINIMAL_WHITE -> SplashPalette(
        bgPure = Color(0xFFFAFAFB),
        instaText = Color(0xFF09090B),
        instaShadow = Color(0x1A09090B),
        flowGradient = listOf(
            Color(0xFF09090B),
            Color(0xFF3F3F46),
            Color(0xFF64748B),
            Color(0xFF18181B),
            Color(0xFF475569)
        ),
        glowColor = Color(0xFF09090B),
        cardTop = Color(0xE6FFFFFF),
        cardBottom = Color(0xCCF1F1F4),
        cardBorder = Color(0x1A09090B),
        labelMuted = Color(0xFF5A5A66),
        textStrong = Color(0xFF18181B),
        skeletonStrong = Color(0x2409090B),
        skeletonSoft = Color(0x1409090B),
        mediaBgTop = Color(0x0D09090B),
        mediaBgBottom = Color(0x0509090B),
        mediaBorder = Color(0x1409090B),
        glassBg = Color(0xB8FFFFFF),
        glassBorder = Color(0x2409090B),
        creditMuted = Color(0xFF5A5A66),
        creditLink = Color(0xFF09090B),
        particleColor = Color(0xFF09090B),
        rippleColor = Color(0x3809090B),
        widgetAccent = Color(0xFF09090B),
        storyRingColors = listOf(
            Color(0xFF09090B),
            Color(0xFF8A8A96),
            Color(0x2609090B),
            Color(0xFF3F3F46),
            Color(0xFF09090B)
        ),
        storyCoreBg = Color(0xFFFFFFFF),
        storyCoreBorder = Color(0xFFF1F1F4),
        playBg = Color(0x1209090B),
        playBorder = Color(0x3009090B)
    )

    AppTheme.DARK_SILVER -> SplashPalette(
        bgPure = Color(0xFF0D0D10),
        instaText = Color(0xFFE6E8ED),
        instaShadow = Color(0x38B8BCC8),
        flowGradient = listOf(
            Color(0xFFE6E8ED),
            Color(0xFFB8BCC8),
            Color(0xFFA8D8F0),
            Color(0xFFF4F4F5),
            Color(0xFFCBB4F5)
        ),
        glowColor = Color(0xFFB8BCC8),
        cardTop = Color(0xCC1C1D22),
        cardBottom = Color(0xA6141418),
        cardBorder = Color(0x2CDCE2F0),
        labelMuted = Color(0xFF9EA4B4),
        textStrong = Color(0xFFE6E8ED),
        skeletonStrong = Color(0x28DCE2F0),
        skeletonSoft = Color(0x16DCE2F0),
        mediaBgTop = Color(0x16DCE2F0),
        mediaBgBottom = Color(0x06141418),
        mediaBorder = Color(0x1EDCE2F0),
        glassBg = Color(0x14DCE2F0),
        glassBorder = Color(0x33DCE2F0),
        creditMuted = Color(0xFF8B90A0),
        creditLink = Color(0xFFE6E8ED),
        particleColor = Color(0xFFE6E8ED),
        rippleColor = Color(0x52B8BCC8),
        widgetAccent = Color(0xFFA8E6CF),
        storyRingColors = listOf(
            Color(0xFFE6E8ED),
            Color(0xFFA8D8F0),
            Color(0x2CDCE2F0),
            Color(0xFFCBB4F5),
            Color(0xFFE6E8ED)
        ),
        storyCoreBg = Color(0xFF141418),
        storyCoreBorder = Color(0xFF0D0D10),
        playBg = Color(0x1EDCE2F0),
        playBorder = Color(0x4ADCE2F0)
    )

    AppTheme.VELORIS -> SplashPalette(
        bgPure = Color(0xFF070709),
        instaText = Color(0xFFF5F5F7),
        instaShadow = Color(0x33F4E4A6),
        flowGradient = listOf(
            Color(0xFFFFF8E1),
            Color(0xFFF4E4A6),
            Color(0xFFEBD382),
            Color(0xFFFFF8E1),
            Color(0xFFD4BA6A)
        ),
        glowColor = Color(0xFFF4E4A6),
        cardTop = Color(0xCC111115),
        cardBottom = Color(0xB809090B),
        cardBorder = Color(0x28F5E2AA),
        labelMuted = Color(0xFFA8A294),
        textStrong = Color(0xFFF7F4EC),
        skeletonStrong = Color(0x29E5BE5C),
        skeletonSoft = Color(0x16F5E2AA),
        mediaBgTop = Color(0x1FE5BE5C),
        mediaBgBottom = Color(0x0D070709),
        mediaBorder = Color(0x33E5BE5C),
        glassBg = Color(0x14E5BE5C),
        glassBorder = Color(0x42E5BE5C),
        creditMuted = Color(0xFF9E988B),
        creditLink = Color(0xFFFFF8E1),
        particleColor = Color(0xFFF4E4A6),
        rippleColor = Color(0x66E5BE5C),
        widgetAccent = Color(0xFFF4E4A6),
        storyRingColors = listOf(
            Color(0xFFFFF8E1),
            Color(0xFFE5BE5C),
            Color(0x2EE5BE5C),
            Color(0xFFC99A34),
            Color(0xFFFFF8E1)
        ),
        storyCoreBg = Color(0xFF0C0C0F),
        storyCoreBorder = Color(0xFF050507),
        playBg = Color(0x22E5BE5C),
        playBorder = Color(0x55E5BE5C)
    )

    AppTheme.DARK_SMOOTH_MINT -> SplashPalette(
        bgPure = Color(0xFF000000),
        instaText = Color(0xFFE7ECEA),
        instaShadow = Color(0x298AD6BE),
        flowGradient = listOf(
            Color(0xFFC8EFE2),
            Color(0xFF9DE0CA),
            Color(0xFF8AD6BE),
            Color(0xFFC8EFE2),
            Color(0xFF6AB59E)
        ),
        glowColor = Color(0xFF8AD6BE),
        cardTop = Color(0xD9111416),
        cardBottom = Color(0xC80B0D0E),
        cardBorder = Color(0x1FFFFFFF),
        labelMuted = Color(0xFFA2B0AC),
        textStrong = Color(0xFFE7ECEA),
        skeletonStrong = Color(0x248AD6BE),
        skeletonSoft = Color(0x14FFFFFF),
        mediaBgTop = Color(0x1A8AD6BE),
        mediaBgBottom = Color(0x0A000000),
        mediaBorder = Color(0x2B8AD6BE),
        glassBg = Color(0x148AD6BE),
        glassBorder = Color(0x368AD6BE),
        creditMuted = Color(0xFF73827E),
        creditLink = Color(0xFF9DE0CA),
        particleColor = Color(0xFF8AD6BE),
        rippleColor = Color(0x478AD6BE),
        widgetAccent = Color(0xFF8AD6BE),
        storyRingColors = listOf(
            Color(0xFFC8EFE2),
            Color(0xFF8AD6BE),
            Color(0x268AD6BE),
            Color(0xFF6AB59E),
            Color(0xFFC8EFE2)
        ),
        storyCoreBg = Color(0xFF0B0D0E),
        storyCoreBorder = Color(0xFF000000),
        playBg = Color(0x1F8AD6BE),
        playBorder = Color(0x478AD6BE)
    )

    AppTheme.MATTE_TACTILE -> SplashPalette(
        bgPure = Color(0xFF161719),
        instaText = Color(0xFFECEEF0),
        instaShadow = Color(0x24000000),
        flowGradient = listOf(
            Color(0xFFECEEF0),
            Color(0xFFD8DCE0),
            Color(0xFFA0A5AC),
            Color(0xFFECEEF0),
            Color(0xFF8A9099)
        ),
        glowColor = Color(0xFFECEEF0),
        cardTop = Color(0xE625272B),
        cardBottom = Color(0xE61E2023),
        cardBorder = Color(0x0FFFFFFF),
        labelMuted = Color(0xFFA0A5AC),
        textStrong = Color(0xFFECEEF0),
        skeletonStrong = Color(0x1CFFFFFF),
        skeletonSoft = Color(0x0FFFFFFF),
        mediaBgTop = Color(0xFF25272B),
        mediaBgBottom = Color(0xFF131416),
        mediaBorder = Color(0x1CFFFFFF),
        glassBg = Color(0x14ECEEF0),
        glassBorder = Color(0x1CFFFFFF),
        creditMuted = Color(0xFF6C727A),
        creditLink = Color(0xFFECEEF0),
        particleColor = Color(0xFFA0A5AC),
        rippleColor = Color(0x29ECEEF0),
        widgetAccent = Color(0xFFECEEF0),
        storyRingColors = listOf(
            Color(0xFFECEEF0),
            Color(0xFF6C727A),
            Color(0x24FFFFFF),
            Color(0xFFA0A5AC),
            Color(0xFFECEEF0)
        ),
        storyCoreBg = Color(0xFF1E2023),
        storyCoreBorder = Color(0xFF161719),
        playBg = Color(0xFF25272B),
        playBorder = Color(0x1CFFFFFF)
    )
}

private data class SplashParticle(
    var x: Float,
    var y: Float,
    val radius: Float,
    val vx: Float,
    val vy: Float,
    val baseAlpha: Float,
    val pulseSpeed: Float,
    var phase: Float
)

private data class TapRippleState(
    val id: Int,
    val center: Offset,
    val maxDiameterPx: Float
)

@Composable
fun NativeSplashScreen(
    isPreview: Boolean = false,
    autoDismissMillis: Long = 3800L,
    onFinished: () -> Unit
) {
    val tokens = AppThemeTokens.current
    val palette = remember(tokens) { resolveSplashPalette(tokens) }
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    var replayKey by remember { mutableIntStateOf(0) }
    var rippleSeq by remember { mutableIntStateOf(0) }
    val activeRipples = remember { mutableStateListOf<TapRippleState>() }

    // Auto-dismiss on normal cold launch; preview mode stays open until user closes or taps stage
    LaunchedEffect(replayKey, isPreview) {
        if (!isPreview) {
            delay(autoDismissMillis)
            onFinished()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bgPure)
            .testTag("native_splash_root")
            .semantics { contentDescription = "InstaFlow Splash Screen" }
            .pointerInput(isPreview) {
                detectTapGestures { offset ->
                    val maxDim = max(size.width, size.height).toFloat()
                    val id = ++rippleSeq
                    activeRipples.add(
                        TapRippleState(
                            id = id,
                            center = offset,
                            maxDiameterPx = maxDim * 0.24f
                        )
                    )
                    if (isPreview) {
                        scope.launch {
                            delay(220)
                            onFinished()
                        }
                    }
                }
            }
    ) {
        val density = LocalDensity.current
        val containerWidthDp = maxWidth
        val widthPx = with(density) { containerWidthDp.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val isCompact = containerWidthDp < 600.dp

        // 1. Subtle radial ambient glow behind center logo
        AmbientGlowLayer(
            palette = palette,
            replayKey = replayKey,
            widthDp = containerWidthDp
        )

        // 2. Animated Bento Grid Background (Instagram-themed widgets)
        key(replayKey) {
            BentoSplashGrid(
                palette = palette,
                isCompact = isCompact
            )
        }

        // 3. Soft radial vignette protecting centerpiece contrast
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = max(size.width, size.height) * 0.72f
            drawRect(
                brush = Brush.radialGradient(
                    0.0f to palette.bgPure.copy(alpha = 0.88f),
                    0.46f to palette.bgPure.copy(alpha = 0.56f),
                    0.78f to palette.bgPure.copy(alpha = 0.22f),
                    1.0f to palette.bgPure.copy(alpha = 0.65f),
                    center = Offset(size.width * 0.5f, size.height * 0.5f),
                    radius = radius
                )
            )
        }

        // 4. Minimal soft floating luminous particles
        FloatingParticlesCanvas(
            palette = palette,
            widthPx = widthPx,
            heightPx = heightPx
        )

        // 5. Expanding liquid tap ripples
        activeRipples.forEach { ripple ->
            key(ripple.id) {
                TapRippleOverlay(
                    ripple = ripple,
                    color = palette.rippleColor,
                    onCompleted = { activeRipples.remove(ripple) }
                )
            }
        }

        // 6. Centerpiece Logo ("InstaFlow") & Credit Badge ("BUILD BY @hasyim56_modder")
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            key(replayKey) {
                InstaFlowJellyLogo(
                    palette = palette,
                    isCompact = isCompact,
                    maxWidthDp = containerWidthDp
                )
                Spacer(modifier = Modifier.height(if (isCompact) 22.dp else 28.dp))
                CreditBadgePill(
                    palette = palette,
                    isCompact = isCompact,
                    onOpenInstagram = {
                        runCatching {
                            uriHandler.openUri("https://www.instagram.com/hasyim56_modder/")
                        }
                    }
                )
            }
        }

        // 7. Preview-only controls (completely omitted on cold app launch)
        if (isPreview) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .systemBarsPadding()
                    .padding(end = 20.dp, bottom = 20.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.glassBg)
                            .border(1.dp, palette.glassBorder, CircleShape)
                            .clickable { onFinished() }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "Close",
                            fontFamily = if (tokens.isVelorisStyle) tokens.bodyFontFamily else PlusJakartaSansFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = palette.creditLink
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("splash_replay_button")
                            .clip(CircleShape)
                            .background(palette.glassBg)
                            .border(1.dp, palette.glassBorder, CircleShape)
                            .clickable { replayKey++ },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Replay Splash Animation",
                            tint = palette.creditLink,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AmbientGlowLayer(
    palette: SplashPalette,
    replayKey: Int,
    widthDp: Dp
) {
    val bloomAlpha = remember(replayKey) { Animatable(0f) }
    val bloomScale = remember(replayKey) { Animatable(0.9f) }

    LaunchedEffect(replayKey) {
        launch {
            bloomAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1800, delayMillis = 100, easing = EaseSmooth)
            )
        }
        launch {
            bloomScale.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1800, delayMillis = 100, easing = EaseSmooth)
            )
        }
    }

    val breatheTransition = rememberInfiniteTransition(label = "glowBreathe")
    val breatheScale by breatheTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glowBreatheScale"
    )
    val breatheAlpha by breatheTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glowBreatheAlpha"
    )

    val glowWidth = (widthDp * 0.78f).coerceIn(280.dp, 680.dp)
    val glowHeight = (widthDp * 0.52f).coerceIn(200.dp, 440.dp)

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(width = glowWidth, height = glowHeight)
                .graphicsLayer {
                    val s = bloomScale.value * breatheScale
                    scaleX = s
                    scaleY = s
                    alpha = bloomAlpha.value * breatheAlpha
                }
        ) {
            drawOval(
                brush = Brush.radialGradient(
                    0.0f to palette.glowColor.copy(alpha = 0.14f),
                    0.4f to palette.glowColor.copy(alpha = 0.05f),
                    0.75f to palette.glowColor.copy(alpha = 0f),
                    center = center,
                    radius = max(size.width, size.height) * 0.52f
                )
            )
        }
    }
}

@Composable
private fun FloatingParticlesCanvas(
    palette: SplashPalette,
    widthPx: Float,
    heightPx: Float
) {
    if (widthPx <= 0f || heightPx <= 0f) return

    val particles = remember(widthPx, heightPx) {
        val count = ((widthPx * heightPx) / 36000f).toInt().coerceIn(14, 32)
        val rng = Random(56)
        List(count) {
            SplashParticle(
                x = rng.nextFloat() * widthPx,
                y = rng.nextFloat() * heightPx,
                radius = rng.nextFloat() * 2.6f + 1.1f,
                vx = (rng.nextFloat() - 0.5f) * 0.35f,
                vy = -(rng.nextFloat() * 0.45f + 0.14f),
                baseAlpha = rng.nextFloat() * 0.28f + 0.07f,
                pulseSpeed = rng.nextFloat() * 0.032f + 0.012f,
                phase = rng.nextFloat() * (2f * PI.toFloat())
            )
        }
    }

    var frameTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(particles) {
        while (true) {
            withFrameMillis {
                for (i in particles.indices) {
                    val p = particles[i]
                    p.x += p.vx
                    p.y += p.vy
                    p.phase += p.pulseSpeed
                    if (p.y < -12f) {
                        p.y = heightPx + 12f
                    }
                    if (p.x < -12f) p.x = widthPx + 12f
                    if (p.x > widthPx + 12f) p.x = -12f
                }
                frameTick++
            }
        }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        // Read frameTick to trigger redraw cleanly per frame
        if (frameTick >= 0) {
            for (i in particles.indices) {
                val p = particles[i]
                val a = p.baseAlpha * (0.6f + 0.4f * sin(p.phase))
                drawCircle(
                    color = palette.particleColor.copy(alpha = a.coerceIn(0f, 1f)),
                    radius = p.radius,
                    center = Offset(p.x, p.y)
                )
            }
        }
    }
}

@Composable
private fun TapRippleOverlay(
    ripple: TapRippleState,
    color: Color,
    onCompleted: () -> Unit
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 850, easing = EaseSmooth)
        )
        onCompleted()
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val t = progress.value
        val radius = (ripple.maxDiameterPx * 0.5f) * t
        val alpha = (1f - t).coerceIn(0f, 1f)
        if (radius > 1f) {
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to color.copy(alpha = 0.14f * alpha),
                    0.7f to Color.Transparent,
                    center = ripple.center,
                    radius = radius
                ),
                radius = radius,
                center = ripple.center
            )
            drawCircle(
                color = color.copy(alpha = alpha),
                radius = radius,
                center = ripple.center,
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
    }
}

@Composable
private fun InstaFlowJellyLogo(
    palette: SplashPalette,
    isCompact: Boolean,
    maxWidthDp: Dp
) {
    val fontSize = remember(maxWidthDp) {
        val scaled = maxWidthDp.value * 0.135f
        scaled.coerceIn(50f, 92f).sp
    }

    val shimmerTransition = rememberInfiniteTransition(label = "flowShimmer")
    val shimmerShift by shimmerTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "flowShimmerShift"
    )

    val letters = remember {
        listOf(
            'I' to false,
            'n' to false,
            's' to false,
            't' to false,
            'a' to false,
            'F' to true,
            'l' to true,
            'o' to true,
            'w' to true
        )
    }

    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.testTag("splash_brand_logo")
    ) {
        letters.forEachIndexed { index, (ch, isFlow) ->
            JellyLetter(
                char = ch,
                index = index,
                isFlow = isFlow,
                fontSize = fontSize,
                palette = palette,
                shimmerProgress = shimmerShift,
                letterSpacingEm = if (isCompact) (-0.02f) else (-0.02f)
            )
        }
    }
}

@Composable
private fun JellyLetter(
    char: Char,
    index: Int,
    isFlow: Boolean,
    fontSize: androidx.compose.ui.unit.TextUnit,
    palette: SplashPalette,
    shimmerProgress: Float,
    letterSpacingEm: Float
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val enterDelayMs = 120 + index * 80
    val enterProgress = remember { Animatable(0f) }
    val squishProgress = remember { Animatable(1f) }
    var isIdle by remember { androidx.compose.runtime.mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(enterDelayMs.toLong())
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 880, easing = EaseElastic)
        )
        isIdle = true
    }

    // Idle continuous liquid wave
    val waveTransition = rememberInfiniteTransition(label = "liquidWave_$index")
    val wavePhase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * PI.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = 4000,
                delayMillis = index * 160,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase_$index"
    )

    val shiftPx = with(density) { 4.5.dp.toPx() }
    val enterTyPx = with(density) { 36.dp.toPx() }

    // Evaluate jellyReveal curve at t in [0, 1]
    val t = enterProgress.value
    val enterAlpha = (t * 2.2f).coerceIn(0f, 1f)
    val enterScaleX: Float
    val enterScaleY: Float
    val enterRot: Float
    val enterY: Float
    when {
        t < 0.45f -> {
            val k = t / 0.45f
            enterScaleX = lerp(0.30f, 0.86f, k)
            enterScaleY = lerp(0.22f, 1.22f, k)
            enterRot = lerp(-7f, 3f, k)
            enterY = lerp(enterTyPx, -enterTyPx * 0.39f, k)
        }
        t < 0.66f -> {
            val k = (t - 0.45f) / 0.21f
            enterScaleX = lerp(0.86f, 1.15f, k)
            enterScaleY = lerp(1.22f, 0.86f, k)
            enterRot = lerp(3f, -2f, k)
            enterY = lerp(-enterTyPx * 0.39f, enterTyPx * 0.14f, k)
        }
        t < 0.84f -> {
            val k = (t - 0.66f) / 0.18f
            enterScaleX = lerp(1.15f, 0.96f, k)
            enterScaleY = lerp(0.86f, 1.04f, k)
            enterRot = lerp(-2f, 0.8f, k)
            enterY = lerp(enterTyPx * 0.14f, -enterTyPx * 0.06f, k)
        }
        else -> {
            val k = (t - 0.84f) / 0.16f
            enterScaleX = lerp(0.96f, 1f, k)
            enterScaleY = lerp(1.04f, 1f, k)
            enterRot = lerp(0.8f, 0f, k)
            enterY = lerp(-enterTyPx * 0.06f, 0f, k)
        }
    }

    val waveTy = if (isIdle) sin(wavePhase) * -shiftPx else 0f
    val waveScaleX = if (isIdle) 1f - 0.015f * sin(wavePhase) else 1f
    val waveScaleY = if (isIdle) 1f + 0.025f * sin(wavePhase) else 1f

    // Squish micro-interaction on tap
    val sq = squishProgress.value
    val sqScaleX = if (sq < 1f) lerp(1.25f, 0.86f, sq) else 1f
    val sqScaleY = if (sq < 1f) lerp(0.72f, 1.18f, sq) else 1f

    val flowBrush = remember(palette, shimmerProgress) {
        val offset = shimmerProgress * 220f
        Brush.linearGradient(
            colors = palette.flowGradient,
            start = Offset(-60f + offset, -20f),
            end = Offset(180f + offset, 180f)
        )
    }

    val splashTokens = AppThemeTokens.current
    val displayFont = if (splashTokens.isVelorisStyle) splashTokens.displayFontFamily else FredokaFontFamily
    val letterStyle = if (isFlow) {
        TextStyle(
            fontFamily = displayFont,
            fontWeight = FontWeight.Bold,
            fontSize = fontSize,
            letterSpacing = letterSpacingEm.em,
            brush = flowBrush,
            shadow = Shadow(
                color = palette.instaShadow,
                offset = Offset(0f, 8f),
                blurRadius = 20f
            )
        )
    } else {
        TextStyle(
            fontFamily = displayFont,
            fontWeight = FontWeight.Bold,
            fontSize = fontSize,
            letterSpacing = letterSpacingEm.em,
            color = palette.instaText,
            shadow = Shadow(
                color = palette.instaShadow,
                offset = Offset(0f, 8f),
                blurRadius = 24f
            )
        )
    }

    val interactionSource = remember { MutableInteractionSource() }
    Text(
        text = char.toString(),
        style = letterStyle,
        modifier = Modifier
            .graphicsLayer {
                alpha = enterAlpha
                translationY = enterY + waveTy
                scaleX = enterScaleX * waveScaleX * sqScaleX
                scaleY = enterScaleY * waveScaleY * sqScaleY
                rotationZ = enterRot
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                scope.launch {
                    squishProgress.snapTo(0f)
                    squishProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = keyframes {
                            durationMillis = 540
                            0f at 0
                            0.45f at 140
                            0.85f at 320
                            1f at 540
                        }
                    )
                }
            }
    )
}

@Composable
private fun CreditBadgePill(
    palette: SplashPalette,
    isCompact: Boolean,
    onOpenInstagram: () -> Unit
) {
    val enterAnim = remember { Animatable(0f) }
    val density = LocalDensity.current
    val slidePx = with(density) { 18.dp.toPx() }

    LaunchedEffect(Unit) {
        delay(1410L)
        enterAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 850, easing = EaseSmooth)
        )
    }

    Row(
        modifier = Modifier
            .testTag("splash_credit_badge")
            .graphicsLayer {
                alpha = enterAnim.value
                translationY = (1f - enterAnim.value) * slidePx
            }
            .clip(CircleShape)
            .background(palette.glassBg)
            .border(1.dp, palette.glassBorder, CircleShape)
            .clickable(onClick = onOpenInstagram)
            .padding(
                horizontal = if (isCompact) 16.dp else 20.dp,
                vertical = if (isCompact) 9.dp else 10.dp
            ),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val creditTokens = AppThemeTokens.current
        Text(
            text = "BUILD BY",
            fontFamily = if (creditTokens.isVelorisStyle) creditTokens.monoFontFamily else PlusJakartaSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = if (isCompact) 11.sp else 12.5.sp,
            letterSpacing = if (isCompact) 0.16f.em else 0.22f.em,
            color = palette.creditMuted
        )
        Text(
            text = "@hasyim56_modder",
            fontFamily = if (creditTokens.isVelorisStyle) creditTokens.monoFontFamily else PlusJakartaSansFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (isCompact) 11.5.sp else 13.sp,
            letterSpacing = if (isCompact) 0.10f.em else 0.14f.em,
            color = palette.creditLink
        )
    }
}

@Composable
private fun BentoSplashGrid(
    palette: SplashPalette,
    isCompact: Boolean
) {
    // Live widget state matching HTML JS timers
    var likeCountTenths by remember { mutableIntStateOf(124) }
    var isBursting by remember { androidx.compose.runtime.mutableStateOf(false) }
    var dlProgress by remember { mutableIntStateOf(0) }
    var dlHoldTicks by remember { mutableIntStateOf(0) }
    var dlDone by remember { androidx.compose.runtime.mutableStateOf(false) }
    var toggleStep by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(3200L)
            isBursting = true
            likeCountTenths += 1
            delay(650L)
            isBursting = false
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(110L)
            if (dlHoldTicks > 0) {
                dlHoldTicks--
                if (dlHoldTicks == 0) {
                    dlProgress = 0
                    dlDone = false
                }
            } else {
                dlProgress = min(100, dlProgress + 4)
                if (dlProgress >= 100) {
                    dlDone = true
                    dlHoldTicks = 18
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(2200L)
            toggleStep = (toggleStep + 1) % 3
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(if (isCompact) 16.dp else 28.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isCompact) {
            // 2x3 responsive bento layout matching @media (max-width: 900px) in HTML reference
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1.1f)
                        .alpha(0.36f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BentoCardShell(
                        palette = palette,
                        enterDelayMs = 100,
                        floatDurationMs = 7200,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        BentoPostContent(
                            palette = palette,
                            likeCountTenths = likeCountTenths,
                            isBursting = isBursting
                        )
                    }
                    BentoCardShell(
                        palette = palette,
                        enterDelayMs = 260,
                        floatDurationMs = 6800,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        BentoReelContent(palette = palette)
                    }
                }

                BentoCardShell(
                    palette = palette,
                    enterDelayMs = 200,
                    floatDurationMs = 8400,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.86f)
                        .alpha(0.55f)
                ) {
                    BentoStoriesContent(palette = palette)
                }

                BentoCardShell(
                    palette = palette,
                    enterDelayMs = 400,
                    floatDurationMs = 7800,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.82f)
                        .alpha(0.36f)
                ) {
                    BentoDownloaderContent(
                        palette = palette,
                        progress = dlProgress,
                        done = dlDone
                    )
                }
            }
        } else {
            // 4x3 full tablet/wide bento layout matching desktop HTML reference
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 1140.dp)
                    .alpha(0.42f),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(2f),
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    BentoCardShell(
                        palette = palette,
                        enterDelayMs = 100,
                        floatDurationMs = 7200,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        BentoPostContent(
                            palette = palette,
                            likeCountTenths = likeCountTenths,
                            isBursting = isBursting
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(2f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        BentoCardShell(
                            palette = palette,
                            enterDelayMs = 200,
                            floatDurationMs = 8400,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            BentoStoriesContent(palette = palette)
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    BentoCardShell(
                        palette = palette,
                        enterDelayMs = 300,
                        floatDurationMs = 6800,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        BentoReelContent(palette = palette)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    BentoCardShell(
                        palette = palette,
                        enterDelayMs = 400,
                        floatDurationMs = 7800,
                        modifier = Modifier
                            .weight(2f)
                            .fillMaxHeight()
                    ) {
                        BentoDownloaderContent(
                            palette = palette,
                            progress = dlProgress,
                            done = dlDone
                        )
                    }
                    BentoCardShell(
                        palette = palette,
                        enterDelayMs = 500,
                        floatDurationMs = 8100,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        BentoSaveReactContent(
                            palette = palette,
                            bookmarkActive = toggleStep == 1,
                            commentActive = toggleStep == 2
                        )
                    }
                    BentoCardShell(
                        palette = palette,
                        enterDelayMs = 600,
                        floatDurationMs = 7500,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        BentoQuickShareContent(
                            palette = palette,
                            copied = toggleStep != 0
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BentoCardShell(
    palette: SplashPalette,
    enterDelayMs: Int,
    floatDurationMs: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val enterAnim = remember { Animatable(0f) }
    val density = LocalDensity.current
    val slidePx = with(density) { 20.dp.toPx() }
    val floatAmplitudePx = with(density) { 7.dp.toPx() }

    LaunchedEffect(Unit) {
        delay(enterDelayMs.toLong())
        enterAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 850, easing = EaseSmooth)
        )
    }

    val floatTransition = rememberInfiniteTransition(label = "bentoFloat_$enterDelayMs")
    val floatOffset by floatTransition.animateFloat(
        initialValue = 0f,
        targetValue = -floatAmplitudePx,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = floatDurationMs / 2, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bentoFloatY_$enterDelayMs"
    )

    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .graphicsLayer {
                alpha = enterAnim.value
                val scale = lerp(0.95f, 1f, enterAnim.value)
                scaleX = scale
                scaleY = scale
                translationY = (1f - enterAnim.value) * slidePx + (enterAnim.value * floatOffset)
            }
            .clip(shape)
            .background(Brush.linearGradient(colors = listOf(palette.cardTop, palette.cardBottom)))
            .border(1.dp, palette.cardBorder, shape)
            .padding(14.dp)
    ) {
        content()
    }
}

@Composable
private fun BentoLabel(
    text: String,
    palette: SplashPalette,
    showDot: Boolean = false
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showDot) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(palette.widgetAccent, CircleShape)
            )
        }
        val labelTokens = AppThemeTokens.current
        Text(
            text = text.uppercase(),
            fontFamily = if (labelTokens.isVelorisStyle) labelTokens.monoFontFamily else PlusJakartaSansFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 10.sp,
            letterSpacing = 0.14f.em,
            color = palette.labelMuted
        )
    }
}

@Composable
private fun BentoPostContent(
    palette: SplashPalette,
    likeCountTenths: Int,
    isBursting: Boolean
) {
    val burstAnim = remember { Animatable(0f) }
    LaunchedEffect(isBursting) {
        if (isBursting) {
            burstAnim.snapTo(0f)
            burstAnim.animateTo(1f, tween(durationMillis = 850, easing = EaseSmooth))
        } else {
            burstAnim.snapTo(0f)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(palette.widgetAccent, palette.labelMuted)
                        )
                    )
                    .padding(1.5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(palette.storyCoreBg)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(palette.skeletonStrong)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.52f)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(palette.skeletonSoft)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(colors = listOf(palette.mediaBgTop, palette.mediaBgBottom)))
                .border(1.dp, palette.mediaBorder, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            val t = burstAnim.value
            val burstAlpha = when {
                !isBursting -> 0f
                t < 0.35f -> t / 0.35f
                t < 0.65f -> 1f
                else -> (1f - (t - 0.65f) / 0.35f).coerceIn(0f, 1f)
            }
            val burstScale = when {
                t < 0.35f -> lerp(0.35f, 1.25f, t / 0.35f)
                t < 0.65f -> lerp(1.25f, 0.95f, (t - 0.35f) / 0.30f)
                else -> lerp(0.95f, 1.18f, (t - 0.65f) / 0.35f)
            }
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = palette.widgetAccent,
                modifier = Modifier
                    .size(40.dp)
                    .graphicsLayer {
                        alpha = burstAlpha
                        scaleX = burstScale
                        scaleY = burstScale
                        translationY = if (t > 0.65f) -10f * ((t - 0.65f) / 0.35f) else 0f
                    }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = palette.textStrong,
                    modifier = Modifier
                        .size(17.dp)
                        .graphicsLayer {
                            val s = if (isBursting) 1.2f else 1f
                            scaleX = s
                            scaleY = s
                        }
                )
                val likeTokens = AppThemeTokens.current
                Text(
                    text = "${likeCountTenths / 10}.${likeCountTenths % 10}K",
                    fontFamily = if (likeTokens.isVelorisStyle) likeTokens.monoFontFamily else PlusJakartaSansFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.5.sp,
                    color = palette.textStrong
                )
            }
            BentoLabel(text = "Post", palette = palette)
        }
    }
}

@Composable
private fun BentoStoriesContent(palette: SplashPalette) {
    val ringSpin = rememberInfiniteTransition(label = "storyRings")
    val angleForward by ringSpin.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringForward"
    )
    val angleReverse by ringSpin.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringReverse"
    )

    val badges = remember { listOf("IG", "HD", "RL", "4K") }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center
    ) {
        BentoLabel(text = "Active Stories", palette = palette, showDot = true)
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            badges.forEachIndexed { idx, code ->
                val ringAngle = if (idx % 2 == 0) angleForward else angleReverse
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier.size(44.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            rotate(ringAngle) {
                                drawCircle(
                                    brush = Brush.sweepGradient(colors = palette.storyRingColors),
                                    radius = size.minDimension * 0.5f
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(palette.storyCoreBg)
                                .border(2.dp, palette.storyCoreBorder, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            val storyTokens = AppThemeTokens.current
                            Text(
                                text = code,
                                fontFamily = if (storyTokens.isVelorisStyle) storyTokens.bodyFontFamily else PlusJakartaSansFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.sp,
                                color = palette.labelMuted
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.52f)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(palette.skeletonSoft)
                    )
                }
            }
        }
    }
}

@Composable
private fun BentoReelContent(palette: SplashPalette) {
    val transition = rememberInfiniteTransition(label = "reelAnim")
    val playPulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "reelPlayPulse"
    )
    val sweepProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "reelSweep"
    )
    val eqPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * PI.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "reelEq"
    )
    val heartFloat by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = EaseSmooth),
            repeatMode = RepeatMode.Restart
        ),
        label = "reelHeartFloat"
    )

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        BentoLabel(text = "Reel Preview", palette = palette, showDot = true)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.verticalGradient(colors = listOf(palette.mediaBgTop, palette.mediaBgBottom)))
                .border(1.dp, palette.mediaBorder, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .graphicsLayer {
                        scaleX = playPulse
                        scaleY = playPulse
                    }
                    .clip(CircleShape)
                    .background(palette.playBg)
                    .border(1.dp, palette.playBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = palette.textStrong,
                    modifier = Modifier.size(20.dp)
                )
            }

            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = palette.textStrong,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 32.dp)
                    .size(12.dp)
                    .graphicsLayer {
                        alpha = if (heartFloat < 0.25f) heartFloat * 3.6f else (1f - heartFloat) * 1.2f
                        translationY = -42f * heartFloat
                        translationX = -6f * heartFloat
                        val s = lerp(0.6f, 1.1f, heartFloat)
                        scaleX = s
                        scaleY = s
                    }
            )

            // 4-bar equalizer
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 10.dp, bottom = 10.dp)
                    .height(18.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                listOf(0f, 0.9f, 1.8f, 0.5f).forEach { phaseOffset ->
                    val ratio = 0.35f + 0.65f * ((sin(eqPhase + phaseOffset) + 1f) * 0.5f)
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .height((17f * ratio).dp)
                            .clip(CircleShape)
                            .background(palette.textStrong.copy(alpha = 0.72f))
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(CircleShape)
                .background(palette.skeletonSoft)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(sweepProgress)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(palette.widgetAccent.copy(alpha = 0.35f), palette.widgetAccent)
                        )
                    )
            )
        }
    }
}

@Composable
private fun BentoDownloaderContent(
    palette: SplashPalette,
    progress: Int,
    done: Boolean
) {
    val arrowTransition = rememberInfiniteTransition(label = "dlArrow")
    val arrowShift by arrowTransition.animateFloat(
        initialValue = -1.5f,
        targetValue = 2.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dlArrowY"
    )

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.mediaBgTop)
                        .border(1.dp, palette.mediaBorder, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = null,
                        tint = palette.textStrong,
                        modifier = Modifier
                            .size(16.dp)
                            .offset(y = arrowShift.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BentoLabel(text = "InstaFlow Downloader", palette = palette)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val dlTokens = AppThemeTokens.current
                        Text(
                            text = if (done) "Saved to Gallery" else "Downloading Reel...",
                            fontFamily = if (dlTokens.isVelorisStyle) dlTokens.bodyFontFamily else PlusJakartaSansFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 11.5.sp,
                            color = palette.textStrong
                        )
                        if (done) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = palette.widgetAccent,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
            val pctTokens = AppThemeTokens.current
            Text(
                text = "$progress%",
                fontFamily = if (pctTokens.isVelorisStyle) pctTokens.monoFontFamily else PlusJakartaSansFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                color = palette.textStrong
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(palette.skeletonSoft)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress / 100f)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(palette.widgetAccent.copy(alpha = 0.45f), palette.widgetAccent)
                        )
                    )
            )
        }
    }
}

@Composable
private fun BentoSaveReactContent(
    palette: SplashPalette,
    bookmarkActive: Boolean,
    commentActive: Boolean
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        BentoLabel(text = "Save & React", palette = palette)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MiniPillIconBox(
                active = bookmarkActive,
                palette = palette
            ) {
                Icon(
                    imageVector = Icons.Outlined.BookmarkBorder,
                    contentDescription = null,
                    tint = if (bookmarkActive) palette.widgetAccent else palette.textStrong,
                    modifier = Modifier.size(18.dp)
                )
            }
            MiniPillIconBox(
                active = commentActive,
                palette = palette
            ) {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = null,
                    tint = if (commentActive) palette.widgetAccent else palette.textStrong,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniPillIconBox(
    active: Boolean,
    palette: SplashPalette,
    icon: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .size(44.dp)
            .graphicsLayer {
                val s = if (active) 1.12f else 1f
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .background(if (active) palette.skeletonStrong else palette.mediaBgTop)
            .border(1.dp, palette.mediaBorder, shape),
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}

@Composable
private fun BentoQuickShareContent(
    palette: SplashPalette,
    copied: Boolean
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        BentoLabel(text = "Quick Share", palette = palette)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.mediaBgTop)
                .border(1.dp, palette.mediaBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Link,
                contentDescription = null,
                tint = palette.textStrong,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            val shareTokens = AppThemeTokens.current
            Text(
                text = if (copied) "Copied!" else "Copy Link",
                fontFamily = if (shareTokens.isVelorisStyle) shareTokens.bodyFontFamily else PlusJakartaSansFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.5.sp,
                color = palette.textStrong
            )
        }
    }
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction.coerceIn(0f, 1f)
