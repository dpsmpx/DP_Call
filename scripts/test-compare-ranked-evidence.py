#!/usr/bin/env python3
import importlib.util
from pathlib import Path
import unittest

spec=importlib.util.spec_from_file_location("paired",Path(__file__).with_name("compare-ranked-evidence.py"))
paired=importlib.util.module_from_spec(spec)
spec.loader.exec_module(paired)

class MappingTest(unittest.TestCase):
    def setUp(self):
        self.original={"x":b"Question\nSources:\n[1] delivery\n[2] repair\nEnd\n"}
        self.ranked={"x":b"Question\nSources:\n[1] repair\n[2] delivery\nEnd\n"}

    def check(self,mapping="x\t2,1"):
        return paired.mapping_for(self.original,self.ranked,mapping)

    def test_correct_permutation(self):
        self.assertEqual(self.check(),{"x":(2,1)})

    def test_identity(self):
        self.ranked=self.original.copy()
        self.assertEqual(self.check("x\t1,2"),{"x":(1,2)})

    def test_wrong_order(self):
        with self.assertRaises(ValueError):self.check("x\t1,2")

    def test_duplicate_identity(self):
        with self.assertRaises(ValueError):self.check("x\t1,1")

    def test_missing_inventory(self):
        with self.assertRaises(ValueError):self.check("")

    def test_duplicate_case(self):
        with self.assertRaises(ValueError):self.check("x\t2,1\nx\t2,1")

    def test_changed_quote(self):
        self.ranked["x"]=self.ranked["x"].replace(b"repair",b"edited")
        with self.assertRaises(ValueError):self.check()

    def test_changed_question(self):
        self.ranked["x"]=self.ranked["x"].replace(b"Question",b"Other")
        with self.assertRaises(ValueError):self.check()

    def test_omitted_quote(self):
        self.ranked["x"]=self.ranked["x"].replace(b"[2] delivery\n",b"")
        with self.assertRaises(ValueError):self.check()

    def test_noncanonical_display_numbers(self):
        self.ranked["x"]=self.ranked["x"].replace(b"[2]",b"[3]")
        with self.assertRaises(ValueError):self.check()

    def test_moved_source_block(self):
        self.ranked["x"]=b"Question\nSources:\nEnd\n[1] repair\n[2] delivery\n"
        with self.assertRaises(ValueError):self.check()

if __name__=="__main__":
    unittest.main()
