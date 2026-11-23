#!/usr/bin/env python3
"""Diff two audit reports by rule + path, so a merge can be judged mechanically.

Run from the repository root:

    python3 tools/audit-diff.py --before baseline.txt --after after.txt
    python3 tools/audit-diff.py --money --root-before DIR --root-after DIR
    python3 tools/audit-diff.py --help

Two input styles:

  * `--before FILE --after FILE` for already-generated report files.
  * `--money --root-before A --root-after B` to run tools/audit-money.py on two trees and
    diff the results directly.

Matching is on `rule + path`, deliberately not on line numbers: a rule hit that merely
moved down a file is noise, while a new `rule + path` pair is a regression. When a hit
persists but its line changed, it is reported as "moved" so a shift is still visible
without being counted as new.

Severity policy (the admin's phase-C criteria, encoded):

  * new R1 HIGH, or new R3              -> SEVERE (blocks)
  * new R5 anywhere                    -> SEVERE (unmarked partial amount)
  * new R1/R2 MEDIUM, new R4           -> WARNING
  * locale finding of any kind         -> SEVERE (the unit test would be red)
  * disappeared findings               -> informational

Exit codes: 0 no severe findings, 1 severe findings present, 3 usage/input error.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys

SEVERE_RULES = {"R3", "R5"}
LOCALE_MARKERS = (
    "placeholders",
    "plural quantities",
    "missing from",
    "absent from",
    "looks untranslated",
    "missing locale folder",
    "missing overlay folder",
)


def parse_money_tsv(text: str) -> dict[tuple[str, str], dict]:
    """`rule<TAB>severity<TAB>path<TAB>line<TAB>gate` -> {(rule, path): {...}}."""
    out: dict[tuple[str, str], dict] = {}
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) != 5:
            continue
        rule, severity, path, number, gate = parts
        key = (rule, path)
        if key in out:
            # Two hits of one rule in one file: keep the first, note the count.
            out[key]["count"] += 1
            out[key]["lines"].append(int(number) if number.isdigit() else 0)
            continue
        out[key] = {
            "rule": rule,
            "severity": severity,
            "path": path,
            "lines": [int(number) if number.isdigit() else 0],
            "gate": gate,
            "count": 1,
        }
    return out


LOCALE_LINE = re.compile(r"^(?P<file>[^:\s]+):(?P<line>\d+)\s+(?P<rest>.*)$")


def parse_locale_tsv(text: str) -> dict[tuple[str, str], dict]:
    """Locale findings are free text; key on (kind, folder/file) so wording can change."""
    out: dict[tuple[str, str], dict] = {}
    for raw in text.splitlines():
        line = raw.strip()
        if not line:
            continue
        kind = next((m for m in LOCALE_MARKERS if m in line), "other")
        match = LOCALE_LINE.match(line)
        if match:
            path, number, detail = match.group("file"), match.group("line"), match.group("rest")
        else:
            path, number, detail = line.split(" ", 1)[0], "0", line
        key = (kind, path)
        if key in out:
            out[key]["count"] += 1
            continue
        out[key] = {"kind": kind, "path": path, "line": int(number), "detail": detail, "count": 1}
    return out


def run_tool(root: str, script: str, extra: list[str]) -> str:
    """Run one audit tool against a tree and return its TSV.

    The money tool's allowlist is a review artifact of this audit branch, not of the tree
    being scanned, so it is always the one next to audit-diff.py. Otherwise a tree without
    tools/audit-money-allowlist.txt would look like every reviewed finding had regressed.
    """
    proc = subprocess.run(
        [sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), script),
         "--root", root, "--tsv", *extra],
        capture_output=True,
        text=True,
    )
    if proc.returncode == 3:
        raise SystemExit(f"audit-diff: {script} rejected {root}: {proc.stderr.strip()}")
    return proc.stdout


def classify(rule: str, severity: str) -> str:
    if rule in SEVERE_RULES:
        return "SEVERE"
    if rule == "R1" and severity == "HIGH":
        return "SEVERE"
    if rule == "R4":
        return "WARNING"
    if severity == "HIGH":
        return "SEVERE"
    return "WARNING"


def diff_money(before: dict, after: dict) -> tuple[list[str], list[str], list[str]]:
    severe, warn, notes = [], [], []
    for key in sorted(set(after) - set(before)):
        item = after[key]
        verdict = classify(item["rule"], item["severity"])
        lines = ",".join(str(n) for n in item["lines"])
        entry = (
            f"[{verdict}] NEW {item['rule']} {item['severity']} {item['path']}:{lines}"
            f" ({item['gate']})"
        )
        (severe if verdict == "SEVERE" else warn).append(entry)
    for key in sorted(set(before) - set(after)):
        item = before[key]
        notes.append(f"resolved {item['rule']} {item['path']} (was {item['severity']}, {item['gate']})")
    for key in sorted(set(before) & set(after)):
        was, now = before[key], after[key]
        if was["lines"] != now["lines"]:
            notes.append(
                f"moved {now['rule']} {now['path']} {was['lines']} -> {now['lines']} (not a regression)"
            )
        if was["gate"] != now["gate"]:
            notes.append(f"gate changed {now['rule']} {now['path']}: {was['gate']} -> {now['gate']}")
        if was["severity"] != now["severity"]:
            level = "SEVERE" if now["severity"] == "HIGH" else "WARNING"
            (severe if level == "SEVERE" else warn).append(
                f"[{level}] SEVERITY {now['rule']} {now['path']} {was['severity']} -> {now['severity']}"
            )
    return severe, warn, notes


def diff_locale(before: dict, after: dict) -> tuple[list[str], list[str], list[str]]:
    severe, warn, notes = [], [], []
    for key in sorted(set(after) - set(before)):
        item = after[key]
        severe.append(f"[SEVERE] NEW locale {item['kind']} {item['path']}:{item['line']}")
    for key in sorted(set(before) - set(after)):
        item = before[key]
        notes.append(f"resolved locale {item['kind']} {item['path']}")
    return severe, warn, notes


def print_section(title: str, severe: list[str], warn: list[str], notes: list[str]) -> None:
    print(f"== {title}")
    for item in severe:
        print(f"  {item}")
    for item in warn:
        print(f"  {item}")
    for item in notes:
        print(f"  {item}")
    if not (severe or warn or notes):
        print("  no change")
    print()


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(
        description="Diff two audit reports by rule + path.",
        epilog="Exit codes: 0 no severe findings, 1 severe findings, 3 usage/input error.",
    )
    parser.add_argument("--before", help="baseline report (money TSV or locale list)")
    parser.add_argument("--after", help="post-merge report")
    parser.add_argument("--money", action="store_true", help="treat inputs as money reports")
    parser.add_argument("--locale", action="store_true", help="treat inputs as locale reports")
    parser.add_argument("--root-before", help="run the tools on this tree instead of --before")
    parser.add_argument("--root-after", help="run the tools on this tree instead of --after")
    args = parser.parse_args(argv)

    if bool(args.money) == bool(args.locale):
        print("audit-diff: pass exactly one of --money / --locale", file=sys.stderr)
        return 3

    script = "audit-money.py" if args.money else "audit-locale.py"
    if args.root_before or args.root_after:
        if not (args.root_before and args.root_after):
            print("audit-diff: --root-before and --root-after go together", file=sys.stderr)
            return 3
        extra: list[str] = []
        if args.money:
            local_allowlist = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                                           "audit-money-allowlist.txt")
            if os.path.isfile(local_allowlist):
                extra = ["--allowlist", local_allowlist]
        try:
            before_text = run_tool(args.root_before, script, extra)
            after_text = run_tool(args.root_after, script, extra)
        except SystemExit as error:
            print(f"audit-diff: {error}", file=sys.stderr)
            return 3
    else:
        if not (args.before and args.after):
            print("audit-diff: pass --before/--after or --root-before/--root-after", file=sys.stderr)
            return 3
        for path in (args.before, args.after):
            if not os.path.isfile(path):
                print(f"audit-diff: no such report: {path}", file=sys.stderr)
                return 3
        before_text = open(args.before, "r", encoding="utf-8").read()
        after_text = open(args.after, "r", encoding="utf-8").read()

    if args.money:
        before = parse_money_tsv(before_text)
        after = parse_money_tsv(after_text)
        severe, warn, notes = diff_money(before, after)
        title = "money rules (rule + path)"
    else:
        before = parse_locale_tsv(before_text)
        after = parse_locale_tsv(after_text)
        severe, warn, notes = diff_locale(before, after)
        title = "locale resources"

    print(f"# audit-diff — {title}")
    print(f"# before: {len(before)} entries, after: {len(after)} entries")
    print()
    print_section(title, severe, warn, notes)
    if severe:
        print(f"VERDICT: {len(severe)} severe finding(s) — blocks the merge")
        return 1
    print("VERDICT: no severe findings")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
