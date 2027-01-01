#!/usr/bin/env python3
import importlib.util
from pathlib import Path
import tempfile
import unittest
import zipfile

spec = importlib.util.spec_from_file_location("license_audit", Path(__file__).with_name("license-audit.py"))
mod = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mod)

class LicenseAuditTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        for file in mod.ORIGINALS.values():
            path = self.root / file
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(file, encoding="utf-8")
    def tearDown(self):
        self.temp.cleanup()
    def apk(self, change=None, remove=None):
        data = {a: (self.root / p).read_bytes() for a,p in mod.ORIGINALS.items()}
        data.update({
            "assets/rnnoise-LICENSE.txt": "Xiph.Org Foundation\nOctasic Inc.\n",
            "assets/about/maven.txt": "Resolved runtime module graph — release\nx:y:1\n",
            "assets/about/binary-notices.txt": "Original notices\n",
            "assets/about/coverage.tsv": "kind\tcomponent\tstatus\nmaven\tx:y:1\tUNVERIFIED_POM\n",
            "assets/carrier-licenses.txt": "Resolved Android Go modules (arm/arm64 imported package graphs):\nMODULE github.com/tladesignz/IPtProxy.git v0.0.0\nUNVERIFIED — fixture\n",
        })
        for abi in ("arm64-v8a","armeabi-v7a"):
            for lib in ("libgojni.so","libvosk.so","libjnidispatch.so","libtor.so","libdpcall_rnnoise.so","libdpcall_sim.so"):
                data[f"lib/{abi}/{lib}"] = b"fixture"
        data.update(change or {})
        if remove:
            del data[remove]
        path = self.root / "fixture.apk"
        with zipfile.ZipFile(path,"w") as z:
            for name, value in data.items():
                z.writestr(name,value)
        return path
    def test_incomplete_not_greenwashed(self):
        report = mod.audit(self.apk(),self.root)
        self.assertFalse(report["complete"])
        self.assertEqual(report["maven_modules"],1)
        self.assertEqual(report["pom_declared"],0)
        self.assertEqual(len(report["go_unverified"]),1)
        self.assertEqual(len(report["native_libraries"]),12)
    def test_tor_required_for_both_abis(self):
        for abi in ("arm64-v8a","armeabi-v7a"):
            with self.assertRaises(ValueError):
                mod.audit(self.apk(remove=f"lib/{abi}/libtor.so"), self.root)
    def test_rnnoise_required_for_both_abis(self):
        for abi in ("arm64-v8a","armeabi-v7a"):
            with self.assertRaises(ValueError):
                mod.audit(self.apk(remove=f"lib/{abi}/libdpcall_rnnoise.so"), self.root)
    def test_sim_required_for_both_abis(self):
        for abi in ("arm64-v8a", "armeabi-v7a"):
            with self.subTest(abi=abi), self.assertRaisesRegex(
                ValueError, rf"Missing native library {abi}/libdpcall_sim\.so$"
            ):
                mod.audit(self.apk(remove=f"lib/{abi}/libdpcall_sim.so"), self.root)
    def test_rnnoise_notice_required(self):
        with self.assertRaises(KeyError):
            mod.audit(self.apk(remove="assets/rnnoise-LICENSE.txt"), self.root)
        with self.assertRaises(ValueError):
            mod.audit(self.apk(change={"assets/rnnoise-LICENSE.txt":"Xiph.Org Foundation"}), self.root)
    def test_tor_wrapper_required(self):
        with self.assertRaises(KeyError):
            mod.audit(self.apk(remove="assets/about/tor-wrapper.txt"), self.root)
    def test_missing_bridge_graph(self):
        with self.assertRaises(ValueError):
            mod.audit(self.apk(change={"assets/carrier-licenses.txt":
                "Resolved Android Go modules (arm/arm64 imported package graphs):\nMODULE example v1\n"}), self.root)
    def test_changed_notice(self):
        with self.assertRaises(ValueError):
            mod.audit(self.apk(change={"assets/about/getstream.txt":"changed"}),self.root)
    def test_missing_notice(self):
        with self.assertRaises(KeyError):
            mod.audit(self.apk(remove="assets/about/coverage.tsv"),self.root)
    def test_wrong_build_type(self):
        with self.assertRaises(ValueError):
            mod.audit(self.apk(change={"assets/about/maven.txt":"Resolved runtime module graph — debug\nx:y:1\n"}),self.root)
    def test_native_mismatch(self):
        with self.assertRaises(ValueError):
            mod.audit(self.apk(remove="lib/arm64-v8a/libvosk.so"),self.root)
    def test_graph_mismatch(self):
        with self.assertRaises(ValueError):
            mod.audit(self.apk(change={"assets/about/coverage.tsv":"kind\tcomponent\tstatus\nmaven\tx:z:1\tPOM_DECLARED\n"}),self.root)
    def test_host_only_go_graph(self):
        with self.assertRaises(ValueError):
            mod.audit(self.apk(change={"assets/carrier-licenses.txt":"MODULE github.com/tladesignz/IPtProxy.git v0.0.0\n"}),self.root)

if __name__ == "__main__":
    unittest.main()
