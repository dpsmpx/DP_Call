#!/usr/bin/env python3
"""Verify product and QA native packaging; never treat compile/packaging as inference."""
import argparse
import hashlib
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET
import zipfile

PIN="d3146f2b56c2db4711ac8391871c9e529d1946d7"
LIB="lib/arm64-v8a/libdpcall_llm_qa.so"
NS="{http://schemas.android.com/apk/res/android}"

def require(value,message):
    if not value: raise ValueError(message)

def elf(path,readelf):
    def read(*args):
        return subprocess.check_output([readelf,*args,str(path)],text=True)
    header=read("-h")
    require("ELF64" in header and "AArch64" in header,"Wrong ABI")
    loads=[line.split() for line in read("-lW").splitlines() if line.strip().startswith("LOAD ")]
    require(loads and all(int(row[-1],16)>=16384 and int(row[1],16)%16384==int(row[2],16)%16384 for row in loads),"16 KiB alignment")
    needed=set(re.findall(r"Shared library: \[([^\]]+)\]",read("-d")))
    require(needed<={"libc.so","libm.so","libdl.so","liblog.so","libandroid.so"},"Unexpected native dependencies: "+str(needed))
    require("Java_com_dpsmpx_dpcall_llmqa_GenerationService_generate" in read("--dyn-syms","--wide"),"Missing JNI")
    require("Java_com_dpsmpx_dpcall_archive_platform_LocalInferenceService_generate" in read("--dyn-syms","--wide"),"Missing product JNI")
    require(0<path.stat().st_size<=64*1024*1024,"Unexpected size")

def apk(path,library,manifest):
    root=ET.parse(manifest).getroot()
    require(root.get("package")=="com.dpsmpx.dpcall.llmqa","Wrong app id")
    require(not any(n.tag.startswith("uses-permission") for n in root),"Unexpected permissions")
    services=list(root.iter("service"))
    require(len(services)==1 and services[0].get(NS+"isolatedProcess")=="true" and services[0].get(NS+"exported")=="false","Isolation missing")
    require(services[0].get(NS+"name","").endswith("GenerationService") and services[0].get(NS+"process")==":llm_worker","Wrong worker")
    with zipfile.ZipFile(path) as z:
        names=z.namelist()
        require([n for n in names if n.startswith("lib/") and n.endswith(".so")]==[LIB],"Unexpected libraries")
        digest=hashlib.sha256(library.read_bytes()).hexdigest()
        require(hashlib.sha256(z.read(LIB)).hexdigest()==digest,"Packaged ELF changed")
        require(z.read("assets/llama-sha256.txt").decode().strip()==digest,"Digest notice mismatch")
        require(z.read("assets/llama-revision.txt").decode().strip()==PIN,"Revision mismatch")
        require(0<len(z.read("assets/llama-LICENSE.txt"))<=65536,"Missing license")
        require(not any(n.lower().endswith(".gguf") for n in names),"Bundled weights")

FOREGROUND_TYPES={
    "com.dpsmpx.dpcall.archive.platform.BackgroundAsrService":{"dataSync"},
    "com.dpsmpx.dpcall.call.CallService":{"microphone","phoneCall"},
    "com.dpsmpx.dpcall.call.ListenService":{"remoteMessaging"},
}

def service_name(node):
    name=node.get(NS+"name","")
    return "com.dpsmpx.dpcall"+name if name.startswith(".") else name

def verify_foreground_services(root):
    for name,types in FOREGROUND_TYPES.items():
        matches=[s for s in root.iter("service") if service_name(s)==name]
        require(len(matches)==1,"Missing or duplicate foreground service: "+name)
        service=matches[0]
        require(service.get(NS+"exported")=="false","Foreground service exported: "+name)
        value=service.get(NS+"foregroundServiceType","")
        # Binary manifest decoders may emit integer masks rather than symbolic flags.
        if re.fullmatch(r"0[xX][0-9a-fA-F]+|[0-9]+",value):
            mask=int(value,16 if value.lower().startswith("0x") else 10)
            flags={1:"dataSync",4:"phoneCall",128:"microphone",512:"remoteMessaging"}
            actual=[label for bit,label in flags.items() if mask&bit]
            require(not mask&~sum(flags),"Unknown foreground service mask: "+name)
        else:
            actual=[part.strip() for part in value.split("|")]
        require(set(actual)==types and len(actual)==len(types),"Incorrect foreground service types: "+name)
        if name.endswith(".BackgroundAsrService"):
            require(service.get(NS+"stopWithTask")=="true","ASR must stop with task")

def integrated(path,library,manifest):
    root=ET.parse(manifest).getroot()
    require(root.get("package")=="com.dpsmpx.dpcall.debug","Not a debug DP Call APK")
    verify_foreground_services(root)
    services=[s for s in root.iter("service") if s.get(NS+"name","").endswith(".llmqa.GenerationService")]
    require(len(services)==1 and services[0].get(NS+"isolatedProcess")=="true" and
            services[0].get(NS+"exported")=="false" and services[0].get(NS+"process")==":llm_worker","Worker isolation missing")
    activities=[s for s in root.iter("activity") if s.get(NS+"name","").endswith(".llmqa.QaActivity")]
    require(len(activities)==1 and activities[0].get(NS+"exported")=="false","QA activity exposed")
    require(not any(s.tag.startswith("uses-permission") and s.get(NS+"name") in
        ("android.permission.CALL_PHONE","android.permission.READ_CALL_LOG") for s in root),"Dialer role leaked")
    verify_engine(path,library)

def product(path,library,manifest):
    root=ET.parse(manifest).getroot()
    require(root.get("package") in {"com.dpsmpx.dpcall","com.dpsmpx.dpcall.debug"},"Unexpected app")
    verify_foreground_services(root)
    require(not any(".llmqa." in n.get(NS+"name","") or n.get(NS+"process")==":llm_worker"
        for n in root.iter()),"Synthetic QA components leaked into product")
    workers=[n for n in root.iter() if n.get(NS+"process")==":local_inference" or
             service_name(n)=="com.dpsmpx.dpcall.archive.platform.LocalInferenceService"]
    require(len(workers)==1 and workers[0].tag=="service","Missing or duplicate model process")
    worker=workers[0]
    require(service_name(worker)=="com.dpsmpx.dpcall.archive.platform.LocalInferenceService" and
            worker.get(NS+"process")==":local_inference" and worker.get(NS+"isolatedProcess")=="true" and
            worker.get(NS+"stopWithTask")=="true" and worker.get(NS+"exported")=="false","Unsafe model service")
    verify_engine(path,library)

def verify_engine(path,library):
    with zipfile.ZipFile(path) as z:
        names=z.namelist()
        require([n for n in names if n.startswith("lib/") and n.endswith("/libdpcall_llm_qa.so")]==[LIB],"Wrong QA ABI")
        digest=hashlib.sha256(library.read_bytes()).hexdigest()
        require(hashlib.sha256(z.read(LIB)).hexdigest()==digest,"Packaged ELF changed")
        require(z.read("assets/llama-sha256.txt").decode().strip()==digest,"Digest notice mismatch")
        require(z.read("assets/llama-revision.txt").decode().strip()==PIN,"Revision mismatch")
        require(0<len(z.read("assets/llama-LICENSE.txt"))<=65536,"Missing license")
        require(not any(n.lower().endswith(".gguf") for n in names),"Bundled weights")

def ordinary(path,manifest=None):
    if manifest:
        root=ET.parse(manifest).getroot()
        require(not any(".llmqa." in n.get(NS+"name","") or n.get(NS+"process")==":llm_worker"
            for n in root.iter()),"QA components leaked into ordinary APK")
    with zipfile.ZipFile(path) as z:
        require(not any("dpcall_llm_qa" in n or n.startswith("assets/llama-") or n.lower().endswith(".gguf") for n in z.namelist()),"LLM leaked into ordinary APK")

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("--elf",type=Path)
    p.add_argument("--readelf")
    p.add_argument("--apk",type=Path)
    p.add_argument("--manifest",type=Path)
    p.add_argument("--product",type=Path)
    p.add_argument("--ordinary",type=Path)
    p.add_argument("--integrated",type=Path)
    a=p.parse_args()
    if a.product: product(a.product,a.elf,a.manifest)
    elif a.ordinary: ordinary(a.ordinary,a.manifest)
    elif a.integrated: integrated(a.integrated,a.elf,a.manifest)
    elif a.apk: apk(a.apk,a.elf,a.manifest)
    else: elf(a.elf,a.readelf)
    print("LLM QA packaging check passed (no inference)")
