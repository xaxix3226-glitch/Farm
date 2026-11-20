#include <jni.h>
#include <android/log.h>
#include <cstring>
#include <string>
#include <vector>

#include "whisper.h"

#define TAG "WhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

jclass findWordClass(JNIEnv *env) {
    jclass cls = env->FindClass("com/example/domain/WhisperWordJni");
    if (cls == nullptr) {
        env->ExceptionClear();
    }
    return cls;
}

std::string trim(const char *text) {
    if (text == nullptr) return "";
    std::string s(text);
    size_t a = 0;
    size_t b = s.size();
    while (a < b && (s[a] == ' ' || s[a] == '\n' || s[a] == '\t' || s[a] == '\r')) a++;
    while (b > a && (s[b - 1] == ' ' || s[b - 1] == '\n' || s[b - 1] == '\t' || s[b - 1] == '\r')) b--;
    return s.substr(a, b - a);
}

bool isNoiseTag(const std::string &s) {
    if (s.empty()) return true;
    if ((s.front() == '[' && s.back() == ']') || (s.front() == '(' && s.back() == ')')) return true;
    if (s.rfind("[_", 0) == 0) return true;
    return false;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_example_domain_WhisperNative_initContext(JNIEnv *env, jobject /* this */, jstring modelPath) {
    if (modelPath == nullptr) {
        LOGE("modelPath is null");
        return 0;
    }
    const char *path = env->GetStringUTFChars(modelPath, nullptr);
    LOGI("Loading whisper model: %s", path);

    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(path, cparams);

    env->ReleaseStringUTFChars(modelPath, path);
    if (ctx == nullptr) {
        LOGE("whisper_init_from_file_with_params failed");
        return 0;
    }
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL
Java_com_example_domain_WhisperNative_freeContext(JNIEnv * /* env */, jobject /* this */, jlong contextPtr) {
    if (contextPtr != 0) {
        whisper_free(reinterpret_cast<whisper_context *>(contextPtr));
        LOGI("Whisper context freed");
    }
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_domain_WhisperNative_transcribeTokens(
        JNIEnv *env,
        jobject /* this */,
        jlong contextPtr,
        jfloatArray audioSamples,
        jint numThreads) {

    jclass wordClass = findWordClass(env);
    if (wordClass == nullptr) {
        LOGE("WhisperWordJni class not found");
        return nullptr;
    }
    jmethodID ctor = env->GetMethodID(wordClass, "<init>", "(Ljava/lang/String;JJ)V");
    if (ctor == nullptr) {
        LOGE("WhisperWordJni constructor not found");
        return nullptr;
    }
    if (contextPtr == 0 || audioSamples == nullptr) {
        LOGE("Invalid arguments to transcribeTokens");
        return env->NewObjectArray(0, wordClass, nullptr);
    }

    whisper_context *ctx = reinterpret_cast<whisper_context *>(contextPtr);
    jsize sampleCount = env->GetArrayLength(audioSamples);
    jfloat *samples = env->GetFloatArrayElements(audioSamples, nullptr);

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.language = "en";
    params.translate = false;
    params.no_context = true;
    params.n_threads = numThreads > 0 ? numThreads : 4;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    // One word per segment with word-level timestamps.
    params.token_timestamps = true;
    params.max_len = 1;
    params.split_on_word = true;

    LOGI("Running whisper_full on %d samples with %d threads", (int) sampleCount, params.n_threads);
    int rc = whisper_full(ctx, params, samples, (int) sampleCount);
    env->ReleaseFloatArrayElements(audioSamples, samples, JNI_ABORT);

    if (rc != 0) {
        LOGE("whisper_full failed with code %d", rc);
        return env->NewObjectArray(0, wordClass, nullptr);
    }

    struct TempWord {
        std::string text;
        int64_t startMs;
        int64_t endMs;
    };
    std::vector<TempWord> words;

    const int nSegments = whisper_full_n_segments(ctx);
    for (int i = 0; i < nSegments; ++i) {
        std::string text = trim(whisper_full_get_segment_text(ctx, i));
        if (isNoiseTag(text)) continue;
        int64_t t0 = whisper_full_get_segment_t0(ctx, i) * 10; // 10 ms units to ms
        int64_t t1 = whisper_full_get_segment_t1(ctx, i) * 10;
        if (t1 < t0) t1 = t0;
        words.push_back({text, t0, t1});
    }
    LOGI("whisper produced %d words", (int) words.size());

    jobjectArray result = env->NewObjectArray((jsize) words.size(), wordClass, nullptr);
    for (size_t i = 0; i < words.size(); ++i) {
        jstring jtext = env->NewStringUTF(words[i].text.c_str());
        jobject obj = env->NewObject(wordClass, ctor, jtext, (jlong) words[i].startMs, (jlong) words[i].endMs);
        env->SetObjectArrayElement(result, (jsize) i, obj);
        env->DeleteLocalRef(jtext);
        env->DeleteLocalRef(obj);
    }
    return result;
}

} // extern "C"
