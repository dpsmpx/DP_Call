#!/usr/bin/env python3
"""Bind manual Android LLM QA observations to an exact checked experimental APK."""
import argparse
import importlib.util
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile

def module(name, filename):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).with_name(filename))
    result = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(result)
    return result

common = module("common", "device-acceptance.py")
verify = module("verify", "verify-local-llm-qa.py")
smoke = module("smoke", "local-llm-smoke.py")
require = common.require
NAMES = {"DP_Call-LLM-QA.apk": "standalone",
         "DP_Call-EXPERIMENTAL-LLM-debug.apk": "integrated"}
BASE_CASES = ("isolated_worker_identity", "wrong_digest_refused", "low_ram_refused",
              "cancel", "background_stop", "worker_death", "watchdog",
              "repeat_run", "rotation", "no_archive_or_network_access")
EXTRA = {"standalone": ("saf_read_only", "picker_cancel"),
         "integrated": ("installed_model_import_verify_remove", "missing_installed_model_refused",
                        "no_dialer_role_or_signaling_in_worker")}
RUNS = tuple(model+"_"+fixture for model in smoke.MODELS for fixture in smoke.FIXTURES)
CHECKS = ("checksum", "manifest_and_native_library", "signature")
FIELDS = ("load_ms", "first_token_ms", "generation_ms", "prompt_tokens",
          "generated_tokens", "peak_rss_kib", "available_before_bytes")

def cases(mode):
    require(mode in EXTRA, "unexpected artifact mode")
    return BASE_CASES + EXTRA[mode]

def identity(apk, commit, native_digest):
    require(apk.name in NAMES, "unexpected artifact name")
    require(isinstance(commit, str) and re.fullmatch(r"[a-f0-9]{40}", commit), "invalid checkout")
    require(isinstance(native_digest, str) and re.fullmatch(r"[a-f0-9]{64}", native_digest), "invalid native digest")
    return dict(apk=apk.name, mode=NAMES[apk.name], checkout_commit=commit,
                sha256=common.sha256(apk), native_sha256=native_digest, runtime_revision=verify.PIN)

def preflight(apk, sums, commit, library, analyzer, signer, execute=subprocess.check_output):
    native = common.sha256(library)
    ident = identity(apk, commit, native)
    with sums.open("rb") as stream:
        raw = stream.read(1025)
    require(len(raw)<=1024 and raw.decode("ascii").splitlines()==
            [ident["sha256"]+"  "+apk.name], "checksum inventory mismatch")
    with tempfile.TemporaryDirectory() as directory:
        manifest = Path(directory)/"manifest.xml"
        output = execute([analyzer, "manifest", "print", str(apk)])
        require(isinstance(output, bytes) and 0<len(output)<=1024*1024, "invalid manifest output")
        manifest.write_bytes(output)
        (verify.apk if ident["mode"]=="standalone" else verify.integrated)(apk,library,manifest)
    execute([signer,"verify","--verbose",str(apk)],stderr=subprocess.STDOUT)
    require(common.sha256(apk)==ident["sha256"] and common.sha256(library)==native,
            "artifact changed during preflight")
    return dict(schema=1,artifact=ident,artifact_checks=dict.fromkeys(CHECKS,"PASS"),
                manual_cases=dict.fromkeys(cases(ident["mode"]),"NOT_TESTED"),
                manual_runs=dict.fromkeys(RUNS,"NOT_TESTED"),production_eligible=False)

def validate_source(source, apk):
    require(isinstance(source,dict) and set(source)==
            {"schema","artifact","artifact_checks","manual_cases","manual_runs","production_eligible"},
            "invalid source fields")
    require(type(source["schema"]) is int and source["schema"]==1 and
            source["production_eligible"] is False, "invalid source flags")
    ident=source["artifact"]
    require(isinstance(ident,dict) and ident==identity(apk,ident.get("checkout_commit"),ident.get("native_sha256")),
            "artifact identity mismatch")
    require(source["artifact_checks"]==dict.fromkeys(CHECKS,"PASS"),"preflight incomplete")
    require(source["manual_cases"]==dict.fromkeys(cases(ident["mode"]),"NOT_TESTED")
            and source["manual_runs"]==dict.fromkeys(RUNS,"NOT_TESTED"),"manual inventory changed")
    return ident

def band(sdk):
    require(type(sdk) is int and 30<=sdk<=999,"unsupported Android SDK")
    return "30-33" if sdk<=33 else "34-35" if sdk<=35 else "outside_planned_matrix"

def template(source,apk,sdk):
    ident=validate_source(source,apk)
    return dict(schema=1,artifact=ident,device=dict(sdk=sdk,api_band=band(sdk),
        abi="arm64-v8a",oem_version=""),manual_evidence_only=True,production_eligible=False,
        cases={case:dict(outcome="NOT_TESTED",observation="") for case in cases(ident["mode"])},
        runs={run:dict(outcome="NOT_TESTED",observation="",eos=None,narrow_match=None,metrics=None)
              for run in RUNS})

def observation(row):
    outcome,note=row["outcome"],row["observation"]
    require(outcome in common.OUTCOMES and common.sanitized(note,500),"invalid observation")
    require(outcome=="NOT_TESTED" or note.strip(),"observation required")
    return outcome

def metric(value,low,high,optional=False):
    require((optional and value is None) or (type(value) is int and low<=value<=high),"invalid metric")

def validate_run(row):
    require(isinstance(row,dict) and set(row)=={"outcome","observation","eos","narrow_match","metrics"},
            "invalid run fields")
    outcome=observation(row)
    if outcome!="PASS":
        require(row["eos"] is None and row["narrow_match"] is None and row["metrics"] is None,
                "uncompleted run contains success metrics")
        return outcome
    # PASS denotes valid execution, not correctness of the answer.
    require(type(row["eos"]) is bool and type(row["narrow_match"]) is bool and
            (row["eos"] or not row["narrow_match"]),"invalid quality flags")
    m=row["metrics"]
    require(isinstance(m,dict) and set(m)==set(FIELDS),"invalid metric fields")
    for field in ("load_ms","first_token_ms","generation_ms"):
        metric(m[field],0,180000)
    require(m["first_token_ms"]<=m["generation_ms"] and m["load_ms"]+m["generation_ms"]<=180000,
            "inconsistent timing")
    metric(m["prompt_tokens"],1,512);metric(m["generated_tokens"],1,128)
    require(row["eos"] or m["generated_tokens"]==128,"invalid incomplete generation")
    metric(m["peak_rss_kib"],1,2**31-1,optional=True)
    metric(m["available_before_bytes"],1,2**63-1,optional=True)
    return outcome

def summarize(source,apk,record):
    ident=validate_source(source,apk)
    require(isinstance(record,dict) and set(record)==
            {"schema","artifact","device","manual_evidence_only","production_eligible","cases","runs"},
            "invalid record fields")
    require(type(record["schema"]) is int and record["schema"]==1 and
            record["manual_evidence_only"] is True and record["production_eligible"] is False and
            record["artifact"]==ident,"invalid record identity")
    device=record["device"]
    require(isinstance(device,dict) and set(device)=={"sdk","api_band","abi","oem_version"} and
            device["api_band"]==band(device["sdk"]) and device["abi"]=="arm64-v8a" and
            common.sanitized(device["oem_version"],120) and device["oem_version"].strip(),"invalid device")
    checks=record["cases"];runs=record["runs"]
    require(isinstance(checks,dict) and set(checks)==set(cases(ident["mode"])) and
            isinstance(runs,dict) and set(runs)==set(RUNS),"incomplete inventory")
    counts=dict.fromkeys(common.OUTCOMES,0);unresolved=[]
    for case in cases(ident["mode"]):
        row=checks[case]
        require(isinstance(row,dict) and set(row)=={"outcome","observation"},"invalid case fields")
        outcome=observation(row);counts[outcome]+=1
        if outcome!="PASS":unresolved.append(case)
    models={}
    for model,(digest,_) in smoke.MODELS.items():
        results={}
        for fixture in smoke.FIXTURES:
            key=model+"_"+fixture;row=runs[key];outcome=validate_run(row)
            results[fixture]={k:v for k,v in row.items() if k!="observation"}
            if outcome!="PASS" or row["narrow_match"] is not True:unresolved.append(key)
        models[model]=dict(sha256=digest,executed=sum(r["outcome"]=="PASS" for r in results.values()),
            narrow_matches=sum(r["narrow_match"] is True for r in results.values()),runs=results)
    return dict(schema=1,artifact=ident,sdk=device["sdk"],api_band=device["api_band"],abi=device["abi"],
                case_counts=counts,models=models,unresolved=unresolved,manual_evidence_only=True,
                production_eligible=False)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    sub=parser.add_subparsers(dest="action",required=True)
    for action,fields in (("preflight",("apk","checksums","library","output")),
                          ("template",("apk","qa-report","output")),
                          ("summarize",("apk","qa-report","record","output"))):
        p=sub.add_parser(action)
        for field in fields:p.add_argument("--"+field,type=Path,required=True)
        if action=="preflight":
            for field in ("commit","apkanalyzer","apksigner"):p.add_argument("--"+field,required=True)
        if action=="template":p.add_argument("--sdk",type=int,required=True)
    a=parser.parse_args()
    try:
        if a.action=="preflight":
            result=preflight(a.apk,a.checksums,a.commit,a.library,a.apkanalyzer,a.apksigner)
        else:
            source=common.read_json(a.qa_report)
            result=template(source,a.apk,a.sdk) if a.action=="template" else summarize(source,a.apk,common.read_json(a.record))
        with a.output.open("x",encoding="utf-8") as out:
            json.dump(result,out,indent=2,ensure_ascii=False,allow_nan=False);out.write("\n")
        return 0
    except (OSError,ValueError,TypeError,KeyError,RecursionError,subprocess.SubprocessError):
        print("LLM QA record rejected; verify artifact, inventory and observations.",file=sys.stderr)
        return 1

if __name__=="__main__":
    sys.exit(main())
