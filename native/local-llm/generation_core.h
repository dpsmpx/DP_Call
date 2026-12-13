#pragma once
// Copyright 2026 DP Knowledge System contributors; SPDX-License-Identifier: Apache-2.0
#include <cstdlib>
#include <cerrno>
#include <climits>
#include <llama.h>
#include <unistd.h>
#include <cstdio>
#include <cstdint>
#include <chrono>
#include <cmath>
#include <cstring>
#include <memory>
#include <string>
#include <vector>

namespace {
constexpr int kPromptTokens = 512, kNewTokens = 128, kMaxAnswer = 12000;
using Clock = std::chrono::steady_clock;
uint64_t millis(Clock::time_point from) {
    return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - from).count();
}
void put32(std::vector<uint8_t>& out, uint32_t v) {
    for (int i = 3; i >= 0; --i) out.push_back(static_cast<uint8_t>(v >> (i * 8)));
}
void put64(std::vector<uint8_t>& out, uint64_t v) {
    for (int i = 7; i >= 0; --i) out.push_back(static_cast<uint8_t>(v >> (i * 8)));
}
}

// Shared one-shot CPU generation. Caller verifies the model and owns the FD.
static std::vector<uint8_t> generate_frame(int descriptor, const std::string& prompt) {
    try {
        if (descriptor < 0 || prompt.empty() || prompt.size() > 16000 ||
                prompt.find('\0') != std::string::npos) return {};
        const int duplicate = dup(descriptor);
        if (duplicate < 0) return {};
        FILE* file = fdopen(duplicate, "rb");
        if (!file) { close(duplicate); return {}; }
        std::unique_ptr<FILE, decltype(&fclose)> input(file, &fclose);
        if (fseeko(input.get(), 0, SEEK_SET) != 0) return {};
        // Suppress native model/parser logs, including potential content.
        llama_log_set([](enum ggml_log_level, const char*, void*) {}, nullptr);
        llama_backend_init();

        const auto started = Clock::now();
        auto mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        mp.check_tensors = true;
        std::unique_ptr<llama_model, decltype(&llama_model_free)> model(
                llama_model_load_from_file_ptr(input.get(), mp), &llama_model_free);
        if (!model || llama_model_has_encoder(model.get()) || !llama_model_has_decoder(model.get()))
            return {};
        if (llama_model_n_cls_out(model.get()) != 1 || llama_model_cls_label(model.get(), 0))
            return {};
        const auto* vocab = llama_model_get_vocab(model.get());
        if (!vocab) return {};
        std::vector<llama_token> prompt_tokens(kPromptTokens);
        const int n = llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                prompt_tokens.data(), kPromptTokens, false, true);
        if (n < 1 || n > kPromptTokens) return {};
        prompt_tokens.resize(n);

        auto cp = llama_context_default_params();
        cp.n_ctx = 1024;
        cp.n_batch = kPromptTokens;
        cp.n_ubatch = 128;
        cp.n_threads = 2;
        cp.n_threads_batch = 2;
        std::unique_ptr<llama_context, decltype(&llama_free)> context(
                llama_init_from_model(model.get(), cp), &llama_free);
        if (!context) return {};
        auto sp = llama_sampler_chain_default_params();
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
                llama_sampler_chain_init(sp), &llama_sampler_free);
        if (!sampler) return {};
        llama_sampler* greedy = llama_sampler_init_greedy();
        if (!greedy) return {};
        llama_sampler_chain_add(sampler.get(), greedy);
        const uint64_t load_ms = millis(started);
        const auto inference = Clock::now();

        llama_batch batch = llama_batch_get_one(prompt_tokens.data(), n);
        llama_token token = 0;
        std::string answer;
        uint64_t first_ms = 0;
        int generated = 0;
        bool eos = false;
        for (int i = 0; i < kNewTokens; ++i) {
            if (llama_decode(context.get(), batch) != 0) return {};
            token = llama_sampler_sample(sampler.get(), context.get(), -1);
            if (llama_vocab_is_eog(vocab, token)) { eos = true; break; }
            if (generated == 0) first_ms = millis(inference);
            char piece[1024];
            const int count = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
            if (count < 0 || count > static_cast<int>(sizeof(piece))
                    || answer.size() + static_cast<size_t>(count) > kMaxAnswer) return {};
            answer.append(piece, count);
            ++generated;
            batch = llama_batch_get_one(&token, 1);
        }
        if (generated == 0 || answer.empty()) return {};
        const uint64_t total_ms = millis(inference);
        std::vector<uint8_t> frame;
        frame.reserve(40 + answer.size());
        put32(frame, 0x44504731); put32(frame, n); put32(frame, generated); put32(frame, eos ? 0 : 1);
        put64(frame, load_ms); put64(frame, first_ms); put64(frame, total_ms);
        frame.insert(frame.end(), answer.begin(), answer.end());
        return frame;
    } catch (...) {
        return {};
    }
}
