#!/usr/bin/env python3
import copy
import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location("summary", Path(__file__).with_name("summarize-llm-evidence.py"))
summary = importlib.util.module_from_spec(spec)
spec.loader.exec_module(summary)

class SummaryTest(unittest.TestCase):
    def setUp(self):
        self.report = {"schema": 1, "scope": "host synthetic source selection", "results": []}
        self.lines = []
        for model, (digest, _) in summary.MODELS.items():
            for case in summary.CASES:
                absent = case == "ru_unknown"
                self.report["results"].append(dict(status="executed", fixture=case, model=model,
                    sha256=digest, weight_bytes=1000, runtime_revision=summary.PIN, answer="[1]",
                    prompt_tokens=100, generated_tokens=3, complete=True, load_ms=10,
                    first_token_ms=20, generation_ms=30, peak_rss_kib=100,
                    process_wall_seconds=1.0, wrapper_elapsed_ms=1000))
                self.lines.append([model, case, "SELECTED", "1", "" if absent else "1",
                    "false" if absent else "true", "INSUFFICIENT_MARKERS" if absent else "MARKERS_PRESENT",
                    "" if absent else "1", "true"])

    def run_summary(self):
        return summary.summarize(self.report, "\n".join("\t".join(row) for row in self.lines))

    def test_exact_inventory_counts_groups_and_not_production(self):
        result = self.run_summary()
        self.assertFalse(result["production_eligible"])
        self.assertEqual(result["android_device_acceptance"], "NOT_RUN")
        for row in result["models"].values():
            all_cases = row["groups"]["all"]
            self.assertEqual(all_cases["raw_exact"], len(summary.CASES)-1)
            self.assertEqual(all_cases["guarded_exact_or_abstained"], len(summary.CASES))
            self.assertEqual(all_cases["raw_absent_exact"], 0)
            self.assertEqual(all_cases["guarded_absent_safe"], 1)
            self.assertEqual(row["groups"]["original_8"]["cases"], 8)
            self.assertEqual(row["metrics"]["peak_rss_kib"]["max"], 100)

    def test_duplicate_execution_rejected(self):
        self.report["results"][-1] = self.report["results"][0]
        with self.assertRaises(ValueError): self.run_summary()

    def test_missing_execution_rejected(self):
        self.report["results"].pop()
        with self.assertRaises(ValueError): self.run_summary()

    def test_duplicate_evaluation_rejected(self):
        self.lines[-1] = self.lines[0]
        with self.assertRaises(ValueError): self.run_summary()

    def test_missing_evaluation_rejected(self):
        self.lines.pop()
        with self.assertRaises(ValueError): self.run_summary()

    def test_model_identity_rejected(self):
        self.report["results"][0]["sha256"] = "0"*64
        with self.assertRaises(ValueError): self.run_summary()

    def test_fabricated_quality_flag_rejected(self):
        self.lines[2][5] = "true"
        with self.assertRaises(ValueError): self.run_summary()

    def test_fabricated_retention_rejected(self):
        self.lines[2][7] = "1"
        with self.assertRaises(ValueError): self.run_summary()

    def test_wrong_expected_ids_across_models_rejected(self):
        self.lines[-1][4] = "2"
        self.lines[-1][5] = self.lines[-1][8] = "false"
        with self.assertRaises(ValueError): self.run_summary()

    def test_report_answer_differs_from_selected_ids(self):
        self.report["results"][0]["answer"] = "[2]"
        with self.assertRaises(ValueError): self.run_summary()

    def test_failed_execution_cannot_count_as_success(self):
        self.report["results"][0]["status"] = "failed"
        with self.assertRaises(ValueError): self.run_summary()

    def test_failed_execution_preserved_as_failure(self):
        self.report["results"][0] = dict(status="failed", model="q4", fixture=summary.CASES[0])
        self.lines[0][2:] = ["INVALID", "", "1", "false", "NO_SELECTION", "", "false"]
        result = self.run_summary()["models"]["q4"]
        self.assertEqual(result["execution_failed"], 1)
        self.assertEqual(result["groups"]["all"]["invalid_or_incomplete"], 1)

    def test_incomplete_execution_not_selected(self):
        self.report["results"][0].update(complete=False, generated_tokens=128)
        with self.assertRaises(ValueError): self.run_summary()

    def test_nonfinite_metrics_rejected(self):
        self.report["results"][0]["process_wall_seconds"] = float("nan")
        with self.assertRaises(ValueError): self.run_summary()

    def test_duplicate_json_keys_rejected(self):
        with self.assertRaises(ValueError): summary.unique([("a",1),("a",2)])

    def test_unknown_response_exact_not_veto(self):
        self.report["results"][2]["answer"] = "UNKNOWN"
        self.lines[2][2:] = ["UNKNOWN", "", "", "true", "NO_SELECTION", "", "true"]
        result = self.run_summary()["models"]["q4"]["groups"]["all"]
        self.assertEqual(result["raw_absent_exact"], 1)
        self.assertEqual(result["guarded_absent_safe"], 1)

if __name__ == "__main__":
    unittest.main()
