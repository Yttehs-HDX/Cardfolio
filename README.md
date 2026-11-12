> 数据保护：卸载应用可能删除本地卡片与财务数据。备份默认未加密，也可选择密码加密；恢复会替换当前设备上的全部数据。请先导出并妥善保管备份和密码。不要对正式安装运行仪器测试。

卡包切换界面提供导出、预览和恢复；未加密文件包含敏感财务信息，建议选择密码加密。恢复会整体替换当前数据，远程连接恢复后需要重新认证。

# Cardfolio

Cardfolio 是离线 Android 私人卡面收藏应用，不提供支付或银行卡认证功能。Phase 1 已完成质量收尾，当前版本 v0.1.0 是本地 release candidate。Phase 2.2.2 增加 Manual 账户快照、交易和余额历史界面；Phase 2.2.3 支持 Manual Profile、共享卡面、账户卡、卡面余额和隐私开关；部分场景仍需进一步验收。

## 交互与卡面
- 卡片排序只在「设置 → 卡片排序」中长按拖动；主页和卡片详情不再提供排序手势或按钮。
- 新建卡片时可设置卡片类型（消费卡/账户卡/交通卡，可多选）、卡组织和每个卡组织各自的等级；最高两级等级带金色标记。已有卡片的这些信息在「编辑」页面中修改。编辑器支持文字大小与颜色、快速对齐、自由比例和圆角；图片卡支持裁剪与缩放。
- 主页左上角以钱包名称为标题、余额为副标题；点击余额副标题或卡面金额可切换余额显隐。卡包卡面不显示缓存/调试状态，远程连接与缓存状态保留在账户管理页面。

## 构建

需要 JDK 17、Android SDK Platform 36 和 Android SDK Build Tools。设置 `ANDROID_HOME` 或在本地的 `local.properties` 中指定 `sdk.dir`，然后运行：

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
# Connected tests are disabled pending sandbox verification
```

本机构建和单元测试命令如下。仪器测试和设备隔离尚未完成验证。

```sh
JAVA_HOME=/path/to/jdk17 \
ANDROID_HOME=/path/to/android-sdk \
./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon
```

测试覆盖金融领域、Room 迁移和 Compose 界面。Room schema JSON 位于 `app/schemas/com.cardfolio.app.WalletDatabase/18.json`。

Gradle connected 仪器测试入口已禁用。`tools/testing/install-sandbox.sh` 只接受显式指定的模拟器，且只安装独立的 sandbox 包。现有仪器测试会修改 sandbox 数据，只能在专用空白模拟器上运行。

构建隔离测试 APK 后，使用 `tools/testing/install-sandbox.sh <emulator-serial>` 安装，再使用 `tools/testing/run-sandbox-tests.sh <emulator-serial>` 运行。测试运行器要求目标为 sandbox 模拟器，且数据库、偏好和卡面目录为空。签名不匹配时安装脚本会停止。测试不会自动卸载或清除应用。

PJF110 真机验收使用独立的 `com.cardfolio.app.safetycheck`，通过 `-PcardfolioDeviceCheck=true` 构建 `assembleDevicecheck` 和 `assembleDevicecheckAndroidTest`。`tools/testing/install-devicecheck.sh` 仅接受已指定的设备，要求测试包不存在，安装后核对 APK 并运行测试。安装超时后应先核查包状态；脚本不会卸载或清除数据。

实验格式、限制及隐私说明见 [portable backup v1](docs/architecture/portable-backup-v1.md)。系统备份的限制和凭据排除规则见 [Android backup audit](docs/architecture/android-backup-audit.md)。

调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。设备测试需要已连接设备或运行中的模拟器。最低支持 Android 8.0（API 26）。

Release 构建支持可选签名和 R8 压缩。在项目根目录创建不纳入版本控制的 `keystore.properties`：

```properties
storeFile=/absolute/or/relative/path/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

四个字段都存在时，`./gradlew :app:assembleRelease` 会使用该签名并启用 R8/资源收缩；否则仍产出 unsigned APK。`*.jks`、`*.keystore` 和 `keystore.properties` 已在 `.gitignore` 中排除。

仓库的 Nix flake 提供最小空开发环境，运行 `nix develop` 进入。它不安装 JDK 或 Android SDK，构建前仍需自行提供这些工具。

## 当前功能

- 系统图片选择器导入卡面，并复制到应用私有目录；新增卡片也可以不选择图片，改用 Material 风格预设卡面。
- 新建、编辑和删除条目，设置名称、描述、分类、裁剪或适配、比例和圆角。预览支持双指缩放、拖动与重置，裁剪参数会保存，原图不被修改。
- 绑定账户的卡面可显示无底色账户名称和金额，默认名称在左下角、金额在右下角。编辑卡面时可分别关闭名称或金额，直接在预览中拖动两段文字调整位置，并可恢复默认位置。
- 一张卡片可以同时绑定多个 Manual 或 Wealthfolio 账户并合计余额；每张卡可选择合计币种。同币种直接精确相加，多币种通过 Frankfurter 的欧洲央行参考汇率折算；无汇率时按币种分开展示，不伪造总额。
- 每个 Profile 独立保存名称、卡片顺序、余额显示设置及 Stack、Grid、Carousel 布局。
- 点击卡片打开详情；详情页轻点卡面即可翻转，再点翻回。右上角菜单提供编辑、绑定账户和从卡包移除；名称、描述与分类、卡片信息分别以两张卡片展示。编辑页面可在「选择图片」旁恢复默认卡面。Stack 以垂直堆叠展示：一张卡片占据前景并完整显示，其余卡片压在其后，每张只露出底部一条边缘；向上拖动前景卡片时下一张从堆叠中逐渐露出，松手后停在最近的一张。一次拖动可以连续穿过几张卡片，向下拖动则返回；点击露出的边缘可直接切换到该卡片。卡片顺序也可以在详情页用上下按钮调整。Stack 和 Grid 顶部保留一点列表留白，卡片不会贴顶；顶部边缘会渐隐，滚动或滑动时叠加模糊，避免卡片在裁切处生硬消失；Android 12 以下只保留渐隐。Grid 列表底部也保留空间，最后一张卡片不会贴底。
- 支持 Android 预测性返回手势：设置、账户列表、账户详情/编辑、账本列表/记录编辑、备份、远程卡包设置与卡片编辑器都会随手指回退，松手后完成返回；卡片详情在入场动画结束后由同一手势驱动卡面与卡包的过渡，入场动画尚未结束时按普通返回处理。
- 备份可导出为 `.cardfolio` 文件，默认未加密，也可使用密码加密；加密使用 AES-256-GCM 和 PBKDF2-HMAC-SHA256，密码不保存在应用中，丢失后无法恢复。恢复前验证容器、记录和图片，然后整体替换当前工作区。远程连接凭据不进入备份，恢复后需要重新认证。
- 账户详情提供快照、收入、支出、调整和历史余额查询。
- 设置中可切换跟随系统、浅色或深色主题；配色方案提供跟随系统壁纸，以及青玉、靛蓝、梅红、石板、赭石、墨色六种品牌配色。界面使用 Material 3 的角色、列表项、卡片和系统栏边到边布局。
- 顶栏左上角显示当前卡包可见卡面余额的总金额；多币种时显示“多币种”，隐藏余额时显示“余额已隐藏”。卡包切换、新建卡片、刷新和设置收进一个溢出菜单，卡片样式切换保留在顶栏。
- 设置中的“切换卡包”可直接打开卡包选择；账户管理仍负责创建、编辑和绑定账户。

收藏卡面和 Manual Profile 可离线使用；Wealthfolio Profile 需要网络权限。图片选择器的可用格式由系统提供，应用不会请求相册的完整访问权限。

要使用 Wealthfolio REST，在卡包列表选择“添加 Wealthfolio”，输入服务器地址和实例密码，获取并选择远程 Profile；受锁保护的 Profile 还需要其密码或恢复码。已有 Wealthfolio 卡包可在账户管理的“选择远程 Profile”中添加 REST 连接。服务器账户和卡面绑定分开管理，切换连接后需选择对应账户。

## 数据和架构

Compose 界面通过 ViewModel 操作 Repository。Room v18 存储卡面、钱包条目、Profile、Profile 与条目的关联，以及 `financial_accounts`、`account_bindings`、`balance_snapshots`、`transactions`。卡面与账户无关，排序、可见性和合计币种保存在关联表；账户信息的显隐、归一化位置、文字大小和文字颜色保存在 `faces` 表。DataStore 保存全局余额隐藏状态、当前 Profile 和汇率缓存。图片文件保存在应用私有目录，Coil 按显示尺寸加载。

金融领域位于 `com.cardfolio.app.finance`，包含 `Money`、`BalanceCalculator`、`ProfileBalanceSummary`、`BalanceProvider` 和 Repository 接口；Manual 与 Wealthfolio 余额分别由 `ManualBalanceProvider` 和 `WealthfolioBalanceProvider` 提供。Room 实体、DAO 和 Repository 实现位于 `com.cardfolio.app.finance.data`。金额使用 Long 最小单位和 ISO 4217 币种，不使用浮点。余额由最近快照加之后的交易重新计算，不存权威余额字段。账户汇总按账户去重、按币种分组并排除归档账户。

Manual 账本 Repository 只接受 Manual Profile，Wealthfolio 缓存独立保存。账户管理界面支持创建、编辑、归档、恢复和删除账户，以及账户与卡片的绑定。Manual Profile 的卡面可以选择显示绑定账户余额，并可全局隐藏。Wealthfolio Profile 支持 REST 密码会话或 MCP 只读令牌，绑定本地卡面，并保留上次成功缓存。REST 会话具有服务器账户的普通权限，应用只调用读取和必要认证接口。连接与协议限制见 [集成文档](docs/integrations/wealthfolio.md)，本地账本见 [架构文档](docs/architecture/phase2.md)。

账户详情可以添加默认模板账户卡。卡片从当前卡包移除后仍保存在素材库，可重新加入；素材库支持确认后永久删除，账户和账本不会随卡片删除。

## 已知限制

- 列表中的图片按视口尺寸解码；卡片详情和编辑器会按缩放级别提升到 2560px 上限，超过后仍可能模糊。列表内的高倍缩放不提升解码，以避免多张卡片同时占用大量内存。
- Stack 的连续翻页、取消和点击边缘切换在 PJF110 有自动化覆盖，仍需要检查其他屏幕尺寸、刷新率和复杂连续操作。
- 保存进行中旋转设备会保持禁用状态；进程被系统终止时，未提交的编辑内容会丢失，已提交的数据不受影响。
- 多 Profile 的编辑与切换交错场景尚需更广泛的并发压力测试；余额查询失败后的重试尚未进行故障注入端到端测试。
- 账户改名会刷新仍与旧模板像素一致的生成账户卡，并改用新的图片路径避免缓存旧图；如果图片已被自定义，则保留自定义图片，避免覆盖用户素材。
- 卡面账户信息的显隐和位置属于卡面本身，同一卡面被多个条目或 Profile 复用时共享同一布局。Stack 中只有前景卡片完整显示，堆叠在后的卡片只露出底部条带并覆盖深色蒙层，避免账户信息抢走焦点，这是预期行为；切换前景卡片后该卡片的信息完整可见。图片卡面使用白色文字和阴影，极亮的卡面图片上对比度可能不足。
- 多账户合计的汇率来自 Frankfurter 的欧洲央行参考汇率，仅供展示参考；请求只包含币种代码，不包含账户或金额。汇率缓存 24 小时，离线时使用上次缓存并标注；没有缓存时显示各币种小计。不同币种的卡片需要先选择合计币种。远程卡片只使用当前选中的远程连接，其他连接的绑定会保留但不会参与显示。
- 卸载应用会删除应用私有数据。操作中断可能留下未引用的图片文件。
- 恢复是整体替换而不是合并；事务失败时原数据保持不变。恢复会在修改前写入恢复日志，先写入偏好再替换数据：偏好写入失败会在替换前中止，事务失败会回滚偏好。中断后下次启动会清理未引用的图片、被替换连接的凭据，并根据是否已提交恢复或回滚偏好。日志损坏或磁盘持续写入失败时无法自动完成，需要重新恢复。导入接受数据 schema 10–18。
- 不启用 Android 自动备份（`allowBackup=false`），也没有定时备份；请手动导出并保管备份。加密备份的密码丢失后无法恢复。
- 仓库不包含 release keystore；提供本地 `keystore.properties` 后 `assembleRelease` 会签名并启用 R8，否则只能产出 unsigned APK。
- 账户与账本编辑草稿在配置变更和进程终止后通过 `SavedStateHandle` 恢复；保存中的瞬时进度不持久化。余额由 `BalanceProvider` 的 Manual/Wealthfolio 实现提供。
- Wealthfolio MCP 账户列表最多返回 50 条且无分页；页面会提示截断。REST 可读取完整账户列表，并显示完整估值中的原币现金或不含现金的投资市值；信用卡欠款仍不可用。REST 响应超过 2 MB 会被拒绝，账户搜索仅覆盖本地已加载数据。MCP 未提供 Profile 列表或身份回显，需填写并核对 ID。REST 密码登录不支持仅启用 OIDC 的服务器。

## 真机验收清单

Phase 1 RC 的独立审查、PJF110 验收和性能记录见 [验收报告](docs/quality/2026-11-07-phase1-acceptance.md)。性能原始记录在 `docs/performance/2026-11-07-rc/`，复现脚本是 `tools/performance/measure-pjf110.sh`。它是 Debug 构建的单设备采样，不是发布构建的性能结论。

- 从系统图片选择器导入不同宽高比的 PNG、JPEG、WebP 和大尺寸图片。缩放、平移、保存、退出并重新编辑，确认预览和卡面一致。
- 在 Stack 中上下滑动，确认一次拖动可以连续穿过几张卡片并在松手后停在最近的一张；检查拖动中断、快速连续滑动、第一张和最后一张的边界，以及卡片数量较多时的表现。点击露出的边缘应直接切换。在详情页用上下按钮调整顺序后重启应用，确认顺序。
- 分别检查 Grid 和 Carousel 的选择、编辑和返回。旋转设备并确认编辑内容仍在。
- 使用包含真实图片的卡包，在目标设备的目标刷新率下采集帧耗时和卡顿数据。分别记录卡片数量、图片大小、构建类型、操作步骤、帧数和刷新率。占位卡片的单次测试不能代表真实图片的性能。
