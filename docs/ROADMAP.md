# Roadmap — DP Call

## Актуальные этапы M170–M172

[Состояние 2.1.0 и отличия от RC6](STATUS.md) · [Текущая очередь](../TODO.md) · [История версий](../CHANGELOG.md)

1. M170 охватывает общий стандарт интерфейса, понятную навигацию и документацию. [Карта интерфейса](design/UI_INVENTORY.md) связывает компоненты с исходниками.
2. M171 охватывает кнопки уведомления интернет-звонка, резервное управление гарнитурой и оповещение об ожидающем вызове SIM. [Проверки на двух телефонах](DEVICE_ACCEPTANCE_RECORD.md#additional-m171-call-checks).
3. M172 сохраняет формат копии RC6. Включает проверку записи файла, просмотр перед импортом, добавление новых контактов и восстановление недоступного ключа по подтверждению. [Перенос на другой телефон](USER_GUIDE_SETTINGS.md#резервная-копия-и-перенос-на-другой-телефон) · [Проверка обновления](DEVICE_ACCEPTANCE_RECORD.md#additional-m172-backup-checks).
4. Ближайшая проверка на устройствах охватывает интернет-звонки после исправления RC6, SIM и Android Telecom, разрешения на полноэкранный вызов, автономность, фон и защищённый архив.
5. Для стабильного кандидата нужны результаты по обновлению с данными, копиям, звуку, локальным моделям и регрессиям основных сценариев. Отдельно проверяются подпись, единый APK, комплект исходников и контрольные суммы.
6. Улучшение восстановления голоса, экспериментальные возможности SIM и проверка качества локального анализа зависят от измерений на телефонах. Поиск приостановлен в части новых функций. RuStore рассматривается после основной программы.

## История решений и этапов

Упоминания «следующего этапа» и результаты CI ниже относятся к указанным ревизиям. Открытые проверки сверяйте с TODO и журналом приёмки.

**Приоритет владельца (13.12.2026):** сначала завершить полное ТЗ основной версии. Адаптация RuStore — только после этого, без ограничений текущей функциональности и без параллельного flavor. **Текущий этап: реализация полного ТЗ, начиная с TEL-05. Оптимизация производительности только после завершения функциональности.**

- [Активный TODO и очередность работ](../TODO.md)
- [Полное ТЗ архива и SIM](CALL_ARCHIVE_TZ.md), [статус MVP](CALL_ARCHIVE_MVP.md)
- [История этапов M1–M80 и прежних релизов](history/ROADMAP_M01_M80.md) — сохранена целиком, без переписывания прежних записей.
- [Приёмка SIM](DEVICE_ACCEPTANCE_RECORD.md), [приёмка локального ИИ](LLM_DEVICE_ACCEPTANCE.md), [измерения LLM](LOCAL_LLM_REFERENCE.md)
- [Релизы](RELEASING.md), [изменения](../CHANGELOG.md)

## Подтверждённое состояние на начало оптимизации

M77 интеграционный CI 49100008963, M78 49098514732, M79 49100196042, M80 49101303452 — SUCCESS. Все изменения сохранены в ветках; физическая приёмка Android не проводилась. Основной APK не активирует экспериментальный SIM role или LLM-воркер. Локальный анализ сохраняет исходные цитаты, защитные ограничения и локальность данных. Ранжирование prompts не улучшило измеренный результат Q4/Q8. См. историю и фактические CI.

## Очередность после структурной реорганизации

1. Интеграция проверенных изменений и устранение структурных регрессий без отдельного этапа оптимизации производительности.
2. Завершение требований SIM, записи разговоров, ASR, архива, локального анализа и физической матрицы приёмки.
3. После полной функциональности — измерения и оптимизация производительности, затем подготовка стабильного выпуска по согласованному процессу.
4. Только после завершения основного проекта — отдельное исследование и адаптация RuStore.

Не считать зелёный CI подтверждением работы на реальном телефоне; не ослаблять защитные проверки.

O1 CI 49106102874 SUCCESS; integrated via PR #29, e83cfa9. M78–M80 commits preserved. O2: sidecar storage modularization and exact resource split; CI 49108719231 SUCCESS. See [TODO](../TODO.md) and [optimization audit](OPTIMIZATION.md).

O3: modular HomeScreen/CallManager/ArchiveActivity UI, navigation dependency cleanup and screenshot compile gate. O2 passed offline tooling, unit/lint and ordinary APK at O3 start; full CI pending. See TODO and optimization audit.

O4: O2 complete SUCCESS, integrated 5b2a1e7; O3 ordinary/experimental SIM APK, unit/lint and screenshot compile step passed at O4 start. O4 modularizes call screen, remote ICE bookkeeping and system history dialog; see TODO and optimization audit.

O5: O3/O4 CI SUCCESS; O4 integrated in O3 (56bd766), combined CI running. Split authorized archive analysis/search and private task UI; see TODO and optimization audit.

O6: O3/O4 integration and O5 CI SUCCESS; O5 integrated into O3 at c08455d. Optimize transcript top-K, extract call rate-limit and playback UI, add actual APK size measurements in CI. See TODO and optimization audit.

O7: extract unlock/ASR presentation and defer queue lookup map until needed. O6 ordinary checks and size report succeeded; full LLM CI still running at start. See TODO and optimization audit. No release.

O8: seven archive UI components and primitive hearing-statistics window; 3120 local Kotlin reference comparisons PASS, Android CI pending. Combined O5 CI 49117049859 SUCCESS. No change to release workflow or functionality. See TODO and optimization audit.

O9: O6/O7 full CI SUCCESS, O8 unit/lint SUCCESS at start. Extract search/catalog UI, bound recording lookup to hit IDs, reuse filter regex, expose exact APK size summary in logs. See TODO and optimization audit. No release.

O10: O8 full CI SUCCESS; O9 unit/lint, APK and size report SUCCESS at start. Extract signaling history, streaming legacy hash and retry budget; 10 JVM regressions pending. Integrate main's RuStore documentation as historical reference only.

## Справочное исследование RuStore (из main, 13.12.2026)

**Решение владельца от 13.12.2026 (приоритет над предложениями ниже):** сначала полностью реализовать основную версию DP Call по общей дорожной карте и ТЗ. До её завершения не ограничивать функции требованиями RuStore, не создавать отдельную сборку, ветку разработки, flavor или параллельный план реализации RuStore. Адаптация и повторная проверка правил магазина — отдельный последующий этап. Исследование ниже сохраняется как справочный материал, а не требования к текущей реализации.

[Исследование и план выпуска RuStore](RUSTORE_RELEASE_PLAN.md) · [Риски и правила](RUSTORE_REVIEW.md).

O11: O9/O10 full CI SUCCESS. Inline singleton posting and canonical speaker lookup; eight regression methods pending. Exact O9/O10 APK/DEX comparison in OPTIMIZATION.md. Consolidated PR targets O3 integration branch, not main.

## Завершение структурной реорганизации

O11 CI 49126199454 SUCCESS. Разделены ArchiveActivity, CallManager, HomeScreen, HomeExtras и семь документов. Состояние, Android lifecycle, ключ подписи, логика и защитные проверки сохранены. Дальнейшая оптимизация производительности отложена по решению владельца. Новые функции — после проверки этого пакета.

M81: структурный CI 49130614945 SUCCESS, интеграция #40 e9e1237 с идентичным деревом. Реализован явный выбор маршрута объединённого контакта с глобальным и индивидуальным режимом. Автоповтор не реализован; [статус TEL-05](CONTACT_ROUTING.md). CI M81 pending.

M82: M81 unit/lint SUCCESS, full CI pending at start. Extend chooser to saved peer cards and known history redial. Optional explicit SIM proposal after terminal pre-connect ICE/DTLS failure only, fresh identity/link/session and foreground guards; no automatic call. See [TEL-05](CONTACT_ROUTING.md).

M83: M81/M82 and structural integration full CI SUCCESS. Explicit optional pre-call SIM account selection in experimental dialer API29+, scoped one-use choice, unchanged account list and exact input recheck; emergency/service/system routes unchanged. CI pending. [Details](CONTACT_ROUTING.md).

M84: M83 Android unit/lint, APK and experimental dialer SUCCESS; native QA pending at start. Local P2P incoming block rules and settings, silent relay offer/missed suppression and explicit manual rejection after signature validation. [TEL-06](CALL_BLOCKING.md). SIM screening remains separate. CI M84 pending.

M85: M83 full CI 49138227417 SUCCESS. Both parallel M84 branches consolidated with original parents, independent P2P block list and SIM screening preserved. Added bounded explicit local rules file import, immutable preview and existing manual rules priority. [SIM screening](LOCAL_CALL_SCREENING.md). Full integration CI pending; no release.

M86: both M84 Android checks and M85 unit/lint SUCCESS. Add separate Android system blocked-number status, explicit confirmed single insert through BlockedNumberContract, fail-closed writes and native management/unblocking. No implicit sync with local rules, no public datasets. CI pending. [Details](LOCAL_CALL_SCREENING.md).

M87: both M84 full CI SUCCESS, M85 Android checks and M86 unit/lint SUCCESS at start. Local dataset import with bounded exact-number payload, metadata and digest verification, explicit rights acknowledgement, separate inactive snapshots and rollback/remove; manual rule priority. No bundled data or remote download. CI pending. [Format](SCREENING_DATASET.md).

M88: M85/M86 full CI SUCCESS. Fix M87 Kotlin cross-module nullable property smart casts using local immutable references. Add source-reviewed pinned catalog and bounded explicit HTTPS GitHub snapshot download for preview; no approved datasets after FTC/FCC source assessment. [Source review](SCREENING_DATASET_SOURCES.md). CI pending.

M89: M88 Android unit/lint SUCCESS, APK pending; identical M86 rerun failed Maven HTTP 429 on existing Robolectric native runtime. Add explicit pinned runtime artifact warm/cache (not new test dependency), no weakened checks. Android contact create/edit via explicit native editor and copy of name/number, strict picked URI validation, no provider write permission or save claim. [System contacts](SYSTEM_CONTACT_EDITOR.md). Full CI pending.

M90: M88/M89 full CI SUCCESS, integrated exact 24c686d. Notification callback shows explicit card; known QR/carrier/found actions use route chooser. Strict live peer identity/mode, session/generation and foreground epoch checks; permission grant never initiates outgoing call. Reverse SIM fallback remains pending until reliable terminal Telecom outcome. CI pending.

M91: M89 integration full CI SUCCESS, M90 Android checks SUCCESS. Conservative opt-in reverse SIM technical failure suggestion, one-use in-process attempt token, exact linked number, managed SIM account, no connected/unknown/multi-call path, terminal ERROR and actual detach, short-lived explicit fresh route chooser. No automatic retry or external handoff inference. CI pending. [Details](SIM_REVERSE_FALLBACK.md).

M92: M90 integration CI SUCCESS; M91 compilation Int/Long mismatch corrected to actual generation Int. Independent optional typed BUSY/REJECT for peer and BUSY for managed SIM, explicit proposals only, frozen/live reason intersection, per-account roaming indicator and unknown tariff warning. CI pending. No automatic fallback.

M93: M92 resource compilation failure (unescaped English apostrophe) fixed without weakened checks; targeted plain-string apostrophe check and 5 Python regressions. Stable pre-dial account session invalidated synchronously on lifecycle/input/role/permission changes; stale explicit account never silently falls back to default. 14 JVM regressions. CI pending.

M94: M91–M93 full CI SUCCESS, integrated exact a4b7691. Explicit direct SIM confirmation in home and phonebook, exact fresh row and linked identity/mode checks, ephemeral scoped internal handoff, fixed contact number and revalidation on final placement. External ACTION_DIAL remains a user-controlled handoff. 15 JVM methods, CI pending.

M95: owner clarified default dialer is the primary product; companion only optional. Fix missing coroutine launch in M94. Default ordinary Standard/Tor debug role-capable; PR Standard/Tor release candidate packaging uses -PsystemDialer=true. Validate actual APK role/permissions and isolated LLM; no production promotion without physical QA and approval. Internal dial entry remains primary before role setup, explicit companion action only, never handoff while role held. Scoped Intent replay/recreation fails closed. 11 Python manifest regressions. CI pending.

M96: M94–M95 full CI SUCCESS, integrated 996e928. Optional one-shot automatic SIM→P2P technical-only retry, global and per-call explicit consent, short reservation window, visible 5s cancel countdown, fresh identity/mode/role/session/epoch/network/mic checks before token consumption and synchronous outgoing P2P. Never auto paid SIM. 15 JVM methods; full CI/device acceptance pending.

M97: M96 full CI SUCCESS and integrated 46dd708. Automatic forward SIM retry restricted to explicit per-call cost consent, exact linked row and chosen SIM, known in-service home network, exact P2P attempt and preconnect technical terminal, one-shot cancellable 5s countdown, strict live revalidation, no chain. Unknown tariff never treated as free. 15 JVM methods; CI/device QA pending.

M98: M97 full CI SUCCESS; integrated e3bb522. Shared chooser dispatch lock, one-use exact consent/revision, no auto P2P while another microphone authorization is pending, non-replayable terminal permit, elapsed full countdown and consumed placement API. Nine explicit physical TEL-05 cases remain NOT_TESTED; 15 JVM regressions. CI pending. Next TEL-06 durability and system contact acceptance.

M99: both screening stores now use independent versioned bounded AtomicFile snapshots in noBackupFilesDir; whole-frame SHA-256, strict parsing, serialized reads/writes, fsync and exact read-back. Read-only legacy fallback only when no new snapshot exists; explicit dataset removal commits empty state, does not resurrect old preferences. Corrupt manual rules fail open and are preserved. Manual edits reject stale state. 14 JVM + 4 Robolectric methods; four physical QA cases NOT_TESTED. M98 CI pending at branch start, M99 stacked without promoting unchecked code.

M100: exact selected-import preview and counts (new/existing/duplicate), transactional snapshot revalidation, fresh local refresh, exact expected-row edits/append/delete, account-metadata unavailable indication, deterministic provider scan ordering, hard scan capacity, READ_CONTACTS recheck before provider import (not VCF), secure phonebook window. 15 JVM methods and four manual QA cases NOT_TESTED. Existing local names/links/shortcuts preserved. M98 full CI 49239493242 SUCCESS integrated 3c48cbf; M97 integration 49239132412 SUCCESS. M99 unit/lint success; full CI pending at branch start.

## M101 — TEL-06 legacy contact import

M101: bounded vCard 2.1 quoted-printable FN/N only; explicit UTF-8, US-ASCII, Windows-1251 and ISO-8859-1, strict malformed hex/charset/duplicate parameter rejection, bounded soft line breaks, no swallowing next property, no encoded TEL or change to dialing semantics. Existing UTF-8 3.0/4.0 path and explicit M100 import confirmation retained. RU/EN and 12 new JVM test methods. Physical legacy SIM/OEM export acceptance pending. No new dependencies or permissions.

## M102 — TEL-06 confirmed contact export

M102: explicit all/filtered phonebook VCF export, exact immutable confirmation snapshot and selected row count, process-local one-use document picker authorization, no replay after activity recreation or picker cancellation, strict fresh directory checks before and after bounded encoding, foreground/unlocked guard before destination write, no new data included after confirmation, localized stale/partial-write status, temporary encoded bytes cleared. 12 new JVM regression methods. Provider creation may leave an empty file on rejection; provider write is not atomic; a concurrent edit after final read does not alter frozen export bytes. No new dependencies or permissions; physical SAF/OEM QA pending.

## M103 — TEL-06 individual contact import selection

M103: per-number import checkboxes and select/clear visible rows; all initially selected within each fresh scan, choices survive filter/search changes but only selected currently displayed rows are eligible for confirmation. Exact source/slot/group/number row identity, immutable exclusion snapshots, no stale/foreign or duplicate selection, reset on new scan and activity recreation, controls disabled while busy, READ_CONTACTS rechecked after asynchronous preview. Existing transactional M100 counts and no automatic linking retained; RU/EN and 14 JVM methods. No new dependencies/permissions; physical touch/accessibility/provider QA pending.

## M104 — TEL-06 local number grouping

M104: explicitly move one saved number to another local group or detach it, searchable target chooser and separate confirmation; exact frozen directory, source and destination row revalidation inside DataStore transaction; no implicit name-based merge, no whole-group move, duplicate/stale/invalid/same-group operations rejected; new group UUID only when needed. Names, numbers, provenance, shortcuts, favorites, P2P identity links and other rows remain unchanged except target group ID if newly grouped. RU/EN and 14 JVM methods; no new dependencies/permissions. M103 unit/lint and tooling SUCCESS at start, full CI pending; M104 stacked without promoting unverified work. Physical UI/device acceptance pending.

## M105 — UX-01 configurable home layout

M105: UX-01 first configurable home layout: default Recent tab and recent-first order, independent startup contacts/recent choice, reversible tab order, optional compact list spacing, optional own-code and secondary phone tools blocks, reset defaults. Stable semantic tab IDs keep missed-call notification navigation independent of visual order. Settings, archive, readiness/fallback warnings and keypad remain accessible; secondary phone tools also have settings shortcuts. Settings stored as one bounded versioned value with safe fallback; changes to startup preference apply to next HomeViewModel, not current tab. RU/EN and 14 JVM methods. M103/M104 full CI SUCCESS and exact fast-forward to 2d2ba5f. No dependencies or permissions added; UI/device QA pending. Remaining UX-01: additional layout ordering and navigation persistence.

## M106 — UX-01 fixed navigation and layout migration

M106: UX-01 fixed top/bottom navigation with a persistent internal keypad action (including loading/error), stable Recent/Contacts semantic IDs and independent tab order, optional add-contact FAB, separate remembered lazy-list positions, no persistence of search text, missed-call acknowledgement only when recent data is Ready. Existing phone tools remain reachable in settings; P2P add remains in directory/QR flows. Versioned layout v2 migrates v1 settings with bottom navigation/FAB defaults, strict malformed fallback and reset. RU/EN and 10 new JVM methods, expanded all-option combinations; no dependencies/permissions. M105 Android unit/lint and APK contracts SUCCESS at start, native CI still in progress; stacked on M105 without promoting unchecked work. Physical navigation, large-font and device QA pending.

## M107 — UX-01 reorderable home content blocks

M107: UX-01 reorder three content blocks with six explicit stable permutations, up/down controls with boundaries, independent visibility, fixed readiness/update/fallback prefix and permanent navigation; directory always rendered; save and restore non-sensitive directory source filter in instance state while keeping search text in memory only. Strict v3 layout migration from v1/v2 preserves existing choices and defaults, bounded malformed fallback and reset; RU/EN and 12 new JVM tests, 768 v3 configuration combinations. M105 full CI 49293160513 and M106 full CI 49296213980 SUCCESS; working branch fast-forward to 906e29a. No dependency or permission changes; physical accessibility and scroll QA pending.

## M108 — UX-01 recent P2P history filters

M108: UX-01 recent P2P search by saved/current contact name and DP code, direction and outcome filters, explicit result count, reset and empty states. Direction/outcome restored only in instance state; search text not serialized. Filtered deletion freezes full recent snapshot and exact original indices with explicit confirmation; DataStore compare-and-remove rejects concurrent changes, including identical legacy rows; protected archive unchanged. Missed-call acknowledgement withheld on filtered views. RU/EN and 15 JVM tests. M107 full CI 49306576073 SUCCESS; exact verified fast-forward to af4d8de. No new dependencies/permissions. SIM and protected combined history remain in authenticated archive; no claim of unified unprotected history. Physical UI/device acceptance pending.

## M109 — UX-01 direct protected history navigation

M109: UX-01 direct protected combined and SIM-only history entry from home journal; contact history uses the same direct navigation after normal archive authentication. Single bounded random process-local token, 30s handoff, consumed once; wrong/expired/replayed token cannot recover scope or source; no identifier or authorization in intent extras. Source preselection is presentation-only; contact scope remains exact. Defer until authenticated, resumed, idle and calls permit; lock/credential cancellation clear pending state, no restoration from saved instance state; explicit history launch precedes unrelated automatic import. Existing role/permission-gated SIM import unchanged; only previously imported SIM calls appear until import. RU/EN and 12 new JVM tests. M108 full CI 49343677334 SUCCESS; exact verified fast-forward to 1d0ac95. No new dependencies/permissions; device credential/lifecycle and physical SIM acceptance pending.

## M110 — TEL-04 exact system history import

M110: TEL-04/UX-01 exact system call history import. Per-row selection, select/clear visible, counts, explicit all-selected or filtered-selected confirmation, projected new/existing counts and capacity guard. Immutable confirmed archive/preview/selected snapshots, no key-only substitution, fresh explicit provider scan verifies exact selected payloads before protected archive commit; archive revision rechecked under writer lock; role/permission/authorization/call guard through operation. Cancel source operations and discard preview when leaving foreground; no writes to Android call log. Provider may include non-SIM system-managed calls; a provider change after final scan cannot alter frozen selected rows. RU/EN and 14 JVM methods. M109 full CI 49348673891 SUCCESS; exact verified fast-forward to 0333346. No new dependencies/permissions; device/provider and physical QA pending.

## M111 — UX-01 explicit repeat call from protected history

M111: UX-01 explicit repeat-call entry in unified history and saved system call list; system rows open internal inert ACTION_DIAL with exact canonical ordinary number, peer rows open existing explicit DP-code confirmation card only for cryptographically valid current-format codes. Hidden/invalid numbers, service codes, legacy/invalid peer codes and stale/missing rows cannot supply a target. Exact system key+payload and peer snapshot membership rechecked on tap; no preview redial, no inferred identities, no automatic fallback or dispatch. Requires authenticated foreground idle archive and call coexistence; revoke archive before handoff and finish on successful navigation. Remove consumed code extra in MainActivity. Existing dialer and P2P confirmation flow remain authoritative. RU/EN and 14 JVM methods; no new dependencies/permissions. M110 full CI 49467976941 SUCCESS; verified fast-forward to 0f5584e. Physical dialer, credential, SIM/account and P2P QA pending.

## M112 — UX-01 missed call navigation and acknowledgement

M112: UX-01 explicit missed-call acknowledgement instead of automatic clearing on Recent entry. Badge remains visible on selected Recent tab; only foreground Ready journal can acknowledge the exact rendered process-local counter snapshot. Counter increments and compare/reset serialized; saturated count and same-count stale snapshot protected; no journal deletion. User acknowledgement clears existing missed notifications using the current main-thread flow; Android notification delivery is not an atomic storage transaction. Trusted missed notification selects semantic Recent tab, clears prior query/direction and applies missed outcome, scrolls to keyed filters across all content block permutations, consumes transient request only after visible. Manual tab changes cancel request; callback notification still opens explicit card and does not programmatically cancel newer notification for the same peer. Remove consumed private extras/data; no automatic call. RU/EN and 14 JVM methods. M111 unit/lint and APK contract SUCCESS at start, full native CI pending; stacked on exact M111 without advancing working branch. No new dependencies/permissions; physical notification/navigation QA pending.

## M113 — UX-01 configurable tab visibility

M113: UX-01 independent Recent/Contacts tab visibility, hidden destinations always accessible in a compact sections menu, both hidden supported, semantic current/start/notification targets unchanged, missed counter remains reachable and visible when Recent hidden, no false selected indicator. Persistent keypad and settings unaffected. Version 4 bounded layout encoding with v1/v2/v3 migrations, invalid input fallback and default reset. RU/EN and 14 new JVM methods, all 3072 v4 configuration combinations. M111 full CI 49475168146 SUCCESS and exact verified fast-forward to b7290ed; M112 unit/lint and APK contracts SUCCESS, full CI pending at start; stacked on exact M112. No dependencies/permissions; physical compact/large font/navigation QA pending.

## M114 — UX-01 contact detail cards

M114: UX-01 contact detail dialog for P2P, explicitly combined contacts and phone groups. Full DP code, all current explicitly linked numbers (independent of directory search/filter), complete explicit phone group, per-number source/slot/favorite/association status, route chooser, existing exact SIM confirmation/link editor and protected contact/number history. Per-number favorite mutation reuses atomic shortcut transaction without modifying speed slot. Immutable bounded card snapshot; revalidate exact peer identity/name/group/rows on action; unavailable/stale directory blocks actions; no name-based association or inferred number. No protected audio/text/notes on home. Card suppresses automatic reverse countdown; no auto-call. RU/EN and 14 new JVM methods. M112 full CI 49477158422 and M113 full CI 49479476381 SUCCESS; exact verified fast-forward to 394398f. No dependencies/permissions; device UI/physical acceptance pending; P2P favorites and protected contact notes/topics are separate remaining work.

## M115 — UX-01 unified contact favorites

M115: UX-01 independent P2P favorites in existing Contact DataStore and encrypted identity/contact backup, default false for old data, exact case-insensitive code uniqueness plus identity/name/previous favorite compare before mutation; cancellation propagates and existing merge/rename preserve local preferences. Favorite toggle in details; visible per-contact/number marks. Unified favorites filter combines with existing query/source selectors; ALL includes complete explicitly combined cards if peer or a linked number is favorite, and complete standalone groups if a displayed number is favorite; P2P/PHONE filters respect their own domain. Favorites-first within each category with stable prior order; no implicit link, membership, speed dial or routing changes. Filter saved in instance state; empty/reset UI. RU/EN and 14 pure JVM methods plus encrypted backup round-trip test. M114 full CI 49488524005 SUCCESS; verified fast-forward to f9fa8ec. No new dependencies/permissions; device acceptance and protected contact notes/topics remain pending.

## M116 — UX-01 protected contact context

M116: UX-01/AI contact-scoped extractive topics and conversation notes from authenticated unified history. Explicit number/code scope only; system links verified against current protected history and unique recording IDs, P2P index checks ownership against full fresh protected+recent history before scope filtering, unavailable/conflicting P2P history excludes P2P sources. No inferred identity from names/files/timestamps; current transcript reads under writer lock; at most 8 newest linked recordings and existing 2M character per-record limit; bounded excerpts for summary/keyword/decision/promise/request/question, exact fingerprint-validated quotes with source/time, coverage/missing/failure/limit notices, open current transcript rather than automatically playing stale evidence. No new persisted plaintext, network, model invocation or auto analysis; foreground only, cancellation and clear on pause/lock/dismiss. RU/EN and 15 JVM methods. M115 full CI 49493930915 SUCCESS and exact verified fast-forward to 31e35fc. User-authored persistent private contact notes and physical acceptance remain pending.

## M116 — native CI source recovery

M116 CI recovery: run 49503323138 failed ONLY at pinned llama.cpp fetch (cache miss, HTTP 403, exit 128); offline tools, Kotlin unit/lint, standard/Tor APK and dialer contracts succeeded. Upstream commit d3146f2b56c2db4711ac8391871c9e529d1946d7 and tree d1f32fdedc6f6190ae539f22d8225d24fd45e47b confirmed using GitHub Git API. Reuse verified cache (v1 restore into v2), isolated bounded retries of public Git fetch, official codeload fallback with restricted regular-file/directory extraction, complete Git tree reconstruction and exact signed commit object hash, fail closed on mismatch. No change to native QA selection or tests, build scripts still require the original commit and clean checkout. Offline regression fixtures verify source pin, archive integrity and path safety. Full corrected CI must pass before integration; persistent contact notes M117 deferred until native CI recovery.

## M117 — UX-01 encrypted private contact notes

M117: UX-01 explicit protected user-authored contact notes per exact DP code or canonical number from authenticated history scope. One bounded note per identifier, 1024 notes / 4096 UTF-8 bytes each, strict versioned codec, independent encrypted AAD, atomic fsync/replace, compare exact prior revision before save/delete, no implicit reassignment by name/group, no data sent or exposed on home. Scoped read and write, foreground/call/authorization gates, explicit deletion confirmation, unsaved draft discard confirmation, clear on pause/lock. Backup allowlist and deep restore validation include contact-notes.enc; startup cleans interrupted encrypted staging only. RU/EN and 14 JVM test methods. Preserve parallel M116 CI recovery f65686d (official codeload fallback with exact Git tree and commit validation); corrected CI 49506692108 in progress and offline tooling succeeded at start. M117 prepared independently on exact corrected M116, no integration until both full CIs succeed. Physical acceptance pending.

## M118 — UX-01 scoped contact question retrieval

M118: UX-01/AI contact-scoped question retrieval over explicitly associated current transcripts only. Shared source inventory and exact system/P2P ownership validation with M116; no name/filename-derived associations. Reuses bounded archive lexical and explicit-fact ranking (256 records, 8M characters, 12 matches, per-record cap); optional filename narrowing only within scope, coverage, missing/corrupt sources and unavailable P2P notices. Source opening rechecks full fresh association and exact quotation fingerprint under writer lock; stale source rejects and clears results; opens current transcript without automatic playback. Explicit foreground action, cancellation, query edit invalidation, pause/lock clearing, no private note search, network, persisted plaintext or model invocation. RU/EN and 14 new JVM methods including actual encrypted archive correction/revocation. M116 recovery CI 49506692108, M117 CI 49507338624 and integration CI 49513807875 SUCCESS at 154bec2. No dependencies/permissions; device acceptance pending.

## M119 — UX-01 global search navigation

M119: UX-01 protected global transcript search navigation. Session-memory-only validated search input and scroll position; no saved-state Bundle or persistence. Explicit open excerpt revalidates unique recording and unique exact time/text/speaker match in fresh current transcript under writer lock; missing/changed/ambiguous source rejects, clears stale hits. Scroll to exact current segment; no automatic playback. Return from transcript refreshes query/filters, clamps restored position, never reuses stale excerpts after edit. Foreground/call/authorization gates, cancellation on pause, clear query/results/position/anchor on pause/lock/mode exit. Result count, cancel and RU/EN strings. 14 JVM regression methods. M118 full CI 49527749730 SUCCESS, verified fast-forward to 018d17c. No dependencies/permissions; physical UI QA pending. Navigation position restored by ordinal, not immutable source identity.

## M120 — explicit pairwise conversation comparison

M120: AI-01 explicit pairwise conversation comparison, independent of related-search top-K. Choose second current archive recording via bounded filename-filtered picker, reject same or changed/ambiguous catalog entries and missing transcripts. Reuse bounded exact normalized lexical scan (2M characters and 2048 vocabulary per side), deterministic shared/left-only/right-only observed terms, at most 8 excerpts per category with exact fingerprint-validated quotes and timestamps, separate coverage and truncation notices. No inference of contradictions, semantic equivalence or absence outside scanned text. Foreground authenticated writer-locked read, cancellation, clear on pause/lock, no persistent results/network/model invocation. RU/EN and 14 JVM methods. M119 CI 49536922123 running at start; stacked on exact 220a758 until full CI passes. Physical acceptance pending.

## M121 — customizable analysis template and current evidence

M121: AI-01 customizable per-operation extractive analysis template, all/commitments/details presets with independent category selection and nonempty validation. Reuse existing bounded analyzer; filter its output only, not a new inference engine. Exact fingerprint validation of selected quotes; explicit current record and current transcript recheck under writer lock before preparing playback; stale/missing source clears report and requires reanalysis. Candidate wording unchanged, no automatic task mutation, no persistent template or plaintext, cancel/clear on pause/lock. RU/EN and 14 JVM methods. M119 CI 49536922123 and M120 CI 49538586693 SUCCESS, fast-forward to da51542. Persistent named user templates and device QA remain pending.

## M122 — encrypted named analysis templates

M122: AI-01 named custom analysis templates. Authenticated create/load/update/delete, exact snapshot/revision CAS, unique normalized names, maximum 32 templates and 128 UTF-8 bytes per name, immutable category selection, strict versioned codec, distinct encrypted AAD and atomic ledger replacement, backup allowlist/deep restore validation, staging cleanup. Explicit deletion confirmation, load/error/retry, selection reuse, memory-only UI state cleared on pause/lock; no transcript data or prompts in template, no extra permissions/dependencies. RU/EN and 14 JVM methods including encrypted reopen, corruption refusal and backup restore. M121 CI 49543136046 SUCCESS, fast-forward to ba7bae7; M122 CI pending. Physical acceptance pending.

## M123 — explicit person and organization mentions

M123: AI-01 structured notes extended with explicit person and organization mention candidates. Conservative bounded Russian/English cue-based extraction, exact original-case literal substring and full timestamped/fingerprinted source, no identity inference or automatic contact changes. Explicit self-introduction/name markers, quoted organization names and legal-form/capitalized company markers; ambiguous/lowercase unmarked mentions intentionally omitted. Deduplicate normalized literal by kind, max 12 per category, existing scan and quote bounds retained; additional template preset and individual categories, saved v1 templates use stable enum names (existing selection unchanged), contact context adds one excerpt per new category, RU/EN notices. 15 JVM methods. M122 full CI 49556942831 SUCCESS, fast-forward to 62ae932. M123 CI pending; physical QA and full semantic NER pending.

## M124 — structured analysis export

M124: AI-01 structured local analysis export TXT/Markdown/JSON, categories, original candidate quotes, segment index/timecodes and fingerprints, recording UUID, selected categories and coverage. Explicit format selection, existing SAF document picker and reauthentication/confirmation; handoff only UUID, immutable category selection, format and SHA-256 digest (no plaintext report). Regenerate fresh selected analysis before opening output; reject stale or missing source, exact current report validation. Bounded 4 MiB output, reuse JSON/Markdown escaping, guard/cancellation, clear output byte array, warning about unencrypted destination and possible partial file on cancellation. No automatic transfer or special DPKS integration. RU/EN and 14 JVM methods. M123 exact CI 49567395170 SUCCESS and fast-forward to 5c6ed68. M124 CI pending; physical SAF/OEM QA pending.

## M125 — SEC-02 subtitle export and acceptance gaps

M125: SEC-02 transcript subtitle export SRT and WebVTT with exact millisecond timestamps, numbered SRT cues, WEBVTT header, UTF-8, current corrected text only, escaped markup and normalized line endings/blank lines; reject zero-length intervals and unsafe control characters before writing, preserve overlap/order without inventing timestamps, bounded streaming and cancellation. Reuse reauthentication and SAF confirmation with distinct MIME/extension; analysis exports remain TXT/MD/JSON only. RU/EN warning, 14 subtitle JVM methods and one analysis-format regression. Audit remaining first-release obligations in docs/ACCEPTANCE_GAPS_M125.md. M124 exact CI 49574887339 still running at branch creation; stacked on 4d84e75 pending integration. No permissions/dependencies; physical player/SAF QA pending.

## M126 — synchronized transcript playback

M126: UX-02 synchronized transcript playback. O(n) prefix maximum index built once per transcript; O(log n) position lookup, earliest still-active segment for overlaps, half-open time ranges and no highlight in gaps/zero-length cues. Highlight only current audio record; optional follow visible filtered rows, respect explicit search anchor. Explicit repeat of a valid current selected segment after player preparation, no artificial duration, guarded seek completion, pause/resume intent, timeout, completion handling, cancel on manual seek/focus loss/pause/lock/close; bounded polling 100ms during repeat/seek, 250ms playing, 500ms idle. RU/EN and 14 JVM methods. Polling/MediaPlayer seek is not sample-accurate; physical device verification pending. M124 exact CI 49574887339 SUCCESS and integrated at 4d84e75; M125 49580320058 running at branch creation. Stacked on b4cf205.

## M127 — audio bookmarks and PCM waveform

M127: UX-02 encrypted recording-bound audio bookmarks with exact UUID/hash, revision CAS, named create/edit/delete, explicit confirmation and seek. Bound 64 per recording/1024 total, strict codec, separate AAD, atomic storage, backup/deep restore, staging cleanup. On-demand real PCM16 RIFF/WAVE peak envelope (mono/stereo, <=64 MiB data, <=256 bins), bounded streaming/strict chunk validation, no plaintext file or cache, unsupported compressed formats explicitly unavailable. Tap envelope to seek; foreground/auth/call gates, independent cancellable job cleared on pause/lock/player close. RU/EN and 16 JVM methods. M125 exact CI 49580320058 SUCCESS integrated at b4cf205; M126 CI 49586060854 running at branch creation. Stacked on ca017f7. Physical QA and compressed waveform decoding pending.

## M128 — device-decoded waveform

M128: UX-02 waveform for device-supported compressed audio via existing authenticated MediaExtractor/MediaCodec raw PCM16 output; share decoder with ASR, preserve ASR mono/FIR path. Native channel peaks, timestamp bins, observed vs unobserved intervals, exact WAV fast path for eligible recordings, bounded 2h timeline/512 MiB decoded PCM/120s cooperative device decoding, reject invalid/changed format or time bounds, no plaintext file/cache, explicit codec/limit failure. 15 JVM methods for accumulator and policy; physical codec/seek/ASR regression acceptance pending. M126 exact CI 49586060854 and M127 49592042648 SUCCESS; fast-forward to 623e5f0. M128 CI pending.

## M129 — selected-range export

M129: UX-02/SEC-02 explicit selected-range export. Millisecond start/end input and current position shortcuts, exact recording identity, bounded PCM16 WAV lossless excerpt with source-frame boundaries rounded inward, strict shared RIFF parser, streaming 32KiB scratch, max 64 MiB excerpt. TXT/MD/JSON/SRT/VTT only wholly contained nonzero segments, original timecodes and current corrections, no boundary text disclosure, reject empty selection. Reauth SAF handoff retains recording identity, range, format and digest only; regenerate transcript digest before opening destination, verify current source and cancel/guard writes. 15 JVM methods. M128 CI 49597722734 running at branch creation; stacked on b39c6bd. Compressed audio excerpt export and physical QA pending.

## M130 — About and build-specific license inventory

M130: user-requested About dialog in settings (RU/EN): product description, developer dpsmpx, installed version/flavor, repository and source/license links, separate offline project and third-party notices. Build-specific resolved Maven runtime modules and declared POM licenses, explicit unverified fallback, bounded extraction of existing AAR/JAR license notices, Go actual imported module identities and original notices, conditional Tor and LLM QA details. APK verification checks packaged assets; no new dependencies/permissions. Native embedded third-party/license completeness audit still required before release. M128 exact CI 49597722734 SUCCESS integrated at b39c6bd; M129 49599921250 running at branch creation. Stacked on e57f589.

M130 additionally implements SEC-02 compressed audio excerpt export to PCM16 WAV using the existing authenticated raw decoder: two-pass bounded sample validation/hash and streaming output, exact inward frame bounds, reject gaps/overlap/format changes, 64 MiB result, 512 MiB traversed PCM, 2h timeline, 120s cooperative deadline per pass, early stop after complete range; no plaintext staging or full RAM buffer. Direct PCM16 WAV remains lossless. 14 JVM methods for decoded range and handoff. Physical codec/SAF acceptance remains pending.

## M131 — digital silence skipping and CI repair

M131: M129 exact CI 49599921250 SUCCESS integrated at e57f589. M130 CI 49605594418 failed before Gradle: carrier/build.sh mode accidentally changed 100755 to 100644; restore executable bit without weakening checks. Combined retry on existing M130 PR. UX-02 explicit digital-silence analysis: native PCM16 all-channel zero runs only, minimum 1500 ms with 250 ms margins and >=500 ms forward jump, no inference from ASR/peak bins or missing samples; direct WAV and supported decoded audio, gaps not counted as silence, strict bounds 2h/512 MiB/4096 intervals/120s cooperative deadline. Session-only index; skip opt-in, no repeat conflict, manual seek disables, clear on pause/lock/close/focus loss, guard seek callback landing. RU/EN and 14 JVM tests. MediaPlayer seek is not sample-accurate, noisy/quiet passages intentionally not skipped. Physical timing/codec and About/native license audit remain pending.

## M132 — license coverage and Gradle repair

M132: M130/M131 CI 49611862840 failed on Gradle Kotlin DSL java.util.Locale shadowed by Java extension; import Locale directly. Separate license audit found missed nested JAR notices, host-only Go graph and presence-only APK checks. Added nested notice extraction/dedup/coverage, Android arm/arm64 Go module notices, actual APK SHA-256-bound license audit artifact, 8 Python fixtures. Retry CI 49614568805 running at M133 start. No certification of complete native licenses; explicit review required.

## M133 — encrypted recording labels

M133: AI-01 manual recording titles/tags: exact recording UUID/hash and revision CAS, encrypted independent ledger/AAD/atomic writes, backup/deep restore/staging cleanup; optional session-only label index and filename/title/tag search, original names preserved, explicit removal confirmation, validated normalized duplicate tags, max 2048 entries/12 tags per entry, 256-byte title/64-byte tag; clear UI on pause/lock, no new permissions/dependencies. 14 JVM methods. Automatic title/tag suggestions are not yet implemented. Stacked on M132 repair 3dad8b9; CI pending.

## M134 — local recording label candidates

M132 full CI 49614568805 and M133 full CI 49614992742 SUCCESS; exact verified fast-forward to ea1a846. M134 adds explicit local title/tag suggestions from the current corrected transcript, bounded to 2000 segments and 200k characters; extractive word candidates only, simple RU/EN stop words, deterministic cross-segment frequency and normalized dedup, at most six tags. User sees the suggestion before explicitly replacing the editable draft; existing revision-checked save remains mandatory. Missing/insufficient transcript and read error are distinct, no automatic labels, no network or new dependencies/permissions. Authenticated writer-locked read, cancellation and session-only state; 14 JVM regression methods. CI and physical acceptance pending; this is lexical extraction, not semantic summarization. Native third-party license completeness remains an independent release gate.

## M135 — source-backed recording label candidates

M135: AI-01 source-backed recording label suggestions: exact original segment quote, index, millisecond timecodes and fingerprint for title and each selected tag; observed distinct-segment frequency and bounded scan coverage, omitted long quotes and truncation disclosed. Source playback rechecks current recording and current corrected transcript under authenticated writer lock; stale source invalidates preview. Explicit playback closes editor without saving, manual save/CAS unchanged. Session-only evidence, RU/EN, 12 additional JVM methods. M133 integration CI 49625087364 SUCCESS; M134 CI pending at branch creation. No new dependencies/permissions; physical acceptance pending.

## M136 — detailed chronological outline

M136: AI-01 distinct detailed chronological extractive outline (DETAIL, up to 24 representative original excerpts) alongside unchanged six-slot compact summary. Same bounded transcript scan; stable timeline buckets and lexical/explicit-cue scores, original full quote/timecode/fingerprint, duplicate normalized quotes omitted, single substantive Russian words eligible, no invented facts. New independent template preset/category with existing saved category selections unchanged, current-source playback, TXT/MD/JSON export, RU/EN sampling notice, 14 JVM methods. Maximum total analysis candidates 146, within existing 160-note export cap. M134 CI 49625285759 and M135 CI 49631959603 SUCCESS; exact fast-forward of integration branch to 34664f5. No new dependencies/permissions; CI and physical acceptance pending.

## M137 — открытые вопросы в русских расшифровках

AI-01. Конспект выделяет реплики, в которых собеседник прямо говорит о нерешённом вопросе. Для этого достаточно фразы в начале реплики, например «осталось уточнить дату». Категория `OPEN_QUESTION` отделена от `QUESTION` со знаком вопроса. Поиск выполняется локально по текущей расшифровке. Каждая цитата описывает момент разговора. Её актуальность после последующих ответов проверяет пользователь.

Встроенный шаблон договорённостей включает обе категории. Ранее сохранённые наборы категорий остаются прежними. До 12 разных цитат на запись и до одной такой цитаты на запись в конспекте контакта. При заполнении всех категорий в отчёте 158 результатов при лимите экспорта 160. Проверены TXT, Markdown и JSON, отказ при изменении источника, отмена и отзыв доступа. Добавлены 14 тестов и строки RU/EN.

База M136 `30b7d6e` прошла [CI 49644554061](https://github.com/dpsmpx/DP_Call/actions/runs/49644554061). Для M137 локально прошли 1610 тестов archive-core и отдельная компиляция двух диалогов Compose с ресурсами проекта. Полная сборка приложения, CI M137 и проверка на телефоне остаются открытыми.

## M138 — открытые вопросы в задачах

UX-04. Из цитаты M137 или из списка предложений пользователь открывает редактируемый черновик. Вопрос попадает в защищённый список только после сохранения. Фильтр по типу работает вместе с поиском, сортировкой и показом выполненных задач. Повторное сохранение вопроса для занятого интервала отклоняется. При подтверждении предложения с отпечатком требуется ровно одна актуальная реплика. После правок расшифровки можно проверить источник сохранённого вопроса. Правила срока, завершения, повтора и явного включения напоминаний остаются общими с остальными задачами.

Элементы управления архивом прокручиваются вместе с содержимым. Высота списков ограничена доступной областью под панелью приложения. Обновлены русский и английский интерфейсы. [Совместимость списка задач](TASKS_REUSE.md#m138--вопросы-из-конспекта) и [сценарии приёмки](ACCEPTANCE_GAPS_M125.md).

Локальные проверки M138 прошли для 1625 тестов archive-core и 142 тестов Standard Debug. Семь опциональных сетевых тестов не запускались. Добавлены 15 тестов ядра, включая перенос закрытого вопроса через резервную копию, и три теста интерфейса Robolectric. Собран Standard Debug APK с библиотекой mobile.aar для ARM и ARM64. Проверены подпись, целостность APK, манифест и строки RU/EN. Сборка Tor, GitHub CI и приёмка на телефоне для M138 не проводились.

## M139 — переход к источнику задачи

UX-04. В карточке задачи с отпечатком доступен переход к реплике в текущей расшифровке. Открытие, просмотр цитаты и запуск звука из такой карточки используют общую проверку. В рамках авторизованного сеанса приложение повторно читает задачу, находит запись по идентификатору и проверяет временные границы, текст и говорящего. При отсутствии единственного точного совпадения переход и запуск звука отменяются. Для старых задач без отпечатка сохранено ручное воспроизведение по времени.

Переход выполняется без запуска звука. После изменения расшифровки отметка источника снимается. Возврат через верхнюю панель или системную кнопку восстанавливает поиск, фильтры, сортировку и прокрутку. После блокировки состояние сбрасывается. Формат данных M138 сохраняется.

Локально прошли 1632 теста archive-core и 146 тестов Standard Debug. Семь сетевых тестов с внешними сервисами пропущены. Добавлены семь тестов ядра и четыре теста экрана архива в Robolectric на API 30. Проверены переход в длинной расшифровке, оба способа возврата, изменение цитаты, блокировка и старый формат задачи. Проверены RU/EN, объединённый манифест, подпись и целостность Standard Debug APK. Сборка Tor, GitHub CI и приёмка на телефоне остаются открытыми.

## M140 — единое приложение со встроенным Tor

По решениям 28 и Q11 из [ТЗ](CALL_ARCHIVE_TZ_DECISIONS.md) рабочая реализация Tor, мосты и служба перешли в основной код. Старые варианты Standard и Tor удалены. Телефония, P2P, комнаты, архив и задачи используют один APK. Сохранены идентификаторы приложения, механизм подписи и ключи настроек. При новой установке Tor выключен. При обновлении явный выбор пользователя имеет приоритет. Если выбор не записан и остался прежний приватный файл конфигурации Tor, сигнализация через Tor сохраняется. [Настройка и ограничения](USER_GUIDE_NETWORK.md#встроенный-tor).

Комнаты и мосты используют общую библиотеку Go. На один запуск CI приходится один APK. Настроены отдельные ручные цели QA. Для новых выпусков оставлено имя `DP_Call.apk`. Скрипты проверяют единственный файл, подпись, пакет, внутреннюю службу Tor, обе ARM-архитектуры, мосты, лицензии и исходники. Проверка покрытия лицензий требует дальнейшей ручной оценки.

Локально собран один debug APK. Прошли 1632 теста ядра, 150 тестов Android, 173 проверки Python и тесты Go с детектором гонок. Пропущены семь сетевых тестов. Android Lint сообщил о 62 предупреждениях без ошибок. У APK проверены контрольная сумма, подпись, содержимое и манифест. Проверены сценарии чистой установки, явного выбора и переноса прежнего режима Tor в Robolectric. GitHub CI, релизная подпись и проверка на реальных телефонах и в сети Tor не проводились.

## M141 — возможные темы в статистике общения

UX-04. По запросу пользователя DP Call проверяет расшифровки событий из того же периода и с теми же фильтрами, что и счётчики статистики. Для системных звонков используется явная привязка. Для P2P принадлежность дорожки проверяется по общей истории до применения фильтра контакта. Неоднозначные связи пропускаются. Для каждого слова событие засчитывается один раз независимо от числа файлов и дорожек.

Анализ использует правила локальных подсказок тегов. На запись приходится до шести слов, повторившихся в разных репликах. Учитываются до 16 записей от самых новых событий, до 2 000 реплик и 200 000 символов на запись. Реплики длиннее 4 096 символов пропускаются. До десяти слов упорядочены по числу событий, при равенстве — по нормализованному слову. Для проверки доступна точная цитата из наиболее свежего события с этим словом. Отдельно показаны охват, пропуски и ошибки чтения. Определение смысла беседы и оценка собеседника в этот алгоритм не входят.

Результат живёт только в диалоге. Поиск не запускает распознавание, воспроизведение или сетевые запросы. [Инструкция](USER_GUIDE_CALLS.md#как-посмотреть-возможные-темы-разговоров) и [проверки на телефонах](ACCEPTANCE_GAPS_M125.md).

Локально прошли 1 642 теста ядра и 154 теста приложения, в том числе 10 новых тестов ядра и четыре сценария Robolectric на API 30. Семь сетевых тестов пропущены. Android Lint сообщил о 62 предупреждениях без ошибок. Проверены RU/EN, манифест, контрольная сумма, подпись, состав единого debug APK со встроенным Tor и архив нативных исходников. Ручная проверка лицензий остаётся открытой. GitHub CI, испытания в сети Tor и приёмка на телефонах для M141 не проводились.

## M142 — сохранённые запросы к расшифровкам

[Сверка требований, реализации и проверок](REQUIREMENTS_M142.md) охватывает ядро и приложение на базе M141. Для SRC-02 добавлено сохранение параметров поиска по команде пользователя. Используются та же форма и индекс M119. Фильтры включают точную фразу, имя записи и метку собеседника. Применение сбрасывает предыдущую выдачу. Новый поиск по текущим расшифровкам запускается вручную.

Список ограничен 32 разными наборами параметров. Удаление подтверждается по идентификатору и содержимому. Повторно сохранённая запись получает новый идентификатор. Повреждение списка блокирует запись в него, обычный поиск остаётся доступен. Данные хранятся в отдельном зашифрованном файле с атомарной заменой и проверкой при восстановлении. Старые копии без списка поддерживаются. Для копий с файлом списка нужна M142 или новее. [Как сохранить запрос](USER_GUIDE_CALLS.md#как-сохранить-запрос-к-расшифровкам).

Векторный индекс и гибридное ранжирование SRC-02 остаются отдельными задачами. Следующий кандидат по SRC-01 — явный режим поиска по началу слова.

Локально прошли 1 652 теста ядра и 159 тестов приложения, включая 10 новых тестов ядра и пять сценариев Robolectric API 30. Семь сетевых тестов пропущены. Android Lint сообщил о 62 предупреждениях без ошибок. Проверены RU/EN, объединённый манифест, контрольная сумма, подпись, содержимое единого debug APK с Tor и архив нативных исходников. Сохраняется необходимость ручной проверки лицензий. GitHub CI, испытания в сети Tor, релизная подпись и приёмка на телефонах не проводились.

## M143 — поиск по началу слова

SRC-01. База M142 `2a73103`. Перед изменениями проверены 96 веток GitHub и 95 вершин PR. Ветки включены в историю базы либо содержат те же деревья файлов, что и коммиты `a9c71c0` и `94eded8` для двух старых PR. Поиск по началу слова в телефонной книге сохранён. В индексе расшифровок вспомогательная таблица префиксов M142 служила только для сопоставления точных фраз из целых слов.

В [поиске по расшифровкам](USER_GUIDE_CALLS.md#как-искать-по-началу-слова) новый режим пользователь выбирает явно. Сначала применяется прежнее ранжирование целых слов. Если остались свободные места, индекс дополняет выдачу репликами, где каждое начало слова совпало с началом хотя бы одного слова. Для вложенных начал «до дог» достаточно «договор». Порядок в каждой группе соответствует порядку индекса. Фильтры по записи и метке собеседника действуют на обе части выдачи. Переход к реплике и повторный поиск при возврате используют прежнюю проверку актуальности.

Дополнительный проход читает словарь текущего сеанса и списки номеров реплик. Временный массив совпадений требует четыре байта на реплику. Лимит в 32 разных слова сохранён. Авторизация и отмена проверяются во время обхода. Режим и параметры входят в зашифрованные сохранённые запросы. Формат v2 используется только при наличии хотя бы одного запроса по началу слова. Без таких запросов записывается совместимый с M142 формат v1. Предыдущие копии восстанавливаются в M143, для копии со списком v2 нужна M143 или новее.

Команда `./gradlew :archive-core:benchmarkTranscriptPrefixes` измеряет шесть запросов на уже построенном индексе из 20 000 синтетических звонков по десять реплик. На каждый запрос приходится десять прогревочных и 40 измеряемых запусков с проверкой числа результатов. Замер JVM не включает построение индекса, ввод-вывод и интерфейс. Порог p95 на базовом телефоне проверяется отдельно.

В отдельном запуске команды на JVM 17 p95 по шести запросам составил от 17,61 до 32,28 мс. В предварительном замере на том же синтетическом наборе во время компиляции диапазон составил 54,30–65,58 мс. Измерения характеризуют конкретное окружение разработки.

Локально прошли 1 661 тест ядра и 162 теста приложения, включая девять новых тестов ядра и три сценария Robolectric на API 30. Семь сетевых тестов пропущены. Android Lint в автономном режиме сообщил о 48 предупреждениях без ошибок. Проверены ресурсы RU/EN, объединённый манифест, контрольная сумма, подпись, содержимое единого debug APK с Tor и архив нативных исходников. Ручной аудит лицензий остаётся открытым. GitHub CI, испытания в сети Tor, релизная подпись и проверка на телефонах для M143 не проводились.

## M144 — системная SIM-звонилка в едином APK

Сборки release и debug используют общий манифест звонилки. Исходящий звонок открывает управление вызовом и выбор SIM через Telecom. Сохраняются подтверждение роли и ручной выбор другой звонилки до её назначения. [Инструкция и план проверки на телефоне](PRIMARY_DIALER.md).

## M145 — настраиваемый поиск по расшифровкам с опечатками

SRC-01. База `7ba1e3c` включает SIM-звонилку M144. [Инструкция](USER_GUIDE_CALLS.md#как-найти-слово-с-опечаткой). Порог в одну или две правки применяется к каждому слову. Предыдущие режимы не меняют ранжирование. После точных результатов выдача группируется по максимальному числу правок среди слов запроса. Для слов из 4–5 букв предел равен одной правке. Числа, смешанные токены и слова запроса вне диапазона 4–48 букв сопоставляются точно после нормализации.

Обход словаря выполняется при наличии свободных мест. Для каждого слова список реплик читается не более одного раза за дополнительный проход. Временные маски требуют 4 или 8 байт на реплику. При лимите в 500 000 реплик это до 4 000 000 байт помимо индекса и результатов. Во время обхода проверяются доступ к архиву и отмена. Файл сохранённых запросов получает формат v3 только при явном сохранении поиска с правками. Когда таких записей нет, используется совместимый формат v1 или v2.

В локальном прогоне прошли 1 675 тестов ядра и 179 тестов приложения. Семь сетевых тестов требуют DPCALL_LIVE_RELAYS=1 и пропущены. Android Lint завершился без ошибок, с 48 предупреждениями. Сравнение с полным расчётом расстояния Левенштейна охватило 65 025 пар строк на каждом пороге. Проверены сохранение и восстановление копии, фильтры, отмена, отзыв доступа и переключение режимов в Robolectric.

Команда `./gradlew :archive-core:benchmarkTranscriptFuzzy` на JVM 17 проверяет шесть запросов к готовому индексу из 20 000 синтетических разговоров по десять реплик. После десяти прогревов на каждый запрос выполнено 40 измерений. Для шести запросов p50 составил 45,56–66,08 мс, p95 составил 75,73–111,74 мс. Время чтения, расшифровки файлов и построения индекса не входит в замер. Приёмка на Android-устройстве остаётся открытой.

## M146 — подсветка совпадений в расшифровках

SRC-01. База M145 `85c04f9`. [Руководство](USER_GUIDE_CALLS.md#как-увидеть-совпадения-в-расшифровке). Результат и выбранная исходная реплика показывают совпадения на цветном фоне с подчёркиванием. Подсветка использует нормализацию и разбиение на слова из индекса, общий алгоритм поиска фразы и прежние правила допуска опечаток. При нескольких подходящих префиксах выделяется самый длинный. Для фразы учитываются повторы и пересечения. Позиции относятся к исходной строке, в том числе когда после приведения регистра меняется её длина.

Для отображаемых строк приложение вычисляет диапазоны в фоновом потоке. На одну реплику приходится до 256 выделений. При смене запроса, текста или закрытии экрана прежние диапазоны удаляются из интерфейса. В индекс, защищённый архив, резервные копии и состояние Android они не записываются. Модель результатов, ранжирование, переход по точной реплике и контроль доступа сохранены.

Локально прошли 1 685 тестов ядра и 182 теста приложения, включая 10 новых тестов ядра и три сценария Robolectric на API 30. Семь сетевых тестов пропущены. Android Lint завершился без ошибок, с 48 предупреждениями. На телефоне ещё нужно проверить читаемость, TalkBack, прерывание звонком и длинные реплики.

## M147 — фрагменты длинных реплик в результатах поиска

SRC-01. База M146 `91c6ba3`. [Руководство](USER_GUIDE_CALLS.md#как-прочитать-длинную-реплику). Реплики длиной до 280 единиц UTF-16 включительно видны целиком. Для более длинных реплик отображаются до трёх фрагментов в исходном порядке. Близкие совпадения попадают в один фрагмент. Диапазоны подсветки M146 переносятся в видимую часть текста, многоточия остаются без выделения. В окне полного текста используются исходные диапазоны.

Фрагменты вычисляются в фоновом потоке и остаются в памяти экрана. При возврате к частично видимой длинной карточке её фрагмент готовится до измерения списка, чтобы сохранить смещение прокрутки. Переход к источнику проверяет полную реплику, включая скрытые части. Блокировка архива закрывает окно и очищает выдачу. Форматы данных, поиск и ранжирование не изменились.

Локально прошли 1 694 теста ядра и 186 тестов приложения. Добавлены девять тестов ядра и четыре сценария Robolectric на API 30. Семь сетевых тестов пропущены. Android Lint завершился без ошибок с прежними 48 предупреждениями. Ресурсы RU/EN проверены. На телефоне остаётся проверить прокрутку, крупный шрифт, TalkBack и входящий звонок при открытом окне.

## M148 — сортировка результатов поиска по расшифровкам

SRC-01. База M147 `4b56bf2`. [Руководство](USER_GUIDE_CALLS.md#как-отсортировать-результаты-поиска). По умолчанию сохраняется ранжирование по релевантности. Для двух вариантов сортировки по дате используется время изменения файла, при его отсутствии — время импорта. В каждой карточке подписан источник даты. При равных датах записи упорядочены по идентификатору, внутри записи реплики идут от начала к концу.

Индекс сессии хранит одну дату на запись с репликами. При сортировке по дате отбор учитывает все подходящие реплики до ограничения выдачи. Очередь с приоритетом хранит до 50 индексов строк для интерфейса и до 200 при максимальном лимите ядра. Поиск по префиксам и с опечатками обходит совпадения с учётом точных вхождений даже при заполненной выдаче. Результаты, даты записей и позиция списка не входят в сохранённый запрос.

Явное сохранение запроса с сортировкой по дате включает формат v4 зашифрованного списка. Для восстановления его резервной копии нужна M148 или новее. Запросы форматов v1–v3 открываются с сортировкой по релевантности. При удалении последнего запроса с сортировкой по дате список снова записывается в минимальном совместимом формате.

Локально прошли 1 701 тест ядра и 188 тестов приложения, включая семь новых тестов ядра и два новых сценария Robolectric на API 30. Семь сетевых тестов пропущены. Android Lint завершился без ошибок с прежними 48 предупреждениями. Ресурсы RU/EN проверены. Отдельно на JVM проверены 30 сочетаний направления сортировки, режима поиска и лимита на 50 000 синтетических записей по 10 реплик. Время отклика и расход памяти на телефоне ещё предстоит измерить.

## M149 — поиск по расшифровкам за выбранный период

SRC-01. База M148 `bdbe26f`. [Руководство](USER_GUIDE_CALLS.md#как-найти-реплики-за-выбранный-период). Можно задать одну границу периода, обе границы или один день. «Сегодня» и «Последние 7 дней» заполняют поля конкретными датами. Черновик хранится в памяти окна. «Применить» меняет параметры, после чего пользователь запускает поиск кнопкой «Найти».

В начале поиска календарные даты преобразуются в границы по местному часовому поясу. Конец периода определяется началом следующего дня. Ядро проверяет время изменения файла или, если его нет, время импорта по данным индекса M148. Фильтр применяется до ограничения выдачи при любом режиме поиска и сортировки.

При явном сохранении запроса с периодом зашифрованный список получает формат v5. Оба поля хранят календарные даты без привязки к часовому поясу. Старые запросы открываются без ограничения по датам. Если удалить последний запрос с периодом, список вновь записывается в минимальном совместимом формате v1–v4.

Локально прошли 1 711 тестов ядра и 192 теста приложения, включая десять новых тестов ядра и четыре сценария Robolectric на API 30. Семь сетевых тестов пропущены. Android Lint завершился без ошибок с прежними 48 предупреждениями. Ресурсы RU/EN проверены. Отдельно на JVM проверены 180 сочетаний периода, режима поиска, порядка и лимита на 50 000 синтетических записей по 10 реплик. Проверки на телефоне остаются открытыми.

## M150 — фильтр по названиям и тегам в поиске по расшифровкам

SRC-01. База M149 `c1097eb`. [Руководство](USER_GUIDE_CALLS.md#как-искать-по-названию-и-тегам-записи). По умолчанию действует фильтр имени файла. При включении расширенного поиска к нему добавляется проверка из списка записей M133. Она ищет подстроку в названии, имени файла или отдельном теге с нормализацией NFKC и без учёта регистра. Прежние совпадения имени файла по нескольким словам в произвольном порядке и с заменой «ё» на «е» сохраняются.

При непустом фильтре и включённом переключателе каждый новый поиск читает зашифрованные названия и теги. Проверяются идентификатор записи и хеш аудио. Отбор записей выполняется до ранжирования и ограничения выдачи. Индекс расшифровок не хранит названия и теги. В выдачу передаются только данные найденных записей. При блокировке, смене фильтра и переходе к источнику они удаляются вместе с результатами. Ошибка чтения списка прерывает расширенный поиск. Обычный поиск остаётся доступен.

Сохранение запроса с включённым переключателем переводит список запросов в формат v6. К параметрам запроса добавляется только флаг. В запросах v1–v5 по умолчанию действует фильтр имени файла. После удаления последнего запроса с новым флагом список вновь записывается в минимальном совместимом формате.

Локально прошли 1 719 тестов ядра и 195 тестов приложения, включая восемь новых тестов ядра и три сценария Robolectric на API 30. Семь сетевых тестов пропущены. Android Lint завершился без ошибок с прежними 48 предупреждениями. Ресурсы RU/EN проверены. Отдельно на JVM проверены 90 сочетаний фильтра, режима поиска, сортировки и лимита на 100 зашифрованных синтетических записях по 5 000 реплик. Проверки на телефоне остаются открытыми.

## M151 — фильтр по источнику записи в поиске по расшифровкам

SRC-01. База M150 `a87ff8d`. [Руководство](USER_GUIDE_CALLS.md#как-выбрать-источник-записи). По умолчанию поиск охватывает все записи. Для обеих дорожек P2P проверяется отметка о происхождении в архиве. Для остальных записей можно выбрать наличие или отсутствие подтверждённой привязки к системному вызову. Имя файла, номер и время звонка не определяют источник.

При каждом поиске с фильтром по привязкам приложение проверяет связи с записями и вызовами в архиве, даже если индекс расшифровок уже построен. Ошибка чтения связей или необходимого для проверки журнала прерывает такой поиск. Поиск по всем записям и по P2P остаётся доступен. Отбор по источнику и названию выполняется до ранжирования и ограничения выдачи.

Формат v7 добавляет к параметрам запроса один байт с кодом источника. Привязки в запрос не копируются. Список записывается в v7, только если хотя бы в одном запросе выбран конкретный источник. Для v1–v6 действует «Все записи». При удалении последнего запроса с фильтром источника список вновь записывается в минимальном совместимом формате.

Локально прошли 1 727 тестов ядра и 198 тестов приложения, включая восемь новых тестов ядра и три новых сценария Robolectric на API 30. Семь сетевых тестов пропущены. Android Lint завершился без ошибок с прежними 48 предупреждениями. Ресурсы RU/EN проверены. Отдельно на JVM проверены 90 сочетаний фильтра по привязкам, режима поиска, сортировки и лимита на 100 зашифрованных синтетических записях по 5 000 реплик. Проверки на телефоне остаются открытыми.

## M152 — локальные нейросети в единой сборке DP Call

База M151 `2fecb7f`. По решению владельца расширение поиска приостановлено. [Установка и первый вопрос](USER_GUIDE_CALLS.md#локальные-нейросети-на-телефоне). Из настроек и архива доступны Qwen3 0.6B Q4_K_M и Q8_0. Загрузка начинается после подтверждения. Поддерживаются частичная загрузка, проверка, удаление и прежний импорт точного GGUF. Файлы моделей хранятся отдельно от архива и не входят в APK.

В едином APK с Tor и системной звонилкой используется имеющийся CPU-движок llama.cpp. Минимальный API приложения остаётся 26. Нейросеть доступна в 64-разрядном процессе на ARM64 с API 30+. Перед запуском проверяются доступная память и состояние архива. Отдельная неэкспортированная служба в изолированном процессе получает дескриптор только на чтение и ограниченный запрос. Служба проверяет размер, заголовок и SHA-256 именно открытого файла до вызова JNI. В процессе модели не стартуют диагностика, сигнализация и службы звонков.

Сценарий «Вопрос к разговору» использует существующие механизмы отбора и проверки источников. В запрос помещаются вопрос и до шести исходных цитат одной расшифровки. Общий предел составляет 1 800 байт и 512 токенов. Имена файлов, идентификаторы записей и аудио не передаются. Модель может выбрать до четырёх номеров или вернуть UNKNOWN. Приложение отбрасывает свободный текст и незавершённые ответы, перепроверяет исходные реплики и применяет дополнительные проверки явных фактов. Вывод ограничен цитатами со ссылкой на аудио. Возможны ошибки отбора. Отмена, потеря доступа к архиву и начало звонка прекращают обработку. Предельное время ожидания составляет три минуты.

На стенде Linux обе модели с проверенными SHA-256 получили один и тот же синтетический вопрос «Сколько стоит доставка?» и две реплики, сформированные кодом архива. Обе вернули [1]. Проверка источников пропустила реплику «Доставка стоит 500 рублей.». Этот пример проверяет совместимость форматов. Для оценки качества и скорости на телефонах нужны отдельные испытания.

Локально прошли 208 тестов приложения, в том числе 10 новых тестов обработки ответа, выбора источников, интерфейса и адресов загрузки. Семь сетевых тестов пропущены. Gradle использовал актуальный результат 1 727 тестов ядра. Android Lint завершился без ошибок с прежними 48 предупреждениями. Ресурсы RU/EN проверены. В единственном локальном debug APK для ARM64 проверены подпись, манифест системной звонилки и изоляция службы, наличие Tor, Vosk и llama.cpp, совпадение SHA-256 нативной библиотеки с собранным файлом и отсутствие весов GGUF. Физические устройства, приватные данные и сборка для публикации в этой проверке не использовались.

## План развития качества звука

[Требования и сценарии проверки](CALL_ARCHIVE_TZ_DECISIONS.md#18-качество-звука-и-улучшение-голоса) · [Задачи](../TODO.md#качество-звука-и-улучшение-голоса)

1. **Интернет-звонки.** Измерить качество текущей обработки WebRTC в обе стороны. Сравнить локальные фильтры во время речи. Включить лёгкий режим по умолчанию в едином APK. Дать отдельно настраивать подавление шума и улучшение голоса.
2. **Проверка в разговоре.** Дать выбрать мощную конфигурацию и испытать её в звонке. После первого разговора предложить оценку и смену режима прямо на экране завершения вызова. Проверить, что следующий звонок использует выбранный режим.
3. **Восстановление голоса.** Оценить подавление реверберации, разборчивость и сохранность тембра при шуме и потерях. Отдельно испытать более тяжёлую обработку копий записей.
4. **Позднее — SIM-AUDIO.** Исследовать реальные возможности Android и производителей по изменению сотового звука в обе стороны. По результатам составить таблицу совместимости и определить доступные режимы для каждой платформы.

### M153. Настройки звука интернет-звонков

В едином приложении добавлены [режимы звука](USER_GUIDE_CALLS.md#звук-интернет-звонков) и необязательная оценка после первого разговора с каждой конфигурацией. Лёгкий режим сохраняет штатное шумоподавление WebRTC на микрофоне и приглушение входящих пауз до −20 дБ. Усиленный режим приглушает паузы до −30 дБ в обоих направлениях и плавно выравнивает громкость с ограничением пиков. Это параметры фильтров. Субъективное качество, влияние на задержку и совместимость устройств ещё предстоит измерить.

Сравнение нейросетей, восстановление речи и исследование SIM-AUDIO остаются отдельными этапами.

### M154. Проба голоса перед звонком

В настройках доступно [сравнение на одной фразе](USER_GUIDE_CALLS.md#проба-голоса). Четыре секунды моно PCM16 при 16 кГц хранятся в оперативной памяти. Для каждого воспроизведения приложение обрабатывает отдельную копию кадрами по 10 мс через CallSoundProcessor. Смена настроек сохраняет исходную пробу до закрытия диалога. У пробы собственное состояние фильтров, она не меняет режим звонка и не запускает опрос.

Сравниваются только локальные эффекты M153. Для оценки встроенной обработки WebRTC, передачи через сеть и аппаратных эффектов нужны испытания на двух устройствах.

### M155. Сравнение локальных шумоподавителей

[Стенд и результаты](VOICE_BENCHMARK_M155.md) охватывают 54 сочетания голосов, фона и обработки. Первым кандидатом для испытаний на Android выбран RNNoise без дополнительного штатного шумоподавления. При последовательном включении двух фильтров снизилась расчётная разборчивость относительно отдельного RNNoise. DeepFilterNet3 показал наибольший медианный прирост STOI в шуме, но резко ослабил короткий фрагмент чистой русской речи. Перед выбором движка остаются проверки условий распространения весов и испытания на телефонах. Состав единого приложения не менялся.

### M156. Локальная проба RNNoise в едином APK

[Установка и прослушивание](USER_GUIDE_CALLS.md#проба-с-rnnoise) доступны в настройках звука. Приложение обрабатывает копию пробы на устройстве без добавления WebRTC NS и фильтров M153. Время под кнопкой включает проверку весов и обработку всех четырёх секунд. По нему нельзя судить о задержке в разговоре. Интернет-звонки, системная телефония и значения по умолчанию остались прежними.

В APK входят движок для ARM64 и ARMv7 и лицензионные уведомления. Отдельное разрешение на распространение весов 0b50c45 в составе приложения пока не подтверждено. Пользователь сам выбирает прямую загрузку с сайта Xiph или импорт. [Сборка и проверка JNI](../native/rnnoise/README.md) включают сверку с эталонной моделью Xiph.

На Linux через тот же JNI проверены четырёхсекундные отрезки синтетической русской фразы M155. Соединены интервалы 0,5–2,3 с и 2,9–5,1 с. Для каждого входа получены восемь побитно одинаковых результатов.

| Условия | STOI до | STOI после |
|---|---:|---:|
| Тишина | 1,000 | 0,995 |
| Гул | 0,877 | 0,907 |
| Шум со всплесками | 0,838 | 0,897 |

STOI оценивает разборчивость относительно чистой фразы. Сохранность отдельных слов нужно проверять на слух. На физических телефонах ещё предстоит проверить обе архитектуры, время обработки, остановку при звонке и качество речи. Для работы в реальном времени потребуется отдельная проверка задержки, нагрева, расхода батареи и взаимодействия с шумоподавлением WebRTC.

### M157. Скачивание и продолжение загрузки моделей

В M156 русский ZIP Vosk с Hugging Face перенаправлялся на us.aws.cdn.hf.co. Загрузчик отклонял этот адрес для Vosk. Теперь он принимает HTTPS-адреса поддоменов cdn.hf.co с теми же ограничениями порта и учётных данных, что и для Qwen. Для модели различения голосов в подтверждении указаны alphacephei.com и 13,9 МБ.

[Докачка в приложении](USER_GUIDE_CALLS.md#как-продолжить-загрузку) доступна для обеих моделей Vosk, Qwen3 Q4, Q8 и RNNoise. Загрузка запускается вручную. После перерыва приложение проверяет смещение и полный размер файла. Установка разрешена только после проверки SHA-256. Незавершённый импорт из файла хранится отдельно от сетевой загрузки. Место на Android проверяется для каталога приложения с учётом уже скачанной части и запаса.

[Сетевая проверка](ASR_VOSK.md#m157-проверка-загрузки-и-докачки) прошла для всех пяти файлов. В каждом случае после остановки сервер вернул HTTP 206 и итоговый хеш совпал. В Robolectric на API 30 проверены подтверждение загрузки русской модели, отмена, продолжение и статус проверенного файла. На физических телефонах остаются проверки смены сети и прерываний Android.

### M158. Звонилка и чтение расшифровок

Общий экран входящего вызова и разговоров, полноэкранный набор SIM и [настройка показа поверх приложений](USER_GUIDE_CALLS.md#входящий-звонок) входят в единый APK. Для заблокированного телефона используется полноэкранное уведомление Android. Для разблокированного экрана доступно отдельное разрешение. [Проверка на физических телефонах](PRIMARY_DIALER.md#полноэкранный-вызов) остаётся открытой.

[Чтение сохранённого текста](USER_GUIDE_CALLS.md#как-прочитать-расшифровку) открывается из карточки записи. Повторное распознавание, исправления, анализ и экспорт доступны отдельно. Обработка очереди и защита архива сохранены.

### M159. Потоковое шумоподавление интернет-звонков

[RNNoise в интернет-звонке](USER_GUIDE_CALLS.md#rnnoise-в-интернет-звонке) использует локальную модель M156. Сохранены прежние 36 комбинаций и их оценки. Добавлены 28 комбинаций с RNNoise, включая «Сбалансированный» и «Максимальный». По умолчанию работает «Лёгкий». Веса загружаются отдельно. Обработка SIM и исходные записи архива не менялись.

[Стенд Kotlin и JNI](../scripts/voice-benchmark/README.md#потоковый-режим-m159) на Linux x86-64 воспроизводит синтетическую русскую фразу с тремя вариантами фона. Показатель разборчивости STOI для 16 кГц изменился с 0,8767 до 0,9065 при гуле, с 0,8375 до 0,8975 при резких звуках и с 1,0000 до 0,9952 в тишине. Измеренный сдвиг сигнала составил 21,25 мс при 16 кГц, 20,625 мс при 32 кГц и 20 мс при 48 кГц. Это задержка самого фильтра. Измерения сквозной задержки, разборчивости и нагрузки на двух телефонах остаются открытыми.

### M160. Проверка и обработка звука SIM

В [настройках разговора](USER_GUIDE_CALLS.md#звук-sim) доступны системный режим и поддерживаемые прошивкой параметры. Для Qualcomm Host PCM добавлена экспериментальная обработка двух направлений, включая модель RNNoise из M156. По умолчанию root выключен. Проверка с root и запуск фильтра требуют отдельных подтверждений. Оценки SIM и интернет-звонков разделены. [Поддержка на физических устройствах](SIM_AUDIO.md#проверки-и-матрица-устройств) ещё не подтверждена.

### M161. Потоковая волна в архиве

[Волна в плеере](USER_GUIDE_CALLS.md#волна-в-плеере-архива) заменяет построение графика всей записи из M127 и M128. Один снимок из 256 байт с интервалом от 80 мс, 48 последних пиков в памяти. Используется только положительный идентификатор аудиосеанса плеера. После трёх последовательных чтений или отрисовок дольше 8 мс визуализация отключается. Порог учитывает прошедшее время, включая ожидание ответа от системы. Энергопотребление и работу аудиоэффекта на конкретной прошивке нужно проверять отдельно.

### M162. Волна в разговоре и автоматический режим звука

[Волна во время разговора](USER_GUIDE_CALLS.md#волна-во-время-разговора) работает с обработанным сигналом WebRTC и доступными направлениями активного Host PCM. Один график запрашивает один пик за 80 мс. Очереди кадров и файлов нет. При трёх последовательных расчётах дольше 1 мс, трёх отрисовках дольше 8 мс или отсутствии кадров в течение 12 интервалов график отключается. Режим звука от этого не меняется.

Общий компонент плеера и экранов звонка отписывается при паузе Activity, потере фокуса, выходе из видимой области и выключении дисплея. При возврате шкала заполняется с нуля. На стенде Linux x86-64 с JDK 17 медиана времени CPU для пика из 480 отсчётов составила около 1,4 мкс. Без подписчика проверка занимала около 6 нс. Это измерение кода аудиопотока без экрана и драйвера телефона.

Для [звука интернет-звонков](USER_GUIDE_CALLS.md#звук-интернет-звонков) добавлен профиль «Автоматический». Его код 64 хранится отдельно от прежних 64 профилей. До подготовки RNNoise используется «Лёгкий». При доступной модели включается «Сбалансированный». При энергосбережении или нагреве от уровня MODERATE на Android 10 и новее автоматический режим переходит на «Лёгкий». Ручные профили сохраняют прежний порог SEVERE. Новая попытка возможна при выборе профиля или в следующем звонке. Опрос о нейросети не показывается после отказа от обработки.

### M163. Отбор договорённостей с проверкой по записи

В [локальном конспекте](USER_GUIDE_CALLS.md#как-проверить-договорённости-с-qwen) можно явно запустить Qwen3 0.6B для выбранных категорий решений и обещаний. Исходный конспект остаётся доступен, экспорт не меняется. На экране видны только подлинные реплики расшифровки в порядке разговора. Выбор модели не подтверждает, что договорённость действует.

Приложение берёт по одной цитате на реплику. Среди уже найденных конспектом решений и обещаний приоритет получают поздние реплики. Отдельная проверка отсекает однословные ответы, некоторые отрицания, отмены и вопросы. Из 12 последних кандидатов в запрос помещаются до шести полных цитат. Действует общий предел 1800 байт на запрос. Модель может выбрать до четырёх номеров или отказаться. При изменении конспекта во время обработки результат отбрасывается. Перед воспроизведением приложение ещё раз проверяет запись и точное соответствие исходной реплики.

#### Проверка Q4 и Q8 на Linux x86-64

Использованы [веса и сборка llama.cpp](LOCAL_LLM_REFERENCE.md) из проекта. На одних и тех же искусственных диалогах проверены запросы с форматом LocalEvidenceSelection и фиксированным вопросом из LocalAgreements.kt. Для двух реплик номер 1 соответствует более поздней. В [LocalConversationTest](../app/src/test/java/com/dpsmpx/dpcall/archive/ui/LocalConversationTest.kt) зафиксированы исходные фразы, порядок кандидатов и проверка полученных номеров без загрузки модели.

| Сценарий | Q4 | Q8 |
|---|---|---|
| Доставка шкафа и неуточнённый этаж | Доставка во вторник | Доставка во вторник |
| Несогласованная цена и проверка документов | Проверка в четверг | Проверка в четверг |
| Смета и обратный звонок | Только звонок | Обе реплики |
| Перенос встречи с 12 на 14 часов | Перенос на 14 часов | Перенос на 14 часов |
| Отрицание, просьба и условное обещание | Нет запуска | Нет запуска |
| Одно слово «Договорились» до дополнительной проверки | Выбрано | Выбрано |

Последний случай теперь исключается до запуска модели. Набор примеров мал. Он показывает возможный пропуск одного из обещаний и не даёт оценки точности на реальных разговорах. На телефонах остаются открытыми проверки качества, скорости, доступности и отмены при звонке.

### M164. Сравнение звука в архиве

В [плеере](USER_GUIDE_CALLS.md#как-сравнить-звук-записи) можно по запросу сравнить один фрагмент без фильтра и с лёгким, усиленным или нейросетевым шумоподавлением. Выравнивание громкости применяется только к отфильтрованным вариантам. Модель RNNoise общая с пробой голоса и звонками. Сравнение не меняет настройки звонков, исходную запись, экспорт или входные данные распознавания.

Для прямого чтения PCM16 WAV приложение использует смещение в данных. Для других поддерживаемых форматов Android запрашивает перемотку к предыдущей точке синхронизации, отбрасывает предшествующие отсчёты и прекращает декодирование после выбранного фрагмента. Защитные проверки отклоняют скачки вперёд на шкале времени, смену формата и начало декодирования более чем за две секунды до выбранной позиции. Между операциями проверяются полномочия, отмена и восьмисекундный предел подготовки. Отдельный системный вызов кодека может занимать больше времени.

Общая проба содержит до 64 000 моноотсчётов PCM16 при 16 кГц. Для короткой записи только рабочий буфер RNNoise дополняется нулями до размера входа JNI. Проигрывается фактическая длина фрагмента. При прерывании приложение останавливает воспроизведение и очищает временные буферы. Проверка системных кодеков, прерываний и качества речи на реальных телефонах остаётся открытой.

### M165. Потоковая обработка записей

В [плеере и ручной расшифровке](USER_GUIDE_CALLS.md#как-улучшить-звук-всей-записи) шумоподавление включается раздельно. Плеер также поддерживает выравнивание громкости. Каждый запуск получает собственное состояние фильтра. Выбор не переносится в настройки звонков, сравнение фрагментов, экспорт или автоматическую очередь.

Для обработанного звука Android декодирует защищённый источник в моно PCM16 с частотой 16 кГц. Фильтр работает по 10 мс, не создавая открытый файл. Для RNNoise пропускаются первые 340 отсчётов задержки и обрабатывается хвост с нулевым дополнением до исходной длины. При перемотке декодер запрашивает предыдущую точку синхронизации и пропускает отсчёты до выбранного момента. Позиция зависит от реально проигранных кадров AudioTrack. Пауза, блокировка, потеря фокуса или начало звонка останавливают обработку.

При ручном запуске Vosk получает сигнал после выбранного фильтра и необязательного адаптивного усиления. Статистика сигнала измеряется до усиления. Ограничение времени на кадр RNNoise действует во время звонка и воспроизведения. При расшифровке допустима работа медленнее реального времени. Ошибка фильтра прерывает запуск до замены расшифровки. Проверка системных кодеков, качества звука и точности распознавания на телефонах остаётся открытой.

### M166. Повторное распознавание реплики

В [редакторе текста](USER_GUIDE_CALLS.md#как-распознать-одну-реплику-заново) можно запросить локальный вариант Vosk для одной реплики длительностью до 120 секунд. Это ограничение относится к повторной обработке фрагмента. Ручная правка доступна и для реплик без длительности.

Перед запуском проверяются доступ к архиву и актуальность выбранного источника. Android запрашивает предыдущую точку синхронизации, отбрасывает звук за границами реплики до ресемплинга и завершает чтение при достижении конца интервала. Разрыв временной шкалы, неполное покрытие, смена формата или потеря доступа отменяют выдачу варианта. Вариант обрабатывается в памяти. Независимые настройки фильтра и усиления изначально совпадают с текущими параметрами ручной расшифровки.

Подстановка в редактор и сохранение разделены. Перед сохранением проверяется актуальность реплики по её отпечатку. Сохраняются первый распознанный текст, метка говорящего, таймкоды и соседние фразы. Проба прекращается при уходе из редактора или приостановке экрана. Реальные кодеки и качество Vosk на телефонах требуют отдельной проверки.

### M167. Выбор основной расшифровки и возврат предыдущей

При повторном ручном распознавании Vosk готовит [вариант для сравнения](USER_GUIDE_CALLS.md#как-выбрать-версию-расшифровки) в текущем сеансе. Публикация требует выбора пользователя. Первый запуск сохраняется автоматически. Пакетная очередь по-прежнему пропускает готовые тексты. Результат с пустым списком реплик не заменяет имеющуюся расшифровку.

Перед сохранением проверяются сеанс, источник, активный текст и предыдущая версия. Основной текст и один предыдущий записываются атомарно в существующий зашифрованный файл transcript.enc. Формат v4 содержит две последовательные записи форматов v1–v3 без вложенных историй. Общий предел остаётся 32 МиБ. Если обе версии не помещаются, запись отклоняется до замены файла. Редактирование текста и меток говорящих меняет только активную версию. Стандартная резервная копия включает обе. Более ранние сборки не поддерживают чтение v4.

При переключении сбрасываются результаты анализа и индекс активной расшифровки. Задачи не переписываются. Ссылки на их источники проходят обычную проверку актуальности. Видимость и удобство сравнения на физических телефонах требуют проверки.

### M168. Время слов и проверка распознавания

В [режиме чтения](USER_GUIDE_CALLS.md#как-проверить-слова-по-записи) видна подсветка слова по позиции плеера. Интервал опроса позиции при воспроизведении с открытым текстом и метками сокращается до 100 мс. Переход к отдельному слову использует тот же плеер, что и переход к реплике. Список для проверки формируется в фоне только при открытии и содержит ссылки на позиции. Оценка Vosk ниже 0,70 служит исходным порогом для ручной проверки. Без оценки слово не попадает в список.

Метки принимаются только при совпадении последовательности слов с исходной строкой и корректных непересекающихся интервалах. Пределы составляют 4 096 слов на реплику и 200 000 меток на расшифровку. Если для очередной реплики не хватает лимита, она сохраняется целиком без меток слов. Пользовательская правка скрывает метки всей изменённой реплики до восстановления исходной строки.

Одиночная расшифровка с метками записывается в формате v5. На слово используются 14 байт для границ текста, времени и необязательной оценки в тысячных. Текст слов отдельно не дублируется. Файл остаётся зашифрованным. В контейнере v4 могут сочетаться записи v1–v3 и v5. Общий предел 32 МиБ сохранён. Прежние записи читаются без миграции. Сборки до M168 не смогут прочитать файлы, содержащие v5.

### M169. Сплошной текст и прослушивание слова с контекстом

[В режиме сплошного текста](USER_GUIDE_CALLS.md#как-читать-расшифровку-сплошным-текстом) первое переключение запускает построение индекса абзацев в фоновом потоке. Индекс хранит номера первых реплик. Смена говорящего и пауза от двух секунд разделяют абзацы. Вместе отображается до восьми реплик общей длиной до 900 символов с пробелами. Более длинная одиночная реплика остаётся целой. Приложение собирает текст только для абзацев в области отображения списка.

Касание буквы ведёт к метке слова, а при отсутствии действующих меток к началу реплики. Нажатие на пробел пропускается. Для TalkBack доступны действия по репликам. Положение плеера определяет подсветку в обоих режимах.

Кнопка в списке проверки запускает оригинал в окне сравнения звука. Положение слова определяет начало фрагмента длительностью до четырёх секунд. Если декодер вернул меньше данных, чем нужно до конца слова, воспроизведение блокируется. Буфер остаётся в памяти до закрытия окна, ухода в фон или блокировки архива. Основной плеер приостанавливается, повтор и пропуск тишины выключаются. Формат архива не меняется.
