# Wealthfolio 接口核查

核查版本：官方 v3.12.0，提交 `f217ef5fbe76eecb5c5ceac53ee2514dee706c81`。实际服务器的 MCP `initialize` 返回 `wealthfolio 3.12.0`。这些接口可能随服务端版本改变，尚未验证其他版本。

## REST

- `GET /api/v1/auth/status` 返回 `requiresPassword` 和 `oidcEnabled`。`POST /api/v1/auth/login` 接受 `{"password":"..."}`，成功后以 `wf_session` Cookie 建立会话。此会话具备用户的正常权限，客户端只调用读取和 Profile 解锁接口；它不是服务器强制的只读凭据。[认证实现](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/apps/server/src/auth.rs)
- `POST /api/v1/profiles/get_profile_state` 返回 `profiles`；`POST /api/v1/profiles/unlock_profile` 接受 `profileId` 和可选 `proof`，返回 `scopeId`。后续请求使用 `x-wf-profile-scope`。不同 Profile 的会话不得共用 cookie/scope。[Profile 实现](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/apps/server/src/profiles.rs)
- `GET /api/v1/accounts` 提供 `id`、`name`、`accountType` 和 `currency`，但没有余额。[账户接口](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/apps/server/src/api/accounts.rs)
- `GET /api/v1/valuations/latest` 的账户估值包含 `accountId`、`accountCurrency`、`cashBalance`、`investmentMarketValue`、`totalValue`、`valueStatus` 和 `calculatedAt`。只在状态为 `COMPLETE` 且币种一致时读取；其他状态和没有估值的账户显示不可用。信用卡不在该接口支持的持仓范围，不能用零代替负债。[路由](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/apps/server/src/api/holdings/mod.rs)、[模型](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/crates/core/src/portfolio/valuation/valuation_model.rs)
- `GET /api/v1/valuations/history?accountId=…&startDate=YYYY-MM-DD&endDate=YYYY-MM-DD` 返回该账户的每日 `DailyAccountValuation` 数组。`startDate` 和 `endDate` 都是闭区间；日期来自服务端用户时区的 `valuationDate`。`totalValue` 是账户币种 `accountCurrency` 下的总估值（现金加投资市值），不是交易流水，也不是基础币种收益。`valueStatus` 可能是 `COMPLETE`、`PARTIAL_UNPRICED` 或 `UNAVAILABLE`；`calculatedAt` 是该日估值在服务端的计算时间。[存储查询](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/crates/storage-sqlite/src/portfolio/valuation/repository.rs)、[处理路由](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/apps/server/src/api/holdings/handlers.rs)
- MCP 的 `get_valuation_history` 虽然支持 `accountId`，但只返回 Profile 基础币种的 `f64` 金额，并丢弃 `valueStatus`、账户原币和 `calculatedAt`。因此它不能作为账户原币历史余额，也不能判断某日估值是否完整；Cardfolio 不调用该工具生成曲线。[工具源码](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/crates/agent-tools/src/tools/valuation.rs)

## MCP

官方 Streamable HTTP MCP 使用 `/mcp`、`Authorization: Bearer <token>`、`X-WF-Profile-Id` 和每次连接独立的 `Mcp-Session-Id`。令牌绑定远程 Profile，MCP 本身没有 Profile 列表工具。`get_accounts` 和 `get_cash_balances` 需要 `accounts:read`；本客户端不会调用写入工具。[服务端 Profile 路由](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/apps/server/src/profiles.rs)、[官方文档](https://wealthfolio.app/docs/guide/mcp-server/)

`get_accounts` 上限为 50 条且没有分页，响应的 `truncated` 必须向用户提示；实际服务器的响应出现截断。现金工具按原始币种列出余额；不同币种不能直接相加。MCP 的持仓和估值工具在服务端使用 `f64` 或基础币种数据，不能据此无损重建所有账户的原币总市值。本客户端只展示账户原币的现金余额，不将它标为投资账户总值；其他币种或缺失的数据不伪造零。

### v3.12.0 账户价值契约

| 能力 | 分类 | 契约与限制 |
| --- | --- | --- |
| 活动账户列表 | Supported / Version-dependent | `get_accounts` 最多 50 条，不支持分页；截断时返回 `truncated`。 |
| 原币现金头寸 | Supported / Version-dependent | `get_cash_balances` 按账户和币种返回；空头寸被省略。服务器的十进制序列化可能先经过浮点。 |
| 投资账户原币完整市值 | Unsupported (MCP v3.12.0) | 持仓和历史估值以基础币种及 `f64` 返回，且没有完整性状态。 |
| 信用卡账户欠款 | Unsupported (MCP v3.12.0) | 信用卡不支持持仓；净值分项没有账户 ID，不得按名称匹配。 |
| MCP Profile 列表 | Unsupported (MCP v3.12.0) | 需要用户手动提供 Profile ID；服务器根据 Header 选择 Profile 的独立运行环境。 |
| REST 只读令牌 | Unsupported (v3.12.0) | REST 密码会话具有普通账户权限，MCP 只读令牌不能替代此会话。 |
| REST Profile 与账户 | Supported (v3.12.0) | 密码会话可列出 Profile 并解锁指定 ID，账户列表不受 MCP 50 条限制。客户端限制单个响应为 2 MB。 |
| REST 投资市值 | Supported (v3.12.0) | 仅接受 `complete` 且账户币种一致的 `investmentMarketValue`，该字段不含现金。 |
| 目标服务器当前版本及当前令牌权限 | Unverified | 本轮仅验证 HTTPS 端点可达；未使用此前暴露的临时令牌。 |

- `get_accounts` 只接受显示模式参数，服务端从活动且未归档的账户取前 50 条，返回 `id`、`name`、`accountType`、`currency`、`isActive` 等字段。没有分页或按 ID 查询参数。[源码](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/crates/agent-tools/src/tools/accounts.rs)
- `get_cash_balances` 支持 `accountId`，返回各币种现金头寸及按账户币种换算的总额。空头寸会被省略。该接口使用持仓服务，不能据此推断信用卡欠款。[源码](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/crates/agent-tools/src/tools/cash_balances.rs)
- `get_holdings` 按账户查询但排除现金，金额以 Profile 基础币种返回，且服务器对金额进行 `f64` 转换和截断。它没有完整估值状态，不能作为账户原币总市值。[源码](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/crates/agent-tools/src/tools/holdings.rs)
- `get_valuation_history` 支持 `accountId`，但返回基础币种、`f64` 金额且不提供估值完整性状态。`get_net_worth` 的负债分项不提供账户 ID，也不能用于安全匹配同名信用卡。[估值源码](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/crates/agent-tools/src/tools/valuation.rs)、[净值源码](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/crates/agent-tools/src/tools/net_worth.rs)
- REST 账户和估值接口可提供更完整数据，但 v3.12.0 的密码会话不是服务端强制只读的凭据；它不能直接替代具有只读范围的 MCP 令牌。信用卡不支持持仓用途。当前不能安全推断其余额或符号。[账户用途](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/crates/core/src/accounts/accounts_constants.rs)
- MCP 连接需要显式传入 `X-WF-Profile-Id`。v3.12.0 服务端按此 ID 路由到独立的 Profile 环境，并在该环境校验令牌；MCP 无 Profile 列表工具。响应没有 Profile ID 回显，客户端无法独立证明任意版本的服务端确实使用了指定 ID，界面要求用户核对，且不会省略 Header 重试默认 Profile。

服务端配置启用了 `serde-float`，部分数值在服务器序列化前已经经过浮点转换。客户端直接从 JSON 数字文本解析 `BigDecimal`，不会进一步使用 Float/Double，但无法恢复服务端已经丢失的精度。[服务端依赖配置](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/Cargo.toml)

实际服务器使用的证书链未被当前环境信任；用户授权本连接跳过证书验证。该选项必须按连接明确启用，默认为关闭；这会使该连接无法验证服务器身份。不要把令牌写入日志或仓库。

## 当前进度

已接入 REST 与 MCP 连接设置、Keystore 加密凭据、Remote Profile、Room v15 缓存、刷新和本地卡面绑定。一张卡可以绑定当前远程连接下的多个账户并合计余额；同币种直接相加，跨币种使用卡面选择的合计币种和 Frankfurter 的欧洲央行参考汇率。REST 发现服务器返回的 Profile，解锁时检查返回的 Profile ID，并通过独立会话读取完整账户列表及可用估值。REST 密码会话具有普通权限；应用只调用读取及必要的登录、解锁接口。实例密码和可选 Profile 密码或恢复码以 Keystore 加密保存，不保存会话 Cookie。一个本地 Profile 可以在多个服务器和远程 Profile 间切换，每个远程上下文拥有独立连接 ID、缓存和绑定。连接失败时保留上次成功的缓存；MCP 无 Profile 枚举或身份回显，需填写并核对 ID。信用卡欠款仍不可用。

旧 MCP 结果被映射为单页：`nextCursor` 为空，`truncated` 时标为不完整并保留 `originalCount`。截断标记与总数矛盾时拒绝响应并保留缓存。账户绑定页面只搜索本地已加载数据，不提供虚假的下一页按钮。客户端包含独立的游标分页状态机；由于 v3.12.0 没有可用的分页接口，真实多页请求和分页游标的跨进程恢复尚未接入。上游改进建议见 [分页提案](wealthfolio-pagination-proposal.md)。

切换远程上下文时取消正在进行的 MCP 请求。每次选择变化都递增代次，迟到的成功或失败结果不能覆盖当前上下文，即使用户已切回原来的连接。切换后只显示该连接的绑定；其他连接的缓存与绑定保留。删除单个连接会删除其本地凭据、缓存和绑定，不修改远程数据。最后一个连接通过删除本地 Profile 移除。

## 验证与限制

模拟器包含协议、缓存隔离、迁移和密钥存储测试。PJF110 使用 3.12.0 实际服务器的临时只读令牌验证连接、账户列表截断提示、卡片绑定、现金余额、隐藏、网络失败保留缓存以及强制停止重启后恢复映射；测试数据和加密凭据已清理。实际服务器证书链未被设备信任，用户明确授权对该测试连接关闭验证；这是可选的逐连接设置，默认仍验证证书。

Phase 3.3 的调试构建通过 61 项单元测试和 66 项模拟器仪器测试，并在独立的模拟器测试之间执行强制停止，验证远程选择、缓存和绑定恢复。最终 APK 已在 PJF110 安装并启动。本轮没有可用的只读令牌，未重新确认目标服务器版本或执行真实账户联调。

REST 接入的模拟器构建通过 73 项单元测试和 70 项仪器测试，并在强制停止后验证合成连接、加密测试凭据与映射恢复。PJF110 的 18 项合成数据测试通过，但 Gradle 测试结束后卸载了应用，导致设备上的本地数据丢失；应用随后已重新安装。Gradle 仪器测试现限制为模拟器。本轮未获取真实服务器凭据，REST 真机联调和目标服务器当前版本仍未验证。

缓存金额不进入 Manual 账本。显示卡面金额时按账户币种精度进行 HALF_EVEN 舍入，原始服务器数值以十进制文本保存在缓存。远程 Profile 与本地 Profile 一对一持有连接；重认证使用新令牌先验证，再替换凭据。

账户页将本次会话的成功刷新与之前保存的缓存区分开，并分别显示认证失败和其他刷新失败。卡面标注缓存及账户最后读取时间。REST 投资市值取服务端最近完整估值的 `investmentMarketValue`，不含现金；估值计算时间与 Cardfolio 读取时间分开展示。MCP 投资账户仅展示原币现金头寸，信用卡欠款显示暂不支持。MCP 不返回 Profile 身份回显，客户端提示用户核对 ID。

## 卡片背面历史余额

- 翻到卡背时默认显示近 1 年。可切换 1 天、1 周、1 月、3 月或 1 年。1 天包含昨天和今天，用昨天的余额计算涨跌。1 周包含今天在内的 7 天。
- 本地曲线来自余额快照和交易记录。远程曲线只读取绑定的 Wealthfolio REST 账户。MCP 连接不支持原币历史余额。
- 同一张卡、连接、账户和日期范围在成功读取后 5 分钟内复用内存结果。超过 5 分钟或重启应用后，先显示可用缓存，再后台刷新最近 7 天。若更早的日期有缺失或估值不完整，从最早的问题日期开始刷新。点击卡背的刷新图标可重新读取所选范围内的全部日期，包括早期修正。
- 信用卡账户不读取历史曲线：上游持仓估值不包含信用卡负债，混合绑定信用卡时整张卡显示不可用，不用零补齐。未知账户类型同样拒绝。
- 同币种多账户合计采用所有有效日期的并集，当天没有完整估值的账户按零计入。跨币种合计使用当前汇率。
- 单账户只绘制 `COMPLETE` 日期；`PARTIAL_UNPRICED`/`UNAVAILABLE` 和缺失日期不插值、不写零。曲线上的触点数值来自对应日期的 `totalValue`（现金加投资市值），不是收益率或交易额；界面标注「每日总估值（含现金）」，避免与卡面只显示投资市值的口径混淆。
- 应用缓存目录按连接、卡包、服务器、远程 Profile、账户和币种隔离，最多保留近 365 天。系统清理缓存后需要联网重新读取。断网或超时时，卡背保留可用曲线并标注缓存和读取时间。多账户显示各账户最近一次读取时间中最早的一个。没有可用缓存、认证失败或其他错误时显示重试入口。切换卡片、连接或绑定后，旧请求的响应不会覆盖当前曲线。
- 全局「隐藏余额」开启时，背面仍绘制历史曲线，但金额、涨跌幅和图表无障碍描述都不含数值；历史请求照常发起。
- 历史读取与账户刷新都复用当前选择连接的隔离会话（10 分钟），认证失败时丢弃该会话、重新登录并只重试一次；不同连接与 Profile 从不共用会话。历史只发送 `GET /api/v1/valuations/history`，不写远程数据。

## 客户端无法修复的上游限制

以下限制来自 Wealthfolio 3.12.0 的接口或服务端契约，Cardfolio 只能明确显示不可用，不能用猜测值补齐：

- **信用卡欠款**：REST 估值和 MCP 持仓都不提供信用卡负债分项，客户端不会用零或账户名称匹配伪造欠款。
- **MCP 账户分页**：`get_accounts` 固定最多 50 条且没有分页参数；客户端保留分页状态机，但真实多页请求需要服务端增加接口。
- **仅 OIDC 登录**：REST 密码登录不可用；浏览器 OIDC 授权流程未实现，客户端会明确拒绝并保留现有缓存。
- **REST 响应 2 MB 上限**：这是客户端的解析内存上限，不是服务器限制；提高上限需要为超大响应设计流式解析和新的验收夹具。
- **MCP Profile 枚举与身份回显**：服务端不提供列表工具，也不回显 Profile ID；界面要求用户手填并核对。
- **远程只读凭据**：REST 密码会话具有普通权限，客户端只调用读取接口，但服务端并不强制只读。
- **MCP 历史余额**：`get_valuation_history` 只返回基础币种 `f64`，没有 `valueStatus` 和账户原币；客户端不把它当作原币历史余额。
- **信用卡历史余额**：历史估值接口不支持信用卡持仓，负债不能从零或当前欠款反推。
