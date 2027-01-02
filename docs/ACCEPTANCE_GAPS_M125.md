# DP Call — first full release: acceptance gaps (M125)

Historical assessment of M125. Use [current status](STATUS.md), [device evidence](DEVICE_ACCEPTANCE_RECORD.md) and [open work](../TODO.md) for the 2.1 release decision.

Baseline: working M123 5c6ed68, full CI 49567395170 SUCCESS; M124 4d84e75, CI 49574887339 running at M125 branch creation. Requirements: CALL_ARCHIVE_TZ_INTELLIGENCE.md and TODO.md. This is a targeted gap review, not a declaration of full implementation or device acceptance.

| Requirement | Evidence / state | Remaining acceptance |
|---|---|---|
| SEC-02 transcript export | TXT/MD/JSON in TranscriptExport; M125 adds SRT/VTT via existing SAF/reauth | M125 CI; external player interoperability, provider cancellation, zero-length rejection |
| AI-01 analysis | Extractive notes, scoped questions, related conversations, pairwise comparison, saved templates M121–122, explicit entity mentions M123, structured export M124 | M124 CI, end-to-end UI; evaluate quality and resource usage on actual Russian conversations; no assertion of full semantic NER or unrestricted local LLM |
| UX-02 detail | Existing transcript editor, playback panel, speaker review and text export | Verify full tab/layout, waveform, repeat/skip silence, bookmarks, selected-range export and synchronized highlighting against actual code; do not mark these complete from CI alone |
| TEL-05 primary dialer / SIM | M94–98 capability-gated system route and fallback policies; explicit role prerequisites | Physical SIM calls on OEM/API variants, default role, incoming/outgoing, emergency behavior, roaming, route consent; actual available audio capture and enhancements |
| TEL-06 contacts and screening | M86–104 system blocking/editor, imports, local dataset and contact grouping | Physical contacts/account/SIM/OEM scenarios; legal usable screening data still pending |
| MOD-01 local models | Existing ASR/model manager, host evidence tests and M80 device acceptance reports | Physical CPU/RAM/storage/WER/RTF, worker isolation and revocation; no assumption of GPU/NPU or device LLM readiness |
| SEC-01/02/03/04 | Authenticated encrypted archive, backup, guarded local operations and explicit export | Device credentials, screen-off, reboot, password migration, real provider failure, corrupted backup and restore, cancellation, release privacy/SBOM review |

Explicitly deferred by approved TZ: translation beyond first-release language scope, special DPKS integration, desktop/sync, RuStore adaptation until full stable release. Do not treat those as first-release blockers. Do not publish a release or advance main merely because build CI is green.

Next targeted block: verify and close UX-02 synchronized transcript navigation / repeat-segment behavior; keep physical QA gates explicit. Continue checking exact commit CI and parallel branches before integration.

M126: implemented current excerpt highlight, optional follow and repeat interval after player preparation. Device timing/seek/focus acceptance remains pending; not sample-accurate. Continue waveform/bookmarks/selected-range export review.

M127: encrypted audio bookmarks and on-demand PCM16 WAV peak waveform implemented; compressed audio decoding, physical timing/SAF and full UX-02 acceptance remain pending.

M128: bounded device-decoded PCM waveform with observed-bin coverage implemented. Actual supported codec set, long-recording resource use and ASR decode regression require device acceptance; no claim of universal compressed-format support.

M129: selected-range export implemented for PCM16 WAV and wholly contained transcript cues; compressed audio excerpt export and physical SAF/seek acceptance remain pending.

M130: compressed audio range export via bounded device decoder and offline About inventory; actual codec compatibility, native license completeness and physical acceptance remain release gates.

M131: explicit conservative digital-silence skip; physical playback timing and decoder coverage still require QA. M130 script executable mode repaired, full CI pending.

M132/M133: separate license coverage artifact and manual encrypted recording titles/tags with optional search. Native license completeness and automatic title/tag suggestions remain open.

M134/M135: local lexical recording label suggestions implemented with exact cited source quotes and bounded scan coverage, current source revalidation on playback. Manual acceptance and physical QA remain required; no semantic summarization or persistent automatic labels.

M136: distinct detailed chronological extractive outline and preset (24 excerpts), unchanged compact summary, source playback and local export. Representative sampling only; semantic quality on real Russian conversations and manual acceptance remain open.

M137: AI-01 adds explicit Russian pending-issue cues without question punctuation, including contact excerpts and export. Verify false positives and missed cues on real transcripts, especially mixed statements, ASR segment boundaries and issues answered later. Check scrolling at large font sizes and playback after edits on device. No automatic resolution status or task creation.

M138 (UX-04): explicit review of open questions from conversation notes or the task suggestion scan, type filter, and existing encrypted task lifecycle. Verify on a phone that editing a draft, locking, returning to a linked quote, and enabling a reminder respect authentication and notification privacy. Check scrolling, TalkBack and large fonts with the keyboard open. Older builds cannot read a v3 task ledger containing questions.

M139 (UX-04) adds verified navigation from confirmed tasks to their current transcript segment. On a phone, check the exact segment marker after long-list scrolling, Back with the keyboard open, TalkBack, large fonts, and cancellation on incoming calls, screen lock and backgrounding. Verify that navigation never starts playback. Legacy audio timestamps remain unverified.

M141 (UX-04, #20) adds on-demand lexical topics to communication statistics. On a phone, compare coverage and quoted sources with a known set of encrypted system and P2P recordings. Check contact boundaries, multiple tracks, missing transcripts, ambiguous links and a selection exceeding 16 files. Confirm cancellation, incoming call and lock behavior, return to the same period and search, and RU/EN layout at large font sizes with TalkBack. Evaluate the usefulness of repeated words on real Russian speech and recognition errors. Semantic topic classification remains outside this heuristic.
