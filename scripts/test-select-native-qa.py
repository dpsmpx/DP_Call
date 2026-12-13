#!/usr/bin/env python3
"""Real temporary Git histories; no network or external dependencies."""
import importlib.util
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("scope", Path(__file__).with_name("select-native-qa.py"))
scope = importlib.util.module_from_spec(spec)
spec.loader.exec_module(scope)

class ScopeTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.repo = Path(tmp.name)
        self.git("init", "-b", "main")
        self.git("config", "user.email", "test@example.invalid")
        self.git("config", "user.name", "Fixture")
        self.initial = self.commit("README.md", "initial")

    def git(self, *args):
        return subprocess.check_output(["git", "-C", str(self.repo), *args],
                                       stderr=subprocess.STDOUT, text=True).strip()

    def commit(self, path, text):
        target = self.repo / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text)
        self.git("add", path)
        self.git("commit", "-m", path)
        return self.git("rev-parse", "HEAD")

    def merge(self, *changes, advance=False):
        self.git("checkout", "-b", "feature")
        for path, content in changes:
            head = self.commit(path, content)
        self.git("checkout", "main")
        base = self.commit("docs/base.md", "new base") if advance else self.initial
        self.git("merge", "--no-ff", "feature", "-m", "test merge")
        return head, base

    def test_native_change_before_doc_commit(self):
        head, base = self.merge(("native/local-llm/file", "new"), ("docs/note.md", "note"))
        self.assertTrue(scope.select(self.repo, head, base)[0])

    def test_docs_only(self):
        head, base = self.merge(("docs/note.md", "note"))
        self.assertFalse(scope.select(self.repo, head, base)[0])

    def test_stale_event_base_native(self):
        head, base = self.merge(("archive-core/file", "change"), advance=True)
        self.assertNotEqual(base, self.initial)
        run, reason = scope.select(self.repo, head, self.initial)
        self.assertTrue(run)
        self.assertIn("event base changed", reason)

    def test_stale_event_base_docs_only(self):
        head, _ = self.merge(("docs/note.md", "note"), advance=True)
        self.assertFalse(scope.select(self.repo, head, self.initial)[0])

    def test_stale_event_head_runs(self):
        _, base = self.merge(("docs/note.md", "note"))
        self.assertTrue(scope.select(self.repo, self.initial, base)[0])

    def test_nonmerge_runs(self):
        self.assertTrue(scope.select(self.repo, self.initial, self.initial)[0])

    def test_manual_runs_without_git(self):
        self.assertTrue(scope.select(self.repo / "missing", "", "", manual=True)[0])

    def test_diff_failure_runs(self):
        head, base = self.merge(("docs/note.md", "note"))
        original = scope.git
        def fail(repo, *args):
            if args[0] == "diff":
                return subprocess.CompletedProcess(args, 128, "", "error")
            return original(repo, *args)
        with patch.object(scope, "git", side_effect=fail):
            self.assertTrue(scope.select(self.repo, head, base)[0])

    def test_archive_core_dependency_change(self):
        head, base = self.merge(("archive-core/build.gradle.kts", "change"))
        self.assertTrue(scope.select(self.repo, head, base)[0])

if __name__ == "__main__":
    unittest.main()
