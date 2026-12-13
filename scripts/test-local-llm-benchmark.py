#!/usr/bin/env python3
"""Offline tests, no model downloads or fake inference acceptance."""
import hashlib
import importlib.util
import json
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch

spec=importlib.util.spec_from_file_location("bench",Path(__file__).with_name("local-llm-benchmark.py"))
bench=importlib.util.module_from_spec(spec)
spec.loader.exec_module(bench)

class BenchmarkTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root=Path(self.temp.name)
        self.data=b"GGUF"+struct.pack("<I",3)+b"x"*32
        self.digest=hashlib.sha256(self.data).hexdigest()
        self.models={"test":(self.digest,"https://huggingface.co/test/model/blob/revision/file.gguf")}
        self.patcher=patch.object(bench.smoke,"MODELS",self.models)
        self.patcher.start()
        self.addCleanup(self.patcher.stop)
    def test_existing_verified_never_downloaded(self):
        bench.model_file(self.root,"test").write_bytes(self.data)
        with patch.object(bench.subprocess,"run") as process:
            bench.prepare(self.root,True)
            process.assert_not_called()
    def test_bad_cache_fails_closed(self):
        bench.model_file(self.root,"test").write_bytes(b"bad")
        with patch.object(bench.subprocess,"run") as process:
            with self.assertRaises(ValueError):bench.prepare(self.root,True)
            process.assert_not_called()
    def test_missing_no_implicit_download(self):
        with patch.object(bench.subprocess,"run") as process:
            with self.assertRaises(ValueError):bench.prepare(self.root)
            process.assert_not_called()
    def test_download_verified_before_publish(self):
        def fetch(command,**kwargs):
            self.assertIn("--max-filesize",command)
            self.assertEqual("https://huggingface.co/test/model/resolve/revision/file.gguf",command[-1])
            Path(command[command.index("--output")+1]).write_bytes(self.data)
        with patch.object(bench.subprocess,"run",side_effect=fetch):
            bench.prepare(self.root,True)
        self.assertEqual(self.data,bench.model_file(self.root,"test").read_bytes())
    def test_corrupt_download_not_published(self):
        def fetch(command,**kwargs):
            Path(command[command.index("--output")+1]).write_bytes(b"bad")
        with patch.object(bench.subprocess,"run",side_effect=fetch):
            with self.assertRaises(ValueError):bench.prepare(self.root,True)
        self.assertFalse(bench.model_file(self.root,"test").exists())
    def test_report_distinguishes_execution_and_quality(self):
        output=self.root/"report.json"
        def run(binary,weights,model,fixture,measure):
            self.assertTrue(measure)
            return dict(model=model,fixture=fixture,narrow_fixture_match=False)
        with patch.object(bench.smoke,"run",side_effect=run):
            self.assertTrue(bench.benchmark("unused",self.root,output))
        result=json.loads(output.read_text())
        self.assertEqual(4,len(result["results"]))
        self.assertTrue(all(not row["narrow_fixture_match"] for row in result["results"]))
    def test_failed_runtime_keeps_all_results(self):
        output=self.root/"report.json"
        with patch.object(bench.smoke,"run",side_effect=ValueError("test")):
            self.assertFalse(bench.benchmark("unused",self.root,output))
        result=json.loads(output.read_text())
        self.assertEqual(4,len(result["results"]))
        self.assertTrue(all(row["status"]=="failed" for row in result["results"]))

if __name__=="__main__":
    unittest.main()
