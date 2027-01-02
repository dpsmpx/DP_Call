# Roadmap

[Дальнейшие этапы](../ROADMAP.md) · [Что доступно в приложении](../STATUS.md) · [Задачи и проверки](../../TODO.md)

**Решение владельца от 13.12.2026 (приоритет над предложениями ниже):** сначала полностью реализовать основную версию DP Call по общей дорожной карте и ТЗ. До её завершения не ограничивать функции требованиями RuStore, не создавать отдельную сборку, ветку разработки, flavor или параллельный план реализации RuStore. Адаптация и повторная проверка правил магазина — отдельный последующий этап. Исследование ниже сохраняется как справочный материал, а не требования к текущей реализации.


## Stage 0 — Documentation (done)
- TZ, Architecture, Design, SDP format

## Stage 1 — MVP skeleton (done)
- Identity generation + local storage
- Contacts add/list/remove
- Signaling module (DPCALL1)
- WebRTC PeerConnectionManager (audio-only)
- Call flow with manual Offer/Answer exchange
- Call UI

## Stage 2 — Call reliability (done)
- Correct ICE candidate mid/m-line handling
- Audio focus + speakerphone
- Better error messages
- Connection quality indicators

## Stage 2.5 — Real dialer behaviour (done)
- Incoming call notification with Accept / Decline
- Foreground service: calls survive minimizing, hang up from the notification
- System Telecom integration: wired / Bluetooth headset buttons, audio endpoints, hold
- Mute, noise suppression both ways, Opus tuning
- UI polish

## Stage 2.6 — Calls reach the peer by themselves (done)
- Key-based identity (code = public key)
- End-to-end encrypted signaling over public Nostr relays
- Background listening service, start on boot
- Contacts-only incoming calls

## Stage 3 — First release (done, v1.0.0)
- First-run guide, permission UX
- GitHub Actions build, GitHub Releases
- Store listing metadata (descriptions, screenshots)

## Stage 3.1 — v1.1.0 (done)
- R8 minification, ARM-only release APK
- ICE restart on network change
- QR codes, call history, unknown-caller prompt
- Custom TURN server, configurable relay list, local error log export
- English UI, privacy policy, reproducible build

## Stage 3.2 — v1.2.0 (done)
- Readiness banner: green only when a call will really get through
- Missed-call notes for calls made while the callee was offline (stored on relays for 48 h)
- Password-protected backup of the key and contacts
- Update notice from GitHub Releases
- Contact codes accepted from the share sheet and the clipboard; call back from the
  missed-call notification; add unknown callers from the history

## Stage 3.3 — v1.2.1 (done)
- Invite button: a direct download link for people who do not have the app yet
- Permanent `latest/download/DP_Call.apk` link

## Stage 3.4 — v1.3.0 (done)
- Relay health with benching and spare relays; front-loaded resends; path check (STUN/TURN)
  with a connection-check dialog
- Adaptive Opus bitrate, softer receive noise gate, "how well you hear" indicator
- Scan → Call / Save card, code extraction from messy messages
- Vendor-skin setup (autostart) and opt-in Always connected mode
- Tor build: signaling through embedded Tor, released as a second APK

## Stage 3.5 — v1.3.1
- Lossless compact signaling, signed SMS offer/answer exchange
- Optional Telemost/VK guest-room carrier in both APKs (local TURN bridge)
- Pending device validation: two-phone SFU calls and Russian whitelist networks

## Stage 4 — Hardening
- Security and code audit before the public release (done, see SECURITY.md)
- Own release signing key (done)
- Stress tests on real networks, Doze and vendor battery savers

## Later
- Optional relay-only ICE (hide the IP address from the other person, at the cost of TURN
  dependence)

## Stage 5 — unified cellular call archive and dialer
- M1–M17 implemented in the opt-in debug-only managed dialer and integrated into main; normal release remains ACTION_DIAL handoff. M17 CI 48867279816 passed.
- M18 reproducible APK acceptance report (manifest, signature verification, SHA256, exact checkout commit), optional read-only device preflight, explicit untested manual matrix; automated fixture checks.
- Next: actual device acceptance on API26–28/29–33/34+, including HyperOS, multi-SIM, role recovery, incoming lockscreen, call waiting, Bluetooth, archive and P2P isolation; record results before deciding on production eligibility.
- Independently: improve imported recording/ASR workflow; live SIM audio processing requires a verified real platform audio path, not ROLE_DIALER alone.

- M19: bounded anti-alias preprocessing for local ASR from imported audio, synthetic signal regression tests; still requires real Russian call WER/RTF comparison and native decoder/device QA. Existing live SIM acceptance gate unchanged.

- M20: optional single-record ASR adaptive gain and ephemeral input PCM measurements; default-off, batch unchanged. Physical WER/RTF and signal-quality evaluation pending.

- M21: actual per-recording ASR setup/pipeline timing, RTF from decoded samples, offline WER/CER scoring with bounded exact edit distance. Real corpus measurements pending.

- M22: bounded verified unpacked model cache, explicit cache size/clear, no native model retention; reverify ZIP and extracted tree. Warm/cold device benchmark pending.

- M23: lazy batch model setup, authenticated existing transcript preflight, grouped checkpoints, encrypted outcome counts and explicit manual skip. Integration after CI.

- M24: opt-in automatic queue for successful folder import, immediate or local-hour start, charging condition, foreground authorized session only. Background scheduling requires separate privacy design. M18–M23 integrated at d823dd8.

- M25: fix M24 compile errors; automatic ASR battery/thermal/power saver guards, cooperative pause and explicit resume. Background closed-archive processing remains gated on separate security design.

- M26: optional generic daily scheduled ASR reminder without exposing or opening archive; inexact non-wakeup alarm and recovery on boot/time changes. Actual unattended ASR requires explicit key lifecycle/consent design; not implemented.

- M27: narrow one-use, deadline-bound queue capability and restricted runner. Foreground revocation remains a hard gate. Separate platform lifecycle, notification, consent and key isolation needed before background execution.

- M28: explicit one-shot background queue service, private ongoing notification, bounded in-memory authorization, stop/call/screen/power revocation, writer exclusivity. Device validation remains required.

- M29: throttled fail-closed background conditions, event revocation, guarded stale callbacks, private coarse progress, capability cleanup. Verify on physical device before relying on background ASR.

- M30: optional SAF import on authenticated foreground unlock; cancellation and bounded scanning, incremental encrypted ASR queue checkpoints, no change to originals. M24–M29 integrated at f5a981f.

- M31: durable per-record encrypted ASR import intent with replay recovery and safe marker cleanup; exact-content duplicate preflight avoids redundant encrypted writes for known-size duplicates. Device performance and power-loss QA pending.

- M32: isolate encrypted ASR recovery failures from catalog access, explicit retry, block queue operations until valid, optimize guarded catalog snapshot and wipe temporary buffers. Preserve corrupt files for diagnosis.

- M33: read-only archive/ASR integrity diagnostic, optional full audio verification, confirmed non-destructive quarantine of unreadable queue; streaming phrase matching and posting deduplication. No automatic deletion or repair of corrupt ciphertext.

- M34: isolate unreadable metadata in read-only partial catalog; preserve strict import/dedup safety; partial transcript search with explicit coverage and diagnostics, no silent cache of partial index.

- M35: password-protected streaming portable backup container for committed encrypted archive files and finalized pending recordings; authenticated inventory and content, bounded verify/staging restore, no live archive replacement. M30–M34 integrated at b781c6f. Android SAF UI and vault activation deferred to next stage.

- M36: Android SAF archive export and readback verification, independent password, reauthentication after picker, cancellation and streaming progress, RU/EN. Existing vault unchanged; live restore installation pending.

- M37: restore into a fresh private generation, authenticated committed audio/transcript/intent/queue and ledger checks, key rewrap via device Keystore or backup password, atomic active-generation pointer, old generation retained. Explicit confirmation and reauthentication; no merge/delete or rollback UI.

- M38: authenticated generation inventory and confirmed non-destructive switching, target-specific key validation, strict finalized P2P journal validation, explicit legacy pointer, stale-vault/cancellation handling. Incomplete generations retained; no deletion.

- M39: fix M38 AAPT string error; explicit emergency generation selection from locked screen, independent target authentication, bounded stale-pointer snapshot and preservation, all-generation storage accounting. No automatic deletion or recovery bypass.

- M40: M35–M39 integrated at 9eab47a, M39 CI 48919337835 SUCCESS. Exact SHA-256 write/readback comparison, optional non-installing inner backup validation, cleanup on provider close failure, bounded UI progress. Backup stage implementation complete for current scope; physical restore and power-loss QA remain open. Next M41: managed SIM call lifecycle and interaction reliability, then device acceptance (ordinary production remains ACTION_DIAL until accepted).

- M41: M40 CI 48931878333 and main 48931673315 SUCCESS, M40 integrated at 5fe3b6e. Managed Telecom failure containment: unknown identity-free occupied snapshots, callback registration failure retained as disabled until removal, exception-safe removal and notification publication, current notification priority rechecked, DTMF cleanup attempts on failed reads/dispatch, live global-audio gate for unambiguous managed calls. Seven JVM regression tests. No production role promotion or live SIM PCM backend; physical acceptance remains required. Next M42: call waiting, incoming/outgoing interaction and mute/route acknowledgment lifecycle. CI pending.

- M42: M41 CI 48939329538 and M40 main 48939076806 SUCCESS. Second incoming call label and explicit Telecom/network semantics; hold then resume based on observed state, refuse resume while another root is active/setup/ringing/unknown, no implicit hangup or multi-command orchestration. Mute pending with actual callback acknowledgement, timeout and retry; mutual exclusion with route request; pending audio scoped to the current eligible root and cancelled on observed ownership change. Eleven new JVM tests, RU/EN. No claim of carrier call-waiting behavior or hardware microphone confirmation beyond Telecom callbacks. Experimental only; device acceptance remains open. Next M43: call lifecycle command acknowledgement and device QA matrix. CI pending.

- M43: M42 CI 48945063365 SUCCESS. Per-call pending lifecycle commands (answer/reject/hangup/hold/resume), live state acknowledgement and 5s timeout, no automatic retry or optimistic phase change; explicit hangup can supersede nonterminal pending commands. Notification and UI duplicate guards, timer cleanup on detach, conference/account/DTMF guards during pending transition. Eight JVM regression tests and four additional NOT_TESTED device QA cases. Experimental only; next integrate M41–M43 after CI, then physical acceptance and remaining call UI work.

- M44: M43 CI 48947863360 SUCCESS; M41–M43 integrated at a89877e. Root-only notification and scoped screen targeting, pending incoming wake suppression, immediate screen-off privacy and interactive/keyguard check, stale scope composition guard, role setup hidden during owned empty binding, live setup gate on role request, disable audio during lifecycle transitions. Six JVM and two tooling regression tests; four additional NOT_TESTED cases and API-band preflight. Physical acceptance not performed; no production promotion. Next M45: device-independent dialer entry and consent UX, complete remaining QA blockers without speculative live SIM PCM claims. CI pending.

- M45: M44 CI 48951691487 SUCCESS, branch 164cce8 preserved as parent. Inert dial entry revalidates replacement intents, rejects hierarchical tel data and inconsistent empty intents, clears old dialog state even for identical prefill. Explicit foreground/unlocked/interactive action gate, service-code confirmation consumed on permission request/dispatch/background, editing disabled while permission pending, dispatch duplication guard, live P2P handoff recheck and defensive Telecom error handling. Seven JVM regression tests plus tooling matrix tests. Physical acceptance still NOT_TESTED; normal APK remains handoff-only. No live SIM audio backend or release. Next: verify CI, integrate accepted M44/M45, physical QA and remaining phonebook/T9 work.

- M46: M45 CI 48953891106 unit tests/lint/ordinary release APK checks passed at start; full experimental verification still running. Local keypad T9 index for Russian and English, exact and prefix number ranking, name/word prefixes and number substring, bounded results, formatted international numbers without prefix guessing. Lifecycle-scoped directory observation, off-main indexing/search, stale result checks, visible load errors, explicit prefill only. Ten JVM tests and two manual acceptance cases. No new permissions or dependencies, no new provider scans; favorites/speed-dial slots next. CI pending, no production role promotion.

- M47: M46 CI 48955041738 failed Compose ProduceStateDoesNotAssignValue in both flavors; replace both producers with explicit state and keyed LaunchedEffect, generation guard on pause and live index validation at prefill. Local per-number favorites and speed slots 2–9, atomic stale-row/occupied-slot rejection, explicit clear, reserved 1, reset settings on changed number, imports never assign, favorites filter and ranked ties, explicit keypad prefill buttons for slots and favorites. Eleven JVM regression tests plus QA cases; no new dependencies/permissions or direct dialing. VCF does not export private shortcut metadata. CI pending. No release or main merge (main workflow publishes). Next: CI and physical acceptance; improve long-press UX after validation.

- M48: M47 CI 48957528605 SUCCESS including tests/lint, normal and experimental APK isolation. Combined-click keypad supports hold on assigned 2–9 only when input empty; short taps retain digit semantics; separate explicit call remains required. Live foreground/editing and generation/index identity guards, dispose stale gesture node on index/input replacement, accessible hold label and visible marker, explicit buttons retained. Phonebook speed-slot filter, occupied marker and scrollable editor, overlong contact input no silent truncation to valid number. Ten JVM tests plus two NOT_TESTED QA cases. No dependency/permission or workflow changes. No release/main merge. Next: physical QA, explicit unified contact association and history UX per TEL-02.

- M49: M48 CI 48959045371 SUCCESS. Explicit local per-number phone/P2P display association, exact saved peer code + creation timestamp, selectable existing validated peer and separate confirm, unlink before reassignment, atomic phone row compare-and-write, no implicit links/import inheritance. Combined card in All filter, search either side and preserve associated numbers; P2P/Phone filters retain separate directories. Missing/recreated/ambiguous peer does not activate link; dormant link removable from phone card. Number change clears, rename preserves; no history/identity edits, no VCF export metadata. Ten JVM tests and manual QA cases. Cross-store check is not atomic; current projection fails closed for absent peer. No physical acceptance, dependencies, permissions, release or main merge. Next: history UI and device QA.

- M50: M49 CI 48961107055 SUCCESS. Authenticated archive combined chronological view of saved DP Call events and imported Android system log entries, source/outcome filters, name/number/DP-code search, explicit existing recording link navigation for system rows, source-labelled provenance and no cross-source dedup or inferred SIM/recording identity. Strict bounded P2P snapshot; visible error rather than false empty history, released on close/lock. Existing import and management preview stays separate; home history links to archive without bypassing authentication. Ten JVM tests and two NOT_TESTED QA cases. Existing P2P history retention 100 unchanged, no new permission, dependencies or release. Next: contact-specific history navigation, P2P recording association only with verified metadata, physical QA.

- M51: M50 CI 48962242535 SUCCESS. Contact-specific protected history from separate phone row/group, P2P menu or explicitly combined card, exact scoped identifiers and intersecting search/source/outcome filters; clear scope explicitly. Single-use process-local 30s token (no identifier extras), bounded scope, no persisted navigation; consumed on non-exported archive creation, pending selection retained only through expected credential stop, cleared on lock/close/credential denial, active scope only after authorization. User unlocks then taps Contact history, no automatic auth or call. Ten JVM tests and manual QA. No P2P recording association yet (needs verified metadata), no dependency/permission/release changes. Next: review recording metadata and explicit P2P links, physical QA.

- M52: M51 CI 48967093032 SUCCESS. Capture owner snapshots up to 64 pending journal UUIDs per call generation into existing local P2P history (opaque IDs, no new audio data). Authenticated metadata v2 only for imports through private pending-journal path, v1 readable; ordinary imports and external journal adapters do not mint provenance. Exact journal + lane matching, reject ambiguous event ownership/lane, no filename/time inference, duplicates retain original provenance, no retroactive guessing. Authorized history playback/transcript actions for matching imported audio, RU/EN, ten JVM cases and manual QA. No automatic import, no changes to capture consent, no dependencies/permissions or release. P2P journal retained at 100 calls; earlier recordings and duplicate content without provenance may remain unlinked. Next: end-to-end provenance roundtrip and device QA, expand history recording filter to verified P2P links.

- M53: M52 CI 48973305894 SUCCESS. Precomputed bounded peer recording index for exact snapshot events, ambiguous claims across outcomes fail closed and oversized ownership claims suppress links. Combined recording filter works across both sources and preserves source/type/search filters. Block new system history associations to authenticated P2P audio in store and candidate UI; existing explicit links remain removable. Seven integration tests cover authenticated pending lanes, reopened metadata, v1 spoofed filename, duplicate provenance, portable backup with audio/transcript/pending journal, swapped metadata and system-link rejection; four filter/index regressions. Backup preserves archive provenance but does NOT contain separate P2P call-log DataStore; cross-device full history restore not claimed. No new dependencies, permissions, format changes or release. Next: protected P2P journal backup/retention design and physical acceptance.

- M54: M53 CI 48975129696 SUCCESS. Protected peer-history.enc bounded to 2000 events, authenticated atomic merge with exact new event UUID and legacy maximum multiplicity; conflict/capacity fail closed, no silent eviction. Recent DataStore remains 100 events; new event UUID assigned at add, corrupt recent writes fail closed. Explicit Save recent events action and opt-in during export (off by default); saved events persist even if export fails. Combined history projects protected plus recent snapshot (up to 2100), preserves links and falls back to protected rows if recent unavailable/conflicting. Portable backup allowlist and deep validation include encrypted ledger; restoring switches generation without modifying recent DataStore, old generation retained. Ten JVM tests and manual QA. No automatic archival, new dependencies, permissions or release. Next: explicit protected-history deletion/retention controls, recent history migration and device QA.

- M55: protected history management: exact snapshot compare-and-remove, select individually/all/older than 30/90/365 days, explicit confirmation, no automatic age deletion, no audio/transcript/recent-journal/backup mutation. Auto-save opt-in (default off) on authenticated history opening only, no background access; failures surfaced without overwriting existing ledger. Disable auto-save before explicit protected deletion and on archive generation switch/restore. Recent events may remain visible or be saved again explicitly. Ten JVM tests and manual QA. No dependencies, permissions, release or change to retention capacity. Next: scalable recent history and deletion semantics across both stores with explicit consent, physical acceptance.

- M56: M55 CI 48980277568 SUCCESS (M54 CI cancelled after its unit/lint step; included in M55). Increase recent DataStore retention 100 -> 500, protected stays 2000, combined up to 2500. Existing entries retained; latest insertion order at capacity, no schema migration. Exact compare-and-remove in one DataStore edit, authenticated management tabs for protected/recent independent deletion with age/selection controls and explicit confirmation; home clear requires exact snapshot confirmation and handles stale/error, unique list keys for identical legacy rows. No cross-store destructive transaction, no deletion of audio/transcripts/backups. Ten JVM tests and manual QA. Next: device acceptance and consolidated release readiness, history error and performance checks.

- M57: CI 48982541645 FAILURE: both Standard/Tor unit-test compilation referenced removed CallLogRepository.clear() in StoreScreenshotsTest. Update fixture to exact snapshot removal without weakening checks. Recent journal explicit Loading/Ready/Unavailable (no false empty), strict size/count limits, injected DataStore for real isolated transaction tests, idempotent explicit event ID with conflict rejection, exact removal returns committed revision, authorization guard inside archive deletion edit, source-specific error message. Ten new Robolectric DataStore tests (not yet executed), no new dependencies/permissions. No physical acceptance or release. Next: verify CI, fix any remaining failures, complete device acceptance matrix and release readiness review.

- M58: M57 CI 48983396676 SUCCESS (unit tests/lint, release build, ordinary/experimental isolation). Implement manual per-utterance transcript correction, original recognition retained in authenticated transcript v3, v1/v2 readable. Restore original, stale segment fingerprint check, bounded UTF-8 input, preserve audio/timecodes/speaker review, invalidate search cache and unconfirmed suggestions; confirmed tasks unchanged (no retroactive task rewrite). Explicit warning before replacing corrected transcript via re-ASR/diarization. RU/EN, ten JVM tests including encrypted backup and search integration; no new dependencies/permissions. No full AI feature completion or physical acceptance claimed. Next: text export and evidence revision/confirmed-task stale status, remaining P0/P1 acceptance.

- M59: M58 CI 48984839343 SUCCESS. Plaintext TXT/Markdown/JSON export of current transcript only, streamed via SAF, generic filename, explicit warning and reauthentication after picker, bounded process-only request and archive generation check; partial destination warning, no persisted URI or plaintext cache. Confirmed task source fingerprint persisted in encrypted task codec v2 (v1 legacy readable); explicit on-demand source review distinguishes current/changed/missing/legacy/ambiguous/unavailable, never rewrites confirmed tasks or reminders. Ten JVM tests, RU/EN and manual QA. No new dependencies/permissions or release. Next: verify CI, review evidence export and task revision UI, remaining P0/P1 including local analysis.

- M60: M59 CI 48986446706 unit tests/lint passed; APK build still running at initial check. Implement bounded on-demand Russian extractive conversation notes, exact quote/index/time/fingerprint, chronological key quotations and heuristic candidate decisions/promises/requests/questions/date/time/money/address mentions and repeated words. Conservative uncertainty exclusions, capped vocabulary/scan/output, explicit partial coverage, no LLM claim or inferred verified facts. Authorized read-only core, cancellable foreground UI, playback, clear ephemeral result on pause/lock/edit/retranscription, no automatic task mutation, no new dependencies/permissions. Ten JVM tests and RU/EN/manual QA. Next: verify CI, improve local question retrieval and source validation; local generative model backend, persisted analysis and physical QA remain open.

- M61: M60 CI 48987667921 SUCCESS; M59 CI cancelled after unit/lint, covered by M60. On-demand local questions for one authenticated transcript, implemented LocalQuestionRetriever contract with bounded Russian lexical ranking, exact/approximate word-form match, phrase tie-break, deterministic top 12, explicit partial coverage/no match, verified exact source index/time/text/fingerprint and playback. Clear dialog/results on pause/lock/edit/retranscription, cancel foreground work. No generated answers, external inference, persisted queries or new permissions/dependencies. Ten JVM tests and RU/EN/manual QA. Next: archive-wide bounded retrieval, then real local generative backend evaluation and evidence-grounded answers; physical acceptance remains open.

- M62: M61 CI 48989373240 SUCCESS (unit/lint, release build and ordinary/experimental isolation). Archive-wide on-demand question retrieval; reuse single-conversation ranker with shared bounded character budget and phrase tie-break. Process one transcript at a time, newest 256 matching imports, 8M scanned characters total (2M per transcript), global top 12 exact/approximate evidence, deterministic ordering, filename narrowing. Separate coverage for missing/corrupt transcripts, metadata failures and scan/output limits. Authenticated read-only UI in search section with source filename and playback, cancellable on pause/lock, no persisted queries/results or new dependencies/permissions. Ten JVM tests and RU/EN/manual QA. No semantic/generative answers; remaining P1 includes actual local model integration, contact statistics and related conversations. Next: contact communication statistics and related-call retrieval, or local model runtime evaluation; physical acceptance remains open.

- M63: M62 CI 48991298983 SUCCESS (unit/lint, release build and ordinary/experimental isolation). Read-only communication statistics for current unified history filters and explicit contact scope; P2P/system separate, recorded event counts/durations/directions/outcomes, linked-recording event counts, local calendar 7/30/90-day or all periods, weekday/hour distribution, top ten exact identifiers (never infer hidden numbers or merge sources). Exclude invalid/future dates, saturate duration with warning, disclose incomplete history and no topic inference. Preserve history filters when opening statistics/protected management. Eleven JVM tests and RU/EN/manual QA; no persisted statistics, dependencies, permissions or release. Next: related conversation retrieval and actual local model evaluation; physical acceptance remains open.

- M64: M63 CI 48993473365 SUCCESS (unit/lint, release build and ordinary/experimental isolation). Related-conversation retrieval from an authenticated current transcript: bounded source vocabulary (2048 distinct candidates, top 24 by utterance frequency), exact normalized shared content terms (minimum two), exclude self and generic words, top ten candidate recordings, up to four exact paired quotations with time/index/fingerprint and both audio navigation. Shared lexical overlap only, no identity or semantic inference. Candidate scan newest 256 matching imports, 8M total scanned characters including source, 2M per transcript, filename filter, partial coverage and failures. Foreground cancellable dialog clears on pause/lock/edit/retranscription, no persistent derived data or new dependencies/permissions. Eleven JVM tests, RU/EN and manual QA. Next: evaluate real on-device local language model runtime, licensing, model integrity and resource limits; no generative completion or physical acceptance claimed.

- M65: M64 CI 49006140007 FAILURE (714 archive-core tests, one failed: RelatedConversationSearchTest.longRowsAndTotalBudget line 86). Fix global-budget truncation to stop opening further recordings after a row cannot fit the remaining total budget; retain original test and add per-transcript-cap regression. Reuse DPKS pinned llama.cpp real CPU generation source in separate Linux/WSL reference runner, fixed synthetic fixtures, exact published Qwen3 0.6B Q4/Q8 digest allowlist, same read-only FD, bounded GGUF and RAM preflight, timeout, validated binary result and timings. Eleven offline tooling tests, no new Maven dependencies, model download or APK packaging. See LOCAL_LLM_REFERENCE.md. Native compile and inference NOT RUN; next: run real host fixtures, then isolated Android adapter and model lifecycle, device acceptance. No release.

- M66: M65 CI 49007484569 SUCCESS (offline tooling, unit/lint, release and experimental dialer checks). Share native CPU generation between host reference and Android JNI, add isolated standalone debug-only ARM64 QA app with fixed fixtures and manual read-only SAF model selection, no app/network permissions, digest/header/RAM preflight, watchdog and lifecycle cancellation, strict result decoding. Conditional native CI compile and packaging gates, pin source cache, ordinary APK exclusion, no model downloads or release from manual LLM QA dispatch. Local environment lacks pinned sources/weights and GitHub DNS, native compile/device inference not yet verified. Next: verify native CI, test real Q4/Q8 fixtures and measured resources, then integrate only accepted backend and encrypted archive evidence UI.

- M67: CI 49066695402 ordinary unit/lint/APKs success; host and ARM64 native compiled, ELF audit passed; QA Gradle DSL failed with unresolved reference security (explicit MessageDigest import fixes shadowing). Native CI now saves pinned source before compile, verifies/downloads both SHA-pinned Qwen weights only on native smoke, caches before inference, measures all eight real host fixtures with per-process RSS/time/token counts, explicit quality versus execution status and partial report artifact. Seven offline benchmark tests added, no Maven dependencies, no model APK inclusion or release. Actual host inference pending CI, device acceptance still NOT RUN. Next verify actual host results and QA APK, resolve real model/runtime issues, measure Android and only then integrate archive-backed generation.

- M68: M67 CI 49067954009 ordinary tests/lint/APKs success; native run ongoing when implementation began. Do not cancel that run. Add authenticated local evidence selection contract (bounded whole quotes, numbered references, role-token escaping, no source metadata in prompt, reject model prose/invalid references/incomplete output, re-read exact selected evidence after response, cancellation/revocation). Eleven JVM tests plus two regression tests for archive-wide global budget remainder vs top-K limit. No backend invocation or user-facing generated answers, no new dependencies. Next: verify M67 actual report and QA APK, real Android tests, connect approved local worker only after consent and acceptance.

- M69: M68 CI 49069020564 SUCCESS and PR #23 merged into feature/dialer-t9-m46 at d0b8c77. M67 actual report inspected: 8/8 host executions, strict 2/4 each Q4/Q8; baseline exact measurements in LOCAL_LLM_REFERENCE.md. Native ARM64 APK packaged; physical acceptance remains NOT RUN. Add production Kotlin source-selection corpus, 8 cases x 2 exact weights, actual prompt export and real CPU benchmark, exact Kotlin output validation, separate execution/format/quality evidence and report artifact. Revalidate entire supplied context even when a nonselected quote changed; six new JVM tests. No production LLM, private transcript transfer or release. Next: review actual selector results and improve quality without relaxing safety, then accepted Android model lifecycle and opt-in worker integration.

- M70: M69 CI 49070478696 SUCCESS; 16 host cases executed, Q4 5/8 exact, Q8 6/8, both fail absent-fact and negation cases (artifact 16658632425). Preserve original corpus and expected sets, strengthen prompt and add four holdout cases. Implement main app local language model storage UI, separate private no-backup content-addressed shelf, exact pinned size/SHA and GGUF header, manual import/verify/status/removal, no automatic download or inference. Ten JVM tests, RU/EN, existing ASR shelf reused, no new dependency or release. Next: review M70 selector report; actual phone resource and lifecycle acceptance; integrate opt-in isolated inference only when quality/privacy gates permit.

- M71: M70 CI 49074823193 SUCCESS; actual report 16660191523 Q4 7/12 exact, Q8 9/12, both fail all three absent-fact cases. Do not enable private archive inference. Integrate same standalone QA worker/JNI into opt-in standard DP Call debug APK, load existing verified private shelf via read-only nofollow FD with exact digest/size recheck, bypass app initialization in isolated worker, show actual available RAM/peak worker RSS when available, preserve cancellation and watchdog. Ordinary and dialer APK isolation checks, separate experimental flags/artifact, seven packaging tests, RU/EN button; no new dependencies or release. Device acceptance NOT RUN. Next: real ARM64 device evidence and separate abstention-quality benchmark; only then authorized user-text integration.

- M72: CI #168 ordinary tests/APKs/native/host/standalone QA successful at start, integrated debug QA still running. Implement independent explicit-fact lexical veto for price, length and address, preserve raw model score and distinguish no selection, not applicable, markers present and insufficient markers. Authenticated fresh-quote resolution only; no generated prose, not semantic entailment. Expand fixed benchmark from 12 to 16 cases per model (positive controls and wrong-entity counterexample), report raw vs retained vs safe outcomes. 13 new JVM tests, no dependencies or private text inference. Next verify actual benchmark and integrated APK, physical Android acceptance and unresolved semantic quality.

  CI #168 subsequently failed integrated debug Lint (6 errors, first Os.fcntlInt requires API 30). Fix QA-only minSdk and runtime guards to Android 11/API 30, disable release variants under experimentalLlm; ordinary DP Call stays API 26. Archive integrated Lint report on failure; full original six diagnostics unavailable because report was not uploaded. No lint suppression. Verify remaining issues in new CI.

- M73: PR #24 CI 49082908014 SUCCESS (22 dialer tooling tests, ordinary and experimental SIM APKs). M72 CI 49081219008 FAILURE: all four Lint errors are ForegroundServiceType in the integrated debug overlay (ASR, CallService twice, ListenService). Preserve the main service declarations in that overlay; verify exact types, non-exported services and ASR stopWithTask in packaged APK and both source manifests. Seven packaging regression tests, including symbolic and binary manifest masks (unknown/extra bits rejected). Fix native QA scope to compare the entire checked-out PR merge against its verified base, not only the last commit. Full native/Android CI pending; no release or physical acceptance.

- M74: M73 CI 49087001791 SUCCESS, including native QA and integrated debug APK. PR #24 merged at ac6006a. Add narrow explicit amount/length subject-phrase gate: same-clause anchored label/verb, bounded RU inflection heuristic and English exact words, veto multiple values or unrelated subjects, including competing values in separately selected quotations. Original raw model parser and 16-case corpus unchanged. Eight new JVM tests and update wrong-entity fixture guard expectation; unsupported grammar remains marker-only, no semantic certification. Device QA and private inference acceptance remain pending. Owner decision: finish complete main project first; RuStore adaptation only afterward. CI pending.

- M75: CI 49091964231 FAILURE only at native QA scope: actual merge 432d3be used main d0722fe but event base was a89877e; offline tooling, unit/lint, normal and experimental dialer APKs passed. Replace strict event-base equality with tested merge parent comparison, conservative full QA for unexpected checkout/head/diff failures; 9 real temporary-Git tests. No production inference, RuStore work or release. New CI pending.

  M75 also extends narrow subject attribution to addresses, vetoes conflicting explicit values for a single subject (textual comparison, not unit conversion), retains first 16 fixtures and adds eight synthetic holdouts (24 x Q4/Q8), five JVM tests. Host quality pending.

- M76: M75 CI 49093389778 SUCCESS. Inspected actual evidence artifact 16668395183: 48/48 CPU executions, Q4 raw 11/24 guarded 20/24, Q8 raw 14/24 guarded 23/24; neither model correctly abstains raw on any of nine absent facts, guards veto all nine. Both fail m75_amount_en_positive after selecting competing delivery and repair values. Add bounded machine-checked host summary, identity/inventory/selection/quality cross-checks, original 8/12/16 comparison groups, positive veto and absent-fact counts, per-model measured resource statistics and failed-case IDs. 16 offline tests, no model prompt/quality criteria changes, no dependencies. CI pending. No production inference or physical acceptance. Next: improve candidate ranking for explicit questions without changing the historical raw benchmark, evaluate isolated device lifecycle and complete remaining TЗ.

- M77: M76 CI 49095796747 passed tooling, unit/lint, normal and experimental SIM builds, real host inference and machine-checked evidence summary 16669440797; integrated LLM APK was still building at implementation start. Actual summary reproduces 48/48 executions, Q4 raw 11/24 guarded 20/24, Q8 raw 14/24 guarded 23/24; 9/9 absent cases vetoed in both, 0/9 raw abstention. Add opt-in stable candidate ranking for narrow explicit amount/length/address questions: matching subject/value first, neutral next, competing subjects last. Keep original prompt contract and all candidates subject to existing caps; same-priority ties and first duplicate stable. Authenticated entry point verifies all input sources before rank, including omitted ones. Eleven JVM regression tests; no new dependencies, no production inference, no RuStore work. Next: separate measured ranked-vs-original inference comparison with stable original source identities; physical acceptance remains pending.

- M78: M76 CI 49095796747 SUCCESS. M77 49097354564 unit/lint and ordinary APK passed, full CI pending at start. Implement paired synthetic host comparison of original vs prioritized prompt ordering using unchanged original 24 cases, same model pins and source quotations. Export display-to-original mapping; require full quote permutation, identical framing and membership, evaluate through Kotlin contract and compare original IDs, reuse original execution only for byte-identical prompts (explicit provenance, no new timing claim), measure changed prompts only. Report exact raw/guarded improvements and regressions with separate artifact; 3 JVM and 11 Python regression tests. No production inference, RuStore or release change. Actual comparison pending CI.

- M79: M77 CI 49097354564 SUCCESS, PR #25 merged into active branch at 7040b66. M78 actual artifact 16669849544 comparison: seven changed prompts per model (14 fresh, 34 reused), Q4 raw 11/24 guarded 20/24, Q8 raw 14/24 guarded 23/24, no improvement/regression in either. Do not select ranked inference as superior on this evidence. Improve actual single-conversation and archive-wide lexical retrieval before local/global top-K, rather than only reorder the already truncated candidates: compile one narrow requested fact relation per query, preserve competing and neutral matches, allow explicit short-noun inflection match even without generic lexical hits, retain existing budgets and filename filter. Twelve JVM tests; unsupported/compound questions retain old order. No production model inference, RuStore work or release. New CI pending.

- M80: M78 CI 49098514732 SUCCESS; M79 49100196042 unit/lint passed, APK building at start; M77 integration CI 49100008963 running. Verified actual M78 COMPARISON.json 16669849544. Add physical LLM QA artifact preflight for standalone/integrated experimental APKs with exact checkout, SHA256, native library identity, manifest and actual apksigner verification. Separate fixed manual inventories and all 8 model/fixture runs, distinguish valid execution from narrow quality, preserve unavailable metrics, reject inconsistent data, never promote production. Sixteen offline Python tests. No Android execution, release or RuStore changes. CI pending. See LLM_DEVICE_ACCEPTANCE.md.
