# История M17–M20

[К оглавлению](SIM_TELEPHONY.md) · [Подключение роли](PRIMARY_DIALER.md) · [Звук SIM](SIM_AUDIO.md)

## M17 — permission lint repair and scoped account retry
M16 CI 48865754555 FAILED: Android Lint MissingPermission on TelecomManager.placeCall (ExperimentalDialer.kt:56). Restore explicit runtime CALL_PHONE check and SecurityException handler, retain other runtime failure handling; no suppression. Scope account retry to consumed UUID; cancel pending callbacks on offer change, phase exit, binding removal/clear and immediate failure. Re-read actual Telecom phase/offer at timeout, never automatically resubmit. Handle rejected handler scheduling without dispatch, prevent stale self-managed snapshot actions, reset USSD consent when role changes, clear obsolete account command feedback. Three additional regression tests. No production role activation or release; M13–M17 remain in PR #13 until green. Device QA pending.

## M18 — evidence-based QA checkpoint
M17 CI 48867279816 SUCCESS; M13–M17 integrated via fast-forward aa73160. Added read-only local/CI acceptance tooling: verify exact APK SHA256 entry, experimental manifest isolation and APK signature, record checkout SHA; optional one-device adb preflight with limited non-identifying fields, explicit unknown on errors. Report separates automated artifact checks from manual NOT_TESTED cases and does not change role, install APK or initiate calls. Fixture tests included in offline tooling CI. Updated roadmap and test procedure. No hardware acceptance, privileged audio backend or new release. CI pending.

## M19 — imported recording ASR preprocessing
M18 CI 48869710259 and main CI 48869418363 SUCCESS. Local Android PCM decoder applies a bounded speech FIR before downsampling, preserves original recordings and transcript time origin, checks buffer ranges and cancellation, clears scratch data. Synthetic signal tests only; no live SIM PCM or claim of improved recognition accuracy. See ASR_VOSK.md. CI pending.

## M20 — optional imported audio adaptive gain
M19 CI 48872508843 SUCCESS. Add default-off adaptive gain for single-record local ASR and ephemeral pre-gain PCM metrics, bounded gain and peak, silence preservation; no changes to source, batch or live SIM audio. See ASR_VOSK.md. CI pending.
