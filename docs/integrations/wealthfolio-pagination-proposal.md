# Wealthfolio MCP 账户分页提案

这是给上游讨论的提案，并非现有接口。Wealthfolio v3.12.0 的 `get_accounts` 只接受 `displayMode`，最多返回 50 个活动账户，不支持后续页。现有接口及其调用方式不变。

## 提议的工具

新增只读工具 `get_accounts_page`，要求 `accounts:read` 权限。客户端先通过 MCP `tools/list` 确认该工具存在，才调用它。

请求示例：

```json
{"limit": 50, "cursor": null}
```

`limit` 可选，默认 50，范围为 1 至 100。首次请求省略 `cursor` 或传入 null；后续请求原样传回服务器提供的 `nextCursor`。分页只包含活动且未归档的账户，与现有 `get_accounts` 一致。

响应示例：

```json
{
  "accounts": [{"id": "account-id", "name": "Example", "accountType": "CASH", "currency": "USD", "isActive": true, "trackingMode": "TRANSACTIONS", "isDefault": false}],
  "nextCursor": "opaque-token",
  "isComplete": false,
  "originalCount": 120
}
```

`accounts` 使用现有账户 DTO。`nextCursor` 为 null 且 `isComplete` 为 true 表示已读取快照中的全部账户。`originalCount` 是同一快照的总数；若无法提供，应省略字段。服务器不应返回重复游标，也不应将异常或部分结果标记为完整。

## 一致性与权限

首次请求创建有过期时间和大小上限的账户快照。快照按账户 ID 的固定字节序排序，并冻结返回的账户元数据。后续请求从快照的最后一个账户 ID 继续，而不是按可变的行号跳转。账户新增、删除、改名或归档不会改变已有快照；重新开始查询才能看到后续变更。

游标是不透明、不可伪造的令牌，绑定服务器、远程 Profile、授权令牌主体、快照 ID 和最后一个账户 ID。服务器在每页重新检查令牌权限和 Profile；游标跨 Profile 或跨主体使用时应拒绝。游标不得包含可直接读取的账户数据，也不应出现在日志中。

快照过期、被淘汰或服务重启导致快照不可用时，返回明确的 `SNAPSHOT_EXPIRED` 错误，不改用当前数据继续拼接。客户端保留已有缓存与绑定，并从第一页重新开始。服务端需要限制每个主体的快照数量和总内存，避免长时间持有数据库事务。

## 兼容与实现位置

旧 `get_accounts` 保持原行为，继续返回 `truncated` 和 `originalCount`。不支持新工具的服务端仍可被旧客户端访问；新客户端将旧结果标为不完整，并提示服务端无法继续加载。不得给旧工具添加未经协商的 `page`、`offset` 或 `cursor` 参数。

上游可在 `crates/agent-tools/src/tools/accounts.rs` 附近新增工具和 DTO，在 `crates/agent-tools/src/tools/mod.rs` 与 `crates/agent-tools/src/catalog.rs` 注册；账户服务和存储层提供稳定排序的快照读取。需要核对各运行环境对工具注册、Profile 和令牌范围的现有边界。

## 测试

- 验证 0、1、50、51 和 120 个账户的数量、顺序及终止条件。
- 验证重复请求同一游标返回同一页；跨页无重复或遗漏。
- 在分页期间新增、修改、归档和删除账户，确认快照保持一致。
- 验证快照过期与重启后的明确错误，以及客户端从第一页恢复时保留旧缓存。
- 验证无权限、令牌撤销、跨 Profile 和跨令牌游标均被拒绝。
- 验证旧 `get_accounts` 响应和工具注册保持兼容，并测试服务端快照资源上限。
