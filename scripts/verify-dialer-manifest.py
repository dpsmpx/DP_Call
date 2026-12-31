#!/usr/bin/env python3
"""Verify decoded APK manifests, not just source overlays."""
import argparse
import xml.etree.ElementTree as ET

A = "{http://schemas.android.com/apk/res/android}"
BASE = "com.dpsmpx.dpcall"
def check(root, experimental, system_dialer=False):
    def require(condition, message):
        if not condition:
            raise ValueError(message)
    require(not (experimental and system_dialer), "ambiguous variant")
    require(root.get("package") == BASE + (".debug" if experimental else ""), "unexpected package")
    role_capable = experimental or system_dialer
    permissions = {e.get(A+"name") for e in root.findall("uses-permission")}
    app = root.find("application")
    require(app is not None, "missing application")
    def component(tag, name):
        return next((e for e in app.findall(tag) if e.get(A+"name") in (name, BASE+name)), None)
    # Telecom must coexist with the base P2P and Tor services.
    for permission in (
        "android.permission.INTERNET",
        "android.permission.RECORD_AUDIO",
        "android.permission.FOREGROUND_SERVICE",
        "android.permission.FOREGROUND_SERVICE_MICROPHONE",
        "android.permission.FOREGROUND_SERVICE_PHONE_CALL",
        "android.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING",
        "android.permission.MANAGE_OWN_CALLS",
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.USE_FULL_SCREEN_INTENT",
        "android.permission.WAKE_LOCK",
    ):
        require(permission in permissions, "base permission missing: "+permission)
    for name in (".ui.MainActivity", ".call.CallService", ".call.ListenService",
                 ".call.SignalReceiverActivity", ".archive.ui.ArchiveActivity",
                 ".telephony.PhoneContactsActivity"):
        tag = "service" if name.endswith("Service") else "activity"
        require(component(tag, name) is not None, "base component missing: "+name)
    call_service = component("service", ".call.CallService")
    listen_service = component("service", ".call.ListenService")
    def foreground_types(service):
        # aapt2/apkanalyzer may normalize the symbolic flag order in the
        # merged binary manifest; compare the set, not its serialized order.
        value = service.get(A+"foregroundServiceType")
        # Binary XML decoders can emit the raw integer bitmask instead.
        # Reject unknown bits by preserving them as an unexpected marker.
        if value and (value.startswith(("0x", "0X")) or value.isdecimal()):
            mask = int(value, 16 if value.lower().startswith("0x") else 10)
            flags = {0x20: "mediaProjection", 0x40: "camera",
                     0x80: "microphone", 0x4: "phoneCall",
                     0x200: "remoteMessaging"}
            result = {name for bit, name in flags.items() if mask & bit}
            if mask & ~sum(flags):
                result.add("unknown")
            return result
        return {part.strip() for part in (value or "").split("|") if part.strip()}
    require(foreground_types(call_service) == {"microphone", "phoneCall"},
            "call foreground service types missing or unexpected")
    require(foreground_types(listen_service) == {"remoteMessaging"},
            "listen foreground service type missing or unexpected")
    tor = [e for e in app.findall("service") if e.get(A+"name") == "org.torproject.jni.TorService"]
    require(len(tor) == 1 and tor[0].get(A+"exported") == "false" and
            foreground_types(tor[0]) == {"remoteMessaging"}, "missing or exposed Tor service")
    dial = component("activity", ".telephony.DialEntryActivity")
    service = component("service", ".telephony.ManagedInCallService")
    receiver = component("receiver", ".telephony.ManagedCallActionReceiver")
    screening = component("service", ".telephony.LocalCallScreeningService")
    screening_ui = component("activity", ".telephony.LocalScreeningActivity")
    require(dial is not None and receiver is not None, "missing dialer components")
    require(receiver.get(A+"exported") == "false", "exported action receiver")
    for permission in ("android.permission.CALL_PHONE", "android.permission.READ_CALL_LOG"):
        require((permission in permissions) == role_capable, "unexpected permission: "+permission)
    require("android.permission.WRITE_CALL_LOG" not in permissions, "call log write permission")
    require("android.permission.CAPTURE_AUDIO_OUTPUT" not in permissions, "privileged audio permission")
    filters = [f for f in dial.findall("intent-filter")
               if any(a.get(A+"name")=="android.intent.action.DIAL" for a in f.findall("action"))]
    if role_capable:
        require("android.permission.SYSTEM_ALERT_WINDOW" in permissions, "incoming call overlay missing")
    if not role_capable:
        require(screening is None and screening_ui is None, "normal APK advertises screening")
        require(service is None and not filters and dial.get(A+"exported")=="false", "normal APK advertises dialer")
        return
    require(screening_ui is not None and screening_ui.get(A+"exported")=="false", "screening UI must be private")
    require(screening is not None and screening.get(A+"exported")=="true", "missing screening service")
    require(screening.get(A+"permission")=="android.permission.BIND_SCREENING_SERVICE", "unprotected screening service")
    require(any(a.get(A+"name")=="android.telecom.CallScreeningService" for a in screening.findall("intent-filter/action")), "missing screening binding intent")
    screen = component("activity", ".telephony.ManagedCallsActivity")
    require(screen is not None and screen.get(A+"exported")=="false", "in-call screen must be private")
    require(dial.get(A+"exported")=="true", "dial entry not exported")
    require(not any(a.get(A+"name")=="android.intent.action.CALL"
                    for a in dial.findall("intent-filter/action")), "dial entry must not handle ACTION_CALL")
    filters = [f for f in filters if any(c.get(A+"name")=="android.intent.category.DEFAULT"
                                        for c in f.findall("category"))]
    require(any(not f.findall("data") for f in filters), "missing empty ACTION_DIAL")
    require(any(any(d.get(A+"scheme")=="tel" for d in f.findall("data")) for f in filters), "missing tel ACTION_DIAL")
    require(service is not None and service.get(A+"exported")=="true", "missing exported service")
    require(service.get(A+"permission")=="android.permission.BIND_INCALL_SERVICE", "unprotected in-call service")
    metadata={e.get(A+"name"):e.get(A+"value") for e in service.findall("meta-data")}
    require(metadata.get("android.telecom.IN_CALL_SERVICE_UI")=="true", "missing call UI flag")
    require(metadata.get("android.telecom.IN_CALL_SERVICE_RINGING")=="false", "unexpected ringtone ownership")
    require(any(a.get(A+"name")=="android.telecom.InCallService" for a in service.findall("intent-filter/action")), "missing service binding intent")

if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("manifest")
    modes=parser.add_mutually_exclusive_group()
    modes.add_argument("--experimental",action="store_true")
    modes.add_argument("--system-dialer",action="store_true")
    args=parser.parse_args()
    check(ET.parse(args.manifest).getroot(),args.experimental,args.system_dialer)
    print("Dialer manifest contract verified:",args.manifest)
