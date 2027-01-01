// SPDX-License-Identifier: GPL-3.0-only
// One private workspace per direction. The JVM owns all long-lived buffers.
// No JNI array pinning, native handles, allocation or I/O on the WebRTC thread.
#include <jni.h>
#include <stdint.h>
#include <math.h>
#include <string.h>
#include "rnnoise.h"

enum { FRAME = 480, TAPS = 61, HISTORY = TAPS - 1, WEIGHTS = 5530816 };
typedef struct {
    float up[HISTORY + FRAME], down[HISTORY + FRAME], input[FRAME];
} Audio;
typedef struct {
    const void *weights;
    float kernel[TAPS];
    Audio audio;
    // The pinned implementation's state contains only tensor references into
    // weights, scalar fields and inline arrays. Keep an initialized zero-history
    // snapshot for allocation-free resets after mute, hold or rate changes.
    _Alignas(8) unsigned char states[];
} Stream;

static int size(void) {
    return sizeof(Stream) + 2 * rnnoise_get_size();
}

JNIEXPORT jint JNICALL Java_com_dpsmpx_dpcall_webrtc_RnnoiseStream_workspaceSize(
        JNIEnv *env, jobject self) {
    return size();
}

static Stream *workspace(JNIEnv *env, jobject memory) {
    if (!memory || (*env)->GetDirectBufferCapacity(env, memory) != size()) return NULL;
    void *p = (*env)->GetDirectBufferAddress(env, memory);
    return (uintptr_t)p % _Alignof(Stream) == 0 ? p : NULL;
}

JNIEXPORT jboolean JNICALL Java_com_dpsmpx_dpcall_webrtc_RnnoiseStream_prepare(
        JNIEnv *env, jobject self, jobject memory, jobject weights) {
    Stream *s = workspace(env, memory);
    if (!s || !weights || (*env)->GetDirectBufferCapacity(env, weights) != WEIGHTS ||
        rnnoise_get_frame_size() != FRAME) return JNI_FALSE;
    memset(s, 0, size());
    const void *data = (*env)->GetDirectBufferAddress(env, weights);
    if (!data) return JNI_FALSE;
    RNNModel *model = rnnoise_model_from_buffer(data, WEIGHTS);
    if (!model) return JNI_FALSE;
    int status = rnnoise_init((DenoiseState *)s->states, model);
    rnnoise_model_free(model);
    if (status != 0) return JNI_FALSE;
    memcpy(s->states + rnnoise_get_size(), s->states, rnnoise_get_size());
    s->weights = data;
    double sum = 0;
    for (int i = 0; i < TAPS; ++i) {
        double x = M_PI * (i - HISTORY / 2) / 3;
        sum += s->kernel[i] = (x ? sin(x) / x : 1) * (0.54 - 0.46 * cos(2 * M_PI * i / HISTORY));
    }
    for (int i = 0; i < TAPS; ++i) s->kernel[i] /= sum;
    return JNI_TRUE;
}

// 16/32 kHz <-> 48 kHz at rational ratios 3:1 or 3:2. The previous frame
// supplies the FIR tail. Two causal filters add 60 samples at 48 or 96 kHz.
static void resample(float *history, int count, float *out, int up, int down, const float *h) {
    for (int i = 0; i < count * up; i += down) {
        float sum = 0;
        for (int k = i % up; k < TAPS; k += up)
            sum += history[HISTORY + (i - k) / up] * h[k];
        out[i / down] = up * sum;
    }
    memmove(history, history + count, HISTORY * sizeof(float));
}

JNIEXPORT jboolean JNICALL Java_com_dpsmpx_dpcall_webrtc_RnnoiseStream_filter(
        JNIEnv *env, jobject self, jobject memory, jobject weights, jobject pcm,
        jint count, jboolean reset) {
    Stream *s = workspace(env, memory);
    if (!s || !s->weights || !weights || !pcm ||
        (count != 160 && count != 320 && count != FRAME) ||
        (*env)->GetDirectBufferAddress(env, weights) != s->weights ||
        (*env)->GetDirectBufferCapacity(env, pcm) < count * sizeof(float)) return JNI_FALSE;
    float *samples = (*env)->GetDirectBufferAddress(env, pcm);
    if (!samples || (uintptr_t)samples % _Alignof(float)) return JNI_FALSE;
    if (reset) {
        memset(&s->audio, 0, sizeof(Audio));
        memcpy(s->states, s->states + rnnoise_get_size(), rnnoise_get_size());
    }
    Audio *a = &s->audio;
    float *input = count == FRAME ? a->input : a->up + HISTORY;
    for (int i = 0; i < count; ++i) {
        if (!isfinite(samples[i])) return JNI_FALSE;
        input[i] = fminf(32767, fmaxf(-32768, samples[i]));
    }
    if (count != FRAME) resample(a->up, count, a->input, 3, count / 160, s->kernel);
    float *output = a->down + HISTORY;
    rnnoise_process_frame((DenoiseState *)s->states, output, a->input);
    if (count != FRAME) {
        resample(a->down, FRAME, a->input, count / 160, 3, s->kernel);
        output = a->input;
    }
    for (int i = 0; i < count; ++i) if (!isfinite(output[i])) return JNI_FALSE;
    for (int i = 0; i < count; ++i) samples[i] = fminf(32767, fmaxf(-32768, output[i]));
    return JNI_TRUE;
}
