# Phase 2 架构设计：本地账户与余额

状态：设计稿。Phase 1 质量检查完成后进入实施。本文不包含功能代码。

## 1. 目标与范围

Phase 2 增加本地账户、余额快照、交易和余额展示。同一张卡面可以在多个 Profile 复用，但账户、绑定和余额事件属于 Profile。Phase 2 只实现 Manual 数据源；Wealthfolio 连接器、远程写入和网络同步属于 Phase 3。

不在 Phase 2 范围内：银行同步、OCR、跨币种换算、远程交易写入、账户合并。

## 2. 领域关系

```text
Profile 1 ── * FinancialAccount 1 ── * BalanceEvent
   │                  │
   │                  ├── BalanceSnapshot
   │                  └── Transaction
   │
   ├── * AccountBinding * ── 1 WalletEntry
   └── * ProfileEntry   * ── 1 WalletEntry

WalletEntry 1 ── 1 CardFace
```

WalletEntry 是展示条目，不是金融账户。FinancialAccount 不依赖 WalletEntry 或 CardFace。一个账户可以由多张 WalletEntry 展示，一张 WalletEntry 在同一个 Profile 内最多绑定一个账户。CardFace 渲染器只接收卡面和可选的余额显示数据，不感知 BalanceProvider。

## 3. 金额与符号约定

货币金额使用整数最小单位加 ISO 4217 币种，不使用 Float 或 Double。

```kotlin
data class Money(val minorUnits: Long, val currencyCode: String)
```

显示和输入时按币种的小数位解析，例如 USD 2 位、JPY 0 位。数据库只存 `Long` 和币种代码。

账户有 `ASSET` 和 `LIABILITY` 两种类型。所有余额、快照和交易都按“净资产贡献”存储：

- 资产账户余额为正表示净资产增加。
- 负债账户余额为负表示净资产减少。信用卡欠款 1000 元存为 -1000。
- 收入为正，支出为负，与账户类型无关。
- 输入界面可以按账户类型显示“余额”或“欠款”的正数，写入前转换为净资产符号。

这样资产汇总只需要按账户去重后求和，不需要在汇总层再判断账户类型。

## 4. 实体与字段

### FinancialAccount

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | TEXT PK | 本地稳定标识，UUID |
| profileId | TEXT | 所属 Profile，复合唯一索引 `(profileId, id)` |
| name | TEXT | 账户名 |
| kind | TEXT | `ASSET` 或 `LIABILITY` |
| currencyCode | TEXT | ISO 4217，账户不可跨币种 |
| sourceType | TEXT | `MANUAL` 或 `WEALTHFOLIO`，与 Profile 类型一致 |
| archived | INTEGER | 归档标记，不删除历史 |
| createdAt, updatedAt | INTEGER | epoch millis |

### AccountBinding

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| profileId | TEXT | Profile |
| entryId | TEXT | WalletEntry |
| accountId | TEXT | FinancialAccount |
| createdAt | INTEGER | 创建时间 |

主键 `(profileId, entryId)`。同一账户可以绑定多张卡面，同一张卡面在同一 Profile 只有一个绑定。复合外键 `(profileId, entryId)` 指向 `profile_entries`，`(profileId, accountId)` 指向 `financial_accounts`，保证绑定两端属于同一个 Profile。

Wealthfolio 的远程坐标不放在绑定里，而是放在 Phase 3 的 `remote_account_refs`。这样 `(LocalProfileId, WalletEntryId) -> (ConnectionId, RemoteProfileId, RemoteAccountId)` 由绑定和本地账户连接得到，远程映射变化时不会改动绑定。

### BalanceEvent

BalanceEvent 是领域接口，不建单表。Room 用两张表存两种事件，查询时按 `occurredAt` 合并。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | TEXT PK | 稳定标识 |
| accountId | TEXT | 账户 |
| occurredAt | INTEGER | 业务生效时间，epoch millis UTC |
| recordedAt | INTEGER | 当前版本的记录时间，编辑时更新，用于同一时刻的确定性排序 |
| signedAmountMinor | INTEGER | 净资产变化，Long |
| currencyCode | TEXT | 必须等于账户币种 |
| description | TEXT | 说明 |
| createdAt, updatedAt | INTEGER | 审计时间 |
| deletedAt | INTEGER NULL | 软删除 |

### BalanceSnapshot

快照表示 `occurredAt` 时刻账户的净资产余额。字段与 BalanceEvent 相同，另有 `note`。快照是显式基线，不自动生成。

### Transaction

交易表示两次快照之间的净额变化。字段与 BalanceEvent 相同，另有：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| kind | TEXT | `INCOME`、`EXPENSE`、`TRANSFER`、`ADJUSTMENT`、`OPENING` |
| category | TEXT | 用户分类 |
| externalId | TEXT NULL | 导入去重键，`(accountId, externalId)` 唯一 |
| transferGroupId | TEXT NULL | 同币种转账的两条记录共享 |

`kind` 只用于展示和输入校验，余额计算只使用 `signedAmountMinor`。`INCOME` 必须为正，`EXPENSE` 必须为负。转账由两条方向相反、金额相同的记录组成，Phase 2 只允许同币种账户之间转账。

## 5. 余额计算规则

对账户 A 和时间点 t：

1. 取 `occurredAt <= t` 且未删除的最新快照。排序为 `(occurredAt, recordedAt, id)` 降序，第一条生效。
2. 以该快照的 `signedAmountMinor` 为起点；没有快照时从 0 开始。
3. 累加 `occurredAt > snapshot.occurredAt` 且 `occurredAt <= t` 的未删除交易。
4. 没有快照时，累加所有 `occurredAt <= t` 的未删除交易。
5. 快照时刻本身视为已包含在快照内，边界是“快照之后”。

- `createdAt` 保留首次创建时间，`recordedAt` 和 `updatedAt` 在当前版本写入时更新。同一 `occurredAt` 的快照按 `updatedAt`、`recordedAt`、`id` 的确定性顺序取最新。

规则含义：

- 修改或删除历史交易后不增量修补余额，而是重新计算。计算器是纯函数，输入是当前事件集合。
- 修改快照之前发生的交易不会改变快照之后的余额，但会改变快照之前的历史余额。界面应提示交易早于最近的快照基线。
- 删除快照后，自动回退到前一个快照；没有更早快照时从 0 开始。
- 删除交易是软删除，查询过滤 `deletedAt IS NULL`。同一时刻的事件用 `recordedAt` 和 `id` 保证确定性。
- 初始余额用一条最早的快照表示，不引入单独的余额字段。

余额历史按事件时间采样。查询 `balanceAt` 即可得到任意时间点的余额，不单独维护历史表。Phase 2 的数据量用按需计算；如果后续事件数量需要，再增加派生缓存表，并以 `updatedAt` 失效。

## 6. 多币种边界

- 每个账户只有一个币种，账户内所有事件必须使用该币种。写入边界拒绝不匹配的币种。
- Profile 汇总按币种分组，不把不同币种直接相加。不同币种的合计需要汇率来源，属于后续阶段。
- 同币种转账可以配对；跨币种转账、跨币种费用和汇率快照不在 Phase 2。
- 金额输入按币种小数位解析，超过小数位的输入被拒绝，不做隐式四舍五入。

## 7. Repository 与 Provider 边界

- `WalletRepository` 继续负责卡面、条目、Profile 成员关系、排序和布局。
- `AccountRepository` 负责账户、绑定、快照、交易和 Manual 余额计算。所有查询以 `profileId` 为范围。
- `BalanceCalculator` 是纯函数，不依赖 Room、Android 或 Provider。
- `BalanceProvider` 是领域接口，返回统一的余额结果，不暴露数据来源。

```kotlin
interface BalanceProvider {
    fun observe(profileId: String): Flow<ProfileBalances>
    suspend fun refresh(profileId: String): Result<ProfileBalances>
}
```

`ManualBalanceProvider` 从 `AccountRepository` 读取事件并调用 `BalanceCalculator`。`WealthfolioBalanceProvider` 在 Phase 3 读取远程账户和缓存，返回同样的 `ProfileBalances`。CardFace 渲染器只接收 `Money` 或格式化后的文本，不接收 Provider。

`ProfileBalances` 按币种分组，每个账户只出现一次。绑定到同一账户的多张卡面只贡献一次资产。汇总范围是 Profile 内所有已绑定账户；隐藏卡面只影响卡片列表和余额可见性，不改变账户集合。如果以后需要“隐藏卡片同时排除资产”，把它做成显式的 Profile 设置，而不是隐式行为。

Profile 类型决定可用账户来源。Manual Profile 只能创建 Manual 账户，Wealthfolio Profile 只能绑定远程账户。跨 Profile 的账户不共享；同一张 WalletEntry 在不同 Profile 有各自的绑定。

隐藏全部余额时，钱包窗口使用 `FLAG_SECURE` 或在最近任务预览中渲染中性画面，避免系统最近任务缩略图泄露余额。余额可见性只影响渲染和系统预览，不改变存储的数据。

## 8. Room Schema 与迁移计划

当前版本是 v2。Phase 2 增加 v3，Phase 3 增加 v4。

### v2 → v3

```sql
ALTER TABLE profiles ADD COLUMN sourceType TEXT NOT NULL DEFAULT 'MANUAL';

CREATE TABLE financial_accounts (
  id TEXT NOT NULL PRIMARY KEY,
  profileId TEXT NOT NULL,
  name TEXT NOT NULL,
  kind TEXT NOT NULL,
  currencyCode TEXT NOT NULL,
  sourceType TEXT NOT NULL,
  archived INTEGER NOT NULL DEFAULT 0,
  createdAt INTEGER NOT NULL,
  updatedAt INTEGER NOT NULL,
  FOREIGN KEY(profileId) REFERENCES profiles(id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX index_financial_accounts_profile_id
  ON financial_accounts(profileId, id);

CREATE TABLE account_bindings (
  profileId TEXT NOT NULL,
  entryId TEXT NOT NULL,
  accountId TEXT NOT NULL,
  createdAt INTEGER NOT NULL,
  PRIMARY KEY(profileId, entryId),
  FOREIGN KEY(profileId, entryId)
    REFERENCES profile_entries(profileId, entryId) ON DELETE CASCADE,
  FOREIGN KEY(profileId, accountId)
    REFERENCES financial_accounts(profileId, id) ON DELETE CASCADE
);
CREATE INDEX index_account_bindings_account
  ON account_bindings(profileId, accountId);

CREATE TABLE balance_snapshots (
  id TEXT NOT NULL PRIMARY KEY,
  accountId TEXT NOT NULL,
  occurredAt INTEGER NOT NULL,
  recordedAt INTEGER NOT NULL,
  signedAmountMinor INTEGER NOT NULL,
  currencyCode TEXT NOT NULL,
  note TEXT NOT NULL DEFAULT '',
  description TEXT NOT NULL DEFAULT '',
  createdAt INTEGER NOT NULL,
  updatedAt INTEGER NOT NULL,
  deletedAt INTEGER,
  FOREIGN KEY(accountId) REFERENCES financial_accounts(id) ON DELETE CASCADE
);
CREATE INDEX index_balance_snapshots_account_time
  ON balance_snapshots(accountId, occurredAt, recordedAt);

CREATE TABLE transactions (
  id TEXT NOT NULL PRIMARY KEY,
  accountId TEXT NOT NULL,
  occurredAt INTEGER NOT NULL,
  recordedAt INTEGER NOT NULL,
  signedAmountMinor INTEGER NOT NULL,
  currencyCode TEXT NOT NULL,
  kind TEXT NOT NULL,
  category TEXT NOT NULL DEFAULT '',
  description TEXT NOT NULL DEFAULT '',
  externalId TEXT,
  transferGroupId TEXT,
  createdAt INTEGER NOT NULL,
  updatedAt INTEGER NOT NULL,
  deletedAt INTEGER,
  FOREIGN KEY(accountId) REFERENCES financial_accounts(id) ON DELETE CASCADE
);
CREATE INDEX index_transactions_account_time
  ON transactions(accountId, occurredAt, recordedAt);
CREATE UNIQUE INDEX index_transactions_external
  ON transactions(accountId, externalId);
```

SQLite 的唯一索引允许多个 NULL，因此手工交易可以没有 `externalId`，导入交易按 `(accountId, externalId)` 去重。遇到同一 `externalId` 的软删除记录时，导入应恢复并更新该行，而不是插入新行。

### v3 → v4（Phase 3）

```sql
ALTER TABLE profiles ADD COLUMN connectionId TEXT;

CREATE TABLE connections (...);
CREATE TABLE remote_account_refs (
  accountId TEXT NOT NULL PRIMARY KEY,
  connectionId TEXT NOT NULL,
  remoteProfileId TEXT NOT NULL,
  remoteAccountId TEXT NOT NULL,
  UNIQUE(connectionId, remoteProfileId, remoteAccountId)
);
CREATE TABLE remote_balance_cache (...);
```

`financial_accounts.id` 从 v3 起保持稳定，远程映射只在 v4 追加。`account_bindings` 不因 Phase 3 改动。

迁移测试使用 `MigrationTestHelper`。Phase 2 开始时把 `exportSchema` 打开并提交 schema JSON；现有 v1 → v2 迁移测试继续保留，新增 v2 → v3 和 v3 → v4 测试，验证旧卡片、顺序、布局和裁剪字段不丢。

## 9. 关键不变量

1. WalletEntry 不是账户；CardFace 不依赖账户或余额。
2. 一个 FinancialAccount 只属于一个 Profile；账户、事件和绑定都以 Profile 为范围。
3. 绑定两端必须属于同一个 Profile，数据库复合外键负责保证。
4. 同一张 WalletEntry 在同一个 Profile 最多绑定一个账户；一个账户可绑定多张 WalletEntry。
5. 资产汇总按 `accountId` 去重，按币种分组。
6. 余额是派生值，没有可写的权威余额字段；修改事件后重新计算。
7. 快照是显式基线；只有快照之后的交易影响快照之后的余额。
8. 事件金额是 Long 最小单位加币种，不使用浮点。
9. 账户内事件币种必须一致；跨币种不求和。
10. 远程和本地账户在同一 Profile 不混用；远程坐标唯一且由本地维护。

## 10. 测试策略

- `Money` 解析、格式化、币种小数位和溢出边界。
- `BalanceCalculator` 的快照边界、同刻排序、软删除、无快照、初始余额、负债、修改和删除历史交易、重复交易和转账配对。
- 属性测试：随机事件序列与独立参考模型对比任意时间点余额。
- Room 迁移测试：v1 → v2 → v3，验证卡片、顺序、布局、裁剪默认值。
- 约束测试：跨 Profile 绑定被拒绝，账户删除级联绑定和事件，Profile 删除不删除共享的 WalletEntry。
- Repository 测试：多卡面绑定同一账户只汇总一次，Profile 隔离，Manual/Wealthfolio 来源隔离。
- Provider 契约测试：Manual 和 Wealthfolio 返回相同结果形状，远程缓存过期和离线状态可区分。
- UI 测试：余额显示、隐藏全部余额、Profile 切换后的数据隔离、最近任务预览不泄露余额。

## 11. 分步实施计划

1. 打开 Room schema 导出，新增 v3 实体、迁移和迁移测试。
2. 实现 `Money` 和 `BalanceCalculator`，先跑纯单元测试。
3. 实现 `AccountRepository`、绑定和 Profile 隔离，加约束与聚合测试。
4. 接入 `BalanceProvider` 和 Manual provider，给 ViewModel 暴露按币种分组的余额。
5. 增加账户管理、绑定、余额显示和隐藏余额 UI，补 UI 测试。
6. Phase 3 再实现连接、远程账户映射、缓存和 Wealthfolio 客户端；实现前先核对目标 Wealthfolio 版本的官方 API、认证和响应模型。

## 12. 未决事项

- 隐藏卡面是否应从资产汇总排除。当前选择不排除，避免隐藏操作改变总资产；如果产品需要排除，增加显式设置。
- 余额历史是否需要每日物化点。当前按事件时间按需计算；事件数量大时再增加缓存表。
- 事件编辑是否需要完整审计历史。当前用软删除和 `updatedAt` 保证可重算，不保留每次修改的完整版本。
- 跨币种转账和汇率来源不属于 Phase 2，需要单独设计。
