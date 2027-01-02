# Проверка локальных моделей в едином приложении M152

Для текущего интерфейса используйте «Настройки → Локальные модели → Конспекты и анализ». В расшифровке выберите «Правка, анализ и экспорт → Конспекты и анализ». Проверьте доступность Q4 и Q8 раздельно, сохранение исходных цитат, отмену и закрытие архива при уходе из приложения. [Статус](STATUS.md) · [Установка](USER_GUIDE_CALLS.md#как-установить-модель).

Используйте синтетические записи без частных данных. Проверяйте один и тот же подписанный APK с Tor, SIM и локальным движком. Старые отчёты M80 относятся к другому интерфейсу и не подтверждают приёмку M152.

1. На Android 11 и на актуальной версии Android с ARM64 откройте «Настройки» → «Локальные AI-модели». Проверьте отмену до начала скачивания, прерывание, продолжение и удаление частичного файла. Импортируйте файл с неверной контрольной суммой и убедитесь, что он не запускается.
2. Установите Q4 и Q8. Отключите сеть. В тестовой расшифровке с репликами «Доставка стоит 500 рублей.» и «Доставка ожидается завтра.» задайте обеим моделям вопрос «Сколько стоит доставка?». Запишите модель, время, фактический выбор цитат и точность перехода к аудио. Проверьте также отсутствие ответа и ложные указания внутри текста.
3. Проверьте отмену во время загрузки весов и генерации, повторный запуск, сворачивание, блокировку, входящий звонок и восстановление интерфейса. Убедитесь, что процесс :local_inference завершился и результат не появился после повторной разблокировки.
4. Проверьте TalkBack, крупный шрифт и нехватку памяти без искусственного истощения ресурсов устройства. На 32-разрядной системе проверьте пояснение о несовместимости, работу с цитатами без модели, обычные звонки и Tor.

# Physical Android LLM QA (M80)

This is a manual acceptance process, not an automated device test. Only use the experimental debug builds. No private recordings, account details, phone numbers, device serials or other personal data. Obtain the APK, SHA256SUMS.txt and QA_REPORT.json from the same GitHub Actions artifact and verify its publisher/provenance independently. The report binds the checkout, APK and native library; a checksum does not authenticate the publisher. CI preflight checks actual APK signature, manifest and native packaging; it does not assert installation or device execution.

## Create one record per APK and device

Example Android 15 (SDK 35), standalone:
```sh
python3 scripts/llm-device-acceptance.py template --apk DP_Call-LLM-QA.apk --qa-report QA_REPORT.json --sdk 35 --output record.json
```
For the integrated APK use DP_Call-EXPERIMENTAL-LLM-debug.apk and its own QA report. Do not mix artifacts or merge observations. Fill OEM/version without identifiers. Use actual SDK (30+), ARM64. No automatic ADB, installation, model download or permission changes.

## Execute and record

- Verify isolated worker identity, no archive/network access, wrong digest refusal, low RAM refusal (only if safely reproducible; otherwise BLOCKED), cancel/background/rotation, worker death, watchdog and repeated runs. Never artificially exhaust device RAM or destabilize a personal device to force a test.
- Standalone: SAF read-only file and picker cancellation. Integrated: model shelf import/verify/remove, missing model refusal, no dialer role or signaling in the isolated worker.
- Run each of Q4/Q8 with RU, EN, UNKNOWN, INJECTION (8 runs). PASS here means a valid displayed execution, not a correct answer; copy EOS and narrow fixture match separately. Copy prompt/generated token counts, load/first/generation milliseconds, worker peak RSS KiB and available-before bytes exactly as displayed. If RSS/available is unavailable, use null. Do not estimate. Failed/blocked/not-tested runs leave metrics and quality flags null. Any outcome except NOT_TESTED requires a concise observation. Do not invent results.
- A valid output can fail the narrow quality check; it remains unresolved. A narrow match is not general answer correctness. Host results cannot fill Android records.

```sh
python3 scripts/llm-device-acceptance.py summarize --apk DP_Call-LLM-QA.apk --qa-report QA_REPORT.json --record record.json --output summary.json
```

Summary preserves exact artifact, SDK/ABI, counts, per-model execution and narrow quality and measured metrics; free-form observations and OEM/version are omitted. Outputs are create-only. No upload or production approval; manual evidence is not authenticated by this tool. Review observations locally for privacy. Keep separate records for each device and exact artifact revision. Physical acceptance remains NOT RUN until actually performed.
