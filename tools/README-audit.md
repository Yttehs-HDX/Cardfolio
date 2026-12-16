# Money invariant audit

`tools/audit-money.py` — static scan of `app/src/main` for four money invariants.
No Gradle, no JDK, no network: plain text analysis of Kotlin sources.

```sh
python3 tools/audit-money.py                     # scan this checkout, print report
python3 tools/audit-money.py --out FILE          # also write the report to FILE
python3 tools/audit-money.py --root DIR          # scan another worktree (e.g. a merge result)
python3 tools/audit-money.py --print-fingerprint # fingerprints for allowlisting a hit
```

Exit codes are fixed and are the machine-readable result:

| Code | Meaning |
|---|---|
| 0 | no findings |
| 1 | findings, none HIGH |
| 2 | at least one HIGH finding |
| 3 | usage or path error (not a Cardfolio checkout) |

Comments, string literals and char literals are masked before matching, so prose and
user-facing messages are never reported. Every hit carries `path:line` plus the verbatim
source line.

## Rules

| Rule | What it flags | Default severity |
|---|---|---|
| R1 | a nullable amount defaulted to zero: `?: 0`, `?: Money.zero(...)`, `?: BigDecimal.ZERO`, `getOrElse { 0 }`, `orZero()`, or a `fold`/`sumOf` that skips a nullable amount | MEDIUM, HIGH on a credit/missing-balance path |
| R2 | Money addition inside a `try`/`runCatching` whose failure is collapsed to `null`, so a currency mismatch looks like an absent value | MEDIUM, HIGH if the same function also substitutes zero |
| R3 | the same amount converted twice: nested `convertMoney(...)` or a converted local converted again | HIGH |
| R4 | a function calls `convertMoney` but never emits a conversion disclosure (`balance_converted`, `converted = true`, rate-missing labels) | MEDIUM |
| R5 | a balance type can hold a non-null amount while some accounts are omitted, but the renderer never reads the partial signal — the user sees a complete-looking number | HIGH |

## Reviewed findings (allowlist)

`tools/audit-money-allowlist.txt` holds hits a human has read and judged correct. They are still
printed under `== reviewed`, but they do not gate the exit code. Entries are content-addressed:

```
R1 <TAB> path <TAB> sha256(normalized source line)[:16] <TAB> reason
```

Editing the line changes its fingerprint, so the finding returns to the gate automatically — a
reviewed line cannot silently become the home of a new bug, and line-number drift never
suppresses anything. The rules themselves are never relaxed.

Current reviewed entry: `BalanceCalculator.kt` starting a balance at zero when no snapshot exists
— a ledger definition, not an unknown treated as zero.

R5 is data-driven, not string-driven: it finds balance types whose fields look like
`missing*`/`partial*`/`incomplete*` alongside a nullable amount, then requires the type's own
amount renderer to read one of those fields **or a derived predicate that reads one** (e.g.
`isPartial`). Renaming the marker text or the field keeps the rule working; changing the
predicate to stop reading the field re-raises it. It does **not** follow the value through
Compose recomposition, so the report also prints an inventory of every consumer of the type,
marking each as reading the signal, delegating to a checked renderer, or ignoring it. Read
the inventory when the rule is silent.

**Boundary, stated plainly:** R5 proves "the amount renderer consults the partial signal".
It cannot prove that every downstream pixel path shows a marker — that is a cross-function
composition question. The inventory exists so that part is reviewable rather than assumed.

R1 is deliberately conservative about *what* is defaulted: `x?.flags ?: 0` on a receiver is
not an amount, and is dropped unless money vocabulary appears on the line. `Money.zero(...)`
and `BigDecimal.ZERO` can only fill a nullable money value, so they are always reported.

## Baselines

- `docs/audit/baseline-money.txt` — `polish/details` @ `1f180be`, the pre-change snapshot:
  3 gating findings (1 HIGH, 2 MEDIUM) plus 1 reviewed entry. The HIGH is R5 on
  `CardBalanceDisplay.amountDisplay`, the bug that `feat/bal` has since fixed; it should
  disappear in the merge result, and its persistence would itself be a finding.

Regenerate the snapshot with `--out`; never hand-edit it, or the "same input, same file"
property is lost.
- `docs/audit/baseline-locale.txt` — same commit.

Re-run after a merge and diff the reports:

```sh
python3 tools/audit-money.py --root /path/to/merged/worktree --out /tmp/after-money.txt
diff -u docs/audit/baseline-money.txt /tmp/after-money.txt
```

Compare by `rule + path + line`; a shifted line number is noise, a new `rule + file` pair
is a real regression. Treat any new R1 on a credit/missing path or any new R3 as severe.

# Locale resource audit

`tools/audit-locale.py` — fast command-line twin of `LocalizationResourcesTest`.

```sh
python3 tools/audit-locale.py
python3 tools/audit-locale.py --out FILE
```

Exit codes: 0 clean, 1 findings, 3 usage/path error.

Checks every full locale (`values`, `values-zh`, `values-zh-rTW`, `values-zh-rHK`,
`values-ja`, `values-ko`, `values-es`, `values-fr`, `values-de`) against `values/`:

- identical key sets (one finding per missing/extra key, anchored at its `values/` definition),
- identical format placeholders per key,
- plurals quantities matching the language's morphology, exactly as the unit test asserts:
  `en`/`es`/`fr`/`de` need `one`+`other`; `zh`/`zh-TW`/`zh-HK`/`ja`/`ko` use `other` only.
  Requiring the English plural set everywhere would be wrong for CJK.

Overlays (`values-en-rGB`, `values-en-rAU`) may only override a subset of base keys; an
invented key or a changed placeholder is a finding.

This does not replace `LocalizationResourcesTest`, which additionally covers
`locales_config.xml`, British spellings and CJK leaking into the base folder.

# Top-bar total verifier

`tools/verify-total.py` recomputes the wallet's top-bar total from `wallet.db` and a rate
snapshot, so a number can be checked for *correctness* and not only for change.

```sh
python3 tools/verify-total.py --db wallet.db --primary CNY --fx-prefs settings.preferences_pb --ui 7799.47
python3 tools/verify-total.py --db docs/audit/sample/sample-anonymized.db \
  --primary CNY --rates docs/audit/sample/fx-rates.json --ui 7799.47
```

Exit codes: 0 verified, 1 mismatch, 2 unverifiable (missing rate or amount — never an
approximation), 3 usage/input error. The verifier reads visible cards and applies account
exclusions. Older databases use card flags. Bindings from the selected remote connection
take precedence over local bindings. The verifier skips archived accounts, deduplicates by
source, connection and account, then sums each currency before conversion. It also prints
two alternative orderings to show the effect of rounding.

Worked example and rate provenance: `docs/audit/total-oracle.md`. Raw device dumps
(`wallet.db*`, `settings.preferences_pb`) are gitignored under `docs/audit/sample/`.

## Single card

```sh
python3 tools/verify-total.py --db docs/audit/sample/sample-anonymized.db \
  --card 62128610-9819-43f3-a03d-299622f1aa53 \
  --rates docs/audit/sample/fx-rates.json --ui 1458.63
```

`--card` mirrors `aggregateCardBalance` + `cardCurrency`: the card currency is its explicit
`displayCurrency`, else the dominant bound currency; each source currency is summed and
converted once. A null account is named, not zeroed, and the run exits **2** even when the
shown amount matches — the visible number is right for the valued accounts but is not the
true balance. Card mode includes accounts excluded from the top-bar total.

# Merge-gate diff

`tools/audit-diff.py` compares two trees (or two report files) by `rule + path`, which is how
a merge gets judged mechanically instead of by eye.

```sh
# run both tools on two trees
python3 tools/audit-diff.py --money  --root-before . --root-after /path/to/merged
python3 tools/audit-diff.py --locale --root-before . --root-after /path/to/merged

# or diff reports produced earlier
python3 tools/audit-money.py  --tsv --out /tmp/before-money.txt
python3 tools/audit-diff.py   --money --before /tmp/before-money.txt --after /tmp/after-money.txt
```

Matching ignores line numbers on purpose: a hit that only moved is reported as `moved`, not
as new. A new `rule + path` pair is a regression.

Severity policy, encoded rather than remembered:

| Change | Verdict |
|---|---|
| new R1 HIGH, any new R3, any new R5 | SEVERE |
| new R1/R2 MEDIUM, new R4 | WARNING |
| any new locale finding | SEVERE |
| finding disappeared | informational |

Exit codes: 0 no severe findings, 1 severe findings present, 3 usage/input error.

The money allowlist is always the one next to `audit-diff.py`, not the target tree's: a tree
without the allowlist file would otherwise make every reviewed finding look like a regression.

## Phase-C checks this encodes

- `CardHistory.kt` R1 must disappear (hist switched to intersection semantics).
- `CardBalanceDisplay.kt` R5 must disappear (bal made the renderer read `isPartial`).
- An R5 at a *different* path is the same defect in new code, so it is SEVERE too.
- `balance_partial_amount` must not be identical across all nine locales; the locale tool
  now checks that directly rather than relying on key/placeholder equality.
