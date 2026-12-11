import importlib.util
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("qa", Path(__file__).with_name("dialer-qa.py"))
qa = importlib.util.module_from_spec(spec)
spec.loader.exec_module(qa)

class QaTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.apk = Path(self.temp.name) / qa.APK_NAME
        self.apk.write_bytes(b"fixture")
        self.sums = self.apk.with_name("SHA256SUMS.txt")
        self.line = qa.digest(self.apk) + "  " + self.apk.name + "\n"
        self.sums.write_text(self.line)
    def test_hash_exact_and_corrupt(self):
        self.assertEqual(qa.digest(self.apk), qa.verify_hash(self.apk, self.sums))
        self.apk.write_bytes(b"changed")
        with self.assertRaises(ValueError):
            qa.verify_hash(self.apk, self.sums)
    def test_duplicate_or_wrong_entry(self):
        for text in (self.line * 2, self.line.replace(self.apk.name, "other.apk"), ""):
            self.sums.write_text(text)
            with self.assertRaises(ValueError):
                qa.verify_hash(self.apk, self.sums)
    def test_artifact_checks_never_claim_manual_pass(self):
        result = qa.report(self.apk, self.sums, "a"*40, "analyzer", "signer",
                           execute=lambda args: "<manifest/>" if args[0]=="analyzer" else "")
        self.assertEqual({"PASS"}, set(result["artifact_checks"].values()))
        self.assertEqual({"NOT_TESTED"}, set(result["manual_acceptance"].values()))
        self.assertFalse(result["production_eligible"])
        self.assertEqual("NOT_REQUESTED", result["device_preflight"]["status"])
    def test_manifest_signature_or_commit_failure(self):
        for tool in ("analyzer", "signer", qa.sys.executable):
            def execute(args):
                return None if args[0]==tool else "<manifest/>"
            with self.assertRaises(ValueError):
                qa.report(self.apk, self.sums, "a"*40, "analyzer", "signer", execute=execute)
        with self.assertRaises(ValueError):
            qa.report(self.apk, self.sums, "main", "analyzer", "signer")
    def test_no_device_no_shell(self):
        calls = []
        def execute(args):
            calls.append(args)
            return None
        self.assertEqual("UNAVAILABLE", qa.preflight("adb", execute)["status"])
        self.assertEqual([["adb","get-state"]], calls)
    def test_device_probe_only_allowlisted_fields(self):
        results = iter(["device", "35", "15", "feature:android.hardware.telephony",
                        "package:/data/app/private-path/base.apk", "com.other.dialer"])
        calls = []
        def execute(args):
            calls.append(args)
            return next(results)
        observed = qa.preflight("adb", execute)
        self.assertEqual(35, observed["sdk"])
        self.assertTrue(observed["telephony"])
        self.assertTrue(observed["experimental_package_present"])
        self.assertEqual("other", observed["default_dialer"])
        self.assertNotIn("private-path", str(observed))
        self.assertNotIn("com.other.dialer", str(observed))
        self.assertEqual(6, len(calls))
    def test_unknown_output_is_not_evidence(self):
        results = iter(["device", "garbage", "private-string", None, None, "unsupported command"])
        result = qa.preflight("adb", lambda args: next(results))
        for field in ("sdk","android_release","telephony","experimental_package_present","default_dialer"):
            self.assertIsNone(result[field])

if __name__ == "__main__":
    unittest.main()
