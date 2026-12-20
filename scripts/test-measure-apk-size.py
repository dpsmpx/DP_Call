#!/usr/bin/env python3
import importlib.util
import tempfile
from pathlib import Path
import unittest
import warnings
import zipfile
import hashlib

spec=importlib.util.spec_from_file_location("metrics",Path(__file__).with_name("measure-apk-size.py"))
metrics=importlib.util.module_from_spec(spec);spec.loader.exec_module(metrics)

class ApkSizeTest(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory();self.addCleanup(tmp.cleanup)
        self.apk=Path(tmp.name)/"test.apk"
    def write(self,entries):
        with zipfile.ZipFile(self.apk,"w",compression=zipfile.ZIP_DEFLATED) as out:
            for name,data in entries:out.writestr(name,data)
    def test_exact_bytes_and_grouping(self):
        self.write([("AndroidManifest.xml",b"x"),("classes.dex",b"a"*20),("classes2.dex",b"b"*10),
                    ("lib/arm64-v8a/libx.so",b"c"*11),("assets/model.txt",b"d"*8),
                    ("resources.arsc",b"e"*4),("res/raw/a",b"f"*7)])
        result=metrics.measure(self.apk)
        self.assertEqual(self.apk.stat().st_size,result["apk_bytes"])
        self.assertEqual(hashlib.sha256(self.apk.read_bytes()).hexdigest(),result["sha256"])
        self.assertEqual(30,result["groups"]["dex"]["uncompressed_bytes"])
        self.assertEqual(11,result["groups"]["native"]["uncompressed_bytes"])
        self.assertEqual(11,result["groups"]["resources"]["uncompressed_bytes"])
        self.assertEqual(8,result["groups"]["assets"]["uncompressed_bytes"])
    def test_missing_manifest_rejected(self):
        self.write([("classes.dex",b"x")])
        with self.assertRaises(ValueError):metrics.measure(self.apk)
    def test_duplicate_entry_rejected(self):
        with warnings.catch_warnings():
            warnings.simplefilter("ignore")
            self.write([("AndroidManifest.xml",b"x"),("classes.dex",b"x"),("classes.dex",b"y")])
        with self.assertRaises(ValueError):metrics.measure(self.apk)
    def test_checkout_and_device_status(self):
        self.write([("AndroidManifest.xml",b"x"),("classes.dex",b"x")])
        result=metrics.report(self.apk,"a"*40)
        self.assertEqual(metrics.measure(self.apk),result["apk"])
        self.assertEqual("NOT_RUN",result["device_metrics"])
        with self.assertRaises(ValueError):metrics.report(self.apk,"main")
if __name__=="__main__":unittest.main()
