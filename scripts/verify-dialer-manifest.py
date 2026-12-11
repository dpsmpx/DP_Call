#!/usr/bin/env python3
"""Verify decoded APK manifests, not just source overlays."""
import argparse
import xml.etree.ElementTree as ET

A = "{http://schemas.android.com/apk/res/android}"
BASE = "com.dpsmpx.dpcall"
def check(root, experimental):
    def require(condition, message):
        if not condition:
            raise ValueError(message)
    require(root.get("package") == BASE + (".debug" if experimental else ""), "unexpected package")
    permissions = {e.get(A+"name") for e in root.findall("uses-permission")}
    app = root.find("application")
    require(app is not None, "missing application")
    def component(tag, name):
        return next((e for e in app.findall(tag) if e.get(A+"name") in (name, BASE+name)), None)
    dial = component("activity", ".telephony.DialEntryActivity")
    service = component("service", ".telephony.ManagedInCallService")
    receiver = component("receiver", ".telephony.ManagedCallActionReceiver")
    require(dial is not None and receiver is not None, "missing dialer components")
    require(receiver.get(A+"exported") == "false", "exported action receiver")
    for permission in ("android.permission.CALL_PHONE", "android.permission.READ_CALL_LOG"):
        require((permission in permissions) == experimental, "unexpected permission: "+permission)
    require("android.permission.WRITE_CALL_LOG" not in permissions, "call log write permission")
    require("android.permission.CAPTURE_AUDIO_OUTPUT" not in permissions, "privileged audio permission")
    filters = [f for f in dial.findall("intent-filter")
               if any(a.get(A+"name")=="android.intent.action.DIAL" for a in f.findall("action"))]
    if not experimental:
        require(service is None and not filters and dial.get(A+"exported")=="false", "normal APK advertises dialer")
        return
    require(dial.get(A+"exported")=="true", "dial entry not exported")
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
    parser.add_argument("--experimental",action="store_true")
    args=parser.parse_args()
    check(ET.parse(args.manifest).getroot(),args.experimental)
    print("Dialer manifest isolation verified:",args.manifest)
