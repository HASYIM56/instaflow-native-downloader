package com.instaflow.hasyim56.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import com.instaflow.hasyim56.ui.theme.CartoonMascotBadge
import com.instaflow.hasyim56.ui.theme.TactileActionButton
import com.instaflow.hasyim56.ui.theme.TactileSurfaceCard

@Composable
fun OnboardingScreen(
    darkTheme: Boolean = true,
    onContinue: () -> Unit
) {
    val tokens = AppThemeTokens.current
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }

    val heroScale by animateFloatAsState(
        targetValue = if (revealed) 1f else 0.92f,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "heroScale"
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(480),
        label = "contentAlpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.bgBase)
    ) {
        // Subtle organic background blobs inspired by mochi.ui
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = tokens.blobTint,
                radius = size.width * 0.55f,
                center = Offset(size.width * 0.1f, size.height * 0.08f)
            )
            drawCircle(
                color = tokens.blobTint,
                radius = size.width * 0.45f,
                center = Offset(size.width * 0.92f, size.height * 0.85f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp)
                .alpha(contentAlpha),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Showcase Window Card matching reference hero card
            TactileSurfaceCard(
                cornerRadius = 32.dp,
                highlighted = true,
                modifier = Modifier.scale(heroScale)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .background(tokens.pastelMint, CircleShape)
                            )
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .background(tokens.pastelLilac, CircleShape)
                            )
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .background(tokens.pastelPeach, CircleShape)
                            )
                        }
                        Text(
                            text = "instaflow",
                            style = MaterialTheme.typography.labelMedium,
                            color = tokens.textSecondary,
                            modifier = Modifier
                                .background(tokens.bgPill, CircleShape)
                                .border(1.dp, tokens.borderSubtle, CircleShape)
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }

                    // Companion Card with Modern Cartoon Mascot
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tokens.bgElevated, RoundedCornerShape(24.dp))
                            .border(1.dp, tokens.borderSubtle, RoundedCornerShape(24.dp))
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CartoonMascotBadge(size = 64.dp, animate = true)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "Clean & Effortless",
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.textPrimary
                            )
                            Text(
                                text = "Save public Instagram reels, posts, and audio cleanly to your device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .background(tokens.bgPill, CircleShape)
                        .border(1.dp, tokens.borderSubtle, CircleShape)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(tokens.accent, CircleShape)
                    )
                    Text(
                        text = "Media Downloader",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.accentSoft
                    )
                }

                Text(
                    text = "Save your favorite moments.",
                    style = MaterialTheme.typography.displaySmall,
                    color = tokens.textPrimary
                )
                Text(
                    text = "Preview media details, pick your preferred video or audio quality, and download reliably in the background.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.bgCard, RoundedCornerShape(28.dp))
                    .border(1.dp, tokens.borderSubtle, RoundedCornerShape(28.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                FeatureRow(
                    icon = Icons.Outlined.HighQuality,
                    title = "Flexible Video & Audio",
                    subtitle = "Choose from 1080p HD down to 240p or extract crisp M4A audio."
                )
                FeatureRow(
                    icon = Icons.Outlined.NotificationsActive,
                    title = "Background Progress",
                    subtitle = "Track live progress with instant pause, retry, and completion alerts."
                )
                FeatureRow(
                    icon = Icons.Outlined.Shield,
                    title = "Private & Secure",
                    subtitle = "Optional fingerprint lock and flexible folder saving on your device."
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

            TactileActionButton(
                onClick = onContinue,
                height = 54.dp
            ) {
                Text(
                    text = "Get Started",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.size(8.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun FeatureRow(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    val tokens = AppThemeTokens.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(tokens.bgElevated, RoundedCornerShape(14.dp))
                .border(1.dp, tokens.borderSubtle, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tokens.accent,
                modifier = Modifier.size(19.dp)
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.textSecondary
            )
        }
    }
}
