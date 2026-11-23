# 第一阶段基线（真机 PJF110 / 9a0b93c5）

- Build: `feat/qa` @ `1f180be38d56dddc166da06bdf24480d4f3441c6`
- APK: `app/build/outputs/apk/debug/app-debug.apk`
  sha256 `e8d1c3e6c39d4264ce19dd072495919d09ad2a825a8e00b933d6b60de7d9c289`
- 安装：`adb install -r`（保留数据，schema 22）
- 设备语言 zh-Hans-CN，布局 Grid；钱包 `Wallet`（WEALTHFOLIO，connection REST 已验证）
- 截图：本目录 `webp/`（原 PNG 已压缩，命名保持 `NN-*.webp`）；`dumps/` 为全卡包 uiautomator 文本转储

## 1. 多币种卡：现在是单一金额（已换算），不是并列

FX 缓存存在（ECB，CNY 7.2905 / HKD 8.5772 / USD 1.0939 per EUR）时：

| 卡 | 绑定账户 | 卡面/详情金额 |
|---|---|---|
| 滙豐One自動櫃員機卡 | CNY 0.37 + HKD 1,022.00 + USD 55.63 | **HK$1,458.63** |
| 滙豐萬事達卡扣賬卡 | 同上三个账户 | HK$1,458.63 |
| StockBack x ZA Card | CNY 0 + HKD 1,258.57 + USD 4.38 | HK$1,258.57 |
| 螞蟻銀行（香港） | CNY 0 + HKD 296.54 + USD 0 | HK$296.54 |

证据：`13-hsbc-one-detail.webp`、`39-nofx-hsbc2.webp`（对照用）、`08-grid-mid.webp`

退化场景 (a) — FX 缓存缺失 + 飞行模式冷启动（把 `files/datastore/settings.preferences_pb`
去掉 `fx_rates_per_eur`/`fx_rates_fetched_at` 两个键后重启）：

- 顶栏总额变成 **「多币种（缺少汇率）」** 而不是数字
- 多币种卡卡面退化成并列币种：`¥0.37 · HK$1,022.00 · US$55.63`、`¥0.00 · HK$1,258.57 · US$4.38`
- 该长串在卡面上**溢出/重叠**：Zj 卡面上出现截断 `¥0.00 · HK$1,258.57 · US$…` 与压在 Visa 标志上的 `US.A`
- 单币种卡不受影响（`¥216.57` / `¥2,989.80` / `¥1,000.86`）

证据：`37-nofx-top.webp`、`38-nofx-hsbc-faces.webp`、`39-nofx-hsbc2.webp`
（FX 白名单键已复原，重启后重新拉到汇率，总额回到 ¥7,799.47）

退化场景 (b) — 已绑定但无值账户：**无法在真机复现**。库内 28 条 `remote_bindings`
全部指向 value 非 NULL 的 CASH 账户；6 条 NULL 账户（支付宝-花呗 CREDIT_CARD、新加坡盈立证券-港股、
星財富-美股、滙豐銀行-港股、眾安銀行-港股、致富證券-港股）**未绑定任何卡片**。不伪造数据。

## 2. 「部分账户不可用」：未复现（符合库事实）

- 网格按 10 屏扫完 15 张已绑卡（`dumps/grid-1..10.txt`），全部卡面文案只有金额或「加载中…」，
  **没有**出现「部分账户不可用」；`grep -l 部分账户不可用 dumps/*.txt` 无命中。
- 逐张打开详情：滙豐One、螞蟻銀行、StockBank/StockBack、支付宝、上海交通卡，均无该文案。
- 结论：不是「文案点名了错的账户」，而是这条文案在本库**根本不该出现**，也确实没出现。
  归因候选（绑定悬空 `wallet_remote_account_missing`、connection=null 全表缺失、本地账户被删）
  在库里均不成立：remote/local binding 均无悬空（见下），connection 行存在且 `syncedAt` 正常。

## 3. 卡背左下角来源标签

| 卡 | 数据源（真实） | 卡背左下角 | 判定 |
|---|---|---|---|
| 滙豐One自動櫃員機卡 | Wealthfolio | `Wealthfolio · 11月24日 00:57` | 一致 |
| 中国银行 2233 | Wealthfolio | `Wealthfolio · 11月24日 01:09` | 一致 |
| 螞蟻銀行（香港） | Wealthfolio | `Wealthfolio · 11月24日 00:25` | 一致 |
| 上海交通卡•东方Project | **本地手动账户** | **`Wealthfolio`** | **不一致（缺陷成立）** |

本地卡背同一块里自相矛盾：标题「不可用」、正文「未绑定远程账户。Manual 账户暂不支持历史余额，
请先绑定 Wealthfolio REST 账户。」，左下角却仍写 `Wealthfolio` —— 未加载/不支持时假装来源。
证据：`17-transit-back.webp`、`30-transit-back-local.webp`、`40-local-curve.webp`

多账户卡的历史区只画了**一个账户**：滙豐One 卡背显示 `1,022.00 HKD`、`-1.6%`、
「每日总估值 · 1年」，即只有 HKD 账户，没有 CNH/USD 折算合计（折算应约 1,458.63 HKD）；
币种 chip 为 `CNY / HKD / USD`，**没有「全部」chip**。证据：`26-hsbc-one-back.webp`

单币种卡背正常：中国银行 2233 → `216.57 CNY`、`-20.8%`。证据：`36-boc-back.webp`

## 4. 顶栏总额基线

| 阶段 | 总额 | 说明 |
|---|---|---|
| 初始基线 | **¥7,799.47** | 交通卡 showBalance=0，不计入 |
| 造数后（当前设备态） | **¥8,769.47** | 交通卡 showBalance=1，+970 CNY |

初值校验（按缓存汇率、按账户去重后 CNY 5,209.01 + HKD 2,577.11 + USD 60.01）
= ¥7,799.47，与 UI 完全一致。滙豐One 与滙豐萬事達扣賬卡共用同 3 个账户，确已去重
（若重复计入会是 ¥9,362.12 量级）。

**第二阶段「总额不因卡片显示币种变化」请用 ¥8,769.47 作为对照**（¥7,799.47 是造数前基线）。

## 5. 冷启动 / 刷新瞬时误报：未复现

- 冷启动 5 次。其中 1 次连拍 8 帧（`cold-1..8.webp`）：桌面 → 启动图 → `余额已隐藏` + 卡面「加载中…」
  → `¥7,799.47` 全部就绪。没有出现「部分账户不可用」，没有卡面余额消失再恢复。
  另外 4 次只在启动完成后读最终态（`33-home-total.webp`、`42-wallet-total2.webp` 等），
  每次都直接是完整数字，没有停留中间态。
- 顶栏「刷新余额」2 次，每次连拍 6–8 帧（`refresh-1..6.webp`、`refresh2-1..8.webp`）：全程数字稳定，
  无瞬时误报。
- 结论：`WealthfolioBalanceProvider` 在 connection 为 null 时的空表路径**在本设备未触发**；
  属代码层可推演风险，真机不可复现。

## 6. 为曲线验收造的数据（正常使用流程，非改代码）

只动本地账户「上海交通卡」（CNY，ASSET，MANUAL），全部通过应用 UI 录入：

| 类型 | 时间 | 金额 |
|---|---|---|
| 快照 | 2026-11-19 00:00 | ¥900.00 |
| 快照 | 2026-11-23 00:00 | ¥980.00 |
| 快照 | 2026-11-24 00:50 | ¥1,000.00 |
| 支出 | 2026-11-23 12:00 | −¥50.00 |
| 支出 | 2026-11-24 01:10 | −¥30.00 |

当前余额 ¥970.00（基准 ¥1,000 − 30）；11-23 的 −50 在基准之前，按「只计最近快照之后」不计入。
并把「上海交通卡•东方Project」卡面余额打开（`showBalance=1`）。
DB 已核对：`balance_snapshots` 3 行、`transactions` 2 行，`deletedAt` 均 NULL。
证据：`25-snapshots3.webp`（快照列表）、`21-balance-mgmt.webp`

**结论：本地账户曲线仍然看不到** —— 卡背固定显示「Manual 账户暂不支持历史余额」，
造多少快照都不画折线。这是 feat/hist 要修的点，不是造数不足。

## 7. 设备被外部构建覆盖（需要管理员知道）

- 01:22:56，设备上的 `com.shettydev.cardfolio` 被另一份 APK 覆盖安装：
  `Cardfolio-detail` worktree `feat/detail` @ `e91d369`（`9d9b69c1…`，24.9 MB），
  不是本 worktree 的 `e8d1c3e6…`（21.4 MB）。01:26 我截到的「全部」chip 与
  HKD/CNY/USD 三币种历史，**来自 feat/detail，不是基线**，已从本报告剔除。
- 本报告所有截图均在 01:22:56 之前采集，对应 `e8d1c3e6…`：
  `40`/`41`/`42` 于 01:20:19 / 01:21:08 / 01:22:00 落盘，仍是我的构建。
- 01:28:28 我已用 `adb install -r` 装回自己的 APK，设备端 base.apk sha256 与
  `e8d1c3e6…` 逐一比对一致；冷启动后总额 ¥8,769.47，数据库 schema 22、
  `integrity ok`、`foreign_key_check` 空、3 快照 / 2 交易 / 28 remote bindings 完好。
- 若还有 agent 在往 PJF110 装包，第二阶段的验收结论会被污染，请先封住这条路径。

## 8. 其他改动记录

- 布局 Stack → Grid（便于逐卡取证），未改任何卡片数据。
- 为验证 FX 退化，临时改写 `files/datastore/settings.preferences_pb`（去两个 FX 键），
  并抓取 `settings.preferences_pb.bak`；已复原，重启后汇率重新拉取。
- 未修改 `app/src`，未提交任何代码改动。
