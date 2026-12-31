#include <jni.h>
#include <android/log.h>
#include <string>
#include <thread>
#include <algorithm>
#include <atomic>
#include <chrono>
#include "whisper.h"

#define TAG "WhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN,  TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

static JavaVM *g_jvm = nullptr;

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void * /*reserved*/) {
    g_jvm = vm;
    return JNI_VERSION_1_6;
}

namespace {

// Glue passed through whisper_full's user_data so the C callback can hop back
// into the JVM. The Kotlin caller hands us a global ref to a ProgressCallback
// implementation; we cache its onProgress(int) method id once at setup.
struct JniProgressBridge {
    jobject callback_global_ref = nullptr;
    jmethodID on_progress_mid = nullptr;
    jmethodID on_segments_mid = nullptr;
    jmethodID is_cancelled_mid = nullptr;
    int last_reported = -1;
    std::atomic<bool> aborted{false};
    std::chrono::steady_clock::time_point last_asked{};
};

// One line per segment: "<t0>\t<t1>\t<text>\n", t0/t1 in centiseconds from the start
// of the buffer. Tabs and line breaks inside the text become spaces.
void append_timed(struct whisper_context *ctx, int i, std::string &out) {
    const char *segment_text = whisper_full_get_segment_text(ctx, i);
    if (segment_text == nullptr) return;
    std::string text(segment_text);
    for (char &c : text) {
        if (c == '\t' || c == '\n' || c == '\r') c = ' ';
    }
    out += std::to_string((long long) whisper_full_get_segment_t0(ctx, i));
    out += '\t';
    out += std::to_string((long long) whisper_full_get_segment_t1(ctx, i));
    out += '\t';
    out += text;
    out += '\n';
}

// Hands freshly decoded segments to Kotlin while inference is still running. whisper
// calls this on the thread that called whisper_full, which is already attached.
void native_segment_cb(struct whisper_context *ctx, struct whisper_state * /*state*/,
                       int n_new, void *user_data) {
    auto *bridge = static_cast<JniProgressBridge *>(user_data);
    JNIEnv *env = nullptr;
    if (g_jvm == nullptr || g_jvm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) return;
    const int n = whisper_full_n_segments(ctx);
    std::string lines;
    for (int i = std::max(0, n - n_new); i < n; ++i) append_timed(ctx, i, lines);
    if (lines.empty()) return;
    const jsize len = static_cast<jsize>(lines.size());
    jbyteArray bytes = env->NewByteArray(len);
    if (bytes == nullptr) { env->ExceptionClear(); return; }
    env->SetByteArrayRegion(bytes, 0, len, reinterpret_cast<const jbyte *>(lines.data()));
    env->CallVoidMethod(bridge->callback_global_ref, bridge->on_segments_mid, bytes);
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(bytes);
}

// Asked between graph nodes, so a cancel takes effect in a moment instead of at the end
// of a five-minute chunk. Asks Kotlin at most ten times a second.
bool native_abort_cb(void *user_data) {
    auto *bridge = static_cast<JniProgressBridge *>(user_data);
    if (bridge->aborted.load()) return true;
    const auto now = std::chrono::steady_clock::now();
    if (now - bridge->last_asked < std::chrono::milliseconds(100)) return false;
    JNIEnv *env = nullptr;
    if (g_jvm == nullptr || g_jvm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) return false;
    bridge->last_asked = now;
    const bool stop = env->CallBooleanMethod(bridge->callback_global_ref, bridge->is_cancelled_mid) == JNI_TRUE;
    if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
    if (stop) bridge->aborted.store(true);
    return stop;
}

void native_progress_cb(struct whisper_context * /*ctx*/,
                        struct whisper_state * /*state*/,
                        int progress,
                        void *user_data) {
    auto *bridge = static_cast<JniProgressBridge *>(user_data);
    if (bridge == nullptr || bridge->callback_global_ref == nullptr || g_jvm == nullptr) {
        return;
    }
    // Throttle: only fire when the integer percent actually moves. Whisper invokes
    // this callback frequently and crossing JNI per-token would tank performance.
    if (progress == bridge->last_reported) return;
    bridge->last_reported = progress;

    JNIEnv *env = nullptr;
    bool attached = false;
    jint get = g_jvm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
    if (get == JNI_EDETACHED) {
        if (g_jvm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    } else if (get != JNI_OK || env == nullptr) {
        return;
    }
    env->CallVoidMethod(bridge->callback_global_ref, bridge->on_progress_mid,
                        static_cast<jint>(progress));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
    if (attached) {
        g_jvm->DetachCurrentThread();
    }
}

// Runs whisper_full over one PCM buffer and renders the result into `out`.
//
// timed == false: segment texts joined by a blank line (the original format).
// timed == true : one line per segment, "<t0>\t<t1>\t<text>\n", where t0/t1 are
//                 whisper's segment times in centiseconds from the start of the
//                 buffer. Tabs and line breaks inside the text become spaces.
//
// initial_prompt_str may be null. Returns false when whisper_full fails.
bool run_whisper(JNIEnv *env, jlong context_ptr, jfloatArray pcm_data,
                 jstring language_str, jstring initial_prompt_str,
                 jobject progress_callback, bool timed, std::string &out) {
    if (context_ptr == 0) {
        return false;
    }
    auto *context = reinterpret_cast<struct whisper_context *>(context_ptr);

    jfloat *pcm = env->GetFloatArrayElements(pcm_data, nullptr);
    const jsize pcm_length = env->GetArrayLength(pcm_data);
    const char *language = env->GetStringUTFChars(language_str, nullptr);
    const char *initial_prompt = initial_prompt_str != nullptr
        ? env->GetStringUTFChars(initial_prompt_str, nullptr)
        : nullptr;

    struct whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.print_realtime  = false;
    params.print_progress  = false;
    params.print_timestamps = false;
    params.print_special   = false;
    params.translate       = false;
    params.language        = language;
    params.offset_ms       = 0;
    params.no_context      = true;
    params.single_segment  = false;
    if (initial_prompt != nullptr && initial_prompt[0] != '\0') {
        params.initial_prompt = initial_prompt;
    }

    int hw = (int) std::thread::hardware_concurrency();
    if (hw <= 0) hw = 2;
    params.n_threads = std::min(4, hw);

    JniProgressBridge bridge;
    if (progress_callback != nullptr) {
        bridge.callback_global_ref = env->NewGlobalRef(progress_callback);
        jclass cb_class = env->GetObjectClass(progress_callback);
        bridge.on_progress_mid = env->GetMethodID(cb_class, "onProgress", "(I)V");
        if (bridge.on_progress_mid != nullptr) bridge.on_segments_mid = env->GetMethodID(cb_class, "onSegments", "([B)V");
        if (bridge.on_segments_mid != nullptr) bridge.is_cancelled_mid = env->GetMethodID(cb_class, "isCancelled", "()Z");
        env->DeleteLocalRef(cb_class);
        if (bridge.is_cancelled_mid != nullptr) {
            params.new_segment_callback = &native_segment_cb;
            params.new_segment_callback_user_data = &bridge;
            params.abort_callback = &native_abort_cb;
            params.abort_callback_user_data = &bridge;
            params.progress_callback = &native_progress_cb;
            params.progress_callback_user_data = &bridge;
        } else {
            LOGW("ProgressCallback object is missing a method — running without progress");
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
            env->DeleteGlobalRef(bridge.callback_global_ref);
            bridge.callback_global_ref = nullptr;
        }
    }

    LOGI("whisper_full: threads=%d lang=%s samples=%d prompt=%s",
         params.n_threads, language, (int)pcm_length,
         params.initial_prompt != nullptr ? "yes" : "no");

    bool ok = true;
    if (whisper_full(context, params, pcm, pcm_length) != 0) {
        LOGE("whisper_full failed");
        ok = false;
    } else {
        const int n = whisper_full_n_segments(context);
        LOGI("Inference done, %d segments", n);
        for (int i = 0; i < n; ++i) {
            if (timed) {
                append_timed(context, i, out);
            } else {
                const char *segment_text = whisper_full_get_segment_text(context, i);
                if (segment_text == nullptr) continue;
                if (!out.empty()) out += "\n\n";
                out += segment_text;
            }
        }
    }

    if (bridge.callback_global_ref != nullptr) {
        env->DeleteGlobalRef(bridge.callback_global_ref);
    }

    env->ReleaseFloatArrayElements(pcm_data, pcm, JNI_ABORT);
    env->ReleaseStringUTFChars(language_str, language);
    if (initial_prompt != nullptr) {
        env->ReleaseStringUTFChars(initial_prompt_str, initial_prompt);
    }
    return ok;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_io_pulpit_ink_data_api_WhisperLib_initContext(
        JNIEnv *env, jobject /*thiz*/, jstring model_path_str) {

    const char *model_path = env->GetStringUTFChars(model_path_str, nullptr);
    LOGI("Initializing whisper context from %s", model_path);

    struct whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;

    struct whisper_context *context =
        whisper_init_from_file_with_params(model_path, cparams);

    env->ReleaseStringUTFChars(model_path_str, model_path);

    if (context == nullptr) {
        LOGE("whisper_init_from_file_with_params returned null");
        return 0;
    }
    LOGI("Whisper context ready: %p", context);
    return reinterpret_cast<jlong>(context);
}

JNIEXPORT void JNICALL
Java_io_pulpit_ink_data_api_WhisperLib_freeContext(
        JNIEnv * /*env*/, jobject /*thiz*/, jlong context_ptr) {
    if (context_ptr == 0) return;
    auto *context = reinterpret_cast<struct whisper_context *>(context_ptr);
    whisper_free(context);
    LOGI("Whisper context freed");
}

JNIEXPORT jstring JNICALL
Java_io_pulpit_ink_data_api_WhisperLib_transcribeAudio(
        JNIEnv *env, jobject /*thiz*/,
        jlong context_ptr, jfloatArray pcm_data, jstring language_str,
        jobject progress_callback) {

    std::string result;
    run_whisper(env, context_ptr, pcm_data, language_str, nullptr,
                progress_callback, /*timed=*/false, result);
    return env->NewStringUTF(result.c_str());
}

// Same inference as transcribeAudio, but returns each segment with its start/end
// time and accepts an optional initial prompt. The result is handed back as raw
// UTF-8 bytes: whisper can emit byte sequences that are not valid Modified UTF-8
// (4-byte characters, a character cut at a token boundary), which NewStringUTF
// must not be given. Returns null when inference fails, so the caller can tell a
// failure from audio with no speech in it (an empty array).
JNIEXPORT jbyteArray JNICALL
Java_io_pulpit_ink_data_api_WhisperLib_transcribeSegments(
        JNIEnv *env, jobject /*thiz*/,
        jlong context_ptr, jfloatArray pcm_data, jstring language_str,
        jstring initial_prompt_str, jobject progress_callback) {

    std::string result;
    if (!run_whisper(env, context_ptr, pcm_data, language_str, initial_prompt_str,
                     progress_callback, /*timed=*/true, result)) {
        return nullptr;
    }

    const jsize len = static_cast<jsize>(result.size());
    jbyteArray bytes = env->NewByteArray(len);
    if (bytes != nullptr && len > 0) {
        env->SetByteArrayRegion(bytes, 0, len,
                                reinterpret_cast<const jbyte *>(result.data()));
    }
    return bytes;
}

} // extern "C"
