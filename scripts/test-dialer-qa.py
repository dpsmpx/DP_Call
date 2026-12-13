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
        self.assertEqual("34-35", observed["api_band"])
        self.assertTrue(observed["telephony"])
        self.assertTrue(observed["experimental_package_present"])
        self.assertEqual("other", observed["default_dialer"])
        self.assertNotIn("private-path", str(observed))
        self.assertNotIn("com.other.dialer", str(observed))
        self.assertEqual(6, len(calls))
    def test_api_band_boundaries_are_not_acceptance(self):
        for sdk, band in ((25,"outside_planned_matrix"),(26,"26-28"),(28,"26-28"),
                          (29,"29-33"),(33,"29-33"),(34,"34-35"),(35,"34-35"),
                          (36,"outside_planned_matrix"),(None,None)):
            self.assertEqual(band,qa.api_band(sdk))
    def test_manual_case_ids_unique_and_unverified(self):
        self.assertEqual(len(qa.MANUAL_CASES),len(set(qa.MANUAL_CASES)))
        self.assertIn("screen_off_and_stale_scoped_entry",qa.MANUAL_CASES)
        self.assertTrue({"dial_entry_replacement_and_malformed_uri","dial_permission_consent_reset",
                         "dial_background_and_duplicate_dispatch","dial_t9_local_directory",
                         "dial_t9_prefill_only_and_stale_results","phone_shortcut_persistence_and_conflicts",
                         "phone_shortcut_prefill_only","phone_speed_hold_and_stale_gesture",
                         "phone_speed_filter_and_accessibility","phone_peer_link_explicit_and_unlink",
                         "phone_peer_link_stale_and_filters","unified_history_sources_and_filters",
                         "unified_history_auth_and_recording_links","contact_history_exact_scope",
                         "contact_history_handoff_and_auth","peer_recording_exact_provenance",
                         "peer_recording_history_navigation","peer_recording_filter_and_system_isolation",
                         "peer_recording_backup_provenance","protected_peer_history_save_and_retention",
                         "protected_peer_history_backup_restore","protected_peer_history_selection_and_delete",
                         "protected_peer_history_auto_opt_in","recent_peer_history_capacity_and_selection",
                         "recent_peer_history_independent_clear","recent_peer_history_unavailable_state",
                         "recent_peer_history_transaction_guard","transcript_manual_correction_and_restore",
                         "transcript_correction_auth_search_backup","transcript_export_reauth_and_formats",
                         "task_evidence_revision_review","conversation_notes_exact_quotes",
                         "conversation_notes_bounds_and_auth","conversation_question_rank_and_evidence",
                         "conversation_question_cancel_and_auth","archive_question_cross_record_rank",
                         "archive_question_coverage_and_auth","communication_statistics_exact_scope",
                         "communication_statistics_period_and_privacy","related_conversation_paired_evidence",
                         "related_conversation_bounds_and_auth","local_llm_reference_real_weights",
                         "local_llm_reference_privacy_and_limits","local_llm_android_isolated_fixture",
                         "local_llm_android_cancel_and_integrity","local_llm_host_real_benchmark",
                         "local_llm_host_resource_measurement","local_llm_evidence_selection_bounds",
                         "local_llm_evidence_selection_freshness","local_llm_actual_selector_benchmark",
                         "local_llm_unselected_context_freshness","local_llm_model_shelf_import_verify_remove",
                         "local_llm_model_shelf_isolation_and_cancel","local_llm_integrated_debug_worker",
                         "local_llm_integrated_device_resources","local_llm_explicit_fact_veto",
                         "local_llm_raw_vs_guarded_quality"}.issubset(qa.MANUAL_CASES))
        self.assertIn("emergency_routing_approved_lab_only",qa.MANUAL_CASES)
        result=qa.report(self.apk,self.sums,"b"*40,"analyzer","signer",
                         execute=lambda args:"<manifest/>" if args[0]=="analyzer" else "")
        self.assertEqual(dict.fromkeys(qa.MANUAL_CASES,"NOT_TESTED"),result["manual_acceptance"])
        self.assertFalse(result["production_eligible"])
    def test_unknown_output_is_not_evidence(self):
        results = iter(["device", "garbage", "private-string", None, None, "unsupported command"])
        result = qa.preflight("adb", lambda args: next(results))
        for field in ("sdk","api_band","android_release","telephony","experimental_package_present","default_dialer"):
            self.assertIsNone(result[field])

if __name__ == "__main__":
    unittest.main()
