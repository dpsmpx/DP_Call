#!/usr/bin/env python3
"""Contract tests for role-capable release candidates and legacy isolation."""
import importlib.util
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

spec=importlib.util.spec_from_file_location("contract",Path(__file__).with_name("verify-dialer-manifest.py"))
contract=importlib.util.module_from_spec(spec);spec.loader.exec_module(contract)
A=contract.A

def fixture(capable=False,debug=False):
    root=ET.Element("manifest",{"package":contract.BASE+(".debug" if debug else "")})
    def permission(name):ET.SubElement(root,"uses-permission",{A+"name":"android.permission."+name})
    for name in ("INTERNET","RECORD_AUDIO","FOREGROUND_SERVICE","FOREGROUND_SERVICE_MICROPHONE",
                 "FOREGROUND_SERVICE_PHONE_CALL","FOREGROUND_SERVICE_REMOTE_MESSAGING","MANAGE_OWN_CALLS",
                 "POST_NOTIFICATIONS","USE_FULL_SCREEN_INTENT","WAKE_LOCK"):
        permission(name)
    app=ET.SubElement(root,"application")
    def add(tag,name,**attrs):return ET.SubElement(app,tag,{A+"name":name,**{A+k:v for k,v in attrs.items()}})
    for name in (".ui.MainActivity",".call.SignalReceiverActivity",".archive.ui.ArchiveActivity",".telephony.PhoneContactsActivity"):
        add("activity",name)
    add("service",".call.CallService",foregroundServiceType="microphone|phoneCall")
    add("service",".call.ListenService",foregroundServiceType="remoteMessaging")
    add("service","org.torproject.jni.TorService",exported="false",foregroundServiceType="remoteMessaging")
    add("receiver",".telephony.ManagedCallActionReceiver",exported="false")
    dial=add("activity",".telephony.DialEntryActivity",exported="true" if capable else "false")
    if capable:
        permission("SYSTEM_ALERT_WINDOW")
        add("activity",".telephony.ManagedCallsActivity",exported="false")
        permission("CALL_PHONE");permission("READ_CALL_LOG")
        for scheme in (None,"tel"):
            f=ET.SubElement(dial,"intent-filter")
            ET.SubElement(f,"action",{A+"name":"android.intent.action.DIAL"})
            ET.SubElement(f,"category",{A+"name":"android.intent.category.DEFAULT"})
            if scheme:ET.SubElement(f,"data",{A+"scheme":scheme})
        add("activity",".telephony.LocalScreeningActivity",exported="false")
        screen=add("service",".telephony.LocalCallScreeningService",exported="true",permission="android.permission.BIND_SCREENING_SERVICE")
        ET.SubElement(ET.SubElement(screen,"intent-filter"),"action",{A+"name":"android.telecom.CallScreeningService"})
        service=add("service",".telephony.ManagedInCallService",exported="true",permission="android.permission.BIND_INCALL_SERVICE")
        ET.SubElement(ET.SubElement(service,"intent-filter"),"action",{A+"name":"android.telecom.InCallService"})
        for key,value in (("UI","true"),("RINGING","false")):
            ET.SubElement(service,"meta-data",{A+"name":"android.telecom.IN_CALL_SERVICE_"+key,A+"value":value})
    return root

class ManifestTests(unittest.TestCase):
    def test_private_tor_service_required(self):
        root=fixture(True)
        app=root.find("application")
        tor=next(s for s in app.findall("service") if s.get(A+"name")=="org.torproject.jni.TorService")
        tor.set(A+"exported","true")
        with self.assertRaises(ValueError):contract.check(root,False,True)
        app.remove(tor)
        with self.assertRaises(ValueError):contract.check(root,False,True)
    def test_release_candidate(self):contract.check(fixture(True),False,True)
    def test_debug_candidate(self):contract.check(fixture(True,True),True)
    def test_legacy_isolation(self):contract.check(fixture(),False)
    def test_candidate_cannot_be_legacy(self):
        with self.assertRaises(ValueError):contract.check(fixture(True),False)
    def test_legacy_cannot_be_candidate(self):
        with self.assertRaises(ValueError):contract.check(fixture(),False,True)
    def test_debug_cannot_be_release(self):
        with self.assertRaises(ValueError):contract.check(fixture(True,True),False,True)
    def test_ambiguous_mode_rejected(self):
        with self.assertRaises(ValueError):contract.check(fixture(True,True),True,True)
    def test_missing_binding_permission(self):
        root=fixture(True)
        svc=next(s for s in root.findall("application/service") if s.get(A+"name")==".telephony.ManagedInCallService")
        svc.attrib.pop(A+"permission")
        with self.assertRaises(ValueError):contract.check(root,False,True)
    def test_unprotected_screening_rejected(self):
        root=fixture(True)
        svc=next(s for s in root.findall("application/service") if s.get(A+"name")==".telephony.LocalCallScreeningService")
        svc.attrib.pop(A+"permission")
        with self.assertRaises(ValueError):contract.check(root,False,True)
    def test_privileged_capture_rejected(self):
        root=fixture(True);ET.SubElement(root,"uses-permission",{A+"name":"android.permission.CAPTURE_AUDIO_OUTPUT"})
        with self.assertRaises(ValueError):contract.check(root,False,True)
    def test_both_dial_filters_require_default_category(self):
        for index in (0,1):
            root=fixture(True)
            dial=next(s for s in root.findall("application/activity") if s.get(A+"name")==".telephony.DialEntryActivity")
            f=dial.findall("intent-filter")[index]
            f.remove(f.find("category"))
            with self.assertRaises(ValueError):contract.check(root,False,True)
    def test_missing_incoming_overlay_rejected(self):
        root=fixture(True)
        root.remove(next(item for item in root.findall("uses-permission")
                         if item.get(A+"name")=="android.permission.SYSTEM_ALERT_WINDOW"))
        with self.assertRaisesRegex(ValueError,"incoming call overlay"):contract.check(root,False,True)
    def test_exposed_incall_screen_rejected(self):
        root=fixture(True)
        screen=next(s for s in root.findall("application/activity") if s.get(A+"name")==".telephony.ManagedCallsActivity")
        screen.set(A+"exported","true")
        with self.assertRaises(ValueError):contract.check(root,False,True)
    def test_direct_call_filter_rejected(self):
        root=fixture(True)
        dial=next(s for s in root.findall("application/activity") if s.get(A+"name")==".telephony.DialEntryActivity")
        ET.SubElement(dial.find("intent-filter"),"action",{A+"name":"android.intent.action.CALL"})
        with self.assertRaises(ValueError):contract.check(root,False,True)
    def test_missing_tel_action_rejected(self):
        root=fixture(True)
        dial=next(s for s in root.findall("application/activity") if s.get(A+"name")==".telephony.DialEntryActivity")
        dial.remove(dial.findall("intent-filter")[1])
        with self.assertRaises(ValueError):contract.check(root,False,True)

if __name__=="__main__":unittest.main()
