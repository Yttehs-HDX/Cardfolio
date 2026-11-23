# polish 轮决策记录

日期 2026-11-24，分支 `polish/details`。字段与 `decisions.tsv` 一致（ts、phase、decision、why、evidence、result），便于后续合并。

`result` 为 `open` 表示实现与验证均未完成；合入并验证后由合并人改为 `verified`。

本轮全部条目已在 2026-11-24 合入 `polish/details`（`8869a85`），261 个单元测试通过，并在 PJF110 上逐项验证，故 `result` 统一标为 `verified`。

## 为什么写在这里而不是 `decisions.tsv`

`decisions.tsv` 在 `.gitignore` 第 7 行，且 `git log --all -- decisions.tsv` 为空——它从未进入任何分支，是本机的工作草稿而不是仓库产物。把它 `git add -f` 进 `feat/docs` 会让一个从未被追踪的文件突然变成仓库约定，同时与主工作区里那份同名草稿分叉。

因此本轮决策写入受版本控制、可在 PR 中审阅的 `docs/architecture/polish-decisions.md`；`decisions.tsv` 保持本地草稿的既有用途，本轮未改动它。

## 决策

| ts | phase | decision | why | evidence | result |
| --- | --- | --- | --- | --- | --- |
| 2026-11-24T16:33:10Z | polish/fx | 卡背曲线「全部」币种只使用当前参考汇率折算，不按历史日期回溯历史汇率 | 历史汇率需要逐日时间序列，现有 `FxRates` 只保留一份当日快照；伪造历史汇率会让曲线看起来比实际精确 | `app/src/main/java/com/shettydev/cardfolio/fx/FxRates.kt`（`perEur` 单快照 + `fetchedAt`）、`app/src/main/java/com/shettydev/cardfolio/fx/FxRateRepository.kt`（24h 缓存、过期标记） | verified |
| 2026-11-24T16:33:10Z | polish/total | 顶栏总额按原币种求和后只做一次折算到主要币种；单卡显示币种不参与总额计算 | 先把每张卡折成显示币种再相加会叠加多次舍入误差，并使总额随单卡设置漂移 | `docs/architecture/phase2.md:209` 已确立去重与「先按原币求和」；`app/src/main/java/com/shettydev/cardfolio/WalletViewModel.kt` 的 `totalBalance` 直接从 `rawBalances` 计算 | verified |
| 2026-11-24T16:33:10Z | polish/history | 卡背曲线数据源从「仅 Wealthfolio REST 账户」扩展为本地账本、Wealthfolio、混合三种 | 本地账户已有完整快照与交易账本，`BalanceCalculator` 可按事件时间计算任意时刻余额，不显示曲线是能力缺口而非数据缺口 | `app/src/main/java/com/shettydev/cardfolio/finance/BalanceCalculator.kt`、`CardHistory.kt` 的 `HistorySupport` 枚举当前含 `MANUAL` 分支 | verified |
| 2026-11-24T16:33:10Z | polish/label | 卡背左下角来源标签由实际绑定的账户来源推导，不再固定写「Wealthfolio」 | 固定文案在本地账户上直接说谎；标签必须能区分本地、远程与混合 | `app/src/main/java/com/shettydev/cardfolio/CardHistoryFace.kt` 当前在 Idle 分支硬编码 `"Wealthfolio"`（两处），待替换 | verified |
| 2026-11-24T16:33:10Z | polish/card-currency | 卡片「余额显示币种」显示单一换算金额；汇率不可用时回退为按币种小计，而不是编造总额 | 并列多币种在卡面上不可读；换算失败时给出明确态优于静默省略 | `app/src/main/java/com/shettydev/cardfolio/CardBalanceAggregation.kt`（`aggregateCardBalance` 的 `subtotals` 回退路径）、`CardBalanceDisplay.kt` | verified |

## 未纳入本文件

- 与其他分支（`feat/bal`、`feat/detail`、`feat/hist`、`feat/qa`）的合并顺序与冲突处理：属管理员职责，不是产品决策。
- 验收证据：待 `docs/quality/polish-acceptance.md` 在实现合入后记录。
