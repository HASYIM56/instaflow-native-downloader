#include <jni.h>
#include <android/log.h>
#include "tinyasr/include/tinyasr.h"
#include "tinyasr/include/tinylid.h"

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <string>
#include <vector>

#if defined(__ANDROID__) || defined(__linux__)
#include <sched.h>
#endif

#define LOG_TAG "InstaFlowTinyAsrJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr size_t kChunkSamples = 16000; // 1 second chunks at 16 kHz mono

struct TinyAsrCancelToken {
    std::atomic<bool> cancelled{false};
};

struct TinyAsrContextHolder {
    tinyasr_models * models = nullptr;
};

static bool isCancelled(const TinyAsrCancelToken * token) {
    return token != nullptr && token->cancelled.load(std::memory_order_acquire);
}

static std::string escapeJson(const char * raw) {
    if (raw == nullptr) return "";
    std::string out;
    for (const char * p = raw; *p != '\0'; ++p) {
        const unsigned char c = static_cast<unsigned char>(*p);
        if (c == '"' || c == '\\') {
            out.push_back('\\');
            out.push_back(static_cast<char>(c));
        } else if (c == '\n' || c == '\r' || c == '\t') {
            out.push_back(' ');
        } else if (c >= 0x20) {
            out.push_back(static_cast<char>(c));
        }
    }
    return out;
}

static int pinToBigCores() {
#if defined(__ANDROID__) || defined(__linux__)
    int cap[CPU_SETSIZE];
    std::memset(cap, 0, sizeof(cap));
    int n = 0;
    int maxCap = 0;
    int bigCount = 0;
    for (; n < CPU_SETSIZE; ++n) {
        char path[64];
        std::snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE * f = std::fopen(path, "r");
        if (f == nullptr) break;
        if (std::fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        std::fclose(f);
        if (cap[n] > maxCap) maxCap = cap[n];
    }
    if (maxCap <= 0) return 0;
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; ++i) {
        if (cap[i] * 10 >= maxCap * 9) {
            CPU_SET(i, &set);
            ++bigCount;
        }
    }
    if (bigCount > 0) {
        sched_setaffinity(0, sizeof(set), &set);
    }
    return bigCount;
#else
    return 0;
#endif
}

static bool readFileBytes(const char * path, std::vector<uint8_t> & out) {
    out.clear();
    if (path == nullptr || path[0] == '\0') return false;
    std::ifstream ifs(path, std::ios::binary | std::ios::ate);
    if (!ifs.is_open()) return false;
    const std::streamsize size = ifs.tellg();
    if (size <= 0) return false;
    out.resize(static_cast<size_t>(size));
    ifs.seekg(0, std::ios::beg);
    return static_cast<bool>(ifs.read(reinterpret_cast<char *>(out.data()), size));
}

static void emitProgress(
    JNIEnv * env,
    jobject callback,
    jmethodID onProgressMethod,
    int & lastPct,
    int rawPct
) {
    if (env == nullptr || callback == nullptr || onProgressMethod == nullptr) {
        return;
    }
    const int clamped = std::max(0, std::min(100, rawPct));
    if (clamped <= lastPct) {
        return;
    }
    lastPct = clamped;
    env->CallVoidMethod(callback, onProgressMethod, static_cast<jint>(clamped));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
}

static void collectNextJsonChunks(tinyasr_file * fileCtx, std::vector<std::string> & outChunks) {
    if (fileCtx == nullptr) return;
    const char * piece = nullptr;
    while ((piece = tinyasr_file_next(fileCtx)) != nullptr) {
        if (piece[0] != '\0') {
            // Upstream contract: pointer is owned by fileCtx and invalidated on next call.
            outChunks.emplace_back(piece);
        }
    }
}

static std::string joinJsonChunks(const std::vector<std::string> & chunks) {
    std::string out;
    out.reserve(chunks.size() * 128 + 2);
    out.push_back('[');
    for (size_t i = 0; i < chunks.size(); ++i) {
        if (i > 0) out.push_back(',');
        out.append(chunks[i]);
    }
    out.push_back(']');
    return out;
}

} // namespace

extern "C" {

JNIEXPORT jint JNICALL
Java_com_instaflow_hasyim56_subtitle_tinyasr_TinyAsrNativeBridge_nativeGetVersion(
    JNIEnv * /*env*/,
    jobject /*thiz*/
) {
    return static_cast<jint>(tinyasr_version());
}

JNIEXPORT jlong JNICALL
Java_com_instaflow_hasyim56_subtitle_tinyasr_TinyAsrNativeBridge_nativeInitContext(
    JNIEnv * env,
    jobject /*thiz*/,
    jstring modelPath,
    jstring vadPath,
    jint numThreads
) {
    if (modelPath == nullptr || vadPath == nullptr) {
        LOGE("nativeInitContext called with null model or VAD path");
        return 0L;
    }
    const char * cModelPath = env->GetStringUTFChars(modelPath, nullptr);
    const char * cVadPath = env->GetStringUTFChars(vadPath, nullptr);
    if (cModelPath == nullptr || cVadPath == nullptr) {
        if (cModelPath != nullptr) env->ReleaseStringUTFChars(modelPath, cModelPath);
        if (cVadPath != nullptr) env->ReleaseStringUTFChars(vadPath, cVadPath);
        return 0L;
    }

    char errBuf[512];
    std::memset(errBuf, 0, sizeof(errBuf));
    tinyasr_models * models = tinyasr_load_file(cModelPath, cVadPath, errBuf, sizeof(errBuf));

    env->ReleaseStringUTFChars(modelPath, cModelPath);
    env->ReleaseStringUTFChars(vadPath, cVadPath);

    if (models == nullptr) {
        LOGE("tinyasr_load_file failed: %s", errBuf[0] != '\0' ? errBuf : "unknown error");
        return 0L;
    }

    const int bigCores = pinToBigCores();
    const int requestedThreads = std::max(1, std::min(4, static_cast<int>(numThreads)));
    const uint32_t safeThreads = static_cast<uint32_t>(
        bigCores > 0 ? std::min(requestedThreads, bigCores) : requestedThreads
    );
    tinyasr_set_threads(models, safeThreads);

    auto * holder = new TinyAsrContextHolder();
    holder->models = models;
    LOGI(
        "TinyASR loaded (version=%u, threads=%u, bigCores=%d, langs=%u, chunkMs=%u)",
        tinyasr_version(),
        safeThreads,
        bigCores,
        tinyasr_lang_count(models),
        tinyasr_chunk_ms(models)
    );
    return reinterpret_cast<jlong>(holder);
}

JNIEXPORT jstring JNICALL
Java_com_instaflow_hasyim56_subtitle_tinyasr_TinyAsrNativeBridge_nativeGetSupportedLanguages(
    JNIEnv * env,
    jobject /*thiz*/,
    jlong contextPtr
) {
    auto * holder = reinterpret_cast<TinyAsrContextHolder *>(contextPtr);
    if (holder == nullptr || holder->models == nullptr) {
        return env->NewStringUTF("[]");
    }
    const uint32_t count = tinyasr_lang_count(holder->models);
    std::string out = "[";
    for (uint32_t i = 0; i < count; ++i) {
        const char * code = tinyasr_lang(holder->models, i);
        if (code == nullptr || code[0] == '\0') continue;
        if (out.size() > 1) out.push_back(',');
        out.push_back('"');
        out.append(escapeJson(code));
        out.push_back('"');
    }
    out.push_back(']');
    return env->NewStringUTF(out.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_instaflow_hasyim56_subtitle_tinyasr_TinyAsrNativeBridge_nativeDetectLanguage(
    JNIEnv * env,
    jobject /*thiz*/,
    jstring lidPath,
    jstring vadPath,
    jfloatArray audioData,
    jstring candidates
) {
    if (lidPath == nullptr || audioData == nullptr) {
        return env->NewStringUTF("{\"ok\":false,\"code\":\"INVALID_ARGUMENT\"}");
    }
    const jsize totalSamples = env->GetArrayLength(audioData);
    if (totalSamples <= 0) {
        return env->NewStringUTF("{\"ok\":false,\"code\":\"EMPTY_AUDIO\"}");
    }

    const char * cLidPath = env->GetStringUTFChars(lidPath, nullptr);
    const char * cVadPath = vadPath != nullptr ? env->GetStringUTFChars(vadPath, nullptr) : nullptr;
    const char * cCandidates = candidates != nullptr ? env->GetStringUTFChars(candidates, nullptr) : nullptr;

    std::vector<uint8_t> lidBytes;
    std::vector<uint8_t> vadBytes;
    const bool loadedLidBytes = readFileBytes(cLidPath, lidBytes);
    const bool hasVadBytes = cVadPath != nullptr && readFileBytes(cVadPath, vadBytes);

    if (cLidPath != nullptr) env->ReleaseStringUTFChars(lidPath, cLidPath);
    if (cVadPath != nullptr) env->ReleaseStringUTFChars(vadPath, cVadPath);

    if (!loadedLidBytes) {
        if (cCandidates != nullptr) env->ReleaseStringUTFChars(candidates, cCandidates);
        return env->NewStringUTF("{\"ok\":false,\"code\":\"LID_MODEL_MISSING\"}");
    }

    TinylidModel * lid = tinylid_load(lidBytes.data(), lidBytes.size());
    lidBytes.clear();
    if (lid == nullptr) {
        if (cCandidates != nullptr) env->ReleaseStringUTFChars(candidates, cCandidates);
        return env->NewStringUTF("{\"ok\":false,\"code\":\"LID_MODEL_INVALID\"}");
    }

    if (hasVadBytes) {
        const int32_t vadRc = tinylid_set_vad(lid, vadBytes.data(), vadBytes.size());
        vadBytes.clear();
        if (vadRc != 0) {
            LOGW("tinylid_set_vad returned %d; continuing without VAD speech filter", vadRc);
        }
    }

    const int bigCores = pinToBigCores();
    tinylid_set_threads(lid, static_cast<uint32_t>(bigCores > 0 ? std::min(2, bigCores) : 1));

    jfloat * rawSamples = env->GetFloatArrayElements(audioData, nullptr);
    if (rawSamples == nullptr) {
        tinylid_free(lid);
        if (cCandidates != nullptr) env->ReleaseStringUTFChars(candidates, cCandidates);
        return env->NewStringUTF("{\"ok\":false,\"code\":\"OOM_AUDIO\"}");
    }

    // Use up to first 60 seconds of 16 kHz mono audio for fast, reliable language detection.
    const size_t detectLen = static_cast<size_t>(std::min<jsize>(totalSamples, 16000 * 60));
    char langOut[32];
    std::memset(langOut, 0, sizeof(langOut));
    float prob = 0.0f;

    const int32_t rc = tinylid_detect(
        lid,
        rawSamples,
        detectLen,
        cCandidates,
        langOut,
        sizeof(langOut),
        &prob
    );

    env->ReleaseFloatArrayElements(audioData, rawSamples, JNI_ABORT);
    if (cCandidates != nullptr) env->ReleaseStringUTFChars(candidates, cCandidates);
    tinylid_free(lid);

    if (rc == 1 && langOut[0] != '\0') {
        char jsonBuf[160];
        std::snprintf(
            jsonBuf,
            sizeof(jsonBuf),
            "{\"ok\":true,\"language\":\"%s\",\"probability\":%.6f}",
            escapeJson(langOut).c_str(),
            static_cast<double>(prob)
        );
        return env->NewStringUTF(jsonBuf);
    }
    if (rc == 0) {
        return env->NewStringUTF("{\"ok\":false,\"code\":\"NO_SPEECH_DETECTED\"}");
    }
    return env->NewStringUTF("{\"ok\":false,\"code\":\"LID_FAILED\"}");
}

JNIEXPORT void JNICALL
Java_com_instaflow_hasyim56_subtitle_tinyasr_TinyAsrNativeBridge_nativeFreeContext(
    JNIEnv * /*env*/,
    jobject /*thiz*/,
    jlong contextPtr
) {
    auto * holder = reinterpret_cast<TinyAsrContextHolder *>(contextPtr);
    if (holder == nullptr) return;
    if (holder->models != nullptr) {
        tinyasr_free(holder->models);
        holder->models = nullptr;
    }
    delete holder;
}

JNIEXPORT jlong JNICALL
Java_com_instaflow_hasyim56_subtitle_tinyasr_TinyAsrNativeBridge_nativeCreateCancelToken(
    JNIEnv * /*env*/,
    jobject /*thiz*/
) {
    return reinterpret_cast<jlong>(new TinyAsrCancelToken());
}

JNIEXPORT void JNICALL
Java_com_instaflow_hasyim56_subtitle_tinyasr_TinyAsrNativeBridge_nativeCancel(
    JNIEnv * /*env*/,
    jobject /*thiz*/,
    jlong tokenPtr
) {
    auto * token = reinterpret_cast<TinyAsrCancelToken *>(tokenPtr);
    if (token != nullptr) {
        token->cancelled.store(true, std::memory_order_release);
    }
}

JNIEXPORT void JNICALL
Java_com_instaflow_hasyim56_subtitle_tinyasr_TinyAsrNativeBridge_nativeFreeCancelToken(
    JNIEnv * /*env*/,
    jobject /*thiz*/,
    jlong tokenPtr
) {
    delete reinterpret_cast<TinyAsrCancelToken *>(tokenPtr);
}

JNIEXPORT jstring JNICALL
Java_com_instaflow_hasyim56_subtitle_tinyasr_TinyAsrNativeBridge_nativeTranscribe(
    JNIEnv * env,
    jobject /*thiz*/,
    jlong contextPtr,
    jstring language,
    jfloatArray audioData,
    jint beamSize,
    jlong cancelTokenPtr,
    jobject callback
) {
    auto * holder = reinterpret_cast<TinyAsrContextHolder *>(contextPtr);
    auto * token = reinterpret_cast<TinyAsrCancelToken *>(cancelTokenPtr);
    if (holder == nullptr || holder->models == nullptr || audioData == nullptr || language == nullptr) {
        return env->NewStringUTF("{\"ok\":false,\"code\":\"INVALID_ARGUMENT\",\"chunks\":[]}");
    }

    const jsize totalSamples = env->GetArrayLength(audioData);
    if (totalSamples <= 0) {
        return env->NewStringUTF("{\"ok\":false,\"code\":\"EMPTY_AUDIO\",\"chunks\":[]}");
    }

    const char * cLang = env->GetStringUTFChars(language, nullptr);
    if (cLang == nullptr) {
        return env->NewStringUTF("{\"ok\":false,\"code\":\"INVALID_LANGUAGE\",\"chunks\":[]}");
    }

    char errBuf[512];
    std::memset(errBuf, 0, sizeof(errBuf));
    const uint32_t safeBeam = beamSize > 0 ? static_cast<uint32_t>(beamSize) : 0u; // 0 = upstream default (4)
    tinyasr_file * fileCtx = tinyasr_file_new(
        static_cast<const tinyasr_models *>(holder->models),
        cLang,
        safeBeam,
        errBuf,
        sizeof(errBuf)
    );
    env->ReleaseStringUTFChars(language, cLang);

    if (fileCtx == nullptr) {
        const std::string safeErr = escapeJson(errBuf[0] != '\0' ? errBuf : "tinyasr_file_new failed");
        std::string errJson = std::string("{\"ok\":false,\"code\":\"SESSION_INIT_FAILED\",\"error\":\"") +
            safeErr + "\",\"chunks\":[]}";
        return env->NewStringUTF(errJson.c_str());
    }

    jmethodID onProgressMethod = nullptr;
    if (callback != nullptr) {
        jclass cbClass = env->GetObjectClass(callback);
        if (cbClass != nullptr) {
            onProgressMethod = env->GetMethodID(cbClass, "onProgress", "(I)V");
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                onProgressMethod = nullptr;
            }
            env->DeleteLocalRef(cbClass);
        }
    }

    int lastPct = -1;
    std::vector<std::string> chunks;

    jfloat * rawSamples = env->GetFloatArrayElements(audioData, nullptr);
    if (rawSamples == nullptr) {
        tinyasr_file_free(fileCtx);
        return env->NewStringUTF("{\"ok\":false,\"code\":\"OOM_AUDIO\",\"chunks\":[]}");
    }

    bool cancelled = false;
    jsize offset = 0;
    while (offset < totalSamples) {
        if (isCancelled(token)) {
            cancelled = true;
            break;
        }
        const jsize count = std::min<jsize>(static_cast<jsize>(kChunkSamples), totalSamples - offset);
        tinyasr_file_push(fileCtx, rawSamples + offset, static_cast<size_t>(count));
        collectNextJsonChunks(fileCtx, chunks);

        offset += count;
        const float nativeProg = tinyasr_file_progress(fileCtx);
        const float pushRatio = static_cast<float>(offset) / static_cast<float>(totalSamples);
        const float blended = nativeProg >= 0.0f ? (pushRatio * std::max(0.0f, std::min(1.0f, nativeProg))) : pushRatio;
        const int pct = static_cast<int>(blended * 95.0f);
        emitProgress(env, callback, onProgressMethod, lastPct, pct);
    }

    env->ReleaseFloatArrayElements(audioData, rawSamples, JNI_ABORT);

    if (cancelled || isCancelled(token)) {
        tinyasr_file_free(fileCtx);
        return env->NewStringUTF("{\"ok\":false,\"cancelled\":true,\"code\":\"CANCELLED\",\"chunks\":[]}");
    }

    tinyasr_file_finish(fileCtx);
    collectNextJsonChunks(fileCtx, chunks);
    tinyasr_file_free(fileCtx);

    emitProgress(env, callback, onProgressMethod, lastPct, 100);

    const std::string joined = joinJsonChunks(chunks);
    std::string response;
    response.reserve(joined.size() + 32);
    response.append("{\"ok\":true,\"chunks\":");
    response.append(joined);
    response.push_back('}');
    return env->NewStringUTF(response.c_str());
}

} // extern "C"
