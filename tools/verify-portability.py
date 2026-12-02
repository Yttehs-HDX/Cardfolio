#!/usr/bin/env python3
"""Fail when a source set uses APIs that do not exist on every build target.

The rule table is the single place where "not portable" is defined. Add a rule
here instead of fixing one call site at a time, and run this from CI so the
mistake cannot come back on another machine.
"""

from __future__ import annotations

import argparse
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / "app" / "src"

# Imports that only exist on Android/JVM and must therefore never appear in
# commonMain (which is compiled for Kotlin/Native as well).
COMMON_IMPORT_RULES = [
    ("android.*", re.compile(r"^\s*import\s+android\.")),
    ("androidx.sqlite.db.*", re.compile(r"^\s*import\s+androidx\.sqlite\.db\.")),
    ("java/javax.*", re.compile(r"^\s*import\s+(java|javax)\.")),
    ("kotlin.jvm.*", re.compile(r"^\s*import\s+kotlin\.jvm\.")),
]

# API calls that are JVM-only even though they need no import.
COMMON_API_RULES = [
    ("Dispatchers.IO", re.compile(r"\bDispatchers\.IO\b")),
    ("System.currentTimeMillis/nanoTime", re.compile(r"\bSystem\.(currentTimeMillis|nanoTime)\b")),
    ("Math.*", re.compile(r"(?<![\w.])Math\.")),
    ("synchronized", re.compile(r"(?<![\w.])synchronized\s*\(")),
    ("Map.putIfAbsent", re.compile(r"\.putIfAbsent\s*\(")),
    ("sortedMapOf/toSortedMap/toSortedSet", re.compile(r"\b(sortedMapOf|toSortedMap|toSortedSet)\b")),
    ("Any.javaClass", re.compile(r"\.javaClass\b")),
    ("SupportSQLiteDatabase", re.compile(r"\bSupportSQLiteDatabase\b")),
]

# Mistakes that only make sense on the native side. The Kotlin/Native compiler
# catches most of them, but the scan keeps them out of review before a build
# runs on a machine that has Xcode.
IOS_RULES = [
    ("Groovy-style lambda parameter ($0)", re.compile(r"\$[0-9]")),
    ("platform.CommonCrypto package", re.compile(r"\bplatform\.CommonCrypto\b")),
    ("okio.ForwardingSink/ForwardingSource", re.compile(r"\bokio\.(ForwardingSink|ForwardingSource)\b")),
    ("androidx.compose.ui.platform.LocalView", re.compile(r"\bandroidx\.compose\.ui\.platform\.LocalView\b")),
    ("platform.ComposeUIViewController package", re.compile(r"\bplatform\.ComposeUIViewController\b")),
]

# Android must not reach for Apple platform libraries.
ANDROID_RULES = [
    ("platform.Foundation/UIKit/CoreGraphics/CoreCrypto/zlib", re.compile(r"^\s*import\s+platform\.(Foundation|UIKit|CoreGraphics|CoreCrypto|zlib)\.")),
]


def scan_file(path: pathlib.Path, rules) -> list[tuple[int, str, str]]:
    findings: list[tuple[int, str, str]] = []
    for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), start=1):
        if line.lstrip().startswith("//"):
            continue
        for name, pattern in rules:
            if pattern.search(line):
                findings.append((number, name, line.strip()))
    return findings


def scan_source_set(name: str, rules) -> list[str]:
    failures: list[str] = []
    root = SRC / name
    if not root.is_dir():
        return failures
    for path in sorted(root.rglob("*.kt")):
        for number, rule, line in scan_file(path, rules):
            failures.append(f"{path.relative_to(ROOT)}:{number}: {rule}: {line[:120]}")
    return failures


def scan() -> list[str]:
    failures = []
    failures += scan_source_set("commonMain", COMMON_IMPORT_RULES + COMMON_API_RULES)
    failures += scan_source_set("iosMain", IOS_RULES)
    failures += scan_source_set("androidMain", ANDROID_RULES)
    return failures


def self_test() -> None:
    samples = {
        "commonMain": [
            ("import java.util.Date", True),
            ("import android.content.Context", True),
            ("import androidx.sqlite.db.SupportSQLiteDatabase", True),
            ("val x = thing.javaClass.simpleName", True),
            ("val m = sortedMapOf<String, Int>()", True),
            ("val t = System.currentTimeMillis()", True),
            ("val d = Dispatchers.IO", True),
            ("val d = kotlinx.datetime.Clock.System.now()", False),
            ("val d = kotlin.time.Clock.System.now()", False),
            ("val m = entries.sortedBy { it.key }.associate { it.key to it.value }", False),
            ("synchronized(lock) { }", True),
            ("import kotlinx.coroutines.Dispatchers", False),
        ],
        "iosMain": [
            ("list.firstOrNull { ($0 as? UIView) != null }", True),
            ("import platform.CommonCrypto.CC_SHA256", True),
            ("import okio.ForwardingSink", True),
            ("import androidx.compose.ui.platform.LocalView", True),
            ("import platform.ComposeUIViewController.ComposeUIViewController", True),
            ("list.firstOrNull { (it as? UIView) != null }", False),
        ],
        "androidMain": [
            ("import platform.Foundation.NSTimeZone", True),
            ("import androidx.compose.ui.platform.LocalView", False),
        ],
    }
    rule_sets = {
        "commonMain": COMMON_IMPORT_RULES + COMMON_API_RULES,
        "iosMain": IOS_RULES,
        "androidMain": ANDROID_RULES,
    }
    for source_set, cases in samples.items():
        for line, should_flag in cases:
            flagged = any(pattern.search(line) for _, pattern in rule_sets[source_set])
            if flagged != should_flag:
                raise SystemExit(f"self-test failed for {source_set}: {line!r} flagged={flagged}")
    print("self-test passed: portability rules detect seeded violations")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0

    failures = scan()
    if failures:
        print("Non-portable APIs found:", file=sys.stderr)
        for failure in failures:
            print(f"  {failure}", file=sys.stderr)
        print(
            "\nFix the shared source set, not the individual call site: use a common "
            "Kotlin API, an expect/actual declaration, or a multiplatform library.",
            file=sys.stderr,
        )
        return 1
    print(f"Portability check passed ({sum(1 for _ in SRC.rglob('*.kt'))} Kotlin files).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
