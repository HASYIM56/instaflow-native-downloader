package com.instaflow.hasyim56.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import com.instaflow.hasyim56.ui.theme.TactileSurfaceCard

private enum class HistoryFilterTab(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    COMPLETED("Completed"),
    STOPPED("Stopped")
}

@Composable
fun HistoryScreen(
    records: List<DownloadRecord>,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    onSelectRecord: (String) -> Unit,
    showInlineTitle: Boolean = true,
    scrollToTopTrigger: Int = 0,
    onScrolledChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val tokens = AppThemeTokens.current
    var activeFilter by remember { mutableStateOf(HistoryFilterTab.ALL) }
    val listState = rememberLazyListState()
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 8
        }
    }

    LaunchedEffect(isScrolled) {
        onScrolledChange(isScrolled)
    }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            listState.animateScrollToItem(0)
        }
    }

    val filteredRecords = remember(records, activeFilter) {
        when (activeFilter) {
            HistoryFilterTab.ALL -> records
            HistoryFilterTab.ACTIVE -> records.filter {
                it.status == DownloadStatus.QUEUED ||
                    it.status == DownloadStatus.FETCHING ||
                    it.status == DownloadStatus.PROCESSING
            }
            HistoryFilterTab.COMPLETED -> records.filter { it.status == DownloadStatus.COMPLETED }
            HistoryFilterTab.STOPPED -> records.filter {
                it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (tokens.isVelorisStyle) androidx.compose.ui.graphics.Color.Transparent else tokens.bgBase)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (showInlineTitle || records.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (showInlineTitle) "Activity" else "${records.size} total downloads",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary
                    )
                    if (showInlineTitle) {
                        Text(
                            text = "Download History",
                            style = MaterialTheme.typography.headlineSmall,
                            color = tokens.textPrimary
                        )
                    }
                }
                if (records.isNotEmpty()) {
                    val clearShape = if (tokens.isVelorisStyle) RoundedCornerShape(10.dp) else CircleShape
                    Text(
                        text = "Clear all",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.textSecondary,
                        modifier = Modifier
                            .clip(clearShape)
                            .background(if (tokens.isVelorisStyle) tokens.accentTintSoft else tokens.bgCard)
                            .border(1.dp, if (tokens.isVelorisStyle) tokens.accentBorderSoft else tokens.borderSubtle, clearShape)
                            .clickable(onClick = onClearAll)
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // Bento stats summary row (inspired by stats-grid in Dark Silver template)
        if (records.isNotEmpty()) {
            val completedCount = records.count { it.status == DownloadStatus.COMPLETED }
            val activeCount = records.count {
                it.status == DownloadStatus.QUEUED ||
                    it.status == DownloadStatus.FETCHING ||
                    it.status == DownloadStatus.PROCESSING
            }
            val completionRatio = (completedCount.toFloat() / records.size.coerceAtLeast(1)).coerceIn(0f, 1f)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val statCorner = if (tokens.isVelorisStyle) 14.dp else 22.dp
                TactileSurfaceCard(
                    modifier = Modifier.weight(1f),
                    cornerRadius = statCorner,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .background(
                                        if (tokens.isVelorisStyle) tokens.success.copy(alpha = 0.14f) else tokens.pastelMint,
                                        RoundedCornerShape(if (tokens.isVelorisStyle) 8.dp else 10.dp)
                                    )
                                    .then(
                                        if (tokens.isVelorisStyle) {
                                            Modifier.border(1.dp, tokens.success.copy(alpha = 0.32f), RoundedCornerShape(8.dp))
                                        } else Modifier
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "✓",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (tokens.isVelorisStyle) tokens.success else androidx.compose.ui.graphics.Color(0xFF101115)
                                )
                            }
                            Text(
                                text = "Completed",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.textSecondary
                            )
                        }
                        Text(
                            text = "$completedCount/${records.size}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = tokens.textPrimary
                        )
                        LinearProgressIndicator(
                            progress = { completionRatio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = if (tokens.isVelorisStyle) tokens.success else tokens.pastelMint,
                            trackColor = if (tokens.isVelorisStyle) tokens.bgVoid else tokens.bgPill
                        )
                    }
                }

                TactileSurfaceCard(
                    modifier = Modifier.weight(1f),
                    cornerRadius = statCorner,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .background(
                                        if (tokens.isVelorisStyle) tokens.accentTint else tokens.pastelLilac,
                                        RoundedCornerShape(if (tokens.isVelorisStyle) 8.dp else 10.dp)
                                    )
                                    .then(
                                        if (tokens.isVelorisStyle) {
                                            Modifier.border(1.dp, tokens.accentBorderSoft, RoundedCornerShape(8.dp))
                                        } else Modifier
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "↓",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (tokens.isVelorisStyle) tokens.accentSoft else androidx.compose.ui.graphics.Color(0xFF101115)
                                )
                            }
                            Text(
                                text = if (activeCount > 0) "Running" else "Queue",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.textSecondary
                            )
                        }
                        Text(
                            text = activeCount.toString(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = tokens.textPrimary
                        )
                        LinearProgressIndicator(
                            progress = { if (activeCount > 0) 0.7f else 0f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = if (tokens.isVelorisStyle) tokens.accent else tokens.pastelLilac,
                            trackColor = if (tokens.isVelorisStyle) tokens.bgVoid else tokens.bgPill
                        )
                    }
                }
            }
        }

        // Category Filter Pills matching mochi.ui
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HistoryFilterTab.entries.forEach { tab ->
                val selected = tab == activeFilter
                val chipShape = if (tokens.isVelorisStyle) RoundedCornerShape(10.dp) else CircleShape
                Text(
                    text = if (tab == HistoryFilterTab.ALL) "${tab.label} (${records.size})" else tab.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = when {
                        selected && tokens.isVelorisStyle -> tokens.accentCream
                        selected -> tokens.onAccent
                        else -> tokens.textSecondary
                    },
                    modifier = Modifier
                        .clip(chipShape)
                        .background(
                            when {
                                selected && tokens.isVelorisStyle -> tokens.accentTint
                                selected -> tokens.accent
                                else -> tokens.bgCard
                            }
                        )
                        .border(
                            1.dp,
                            when {
                                selected && tokens.isVelorisStyle -> tokens.accentBorder
                                selected -> tokens.accent
                                else -> tokens.borderSubtle
                            },
                            chipShape
                        )
                        .clickable { activeFilter = tab }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        if (filteredRecords.isEmpty()) {
            val emptyShape = RoundedCornerShape(if (tokens.isVelorisStyle) 18.dp else 28.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.bgCard, emptyShape)
                    .border(1.dp, tokens.borderSubtle, emptyShape)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(tokens.bgElevated, CircleShape)
                        .border(1.dp, tokens.borderSubtle, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DownloadDone,
                        contentDescription = null,
                        tint = tokens.accent,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Text(
                    text = if (records.isEmpty()) "No downloads yet" else "No matching items",
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.textPrimary
                )
                Text(
                    text = if (records.isEmpty()) {
                        "Downloaded media and active tasks will appear here."
                    } else {
                        "Try choosing another filter above."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filteredRecords, key = { it.id }) { item ->
                    val animatedProgress by animateFloatAsState(
                        targetValue = (item.progress / 100f).coerceIn(0f, 1f),
                        label = "downloadProgress_${item.id}"
                    )

                    val recordShape = RoundedCornerShape(if (tokens.isVelorisStyle) 18.dp else 24.dp)
                    val thumbShape = RoundedCornerShape(if (tokens.isVelorisStyle) 12.dp else 16.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(recordShape)
                            .background(tokens.bgCard)
                            .border(1.dp, tokens.borderSubtle, recordShape)
                            .clickable { onSelectRecord(item.id) }
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(thumbShape)
                                    .background(tokens.bgElevated)
                                    .border(1.dp, if (tokens.isVelorisStyle) tokens.borderMedium else tokens.borderSubtle, thumbShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!item.thumbnailUrl.isNullOrBlank()) {
                                    SubcomposeAsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(item.thumbnailUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = "Thumbnail for ${item.postId}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                        error = {
                                            MediaKindIcon(
                                                isAudio = item.container.equals("m4a", ignoreCase = true) ||
                                                    item.container.equals("mp3", ignoreCase = true) ||
                                                    item.container.equals("opus", ignoreCase = true),
                                                isImage = item.container.lowercase() in setOf("jpg", "jpeg", "png", "webp")
                                            )
                                        }
                                    )
                                } else {
                                    MediaKindIcon(
                                        isAudio = item.container.equals("m4a", ignoreCase = true) ||
                                            item.container.equals("mp3", ignoreCase = true) ||
                                            item.container.equals("opus", ignoreCase = true),
                                        isImage = item.container.lowercase() in setOf("jpg", "jpeg", "png", "webp")
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = item.fileName ?: "${item.mediaType.name} · ${item.postId}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val platformPrefix = when (item.platform) {
                                    MediaPlatform.TIKTOK -> "TikTok · "
                                    MediaPlatform.FACEBOOK -> "Facebook · "
                                    MediaPlatform.YOUTUBE -> "YouTube · "
                                    MediaPlatform.INSTAGRAM -> ""
                                }
                                val sizeSummary = if (item.totalBytes > 0L) {
                                    " · ${formatMediaSize(item.totalBytes)}"
                                } else ""
                                Text(
                                    text = "$platformPrefix${item.formatLabel}$sizeSummary",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = tokens.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val statusColor = when (item.status) {
                                    DownloadStatus.COMPLETED -> tokens.success
                                    DownloadStatus.FAILED -> tokens.error
                                    DownloadStatus.CANCELLED -> tokens.warning
                                    else -> tokens.accent
                                }
                                Text(
                                    text = item.lifecycleStage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor
                                )
                            }

                            when (item.status) {
                                DownloadStatus.QUEUED,
                                DownloadStatus.FETCHING,
                                DownloadStatus.PROCESSING -> {
                                    TextButton(onClick = { onCancel(item.id) }) {
                                        Text("Cancel")
                                    }
                                }
                                DownloadStatus.FAILED,
                                DownloadStatus.CANCELLED -> {
                                    TextButton(onClick = { onRetry(item.id) }) {
                                        Text("Retry")
                                    }
                                }
                                DownloadStatus.COMPLETED -> {
                                    TextButton(onClick = { onDelete(item.id) }) {
                                        Text("Remove")
                                    }
                                }
                            }
                        }

                        if (item.status == DownloadStatus.QUEUED ||
                            item.status == DownloadStatus.FETCHING ||
                            item.status == DownloadStatus.PROCESSING
                        ) {
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                                color = tokens.accent,
                                trackColor = if (tokens.isVelorisStyle) tokens.bgVoid else tokens.bgElevated
                            )
                            val transferred = if (item.totalBytes > 0L) {
                                "${item.progress}% · ${formatMediaSize(item.bytesDownloaded.coerceAtLeast(0L)).replace("Size pending", "0 B")} / ${formatMediaSize(item.totalBytes)}"
                            } else {
                                "${item.progress}%"
                            }
                            Text(
                                text = transferred,
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.textSecondary
                            )
                        }

                        if (item.errorMessage != null) {
                            Text(
                                text = item.errorMessage,
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaKindIcon(isAudio: Boolean, isImage: Boolean = false) {
    val tokens = AppThemeTokens.current
    val icon = when {
        isAudio -> Icons.Outlined.AudioFile
        isImage -> Icons.Outlined.Image
        else -> Icons.Outlined.Movie
    }
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tokens.accent,
        modifier = Modifier.size(22.dp)
    )
}
