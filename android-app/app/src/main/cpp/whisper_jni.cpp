#include <jni.h>
#include <android/log.h>
#include "whisper.h"

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#define LOG_TAG "InstaFlowWhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct CancelToken {
    std::atomic<bool> cancelled{false};
};

struct CallbackContext {
    JNIEnv * env = nullptr;
    jobject listener = nullptr;
    jmethodID onProgressMethod = nullptr;
    CancelToken * cancelToken = nullptr;
    std::thread::id ownerThreadId{};
    int64_t totalAudioCs = 1;
    int64_t halfNodesPerChunk = 600;
    std::atomic<int64_t> nodesInChunk{0};
    int chunkSpanPct = 98;
    int chunkBasePct = 0;
    int chunkCeilingPct = 98;
    int lastEmittedPct = -1;
    bool isDetectOnly = false;
};

static std::once_flag g_logInitOnce;

static void whisper_android_log_cb(enum ggml_log_level level, const char * text, void * /*user_data*/) {
    if (text == nullptr || text[0] == '\0') return;
    if (level == GGML_LOG_LEVEL_DEBUG) return;
    int prio = ANDROID_LOG_INFO;
    if (level == GGML_LOG_LEVEL_ERROR) {
        prio = ANDROID_LOG_ERROR;
    } else if (level == GGML_LOG_LEVEL_WARN) {
        prio = ANDROID_LOG_WARN;
    }
    __android_log_print(prio, LOG_TAG, "%s", text);
}

static void ensureAndroidLogging() {
    std::call_once(g_logInitOnce, []() {
        whisper_log_set(whisper_android_log_cb, nullptr);
    });
}

static bool isCancelled(const CancelToken * token) {
    return token != nullptr && token->cancelled.load(std::memory_order_acquire);
}

static void emitProgressMonotonic(CallbackContext * cbCtx, int rawProgress) {
    if (cbCtx == nullptr || cbCtx->env == nullptr || cbCtx->listener == nullptr || cbCtx->onProgressMethod == nullptr) {
        return;
    }
    if (isCancelled(cbCtx->cancelToken)) {
        return;
    }
    if (std::this_thread::get_id() != cbCtx->ownerThreadId) {
        return;
    }
    const int clamped = std::max(0, std::min(100, rawProgress));
    if (clamped <= cbCtx->lastEmittedPct) {
        return;
    }
    cbCtx->lastEmittedPct = clamped;
    cbCtx->env->CallVoidMethod(cbCtx->listener, cbCtx->onProgressMethod, static_cast<jint>(clamped));
    if (cbCtx->env->ExceptionCheck()) {
        cbCtx->env->ExceptionClear();
    }
}

static bool whisper_encoder_begin_cb(
    struct whisper_context * /*ctx*/,
    struct whisper_state * /*state*/,
    void * user_data
) {
    auto * cbCtx = static_cast<CallbackContext *>(user_data);
    if (cbCtx == nullptr) return true;
    if (isCancelled(cbCtx->cancelToken)) {
        return false;
    }
    return true;
}

static void whisper_new_segment_cb(
    struct whisper_context * ctx,
    struct whisper_state * /*state*/,
    int /*n_new*/,
    void * user_data
) {
    auto * cbCtx = static_cast<CallbackContext *>(user_data);
    if (cbCtx == nullptr || ctx == nullptr || cbCtx->isDetectOnly) return;
    if (std::this_thread::get_id() != cbCtx->ownerThreadId) return;
    const int totalSegs = whisper_full_n_segments(ctx);
    if (totalSegs > 0 && cbCtx->totalAudioCs > 0) {
        const int64_t t1Cs = whisper_full_get_segment_t1(ctx, totalSegs - 1);
        const int segPct = std::max(0, std::min(99, static_cast<int>((100LL * t1Cs) / cbCtx->totalAudioCs)));
        emitProgressMonotonic(cbCtx, segPct);
    }
}

static bool whisper_abort_cb(void * user_data) {
    auto * ctx = static_cast<CallbackContext *>(user_data);
    if (ctx == nullptr) return false;
    if (isCancelled(ctx->cancelToken)) {
        return true;
    }
    if (!ctx->isDetectOnly &&
        ctx->onProgressMethod != nullptr &&
        std::this_thread::get_id() == ctx->ownerThreadId) {
        const int64_t nodes = ctx->nodesInChunk.fetch_add(1, std::memory_order_relaxed) + 1;
        if (nodes == 1 || (nodes & 3LL) == 0) {
            const double ratio = static_cast<double>(nodes) /
                static_cast<double>(nodes + std::max<int64_t>(1LL, ctx->halfNodesPerChunk));
            const int span = std::max(1, ctx->chunkCeilingPct - ctx->chunkBasePct);
            const int subPct = std::max(1, static_cast<int>(ratio * static_cast<double>(span)));
            const int targetPct = std::min(ctx->chunkCeilingPct, ctx->chunkBasePct + subPct);
            if (targetPct > ctx->lastEmittedPct) {
                emitProgressMonotonic(ctx, targetPct);
            }
        }
    }
    return false;
}

static void whisper_progress_cb(
    struct whisper_context * /*ctx*/,
    struct whisper_state * /*state*/,
    int progress,
    void * user_data
) {
    auto * cbCtx = static_cast<CallbackContext *>(user_data);
    if (cbCtx == nullptr) return;
    if (isCancelled(cbCtx->cancelToken)) {
        return;
    }
    const int clamped = std::max(0, std::min(100, progress));
    cbCtx->chunkBasePct = clamped;
    cbCtx->chunkCeilingPct = (clamped >= 100)
        ? 100
        : std::min(99, std::max(clamped + 1, clamped + cbCtx->chunkSpanPct));
    cbCtx->nodesInChunk.store(0, std::memory_order_relaxed);
    emitProgressMonotonic(cbCtx, clamped);
}

static std::string jsonEscape(const char * input) {
    if (input == nullptr) return "";
    std::string out;
    for (const unsigned char * p = reinterpret_cast<const unsigned char *>(input); *p != '\0'; ++p) {
        const unsigned char c = *p;
        switch (c) {
            case '"':  out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out += static_cast<char>(c);
                }
        }
    }
    return out;
}

static jstring detectLanguageImpl(
    JNIEnv * env,
    jlong contextPtr,
    jint numThreads,
    jfloatArray audioData,
    jlong cancelTokenPtr
) {
    ensureAndroidLogging();
    auto * ctx = reinterpret_cast<struct whisper_context *>(contextPtr);
    if (ctx == nullptr || audioData == nullptr) {
        return env->NewStringUTF("{\"ok\":false,\"error\":\"Invalid context or audio data\"}");
    }

    auto * cancelToken = reinterpret_cast<CancelToken *>(cancelTokenPtr);
    if (isCancelled(cancelToken)) {
        return env->NewStringUTF("{\"ok\":false,\"cancelled\":true,\"error\":\"Deteksi bahasa dibatalkan.\"}");
    }

    if (whisper_is_multilingual(ctx) == 0) {
        return env->NewStringUTF("{\"ok\":true,\"language\":\"en\",\"probability\":1.0}");
    }

    const jsize nSamples = env->GetArrayLength(audioData);
    if (nSamples <= 0) {
        return env->NewStringUTF("{\"ok\":false,\"error\":\"Empty audio buffer\"}");
    }

    jfloat * samples = env->GetFloatArrayElements(audioData, nullptr);
    if (samples == nullptr) {
        return env->NewStringUTF("{\"ok\":false,\"error\":\"Unable to access audio buffer\"}");
    }

    const int threads = std::max(1, static_cast<int>(numThreads));
    const int melRc = whisper_pcm_to_mel(ctx, samples, static_cast<int>(nSamples), threads);
    env->ReleaseFloatArrayElements(audioData, samples, JNI_ABORT);

    if (isCancelled(cancelToken)) {
        return env->NewStringUTF("{\"ok\":false,\"cancelled\":true,\"error\":\"Deteksi bahasa dibatalkan.\"}");
    }

    if (melRc != 0) {
        return env->NewStringUTF("{\"ok\":false,\"error\":\"Failed computing mel spectrogram\"}");
    }

    const int maxLangId = whisper_lang_max_id();
    std::vector<float> probs(static_cast<size_t>(maxLangId + 1), 0.0f);
    const int detectedId = whisper_lang_auto_detect(ctx, 0, threads, probs.data());
    if (isCancelled(cancelToken)) {
        return env->NewStringUTF("{\"ok\":false,\"cancelled\":true,\"error\":\"Deteksi bahasa dibatalkan.\"}");
    }
    if (detectedId < 0 || detectedId > maxLangId) {
        return env->NewStringUTF("{\"ok\":false,\"error\":\"Language auto-detection failed\"}");
    }

    const char * langCode = whisper_lang_str(detectedId);
    const float rawProb = probs[static_cast<size_t>(detectedId)];
    const float prob = std::isfinite(rawProb) ? rawProb : 0.0f;

    char jsonBuf[256];
    std::snprintf(
        jsonBuf,
        sizeof(jsonBuf),
        "{\"ok\":true,\"language\":\"%s\",\"probability\":%.4f}",
        jsonEscape(langCode ? langCode : "unknown").c_str(),
        prob
    );
    return env->NewStringUTF(jsonBuf);
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeInitContext(
    JNIEnv * env,
    jobject /*thiz*/,
    jstring modelPathStr
) {
    ensureAndroidLogging();
    if (modelPathStr == nullptr) return 0;
    const char * modelPath = env->GetStringUTFChars(modelPathStr, nullptr);
    if (modelPath == nullptr) return 0;

    struct whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    struct whisper_context * ctx = whisper_init_from_file_with_params(modelPath, cparams);
    env->ReleaseStringUTFChars(modelPathStr, modelPath);

    if (ctx == nullptr) {
        LOGE("Failed to initialize Whisper context from file");
        return 0;
    }
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeFreeContext(
    JNIEnv * /*env*/,
    jobject /*thiz*/,
    jlong contextPtr
) {
    auto * ctx = reinterpret_cast<struct whisper_context *>(contextPtr);
    if (ctx != nullptr) {
        whisper_free(ctx);
    }
}

JNIEXPORT jboolean JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeIsMultilingual(
    JNIEnv * /*env*/,
    jobject /*thiz*/,
    jlong contextPtr
) {
    auto * ctx = reinterpret_cast<struct whisper_context *>(contextPtr);
    if (ctx == nullptr) return JNI_FALSE;
    return whisper_is_multilingual(ctx) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeCreateCancelToken(
    JNIEnv * /*env*/,
    jobject /*thiz*/
) {
    auto * token = new CancelToken();
    return reinterpret_cast<jlong>(token);
}

JNIEXPORT void JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeCancel(
    JNIEnv * /*env*/,
    jobject /*thiz*/,
    jlong tokenPtr
) {
    auto * token = reinterpret_cast<CancelToken *>(tokenPtr);
    if (token != nullptr) {
        token->cancelled.store(true, std::memory_order_release);
    }
}

JNIEXPORT void JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeFreeCancelToken(
    JNIEnv * /*env*/,
    jobject /*thiz*/,
    jlong tokenPtr
) {
    auto * token = reinterpret_cast<CancelToken *>(tokenPtr);
    delete token;
}

JNIEXPORT jstring JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeDetectLanguage(
    JNIEnv * env,
    jobject /*thiz*/,
    jlong contextPtr,
    jint numThreads,
    jfloatArray audioData
) {
    return detectLanguageImpl(env, contextPtr, numThreads, audioData, 0);
}

JNIEXPORT jstring JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeDetectLanguageWithCancel(
    JNIEnv * env,
    jobject /*thiz*/,
    jlong contextPtr,
    jint numThreads,
    jfloatArray audioData,
    jlong cancelTokenPtr
) {
    return detectLanguageImpl(env, contextPtr, numThreads, audioData, cancelTokenPtr);
}

JNIEXPORT jint JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeTranscribe(
    JNIEnv * env,
    jobject /*thiz*/,
    jlong contextPtr,
    jint numThreads,
    jstring languageStr,
    jboolean translateToEnglish,
    jfloatArray audioData,
    jlong cancelTokenPtr,
    jobject callback
) {
    ensureAndroidLogging();
    auto * ctx = reinterpret_cast<struct whisper_context *>(contextPtr);
    if (ctx == nullptr || audioData == nullptr) {
        return -1;
    }

    auto * cancelToken = reinterpret_cast<CancelToken *>(cancelTokenPtr);
    if (isCancelled(cancelToken)) {
        return -2;
    }

    const jsize nSamples = env->GetArrayLength(audioData);
    if (nSamples <= 0) {
        return -3;
    }

    const char * langChars = languageStr != nullptr ? env->GetStringUTFChars(languageStr, nullptr) : nullptr;
    std::string lang = langChars != nullptr ? std::string(langChars) : std::string("auto");
    if (langChars != nullptr) {
        env->ReleaseStringUTFChars(languageStr, langChars);
    }

    jfloat * samples = env->GetFloatArrayElements(audioData, nullptr);
    if (samples == nullptr) {
        return -4;
    }

    struct whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = std::max(1, static_cast<int>(numThreads));
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = true;
    params.print_special = false;
    params.translate = (translateToEnglish == JNI_TRUE);
    params.no_context = true;
    params.single_segment = false;
    // Prevent 5-decoder x 6-temperature blowup on noisy/musical mobile clips while keeping fallback recovery active
    params.greedy.best_of = 1;
    params.temperature_inc = 0.4f;

    if (lang.empty() || lang == "auto") {
        params.language = "auto";
    } else {
        params.language = lang.c_str();
    }

    const int64_t totalAudioCs = std::max<int64_t>(1LL, (static_cast<int64_t>(nSamples) * 100LL) / WHISPER_SAMPLE_RATE);
    const int nAudioLayer = std::max(1, whisper_model_n_audio_layer(ctx));
    const int nTextLayer = std::max(1, whisper_model_n_text_layer(ctx));

    CallbackContext cbCtx;
    cbCtx.env = env;
    cbCtx.listener = callback;
    cbCtx.cancelToken = cancelToken;
    cbCtx.ownerThreadId = std::this_thread::get_id();
    cbCtx.totalAudioCs = totalAudioCs;
    cbCtx.halfNodesPerChunk = std::max<int64_t>(200LL, static_cast<int64_t>(nAudioLayer + nTextLayer * 6) * 20LL);
    cbCtx.chunkSpanPct = std::max(5, std::min(98, static_cast<int>((3000LL * 100LL) / std::max<int64_t>(3000LL, totalAudioCs))));
    cbCtx.chunkBasePct = 0;
    cbCtx.chunkCeilingPct = std::min(98, cbCtx.chunkSpanPct);
    cbCtx.isDetectOnly = false;

    if (callback != nullptr) {
        jclass listenerClass = env->GetObjectClass(callback);
        if (listenerClass != nullptr) {
            cbCtx.onProgressMethod = env->GetMethodID(listenerClass, "onProgress", "(I)V");
            env->DeleteLocalRef(listenerClass);
        }
        if (cbCtx.onProgressMethod != nullptr) {
            params.progress_callback = whisper_progress_cb;
            params.progress_callback_user_data = &cbCtx;
            params.new_segment_callback = whisper_new_segment_cb;
            params.new_segment_callback_user_data = &cbCtx;
        }
    }

    params.encoder_begin_callback = whisper_encoder_begin_cb;
    params.encoder_begin_callback_user_data = &cbCtx;
    params.abort_callback = whisper_abort_cb;
    params.abort_callback_user_data = &cbCtx;

    whisper_reset_timings(ctx);
    const int rc = whisper_full(ctx, params, samples, static_cast<int>(nSamples));
    env->ReleaseFloatArrayElements(audioData, samples, JNI_ABORT);

    if (isCancelled(cancelToken)) {
        return -2;
    }
    if (rc == 0) {
        emitProgressMonotonic(&cbCtx, 100);
        whisper_print_timings(ctx);
    }
    return rc;
}

JNIEXPORT jstring JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeGetDetectedLanguage(
    JNIEnv * env,
    jobject /*thiz*/,
    jlong contextPtr
) {
    auto * ctx = reinterpret_cast<struct whisper_context *>(contextPtr);
    if (ctx == nullptr) return env->NewStringUTF("");
    const int langId = whisper_full_lang_id(ctx);
    if (langId < 0) return env->NewStringUTF("");
    const char * code = whisper_lang_str(langId);
    return env->NewStringUTF(code != nullptr ? code : "");
}

JNIEXPORT jint JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeGetSegmentCount(
    JNIEnv * /*env*/,
    jobject /*thiz*/,
    jlong contextPtr
) {
    auto * ctx = reinterpret_cast<struct whisper_context *>(contextPtr);
    if (ctx == nullptr) return 0;
    return whisper_full_n_segments(ctx);
}

JNIEXPORT jlong JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeGetSegmentT0(
    JNIEnv * /*env*/,
    jobject /*thiz*/,
    jlong contextPtr,
    jint index
) {
    auto * ctx = reinterpret_cast<struct whisper_context *>(contextPtr);
    if (ctx == nullptr) return 0;
    return static_cast<jlong>(whisper_full_get_segment_t0(ctx, index));
}

JNIEXPORT jlong JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeGetSegmentT1(
    JNIEnv * /*env*/,
    jobject /*thiz*/,
    jlong contextPtr,
    jint index
) {
    auto * ctx = reinterpret_cast<struct whisper_context *>(contextPtr);
    if (ctx == nullptr) return 0;
    return static_cast<jlong>(whisper_full_get_segment_t1(ctx, index));
}

JNIEXPORT jstring JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeGetSegmentText(
    JNIEnv * env,
    jobject /*thiz*/,
    jlong contextPtr,
    jint index
) {
    auto * ctx = reinterpret_cast<struct whisper_context *>(contextPtr);
    if (ctx == nullptr) return env->NewStringUTF("");
    const char * text = whisper_full_get_segment_text(ctx, index);
    return env->NewStringUTF(text != nullptr ? text : "");
}

JNIEXPORT jfloat JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeGetSegmentNoSpeechProb(
    JNIEnv * /*env*/,
    jobject /*thiz*/,
    jlong contextPtr,
    jint index
) {
    auto * ctx = reinterpret_cast<struct whisper_context *>(contextPtr);
    if (ctx == nullptr) return 0.0f;
    return whisper_full_get_segment_no_speech_prob(ctx, index);
}

JNIEXPORT jstring JNICALL
Java_com_instaflow_hasyim56_subtitle_whisper_WhisperNativeBridge_nativeGetSystemInfo(
    JNIEnv * env,
    jobject /*thiz*/
) {
    const char * sysinfo = whisper_print_system_info();
    return env->NewStringUTF(sysinfo != nullptr ? sysinfo : "");
}

} // extern "C"
