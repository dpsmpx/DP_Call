# Первый локальный ASR backend

## Состояние в 2.1

В M170 откройте «Настройки → Локальные модели → Речь и голос». Речевой ZIP скачивается с Hugging Face, дополнительная модель говорящих — с Alpha Cephei. Продолжение загрузки доступно при наличии частичных данных. Проверка, импорт ZIP, удаление и кэш доступны в «Импорт и управление». [Разрешённые источники](../app/src/main/java/com/dpsmpx/dpcall/archive/platform/ModelDownload.kt) определены в приложении.

В RC5 и RC6 доступны раздельные настройки обработки плеера и распознавания, повторная обработка реплики до двух минут, сравнение версий, временные метки слов и сплошной текст. Результат с метками зависит от модели и исходной записи. [Руководство](USER_GUIDE_CALLS.md#как-прочитать-расшифровку) · [Состояние и проверки](STATUS.md).

- Vosk Android 0.3.75: https://central.sonatype.com/artifact/com.alphacephei/vosk-android/0.3.75 (Apache-2.0, transitive JNA 5.18.1). Source https://github.com/alphacep/vosk-api . JNA offers Apache-2.0/LGPL-2.1 licensing. Full transitive native notice/ABI/16 KiB alignment audit is still a release gate; APK size and real-device performance not measured.
- Alpha Cephei small Russian model vosk-model-small-ru-0.22, Apache-2.0, listed at https://alphacephei.com/vosk/models . Official archive URL https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip . The exact ZIP selected for MVP is the published mirror https://huggingface.co/localstack/vosk-models/blob/134b459/vosk-model-small-ru-0.22.zip (upstream model license from author; mirror repository's generic label is not a new model license). Pinned Git LFS pointer https://huggingface.co/localstack/vosk-models/raw/134b459/vosk-model-small-ru-0.22.zip supplies SHA256 961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4 and 46236750 bytes. Official ZIP was not independently downloaded/rehashed in this session. No model weight redistributed in repo or APK. Browser download and SAF import are explicit. Unsupported files fail size/hash check.
- Model extraction: freshly verified ZIP, private scratch tree, exact root and required Vosk layout, traversal/duplicate/size/entry checks, reserve, cleanup; no untrusted model archive is passed to native runtime before hash validation.
- Android media extractor + decoder to PCM16 mono; rational streaming linear resample to 16 kHz. Baseline resampler does not provide production-quality antialias filtering, timestamps follow decoded samples (not discontinuous container presentation timestamps). Vosk groups final recognized utterances with word-derived start/end. Speaker stays unknown; diarization not implemented. No cloud API. No decrypted audio files; audio/recognized text never passed to browser/model download.
- Foreground manual processing only, cancellation/lock, previous transcript preserved if rerun fails before atomic commit. No live transcription, scheduler, multiple models, punctuation, or speaker identification yet. Physical QA: Redmi Note 13 HyperOS MP3 and 8k/16k/44.1k/48k audio, arm64/armv7, 16 KiB device, real Russian calls/WER and RTF, long recording memory, native lib failure, interrupted ASR. Unit tests for resampling, ZIP restrictions and result parser are synthetic, not a real inference benchmark.

## Навигация по тематическим частям

- [История G–J](ASR_VOSK_HISTORY_G_J.md)
- [История ASR M19–M29](ASR_VOSK_HISTORY_M19_M29.md)
- [История архива M30–M40](ASR_VOSK_HISTORY_M30_M40.md)

## Разделы исходного документа

## G update

[Открыть раздел](ASR_VOSK_HISTORY_G_J.md#g-update)

## H update

[Открыть раздел](ASR_VOSK_HISTORY_G_J.md#h-update)

## J2 — optional speaker backend (manifest gate)

[Открыть раздел](ASR_VOSK_HISTORY_G_J.md#j2--optional-speaker-backend-manifest-gate)

## J3 — verified speaker model and explicit download

[Открыть раздел](ASR_VOSK_HISTORY_G_J.md#j3--verified-speaker-model-and-explicit-download)

## J4 — provenance, review and evaluation

[Открыть раздел](ASR_VOSK_HISTORY_G_J.md#j4--provenance-review-and-evaluation)

## M19 — streaming ASR anti-alias preprocessing

[Открыть раздел](ASR_VOSK_HISTORY_M19_M29.md#m19--streaming-asr-anti-alias-preprocessing)

## M20 — optional per-recording adaptive gain and input PCM metrics

[Открыть раздел](ASR_VOSK_HISTORY_M19_M29.md#m20--optional-per-recording-adaptive-gain-and-input-pcm-metrics)

## M21 — measured ASR timing and offline accuracy scoring

[Открыть раздел](ASR_VOSK_HISTORY_M19_M29.md#m21--measured-asr-timing-and-offline-accuracy-scoring)

## M22 — bounded verified extracted model cache

[Открыть раздел](ASR_VOSK_HISTORY_M19_M29.md#m22--bounded-verified-extracted-model-cache)

## M23 — resumable batch outcomes and lazy model setup

[Открыть раздел](ASR_VOSK_HISTORY_M19_M29.md#m23--resumable-batch-outcomes-and-lazy-model-setup)

## M24 — opt-in foreground automatic ASR

[Открыть раздел](ASR_VOSK_HISTORY_M19_M29.md#m24--opt-in-foreground-automatic-asr)

## M25 — fix M24 compilation and automatic ASR power policy

[Открыть раздел](ASR_VOSK_HISTORY_M19_M29.md#m25--fix-m24-compilation-and-automatic-asr-power-policy)

## M26 — private scheduled reminder, no background archive access

[Открыть раздел](ASR_VOSK_HISTORY_M19_M29.md#m26--private-scheduled-reminder-no-background-archive-access)

## M27 — scoped one-use ASR queue authorization

[Открыть раздел](ASR_VOSK_HISTORY_M19_M29.md#m27--scoped-one-use-asr-queue-authorization)

## M28 — explicitly authorized background queue executor

[Открыть раздел](ASR_VOSK_HISTORY_M19_M29.md#m28--explicitly-authorized-background-queue-executor)

## M29 — bounded condition polling and background lifecycle hardening

[Открыть раздел](ASR_VOSK_HISTORY_M19_M29.md#m29--bounded-condition-polling-and-background-lifecycle-hardening)

## M30 — opt-in folder import and incremental ASR checkpoint

[Открыть раздел](ASR_VOSK_HISTORY_M30_M40.md#m30--opt-in-folder-import-and-incremental-asr-checkpoint)

## M31 — durable import intent and duplicate preflight

[Открыть раздел](ASR_VOSK_HISTORY_M30_M40.md#m31--durable-import-intent-and-duplicate-preflight)

## M32 — isolate ASR recovery failure and bound archive allocations

[Открыть раздел](ASR_VOSK_HISTORY_M30_M40.md#m32--isolate-asr-recovery-failure-and-bound-archive-allocations)

## M33 — read-only diagnostics and explicit queue quarantine

[Открыть раздел](ASR_VOSK_HISTORY_M30_M40.md#m33--read-only-diagnostics-and-explicit-queue-quarantine)

## M34 — partial catalog and transcript search

[Открыть раздел](ASR_VOSK_HISTORY_M30_M40.md#m34--partial-catalog-and-transcript-search)

## M35 — portable authenticated archive backup core

[Открыть раздел](ASR_VOSK_HISTORY_M30_M40.md#m35--portable-authenticated-archive-backup-core)

## M36 — Android SAF export and verification

[Открыть раздел](ASR_VOSK_HISTORY_M30_M40.md#m36--android-saf-export-and-verification)

## M37 — generation-based archive restore

[Открыть раздел](ASR_VOSK_HISTORY_M30_M40.md#m37--generation-based-archive-restore)

## M38 — generation switching and completed P2P verification

[Открыть раздел](ASR_VOSK_HISTORY_M30_M40.md#m38--generation-switching-and-completed-p2p-verification)

## M39 — emergency saved generation recovery and vault storage

[Открыть раздел](ASR_VOSK_HISTORY_M30_M40.md#m39--emergency-saved-generation-recovery-and-vault-storage)

## M40 — exact readback and optional deep verification

[Открыть раздел](ASR_VOSK_HISTORY_M30_M40.md#m40--exact-readback-and-optional-deep-verification)

## M157. Проверка загрузки и докачки

Обычные тесты работают без сети. Для проверки с оригинальными файлами укажите существующий временный каталог, в котором доступно не меньше 750 МБ. Установите зависимости сборки по README. При запуске тестов будет скачано около 1,2 ГБ с Hugging Face и его сети доставки, alphacephei.com и media.xiph.org.

```bash
mkdir -p "$PWD/.build/model-tests"
DPCALL_LIVE_MODEL_DIR="$PWD/.build/model-tests" \
./gradlew :app:testDebugUnitTest --rerun \
  --tests '*LiveModelDownloadTest' --tests '*AsrDownloadUiTest'
```

Первый тест использует сетевой клиент приложения и LocalModelShelf. Для Vosk RU, Vosk Speaker, RNNoise, Qwen3 Q4 и Q8 он останавливает передачу после первого МиБ, заново открывает хранилище, проверяет смещение запроса и HTTP 206, докачивает файл и сверяет SHA-256. Временный каталог каждой модели удаляется после проверки. Второй тест использует экран «Модели» в Robolectric. Он проверяет сообщения об ошибках и сценарий скачивания русской модели с подтверждением, отменой и продолжением.

На телефоне дополнительно проверьте сворачивание приложения при загрузке, повторный запуск после закрытия, переход с Wi-Fi на мобильную сеть, немедленную отмену и отказ в условиях дефицита места. Для проверки размера сохранённой части достаточно вернуться на экран нужной модели.
