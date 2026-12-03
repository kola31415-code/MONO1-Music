#include <jni.h>
#include <algorithm>
#include <string>
#include <vector>
#include <thread>
#include "whisper.h"

extern "C"
JNIEXPORT jstring JNICALL
Java_com_mono_music_WhisperNative_transcribe(
        JNIEnv *env, jobject /* thiz */, jstring model_path, jfloatArray audio) {
    const char *path_chars = env->GetStringUTFChars(model_path, nullptr);
    if (path_chars == nullptr) return nullptr;
    const std::string path(path_chars);
    env->ReleaseStringUTFChars(model_path, path_chars);

    const jsize count = env->GetArrayLength(audio);
    if (count <= 0) {
        return env->NewStringUTF("");
    }

    std::vector<float> pcm(static_cast<size_t>(count));
    env->GetFloatArrayRegion(audio, 0, count, pcm.data());
    if (env->ExceptionCheck()) return nullptr;

    whisper_context_params context_params = whisper_context_default_params();
    context_params.use_gpu = false;
    whisper_context *context = whisper_init_from_file_with_params(path.c_str(), context_params);
    if (context == nullptr) {
        return env->NewStringUTF("Не удалось загрузить модель Whisper");
    }

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    const unsigned int cores = std::max(1u, std::thread::hardware_concurrency());
    params.n_threads = static_cast<int>(std::min(4u, cores));
    params.language = "auto";
    params.detect_language = true;
    params.no_context = true;
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = false;
    params.print_special = false;

    std::string transcript;
    const int result = whisper_full(context, params, pcm.data(), static_cast<int>(pcm.size()));
    if (result == 0) {
        const int segments = whisper_full_n_segments(context);
        for (int i = 0; i < segments; ++i) {
            const char *segment = whisper_full_get_segment_text(context, i);
            if (segment != nullptr) {
                if (!transcript.empty()) transcript += "\n";
                transcript += segment;
            }
        }
    }
    whisper_free(context);
    return env->NewStringUTF(transcript.c_str());
}
