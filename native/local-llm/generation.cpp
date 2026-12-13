// Copyright 2026 DP Knowledge System contributors; SPDX-License-Identifier: Apache-2.0
#include "generation_core.h"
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

        auto frame = generate_frame(descriptor, prompt);
        if (frame.empty()) return 3;
        if (std::fwrite(frame.data(), 1, frame.size(), stdout) != frame.size()) return 3;
        return std::fflush(stdout) == 0 ? 0 : 3;
    } catch (...) {
        return 3;
    }
}
