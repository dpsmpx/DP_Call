#!/usr/bin/env python3
"""Create or summarize a manual SIM dialer acceptance record; never control a device."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import sys
import unicodedata

APK_NAME = "DP_Call-EXPERIMENTAL-dialer-debug.apk"
OUTCOMES = ("PASS", "FAIL", "BLOCKED", "NOT_TESTED")
MAX_JSON = 256 * 1024

def require(condition, message):
    if not condition:
        raise ValueError(message)

def read_json(path):
    def unique(items):
        result = {}
        for key, value in items:
            require(key not in result, "duplicate JSON key")
            result[key] = value
        return result
    with path.open("rb") as stream:
        raw = stream.read(MAX_JSON + 1)
    require(len(raw) <= MAX_JSON, "report too large")
    return json.loads(raw.decode("utf-8"), object_pairs_hook=unique)

def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()

def artifact(source, apk):
    require(isinstance(source, dict) and type(source.get("schema")) is int
            and source["schema"] == 1, "unsupported artifact report")
    require(source.get("production_eligible") is False, "artifact must be experimental")
    require(source.get("apk") == apk.name == APK_NAME, "unexpected artifact")
    commit, digest = source.get("checkout_commit"), source.get("sha256")
    require(isinstance(commit, str) and re.fullmatch(r"[a-f0-9]{40}", commit)
            and isinstance(digest, str) and re.fullmatch(r"[a-f0-9]{64}", digest),
            "invalid artifact identity")
    require(source.get("artifact_checks") ==
            dict.fromkeys(("checksum", "manifest", "signature"), "PASS"),
            "artifact preflight incomplete")
    require(sha256(apk) == digest, "APK checksum mismatch")
    cases = source.get("manual_acceptance")
    require(isinstance(cases, dict) and 0 < len(cases) <= 256, "invalid case inventory")
    for case, status in cases.items():
        require(re.fullmatch(r"[a-z][a-z0-9_]{0,95}", case) and status == "NOT_TESTED",
                "artifact contains invalid or claimed manual outcomes")
    # The LLM entries in the dialer artifact checklist belong to host or other APKs.
    physical = [case for case in cases if not case.startswith("local_llm_")]
    require("stock_dialer_restoration" in physical and
            "emergency_routing_approved_lab_only" in physical, "incomplete dialer checklist")
    return {"apk": APK_NAME, "checkout_commit": commit, "sha256": digest}, physical

def api_band(sdk):
    require(type(sdk) is int and 26 <= sdk <= 999, "invalid Android SDK")
    if sdk <= 28:
        return "26-28"
    if sdk <= 33:
        return "29-33"
    if sdk <= 35:
        return "34-35"
    return "outside_planned_matrix"

def sanitized(value, maximum):
    # Structural limits only. Human reviewers must remove all personal information.
    return (isinstance(value, str) and len(value) <= maximum and
            all(not unicodedata.category(c).startswith("C") for c in value))

def template(source, apk, sdk):
    identity, cases = artifact(source, apk)
    return {
        "schema": 1, "artifact": identity,
        "device": {"sdk": sdk, "api_band": api_band(sdk), "oem_version": ""},
        "manual_evidence_only": True, "production_eligible": False,
        "approved_emergency_lab": False,
        "cases": {case: {"outcome": "NOT_TESTED", "observation": ""} for case in cases},
    }

def summarize(source, apk, record):
    identity, cases = artifact(source, apk)
    require(isinstance(record, dict) and set(record) ==
            {"schema", "artifact", "device", "manual_evidence_only", "production_eligible",
             "approved_emergency_lab", "cases"}, "invalid record fields")
    require(type(record["schema"]) is int and record["schema"] == 1
            and record["manual_evidence_only"] is True
            and record["production_eligible"] is False
            and type(record["approved_emergency_lab"]) is bool, "invalid record flags")
    require(record["artifact"] == identity, "record refers to another APK")
    device = record["device"]
    require(isinstance(device, dict) and set(device) ==
            {"sdk", "api_band", "oem_version"}, "invalid device fields")
    require(device["api_band"] == api_band(device["sdk"]), "SDK band mismatch")
    require(sanitized(device["oem_version"], 120) and device["oem_version"].strip(),
            "OEM/version required")
    entries = record["cases"]
    require(isinstance(entries, dict) and set(entries) == set(cases), "case inventory mismatch")
    counts = Counter(dict.fromkeys(OUTCOMES, 0))
    unresolved = []
    for case in cases:
        row = entries[case]
        require(isinstance(row, dict) and set(row) == {"outcome", "observation"},
                "invalid case fields")
        outcome, note = row["outcome"], row["observation"]
        require(outcome in OUTCOMES and sanitized(note, 500), "invalid case result")
        require(outcome == "NOT_TESTED" or note.strip(), "manual observation required")
        if case == "emergency_routing_approved_lab_only" and outcome in ("PASS", "FAIL"):
            require(record["approved_emergency_lab"], "emergency testing requires approved lab")
        counts[outcome] += 1
        if outcome != "PASS":
            unresolved.append(case)
    # Never echo free-form notes/OEM into CI output or promote production readiness.
    return {"schema": 1, "artifact": identity, "sdk": device["sdk"],
            "api_band": device["api_band"], "counts": dict(counts),
            "unresolved": unresolved, "manual_evidence_only": True,
            "production_eligible": False}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--qa-report", required=True, type=Path)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--template-sdk", type=int)
    mode.add_argument("--summarize", type=Path)
    args = parser.parse_args()
    try:
        source = read_json(args.qa_report)
        result = (template(source, args.apk, args.template_sdk)
                  if args.template_sdk is not None
                  else summarize(source, args.apk, read_json(args.summarize)))
        with args.output.open("x", encoding="utf-8") as stream:
            json.dump(result, stream, indent=2, ensure_ascii=False)
            stream.write("\n")
    except (ValueError, OSError, TypeError, RecursionError):
        print("Acceptance report rejected; check schema, artifact identity and manual evidence.",
              file=sys.stderr)
        return 1
    print("Manual acceptance record processed; production eligibility unchanged.")
    return 0

if __name__ == "__main__":
    sys.exit(main())
