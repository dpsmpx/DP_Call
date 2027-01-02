# Защита источников и измерения M72–M76

[К оглавлению](LOCAL_LLM_REFERENCE.md) · [Модели в приложении](USER_GUIDE_ARCHIVE.md#какую-модель-выбрать) · [Приёмка на ARM64](LLM_DEVICE_ACCEPTANCE.md)

## M72 — explicit-fact lexical veto, independent of model score
Keep M70/M71 raw prompt and parser unchanged. Add optional guarded resolver in authenticated archive core: recognize a narrow RU/EN question about price/amount, length or full address; require corresponding explicit value-shaped markers in selected current quotations (currency, numeric length+unit, street+number); do not return selected quotes if required markers absent. Reject tentative, questioned and negated value-shaped text conservatively. Unsupported questions are NOT_APPLICABLE, markers present is NOT entailment. False positives remain possible for unrelated values of the same type; false negatives for unrecognized wording, spelled-out numbers and legitimate qualified/negative statements. A veto does not prove that the entire archive lacks a fact, or turn a wrong model selection into a correct model UNKNOWN. Preserve raw status and exact match separately. No production runtime connection or UI.

Extend previous 12 cases with 3 paired positive controls and one wrong-entity counterexample (16 x 2 weights). EVALUATION.tsv retains first six raw columns, adds gate status, retained IDs, and safeOutcome (expected exact retained set or explicit abstention on absent fact, never substitutes raw match). 13 JVM tests including counterexample. CI #168 was still running during this implementation; native and standalone QA succeeded, integrated APK pending. Physical acceptance NOT RUN. Next review both raw and veto outcomes and actual Android QA; no archive generation until gates accepted.

CI #168 final FAILURE at integrated Lint (six errors, first API 30 Os.fcntlInt; original report not uploaded). M72 uses API 30 minSdk for both opt-in QA builds, runtime checks, disables release variants for experimentalLlm, keeps ordinary app API 26, and uploads experimental Lint report even on failure. No suppression or claim that all six are resolved until CI passes. Android 11+ required for experimental QA.

### M73 — integrated Lint and PR coverage

CI 49081219008 reported four ForegroundServiceType errors; the archived Lint report 16663210896 identifies BackgroundAsrService, CallService (two call sites), and ListenService. The experimental LLM debug overlay now repeats the existing main service declarations without new permissions or service types. Packaging tests enforce matching service types, non-exported components and ASR stopWithTask. The native QA selector now compares the actual PR merge commit with its first parent (verified against the event base SHA), so a documentation-only final commit cannot mask earlier changes. CI 49082908014 passed the ordinary and experimental SIM paths but did not exercise integrated LLM. New native CI is required; physical execution remains NOT RUN.

## M74 — narrow subject attribution veto

M73 CI 49087001791 SUCCESS, including integrated experimental APK. PR #24 merged at ac6006a. Preserve original raw selector and corpus. For recognized direct amount/length questions with a simple explicit subject, require a matching bounded subject phrase and explicit value in an anchored same-clause relation; reject multiple value markers or competing mismatched selected quotations. English exact tokens, conservative Russian suffix matching; no general semantic entailment, coreference, or address attribution. Unsupported grammar retains previous marker-only behavior. Report separate raw and guarded outcomes; user archive inference remains disabled. No model or runtime change. Eleven new JVM tests and wrong-entity guard fixture update. New host benchmark and physical Android QA required.

## M75 — resilient QA scope

M74 CI 49091964231 passed code tests/lint and APKs but stopped before native benchmarks: checked-out merge first parent d0722fe differed from stale event base a89877e. Compare actual two-parent merge to its first parent; unexpected head/checkout/diff failures conservatively run all native QA, never silently skip. Nine Git-history regression tests. Physical Android acceptance and production archive inference remain NOT RUN. New host results pending.

M75 also adds narrow Russian/English address subject relations and vetoes conflicting textual values for one explicit subject across selected quotes. No semantic equivalence, unit/currency conversion or resolution of chronology. Keep prior 16 synthetic cases unchanged, add eight holdouts (24 per model), five JVM regression tests. No production inference.

## M76 — measured host quality and machine-checked report

M75 CI [49093389778](https://github.com/dpsmpx/DP_Call/actions/runs/49093389778) SUCCESS; actual artifact 16668395183 inspected. All 48 executions succeeded.

| Model | raw 8/12/16/24 | guarded 8/12/16/24 | absent raw / guarded | peak native RSS |
|---|---|---|---|---|
| Q4 | 5/8; 7/12; 9/16; 11/24 | 6/8; 10/12; 13/16; 20/24 | 0/9; 9/9 | 769064 KiB |
| Q8 | 7/8; 9/12; 12/16; 14/24 | 8/8; 12/12; 16/16; 23/24 | 0/9; 9/9 | 798368 KiB |

Q4 guarded misses ru_two, ru_negation, gate_address_positive, m75_amount_en_positive. Q8 guarded miss m75_amount_en_positive: both models selected unrelated delivery cost alongside correct repair cost, correctly triggering conservative veto. This is loss of recall, not a correct answer. Do not relax the veto or claim general factual reliability. Host RSS is not Android memory. New summary script cross-validates exact fixture/model inventory, pinned runtime/weight digest, native execution completeness, selected IDs, guard retention and recomputed raw/safe flags; emits SUMMARY.json with fixed comparison groups, false negatives, raw absent errors, guarded absent residuals and resource metrics. 16 offline regression tests. Failed executions remain failed; report inconsistency fails CI. Quality is measured, not an automatic production gate. No model or private-data runtime change. Physical device acceptance NOT RUN.

