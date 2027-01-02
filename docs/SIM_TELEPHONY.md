# SIM integration — primary Android default dialer

В линии 2.1 системная роль входит в единый APK с Tor. Настройка выполняется по [инструкции основной звонилки](PRIMARY_DIALER.md). В M170 единый компонент клавиатуры подбирает размер по доступной высоте и разделяет ввод и цифры в альбомной ориентации. [Матрица интерфейса](design/DESIGN.md) · [Проверки на телефонах](DEVICE_ACCEPTANCE_RECORD.md).

**Решение владельца на этапе M95 (2026-12-14):** DP Call заменяет штатную звонилку как основную ROLE_DIALER. Ниже сохранена история первоначального interim handoff; companion — дополнительный режим для OEM-записи или явного выбора пользователя. [Текущий сборочный контракт](PRIMARY_DIALER.md).

## История первоначальной интеграции

The first cellular slice adds a separate SIM number dialog to the home screen. Input is transient, ASCII digits and common formatting, no P2P contact linking; explicit confirmation for USSD/MMI-like service strings; only ACTION_DIAL with escaped tel URI, never ACTION_CALL. No new phone permissions. Selected system dialer owns call confirmation, SIM selection and emergency routing. DP Call blocks handoff while its own conversation is active; a system dialer still manages actual call conflicts. No claim of SIM recording, call history, contact access, tracking, T9, automatic routing or own incoming-call UI.

Next: implement complete InCallService + ACTION_DIAL entry with Android ROLE_DIALER opt-in (legacy API26–28), incoming/outgoing call UI/notifications, role-loss cleanup, emergency system handling, multi-SIM PhoneAccount selection, hold/conference/DTMF, call log permission/provenance and stock recorder import. Do not request default role before complete incoming UI. A default dialer does not acquire privileged call audio capture. HyperOS device QA required. P2P self-managed Telecom bridge stays separate.

CI: exact pinned instrumented Robolectric JAR recovery from existing Gradle cache, verified against Gradle content-addressed path and expected class entry, before falling back to ordinary dependency resolution. Avoid repeat Maven HEAD calls; no test disabling, no arbitrary mirror. Cache hashes check corruption, not independent publisher signatures. Two Python fixture tests and four input-validation JVM tests. Real SIM calls not tested.

## Навигация по тематическим частям

- [История K3–M7](SIM_TELEPHONY_HISTORY_K3_M7.md)
- [История M8–M16](SIM_TELEPHONY_HISTORY_M8_M16.md)
- [История M17–M20](SIM_TELEPHONY_HISTORY_M17_M20.md)

## Разделы исходного документа

## K3 — managed Telecom lifecycle groundwork

[Открыть раздел](SIM_TELEPHONY_HISTORY_K3_M7.md#k3--managed-telecom-lifecycle-groundwork)

## SIM audio enhancement — owner requirement 2026-12-11

[Открыть раздел](SIM_TELEPHONY_HISTORY_K3_M7.md#sim-audio-enhancement--owner-requirement-2026-12-11)

## M1 — managed call UI groundwork and non-invasive audio capability report

[Открыть раздел](SIM_TELEPHONY_HISTORY_K3_M7.md#m1--managed-call-ui-groundwork-and-non-invasive-audio-capability-report)

## M2 — scoped system-call notification and audio routes

[Открыть раздел](SIM_TELEPHONY_HISTORY_K3_M7.md#m2--scoped-system-call-notification-and-audio-routes)

## M3 — call-scoped phone account choices and internal dial entry

[Открыть раздел](SIM_TELEPHONY_HISTORY_K3_M7.md#m3--call-scoped-phone-account-choices-and-internal-dial-entry)

## M4 — API compatibility and isolated experimental dialer

[Открыть раздел](SIM_TELEPHONY_HISTORY_K3_M7.md#m4--api-compatibility-and-isolated-experimental-dialer)

## M5 — experimental APK CI and protected system history

[Открыть раздел](SIM_TELEPHONY_HISTORY_K3_M7.md#m5--experimental-apk-ci-and-protected-system-history)

## M6 — manual archive association

[Открыть раздел](SIM_TELEPHONY_HISTORY_K3_M7.md#m6--manual-archive-association)

## M7 — selective call-history import and filtering

[Открыть раздел](SIM_TELEPHONY_HISTORY_K3_M7.md#m7--selective-call-history-import-and-filtering)

## M8 — live Telecom presentation and lifecycle hardening

[Открыть раздел](SIM_TELEPHONY_HISTORY_M8_M16.md#m8--live-telecom-presentation-and-lifecycle-hardening)

## M9 — explicit dialer readiness and permission recovery

[Открыть раздел](SIM_TELEPHONY_HISTORY_M8_M16.md#m9--explicit-dialer-readiness-and-permission-recovery)

## M10 — local contact display and archive navigation

[Открыть раздел](SIM_TELEPHONY_HISTORY_M8_M16.md#m10--local-contact-display-and-archive-navigation)

## M11 — active call presentation and audio control availability

[Открыть раздел](SIM_TELEPHONY_HISTORY_M8_M16.md#m11--active-call-presentation-and-audio-control-availability)

## M12 — managed-call coexistence and archive privacy

[Открыть раздел](SIM_TELEPHONY_HISTORY_M8_M16.md#m12--managed-call-coexistence-and-archive-privacy)

## M13 — observed connection duration and termination information

[Открыть раздел](SIM_TELEPHONY_HISTORY_M8_M16.md#m13--observed-connection-duration-and-termination-information)

## M14 — conference topology and capability-gated commands

[Открыть раздел](SIM_TELEPHONY_HISTORY_M8_M16.md#m14--conference-topology-and-capability-gated-commands)

## M15 — acknowledged audio route requests

[Открыть раздел](SIM_TELEPHONY_HISTORY_M8_M16.md#m15--acknowledged-audio-route-requests)

## M16 — dial consent and account selection reliability

[Открыть раздел](SIM_TELEPHONY_HISTORY_M8_M16.md#m16--dial-consent-and-account-selection-reliability)

## M17 — permission lint repair and scoped account retry

[Открыть раздел](SIM_TELEPHONY_HISTORY_M17_M20.md#m17--permission-lint-repair-and-scoped-account-retry)

## M18 — evidence-based QA checkpoint

[Открыть раздел](SIM_TELEPHONY_HISTORY_M17_M20.md#m18--evidence-based-qa-checkpoint)

## M19 — imported recording ASR preprocessing

[Открыть раздел](SIM_TELEPHONY_HISTORY_M17_M20.md#m19--imported-recording-asr-preprocessing)

## M20 — optional imported audio adaptive gain

[Открыть раздел](SIM_TELEPHONY_HISTORY_M17_M20.md#m20--optional-imported-audio-adaptive-gain)
