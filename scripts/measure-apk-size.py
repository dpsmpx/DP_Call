#!/usr/bin/env python3
"""Measure exact APK bytes and ZIP entry sizes, without extracting payloads."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys
import zipfile

def measure(path):
    digest=hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda:stream.read(1024*1024),b""):
            digest.update(chunk)
    groups={}
    with zipfile.ZipFile(path) as apk:
        names=set()
        for item in apk.infolist():
            if item.filename in names:
                raise ValueError("duplicate APK ZIP entry")
            names.add(item.filename)
            if item.is_dir():
                continue
            name=item.filename
            if re.fullmatch(r"classes(?:[2-9]|[1-9][0-9]+)?\.dex",name):
                group="dex"
            elif name.startswith("lib/") and name.endswith(".so"):
                group="native"
            elif name.startswith("assets/"):
                group="assets"
            elif name.startswith("res/") or name=="resources.arsc":
                group="resources"
            else:
                group="other"
            bucket=groups.setdefault(group,dict(entries=0,uncompressed_bytes=0,compressed_bytes=0))
            bucket["entries"]+=1
            bucket["uncompressed_bytes"]+=item.file_size
            bucket["compressed_bytes"]+=item.compress_size
    if "AndroidManifest.xml" not in names or "classes.dex" not in names:
        raise ValueError("missing APK manifest or primary DEX")
    return dict(apk_bytes=path.stat().st_size,sha256=digest.hexdigest(),groups=groups)

def report(standard,tor,commit):
    if not re.fullmatch(r"[a-f0-9]{40}",commit):
        raise ValueError("invalid checkout SHA")
    return dict(schema=1,checkout_commit=commit,standard=measure(standard),tor=measure(tor),
                device_metrics="NOT_RUN")

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    for name in ("standard","tor","output"):
        parser.add_argument("--"+name,type=Path,required=True)
    parser.add_argument("--commit",required=True)
    args=parser.parse_args()
    try:
        result=report(args.standard,args.tor,args.commit)
        with args.output.open("x",encoding="utf-8") as out:
            json.dump(result,out,indent=2,sort_keys=True);out.write("\n")
        for variant in ("standard","tor"):
            row=result[variant]
            print(f"{variant}: {row['apk_bytes']} APK bytes; {row['groups']['dex']['uncompressed_bytes']} uncompressed DEX bytes")
        return 0
    except (OSError,ValueError,zipfile.BadZipFile) as error:
        print(f"APK measurement failed: {error}",file=sys.stderr)
        return 1
if __name__=="__main__":
    sys.exit(main())
