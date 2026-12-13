#!/usr/bin/env python3
"""Paired host comparison of identical synthetic quotes in two prompt orders."""
import argparse
import base64
import importlib.util
import json
from pathlib import Path
import re
import subprocess
import sys

spec=importlib.util.spec_from_file_location("summary",Path(__file__).with_name("summarize-llm-evidence.py"))
summary=importlib.util.module_from_spec(spec)
spec.loader.exec_module(summary)
benchmark=summary.benchmark
require=summary.require
SOURCE=re.compile(rb"(?m)^\[([1-6])\] ([^\n]*)\n")

def load_json(path):
    return json.loads(summary.read_text(path),object_pairs_hook=summary.unique)

def mapping_for(original,ranked,mapping_text):
    mappings={}
    for line in mapping_text.splitlines():
        case,encoded=line.split("\t")
        require(case in original and case not in mappings,"invalid mapping inventory")
        require(re.fullmatch(r"[1-6](?:,[1-6]){0,5}",encoded) is not None,"invalid mapping")
        order=tuple(map(int,encoded.split(",")))
        old=list(SOURCE.finditer(original[case]))
        new=list(SOURCE.finditer(ranked[case]))
        require(len(old)==len(new)==len(order) and bool(order),"source count differs")
        identity=tuple(range(1,len(order)+1))
        require(tuple(sorted(order))==identity,"mapping is not permutation")
        for matches in (old,new):
            require(tuple(int(m[1]) for m in matches)==identity,"noncanonical prompt numbers")
        require(SOURCE.sub(b"",original[case])==SOURCE.sub(b"",ranked[case]),"prompt framing changed")
        require(all(new[i][2]==old[j-1][2] for i,j in enumerate(order)),"quote changed")
        # Whole source block must stay contiguous, not move across prompt boundaries.
        for payload,matches in ((original[case],old),(ranked[case],new)):
            require(all(x.end()==y.start() for x,y in zip(matches,matches[1:])),"noncontiguous quotes")
        require(original[case][:old[0].start()]==ranked[case][:new[0].start()]
                and original[case][old[-1].end():]==ranked[case][new[-1].end():],"source block moved")
        mappings[case]=order
    require(set(mappings)==set(original)==set(ranked),"missing mapping")
    return mappings

def execute(binary,weights,original_path,ranked_path,mapping_path,baseline_report,responses,report):
    original=benchmark.load(original_path)
    ranked=benchmark.load(ranked_path)
    mapping_for(original,ranked,summary.read_text(mapping_path))
    baseline=summary.parse_execution(load_json(baseline_report))
    results=[];lines=[]
    for model,(digest,_) in summary.MODELS.items():
        for case in summary.CASES:
            if original[case]==ranked[case]:
                row=dict(baseline[model,case],measurement="reused_identical_prompt")
            else:
                try:
                    row=dict(status="executed",fixture=case,
                        **benchmark.smoke.run_payload(binary,weights/(digest+".gguf"),model,ranked[case],measure=True),
                        measurement="fresh_ranked_prompt")
                except (OSError,ValueError,subprocess.SubprocessError) as error:
                    row=dict(status="failed",model=model,fixture=case,error=type(error).__name__,measurement="fresh_ranked_prompt")
            results.append(row)
            lines.append("\t".join((model,case,str(row["complete"]).lower(),
                base64.b64encode(row["answer"].encode()).decode("ascii"))) if row["status"]=="executed"
                else "\t".join((model,case,"failed","")))
            pending=report.with_suffix(".part")
            pending.write_text(json.dumps(dict(schema=1,scope="host synthetic source selection",results=results),
                ensure_ascii=False,allow_nan=False,indent=2)+"\n",encoding="utf-8")
            pending.replace(report)
    responses.write_text("\n".join(lines)+"\n",encoding="ascii")
    return all(r["status"]=="executed" for r in results)

def compare(original_path,ranked_path,mapping_path,baseline_report,baseline_tsv,ranked_report,ranked_tsv):
    original=benchmark.load(original_path);ranked=benchmark.load(ranked_path)
    mappings=mapping_for(original,ranked,summary.read_text(mapping_path))
    old_exec=summary.parse_execution(load_json(baseline_report))
    new_exec=summary.parse_execution(load_json(ranked_report))
    old=summary.parse_evaluation(summary.read_text(baseline_tsv),old_exec)
    new=summary.parse_evaluation(summary.read_text(ranked_tsv),new_exec)
    changed=[case for case in summary.CASES if original[case]!=ranked[case]]
    result=dict(schema=1,scope="paired synthetic host QA only",production_eligible=False,
                android_device_acceptance="NOT_RUN",changed_prompt_cases=changed,models={})
    for model in summary.MODELS:
        transitions={}
        for case in summary.CASES:
            key=(model,case);before=old[key];after=new[key];order=mappings[case]
            def originals(ids):
                require(all(1<=n<=len(order) for n in ids),"ID outside permutation")
                return frozenset(order[n-1] for n in ids)
            require(originals(after["expected"])==before["expected"],"expected original identities differ")
            # All reported model IDs must belong to actual prompt, also for baseline.
            require(all(1<=n<=len(order) for n in before["chosen"]|before["retained"]),"baseline ID outside prompt")
            chosen=originals(after["chosen"]);retained=originals(after["retained"])
            mode=new_exec[key].get("measurement")
            require(mode==("fresh_ranked_prompt" if case in changed else "reused_identical_prompt"),"measurement provenance mismatch")
            if case not in changed:
                require({k:v for k,v in new_exec[key].items() if k!="measurement"}==old_exec[key],
                        "reused execution differs from baseline")
                require(after==before,"identical prompt evaluation differs")
            transitions[case]=dict(original_order=list(range(1,len(order)+1)),ranked_order=list(order),
                baseline_chosen=sorted(before["chosen"]),ranked_chosen_original=sorted(chosen),
                baseline_retained=sorted(before["retained"]),ranked_retained_original=sorted(retained),
                baseline_raw=before["raw"],ranked_raw=after["raw"],
                baseline_guarded=before["safe"],ranked_guarded=after["safe"],measurement=mode)
        result["models"][model]=dict(
            fresh_runs=len(changed),reused_runs=len(summary.CASES)-len(changed),
            baseline=summary.counts([old[model,case] for case in summary.CASES]),
            ranked=summary.counts([new[model,case] for case in summary.CASES]),
            raw_improved=[case for case,t in transitions.items() if not t["baseline_raw"] and t["ranked_raw"]],
            raw_regressed=[case for case,t in transitions.items() if t["baseline_raw"] and not t["ranked_raw"]],
            guarded_improved=[case for case,t in transitions.items() if not t["baseline_guarded"] and t["ranked_guarded"]],
            guarded_regressed=[case for case,t in transitions.items() if t["baseline_guarded"] and not t["ranked_guarded"]],
            cases=transitions)
    return result

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    sub=parser.add_subparsers(dest="action",required=True)
    for action,fields in (
        ("execute",("binary","weights","original","ranked","mapping","baseline-report","responses","report")),
        ("compare",("original","ranked","mapping","baseline-report","baseline-tsv","ranked-report","ranked-tsv","output"))):
        p=sub.add_parser(action)
        for field in fields:p.add_argument("--"+field,required=True,type=Path)
    a=parser.parse_args()
    try:
        if a.action=="execute":
            return 0 if execute(a.binary,a.weights,a.original,a.ranked,a.mapping,a.baseline_report,a.responses,a.report) else 1
        result=compare(a.original,a.ranked,a.mapping,a.baseline_report,a.baseline_tsv,a.ranked_report,a.ranked_tsv)
        with a.output.open("x",encoding="utf-8") as out:
            json.dump(result,out,indent=2,allow_nan=False);out.write("\n")
        return 0
    except (OSError,ValueError,TypeError,KeyError,RecursionError,OverflowError):
        print("Ranked evidence comparison refused: invalid inventory, mapping or execution.",file=sys.stderr)
        return 1

if __name__=="__main__":
    sys.exit(main())
