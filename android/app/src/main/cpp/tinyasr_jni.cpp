#include <jni.h>
#include <cstdint>
#include "tinyasr.h"

namespace {
tinyasr_models* as_models(jlong value) { return reinterpret_cast<tinyasr_models*>(static_cast<uintptr_t>(value)); }
tinyasr_session* as_session(jlong value) { return reinterpret_cast<tinyasr_session*>(static_cast<uintptr_t>(value)); }
jlong as_handle(void* value) { return static_cast<jlong>(reinterpret_cast<uintptr_t>(value)); }
jstring json_string(JNIEnv* env, const char* value) { return value == nullptr ? nullptr : env->NewStringUTF(value); }
}

extern "C" JNIEXPORT jlong JNICALL Java_app_hamsafar_android_feature_chat_TyniNativeBridge_createModel(JNIEnv* env, jobject, jstring asr_path, jstring vad_path, jint threads) {
    if (asr_path == nullptr || vad_path == nullptr) return 0;
    const char* asr = env->GetStringUTFChars(asr_path, nullptr);
    const char* vad = env->GetStringUTFChars(vad_path, nullptr);
    char error[512] = {};
    tinyasr_models* models = tinyasr_load_file(asr, vad, error, sizeof(error));
    env->ReleaseStringUTFChars(asr_path, asr);
    env->ReleaseStringUTFChars(vad_path, vad);
    if (models != nullptr) tinyasr_set_threads(models, static_cast<uint32_t>(threads > 0 ? threads : 1));
    return as_handle(models);
}

extern "C" JNIEXPORT void JNICALL Java_app_hamsafar_android_feature_chat_TyniNativeBridge_freeModel(JNIEnv*, jobject, jlong model) { tinyasr_free(as_models(model)); }

extern "C" JNIEXPORT jlong JNICALL Java_app_hamsafar_android_feature_chat_TyniNativeBridge_createSession(JNIEnv* env, jobject, jlong model, jstring language) {
    if (model == 0 || language == nullptr) return 0;
    const char* lang = env->GetStringUTFChars(language, nullptr);
    char error[512] = {};
    tinyasr_session* session = tinyasr_session_new(as_models(model), lang, nullptr, 0, 1, error, sizeof(error));
    env->ReleaseStringUTFChars(language, lang);
    return as_handle(session);
}

extern "C" JNIEXPORT void JNICALL Java_app_hamsafar_android_feature_chat_TyniNativeBridge_freeSession(JNIEnv*, jobject, jlong session) { tinyasr_session_free(as_session(session)); }

extern "C" JNIEXPORT jstring JNICALL Java_app_hamsafar_android_feature_chat_TyniNativeBridge_push(JNIEnv* env, jobject, jlong session, jfloatArray samples) {
    if (session == 0 || samples == nullptr) return nullptr;
    const jsize length = env->GetArrayLength(samples);
    if (length <= 0) return nullptr;
    jboolean copied = JNI_FALSE;
    jfloat* data = env->GetFloatArrayElements(samples, &copied);
    if (data == nullptr) return nullptr;
    const char* events = tinyasr_session_push(as_session(session), data, static_cast<size_t>(length));
    env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);
    return json_string(env, events);
}

extern "C" JNIEXPORT jstring JNICALL Java_app_hamsafar_android_feature_chat_TyniNativeBridge_finish(JNIEnv* env, jobject, jlong session) {
    if (session == 0) return nullptr;
    return json_string(env, tinyasr_session_finish(as_session(session)));
}
