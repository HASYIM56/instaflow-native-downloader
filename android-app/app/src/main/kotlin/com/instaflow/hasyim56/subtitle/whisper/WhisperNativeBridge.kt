package com.instaflow.hasyim56.subtitle.whisper

import android.os.Build
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import java.io.File

interface WhisperProgressListener {
    fun onProgress(progress: Int)
}

interface WhisperBackend {
    val isAvailable: Boolean
    val unavailableReason: String?
    fun initContext(modelPath: String): Long
    fun freeContext(contextPtr: Long)
    fun isMultilingual(contextPtr: Long): Boolean
    fun createCancelToken(): Long
    fun cancel(tokenPtr: Long)
    fun freeCancelToken(tokenPtr: Long)
    fun detectLanguage(contextPtr: Long, numThreads: Int, audioData: FloatArray): String
    fun detectLanguageWithCancel(
        contextPtr: Long,
        numThreads: Int,
        audioData: FloatArray,
        cancelTokenPtr: Long
    ): String = detectLanguage(contextPtr, numThreads, audioData)
    fun transcribe(
        contextPtr: Long,
        numThreads: Int,
        language: String,
        translateToEnglish: Boolean,
        audioData: FloatArray,
        cancelTokenPtr: Long,
        callback: WhisperProgressListener?
    ): Int
    fun getDetectedLanguage(contextPtr: Long): String
    fun getSegmentCount(contextPtr: Long): Int
    fun getSegmentT0(contextPtr: Long, index: Int): Long
    fun getSegmentT1(contextPtr: Long, index: Int): Long
    fun getSegmentText(contextPtr: Long, index: Int): String
    fun getSegmentNoSpeechProb(contextPtr: Long, index: Int): Float
    fun getSystemInfo(): String
}

object WhisperNativeBridge : WhisperBackend {
    private const val TAG = "WhisperNativeBridge"

    @Volatile
    private var loaded: Boolean = false

    @Volatile
    private var loadFailureMessage: String? = null

    init {
        loadNativeLibraries()
    }

    private fun loadNativeLibraries() {
        try {
            val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
            val useFp16 = primaryAbi == "arm64-v8a" && cpuSupportsFp16()
            if (useFp16) {
                runCatching {
                    System.loadLibrary("instaflow_whisper_v8fp16")
                    loaded = true
                    InstaFlowLog.i(TAG, "Loaded libinstaflow_whisper_v8fp16.so ($primaryAbi)")
                    runCatching { InstaFlowLog.i(TAG, "Whisper system info: ${nativeGetSystemInfo()}") }
                    return
                }.onFailure {
                    InstaFlowLog.w(TAG, "FP16 Whisper library unavailable, falling back to base", it)
                }
            }
            System.loadLibrary("instaflow_whisper")
            loaded = true
            InstaFlowLog.i(TAG, "Loaded libinstaflow_whisper.so ($primaryAbi)")
            runCatching { InstaFlowLog.i(TAG, "Whisper system info: ${nativeGetSystemInfo()}") }
        } catch (t: UnsatisfiedLinkError) {
            loaded = false
            loadFailureMessage = t.message ?: "Native Whisper library failed to load"
            InstaFlowLog.e(TAG, "Whisper native library load error", t)
        } catch (t: Throwable) {
            loaded = false
            loadFailureMessage = t.message ?: "Unexpected native load failure"
            InstaFlowLog.e(TAG, "Whisper native init error", t)
        }
    }

    private fun cpuSupportsFp16(): Boolean {
        return runCatching {
            val info = File("/proc/cpuinfo").readText()
            info.contains("fphp") || info.contains("asimdhp")
        }.getOrDefault(false)
    }

    override val isAvailable: Boolean
        get() = loaded

    override val unavailableReason: String?
        get() = loadFailureMessage

    override fun initContext(modelPath: String): Long = nativeInitContext(modelPath)
    override fun freeContext(contextPtr: Long) = nativeFreeContext(contextPtr)
    override fun isMultilingual(contextPtr: Long): Boolean = nativeIsMultilingual(contextPtr)
    override fun createCancelToken(): Long = nativeCreateCancelToken()
    override fun cancel(tokenPtr: Long) = nativeCancel(tokenPtr)
    override fun freeCancelToken(tokenPtr: Long) = nativeFreeCancelToken(tokenPtr)
    override fun detectLanguage(contextPtr: Long, numThreads: Int, audioData: FloatArray): String =
        nativeDetectLanguage(contextPtr, numThreads, audioData)

    override fun detectLanguageWithCancel(
        contextPtr: Long,
        numThreads: Int,
        audioData: FloatArray,
        cancelTokenPtr: Long
    ): String = nativeDetectLanguageWithCancel(contextPtr, numThreads, audioData, cancelTokenPtr)

    override fun transcribe(
        contextPtr: Long,
        numThreads: Int,
        language: String,
        translateToEnglish: Boolean,
        audioData: FloatArray,
        cancelTokenPtr: Long,
        callback: WhisperProgressListener?
    ): Int = nativeTranscribe(
        contextPtr = contextPtr,
        numThreads = numThreads,
        language = language,
        translateToEnglish = translateToEnglish,
        audioData = audioData,
        cancelTokenPtr = cancelTokenPtr,
        callback = callback
    )

    override fun getDetectedLanguage(contextPtr: Long): String = nativeGetDetectedLanguage(contextPtr)
    override fun getSegmentCount(contextPtr: Long): Int = nativeGetSegmentCount(contextPtr)
    override fun getSegmentT0(contextPtr: Long, index: Int): Long = nativeGetSegmentT0(contextPtr, index)
    override fun getSegmentT1(contextPtr: Long, index: Int): Long = nativeGetSegmentT1(contextPtr, index)
    override fun getSegmentText(contextPtr: Long, index: Int): String = nativeGetSegmentText(contextPtr, index)
    override fun getSegmentNoSpeechProb(contextPtr: Long, index: Int): Float =
        nativeGetSegmentNoSpeechProb(contextPtr, index)

    override fun getSystemInfo(): String = if (loaded) nativeGetSystemInfo() else "unavailable"

    private external fun nativeInitContext(modelPath: String): Long
    private external fun nativeFreeContext(contextPtr: Long)
    private external fun nativeIsMultilingual(contextPtr: Long): Boolean
    private external fun nativeCreateCancelToken(): Long
    private external fun nativeCancel(tokenPtr: Long)
    private external fun nativeFreeCancelToken(tokenPtr: Long)
    private external fun nativeDetectLanguage(contextPtr: Long, numThreads: Int, audioData: FloatArray): String
    private external fun nativeDetectLanguageWithCancel(
        contextPtr: Long,
        numThreads: Int,
        audioData: FloatArray,
        cancelTokenPtr: Long
    ): String
    private external fun nativeTranscribe(
        contextPtr: Long,
        numThreads: Int,
        language: String,
        translateToEnglish: Boolean,
        audioData: FloatArray,
        cancelTokenPtr: Long,
        callback: WhisperProgressListener?
    ): Int

    private external fun nativeGetDetectedLanguage(contextPtr: Long): String
    private external fun nativeGetSegmentCount(contextPtr: Long): Int
    private external fun nativeGetSegmentT0(contextPtr: Long, index: Int): Long
    private external fun nativeGetSegmentT1(contextPtr: Long, index: Int): Long
    private external fun nativeGetSegmentText(contextPtr: Long, index: Int): String
    private external fun nativeGetSegmentNoSpeechProb(contextPtr: Long, index: Int): Float
    private external fun nativeGetSystemInfo(): String
}
