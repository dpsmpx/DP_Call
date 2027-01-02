# Транскрипты и анализ

[К оглавлению](EXPERIMENTAL_DIALER_QA.md) · [Основная звонилка в 2.1](PRIMARY_DIALER.md) · [Отчёт на устройстве](DEVICE_ACCEPTANCE_RECORD.md)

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

