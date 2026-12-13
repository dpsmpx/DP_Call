#!/usr/bin/env python3
"""Explicit real-weight host QA, never a production or phone acceptance result."""
import argparse
import importlib.util
import json
import os
from pathlib import Path
import platform
import subprocess
import sys
import tempfile

spec = importlib.util.spec_from_file_location("smoke", Path(__file__).with_name("local-llm-smoke.py"))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)

def model_file(folder, model):
    return folder / (smoke.MODELS[model][0] + ".gguf")

def verify(path, model):
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_CLOEXEC | os.O_NONBLOCK)
    try:
        return smoke.verify_model(fd, smoke.MODELS[model][0])
    finally:
        os.close(fd)

def prepare(folder, download=False):
    folder.mkdir(parents=True, exist_ok=True)
    for model,(digest,url) in smoke.MODELS.items():
        dest=model_file(folder,model)
        if dest.exists():
            verify(dest,model)
            continue
        if not download:
            raise ValueError("Model missing: "+model)
        with tempfile.TemporaryDirectory(prefix=".download-",dir=folder) as temp:
            path=Path(temp)/"weights.gguf"
            subprocess.run(["curl","--fail","--location","--silent","--show-error",
                            "--proto","=https","--proto-redir","=https","--max-filesize",str(smoke.MAX_BYTES),
                            "--connect-timeout","20","--max-time","300","--retry","2",
                            "--output",str(path),url.replace("/blob/","/resolve/")],check=True)
            verify(path,model)
            os.replace(path,dest)

def benchmark(binary,folder,output):
    results=[]
    for model in smoke.MODELS:
        for fixture in smoke.FIXTURES:
            try:
                result=smoke.run(binary,model_file(folder,model),model,fixture,measure=True)
                results.append(dict(status="executed",**result))
            except (OSError,ValueError,subprocess.SubprocessError) as error:
                results.append(dict(status="failed",model=model,fixture=fixture,error=type(error).__name__))
            # Preserve the last completed result even if the CI is interrupted.
            report=dict(schema=1,scope="host CPU only",runtime_revision=smoke.PIN,
                        machine=platform.machine(),system=platform.system(),
                        cpu_count=os.cpu_count(),results=results,
                        expected_cases=len(smoke.MODELS)*len(smoke.FIXTURES))
            pending=output.with_suffix(output.suffix+".part")
            pending.write_text(json.dumps(report,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
            os.replace(pending,output)
    # Runtime/protocol failures fail the job. The narrow quality checks remain
    # individual measured outcomes, not an assertion of semantic correctness.
    return all(row["status"]=="executed" for row in results)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--weights-dir",required=True,type=Path)
    parser.add_argument("--download",action="store_true")
    parser.add_argument("--prepare-only",action="store_true")
    parser.add_argument("--binary",type=Path)
    parser.add_argument("--output",type=Path)
    args=parser.parse_args()
    if not args.prepare_only and (args.binary is None or args.output is None):
        parser.error("--binary and --output required for benchmark")
    try:
        prepare(args.weights_dir,args.download)
        if args.prepare_only:return 0
        args.output.parent.mkdir(parents=True,exist_ok=True)
        return 0 if benchmark(args.binary,args.weights_dir,args.output) else 1
    except (OSError,ValueError,subprocess.SubprocessError) as error:
        print("Host benchmark refused: "+type(error).__name__,file=sys.stderr)
        return 1

if __name__=="__main__":
    sys.exit(main())
