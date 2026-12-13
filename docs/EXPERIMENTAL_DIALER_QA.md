# Experimental dialer device acceptance (M4)

Status: not performed. No production role activation. Build locally on the existing SDK:
```sh
./gradlew :app:assembleStandardDebug -PexperimentalDialer
```
Only this opted-in debug build (.debug application ID) receives the dial intent filters, BIND_INCALL_SERVICE-protected exported service and CALL_PHONE declaration. Normal debug/release remain handoff-only. Restore original default dialer before uninstalling or switching builds. Do not use on a daily/emergency phone.

Record exact commit, APK hash, Android/OEM version, carrier, SIM slot, VoLTE/WiFi, notification and fullscreen status. Use two consenting test devices; emergency routing via emulator/carrier-approved lab only, never place a real emergency call for testing.

Acceptance: role request/cancel/denial; role loss while idle and during call (no hangup by app); revoked CALL_PHONE (no automatic dial on grant); ACTION_DIAL prefill/no data/malformed/service code; regular incoming/outgoing, rejected/missed, lockscreen and screen-off; multi-SIM account prompt and stale account; hold/resume, DTMF, conference offered by Telecom; wired/Bluetooth, actual endpoint callback; P2P overlap and system arbitration; restore system dialer. Verify service unbind and stale notification actions. Test on API26–28, 29–33 and 34–35. Check regular builds do not advertise dialer role. Actual SIM PCM enhancement is not provided. No device acceptance claimed.

M5: PR CI now attempts experimental StandardDebug build/lint and validates decoded APK manifest/signature; artifact `experimental-dialer-debug` is isolated from release APKs. Check result before installing. READ_CALL_LOG granted only explicitly for opted-in test build; permission dialog locks archive, reauthenticate, preview and save. Verify denial/revocation, restricted number, duplicate scan, cancel, storage encryption, unchanged system log, and normal APK permission isolation. No physical acceptance yet.

## CI follow-up — M5 manifest regression
Run 48793299721: unit tests, normal debug lint, release lint/build and standard/Tor release manifest isolation passed. The opt-in debug lint failed `ForegroundServiceType`: source-set lint checks require `CallService` and `ListenService` declarations in the experimental overlay too. Added exact existing types (`microphone|phoneCall`, `remoteMessaging`) with merge replacement; no lint suppression. Expanded decoded-APK verifier to require base application permissions/components and both foreground service types in ordinary and experimental APKs, in addition to role/CallLog permission isolation. Re-run pending.

M7 CI [48837701117](https://github.com/dpsmpx/DP_Call/actions/runs/48837701117) succeeded including isolated experimental APK artifact [16553022012](https://github.com/dpsmpx/DP_Call/actions/runs/48837701117/artifacts/16553022012). Not installed or physically tested. M8 additional device checks: old notification after role loss/call removal or service rebinding must not open another call; two incoming/active calls, correct screen wake only for current ringing target; lock/unlock with UI open, screen-off and swipe-only keyguard, hide numbers/settings/keypad/conference until unlock; callback destruction before onCallRemoved, permission revocation and cleanup without disconnect. Record actual results separately.

M8 CI [48840509331](https://github.com/dpsmpx/DP_Call/actions/runs/48840509331) succeeded; [experimental APK artifact](https://github.com/dpsmpx/DP_Call/actions/runs/48840509331/artifacts/16553578011). M9 test: fresh install, deny notification permission (including permanent denial), open app notification settings, block each managed-call channel and lower incoming importance, deny API34 fullscreen access, return from each settings screen and confirm readiness refresh. Role request stays disabled when prerequisites missing, no automatic launch or reset of channel settings. Confirm legacy API26–28 unknown role/fallback reporting, current role restore via system settings, normal APK isolation. No physical acceptance claimed.

M9 CI [48845712149](https://github.com/dpsmpx/DP_Call/actions/runs/48845712149) succeeded; [experimental APK artifact](https://github.com/dpsmpx/DP_Call/actions/runs/48845712149/artifacts/16555373831). M10 device checks: import local phonebook and system history with exact and different country-prefix numbers, private callers, Cyrillic names, combined filters; link/unlink count refresh, linked-only not applied to scan preview, open recording and manually play, missing recording and phonebook unavailable, archive relock clears names and counts. No actual device results yet.

M10 CI [48849150613](https://github.com/dpsmpx/DP_Call/actions/runs/48849150613) succeeded; [experimental APK artifact](https://github.com/dpsmpx/DP_Call/actions/runs/48849150613/artifacts/16556774958). M11 device checks: concurrent ringing/active/held order, incoming/outgoing labels on API29+, unknown direction on older API, contact lookup with and without READ_CONTACTS on API30+, restricted presentation and screen lock. Setup hidden during live call, role confirmation dismissed on call arrival, controls disabled in unsupported phases/P2P overlap and service rechecks current state. Confirm actual endpoint/mute callbacks. No physical acceptance yet.

M11 CI [48852365772](https://github.com/dpsmpx/DP_Call/actions/runs/48852365772) SUCCESS. M12 QA: incoming managed call while archive open, authentication dialog pending, playback or ASR in progress; verify relock, canceled operation and no automatic restart. Attempt outgoing/manual/relay P2P during managed call, accept a racing offer, test managed call during P2P ringing/connected/recording. Existing connected P2P is not deliberately disconnected; verify OS audio arbitration and no capture/consent restart. Ordinary build cannot detect external stock-dialer calls by this bridge. Physical results still pending.

M12 CI [48854548013](https://github.com/dpsmpx/DP_Call/actions/runs/48854548013) succeeded; [experimental APK artifact](https://github.com/dpsmpx/DP_Call/actions/runs/48854548013/artifacts/16559634262). M13 QA: active/hold/resume observed timer, delayed binding (never claim full call duration), disconnecting freeze, local/remote/busy/missed/error reason when terminal snapshot available, immediate call removal (no invented terminal result), wall-clock changes, lock/unlock, stale action feedback cleared, no number or provider-specific text persisted. Device acceptance remains outstanding.

M13 CI [48857744248](https://github.com/dpsmpx/DP_Call/actions/runs/48857744248) passed, [experimental APK artifact](https://github.com/dpsmpx/DP_Call/actions/runs/48857744248/artifacts/16562152309). M14 QA: two active/held calls, real parent/children callbacks, participant count and root notification, capability withdrawal before confirmation, merge/swap/separate only when carrier offers them, screen lock and stale callback/removal during conference. Verify no synthetic calls, auto merge or hangup, no new permissions, and ordinary APK isolation. Physical device results pending.

M14 CI [48860247169](https://github.com/dpsmpx/DP_Call/actions/runs/48860247169) succeeded; [experimental APK artifact](https://github.com/dpsmpx/DP_Call/actions/runs/48860247169/artifacts/16564500307). M15 QA: rapid taps while pending, real matching/nonmatching route callbacks, Bluetooth/wired disconnect, multiple API34 Bluetooth endpoints, legacy category switching, callback timeout, error followed by retry, stale result after owner release, P2P overlap and mute. Selected route must always match the actual Telecom callback. No simulated hardware result.

M15 CI [48863548363](https://github.com/dpsmpx/DP_Call/actions/runs/48863548363) succeeded; [experimental APK artifact](https://github.com/dpsmpx/DP_Call/actions/runs/48863548363/artifacts/16562828792). M16 QA: oversized pasted input remains invalid; edit service code after confirmation, revoke role while dialpad open, permission deny/grant and explicit second tap, rapid account selection, changed/removed offer, timeout retry fresh token and no default change, label sanitization. Never place real emergency or billable service-code calls as automated QA. Hardware results pending.

M16 CI [48865754555](https://github.com/dpsmpx/DP_Call/actions/runs/48865754555) failed on MissingPermission lint at placeCall; M17 explicitly checks and catches revoked permission. Check role change after USSD consent, account A pending then offer B, old timeout after new selection, phase exit/reentry, service unbind, handler rejection and no automatic retry. CI and physical acceptance pending.

## M18 — reproducible acceptance report
M17 CI [48867279816](https://github.com/dpsmpx/DP_Call/actions/runs/48867279816) passed; [experimental APK artifact](https://github.com/dpsmpx/DP_Call/actions/runs/48867279816/artifacts/16567200928). M13–M17 integrated into main at aa73160. CI now runs `scripts/dialer-qa.py` on the isolated APK and includes `QA_REPORT.json` with the exact checked-out commit (PR merge commit, not necessarily head), SHA256, manifest and signature verification. No physical device is attached in CI. The hash list detects accidental mismatch, not independent publisher identity; debug signatures are not release authenticity.

On an SDK-equipped test workstation, extract the artifact into a fresh directory, set COMMIT to the checkout commit in the CI report, and run (replace paths as needed):
```sh
python3 scripts/dialer-qa.py --apk experimental-dialer/DP_Call-EXPERIMENTAL-dialer-debug.apk --checksums experimental-dialer/SHA256SUMS.txt --commit "$COMMIT" --apkanalyzer "$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer" --apksigner /path/to/sdk/build-tools/apksigner --adb adb --output device-preflight.json
```
Without `--adb` only artifact checks run. Connect exactly one authorized test device; no install, permission grant, role change, call, logcat, dumpsys, serial or phone number collection. SDK/release, telephony feature, package presence and default-dialer category are read-only observations, unknown on unsupported/failed commands; do not infer installation identity from package presence. The manual cases start NOT_TESTED and cannot be promoted by preflight. Save a separate actual device report after executing cases with consenting devices; restore default dialer in system Settings. Never test real emergency calls; approved lab only. Reports are not uploaded automatically except the CI artifact-only report. Device acceptance remains NOT_TESTED.

## M44 — physical acceptance checkpoint (NOT_TESTED)
M41–M43 CI passed, integrated at a89877e. Last verified experimental artifact before M44: [run 48947863360](https://github.com/dpsmpx/DP_Call/actions/runs/48947863360/artifacts/16604914197). Use the latest green experimental artifact for actual acceptance, not an ordinary release. Keep the current stock dialer available and a separate test phone; use consenting peer devices and normal non-emergency test numbers. Restore the stock dialer through Settings at the end. No device has been tested by CI.

| Scenario | Expected observation | Physical status |
|---|---|---|
| Conference children and parent | Only root is notification target; stale child action rejected | NOT_TESTED |
| Incoming answer/reject pending | No repeated screen wake; visible incoming screen may remain until observed state changes | NOT_TESTED |
| Screen off / stale scoped entry | Hide identity immediately; no rendering of replacement service call cards | NOT_TESTED |
| Hold/answer/hangup transition | Global mute and route disabled while command pending; resume only on observed state | NOT_TESTED |
| Empty binding | Role setup stays hidden while Telecom service owns session | NOT_TESTED |
| Android 26–28, 29–33, 34–35 | Run all manual cases separately in each API group | NOT_TESTED |

Preflight now reports the API band, not coverage or acceptance. A separate human result must identify the exact APK SHA-256 and checkout commit, API, OEM/version (without serial, IMSI, phone numbers, names or recordings), case ID, outcome PASS/FAIL/BLOCKED/NOT_TESTED, and a short sanitized observation. If a carrier feature is unavailable, mark BLOCKED, not PASS. For Redmi Note 13/HyperOS, verify keyguard, dual-SIM selection where available, background restrictions, notification/fullscreen settings and recovery of stock dialer. This document and generated reports cannot promote a build to production. No emergency call outside an approved lab. M44 CI pending.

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

## M58 — manual transcript correction (NOT_TESTED)
Edit a recognized utterance, repeat edits, restore original, verify playback timestamps, speaker review, updated search and unconfirmed task suggestions. Verify lock/stop dismisses draft, stale edits rejected, backup roundtrip preserves original and corrected text. Confirm re-recognition warning and unchanged confirmed tasks. M57 CI 48983396676 SUCCESS.

## M59 — transcript export and task evidence (NOT_TESTED)
Export current text to TXT/Markdown/JSON after picker and reauthentication; cancel, lock, expired request, provider failure, archive generation switch, verify generic filename/no original recognition/audio, inspect JSON and Markdown escaping. Check task citation before and after text/speaker change, missing and legacy sources; confirmed tasks and reminders unchanged. M58 CI 48984839343 SUCCESS.

## M60 — extractive conversation notes (NOT_TESTED)
Open a Russian transcript and generate local notes. Review all categories and exact quotations against audio, including uncertain or negated statements, date/time/money/address mentions, duplicate quotes and long input limits. Verify correction refresh, cancellation, pause/lock and no automatic task creation. This is a lexical/extractive baseline, not LLM acceptance.

## M61 — question retrieval (NOT_TESTED)
Ask a Russian question about a transcript; inspect exact vs approximate matches, partial coverage and no-result messages, play the quoted source. Edit text and rerun, cancel, pause/lock, verify no retained query/result and no external network. M60 CI 48987667921 SUCCESS. Lexical retrieval is not generative answer acceptance.

## M62 — archive-wide question retrieval (NOT_TESTED)
Search multiple recordings, inspect source filenames, ranked quotations and audio navigation. Check filename filter for older imports, missing/corrupt transcripts, partial catalog, scan/output bounds, cancellation, pause/lock and corrected transcript freshness. M61 CI 48989373240 SUCCESS. No generative answer claim.

## M63 — communication statistics (NOT_TESTED)
Open statistics from authenticated unified/contact history. Verify current source/outcome/query/recording filters and exact scope, local calendar periods including DST, separate P2P/system counts and reported durations, unknown direction/identifier, linked event counts, partial peer history warning and filter retention on return. Lock must remove statistics. No SIM inference or topic coverage claimed. M62 CI 48991298983 SUCCESS.

## M64 — related conversations (NOT_TESTED)
Open a transcript, find related recordings, verify exclusion of self, filename narrowing, ranking, paired quotations and playback of both sides. Edit source/candidate and repeat. Check sparse/generic text, missing/corrupt recordings, scan limits, cancellation and pause/lock. Lexical overlap is not verified topic/identity. M63 CI 48993473365 SUCCESS.

## M65 — local LLM reference (NOT RUN)
See LOCAL_LLM_REFERENCE.md. Fix M64 global search budget regression without relaxing the original test. Manually compile pinned CPU reference and verify both known GGUF weights, Russian/English/unknown/injection fixtures, actual token output/timings, wrong digest, RAM refusal, timeout. Ordinary APK remains without native LLM; host reference is not Android acceptance.

## M66 — separate LLM QA APK (NOT RUN)
See LOCAL_LLM_REFERENCE.md. Check debug-only separate application ID, no permissions, isolated service, exact native artifact, known read-only model FD, wrong digest and insufficient RAM, actual RU/EN/UNKNOWN/INJECTION output, cancel/background/death/watchdog/repeated run. Ordinary APK excludes native LLM and weights. M65 CI 49007484569 SUCCESS.

## M67 — real host benchmark (pending CI)
M66 native host/ARM64 compiled and ELF audit passed; QA APK configuration failed at MessageDigest import. Verify eight host synthetic cases and separate execution/quality outcomes, actual native peak RSS and timings, source/weight cache reuse, digest refusal and no weight packaging. Host report not Android acceptance.

## M68 — evidence selection boundary (no model connection)
Verify bounded whole-source prompt, role-delimiter escaping, no source UUID/fingerprint in prompt, only known distinct IDs or UNKNOWN, reject incomplete output and stale/corrected sources; auth/cancellation, global budget remainder and result-cap regression. No user text sent to QA app. Physical acceptance NOT RUN.

## M69 — source selection benchmark
CI #163 host reference and QA APK SUCCESS, #164 archive contract SUCCESS. Compare exact ID-set results for 16 fixed synthetic cases and separate malformed/incorrect/unknown output, stale nonselected context, no private text. See LOCAL_LLM_REFERENCE.md. Device acceptance NOT RUN.

## M70 — local language model shelf and selection follow-up
CI #166 passed; compare baseline 5/8 Q4, 6/8 Q8, all executed. Run original and four holdout cases (24 total), compare exact sets without changing parser. In main model manager import exact Q4/Q8 via SAF, inspect state/bytes, explicit verification, wrong format/digest, low space, cancellation/background, corrupt file and confirmed removal. ASR models and archive remain untouched; no inference in normal APK. Device acceptance NOT RUN.

## M71 — integrated DP Call debug local model QA (NOT RUN on device)
CI #167 passed. Build separately with -PexperimentalLlm=true (not experimentalDialer). Open models screen, import exact Q4/Q8, run synthetic QA from shelf, confirm actual isolated PID/UID, no archive, no signaling initialization in worker, verify RAM/refusal/timings/VmHWM, cancel/background and restart. Ordinary and SIM dialer builds exclude QA components. No private transcript inference. Report absent-fact quality separately.

## M72 — independent abstention QA
Preserve raw model exact-match results and separately test lexical veto for missing explicit amount/length/address, paired positives, uncertainty, compound question, stale evidence and wrong-entity marker counterexample. Marker presence does not establish semantic relevance. No actual private archive inference. Physical acceptance NOT RUN.

CI #168 integrated Lint failure, standalone build successful. Experimental QA now requires ARM64 Android 11+ (API 30), ordinary app unchanged (API 26). Experimental Lint report retained on failure. Verify full build and physical device.
