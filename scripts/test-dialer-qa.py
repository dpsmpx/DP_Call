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
        self.assertTrue({"phone_import_exact_selection_and_counts","phone_import_account_metadata_unavailable","phone_import_partial_sim_and_permission_revocation","phone_import_stale_preview_and_local_edit"}.issubset(qa.MANUAL_CASES))
        self.assertTrue({"screening_atomic_migration_and_reopen","screening_corrupt_snapshot_fail_open","screening_dataset_remove_legacy_no_resurrection","screening_storage_interrupted_write"}.issubset(qa.MANUAL_CASES))
        self.assertTrue({"primary_dialer_ordinary_no_external_handoff","route_chooser_mutual_exclusion","fallback_forward_exact_sim_cost_consent","fallback_forward_terminal_and_one_shot","fallback_reverse_exact_token_and_terminal","fallback_countdown_cancel_and_background","fallback_role_network_account_change","fallback_busy_reject_and_no_chain","fallback_contact_relink_and_parallel_call"}.issubset(qa.MANUAL_CASES))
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


acceptance_spec = importlib.util.spec_from_file_location(
    "acceptance", Path(__file__).with_name("device-acceptance.py"))
acceptance = importlib.util.module_from_spec(acceptance_spec)
acceptance_spec.loader.exec_module(acceptance)

class ManualAcceptanceTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.apk = Path(directory.name) / qa.APK_NAME
        self.apk.write_bytes(b"fixture")
        sums = self.apk.with_name("SHA256SUMS.txt")
        sums.write_text(qa.digest(self.apk) + "  " + self.apk.name + "\n")
        self.source = qa.report(self.apk, sums, "a"*40, "analyzer", "signer",
                                execute=lambda args: "<manifest/>" if args[0]=="analyzer" else "")
        self.record = acceptance.template(self.source, self.apk, 35)
        self.record["device"]["oem_version"] = "Test OEM / Android 15"

    def summary(self):
        return acceptance.summarize(self.source, self.apk, self.record)

    def test_initial_template_not_tested_and_excludes_llm(self):
        self.assertTrue(self.record["cases"])
        self.assertFalse(any(c.startswith("local_llm_") for c in self.record["cases"]))
        self.assertEqual(len(self.record["cases"]), self.summary()["counts"]["NOT_TESTED"])
        self.assertFalse(self.summary()["production_eligible"])

    def test_actual_outcomes_preserved_and_notes_not_echoed(self):
        self.record["cases"]["stock_dialer_restoration"] = {
            "outcome": "PASS", "observation": "Restored"}
        self.record["cases"]["p2p_overlap"] = {
            "outcome": "BLOCKED", "observation": "No second test device"}
        result = self.summary()
        self.assertEqual(1, result["counts"]["PASS"])
        self.assertEqual(1, result["counts"]["BLOCKED"])
        self.assertIn("p2p_overlap", result["unresolved"])
        self.assertNotIn("Restored", str(result))
        self.assertNotIn("Test OEM", str(result))

    def test_tampered_apk_rejected(self):
        self.apk.write_bytes(b"altered")
        with self.assertRaises(ValueError):
            self.summary()

    def test_mismatched_commit_rejected(self):
        self.record["artifact"]["checkout_commit"] = "b"*40
        with self.assertRaises(ValueError):
            self.summary()

    def test_incomplete_preflight_rejected(self):
        self.source["artifact_checks"]["signature"] = "FAIL"
        with self.assertRaises(ValueError):
            self.summary()

    def test_missing_case_rejected(self):
        self.record["cases"].pop("stock_dialer_restoration")
        with self.assertRaises(ValueError):
            self.summary()

    def test_observation_required(self):
        self.record["cases"]["p2p_overlap"]["outcome"] = "FAIL"
        with self.assertRaises(ValueError):
            self.summary()

    def test_emergency_requires_approved_lab(self):
        self.record["cases"]["emergency_routing_approved_lab_only"] = {
            "outcome": "PASS", "observation": "Lab observation"}
        with self.assertRaises(ValueError):
            self.summary()
        self.record["approved_emergency_lab"] = True
        self.assertEqual(1, self.summary()["counts"]["PASS"])

    def test_no_production_promotion_even_if_all_pass(self):
        for row in self.record["cases"].values():
            row.update(outcome="PASS", observation="Synthetic fixture only")
        self.record["approved_emergency_lab"] = True
        self.assertEqual([], self.summary()["unresolved"])
        self.assertFalse(self.summary()["production_eligible"])
        self.record["production_eligible"] = True
        with self.assertRaises(ValueError):
            self.summary()

    def test_invalid_sdk_or_unexpected_device_fields(self):
        self.record["device"]["api_band"] = "26-28"
        with self.assertRaises(ValueError):
            self.summary()
        self.record["device"]["api_band"] = "34-35"
        self.record["device"]["serial"] = "not allowed"
        with self.assertRaises(ValueError):
            self.summary()
        self.assertEqual("outside_planned_matrix", acceptance.api_band(36))
        with self.assertRaises(ValueError):
            acceptance.api_band(True)

    def test_duplicate_json_and_size_limits(self):
        path = self.apk.with_name("test.json")
        for raw in (b'{"x":1,"x":2}', b" " * (acceptance.MAX_JSON + 1)):
            path.write_bytes(raw)
            with self.assertRaises(ValueError):
                acceptance.read_json(path)

    def test_artifact_cannot_claim_manual_pass(self):
        self.source["manual_acceptance"]["p2p_overlap"] = "PASS"
        with self.assertRaises(ValueError):
            self.summary()

    def test_unrecognized_case_outcome_and_control_character(self):
        row = self.record["cases"]["p2p_overlap"]
        row.update(outcome="SKIPPED", observation="No fixture")
        with self.assertRaises(ValueError):
            self.summary()
        row.update(outcome="BLOCKED", observation="Not available\n")
        with self.assertRaises(ValueError):
            self.summary()


if __name__ == "__main__":
    unittest.main()
