# Experimental dialer device acceptance (M4)

Status: not performed. No production role activation. Build locally on the existing SDK:
```sh
./gradlew :app:assembleStandardDebug -PexperimentalDialer
```
Only this opted-in debug build (.debug application ID) receives the dial intent filters, BIND_INCALL_SERVICE-protected exported service and CALL_PHONE declaration. Normal debug/release remain handoff-only. Restore original default dialer before uninstalling or switching builds. Do not use on a daily/emergency phone.

Record exact commit, APK hash, Android/OEM version, carrier, SIM slot, VoLTE/WiFi, notification and fullscreen status. Use two consenting test devices; emergency routing via emulator/carrier-approved lab only, never place a real emergency call for testing.

Acceptance: role request/cancel/denial; role loss while idle and during call (no hangup by app); revoked CALL_PHONE (no automatic dial on grant); ACTION_DIAL prefill/no data/malformed/service code; regular incoming/outgoing, rejected/missed, lockscreen and screen-off; multi-SIM account prompt and stale account; hold/resume, DTMF, conference offered by Telecom; wired/Bluetooth, actual endpoint callback; P2P overlap and system arbitration; restore system dialer. Verify service unbind and stale notification actions. Test on API26–28, 29–33 and 34–35. Check regular builds do not advertise dialer role. Actual SIM PCM enhancement is not provided. No device acceptance claimed.
