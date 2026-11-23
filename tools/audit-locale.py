#!/usr/bin/env python3
"""Fast command-line twin of LocalizationResourcesTest.

Run from the repository root:

    python3 tools/audit-locale.py
    python3 tools/audit-locale.py --root DIR
    python3 tools/audit-locale.py --out FILE
    python3 tools/audit-locale.py --help

Checks, for every full locale folder, against values/:
  * identical resource key sets (strings and plurals),
  * identical format placeholders per key,
  * plurals quantities match the CLDR expectation for that language, exactly as
    LocalizationResourcesTest asserts it: en/es/fr/de need one+other, while
    zh/zh-TW/zh-HK/ja/ko use other only. Equality with the English plural set
    would be wrong for CJK, whose grammar has a single form.

Overlays (values-en-rGB, values-en-rAU) may only carry a subset of the base
keys, must not invent keys, and must keep per-key placeholders identical.

This is a pre-commit convenience: it does not replace the unit test
`LocalizationResourcesTest`, which also covers locale config, British
spellings and CJK leakage in the base folder.

Exit codes: 0 clean, 1 findings, 3 usage/path error.
"""

from __future__ import annotations

import argparse
import os
import re
import sys
import xml.etree.ElementTree as ET

FULL_LOCALES = [
    "values",
    "values-zh",
    "values-zh-rTW",
    "values-zh-rHK",
    "values-ja",
    "values-ko",
    "values-es",
    "values-fr",
    "values-de",
]
OVERLAYS = ["values-en-rGB", "values-en-rAU"]
BASE = "values"

# Plural morphology per folder, mirroring LocalizationResourcesTest.
SINGULAR_AND_PLURAL = {"values", "values-es", "values-fr", "values-de"}
OTHER_ONLY = {"values-zh", "values-zh-rTW", "values-zh-rHK", "values-ja", "values-ko"}
PLURAL_EXPECTATION = {folder: {"one", "other"} for folder in SINGULAR_AND_PLURAL}
PLURAL_EXPECTATION.update({folder: {"other"} for folder in OTHER_ONLY})

PLACEHOLDER_RE = re.compile(r"%((\d+)\$)?([sd])")
KEY_RE = re.compile(r'<(?:string|plurals)\s+name="([^"]+)"')
QUANTITY_RE = re.compile(r'quantity="([^"]+)"')


class Entry:
    __slots__ = ("key", "kind", "placeholders", "quantities", "file", "line", "text")

    def __init__(self, key: str, kind: str, placeholders: set[str], quantities: set[str],
                 file: str, line: int, text: str):
        self.key = key
        self.kind = kind
        self.placeholders = placeholders
        self.quantities = quantities
        self.file = file
        self.line = line
        self.text = text


def parse_folder(res_dir: str, folder: str) -> tuple[dict[str, Entry], list[str]]:
    """Return (entries by key, parse errors as strings)."""
    entries: dict[str, Entry] = {}
    errors: list[str] = []
    directory = os.path.join(res_dir, folder)
    if not os.path.isdir(directory):
        return entries, [f"{res_dir}/{folder}: missing folder"]
    for name in sorted(os.listdir(directory)):
        if not name.endswith(".xml"):
            continue
        path = os.path.join(directory, name)
        rel = f"{res_dir}/{folder}/{name}"
        with open(path, "r", encoding="utf-8") as handle:
            raw = handle.read()
        try:
            tree = ET.fromstring(raw)
        except ET.ParseError as error:
            errors.append(f"{rel}: XML parse error: {error}")
            continue
        # line numbers per key, from the raw text (ElementTree drops them)
        key_lines: dict[str, int] = {}
        for index, line in enumerate(raw.split("\n"), start=1):
            for match in KEY_RE.finditer(line):
                key_lines.setdefault(match.group(1), index)
        for element in tree:
            if element.tag not in ("string", "plurals"):
                continue
            key = element.get("name")
            if key is None:
                errors.append(f"{rel}: element without name")
                continue
            if key in entries:
                errors.append(f"{rel}:{key_lines.get(key, 0)}: duplicate key {key}")
                continue
            if element.tag == "plurals":
                items = element.findall("item")
                texts = ["".join(item.itertext()) for item in items]
                quantities = {item.get("quantity") for item in items if item.get("quantity")}
            else:
                texts = ["".join(element.itertext())]
                quantities = set()
            placeholders = {m.group(0) for text in texts for m in PLACEHOLDER_RE.finditer(text)}
            entries[key] = Entry(
                key=key,
                kind=element.tag,
                placeholders=placeholders,
                quantities=quantities,
                file=rel,
                line=key_lines.get(key, 1),
                text="".join(texts),
            )
    return entries, errors


def compare_groups(res_dir: str) -> tuple[list[str], dict[str, int]]:
    findings: list[str] = []
    stats = {"folders": 0, "keys": 0}
    base, base_errors = parse_folder(res_dir, BASE)
    findings.extend(base_errors)
    if not base:
        findings.append(f"{res_dir}/{BASE}: no string/plurals resources found")
        return findings, stats

    stats["keys"] = len(base)

    for folder in FULL_LOCALES[1:]:
        stats["folders"] += 1
        if not os.path.isdir(os.path.join(res_dir, folder)):
            # One finding, not one per base key: without the folder every key is "missing".
            findings.append(f"{res_dir}/{folder}: missing locale folder")
            continue
        localized, errors = parse_folder(res_dir, folder)
        findings.extend(errors)
        if not localized and not errors:
            findings.append(f"{res_dir}/{folder}: empty folder")
            continue
        missing = sorted(set(base) - set(localized))
        extra = sorted(set(localized) - set(base))
        for key in missing:
            # Point at the key's definition in the base folder, which is where it must be added.
            origin = base[key]
            findings.append(
                f"{origin.file}:{origin.line} key {key} missing from {folder}"
            )
        for key in extra:
            entry = localized[key]
            findings.append(f"{entry.file}:{entry.line} key {key} absent from {BASE}")
        for key in sorted(set(base) & set(localized)):
            want = base[key]
            got = localized[key]
            if want.kind != got.kind:
                findings.append(
                    f"{got.file}:{got.line} {key} is {got.kind} but {BASE} has {want.kind}"
                )
                continue
            if want.placeholders != got.placeholders:
                findings.append(
                    f"{got.file}:{got.line} {key} placeholders "
                    f"{sorted(got.placeholders)} != {sorted(want.placeholders)}"
                )
            if want.kind == "plurals":
                expected = PLURAL_EXPECTATION.get(folder)
                if expected is not None and got.quantities != expected:
                    findings.append(
                        f"{got.file}:{got.line} {key} plural quantities "
                        f"{sorted(got.quantities)} != {sorted(expected)} required by {folder}"
                    )

    for folder in OVERLAYS:
        stats["folders"] += 1
        if not os.path.isdir(os.path.join(res_dir, folder)):
            findings.append(f"{res_dir}/{folder}: missing overlay folder")
            continue
        overlay, errors = parse_folder(res_dir, folder)
        findings.extend(errors)
        if not overlay and not errors:
            findings.append(f"{res_dir}/{folder}: overlay must override at least one key")
            continue
        for key in sorted(overlay):
            entry = overlay[key]
            if key not in base:
                findings.append(f"{entry.file}:{entry.line} overlay key {key} absent from {BASE}")
                continue
            if entry.placeholders != base[key].placeholders:
                findings.append(
                    f"{entry.file}:{entry.line} {key} placeholders "
                    f"{sorted(entry.placeholders)} != {sorted(base[key].placeholders)}"
                )
            if entry.kind != base[key].kind:
                findings.append(
                    f"{entry.file}:{entry.line} {key} is {entry.kind} but {BASE} has {base[key].kind}"
                )
    findings.extend(check_marker_is_translated(res_dir, base))
    return findings, stats


# A user-facing marker must not be identical in every language: identical text across all
# locales means nobody translated it, so a French user reads the English marker.
MARKER_KEYS = ("balance_partial_amount",)


def check_marker_is_translated(res_dir: str, base: dict[str, Entry]) -> list[str]:
    findings: list[str] = []
    for key in MARKER_KEYS:
        if key not in base:
            continue
        seen: dict[str, list[str]] = {}
        for folder in FULL_LOCALES:
            entries, _ = parse_folder(res_dir, folder)
            entry = entries.get(key)
            if entry is None:
                continue
            seen.setdefault(entry.text.strip(), []).append((folder, entry))
        if len(seen) < 2:
            folders = sorted(f for group in seen.values() for f, _ in group)
            origin = base[key]
            findings.append(
                f"{origin.file}:{origin.line} {key} has the same text in every locale "
                f"({', '.join(folders)}); it looks untranslated"
            )
    return findings


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(
        description="Compare every locale resource folder against values/ (keys, placeholders, plurals).",
        epilog="Exit codes: 0 clean, 1 findings, 3 usage/path error.",
    )
    parser.add_argument("--root", default=".", help="repository root (default: current directory)")
    parser.add_argument("--out", default=None, help="also write the report to this file")
    parser.add_argument(
        "--tsv",
        action="store_true",
        help="machine-readable findings only (for audit-diff)",
    )
    args = parser.parse_args(argv)

    res_dir = os.path.join(args.root, "app", "src", "main", "res").replace(os.sep, "/")
    if not os.path.isdir(res_dir):
        print(f"audit-locale: no resource directory at {os.path.abspath(res_dir)}", file=sys.stderr)
        return 3

    findings, stats = compare_groups(res_dir)
    if args.tsv:
        for item in findings:
            print(item)
        return 1 if findings else 0
    out = []
    out.append(f"# audit-locale — {res_dir}")
    out.append(f"# base keys: {stats['keys']}  folders compared: {stats['folders']}")
    out.append(f"# findings: {len(findings)}")
    out.append("# exit: 0 clean / 1 findings / 3 usage error")
    out.append("")
    if findings:
        out.extend(f"  {item}" for item in findings)
    else:
        out.append("  all full locales match values/; overlays are valid subsets")
    report = "\n".join(out)
    print(report)
    if args.out:
        os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
        with open(args.out, "w", encoding="utf-8") as handle:
            handle.write(report + "\n")
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
