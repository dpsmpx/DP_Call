#!/usr/bin/env python3
"""Read-only artifact/device preflight. Never install, place calls or change Android state."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile

PACKAGE = "com.dpsmpx.dpcall.debug"
APK_NAME = "DP_Call-EXPERIMENTAL-dialer-debug.apk"
MANUAL_CASES = (
    "role_request_denial_restore", "role_loss_during_call", "permission_revoke",
    "dial_input_and_service_confirmation", "incoming_outgoing_missed_rejected",
    "lockscreen_and_notification_privacy", "dual_sim_account_selection",
    "call_waiting_hold_dtmf_conference", "wired_bluetooth_audio_routes",
    "duplicate_lifecycle_commands", "hold_resume_observed_state",
    "mute_route_timeout_and_call_switch", "callback_failure_and_service_rebind",
    "conference_root_notification", "pending_incoming_screen_wake",
    "screen_off_and_stale_scoped_entry", "audio_during_lifecycle_transition",
    "dial_entry_replacement_and_malformed_uri", "dial_permission_consent_reset",
    "dial_background_and_duplicate_dispatch",
    "dial_t9_local_directory", "dial_t9_prefill_only_and_stale_results",
    "phone_shortcut_persistence_and_conflicts", "phone_shortcut_prefill_only",
    "phone_speed_hold_and_stale_gesture", "phone_speed_filter_and_accessibility",
    "phone_peer_link_explicit_and_unlink", "phone_peer_link_stale_and_filters",
    "unified_history_sources_and_filters", "unified_history_auth_and_recording_links",
    "contact_history_exact_scope", "contact_history_handoff_and_auth",
    "peer_recording_exact_provenance", "peer_recording_history_navigation",
    "peer_recording_filter_and_system_isolation", "peer_recording_backup_provenance",
    "protected_peer_history_save_and_retention", "protected_peer_history_backup_restore",
    "protected_peer_history_selection_and_delete", "protected_peer_history_auto_opt_in",
    "recent_peer_history_capacity_and_selection", "recent_peer_history_independent_clear",
    "recent_peer_history_unavailable_state", "recent_peer_history_transaction_guard",
    "transcript_manual_correction_and_restore", "transcript_correction_auth_search_backup",
    "transcript_export_reauth_and_formats", "task_evidence_revision_review",
    "conversation_notes_exact_quotes", "conversation_notes_bounds_and_auth",
    "conversation_question_rank_and_evidence", "conversation_question_cancel_and_auth",
    "archive_question_cross_record_rank", "archive_question_coverage_and_auth",
    "communication_statistics_exact_scope", "communication_statistics_period_and_privacy",
    "related_conversation_paired_evidence", "related_conversation_bounds_and_auth",
    "local_llm_reference_real_weights", "local_llm_reference_privacy_and_limits",
    "local_llm_android_isolated_fixture", "local_llm_android_cancel_and_integrity",
    "local_llm_host_real_benchmark", "local_llm_host_resource_measurement",
    "local_llm_evidence_selection_bounds", "local_llm_evidence_selection_freshness",
    "local_llm_actual_selector_benchmark", "local_llm_unselected_context_freshness",
    "local_llm_model_shelf_import_verify_remove", "local_llm_model_shelf_isolation_and_cancel",
    "local_llm_integrated_debug_worker", "local_llm_integrated_device_resources",
    "local_llm_explicit_fact_veto", "local_llm_raw_vs_guarded_quality",
    "archive_auth_playback_and_recording", "p2p_overlap", "stock_dialer_restoration",
    "emergency_routing_approved_lab_only",
    "screening_role_opt_in_and_revocation",
    "screening_exact_block_allow_and_system_log",
    "screening_hidden_emergency_timeout_fail_open",
    "screening_atomic_migration_and_reopen",
    "screening_corrupt_snapshot_fail_open",
    "screening_dataset_remove_legacy_no_resurrection",
    "screening_storage_interrupted_write",
    "phone_import_exact_selection_and_counts",
    "phone_import_account_metadata_unavailable",
    "phone_import_partial_sim_and_permission_revocation",
    "phone_import_stale_preview_and_local_edit",
    "primary_dialer_ordinary_no_external_handoff",
    "route_chooser_mutual_exclusion",
    "fallback_forward_exact_sim_cost_consent",
    "fallback_forward_terminal_and_one_shot",
    "fallback_reverse_exact_token_and_terminal",
    "fallback_countdown_cancel_and_background",
    "fallback_role_network_account_change",
    "fallback_busy_reject_and_no_chain",
    "fallback_contact_relink_and_parallel_call",
)

def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()

def verify_hash(apk, checksums):
    if apk.name != APK_NAME:
        raise ValueError("unexpected experimental artifact name")
    matches = []
    for line in checksums.read_text(encoding="utf-8").splitlines():
        m = re.fullmatch(r"([a-fA-F0-9]{64}) [ *](.+)", line)
        if m and m[2] == apk.name:
            matches.append(m[1].lower())
    if len(matches) != 1:
        raise ValueError("expected exactly one matching SHA256 entry")
    actual = digest(apk)
    if actual != matches[0]:
        raise ValueError("APK checksum mismatch")
    return actual

def run(args):
    # Never include raw ADB output or subprocess stderr in report/error messages.
    try:
        p = subprocess.run(args, capture_output=True, text=True, timeout=30, check=False)
    except (OSError, subprocess.TimeoutExpired):
        return None
    return p.stdout.strip() if p.returncode == 0 else None

def api_band(sdk):
    if sdk is None:
        return None
    if 26 <= sdk <= 28:
        return "26-28"
    if 29 <= sdk <= 33:
        return "29-33"
    if 34 <= sdk <= 35:
        return "34-35"
    return "outside_planned_matrix"

def preflight(adb, execute=run):
    def shell(*args):
        return execute([adb, "shell", *args])
    if execute([adb, "get-state"]) != "device":
        return {"status": "UNAVAILABLE", "reason": "one authorized device required"}
    sdk = shell("getprop", "ro.build.version.sdk")
    release = shell("getprop", "ro.build.version.release")
    features = shell("pm", "list", "features")
    installed = shell("pm", "path", PACKAGE)
    default = shell("cmd", "telecom", "get-default-dialer")
    sdk_number = int(sdk) if sdk and re.fullmatch(r"[0-9]{1,3}", sdk) else None
    return {
        "status": "OBSERVED",
        "sdk": sdk_number,
        "api_band": api_band(sdk_number),
        "android_release": release if release and re.fullmatch(r"[0-9.]{1,16}", release) else None,
        "telephony": "feature:android.hardware.telephony" in features.splitlines() if features else None,
        "experimental_package_present": True if installed and installed.startswith("package:") else None,
        "default_dialer": ("experimental" if default == PACKAGE else "other")
            if default and re.fullmatch(r"[A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+", default) else None,
    }

def report(apk, checksums, commit, apkanalyzer, apksigner, adb=None, execute=run):
    if not re.fullmatch(r"[a-fA-F0-9]{40}", commit):
        raise ValueError("full checkout commit SHA required")
    sha = verify_hash(apk, checksums)
    manifest = execute([apkanalyzer, "manifest", "print", str(apk)])
    if not manifest:
        raise ValueError("APK manifest decoding failed")
    with tempfile.TemporaryDirectory() as d:
        path = Path(d) / "manifest.xml"
        path.write_text(manifest, encoding="utf-8")
        verifier = Path(__file__).with_name("verify-dialer-manifest.py")
        if execute([sys.executable, str(verifier), str(path), "--experimental"]) is None:
            raise ValueError("experimental APK isolation verification failed")
    if execute([apksigner, "verify", str(apk)]) is None:
        raise ValueError("APK signature verification failed")
    # Guard accidental modification during verification.
    if digest(apk) != sha:
        raise ValueError("APK changed during verification")
    return {
        "schema": 1, "checkout_commit": commit.lower(), "apk": apk.name,
        "sha256": sha, "artifact_checks": {"checksum": "PASS", "manifest": "PASS", "signature": "PASS"},
        "device_preflight": preflight(adb, execute) if adb else {"status": "NOT_REQUESTED"},
        "manual_acceptance": {case: "NOT_TESTED" for case in MANUAL_CASES},
        "production_eligible": False,
    }

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--checksums", type=Path, required=True)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--apkanalyzer", default="apkanalyzer")
    parser.add_argument("--apksigner", default="apksigner")
    parser.add_argument("--adb", help="optional ADB executable; read-only preflight")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        result = report(args.apk, args.checksums, args.commit, args.apkanalyzer, args.apksigner, args.adb)
        with args.output.open("x", encoding="utf-8") as f:
            json.dump(result, f, indent=2, ensure_ascii=False)
            f.write("\n")
    except (ValueError, OSError) as exc:
        # Keep device output and user paths out of CI log.
        print("QA preflight failed:", str(exc) if isinstance(exc, ValueError) else "file I/O failed", file=sys.stderr)
        return 1
    print("Experimental artifact checks PASS; manual device acceptance NOT_TESTED")
    return 0

if __name__ == "__main__":
    sys.exit(main())
