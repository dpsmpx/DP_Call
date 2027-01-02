# Документация DP Call

[Проект и установка](../README.md) · [Что работает в 2.1](STATUS.md) · [Изменения](../CHANGELOG.md)

Если на телефоне установлен RC6, начните с [сопоставления экранов](USER_GUIDE.md). Здесь же собраны инструкции для интерфейса M170, [управления звонками M171](USER_GUIDE_CALLS.md#управление-из-фона) и [проверки копии M172](USER_GUIDE_SETTINGS.md#резервная-копия-и-перенос-на-другой-телефон). Номер этапа обозначает часть разработки. Версии APK и теги GitHub указаны отдельно.

## Пользователю

| Задача | Инструкции |
|---|---|
| Установка, обновление, обмен кодами | [Первые шаги](USER_GUIDE_SETUP.md) · [Руководство](USER_GUIDE.md) |
| Интернет и связь в фоне | [Звонки и журнал](USER_GUIDE_CALLS.md) · [Настройки и резервная копия](USER_GUIDE_SETTINGS.md) |
| Сеть | [Tor, мосты, TURN, диагностика](USER_GUIDE_NETWORK.md) · [Комнаты Телемоста и VK](ROOM_CALLS.md) |
| Вызовы через оператора | [Основная звонилка](PRIMARY_DIALER.md) · [Звук SIM](SIM_AUDIO.md) · [Ограничения Android](SIM_TELEPHONY.md) |
| Телефонная книга | [Импорт и номера](PHONE_CONTACTS.md) · [Редактор Android](SYSTEM_CONTACT_EDITOR.md) · [Привязка и маршруты](CONTACT_ROUTING.md) |
| Смена маршрута | [Из DP Call в SIM](AUTOMATIC_FORWARD_FALLBACK.md) · [Из SIM в DP Call](SIM_REVERSE_FALLBACK.md) |
| Нежелательные звонки | [Блокировка](CALL_BLOCKING.md) · [Фильтрация SIM](LOCAL_CALL_SCREENING.md) · [Формат списков](SCREENING_DATASET.md) · [Источники](SCREENING_DATASET_SOURCES.md) |
| Аудио и текст | [Архив и модели](USER_GUIDE_ARCHIVE.md) · [Текст и версии](USER_GUIDE_CALLS.md#как-выбрать-версию-расшифровки) · [Задачи](USER_GUIDE_CALLS.md#как-вернуться-к-реплике-из-задачи) |
| Обработка данных | [Конфиденциальность на русском и английском](PRIVACY.md) · [Безопасность](SECURITY.md) |

## Разработка, проверка и выпуск

| Область | Документы |
|---|---|
| Приоритеты | [План](ROADMAP.md) · [Задачи](../TODO.md) · [Сводка по версиям](STATUS.md) |
| Код | [Участие](CONTRIBUTING.md) · [Архитектура](ARCHITECTURE.md) · [Структура](STRUCTURE.md) |
| Интерфейс | [Стандарт и проверка](design/DESIGN.md) · [Карта компонентов](design/UI_INVENTORY.md) |
| Сигналинг | [ADR 001](adr/001-sdp-format.md) · [Формат SDP](design/SDP_FORMAT.md) · [ADR 002, Nostr](adr/002-relay-signaling.md) |
| Нативные зависимости | [Комнаты и Tor](../carrier/UPSTREAM.md) · [Адаптация WebRTC](../third_party/webrtc-java-patch/README.md) · [RNNoise](../native/rnnoise/README.md) |
| Запись | [Согласие](P2P_RECORDING_CONSENT.md) · [Захват PCM](P2P_PCM_CAPTURE.md) · [Зашифрованный журнал](P2P_PCM_JOURNAL.md) |
| Модели и задачи | [Vosk](ASR_VOSK.md) · [Qwen и эталонный запуск](LOCAL_LLM_REFERENCE.md) · [Происхождение компонентов задач](TASKS_REUSE.md) |
| Измерения | [Стенд звука](../scripts/voice-benchmark/README.md) · [Измерения M155](VOICE_BENCHMARK_M155.md) · [Оптимизация](OPTIMIZATION.md) |
| Приёмка на устройстве | [Форма отчёта](DEVICE_ACCEPTANCE_RECORD.md) · [Сценарии телефонии](EXPERIMENTAL_DIALER_QA.md) · [Модели ARM64](LLM_DEVICE_ACCEPTANCE.md) |
| Дистрибуция | [Выпуск и подпись](RELEASING.md) · [Информация о лицензиях](ABOUT_LICENSES.md) · [Переход на GPL](LICENSE_TRANSITION.md) |

## Требования

[Базовое ТЗ](TZ.md) и [расширение для SIM и архива](CALL_ARCHIVE_TZ.md) сохраняют исходную нумерацию. Части расширения описывают [основу](CALL_ARCHIVE_TZ_FOUNDATION.md), [запись и телефонию](CALL_ARCHIVE_TZ_RECORDING.md), [распознавание и анализ](CALL_ARCHIVE_TZ_INTELLIGENCE.md), [приёмку](CALL_ARCHIVE_TZ_ACCEPTANCE.md) и [согласованные решения](CALL_ARCHIVE_TZ_DECISIONS.md). Техническое требование может оставаться открытым даже при наличии работающего экрана.

## История и материалы отдельных этапов

Результаты в этом разделе относятся к указанным ревизиям. Для оценки готовности используйте [текущую сводку](STATUS.md) и журнал приёмки конкретной сборки.

- [План M01–M80](history/ROADMAP_M01_M80.md) · [Интеграция 10 декабря 2026](INTEGRATION_CHECKPOINT_2026-12-10.md) · [Пробелы M125](ACCEPTANCE_GAPS_M125.md) · [Сверка M142](REQUIREMENTS_M142.md).
- [Этапы архива](CALL_ARCHIVE_MVP.md) · [A–H](CALL_ARCHIVE_MVP_A_H.md) · [I–K11](CALL_ARCHIVE_MVP_I_K11.md) · [K12–M6](CALL_ARCHIVE_MVP_K12_M6.md).
- Vosk · [G–J](ASR_VOSK_HISTORY_G_J.md) · [M19–M29](ASR_VOSK_HISTORY_M19_M29.md) · [M30–M40](ASR_VOSK_HISTORY_M30_M40.md).
- Телефония · [K3–M7](SIM_TELEPHONY_HISTORY_K3_M7.md) · [M8–M16](SIM_TELEPHONY_HISTORY_M8_M16.md) · [M17–M20](SIM_TELEPHONY_HISTORY_M17_M20.md).
- Проверки звонилки · [Основа](EXPERIMENTAL_DIALER_QA_FOUNDATION.md) · [M45–M57](EXPERIMENTAL_DIALER_QA_M45_M57.md) · [M58–M64](EXPERIMENTAL_DIALER_QA_M58_M64.md) · [M65–M72](EXPERIMENTAL_DIALER_QA_M65_M72.md).
- Локальная генерация · [M66–M71](LOCAL_LLM_REFERENCE_M66_M71.md) · [M72–M76](LOCAL_LLM_REFERENCE_M72_M76.md) · [M77–M80](LOCAL_LLM_REFERENCE_M77_M80.md).
- Дистрибуция · [Исследование RuStore](RUSTORE_REVIEW.md) и [план адаптации](RUSTORE_RELEASE_PLAN.md) отложены. [F-Droid](FDROID.md) и [текст старой заявки](fdroid/MERGE_REQUEST.md) относятся к отменённой публикации.

Проверка внутренних ссылок и актуальности указателя Compose выполняется из корня командой `python3 scripts/check-docs.py`.
