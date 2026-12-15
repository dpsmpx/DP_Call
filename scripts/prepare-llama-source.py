#!/usr/bin/env python3
"""Prepare exactly the pinned llama.cpp checkout, with a verified official archive fallback."""
import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import shutil
import subprocess
import tarfile
import tempfile
import time

PIN = "d3146f2b56c2db4711ac8391871c9e529d1946d7"
TREE = "d1f32fdedc6f6190ae539f22d8225d24fd45e47b"
REMOTE = "https://github.com/ggml-org/llama.cpp.git"
ARCHIVE = "https://codeload.github.com/ggml-org/llama.cpp/tar.gz/" + PIN
MAX_FILES = 5000
MAX_BYTES = 256 * 1024 * 1024
ENV = dict(os.environ, GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull,
           GIT_TERMINAL_PROMPT="0", GIT_CONFIG_COUNT="0")
# Do not inherit checkout/index overrides from a caller.
for key in ("GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE", "GIT_OBJECT_DIRECTORY",
            "GIT_ALTERNATE_OBJECT_DIRECTORIES", "GIT_COMMON_DIR", "GIT_CONFIG_PARAMETERS"):
    ENV.pop(key, None)


def git(repo, *args, data=None, timeout=120):
    return subprocess.check_output(
        ["git", "-C", str(repo), "-c", "core.autocrlf=false",
         "-c", "core.filemode=true", *args], input=data, env=ENV, timeout=timeout
    ).decode("ascii").strip()


def object_id(kind, raw):
    return hashlib.sha1(f"{kind} {len(raw)}\0".encode("ascii") + raw).hexdigest()


def commit_bytes(meta, pin=PIN, tree=TREE):
    if meta["commit"] != pin or meta["tree"] != tree:
        raise ValueError("Pinned metadata mismatch")
    header, message = meta["payload"].split("\n\n", 1)
    if header.splitlines()[0] != "tree " + tree:
        raise ValueError("Commit tree mismatch")
    # GitHub's exact signed object has a continuation line for the final LF.
    signature = meta["signature"].replace("\n", "\n ")
    raw = (header + "\ngpgsig " + signature + "\n\n" + message).encode("utf-8")
    if object_id("commit", raw) != pin:
        raise ValueError("Exact signed commit hash mismatch")
    return raw


def clean(repo, pin=PIN, tree=TREE):
    if repo.is_symlink() or not (repo / ".git").is_dir():
        return False
    try:
        return (git(repo, "rev-parse", "HEAD") == pin
                and git(repo, "rev-parse", "HEAD^{tree}") == tree
                and git(repo, "status", "--porcelain", "--untracked-files=all",
                        "--ignored=matching") == "")
    except (OSError, UnicodeError, subprocess.SubprocessError):
        return False


def extract(source, target, root):
    """Pinned upstream has no symlinks, submodules or export attributes."""
    target.mkdir()
    files = 0
    size = 0
    seen = set()
    with tarfile.open(source, "r:gz") as archive:
        for entry in archive:
            parts = PurePosixPath(entry.name).parts
            if (not parts or parts[0] != root or ".." in parts
                    or any(p.lower() == ".git" for p in parts)
                    or "\\" in entry.name or entry.name.startswith("/")
                    or not (entry.isfile() or entry.isdir())):
                raise ValueError("Unsafe source archive member")
            relative = parts[1:]
            if not relative:
                if not entry.isdir():
                    raise ValueError("Invalid archive root")
                continue
            if relative in seen:
                raise ValueError("Duplicate archive member")
            seen.add(relative)
            if len(seen) > MAX_FILES:
                raise ValueError("Source archive entry limit")
            path = target.joinpath(*relative)
            if entry.isdir():
                path.mkdir(parents=True, exist_ok=True)
                continue
            files += 1
            size += entry.size
            if size > MAX_BYTES:
                raise ValueError("Source archive size limit")
            path.parent.mkdir(parents=True, exist_ok=True)
            with archive.extractfile(entry) as src, path.open("xb") as dst:
                shutil.copyfileobj(src, dst)
            path.chmod(0o755 if entry.mode & 0o100 else 0o644)
    if files == 0:
        raise ValueError("Empty source archive")


def restore_archive(source, target, raw, pin=PIN, tree=TREE, root=None):
    extract(source, target, root or "llama.cpp-" + pin)
    git(target, "init", "-q")
    git(target, "add", "--force", "--all")
    if git(target, "write-tree") != tree:
        raise ValueError("Source archive Git tree mismatch")
    if git(target, "hash-object", "-t", "commit", "-w", "--stdin", data=raw) != pin:
        raise ValueError("Source archive Git commit mismatch")
    # The complete pinned tree and signed commit are present; history is shallow.
    (target / ".git" / "shallow").write_text(pin + "\n", encoding="ascii")
    git(target, "checkout", "--detach", pin)
    if not clean(target, pin, tree):
        raise ValueError("Reconstructed source checkout failed validation")


def fetch_git(target):
    target.mkdir()
    git(target, "init", "-q")
    git(target, "fetch", "--no-tags", "--depth=1", REMOTE, PIN)
    git(target, "checkout", "--detach", "FETCH_HEAD")
    if not clean(target):
        raise ValueError("Fetched source checkout failed validation")


def prepare(dest):
    if dest.is_symlink() or (dest.exists() and not dest.is_dir()):
        raise ValueError("Invalid source cache path")
    meta = json.loads(Path(__file__).with_name("llama-source-commit.json").read_text())
    raw = commit_bytes(meta)
    if clean(dest):
        print("Verified cached pinned llama.cpp source")
        return
    dest.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="llama-source-", dir=dest.parent) as temp:
        staging = Path(temp)
        candidate = None
        for attempt in range(2):
            target = staging / f"git-{attempt}"
            try:
                fetch_git(target)
                candidate = target
                break
            except (OSError, subprocess.SubprocessError) as error:
                print(f"Git source fetch attempt {attempt + 1} failed: {type(error).__name__}", flush=True)
                if attempt == 0:
                    time.sleep(5)
        if candidate is None:
            archive = staging / "source.tar.gz"
            subprocess.run(["curl", "--fail", "--location", "--retry", "2",
                            "--retry-all-errors", "--connect-timeout", "15",
                            "--max-time", "180", "--proto", "=https",
                            "--proto-redir", "=https", "--max-filesize", str(MAX_BYTES),
                            "--output", str(archive), ARCHIVE], check=True, timeout=600)
            candidate = staging / "archive"
            restore_archive(archive, candidate, raw)
        if not clean(candidate):
            raise ValueError("Source checkout verification failed")
        if dest.exists():
            dest.rename(staging / "invalid-cache")
        try:
            candidate.rename(dest)
        except OSError:
            old = staging / "invalid-cache"
            if old.exists() and not dest.exists():
                old.rename(dest)
            raise
        print("Verified exact pinned llama.cpp commit and tree")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("destination", type=Path)
    prepare(parser.parse_args().destination)
