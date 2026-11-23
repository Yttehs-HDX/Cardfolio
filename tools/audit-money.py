#!/usr/bin/env python3
"""Static audit of money invariants in Cardfolio's Kotlin sources.

Run from the repository root:

    python3 tools/audit-money.py                 # scan app/src/main
    python3 tools/audit-money.py --root DIR      # scan another worktree
    python3 tools/audit-money.py --out FILE      # also write the report
    python3 tools/audit-money.py --help

Scope: every *.kt below <root>/app/src/main. Comments and string literals are
masked before matching, so a pattern that only appears in prose or in a message
string is not reported. Snippets in the report always come from the real line.

Four rules, all heuristic by design; each hit is a place a human must read:

  R1 NULL_AS_ZERO        a nullable money amount is replaced by 0 / Money.zero /
                         BigDecimal.ZERO, or a fold over nullable amounts treats
                         a missing value as nothing. HIGH when the evidence is a
                         credit/missing-balance path; MEDIUM otherwise.
  R2 SWALLOWED_ADD       an addition of Money is wrapped in try/catch (or
                         runCatching) that collapses the failure to null, so a
                         currency mismatch becomes indistinguishable from "no
                         value". HIGH when the same file also substitutes zero.
  R3 DOUBLE_CONVERSION   convertMoney output is converted again (directly
                         nested, or through a local variable). HIGH.
  R4 UNLABELED_CONVERSION
                         a function calls convertMoney but never mentions a
                         conversion label ("Converted using exchange rates",
                         balance_converted, converted = true, ...). MEDIUM.

Exit codes are fixed and stable:
  0  no findings
  1  findings, none HIGH
  2  findings, at least one HIGH
  3  usage or path error

The script never edits sources and never needs a network or a JDK.
"""

from __future__ import annotations

import argparse
import os
import re
import sys
from dataclasses import dataclass

SRC_REL = os.path.join("app", "src", "main")

# ---------------------------------------------------------------------------
# masking
# ---------------------------------------------------------------------------


def mask_source(text: str) -> str:
    """Blank out comments and string/char literals, preserving line structure.

    Keeping newlines intact means every index and every line number in the
    masked text still maps to the original file.
    """
    out = []
    i = 0
    n = len(text)
    while i < n:
        ch = text[i]
        two = text[i : i + 2]
        three = text[i : i + 3]
        if ch == "/" and two == "//":
            j = text.find("\n", i)
            j = n if j < 0 else j
            out.append(" " * (j - i))
            i = j
        elif ch == "/" and two == "/*":
            j = text.find("*/", i + 2)
            j = n if j < 0 else j + 2
            out.append("".join(c if c == "\n" else " " for c in text[i:j]))
            i = j
        elif ch == '"' and three == '"""':
            j = text.find('"""', i + 3)
            j = n if j < 0 else j + 3
            out.append('""' + "".join(c if c == "\n" else " " for c in text[i + 2 : j]))
            i = j
        elif ch == '"':
            j = i + 1
            while j < n:
                if text[j] == "\\":
                    j += 2
                    continue
                if text[j] == '"':
                    j += 1
                    break
                j += 1
            out.append('""' + "".join(c if c == "\n" else " " for c in text[i + 1 : j]))
            i = j
        elif ch == "'":
            j = i + 1
            while j < n:
                if text[j] == "\\":
                    j += 2
                    continue
                if text[j] == "'":
                    j += 1
                    break
                j += 1
            out.append(" " * (j - i))
            i = j
        else:
            out.append(ch)
            i += 1
    return "".join(out)


@dataclass
class Source:
    path: str  # repo-relative, POSIX separators
    text: str
    masked: str
    lines: list[str]
    masked_lines: list[str]


def load_sources(root: str) -> list[Source]:
    base = os.path.join(root, SRC_REL)
    if not os.path.isdir(base):
        raise SystemExit(f"audit-money: no such directory: {base}")
    sources = []
    for dirpath, _dirnames, filenames in os.walk(base):
        for name in sorted(filenames):
            if not name.endswith(".kt"):
                continue
            full = os.path.join(dirpath, name)
            with open(full, "r", encoding="utf-8") as handle:
                text = handle.read()
            masked = mask_source(text)
            sources.append(
                Source(
                    path=os.path.relpath(full, root).replace(os.sep, "/"),
                    text=text,
                    masked=masked,
                    lines=text.split("\n"),
                    masked_lines=masked.split("\n"),
                )
            )
    sources.sort(key=lambda s: s.path)
    return sources


# ---------------------------------------------------------------------------
# scopes
# ---------------------------------------------------------------------------

# `fun name(`, and extension receivers `fun Type<Args>.name(`.
FUN_RE = re.compile(
    r"\b(?:fun|suspend\s+fun)\s+(?:<[^>]*>\s*)?"
    r"(?:(?:[A-Za-z_][A-Za-z0-9_.]*(?:<[^>()]*>)?)\s*\.\s*)?"
    r"([A-Za-z_][A-Za-z0-9_]*)\s*\(")


@dataclass
class Scope:
    name: str
    start: int  # 0-based line of the declaration
    end: int  # 0-based, inclusive


def match_paren(src: Source, open_pos: int) -> int:
    """Offset of the `)` matching the `(` at open_pos, or -1."""
    depth = 0
    for pos in range(open_pos, len(src.masked)):
        ch = src.masked[pos]
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return pos
    return -1


TOP_LEVEL_START = re.compile(
    r"^\s*(?:@|internal\b|private\b|public\b|protected\b|override\b|open\b|suspend\b|inline\b|"
    r"fun\b|val\b|var\b|object\b|class\b|data\b|sealed\b|enum\b|interface\b|typealias\b|})"
)


def expression_body_end(src: Source, eq_pos: int) -> int:
    """Offset just past an expression body that starts at `eq_pos`."""
    depth = 0
    pos = eq_pos
    while pos < len(src.masked):
        ch = src.masked[pos]
        if ch in "([{":
            depth += 1
        elif ch in ")]}":
            depth -= 1
            if depth < 0:
                return pos
        elif ch == "\n" and depth == 0:
            rest = src.masked_lines[src.masked.count("\n", 0, pos) + 1].strip()
            if rest == "" or TOP_LEVEL_START.match(rest):
                return pos
        pos += 1
    return len(src.masked)


def scopes_of(src: Source) -> list[Scope]:
    """Function scopes by name and line span, handling block and expression bodies."""
    scopes = []
    for match in FUN_RE.finditer(src.masked):
        line_start = src.masked.rfind("\n", 0, match.start()) + 1
        name = match.group(1)
        params_open = match.end() - 1
        params_close = match_paren(src, params_open)
        if params_close < 0:
            continue
        cursor = params_close + 1
        while cursor < len(src.masked) and src.masked[cursor] in " \t\r\n":
            cursor += 1
        # skip a return type annotation up to `{` or `=`
        body_at = -1
        kind = ""
        depth = 0
        pos = cursor
        while pos < len(src.masked):
            ch = src.masked[pos]
            if ch in "([<":
                depth += 1
            elif ch in ")]>":
                depth -= 1
            elif depth <= 0 and ch == "{":
                body_at, kind = pos, "block"
                break
            elif depth <= 0 and ch == "=" and src.masked[pos : pos + 2] != "==":
                body_at, kind = pos, "expression"
                break
            elif depth <= 0 and ch == "\n":
                break
            pos += 1
        if body_at < 0:
            continue
        if kind == "block":
            _bs, end = brace_body(src, body_at)
        else:
            end = expression_body_end(src, body_at)
        if end < 0:
            continue
        start_line = src.masked.count("\n", 0, line_start)
        end_line = src.masked.count("\n", 0, min(end, len(src.masked) - 1))
        scopes.append(Scope(name, start_line, end_line))
    scopes.sort(key=lambda s: (s.start, s.end))
    return scopes



def enclosing_scope(scopes: list[Scope], line: int) -> Scope | None:
    best = None
    for scope in scopes:
        if scope.start <= line <= scope.end:
            if best is None or (scope.end - scope.start) < (best.end - best.start):
                best = scope
    return best


def scope_text(src: Source, scope: Scope) -> str:
    return "\n".join(src.masked_lines[scope.start : scope.end + 1])


# ---------------------------------------------------------------------------
# findings
# ---------------------------------------------------------------------------

SEVERITY_RANK = {"HIGH": 0, "MEDIUM": 1, "LOW": 2}


@dataclass
class Finding:
    rule: str
    severity: str
    path: str
    line: int  # 1-based
    message: str
    snippet: str
    reason: str | None = None  # set when a reviewed allowlist entry suppresses this hit


MONEY_WORDS = re.compile(
    r"(?i)\b(money|amount|amounts|minor|balance|balances|total|totals|credit|debt|liability|"
    r"valuation|bigdecimal|currency|currencies|price|payment|payout|sum|sums)\b"
)
RECEIVER_NULLABLE = re.compile(r"\w+\s*\?\.\s*\w+\s*\?:\s*(?:0\b|0?\.0+\b|BigDecimal\.ZERO|ZERO\b|Money\.(?:zero|fromMinorUnits)\s*\()")
NULL_ZERO_PATTERNS = [
    (re.compile(r"\?:\s*0\b"), "nullable value replaced by literal 0"),
    (re.compile(r"\?:\s*0?\.0+\b"), "nullable value replaced by literal 0.0"),
    (re.compile(r"\?:\s*BigDecimal\.(?:ZERO|valueOf\s*\(\s*0)\b"), "nullable value replaced by BigDecimal.ZERO"),
    (re.compile(r"\?:\s*Money\.(?:zero|fromMinorUnits\s*\(\s*0)\s*\("), "nullable value replaced by a zero Money"),
    (re.compile(r"\?:\s*ZERO\b"), "nullable value replaced by a ZERO constant"),
    (re.compile(r"getOrElse\s*\{[^}]*\b0\b"), "getOrElse falls back to 0"),
    (re.compile(r"getOrDefault\s*\(\s*0\b"), "getOrDefault(0)"),
    (re.compile(r"getOrElse\s*\{[^}]*BigDecimal\.ZERO"), "getOrElse falls back to BigDecimal.ZERO"),
    (re.compile(r"getOrElse\s*\{[^}]*Money\.zero\s*\("), "getOrElse falls back to a zero Money"),
    (re.compile(r"orZero\s*\("), "orZero() helper"),
    (re.compile(r"orEmpty\s*\(\s*\)\s*\.sum"), "absent collection summed as empty"),
]
FOLD_WITH_NULL = re.compile(r"(?i)\b(?:fold|sumOf|reduce)\s*[\(\{]?")
NULL_ESCAPE = re.compile(r"\?\.(?:let|takeIf|takeUnless|also)|\?:")
CREDIT_CONTEXT_LINE = re.compile(r"(?i)\b(credit|debt|liability|欠款|missing|unavailable|partial)\b")
CREDIT_CONTEXT_SCOPE = re.compile(r"(?i)\b(credit|debt|liability|欠款)\b")

# Money addition: `.plus(...)`, or `total + amount` style accumulation.
MONEY_ADD = re.compile(r"\.plus\s*\(|\b(?:total|sum|subtotal|balance|running)\s*\+\s*[A-Za-z_]")
# A string-concatenation `+` must not be mistaken for arithmetic.
STRING_CONCAT_HINT = re.compile(r'stringResource\s*\(|\+\s*"|"\s*\+')

CONVERT_LABEL = re.compile(
    r"(balance_converted|_converted\b|converted\s*=|convertedSome|"
    r"balance_missing_rate|balance_rate_|balance_original_currency|"
    r"Converted using exchange rates)"
)
CONVERT_ASSIGN = re.compile(r"\b(?:val|var)\s+([A-Za-z_][A-Za-z0-9_]*)\s*(?::[^=\n]+)?=\s*[^=\n]*convertMoney\s*\(")


def brace_body(src: Source, open_pos: int) -> tuple[int, int]:
    """Return (start_offset, end_offset) of the `{...}` block whose `{` is at/after open_pos."""
    start = src.masked.find("{", open_pos)
    if start < 0:
        return -1, -1
    depth = 0
    for pos in range(start, len(src.masked)):
        ch = src.masked[pos]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return start, pos
    return start, len(src.masked)


def collapsed_guards(src: Source) -> list[tuple[int, int, int]]:
    """Regions whose failure is collapsed to null, reported at the `catch`/`runCatching` line.

    Returns (guard_line_index_0based, protected_start_offset, protected_end_offset). The
    protected region is the `try` body or the `runCatching` lambda: the code whose failure is
    swallowed. The `catch` handler body is never treated as the protected region.
    """
    guards = []
    for match in re.finditer(r"\bcatch\s*\(", src.masked):
        line = src.masked.count("\n", 0, match.start())
        _handler_start, handler_end = brace_body(src, match.end())
        if handler_end < 0:
            continue
        handler = src.masked[_handler_start : handler_end + 1]
        if not re.search(r"\bnull\b", handler):
            continue
        try_at = src.masked.rfind("try", 0, match.start())
        if try_at < 0:
            continue
        try_start, try_end = brace_body(src, try_at)
        if try_start < 0 or try_start > match.start():
            continue
        guards.append((line, try_start, try_end))
    for match in re.finditer(r"\brunCatching\s*\{", src.masked):
        line = src.masked.count("\n", 0, match.start())
        start, end = brace_body(src, match.start())
        if start < 0:
            continue
        tail = src.masked[end : end + 80]
        if re.search(r"\.getOrNull\s*\(\s*\)", tail):
            guards.append((line, start, end))
    return guards



def rule_swallowed_add(src: Source, scopes: list[Scope]) -> list[Finding]:
    found = []
    if "Money" not in src.masked:
        return found
    for scope in scopes:
        text = scope_text(src, scope)
        if not MONEY_ADD.search(text):
            continue
        scope_start_offset = len("\n".join(src.masked_lines[: scope.start]))
        scope_end_offset = scope_start_offset + len(text)
        for line, start, end in collapsed_guards(src):
            if not (scope_start_offset <= start <= scope_end_offset):
                continue
            protected = src.masked[start : end + 1]
            if not MONEY_ADD.search(protected):
                continue
            if STRING_CONCAT_HINT.search(protected) and not re.search(r"\.plus\s*\(", protected):
                continue
            zero_near = any(
                re.search(r"\?:\s*(?:0\b|0?\.0+\b|Money\.zero\s*\(|BigDecimal\.ZERO)", line_text)
                for line_text in src.masked_lines[scope.start : scope.end + 1]
            )
            found.append(
                Finding(
                    "R2",
                    "HIGH" if zero_near else "MEDIUM",
                    src.path,
                    line + 1,
                    f"`{scope.name}` sums Money inside a guard that collapses the failure to null"
                    + ("; the same function substitutes a zero elsewhere" if zero_near else "")
                    + " — a currency mismatch and a missing value become indistinguishable",
                    src.lines[line].strip(),
                )
            )
    return found



MONEY_FIELD = re.compile(r"\?\.\s*(amount|amounts|minor|minorUnits|balance|total|value|price|sum)\b")
# A zero of money type can only fill a nullable amount, never a primitive default.
MONEY_TYPED_ZERO = re.compile(r"\?:\s*(?:Money\.(?:zero|fromMinorUnits)\s*\(|BigDecimal\.(?:ZERO|valueOf\s*\(\s*0)\s*\))")


def rule_null_as_zero(src: Source, scopes: list[Scope]) -> list[Finding]:
    found = []
    for index, masked_line in enumerate(src.masked_lines):
        if not masked_line.strip():
            continue
        line_no = index + 1
        money_line = bool(MONEY_WORDS.search(masked_line))
        trigger = None
        for pattern, description in NULL_ZERO_PATTERNS:
            if pattern.search(masked_line):
                trigger = description
                break
        if trigger is not None:
            amount_defaulted = bool(MONEY_FIELD.search(masked_line)) or bool(
                MONEY_TYPED_ZERO.search(masked_line) and not RECEIVER_NULLABLE.search(masked_line)
            )
            scope = enclosing_scope(scopes, index)
            scope_mask = scope_text(src, scope) if scope else ""
            credit_ish = bool(CREDIT_CONTEXT_LINE.search(masked_line)) or bool(
                CREDIT_CONTEXT_SCOPE.search(scope_mask)
            )
            if not amount_defaulted:
                if not money_line:
                    # `x?.flags ?: 0` and friends: no money vocabulary at all.
                    continue
                found.append(
                    Finding(
                        "R1",
                        "LOW",
                        src.path,
                        line_no,
                        f"{trigger}, but the defaulted expression is not an amount field"
                        " — verify the zero defines an empty state rather than hiding a missing value",
                        src.lines[index].strip(),
                    )
                )
                continue
            severity = "HIGH" if credit_ish else "MEDIUM"
            found.append(
                Finding(
                    "R1",
                    severity,
                    src.path,
                    line_no,
                    trigger + (" (credit/missing-balance path)" if credit_ish else ""),
                    src.lines[index].strip(),
                )
            )
            continue
        # fold/sumOf over nullable amounts: a missing entry silently contributes nothing.
        if FOLD_WITH_NULL.search(masked_line) and money_line:
            window = "\n".join(src.masked_lines[index : index + 4])
            if NULL_ESCAPE.search(window):
                found.append(
                    Finding(
                        "R1",
                        "MEDIUM",
                        src.path,
                        line_no,
                        "fold/sumOf skips a nullable amount, so a missing valuation contributes 0"
                        " to the running total; verify the skip is surfaced, not hidden",
                        src.lines[index].strip(),
                    )
                )
    return found



def rule_double_conversion(src: Source, scopes: list[Scope]) -> list[Finding]:
    found = []
    nested = re.compile(r"convertMoney\s*\([^()]*convertMoney\s*\(")
    for index, masked_line in enumerate(src.masked_lines):
        if nested.search(masked_line):
            found.append(
                Finding(
                    "R3",
                    "HIGH",
                    src.path,
                    index + 1,
                    "convertMoney result converted again in one expression",
                    src.lines[index].strip(),
                )
            )
    # local-variable taint inside one scope
    for scope in scopes:
        text = scope_text(src, scope)
        if text.count("convertMoney") < 2:
            continue
        lines = text.split("\n")
        tainted: set[str] = set()
        for offset, masked_line in enumerate(lines):
            assign = CONVERT_ASSIGN.search(masked_line)
            if assign:
                tainted.add(assign.group(1))
                continue
            for name in tainted:
                if re.search(rf"convertMoney\s*\(\s*{re.escape(name)}\b", masked_line):
                    found.append(
                        Finding(
                            "R3",
                            "HIGH",
                            src.path,
                            scope.start + offset + 1,
                            f"`{name}` already holds a converted amount and is converted again",
                            src.lines[scope.start + offset].strip(),
                        )
                    )
    # de-duplicate by (path, line, rule)
    seen = set()
    unique = []
    for item in found:
        key = (item.path, item.line, item.rule)
        if key in seen:
            continue
        seen.add(key)
        unique.append(item)
    return unique


def rule_unlabeled_conversion(src: Source, scopes: list[Scope]) -> list[Finding]:
    found = []
    for scope in scopes:
        text = scope_text(src, scope)
        if "convertMoney" not in text:
            continue
        if CONVERT_LABEL.search(text):
            continue
        for offset, masked_line in enumerate(text.split("\n")):
            if "convertMoney" in masked_line:
                found.append(
                    Finding(
                        "R4",
                        "MEDIUM",
                        src.path,
                        scope.start + offset + 1,
                        f"`{scope.name}` converts money but renders no conversion disclosure",
                        src.lines[scope.start + offset].strip(),
                    )
                )
                break
    # convertMoney outside any function scope (top-level expression): report once per file.
    if not scopes and "convertMoney" in src.masked:
        for index, masked_line in enumerate(src.masked_lines):
            if "convertMoney" in masked_line:
                found.append(
                    Finding(
                        "R4",
                        "LOW",
                        src.path,
                        index + 1,
                        "convertMoney at file scope; no enclosing function to audit",
                        src.lines[index].strip(),
                    )
                )
                break
    return found



# ---------------------------------------------------------------------------
# R5 — the partial-amount signal must reach the renderer
# ---------------------------------------------------------------------------

# A "partial-signal field" is a data field whose name says an amount leaves accounts out.
# Names are matched by meaning, not by any specific UI token: the rule must keep working if
# the marker string or the field is renamed.
PARTIAL_FIELD_NAME = re.compile(r"(?i)^(missing|partial|incomplete|omitted|excluded)\w*$")
AMOUNT_FIELD_NAME = re.compile(r"(?i)^(amount|balance|total|value)\w*$")
DATA_CLASS = re.compile(r"\bdata\s+class\s+([A-Za-z_][A-Za-z0-9_]*)")
FIELD_DECL = re.compile(r"\b(?:val|var)\s+([A-Za-z_][A-Za-z0-9_]*)\s*:\s*([^,)\n]+)")
# A formatting call that turns an amount into the string a user reads.
AMOUNT_RENDER = re.compile(
    r"\b(amount|balance|total|value)\b\s*(?:!!)?\s*(?:\.|\?)?\s*(?:format|toString|text|display|amountDisplay)\s*\("
)
# A property accessor on the balance type: `val CardBalance.isPartial get() = ...`
PROPERTY_ACCESSOR = re.compile(
    r"\bval\s+([A-Za-z_][A-Za-z0-9_.]*(?:<[^>]*>)?)\s*\.\s*([A-Za-z_][A-Za-z0-9_]*)"
)


def field_names_of(body: str) -> tuple[list[str], list[str]]:
    amount_fields, partial_fields = [], []
    for field in FIELD_DECL.finditer(body):
        field_name, field_type = field.group(1), field.group(2).strip()
        if "?" in field_type and AMOUNT_FIELD_NAME.match(field_name):
            amount_fields.append(field_name)
        if PARTIAL_FIELD_NAME.match(field_name):
            partial_fields.append(field_name)
    return amount_fields, partial_fields


def balance_types(sources: list[Source]) -> dict[str, dict[str, list[str]]]:
    """Types carrying a nullable amount, plus their partial-signal fields.

    Also discovers partial-signal *properties* (e.g. `isPartial`) so a renderer that reads the
    derived predicate counts as reading the signal. Fields take precedence; a property is only
    registered when some type already has a partial field, keeping the rule data-driven.
    """
    found: dict[str, dict[str, list[str]]] = {}
    for src in sources:
        for match in DATA_CLASS.finditer(src.masked):
            name = match.group(1)
            paren = src.masked.find("(", match.end())
            if paren < 0:
                continue
            close = match_paren(src, paren)
            if close < 0:
                continue
            amount_fields, partial_fields = field_names_of(src.masked[paren : close + 1])
            if amount_fields and partial_fields:
                found[name] = {"partial": partial_fields, "amount": amount_fields, "predicates": []}
    # Derived predicates: `val CardBalance.isPartial get() = ...missingAccounts.isNotEmpty()`
    for src in sources:
        for match in PROPERTY_ACCESSOR.finditer(src.masked):
            owner, prop = match.group(1), match.group(2)
            base = owner.split(".")[-1].split("<")[0]
            if base not in found:
                continue
            line_end = src.masked.find("\n", match.end())
            body_end = line_end if line_end > 0 else len(src.masked)
            # grab the rest of the expression body (same or following lines up to a blank line)
            window_end = min(len(src.masked), body_end + 400)
            body = src.masked[match.end() : window_end]
            if any(re.search(rf"\b{re.escape(f)}\b", body) for f in found[base]["partial"]):
                found[base].setdefault("predicates", []).append(prop)
    return found


def signal_names(fields: dict) -> list[str]:
    return list(fields["partial"]) + list(fields.get("predicates", []))


def rule_partial_signal_reaches_renderer(sources: list[Source]) -> list[Finding]:
    """R5: a type can hold a non-null amount while omitting accounts, and the renderer ignores it.

    Provable claim, and the only one made here: for every extension renderer `Type.renderer()`
    that formats the amount, the function body must read a partial-signal field or a derived
    predicate that reads one. Whether every downstream pixel path shows the marker is a
    cross-composition question this static pass does not answer; the inventory below lists each
    consumer so that part can be reviewed.
    """
    found: list[Finding] = []
    types = balance_types(sources)
    if not types:
        return found
    for src in sources:
        for type_name, fields in types.items():
            if f"{type_name}." not in src.masked:
                continue
            for scope in scopes_of(src):
                text = scope_text(src, scope)
                if not re.search(rf"\bfun\s+(?:[A-Za-z_][A-Za-z0-9_.]*(?:<[^>]*>)?\s*\.\s*)?{re.escape(type_name)}\s*\.", text):
                    continue
                if not AMOUNT_RENDER.search(text):
                    continue
                if any(re.search(rf"\b{re.escape(name)}\b", text) for name in signal_names(fields)):
                    continue
                line = None
                for offset, masked_line in enumerate(text.split("\n")):
                    if AMOUNT_RENDER.search(masked_line):
                        line = scope.start + offset + 1
                        break
                found.append(
                    Finding(
                        "R5",
                        "HIGH",
                        src.path,
                        line or (scope.start + 1),
                        f"`{type_name}` can hold a non-null amount with "
                        f"{'/'.join(fields['partial'])} set, but `{scope.name}` renders the amount "
                        f"without reading any partial signal — the user sees a complete-looking number",
                        src.lines[(line or (scope.start + 1)) - 1].strip(),
                    )
                )
    return found


def inventory_partial_consumers(sources: list[Source]) -> list[str]:
    """Every balance type and each consumer, with whether it reads the partial signal.

    A consumer that only delegates to the type's own renderer (`balance.amountDisplay()`)
    is reported as delegating rather than as ignoring the signal: the signal reaches the user
    through the renderer, which is checked separately by R5.
    """
    types = balance_types(sources)
    if not types:
        return ["  (no data class carries both a nullable amount and a partial-signal field)"]
    lines: list[str] = []
    for type_name, fields in sorted(types.items()):
        names = signal_names(fields)
        lines.append(f"  {type_name}: signal {names}, amount {fields['amount']}")
        # Renderers defined on the type itself: a call to one of these carries the signal.
        delegates = {
            scope.name
            for src in sources
            for scope in scopes_of(src)
            if re.search(
                rf"\bfun\s+(?:[A-Za-z_][A-Za-z0-9_.]*(?:<[^>]*>)?\s*\.\s*)?"
                rf"{re.escape(type_name)}\s*\.\s*{re.escape(scope.name)}\s*\(",
                scope_text(src, scope),
            )
        }
        delegates |= {
            m.group(2) for src in sources for m in PROPERTY_ACCESSOR.finditer(src.masked)
            if m.group(1).split(".")[-1].split("<")[0] == type_name
        }
        for src in sources:
            if type_name not in src.masked:
                continue
            for scope in scopes_of(src):
                text = scope_text(src, scope)
                if not re.search(rf"\b{re.escape(type_name)}\b", text):
                    continue
                reads = [n for n in names if re.search(rf"\b{re.escape(n)}\b", text)]
                called = sorted(
                    d for d in delegates
                    if d != scope.name and re.search(rf"\.{re.escape(d)}\s*\(", text)
                )
                if reads:
                    status = "reads " + "/".join(reads)
                elif called:
                    status = "delegates to " + "/".join(called) + "() (signal handled there)"
                else:
                    status = "does NOT read the signal"
                if AMOUNT_RENDER.search(text):
                    status += "  [renders an amount]"
                lines.append(f"    {src.path}:{scope.start + 1} {scope.name} — {status}")
    return lines

# ---------------------------------------------------------------------------
# report
# ---------------------------------------------------------------------------


# ---------------------------------------------------------------------------
# reviewed allowlist
# ---------------------------------------------------------------------------

DEFAULT_ALLOWLIST = os.path.join("tools", "audit-money-allowlist.txt")


@dataclass
class AllowEntry:
    rule: str
    path: str
    snippet_sha: str  # first 16 hex chars of sha256(normalized snippet)
    reason: str

    def matches(self, finding: Finding) -> bool:
        return (
            finding.rule == self.rule
            and finding.path == self.path
            and snippet_fingerprint(finding.snippet) == self.snippet_sha
        )


def normalize_snippet(snippet: str) -> str:
    return " ".join(snippet.split())


def snippet_fingerprint(snippet: str) -> str:
    import hashlib

    return hashlib.sha256(normalize_snippet(snippet).encode("utf-8")).hexdigest()[:16]


def load_allowlist(path: str) -> tuple[list[AllowEntry], list[str]]:
    """Read `rule<TAB>path<TAB>snippet_sha<TAB>reason` lines. Returns (entries, problems)."""
    entries: list[AllowEntry] = []
    problems: list[str] = []
    if not os.path.isfile(path):
        return entries, problems
    with open(path, "r", encoding="utf-8") as handle:
        for number, raw in enumerate(handle, start=1):
            line = raw.rstrip("\n")
            if not line.strip() or line.lstrip().startswith("#"):
                continue
            parts = line.split("\t")
            if len(parts) < 4:
                problems.append(f"{path}:{number}: expected 4 tab-separated fields, got {len(parts)}")
                continue
            rule, rel, sha, reason = parts[0].strip(), parts[1].strip(), parts[2].strip(), parts[3].strip()
            if rule not in ("R1", "R2", "R3", "R4"):
                problems.append(f"{path}:{number}: unknown rule {rule!r}")
                continue
            if len(sha) != 16 or any(c not in "0123456789abcdef" for c in sha):
                problems.append(f"{path}:{number}: snippet fingerprint must be 16 hex chars")
                continue
            if not reason:
                problems.append(f"{path}:{number}: allowlist entry needs a reason")
                continue
            entries.append(AllowEntry(rule, rel, sha, reason))
    return entries, problems


def apply_allowlist(findings: list[Finding], entries: list[AllowEntry]) -> list[Finding]:
    """Mark reviewed findings. Suppressed hits stay in the report, but never gate the exit code."""
    if not entries:
        return findings
    for finding in findings:
        for entry in entries:
            if entry.matches(finding):
                finding.reason = entry.reason
                break
    return findings


def run(root: str, allowlist_path: str | None = None) -> list[Finding]:
    sources = load_sources(root)
    findings: list[Finding] = []
    for src in sources:
        scopes = scopes_of(src)
        findings.extend(rule_null_as_zero(src, scopes))
        findings.extend(rule_swallowed_add(src, scopes))
        findings.extend(rule_double_conversion(src, scopes))
        findings.extend(rule_unlabeled_conversion(src, scopes))
    findings.extend(rule_partial_signal_reaches_renderer(sources))
    seen = set()
    unique = []
    for item in findings:
        key = (item.rule, item.path, item.line, item.message)
        if key in seen:
            continue
        seen.add(key)
        unique.append(item)
    unique.sort(key=lambda f: (f.rule, SEVERITY_RANK[f.severity], f.path, f.line))
    path = allowlist_path if allowlist_path is not None else os.path.join(root, DEFAULT_ALLOWLIST)
    entries, problems = load_allowlist(path)
    for problem in problems:
        print(f"audit-money: allowlist: {problem}", file=sys.stderr)
    return apply_allowlist(unique, entries), sources


def render(root: str, findings: list[Finding], sources: list[Source]) -> str:
    active = [item for item in findings if item.reason is None]
    reviewed = [item for item in findings if item.reason is not None]
    counts = {"HIGH": 0, "MEDIUM": 0, "LOW": 0}
    for item in active:
        counts[item.severity] += 1
    out = []
    out.append(f"# audit-money — {SRC_REL}")
    out.append(f"# root: {os.path.abspath(root)}")
    out.append(
        f"# gating findings: {len(active)} "
        f"(HIGH {counts['HIGH']}, MEDIUM {counts['MEDIUM']}, LOW {counts['LOW']})"
    )
    out.append(f"# reviewed/allowlisted: {len(reviewed)} (below, do not gate)")
    out.append("# exit: 0 none / 1 findings below HIGH / 2 at least one HIGH / 3 usage error")
    out.append("")
    by_rule: dict[str, list[Finding]] = {}
    for item in active:
        by_rule.setdefault(item.rule, []).append(item)
    for rule in ("R1", "R2", "R3", "R4", "R5"):
        group = by_rule.get(rule, [])
        out.append(f"== {rule} ({len(group)} hit{'s' if len(group) != 1 else ''})")
        if not group:
            out.append("  none")
        for item in group:
            out.append(f"  [{item.severity}] {item.path}:{item.line}")
            out.append(f"      {item.message}")
            out.append(f"      | {item.snippet}")
        out.append("")
    out.append("== inventory: balance types and their consumers")
    out.extend(inventory_partial_consumers(sources))
    out.append("")
    out.append(f"== reviewed (allowlisted, {len(reviewed)} hit{'s' if len(reviewed) != 1 else ''})")
    if not reviewed:
        out.append("  none")
    for item in reviewed:
        out.append(f"  [{item.severity}] {item.path}:{item.line} — {item.reason}")
        out.append(f"      | {item.snippet}")
    out.append("")
    return "\n".join(out)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(
        description="Static audit of Cardfolio money invariants (app/src/main).",
        epilog="Exit codes: 0 no findings, 1 findings below HIGH, 2 at least one HIGH, 3 usage/path error.",
    )
    parser.add_argument("--root", default=".", help="repository root (default: current directory)")
    parser.add_argument("--out", default=None, help="also write the report to this file")
    parser.add_argument(
        "--allowlist",
        default=None,
        help=f"reviewed findings to keep out of the gate (default: <root>/{DEFAULT_ALLOWLIST})",
    )
    parser.add_argument(
        "--print-fingerprint",
        action="store_true",
        help="print the snippet fingerprint of every finding, for adding an allowlist entry",
    )
    parser.add_argument(
        "--tsv",
        action="store_true",
        help="machine-readable output: rule, severity, path, line, gate (for audit-diff)",
    )
    args = parser.parse_args(argv)

    if not os.path.isdir(os.path.join(args.root, SRC_REL)):
        print(f"audit-money: not a Cardfolio checkout: {os.path.abspath(args.root)}", file=sys.stderr)
        return 3

    findings, sources = run(args.root, args.allowlist)
    if args.tsv:
        # Stable columns for diffing: the line number is deliberately included so a move is
        # visible, but audit-diff compares on (rule, path) and treats a line change as a move.
        for item in findings:
            gate = "allowlisted" if item.reason is not None else "gating"
            print(f"{item.rule}\t{item.severity}\t{item.path}\t{item.line}\t{gate}")
        gating = [item for item in findings if item.reason is None]
        if any(item.severity == "HIGH" for item in gating):
            return 2
        return 1 if gating else 0
    if args.print_fingerprint:
        for item in findings:
            print(f"{item.rule}\t{item.path}\t{snippet_fingerprint(item.snippet)}\t{item.snippet}", file=sys.stderr)
    report = render(args.root, findings, sources)
    print(report)
    if args.out:
        os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
        with open(args.out, "w", encoding="utf-8") as handle:
            handle.write(report + "\n")
    gating = [item for item in findings if item.reason is None]
    if any(item.severity == "HIGH" for item in gating):
        return 2
    return 1 if gating else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
