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
