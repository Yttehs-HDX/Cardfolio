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

## Modes

| Mode | Purpose |
|---|---|
| `--primary CODE` | recompute the top-bar total |
| `--card ENTRY_ID` | recompute one card face, in that card's own currency |

## Single-card verification

The card mode mirrors `aggregateCardBalance` + `cardCurrency`: a card's currency is its
explicit `displayCurrency`, otherwise the dominant bound currency; every source currency is
summed before conversion; and a null amount is never zero — it is named and the amount is
marked as covering only the valued accounts. A card with a missing account exits **2**, so
the number can never be mistaken for a complete balance even when it matches the screen.

Four card faces from the same device capture, all exact:

```sh
python3 tools/verify-total.py --db docs/audit/sample/sample-anonymized.db \
  --card <entryId> --rates docs/audit/sample/fx-rates.json --ui <number on the card>
```

| Card | entryId | Face | Recomputed | Match |
|---|---|---|---|---|
| 招商 | `20ecce18-c3a3-4d89-8a2e-db42ea1e26d6` | ¥2,989.80 | 2,989.80 CNY | exact |
| 兴业 | `1a7f6703-790d-4447-bcb5-236e8a24cc0d` | ¥1,000.86 | 1,000.86 CNY | exact |
| 中行 2233 | `13802168-fd0c-4746-a9ef-7c23118725ac` | ¥216.57 | 216.57 CNY | exact |
| 滙豐 One | `62128610-9819-43f3-a03d-299622f1aa53` | HK$1,458.63 | 1,458.63 HKD | exact |

The other seven included cards recompute as 948.01, 0.00, 49.40, 0.00 and 4.00 CNY and
296.54, 1,292.91 HKD; only the four above were captured on screen.

A partial card was checked by binding an unvalued HKD account to a card: the tool prints
`partial accounts unavailable: <name>`, states that the amount covers only valued accounts,
and exits 2 both with and without `--ui`.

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

## Sample coverage — what this data does and does not exercise

The description "63 remote accounts, all CASH with values" understates the file. The real
composition is:

| Fact | Count | Effect on the verified total |
|---|---|---|
| Remote accounts | 63 | most are irrelevant: only 25 bound accounts count |
| Account types | 44 CASH, 18 SECURITIES, 1 CREDIT_CARD | the SECURITIES and CREDIT_CARD rows are all unbound to included cards |
| Accounts with a null value | 6 (1 CREDIT_CARD, 5 SECURITIES) | none is bound to an included card, so no partial path fires |
| Currencies present | CNY, HKD, USD, EUR, GBP, PHP, SGD | only CNY, HKD, USD contribute |
| Bindings | 28 | 25 on included cards, 3 on `includeInTotal=0` card `da119c29` |
| Manual accounts | 1 (CNY) | bound to `showBalance=0` card `17aedaf2`, excluded |

**Consequence:** this sample verifies the happy path — multiple currencies, per-currency
summing, one conversion each, deduplication, and the include/exclude flags. It does **not**
exercise: a securities account inside the total, a credit-card liability inside the total, a
null amount on an included card, or a manual ledger balance inside the total. Those need a
purpose-built fixture before anyone claims they are covered.

## Known limits

- Card mode ignores `showBalance`/`includeInTotal`: a hidden or excluded card still has a
  face worth verifying, so only the top-bar mode applies those filters.
- The tool does not evaluate "as of" instantly: `now` is treated as "after every stored
  event", matching the top bar's current-balance semantics.
- Only the selected remote connection is read, exactly like the app. Bindings on other
  connections are ignored, and the tool says nothing about them.
- Card-level `displayCurrency` matters only for alternative A; the correct total ignores it.
- Rate freshness is whatever snapshot you pass. A stale snapshot will disagree with a fresh
  UI reading, and that is a rate-staleness question, not an arithmetic one.
