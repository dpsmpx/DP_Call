# Оптимизация: инвентаризация O1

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

Критерии: отсутствие регрессий в стандартной/Tor/экспериментальной сборках, прежняя схема хранения и протоколы, те же гарантии отмены и авторизации. Не считать уменьшение исходника уменьшением RAM. Замеры до/после — отдельный воспроизводимый тест, CI и реальные устройства. Никаких новых зависимостей в O1.
