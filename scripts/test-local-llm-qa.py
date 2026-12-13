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
        self.xml='<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.dpsmpx.dpcall.debug"><application><service android:name="com.dpsmpx.dpcall.llmqa.GenerationService" android:exported="false" android:isolatedProcess="true" android:process=":llm_worker"/><activity android:name="com.dpsmpx.dpcall.llmqa.QaActivity" android:exported="false"/></application></manifest>'
    def write(self,extra=None):
        data={verify.LIB:self.lib.read_bytes(),"assets/llama-sha256.txt":hashlib.sha256(self.lib.read_bytes()).hexdigest(),
              "assets/llama-revision.txt":verify.PIN,"assets/llama-LICENSE.txt":"MIT fixture"}
        data.update(extra or {})
        with zipfile.ZipFile(self.apk,"w") as z:
            for name,value in data.items():z.writestr(name,value)
        self.manifest.write_text(self.xml)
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
if __name__=="__main__":unittest.main()
