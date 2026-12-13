# M65 — local LLM reference (experimental, NOT RUN with weights)

Reuse the real CPU generation loop and protocol from DP Knowledge System commit 0b036d33a9eb5ca35b066db38c4af071760eb51a, Apache-2.0 adapter, upstream llama.cpp MIT, pinned revision d3146f2b56c2db4711ac8391871c9e529d1946d7. DPKS previously compiled its Android ARM64 adapter (run 47577780123); DP Call's host port is new and has not been compiled or run with weights. No native binary or weight is included in the APK. No cloud API or automatic download.

Candidate Qwen3 0.6B GGUF weights, Apache-2.0 per publisher/catalog (verify notices before redistribution):
- [Unsloth Q4_K_M, 397 MB](https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/blob/17429132c7b3c2dbe0ec7e06ee085aa89a96994f/Qwen3-0.6B-Q4_K_M.gguf), SHA-256 ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a.
- [Qwen Q8_0, 639 MB](https://huggingface.co/Qwen/Qwen3-0.6B-GGUF/blob/23749fefcc72300e3a2ad315e1317431b06b590a/Qwen3-0.6B-Q8_0.gguf), SHA-256 9465e63a22add5354d9bb4b99e90117043c7124007664907259bd16d043bb031.

Use an existing clean pinned llama.cpp checkout and cached model; Linux/WSL, CMake, C++17 and Python standard library. No Maven or model downloads in CI. Build with two parallel jobs:
```bash
bash scripts/build-local-llm-reference.sh /path/to/llama.cpp
python3 scripts/local-llm-smoke.py --binary build/local-llm-reference-d3146f2b56c2db4711ac8391871c9e529d1946d7/bin/dpcall_llm_reference --weights /path/to/Qwen3-0.6B-Q4_K_M.gguf --model q4 --fixture ru
```

Repeat for q8 and ru/en/unknown/injection synthetic fixtures. The wrapper accepts only known digests, regular GGUF v2/v3 and <=800 MiB, checks weight size plus 768 MiB available RAM (conservative preflight, not measured peak), passes same read-only FD, limits CPU threads to two, context 1024, prompt 512 tokens, output 128 tokens/12 KB, and kills timed-out process after 180 s. Same-FD verification does not prevent privileged concurrent in-place writes. Use only a trusted local binary. Native log callback suppresses logs; no private data is passed. Report timings, token counts, EOS/limit, strict UTF-8 frame and narrow fixture match; this is not semantic/factuality/prompt-injection acceptance.

Acceptance: compile exact source and run both weights on host, record real results and compare on ARM64 Android using an isolated non-exported worker, read-only verified model FD, lifecycle/cancel/watchdog, memory/thermal metrics. Only after successful device evidence integrate actual archive quotes, explicit opt-in and stale-source validation. No arbitrary prompt, model download UI, Android inference or production LLM completion in this step.

## M66 — separate Android QA harness (compile and device acceptance pending)
Shared CPU generation implementation now serves host reference and ARM64 JNI. Separate opt-in Gradle module `:llm-qa`, application ID `com.dpsmpx.dpcall.llmqa`, debug only, no network/contacts/microphone permissions or DP Call application initialization. Select the exact GGUF file via SAF every run (regular read-only seekable FD, no persisted grant or copy); isolated non-exported worker checks full digest, size/header, memory, uses fixed synthetic fixtures only. Provider must supply a local stable file; concurrent privileged writes are not prevented. Cancel/background/death/watchdog stop worker; no actual archive text. APK packaging verifies exact stripped ELF, ARM64/16KiB alignment, JNI export, dependencies, license/revision and no weights; ordinary APK exclusion. CI compiles host and ARM64 only for native-changing PR HEAD or explicit experimental_llm dispatch, no weights fetched.

Manual build: `bash scripts/build-local-llm-android.sh /path/to/llama.cpp "$ANDROID_NDK_HOME"`, then `./gradlew -PlocalLlmQa=true :llm-qa:assembleDebug`. Install the separate QA APK, select Q4/Q8 and RU/EN/UNKNOWN/INJECTION. Collect actual output, tokens/timings, available memory and measured peak/temperature externally; test cancellation, malformed weights, foreground loss, re-run. No claim of Android inference until real device evidence. Main application and its model shelf remain unchanged.
