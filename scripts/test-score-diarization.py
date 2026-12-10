#!/usr/bin/env python3
import importlib.util
from pathlib import Path
import unittest

spec=importlib.util.spec_from_file_location("score",Path(__file__).with_name("score-diarization.py"))
module=importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)

def row(a,b,s):
    return {"startMs":a,"endMs":b,"speaker":None if s is None else "speaker-"+str(s)}

class ScoreTests(unittest.TestCase):
    def test_permutation(self):
        r=[row(0,100,1),row(100,200,2)]
        h=[row(0,100,2),row(100,200,1)]
        self.assertEqual(module.score(r,h)["errorRate"],0)
    def test_missed_false_confusion(self):
        r=[row(0,100,1),row(100,200,2)]
        h=[row(0,80,1),row(80,100,None),row(100,200,1),row(200,230,2)]
        # Mapping speaker-1 to reference speaker-2 gives 100 correct.
        s=module.score(r,h)
        self.assertEqual((s["missedMs"],s["falseAlarmMs"],s["confusionMs"]),(20,30,80))
        self.assertAlmostEqual(s["errorRate"],0.65)
    def test_empty_reference(self):
        self.assertIsNone(module.score([], [row(0,1,1)])["errorRate"])
    def test_overlap_and_private_fields_rejected(self):
        for r in [[row(0,10,1),row(5,15,2)],[dict(row(0,10,1),text="private")],[row(0,10,None)]]:
            with self.assertRaises(ValueError):
                module.score(r,[])
    def test_split_intervals(self):
        self.assertEqual(module.score([row(0,20,1)],[row(0,10,2),row(10,20,2)])["errorRate"],0)

if __name__ == "__main__":
    unittest.main()
