#!/usr/bin/env python3
import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import subprocess

spec=importlib.util.spec_from_file_location("qa",Path(__file__).with_name("llm-device-acceptance.py"))
qa=importlib.util.module_from_spec(spec);spec.loader.exec_module(qa)

class DeviceTest(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory();self.addCleanup(tmp.cleanup)
        self.apk=Path(tmp.name)/"DP_Call-LLM-QA.apk";self.apk.write_bytes(b"fixture")
        self.lib=Path(tmp.name)/"lib.so";self.lib.write_bytes(b"native")
        self.sums=self.apk.with_name("SHA256SUMS.txt")
        self.sums.write_text(qa.common.sha256(self.apk)+"  "+self.apk.name+"\n")
        self.source=self.preflight()
        self.record=qa.template(self.source,self.apk,35)
        self.record["device"]["oem_version"]="Fixture OEM"

    def preflight(self):
        def execute(args,**kwargs):
            return b"<manifest/>" if args[0]=="analyzer" else b"verified"
        with patch.object(qa.verify,"apk") as standalone,patch.object(qa.verify,"integrated") as integrated:
            result=qa.preflight(self.apk,self.sums,"a"*40,self.lib,"analyzer","signer",execute)
            (standalone if self.apk.name=="DP_Call-LLM-QA.apk" else integrated).assert_called_once()
            return result

    def summary(self):return qa.summarize(self.source,self.apk,self.record)

    def complete(self,key="q4_ru",matched=False):
        self.record["runs"][key]=dict(outcome="PASS",observation="Synthetic fixture",eos=True,narrow_match=matched,
            metrics=dict(load_ms=100,first_token_ms=10,generation_ms=50,prompt_tokens=80,
                         generated_tokens=10,peak_rss_kib=None,available_before_bytes=1000000))
        return self.record["runs"][key]

    def test_initial_inventory_all_not_tested(self):
        result=self.summary()
        self.assertEqual(len(qa.cases("standalone")),result["case_counts"]["NOT_TESTED"])
        self.assertEqual(0,result["models"]["q4"]["executed"])
        self.assertFalse(result["production_eligible"])

    def test_integrated_inventory_is_distinct(self):
        self.apk=self.apk.with_name("DP_Call-EXPERIMENTAL-LLM-debug.apk");self.apk.write_bytes(b"fixture")
        self.sums.write_text(qa.common.sha256(self.apk)+"  "+self.apk.name+"\n")
        source=self.preflight()
        record=qa.template(source,self.apk,30)
        self.assertIn("missing_installed_model_refused",record["cases"])
        self.assertNotIn("saf_read_only",record["cases"])

    def test_checksum_mismatch(self):
        self.sums.write_text("0"*64+"  "+self.apk.name+"\n")
        with self.assertRaises(ValueError):self.preflight()

    def test_signature_failure_propagates(self):
        def execute(args,**kwargs):
            if args[0]=="signer":raise subprocess.CalledProcessError(1,args)
            return b"<manifest/>"
        with patch.object(qa.verify,"apk"),self.assertRaises(subprocess.CalledProcessError):
            qa.preflight(self.apk,self.sums,"a"*40,self.lib,"analyzer","signer",execute)

    def test_tampered_apk_rejected(self):
        self.apk.write_bytes(b"changed")
        with self.assertRaises(ValueError):self.summary()

    def test_source_cannot_claim_device_pass(self):
        self.source["manual_runs"]["q4_ru"]="PASS"
        with self.assertRaises(ValueError):self.summary()

    def test_missing_case_and_run_rejected(self):
        for key in ("cases","runs"):
            row=self.record[key];name=next(iter(row));value=row.pop(name)
            with self.assertRaises(ValueError):self.summary()
            row[name]=value

    def test_valid_execution_not_quality_pass(self):
        self.complete()
        result=self.summary()
        self.assertEqual(1,result["models"]["q4"]["executed"])
        self.assertEqual(0,result["models"]["q4"]["narrow_matches"])
        self.assertIn("q4_ru",result["unresolved"])
        self.assertNotIn("Synthetic fixture",str(result))
        self.assertNotIn("Fixture OEM",str(result))

    def test_valid_quality_and_unavailable_rss(self):
        self.complete(matched=True)
        result=self.summary()
        self.assertEqual(1,result["models"]["q4"]["narrow_matches"])
        self.assertIsNone(result["models"]["q4"]["runs"]["ru"]["metrics"]["peak_rss_kib"])

    def test_incomplete_cannot_match(self):
        row=self.complete(matched=True);row["eos"]=False;row["metrics"]["generated_tokens"]=128
        with self.assertRaises(ValueError):self.summary()

    def test_inconsistent_metrics(self):
        row=self.complete();row["metrics"]["first_token_ms"]=100
        with self.assertRaises(ValueError):self.summary()

    def test_failed_run_cannot_contain_metrics(self):
        self.complete()["outcome"]="FAIL"
        with self.assertRaises(ValueError):self.summary()

    def test_bool_metric_refused(self):
        self.complete()["metrics"]["prompt_tokens"]=True
        with self.assertRaises(ValueError):self.summary()

    def test_invalid_device_and_identity(self):
        self.record["device"]["abi"]="x86_64"
        with self.assertRaises(ValueError):self.summary()
        self.record["device"]["abi"]="arm64-v8a"
        self.record["artifact"]=dict(self.record["artifact"],checkout_commit="b"*40)
        with self.assertRaises(ValueError):self.summary()

    def test_outcome_requires_observation(self):
        self.record["cases"]["cancel"]["outcome"]="PASS"
        with self.assertRaises(ValueError):self.summary()

    def test_never_promote_production(self):
        self.record["production_eligible"]=True
        with self.assertRaises(ValueError):self.summary()

if __name__=="__main__":unittest.main()
