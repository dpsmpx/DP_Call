# Интеграционный контроль DP Call — 2026-12-10

Исторический срез интеграции на указанную дату. [Актуальная база и различия версий](STATUS.md) · [Текущий план](ROADMAP.md).

Проверка всех доступных веток и PR перед продолжением функциональной разработки. Canonical working branch: `docs/unified-dialer-call-archive-tz`, draft PR [#7](https://github.com/dpsmpx/DP_Call/pull/7). Базовый проверенный head `872a8ba2f60e16c1747fa37c88fedefe3d649511`; main `a16357c7e3176e280fa1745ff2a476daba872a42`. Состояние до настоящего контрольного коммита: working branch 12 commits ahead of main, main 0 ahead. Всего 8 веток, 1 открытый PR.

| Ветка | Head | Ahead/behind относительно H | Решение |
|---|---|---:|---|
| ccr-74b8b40a-6zmnx2 | 097c3b1 | 0/24 | Предок, уже включена |
| ccr-0258f2e9-1mm0cc | 849addaf | 0/35 | Предок, уже включена |
| ccr-364f788d-z8d69j | 50a17a8 | 0/47 | Предок, уже включена |
| feature/optional-room-calls | caa5309 | 0/16 | Предок, уже включена |
| fix/complete-tor-sources | 36428c8 | 2/15 | PR #6 merged, squash 94eded8 — предок; все 3 измененных файла побайтно совпадают с H |
| release/1.3.1 | 3f04936 | 7/23 | PR #4 merged, squash a9c71c0 — предок; заменен версией 1.4.0, PR #5 |
| main | a16357c | 0/12 | Предок |
| docs/unified-dialer-call-archive-tz | 872a8ba | 0/0 | Все пакеты A–H |

Исторический release/1.3.1 содержит отдельные direct/experimental flavors; текущий CHANGELOG 1.4.0 и RELEASING явно описывают их замену optional room mode в standard/tor. Его три-way diff включает 55 файлов, но squash commit PR #4 является предком. Старые flavors и более ранние варианты transport/CI/UI не возвращать. Сравнение blob SHA подтвердило идентичность неизмененных файлов и отсутствие изменений вне main в старом transport code. PR #6: carrier/UPSTREAM.md, carrier/build.sh, carrier/tor_dependencies.go.in идентичны; соответствующие исходники сохранены. Нет выявленных невлитых функциональных веток. Не удалять старые ветки и не вливать их повторно.

## Подтверждено до контрольной пересборки

- H run [48588490811](https://github.com/dpsmpx/DP_Call/actions/runs/48588490811): success, core tests, Android standard/tor unit tests и lint, assembleRelease, artifact upload. Go/AAR из кэша, а не свежие native tests. Release publish skipped. PR test key, не production key.
- APK artifact [16424543500](https://github.com/dpsmpx/DP_Call/actions/runs/48588490811/artifacts/16424543500): 208976665 bytes (включает две копии каждого APK и архив native sources, не размер одного APK). Tests artifact 16424702693; mapping 16425727419. SHA256 standard: 07264432bf0b2d1eaa1c3f6655fd10a98cbd17fb4c55689a8daf5c4bca86ff05; Tor: bf8ddd08f9a2acdb480918c25eeddbabc83819ef1e0cb057f0c5a6f7c288fd75. SHA256 опубликованы в логе CI, самостоятельно содержимое APK не скачивалось.
- main last run 43548197077: success.

## Контрольный commit

Поменять поколение carrier cache один раз: новая сборка Go и race tests, свежий AAR и corresponding sources. В workflow добавлены JUnit XML и фактические counts, две межмодульные JVM проверки, строгие проверки APK (SHA, apksigner exit code, package/version, обе ARM ABI, Vosk/JNA/Go и Tor только там где предусмотрен, ZIP CRC, source bundle). Убрано подавление ошибок apksigner. PR артефакты получают имя с PR/build номером и не дублируются под стабильными именами. Проверки подписи не доказывают безопасность публичного тестового ключа.

Новый CI проверяет контрольный commit. Main не изменяется, релиз не публикуется. Не считать APK установленным/проверенным на устройстве до физического теста. IntegrationTest использует детерминированный тестовый ASR, не настоящий native inference. Нужна проверка на Redmi Note 13 HyperOS: звонок P2P (включая Tor), импорт 150 MP3, seek, установка модели, локальный ASR русской речи, queue resume после блокировки, фильтр и переход к timestamp. Не реализованы собственная SIM-звонилка/запись, реальная диаризация, защищенное хранение задач, scheduled ASR, unified Tor, desktop. Продолжение пакета I только после контрольной проверки.

## Integration follow-up
48595212010 native race/build success, Android dependency resolution 429. Descendant PR #8 run 48598308436 SUCCESS (fresh native, tests/lint, APK and strict artifacts). I1 incorporated by ancestry. No physical smoke yet.
