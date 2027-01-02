# Architecture DP_Call

## Overview

The Android app combines internet calls, an Android Telecom dialer, a protected recording archive and optional local inference. It ships as one product APK. See [current scope](STATUS.md) and [repository layout](STRUCTURE.md).

## Product boundaries

- Internet calls use WebRTC. The normal route carries invitations over relays and negotiates a direct or TURN media path. Optional [room transport](ROOM_CALLS.md) has its own lifecycle. Tor covers relay signaling and update checks. SIM traffic remains under Android and the carrier.
- [Telephony](PRIMARY_DIALER.md) consumes Telecom callbacks and checks role, foreground state and current call identity before acting. A phone number and a DP Call code are distinct identifiers. An explicit link can associate them and offer a choice of route.
- [Archive](USER_GUIDE_ARCHIVE.md) authorization gates recording data, transcripts, search and tasks. Android storage and audio adapters live in the app. JVM domain rules live in `archive-core`. Consent, recording, import, transcription and export are separate actions.
- Local Vosk, RNNoise and Qwen weights are obtained explicitly. The [downloader](../app/src/main/java/com/dpsmpx/dpcall/archive/platform/ModelDownload.kt) checks source and file integrity. Conversation content stays on the device during inference. Large-model capability is checked independently of installation.
- [Compose](design/DESIGN.md) uses shared controls, accessible wrapping and bounded dialog bodies. Search, playback and editor state belong to the authorized archive session. Optional waveform rendering follows foreground visibility.

## Internet call identity

DP Call does not operate a signaling backend. Identity uses a secp256k1 key pair. The
shareable code is the public key (Crockford Base32). SDP Offer/Answer (DPCALL1 format) travel
end-to-end encrypted through public Nostr relays (see ADR-002); manual exchange through any
messenger remains as a fallback.

## Layers

```
ui/          Compose screens (Home, Call), MainActivity
call/        CallManager (process-wide call engine), CallService (foreground service +
             notifications), TelecomBridge (system Telecom), RelaySignaling + ListenService
             (background reachability), share target, notification actions
domain/      Identity, Contact
data/        DataStore repositories
signaling/   DPCALL1 encode/decode/extract
signaling/relay/  Nostr events, envelope encryption, relay pool (Android-free, JVM-testable)
webrtc/      PeerConnectionManager, audio processing, audio routing
```

`CallManager` is a singleton that outlives the Activity. UI, the notification and the headset
all drive the same object and observe one `StateFlow<CallUiState>`.

```
MainActivity / CallScreen ─┐
CallService (notification) ─┼─▶ CallManager ─▶ PeerConnectionManager (WebRTC)
TelecomBridge (headset)   ─┘         │
SignalReceiverActivity (share) ──────┤
RelaySignaling (Nostr relays) ───────┘
```

## Call flow

1. A creates Offer → `offer` message to B through the relays (resent until acknowledged)
2. B's `ListenService` keeps relay connections open → state RINGING: CallStyle notification
   with Accept / Decline, full-screen intent on a locked device; B replies `ringing`
3. B accepts → Answer is created → `answer` message back to A
4. A applies the Answer → ICE → CONNECTED

The offer and the answer are sent about a second after they are created, with the ICE
candidates found so far; later candidates follow in `candidates` messages (trickle ICE), so
call setup does not wait for slow TURN allocation. An early ICE failure does not end the
call: there is a grace period for late candidates.

`reject`, `busy`, `cancel` and `bye` cover the other outcomes. If B is unreachable, A can still
send the DPCALL1 string manually (share sheet, clipboard pickup or paste).

If A never receives `ringing`, it leaves a `missed` note: the only message the relays store
(kind 4245, expires after 48 hours). B fetches such notes on every connection, drops the ones
it has already seen (call ids persisted in settings) and shows a missed call.

## Reachability, updates, backup

- The home screen banner indicates local readiness based on available checks: relays
  connected, a path for audio exists, notifications allowed, background listening on,
  battery optimization lifted, and on known vendor skins (Xiaomi, Huawei, Honor, OPPO,
  vivo, Samsung, Meizu, ASUS — `Vendor`) the user has confirmed the autostart setup.
- `PathProbe` gathers ICE candidates without a call (no microphone) on app open and after a
  network change, at most every 10 minutes, never during a call. `PathCheck` reports a
  direct path (srflx), TURN (relay) and the user's own TURN (matched by server URL). If the
  probe itself fails, the result stays unknown rather than "blocked".
- `RelayPool` keeps a health record per relay (`RelayHealth`): connect failures and drops
  within 2 minutes, `OK false` rejects, events left unacknowledged for 8 s. A relay failing
  repeatedly is benched for 5 min, doubling up to 60 min — never while no other relay is
  open. When fewer than 3 primary relays are in rotation, spare relays are engaged (default
  relay list only).
- In Russia, connections to large foreign hosters (Cloudflare, Hetzner, OVH, …) freeze after
  ~14–25 KB sent by the server. Each relay link counts bytes received (TLS handshake,
  frames, pongs) and at ~9 KB opens a replacement socket, subscribes on it and only then
  closes the old one. Stored missed-call notes are re-requested from the last EOSE, not for
  the whole 48 h window.
- `NetworkRestriction`: when no relay has answered for 15 s, a HEAD to ya.ru tells "no
  internet" from "mobile whitelist mode" (cellular) or "relays blocked" (other networks).
  Skipped in Tor mode.
- `NetworkTest` (on demand): each relay with a ~30 KB request to detect the freeze, a STUN
  Binding to each STUN server, TCP to TURN and ya.ru; a shareable report without IPs.
- A setup failure after ICE reached CONNECTED is reported as a blocked DTLS handshake,
  otherwise as no ICE path.
- Offers are resent at 1.5 s, 2.5 s, 4 s and then every 5 s (≈43 s), answers at 1–3 s
  (≈14 s); candidate lists are repeated twice. With no relay connected, sending is retried
  every second within the same budget.
- `UpdateChecker` asks the GitHub Releases API for the latest release at most once a day and
  shows a banner; the browser downloads the APK and the system installs it. The app has no
  install permission and downloads nothing itself.
- `BackupCodec` retains the RC6 v1 profile format for the secret key and DP Call contacts
  (PBKDF2-HMAC-SHA256 with 600 000 iterations and AES-256-GCM). `BackupTransfer` bounds
  reads to 1 MiB and compares the document with the encrypted bytes after closing the writer.
- `BackupManager` opens user-selected Android documents. `BackupReview` holds a temporary
  in-memory preview. The default action adds missing peers while preserving local names,
  favorites and relay connections. Changing the code or repairing its key takes explicit consent.
- Restore checks for active calls and stale data. Contacts and identity use separate DataStores.
  Directory edits compare the reviewed list inside the update. The identity is written last.
  A failed identity write rolls back additions only if the resulting directory still matches.
  If the process dies between writes, the old identity and newly added contacts can coexist.
  Previewing the file again reconciles those contacts. A code change requires a fresh room join.
- `IdentityRepository` creates keys on first use or legacy migration. An unavailable stored
  key leaves the profile in recovery mode. Internet calls wait for retry or a confirmed
  restore. SIM functions stay available. The [archive](USER_GUIDE_ARCHIVE.md#копия-архива)
  has its own backup and restore flow.

## Background and system integration

- `ListenService` — foreground service (`remoteMessaging`) that keeps the relay connections
  while the app is closed. With "Always connected" it also holds a partial wake lock, pings
  relays every 25 s instead of 40 s and arms a while-idle watchdog alarm every 15 min.
- `CallService` — foreground service (`phoneCall|microphone`), keeps the call alive when the app
  is minimized, shows the ongoing-call notification (Hang up, Mute), holds CPU and proximity
  wake locks. Its notification cache key includes the call generation.
- [Internet call controls](../app/src/main/java/com/dpsmpx/dpcall/call/CallActionReceiver.kt) bind each immutable pending intent to a process-local UUID and call generation. Android matches the action and data URI when looking up a pending intent. The receiver checks the current call phase and applies an explicit mute or unmute request. Answer goes through `MainActivity` with a separate token and a second generation check after a microphone permission prompt.
- A [managed SIM call](../app/src/main/java/com/dpsmpx/dpcall/telephony/ManagedInCallService.kt) uses the current service owner and call ID. The notification ID stays constant. A new waiting call may alert again, while updates for the same ring suppress repeated alerts.
- `TelecomBridge` — registers the call as self-managed via Jetpack Core-Telecom: wired and
  Bluetooth headset buttons (answer / hang up), audio endpoints (earpiece, speaker, wired,
  Bluetooth), hold when a cellular call arrives. If Telecom is unavailable the call falls back
  to `AudioCallManager` routing and a `MediaSession` for the headset button.
- A negotiated data channel (`id=0`) carries `bye` (instant hang-up on both sides) and the
  remote mute state.

## Network changes

When the connection drops or the default network changes, the caller side creates a new
Offer with ICE restart and exchanges it over the relays (`reoffer` / `reanswer`; the callee
asks for it with `restart`). Media tracks are kept, so the call continues after a few
seconds. If the connection is not back within 30 seconds the call ends.

## Trust and input handling

- Relay messages are authenticated by the inner envelope layer; manually exchanged DPCALL1
  strings must carry a valid Schnorr signature of the sender's key (`SignalCodec`).
- Only the app's own notification can ask `MainActivity` to answer a call (per-process token)
  or to call back from a missed-call notification (token stored in settings).
- Signal size, decompressed size and the number of ICE candidates are bounded.

See [SECURITY.md](SECURITY.md) for the threat model and known limitations.

## Local data

DataStore: identity (secret wrapped by Android Keystore), contacts, call log (last 100).
SharedPreferences: settings (relays, custom TURN, toggles, seen call ids). Nothing is backed
up by the system; the user can export a password-protected backup file.
Crashes are written to a local file; the user can share a report manually (`Diagnostics`).

## Localization

User-facing strings are grouped in `res/values/strings*.xml` (English default) and `res/values-ru/`. Check parity using `scripts/verify-string-resources.py`.

## Audio quality

[Internet calls](USER_GUIDE_CALLS.md#звук-интернет-звонков) start in the light profile. Live processing can use optional RNNoise weights and separate choices for local and incoming audio. The live waveform consumes samples only while enabled and visible. [SIM audio](SIM_AUDIO.md) depends on firmware. [Archive listening and recognition](ASR_VOSK.md) have independent filter settings. The details below describe the WebRTC path.

- Capture: WebRTC Audio Processing — echo cancellation (hardware when available), noise
  suppression, automatic gain control, high-pass filter.
- Playback: `ReceiveNoiseGate` — a soft-knee downward expander on the received audio
  (render pre-processing): pauses are attenuated to −20 dB, 300 ms hold, release limited to
  1.5 dB per 10 ms; the noise-floor estimate barely rises during speech, so long quiet
  speech is not gated. Never amplifies.
- Opus: 48 kHz full band, in-band FEC, DTX off (`SdpTuning`, applied to the remote
  description, so no renegotiation is involved). `BitrateController` sets the sender's
  max bitrate to 48 / 32 / 24 / 16 kbit/s from the peer's RTCP loss reports and RTT.
- The call screen shows how well the other side is heard: the share of concealed samples
  over the last 6 s (`HearingEstimate`).
- Noise suppression can be toggled during a call (both directions).

## ICE

- STUN: Yandex first (`stun.rtc.yandex.net`; public STUN servers are blocked by destination
  in Russia), then Google and Cloudflare
- TURN: public Open Relay (`staticauth.openrelay.metered.ca`), plus an optional
  user-provided TURN server from Settings. A free public TURN server gives no availability
  guarantee; without any working TURN, calls only connect when a direct path exists.

## Embedded Tor

One APK includes relay signaling, rooms, telephony and the archive. Tor is off on new
installations. Explicit `tor_signaling` preferences take precedence. A private
`app_TorService/torrc` left by an older installation preserves implicit use of Tor
when that preference is absent. In Tor mode, `TorProxy` binds the embedded `TorService` (tor-android) and exposes its SOCKS port
once a circuit is established; `RelaySignaling` connects to relays only through that proxy
(hostnames are resolved by Tor) and never falls back to a direct connection. The update
check uses the same proxy. WebRTC media and the path probe do not go through Tor.
Bridges: IPtProxy (Lyrebird + Snowflake) runs obfs4, webtunnel, snowflake and meek_lite
locally; `TorBridges` builds the torrc (`UseBridges`, `ClientTransportPlugin`, `Bridge`)
before `TorService` starts. Built-in bridges come from Tor Browser's `pt_config.json`
(`src/main/assets/builtin_bridges.txt`). One Go runtime contains both IPtProxy and room transport.

## Constraints

- Android only
- Voice calls, local recordings and text workflows
- Current project license [GPL-3.0-only](LICENSE_TRANSITION.md)
- Distribution: GitHub Releases (`DP_Call.apk`); the app checks the stable channel
