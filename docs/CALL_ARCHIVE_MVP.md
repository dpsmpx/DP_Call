# MVP — текущий статус (10.12.2026)

Справочник по пакетам ранней реализации. В [состоянии проекта](STATUS.md) собраны результаты последующих этапов, включая распознавание, обработку звука и работу с версиями. Для текущих действий используйте [инструкцию архива](USER_GUIDE_ARCHIVE.md).

Рабочая ветка PR #7. Цель первой вертикали: Xiaomi MP3 -> защищенный архив -> аутентифицированный UI -> проигрывание -> локальная русская ASR -> поиск по тексту -> переход к реплике.

Исторический статус от 10.12.2026. Актуальная очередь: [TODO](../TODO.md), [Roadmap](ROADMAP.md).

## Навигация по тематическим частям

- [История A–H](CALL_ARCHIVE_MVP_A_H.md)
- [История I–K11](CALL_ARCHIVE_MVP_I_K11.md)
- [История L, K12–K16 и M1–M6](CALL_ARCHIVE_MVP_K12_M6.md)

## Разделы исходного документа

## Пакет A — начало реализации

[Открыть раздел](CALL_ARCHIVE_MVP_A_H.md#пакет-a--начало-реализации)

## Следующие обязательные шаги

[Открыть раздел](CALL_ARCHIVE_MVP_A_H.md#следующие-обязательные-шаги)

## Пакет B — протокол индикации и платформа защиты

[Открыть раздел](CALL_ARCHIVE_MVP_A_H.md#пакет-b--протокол-индикации-и-платформа-защиты)

## Пакет C — защищенный пользовательский импорт

[Открыть раздел](CALL_ARCHIVE_MVP_A_H.md#пакет-c--защищенный-пользовательский-импорт)

## Пакет D — защищенное воспроизведение, ASR-контракты и CI

[Открыть раздел](CALL_ARCHIVE_MVP_A_H.md#пакет-d--защищенное-воспроизведение-asr-контракты-и-ci)

## Дополнение — перенос ядра задач DP Clock

[Открыть раздел](CALL_ARCHIVE_MVP_A_H.md#дополнение--перенос-ядра-задач-dp-clock)

## Пакет E — модели, транскрипты, очередь и лексический индекс

[Открыть раздел](CALL_ARCHIVE_MVP_A_H.md#пакет-e--модели-транскрипты-очередь-и-лексический-индекс)

## Пакет F — первый локальный ASR и UI

[Открыть раздел](CALL_ARCHIVE_MVP_A_H.md#пакет-f--первый-локальный-asr-и-ui)

## Пакет G — возобновляемая очередь и надежность CI

[Открыть раздел](CALL_ARCHIVE_MVP_A_H.md#пакет-g--возобновляемая-очередь-и-надежность-ci)

## Пакет H — безопасная докачка и поисковый индекс

[Открыть раздел](CALL_ARCHIVE_MVP_A_H.md#пакет-h--безопасная-докачка-и-поисковый-индекс)

## Интеграционный контроль после H

[Открыть раздел](CALL_ARCHIVE_MVP_A_H.md#интеграционный-контроль-после-h)

## Пакет I1 — защищённые задачи из разговоров

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#пакет-i1--защищённые-задачи-из-разговоров)

## I2 core

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#i2-core)

## I3 — private system reminders

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#i3--private-system-reminders)

## I4 — integration and task suggestions

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#i4--integration-and-task-suggestions)

## J1 — speaker labels and diarization groundwork

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#j1--speaker-labels-and-diarization-groundwork)

## J2 — optional Vosk speaker backend

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#j2--optional-vosk-speaker-backend)

## J3 — verified speaker model and installation

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#j3--verified-speaker-model-and-installation)

## J4 — diarization review and offline evaluation

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#j4--diarization-review-and-offline-evaluation)

## K1 — recording consent foundation

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#k1--recording-consent-foundation)

## K2 — SIM handoff and CI cache recovery

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#k2--sim-handoff-and-ci-cache-recovery)

## K3 — managed call foundation and Gradle cache

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#k3--managed-call-foundation-and-gradle-cache)

## K4 — P2P PCM capability and bounded handoff

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#k4--p2p-pcm-capability-and-bounded-handoff)

## K5 — encrypted PCM journal

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#k5--encrypted-pcm-journal)

## K6 — incoming recording consent on live WebRTC

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#k6--incoming-recording-consent-on-live-webrtc)

## K7 — journal reader and directional WAV conversion

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#k7--journal-reader-and-directional-wav-conversion)

## K8 — scoped recording key and pending journal lifecycle

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#k8--scoped-recording-key-and-pending-journal-lifecycle)

## K9 — PCM worker integration and upstream capture audit

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#k9--pcm-worker-integration-and-upstream-capture-audit)

## K10 — pinned Java WebRTC microphone repair and outgoing consent groundwork

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#k10--pinned-java-webrtc-microphone-repair-and-outgoing-consent-groundwork)

## K11 — replay-safe consent renewal and pending import UI

[Открыть раздел](CALL_ARCHIVE_MVP_I_K11.md#k11--replay-safe-consent-renewal-and-pending-import-ui)

## L1 — phone contacts and SIM audio requirement

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#l1--phone-contacts-and-sim-audio-requirement)

## L2 — VCF and phonebook management

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#l2--vcf-and-phonebook-management)

## L3 — contact groups and export, cache-first CI

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#l3--contact-groups-and-export-cache-first-ci)

## L4 — integrate phonebook and unified contacts

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#l4--integrate-phonebook-and-unified-contacts)

## K12 — call-bound recorder authorization and worker lifecycle

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#k12--call-bound-recorder-authorization-and-worker-lifecycle)

## K13 — experimental recording UI and scoped credential handoff

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#k13--experimental-recording-ui-and-scoped-credential-handoff)

## K14 — recording stop reliability, duration and paired import

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#k14--recording-stop-reliability-duration-and-paired-import)

## K15 — authenticated recovery and pending storage accounting

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#k15--authenticated-recovery-and-pending-storage-accounting)

## K16 — configurable archive storage warnings and synthetic recorder diagnostics

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#k16--configurable-archive-storage-warnings-and-synthetic-recorder-diagnostics)

## M1 — SIM managed call UI groundwork

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#m1--sim-managed-call-ui-groundwork)

## M2 — managed call notification and routing

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#m2--managed-call-notification-and-routing)

## M3 — phone-account selection and dialer readiness

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#m3--phone-account-selection-and-dialer-readiness)

## M4 — guarded debug dialer and conference

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#m4--guarded-debug-dialer-and-conference)

## M5 — protected system call history and experimental APK validation

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#m5--protected-system-call-history-and-experimental-apk-validation)

## M6 — explicit call-to-recording links

[Открыть раздел](CALL_ARCHIVE_MVP_K12_M6.md#m6--explicit-call-to-recording-links)
