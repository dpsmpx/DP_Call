#!/usr/bin/env python3
"""Select native QA from the actual checked-out PR merge, never a stale event base."""
import argparse
from pathlib import Path
import subprocess

PATHS = (
    "native/local-llm", "llm-runtime", "llm-qa", "scripts/build-local-llm-android.sh",
    "scripts/build-local-llm-reference.sh", "scripts/verify-local-llm-qa.py",
    "scripts/prepare-llama-source.py", "scripts/test-prepare-llama-source.py",
    "scripts/llama-source-commit.json",
    "scripts/test-local-llm-qa.py", "scripts/local-llm-smoke.py",
    "scripts/local-llm-benchmark.py", "scripts/local-llm-evidence-benchmark.py",
    "scripts/select-native-qa.py", "scripts/test-select-native-qa.py",
    "scripts/summarize-llm-evidence.py", "scripts/test-summarize-llm-evidence.py",
    "scripts/compare-ranked-evidence.py", "scripts/test-compare-ranked-evidence.py",
    "scripts/llm-device-acceptance.py", "scripts/test-llm-device-acceptance.py", "scripts/device-acceptance.py",
    "app/src/main/java/com/dpsmpx/dpcall/archive/platform/LocalInference.kt",
    "app/src/main/java/com/dpsmpx/dpcall/archive/platform/LocalInferenceService.kt",
    "app/src/main/java/com/dpsmpx/dpcall/archive/ui/LocalConversation.kt",
    "app/src/experimentalLlm", "app/src/main/AndroidManifest.xml",
    "app/src/main/java/com/dpsmpx/dpcall/DpCallApplication.kt",
    "app/src/main/java/com/dpsmpx/dpcall/archive/ui/LocalLlmModelsActivity.kt",
    "app/build.gradle.kts", "archive-core", "settings.gradle.kts",
    ".github/workflows/build.yml",
)

def git(repo, *args):
    return subprocess.run(["git", "-C", str(repo), *args], capture_output=True,
                          text=True, check=False)

def select(repo, event_head, event_base, manual=False):
    if manual:
        return True, "manual"
    try:
        info = git(repo, "rev-list", "--parents", "-n", "1", "HEAD")
        parents = info.stdout.split()
        if info.returncode or len(parents) != 3:
            return True, "checkout is not a readable two-parent merge"
        _, base, head = parents
        if head != event_head:
            return True, "event head differs from tested merge; run full native QA"
        reason = "actual merge base" if base == event_base else "event base changed; actual merge base"
        diff = git(repo, "diff", "--quiet", "--no-ext-diff", base, "HEAD", "--", *PATHS)
        if diff.returncode == 0:
            return False, reason + ": no native QA changes"
        if diff.returncode == 1:
            return True, reason + ": native QA changes"
        return True, "git diff failed; run full native QA"
    except (OSError, UnicodeError):
        return True, "cannot inspect checkout; run full native QA"

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo", type=Path, default=Path("."))
    parser.add_argument("--event-head", default="")
    parser.add_argument("--event-base", default="")
    parser.add_argument("--manual", action="store_true")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    run, reason = select(args.repo, args.event_head, args.event_base, args.manual)
    print("Native QA:", reason)
    with args.output.open("a", encoding="utf-8") as out:
        out.write("run=" + str(run).lower() + "\n")

if __name__ == "__main__":
    main()
