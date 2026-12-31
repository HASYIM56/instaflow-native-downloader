package com.instaflow.hasyim56.ui.screens

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instaflow.hasyim56.BuildConfig
import com.instaflow.hasyim56.R
import com.instaflow.hasyim56.core.update.AppUpdateUiState
import com.instaflow.hasyim56.core.update.SemanticVersion
import com.instaflow.hasyim56.core.update.UpdateErrorKind
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.floating.ui.FloatingUiConfig
import com.instaflow.hasyim56.floating.ui.FloatingUiSettingsSection
import com.instaflow.hasyim56.subtitle.model.ModelStatusInfo
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import com.instaflow.hasyim56.ui.components.CustomNotificationPreviewCard
import com.instaflow.hasyim56.ui.components.ReleaseNotesMarkdown
import com.instaflow.hasyim56.ui.theme.AppThemeTokens
import com.instaflow.hasyim56.ui.theme.TactileSurfaceCard
import com.instaflow.hasyim56.ui.theme.ThemeSelectorSection
import java.util.Locale

private data class QualityPreset(val id: String, val label: String, val detail: String)

private val QUALITY_PRESETS = listOf(
    QualityPreset("hd_1080p", "1080p Full HD MP4", "Best up to 1080p with auto-fallback"),
    QualityPreset("sd_720p", "720p HD MP4", "Balanced HD quality and file size"),
    QualityPreset("video_480p", "480p Standard MP4", "Faster downloads on mobile data"),
    QualityPreset("video_360p", "360p Compact MP4", "Lightweight video stream"),
    QualityPreset("video_240p", "240p Low Data MP4", "Minimal bandwidth video stream"),
    QualityPreset("video_lowest", "Lowest Available Video", "Smallest playable video quality"),
    QualityPreset("audio_320k", "Audio up to 320 kbps", "High bitrate M4A audio"),
    QualityPreset("audio_192k", "Audio up to 192 kbps", "Balanced M4A audio bitrate"),
    QualityPreset("audio_128k", "Audio up to 128 kbps", "Standard M4A audio bitrate"),
    QualityPreset("audio_m4a", "Source Audio (M4A)", "Original audio track without upscaling")
)

private val OUTPUT_FORMATS = listOf(
    "auto" to "Auto",
    "mp4" to "MP4",
    "m4a" to "M4A"
)

@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    biometricAvailable: Boolean,
    biometricSubtitle: String? = null,
    biometricError: String? = null,
    hasNotificationPermission: Boolean = true,
    onDarkModeChanged: (Boolean) -> Unit,
    onThemeChanged: (AppTheme) -> Unit = { theme -> onDarkModeChanged(theme.isDark) },
    onAutoPreviewChanged: (Boolean) -> Unit,
    onHapticChanged: (Boolean) -> Unit,
    onBiometricLockChanged: (Boolean) -> Unit,
    onDefaultFormatChanged: (String) -> Unit = {},
    onOutputFormatChanged: (String) -> Unit = {},
    onWifiOnlyChanged: (Boolean) -> Unit = {},
    onNotificationsChanged: (Boolean) -> Unit = {},
    onCustomNotificationBarChanged: (Boolean) -> Unit = {},
    onVibrateOnCompleteChanged: (Boolean) -> Unit = {},
    onDuplicateDetectionChanged: (Boolean) -> Unit = {},
    onPickStorageFolder: () -> Unit = {},
    onResetStorageFolder: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    modelStatuses: Map<WhisperModelId, ModelStatusInfo> = emptyMap(),
    modelStorageUsageBytes: Long = 0L,
    onAiSubtitleSettingsChanged: (SubtitleSettings) -> Unit = {},
    onDownloadWhisperModel: (WhisperModelId) -> Unit = {},
    onCancelWhisperModelDownload: (WhisperModelId) -> Unit = {},
    onDeleteWhisperModel: (WhisperModelId) -> Unit = {},
    onPreviewSplash: () -> Unit = {},
    hasOverlayPermission: Boolean = false,
    onFloatingPopupEnabledChanged: (Boolean) -> Unit = {},
    onClipboardDetectionEnabledChanged: (Boolean) -> Unit = {},
    onRequestOverlayPermission: () -> Unit = {},
    onLaunchFloatingPopup: () -> Unit = {},
    onCheckClipboardNow: () -> Unit = {},
    onFloatingUiConfigChanged: (FloatingUiConfig) -> Unit = {},
    updateState: AppUpdateUiState = AppUpdateUiState(),
    onCheckForUpdates: () -> Unit = {},
    onOpenUpdateUrl: (String) -> Unit = {},
    showInlineTitle: Boolean = true,
    scrollToTopTrigger: Int = 0,
    onScrolledChange: (Boolean) -> Unit = {}
) {
    val tokens = AppThemeTokens.current
    val uriHandler = LocalUriHandler.current
    var showQualityDialog by remember { mutableStateOf(false) }
    val selectedTheme = AppTheme.fromId(preferences.themeId, fallbackDark = preferences.darkMode)
    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 8 } }

    LaunchedEffect(isScrolled) {
        onScrolledChange(isScrolled)
    }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            scrollState.animateScrollTo(0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (tokens.isVelorisStyle) Color.Transparent else tokens.bgBase)
            .verticalScroll(scrollState)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (showInlineTitle) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Preferences",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.textSecondary
                )
                Text(
                    text = "Settings & Security",
                    style = MaterialTheme.typography.headlineSmall,
                    color = tokens.textPrimary
                )
            }
        }

        // Native Theme Selector (all existing themes + Dark Silver)
        SectionCard(title = "Appearance & Theme") {
            ThemeSelectorSection(
                selectedTheme = selectedTheme,
                hapticEnabled = preferences.hapticFeedback,
                onThemeSelected = onThemeChanged
            )

            HorizontalDivider(color = tokens.borderSubtle)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onPreviewSplash)
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Opening Splash Screen",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "Preview native launch screen in ${selectedTheme.label} theme",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary
                    )
                }
                val previewChipShape = if (tokens.isVelorisStyle) RoundedCornerShape(10.dp) else CircleShape
                Text(
                    text = "Preview",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.onAccent,
                    modifier = Modifier
                        .background(tokens.accent, previewChipShape)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            HorizontalDivider(color = tokens.borderSubtle)

            SettingToggleRow(
                title = "Auto Preview",
                subtitle = "Display media details and thumbnail after inspection",
                checked = preferences.autoPreview,
                onCheckedChange = onAutoPreviewChanged
            )
            HorizontalDivider(color = tokens.borderSubtle)
            SettingToggleRow(
                title = "Haptic Feedback",
                subtitle = "Tactile confirmation on button taps",
                checked = preferences.hapticFeedback,
                onCheckedChange = onHapticChanged
            )
            HorizontalDivider(color = tokens.borderSubtle)
            SettingToggleRow(
                title = "Biometric App Lock",
                subtitle = biometricSubtitle ?: if (biometricAvailable) {
                    "Konfirmasi sidik jari untuk mengaktifkan atau menonaktifkan"
                } else {
                    "Sensor sidik jari tidak tersedia di perangkat ini"
                },
                checked = preferences.biometricLockEnabled,
                enabled = biometricAvailable,
                switchTestTag = "biometric_lock_switch",
                onCheckedChange = onBiometricLockChanged
            )
            if (!biometricError.isNullOrBlank()) {
                Text(
                    text = biometricError,
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.error
                )
            }
        }

        // Quality & Output Format
        SectionCard(title = "Quality & Output") {
            val activePreset = QUALITY_PRESETS.firstOrNull { it.id == preferences.defaultFormatId }
                ?: QUALITY_PRESETS.first()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { showQualityDialog = true }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Default Media Quality",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "${activePreset.label} · ${activePreset.detail}",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary
                    )
                }
                val changeChipShape = if (tokens.isVelorisStyle) RoundedCornerShape(10.dp) else CircleShape
                Text(
                    text = "Change",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.onAccent,
                    modifier = Modifier
                        .background(tokens.accent, changeChipShape)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            HorizontalDivider(color = tokens.borderSubtle)

            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Preferred Output Format",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OUTPUT_FORMATS.forEach { (key, label) ->
                        val selected = preferences.outputFormat == key
                        val fmtShape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(fmtShape)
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
                                    fmtShape
                                )
                                .clickable { onOutputFormatChanged(key) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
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
            }
        }

        // Downloads, Storage & Notifications
        SectionCard(title = "Downloads & Storage") {
            SettingToggleRow(
                title = "Wi-Fi Only Downloads",
                subtitle = "Only download in the background when connected to Wi-Fi",
                checked = preferences.wifiOnlyDownloads,
                onCheckedChange = onWifiOnlyChanged
            )
            HorizontalDivider(color = tokens.borderSubtle)
            SettingToggleRow(
                title = "Download Notifications",
                subtitle = "Show live progress and completion alerts",
                checked = preferences.notificationsEnabled,
                onCheckedChange = onNotificationsChanged
            )
            HorizontalDivider(color = tokens.borderSubtle)
            SettingToggleRow(
                title = "Custom Notification Bar",
                subtitle = "Use theme-adaptive notification island layout; turn off for standard system notification",
                checked = preferences.customNotificationBarEnabled,
                switchTestTag = "custom_notification_bar_switch",
                onCheckedChange = onCustomNotificationBarChanged
            )
            CustomNotificationPreviewCard(
                enabled = preferences.customNotificationBarEnabled
            )
            if (!hasNotificationPermission) {
                OutlinedButton(
                    onClick = onRequestNotificationPermission,
                    modifier = Modifier.fillMaxWidth(),
                    shape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape,
                    border = if (tokens.isVelorisStyle) BorderStroke(1.dp, tokens.accentBorderSoft) else ButtonDefaults.outlinedButtonBorder(enabled = true),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                    )
                ) {
                    Icon(Icons.Outlined.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Allow Notification Permission")
                }
            }
            HorizontalDivider(color = tokens.borderSubtle)
            SettingToggleRow(
                title = "Vibrate on Complete",
                subtitle = "Gentle vibration alert when a download finishes",
                checked = preferences.vibrateOnComplete,
                onCheckedChange = onVibrateOnCompleteChanged
            )
            HorizontalDivider(color = tokens.borderSubtle)
            SettingToggleRow(
                title = "Deteksi Konten Duplikat",
                subtitle = "Beritahu sebelum mengunduh ulang konten yang sama (tidak memblokir unduhan)",
                checked = preferences.duplicateDetectionEnabled,
                switchTestTag = "duplicate_detection_switch",
                onCheckedChange = onDuplicateDetectionChanged
            )
            HorizontalDivider(color = tokens.borderSubtle)

            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Save Location",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textPrimary
                )
                Text(
                    text = if (preferences.customStorageUri.isNullOrBlank()) {
                        "Default: Device Gallery & Music (InstaFlow folder)"
                    } else {
                        "Custom Folder: ${preferences.customStorageUri}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.textSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onPickStorageFolder,
                        modifier = Modifier.weight(1f),
                        shape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape,
                        border = if (tokens.isVelorisStyle) BorderStroke(1.dp, tokens.accentBorderSoft) else ButtonDefaults.outlinedButtonBorder(enabled = true),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                        )
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Choose Folder")
                    }
                    if (!preferences.customStorageUri.isNullOrBlank()) {
                        TextButton(
                            onClick = onResetStorageFolder,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                            )
                        ) {
                            Text("Reset")
                        }
                    }
                }
            }
        }

        SectionCard(title = "Floating Popup & Link Detection") {
            SettingToggleRow(
                title = "Floating Popup Downloader",
                subtitle = "Show an overlay card when you share an Instagram, YouTube, TikTok, or Facebook link",
                checked = preferences.floatingPopupEnabled,
                switchTestTag = "floating_popup_switch",
                onCheckedChange = onFloatingPopupEnabledChanged
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Layers,
                    contentDescription = null,
                    tint = if (hasOverlayPermission) tokens.success else tokens.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (hasOverlayPermission) {
                        "Overlay permission granted"
                    } else {
                        "Overlay permission required for floating popup"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (hasOverlayPermission) tokens.success else tokens.textSecondary,
                    modifier = Modifier.weight(1f)
                )
            }
            if (!hasOverlayPermission) {
                OutlinedButton(
                    onClick = onRequestOverlayPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("grant_overlay_permission_button"),
                    shape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape,
                    border = if (tokens.isVelorisStyle) BorderStroke(1.dp, tokens.accentBorderSoft) else ButtonDefaults.outlinedButtonBorder(enabled = true),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                    )
                ) {
                    Icon(Icons.Outlined.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Allow Display Over Other Apps")
                }
            } else if (preferences.floatingPopupEnabled) {
                OutlinedButton(
                    onClick = onLaunchFloatingPopup,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("launch_floating_popup_button"),
                    shape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape,
                    border = if (tokens.isVelorisStyle) BorderStroke(1.dp, tokens.accentBorderSoft) else ButtonDefaults.outlinedButtonBorder(enabled = true),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                    )
                ) {
                    Icon(Icons.Outlined.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Open Floating Control Center")
                }
            }
            HorizontalDivider(color = tokens.borderSubtle)
            SettingToggleRow(
                title = "Foreground Clipboard Check",
                subtitle = "Check clipboard once when opening InstaFlow (never polls in background)",
                checked = preferences.clipboardDetectionEnabled,
                switchTestTag = "clipboard_detection_switch",
                onCheckedChange = onClipboardDetectionEnabledChanged
            )
            OutlinedButton(
                onClick = onCheckClipboardNow,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("check_clipboard_now_button"),
                shape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape,
                border = if (tokens.isVelorisStyle) BorderStroke(1.dp, tokens.accentBorderSoft) else ButtonDefaults.outlinedButtonBorder(enabled = true),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (tokens.isVelorisStyle) tokens.accentSoft else tokens.accent
                )
            ) {
                Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(8.dp))
                Text("Check Clipboard Now")
            }
            HorizontalDivider(color = tokens.borderSubtle)
            FloatingUiSettingsSection(
                config = preferences.floatingUiConfig,
                appThemeIsDark = selectedTheme.isDark,
                onConfigChanged = onFloatingUiConfigChanged
            )
        }

        AiSubtitleSettingsCard(
            settings = preferences.aiSubtitleSettings,
            modelStatuses = modelStatuses,
            storageUsageBytes = modelStorageUsageBytes,
            onSettingsUpdated = onAiSubtitleSettingsChanged,
            onDownloadModel = onDownloadWhisperModel,
            onCancelModelDownload = onCancelWhisperModelDownload,
            onDeleteModel = onDeleteWhisperModel
        )

        // Check Version / App Information (Dedicated home for App Icon, Version & Author Identity)
        SectionCard(title = "App Information & Check Version") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .background(tokens.bgElevated, RoundedCornerShape(18.dp))
                        .border(1.dp, tokens.borderMedium, RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(
                            id = if (tokens.isDark) R.drawable.h56_logo_light else R.drawable.h56_logo_dark
                        ),
                        contentDescription = "InstaFlow App Icon",
                        modifier = Modifier.size(34.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.textPrimary
                    )
                    Text(
                        text = buildString {
                            append("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                            if (updateState.repositoryFullName.isNotBlank()) {
                                append(" · ${updateState.repositoryFullName}")
                            }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary
                    )
                }
                val checkBtnShape = if (tokens.isVelorisStyle) RoundedCornerShape(12.dp) else CircleShape
                Row(
                    modifier = Modifier
                        .clip(checkBtnShape)
                        .alpha(if (updateState.isChecking) 0.7f else 1f)
                        .background(tokens.accent)
                        .clickable(enabled = !updateState.isChecking) {
                            onCheckForUpdates()
                        }
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdateAlt,
                        contentDescription = null,
                        tint = tokens.onAccent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (updateState.isChecking) "Checking…" else "Check Version",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.onAccent
                    )
                }
            }

            val availableUpdate = updateState.availableRelease
            if (!updateState.statusMessage.isNullOrBlank() || availableUpdate != null) {
                val (badgeText, statusColor) = when {
                    updateState.isChecking -> "CHECKING…" to tokens.textSecondary
                    availableUpdate != null -> "NEW UPDATE AVAILABLE" to tokens.accent
                    updateState.isUpToDate -> "ALREADY UPDATED" to tokens.success
                    updateState.isRateLimited || updateState.errorKind == UpdateErrorKind.RATE_LIMITED ->
                        "RATE LIMITED" to tokens.warning
                    updateState.errorKind == UpdateErrorKind.NO_INTERNET -> "NO INTERNET" to tokens.error
                    updateState.errorKind == UpdateErrorKind.TIMEOUT -> "TIMEOUT" to tokens.warning
                    updateState.errorKind == UpdateErrorKind.SSL_ERROR -> "SSL ERROR" to tokens.error
                    updateState.errorKind == UpdateErrorKind.HTTP_ERROR -> "SERVER ERROR" to tokens.error
                    updateState.errorKind == UpdateErrorKind.INVALID_RESPONSE ||
                        updateState.errorKind == UpdateErrorKind.PARSE_ERROR ->
                        "INVALID RESPONSE" to tokens.error
                    updateState.errorKind == UpdateErrorKind.REPO_UNCONFIGURED ->
                        "NOT CONFIGURED" to tokens.warning
                    updateState.errorKind == UpdateErrorKind.PRERELEASE_ONLY ->
                        "PRERELEASE ONLY" to tokens.warning
                    else -> "UPDATE ERROR" to tokens.error
                }
                val installedDisplay = "v${SemanticVersion.normalizeTag(updateState.currentVersion.ifBlank { BuildConfig.VERSION_NAME })}"
                val latestDisplay = availableUpdate?.displayTag ?: updateState.latestReleaseTag?.takeIf { it.isNotBlank() }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.bgElevated, RoundedCornerShape(14.dp))
                        .border(1.dp, if (availableUpdate != null) tokens.accent.copy(alpha = 0.35f) else tokens.borderSubtle, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(statusColor.copy(alpha = 0.14f))
                                .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.4.sp
                                ),
                                color = statusColor,
                                maxLines = 1
                            )
                        }
                        if (updateState.isLocalNewer && updateState.isUpToDate) {
                            Text(
                                text = "Local newer",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = tokens.textTertiary,
                                maxLines = 1
                            )
                        }
                    }

                    if (!updateState.statusMessage.isNullOrBlank()) {
                        Text(
                            text = updateState.statusMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor
                        )
                    }

                    if (latestDisplay != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(tokens.bgCard)
                                .border(1.dp, tokens.borderSubtle, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "Installed",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = tokens.textTertiary
                                )
                                Text(
                                    text = installedDisplay,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = tokens.textPrimary
                                )
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = "Latest Release",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = tokens.textTertiary
                                )
                                Text(
                                    text = latestDisplay,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (availableUpdate != null) tokens.accent else tokens.textPrimary
                                )
                            }
                        }
                    }

                    if (availableUpdate != null) {
                        val releaseMeta = buildString {
                            availableUpdate.publishedAt?.take(10)?.takeIf { it.isNotBlank() }?.let { date ->
                                append("Published $date")
                            }
                            availableUpdate.selectApkForAbis(Build.SUPPORTED_ABIS.toList())?.let { asset ->
                                if (isNotEmpty()) append(" · ")
                                append(asset.name)
                                if (asset.sizeBytes > 0L) {
                                    append(" (${formatUpdateBytes(asset.sizeBytes)})")
                                }
                            }
                        }
                        if (releaseMeta.isNotEmpty()) {
                            Text(
                                text = releaseMeta,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = tokens.textTertiary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        val notesMarkdown = availableUpdate.releaseNotesMarkdown
                            ?.takeIf { it.isNotBlank() }
                            ?: availableUpdate.description
                        if (notesMarkdown.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(tokens.bgCard)
                                    .border(1.dp, tokens.borderSubtle, RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val normalizedTitle = availableUpdate.title.trim()
                                val showTitle = normalizedTitle.isNotEmpty() &&
                                    !normalizedTitle.equals(availableUpdate.displayTag, ignoreCase = true) &&
                                    !normalizedTitle.equals("Rilis ${availableUpdate.displayTag}", ignoreCase = true)
                                Text(
                                    text = if (showTitle) "Release Notes · $normalizedTitle" else "Release Notes",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.sp
                                    ),
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                HorizontalDivider(color = tokens.borderSubtle)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 300.dp)
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    ReleaseNotesMarkdown(
                                        markdown = notesMarkdown,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .clip(if (tokens.isVelorisStyle) RoundedCornerShape(10.dp) else CircleShape)
                                .background(tokens.accent)
                                .clickable { onOpenUpdateUrl(availableUpdate.htmlUrl) }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(id = R.string.update_banner_view_action),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.onAccent
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                tint = tokens.onAccent,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = tokens.borderSubtle)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(tokens.bgElevated)
                    .border(1.dp, tokens.borderSubtle, RoundedCornerShape(16.dp))
                    .clickable {
                        runCatching {
                            uriHandler.openUri("https://www.instagram.com/hasyim56_modder/")
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Creator & Author",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary
                    )
                    Text(
                        text = stringResource(id = R.string.author_attribution),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = "Open Instagram profile",
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            Text(
                text = "Respect creator copyright and platform terms.",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textTertiary
            )
        }
    }

    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            shape = RoundedCornerShape(
                when {
                    tokens.isVelorisStyle -> 18.dp
                    tokens.isMintStyle -> 26.dp
                    else -> 28.dp
                }
            ),
            containerColor = tokens.bgCard,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = {
                Text(
                    "Default Quality Preset",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QUALITY_PRESETS.forEach { preset ->
                        val selected = preset.id == preferences.defaultFormatId
                        val optionShape = RoundedCornerShape(
                            when {
                                tokens.isVelorisStyle -> 12.dp
                                tokens.isMintStyle -> 14.dp
                                else -> 16.dp
                            }
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(optionShape)
                                .background(
                                    when {
                                        selected && (tokens.isVelorisStyle || tokens.isMintStyle) -> tokens.accentTint
                                        selected -> tokens.bgPill
                                        else -> tokens.bgElevated
                                    }
                                )
                                .border(
                                    1.dp,
                                    when {
                                        selected && tokens.isVelorisStyle -> tokens.accentBorder
                                        selected && tokens.isMintStyle -> tokens.accentBorderSoft
                                        selected -> tokens.borderStrong
                                        else -> tokens.borderSubtle
                                    },
                                    optionShape
                                )
                                .clickable {
                                    onDefaultFormatChanged(preset.id)
                                    showQualityDialog = false
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = tokens.textPrimary
                                )
                                Text(
                                    text = preset.detail,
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
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val tokens = AppThemeTokens.current
    TactileSurfaceCard(
        cornerRadius = when {
            tokens.isVelorisStyle -> 18.dp
            tokens.isMintStyle -> 26.dp
            else -> 28.dp
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary
            )
            content()
        }
    }
}

@Composable
internal fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    switchTestTag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val tokens = AppThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.textSecondary
            )
        }
        MochiSwitch(
            checked = checked,
            enabled = enabled,
            modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun MochiSwitch(
    checked: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit
) {
    val tokens = AppThemeTokens.current
    val trackColor by animateColorAsState(
        targetValue = when {
            checked && tokens.isMintStyle -> tokens.accentTint
            checked -> tokens.accent
            tokens.isVelorisStyle -> tokens.bgVoid
            else -> tokens.bgPill
        },
        label = "mochiSwitchTrack"
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            checked && tokens.isMintStyle -> tokens.accent
            checked -> tokens.onAccent
            tokens.isVelorisStyle -> tokens.textSecondary.copy(alpha = 0.85f)
            else -> tokens.textSecondary
        },
        label = "mochiSwitchThumb"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "mochiSwitchThumbOffset"
    )

    Box(
        modifier = modifier
            .width(48.dp)
            .height(28.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CircleShape)
            .background(trackColor)
            .border(
                width = 1.dp,
                color = when {
                    checked && tokens.isVelorisStyle -> tokens.accentCream.copy(alpha = 0.65f)
                    checked && tokens.isMintStyle -> tokens.accentBorderSoft
                    checked -> tokens.accent
                    else -> tokens.borderMedium
                },
                shape = CircleShape
            )
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(20.dp)
                .background(thumbColor, CircleShape)
        )
    }
}

private fun formatUpdateBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
}

