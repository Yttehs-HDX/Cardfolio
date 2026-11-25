# Card balance: same-instant reconciliation evidence

Reproduction record for the reported "card face balance fetch anomaly". Device: `9a0b93c5`
(OnePlus PJF110), package `com.shettydev.cardfolio`, debug build from `assembleDebug` at
`5bf1fe7`. Nothing here is read back from the app except the screen text being compared.

## Method

Pull the database and the settings DataStore at the same moment as the screenshot, then ask
`tools/verify-total.py` to recompute the number from the database alone.

```sh
A=adb; D=9a0b93c5
W=$(mktemp -d)
for f in wallet.db wallet.db-wal wallet.db-shm; do
  $A -s $D exec-out run-as com.shettydev.cardfolio \
    cat /data/data/com.shettydev.cardfolio/databases/$f > $W/$f
done
$A -s $D exec-out run-as com.shettydev.cardfolio \
  cat /data/data/com.shettydev.cardfolio/files/datastore/settings.preferences_pb > $W/prefs.pb
```

## Result: top-bar total matches exactly

Screen `¥22,892.90` (uiautomator dump of the top bar), verified against the same pull:

```
$ python3 tools/verify-total.py --db $W/wallet.db --fx-prefs $W/prefs.pb \
    --primary CNY --ui 22892.90
  CNY       11,308.49 CNY  ->      11,308.49 CNY
  HKD        2,578.11 HKD  ->       2,191.05 CNY
  USD        1,409.46 USD  ->       9,393.36 CNY

RESULT (correct, one conversion per currency row): 22,892.90 CNY
ui:       22,892.90 CNY
computed: 22,892.90 CNY
diff:     0.00 CNY
VERDICT: matches — the top bar is correct for this snapshot
```

## Result: every visible card face matches

Each card, recomputed from the same pull with `--card <entryId>`:

| card | face on screen | verify-total |
| --- | --- | --- |
| 万事达哔哩哔哩2233联名借记卡 | ¥156.99 | 156.99 CNY |
| 万事达人民币IC借记卡 | ¥4,448.33 | 4,448.33 CNY |
| 寰宇人生借记卡 | ¥1,000.90 | 1,000.90 CNY |
| 中信菁英卡 | ¥856.06 | 856.06 CNY |
| 魔兽世界联名万事网联借记卡 | ¥0.00 | 0.00 CNY |
| 滙豐萬事達卡扣賬卡 | HK$1,301.92 | 1,301.92 HKD |
| 滙豐One自動櫃員機卡 | HK$11,359.70 | 11,359.70 HKD |
| StockBack x ZA Card | HK$1,975.06 | 1,975.06 HKD |
| 乐业卡 | ¥49.40 | 49.40 CNY |
| 螞蟻銀行（香港） | HK$296.54 | 296.54 HKD |
| 支付宝 | ¥3,826.44 | 3,826.44 CNY |
| 微信支付 | ¥0.00 | 0.00 CNY |
| 上海交通卡•东方Project (local ledger) | ¥970.00 | 970.00 CNY |

Four cards are configured with `showBalance = 0` (万事达标准信用卡, Suica, T-money, 丰收借记卡,
银联储蓄卡 is `visible = 1` but unbound) and correctly render no amount.

## The 1,000.88 vs 1,000.90 gap is upstream data churn, not a rounding difference

Two pulls of the same row: `remote_accounts` where `accountId = ae9158eb-…` (兴业银行 - 天天宝).

| pull | `value` | remote `updatedAt` |
| --- | --- | --- |
| 23:09 | `1000.88` | `2026-11-25T16:08:41.191271382Z` |
| 00:22 | `1000.9` | `2026-11-25T16:18:29.924748128Z` |

`verify-total --card 1a7f6703-…` on the later pull returns `1,000.90 CNY`, matching the screen.
The 0.02 came from the upstream valuation being re-fetched between the two pulls, so the display
path is not involved.

## Mechanisms ruled out on this data

- **Currency mismatch swallowed into "unavailable"** (`ManualBalanceProvider.balance` catching a
  `BalanceCalculator` throw). The only local account, its 3 snapshots and its 2 transactions are
  all `CNY`; `validateCurrency` has nothing to reject.
- **`WealthfolioBalanceProvider.observe` returning `emptyFlow()` when the selection row is
  missing.** The profile row, the selected connection and 34 bindings are all present and
  consistent; no binding lacks its `remote_accounts` row.

## The anomaly: permanent Loading when the remote source never emits

Steady state was correct, so the anomaly had to be a state the app cannot leave. It is.

`WealthfolioBalanceProvider.observe` returned `emptyFlow()` when the profile had no
`remote_selection` row. `WalletViewModel.rawBalances` builds the card balances with
`combine(remoteBalanceProvider.observe, localBalanceProvider.observe, bindingRefs)`, and `combine`
waits for every source before its first emission. With the remote source silent, `balanceState`
never leaves its `Loading` seed.

### Reproduction, before the fix

Back up the data, delete only `remote_selection`, push the database back, cold start:

```sh
adb shell am force-stop com.shettydev.cardfolio
# pull wallet.db, delete from remote_selection, push it back (bindings untouched)
adb shell am start -n com.shettydev.cardfolio/.MainActivity
```

Observed on `9a0b93c5`, unchanged across 6 samples over 50 s:

```
text="加载中…" text="加载中…" text="加载中…" text="Wallet" text="余额已隐藏" text="Grid"
```

Three visible card faces stuck on 加载中…, the top bar stuck on 余额已隐藏, and no error in logcat.
The local-only card (上海交通卡•东方Project, `account_bindings` intact) stayed on 加载中… too,
because the whole `combine` blocks, not just the remote cards. A second, purely natural trigger,
a `WEALTHFOLIO` profile with no `remote_connections` row at all, produced the same output.

### Reproduction, after the fix

Same mutated database, fixed build:

```
text="Wallet" text="¥970.00" text="Grid"
```

Cards render, and the top bar shows ¥970.00, exactly the one card whose local binding survives.
With no connection row at all, the same `¥970.00`. Cards whose remote binding went with the
connection read 关联账户 0 个 and show no amount, never a false zero.

Root cause: `app/src/main/java/com/shettydev/cardfolio/wealthfolio/WealthfolioBalanceProvider.kt`,
`observe`, the `if (connection == null) emptyFlow()` branch (introduced by `bbf39e2`).

### Residual risk accepted by this change

`RemoteDao.observeBindings` inner-joins `remote_selection` (`RemoteData.kt:62`), so with no
selection row the binding list is empty and those cards read as unbound. During the single Room
invalidation that rebuilds the selection row, a card bound only to remote accounts can flash
"no balance" / unbound for one frame. There is no error state, and the next emission heals it.
Persistent absence is unreachable through the UI: `deleteConnection` reselects a surviving
connection inside the same transaction (`RemoteRepository.kt:269-272`), the selection migration
backfills from `remote_connections` (`WalletData.kt:201`), and restore copies the row verbatim.
