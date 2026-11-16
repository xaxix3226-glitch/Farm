#include <jni.h>
#include <string>
#include <vector>
#include <android/log.h>

#define TAG "WhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

// Forward declaration of whisper.cpp C API (from whisper.h)
struct whisper_context;
struct whisper_full_params;

extern "C" {

struct whisper_context_params {
    bool use_gpu;
    bool flash_attn;
    int  gpu_device;
};

// Prototypes matching whisper.h
whisper_context* whisper_init_from_file_with_params(const char * path_model, struct whisper_context_params params);
void whisper_free(whisper_context * ctx);
int whisper_full(whisper_context * ctx, whisper_full_params params, const float * samples, int n_samples);
int whisper_full_n_segments(whisper_context * ctx);
int64_t whisper_full_get_segment_t0(whisper_context * ctx, int i_segment);
int64_t whisper_full_get_segment_t1(whisper_context * ctx, int i_segment);
const char * whisper_full_get_segment_text(whisper_context * ctx, int i_segment);
int whisper_full_n_tokens(whisper_context * ctx, int i_segment);
int64_t whisper_full_get_token_t0(whisper_context * ctx, int i_segment, int i_token);
int64_t whisper_full_get_token_t1(whisper_context * ctx, int i_segment, int i_token);
const char * whisper_full_get_token_text(whisper_context * ctx, int i_segment, int i_token);
whisper_full_params whisper_full_default_params(int strategy);

// Internal helper for initContext
static jlong whisper_jni_init_context(JNIEnv *env, jstring modelPath) {
    if (modelPath == nullptr) {
        LOGE("modelPath is null in initContext");
        return 0;
    }
    const char *path = env->GetStringUTFChars(modelPath, nullptr);
    LOGI("Initializing whisper context with model: %s", path);

    whisper_context_params cparams = {false, false, 0};
    whisper_context *ctx = whisper_init_from_file_with_params(path, cparams);

    env->ReleaseStringUTFChars(modelPath, path);
    return reinterpret_cast<jlong>(ctx);
}

// Internal helper for freeContext
static void whisper_jni_free_context(jlong contextPtr) {
    if (contextPtr != 0) {
        whisper_context *ctx = reinterpret_cast<whisper_context *>(contextPtr);
        whisper_free(ctx);
        LOGI("Whisper context freed");
    }
}

// Internal helper for transcribeTokens
static jobjectArray whisper_jni_transcribe_tokens(
        JNIEnv *env,
        jlong contextPtr,
        jfloatArray audioSamples,
        jint numThreads) {

    jclass wordClass = env->FindClass("com/example/domain/WhisperWordJni");
    if (wordClass == nullptr) {
        env->ExceptionClear();
        wordClass = env->FindClass("com/example/domain/transcription/whisper/WhisperWordJni");
    }

    if (wordClass == nullptr) {
        LOGE("Failed to find WhisperWordJni class");
        return nullptr;
    }

    jmethodID wordConstructor = env->GetMethodID(wordClass, "<init>", "(Ljava/lang/String;JJ)V");
    if (wordConstructor == nullptr) {
        LOGE("Failed to find WhisperWordJni constructor");
        return nullptr;
    }

    if (contextPtr == 0 || audioSamples == nullptr) {
        LOGE("Invalid parameters in transcribeTokens");
        return env->NewObjectArray(0, wordClass, nullptr);
    }

    whisper_context *ctx = reinterpret_cast<whisper_context *>(contextPtr);

    jsize sampleCount = env->GetArrayLength(audioSamples);
    jfloat *samples = env->GetFloatArrayElements(audioSamples, nullptr);

    // Default whisper params with word tokens enabled
    whisper_full_params params = whisper_full_default_params(0);

    int result = whisper_full(ctx, params, samples, sampleCount);
    env->ReleaseFloatArrayElements(audioSamples, samples, JNI_ABORT);

    if (result != 0) {
        LOGE("whisper_full failed with code %d", result);
        return env->NewObjectArray(0, wordClass, nullptr);
    }

    struct TempWord {
        std::string text;
        int64_t startMs;
        int64_t endMs;
    };
    std::vector<TempWord> words;

    int n_segments = whisper_full_n_segments(ctx);
    for (int s = 0; s < n_segments; ++s) {
        int n_tokens = whisper_full_n_tokens(ctx, s);
        for (int t = 0; t < n_tokens; ++t) {
            const char *text = whisper_full_get_token_text(ctx, s, t);
            int64_t t0 = whisper_full_get_token_t0(ctx, s, t) * 10; // whisper 10ms ticks to ms
            int64_t t1 = whisper_full_get_token_t1(ctx, s, t) * 10;
            if (text != nullptr && strlen(text) > 0) {
                words.push_back({text, t0, t1});
            }
        }
    }

    jobjectArray resultArray = env->NewObjectArray(static_cast<jsize>(words.size()), wordClass, nullptr);
    for (size_t i = 0; i < words.size(); ++i) {
        jstring textStr = env->NewStringUTF(words[i].text.c_str());
        jobject wordObj = env->NewObject(wordClass, wordConstructor, textStr, words[i].startMs, words[i].endMs);
        env->SetObjectArrayElement(resultArray, static_cast<jsize>(i), wordObj);
        env->DeleteLocalRef(textStr);
        env->DeleteLocalRef(wordObj);
    }

    return resultArray;
}

// JNI bindings for com.example.domain.WhisperNative
JNIEXPORT jlong JNICALL
Java_com_example_domain_WhisperNative_initContext(
        JNIEnv *env,
        jobject /* this */,
        jstring modelPath) {
    return whisper_jni_init_context(env, modelPath);
}

JNIEXPORT void JNICALL
Java_com_example_domain_WhisperNative_freeContext(
        JNIEnv * /* env */,
        jobject /* this */,
        jlong contextPtr) {
    whisper_jni_free_context(contextPtr);
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_domain_WhisperNative_transcribeTokens(
        JNIEnv *env,
        jobject /* this */,
        jlong contextPtr,
        jfloatArray audioSamples,
        jint numThreads) {
    return whisper_jni_transcribe_tokens(env, contextPtr, audioSamples, numThreads);
}

// JNI bindings for backward compatibility with com.example.domain.transcription.whisper.WhisperNative
JNIEXPORT jlong JNICALL
Java_com_example_domain_transcription_whisper_WhisperNative_initContext(
        JNIEnv *env,
        jobject /* this */,
        jstring modelPath) {
    return whisper_jni_init_context(env, modelPath);
}

JNIEXPORT void JNICALL
Java_com_example_domain_transcription_whisper_WhisperNative_freeContext(
        JNIEnv * /* env */,
        jobject /* this */,
        jlong contextPtr) {
    whisper_jni_free_context(contextPtr);
}

JNIEXPORT jobjectArray JNICALL
Java_com_example_domain_transcription_whisper_WhisperNative_transcribeTokens(
        JNIEnv *env,
        jobject /* this */,
        jlong contextPtr,
        jfloatArray audioSamples,
        jint numThreads) {
    return whisper_jni_transcribe_tokens(env, contextPtr, audioSamples, numThreads);
}

} // extern "C"
