package com.instaflow.hasyim56.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.instaflow.hasyim56.domain.model.AppTheme
import com.instaflow.hasyim56.domain.model.UserPreferences
import com.instaflow.hasyim56.floating.ui.FloatingUiConfig
import com.instaflow.hasyim56.floating.ui.FloatingUiSurfaceStyle
import com.instaflow.hasyim56.floating.ui.FloatingUiSyncPrefs
import com.instaflow.hasyim56.floating.ui.FloatingUiVariant
import com.instaflow.hasyim56.subtitle.model.SubtitleFormat
import com.instaflow.hasyim56.subtitle.model.SubtitleLanguage
import com.instaflow.hasyim56.subtitle.model.SubtitleMode
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import com.instaflow.hasyim56.core.notification.NotificationStylePrefs
import com.instaflow.hasyim56.ui.theme.ThemeSyncPrefs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "instaflow_prefs")

@Singleton
class UserPreferencesStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val THEME_ID = stringPreferencesKey("theme_id")
        val AUTO_PREVIEW = booleanPreferencesKey("auto_preview")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
        val BIOMETRIC_LOCK = booleanPreferencesKey("biometric_lock")
        val DEFAULT_FORMAT_ID = stringPreferencesKey("default_format_id")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val OUTPUT_FORMAT = stringPreferencesKey("output_format")
        val WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("wifi_only_downloads")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val VIBRATE_ON_COMPLETE = booleanPreferencesKey("vibrate_on_complete")
        val CUSTOM_STORAGE_URI = stringPreferencesKey("custom_storage_uri")
        val AI_SUBTITLE_ENABLED = booleanPreferencesKey("ai_subtitle_enabled")
        val AI_SUBTITLE_MODEL_ID = stringPreferencesKey("ai_subtitle_model_id")
        val AI_SUBTITLE_MODE = stringPreferencesKey("ai_subtitle_mode")
        val AI_SUBTITLE_SOURCE_LANG = stringPreferencesKey("ai_subtitle_source_lang")
        val AI_SUBTITLE_TARGET_LANG = stringPreferencesKey("ai_subtitle_target_lang")
        val AI_SUBTITLE_AUTO_TRANSLATE = booleanPreferencesKey("ai_subtitle_auto_translate")
        val AI_SUBTITLE_FORMAT = stringPreferencesKey("ai_subtitle_format")
        val AI_SUBTITLE_OUTPUT_TYPE = stringPreferencesKey("ai_subtitle_output_type")
        val FLOATING_POPUP_ENABLED = booleanPreferencesKey("floating_popup_enabled")
        val CLIPBOARD_DETECTION_ENABLED = booleanPreferencesKey("clipboard_detection_enabled")
        val FLOATING_UI_VARIANT = stringPreferencesKey("floating_ui_variant")
        val FLOATING_UI_OPACITY = floatPreferencesKey("floating_ui_opacity")
        val FLOATING_UI_BLUR_DP = intPreferencesKey("floating_ui_blur_dp")
        val FLOATING_UI_SURFACE_STYLE = stringPreferencesKey("floating_ui_surface_style")
        val DUPLICATE_DETECTION_ENABLED = booleanPreferencesKey("duplicate_detection_enabled")
        val CUSTOM_NOTIFICATION_BAR_ENABLED = booleanPreferencesKey("custom_notification_bar_enabled")
    }

    fun initialThemeSnapshot(): AppTheme = ThemeSyncPrefs.getSavedTheme(context)

    fun initialFloatingUiConfigSnapshot(): FloatingUiConfig = FloatingUiSyncPrefs.getSavedConfig(context)

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val legacyDark = prefs[Keys.DARK_MODE] ?: true
        val resolvedTheme = AppTheme.fromId(prefs[Keys.THEME_ID], fallbackDark = legacyDark)
        ThemeSyncPrefs.saveTheme(context, resolvedTheme, commitSync = false)
        val subtitleSettings = SubtitleSettings(
            enabled = prefs[Keys.AI_SUBTITLE_ENABLED] ?: false,
            modelId = WhisperModelId.fromId(prefs[Keys.AI_SUBTITLE_MODEL_ID]),
            mode = SubtitleMode.fromId(prefs[Keys.AI_SUBTITLE_MODE]),
            sourceLanguage = SubtitleLanguage.fromCode(prefs[Keys.AI_SUBTITLE_SOURCE_LANG]),
            targetLanguage = SubtitleLanguage.fromCode(
                prefs[Keys.AI_SUBTITLE_TARGET_LANG] ?: SubtitleLanguage.INDONESIAN.code
            ),
            translateOutputInAutoMode = prefs[Keys.AI_SUBTITLE_AUTO_TRANSLATE] ?: false,
            format = SubtitleFormat.fromExt(prefs[Keys.AI_SUBTITLE_FORMAT]),
            outputType = SubtitleOutputType.fromId(prefs[Keys.AI_SUBTITLE_OUTPUT_TYPE])
        )
        val floatingUiConfig = FloatingUiConfig(
            variant = FloatingUiVariant.fromId(prefs[Keys.FLOATING_UI_VARIANT]),
            opacity = prefs[Keys.FLOATING_UI_OPACITY] ?: FloatingUiConfig.DEFAULT_OPACITY,
            blurRadiusDp = prefs[Keys.FLOATING_UI_BLUR_DP] ?: FloatingUiConfig.DEFAULT_BLUR_DP,
            surfaceStyle = FloatingUiSurfaceStyle.fromId(prefs[Keys.FLOATING_UI_SURFACE_STYLE])
        ).sanitized()
        FloatingUiSyncPrefs.saveConfig(context, floatingUiConfig, commitSync = false)
        val customNotificationBarEnabled =
            prefs[Keys.CUSTOM_NOTIFICATION_BAR_ENABLED] ?: NotificationStylePrefs.DEFAULT_CUSTOM_BAR_ENABLED
        NotificationStylePrefs.setCustomNotificationBarEnabled(
            context,
            customNotificationBarEnabled,
            commitSync = false
        )
        UserPreferences(
            darkMode = resolvedTheme.isDark,
            themeId = resolvedTheme.id,
            autoPreview = prefs[Keys.AUTO_PREVIEW] ?: true,
            hapticFeedback = prefs[Keys.HAPTIC_FEEDBACK] ?: true,
            biometricLockEnabled = prefs[Keys.BIOMETRIC_LOCK] ?: false,
            defaultFormatId = prefs[Keys.DEFAULT_FORMAT_ID] ?: "hd_1080p",
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            outputFormat = prefs[Keys.OUTPUT_FORMAT] ?: "auto",
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY_DOWNLOADS] ?: false,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            vibrateOnComplete = prefs[Keys.VIBRATE_ON_COMPLETE] ?: true,
            customStorageUri = prefs[Keys.CUSTOM_STORAGE_URI],
            aiSubtitleSettings = subtitleSettings,
            floatingPopupEnabled = prefs[Keys.FLOATING_POPUP_ENABLED] ?: true,
            clipboardDetectionEnabled = prefs[Keys.CLIPBOARD_DETECTION_ENABLED] ?: false,
            floatingUiConfig = floatingUiConfig,
            duplicateDetectionEnabled = prefs[Keys.DUPLICATE_DETECTION_ENABLED] ?: true,
            customNotificationBarEnabled = customNotificationBarEnabled
        )
    }

    suspend fun setTheme(theme: AppTheme) {
        ThemeSyncPrefs.saveTheme(context, theme, commitSync = true)
        ThemeSyncPrefs.applySystemNightMode(context, theme)
        context.dataStore.edit {
            it[Keys.THEME_ID] = theme.id
            it[Keys.DARK_MODE] = theme.isDark
        }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        val theme = if (enabled) AppTheme.PITCH_BLACK else AppTheme.MINIMAL_WHITE
        ThemeSyncPrefs.saveTheme(context, theme, commitSync = true)
        ThemeSyncPrefs.applySystemNightMode(context, theme)
        context.dataStore.edit {
            it[Keys.DARK_MODE] = enabled
            it[Keys.THEME_ID] = theme.id
        }
    }

    suspend fun setAutoPreview(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_PREVIEW] = enabled }
    }

    suspend fun setHapticFeedback(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HAPTIC_FEEDBACK] = enabled }
    }

    suspend fun setBiometricLock(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BIOMETRIC_LOCK] = enabled }
    }

    suspend fun setDefaultFormat(formatId: String) {
        context.dataStore.edit { it[Keys.DEFAULT_FORMAT_ID] = formatId }
    }

    suspend fun setOnboardingCompleted(done: Boolean) {
        context.dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = done }
    }

    suspend fun setOutputFormat(format: String) {
        context.dataStore.edit { it[Keys.OUTPUT_FORMAT] = format }
    }

    suspend fun setWifiOnlyDownloads(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY_DOWNLOADS] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setVibrateOnComplete(enabled: Boolean) {
        context.dataStore.edit { it[Keys.VIBRATE_ON_COMPLETE] = enabled }
    }

    suspend fun setCustomStorageUri(uri: String?) {
        context.dataStore.edit {
            if (uri.isNullOrBlank()) {
                it.remove(Keys.CUSTOM_STORAGE_URI)
            } else {
                it[Keys.CUSTOM_STORAGE_URI] = uri
            }
        }
    }

    suspend fun updateAiSubtitleSettings(settings: SubtitleSettings) {
        context.dataStore.edit {
            it[Keys.AI_SUBTITLE_ENABLED] = settings.enabled
            it[Keys.AI_SUBTITLE_MODEL_ID] = settings.modelId.id
            it[Keys.AI_SUBTITLE_MODE] = settings.mode.id
            it[Keys.AI_SUBTITLE_SOURCE_LANG] = settings.sourceLanguage.code
            it[Keys.AI_SUBTITLE_TARGET_LANG] = settings.targetLanguage.code
            it[Keys.AI_SUBTITLE_AUTO_TRANSLATE] = settings.translateOutputInAutoMode
            it[Keys.AI_SUBTITLE_FORMAT] = settings.format.ext
            it[Keys.AI_SUBTITLE_OUTPUT_TYPE] = settings.outputType.id
        }
    }

    suspend fun setFloatingPopupEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FLOATING_POPUP_ENABLED] = enabled }
    }

    suspend fun setClipboardDetectionEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CLIPBOARD_DETECTION_ENABLED] = enabled }
    }

    suspend fun updateFloatingUiConfig(config: FloatingUiConfig) {
        val safe = config.sanitized()
        FloatingUiSyncPrefs.saveConfig(context, safe, commitSync = true)
        context.dataStore.edit {
            it[Keys.FLOATING_UI_VARIANT] = safe.variant.id
            it[Keys.FLOATING_UI_OPACITY] = safe.opacity
            it[Keys.FLOATING_UI_BLUR_DP] = safe.blurRadiusDp
            it[Keys.FLOATING_UI_SURFACE_STYLE] = safe.surfaceStyle.id
        }
    }

    suspend fun setDuplicateDetectionEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DUPLICATE_DETECTION_ENABLED] = enabled }
    }

    suspend fun setCustomNotificationBarEnabled(enabled: Boolean) {
        NotificationStylePrefs.setCustomNotificationBarEnabled(context, enabled, commitSync = true)
        context.dataStore.edit { it[Keys.CUSTOM_NOTIFICATION_BAR_ENABLED] = enabled }
    }
}
