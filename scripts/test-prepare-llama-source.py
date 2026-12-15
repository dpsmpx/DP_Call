#!/usr/bin/env python3
"""Offline tests using real Git objects and synthetic tar archives."""
import importlib.util
import io
import json
from pathlib import Path
import tarfile
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("source", Path(__file__).with_name("prepare-llama-source.py"))
source = importlib.util.module_from_spec(spec)
spec.loader.exec_module(source)


class SourceTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.repo = self.root / "fixture"
        self.repo.mkdir()
        source.git(self.repo, "init", "-q")
        (self.repo / "file").write_text("exact\n")
        (self.repo / "exec").write_text("script\n")
        (self.repo / "exec").chmod(0o755)
        source.git(self.repo, "add", "--all")
        self.tree = source.git(self.repo, "write-tree")
        self.raw = (f"tree {self.tree}\nauthor Test <test@example.invalid> 1 +0000\n"
                    "committer Test <test@example.invalid> 1 +0000\n\nfixture\n").encode()
        self.pin = source.object_id("commit", self.raw)

    def archive(self, entries=None):
        path = self.root / "source.tar.gz"
        with tarfile.open(path, "w:gz") as tar:
            for name, value, mode in entries or [("root/file", b"exact\n", 0o644),
                                                  ("root/exec", b"script\n", 0o755)]:
                entry = tarfile.TarInfo(name)
                entry.mode = mode
                if value is None:
                    entry.type = tarfile.SYMTYPE
                    entry.linkname = "../outside"
                    tar.addfile(entry)
                else:
                    entry.size = len(value)
                    tar.addfile(entry, io.BytesIO(value))
        return path

    def restore(self, entries=None):
        target = self.root / "restored"
        source.restore_archive(self.archive(entries), target, self.raw, self.pin, self.tree, "root")
        return target

    def test_real_upstream_commit_hash(self):
        meta = json.loads(Path(source.__file__).with_name("llama-source-commit.json").read_text())
        self.assertEqual(source.PIN, source.object_id("commit", source.commit_bytes(meta)))

    def test_tampered_commit_rejected(self):
        meta = json.loads(Path(source.__file__).with_name("llama-source-commit.json").read_text())
        meta["payload"] += "!"
        with self.assertRaises(ValueError):
            source.commit_bytes(meta)

    def test_restore_exact_checkout(self):
        target = self.restore()
        self.assertTrue(source.clean(target, self.pin, self.tree))
        self.assertTrue((target / "exec").stat().st_mode & 0o100)

    def test_changed_bytes_rejected(self):
        with self.assertRaises(ValueError):
            self.restore([("root/file", b"wrong\n", 0o644), ("root/exec", b"script\n", 0o755)])

    def test_missing_file_rejected(self):
        with self.assertRaises(ValueError):
            self.restore([("root/file", b"exact\n", 0o644)])

    def test_executable_bit_checked(self):
        with self.assertRaises(ValueError):
            self.restore([("root/file", b"exact\n", 0o644), ("root/exec", b"script\n", 0o644)])

    def test_dirty_cache_rejected(self):
        target = self.restore()
        (target / "file").write_text("changed")
        self.assertFalse(source.clean(target, self.pin, self.tree))

    def test_untracked_cache_rejected(self):
        target = self.restore()
        (target / "extra").write_text("extra")
        self.assertFalse(source.clean(target, self.pin, self.tree))

    def test_incomplete_cache_rejected(self):
        self.assertFalse(source.clean(self.repo, self.pin, self.tree))

    def test_traversal_rejected(self):
        with self.assertRaises(ValueError):
            self.restore([("root/../outside", b"bad", 0o644)])
        self.assertFalse((self.root / "outside").exists())

    def test_git_metadata_injection_rejected(self):
        with self.assertRaises(ValueError):
            self.restore([("root/.git/config", b"bad", 0o644)])

    def test_symlink_rejected(self):
        with self.assertRaises(ValueError):
            self.restore([("root/link", None, 0o644)])

    def test_duplicate_archive_member_rejected(self):
        with self.assertRaises(ValueError):
            self.restore([("root/file", b"one", 0o644), ("root/file", b"two", 0o644)])

    def test_byte_budget_rejected(self):
        with patch.object(source, "MAX_BYTES", 1):
            with self.assertRaises(ValueError):
                self.restore()

    def test_entry_budget_rejected(self):
        with patch.object(source, "MAX_FILES", 1):
            with self.assertRaises(ValueError):
                self.restore()


if __name__ == "__main__":
    unittest.main()
