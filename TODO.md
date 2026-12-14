# TODO — DP Call

## История завершённой структурной реорганизации (13.12.2026)

**Решение владельца:** отдельный этап структурной реорганизации завершён; продолжать функциональную разработку. Оптимизацию алгоритмов, RAM/CPU/батареи, размера APK и зависимостей отложить до полного ТЗ. Следующий функциональный этап — продолжение реализации [ТЗ](docs/CALL_ARCHIVE_TZ.md).

- [x] Проверить последние CI: M77 integration, M78–M80 SUCCESS.
- [x] Инвентаризировать размер исходников по дереву последнего M80 (611 объектов, дерево не усечено).
- [x] Выделить интерфейсные компоненты хранения, незавершённых записей, привязки SIM-записей и экспорта текста из ArchiveActivity; сохранить жизненный цикл, авторизацию, запись и обработчики в activity.
- [x] Убрать дублирующую отправку через LocalBroadcastManager (Tor); сохранены штатные package-scoped broadcasts и опрос bound service.
- [x] Сделать Roborazzi и исходник скриншотов opt-in через существующий -Pscreenshots.
- [x] Потоковая проверка SHA-256 native LLM при конфигурации Gradle.
- [x] Вынести историческую дорожную карту, сохранить ТЗ и результаты.
- [x] CI O1 49106102874 SUCCESS, включая обе сборки, unit/lint и экспериментальные QA.
- [x] O3 CI 49110151303: шаг opt-in screenshot compilation SUCCESS (снимки не создавались).
- [x] O1 и PR #26–28 интегрированы через #29, merge e83cfa9; проверена ancestry, дублирующие PR закрыты без удаления веток.
- [x] O2: выделить EncryptedSidecar и ArchiveLedgers, убрать копии plaintext при чтении/записи 6 типов sidecar, сохранить монитор/форматы/AAD/fsync/атомарность.
- [x] O2: разделить RU/EN строки по 5 доменам, точная сверка исходных XML-элементов (934/933), добавить проверку перевода в CI.
- [x] O2 CI 49108719231 SUCCESS; PR #30 интегрирован в рабочую ветку merge 5b2a1e7.
- [x] O3: выделить CallUiState, SignalResult и чистую классификацию качества связи; 5 регрессий порогов.
- [x] O3: вынести readiness/settings/onboarding/contact UI из HomeScreen и backup/generation UI из ArchiveActivity, оставив авторизацию и операции в activity.
- [x] O3: удалить прямую зависимость Navigation Compose (нет известных использований); добавить выборочную компиляцию -Pscreenshots.
- [x] O3 CI 49110151303: offline tooling, unit/lint, screenshot compile, ordinary/experimental SIM APK SUCCESS; native LLM still running at O4 start.
- [x] O4: выделить RemoteIceCandidates и совместимый parser; сохранить лимиты/порядок/dedup/сброс generation; 8 регрессий.
- [x] O4: выделить 4 компонента CallScreen и диалог системной истории, объединить дублирующий mapping SystemCallKind.
- [x] O3 CI 49110151303 и O4 CI 49111725333 SUCCESS; O4 влит в O3 через #32, merge 56bd766, повторный интеграционный CI 49113269123 запущен.
- [x] O5: разделить AuthorizedArchive на guarded analysis и session-only transcript search; общий cancellation check; сохранить API, cache lock/revocation и свежесть источников.
- [x] O5: выделить ArchiveTaskPanel и общие UI labels; оставить операции и авторизацию в activity.
- [x] O3/O4 integration CI 49113269123 и O5 CI 49113477061 SUCCESS. O5 влит в O3 через #33, merge c08455d.
- [x] O6: заменить heap/sort в TranscriptIndex двумя ограниченными массивами, исключить повторную проверку первого posting; сохранить порядок, фильтры, guard/cancellation.
- [x] O6: выделить UnknownCallerWindow и playback panel; сохранить прежнее окно и раздельную дедупликацию уведомлений.
- [x] O6: добавить реальные измерения APK/DEX/native/resources/assets в CI с SHA-256 и checkout.
- [x] O6 CI 49117251729: offline tooling, unit/lint, standard/Tor APK, size report, SIM isolation and experimental dialer SUCCESS; full LLM acceptance still running at O7 start.
- [x] O7: выделить locked UI, ASR status, diagnostic/quarantine dialogs, auto-ASR settings и queue panel; credential/recovery, cancellation and authorization remain in Activity.
- [x] O7: не создавать карту записей без current queue ID; сохранить lookup by UUID и прежнюю подпись отсутствующей записи.
- [x] O7: статически сверить полный мультимножество ссылок R.string до/после (RU/EN unchanged); актуализировать устаревшие статусы CI в аудите и roadmap.
- [x] O8: выделить подтверждение фонового ASR, итог очереди, подтверждения skip/clear, прогресс, переключатель разделов и панель импорта; сохранить callbacks/consent в Activity.
- [x] O8: заменить boxed deque показателя слышимости на фиксированный DoubleArray, сохранить порядок сложения, размер 3 и reset; 5 JVM регрессий, локальный standalone Kotlin PASS: 3120 bitwise comparisons.
- [x] O8: сверить все R.string после декомпозиции; прямые зависимости Compose/ZXing/serialization оставить до анализа использования и замеров.
- [x] O6 CI 49117251729 и O7 CI 49119583641 SUCCESS; O8 CI 49120277379 offline tooling, unit/lint SUCCESS; APK build running at O9 start.
- [x] O9: вынести поиск транскриптов и список записей с batch confirmation; сохранить query state, guards, callbacks и R.string.
- [x] O9: ограничить lookup записей найденными UUID, не создавать карту всего архива, сохранить last-wins; переиспользовать regex фильтра метаданных; 5 JVM регрессий.
- [x] O9: выводить реальные APK/DEX числа и в CI log, и в step summary, JSON остаётся артефактом; проверить прямое использование serialization и icons в SignalCodec/HomeScreen.
- [x] O8 CI 49120277379 SUCCESS; O9 CI 49121531945 unit/lint, standard/Tor APK, size report SUCCESS; native LLM still running at O10 start.
- [x] O10: выделить CallSignalHistory, сохранить finished/rejected/handled retention; потоковый UTF-16 hash без промежуточной строки; выделить RelayRetryBudget без изменения таймеров, reconnect или generation guards; 10 JVM регрессий.
- [x] O10: интегрировать документацию main d0722fe и пустое по дереву расхождение M46; текущая дорожная карта сохраняет приоритет основного проекта, RuStore исследование только справочное.
- [x] O9 CI 49121531945 и O10 CI 49123490171 SUCCESS (полные Android/native QA).
- [x] O11: inline первый row ID в TranscriptPosting, ленивый primitive tail с прежним геометрическим ростом, dedup/ascending search и лимиты неизменны; кэш канонических speaker labels; 8 JVM регрессий.
- [x] O11: сравнить реальные APK/DEX O9/O10 по журналам CI; размеры и источники в OPTIMIZATION.md.
- [x] O11 CI 49126199454 SUCCESS. PR #39 содержит O6–O11, текущая ветка сохраняет все изменения.
- [x] Завершающая структурная реорганизация: четыре крупных файла кода и семь документов разделены без изменения алгоритмов; сохранены lifecycle, guard, callbacks, тексты и старые ссылки.
- [x] Структурный CI 49130614945 SUCCESS; PR #40 влит в O3 (e9e1237), дерево совпадает с проверенным b07a9a9. Дубли #34–39 и #22 сохранены в ancestry; main не изменён.
- [x] Возобновлена функциональная разработка, структурное разбиение по мере реализации.
- [ ] **Отложено до полной функциональности:** Измерить RAM/CPU/батарею и базовые APK до O9 по JSON-артефактам.
- [ ] **Отложено до полной функциональности:** Отдельно оценить ограничение памяти process-lifetime handled signal hashes с учётом replay/security и legacy compatibility; не менять retention без специальных тестов.
- [ ] **Отложено до полной функциональности:** Следующие блоки: разделить ArchiveActivity (193370 байт), CallManager (85080), HomeScreen (66215), CallScreen (39164), EncryptedArchiveStore (32034), AuthorizedArchive (23710); разделять UI от IO и состояния, не ослаблять блокировки или проверку свежести.
- [ ] **Отложено до полной функциональности:** Измерить размер APK/DEX, время сборки, RAM/CPU и энергопотребление по воспроизводимым сценариям.
- [ ] **Отложено до полной функциональности:** Проверить реально используемые Compose icons/navigation, сериализацию, QR, тестовые зависимости; заменить небольшие обёртки собственными реализациями при наличии равнозначных проверок. Не удалять нужные компоненты ради числа зависимостей.

## Активный функциональный блок M81–M100 — TEL-05 / TEL-06
- [x] Пять режимов выбора основного маршрута объединённого контакта, общая настройка и override по идентификатору/времени создания контакта.
- [x] Явный выбор P2P или точного одобренного SIM-номера, проверка текущего состояния и свежих связей перед запуском. SIM через существующий ACTION_DIAL, не placeCall.
- [x] RU/EN, 12 JVM регрессий, документация маршрутизации.
- [x] M81 CI 49133663764: offline tooling, unit/lint SUCCESS; experimental SIM verification running at M82 start.
- [x] M82: маршрут для сохранённых P2P контактов и повторного вызова из истории; глобальный OFF/предложить для технического fallback; фиксированная идентичность попытки, только терминальный ICE/DTLS до соединения; точные привязки и повторная проверка перед открытием звонилки; foreground/lock/room/session guards; 12 JVM регрессий, RU/EN.
- [x] M81 CI 49133663764, M82 CI 49135109350, structural integration CI 49133296537 SUCCESS. Рабочая ветка fast-forward до f17363b, без изменения дерева.
- [x] M83: явный предварительный выбор SIM/PhoneAccount в experimental default dialer API29+, временный одноразовый токен, проверка полного актуального списка аккаунтов и номера при вызове, исключение emergency/service/unknown, без дополнительных разрешений; 14 JVM регрессий, RU/EN.
- [x] M83 CI 49138227417: offline tooling, unit/lint, standard/Tor APK and experimental dialer SUCCESS; JNI/LLM still running at M84 start.
- [x] M84: локальный список точных P2P ключей, проверка ключа при добавлении, сохранение, ручное добавление/выбор контакта, подтверждение, разблокировка, фильтры relay OFFER/MISSED и verified manual OFFER, RU/EN, 14 JVM регрессий.
- [x] M83 full CI 49138227417 SUCCESS; оба параллельных M84 unit/lint SUCCESS; full CI pending на начало M85.
- [x] M85: интегрировать PR #44 (P2P) и #45 (SIM), сохранить обе ветки в ancestry. SIM: ручные BLOCK/ALLOW/remove, отдельная роль screening и отдельный opt-in, OFF, fail-open, manifest isolation, 15 JVM методов и device QA.
- [x] M85: явный SAF-импорт собственного UTF-8 файла A:/B: с ограничением 128 КиБ, preview, точные номера, атомарный stale guard, сохранение существующих исключений и enable, 13 JVM регрессий, RU/EN.
- [x] Обе M84: Android unit/lint, standard/Tor APK, experimental dialer SUCCESS. M85: offline tooling + unit/lint SUCCESS; full CI pending на начало M86.
- [x] M86: отдельный системный статус BlockedNumberContract, явная проверка/подтверждение добавления, живой role/user/foreground/emergency guard, отсутствие повторных вставок после неизвестного результата, native manage/unblock, RU/EN, 13 JVM регрессий.
- [x] M84 P2P CI 49140066334 и SIM CI 49140169296 SUCCESS. M85 Android checks SUCCESS, native pending; M86 unit/lint SUCCESS at M87 start.
- [x] M87: локальный dataset file с manifest/source/HTTPS/license/version/coverage/attribution/SHA-256; строгий UTF-8 и exact international numbers, отдельный current/previous snapshot, preview + explicit rights acknowledgement, activation OFF, rollback/remove, manual ALLOW/BLOCK priority, fail-open. 15 JVM методов, RU/EN.
- [x] M85 CI 49141732381 и M86 CI 49142859273 SUCCESS. M87 CI 49143978330 FAILURE: cross-module nullable smart cast in ScreeningDatasetStore; исправлено локальными val без изменения проверок.
- [x] M88: reviewed compiled catalog, immutable GitHub commit path, full-file pinned digest + size/metadata verification, explicit download preview, bounded HTTPS GET/no redirects, local install confirmation. 12 JVM методов, RU/EN. Источники FTC/FCC оценены, каталог пуст: нет подтверждённого пригодного набора.
- [x] M88 CI 49147220230 offline tooling, unit/lint SUCCESS; full CI pending at M89 start. Integration M86 rerun 49147219562 failed on Maven Central HTTP 429 downloading nativeruntime-dist-compat:1.0.16, same SHA previously SUCCESS.
- [x] M89: native contact create/edit/explicit copy draft via Android editor, account choice delegated to provider, strict picked contact URI validation, cancellation/unverified result, RU/EN, 13 JVM methods. No WRITE_CONTACTS or silent writes.
- [x] CI: warm existing pinned Robolectric native runtime with explicit separate artifact cache before tests, retain original task graph and retry guards.
- [x] M88 CI 49147220230 и M89 CI 49148557631 SUCCESS; рабочая ветка fast-forward до 24c686d с проверенным деревом.
- [x] M90: missed callback → явная карточка, QR/found/carrier known → chooser, fresh strict directory/identity/mode/session checks before P2P, no implicit outgoing after mic request, lifecycle epoch on chooser/fallback, 14 JVM методов, RU/EN.
- [x] M89 integration CI 49152580916 SUCCESS; M90 CI 49152801971 Android checks SUCCESS, native pending на начало M91.
- [x] M91: отдельный OFF by default reverse suggestion, exact local number/peer link, ephemeral own attempt UUID in Telecom extras, same binding observed setup and exact ERROR terminal before connect, removal and no parallel session, 60s one-use proposal, fresh directory and mode/foreground/generation checks, explicit chooser only. 16 JVM methods, RU/EN.
- [x] M90 integration CI 49155731085 SUCCESS; M91 CI 49155697127 FAILURE: generation Int/Long mismatch, fixed to Int in M92.
- [x] M92: independent opt-in typed peer BUSY/REJECT and SIM BUSY proposals; freeze reasons at arm and intersect with live settings; exact cause and existing identity/session guards. SIM REJECTED excluded (incoming local reject). Per-account best-effort roaming indication, unknown tariff warning. 13 new JVM methods, RU/EN.
- [x] M92 CI 49210159413 FAILURE: unescaped apostrophe in English fallback_peer_busy_notice; fixed wording and added targeted early Android plain-string check (5 Python regressions).
- [x] M93: stable per-dialog PreDialChoiceSession, immediate invalidation on input/lifecycle/role/permission, exact rendered snapshot gating, no silent default after stale explicit token, explicit system choice and reselect after refresh, 14 JVM methods.
- [x] M91–M93 full CI 49211542787 SUCCESS; fast-forward verified integration to a4b7691.
- [x] M94: explicit direct directory/phonebook SIM confirmation, exact row/identity/mode/session/foreground revalidation; one-use process-local contact handoff, locked number and repeat validation at final internal dialer action, route/fallback chooser uses same handoff. 15 JVM methods, RU/EN.
- [x] M94 CI 49216898936 FAILURE: missing kotlinx.coroutines.launch; fixed M95.
- [x] M95 owner priority: primary default dialer, optional companion. Normal debug Standard/Tor role-capable; PR builds role-capable Standard/Tor release candidates with -PsystemDialer=true. Legacy release default remains gated until device QA and approval; isolated LLM debug unchanged. Internal keypad even before role, explicit role setup vs companion, no external handoff while held; scoped intent replay fails closed. 11 manifest Python regression methods; RU/EN.
- [x] M94–M95 full CI 49218949226 SUCCESS; exact verified fast-forward to 996e928. M93 integration 49216501967 SUCCESS.
- [x] M96: opt-in automatic SIM→P2P technical failure only, separate per-scoped-call consent, single short-lived reservation after verified removal, visible cancellable 5s countdown on Home, fresh link/mode/role/session/foreground epoch/relay/mic checks; consume before synchronous dispatch. 15 JVM methods, RU/EN. No automatic SIM charges; device QA pending.
- [x] M96 full CI 49228053059 SUCCESS; exact fast-forward to 46dd708; M95 integration 49227563140 SUCCESS.
- [x] M97: optional automatic P2P→SIM technical-only, per-call explicit unknown-charge consent, exact number and account, verified home PLMN/in-service/non-roaming, call ID/generation bound terminal, one-shot countdown, fresh directory/role/account/network/Telecom checks, no reverse chain. 15 JVM methods, RU/EN.
- [x] M97 full CI 49234012836 SUCCESS; exact verified fast-forward to e3bb522; M96 integration 49233401342 SUCCESS.
- [x] M98: shared route chooser gate, exact revision-scoped one-use charge consent, pending microphone authorization guard, terminal permit non-replay, full monotonic 5s reservation before both auto dispatches, combined consume/place guard, revoke pending reverse on route changes. 15 JVM methods; nine new explicit physical QA cases.
- [x] M99: independent bounded atomic screening files in noBackupFilesDir, whole-frame SHA-256, strict version/type/count/length parsing, fsync + exact read-back, read-only legacy migration, explicit empty dataset tombstone and legacy dataset cleanup on confirmed removal, corrupt fail-open, stale manual edit check. 14 JVM + 4 Robolectric methods, 4 physical QA cases.
- [x] M98 full CI 49239493242 SUCCESS, integrated 3c48cbf. M97 integration 49239132412 SUCCESS.
- [x] M100: exact selected-import preview and counts (new/existing/duplicate), transactional snapshot revalidation, fresh local refresh, exact expected-row edits/append/delete, account-metadata unavailable indication, deterministic provider scan ordering, hard scan capacity, READ_CONTACTS recheck before provider import (not VCF), secure phonebook window. 15 JVM methods and four manual QA cases NOT_TESTED. Existing local names/links/shortcuts preserved. M98 full CI 49239493242 SUCCESS integrated 3c48cbf; M97 integration 49239132412 SUCCESS. M99 unit/lint success; full CI pending at branch start.
- [x] M99 full CI 49240585960 and M100 full CI 49243269127 SUCCESS. Working branch feature/optimization-o3 fast-forward to 30d0434; compared ancestry of all eight stacked PR heads.
- [x] M101: bounded vCard 2.1 quoted-printable FN/N only; explicit UTF-8, US-ASCII, Windows-1251 and ISO-8859-1, strict malformed hex/charset/duplicate parameter rejection, bounded soft line breaks, no swallowing next property, no encoded TEL or change to dialing semantics. Existing UTF-8 3.0/4.0 path and explicit M100 import confirmation retained. RU/EN and 12 new JVM test methods. Physical legacy SIM/OEM export acceptance pending. No new dependencies or permissions.
- [x] M101 full CI 49248166568 SUCCESS; exact fast-forward of working branch to 9fd677d.
- [x] M102: explicit all/filtered phonebook VCF export, exact immutable confirmation snapshot and selected row count, process-local one-use document picker authorization, no replay after activity recreation or picker cancellation, strict fresh directory checks before and after bounded encoding, foreground/unlocked guard before destination write, no new data included after confirmation, localized stale/partial-write status, temporary encoded bytes cleared. 12 new JVM regression methods. Provider creation may leave an empty file on rejection; provider write is not atomic; a concurrent edit after final read does not alter frozen export bytes. No new dependencies or permissions; physical SAF/OEM QA pending.
- [x] M102 full CI 49273663877 SUCCESS; exact verified fast-forward to 2f3a555.
- [x] M103: per-number import checkboxes and select/clear visible rows; all initially selected within each fresh scan, choices survive filter/search changes but only selected currently displayed rows are eligible for confirmation. Exact source/slot/group/number row identity, immutable exclusion snapshots, no stale/foreign or duplicate selection, reset on new scan and activity recreation, controls disabled while busy, READ_CONTACTS rechecked after asynchronous preview. Existing transactional M100 counts and no automatic linking retained; RU/EN and 14 JVM methods. No new dependencies/permissions; physical touch/accessibility/provider QA pending.
- [x] M104: explicitly move one saved number to another local group or detach it, searchable target chooser and separate confirmation; exact frozen directory, source and destination row revalidation inside DataStore transaction; no implicit name-based merge, no whole-group move, duplicate/stale/invalid/same-group operations rejected; new group UUID only when needed. Names, numbers, provenance, shortcuts, favorites, P2P identity links and other rows remain unchanged except target group ID if newly grouped. RU/EN and 14 JVM methods; no new dependencies/permissions. M103 unit/lint and tooling SUCCESS at start, full CI pending; M104 stacked without promoting unverified work. Physical UI/device acceptance pending.
- [x] M103 full CI 49280963104 and M104 full CI 49282580052 SUCCESS; exact verified fast-forward to 2d2ba5f.
- [x] M105: UX-01 first configurable home layout: default Recent tab and recent-first order, independent startup contacts/recent choice, reversible tab order, optional compact list spacing, optional own-code and secondary phone tools blocks, reset defaults. Stable semantic tab IDs keep missed-call notification navigation independent of visual order. Settings, archive, readiness/fallback warnings and keypad remain accessible; secondary phone tools also have settings shortcuts. Settings stored as one bounded versioned value with safe fallback; changes to startup preference apply to next HomeViewModel, not current tab. RU/EN and 14 JVM methods. M103/M104 full CI SUCCESS and exact fast-forward to 2d2ba5f. No dependencies or permissions added; UI/device QA pending. Remaining UX-01: additional layout ordering and navigation persistence.
- [x] M106: UX-01 fixed top/bottom navigation with a persistent internal keypad action (including loading/error), stable Recent/Contacts semantic IDs and independent tab order, optional add-contact FAB, separate remembered lazy-list positions, no persistence of search text, missed-call acknowledgement only when recent data is Ready. Existing phone tools remain reachable in settings; P2P add remains in directory/QR flows. Versioned layout v2 migrates v1 settings with bottom navigation/FAB defaults, strict malformed fallback and reset. RU/EN and 10 new JVM methods, expanded all-option combinations; no dependencies/permissions. M105 Android unit/lint and APK contracts SUCCESS at start, native CI still in progress; stacked on M105 without promoting unchecked work. Physical navigation, large-font and device QA pending.
- [x] M107: UX-01 reorder three content blocks with six explicit stable permutations, up/down controls with boundaries, independent visibility, fixed readiness/update/fallback prefix and permanent navigation; directory always rendered; save and restore non-sensitive directory source filter in instance state while keeping search text in memory only. Strict v3 layout migration from v1/v2 preserves existing choices and defaults, bounded malformed fallback and reset; RU/EN and 12 new JVM tests, 768 v3 configuration combinations. M105 full CI 49293160513 and M106 full CI 49296213980 SUCCESS; working branch fast-forward to 906e29a. No dependency or permission changes; physical accessibility and scroll QA pending.
- [x] M108: UX-01 recent P2P search by saved/current contact name and DP code, direction and outcome filters, explicit result count, reset and empty states. Direction/outcome restored only in instance state; search text not serialized. Filtered deletion freezes full recent snapshot and exact original indices with explicit confirmation; DataStore compare-and-remove rejects concurrent changes, including identical legacy rows; protected archive unchanged. Missed-call acknowledgement withheld on filtered views. RU/EN and 15 JVM tests. M107 full CI 49306576073 SUCCESS; exact verified fast-forward to af4d8de. No new dependencies/permissions. SIM and protected combined history remain in authenticated archive; no claim of unified unprotected history. Physical UI/device acceptance pending.
- [ ] Device acceptance of primary default dialer / both fallback directions (OEM extras/causes/account/permissions); M108 CI pending.
- [ ] TEL-05: физическая проверка direct SIM M94 и pre-dial lifecycle M93, физическая проверка roaming indication и тарифов (цена неизвестна); дополнительные opt-in busy/reject M92; auto SIM→P2P M96, физическая приёмка; auto P2P→SIM M97 требует явного согласия с неизвестной стоимостью, точной SIM и подтверждённой домашней сети; физическая приёмка; обратное SIM→P2P предложение M91 для доказанного ERROR, OEM QA pending.
- [ ] TEL-06: физическая приёмка системного редактора (аккаунты, read-only, конфликты, SIM/OEM), юридически и качественно пригодный набор данных для заполнения каталога (не блокирует ручной фильтр). M88 pinned GitHub download реализован, пустой каталог. M87 локальный формат/откат/исключения; M86 системная блокировка.
 
## Следующие функциональные этапы

- M78: парный бенчмарк 24 сценария на Q4/Q8; порядок цитат не улучшил качество. M79: приоритет конкретных фактов до top-K. M80: отдельные отчёты Android LLM приёмки, привязанные к APK и модели. CI всех трёх зелёный, фактическое использование устройств NOT RUN.
- Продолжить качество источников, безопасные отказы и отсутствие генерации неподтверждённых фактов; новые сравнения только по фиксированным тестовым корпусам; не включать приватную инференцию до приёмки.
- Физическая приёмка изолированного воркера и SIM на разных API/OEM, WER/RTF/ресурсы ASR, реальная запись и обработка SIM звука, P2P dual PCM, завершение общего [ТЗ](docs/CALL_ARCHIVE_TZ.md).
- Сохранить стандартную и Tor/P2P версии, все текущие транспорты, RU/EN. RuStore — только после завершения основного проекта. Релизы только по утверждённому процессу.

[Roadmap](docs/ROADMAP.md) · [История M1–M80](docs/history/ROADMAP_M01_M80.md) · [Аудит зависимостей](docs/OPTIMIZATION.md).
