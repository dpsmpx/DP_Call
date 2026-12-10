#!/usr/bin/env python3
"""Offline, non-overlapping interval score. No audio, names, transcripts or network.
Input: JSON array of {startMs, endMs, speaker}, labels speaker-1..speaker-8.
Reference contains only known speech; hypothesis null means unassigned.
Metric has no collar, excludes overlapped input (rejects it), and maps labels
one-to-one per recording to maximize correct duration. Not a general DER tool."""
import argparse
import itertools
import json
from pathlib import Path
import re

MAX_TIME = 7 * 24 * 60 * 60 * 1000
LABEL = re.compile(r"speaker-[1-8]")

def validate(rows, reference=False):
    if not isinstance(rows, list) or len(rows) > 200_000:
        raise ValueError("Invalid interval count")
    result = []
    end = 0
    for row in rows:
        if not isinstance(row, dict) or set(row) != {"startMs", "endMs", "speaker"}:
            raise ValueError("Expected anonymous interval fields only")
        a, b, label = row["startMs"], row["endMs"], row["speaker"]
        if type(a) is not int or type(b) is not int or not end <= a < b <= MAX_TIME:
            raise ValueError("Intervals must be sorted, positive and non-overlapping")
        if not ((label is None and not reference) or (isinstance(label, str) and LABEL.fullmatch(label))):
            raise ValueError("Anonymous speaker labels required")
        end = b
        if label is not None:
            result.append((a, b, label))
    return result

def score(reference, hypothesis):
    r, h = validate(reference, True), validate(hypothesis)
    ref_total = sum(b-a for a,b,_ in r)
    hyp_total = sum(b-a for a,b,_ in h)
    overlap = {}
    i = j = 0
    while i < len(r) and j < len(h):
        a,b,x = r[i]
        c,d,y = h[j]
        duration = min(b,d) - max(a,c)
        if duration > 0:
            overlap[x,y] = overlap.get((x,y),0) + duration
        if b <= d:
            i += 1
        if d <= b:
            j += 1
    ref_labels = sorted({x for _,_,x in r})
    hyp_labels = sorted({y for _,_,y in h})
    # Pad the smaller side so unmatched labels cannot count as correct.
    n = max(len(ref_labels), len(hyp_labels))
    ref_labels += [None] * (n-len(ref_labels))
    hyp_labels += [None] * (n-len(hyp_labels))
    correct = max((sum(overlap.get((x,y),0) for x,y in zip(ref_labels,perm))
                   for perm in set(itertools.permutations(hyp_labels))), default=0)
    joint = sum(overlap.values())
    missed, false_alarm, confusion = ref_total-joint, hyp_total-joint, joint-correct
    return {"referenceMs":ref_total,"hypothesisLabeledMs":hyp_total,"correctMs":correct,
            "missedMs":missed,"falseAlarmMs":false_alarm,"confusionMs":confusion,
            "errorRate":(missed+false_alarm+confusion)/ref_total if ref_total else None}

def read(path):
    if path.stat().st_size > 32*1024*1024:
        raise ValueError("Input file exceeds limit")
    return json.loads(path.read_text(encoding="utf-8"))

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    parser.add_argument("hypothesis", type=Path)
    args = parser.parse_args()
    print(json.dumps(score(read(args.reference),read(args.hypothesis)),indent=2))

if __name__ == "__main__":
    main()
