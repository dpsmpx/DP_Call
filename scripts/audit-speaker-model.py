"""Read-only public model provenance audit; never executes or extracts weights."""
import hashlib
from pathlib import Path
import stat
import sys
import zipfile

ROOT = "vosk-model-spk-0.4/"
REQUIRED = {ROOT + x for x in ("mfcc.conf", "final.ext.raw", "mean.vec", "transform.mat")}

def inspect(path):
    if not 0 < path.stat().st_size <= 32 * 1024 * 1024:
        raise ValueError("Invalid archive length")
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    with zipfile.ZipFile(path) as z:
        infos = z.infolist()
        names = {i.filename for i in infos}
        if len(infos) > 4096 or len(names) != len(infos):
            raise ValueError("Invalid entry count or duplicate")
        if sum(i.file_size for i in infos) > 64 * 1024 * 1024:
            raise ValueError("Expansion limit")
        for i in infos:
            name = i.filename.rstrip("/")
            if not (name == ROOT.rstrip("/") or name.startswith(ROOT)):
                raise ValueError("Invalid root")
            if any(p in ("", ".", "..") or "\\" in p or ":" in p or any(ord(c)<32 for c in p) for p in name.split("/")):
                raise ValueError("Unsafe path")
            if stat.S_ISLNK(i.external_attr >> 16):
                raise ValueError("Link not permitted")
        if not REQUIRED.issubset(names) or any(z.getinfo(n).file_size == 0 for n in REQUIRED):
            raise ValueError("Incomplete speaker model")
        if z.testzip() is not None:
            raise ValueError("CRC mismatch")
    print(f"{path.name}: {digest} {path.stat().st_size}")
    return digest, path.stat().st_size

official = inspect(Path(sys.argv[1]))
mirror = inspect(Path(sys.argv[2]))
if official != mirror:
    raise SystemExit("Sources differ; manual review required; no manifest authorized")
print("MATCH: candidate manifest (review before committing):")
print(f"{official[0]} {official[1]}")

if len(sys.argv) > 3:
    pinned = Path(sys.argv[3]).read_text(encoding="ascii").strip().split()
    if pinned != [official[0], str(official[1])]:
        raise SystemExit("Pinned manifest differs from audited model")
    print("MATCH: committed manifest verified")
