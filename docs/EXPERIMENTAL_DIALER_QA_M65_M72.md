# Локальный LLM

[К оглавлению](EXPERIMENTAL_DIALER_QA.md) · [Основная звонилка в 2.1](PRIMARY_DIALER.md) · [Отчёт на устройстве](DEVICE_ACCEPTANCE_RECORD.md)

## M65 — local LLM reference (NOT RUN)
See LOCAL_LLM_REFERENCE.md. Fix M64 global search budget regression without relaxing the original test. Manually compile pinned CPU reference and verify both known GGUF weights, Russian/English/unknown/injection fixtures, actual token output/timings, wrong digest, RAM refusal, timeout. Ordinary APK remains without native LLM; host reference is not Android acceptance.

## M66 — separate LLM QA APK (NOT RUN)
See LOCAL_LLM_REFERENCE.md. Check debug-only separate application ID, no permissions, isolated service, exact native artifact, known read-only model FD, wrong digest and insufficient RAM, actual RU/EN/UNKNOWN/INJECTION output, cancel/background/death/watchdog/repeated run. Ordinary APK excludes native LLM and weights. M65 CI 49007484569 SUCCESS.

## M67 — real host benchmark (pending CI)
M66 native host/ARM64 compiled and ELF audit passed; QA APK configuration failed at MessageDigest import. Verify eight host synthetic cases and separate execution/quality outcomes, actual native peak RSS and timings, source/weight cache reuse, digest refusal and no weight packaging. Host report not Android acceptance.

## M68 — evidence selection boundary (no model connection)
Verify bounded whole-source prompt, role-delimiter escaping, no source UUID/fingerprint in prompt, only known distinct IDs or UNKNOWN, reject incomplete output and stale/corrected sources; auth/cancellation, global budget remainder and result-cap regression. No user text sent to QA app. Physical acceptance NOT RUN.

## M69 — source selection benchmark
CI #163 host reference and QA APK SUCCESS, #164 archive contract SUCCESS. Compare exact ID-set results for 16 fixed synthetic cases and separate malformed/incorrect/unknown output, stale nonselected context, no private text. See LOCAL_LLM_REFERENCE.md. Device acceptance NOT RUN.

## M70 — local language model shelf and selection follow-up
CI #166 passed; compare baseline 5/8 Q4, 6/8 Q8, all executed. Run original and four holdout cases (24 total), compare exact sets without changing parser. In main model manager import exact Q4/Q8 via SAF, inspect state/bytes, explicit verification, wrong format/digest, low space, cancellation/background, corrupt file and confirmed removal. ASR models and archive remain untouched; no inference in normal APK. Device acceptance NOT RUN.

## M71 — integrated DP Call debug local model QA (NOT RUN on device)
CI #167 passed. Build separately with -PexperimentalLlm=true (not experimentalDialer). Open models screen, import exact Q4/Q8, run synthetic QA from shelf, confirm actual isolated PID/UID, no archive, no signaling initialization in worker, verify RAM/refusal/timings/VmHWM, cancel/background and restart. Ordinary and SIM dialer builds exclude QA components. No private transcript inference. Report absent-fact quality separately.

## M72 — independent abstention QA
Preserve raw model exact-match results and separately test lexical veto for missing explicit amount/length/address, paired positives, uncertainty, compound question, stale evidence and wrong-entity marker counterexample. Marker presence does not establish semantic relevance. No actual private archive inference. Physical acceptance NOT RUN.

CI #168 integrated Lint failure, standalone build successful. Experimental QA now requires ARM64 Android 11+ (API 30), ordinary app unchanged (API 26). Experimental Lint report retained on failure. Verify full build and physical device.
