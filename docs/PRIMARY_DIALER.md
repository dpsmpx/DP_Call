# M95 — DP Call как основная системная звонилка

Приоритет владельца от 2026-12-14: основная ROLE_DIALER, собственный интерфейс всех обычных SIM-вызовов; companion только дополнительно. DP Call использует Android Telecom/InCallService, а не стороннюю звонилку для обычного вызова при удерживаемой роли. Экстренные вызовы Android маршрутизирует по платформенным правилам; не удалять предустановленный аварийный dialer до реальной приёмки.

## Сборки

- Единый debug APK с Tor содержит полный dialer manifest и BuildConfig capability по умолчанию (без -PexperimentalDialer; прежний флаг оставлен совместимым).
- PR CI: один release-кандидат с -PsystemDialer=true, проверка фактического APK manifest: базовый package, ACTION_DIAL пустой и tel, protected InCallService, protected screening, CALL_PHONE/READ_CALL_LOG, сохранение P2P foreground service, запрет privileged audio/WRITE_CALL_LOG. PR APK подписан публичным тестовым ключом и доступен только как артефакт проверки.
- Обычный production release без флага пока legacy gated; перевод после физической приёмки и разрешённого процесса публикации. LLM isolated QA debug по-прежнему без роли, LLM не попадает в обычные APK.
- Не запрашивать роль при старте. В role-capable сборке контакт/номер открывает внутренний keypad даже до активации роли; главное действие открывает setup, отдельное действие явно открывает другую звонилку (companion), только если роль не удерживается. Когда роль удерживается, внешний handoff запрещён. Экстренные вызовы через Telecom; не пытаться обходить платформу.
- Scoped contact token сохраняет marker на Intent, а одноразовый токен потребляется в памяти; recreation/process death/replay не преобразуются в обычный keypad. 
- M94 compile fix: kotlinx.coroutines.launch. 11 Python manifest contract regression methods. CI pending.

## Приёмка

Проверить реальные входящие и исходящие SIM1/2, блокировку экрана, уведомления, DTMF, удержание/конференцию, mute/аудиомаршрут, историю, отозванную роль, P2P overlap, разрешения, emergency только в согласованной лаборатории, восстановление прежней роли. OEM capture/stock recording и companion отдельно. Android role не гарантирует privileged audio. Physical QA NOT RUN. Не считать CI доказательством работы на телефоне. Следующий функциональный блок: TEL-05 явное предварительное согласие и строго ограниченный автоматический fallback; исключить неизвестный тариф, неоднозначное завершение, параллельный вызов. 

M96: complete M95 build CI SUCCESS; automatic SIM→P2P scoped technical-only candidate implemented ([условия](SIM_REVERSE_FALLBACK.md#m96--ограниченный-автоматический-повтор)). Auto paid SIM remains disabled due to unknown tariff. Physical acceptance pending.

M97: [pre-approved forward SIM retry](AUTOMATIC_FORWARD_FALLBACK.md), disabled by default; no unknown-cost authorization without explicit per-call agreement. Full device acceptance pending.
