#!/usr/bin/env python3
"""Check packaged notices against actual APK contents. Not legal certification."""
import argparse
import hashlib
import json
from pathlib import Path
import zipfile

MAX_NOTICE = 32 * 1024 * 1024
ORIGINALS = {
    "assets/about/project-GPL-3.0.txt": "LICENSE",
    "assets/about/historical-MIT.txt": "LICENSES/MIT-DP-Call.txt",
    "assets/about/getstream.txt": "third_party/webrtc-java-patch/LICENSE.GetStream",
}
TOR_ORIGINAL = {"assets/about/tor-wrapper.txt": "app/src/tor/TOR-ANDROID-LICENSE"}

def text(z, name):
    info = z.getinfo(name)
    if not 0 < info.file_size <= MAX_NOTICE:
        raise ValueError(f"Invalid notice size: {name}")
    return z.read(info).decode("utf-8", errors="strict")

def audit(path, flavor, root):
    with zipfile.ZipFile(path) as z:
        if len(z.namelist()) != len(set(z.namelist())):
            raise ValueError("Duplicate APK entries")
        for asset, original in (ORIGINALS | (TOR_ORIGINAL if flavor == "tor" else {})).items():
            if text(z, asset).encode("utf-8") != (root / original).read_bytes():
                raise ValueError(f"Changed original notice: {asset}")
        if flavor == "standard" and set(TOR_ORIGINAL).intersection(z.namelist()):
            raise ValueError("Tor notice in standard APK")
        maven = text(z, "assets/about/maven.txt")
        if not maven.startswith("Resolved runtime module graph — " + flavor + "Release\n"):
            raise ValueError("Wrong Maven flavor")
        binary = text(z, "assets/about/binary-notices.txt")
        go = text(z, "assets/carrier-licenses.txt")
        if "Resolved Android Go modules (arm/arm64 imported package graphs):" not in go:
            raise ValueError("Missing Android Go graph")
        modules = [line[7:] for line in go.splitlines() if line.startswith("MODULE ")]
        if not modules:
            raise ValueError("Empty Go module inventory")
        lines = text(z, "assets/about/coverage.tsv").splitlines()
        if not lines or lines[0] != "kind\tcomponent\tstatus":
            raise ValueError("Invalid coverage schema")
        rows = [line.split("\t") for line in lines[1:] if line]
        if any(len(row) != 3 for row in rows):
            raise ValueError("Malformed coverage row")
        mv = [row for row in rows if row[0] == "maven"]
        if not mv or len({row[1] for row in mv}) != len(mv):
            raise ValueError("Missing/duplicate Maven coordinates")
        for _, name, status in mv:
            if name not in maven.splitlines() or status not in {"POM_DECLARED", "UNVERIFIED_POM"}:
                raise ValueError(f"Maven inventory mismatch: {name}")
        natives = sorted(n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so"))
        for abi in ("arm64-v8a", "armeabi-v7a"):
            for name in ("libgojni.so", "libvosk.so", "libjnidispatch.so"):
                if f"lib/{abi}/{name}" not in natives:
                    raise ValueError(f"Missing native library {abi}/{name}")
            if (f"lib/{abi}/libtor.so" in natives) != (flavor == "tor"):
                raise ValueError("Tor native flavor mismatch")
        native_review = [{"path": n, "status": "REVIEW_REQUIRED"} for n in natives]
        digest = hashlib.sha256()
        with path.open("rb") as stream:
            for block in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(block)
        return {
            "flavor": flavor, "sha256": digest.hexdigest(),
            "maven_modules": len(mv), "pom_declared": sum(r[2] == "POM_DECLARED" for r in mv),
            "go_modules": modules, "go_unverified": [l for l in go.splitlines() if l.startswith("UNVERIFIED")],
            "pending": [r for r in rows if r[2] not in {"POM_DECLARED", "NOTICE_FOUND"}],
            "binary_unverified": [l for l in binary.splitlines() if l.startswith("UNVERIFIED")],
            "native_libraries": native_review,
            "complete": False,
        }

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--standard", required=True, type=Path)
    parser.add_argument("--tor", required=True, type=Path)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    result = {"schema": 1, "commit": args.commit, "variants": [audit(args.standard, "standard", root), audit(args.tor, "tor", root)]}
    args.output.write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print("### License coverage — REVIEW REQUIRED")
    for row in result["variants"]:
        print(f"- {row['flavor']}: Maven {row['pom_declared']}/{row['maven_modules']} direct POM declarations; "
              f"Go modules {len(row['go_modules'])}; {len(row['pending'])} pending coverage rows; "
              f"{len(row['native_libraries'])} native binaries require internal dependency review.")
    print("Structural checks passed; this report does not certify complete licensing.")

if __name__ == "__main__":
    main()
