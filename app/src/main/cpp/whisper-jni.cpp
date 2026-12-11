#include <jni.h>
#include <android/log.h>
#include <algorithm>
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

jclass findResultClass(JNIEnv *env) {
    jclass cls = env->FindClass("com/example/domain/WhisperTranscriptionJniResult");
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

struct TempWord {
    std::string text;
    int64_t startMs;
    int64_t endMs;
};

struct DetailedOutput {
    std::vector<TempWord> words;
    std::string detectedLang;
    float confidence;
};

DetailedOutput runWhisperDetailed(
        whisper_context *ctx,
        const jfloat *samples,
        int sampleCount,
        int numThreads,
        const std::string &languageCode,
        const std::string &initialPrompt) {
    DetailedOutput out;
    out.detectedLang = "en";
    out.confidence = 1.0f;

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.greedy.best_of = 1;
    params.temperature_inc = 0.0f;
    const bool multilingual = whisper_is_multilingual(ctx) != 0;
    std::string effectiveLang = "en";
    if (multilingual) {
        if (languageCode.empty() || languageCode == "auto") {
            effectiveLang = "auto";
        } else {
            effectiveLang = languageCode;
        }
    }
    params.language = effectiveLang.c_str();
    params.detect_language = false;
    params.translate = false;
    params.no_context = true;
    params.n_threads = numThreads > 0 ? numThreads : 4;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.no_speech_thold = 0.6f;
    // One word per segment with word-level timestamps.
    params.token_timestamps = true;
    params.max_len = 1;
    params.split_on_word = true;

    std::string promptCopy = initialPrompt;
    if (!promptCopy.empty()) {
        params.initial_prompt = promptCopy.c_str();
    }

    LOGI("Running whisper_full on %d samples with %d threads (lang=%s, multilingual=%d)",
         sampleCount, params.n_threads, effectiveLang.c_str(), multilingual ? 1 : 0);
    int rc = whisper_full(ctx, params, samples, sampleCount);
    if (rc != 0) {
        LOGE("whisper_full failed with code %d", rc);
        out.confidence = 0.0f;
        return out;
    }

    if (multilingual) {
        int langId = whisper_full_lang_id(ctx);
        const char *langPtr = whisper_lang_str(langId);
        if (langPtr != nullptr && langPtr[0] != '\0') {
            out.detectedLang = std::string(langPtr);
        }
    } else {
        out.detectedLang = "en";
    }

    const int nSegments = whisper_full_n_segments(ctx);
    const whisper_token eotToken = whisper_token_eot(ctx);
    double probSum = 0.0;
    int probCount = 0;

    for (int i = 0; i < nSegments; ++i) {
        float noSpeechProb = whisper_full_get_segment_no_speech_prob(ctx, i);
        if (noSpeechProb > 0.75f) {
            continue;
        }

        std::string text = trim(whisper_full_get_segment_text(ctx, i));
        if (isNoiseTag(text)) continue;

        int64_t t0 = whisper_full_get_segment_t0(ctx, i) * 10; // 10 ms units to ms
        int64_t t1 = whisper_full_get_segment_t1(ctx, i) * 10;
        if (t1 < t0) t1 = t0;
        out.words.push_back({text, t0, t1});

        const int nTokens = whisper_full_n_tokens(ctx, i);
        for (int t = 0; t < nTokens; ++t) {
            whisper_token tid = whisper_full_get_token_id(ctx, i, t);
            if (tid < eotToken) {
                float p = whisper_full_get_token_p(ctx, i, t);
                if (p >= 0.0f && p <= 1.0f) {
                    probSum += p;
                    probCount++;
                }
            }
        }
    }

    if (probCount > 0) {
        out.confidence = std::max(0.0f, std::min(1.0f, (float) (probSum / probCount)));
    } else if (!out.words.empty()) {
        out.confidence = 0.7f;
    } else {
        out.confidence = 0.0f;
    }

    LOGI("whisper produced %d words (lang=%s conf=%.2f)", (int) out.words.size(), out.detectedLang.c_str(), out.confidence);
    return out;
}

jobjectArray buildWordArray(JNIEnv *env, jclass wordClass, jmethodID ctor, const std::vector<TempWord> &words) {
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
    DetailedOutput out = runWhisperDetailed(ctx, samples, (int) sampleCount, numThreads, "en", "");
    env->ReleaseFloatArrayElements(audioSamples, samples, JNI_ABORT);

    return buildWordArray(env, wordClass, ctor, out.words);
}

JNIEXPORT jobject JNICALL
Java_com_example_domain_WhisperNative_transcribeTokensWithLanguage(
        JNIEnv *env,
        jobject /* this */,
        jlong contextPtr,
        jfloatArray audioSamples,
        jint numThreads,
        jstring languageCode,
        jstring initialPrompt) {

    jclass wordClass = findWordClass(env);
    jclass resultClass = findResultClass(env);
    if (wordClass == nullptr || resultClass == nullptr) {
        LOGE("Required JNI class not found");
        return nullptr;
    }
    jmethodID wordCtor = env->GetMethodID(wordClass, "<init>", "(Ljava/lang/String;JJ)V");
    jmethodID resCtor = env->GetMethodID(resultClass, "<init>", "([Lcom/example/domain/WhisperWordJni;Ljava/lang/String;F)V");
    if (wordCtor == nullptr || resCtor == nullptr) {
        LOGE("Required JNI constructor not found");
        return nullptr;
    }

    if (contextPtr == 0 || audioSamples == nullptr) {
        jobjectArray emptyWords = env->NewObjectArray(0, wordClass, nullptr);
        jstring emptyLang = env->NewStringUTF("auto");
        jobject emptyRes = env->NewObject(resultClass, resCtor, emptyWords, emptyLang, (jfloat) 0.0f);
        env->DeleteLocalRef(emptyWords);
        env->DeleteLocalRef(emptyLang);
        return emptyRes;
    }

    std::string langStr = "auto";
    if (languageCode != nullptr) {
        const char *cLang = env->GetStringUTFChars(languageCode, nullptr);
        if (cLang != nullptr) {
            langStr = std::string(cLang);
            env->ReleaseStringUTFChars(languageCode, cLang);
        }
    }

    std::string promptStr;
    if (initialPrompt != nullptr) {
        const char *cPrompt = env->GetStringUTFChars(initialPrompt, nullptr);
        if (cPrompt != nullptr) {
            promptStr = std::string(cPrompt);
            env->ReleaseStringUTFChars(initialPrompt, cPrompt);
        }
    }

    whisper_context *ctx = reinterpret_cast<whisper_context *>(contextPtr);
    jsize sampleCount = env->GetArrayLength(audioSamples);
    jfloat *samples = env->GetFloatArrayElements(audioSamples, nullptr);
    DetailedOutput out = runWhisperDetailed(ctx, samples, (int) sampleCount, numThreads, langStr, promptStr);
    env->ReleaseFloatArrayElements(audioSamples, samples, JNI_ABORT);

    jobjectArray jWords = buildWordArray(env, wordClass, wordCtor, out.words);
    jstring jLang = env->NewStringUTF(out.detectedLang.c_str());
    jobject jRes = env->NewObject(resultClass, resCtor, jWords, jLang, (jfloat) out.confidence);
    env->DeleteLocalRef(jWords);
    env->DeleteLocalRef(jLang);
    return jRes;
}

} // extern "C"
