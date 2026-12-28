// SPDX-License-Identifier: GPL-3.0-only
// One disposable four-second sample. No WebRTC callbacks, shared state or audio files.
#include <jni.h>
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "rnnoise.h"

enum { N = 64000, FRAME = 480, RADIUS = 30, DELAY = 960, BLOB = 5530816 };

static void clear_buffer(void *ptr, size_t count) {
    volatile unsigned char *p = ptr;
    while (count--) *p++ = 0;
}

// Windowed sinc at the Nyquist frequency of the original 16 kHz signal.
// Symmetric convolution with both filters centred on the output sample.
static void kernel(float *h) {
    double sum = 0;
    for (int i = -RADIUS; i <= RADIUS; ++i) {
        const double x = M_PI * i / 3;
        const double v = i == 0 ? 1 : sin(x) / x;
        h[i + RADIUS] = v * (0.54 + 0.46 * cos(M_PI * i / RADIUS));
        sum += h[i + RADIUS];
    }
    for (int i = 0; i <= 2 * RADIUS; ++i) h[i] /= sum;
}

JNIEXPORT jboolean JNICALL
Java_com_dpsmpx_dpcall_webrtc_RnnoisePreview_processChecked(
        JNIEnv *env, jobject self, jbyteArray weights, jshortArray samples) {
    if (!weights || !samples || (*env)->GetArrayLength(env, weights) != BLOB ||
        (*env)->GetArrayLength(env, samples) != N || rnnoise_get_frame_size() != FRAME) return JNI_FALSE;
    jclass cls = (*env)->GetObjectClass(env, self);
    if (!cls) return JNI_FALSE;
    jmethodID cancelled = (*env)->GetMethodID(env, cls, "cancelled", "()Z");
    if (!cancelled) return JNI_FALSE;
    jbyte *blob = (*env)->GetByteArrayElements(env, weights, NULL);
    if (!blob) return JNI_FALSE;
    RNNModel *model = rnnoise_model_from_buffer(blob, BLOB);
    DenoiseState *state = model ? rnnoise_create(model) : NULL;
    jboolean ok = JNI_FALSE;
    jshort *pcm = malloc(sizeof(jshort) * N);
    const int size = 3 * N + DELAY;
    float *output = calloc(size + 2 * RADIUS, sizeof(float));
    float h[2 * RADIUS + 1], frame[FRAME];
    if (!state || !pcm || !output) goto done;
    (*env)->GetShortArrayRegion(env, samples, 0, N, pcm);
    if ((*env)->ExceptionCheck(env)) goto done;
    kernel(h);
    for (int offset = 0; offset < size; offset += FRAME) {
        if ((*env)->CallBooleanMethod(env, self, cancelled) || (*env)->ExceptionCheck(env)) goto done;
        for (int i = 0; i < FRAME; ++i) {
            const int pos = offset + i;
            float sum = 0;
            for (int tap = pos % 3; tap <= 2 * RADIUS; tap += 3) {
                const int src = (pos + RADIUS - tap) / 3;
                if (src >= 0 && src < N) sum += pcm[src] * h[tap];
            }
            frame[i] = 3 * sum;
        }
        rnnoise_process_frame(state, output + RADIUS + offset, frame);
    }
    // Flush two frames of model delay before returning the original length.
    for (int i = 0; i < N; ++i) {
        float sum = 0;
        for (int j = 0; j <= 2 * RADIUS; ++j) sum += h[j] * output[3*i + DELAY + j];
        if (!isfinite(sum)) goto done;
        pcm[i] = (jshort)lrintf(fmaxf(-32768.f, fminf(32767.f, sum)));
    }
    (*env)->SetShortArrayRegion(env, samples, 0, N, pcm);
    ok = !(*env)->ExceptionCheck(env);
done:
    if (pcm) clear_buffer(pcm, N * sizeof(jshort));
    if (output) clear_buffer(output, (size + 2 * RADIUS) * sizeof(float));
    clear_buffer(frame, sizeof(frame));
    free(pcm);
    free(output);
    if (state) {
        clear_buffer(state, rnnoise_get_size());
        rnnoise_destroy(state);
    }
    if (model) rnnoise_model_free(model);
    (*env)->ReleaseByteArrayElements(env, weights, blob, JNI_ABORT);
    return ok;
}
