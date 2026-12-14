# TEL-06 — локальные снимки базы фильтрации (M87)

Формат DPCALL-SPAM-1: UTF-8 без BOM, LF, не более 256 КиБ. Заголовки в указанном порядке, затем пустая строка и уникальные канонические международные номера (с +, минимум 7 цифр, максимум 5000 записей). SHA-256 вычисляется по точным байтам payload, включая завершающий LF, если он имеется.

```text
DPCALL-SPAM-1
source: Publisher name
url: https://example.org/dataset
license: License identifier
version: 2026-12-13
coverage: Region or scope
attribution: Publisher attribution
sha256: <64 lowercase hex characters>

<canonical international numbers, one per line>
```

Это описание формата, не готовая база и не подтверждение лицензии. При импорте приложение показывает метаданные и хеш, требует подтверждения права использования. Хеш из самого файла проверяет целостность payload, не подлинность издателя; для будущей загрузки нужен независимый доверенный manifest с pinned SHA-256. Нет автоматического скачивания и поставляемых номеров.

Новый снимок устанавливается атомарно отдельно от ручных правил, по умолчанию выключен; предыдущий хранится для одного отката (откат также выключает базу). Удаление обоих снимков требует подтверждения и не удаляет ручные правила. Активная база применяется только при включённом screening и удерживаемой роли, с приоритетом ручного ALLOW/BLOCK. Неизвестный emergency/скрытый номер/ошибка/таймаут => allow. Повреждённая база не участвует, ручные правила продолжают работать. Системная блокировка Android независима. Импорт через SAF, без сохранения URI или сетевой передачи номеров. 15 JVM регрессий, CI pending, физическая приёмка NOT RUN.

Следующий этап: юридическая проверка конкретных источников, проверяемый независимый manifest и opt-in GitHub download; не публиковать частные номера или утечки.

## M88 — независимая фиксация снимков

[Оценка источников и каталог](SCREENING_DATASET_SOURCES.md). Доступных проверенных снимков пока нет. Локальный импорт сохранён.

## M99 — долговечность хранения

M99: both screening stores now use independent versioned bounded AtomicFile snapshots in noBackupFilesDir; whole-frame SHA-256, strict parsing, serialized reads/writes, fsync and exact read-back. Read-only legacy fallback only when no new snapshot exists; explicit dataset removal commits empty state, does not resurrect old preferences. Corrupt manual rules fail open and are preserved. Manual edits reject stale state. 14 JVM + 4 Robolectric methods; four physical QA cases NOT_TESTED. M98 CI pending at branch start, M99 stacked without promoting unchecked code.

SHA-256 проверяет случайное повреждение, не заменяет подпись источника или шифрование. Старые SharedPreferences не удаляются: это резерв исходных данных при миграции, но не используются поверх существующего нового снимка. Файл отсутствует до первого подтверждённого изменения. Сбой записи или проверки чтения не считается успехом. Android AtomicFile обеспечивает замену снимка, но испытание внезапного отключения питания на устройстве ещё не проведено. Ручные правила хранятся отдельно. При явном удалении базы записывается пустое состояние (tombstone), а не удаляется файл. Каталог источников остаётся пустым до подтверждения прав и качества.
