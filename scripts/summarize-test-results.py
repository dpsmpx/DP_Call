"""Report actual Gradle JUnit XML results, including skipped and failed tests."""
from pathlib import Path
import xml.etree.ElementTree as ET

print("## Integration test results")
print("| Suite | Executed | Failed | Skipped | Errors |")
print("|---|---:|---:|---:|---:|")
for name, path in [
    ("Archive core", "archive-core/build/test-results/test"),
    ("Android Standard", "app/build/test-results/testStandardDebugUnitTest"),
    ("Android Tor", "app/build/test-results/testTorDebugUnitTest"),
]:
    files = sorted(Path(path).glob("TEST-*.xml"))
    if not files:
        print(f"| {name} | No XML | — | — | — |")
        continue
    counts = dict(tests=0, failures=0, skipped=0, errors=0)
    for file in files:
        root = ET.parse(file).getroot()
        for key in counts:
            counts[key] += int(root.get(key, "0"))
    print(f"| {name} | {counts['tests']-counts['skipped']} | {counts['failures']} | {counts['skipped']} | {counts['errors']} |")
