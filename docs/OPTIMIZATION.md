# Оптимизация: инвентаризация O1

Измерения ниже относятся к указанным ревизиям. Для M170 отдельно проверяются компоновка, доступность и поведение в фоне. [Текущая матрица](design/DESIGN.md) · [Измерения голоса](VOICE_BENCHMARK_M155.md).

Исходная ревизия M80: `c2c51c2425309b4eddf87055b1f0fa9cc8aa7ef9`. Git tree: 611 объектов, не усечён. Размеры в байтах UTF-8, не метрики RAM/APK.

| Файл | До |
|---|---:|
| ArchiveActivity.kt | 193370 |
| values-ru/strings.xml | 120834 |
| values/strings.xml | 85344 |
| CallManager.kt | 85080 |
| HomeScreen.kt | 66215 |
| CallScreen.kt | 39164 |
| EncryptedArchiveStore.kt | 32034 |
| AuthorizedArchive.kt | 23710 |
| docs/ROADMAP.md | 41907 |

## Решения по зависимостям

| Компонент | Решение |
|---|---|
| AndroidX LocalBroadcastManager 1.1.0 (Tor) | Убрать: в коде найден только дублирующий отправитель TorService, не подписчик; сохраняется прежний package-scoped Android broadcast и bound-service polling. Проверить Tor в CI и на устройстве. |
| Roborazzi/Roborazzi Compose | Только -Pscreenshots; тест и прежняя команда сохраняются. Обычным тестам не нужны screenshot зависимости. |
| WebRTC / Stream AAR, собственный Java patch | Оставить; ICE, DTLS-SRTP, Opus, AEC и запись требуют отдельной сетевой/аудио приёмки. |
| Vosk / llama.cpp / модели | Оставить; собственная реализация ASR/LLM несоразмерна, веса отдельно, LLM только эксперимент. |
| secp256k1, JCA, jtorctl, libtor | Оставить; не писать собственную криптографию или Tor протокол. |
| Carrier Go AAR / IPtProxy | Оставить; текущие транспорты необходимы по ТЗ. |
| OkHttp, AndroidX Telecom, Compose, DataStore, coroutines | Оставить в O1; рассмотреть локальные небольшие обёртки, но не терять сетевую, системную или UI функциональность. |
| ZXing, serialization, icons-extended, navigation | Проверить фактическое использование и сравнить равноценную замену по размеру и тестам в следующих пакетах. |
| JUnit/Robolectric/MockWebServer | Оставить; не ослаблять проверки. |

Критерии: отсутствие регрессий в едином APK с включённым и выключенным Tor и в отдельных проверках QA, прежняя схема хранения и протоколы, те же гарантии отмены и авторизации. Не считать уменьшение исходника уменьшением RAM. Замеры до/после — отдельный воспроизводимый тест, CI и реальные устройства. Никаких новых зависимостей в O1.

## O2 — хранение и ресурсы

O1 CI 49106102874 SUCCESS; merge e83cfa9, M78–M80 ancestry verified. Extract shared bounded sidecar I/O and ledger codecs from EncryptedArchiveStore; the store retains its original synchronized entry points and catalog checks. Transcript, ASR queue, tasks, peer history, system history and call links reuse atomic fsync/rename and authenticated decryption. Borrow initialized BoundedBytes directly, avoid one full plaintext copy per sidecar operation, wipe in finally. No encryption format/AAD/filename changes. Actual RAM/latency reduction not measured. Existing buffer growth behavior unchanged. Eight JVM tests. Resource domains: common, archive, archive_analysis, telephony, network; exact raw element equality verified for all 934 EN and 933 RU strings, sole nontranslatable app_name. Six Python regressions and parity check in ordinary CI. No dependencies added; screenshot opt-in compilation remains pending. O2 CI 49108719231 SUCCESS.

## O3 — разделение UI и модели звонка

O2 CI 49108719231 SUCCESS (completed after O3 start). Move CallUiState/SignalResult unchanged to independent files, extract pure existing link-quality thresholds with five regression methods. Move HomeScreen readiness/settings/onboarding/contacts components to four files; retain original Compose state scopes and callbacks. Extract ArchiveActivity generation/backup UI into two files, keeping authorization, lifecycle, password handling callbacks and IO in activity. Remove direct navigation-compose dependency: no default-branch import/NavHost search hits except Gradle declaration, current MainActivity directly composes HomeScreen; actual compilation is the validation gate. Do not remove other dependencies without evidence. Add selective screenshot opt-in compilation on PRs touching app build or screenshot sources; not a screenshot execution. No new dependencies, no new features. O3 CI 49110151303 SUCCESS. Performance not measured.

## O4 — CallScreen, ICE bookkeeping и системная история

O2 CI 49108719231 SUCCESS, PR #30 merged at 5b2a1e7. O3 CI 49110151303 passed offline tooling, unit/lint, opt-in screenshot compilation step, ordinary APK and experimental dialer at O4 start; native LLM path still running. Extract remote ICE candidate bookkeeping to a main-thread pure owner, keep exact cap (2 × SignalCodec.MAX_CANDIDATES), queued order, description candidates before pending, attempted-candidate dedup and generation reset. Preserve legacy and modern wire parsing; compile type regex once. Eight regression methods. Move CallScreen presentation, manual exchange, action controls and local recording controls without changing event callbacks, sensitive clipboard, consent or status labels. Extract system history dialog with callbacks and unified/link composable slots, preserve filter state across modes, share identical SystemCallKind label mapping. No new dependencies, format or feature changes. O4 CI 49111725333 SUCCESS; device behavior and resource savings not measured.

## O5 — граница архива и UI задач

O3 49110151303 and O4 49111725333 SUCCESS. PR #32 merged into O3 at 56bd766; combined CI 49113269123 running at O5 start. Extract read-only conversation/evidence analysis and session-only search/index ownership from AuthorizedArchive, preserving public method signatures, original guarded checkpoints, the same search/edit monitor, atomic cache publication/invalidation and nonblocking revoke. Shared cancellation helper checks authorization first and preserves messages. Extract the private task panel and common task/time labels, retain all foreground actions and authorization in Activity. Five integration regression methods cover all nine analysis entry points on cancel/revoke, index invalidation and cancellation. No new dependencies, storage format or feature changes. O5 CI 49113477061 SUCCESS. Actual device performance unmeasured.

## O6 — алгоритмы и измерения

Combined O3/O4 CI 49113269123 and O5 49113477061 SUCCESS, PR #33 merged into O3 at c08455d. TranscriptIndex traverses ascending posting IDs and has binary phrase score; two bounded primitive arrays preserve exact phrase-first / original-row ordering, remove per-candidate Pair/heap/sort and the redundant first posting binary search. Keep scanning with original guards and cancellation even after top-K fills. Eight regressions including independent full-sort reference on 1800 synthetic rows. Extract identical unknown-caller sliding-window bookkeeping (check/record separate, 3/10 min policy unchanged), three tests; extract playback UI only, lifecycle/audio focus remain in activity. Add exact APK file byte count, SHA-256 and compressed/uncompressed ZIP entry sizes grouped by DEX/native/resources/assets/other for standard and Tor, bound to actual checkout, separate CI artifact (not release contents), four Python tests. No runtime measurements claimed. No new dependencies, no new features. O6 CI 49117251729 passed offline tooling, unit/lint, ordinary APK, size report and experimental dialer; native LLM checks still running at O7 start.

## O7 — разгрузка ArchiveActivity: unlock и ASR

Extract six presentation components into ArchiveUnlockPanel.kt and ArchiveAsrPanels.kt: locked screen, status, diagnostic, quarantine confirmation, auto-ASR settings and active queue. Password remains remember-only and is cleared before submit; activity keeps credentials, recovery authority, cancellation and all IO. Keep original conditions, resource references, callbacks and latest-policy transforms in activity. The UUID map for the queue is now constructed only when a current record exists, not on every unlocked screen; no claim about measured latency/RAM. Static comparison of the complete R.string reference multiset passed (286 occurrences). ArchiveActivity UTF-16 code units 160934 → 151254; file-size metric, not RAM. No dependency or workflow changes. O6 CI 49117251729 and O7 CI 49119583641 SUCCESS; device acceptance not performed.

## O8 — очереди ASR, импорт и статистика звонка

Combined O5 integration CI 49117049859 SUCCESS. O6 49117251729 passed ordinary APK, size report, host inference/ranking and isolated ARM64 QA; final integrated LLM APK still running at O8 start. O7 49119583641 offline tooling passed; unit/lint pending. Extract seven presentation components into ArchiveQueueActions.kt and ArchiveImportPanel.kt; keep queue snapshot identity, consent, mode reset, import and cancellation in Activity. Exact R.string multiset preserved (230 occurrences). ArchiveActivity UTF-16 code units 151254 → 146258. Replace boxed concealment deque with fixed primitive window, preserve original order of floating point addition, nullable empty average, window 3, reset at polling start; no running sum drift. Five JVM tests including 3120 bitwise reference comparisons, same algorithm locally compiled with kotlinc and standalone harness PASS (including nonfinite values/reset). Android tests pending. No new dependencies, workflow changes or release. Compose icons/ZXing/serialization retained pending usage and measured comparison. No measured device performance claim.

## O9 — поиск, каталог, прозрачность измерений

O6 and O7 full CI SUCCESS. O8 offline tooling and unit/lint SUCCESS; APK build running at O9 start. Extract ArchiveSearchPanel and ArchiveRecordingsPanel including batch confirmation; keep UI state remember-only within each mode, same bounds, callbacks, authorization and IO in Activity. All 190 R.string references preserved as a multiset. ArchiveActivity UTF-16 code units 146258 → 140564. Limit recording lookup to IDs present in search hits; empty hits return without scanning; preserve old associateBy last-wins mapping even with duplicate records. Cache the exact existing whitespace Regex in ArchiveCatalog; five JVM regression methods include 20,000 records and 200 matching IDs, duplicate/missing IDs and reference filtering. Tests await CI. APK size reports were uploaded in O6/O7 (artifact IDs 16678460565 and 16678348543), exact counts not available in job logs because stdout was redirected only to summary. Keep JSON artifact and report exact stdout in logs and summary; no extra build or weakened check. Dependency audit at O8 SHA: SignalCodec.kt imports kotlinx.serialization Json and encodeToString; HomeScreen.kt imports material icon vectors including QR/contact actions. Retain these libraries until measured equivalent replacement; no removal on assumption. No release or device measurements.

## O10 — сигнализация, повторные отправки и интеграция документации

O8 CI 49120277379 SUCCESS. O9 CI 49121531945 passed offline tooling, unit/lint, ordinary APK and size report; native QA still running at O10 start. Extract CallSignalHistory: preserve FIFO finished IDs (200), independent rejection clear-before-insert policy (>200), and process-lifetime handled hash set. Stream the legacy UTF-16 String hash over non-whitespace characters, avoiding a filtered copy; existing signature/identity/replay checks and generated-signal hash remain unchanged. Extract RelayRetryBudget; identical accepted/offline delay sequence, budget clipping, no change to generation checks, cancellation, transport or exhaustion callbacks. Ten JVM regression methods, including randomized Unicode, 256 mixed transport schedules and retention boundaries; CI pending. M46 diverges by one commit with no tree changes relative to O2 common ancestor, preserve its ancestry. Main d0722fe differs from shared ancestor only in three docs; copy exact new release-plan and amended review, retain optimization roadmap with main's full owner directive and plan link. No new dependencies, no new features, no release. Exact O9 APK counts unavailable until readable logs; no runtime gains measured.

## O11 — компактные posting lists и точные размеры APK

O9 CI 49121531945 and O10 CI 49123490171 both SUCCESS. Extract TranscriptPosting with first row ID inline; only a second distinct row allocates a primitive tail (initial 3, total capacity 4, then doubles as before). Keep duplicate suppression, ascending row traversal, binary membership, association/text/row caps, guards, cancellation and ranking unchanged. Cache the eight canonical speaker labels and inverse lookup, reject exactly the same noncanonical strings. Eight JVM regression methods cover singleton, duplicate, promotion, growth, unused slots, sparse/dense ranking, cancellation and canonical labels; CI pending. No new dependencies or persistent plaintext state. No measured RAM reduction claimed.

Exact APK bytes and uncompressed DEX bytes from the completed workflow job logs (same variants; not installed size):

| Metric | O9 (49121531945) | O10 (49123490171) | Delta O10−O9 |
|---|---:|---:|---:|
| Standard APK | 34050881 | 34051117 | +236 |
| Standard DEX | 4689944 | 4690208 | +264 |
| Tor APK | 49179557 | 49179625 | +68 |
| Tor DEX | 4720400 | 4720668 | +268 |

Source: https://github.com/dpsmpx/DP_Call/actions/runs/49121531945 and https://github.com/dpsmpx/DP_Call/actions/runs/49123490171, step Measure APK and DEX sizes. Earlier exact baseline still inside JSON artifacts; no claim of overall APK reduction. Consolidated PR targets feature/optimization-o3 (ancestor, zero unique changes); includes all O6–O11 and main/M46 documentation ancestry. Do not merge main or publish release. Device acceptance NOT RUN.

## Закрытие отдельного этапа оптимизации

O11 CI 49126199454 SUCCESS. По решению владельца 13.12.2026 дальнейшие алгоритмические и ресурсные оптимизации отложены до полной функциональности. Следующий пакет ограничен структурным разбиением и документацией. Все измерения выше исторические; не считать их приёмкой устройства. После структурного CI вернуться к реализации ТЗ.

Structural check: all 78 ArchiveActivity and 38 CallManager moved method bodies exactly match the original after normalizing receiver qualification, indentation and four public forwarding method names; owner bodies otherwise unchanged except same-module visibility. Initial structural CI 49130387579 failed Standard/Tor Kotlin compilation on two missed directory rename/delete captures; replace with the already passed callbacks, preserving original state assignments. Restore two nested documentation anchors at original paths. No checks disabled. Follow-up CI pending.
