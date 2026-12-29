package com.instaflow.hasyim56.subtitle.tinyasr

import android.os.Build
import com.instaflow.hasyim56.core.logging.InstaFlowLog

interface TinyAsrProgressListener {
    fun onProgress(progress: Int)
}

interface TinyAsrBackend {
    val isAvailable: Boolean
    val unavailableReason: String?
    val supportedAbis: List<String> get() = emptyList()
    val libraryName: String get() = "libinstaflow_tinyasr.so"
    fun getVersion(): Int
    fun initContext(modelPath: String, vadPath: String, numThreads: Int): Long
    fun getSupportedLanguages(contextPtr: Long): String = "[]"
    fun detectLanguage(
        lidPath: String,
        vadPath: String?,
        audioData: FloatArray,
        candidates: String
    ): String = """{"ok":false,"code":"LID_UNAVAILABLE"}"""
    fun freeContext(contextPtr: Long)
    fun createCancelToken(): Long
    fun cancel(tokenPtr: Long)
    fun freeCancelToken(tokenPtr: Long)
    fun transcribeFile(
        contextPtr: Long,
        language: String,
        audioData: FloatArray,
        beamSize: Int,
        cancelTokenPtr: Long,
        callback: TinyAsrProgressListener?
    ): String
}

object TinyAsrNativeBridge : TinyAsrBackend {
    private const val TAG = "TinyAsrNativeBridge"
    private const val LIB_BASE_NAME = "instaflow_tinyasr"
    private const val LIB_FILE_NAME = "libinstaflow_tinyasr.so"

    @Volatile
    private var loaded: Boolean = false

    @Volatile
    private var loadFailureMessage: String? = null

    @Volatile
    private var deviceAbis: List<String> = readDeviceAbis()

    init {
        loadNativeLibrary()
    }

    private fun readDeviceAbis(): List<String> {
        return runCatching {
            val abis = Build.SUPPORTED_ABIS
            if (abis != null && abis.isNotEmpty()) abis.toList() else emptyList()
        }.getOrDefault(emptyList())
    }

    private fun loadNativeLibrary() {
        deviceAbis = readDeviceAbis()
        val abiSummary = if (deviceAbis.isEmpty()) "unknown" else deviceAbis.joinToString(",")
        try {
            System.loadLibrary(LIB_BASE_NAME)
            loaded = true
            val ver = runCatching { nativeGetVersion() }.getOrDefault(0)
            InstaFlowLog.i(TAG, "Loaded $LIB_FILE_NAME (version=$ver, abis=[$abiSummary])")
        } catch (t: UnsatisfiedLinkError) {
            loaded = false
            loadFailureMessage = t.message ?: "$LIB_FILE_NAME not bundled in this APK build"
            val hasSupportedAbi = deviceAbis.isEmpty() || deviceAbis.any { it in TinyAsrSpec.SUPPORTED_ABIS }
            InstaFlowLog.w(
                TAG,
                "TinyASR native library unavailable: lib=$LIB_FILE_NAME abis=[$abiSummary] " +
                    "abiSupported=$hasSupportedAbi reason=$loadFailureMessage"
            )
        } catch (t: Throwable) {
            loaded = false
            loadFailureMessage = t.message ?: "Unexpected TinyASR native load error"
            InstaFlowLog.e(
                TAG,
                "TinyASR native init error: lib=$LIB_FILE_NAME abis=[$abiSummary] reason=$loadFailureMessage",
                t
            )
        }
    }

    fun isDeviceAbiSupported(): Boolean {
        val abis = deviceAbis
        if (abis.isEmpty()) return true
        return abis.any { it in TinyAsrSpec.SUPPORTED_ABIS }
    }

    override val isAvailable: Boolean
        get() = loaded

    override val unavailableReason: String?
        get() = loadFailureMessage

    override val supportedAbis: List<String>
        get() = deviceAbis

    override val libraryName: String
        get() = LIB_FILE_NAME

    override fun getVersion(): Int = if (loaded) nativeGetVersion() else 0

    override fun initContext(modelPath: String, vadPath: String, numThreads: Int): Long =
        nativeInitContext(modelPath, vadPath, numThreads)

    override fun getSupportedLanguages(contextPtr: Long): String =
        if (loaded) runCatching { nativeGetSupportedLanguages(contextPtr) }.getOrDefault("[]") else "[]"

    override fun detectLanguage(
        lidPath: String,
        vadPath: String?,
        audioData: FloatArray,
        candidates: String
    ): String = if (loaded) {
        runCatching {
            nativeDetectLanguage(lidPath, vadPath, audioData, candidates)
        }.getOrElse {
            """{"ok":false,"code":"LID_NATIVE_ERROR"}"""
        }
    } else {
        """{"ok":false,"code":"TINYASR_NATIVE_UNAVAILABLE"}"""
    }

    override fun freeContext(contextPtr: Long) = nativeFreeContext(contextPtr)

    override fun createCancelToken(): Long = nativeCreateCancelToken()

    override fun cancel(tokenPtr: Long) = nativeCancel(tokenPtr)

    override fun freeCancelToken(tokenPtr: Long) = nativeFreeCancelToken(tokenPtr)

    override fun transcribeFile(
        contextPtr: Long,
        language: String,
        audioData: FloatArray,
        beamSize: Int,
        cancelTokenPtr: Long,
        callback: TinyAsrProgressListener?
    ): String = nativeTranscribe(
        contextPtr = contextPtr,
        language = language,
        audioData = audioData,
        beamSize = beamSize,
        cancelTokenPtr = cancelTokenPtr,
        callback = callback
    )

    private external fun nativeGetVersion(): Int
    private external fun nativeInitContext(modelPath: String, vadPath: String, numThreads: Int): Long
    private external fun nativeGetSupportedLanguages(contextPtr: Long): String
    private external fun nativeDetectLanguage(
        lidPath: String,
        vadPath: String?,
        audioData: FloatArray,
        candidates: String
    ): String
    private external fun nativeFreeContext(contextPtr: Long)
    private external fun nativeCreateCancelToken(): Long
    private external fun nativeCancel(tokenPtr: Long)
    private external fun nativeFreeCancelToken(tokenPtr: Long)
    private external fun nativeTranscribe(
        contextPtr: Long,
        language: String,
        audioData: FloatArray,
        beamSize: Int,
        cancelTokenPtr: Long,
        callback: TinyAsrProgressListener?
    ): String
}
