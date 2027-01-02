# Local language model reference

The 2.1 product supports optional Qwen3 0.6B inference on ARM64 Android 11+. Use [model installation](USER_GUIDE_ARCHIVE.md#какую-модель-выбрать) and [device acceptance](LLM_DEVICE_ACCEPTANCE.md). The host reference and dedicated QA builds remain separate test environments. Installation, loading, citation quality and device performance require separate evidence.

## M65 reference baseline before weight tests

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

## Навигация по тематическим частям

- [Подготовка, измерения и QA M66–M71](LOCAL_LLM_REFERENCE_M66_M71.md)
- [Защита источников и измерения M72–M76](LOCAL_LLM_REFERENCE_M72_M76.md)
- [Ранжирование и приёмка M77–M80](LOCAL_LLM_REFERENCE_M77_M80.md)

## Разделы исходного документа

## M66 — separate Android QA harness (compile and device acceptance pending)

[Открыть раздел](LOCAL_LLM_REFERENCE_M66_M71.md#m66--separate-android-qa-harness-compile-and-device-acceptance-pending)

## M67 — real host measurement and Gradle fix

[Открыть раздел](LOCAL_LLM_REFERENCE_M66_M71.md#m67--real-host-measurement-and-gradle-fix)

## M68 — authenticated source selection boundary (not wired to a model)

[Открыть раздел](LOCAL_LLM_REFERENCE_M66_M71.md#m68--authenticated-source-selection-boundary-not-wired-to-a-model)

## M69 — measured host baseline and source-selection benchmark

[Открыть раздел](LOCAL_LLM_REFERENCE_M66_M71.md#m69--measured-host-baseline-and-source-selection-benchmark)

## M70 — source-selection baseline and model storage

[Открыть раздел](LOCAL_LLM_REFERENCE_M66_M71.md#m70--source-selection-baseline-and-model-storage)

## M71 — integrated debug-only device QA

[Открыть раздел](LOCAL_LLM_REFERENCE_M66_M71.md#m71--integrated-debug-only-device-qa)

## M72 — explicit-fact lexical veto, independent of model score

[Открыть раздел](LOCAL_LLM_REFERENCE_M72_M76.md#m72--explicit-fact-lexical-veto-independent-of-model-score)

## M74 — narrow subject attribution veto

[Открыть раздел](LOCAL_LLM_REFERENCE_M72_M76.md#m74--narrow-subject-attribution-veto)

## M75 — resilient QA scope

[Открыть раздел](LOCAL_LLM_REFERENCE_M72_M76.md#m75--resilient-qa-scope)

## M76 — measured host quality and machine-checked report

[Открыть раздел](LOCAL_LLM_REFERENCE_M72_M76.md#m76--measured-host-quality-and-machine-checked-report)

## M77 — experimental candidate ranking before prompt construction

[Открыть раздел](LOCAL_LLM_REFERENCE_M77_M80.md#m77--experimental-candidate-ranking-before-prompt-construction)

## M78 — paired ranked-vs-original inference comparison

[Открыть раздел](LOCAL_LLM_REFERENCE_M77_M80.md#m78--paired-ranked-vs-original-inference-comparison)

## M79 — explicit evidence retrieval before truncation

[Открыть раздел](LOCAL_LLM_REFERENCE_M77_M80.md#m79--explicit-evidence-retrieval-before-truncation)

## M80 — physical LLM acceptance records

[Открыть раздел](LOCAL_LLM_REFERENCE_M77_M80.md#m80--physical-llm-acceptance-records)

### M73 — integrated Lint and PR coverage

[Открыть раздел](LOCAL_LLM_REFERENCE_M72_M76.md#m73--integrated-lint-and-pr-coverage)
