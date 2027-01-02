# Manual SIM dialer acceptance record

The dialer ships in the main 2.1 APK. Physical acceptance of the current UI is pending on Redmi Note 13 (Android 15, no root) and ASUS Zenfone Max Pro M1 ZB602KL (Android 12, root available). Record the APK version, hash, certificate, firmware, role, permissions and observed outcome for each run. Keep identifiers, real numbers, personal contacts and recording contents out of the report.

Use the [UI matrix](design/DESIGN.md#проверка) alongside the [SIM checks](PRIMARY_DIALER.md). Run ordinary audio first on both devices. Privileged tests on a compatible device require a separate user choice. Mark unavailable paths explicitly.

The reporting tool records human observations against an exact APK and does not install an APK,
invoke ADB, place calls, change roles or grant permissions. It never approves
production. The local LLM host/standalone/integrated QA is a separate scope;
its local_llm_* cases are deliberately not included in this dialer record.

## Additional M171 call checks

Use a consenting partner and a headset with known controls. Keep the results in a separate note with the same build and device identifiers as the standard record. The automated report schema has a fixed set of case IDs.

| Check | Expected observation |
|---|---|
| Internet call while another app is open | Depending on Android permissions, an incoming window or notification appears. Minimize it, reopen from the notification, then answer. The audio path remains usable. |
| Lock the screen, answer and return to the call | Check the first microphone permission prompt separately. If the caller leaves during the prompt, granting permission must not answer another call. |
| Two consecutive calls to the same contact | A delayed end or mute action from the first notification has no effect on the second call. Repeated mute leaves capture off. Check the actual audio with the partner. |
| Headset with separate answer and end keys | With the app's fallback handler, end rejects a ringing call. Answer during a conversation must not disconnect it. Record whether Telecom or the fallback handled the event, if known. |
| SIM call waiting where available | With an ongoing call, a second incoming call can alert. The notification opens the waiting call. Rejecting that call returns the notification to the active one. Confirm a single ringtone and check the audible result on both ends. |
| Restricted alerts | With full-screen access disabled on Android 14+, verify notification actions remain usable when notifications are allowed. Restore the original settings after testing. |

## Additional M172 backup checks

Use disposable test profiles on both devices. Keep a known good copy in a separate location. Use a candidate signed for in-place upgrades from RC6. Do not remove the existing app to bypass a signature mismatch. Record only counts and outcomes, with no passwords, keys, codes, provider URLs or contact details.

| Check | Expected observation |
|---|---|
| Update RC6 with a code, favorites, a sample call and an archive | The code and directory survive a cold start. History and archive remain available. Open an RC6 profile copy in M172, verify it and dismiss. No state changes. |
| Save to a local folder through Android and reopen | Successful readback. A wrong password or damaged copy leaves the directory and code untouched. With a provider that refuses readback the app reports an unverified copy. |
| Interrupt file selection, rotate or close the password prompt | No import. No password in the reopened window. Confirm screenshot protection and check TalkBack with the keyboard open. |
| Preview a copy with overlapping contacts on another test profile | Default import adds missing contacts only. Existing names and stars stay unchanged. Reopen to check the counts. Try editing the directory or receiving a call during preview. A stale list or an active call prevents applying the copy. |
| Transfer the code after taking the original test phone offline | Explicitly select replacement. After a cold start check the code, contacts and a two-way internet call. Confirm a fresh room join is needed. Phone contacts and the separate archive stay intact. |
| Locked or unavailable Android Keystore, when reproducible | A failure keeps the stored identity. Check SIM availability, unlock and retry. With a separate test profile check same-code key recovery from a known good copy. Do not remove device keys to simulate an error. |

## Procedure

1. Obtain the experimental dialer APK, SHA256SUMS.txt and QA_REPORT.json
   from the same CI artifact. Review the build provenance and exact checkout
   commit; SHA256 alone does not establish publisher authenticity. Follow
   EXPERIMENTAL_DIALER_QA.md for signature/manifest verification and safety.
2. On the test workstation, create a fresh template using the actual Android SDK
   level (example: 35):

       python3 scripts/device-acceptance.py --qa-report QA_REPORT.json --apk DP_Call-EXPERIMENTAL-dialer-debug.apk --template-sdk 35 --output device-record.json

3. Fill device.oem_version with the OEM and OS version (not a serial, account,
   device ID or telephone number). Use consenting devices and non-emergency
   test numbers. For each case record PASS, FAIL, BLOCKED or NOT_TESTED.
   PASS/FAIL/BLOCKED require a short factual observation. Leave unexecuted
   cases NOT_TESTED. Never perform emergency testing outside an approved lab.
   Set approved_emergency_lab only when that condition is actually met.
4. Save the original stock dialer restoration result and verify the completed
   record against the same artifact:

       python3 scripts/device-acceptance.py --qa-report QA_REPORT.json --apk DP_Call-EXPERIMENTAL-dialer-debug.apk --summarize device-record.json --output device-summary.json

The summary contains exact checkout and APK SHA256, SDK/band, counts and
unresolved case IDs, but not free-form observations or OEM/version. Output
files are create-only. Malformed JSON, duplicate keys, unexpected fields,
mismatched APKs, missing cases and invalid outcomes are rejected. The source
report is required to remain entirely NOT_TESTED; it is not a substitute for
the manual record.

Keep one separate record for every test device and artifact revision; do not
combine different APKs into one result. Bands 26–28, 29–33 and 34–35 match the
current dialer preflight. Newer SDKs are recorded outside the planned matrix
until explicitly added. Verify Redmi/HyperOS and other vendor-specific behavior
separately. A blocked or missing case does not count as a pass.

The script enforces structural limits, not truthfulness or automated PII
redaction. Review free-form observations locally before sharing; do not put
phone numbers, names, transcripts, call recordings, serials or other private
information in either file. Do not upload records automatically. The summary
does not authenticate the human tester, establish which APK was installed on
the device, or prove that any physical test happened.

## Development checkpoint

Independent acceptance tooling following the M72 development snapshot.
No app, permissions, native runtime, CI policy or release changes. Thirteen
synthetic Python regression tests are included in the existing dialer QA
test entry point. Physical tests remain NOT_TESTED until a human executes
them. Next: collect actual device reports for the latest accepted experimental
APK and review remaining failures/blocked cases before any role promotion.
