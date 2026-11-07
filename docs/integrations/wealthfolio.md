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

已接入 MCP 连接设置、Keystore 加密凭据、Remote Profile、Room v6 缓存、刷新和本地卡面绑定。连接失败时保留上次成功的缓存；缓存及卡面显示最近同步时间。删除对应 Profile 会删除连接、缓存与加密凭据。REST 客户端已实现，但当前 UI 只支持 MCP。MCP 无 Profile 枚举，当前需要填写远程 Profile ID；尚未实现从 REST 自动选择 Profile、投资市值、信用卡负债或多连接共享。

## 验证与限制

模拟器包含协议、缓存隔离、迁移和密钥存储测试。PJF110 使用 3.12.0 实际服务器的临时只读令牌验证连接、账户列表截断提示、卡片绑定、现金余额、隐藏、网络失败保留缓存以及强制停止重启后恢复映射；测试数据和加密凭据已清理。实际服务器证书链未被设备信任，用户明确授权对该测试连接关闭验证；这是可选的逐连接设置，默认仍验证证书。

缓存金额不进入 Manual 账本。显示卡面金额时按账户币种精度进行 HALF_EVEN 舍入，原始服务器数值以十进制文本保存在缓存。远程 Profile 与本地 Profile 一对一持有连接；重认证使用新令牌先验证，再替换凭据。
