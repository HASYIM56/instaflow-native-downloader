package com.instaflow.hasyim56.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.instaflow.hasyim56.subtitle.model.AsrEngine
import com.instaflow.hasyim56.subtitle.model.ModelState
import com.instaflow.hasyim56.subtitle.model.ModelStatusInfo
import com.instaflow.hasyim56.subtitle.model.SubtitleFormat
import com.instaflow.hasyim56.subtitle.model.SubtitleJobState
import com.instaflow.hasyim56.subtitle.model.SubtitleLanguage
import com.instaflow.hasyim56.subtitle.model.SubtitleMode
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import com.instaflow.hasyim56.subtitle.model.SubtitlePipelineStage
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrNativeBridge
import com.instaflow.hasyim56.subtitle.tinyasr.TinyAsrSpec
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import java.util.Locale

@Composable
fun AiSubtitleSettingsCard(
    settings: SubtitleSettings,
    modelStatuses: Map<WhisperModelId, ModelStatusInfo>,
    storageUsageBytes: Long,
    onSettingsUpdated: (SubtitleSettings) -> Unit,
    onDownloadModel: (WhisperModelId) -> Unit,
    onCancelModelDownload: (WhisperModelId) -> Unit,
    onDeleteModel: (WhisperModelId) -> Unit
) {
    val tokens = AppThemeTokens.current
    val effectiveModel = settings.effectiveModel()
    val effectiveStatus = modelStatuses[effectiveModel]
    val plan = settings.resolveLanguagePlan()

    val cardShape = RoundedCornerShape(if (tokens.isVelorisStyle) 18.dp else 28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.bgCard, cardShape)
            .border(1.dp, if (tokens.isVelorisStyle) tokens.accentBorderSoft else tokens.borderSubtle, cardShape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
                    imageVector = Icons.Outlined.ClosedCaption,
                    contentDescription = null,
                    tint = tokens.accent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "AI Subtitle",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary
                )
            }
            Text(
                text = if (settings.enabled) "ON" else "OFF",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (settings.enabled) tokens.accent else tokens.textTertiary
            )
        }

        SettingToggleRow(
            title = "Aktifkan AI Subtitle",
            subtitle = if (settings.enabled) {
                "Transkripsi & terjemahan lokal Whisper.cpp aktif. Model hanya diunduh saat Anda memilih mengunduhnya."
            } else {
                "Nonaktif — downloader berjalan normal tanpa proses Whisper atau unduhan model."
            },
            checked = settings.enabled,
            switchTestTag = "ai_subtitle_switch",
            onCheckedChange = { enabled ->
                onSettingsUpdated(settings.copy(enabled = enabled))
            }
        )

        AnimatedVisibility(
            visible = settings.enabled,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                HorizontalDivider(color = tokens.borderSubtle)

                // Mode Transkripsi
                Text(
                    text = "Mode Transkripsi & Terjemahan",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = tokens.textPrimary
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SubtitleMode.entries.forEach { mode ->
                        val selected = settings.mode == mode
                        val modeShape = RoundedCornerShape(if (tokens.isVelorisStyle) 12.dp else 16.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("subtitle_mode_${mode.id}")
                                .clip(modeShape)
                                .background(
                                    when {
                                        selected && tokens.isVelorisStyle -> tokens.accentTint
                                        selected -> tokens.bgPill
                                        else -> tokens.bgElevated
                                    }
                                )
                                .border(
                                    1.dp,
                                    when {
                                        selected && tokens.isVelorisStyle -> tokens.accentBorder
                                        selected -> tokens.borderStrong
                                        else -> tokens.borderSubtle
                                    },
                                    modeShape
                                )
                                .clickable {
                                    val updated = when (mode) {
                                        SubtitleMode.EN_TO_ID -> settings.copy(
                                            mode = mode,
                                            sourceLanguage = SubtitleLanguage.ENGLISH,
                                            targetLanguage = SubtitleLanguage.INDONESIAN
                                        )
                                        SubtitleMode.ID_TO_EN -> settings.copy(
                                            mode = mode,
                                            sourceLanguage = SubtitleLanguage.INDONESIAN,
                                            targetLanguage = SubtitleLanguage.ENGLISH
                                        )
                                        SubtitleMode.AUTO_DETECT -> settings.copy(
                                            mode = mode,
                                            sourceLanguage = SubtitleLanguage.AUTO
                                        )
                                        SubtitleMode.ORIGINAL_ONLY -> settings.copy(
                                            mode = mode
                                        )
                                        SubtitleMode.MANUAL -> settings.copy(mode = mode)
                                    }
                                    onSettingsUpdated(updated)
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = tokens.textPrimary
                                )
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.textSecondary
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = "Selected",
                                    tint = tokens.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Auto-detect optional translation toggle
                if (settings.mode == SubtitleMode.AUTO_DETECT) {
                    SettingToggleRow(
                        title = "Terjemahkan Hasil Auto-Detect",
                        subtitle = "Terjemahkan hasil deteksi otomatis ke bahasa target",
                        checked = settings.translateOutputInAutoMode,
                        onCheckedChange = { translate ->
                            onSettingsUpdated(settings.copy(translateOutputInAutoMode = translate))
                        }
                    )
                }

                // Language selectors (shown clearly and synced with mode)
                if (settings.mode == SubtitleMode.ORIGINAL_ONLY || settings.mode == SubtitleMode.MANUAL) {
                    LanguageChipRow(
                        label = "Bahasa Sumber",
                        options = SubtitleLanguage.entries,
                        selected = settings.sourceLanguage,
                        onSelect = { lang ->
                            onSettingsUpdated(settings.copy(sourceLanguage = lang))
                        }
                    )
                }

                if (settings.mode == SubtitleMode.MANUAL ||
                    (settings.mode == SubtitleMode.AUTO_DETECT && settings.translateOutputInAutoMode)
                ) {
                    LanguageChipRow(
                        label = "Bahasa Target Terjemahan",
                        options = listOf(SubtitleLanguage.INDONESIAN, SubtitleLanguage.ENGLISH),
                        selected = if (settings.targetLanguage == SubtitleLanguage.AUTO) {
                            SubtitleLanguage.INDONESIAN
                        } else {
                            settings.targetLanguage
                        },
                        onSelect = { lang ->
                            onSettingsUpdated(settings.copy(targetLanguage = lang))
                        }
                    )
                }

                // Active Plan Summary
                Text(
                    text = "Rencana aktif: Sumber=${plan.sourceLanguage.displayName} · " +
                        if (plan.translateRequested && plan.targetLanguage != null) {
                            "Target=${plan.targetLanguage.displayName}"
                        } else {
                            "Tanpa terjemahan"
                        },
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.textSecondary
                )

                HorizontalDivider(color = tokens.borderSubtle)

                // Jenis Output Video/Subtitle (Hard Subtitle / Soft Subtitle / File Saja)
                Text(
                    text = "Jenis Output Video & Subtitle",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = tokens.textPrimary
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SubtitleOutputType.entries.forEach { outType ->
                        val selected = settings.outputType == outType
                        val outShape = RoundedCornerShape(if (tokens.isVelorisStyle) 12.dp else 16.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("subtitle_output_type_${outType.id}")
                                .clip(outShape)
                                .background(
                                    when {
                                        selected && tokens.isVelorisStyle -> tokens.accentTint
                                        selected -> tokens.bgPill
                                        else -> tokens.bgElevated
                                    }
                                )
                                .border(
                                    1.dp,
                                    when {
                                        selected && tokens.isVelorisStyle -> tokens.accentBorder
                                        selected -> tokens.borderStrong
                                        else -> tokens.borderSubtle
                                    },
                                    outShape
                                )
                                .clickable { onSettingsUpdated(settings.copy(outputType = outType)) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = outType.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = tokens.textPrimary
                                )
                                Text(
                                    text = outType.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.textSecondary
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = "Selected output type",
                                    tint = tokens.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = tokens.borderSubtle)

                // Subtitle Format (.srt / .vtt)
                Text(
                    text = "Format File Subtitle (.srt / .vtt)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = tokens.textPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SubtitleFormat.entries.forEach { fmt ->
                        val selected = settings.format == fmt
                        val fmtChipShape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(fmtChipShape)
                                .background(
                                    when {
                                        selected && tokens.isVelorisStyle -> tokens.accentTint
                                        selected -> tokens.accent
                                        else -> tokens.bgElevated
                                    }
                                )
                                .border(
                                    1.dp,
                                    when {
                                        selected && tokens.isVelorisStyle -> tokens.accentBorder
                                        selected -> tokens.accent
                                        else -> tokens.borderSubtle
                                    },
                                    fmtChipShape
                                )
                                .clickable { onSettingsUpdated(settings.copy(format = fmt)) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = fmt.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    selected && tokens.isVelorisStyle -> tokens.accentCream
                                    selected -> tokens.onAccent
                                    else -> tokens.textSecondary
                                }
                            )
                        }
                    }
                }

                HorizontalDivider(color = tokens.borderSubtle)

                // Whisper Model Selector + On-Demand Download Management
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Model Whisper Lokal",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "Terpakai: ${formatBytesShort(storageUsageBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary
                    )
                }

                if (effectiveModel != settings.modelId) {
                    Text(
                        text = "Mode ini membutuhkan model multilingual; otomatis menggunakan ${effectiveModel.displayName}.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.accent
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WhisperModelId.entries.forEach { model ->
                        val status = modelStatuses[model]
                        val selected = settings.modelId == model
                        val supportsPlan = !plan.requiresMultilingualModel || model.isMultilingual
                        ModelOptionRow(
                            model = model,
                            status = status,
                            selected = selected,
                            compatibleWithMode = supportsPlan,
                            onSelect = { onSettingsUpdated(settings.copy(modelId = model)) },
                            onDownload = { onDownloadModel(model) },
                            onCancelDownload = { onCancelModelDownload(model) },
                            onDelete = { onDeleteModel(model) }
                        )
                    }
                }

                if (effectiveStatus?.state == ModelState.READY) {
                    Text(
                        text = "Model siap digunakan secara offline (${effectiveModel.fileName}).",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.success
                    )
                }

                if (effectiveModel.engine == AsrEngine.TINY_ASR) {
                    val context = LocalContext.current
                    Text(
                        text = "TinyASR Lightweight: ${TinyAsrSpec.LICENSE_SUMMARY}. Auto-detect memakai tinylid bila tersedia atau fallback Bahasa Indonesia (id). Ketuk untuk info lisensi.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textTertiary,
                        modifier = Modifier.clickable {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(TinyAsrSpec.REPO_URL))
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguageChipRow(
    label: String,
    options: List<SubtitleLanguage>,
    selected: SubtitleLanguage,
    onSelect: (SubtitleLanguage) -> Unit
) {
    val tokens = AppThemeTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tokens.textSecondary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { lang ->
                val active = lang == selected
                val langChipShape = if (tokens.isVelorisStyle) RoundedCornerShape(10.dp) else CircleShape
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(langChipShape)
                        .background(
                            when {
                                active && tokens.isVelorisStyle -> tokens.accentTint
                                active -> tokens.accent
                                else -> tokens.bgElevated
                            }
                        )
                        .border(
                            1.dp,
                            when {
                                active && tokens.isVelorisStyle -> tokens.accentBorder
                                active -> tokens.accent
                                else -> tokens.borderSubtle
                            },
                            langChipShape
                        )
                        .clickable { onSelect(lang) }
                        .padding(vertical = 8.dp, horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = lang.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            active && tokens.isVelorisStyle -> tokens.accentCream
                            active -> tokens.onAccent
                            else -> tokens.textSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelOptionRow(
    model: WhisperModelId,
    status: ModelStatusInfo?,
    selected: Boolean,
    compatibleWithMode: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDelete: () -> Unit
) {
    val tokens = AppThemeTokens.current
    val state = status?.state ?: ModelState.NOT_DOWNLOADED
    val statusLabel = when (state) {
        ModelState.READY -> "Siap (${formatBytesShort(model.sizeBytes)})"
        ModelState.DOWNLOADING -> formatModelDownloadStatus(status)
        ModelState.VERIFYING -> status?.statusMessage ?: "Memverifikasi ukuran & SHA-256..."
        ModelState.CORRUPTED -> "File rusak · Unduh ulang"
        ModelState.ERROR -> status?.errorMessage ?: "Gagal mengunduh"
        ModelState.NOT_DOWNLOADED -> "Belum diunduh (${formatBytesShort(model.sizeBytes)})"
    }

    val modelShape = RoundedCornerShape(if (tokens.isVelorisStyle) 12.dp else 18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(modelShape)
            .background(
                when {
                    selected && tokens.isVelorisStyle -> tokens.accentTint
                    selected -> tokens.bgPill
                    else -> tokens.bgElevated
                }
            )
            .border(
                1.dp,
                when {
                    selected && tokens.isVelorisStyle -> tokens.accentBorder
                    selected -> tokens.borderStrong
                    else -> tokens.borderSubtle
                },
                modelShape
            )
            .clickable(onClick = onSelect)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = model.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary
                    )
                    if (status?.isRecommendedForDevice == true) {
                        Text(
                            text = "Disarankan",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.accent
                        )
                    }
                }
                Text(
                    text = model.recommendedUse,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textSecondary
                )
                if (model.engine == AsrEngine.TINY_ASR) {
                    Text(
                        text = "Lisensi: ${model.licenseSummary} · Bahasa: id, en",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textTertiary
                    )
                }
                if (!compatibleWithMode) {
                    Text(
                        text = "Hanya English (mode aktif memerlukan model multilingual)",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.warning
                    )
                }
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = when (state) {
                        ModelState.READY -> tokens.success
                        ModelState.ERROR, ModelState.CORRUPTED -> tokens.error
                        else -> tokens.textSecondary
                    }
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "Selected model",
                    tint = tokens.accent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (state == ModelState.DOWNLOADING || state == ModelState.VERIFYING) {
            LinearProgressIndicator(
                progress = { ((status?.progressPercent ?: 0) / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape),
                color = tokens.accent,
                trackColor = tokens.bgCard
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (state) {
                ModelState.NOT_DOWNLOADED, ModelState.CORRUPTED, ModelState.ERROR -> {
                    OutlinedButton(
                        onClick = onDownload,
                        shape = if (tokens.isVelorisStyle) RoundedCornerShape(10.dp) else CircleShape,
                        border = if (tokens.isVelorisStyle) BorderStroke(1.dp, tokens.accentBorderSoft) else ButtonDefaults.outlinedButtonBorder(enabled = true),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                        )
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = when {
                                state == ModelState.ERROR && (status?.downloadedBytes ?: 0L) > 0L ->
                                    "Lanjutkan (${formatBytesShort(status?.downloadedBytes ?: 0L)} / ${formatBytesShort(model.sizeBytes)})"
                                state == ModelState.ERROR || state == ModelState.CORRUPTED ->
                                    "Unduh Ulang (${formatBytesShort(model.sizeBytes)})"
                                else ->
                                    "Unduh (${formatBytesShort(model.sizeBytes)})"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                ModelState.DOWNLOADING, ModelState.VERIFYING -> {
                    TextButton(onClick = onCancelDownload) {
                        Text("Batal Unduh", color = tokens.error)
                    }
                }
                ModelState.READY -> {
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(15.dp), tint = tokens.error)
                        Spacer(Modifier.size(4.dp))
                        Text("Hapus Model", color = tokens.error)
                    }
                }
            }
        }
    }
}

@Composable
fun DetailAiSubtitleCard(
    mediaTitle: String,
    sourceUri: String,
    settings: SubtitleSettings,
    modelStatuses: Map<WhisperModelId, ModelStatusInfo>,
    jobState: SubtitleJobState,
    onDownloadModel: (WhisperModelId) -> Unit,
    onCancelModelDownload: (WhisperModelId) -> Unit,
    onSelectOutputType: (SubtitleOutputType) -> Unit = {},
    onStartSubtitle: (Uri, String) -> Unit,
    onCancelSubtitle: (String) -> Unit
) {
    val tokens = AppThemeTokens.current
    val context = LocalContext.current
    val effectiveModel = settings.effectiveModel()
    val modelStatus = modelStatuses[effectiveModel]
    val modelReady = modelStatus?.state == ModelState.READY
    val modelDownloading = modelStatus?.state == ModelState.DOWNLOADING || modelStatus?.state == ModelState.VERIFYING
    val parsedSource = runCatching { Uri.parse(sourceUri) }.getOrNull()
    val isThisMediaJob = jobState.sourceUri == sourceUri || jobState.sourceUri.isBlank()

    val detailCardShape = RoundedCornerShape(if (tokens.isVelorisStyle) 18.dp else 28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.bgCard, detailCardShape)
            .border(1.dp, if (tokens.isVelorisStyle) tokens.accentBorderSoft else tokens.borderMedium, detailCardShape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
                    imageVector = Icons.Outlined.ClosedCaption,
                    contentDescription = null,
                    tint = tokens.accent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (effectiveModel.engine == AsrEngine.TINY_ASR) {
                        "AI Subtitle (TinyASR + FFmpeg)"
                    } else {
                        "AI Subtitle (Whisper + FFmpeg)"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary
                )
            }
            Text(
                text = "${settings.outputType.shortLabel} · ${settings.format.ext.uppercase(Locale.US)}",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.accent
            )
        }

        Text(
            text = "${settings.mode.title} · Model ${effectiveModel.id} (${formatBytesShort(effectiveModel.sizeBytes)})",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.textSecondary
        )

        if (!isThisMediaJob || !jobState.isRunning) {
            DetailOutputTypeSelectorRow(
                selected = settings.outputType,
                onSelect = onSelectOutputType
            )
        }

        if (isThisMediaJob && jobState.isRunning) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = jobState.mediaTitle.ifBlank { mediaTitle },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val stepLabel = pipelineStepProgressLabel(jobState.stage, settings.outputType)
                val pctLabel = jobState.progressPercent?.let { " · $it%" } ?: ""
                Text(
                    text = "$stepLabel: ${jobState.stage.label}$pctLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.accent
                )
                if (jobState.progressPercent != null) {
                    LinearProgressIndicator(
                        progress = { (jobState.progressPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                        color = tokens.accent,
                        trackColor = tokens.bgElevated
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                        color = tokens.accent,
                        trackColor = tokens.bgElevated
                    )
                }
                if (!jobState.detectedLanguage.isNullOrBlank()) {
                    Text(
                        text = "Bahasa terdeteksi: ${jobState.detectedLanguage}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary
                    )
                }
                if (!jobState.lowConfidenceWarning.isNullOrBlank()) {
                    Text(
                        text = jobState.lowConfidenceWarning,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.warning
                    )
                }
                OutlinedButton(
                    onClick = { onCancelSubtitle(jobState.jobId) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape,
                    border = if (tokens.isVelorisStyle) BorderStroke(1.dp, tokens.error.copy(alpha = 0.4f)) else ButtonDefaults.outlinedButtonBorder(enabled = true)
                ) {
                    Text("Batal Proses Subtitle", color = tokens.error)
                }
            }
        } else if (isThisMediaJob && jobState.stage == SubtitlePipelineStage.COMPLETED && jobState.result != null) {
            val res = jobState.result
            val isVideoOutput = res.outputType.producesVideo && !res.videoOutputUri.isNullOrBlank()
            val primaryUriString = if (isVideoOutput) res.videoOutputUri!! else res.outputUri
            val primaryFileName = if (isVideoOutput) (res.videoFileName ?: res.fileName) else res.fileName
            val primaryMime = if (isVideoOutput) "video/mp4" else res.format.mimeType

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.bgElevated, RoundedCornerShape(18.dp))
                    .border(1.dp, tokens.borderSubtle, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = primaryFileName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary
                )
                val sizeSuffix = if (res.outputSizeBytes > 0L) " · ${formatBytesShort(res.outputSizeBytes)}" else ""
                val audioSuffix = if (isVideoOutput) {
                    if (res.audioPreserved) " · Audio terjaga" else " · Tanpa audio"
                } else {
                    ""
                }
                Text(
                    text = "${res.outputType.shortLabel} · ${res.detectedSourceLanguage.uppercase(Locale.US)}" +
                        (res.targetLanguage?.let { " → ${it.uppercase(Locale.US)}" } ?: "") +
                        " · ${res.segmentCount} segmen$audioSuffix$sizeSuffix",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textSecondary
                )
                if (!res.lowConfidenceWarning.isNullOrBlank()) {
                    Text(
                        text = res.lowConfidenceWarning,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.warning
                    )
                }
            }
            val outUri = runCatching { Uri.parse(primaryUriString) }.getOrNull()
            if (outUri != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            runCatching {
                                val openIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(outUri, primaryMime)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(openIntent)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.accent,
                            contentColor = tokens.onAccent
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(if (isVideoOutput) "Putar Video" else "Buka")
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = primaryMime
                                    putExtra(Intent.EXTRA_STREAM, outUri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(
                                    Intent.createChooser(
                                        shareIntent,
                                        if (isVideoOutput) "Bagikan Video Subtitle" else "Bagikan Subtitle"
                                    )
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape,
                        border = if (tokens.isVelorisStyle) BorderStroke(1.dp, tokens.accentBorderSoft) else ButtonDefaults.outlinedButtonBorder(enabled = true),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                        )
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Bagikan")
                    }
                }
            }
            val sidecarUri = res.subtitleOutputUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (isVideoOutput && sidecarUri != null) {
                TextButton(
                    onClick = {
                        runCatching {
                            val subIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(sidecarUri, res.format.mimeType)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(subIntent)
                        }
                    }
                ) {
                    Text("Buka File ${res.format.ext.uppercase(Locale.US)} (${res.subtitleFileName ?: "subtitle"})")
                }
            }
            if (parsedSource != null) {
                TextButton(
                    onClick = { onStartSubtitle(parsedSource, mediaTitle) },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("Buat Ulang Subtitle")
                }
            }
        } else {
            val tinyAsrNativeBlocked = effectiveModel.engine == AsrEngine.TINY_ASR && (
                !TinyAsrNativeBridge.isAvailable ||
                    (isThisMediaJob && jobState.errorCode in setOf(
                        "TINYASR_NATIVE_UNAVAILABLE",
                        "TINYASR_UNAVAILABLE",
                        "UNSUPPORTED_ABI"
                    ))
                )

            if (tinyAsrNativeBlocked) {
                Text(
                    text = TinyAsrSpec.USER_UNAVAILABLE_MESSAGE,
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.error
                )
            } else if (isThisMediaJob && (jobState.stage == SubtitlePipelineStage.FAILED || jobState.stage == SubtitlePipelineStage.CANCELLED)) {
                Text(
                    text = jobState.errorMessage ?: "Proses subtitle tidak selesai.",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (jobState.stage == SubtitlePipelineStage.FAILED) tokens.error else tokens.warning
                )
            }

            if (!modelReady) {
                if (modelDownloading) {
                    Text(
                        text = "Model ${effectiveModel.displayName}: ${formatModelDownloadStatus(modelStatus)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.accent
                    )
                    LinearProgressIndicator(
                        progress = { ((modelStatus?.progressPercent ?: 0) / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                        color = tokens.accent,
                        trackColor = tokens.bgElevated
                    )
                    TextButton(onClick = { onCancelModelDownload(effectiveModel) }) {
                        Text("Batal Unduh Model", color = tokens.error)
                    }
                } else {
                    Text(
                        text = "Model ${effectiveModel.displayName} belum tersedia (${formatBytesShort(effectiveModel.sizeBytes)}). Konfirmasi untuk mengunduh melalui HTTPS.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary
                    )
                    Button(
                        onClick = { onDownloadModel(effectiveModel) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.accent,
                            contentColor = tokens.onAccent
                        )
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Unduh Model (${formatBytesShort(effectiveModel.sizeBytes)})")
                    }
                }
            } else if (parsedSource != null) {
                val isRetry = isThisMediaJob && jobState.stage == SubtitlePipelineStage.FAILED
                val ctaLabel = when {
                    tinyAsrNativeBlocked -> "Mesin Tidak Tersedia"
                    isRetry -> "Ulangi Proses Subtitle"
                    settings.outputType.producesVideo -> "Proses Video + ${settings.outputType.shortLabel}"
                    else -> "Buat File Subtitle (${settings.format.ext.uppercase(Locale.US)})"
                }
                Button(
                    onClick = { onStartSubtitle(parsedSource, mediaTitle) },
                    enabled = !tinyAsrNativeBlocked,
                    modifier = Modifier.fillMaxWidth(),
                    shape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.accent,
                        contentColor = tokens.onAccent
                    )
                ) {
                    Icon(
                        imageVector = if (isRetry) Icons.Outlined.Refresh else Icons.Outlined.ClosedCaption,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(ctaLabel)
                }
            }
        }
    }
}

@Composable
private fun DetailOutputTypeSelectorRow(
    selected: SubtitleOutputType,
    onSelect: (SubtitleOutputType) -> Unit
) {
    val tokens = AppThemeTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Output yang dihasilkan",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.textSecondary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SubtitleOutputType.entries.forEach { outType ->
                val active = outType == selected
                val outChipShape = if (tokens.isVelorisStyle) RoundedCornerShape(10.dp) else CircleShape
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("detail_output_${outType.id}")
                        .clip(outChipShape)
                        .background(
                            when {
                                active && tokens.isVelorisStyle -> tokens.accentTint
                                active -> tokens.accent
                                else -> tokens.bgElevated
                            }
                        )
                        .border(
                            1.dp,
                            when {
                                active && tokens.isVelorisStyle -> tokens.accentBorder
                                active -> tokens.accent
                                else -> tokens.borderSubtle
                            },
                            outChipShape
                        )
                        .clickable { onSelect(outType) }
                        .padding(vertical = 8.dp, horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = outType.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            active && tokens.isVelorisStyle -> tokens.accentCream
                            active -> tokens.onAccent
                            else -> tokens.textSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun pipelineStepProgressLabel(
    stage: SubtitlePipelineStage,
    outputType: SubtitleOutputType
): String {
    val total = if (outputType.producesVideo) 6 else 4
    val step = when (stage) {
        SubtitlePipelineStage.PREPARING_VIDEO,
        SubtitlePipelineStage.EXTRACTING_AUDIO -> 1
        SubtitlePipelineStage.LOADING_MODEL,
        SubtitlePipelineStage.DETECTING_LANGUAGE,
        SubtitlePipelineStage.TRANSCRIBING -> 2
        SubtitlePipelineStage.TRANSLATING -> 3
        SubtitlePipelineStage.GENERATING_SUBTITLE -> 3
        SubtitlePipelineStage.PROCESSING_VIDEO -> 4
        SubtitlePipelineStage.VALIDATING_OUTPUT -> 5
        SubtitlePipelineStage.SAVING_RESULT,
        SubtitlePipelineStage.COMPLETED -> total
        else -> 1
    }
    return "Tahap $step/$total"
}

internal fun formatBytesShort(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
}

internal fun formatModelDownloadStatus(status: ModelStatusInfo?): String {
    if (status == null) return "Mengunduh 0%"
    if (status.state == ModelState.VERIFYING) {
        return status.statusMessage ?: "Memverifikasi ukuran & SHA-256..."
    }
    val pct = status.progressPercent.coerceIn(0, 100)
    val parts = buildList {
        add(if (status.isResumed) "Melanjutkan $pct%" else "Mengunduh $pct%")
        if (status.downloadedBytes > 0L && status.totalBytes > 0L) {
            add("${formatBytesShort(status.downloadedBytes)} / ${formatBytesShort(status.totalBytes)}")
        }
        if (status.speedBytesPerSec > 0L) {
            add("${formatBytesShort(status.speedBytesPerSec)}/dtk")
        }
        status.etaSeconds?.takeIf { it > 0L }?.let { eta ->
            add("sisa ${formatEtaShort(eta)}")
        }
        if (status.retryAttempt > 0 && status.maxRetries > 0 && status.statusMessage?.contains("Mencoba ulang") == true) {
            add("retry ${status.retryAttempt}/${status.maxRetries}")
        }
    }
    val header = parts.joinToString(" · ")
    val customNote = status.statusMessage?.takeIf {
        it.contains("Mencoba ulang") || it.contains("tidak cocok")
    }
    return if (customNote != null) "$header — $customNote" else header
}

internal fun formatEtaShort(seconds: Long): String {
    if (seconds < 60L) return "${seconds} dtk"
    val mins = seconds / 60L
    val remSec = seconds % 60L
    return if (mins < 60L) {
        if (remSec > 0L) "${mins}m ${remSec}d" else "${mins}m"
    } else {
        val hrs = mins / 60L
        val remMin = mins % 60L
        "${hrs}j ${remMin}m"
    }
}
