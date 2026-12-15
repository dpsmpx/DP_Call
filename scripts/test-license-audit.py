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
        for file in (mod.ORIGINALS | mod.TOR_ORIGINAL).values():
            path = self.root / file
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(file, encoding="utf-8")
    def tearDown(self):
        self.temp.cleanup()
    def apk(self, flavor="standard", change=None, remove=None):
        data = {a: (self.root / p).read_bytes() for a,p in (mod.ORIGINALS | (mod.TOR_ORIGINAL if flavor == "tor" else {})).items()}
        data.update({
            "assets/about/maven.txt": f"Resolved runtime module graph — {flavor}Release\nx:y:1\n",
            "assets/about/binary-notices.txt": "Original notices\n",
            "assets/about/coverage.tsv": "kind\tcomponent\tstatus\nmaven\tx:y:1\tUNVERIFIED_POM\n",
            "assets/carrier-licenses.txt": "Resolved Android Go modules (arm/arm64 imported package graphs):\nMODULE example v1\nUNVERIFIED — fixture\n",
        })
        for abi in ("arm64-v8a","armeabi-v7a"):
            for lib in ("libgojni.so","libvosk.so","libjnidispatch.so") + (("libtor.so",) if flavor=="tor" else ()):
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
        report = mod.audit(self.apk(),"standard",self.root)
        self.assertFalse(report["complete"])
        self.assertEqual(report["maven_modules"],1)
        self.assertEqual(report["pom_declared"],0)
        self.assertEqual(len(report["go_unverified"]),1)
        self.assertEqual(len(report["native_libraries"]),6)
    def test_tor(self):
        self.assertEqual(len(mod.audit(self.apk("tor"),"tor",self.root)["native_libraries"]),8)
    def test_changed_notice(self):
        with self.assertRaises(ValueError):
            mod.audit(self.apk(change={"assets/about/getstream.txt":"changed"}),"standard",self.root)
    def test_missing_notice(self):
        with self.assertRaises(KeyError):
            mod.audit(self.apk(remove="assets/about/coverage.tsv"),"standard",self.root)
    def test_wrong_flavor(self):
        with self.assertRaises(ValueError):
            mod.audit(self.apk(change={"assets/about/maven.txt":"Resolved runtime module graph — torRelease\nx:y:1\n"}),"standard",self.root)
    def test_native_mismatch(self):
        with self.assertRaises(ValueError):
            mod.audit(self.apk(remove="lib/arm64-v8a/libvosk.so"),"standard",self.root)
    def test_graph_mismatch(self):
        with self.assertRaises(ValueError):
            mod.audit(self.apk(change={"assets/about/coverage.tsv":"kind\tcomponent\tstatus\nmaven\tx:z:1\tPOM_DECLARED\n"}),"standard",self.root)
    def test_host_only_go_graph(self):
        with self.assertRaises(ValueError):
            mod.audit(self.apk(change={"assets/carrier-licenses.txt":"MODULE example v1\n"}),"standard",self.root)

if __name__ == "__main__":
    unittest.main()
