// SPDX-License-Identifier: GPL-3.0-only
// Linux measurement adapters only. Each invocation starts a new call.
#include <cstddef>
#include <memory>
#include <modules/audio_processing/include/audio_processing.h>
#include <rnnoise.h>

constexpr size_t kFrame = 480;  // 10 ms at 48 kHz

static int process_webrtc(const float *input, float *output, size_t count, int rate) {
    const size_t frame = rate / 100;
    if (count % frame) return -1;
    rtc::scoped_refptr<webrtc::AudioProcessing> apm = webrtc::AudioProcessingBuilder().Create();
    if (!apm) return -2;
    webrtc::AudioProcessing::Config config;
    config.noise_suppression.enabled = true;
    config.noise_suppression.level = webrtc::AudioProcessing::Config::NoiseSuppression::kHigh;
    apm->ApplyConfig(config);
    const webrtc::StreamConfig format(rate, 1);
    for (size_t i = 0; i < count; i += frame) {
        const float *in = input + i;
        float *out = output + i;
        int result = apm->ProcessStream(&in, format, format, &out);
        if (result != webrtc::AudioProcessing::kNoError) return result;
    }
    return 0;
}

extern "C" int webrtc_ns(const float *input, float *output, size_t count) {
    return process_webrtc(input, output, count, 48000);
}

extern "C" int webrtc_ns16(const float *input, float *output, size_t count) {
    return process_webrtc(input, output, count, 16000);
}

extern "C" int rnnoise_ns(const float *input, float *output, size_t count) {
    if (count % kFrame || rnnoise_get_frame_size() != kFrame) return -1;
    std::unique_ptr<DenoiseState, decltype(&rnnoise_destroy)> state(
        rnnoise_create(nullptr), rnnoise_destroy);
    if (!state) return -2;
    float frame[kFrame];
    for (size_t i = 0; i < count; i += kFrame) {
        for (size_t j = 0; j < kFrame; ++j) frame[j] = input[i + j] * 32768.f;
        rnnoise_process_frame(state.get(), output + i, frame);
        for (size_t j = 0; j < kFrame; ++j) output[i + j] /= 32768.f;
    }
    return 0;
}
