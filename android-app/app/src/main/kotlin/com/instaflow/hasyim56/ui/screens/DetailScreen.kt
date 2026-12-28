package com.instaflow.hasyim56.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.instaflow.hasyim56.domain.model.DownloadRecord
import com.instaflow.hasyim56.domain.model.DownloadStatus
import com.instaflow.hasyim56.subtitle.model.ModelStatusInfo
import com.instaflow.hasyim56.subtitle.model.SubtitleJobState
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import com.instaflow.hasyim56.ui.theme.AppThemeTokens

@Composable
fun DetailScreen(
    record: DownloadRecord?,
    onBack: () -> Unit,
    aiSubtitleSettings: SubtitleSettings = SubtitleSettings(),
    modelStatuses: Map<WhisperModelId, ModelStatusInfo> = emptyMap(),
    subtitleJobState: SubtitleJobState = SubtitleJobState(),
    onDownloadWhisperModel: (WhisperModelId) -> Unit = {},
    onCancelWhisperModelDownload: (WhisperModelId) -> Unit = {},
    onSelectSubtitleOutputType: (SubtitleOutputType) -> Unit = {},
    onStartSubtitle: (Uri, String) -> Unit = { _, _ -> },
    onCancelSubtitle: (String) -> Unit = {},
    showInlineHeader: Boolean = true,
    onScrolledChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val tokens = AppThemeTokens.current
    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 8 } }

    LaunchedEffect(isScrolled) {
        onScrolledChange(isScrolled)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (tokens.isVelorisStyle) androidx.compose.ui.graphics.Color.Transparent else tokens.bgBase)
            .verticalScroll(scrollState)
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (showInlineHeader) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .background(tokens.bgCard, CircleShape)
                        .border(1.dp, tokens.borderSubtle, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = "Media Detail",
                    style = MaterialTheme.typography.headlineSmall,
                    color = tokens.textPrimary
                )
            }
        }

        if (record == null) {
            Text(
                text = "Record not found.",
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textSecondary
            )
        } else {
            if (!record.thumbnailUrl.isNullOrBlank()) {
                val thumbCardShape = RoundedCornerShape(if (tokens.isVelorisStyle) 18.dp else 28.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(214.dp)
                        .clip(thumbCardShape)
                        .background(tokens.bgCard)
                        .border(1.dp, if (tokens.isVelorisStyle) tokens.accentBorderSoft else tokens.borderSubtle, thumbCardShape),
                    contentAlignment = Alignment.Center
                ) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(record.thumbnailUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = "Thumbnail for ${record.postId}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        error = {
                            Icon(
                                imageVector = Icons.Outlined.PlayCircleOutline,
                                contentDescription = null,
                                tint = tokens.accent,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    )
                }
            }

            if (record.status == DownloadStatus.COMPLETED && !record.localUri.isNullOrBlank()) {
                val parsedUri = runCatching { Uri.parse(record.localUri) }.getOrNull()
                if (parsedUri != null) {
                    val mime = when (record.container.lowercase()) {
                        "m4a" -> "audio/mp4"
                        "mp3" -> "audio/mpeg"
                        "opus" -> "audio/opus"
                        "webm" -> "video/webm"
                        "mov" -> "video/quicktime"
                        "jpg", "jpeg" -> "image/jpeg"
                        "png" -> "image/png"
                        "webp" -> "image/webp"
                        else -> "video/mp4"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val actionShape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape
                        Button(
                            onClick = {
                                runCatching {
                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(parsedUri, mime)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(viewIntent)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = actionShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.accent,
                                contentColor = tokens.onAccent
                            )
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("Open Media", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = mime
                                        putExtra(Intent.EXTRA_STREAM, parsedUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share downloaded media"))
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = actionShape,
                            border = if (tokens.isVelorisStyle) BorderStroke(1.dp, tokens.accentBorderSoft) else ButtonDefaults.outlinedButtonBorder(enabled = true),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                            )
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("Share")
                        }
                    }
                }
            }

            val localUri = record.localUri
            if (aiSubtitleSettings.enabled &&
                record.status == DownloadStatus.COMPLETED &&
                !localUri.isNullOrBlank()
            ) {
                DetailAiSubtitleCard(
                    mediaTitle = record.fileName?.takeIf { it.isNotBlank() }
                        ?: "${record.authorHandle}_${record.postId}",
                    sourceUri = localUri,
                    settings = aiSubtitleSettings,
                    modelStatuses = modelStatuses,
                    jobState = subtitleJobState,
                    onDownloadModel = onDownloadWhisperModel,
                    onCancelModelDownload = onCancelWhisperModelDownload,
                    onSelectOutputType = onSelectSubtitleOutputType,
                    onStartSubtitle = onStartSubtitle,
                    onCancelSubtitle = onCancelSubtitle
                )
            }

            val infoCardShape = RoundedCornerShape(if (tokens.isVelorisStyle) 18.dp else 28.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.bgCard, infoCardShape)
                    .border(1.dp, if (tokens.isVelorisStyle) tokens.accentBorderSoft else tokens.borderSubtle, infoCardShape)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DetailRow("Platform", record.platform.label)
                HorizontalDivider(color = tokens.borderSubtle)
                DetailRow("Creator", record.authorHandle)
                HorizontalDivider(color = tokens.borderSubtle)
                DetailRow("Post ID", record.postId)
                HorizontalDivider(color = tokens.borderSubtle)
                DetailRow("Type", record.mediaType.name)
                HorizontalDivider(color = tokens.borderSubtle)
                DetailRow("Format", "${record.formatLabel} (${record.container.uppercase()})")
                HorizontalDivider(color = tokens.borderSubtle)
                DetailRow("Status", "${record.lifecycleStage} (${record.progress}%)")
                HorizontalDivider(color = tokens.borderSubtle)
                val baseSubdir = when {
                    record.container.equals("m4a", ignoreCase = true) ||
                        record.container.equals("mp3", ignoreCase = true) ||
                        record.container.equals("opus", ignoreCase = true) -> "Music/InstaFlow"
                    record.container.lowercase() in setOf("jpg", "jpeg", "png", "webp") -> "Pictures/InstaFlow"
                    else -> "Movies/InstaFlow"
                }
                val folderSubdir = if (!record.subFolder.isNullOrBlank()) {
                    "$baseSubdir/${record.subFolder}"
                } else {
                    baseSubdir
                }
                val fileSizeText = when {
                    record.totalBytes > 0L -> formatMediaSize(record.totalBytes)
                    record.status == DownloadStatus.COMPLETED -> "Ukuran tidak tersedia"
                    record.status == DownloadStatus.FAILED -> "Unavailable"
                    record.status == DownloadStatus.CANCELLED -> "Cancelled"
                    else -> "Pending"
                }
                val storageLocationText = when {
                    record.storageMode == "storage_access_framework" -> {
                        if (!record.subFolder.isNullOrBlank()) "Custom Folder/${record.subFolder}" else "Custom Folder"
                    }
                    record.storageMode == "scoped_mediastore" -> "Device Gallery ($folderSubdir)"
                    record.status == DownloadStatus.FAILED -> "Not saved (download failed)"
                    record.status == DownloadStatus.CANCELLED -> "Not saved (cancelled)"
                    record.status == DownloadStatus.COMPLETED -> "Saved"
                    else -> "Pending"
                }
                DetailRow("File Size", fileSizeText)
                HorizontalDivider(color = tokens.borderSubtle)
                DetailRow("Saved To", storageLocationText)
                if (!record.errorMessage.isNullOrBlank()) {
                    HorizontalDivider(color = tokens.borderSubtle)
                    DetailRow(
                        if (record.status == DownloadStatus.FAILED) "Failure Reason" else "Status Note",
                        record.errorMessage
                    )
                }
                HorizontalDivider(color = tokens.borderSubtle)
                DetailRow("Source Link", record.normalizedUrl)
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    val tokens = AppThemeTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tokens.textSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textPrimary
        )
    }
}
