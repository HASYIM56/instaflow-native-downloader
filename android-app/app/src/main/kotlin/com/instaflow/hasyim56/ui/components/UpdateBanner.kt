package com.instaflow.hasyim56.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instaflow.hasyim56.R
import com.instaflow.hasyim56.core.update.UpdateReleaseInfo
import com.instaflow.hasyim56.ui.navigation.M3EmphasizedEasing
import com.instaflow.hasyim56.ui.navigation.M3StandardEasing
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import java.util.Locale

/**
 * Native update notification bar integrated seamlessly with InstaFlow's theme tokens
 * (Pitch Black, Soft Charcoal, Minimal White, Dark Silver, and Veloris Obsidian Gold).
 *
 * Appears strictly when a newer valid SemVer GitHub release exists and has not been dismissed.
 */
@Composable
fun UpdateNotificationBanner(
    visible: Boolean,
    release: UpdateReleaseInfo?,
    onViewUpdate: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible && release != null,
        enter = fadeIn(tween(220, easing = M3EmphasizedEasing)) +
            expandVertically(tween(260, easing = M3EmphasizedEasing)),
        exit = fadeOut(tween(160, easing = M3StandardEasing)) +
            shrinkVertically(tween(200, easing = M3StandardEasing)),
        modifier = modifier
    ) {
        release?.let { info ->
            val tokens = AppThemeTokens.current
            val cardShape = RoundedCornerShape(
                when {
                    tokens.isVelorisStyle -> 16.dp
                    tokens.isMintStyle -> 20.dp
                    else -> 22.dp
                }
            )
            val buttonShape = when {
                tokens.isVelorisStyle -> RoundedCornerShape(10.dp)
                tokens.isMintStyle -> RoundedCornerShape(14.dp)
                else -> CircleShape
            }
            val borderColor = when {
                tokens.isVelorisStyle -> tokens.accentBorder
                tokens.isMintStyle -> tokens.accentBorderSoft
                tokens.isCartoonStyle -> tokens.borderMedium
                else -> tokens.borderMedium
            }
            val bgBrush = when {
                tokens.isVelorisStyle -> Brush.verticalGradient(
                    colors = listOf(Color(0x24E5BE5C), tokens.bgCard, tokens.bgElevated)
                )
                tokens.isMintStyle -> Brush.verticalGradient(
                    colors = listOf(tokens.bgCardHover, tokens.bgCard)
                )
                tokens.isCartoonStyle -> Brush.verticalGradient(
                    colors = listOf(tokens.bgCardHover, tokens.bgCard)
                )
                else -> Brush.verticalGradient(
                    colors = listOf(tokens.bgElevated, tokens.bgCard)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(cardShape)
                    .background(bgBrush, cardShape)
                    .border(if (tokens.isCartoonStyle) 1.5.dp else 1.dp, borderColor, cardShape)
                    .testTag("update_notification_banner")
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
                                        tokens.accentCream.copy(alpha = 0.55f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(if (tokens.isVelorisStyle) 10.dp else 12.dp))
                                .background(if (tokens.isVelorisStyle || tokens.isMintStyle) tokens.accentTint else tokens.bgPill)
                                .border(
                                    1.dp,
                                    if (tokens.isVelorisStyle || tokens.isMintStyle) tokens.accentBorderSoft else tokens.borderSubtle,
                                    RoundedCornerShape(if (tokens.isVelorisStyle) 10.dp else 12.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SystemUpdateAlt,
                                contentDescription = null,
                                tint = if (tokens.isVelorisStyle) tokens.accentCream else tokens.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(id = R.string.update_banner_title, info.displayTag),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                ),
                                color = tokens.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("update_banner_headline")
                            )

                            val metaLine = buildString {
                                val normalizedTitle = info.title.trim()
                                val shouldShowTitle = normalizedTitle.isNotEmpty() &&
                                    !normalizedTitle.equals(info.displayTag, ignoreCase = true) &&
                                    !normalizedTitle.equals("Rilis ${info.displayTag}", ignoreCase = true)
                                if (shouldShowTitle) {
                                    append(normalizedTitle)
                                }
                                info.selectApkForAbis(Build.SUPPORTED_ABIS.toList())?.takeIf { it.sizeBytes > 0L }?.let { asset ->
                                    if (isNotEmpty()) append(" · ")
                                    append(asset.name)
                                    append(" (")
                                    append(formatBytesCompact(asset.sizeBytes))
                                    append(")")
                                }
                            }
                            if (metaLine.isNotEmpty()) {
                                Text(
                                    text = metaLine,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (info.description.isNotBlank()) {
                                Text(
                                    text = info.description,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 12.sp,
                                        lineHeight = 16.5.sp
                                    ),
                                    color = tokens.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("update_banner_dismiss_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(id = R.string.update_banner_dismiss_cd),
                                tint = tokens.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 46.dp, end = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(buttonShape)
                                .background(tokens.accent)
                                .clickable { onViewUpdate(info.htmlUrl) }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                                .testTag("update_banner_view_button"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(id = R.string.update_banner_view_action),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                ),
                                color = tokens.onAccent,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                tint = tokens.onAccent,
                                modifier = Modifier.size(13.dp)
                            )
                        }

                        info.publishedAt?.take(10)?.takeIf { it.isNotBlank() }?.let { dateStr ->
                            Text(
                                text = dateStr,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = tokens.textTertiary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytesCompact(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
}
