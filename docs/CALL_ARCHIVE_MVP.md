# MVP — текущий статус (10.12.2026)
Рабочая ветка PR #7. Цель первой вертикали: Xiaomi MP3 -> защищенный архив -> аутентифицированный UI -> проигрывание -> локальная русская ASR -> поиск по тексту -> переход к реплике.
## Пакет A — начало реализации
- [x] Согласованное ТЗ v0.4.
- [x] Kotlin/JVM Gradle archive-core отдельно от Android.
- [x] Платформенно-независимые контракты источника, записи и хранилища.
- [x] Список допустимых расширений и валидация имени (не декодер аудио).
- [x] Потоковое чтение и SHA-256, размер по реальным байтам.
- [x] Дедуп по содержимому, атомарное размещение аудио и метаданных.
- [x] Версионированный AES-GCM контейнер с аутентифицированными блоками и финальным маркером; метаданные также зашифрованы.
- [x] Очистка staging при ошибке и явное восстановление после прерывания.
- [x] Проверяемое чтение в доверенный discardable sink.
- [x] Политика сессии 15 минут (не Android аутентификация).
- [x] Android SAF adapter для Xiaomi call_rec и persistable read grant.
- [x] 13 JVM unit tests, подключение тестов к существующему CI.
- [x] Перевод собственного кода на GPL-3.0-only в рабочей ветке, сохранение MIT notice.
CI и аппаратная приемка не подразумеваются галочками: это наличие исходного кода.
## Следующие обязательные шаги
1. Android Keystore/системный lock или пароль, gate и защищенный жизненный цикл, write-only staging и отдельная политика фоновых job. Никакого UI/IPC доступа к core до проверки. Текущий core получает ключ от вызывающей стороны; не создает ключи и не является полноценным защищенным приложением. При использовании Android Keystore учесть запрет caller-provided IV по умолчанию: потребуется платформенный crypto backend с provider-generated IV либо защищенный обернутый data key; не отключать randomized encryption для удобства.
2. Защищенный каталог с масштабируемым индексом, batch/cancel/progress, bounded storage, физическая проверка SAF на HyperOS. Нынешний список/дедуп сканирует метаданные линейно (при массовом импорте квадратичная суммарная стоимость), не соответствует 20k benchmark. Single-process writer; межпроцессная блокировка и crash durability/dir fsync требуют проверки. Не считать криптографический формат production-audited; отдельно проверить угрозы подмены файлов и ключей, AAD, восстановление и отказ питания.
3. UI выбора источника, просмотр и безопасное воспроизведение с ограниченной расшифровкой; проверить реальные кодеки. Синтетические unit fixtures не являются MP3, не проверяют валидность аудиоформата. Название файла не считается достоверным контактом.
4. Локальный менеджер моделей/ASR и синхронизированная расшифровка/FTS, реальные RU benchmark, smoke test на Redmi.
5. Tor/Telecom/спам-базы и оставшиеся функции по §12 ТЗ. Источники спам-баз и лицензии проверить отдельно; пока базы не скачаны.
Desktop и синхронизация после первой полной стабильной версии. Основную ветку не сливать/не публиковать до сквозной приемки.

## Пакет B — протокол индикации и платформа защиты
- [x] REC-01a v0.5: взаимная индикация с явным UNKNOWN и ограничениями SIM/сторонней записи.
- [x] Wire rec:v1:active/paused/inactive, строгий parser, tracker с TTL 8 секунд, heartbeat 2 секунды, сброс на reconnect/новом звонке.
- [x] CallManager, экран звонка RU/EN, ongoing notification с обновлением при изменении статуса; ограничение входящего control message 1024 bytes.
- [x] Отдельный парольный envelope PBKDF2-HMAC-SHA256 600k + AES-GCM.
- [x] AndroidKeyStore wrapping key с системной аутентификацией и provider-generated IV, AtomicFile envelope, отказ при потере ключа, без plaintext ключа на диске.
- [x] Фасад AuthorizedArchive с проверкой сессии при list/import/read и revoke.
- [x] Семь новых JVM-тестов (протокол, пароль, доступ).
Пакет A CI success, run 48540441573. Пакет B CI success, run 48542565372. Реальный recorder пока отсутствует: локальный клиент правдиво сообщает INACTIVE, прием и индикация других состояний реализованы, но отправку ACTIVE, согласие/отзыв/остановку при потере control, локальный индикатор привязать к фактическому capture engine при этапе REC. Два реальных устройства еще не проверены. Keystore adapter не подключен к UI: нужно реальное получение системной аутентификации, password confirmation/rate-limit, lock screen revoke, lifecycle и тесты API26/30/35; не раскрывать архив до этого. Ключ в памяти после unwrap требует ограниченного времени жизни, не считать revoke уничтожением всех копий ключа. Следующий пакет — защищенный UI, массовый импорт, индекс и playback. 

## Пакет C — защищенный пользовательский импорт
- Внутренний ArchiveActivity, вход с главного экрана; FLAG_SECURE, закрытие при звонке, revoke на screen off/onStop и timeout.
- Системное подтверждение credential и парольный режим при отсутствии secure lock; подтверждение создания пароля, KDF вне UI, persisted 30s rate limit, отказ без сброса существующего архива.
- Настройки idle 1/5/15/30 минут, default 15, повторная авторизация после внешнего picker.
- Read-only SAF grant, сохранение выбранного источника, ручное сканирование и предварительный счетчик.
- Массовый импорт с progress, отменой, повторным запуском через дедуп, единым writer mutex и проверкой авторизации перед атомарным commit.
- In-memory каталог и hash map на сессию: один initial scan вместо полного scan на каждый файл. Не полноценный persistent FTS/SQL index; измерения 20k еще не выполнены.
- Список, размер, дата, фильтр имени (RU ё/е), RU/EN строки; без просмотра текста/воспроизведения пока.
- 5 дополнительных JVM тестов; CI pending.
Ограничения: системная аутентификация/SAF и lifecycle требуют физической QA; нет unattended processing, нет аудиоплеера, ASR и FTS. Импорт останавливается на IO/permission/integrity ошибке, не уничтожает завершенные записи; пересканирование восстанавливает работу за счет дедуп. Ключ в памяти JVM нельзя гарантированно стереть; закрытие сеанса сбрасывает ссылки/полномочия. Нет отдельного межпроцессного writer lock; единственный процесс Android. Временно UI закрывается при любом уходе с экрана, более строго чем планируемый режим idle. Следующий пакет: защищенный playback с seek и тестами, обработка файловых ошибок/емкости, ASR contracts.

## Пакет D — защищенное воспроизведение, ASR-контракты и CI
Пакет C run 48547067295: FAIL при конфигурации Gradle, Maven Central HTTP 429; unit tests/lint не стартовали, ошибки исходников не исключены. Повтор только при обнаруженном HTTP 429, максимум 3 попытки с backoff, исходный ненулевой код сохраняется. Без отключения проверок или смены доверенных репозиториев.
- SeekableAudio: random access к существующему AES-GCM контейнеру; индекс смещений, проверка финального маркера/размера, аутентификация каждого читаемого блока, очистка кэша при close, проверка авторизации на каждом read. Полный SHA-256 не пересчитывается перед playback; экспорт остается copyVerified. Защитный предел 1 млн блоков (не лимит продолжительности для обычных файлов).
- Android MediaDataSource/MediaPlayer, play/pause, seek, ±15 s, speed 0.5–3×, позиция/длительность, аудиофокус, закрытие на lock/call/leave. Нет временных plaintext файлов. Плеер foreground only; реальные MP3/кодеки, seek и аудиофокус не проверены физически.
- Локальные ASR model/engine/segment contracts и SHA-256+size проверка модели, без фиктивной расшифровки и без сети. Сам inference, установщик модели, очередь, персистентные транскрипты/FTS еще не реализованы.
- 6 новых JVM tests (seek, revoke, tamper, truncate, model integrity, transcript ordering). CI ожидается. Следующий пакет: фактический локальный RU backend и model install, хранение сегментов и поиск. 

## Дополнение — перенос ядра задач DP Clock
Пакет D CI success, run 48559658835. По требованию владельца перенесены Task, TaskRepeat, TaskRules, TaskHistory, TaskTree, TaskMark и связанные модели из DP Clock 52067de9ce64b36809ab661894aa6b505dfa2619; 8 адаптированных исходных тестов и 3 новых теста привязки задач к записи. Добавлены TaskProposal/CallTask/TaskEvidence и правила явного подтверждения, opaque reminder. Нет реального защищенного хранилища задач, UI, системного планировщика, AI extraction; эти компоненты остаются в roadmap 6. Приоритет MVP ASR не меняется. 

## Пакет E — модели, транскрипты, очередь и лексический индекс
CI переноса DP Clock success, run 48561814734. DPKS изучен на ревизии 4293b57ebae8288aa6bbac8497befb00db5aa2fa, KnowledgeModelFiles.java (Apache-2.0) и KnowledgeModelDownload.java. Адаптированы принципы private content-addressed shelf, явный импорт, проверка ожидаемого SHA/размера, reserve, staging, отмена, atomic commit; Kotlin-реализация под AsrModel, не копирование Java-класса. Пока без скачивания/докачки и каталога конкретных весов. Проверенный blob не означает runnable.
- LocalModelShelf: установка, дедуп по ожидаемому hash, повторная верификация, отказ на повреждении, удаление, восстановление staging. Одна модель может использоваться несколькими записями. Нет Android UI/SAF для весов.
- TranscriptCodec v1: model provenance, timed segments, speaker (nullable), bounded UTF-8/length/count. Лимит защитный 32 МиБ на один transcript; long calls требуют будущего segment store. EncryptedArchiveStore: AES-GCM transcript.enc, AAD UUID+audio hash, атомарная замена, полная проверка чтения, без plaintext на диске. Существующий transcript не заменяется до успешной обработки. Crash leftovers transcript staging содержат ciphertext, cleanup pending.
- TranscriptIndex: session-only exact-word AND, RU е/ё, phrase priority, timestamp evidence, top-k, проверка gate, явный close. Не FTS SQL, морфология или семантика; capacity 500k сегментов, нет измерений 20k/200k. Индекс пока не связан с UI.
- TranscriptionRunner: явная foreground последовательная очередь, отмена/авторизация, model provenance, progress и сегменты; backend должен быть реальным local runtime. Тестовый fake используется только в JVM test. Нет production inference, загрузки весов, фоновой очереди, UI.
- 7 JVM tests: encrypted roundtrip/revoke, tamper, replace, timestamp lexical search, shelf integrity/cancel, queue preservation. CI pending. Следующий пакет — Android decoder и подключение реального local ASR runtime, выбор/установка весов и экран transcript/search. 

## Пакет F — первый локальный ASR и UI
Пакет E CI success, run 48563796326. Подключен Vosk Android 0.3.75 с ручным импортом русской модели vosk-model-small-ru-0.22 (проверяемый ZIP 46 236 750 bytes, provenance в ASR_VOSK.md); модель не включена в APK. Реальный MediaExtractor/MediaCodec -> mono PCM16 -> streaming resampler 16kHz -> Vosk Recognizer; timed utterances, speaker unknown. Зашифрованный audio reader, no plaintext staging. Защищенная ручная расшифровка одной записи, отмена, количество сегментов, повтор, чтение transcript, поиск по всем расшифровкам с временными ссылками в плеер. Отдельный экран моделей с ручной загрузкой браузером, SAF import/verify/delete. Добавлено 5 JVM core и 2 Android JVM unit tests (в каждой flavor). CI и реальная аппаратная проверка не выполнены на момент commit. Ограничения/QA в ASR_VOSK.md; далее реальный device smoke, оптимизация и multi-model/manual batch queue, надежные timestamp/FTS, запись/согласие.

## Пакет G — возобновляемая очередь и надежность CI
F run 48569267548: Android Kotlin compilation and core tests reached; both flavors failed in CarrierSwitchTest/LiveNetworkTest during Robolectric MavenArtifactFetcher bootstrap, not assertion on application logic. Full HTTP response not visible in abbreviated Gradle log. SDK 30 and target SDK 35 instrumented jars pinned to Robolectric 4.14.1 i7 (separate non-transitive Gradle configurations to avoid version conflict); Sync before unit tests and robolectric.dependency.dir. Full test failure stacktraces; no tests disabled. Reference https://robolectric.org/blog/2023/11/11/improving-android-all-downloading/ .
- Persistent AES-GCM asr-queue.enc, UUID-only checkpoint, explicit start on filtered list, max 20k, progress per recording, resume after app restart/unlock, cancel, skip current, clear queue without deleting audio/transcript, existing transcript authenticated and preserved. No automatic background processing. Queue and transcript commit individually atomic; resume skips any existing transcript after crash between commits. A broken recording halts queue until explicit skip; queue failure not hidden.
- Direct explicit model download (fixed URL/HTTPS redirect allowlist, no cookies/credentials, exact length if announced and full SHA+size before publish, cancel during read, browser/SAF retained). Interrupted download restarts, no partial resume yet. Mirror digest corroborated by GitHub BartekReterski/VoskModels release. No independent weight download, native runtime smoke still required. Four additional core tests. Multi-model catalog and cached index/search ranking optimization deferred; only one verified model entry and search rebuilds index. Build/lint/physical ASR not confirmed for G.

## Пакет H — безопасная докачка и поисковый индекс
G CI success, run 48575621144; предыдущая отправка H не состоялась, восстановлено от d065e19. Trusted-digest resume по принципам DPKS: checkpoint по SHA, строгое 206 Content-Range/длина, полный 200 заменяет checkpoint, отмена/обрыв сохраняют частичный файл, неверный hash/избыточная длина удаляют, повторная полная проверка перед atomic publish. UI показывает объем checkpoint, продолжить/удалить с подтверждением. Никаких скрытых скачиваний. Android transport только фиксированный URL, ограниченные HTTPS redirects; реальная сеть/скачивание еще не проверены.
- Информационный каталог серверных RU моделей Vosk: 0.42/0.22/0.10, официально Apache-2.0 (https://alphacephei.com/vosk/models), показ без install/run, без фиктивных SHA. Мобильный backend пока поддерживает только small-ru-0.22. Более новые Vosk Small 0.54, GigaAM, Whisper требуют исследования форматов, лицензий и мобильного runtime: https://alphacephei.com/nsh/2025/04/18/russian-models.html .
- Поиск: IntArray postings вместо boxed HashSet, лимиты текста/ассоциаций/сегментов, top-k phrase ranking, exact phrase и фильтр по имени записи; отмена проверки кандидатов. Кэш индекса внутри авторизованного facade, invalidated after save/revoke; при revoke не блокируется UI. Перестройка после транскрипта; не FTS или морфология, no 20k benchmark. JVM не гарантирует немедленное стирание строк из памяти.
- 7 JVM tests: resume, full fallback, invalid range, hash/oversize, cancellation, phrase/filter, cache invalidation/revoke. CI pending. Следующие задачи: проверка реального ASR, распознавание говорящих (не подменять diarization speaker guess), альтернативный мобильный backend, поиск FTS и задачи DP Clock.

## Интеграционный контроль после H
H CI 48588490811 success (core, Android Standard/Tor tests+lint, release APKs, cached Go carrier). Все 8 веток/PR проверены: единственный открытый #7, остальные ветки уже включены через ancestry или squash #4/#6, повторного merge не нужно. Подробности и артефакты: [INTEGRATION_CHECKPOINT_2026-12-10.md](INTEGRATION_CHECKPOINT_2026-12-10.md). Контрольный commit обновляет cache generation для свежей сборки native transport, 2 межмодульных теста, JUnit XML summary, строгий APK/signature/package/native/source verification, отличимые PR artifacts. Без публикации/merge в main. Физическая QA не подтверждена; пакет I отложен до CI.

## Пакет I1 — защищённые задачи из разговоров
Отдельная ветка feature/archive-private-tasks от integration 63efadb, чтобы не отменять контрольный CI 48595212010. PrivateTaskLedger + bounded codec, AES-GCM tasks.enc, atomic update, validation parent/cycle/repeat/marks, authenticated confirmation with real transcript timestamp, completion/reopen/delete and search, UI manual selection task/promise/agreement from segment, explicit save/delete, navigation to audio. Reuse DP Clock TaskRules/TaskTree/TaskHistory; source TaskStore reviewed. Four JVM tests. Не считать AI extraction/diarization/scheduler готовыми; сроки/повторы пока core only. CI pending. См. TASKS_REUSE.md.

## I2 core
PR #8 CI 48598308436 success (fresh native transport, Android tests/lint, release builds, strict artifact verification); earlier #7 control failure was Maven Central 429. I1 integrated as parent of I2. Task draft and editable encrypted ledger, standalone create, evidence/history preservation, sort and reminder preview. Six new tests. UI integration follows; no system notification or AI extraction. CI pending.

I2 UI completed: secure task editor with deadlines, repeat choices, permanent tasks, note, urgency/difficulty, list sorting, planned reminder and completed count. Six new JVM tests in core commit. Native ASR, automatic extraction and device smoke still not tested. No publication.

## I3 — private system reminders
I2 ref fast-forwarded into existing PR #8, CI 48606902749. I3: explicit opt-in, anonymous time projection, inexact alarm/boot restoration, generic secret notification, permissions and invalidation on mutation/timezone, six core tests. No system alarm for permanent tasks, no automatic extraction/diarization. Device QA pending. See TASKS_REUSE.md.

## I4 — integration and task suggestions
I2 CI 48606902749 SUCCESS, I3 CI 48607557317 SUCCESS including native race/build, tests/lint and strict APK verification. Canonical branch fast-forward to f4b8109, I1-I3 included. PR #8 marked merged by ancestry; #9 branch base fast-forward, no changes to main. I4: local Russian lexical rule-based candidates, source quotation/timestamps, deterministic identity, exclusions, bounded read-only scan, duplicate filtering, stale source fingerprint, explicit edit/confirm or session dismissal, RU/EN UI, six core tests. Not full AI extraction, no model/speaker inference, no automatic scheduling from transcript. CI pending. Next: precision evaluation, model-backed extraction, real speaker diarization, SIM/P2P capture and physical QA.

## J1 — speaker labels and diarization groundwork
I4 CI 48616948633 failed solely downloading Robolectric target SDK jar HTTP 429 after all three attempts; separate cache restore/prepare/save for exact Gradle artifact coordinates before tests, no skipped checks. First cold cache can still encounter Maven 429. I1–I3 integrated; PR #8/#9 merged by ancestry. J1 adds manual anonymous per-recording speaker labels (1–8, unknown, correction), encrypted transcript updates with source-fingerprint guard and cache invalidation, speaker filter/search display, RU/EN, six JVM tests. Experimental bounded cosine cluster engine accepts actual embeddings and wipes session centroids on close; synthetic fixtures test mechanics, not real diarization. Not wired to ASR yet: Vosk 0.3.75 supports SpeakerModel/setSpeakerModel (https://javadoc.io/static/com.alphacephei/vosk-android/0.3.75/org/vosk/Recognizer.html); official 13 MB Apache-2.0 spk-0.4 (https://alphacephei.com/vosk/models.html). Official ZIP digest could not be independently retrieved here (DNS blocked); do not load unverified native weights. Need verified manifest, explicit install, embedding extraction and real corpus threshold/DER evaluation. No cross-call voiceprint matching or inferred identity. Re-transcription currently replaces manual labels, explicitly warned. Search speaker numbers are local labels, not cross-call identity. CI pending. No release.

## J2 — optional Vosk speaker backend
J1 CI 48620061700 SUCCESS (Robolectric prefetch, tests/lint, release build and artifact verification). J2 adds verified speaker manifest gate, archive layout, optional Vosk SpeakerModel integration, vector parsing/quality gate, opt-in single-record diarization, manual model import/removal UI, RU/EN and six tests. Source-audit workflow compares official and historical mirror; until reviewed pinned manifest is committed installation and inference remain unavailable. No native inference verified, no voiceprints. Next: review audit output, pin exact manifest, real corpus/device QA. CI pending. No release.
