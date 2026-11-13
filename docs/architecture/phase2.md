# Phase 2 架构设计：本地账户与余额

状态：本文保留 Phase 2 的设计与验收记录。余额卡片、Wealthfolio Provider、远程客户端、账户卡和进程恢复均已在后续阶段实现；当前实现状态以第 12 节和 `README.md` 为准。

## 1. 目标与范围

Phase 2 增加本地账户、余额快照、交易和余额展示。同一张卡面可以在多个 Profile 复用，但账户、绑定和余额事件属于 Profile。Phase 2 只实现 Manual 数据源；Wealthfolio 连接器、远程写入和网络同步属于 Phase 3。

Phase 2.1 已实现：

- `com.shettydev.cardfolio.finance` 领域包，包含 `Money`、账户与事件模型、`BalanceCalculator`、`ProfileBalanceSummary` 和 Repository 接口。
- `com.shettydev.cardfolio.finance.data` 数据包，包含 Room 实体、DAO 和 Repository 实现。
- Room v3 schema、`MIGRATION_2_3`、schema JSON 导出。
- 单元测试和仪器测试，覆盖金额、余额、汇总、迁移、持久化和约束。

Phase 2.2.1 已接入账户管理和绑定；后续包括余额卡片、隐藏余额和 `BalanceProvider`。

Phase 3：Wealthfolio 连接、远程账户映射、缓存和客户端。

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

WalletEntry 是展示条目，不是金融账户。FinancialAccount 不依赖 WalletEntry 或 CardFace。一个账户可以由多张 WalletEntry 展示，一张 WalletEntry 在同一个 Profile 内可以绑定多个账户。把已在当前卡包其他卡片使用的账户新增到另一张卡面时，Repository 在写入事务内返回冲突列表，调用方必须明确确认；既有重复绑定不会被自动清除。CardFace 渲染器只接收卡面和可选的余额显示数据，不感知 BalanceProvider。

## 3. 金额与符号约定

货币金额使用整数最小单位加 ISO 4217 币种，不使用 Float 或 Double。

```kotlin
data class Money(val minorUnits: Long, val currencyCode: String)
```

规则：

- 币种通过 `java.util.Currency` 校验。Android 的 `Currency.getInstance` 只检查三字母大写格式，因此还要求币种属于 `Currency.getAvailableCurrencies()`，并拒绝 `defaultFractionDigits < 0` 的特殊代码。
- 小数位来自 `Currency.defaultFractionDigits`。USD 为 2，JPY 为 0。
- `Money.parse` 使用 `BigDecimal`，正则只接受 `-?\d+(\.\d+)?`。`setScale(currency.defaultFractionDigits, RoundingMode.UNNECESSARY)` 拒绝超过小数位的输入，不做隐式四舍五入。
- 解析溢出和运算溢出分别抛出 `MoneyOverflowException`。`plus` 和 `minus` 使用 `Math.addExact` 与 `Math.subtractExact`，`negate` 使用 `Math.negateExact`。
- 不同币种的 `plus` 和 `minus` 抛出 `CurrencyMismatchException`。未知币种抛出 `InvalidCurrencyException`，非法输入抛出 `MoneyParseException`。
- `format` 使用 `NumberFormat.getCurrencyInstance(locale)`，并把最小和最大小数位固定为币种小数位。
- 数据库只存 `signedAmountMinor` 的 Long 和 `currencyCode` 文本。

账户有 `ASSET` 和 `LIABILITY` 两种 `kind`。所有余额、快照和交易都按“净资产贡献”存储：

- 资产账户余额为正表示净资产增加。
- 负债账户余额为负表示净资产减少。信用卡欠款 1000 元存为 -1000。
- 收入为正，支出为负，与账户类型无关。
- 输入界面可以按账户类型显示“余额”或“欠款”的正数，写入前转换为净资产符号。

余额引擎只读取事件金额，不读取账户 `kind`，因此账户类型不会翻转符号。账户汇总按账户去重后直接求和。

## 4. 实体与字段

### FinancialAccount

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | TEXT PK | 本地稳定标识，UUID |
| profileId | TEXT | 所属 Profile，复合唯一索引 `(profileId, id)` |
| name | TEXT | 账户名 |
| category | TEXT | 必填，`CASH`、`BANK`、`CREDIT_CARD`、`INVESTMENT`、`OTHER` |
| kind | TEXT | 必填，`ASSET` 或 `LIABILITY` |
| currencyCode | TEXT | ISO 4217，账户不可跨币种 |
| sourceType | TEXT | 固定为 `MANUAL`；Phase 2.1 的 Repository 只创建 Manual 账户 |
| archived | INTEGER | 归档标记，默认 0 |
| createdAt, updatedAt | INTEGER | epoch millis |

`category` 与 `kind` 是独立维度。`CREDIT_CARD` 通常对应 `LIABILITY`，但领域层不强制这一组合。分类用于展示和筛选，资产或负债属性只由 `kind` 决定，余额引擎不使用两者。

### AccountBinding

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| profileId | TEXT | Profile |
| entryId | TEXT | WalletEntry |
| accountId | TEXT | FinancialAccount |
| createdAt | INTEGER | 创建时间 |

主键 `(profileId, entryId, accountId)`。同一账户可以绑定多张卡面，同一张卡面在同一 Profile 可以绑定多个账户。复合外键 `(profileId, entryId)` 指向 `profile_entries`，`(profileId, accountId)` 指向 `financial_accounts`，保证绑定两端属于同一个 Profile。远程绑定的主键为 `(profileId, entryId, connectionId, accountId)`，账户身份包含连接，不能只按远程 `accountId` 判断重复。

Wealthfolio 的远程坐标不放在绑定里，而是放在 Phase 3 的 `remote_account_refs`。这样 `(LocalProfileId, WalletEntryId) -> (ConnectionId, RemoteProfileId, RemoteAccountId)` 由绑定和本地账户连接得到，远程映射变化时不会改动绑定。

### ProfileSource

`Profile` 和 `profiles` 表新增 `sourceType`，取值为 `MANUAL` 或 `WEALTHFOLIO`。`ProfileEntity` 默认 `MANUAL`，迁移时已有 Profile 全部保持 `MANUAL`。

Phase 2.1 的 Manual 隔离规则：

- `profiles.sourceType` 不是 `MANUAL` 时，账户创建、账户读取、账户归档、账户删除、余额读写、事件观察、绑定和 Profile 汇总全部抛出 `ManualProfileRequiredException`。
- Profile 不存在时抛出 `ProfileNotFoundException`。
- 账户 `sourceType` 由 Repository 固定写入 `MANUAL`。
- v3 不增加任何远程列、连接表或网络行为。远程映射仍在 Phase 3。

### BalanceEvent

BalanceEvent 是领域接口，不建单表。Room 用两张表存两种事件，查询时按 `occurredAt` 合并。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | TEXT PK | 稳定标识，UUID |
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
| category | TEXT | 用户分类，默认空字符串 |
| externalId | TEXT NULL | 导入去重键，`(accountId, externalId)` 唯一 |
| transferGroupId | TEXT NULL | 同币种转账的两条记录共享 |

`kind` 只用于展示和输入校验，余额计算只使用 `signedAmountMinor`。转账由两条方向相反、金额相同的记录组成，Phase 2 只允许同币种账户之间转账。

## 5. 余额计算规则

对账户 A 和时间点 t：

1. 过滤已软删除的事件，`deletedAt` 不为 NULL 的事件不参与计算。
2. 取 `occurredAt <= t` 的最新活跃快照。排序为 `(occurredAt, updatedAt, recordedAt, id)` 降序，第一条生效。
3. 以该快照的 `signedAmountMinor` 为起点；没有快照时从 0 开始。
4. 累加 `occurredAt > snapshot.occurredAt` 且 `occurredAt <= t` 的活跃交易。
5. 没有快照时，累加所有 `occurredAt <= t` 的活跃交易。

边界规则：

- 快照时刻本身视为已包含在快照内，边界是“快照之后”。
- 同一时刻既有快照又有交易时，交易不再计入。
- 多个快照 `occurredAt` 相同，按 `updatedAt`、`recordedAt`、`id` 降序取最新。输入顺序不影响结果。
- 交易使用交换律求和。乱序输入不改变余额。

规则含义：

- 修改或删除历史交易后不增量修补余额，而是重新计算。计算器是纯函数，输入是当前事件集合。
- 修改交易会更新 `recordedAt` 和 `updatedAt`，并重新计算任意时间点的余额。
- 回填的历史交易只要落在快照之后、查询时间之前，就参与计算。
- 修改快照之前发生的交易不会改变快照之后的余额，但会改变快照之前的历史余额。界面应提示交易早于最近的快照基线。
- 删除快照后，自动回退到前一个快照；没有更早快照时从 0 开始。
- 删除交易是软删除，查询过滤 `deletedAt IS NULL`。同一时刻的事件用 `recordedAt` 和 `id` 保证确定性。
- 初始余额用一条最早的快照表示，不引入单独的余额字段。
- 事件币种与账户币种不一致时，计算器抛出 `CurrencyMismatchException`。账户 `kind` 不参与符号处理。

余额历史按事件时间采样。查询 `balanceAt` 即可得到任意时间点的余额，不单独维护历史表。Phase 2 的数据量用按需计算；如果后续事件数量需要，再增加派生缓存表，并以 `updatedAt` 失效。

## 6. 删除与归档策略

账户删除分为两种显式操作，不提供隐式删除：

- `archiveAccount(profileId, accountId)`：非破坏性归档。只把 `archived` 设为 1 并更新 `updatedAt`。绑定、快照和交易全部保留，账户仍可读取，余额仍可计算，但不再出现在 Profile 汇总中。
- `deleteAccountAndLedger(profileId, accountId)`：硬删除。在单个数据库事务内依次删除该账户的绑定、所有快照、所有交易和账户行。任何一步失败都会回滚。

WalletEntry 删除与账户删除互不影响：

- 删除 WalletEntry 时，`WalletDao.remove` 在事务内删除该条目的 `account_bindings`、`profile_entries` 和 `entries` 行，以及无引用的卡面和图片。
- 对应的 FinancialAccount、BalanceSnapshot 和 Transaction 全部保留。
- 删除后该账户不再有绑定，因此不会进入 Profile 汇总。

Profile 删除由外键级联清理账户、绑定和事件。Phase 2.1 没有 Profile 删除 UI。

## 7. 多币种与 Profile 汇总

- 每个账户只有一个币种，账户内所有事件必须使用该币种。写入边界拒绝不匹配的币种。
- Profile 汇总按币种分组，不把不同币种直接相加。不同币种的合计需要汇率来源，属于后续阶段。
- 同币种转账可以配对；跨币种转账、跨币种费用和汇率快照不在 Phase 2。
- 金额输入按币种小数位解析，超过小数位的输入被拒绝，不做隐式四舍五入。

`ProfileBalanceSummary` 是纯服务，签名如下：

```kotlin
fun compute(
    accounts: List<FinancialAccount>,
    balanceOf: (FinancialAccount) -> Money
): Map<String, Money>
```

规则：

- 按 `FinancialAccount.id` 去重。同一账户绑定多张 WalletEntry 只贡献一次。
- 排除 `archived = true` 的账户，并且不为归档账户调用余额查询。
- 按 `currencyCode` 分组，同币种相加，不同币种分别返回。
- 余额查询结果的币种必须等于账户币种，否则抛出 `CurrencyMismatchException`。
- 返回按币种代码排序的 Map。

Repository 的 `summary(profileId, at)` 先校验 Profile 为 `MANUAL`，再读取去重后的活跃账户，预取各账户余额，最后交给纯服务汇总。

顶栏总额不累加卡片金额。ViewModel 从当前 Profile 的绑定和当前远程连接读取原始账户金额，用 `(来源, Profile, 远程连接, accountId)` 去重；同一账户被多张可见卡面绑定时只计一次。随后先按原币种求和，再把各币种总额折算为全局主要币种。单卡显示币种不参与顶栏计算。隐藏余额时不计算；卡片可在详情页关闭「计入总额统计」，该卡的账户来源会被跳过，但同一账户若仍被其他计入的卡片绑定，仍只计一次；归档账户排除；任一参与账户不可用或缺少汇率时显示明确提示，而不是省略该项后给出“完整”总额。

## 8. Repository 与 Provider 边界

`com.shettydev.cardfolio.finance` 只暴露领域类型、`suspend` 和 `Flow`，不暴露 Room 实体、DAO、Cursor 或 Context。

```kotlin
interface FinancialAccountRepository {
    fun observeAccounts(profileId: String): Flow<List<FinancialAccount>>
    suspend fun accounts(profileId: String): List<FinancialAccount>
    suspend fun account(profileId: String, accountId: String): FinancialAccount?
    suspend fun createAccount(profileId: String, name: String, category: AccountCategory, kind: AccountKind, currencyCode: String): FinancialAccount
    suspend fun archiveAccount(profileId: String, accountId: String)
    suspend fun deleteAccountAndLedger(profileId: String, accountId: String)
}

interface BalanceEventRepository {
    fun observeSnapshots(profileId: String, accountId: String): Flow<List<BalanceSnapshot>>
    fun observeTransactions(profileId: String, accountId: String): Flow<List<Transaction>>
    suspend fun balance(profileId: String, accountId: String, at: Instant): Money
    suspend fun addSnapshot(...): BalanceSnapshot
    suspend fun addTransaction(...): Transaction
    suspend fun updateTransaction(...): Transaction
    suspend fun deleteTransaction(profileId: String, accountId: String, transactionId: String)
}

interface AccountBindingRepository {
    fun observeBinding(profileId: String, entryId: String): Flow<AccountBinding?>
    suspend fun binding(profileId: String, entryId: String): AccountBinding?
    suspend fun bind(profileId: String, entryId: String, accountId: String): AccountBinding
    suspend fun unbind(profileId: String, entryId: String)
    suspend fun boundAccounts(profileId: String): List<FinancialAccount>
    suspend fun summary(profileId: String, at: Instant): Map<String, Money>
}
```

写入边界校验：

- `createAccount` 校验 Profile 为 `MANUAL`、名称非空、币种合法。写入的币种代码与校验后的 ISO 4217 代码一致。
- 事件写入校验 Profile 为 `MANUAL`、账户属于该 Profile、金额币种等于账户币种。
- `setBindings`/`bind` 校验 Profile 为 `MANUAL`、WalletEntry 属于该 Profile、账户属于该 Profile。新增账户若已绑定当前 Profile 的其他卡面，在同一事务内抛出 `DuplicateBindingException` 并给出账户与卡片名称；只有确认集合与当前冲突完全一致时才继续写入。已有绑定不因普通编辑被清除。
- 所有时间戳通过 `java.time.Clock` 注入，测试使用固定或可变的 Clock。ID 使用 UUID。
- 时间戳写入前截断到毫秒，保证领域对象与数据库往返一致。

Provider 边界保留到后续阶段：

```kotlin
interface BalanceProvider {
    fun observe(profileId: String): Flow<ProfileBalances>
    suspend fun refresh(profileId: String): Result<ProfileBalances>
}
```

`ManualBalanceProvider` 从 Repository 读取事件并调用 `BalanceCalculator`。`WealthfolioBalanceProvider` 在 Phase 3 读取远程账户和缓存，返回同样的 `ProfileBalances`。CardFace 渲染器只接收 `Money` 或格式化后的文本，不接收 Provider。

## 9. Room Schema 与迁移

当前版本是 v3。`exportSchema = true`，schema JSON 提交在 `app/schemas/com.shettydev.cardfolio.WalletDatabase/3.json`。

### v2 → v3

```sql
ALTER TABLE `profiles` ADD COLUMN `sourceType` TEXT NOT NULL DEFAULT 'MANUAL';

CREATE TABLE IF NOT EXISTS `financial_accounts` (
  `id` TEXT NOT NULL,
  `profileId` TEXT NOT NULL,
  `name` TEXT NOT NULL,
  `category` TEXT NOT NULL,
  `kind` TEXT NOT NULL,
  `currencyCode` TEXT NOT NULL,
  `sourceType` TEXT NOT NULL,
  `archived` INTEGER NOT NULL DEFAULT 0,
  `createdAt` INTEGER NOT NULL,
  `updatedAt` INTEGER NOT NULL,
  PRIMARY KEY(`id`),
  FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
);
CREATE UNIQUE INDEX IF NOT EXISTS `index_financial_accounts_profileId_id`
  ON `financial_accounts` (`profileId`, `id`);

CREATE TABLE IF NOT EXISTS `account_bindings` (
  `profileId` TEXT NOT NULL,
  `entryId` TEXT NOT NULL,
  `accountId` TEXT NOT NULL,
  `createdAt` INTEGER NOT NULL,
  PRIMARY KEY(`profileId`, `entryId`),
  FOREIGN KEY(`profileId`, `entryId`) REFERENCES `profile_entries`(`profileId`, `entryId`) ON UPDATE NO ACTION ON DELETE CASCADE,
  FOREIGN KEY(`profileId`, `accountId`) REFERENCES `financial_accounts`(`profileId`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS `index_account_bindings_profileId_accountId`
  ON `account_bindings` (`profileId`, `accountId`);

CREATE TABLE IF NOT EXISTS `balance_snapshots` (
  `id` TEXT NOT NULL,
  `accountId` TEXT NOT NULL,
  `occurredAt` INTEGER NOT NULL,
  `recordedAt` INTEGER NOT NULL,
  `signedAmountMinor` INTEGER NOT NULL,
  `currencyCode` TEXT NOT NULL,
  `description` TEXT NOT NULL DEFAULT '',
  `note` TEXT NOT NULL DEFAULT '',
  `createdAt` INTEGER NOT NULL,
  `updatedAt` INTEGER NOT NULL,
  `deletedAt` INTEGER,
  PRIMARY KEY(`id`),
  FOREIGN KEY(`accountId`) REFERENCES `financial_accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS `index_balance_snapshots_accountId_occurredAt_recordedAt`
  ON `balance_snapshots` (`accountId`, `occurredAt`, `recordedAt`);

CREATE TABLE IF NOT EXISTS `transactions` (
  `id` TEXT NOT NULL,
  `accountId` TEXT NOT NULL,
  `occurredAt` INTEGER NOT NULL,
  `recordedAt` INTEGER NOT NULL,
  `signedAmountMinor` INTEGER NOT NULL,
  `currencyCode` TEXT NOT NULL,
  `kind` TEXT NOT NULL,
  `category` TEXT NOT NULL DEFAULT '',
  `description` TEXT NOT NULL DEFAULT '',
  `externalId` TEXT,
  `transferGroupId` TEXT,
  `createdAt` INTEGER NOT NULL,
  `updatedAt` INTEGER NOT NULL,
  `deletedAt` INTEGER,
  PRIMARY KEY(`id`),
  FOREIGN KEY(`accountId`) REFERENCES `financial_accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS `index_transactions_accountId_occurredAt_recordedAt`
  ON `transactions` (`accountId`, `occurredAt`, `recordedAt`);
CREATE UNIQUE INDEX IF NOT EXISTS `index_transactions_accountId_externalId`
  ON `transactions` (`accountId`, `externalId`);
```

SQLite 的唯一索引允许多个 NULL，因此手工交易可以没有 `externalId`，导入交易按 `(accountId, externalId)` 去重。遇到同一 `externalId` 的软删除记录时，导入应恢复并更新该行，而不是插入新行。

保留 `MIGRATION_1_2`，新增 `MIGRATION_2_3`。应用和所有打开真实钱包数据库的测试、性能夹具都注册两个迁移。没有 destructive migration。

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

## 10. 关键不变量

1. WalletEntry 不是账户；CardFace 不依赖账户或余额。
2. 一个 FinancialAccount 只属于一个 Profile；账户、事件和绑定都以 Profile 为范围。
3. 绑定两端必须属于同一个 Profile，数据库复合外键负责保证。
4. 同一张 WalletEntry 在同一个 Profile 最多绑定一个账户；一个账户可绑定多张 WalletEntry。
5. 资产汇总按 `accountId` 去重，按币种分组，排除归档账户。
6. 余额是派生值，没有可写的权威余额字段；修改事件后重新计算。
7. 快照是显式基线；只有快照之后的交易影响快照之后的余额。快照时刻的交易已经包含在快照内。
8. 事件金额是 Long 最小单位加币种，不使用浮点。
9. 账户内事件币种必须一致；跨币种不求和。
10. 远程和本地账户在同一 Profile 不混用；Phase 2.1 的 Repository 只接受 `MANUAL` Profile。
11. 删除 WalletEntry 不删除账户或余额事件；删除账户必须使用显式硬删除方法。
12. 账户 `kind` 不参与余额符号计算。

## 11. 测试策略与结果

测试命令：

```sh
JAVA_HOME=/home/shetty/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 \
ANDROID_HOME=/home/shetty/Android/Sdk \
ANDROID_SERIAL=emulator-5554 \
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:connectedDebugAndroidTest --no-daemon
```

当前结果：

- 单元测试 35 个，全部通过。原有 7 个测试保留。
- 仪器测试 28 个，全部通过。原有 14 个测试保留。
- 测试运行设备为 `emulator-5554`。

单元测试覆盖：

- `Money`：USD 两位小数、JPY 零位小数、少量小数位、非法输入、超额小数位、未知币种、解析与运算溢出、同币种四则、跨币种异常、格式化。
- `BalanceCalculator`：无快照、当前与历史余额、快照前与快照后、多快照、同刻快照与交易、同刻多快照确定性、回填、编辑、软删除、乱序输入、币种不匹配、资产与负债不翻转符号。
- `ProfileBalanceSummary`：按账户去重、同币种求和、不同币种分组、排除归档、空账户、余额币种不匹配。

仪器测试覆盖：

- v1 → v2 → v3 连续迁移保留卡片、顺序、裁剪默认值和 Profile。
- v2 → v3 迁移保留卡片、顺序、裁剪参数、Profile 名称与布局，创建账户和交易后可读取余额。
- 账户和事件跨数据库关闭与重开后持久化，当前和历史余额正确。
- 跨 Profile 绑定被拒绝。
- 同一账户绑定多张 WalletEntry 时汇总只计一次。
- 重复绑定替换原账户。
- 删除 WalletEntry 只移除绑定，账户和事件保留。
- 删除账户级联删除绑定、快照和交易。
- 交易软删除和编辑后余额重算。
- 归档账户保留事件但退出汇总。
- Wealthfolio Profile 拒绝账户、余额、绑定和汇总操作。
- Profile 隔离、币种写入校验。

迁移测试说明：仓库历史上没有提交 v1 和 v2 的 schema JSON，因此测试用原始 SQLite DDL 构造 v1 和 v2 数据库，再让 Room 执行真实迁移。v3 schema JSON 已提交。迁移测试断言数据保留、表和索引存在，并通过 Repository 在迁移后的数据库上创建账户和交易，验证实体映射可用。`MIGRATION_2_3` 的 SQL 与导出的 `3.json` 逐列一致。

## 12. 分步实施状态（2026-11-12 更新）

1. 已实现：Room v3 实体、`MIGRATION_2_3`、schema 导出和迁移测试；当前 schema 为 v15。
2. 已实现：`Money` 和 `BalanceCalculator`，纯单元测试。
3. 已实现：账户、事件、绑定 Repository，Profile 隔离和约束测试。
4. 已实现：`BalanceProvider` 及 `ManualBalanceProvider`、`WealthfolioBalanceProvider`，`WalletViewModel` 消费统一余额流。
5. 已实现：账户管理、绑定、余额显示、全局隐藏、账户卡、账本历史，以及通过 `SavedStateHandle` 恢复账户/账本编辑草稿。
6. 已实现：Wealthfolio REST/MCP 连接、远程账户映射、Room 缓存、刷新和远程卡面绑定。服务端仍限制 MCP 50 条无分页、信用卡欠款和仅 OIDC 登录，见 `docs/integrations/wealthfolio.md`。

## 13. 未决事项

- 隐藏卡面是否应从资产汇总排除。当前选择不排除，避免隐藏操作改变总资产；如果产品需要排除，增加显式设置。
- 余额历史是否需要每日物化点。当前按事件时间按需计算；事件数量大时再增加缓存表。
- 事件编辑是否需要完整审计历史。当前用软删除和 `updatedAt` 保证可重算，不保留每次修改的完整版本。
- 跨币种转账和汇率来源不属于 Phase 2，需要单独设计。
- 快照编辑和快照软删除的 Repository API 尚未提供；余额引擎已支持忽略软删除快照。

## Phase 2.2.1：账户管理

Room v4 在 `financial_accounts` 增加非空 `note`，v3→v4 迁移保留账户、事件和绑定。已有事件的账户不能更改币种。账户归档后禁止新增快照、交易和绑定，恢复后可重新使用；历史仍可查询。快照修改和撤销按 Profile 与账户校验并在事务中执行。余额与汇总通过精确加法检测溢出。

账户界面使用 ViewModel 管理列表、详情、编辑和保存状态；卡片绑定由本地 Repository 维护。账户显示使用余额计算器，不在卡面上显示余额。数据库独立实例启用多实例失效通知，使账户和绑定变化同步到界面。

本阶段当时不提供交易编辑界面、卡面余额覆盖层或远程连接；这些能力已在后续阶段实现。账户编辑草稿现在通过 `SavedStateHandle` 跨进程死亡恢复。

## Phase 2.2.2：Manual 余额管理

账户详情可进入余额与历史页面，使用既有快照和交易 Repository 写入事件。收入和支出分别转换为正、负金额，调整保留输入符号。查询和预览使用 BalanceCalculator，快照发生时刻的交易不计入快照之后。归档账户的事件新增、修改和撤销均被 Repository 拒绝。Room schema 仍为 v4。

时间以设备本地时区输入，格式为 `yyyy-MM-dd HH:mm:ss`。歧义或不存在的本地时间会被拒绝。账本草稿由 ViewModel 保留，并已通过 `SavedStateHandle` 在进程终止后恢复。

### Wealthfolio 卡包中的本地账本

Wealthfolio Profile 中未绑定远程账户的卡片可以创建本地 Manual 账户，并用同一套快照与交易账本管理余额。本地账户创建与卡片绑定在同一事务内完成；Repository 在写入前检查当前选中连接是否已为该卡片绑定远程账户。远程绑定存在时，本地账本保留并可读，但新增、修改和撤销均被拒绝，卡面余额与总额优先使用远程账户；本地账户本身仍可在余额页删除，删除会一并移除账本与全部卡片绑定。后续绑定远程账户后若要继续编辑，需要先解除该卡片的远程绑定。本地账本随 `.cardfolio` 备份导出；本地账本与远程绑定可以同时保存，显示时远程优先。

## Phase 2.2.3：已实现（记录）

Room v5 为 profile_entries 增加默认关闭的 showBalance，v4→v5 保留已有数据。默认 Profile 的余额展示由 ViewModel 批量订阅账户、绑定和事件，并通过 BalanceCalculator 计算；渲染组件不访问数据库。DataStore 保存全局隐藏偏好，隐藏优先于单卡设置。Android 13 及以上禁用最近任务截图；旧版在展示金融页面或余额时启用 FLAG_SECURE。

跨进程测试使用独立测试数据库，验证已保存账户、绑定、快照、交易和计算结果；账户与账本编辑草稿现在通过 `SavedStateHandle` 恢复。支持 Manual Profile 的创建、切换、重命名和删除。余额查询失败显示不可用并提供重试入口。`BalanceProvider` 已由 Manual 和 Wealthfolio 两种实现接入。

验证记录：API 37 模拟器 Debug 构建、35 项单元测试和 40 项仪器测试通过；PJF110 上账户绑定、余额显示和全局隐藏交互测试通过。真机测试使用唯一测试账户和卡面并在结束时删除；未覆盖多 Profile、Account Card 或三种布局的完整人工验收。跨进程验收使用独立数据库与两次仪器进程，中间强制停止并重新启动应用。

### 卡片素材库与账户卡（进行中）

从当前卡包移除只删除 profile_entries 成员及级联绑定。素材库保留条目和图片，允许再次加入；永久删除在事务内清理所有成员和绑定，不删除账户及账本，成功提交后清理无引用图片。账户详情可基于已有账户创建模板卡，条目和绑定在同一事务中保存。当前 Profile ID 通过 DataStore 保存；每个 Profile 对应独立钱包、账户和账本 ViewModel，切换期间显示加载状态。账户卡也可在新建账户时创建。

### Profile 切换的边界

Profile 管理只从钱包首页进入；切换前检查钱包写入是否完成，账户和账本编辑器不提供切换入口。切换时隐藏钱包，按 Profile ID 使用独立的 ViewModel，避免旧 Profile 的订阅结果进入新界面。数据库中 account_bindings 的复合外键约束成员关系和账户归属。删除非默认 Profile 会级联删除其账户及账本，但全局卡片素材保留。

本轮验证：API 37 模拟器 Debug 构建、36 项单元测试和 48 项仪器测试通过。PJF110 上运行最终 APK 的 3 项仪器测试，覆盖 Profile 创建、重命名与删除、共享卡面不同账户余额、三种布局、隐藏余额和创建账户卡；另以两次仪器进程、中间强制停止并启动应用验证当前 Profile 恢复。测试使用唯一测试数据并在结束时清理、恢复此前选择和余额隐藏偏好。一次早先的真机运行因设备锁屏未能取得 Compose 界面，解锁后重跑通过。

仍需补充：余额查询流失败后点击重试的故障注入端到端测试；编辑提交与切换交错的并发压力测试；更广泛设备上的交互和性能验证。永久删除先提交数据库，再删除无引用图片；若进程恰在两步之间终止，可能留下孤立图片文件，不会删除仍被数据库引用的素材。
