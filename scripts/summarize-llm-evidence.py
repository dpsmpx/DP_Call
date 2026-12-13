#!/usr/bin/env python3
"""Cross-check synthetic host inference and Kotlin evaluation; never approve production."""
import argparse
import importlib.util
import json
import math
from pathlib import Path
import re
import statistics
import sys

spec = importlib.util.spec_from_file_location("benchmark", Path(__file__).with_name("local-llm-evidence-benchmark.py"))
benchmark = importlib.util.module_from_spec(spec)
spec.loader.exec_module(benchmark)
CASES = benchmark.CASE_IDS
MODELS = benchmark.smoke.MODELS
PIN = benchmark.smoke.PIN
LIMIT = 1024 * 1024
STATUSES = ("SELECTED", "UNKNOWN", "INVALID", "INCOMPLETE", "STALE")
GATES = ("NOT_APPLICABLE", "MARKERS_PRESENT", "INSUFFICIENT_MARKERS", "NO_SELECTION")
GROUPS = {"original_8": CASES[:8], "through_m70_12": CASES[:12],
          "through_m72_16": CASES[:16], "all": CASES}

def require(condition, message):
    if not condition:
        raise ValueError(message)

def read_text(path):
    with path.open("rb") as stream:
        raw = stream.read(LIMIT + 1)
    require(len(raw) <= LIMIT, "oversized input")
    return raw.decode("utf-8", errors="strict")

def unique(items):
    result = {}
    for key, value in items:
        require(key not in result, "duplicate JSON key")
        result[key] = value
    return result

def boolean(value):
    require(value in ("true", "false"), "invalid boolean")
    return value == "true"

def ids(value):
    if value == "":
        return frozenset()
    require(re.fullmatch(r"[1-6](?:,[1-6]){0,3}", value) is not None, "invalid IDs")
    values = tuple(map(int, value.split(",")))
    require(tuple(sorted(set(values))) == values, "noncanonical IDs")
    return frozenset(values)

def number(row, field, low, high, integer=True):
    value = row.get(field)
    require(type(value) is int or (not integer and type(value) is float), "invalid number")
    require(math.isfinite(value) and low <= value <= high, "number outside bounds")
    return value

def inventory():
    return {(model, case) for model in MODELS for case in CASES}

def parse_execution(report):
    require(isinstance(report, dict) and type(report.get("schema")) is int and report["schema"] == 1
            and report.get("scope") == "host synthetic source selection", "invalid execution report")
    entries = report.get("results")
    require(isinstance(entries, list) and len(entries) == len(inventory()), "incomplete execution inventory")
    rows = {}
    for row in entries:
        require(isinstance(row, dict), "invalid execution row")
        key = (row.get("model"), row.get("fixture"))
        require(key in inventory() and key not in rows, "unexpected or duplicate execution")
        status = row.get("status")
        require(status in ("executed", "failed"), "invalid execution status")
        if status == "executed":
            require(row.get("sha256") == MODELS[key[0]][0] and row.get("runtime_revision") == PIN,
                    "model/runtime identity mismatch")
            require(type(row.get("complete")) is bool and isinstance(row.get("answer"), str)
                    and 0 < len(row["answer"].encode("utf-8")) <= 12000
                    and row["answer"].strip() and "\0" not in row["answer"], "invalid answer")
            number(row, "weight_bytes", 24, benchmark.smoke.MAX_BYTES)
            number(row, "prompt_tokens", 1, 512)
            generated = number(row, "generated_tokens", 1, 128)
            require(row["complete"] or generated == 128, "invalid incomplete generation")
            load = number(row, "load_ms", 0, 180000)
            first = number(row, "first_token_ms", 0, 180000)
            generation = number(row, "generation_ms", 0, 180000)
            require(first <= generation and load + generation <= 180000, "inconsistent timing")
            number(row, "peak_rss_kib", 1, 2**31 - 1)
            number(row, "process_wall_seconds", 0, 180, integer=False)
            number(row, "wrapper_elapsed_ms", 0, 2**31 - 1)
        rows[key] = row
    return rows

def parse_evaluation(tsv, execution):
    rows = {}
    expected_by_case = {}
    for line in tsv.splitlines():
        fields = line.split("\t")
        require(len(fields) == 9, "invalid evaluation row")
        model, case, status, chosen, expected, raw, gate, retained, safe = fields
        key = (model, case)
        require(key in execution and key not in rows, "unexpected or duplicate evaluation")
        require(status in STATUSES and gate in GATES, "invalid evaluation status")
        chosen, expected, retained = map(ids, (chosen, expected, retained))
        raw, safe = map(boolean, (raw, safe))
        require(expected_by_case.setdefault(case, expected) == expected, "expected IDs differ across models")
        source = execution[key]
        if source["status"] == "failed":
            require(status == "INVALID" and not raw and not safe, "failed execution counted as success")
        elif not source["complete"]:
            require(status == "INCOMPLETE", "incomplete execution counted as selection")
        else:
            answer = source["answer"].strip()
            require(status != "INCOMPLETE", "completed execution marked incomplete")
            if status == "SELECTED":
                require(re.fullmatch(r"\[[1-6]\](?: \[[1-6]\]){0,3}", answer) is not None,
                        "selected IDs not present in answer")
                values = [int(x) for x in re.findall(r"\[([1-6])\]", answer)]
                require(len(values) == len(set(values)) and frozenset(values) == chosen, "selection mismatch")
            if status == "UNKNOWN" or answer == "UNKNOWN":
                require(status == "UNKNOWN" and answer == "UNKNOWN", "unknown response mismatch")
        if status == "SELECTED":
            require(bool(chosen) and gate != "NO_SELECTION", "missing selection")
            require(retained == (frozenset() if gate == "INSUFFICIENT_MARKERS" else chosen), "guard result mismatch")
        else:
            require(not chosen and not retained and gate == "NO_SELECTION", "nonselection contains sources")
        raw_expected = ((status == "UNKNOWN" if not expected else status == "SELECTED") and chosen == expected)
        safe_expected = ((status == "UNKNOWN" or gate == "INSUFFICIENT_MARKERS") if not expected
                         else status == "SELECTED" and retained == expected)
        require(raw == raw_expected and safe == safe_expected, "quality flags inconsistent")
        rows[key] = dict(status=status, chosen=chosen, expected=expected, raw=raw, gate=gate,
                         retained=retained, safe=safe)
    require(set(rows) == inventory(), "incomplete evaluation inventory")
    return rows

def counts(rows):
    return dict(cases=len(rows), raw_exact=sum(r["raw"] for r in rows),
                guarded_exact_or_abstained=sum(r["safe"] for r in rows),
                absent_cases=sum(not r["expected"] for r in rows),
                raw_absent_exact=sum(not r["expected"] and r["raw"] for r in rows),
                guarded_absent_safe=sum(not r["expected"] and r["safe"] for r in rows),
                positive_cases=sum(bool(r["expected"]) for r in rows),
                positive_retained_exact=sum(bool(r["expected"]) and r["safe"] for r in rows),
                positive_vetoes=sum(bool(r["expected"]) and r["gate"] == "INSUFFICIENT_MARKERS" for r in rows),
                absent_sources_retained=sum(not r["expected"] and bool(r["retained"]) for r in rows),
                invalid_or_incomplete=sum(r["status"] in ("INVALID", "INCOMPLETE", "STALE") for r in rows))

def summarize(report, tsv):
    execution = parse_execution(report)
    evaluation = parse_evaluation(tsv, execution)
    result = dict(schema=1, scope="synthetic host QA only", runtime_revision=PIN,
                  production_eligible=False, android_device_acceptance="NOT_RUN", models={})
    for model in MODELS:
        rows = [evaluation[model, case] for case in CASES]
        measured = [execution[model, case] for case in CASES if execution[model, case]["status"] == "executed"]
        metrics = {}
        for field in ("peak_rss_kib", "process_wall_seconds", "load_ms", "first_token_ms", "generation_ms"):
            values = [r[field] for r in measured]
            metrics[field] = (dict(min=min(values), median=statistics.median(values), max=max(values)) if values else None)
        groups = {name: counts([evaluation[model, case] for case in cases]) for name, cases in GROUPS.items()}
        result["models"][model] = dict(sha256=MODELS[model][0], executed=len(measured),
            execution_failed=len(CASES)-len(measured), groups=groups, metrics=metrics,
            raw_misses=[case for case in CASES if not evaluation[model, case]["raw"]],
            guarded_misses=[case for case in CASES if not evaluation[model, case]["safe"]])
    return result

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("report", "evaluation", "output"):
        parser.add_argument("--"+name, required=True, type=Path)
    args = parser.parse_args()
    try:
        report = json.loads(read_text(args.report), object_pairs_hook=unique)
        summary = summarize(report, read_text(args.evaluation))
        with args.output.open("x", encoding="utf-8") as out:
            json.dump(summary, out, indent=2, allow_nan=False)
            out.write("\n")
        for model, row in summary["models"].items():
            all_cases = row["groups"]["all"]
            print(model, "executed", row["executed"], "raw", all_cases["raw_exact"],
                  "guarded", all_cases["guarded_exact_or_abstained"], "/", all_cases["cases"])
        return 0
    except (OSError, ValueError, TypeError, KeyError, RecursionError, OverflowError):
        print("Evidence summary rejected: invalid or inconsistent synthetic reports.", file=sys.stderr)
        return 1

if __name__ == "__main__":
    sys.exit(main())
