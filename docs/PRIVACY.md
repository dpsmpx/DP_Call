# Политика конфиденциальности DP Call / Privacy Policy

*Описание обработки данных для линии 2.1 / Data handling in the 2.1 series.*

## Русский

DP Call не имеет собственных серверов, учётных записей, аналитики и рекламы.
Разработчик не получает и не хранит никаких данных пользователей.

**Что хранится на вашем устройстве**

- ключ пользователя (секретная часть — под защитой Android Keystore) и ваш код;
- контакты: имя и код, которые вы ввели сами;
- журнал звонков (последние 100 записей);
- настройки и, если приложение аварийно завершалось, журнал ошибок.

Данные приложения исключены из системного резервного копирования. Удаление приложения очищает его внутренние файлы. Экспортированные копии, файлы в выбранной папке и данные, переданные в системные контакты, остаются в соответствующих хранилищах. Android может синхронизировать их согласно настройкам выбранного аккаунта.

**Копия кода и контактов** создаётся по вашему запросу в выбранном через Android месте. Файл содержит секретный ключ и контакты DP Call, зашифрованные вашим паролем. Выбранный сервис хранения может синхронизировать файл. В M172 приложение повторно читает файл после записи. При проверке перед восстановлением данные открываются в памяти. Окна ввода пароля и просмотра копии запрашивают защиту Android от снимков экрана.

**Архив и записи.** Запрос и согласие на запись интернет-звонка передаются собеседнику. Записи, расшифровки, их версии, названия, заметки, закладки, цитаты и задачи могут храниться в защищённом архиве на устройстве. Пользователь сам выбирает файлы для импорта и место экспорта. Копия ключа и контактов с паролем создаётся отдельно от копии архива. Экспортированные аудио и текст могут оказаться открытыми для других приложений.

**Модели и звук.** По запросу приложение скачивает публичные веса Vosk, RNNoise и Qwen3 с серверов проекта модели или сети доставки файлов. Источники, включая Alpha Cephei, Xiph и Hugging Face, видят сетевой адрес и запрос файла. Загрузка может оставить частичный файл для продолжения. Можно импортировать подходящий файл вручную. Сигналинг через Tor не распространяется на этот трафик. При локальной обработке аудио и тексты не передаются поставщику модели. График голоса строится по потоку без сохранения файла волны. Отдельные возможности SIM с root требуют явного выбора и разрешения на устройстве.

**Поиск в архиве разговоров.** Приложение сохраняет текст запроса и выбранные фильтры только по команде «Сохранить текущий запрос». Зашифрованный список входит в создаваемую вами резервную копию архива. Удаление запроса не изменяет ранее созданные копии. Результаты поиска и позиция в списке остаются в памяти сеанса. Для поиска и сохранения запросов приложение не обращается к сети.

**Звонки через SIM (с 2.1.0-rc2)**

Если вы назначите DP Call приложением «Телефон», Android Telecom передаст ему состояние системных вызовов и доступные сведения о звонящем. Для исходящих вызовов требуется разрешение на звонки (`CALL_PHONE`). При выборе другой звонилки DP Call передаёт ей введённый номер для подтверждения. Сотовый оператор обрабатывает номера и голосовой трафик по условиям вашего тарифа. На эти звонки не распространяются Tor и сквозное шифрование DP Call.

Для импорта системного журнала нужны роль звонилки и разрешение на чтение журнала (`READ_CALL_LOG`). При открытии предпросмотра приложение читает идентификатор записи, дату, длительность, тип звонка и номер, если Android разрешает его показать. Выбранные записи попадают в локальный зашифрованный архив после подтверждения. Импорт не изменяет журнал Android. Удаление DP Call не удаляет системный журнал и данные оператора. Фильтрация звонков включается отдельно.

**Что передаётся по сети для интернет-звонков**

- *Релеям Nostr* (публичные серверы третьих лиц, список в настройках) — зашифрованные
  сообщения о вызове. Релей видит ваш IP-адрес, обезличенный тег получателя, время и
  размер сообщения. Он не видит ваш код, код собеседника, кто кому звонит и параметры
  соединения. Сообщения о вызове не хранятся. Исключение — отметка о пропущенном звонке:
  если адресат был не в сети, она в таком же зашифрованном виде хранится на релеях до
  48 часов, чтобы он узнал о звонке. Отметки отключаются в настройках.
- *GitHub* — раз в сутки запрос номера последней версии приложения (api.github.com).
  GitHub видит ваш IP-адрес; никаких сведений о вас или устройстве запрос не содержит.
  Проверка отключается в настройках. Новую версию скачивает ваш браузер, когда вы
  нажимаете «Скачать».
- *STUN/TURN-серверам* (публичные серверы третьих лиц или ваш собственный TURN) —
  служебный обмен для установления соединения; они видят ваш IP-адрес. Если прямое
  соединение невозможно, зашифрованный звук идёт через TURN-сервер; расшифровать его он
  не может.
  Для плашки готовности приложение иногда (при открытии и после смены сети, не чаще раза
  в 10 минут) спрашивает у тех же серверов адреса без звонка — так же, как при звонке.
- *Собеседнику* — ваш IP-адрес (это свойство прямого соединения) и звук разговора,
  зашифрованный DTLS-SRTP. Чтобы скрыть IP, используйте VPN.

- *Яндексу* (ya.ru) — только когда ни один релей не отвечает дольше 15 секунд: приложение
  проверяет, открывается ли сайт из «белых списков», чтобы объяснить, почему нет связи.
  Яндекс видит ваш IP-адрес и сам запрос, больше ничего. При включённом Tor эта автоматическая проверка отключена.
- *Подробный тест сети* — только по вашей кнопке: соединяется с релеями, STUN- и
  TURN-серверами и ya.ru; отчёт отправляете вы сами, IP-адресов в нём нет.

**Встроенный Tor** при новой установке выключен. Если его включить, обмен с релеями и проверка обновлений идут через сеть
Tor — релеи и GitHub видят адрес выхода Tor вместо вашего. С мостами Tor также соединяется
с выбранными мостами (встроенными мостами Tor Browser или вашими). К STUN/TURN-серверам и
собеседнику звук идёт мимо Tor, как описано выше.

**Разрешения**

С вашего согласия DP Call может показывать окно входящего вызова поверх других приложений на разблокированном телефоне. Специальный доступ «Поверх других приложений» можно отозвать в настройках Android. Окно не считывает содержимое других приложений.

Микрофон — для разговора; уведомления — для входящих звонков; устройства поблизости —
для Bluetooth-гарнитур; камера — только для сканирования QR-кода контакта; работа в фоне —
чтобы принимать звонки. Разрешения на установку приложений у DP Call нет.

**Журнал ошибок** отправляется только вами вручную через кнопку «Отправить журнал ошибок».

Вопросы: <https://github.com/dpsmpx/DP_Call/issues>.

**Опциональные комнаты Телемоста/VK (1.4.0+).** Выключены по умолчанию. Сервис комнаты видит IP, участников, время и объём трафика,
но звук защищён DTLS-SRTP, а пакеты транспорта — ключом пары кодов DP Call.
Сигналинг Nostr, публичные ICE-проверки и проверка обновлений приостанавливаются.
Tor в этом режиме приостановлен: подключение к сервису идёт напрямую.
Ошибка не включает запасной прямой маршрут. Выход возвращает прежние настройки.
Ссылка комнаты и данные гостевой сессии живут в памяти и не записываются в журнал.
[Инструкция и ограничения](ROOM_CALLS.md).

## English

DP Call has no servers of its own, no accounts, no analytics and no ads.
The developer does not receive or store any user data.

**Stored on your device**

- your key (the secret part is protected by the Android Keystore) and your code;
- contacts: the names and codes you entered;
- call history (the last 100 entries);
- settings and, if the app has crashed, an error log.

App data is excluded from Android system backups. Uninstalling removes app-private files. Exports, files in selected folders and data sent to Android Contacts remain in their respective stores. Android may sync them according to the selected account settings.

**Code and contacts backup.** You can save the secret key and DP Call contacts in a password-encrypted file through the Android document picker. The storage provider you choose may sync the file. M172 reads the file back after saving. Restore previews open the data in memory. The password and preview dialogs request Android screenshot protection.

**Archive and recordings.** Recording requests and consent are exchanged with the other party. Audio, transcripts and their versions, labels, notes, bookmarks, quotations and tasks can be stored in a protected local archive. You choose the import and export locations. Password-protected identity and contact backups are separate from archive backups. Exported audio and text may be readable by other apps.

**Models and audio.** Optional downloads fetch public Vosk, RNNoise and Qwen3 weights. Providers including Alpha Cephei, Xiph, Hugging Face and their delivery networks see your network address and file request. Partial downloads may be kept for resuming. You can import the expected files manually. The Tor signaling setting does not cover downloads. On-device inference does not send audio or text to model providers. Live waveform display does not create waveform files. Optional root features for SIM calls require explicit selection and device authorization.

**Call archive searches.** The app stores query text and filters only when you choose “Save current search”. The encrypted list is included in archive backups you create. Deleting a search leaves previous backups unchanged. Search results and scroll position stay in session memory. Searching and saving searches require no network requests.

**SIM calls (from 2.1.0-rc2)**

If you set DP Call as your default phone app, Android Telecom shares system call state and available caller details with it. Outgoing calls require phone permission (`CALL_PHONE`). If you choose another dialer, DP Call passes the entered number to that app for confirmation. Your carrier handles phone numbers and voice traffic under your plan. Tor and DP Call end-to-end encryption do not cover carrier calls.

Importing the Android call log requires the default phone role and call log permission (`READ_CALL_LOG`). When you request a preview, DP Call reads the row ID, date, duration, call type and number when Android allows it to be displayed. Selected entries are saved in the local encrypted archive after confirmation. Importing leaves the Android log unchanged. Uninstalling DP Call does not erase the system log or carrier records. Call screening is enabled separately.

**Sent over the network for internet calls**

- *Nostr relays* (public third-party servers, listed in Settings) receive encrypted call
  requests. A relay can see your IP address, an anonymized recipient tag, the time and the
  size of the message. It cannot see your code, the other person's code, who is calling
  whom, or the connection details. Call requests are not stored. The exception is a
  missed-call note: if the recipient was offline, it is kept on the relays, encrypted the
  same way, for up to 48 hours so that they learn about the call. The notes can be turned
  off in Settings.
- *GitHub* is asked once a day for the latest version of the app (api.github.com). GitHub
  can see your IP address; the request contains nothing about you or your device. The
  check can be turned off in Settings. A new version is downloaded by your browser when
  you tap “Download”.
- *STUN/TURN servers* (public third-party servers or your own TURN) take part in
  connection setup and can see your IP address. If a direct connection is impossible, the
  encrypted audio is relayed through the TURN server, which cannot decrypt it.
  For the readiness banner the app occasionally (on opening and after a network change,
  at most every 10 minutes) asks the same servers for addresses without a call, exactly as
  a call does.
- *The other party* learns your IP address (inherent to a direct connection) and receives
  the audio, encrypted with DTLS-SRTP. Use a VPN to hide your IP address.

- *Yandex* (ya.ru) — only when no relay has answered for 15 seconds: the app checks whether
  a whitelisted site opens, to explain why there is no connection. Yandex sees your IP
  address and the request, nothing else. This automatic check is disabled when Tor is enabled.
- *The detailed network test* — only when you tap it: it connects to the relays, STUN and
  TURN servers and ya.ru; you share the report yourself, and it contains no IP addresses.

**Built-in Tor** is off on new installations. When enabled, relay traffic and the update check go through the Tor
network, so relays and GitHub see a Tor exit address instead of yours. With bridges, Tor
also connects to the chosen bridges (Tor Browser's built-in ones or yours). Audio to STUN/TURN
servers and to the other party does not go through Tor, as described above.

**Permissions**

With your consent, DP Call can display incoming call controls over other apps on an unlocked phone. You can revoke “Display over other apps” in Android settings. The call window does not read other apps’ content.

Microphone — to talk; notifications — for incoming calls; nearby devices — for Bluetooth
headsets; camera — only to scan a contact's QR code; background work — to receive calls.
DP Call has no permission to install apps.

**The error log** is shared only by you, manually, with the “Share the error log” button.

Questions: <https://github.com/dpsmpx/DP_Call/issues>.

## Optional Telemost / VK rooms (1.4.0+)

DP Call offers an optional, disabled-by-default third-party guest room
for signaling and encrypted voice packets. The service sees participants, IP
addresses, timing and traffic volume; DP Call retains end-to-end DTLS-SRTP and
adds pair-key authenticated encryption around the carrier packets. No automatic
public relay, STUN/TURN fallback or update check runs while this mode is selected, including after a room failure. Leaving restores
the previous regular signaling settings. Tor is paused during room mode;
connections to the room service are direct and expose the IP to that service. Room links
and guest authentication credentials are not written to the app log. Session
configuration is kept in memory. See [setup and limitations](ROOM_CALLS.md)
and [implementation/licensing](../carrier/UPSTREAM.md). SMS signal exchange is
signed, but SMS contents (including ICE addresses) are not encrypted.
