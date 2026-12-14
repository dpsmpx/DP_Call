# TEL-05 — выбор маршрута контакта (M81)

Требование: [Телефония и запись](CALL_ARCHIVE_TZ_RECORDING.md), TEL-05.

## Реализовано
- Основная кнопка вызова объединённого контакта открывает явный выбор одного маршрута. Пять режимов: P2P-only, SIM-only, prefer P2P/SIM, automatic recommendation. Общая настройка и override идентичности (код и createdAt), по умолчанию prefer P2P. Отмена override возвращает общую настройку.
- Автоматический режим **рекомендует** порядок, исходя из наблюдаемой готовности сигнализации, не гарантирует соединение и не инициирует звонок самостоятельно. В строгих режимах альтернативный транспорт не предлагается в этом диалоге.
- Только точные локальные номера с одобренной привязкой к действующему контакту; дубликаты, устаревшие связи, service codes, неканонические номера исключаются. Перед действием повторно прочитать телефонную книгу, проверить текущий контакт, режим и занятость P2P/managed SIM. Один выбор; SIM открывает существующий SystemDialer для окончательного подтверждения. Нет передачи телефонного номера в P2P/Nostr.
- UI RU/EN, без новых зависимостей или привилегий. 12 JVM методов тестируют политику. CI ожидается.
 
## Ограничения
Пока охватывает основную кнопку объединённой карточки в общей директории. Явные кнопки P2P/номера, история, отдельная звонилка и экстренные вызовы сохраняют прежнее поведение. Режимы не являются глобальным запретом транспорта. Наличие номера не доказывает SIM-доступность. Выбор SIM/PhoneAccount и фактический вызов — действующий системный flow; проверка тарифов и роуминга, охват остальных точек входа, безопасный fallback OFF/предложить/auto после завершения первой попытки остаются следующими задачами. Никакого автоматического повторного вызова или переключения в разговоре. Физическая приёмка NOT RUN.

Приёмка: два связанных контакта/несколько номеров, смена режима/override, удаление связи при открытом диалоге, занятый звонок, неготовая сигнализация, отмена/отказ системной звонилки. Убедиться, что ни один выбор не запускает два транспорта. Проверять только согласованные тестовые номера, не реальные экстренные службы.

## M82 — история и предложение альтернативного транспорта

Выбор маршрута теперь применяется также к сохранённым P2P-контактам в фильтре P2P и повторным вызовам из журнала для известных контактов. Неизвестный абонент в журнале сохраняет явный P2P-вызов; уведомления, room и прямые кнопки номера пока без изменений. Глобальный режим по умолчанию prefer P2P, предложение SIM после технического отказа ON, можно отключить. Только реальный терминальный ICE/DTLS отказ до соединения ставит отметку, после releaseResources; отмена, входящий, busy/reject, отказ микрофона и потеря связи после соединения не ставят. Идентификатор и createdAt фиксируются при старте, generation и точный terminal snapshot проверяются перед действием; новый звонок, удалённая/изменённая привязка, закрытый экран, блокировка, room, занятый managed SIM или P2P-only отменяют предложение. Действие открывает системную звонилку с явным номером, не placeCall. Роуминг/тарификация предупреждаются, не угадываются. 12 новых JVM регрессий; CI M82 pending, устройство NOT RUN. Выбор конкретной SIM и автоматический fallback остаются открытыми.

## M83 — предварительный выбор SIM/PhoneAccount

M81 (49133663764), M82 (49135109350) and structural integration (49133296537) full CI SUCCESS. M83 adds an explicit refresh/selection on the existing experimental default dialer keypad (API29+). Enumerate only enabled call-capable SIM-subscription accounts supporting tel; default-dialer role is rechecked and no extra permission is requested. Unknown/unavailable emergency classification, emergency numbers, service codes, API26–28 and companion mode retain the unforced Android route. A token is ephemeral and scoped to the exact input/foreground epoch/role, consumed once against the unchanged live account list. No persisted SIM IDs, no change of Android default, no implicit retry or conversion of invalid choice into a default call. A stale selection needs refresh or an explicit system-route selection. Existing Telecom SELECT_ACCOUNT handling remains. 14 JVM regression methods; CI pending. Physical dual-SIM/eSIM/removal/role/permission and OEM acceptance NOT RUN. Account label is not a verified slot or tariff. Android references: https://developer.android.com/reference/android/telecom/TelecomManager and https://developer.android.com/reference/android/telephony/TelephonyManager#isEmergencyNumber(java.lang.String). Never test with real emergency calls.

## M90 — входные точки и актуальность маршрута

Уведомление «перезвонить» открывает явную карточку кода, не инициирует вызов. Сохранённые контакты из QR/найденного кода/carrier проходят chooser; неизвестные могут явно выбрать P2P, только если код по-прежнему отсутствует в читаемой телефонной книге. Перед P2P повторно читается строгий snapshot, проверяются уникальная идентичность, действующий режим, свободная сессия, generation и foreground epoch. Запрос микрофона не продолжает исходящий звонок автоматически; после разрешения повторите выбор. Chooser и технический SIM fallback проверяют epoch после suspend, pause/resume не восстанавливает прежнее подтверждение. 14 JVM методов, CI pending, device QA NOT RUN. Обратный SIM fallback не реализован без достоверного terminal outcome.

## M91 — обратное предложение

[Условия управляемого SIM → P2P](SIM_REVERSE_FALLBACK.md). Внешний ACTION_DIAL не считается подтверждением результата; предложение отдельное, выключено по умолчанию.

## M93 — срок действия выбора SIM

PreDialChoiceSession живёт в пределах диалога, не зависит от момента recomposition. Редактирование номера, pause/stop, смена роли и запрос/результат разрешения синхронно инвалидируют токены и увеличивают revision. Старый callback не может обновить выбор или выполнить вызов; явная просроченная SIM остаётся помеченной как недоступная до явного выбора системной SIM либо нового аккаунта после обновления. Проверка актуального списка и точного номера в PreDialAccountSelection сохраняется. Service code по-прежнему требует отдельного подтверждения, экстренный номер передаётся только без навязывания аккаунта. 14 JVM методов, 5 Python регрессий ранней проверки апострофов; M92 ошибка AAPT исправлена. CI pending, device QA NOT RUN.
