# TEL-06 — локальная фильтрация вызовов (M84)

Требование: [ТЗ телефонии](CALL_ARCHIVE_TZ_RECORDING.md), TEL-06.

## Реализовано
- Экран Settings → Unwanted incoming calls в experimentalDialer Android 10+. Отдельный системный ROLE_CALL_SCREENING (не требует роли звонилки), затем отдельная настройка enable, OFF по умолчанию. Отказ/отзыв роли делает правила неактивными. Прежняя настройка сохраняется, пока пользователь явно не отключит её; запрос роли сам не включает новый список.
- Локальные ручные правила BLOCK / ALLOW / удаление. Одна запись на нормализованный точный номер, минимум 7 цифр, максимум 1000 записей. Без эвристики префиксов, внешнего lookup и импортированных баз. Разрешение заменяет ручную блокировку; будущие базы пока не подключены.
- Приватный атомарный SharedPreferences snapshot, без записи номеров в лог, без сетевых вызовов или новых runtime permissions. Нечитаемый snapshot не перезаписывается, блокировка не применяется.
- Только входящие вызовы с видимым tel-номером, явной локальной блокировкой, активной ролью и доказанным non-emergency от Android. Ошибка/unknown классификации, короткий/service код, скрытый номер или просрочка локального решения => allow. IO выполняется вне main, ответ по умолчанию через 1500 ms (Android даёт 5 секунд), один ответ на вызов. Системный журнал и уведомления не скрываются. P2P не меняется.
- Экспериментальный manifest: защищённый BIND_SCREENING_SERVICE и non-exported UI; обычный APK не объявляет ни сервис, ни экран. CI проверяет оба merged manifest. 15 JVM регрессий, RU/EN, device QA cases без фиктивного PASS.

## Ограничения и приёмка
Android сам определяет какие вызовы передаются screening, включая ограничение для системных контактов без READ_CONTACTS. Никаких гарантий универсальной блокировки, подлинности caller ID или emergency classification. Протестировать два согласованных номера, exact matching, role grant/denial/revoke, OFF, BLOCK/ALLOW/delete, системный журнал, hidden/short/service, аварийный сценарий только в разрешённой лаборатории. Проверить холодный запуск и таймаут. Физические проверки NOT_TESTED. Системная база BlockedNumberContract и внешние лицензированные базы остаются следующими этапами. Источники: https://developer.android.com/reference/android/telecom/CallScreeningService и https://developer.android.com/reference/android/telephony/TelephonyManager#isEmergencyNumber(java.lang.String).
