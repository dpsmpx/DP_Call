#!/usr/bin/env python3
"""Check repository Markdown links and regenerate the Compose source index."""
import argparse
from collections import Counter
from pathlib import Path
import re
import subprocess
from urllib.parse import unquote

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "app/src/main/java/com/dpsmpx/dpcall"
INDEX = ROOT / "docs/design/UI_INVENTORY.md"
GUIDES = ROOT / "docs/README.md"
CONTROL = re.compile(
    r"(?<!fun )\b(?:\w*Button|\w*Chip|Switch|Slider|Checkbox|\w*TextField|DropdownMenuItem|Tab|"
    r"PhoneAction|SectionLink|Disclosure|clickable|toggleable|combinedClickable|selectable)\s*[(\{]"
)
DIALOG = re.compile(r"(?<!fun )\b(?:DpDialog|Dialog)\s*\(")


def inventory():
    rows = []
    counts = Counter()
    for path in sorted(APP.rglob("*.kt")):
        source = path.read_text()
        if not re.search(r"@Composable\b|\bsetContent\s*[{(]", source):
            continue
        dialogs = len(DIALOG.findall(source))
        controls = len(CONTROL.findall(source))
        counts.update(files=1, dialogs=dialogs, controls=controls)
        names = re.findall(r"@Composable\s+(?:(?:private|public|internal|inline|override|open)\s+)*"
                           r"fun\s*(?:<[^>]+>\s*)?(?:[\w.]+\.)?(\w+)\s*\(", source)
        rows.append(f"| [{path.relative_to(APP)}](../../{path.relative_to(ROOT)}) | "
                    f"{', '.join(dict.fromkeys(names)) or 'композиция внутри экрана'} | {dialogs} | {controls} |")
    return f"""# Карта интерфейса DP Call

[Стандарт и сценарии проверки](DESIGN.md) · [Документация](../README.md)

В основном приложении {counts['files']} файлов с Compose, {counts['dialogs']} мест создания диалогов и {counts['controls']} вызовов элементов управления по правилам [скрипта](../../scripts/check-docs.py). Учитываются кнопки, вкладки, поля, переключатели, чипы, пункты меню, жесты выбора и общие элементы DP Call. Повторяемые строки считаются по месту объявления. Вызов компонента и его реализация могут учитываться отдельно. Это указатель исходников, по нему нельзя судить о числе видимых кнопок или о прохождении проверок на телефоне.

Обновление после изменений в Kotlin выполняется командой `python3 scripts/check-docs.py --write`. Системные запросы Android, окна сторонних приложений и отдельный стенд QA находятся за пределами таблицы.

| Файл | Именованные компоненты | Диалоги | Элементы |
|---|---|---:|---:|
""" + "\n".join(rows) + "\n"


def anchors(markdown):
    names = set(re.findall(r'<a\s+(?:name|id)="([^"]+)"', markdown))
    for title in re.findall(r"^#{1,6}\s+(.+)", markdown, re.M):
        title = re.sub(r"\[([^]]+)\]\([^)]+\)", r"\1", title)
        names.add(re.sub(r"[^\w -]", "", title.strip().lower()).replace(" ", "-"))
    return names


def check():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write", action="store_true", help="regenerate UI_INVENTORY.md")
    args = parser.parse_args()
    expected = inventory()
    if args.write:
        INDEX.write_text(expected)
    if not INDEX.exists() or INDEX.read_text() != expected:
        raise SystemExit("Update the Compose index with scripts/check-docs.py --write")
    files = subprocess.check_output(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard", "--", "*.md"], cwd=ROOT
    ).decode().split("\0")
    docs = {ROOT / name: (ROOT / name).read_text() for name in files if name and (ROOT / name).is_file()}
    slugs = {path: anchors(markdown) for path, markdown in docs.items()}
    indexed = {GUIDES}
    errors = 0
    links = 0
    for path, markdown in docs.items():
        code = False
        for line_num, line in enumerate(markdown.splitlines(), 1):
            if line.lstrip().startswith(("```", "~~~")):
                code = not code
            if code:
                continue
            for link in re.findall(r'(?:\]\(|^\[[^]]+\]:\s+|<img\s+src=")([^\s)"]+)', line):
                if link.startswith(("https:", "http:", "mailto:", "//")):
                    continue
                name, _, fragment = unquote(link).partition("#")
                target = (path.parent / name).resolve() if name else path
                if path == GUIDES:
                    indexed.add(target)
                links += 1
                if not target.is_relative_to(ROOT) or not target.exists() or (
                    fragment and target in docs and fragment.lower() not in slugs[target]
                ):
                    print(f"{path.relative_to(ROOT)}:{line_num} {link}")
                    errors += 1
    for orphan in sorted(docs.keys() - indexed):
        print(f"Add {orphan.relative_to(ROOT)} to docs/README.md")
        errors += 1
    print(f"{len(docs)} Markdown files, {links} local links, {errors} errors")
    return bool(errors)


if __name__ == "__main__":
    raise SystemExit(check())
