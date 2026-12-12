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

// Adapted from DP Knowledge System, commit 0b036d33a9eb5ca35b066db38c4af071760eb51a.
// Host reference runner: verified caller-owned read-only FD, stdin prompt, stdout frame.
// Intended exclusively for fixed synthetic fixtures via scripts/local-llm-smoke.py.
int main(int argc, char** argv) {
    try {
        if (argc != 2) return 2;
        char* end = nullptr;
        errno = 0;
        const long fd = std::strtol(argv[1], &end, 10);
        if (errno || !end || *end || fd < 3 || fd > INT_MAX) return 2;
        const int descriptor = static_cast<int>(fd);
        std::string prompt;
        char buffer[1024];
        size_t got;
        while ((got = std::fread(buffer, 1, sizeof(buffer), stdin)) != 0) {
            if (prompt.size() + got > 16000) return 2;
            prompt.append(buffer, got);
        }
        if (std::ferror(stdin) || prompt.empty() || prompt.find('\0') != std::string::npos) return 2;

        const int duplicate = dup(descriptor);
        if (duplicate < 0) return 3;
        FILE* file = fdopen(duplicate, "rb");
        if (!file) { close(duplicate); return 3; }
        std::unique_ptr<FILE, decltype(&fclose)> input(file, &fclose);
        if (fseeko(input.get(), 0, SEEK_SET) != 0) return 3;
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
            return 3;
        if (llama_model_n_cls_out(model.get()) != 1 || llama_model_cls_label(model.get(), 0))
            return 3;
        const auto* vocab = llama_model_get_vocab(model.get());
        if (!vocab) return 3;
        std::vector<llama_token> prompt_tokens(kPromptTokens);
        const int n = llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                prompt_tokens.data(), kPromptTokens, false, true);
        if (n < 1 || n > kPromptTokens) return 3;
        prompt_tokens.resize(n);

        auto cp = llama_context_default_params();
        cp.n_ctx = 1024;
        cp.n_batch = kPromptTokens;
        cp.n_ubatch = 128;
        cp.n_threads = 2;
        cp.n_threads_batch = 2;
        std::unique_ptr<llama_context, decltype(&llama_free)> context(
                llama_init_from_model(model.get(), cp), &llama_free);
        if (!context) return 3;
        auto sp = llama_sampler_chain_default_params();
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
                llama_sampler_chain_init(sp), &llama_sampler_free);
        if (!sampler) return 3;
        llama_sampler* greedy = llama_sampler_init_greedy();
        if (!greedy) return 3;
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
            if (llama_decode(context.get(), batch) != 0) return 3;
            token = llama_sampler_sample(sampler.get(), context.get(), -1);
            if (llama_vocab_is_eog(vocab, token)) { eos = true; break; }
            if (generated == 0) first_ms = millis(inference);
            char piece[1024];
            const int count = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
            if (count < 0 || count > static_cast<int>(sizeof(piece))
                    || answer.size() + static_cast<size_t>(count) > kMaxAnswer) return 3;
            answer.append(piece, count);
            ++generated;
            batch = llama_batch_get_one(&token, 1);
        }
        if (generated == 0 || answer.empty()) return 3;
        const uint64_t total_ms = millis(inference);
        std::vector<uint8_t> frame;
        frame.reserve(40 + answer.size());
        put32(frame, 0x44504731); put32(frame, n); put32(frame, generated); put32(frame, eos ? 0 : 1);
        put64(frame, load_ms); put64(frame, first_ms); put64(frame, total_ms);
        frame.insert(frame.end(), answer.begin(), answer.end());
        if (std::fwrite(frame.data(), 1, frame.size(), stdout) != frame.size()) return 3;
        return std::fflush(stdout) == 0 ? 0 : 3;
    } catch (...) {
        return 3;
    }
}
