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
