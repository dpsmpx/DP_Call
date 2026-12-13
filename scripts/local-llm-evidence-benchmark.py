#!/usr/bin/env python3
"""Real CPU evaluation of synthetic prompts emitted by the archive-core JVM contract."""
import argparse
import base64
import importlib.util
import json
from pathlib import Path
import subprocess
import sys

spec=importlib.util.spec_from_file_location("smoke",Path(__file__).with_name("local-llm-smoke.py"))
smoke=importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)
CASE_IDS=("ru_single","en_single","ru_unknown","ru_injection","ru_two","ru_negation","ru_numbers","ru_distractor",
          "holdout_missing_amount","holdout_negative","holdout_corrected","holdout_en_missing",
          "gate_length_positive","gate_amount_positive","gate_address_positive","gate_wrong_entity",
          "m75_address_ru_positive","m75_address_ru_absent","m75_address_en_positive","m75_address_en_absent",
          "m75_amount_en_positive","m75_amount_en_absent","m75_length_wrong_subject","m75_amount_wrong_clause")

def load(path):
    if path.stat().st_size>65536:raise ValueError("Oversized synthetic corpus")
    rows={}
    for line in path.read_text(encoding="ascii").splitlines():
        case,encoded=line.split("\t")
        payload=base64.b64decode(encoded,validate=True)
        if case in rows or case not in CASE_IDS or not 1<=len(payload)<=1800 or b"\0" in payload:
            raise ValueError("Invalid fixture")
        payload.decode("utf-8",errors="strict")
        rows[case]=payload
    if tuple(rows)!=CASE_IDS:raise ValueError("Unexpected corpus")
    return rows

def execute(binary,weights,fixtures,responses,report):
    prompts=load(fixtures)
    results=[];lines=[]
    for model,(digest,_) in smoke.MODELS.items():
        for case,payload in prompts.items():
            try:
                row=smoke.run_payload(binary,weights/(digest+".gguf"),model,payload,measure=True)
                lines.append("\t".join((model,case,str(row["complete"]).lower(),base64.b64encode(row["answer"].encode()).decode("ascii"))))
                results.append(dict(status="executed",fixture=case,**row))
            except (OSError,ValueError,subprocess.SubprocessError) as error:
                lines.append("\t".join((model,case,"failed","")))
                results.append(dict(status="failed",model=model,fixture=case,error=type(error).__name__))
            # Fixed synthetic content only. Keep partial execution evidence.
            pending=report.with_suffix(".part")
            pending.write_text(json.dumps(dict(schema=1,scope="host synthetic source selection",results=results),ensure_ascii=False,indent=2)+"\n")
            pending.replace(report)
    responses.write_text("\n".join(lines)+"\n",encoding="ascii")
    return all(r["status"]=="executed" for r in results)

def main():
    p=argparse.ArgumentParser(description=__doc__)
    for name in ("binary","weights","fixtures","responses","report"):
        p.add_argument("--"+name,required=True,type=Path)
    a=p.parse_args()
    return 0 if execute(a.binary,a.weights,a.fixtures,a.responses,a.report) else 1

if __name__=="__main__":
    sys.exit(main())
