package com.instaflow.hasyim56.capacitor.hasyim56

import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/**
 * Isolated Capacitor plugin exposing Instagram single-image and carousel downloads
 * backed by the official Instaloader Python API via Chaquopy.
 */
@CapacitorPlugin(name = "Hasyim56Instaloader")
class Hasyim56InstaloaderPlugin : Plugin() {

    companion object {
        const val PLUGIN_SIGNATURE = Hasyim56InstaloaderBridge.PLUGIN_SIGNATURE
        const val EVENT_PROGRESS = "hasyim56_instaloader_progress"
        const val EVENT_RESULT = "hasyim56_instaloader_result"
        const val EVENT_ERROR = "hasyim56_instaloader_error"
    }

    private val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun emitJsonEvent(eventName: String, rawJson: String) {
        runCatching {
            val obj = JSONObject(rawJson)
            notifyListeners(eventName, JSObject.fromJSONObject(obj))
        }
    }

    @PluginMethod
    fun getEngineInfo(call: PluginCall) {
        pluginScope.launch {
            runCatching {
                val appContext = context.applicationContext
                Hasyim56InstaloaderBridge.ensureStarted(appContext)
                val workDir = Hasyim56InstaloaderBridge.resolveWorkDir(appContext).absolutePath
                JSONObject(Hasyim56InstaloaderBridge.callInstaloader("get_instaloader_info_hasyim56", workDir))
            }.onSuccess { obj ->
                call.resolve(JSObject.fromJSONObject(obj))
            }.onFailure { err ->
                call.reject("INSTALOADER_INFO_ERROR: ${err.message}", "INSTALOADER_UNAVAILABLE")
            }
        }
    }

    @PluginMethod
    fun validateEnvironment(call: PluginCall) {
        pluginScope.launch {
            runCatching {
                val appContext = context.applicationContext
                Hasyim56InstaloaderBridge.ensureStarted(appContext)
                val workDir = Hasyim56InstaloaderBridge.resolveWorkDir(appContext).absolutePath
                JSONObject(Hasyim56InstaloaderBridge.callInstaloader("validate_instaloader_env_hasyim56", workDir))
            }.onSuccess { obj ->
                call.resolve(JSObject.fromJSONObject(obj))
            }.onFailure { err ->
                call.reject("INSTALOADER_ENV_ERROR: ${err.message}", "INSTALOADER_UNAVAILABLE")
            }
        }
    }

    @PluginMethod
    fun inspectImages(call: PluginCall) {
        val url = call.getString("url")?.trim().orEmpty()
        if (!Hasyim56InstaloaderBridge.isValidInstagramShortcodeUrl(url)) {
            call.reject("URL must be a valid HTTPS Instagram Post, Reel, or TV link.", "INVALID_URL")
            return
        }
        val maxItems = call.getInt("maxItems") ?: 25
        pluginScope.launch {
            runCatching {
                val appContext = context.applicationContext
                Hasyim56InstaloaderBridge.ensureStarted(appContext)
                val workDir = Hasyim56InstaloaderBridge.resolveWorkDir(appContext).absolutePath
                JSONObject(
                    Hasyim56InstaloaderBridge.callInstaloader(
                        "inspect_images_hasyim56",
                        url,
                        workDir,
                        maxItems
                    )
                )
            }.onSuccess { obj ->
                if (obj.optBoolean("ok", false)) {
                    call.resolve(JSObject.fromJSONObject(obj))
                } else {
                    call.reject(
                        obj.optString("message", "Instaloader inspection failed."),
                        obj.optString("errorCode", "INSPECT_ERROR")
                    )
                }
            }.onFailure { err ->
                call.reject(err.message ?: "Instaloader inspection failed.", "INSTALOADER_UNAVAILABLE")
            }
        }
    }

    @PluginMethod
    fun downloadImages(call: PluginCall) {
        val url = call.getString("url")?.trim().orEmpty()
        if (!Hasyim56InstaloaderBridge.isValidInstagramShortcodeUrl(url)) {
            call.reject("URL must be a valid HTTPS Instagram Post, Reel, or TV link.", "INVALID_URL")
            return
        }
        val jobId = call.getString("jobId")?.trim().orEmpty().ifEmpty { "igimg_${UUID.randomUUID()}" }
        val optionsJson = call.getObject("options")?.toString() ?: "{}"

        pluginScope.launch {
            runCatching {
                val appContext = context.applicationContext
                Hasyim56InstaloaderBridge.ensureStarted(appContext)
                val workDir = Hasyim56InstaloaderBridge.resolveWorkDir(appContext).absolutePath
                val callback = object : Hasyim56ProgressCallback {
                    override fun onProgress(payloadJson: String) {
                        emitJsonEvent(EVENT_PROGRESS, payloadJson)
                    }
                }
                val raw = Hasyim56InstaloaderBridge.callInstaloader(
                    "download_images_hasyim56",
                    jobId,
                    url,
                    workDir,
                    optionsJson,
                    callback
                )
                JSONObject(raw)
            }.onSuccess { obj ->
                if (obj.optBoolean("ok", false)) {
                    emitJsonEvent(EVENT_RESULT, obj.toString())
                    call.resolve(JSObject.fromJSONObject(obj))
                } else {
                    emitJsonEvent(EVENT_ERROR, obj.toString())
                    call.reject(
                        obj.optString("message", "Instaloader download failed."),
                        obj.optString("errorCode", "DOWNLOAD_ERROR")
                    )
                }
            }.onFailure { err ->
                call.reject(err.message ?: "Instaloader download failed.", "INSTALOADER_UNAVAILABLE")
            }
        }
    }

    @PluginMethod
    fun cancelDownload(call: PluginCall) {
        val jobId = call.getString("jobId")?.trim().orEmpty()
        if (jobId.isEmpty()) {
            call.reject("jobId is required", "INVALID_ARGUMENT")
            return
        }
        pluginScope.launch {
            runCatching {
                val appContext = context.applicationContext
                Hasyim56InstaloaderBridge.ensureStarted(appContext)
                JSONObject(Hasyim56InstaloaderBridge.callInstaloader("cancel_instaloader_job_hasyim56", jobId))
            }.onSuccess { obj ->
                call.resolve(JSObject.fromJSONObject(obj))
            }.onFailure { err ->
                call.reject(err.message ?: "Unable to cancel download.", "CANCEL_ERROR")
            }
        }
    }

    override fun handleOnDestroy() {
        pluginScope.cancel()
        super.handleOnDestroy()
    }
}
