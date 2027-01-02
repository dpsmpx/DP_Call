# Телефония, контакты и журнал

[К оглавлению](EXPERIMENTAL_DIALER_QA.md) · [Основная звонилка в 2.1](PRIMARY_DIALER.md) · [Отчёт на устройстве](DEVICE_ACCEPTANCE_RECORD.md)

## M45 — dial entry and consent lifecycle
M44 CI [48951691487](https://github.com/dpsmpx/DP_Call/actions/runs/48951691487) SUCCESS. Check a replacement ACTION_DIAL (including identical number, empty, malformed and hierarchical tel URI), background/screen lock and unlock, permission grant/denial after service confirmation, rapid taps and P2P busy transition before handoff. No number should dispatch from an incoming intent or permission result. Service-code confirmation must be renewed after background/permission request; do not execute billable or emergency codes as tests. Verify new intent does not retain previous confirmation. All device cases remain NOT_TESTED.

## M46 — local T9 suggestions (NOT_TESTED)
Import consenting fixture contacts, search Russian and English names, exact/formatted numbers and international prefixes. Check duplicate names, multiple numbers, empty/invalid/service-code input, rapid query changes and directory updates. Verify selecting a suggestion fills only the number; separate explicit call action remains required. Background/lock and return, read errors and no new provider permission. Both normal and experimental builds. Record actual UI/latency separately.

## M47 — favorites and speed slots (NOT_TESTED)
Verify save/clear, occupied slot refusal, slot 1 unavailable, renaming versus number edit, deletion and reimport, restart persistence, favorite filter and tie ranking. Check empty keypad assigned/favorite buttons fill only, separate call tap, pause/reopen and stale index invalidation. Test ordinary and experimental APKs; no physical results claimed.

## M48 — keypad hold (NOT_TESTED)
Check tap vs long press on assigned keys 2–9, unassigned/reserved keys, nonempty input, canceled/dragged press, screen-off, permission UI, directory update during hold, and accessibility long-click action. Holding must only prefill, no appended digit or dispatch. Explicit shortcut buttons remain available. Verify speed-slot filter, occupied marking, editor scroll at large font and overlong contact input. M47 CI 48957528605 SUCCESS; physical results pending.

## M49 — explicit contact links (NOT_TESTED)
Select phone number, search existing peer, confirm, check All combined card and independent Phone/P2P filters, search by either name/number/code, call action separation, unlink and unchanged history. Check same-name unrelated contacts, multi-number group, peer delete/recreate, stale row, number edit, import, persistence and no link in vCard. No automatic associations.

## M50 — protected combined history (NOT_TESTED)
Authenticate, open combined history, verify source labels, chronological ordering, source and outcome filters, name/formatted number/code search, private number, identical P2P events and explicit recording link navigation. Verify separate system import preview, role/permission gates, close/lock/screen-off and reauthentication, unavailable P2P snapshot and ordinary APK no system scan. No automatic matching or source mutation. M49 CI 48961107055 SUCCESS.

## M51 — contact-scoped archive navigation (NOT_TESTED)
Open from phone row/group, P2P menu and combined card; authenticate then tap Contact history. Check exact numbers/code (no suffix matching), source/search intersection, private numbers excluded, clear scope, credential denial, screen-off, back, process recreation, repeated/expired token, no identifier extras or auto call. Scope captures selected identifiers at tap, not a live identity association. M50 CI 48962242535 SUCCESS.

## M52 — P2P provenance (NOT_TESTED)
Record two separate consented sessions, end call, import finalized pending lanes, open authenticated history and verify exact local/remote playback/transcript. Check multiple calls, stop/revoke, interrupted capture, dedup without provenance, spoofed filename, old metadata, missing journal, archive lock and backup/restore. No automatic matching older rows. M51 CI 48967093032 SUCCESS.

## M53 — recording filter and restore (NOT_TESTED)
Filter linked recordings in All, DP Call and Android source modes, intersect with contact scope/type/search. Verify new system association picker excludes authenticated P2P lanes and old links remain removable. Backup/restore metadata and recording playback; separate P2P event journal is not part of portable archive backup. Device capture/restore remains unverified. M52 CI 48973305894 SUCCESS.

## M54 — protected P2P history (NOT_TESTED)
Save recent calls in archive, repeat without duplicates, clear recent journal and verify protected snapshot persists. Export with option off/on, verify protected ledger and audio, restore to new generation, ensure current recent journal untouched and exact audio links restored. Check full ledger, conflicting IDs, cancel/lock and corrupted file; no automatic deletion or archive export of recent calls without consent. M53 CI 48975129696 SUCCESS.

## M55 — protected history management (NOT_TESTED)
Confirm auto-save defaults off; opt in, reopen authenticated history, verify repeated save and capacity handling. Select exact rows or older than 30/90/365 days; cancel or confirm deletion, ensure audio/transcripts/recent journal remain and auto-save disabled. Check stale selection, lock, background and generation switching. Older backups remain unchanged. No unattended pruning.

## M56 — recent journal management (NOT_TESTED)
Upgrade with existing recent rows; verify 500 limit and 2500 combined projection. Test protected/recent tabs, age selection and confirmation, duplicate legacy events, new call during confirmation, clearing from home, authenticated removal, cancellation and retention of independently saved protected events/audio. M55 CI 48980277568 SUCCESS.

## M57 — recent journal integrity (NOT_TESTED)
Verify load/empty/unavailable states, stale clear after new call, exact selection, lock during archive removal, and source-specific error. Screenshot fixture uses production exact removal API. CI 48982541645 failed on test compile; no APK built in that run. Physical acceptance remains pending.

