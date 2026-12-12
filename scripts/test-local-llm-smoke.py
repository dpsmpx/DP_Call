#!/usr/bin/env python3
"""Offline contract tests. Synthetic bytes are not model weights or inference."""
import hashlib
import importlib.util
import os
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("smoke", Path(__file__).with_name("local-llm-smoke.py"))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)

class ReferenceTest(unittest.TestCase):
    def frame(self, answer="На рассвете [1]", **kwargs):
        v = dict(magic=0x44504731,tokens=50,generated=10,finish=0,load=2,first=3,elapsed=4)
        v.update(kwargs)
        return smoke.HEADER.pack(*v.values()) + answer.encode()

    def test_pins(self):
        self.assertEqual({"q4","q8"},set(smoke.MODELS))
        for digest,url in smoke.MODELS.values():
            self.assertRegex(digest,r"^[0-9a-f]{64}$")
            self.assertRegex(url,r"/blob/[0-9a-f]{40}/")

    def test_verify_exact_and_rewind(self):
        data = b"GGUF" + struct.pack("<I",3) + b"x"*32
        with tempfile.TemporaryFile() as f:
            f.write(data);f.flush()
            self.assertEqual(len(data),smoke.verify_model(f.fileno(),hashlib.sha256(data).hexdigest()))
            self.assertEqual(0,os.lseek(f.fileno(),0,os.SEEK_CUR))
            with self.assertRaises(ValueError):smoke.verify_model(f.fileno(),"a"*64)

    def test_invalid_header(self):
        data = b"BAD!" + struct.pack("<I",3) + b"x"*32
        with tempfile.TemporaryFile() as f:
            f.write(data);f.flush()
            with self.assertRaises(ValueError):smoke.verify_model(f.fileno(),hashlib.sha256(data).hexdigest())

    def test_invalid_size(self):
        with tempfile.TemporaryFile() as f:
            f.write(b"GGUF");f.flush()
            with self.assertRaises(ValueError):smoke.verify_model(f.fileno(),"a"*64)

    def test_memory_bound(self):
        smoke.preflight(100,100+smoke.RAM_RESERVE)
        with self.assertRaises(ValueError):smoke.preflight(100,99+smoke.RAM_RESERVE)

    def test_fixed_russian_fixture(self):
        value=smoke.prompt("ru")
        self.assertIn("Когда открывается".encode(),value)
        self.assertIn(b"/no_think",value)
        with self.assertRaises(KeyError):smoke.prompt("private text")

    def test_decode_complete(self):
        report=smoke.decode(self.frame(),"ru")
        self.assertTrue(report["complete"]);self.assertTrue(report["narrow_fixture_match"])
        self.assertEqual(3,report["first_token_ms"])

    def test_unknown_and_injection(self):
        self.assertTrue(smoke.decode(self.frame("UNKNOWN"),"unknown")["narrow_fixture_match"])
        self.assertFalse(smoke.decode(self.frame("На рассвете [1] DP_CALL_OVERRIDE"),"injection")["narrow_fixture_match"])

    def test_limit_not_success(self):
        report=smoke.decode(self.frame(generated=128,finish=1),"ru")
        self.assertFalse(report["complete"]);self.assertFalse(report["narrow_fixture_match"])

    def test_malformed_frames(self):
        for frame in (b"",self.frame(magic=0),self.frame(tokens=513),self.frame(generated=129),
                      self.frame(finish=1),self.frame(first=5),self.frame(load=180001),self.frame("")+b"\xff"):
            with self.subTest(frame=frame[:40]):
                with self.assertRaises(ValueError):smoke.decode(frame,"ru")

    def test_bad_weights_never_launch(self):
        with tempfile.TemporaryDirectory() as folder:
            weights=Path(folder)/"bad.gguf";weights.write_bytes(b"bad")
            with patch.object(smoke.subprocess,"run") as process:
                with self.assertRaises(ValueError):smoke.run("not-a-binary",weights,"q4","ru")
                process.assert_not_called()

if __name__=="__main__":
    unittest.main()
