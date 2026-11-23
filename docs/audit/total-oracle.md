# Top-bar total oracle

Independent recomputation of the top-bar balance, to answer "is the displayed number
correct" rather than "did it change". Nothing here is read back from the app; every figure
comes from `wallet.db` plus a rate snapshot.

```sh
python3 tools/verify-total.py \
  --db docs/audit/sample/sample-anonymized.db \
  --primary CNY \
  --rates docs/audit/sample/fx-rates.json \
  --ui 7799.47
```

Exit codes: `0` verified, `1` mismatch, `2` unverifiable (missing rate or amount), `3`
usage/input error. `--fx-prefs <settings.preferences_pb>` reads the rates straight out of
the app's DataStore instead of a JSON file.

## Verified sample

Device capture `cold-4.png`, top bar reading **¥7,799.47**, primary currency **CNY**.

| Item | Value |
|---|---|
| Source db | pulled from `com.shettydev.cardfolio` `databases/wallet.db` (+ its `-wal`) on 2026-11-24 |
| Committed fixture | `docs/audit/sample/sample-anonymized.db` — same ids, currencies, amounts and flags; account names, profile name and connection URL replaced |
| Rates | `docs/audit/sample/fx-rates.json`, copied verbatim from the device DataStore key `fx_rates_per_eur` |
| Rate convention | units of currency per one EUR (the app's own format) |
| Rate snapshot | ECB daily, cached on device; CNY 7.2905, HKD 8.5772, USD 1.0939 |
| Cards included | 11 (`visible=1 AND showBalance=1 AND includeInTotal=1`) |
| Accounts counted | 25, deduplicated by (source, connectionId, accountId) |
| Bindings | 28 total; 25 belong to included cards, 3 sit on an excluded card |
| Excluded by local/remote precedence | 1 manual account (上海交通卡, CNY) bound to a card with `showBalance=0`, plus its card's 2 siblings |

### Recomputation

| Currency | Summed first | Converted once | Rate used |
|---|---|---|---|
| CNY | 5,209.01 CNY | 5,209.01 CNY | identity |
| HKD | 2,577.11 HKD | 2,190.51 CNY | 7.2905 / 8.5772 |
| USD | 60.01 USD | 399.95 CNY | 7.2905 / 1.0939 |
| **Total** | | **7,799.47 CNY** | |

**Matches the UI exactly, to the cent.** The top bar is correct for this snapshot: the app
sums per source currency first and converts each currency total exactly once, as the
architecture doc requires.

## What this sample does *not* prove

The user's requirement is that the total be converted once per currency "to avoid precision
loss from repeated conversion". On this data set the alternatives happen to agree, so this
sample cannot be used as evidence for that requirement on its own:

| Order | Result | Difference |
|---|---|---|
| Correct: sum per currency, convert each total once | 7,799.47 CNY | — |
| A: per-account → card display currency → CNY | 7,799.47 CNY | 0.00 |
| B: per-account → CNY, skipping the per-currency sum | 7,799.47 CNY | 0.00 |

Why A agrees: the 3 mixed-currency cards display HKD, and every one of their accounts is
already in CNY, HKD or USD. Converting CNY→HKD→CNY is the identity; for HKD the factor is
literally 1; for USD the two factors differ only around the 50th significant digit, and
the app converts with `MathContext.DECIMAL128` and rounds once per conversion, so the
result lands on the same minor unit.

Why B agrees: only 3 currency rows exist, and their amounts are large enough that a single
extra rounding step per account cannot accumulate. Drift needs many small accounts.

**A synthetic case shows the loss is real.** 40 USD accounts of 1.01 each on one CNY card,
committed as `docs/audit/sample/drift-40-usd.db`:

```sh
python3 tools/verify-total.py --db docs/audit/sample/drift-40-usd.db \
  --primary CNY --rates docs/audit/sample/drift-40-usd-rates.json --ui 269.25
```

```
correct (sum first):      269.25 CNY
per-account conversion:   269.20 CNY   -> 0.05 CNY lost to 40 separate roundings
```

So the correct order is not merely stylistic; it is the only one that is stable as account
count grows. `verify-total.py` prints both alternatives on every run, so a future sample
with a genuinely mixed card can demonstrate the gap directly.

## Reproducing

```sh
# 1. pull the database with its WAL so unflushed rows are included
adb shell "run-as com.shettydev.cardfolio cat databases/wallet.db" > wallet.db
adb shell "run-as com.shettydev.cardfolio cat databases/wallet.db-wal" > wallet.db-wal

# 2. pull the rate snapshot
adb shell "run-as com.shettydev.cardfolio cat files/datastore/settings.preferences_pb" > settings.preferences_pb
python3 tools/verify-total.py --db wallet.db --primary CNY \
  --fx-prefs settings.preferences_pb --ui <number on screen>

# or, offline, with the committed fixture and rate file
python3 tools/verify-total.py --db docs/audit/sample/sample-anonymized.db \
  --primary CNY --rates docs/audit/sample/fx-rates.json --ui 7799.47
```

`wallet.db`, its sidecars and `settings.preferences_pb` are gitignored: they contain real
account names and balances. Only the anonymized fixture is committed, and it reproduces the
same total.

## Rules reproduced from the app

Taken from `WalletData.kt` + `CardBalanceAggregation.kt`, not from the docs alone:

- cards: `profile_entries.visible = 1 AND showBalance = 1 AND includeInTotal = 1`
- a remote binding counts only when its connection is the profile's selected connection
- a card with remote bindings ignores its local `account_bindings` row (remote wins)
- accounts deduplicated by `(source, connectionId, accountId)` across all included cards
- archived accounts excluded; archived is never truthy for remote accounts
- a null amount makes the total unverifiable — the tool exits 2 rather than substituting 0
- sums per source currency first, then one conversion per currency, half-even once

## Known limits

- The tool does not evaluate "as of" instantly: `now` is treated as "after every stored
  event", matching the top bar's current-balance semantics.
- Only the selected remote connection is read, exactly like the app. Bindings on other
  connections are ignored, and the tool says nothing about them.
- Card-level `displayCurrency` matters only for alternative A; the correct total ignores it.
- Rate freshness is whatever snapshot you pass. A stale snapshot will disagree with a fresh
  UI reading, and that is a rate-staleness question, not an arithmetic one.
