# Dialer device acceptance

The [main application](PRIMARY_DIALER.md) includes the phone role since M144. Physical acceptance must be recorded for the precise build under test. The M4–M72 notes below preserve earlier test scenarios and results. The historical role and packaging restrictions applied to those builds.

Use the [native prerequisites](../README.md#сборка) before running the debug check.
```sh
./gradlew :app:assembleDebug
```
For an isolated CI build, select `dialer-debug` in the workflow. The debug application ID
uses the .debug suffix. See [PRIMARY_DIALER.md](PRIMARY_DIALER.md) for role availability.
Restore the original default dialer before uninstalling. Use a test device.

Record exact commit, APK hash, Android/OEM version, carrier, SIM slot, VoLTE/WiFi, notification and fullscreen status. Use two consenting test devices; emergency routing via emulator/carrier-approved lab only, never place a real emergency call for testing.

Acceptance: role request/cancel/denial; role loss while idle and during call (no hangup by app); revoked CALL_PHONE (no automatic dial on grant); ACTION_DIAL prefill/no data/malformed/service code; regular incoming/outgoing, rejected/missed, lockscreen and screen-off; multi-SIM account prompt and stale account; hold/resume, DTMF, conference offered by Telecom; wired/Bluetooth, actual endpoint callback; P2P overlap and system arbitration; restore system dialer. Verify service unbind and stale notification actions. Test on API26–28, 29–33 and 34–35. Check regular builds do not advertise dialer role. Actual SIM PCM enhancement is not provided. No device acceptance claimed.

M5: PR CI now attempts experimental StandardDebug build/lint and validates decoded APK manifest/signature; artifact `experimental-dialer-debug` is isolated from release APKs. Check result before installing. READ_CALL_LOG granted only explicitly for opted-in test build; permission dialog locks archive, reauthenticate, preview and save. Verify denial/revocation, restricted number, duplicate scan, cancel, storage encryption, unchanged system log, and normal APK permission isolation. No physical acceptance yet.

## Навигация по тематическим частям

- [CI, методика и ранняя приёмка](EXPERIMENTAL_DIALER_QA_FOUNDATION.md)
- [Телефония, контакты и журнал](EXPERIMENTAL_DIALER_QA_M45_M57.md)
- [Транскрипты и анализ](EXPERIMENTAL_DIALER_QA_M58_M64.md)
- [Локальный LLM](EXPERIMENTAL_DIALER_QA_M65_M72.md)

## Разделы исходного документа

## CI follow-up — M5 manifest regression

[Открыть раздел](EXPERIMENTAL_DIALER_QA_FOUNDATION.md#ci-follow-up--m5-manifest-regression)

## M18 — reproducible acceptance report

[Открыть раздел](EXPERIMENTAL_DIALER_QA_FOUNDATION.md#m18--reproducible-acceptance-report)

## M44 — physical acceptance checkpoint (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_FOUNDATION.md#m44--physical-acceptance-checkpoint-not_tested)

## M45 — dial entry and consent lifecycle

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m45--dial-entry-and-consent-lifecycle)

## M46 — local T9 suggestions (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m46--local-t9-suggestions-not_tested)

## M47 — favorites and speed slots (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m47--favorites-and-speed-slots-not_tested)

## M48 — keypad hold (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m48--keypad-hold-not_tested)

## M49 — explicit contact links (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m49--explicit-contact-links-not_tested)

## M50 — protected combined history (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m50--protected-combined-history-not_tested)

## M51 — contact-scoped archive navigation (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m51--contact-scoped-archive-navigation-not_tested)

## M52 — P2P provenance (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m52--p2p-provenance-not_tested)

## M53 — recording filter and restore (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m53--recording-filter-and-restore-not_tested)

## M54 — protected P2P history (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m54--protected-p2p-history-not_tested)

## M55 — protected history management (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m55--protected-history-management-not_tested)

## M56 — recent journal management (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m56--recent-journal-management-not_tested)

## M57 — recent journal integrity (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M45_M57.md#m57--recent-journal-integrity-not_tested)

## M58 — manual transcript correction (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M58_M64.md#m58--manual-transcript-correction-not_tested)

## M59 — transcript export and task evidence (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M58_M64.md#m59--transcript-export-and-task-evidence-not_tested)

## M60 — extractive conversation notes (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M58_M64.md#m60--extractive-conversation-notes-not_tested)

## M61 — question retrieval (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M58_M64.md#m61--question-retrieval-not_tested)

## M62 — archive-wide question retrieval (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M58_M64.md#m62--archive-wide-question-retrieval-not_tested)

## M63 — communication statistics (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M58_M64.md#m63--communication-statistics-not_tested)

## M64 — related conversations (NOT_TESTED)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M58_M64.md#m64--related-conversations-not_tested)

## M65 — local LLM reference (NOT RUN)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M65_M72.md#m65--local-llm-reference-not-run)

## M66 — separate LLM QA APK (NOT RUN)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M65_M72.md#m66--separate-llm-qa-apk-not-run)

## M67 — real host benchmark (pending CI)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M65_M72.md#m67--real-host-benchmark-pending-ci)

## M68 — evidence selection boundary (no model connection)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M65_M72.md#m68--evidence-selection-boundary-no-model-connection)

## M69 — source selection benchmark

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M65_M72.md#m69--source-selection-benchmark)

## M70 — local language model shelf and selection follow-up

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M65_M72.md#m70--local-language-model-shelf-and-selection-follow-up)

## M71 — integrated DP Call debug local model QA (NOT RUN on device)

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M65_M72.md#m71--integrated-dp-call-debug-local-model-qa-not-run-on-device)

## M72 — independent abstention QA

[Открыть раздел](EXPERIMENTAL_DIALER_QA_M65_M72.md#m72--independent-abstention-qa)
