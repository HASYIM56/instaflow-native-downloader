package com.instaflow.hasyim56.capacitor.hasyim56

import android.app.Activity
import android.content.Intent
import androidx.activity.result.ActivityResult
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.ActivityCallback
import com.getcapacitor.annotation.CapacitorPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject

@CapacitorPlugin(name = "Hasyim56YtDlp")
class Hasyim56YtDlpPlugin : Plugin() {

    companion object {
        const val PLUGIN_SIGNATURE = Hasyim56ChaquopyRuntime.PLUGIN_SIGNATURE
        const val EVENT_STATUS = "hasyim56_status"
        const val EVENT_PROGRESS = "hasyim56_progress"
        const val EVENT_STAGE = "hasyim56_stage"
        const val EVENT_RESULT = "hasyim56_result"
        const val EVENT_ERROR = "hasyim56_error"
    }

    private val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var storageManager: Hasyim56StorageManager
    private lateinit var engineService: Hasyim56YtDlpService

    override fun load() {
        val appContext = context.applicationContext
        storageManager = Hasyim56StorageManager(appContext)
        engineService = Hasyim56YtDlpService(
            appContext = appContext,
            pythonBridge = Hasyim56ChaquopyRuntime,
            storageManager = storageManager
        )
        engineService.setEventSink(object : Hasyim56EventSink {
            override fun onStatus(snapshot: Hasyim56JobSnapshot) {
                emitEvent(EVENT_STATUS, snapshot)
            }

            override fun onProgress(snapshot: Hasyim56JobSnapshot) {
                emitEvent(EVENT_PROGRESS, snapshot)
            }

            override fun onStage(snapshot: Hasyim56JobSnapshot) {
                emitEvent(EVENT_STAGE, snapshot)
            }

            override fun onResult(snapshot: Hasyim56JobSnapshot) {
                emitEvent(EVENT_RESULT, snapshot)
            }

            override fun onError(snapshot: Hasyim56JobSnapshot) {
                emitEvent(EVENT_ERROR, snapshot)
            }
        })
    }

    private fun emitEvent(eventName: String, snapshot: Hasyim56JobSnapshot) {
        pluginScope.launch {
            runCatching {
                notifyListeners(eventName, JSObject.fromJSONObject(snapshot.toJsonObject()))
            }
        }
    }

    @PluginMethod
    fun initialize(call: PluginCall) {
        pluginScope.launch {
            runCatching { engineService.initialize() }
                .onSuccess { obj -> call.resolve(JSObject.fromJSONObject(obj)) }
                .onFailure { err -> call.reject("HASYIM56_INIT_ERROR: ${err.message}", "INIT_ERROR") }
        }
    }

    @PluginMethod
    fun getEngineInfo(call: PluginCall) {
        pluginScope.launch {
            runCatching { engineService.getEngineInfo() }
                .onSuccess { obj -> call.resolve(JSObject.fromJSONObject(obj)) }
                .onFailure { err -> call.reject("HASYIM56_INFO_ERROR: ${err.message}", "INFO_ERROR") }
        }
    }

    @PluginMethod
    fun validateEnvironment(call: PluginCall) {
        pluginScope.launch {
            runCatching { engineService.validateEnvironment() }
                .onSuccess { obj -> call.resolve(JSObject.fromJSONObject(obj)) }
                .onFailure { err -> call.reject("HASYIM56_ENV_ERROR: ${err.message}", "ENV_ERROR") }
        }
    }

    @PluginMethod
    fun inspectMedia(call: PluginCall) {
        val url = call.getString("url")?.trim().orEmpty()
        if (url.isEmpty()) {
            call.reject("URL is required", "INVALID_URL")
            return
        }
        pluginScope.launch {
            runCatching { engineService.inspectMedia(url) }
                .onSuccess { obj ->
                    if (obj.optBoolean("ok", false)) {
                        call.resolve(JSObject.fromJSONObject(obj))
                    } else {
                        call.reject(
                            obj.optString("message", "Inspection failed"),
                            obj.optString("errorCode", "INSPECT_ERROR")
                        )
                    }
                }
                .onFailure { err -> call.reject(err.message ?: "Inspection failed", "INSPECT_ERROR") }
        }
    }

    @PluginMethod
    fun startProcessing(call: PluginCall) {
        val url = call.getString("url")?.trim().orEmpty()
        val formatId = call.getString("formatId")?.trim().orEmpty().ifEmpty { "hd_1080p" }
        val timeoutMs = call.getInt("timeoutMs")?.toLong() ?: 180_000L
        val requestedJobId = call.getString("jobId")

        if (url.isEmpty()) {
            call.reject("URL is required", "INVALID_URL")
            return
        }

        val started = engineService.startProcessing(
            url = url,
            formatId = formatId,
            timeoutMs = timeoutMs,
            requestedJobId = requestedJobId
        )

        started.onSuccess { snap ->
            call.resolve(JSObject.fromJSONObject(snap.toJsonObject()))
        }.onFailure { err ->
            val msg = err.message ?: "Unable to start processing"
            val code = if (msg.startsWith("CONCURRENCY_LIMIT")) "CONCURRENCY_LIMIT" else "START_ERROR"
            call.reject(msg, code)
        }
    }

    @PluginMethod
    fun cancelProcessing(call: PluginCall) {
        val jobId = call.getString("jobId")?.trim().orEmpty()
        if (jobId.isEmpty()) {
            call.reject("jobId is required", "INVALID_ARGUMENT")
            return
        }
        val cancelled = engineService.cancelProcessing(jobId)
        val out = JSObject().apply {
            put("pluginSignature", PLUGIN_SIGNATURE)
            put("jobId", jobId)
            put("cancelled", cancelled != null)
            if (cancelled != null) {
                put("snapshot", JSObject.fromJSONObject(cancelled.toJsonObject()))
            }
        }
        call.resolve(out)
    }

    @PluginMethod
    fun getJobStatus(call: PluginCall) {
        val jobId = call.getString("jobId")?.trim()
        if (jobId.isNullOrEmpty()) {
            val all = JSArray()
            engineService.getAllJobs().forEach { all.put(it.toJsonObject()) }
            val out = JSObject().apply {
                put("pluginSignature", PLUGIN_SIGNATURE)
                put("jobs", all)
            }
            call.resolve(out)
            return
        }

        val snap = engineService.getJobStatus(jobId)
        if (snap == null) {
            call.reject("Job not found: $jobId", "NOT_FOUND")
            return
        }
        call.resolve(JSObject.fromJSONObject(snap.toJsonObject()))
    }

    @PluginMethod
    fun pickStorageDirectory(call: PluginCall) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
        startActivityForResult(call, intent, "handleSafTreeResult")
    }

    @ActivityCallback
    private fun handleSafTreeResult(call: PluginCall?, result: ActivityResult) {
        if (call == null) return
        if (result.resultCode != Activity.RESULT_OK) {
            call.resolve(
                JSObject().apply {
                    put("pluginSignature", PLUGIN_SIGNATURE)
                    put("selected", false)
                    put("treeUri", storageManager.getPersistedTreeUri()?.toString() ?: JSONObject.NULL)
                }
            )
            return
        }
        val treeUri = result.data?.data
        if (treeUri != null) {
            storageManager.persistTreeUri(treeUri)
        }
        call.resolve(
            JSObject().apply {
                put("pluginSignature", PLUGIN_SIGNATURE)
                put("selected", treeUri != null)
                put("treeUri", treeUri?.toString() ?: JSONObject.NULL)
            }
        )
    }

    @PluginMethod
    fun clearStorageDirectory(call: PluginCall) {
        storageManager.clearPersistedTreeUri()
        call.resolve(
            JSObject().apply {
                put("pluginSignature", PLUGIN_SIGNATURE)
                put("cleared", true)
            }
        )
    }

    override fun handleOnDestroy() {
        engineService.setEventSink(null)
        engineService.shutdown()
        pluginScope.cancel()
        super.handleOnDestroy()
    }
}
