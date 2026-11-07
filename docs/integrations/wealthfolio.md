# Wealthfolio 接口核查

核查版本：官方 v3.12.0，提交 `f217ef5fbe76eecb5c5ceac53ee2514dee706c81`。实际服务器的 MCP `initialize` 返回 `wealthfolio 3.12.0`。这些接口可能随服务端版本改变，尚未验证其他版本。

## REST

- `GET /api/v1/auth/status` 返回 `requiresPassword` 和 `oidcEnabled`。`POST /api/v1/auth/login` 接受 `{"password":"..."}`，成功后以 `wf_session` Cookie 建立会话。此会话具备用户的正常权限，客户端只调用读取和 Profile 解锁接口；它不是服务器强制的只读凭据。[认证实现](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/apps/server/src/auth.rs)
- `POST /api/v1/profiles/get_profile_state` 返回 `profiles`；`POST /api/v1/profiles/unlock_profile` 接受 `profileId` 和可选 `proof`，返回 `scopeId`。后续请求使用 `x-wf-profile-scope`。不同 Profile 的会话不得共用 cookie/scope。[Profile 实现](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/apps/server/src/profiles.rs)
- `GET /api/v1/accounts` 提供 `id`、`name`、`accountType` 和 `currency`，但没有余额。[账户接口](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/apps/server/src/api/accounts.rs)
- `GET /api/v1/valuations/latest` 的账户估值包含 `accountId`、`accountCurrency`、`cashBalance`、`investmentMarketValue`、`totalValue`、`valueStatus` 和 `calculatedAt`。只在状态为 `COMPLETE` 且币种一致时读取；其他状态和没有估值的账户显示不可用。信用卡不在该接口支持的持仓范围，不能用零代替负债。[路由](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/apps/server/src/api/holdings/mod.rs)、[模型](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/crates/core/src/portfolio/valuation/valuation_model.rs)

## MCP

官方 Streamable HTTP MCP 使用 `/mcp`、`Authorization: Bearer <token>`、`X-WF-Profile-Id` 和每次连接独立的 `Mcp-Session-Id`。令牌绑定远程 Profile，MCP 本身没有 Profile 列表工具。`get_accounts` 和 `get_cash_balances` 需要 `accounts:read`；本客户端不会调用写入工具。[服务端 Profile 路由](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/apps/server/src/profiles.rs)、[官方文档](https://wealthfolio.app/docs/guide/mcp-server/)

`get_accounts` 上限为 50 条且没有分页，响应的 `truncated` 必须向用户提示；实际服务器的响应出现截断。现金工具按原始币种列出余额；不同币种不能直接相加。MCP 的持仓和估值工具在服务端使用 `f64` 或基础币种数据，不能据此无损重建所有账户的原币总市值。本客户端只展示账户原币的现金余额，不将它标为投资账户总值；其他币种或缺失的数据不伪造零。

服务端配置启用了 `serde-float`，部分数值在服务器序列化前已经经过浮点转换。客户端直接从 JSON 数字文本解析 `BigDecimal`，不会进一步使用 Float/Double，但无法恢复服务端已经丢失的精度。[服务端依赖配置](https://github.com/wealthfolio/wealthfolio/blob/v3.12.0/Cargo.toml)

实际服务器使用的证书链未被当前环境信任；用户授权本连接跳过证书验证。该选项必须按连接明确启用，默认为关闭；这会使该连接无法验证服务器身份。不要把令牌写入日志或仓库。

## 当前进度

已实现独立的 REST 只读客户端与 MCP 会话客户端，以及本地协议测试。连接设置 UI、凭据加密存储、远程账户缓存和卡片绑定尚未接入，因此本阶段尚不能通过 App 展示远程余额。
