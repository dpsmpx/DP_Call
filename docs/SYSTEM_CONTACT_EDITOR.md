# TEL-06 — системный редактор контактов (M89)

В M170 откройте «Тел. книга» → «Контакты Android». В RC6 начните с «Телефонные контакты». Доступны действия: создание контакта через ACTION_INSERT, выбор конкретного системного контакта через PickContact и отдельное подтверждение ACTION_EDIT. В локальной карточке «Копировать в контакты Android» открывает новый черновик с подтверждёнными именем и номером, без P2P-ключа, групп, избранного или других приватных полей. Пользователь выбирает доступный аккаунт и редактирует поля в штатном приложении контактов. Android управляет read-only, конфликтами, дубликатами и правилами синхронизации аккаунта; DP Call не утверждает, что все OEM предоставляют одинаковый выбор. Номер сам по себе никогда не идентифицирует запись для перезаписи.

URI выбора допускает только обычный Contacts Provider content://com.android.contacts/contacts/{id} или lookup URI; исключены data/raw/phone_lookup, другие authority, query, fragment и некорректные ID. Нет сохранения URI, прямых записей в provider, новых разрешений или автоматической привязки P2P. Отмена и возврат из editor не считаются подтверждённым сохранением. Повторный scan импортирует новые точные номера по прежним правилам, не перезаписывает существующие локальные записи. 13 JVM методов; Android/OEM QA NOT RUN.

Приёмка: локальный/Google/другой аккаунт, read-only и несколько raw contacts, конфликт/дубликат, SIM при поддержке системного editor, отмена picker/editor, отсутствующий handler, смена контакта, импорт после сохранения. API: https://developer.android.com/identity/providers/contacts-provider/modify-data и https://developer.android.com/guide/components/intents-common.

## CI

M86 исходный 49142859273 SUCCESS; повтор того же SHA 49147219562 отказал на Maven Central 429 (nativeruntime-dist-compat:1.0.16). M89 отдельно восстанавливает/сохраняет существующий артефакт перед тестами и разрешает его через обычный Gradle, не меняет версию Robolectric и не пропускает lint/tests. Первичная загрузка по-прежнему зависит от доступности Maven; CI pending.

M100: local import and edit actions now use exact transaction snapshots; native contact editor remains explicit and does not claim persistence from RESULT_OK. Physical account selection/read-only/conflict acceptance remains pending.
