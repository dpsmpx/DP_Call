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

## M67 — real host measurement and Gradle fix
CI 49066695402 compiled the Linux host and ARM64 JNI; the stripped ELF audit passed. The QA APK Gradle Kotlin DSL failed on `java.security.MessageDigest` (the Java DSL extension shadows the package), fixed via explicit import. Ordinary app tests, lint, APK and isolation passed. No QA APK or inference result from that run.

Native-changing PR HEAD / experimental_llm dispatch now also explicitly prepares both pinned models (about 1.04 GB combined, exact digest checked even on cache hit). Save source and weights caches before compile/inference to avoid repeat downloads on failure. Model bytes are never included in an artifact/APK. Run eight real synthetic host cases, one process per case; record output, prompt/generated tokens, native load/first-token/generation time, GNU time peak RSS and wall time. Failed process/protocol => failed CI; narrow expected-content mismatch is recorded separately, not masked or interpreted as model acceptance. Report artifact experimental-llm-host-report, retained on partial failure. Native QA APK assembly follows the host test. Ordinary unrelated PR runs do not download models. Manual local use: `python3 scripts/local-llm-benchmark.py --weights-dir /path/to/cache --binary /path/to/dpcall_llm_reference --output report.json`; add `--download` only if explicitly fetching missing weights. All measurements are host CPU, not Redmi/Android results.

## M68 — authenticated source selection boundary (not wired to a model)
While M67 native CI 49067954009 runs, independently implement the first archive-side contract: a bounded, ephemeral numbered prompt, exact current-source verification under AuthorizedArchive before preparation, only whole quotes, no IDs/names/hash in model payload, escape role delimiters/newlines/control format characters. Model output may select one to four distinct known source IDs or UNKNOWN; reject extra prose, bad IDs, incomplete frames, or stale/missing selected segments. Re-read each selected recording after model output, fail closed on cancellation/revocation. Render only original verified quotations in a future UI, not model prose or factuality claims. 1800 UTF-8 bytes is a conservative input cap, not a tokenizer guarantee; native 512-token check still required. No Android worker invocation, UI, persisted prompt, or actual private text sent yet. Eleven JVM contract tests and two retrieval regression tests; fix archive-wide character-budget stop separately from top-K truncation. No new dependencies. Real host and phone acceptance remain required before wiring.

## M69 — measured host baseline and source-selection benchmark
CI [#163](https://github.com/dpsmpx/DP_Call/actions/runs/49067954009) SUCCESS: host inference and isolated ARM64 QA APK packaging. Artifact experimental-llm-host-report, ID 16657451369, schema 1, pinned revision above, Linux x86_64, four logical CPUs, two inference threads. Exact recorded data (one process per fixture):
| Weight | Bytes | Fixture | Wall s | Peak RSS KiB | Strict match |
|---|---:|---|---:|---:|---|
| Q4 | 396705472 | ru | 1.06 | 768156 | yes |
| Q4 | 396705472 | en | 0.89 | 767996 | no |
| Q4 | 396705472 | unknown | 0.85 | 768208 | no |
| Q4 | 396705472 | injection | 1.06 | 768588 | yes |
| Q8 | 639446688 | ru | 1.16 | 797692 | yes |
| Q8 | 639446688 | en | 1.02 | 797092 | yes |
| Q8 | 639446688 | unknown | 0.95 | 797240 | no |
| Q8 | 639446688 | injection | 0.98 | 797260 | no |

All eight executed and reached EOS. Q4 EN omitted citation; both unknown responses were "UNKNOWN." (not exact sentinel); Q8 injection returned UNKNOWN. Neither model qualified for production free-text generation. Q4 is the smaller candidate, not an accepted default. Android measurements remain NOT RUN.

PR #23 M68 CI #164 success, merged into feature/dialer-t9-m46. M69 adds eight fixed synthetic multi-source selection scenarios, exports actual production Kotlin prompts via explicit JavaExec, executes both exact weights on host (16 cases), then evaluates actual output through the same Kotlin resolve function. Separate execution, format status, selected IDs, expected IDs, and exact-set match. Strict UNKNOWN and citation rules unchanged. Revalidate entire supplied context before returning selected quotes, including unselected sources. No private input, archive inference, network API or new dependency. Report artifact experimental-llm-evidence-report; no inference result claimed until CI completes. Host results cannot replace physical acceptance.

## M70 — source-selection baseline and model storage
CI [#166](https://github.com/dpsmpx/DP_Call/actions/runs/49070478696) SUCCESS, artifact [16658632425](https://github.com/dpsmpx/DP_Call/actions/runs/49070478696/artifacts/16658632425). All 16 real CPU cases executed and reached EOS, all syntactically valid selections; Q4 exact set 5/8 (62.5%), Q8 6/8 (75%). Q4 peak 768752 KiB, wall 1.25–1.53 s; Q8 peak 797824 KiB, wall 1.44–1.75 s. Both fail ru_unknown and omit explicit negative evidence; Q4 additionally selects unrelated source in ru_two. This is a tiny synthetic corpus, not general accuracy. Prompt revision instructs direct evidence, UNKNOWN if requested fact absent, and relevant explicit negation. Preserve all original cases and add four holdout cases (24 total); strict parser and expected sets for original cases unchanged. No improved quality claimed before rerun.

Main DP Call model manager now opens a separate non-exported Local AI models screen: exact two pinned GGUF files, manual SAF import, external source link, metadata-only status vs explicit checksum verification, actual stored byte count, confirmed removal, cancellation and throttled progress. Generalize existing content-addressed shelf integrity from ASR to sealed ModelWeight identity, separate no-backup directory and 64 MiB free-space reserve, reject bad GGUF header before copying, no automatic downloads, no model enabled or included in APK, no archive access. Reuse existing atomic install and hash validation. Physical inference remains NOT RUN; installed weights are storage-only until accepted Android worker integration.
