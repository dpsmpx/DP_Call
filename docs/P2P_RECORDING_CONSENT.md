# REC-01a — P2P recording consent, K1

The current product connects consent with [call controls](../app/src/main/java/com/dpsmpx/dpcall/ui/call/CallRecordingControls.kt), capture and the protected archive. Verify both parties, stop, revocation, expiry and call termination on devices. The rules below document the K1 protocol baseline. At K1 the consent UI and recorder were still disconnected. The existing recording presence protocol remains independent.

- One RecordingConsent per authenticated ordered data channel. Strict versioned UUID messages, no user/audio metadata; independent directions.
- Explicit REQUEST / ALLOW / DENY. UI must display notice and approve the exact request ID; no approval from presence, old clients or timeout.
- STOP / REVOKE clear the corresponding direction. Pending expires after 30s; outgoing grant is an 8s lease; PING/RENEW every 2s only after explicit approval. Unknown or unsolicited renewals cannot extend it; lost renewal stops capture. No persistence.
- Bounded incoming replay set (256 IDs/channel; further requests fail closed), monotonic clock rollback/expiry, send failure and disconnect clear both permissions. New channel requires fresh agreement.
- Integration contract: serialize control on main/control thread; on actual DataChannel close/ICE reconnect/hold/end immediately disconnect and synchronously stop capture. Gate every enqueue with a thread-safe snapshot or synchronized adapter, never block the audio thread on network/storage. UI must expose local/remote independently, explicit withdrawal, and no claim that external capture can be detected. Do not enable recorder until authenticated channel binding, notification, capture and mute/hold handling are implemented and tested.
- Next: verify WebRTC dependency PCM callback APIs (uplink and actual decoded downlink, not a second AudioRecord); prototype bounded nonblocking handoff, device QA. Then encrypted streaming writer and real consent UI/channel integration.

Tests cover wire validation, explicit consent, rejection/old clients, simultaneous directions, revoke/stop, heartbeat expiry, unsolicited renewal, replay, clock rollback and send failure, reconnect. Fixture tests are not physical P2P QA.

## K6 receive-side integration
IncomingCallConsent arms only once for a connected authenticated peer and an open control channel. UI explicitly approves the exact displayed request ID or denies/dismisses; notification reports pending/granted consent separately from actual remote recording presence. User can revoke from call screen. Channel closure, hold, network change, ICE restart or end revokes best-effort and clears the grant; no new grant within the interrupted call (conservative choice until a fresh channel epoch protocol exists). Existing K1 lease bounds remote stop if revoke cannot be delivered. No local recording request or capture is enabled; UI states this. No consent messages logged. Main-thread callbacks use existing generation guard. Seven new fixture tests; actual peer/device and notification QA pending.

## K11 — renewal replay protection
Heartbeat PING/RENEW messages append a canonical positive decimal per-request sequence, independent for each direction. Legacy sequence-less heartbeat messages parse but cannot renew; older clients expire safely. Incoming repeated or lower sequence is ignored, outgoing only accepts the current outstanding sequence. A delayed response authenticates the original PING send time, not the later receipt time. Stop/revoke/expiry/new request clear the applicable state. Six regression tests. No outgoing recording activation yet.

## K12 — scoped authorization handoff
Internal CallManager recording request remains inactive until a foreground UI calls it. A RecordingStartPermit is generation-bound, single-use, short claim window, peer lease renewed only from protocol anchor; preparation requires live AuthorizedArchive. Stop on interruption/mute/route change and revoke before detaching; ACTIVE only after both PCM lanes are actually written. Dedicated credential screen and device verification still outstanding; no weakening of archive lock-on-call behavior.
