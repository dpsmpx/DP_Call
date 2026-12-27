// SPDX-License-Identifier: Apache-2.0
#include <jni.h>
#include "generation_core.h"

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_dpsmpx_dpcall_llmqa_GenerationService_generate(JNIEnv* env, jclass, jint fd, jbyteArray bytes) {
    try {
        if (!bytes) return nullptr;
        const jsize length = env->GetArrayLength(bytes);
        if (length < 1 || length > 16000) return nullptr;
        std::string prompt(static_cast<size_t>(length), '\0');
        env->GetByteArrayRegion(bytes, 0, length, reinterpret_cast<jbyte*>(prompt.data()));
        if (env->ExceptionCheck()) return nullptr;
        auto frame = generate_frame(fd, prompt);
        if (frame.empty()) return nullptr;
        jbyteArray result = env->NewByteArray(static_cast<jsize>(frame.size()));
        if (!result) return nullptr;
        env->SetByteArrayRegion(result, 0, static_cast<jsize>(frame.size()),
                reinterpret_cast<const jbyte*>(frame.data()));
        return env->ExceptionCheck() ? nullptr : result;
    } catch (...) {
        return nullptr;
    }
}

// Product entry point. The separate QA app keeps its fixture-only service.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_dpsmpx_dpcall_archive_platform_LocalInferenceService_generate(
        JNIEnv* env, jobject, jint fd, jbyteArray bytes) {
    return Java_com_dpsmpx_dpcall_llmqa_GenerationService_generate(env, nullptr, fd, bytes);
}
