#!/usr/bin/env python3
"""Use already resolved immutable Gradle artifacts without network metadata requests.

Gradle's modules-2 cache path contains the SHA-1 of the bytes, checked here for
corruption (not independent publisher authentication). Cache trust is unchanged
from ordinary Gradle dependency resolution. No arbitrary URL or alternative SDK.
"""
import hashlib
import os
from pathlib import Path
import re
import shutil
import sys
import zipfile

VERSIONS = ("11-robolectric-6757853-i7", "15-robolectric-12650502-i7")

def locate(root, version):
    name = f"android-all-instrumented-{version}.jar"
    valid = []
    for path in sorted((root / version).glob("*/" + name)):
        if not path.is_file() or path.is_symlink() or not re.fullmatch(r"[a-f0-9]{40}", path.parent.name):
            continue
        with path.open("rb") as stream:
            digest = hashlib.file_digest(stream, "sha1").hexdigest()
        if digest != path.parent.name:
            continue
        try:
            with zipfile.ZipFile(path) as jar:
                if "android/app/Activity.class" not in jar.namelist():
                    continue
        except zipfile.BadZipFile:
            continue
        valid.append(path)
    if len(valid) != 1:
        raise ValueError(f"{version}: need exactly one valid cached artifact, got {len(valid)}")
    return valid[0]

def prepare(root, target):
    jars = [locate(root, v) for v in VERSIONS]
    target.mkdir(parents=True, exist_ok=True)
    for jar in jars:
        dest = target / jar.name
        temp = target / (jar.name + ".part")
        shutil.copyfile(jar, temp)
        os.replace(temp, dest)
    return target

def main():
    home = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    root = home / "caches/modules-2/files-2.1/org.robolectric/android-all-instrumented"
    target = Path(os.environ["RUNNER_TEMP"]) / "dpcall-robolectric-sdk"
    try:
        prepare(root, target)
    except (ValueError, OSError) as exc:
        print(f"SDK cache unavailable: {exc}")
        return 1
    with open(os.environ["GITHUB_ENV"], "a", encoding="utf-8") as env:
        env.write(f"DPCALL_ROBOLECTRIC_SDK_DIR={target}\n")
    print("Both exact instrumented SDK jars restored and content checked")
    return 0

if __name__ == "__main__":
    sys.exit(main())
