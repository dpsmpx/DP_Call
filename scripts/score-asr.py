#!/usr/bin/env python3
"""Offline exact WER/CER. No network, output contains counts only."""
import argparse
import json
from pathlib import Path
import sys
import unicodedata

MAX_BYTES = 1_000_000
MAX_CELLS = 20_000_000

def normalize(text):
    folded = unicodedata.normalize("NFC", unicodedata.normalize("NFC", text).casefold())
    return " ".join("".join(c if unicodedata.category(c)[0] in "LNM" else " " for c in folded).split())

def distance(a, b):
    # Trim identical edges before quadratic work, use one row of memory.
    start = 0
    limit = min(len(a), len(b))
    while start < limit and a[start] == b[start]:
        start += 1
    a, b = a[start:], b[start:]
    end = 0
    limit = min(len(a), len(b))
    while end < limit and a[-1-end] == b[-1-end]:
        end += 1
    if end:
        a, b = a[:-end], b[:-end]
    if not a or not b:
        return max(len(a), len(b))
    if len(a) * len(b) > MAX_CELLS:
        raise ValueError("edit-distance budget exceeded; use shorter aligned samples")
    if len(a) < len(b):
        a, b = b, a
    row = list(range(len(b)+1))
    for i, x in enumerate(a, 1):
        diagonal = row[0]
        row[0] = i
        for j, y in enumerate(b, 1):
            old = row[j]
            row[j] = min(old+1, row[j-1]+1, diagonal+(x != y))
            diagonal = old
    return row[-1]

def metric(a, b):
    errors = distance(a, b)
    return {"reference_units": len(a), "hypothesis_units": len(b),
            "edit_errors": errors, "rate": errors / len(a) if a else None}

def score(reference, hypothesis):
    a, b = normalize(reference), normalize(hypothesis)
    return {"schema": 1, "normalization": "nfc-casefold-lnm-v1",
            "wer": metric(a.split(), b.split()),
            "cer": metric(a.replace(" ", ""), b.replace(" ", ""))}

def read_text(path):
    with path.open("rb") as f:
        data = f.read(MAX_BYTES+1)
    if len(data) > MAX_BYTES:
        raise ValueError("input exceeds byte limit")
    return data.decode("utf-8-sig")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    parser.add_argument("hypothesis", type=Path)
    args = parser.parse_args()
    try:
        result = score(read_text(args.reference), read_text(args.hypothesis))
    except (OSError, UnicodeError, ValueError):
        print("Scoring failed: invalid/unreadable UTF-8 input or edit budget exceeded", file=sys.stderr)
        return 1
    print(json.dumps(result, indent=2, allow_nan=False))
    return 0

if __name__ == "__main__":
    sys.exit(main())
