#!/usr/bin/env python3
"""Packaging verifier tests; synthetic ZIPs, not Android execution."""
import hashlib
import importlib.util
from pathlib import Path
import tempfile
import unittest
import zipfile

spec=importlib.util.spec_from_file_location("verify",Path(__file__).with_name("verify-local-llm-qa.py"))
verify=importlib.util.module_from_spec(spec)
spec.loader.exec_module(verify)
class PackagingTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root=Path(self.temp.name)
        self.lib=self.root/"lib.so"
        self.lib.write_bytes(b"fixture")
        self.apk=self.root/"fixture.apk"
        self.manifest=self.root/"manifest.xml"
        self.xml='<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.dpsmpx.dpcall.debug"><application><service android:name=".archive.platform.BackgroundAsrService" android:exported="false" android:stopWithTask="true" android:foregroundServiceType="dataSync"/><service android:name=".call.CallService" android:exported="false" android:foregroundServiceType="microphone|phoneCall"/><service android:name=".call.ListenService" android:exported="false" android:foregroundServiceType="remoteMessaging"/><service android:name="com.dpsmpx.dpcall.llmqa.GenerationService" android:exported="false" android:isolatedProcess="true" android:process=":llm_worker"/><activity android:name="com.dpsmpx.dpcall.llmqa.QaActivity" android:exported="false"/></application></manifest>'
    def write(self,extra=None):
        data={verify.LIB:self.lib.read_bytes(),"assets/llama-sha256.txt":hashlib.sha256(self.lib.read_bytes()).hexdigest(),
              "assets/llama-revision.txt":verify.PIN,"assets/llama-LICENSE.txt":"MIT fixture"}
        data.update(extra or {})
        with zipfile.ZipFile(self.apk,"w") as z:
            for name,value in data.items():z.writestr(name,value)
        self.manifest.write_text(self.xml)
    def test_product_requires_isolated_worker_and_pinned_library_without_qa(self):
        xml=self.xml.split('<service android:name="com.dpsmpx.dpcall.llmqa.')[0]+(
            '<service android:name=".archive.platform.LocalInferenceService" android:exported="false" '
            'android:isolatedProcess="true" android:stopWithTask="true" android:process=":local_inference"/></application></manifest>')
        self.xml=xml
        self.write()
        verify.product(self.apk,self.lib,self.manifest)
        for bad in (xml.replace('isolatedProcess="true"','isolatedProcess="false"'),
                    xml.replace('android:exported="false" android:isolated','android:exported="true" android:isolated'),
                    xml.replace(':local_inference',':llm_worker'),
                    xml.replace('</application>','<activity android:name=".llmqa.QaActivity"/></application>')):
            self.manifest.write_text(bad)
            with self.assertRaises(ValueError): verify.product(self.apk,self.lib,self.manifest)
        for extra in ({verify.LIB:b"wrong"},{"assets/model.gguf":b"bad"}):
            self.write(extra)
            with self.assertRaises(ValueError): verify.product(self.apk,self.lib,self.manifest)

    def test_integrated_valid(self):
        self.write();verify.integrated(self.apk,self.lib,self.manifest)
    def test_ordinary_rejects_worker_even_without_native(self):
        self.manifest.write_text(self.xml)
        with zipfile.ZipFile(self.apk,"w"):pass
        with self.assertRaises(ValueError):verify.ordinary(self.apk,self.manifest)
    def test_ordinary_allows_normal_manifest(self):
        self.manifest.write_text('<manifest package="com.dpsmpx.dpcall"><application/></manifest>')
        with zipfile.ZipFile(self.apk,"w"):pass
        verify.ordinary(self.apk,self.manifest)
    def test_integrated_rejects_exported_or_unisolated(self):
        self.write()
        for xml in (self.xml.replace('android:exported="false"','android:exported="true"'),self.xml.replace('isolatedProcess="true"','isolatedProcess="false"')):
            self.manifest.write_text(xml)
            with self.assertRaises(ValueError):verify.integrated(self.apk,self.lib,self.manifest)
    def test_integrated_rejects_release_id(self):
        self.write();self.manifest.write_text(self.xml.replace("com.dpsmpx.dpcall.debug","com.dpsmpx.dpcall"))
        with self.assertRaises(ValueError):verify.integrated(self.apk,self.lib,self.manifest)
    def test_integrated_rejects_weight_and_wrong_library(self):
        for extra in ({"assets/model.gguf":b"bad"},{verify.LIB:b"changed"},{"lib/x86_64/libdpcall_llm_qa.so":b"other"}):
            self.write(extra)
            with self.assertRaises(ValueError):verify.integrated(self.apk,self.lib,self.manifest)
    def test_integrated_rejects_dialer_permission(self):
        self.write();self.manifest.write_text(self.xml.replace("<application>",'<uses-permission android:name="android.permission.CALL_PHONE"/><application>'))
        with self.assertRaises(ValueError):verify.integrated(self.apk,self.lib,self.manifest)
    def test_foreground_service_missing_or_duplicate(self):
        import xml.etree.ElementTree as ET
        for name in verify.FOREGROUND_TYPES:
            for duplicate in (False,True):
                self.write()
                root=ET.fromstring(self.xml)
                app=root.find("application")
                service=next(s for s in app.findall("service") if verify.service_name(s)==name)
                if duplicate:
                    app.append(ET.fromstring(ET.tostring(service)))
                else:
                    app.remove(service)
                ET.ElementTree(root).write(self.manifest,encoding="unicode")
                with self.assertRaises(ValueError):verify.integrated(self.apk,self.lib,self.manifest)

    def test_foreground_service_type_and_visibility(self):
        import xml.etree.ElementTree as ET
        for name in verify.FOREGROUND_TYPES:
            for key,value in (("foregroundServiceType",""),("foregroundServiceType","location"),("exported","true")):
                self.write()
                root=ET.fromstring(self.xml)
                service=next(s for s in root.iter("service") if verify.service_name(s)==name)
                service.set(verify.NS+key,value)
                ET.ElementTree(root).write(self.manifest,encoding="unicode")
                with self.assertRaises(ValueError):verify.integrated(self.apk,self.lib,self.manifest)

    def test_foreground_asr_stop_with_task(self):
        self.write();self.manifest.write_text(self.xml.replace('stopWithTask="true"','stopWithTask="false"'))
        with self.assertRaises(ValueError):verify.integrated(self.apk,self.lib,self.manifest)

    def test_foreground_service_types_order_and_qualified_names(self):
        self.write()
        xml=self.xml.replace("microphone|phoneCall","phoneCall|microphone")
        for name in verify.FOREGROUND_TYPES:
            xml=xml.replace('android:name="'+name.removeprefix("com.dpsmpx.dpcall")+'"','android:name="'+name+'"')
        self.manifest.write_text(xml)
        verify.integrated(self.apk,self.lib,self.manifest)

    def test_foreground_binary_mask_variants(self):
        for values in (("0x1","0x84","0x200"),("1","132","512")):
            self.write()
            xml=self.xml
            for symbolic,mask in zip(("dataSync","microphone|phoneCall","remoteMessaging"),values):
                xml=xml.replace('foregroundServiceType="'+symbolic+'"','foregroundServiceType="'+mask+'"')
            self.manifest.write_text(xml)
            verify.integrated(self.apk,self.lib,self.manifest)

    def test_foreground_binary_mask_rejects_extra_missing_bits(self):
        for mask in ("0x85","0x80","0x484","0","0xnothex"):
            self.write()
            self.manifest.write_text(self.xml.replace("microphone|phoneCall",mask))
            with self.assertRaises(ValueError):verify.integrated(self.apk,self.lib,self.manifest)

    def test_overlay_matches_main_manifest(self):
        import xml.etree.ElementTree as ET
        repo=Path(__file__).resolve().parent.parent
        for path in ("app/src/main/AndroidManifest.xml","app/src/experimentalLlm/AndroidManifest.xml"):
            verify.verify_foreground_services(ET.parse(repo/path).getroot())

if __name__=="__main__":unittest.main()
