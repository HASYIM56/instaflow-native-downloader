package com.instaflow.hasyim56.capacitor.hasyim56

import android.net.Uri
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.instaflow.hasyim56.core.datastore.UserPreferencesStore
import com.instaflow.hasyim56.subtitle.SubtitleEventListener
import com.instaflow.hasyim56.subtitle.SubtitleJobManager
import com.instaflow.hasyim56.subtitle.model.ModelManager
import com.instaflow.hasyim56.subtitle.model.SubtitleFormat
import com.instaflow.hasyim56.subtitle.model.SubtitleJobState
import com.instaflow.hasyim56.subtitle.model.SubtitleLanguage
import com.instaflow.hasyim56.subtitle.model.SubtitleMode
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import com.instaflow.hasyim56.subtitle.model.SubtitlePipelineStage
import com.instaflow.hasyim56.subtitle.model.SubtitleSettings
import com.instaflow.hasyim56.subtitle.model.WhisperModelId
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SubtitlePluginEntryPoint {
    fun modelManager(): ModelManager
    fun subtitleJobManager(): SubtitleJobManager
    fun userPreferencesStore(): UserPreferencesStore
}

@CapacitorPlugin(name = "Hasyim56Subtitle")
class Hasyim56SubtitlePlugin : Plugin() {

    companion object {
        const val EVENT_MODEL_DOWNLOAD_PROGRESS = "modelDownloadProgress"
        const val EVENT_TRANSCRIPTION_PROGRESS = "transcriptionProgress"
        const val EVENT_TRANSLATION_PROGRESS = "translationProgress"
        const val EVENT_SUBTITLE_COMPLETED = "subtitleCompleted"
        const val EVENT_SUBTITLE_ERROR = "subtitleError"
    }

    private val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var modelManager: ModelManager
    private lateinit var jobManager: SubtitleJobManager
    private lateinit var preferencesStore: UserPreferencesStore

    override fun load() {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            SubtitlePluginEntryPoint::class.java
        )
        modelManager = entry.modelManager()
        jobManager = entry.subtitleJobManager()
        preferencesStore = entry.userPreferencesStore()

        jobManager.setEventListener(object : SubtitleEventListener {
            override fun onTranscriptionState(state: SubtitleJobState) {
                pluginScope.launch {
                    when (state.stage) {
                        SubtitlePipelineStage.COMPLETED -> {
                            notifyListeners(EVENT_SUBTITLE_COMPLETED, stateToJsObject(state))
                        }
                        SubtitlePipelineStage.FAILED -> {
                            notifyListeners(EVENT_SUBTITLE_ERROR, stateToJsObject(state))
                        }
                        else -> {
                            notifyListeners(EVENT_TRANSCRIPTION_PROGRESS, stateToJsObject(state))
                        }
                    }
                }
            }

            override fun onTranslationProgress(jobId: String, completed: Int, total: Int) {
                pluginScope.launch {
                    val payload = JSObject().apply {
                        put("jobId", jobId)
                        put("completed", completed)
                        put("total", total)
                        put("progress", if (total > 0) (completed * 100) / total else 0)
                    }
                    notifyListeners(EVENT_TRANSLATION_PROGRESS, payload)
                }
            }
        })
    }

    @PluginMethod
    fun getModelStatus(call: PluginCall) {
        pluginScope.launch {
            val modelIdParam = call.getString("modelId")
            if (!modelIdParam.isNullOrBlank()) {
                val model = WhisperModelId.fromId(modelIdParam)
                val status = modelManager.refreshStatus(model, verifyHash = false)
                val out = modelStatusToJs(status).apply {
                    put("storageUsageBytes", modelManager.getStorageUsageBytes())
                }
                call.resolve(out)
                return@launch
            }
            modelManager.refreshAllStatuses(verifyHashes = false)
            val list = JSArray()
            modelManager.statuses.value.values.forEach { list.put(modelStatusToJs(it)) }
            call.resolve(
                JSObject().apply {
                    put("models", list)
                    put("storageUsageBytes", modelManager.getStorageUsageBytes())
                }
            )
        }
    }

    @PluginMethod
    fun downloadModel(call: PluginCall) {
        val model = WhisperModelId.fromId(call.getString("modelId"))
        pluginScope.launch {
            val res = modelManager.downloadModel(model) { status ->
                notifyListeners(EVENT_MODEL_DOWNLOAD_PROGRESS, modelStatusToJs(status))
            }
            res.onSuccess { file ->
                val status = modelManager.refreshStatus(model, verifyHash = false)
                call.resolve(
                    modelStatusToJs(status).apply {
                        put("ok", true)
                        put("filePath", file.absolutePath)
                    }
                )
            }.onFailure { err ->
                call.reject(err.message ?: "Model download failed", "MODEL_DOWNLOAD_ERROR")
            }
        }
    }

    @PluginMethod
    fun deleteModel(call: PluginCall) {
        val model = WhisperModelId.fromId(call.getString("modelId"))
        pluginScope.launch {
            val deleted = modelManager.deleteModel(model)
            call.resolve(
                JSObject().apply {
                    put("ok", deleted)
                    put("modelId", model.id)
                    put("storageUsageBytes", modelManager.getStorageUsageBytes())
                }
            )
        }
    }

    @PluginMethod
    fun getSubtitleSettings(call: PluginCall) {
        pluginScope.launch {
            val prefs = preferencesStore.preferences.first()
            call.resolve(settingsToJs(prefs.aiSubtitleSettings))
        }
    }

    @PluginMethod
    fun updateSubtitleSettings(call: PluginCall) {
        pluginScope.launch {
            val current = preferencesStore.preferences.first().aiSubtitleSettings
            val updated = SubtitleSettings(
                enabled = call.getBoolean("enabled") ?: current.enabled,
                modelId = call.getString("modelId")?.let { WhisperModelId.fromId(it) } ?: current.modelId,
                mode = call.getString("mode")?.let { SubtitleMode.fromId(it) } ?: current.mode,
                sourceLanguage = call.getString("sourceLanguage")?.let { SubtitleLanguage.fromCode(it) }
                    ?: current.sourceLanguage,
                targetLanguage = call.getString("targetLanguage")?.let { SubtitleLanguage.fromCode(it) }
                    ?: current.targetLanguage,
                translateOutputInAutoMode = call.getBoolean("translateOutputInAutoMode")
                    ?: current.translateOutputInAutoMode,
                format = call.getString("format")?.let { SubtitleFormat.fromExt(it) } ?: current.format,
                outputType = call.getString("outputType")?.let { SubtitleOutputType.fromId(it) }
                    ?: current.outputType
            )
            preferencesStore.updateAiSubtitleSettings(updated)
            call.resolve(settingsToJs(updated))
        }
    }

    @PluginMethod
    fun startTranscription(call: PluginCall) {
        val rawUri = call.getString("sourceUri")?.trim().orEmpty()
        if (rawUri.isEmpty()) {
            call.reject("sourceUri is required", "INVALID_ARGUMENT")
            return
        }
        val uri = runCatching { Uri.parse(rawUri) }.getOrNull()
        if (uri == null || (uri.scheme != "content" && uri.scheme != "file")) {
            call.reject("Invalid content or file URI", "INVALID_URI")
            return
        }
        val mediaTitle = call.getString("mediaTitle")?.trim().orEmpty().ifEmpty { "InstaFlow Video" }
        val outputTypeOverride = call.getString("outputType")?.let { SubtitleOutputType.fromId(it) }

        pluginScope.launch {
            val settings = preferencesStore.preferences.first().aiSubtitleSettings
            val started = jobManager.startSubtitleJob(uri, mediaTitle, settings, outputTypeOverride)
            started.onSuccess { jobId ->
                call.resolve(
                    JSObject().apply {
                        put("ok", true)
                        put("jobId", jobId)
                    }
                )
            }.onFailure { err ->
                call.reject(err.message ?: "Unable to start AI Subtitle", "SUBTITLE_START_ERROR")
            }
        }
    }

    @PluginMethod
    fun cancelTranscription(call: PluginCall) {
        val jobId = call.getString("jobId")
        jobManager.cancelJob(jobId)
        call.resolve(
            JSObject().apply {
                put("ok", true)
                put("cancelled", true)
                put("jobId", jobId ?: JSONObject.NULL)
            }
        )
    }

    override fun handleOnDestroy() {
        jobManager.setEventListener(null)
        pluginScope.cancel()
        super.handleOnDestroy()
    }

    private fun settingsToJs(s: SubtitleSettings): JSObject = JSObject().apply {
        put("enabled", s.enabled)
        put("modelId", s.modelId.id)
        put("mode", s.mode.id)
        put("sourceLanguage", s.sourceLanguage.code)
        put("targetLanguage", s.targetLanguage.code)
        put("translateOutputInAutoMode", s.translateOutputInAutoMode)
        put("format", s.format.ext)
        put("outputType", s.outputType.id)
    }

    private fun modelStatusToJs(info: com.instaflow.hasyim56.subtitle.model.ModelStatusInfo): JSObject = JSObject().apply {
        put("modelId", info.model.id)
        put("displayName", info.model.displayName)
        put("isMultilingual", info.model.isMultilingual)
        put("state", info.state.name)
        put("downloadedBytes", info.downloadedBytes)
        put("totalBytes", info.totalBytes)
        put("progressPercent", info.progressPercent)
        put("filePath", info.filePath ?: JSONObject.NULL)
        put("errorMessage", info.errorMessage ?: JSONObject.NULL)
        put("isRecommendedForDevice", info.isRecommendedForDevice)
        put("engine", info.model.engine.id)
        put("speedBytesPerSec", info.speedBytesPerSec)
        put("etaSeconds", info.etaSeconds ?: JSONObject.NULL)
        put("retryAttempt", info.retryAttempt)
        put("maxRetries", info.maxRetries)
        put("statusMessage", info.statusMessage ?: JSONObject.NULL)
        put("isResumed", info.isResumed)
        put("license", info.model.licenseSummary)
        put("licenseUrl", info.model.licenseUrl ?: JSONObject.NULL)
        if (info.model.supportedLanguageCodes.isNotEmpty()) {
            val langs = JSArray()
            info.model.supportedLanguageCodes.sorted().forEach { langs.put(it) }
            put("supportedLanguages", langs)
        }
    }

    private fun stateToJsObject(state: SubtitleJobState): JSObject = JSObject().apply {
        put("jobId", state.jobId)
        put("mediaTitle", state.mediaTitle)
        put("sourceUri", state.sourceUri)
        put("stage", state.stage.name)
        put("stageLabel", state.stage.label)
        put("progressPercent", state.progressPercent ?: JSONObject.NULL)
        put("detectedLanguage", state.detectedLanguage ?: JSONObject.NULL)
        put("languageConfidence", state.languageConfidence?.toDouble() ?: JSONObject.NULL)
        put("lowConfidenceWarning", state.lowConfidenceWarning ?: JSONObject.NULL)
        put("errorCode", state.errorCode ?: JSONObject.NULL)
        put("errorMessage", state.errorMessage ?: JSONObject.NULL)
        state.result?.let { r ->
            put(
                "result",
                JSObject().apply {
                    put("outputUri", r.outputUri)
                    put("fileName", r.fileName)
                    put("format", r.format.ext)
                    put("detectedSourceLanguage", r.detectedSourceLanguage)
                    put("targetLanguage", r.targetLanguage ?: JSONObject.NULL)
                    put("segmentCount", r.segmentCount)
                    put("translationApplied", r.translationApplied)
                    put("outputType", r.outputType.id)
                    put("videoOutputUri", r.videoOutputUri ?: JSONObject.NULL)
                    put("videoFileName", r.videoFileName ?: JSONObject.NULL)
                    put("subtitleOutputUri", r.subtitleOutputUri ?: JSONObject.NULL)
                    put("subtitleFileName", r.subtitleFileName ?: JSONObject.NULL)
                    put("outputSizeBytes", r.outputSizeBytes)
                    put("audioPreserved", r.audioPreserved)
                }
            )
        }
    }
}
