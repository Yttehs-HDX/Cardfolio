> 数据保护：卸载应用可能删除本地卡片与财务数据。备份默认未加密，也可选择密码加密；恢复会替换当前设备上的全部数据。请先导出并妥善保管备份和密码。不要对正式安装运行仪器测试。

卡包切换界面提供导出、预览和恢复；未加密文件包含敏感财务信息，建议选择密码加密。恢复会整体替换当前数据，远程连接恢复后需要重新认证。

# Cardfolio

Cardfolio 是离线 Android 私人卡面收藏应用，不提供支付或银行卡认证功能。Phase 1 已完成质量收尾，当前版本 v0.1.0 是本地 release candidate。Phase 2.2.2 增加 Manual 账户快照、交易和余额历史界面；Phase 2.2.3 支持 Manual Profile、共享卡面、账户卡、卡面余额和隐私开关；部分场景仍需进一步验收。

## 交互与卡面
- 卡片排序只在「设置 → 卡片排序」中长按拖动；每行左侧显示卡面缩略图，主页和卡片详情不再提供排序手势或按钮。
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

测试覆盖金融领域、Room 迁移和 Compose 界面。Room schema JSON 位于 `app/schemas/com.shettydev.cardfolio.WalletDatabase/21.json`。

Gradle connected 仪器测试入口已禁用。`tools/testing/install-sandbox.sh` 只接受显式指定的模拟器，且只安装独立的 sandbox 包。现有仪器测试会修改 sandbox 数据，只能在专用空白模拟器上运行。

构建隔离测试 APK 后，使用 `tools/testing/install-sandbox.sh <emulator-serial>` 安装，再使用 `tools/testing/run-sandbox-tests.sh <emulator-serial>` 运行。测试运行器要求目标为 sandbox 模拟器，且数据库、偏好和卡面目录为空。签名不匹配时安装脚本会停止。测试不会自动卸载或清除应用。

PJF110 真机验收使用独立的 `com.shettydev.cardfolio.safetycheck`，通过 `-PcardfolioDeviceCheck=true` 构建 `assembleDevicecheck` 和 `assembleDevicecheckAndroidTest`。`tools/testing/install-devicecheck.sh` 仅接受已指定的设备，要求测试包不存在，安装后核对 APK 并运行测试。安装超时后应先核查包状态；脚本不会卸载或清除数据。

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

### CI 发布构建

`.github/workflows/release.yml` 在推送 `v*` 标签时运行单元测试、构建签名的 release APK，并把 APK 与 SHA-256 校验文件附加到同名 GitHub Release。每次发布包含 4 个按 ABI 拆分的 APK（`arm64-v8a`、`armeabi-v7a`、`x86`、`x86_64`）和一个 `universal` APK，文件名形如 `Cardfolio-v0.1.1-arm64-v8a.apk`。标签必须是 `v1.2.3` 或 `v1.2.3-rc1` 形式：CI 去掉前缀 `v` 作为 `versionName`，并按 `major * 1_000_000 + minor * 1_000 + patch` 生成 `versionCode`（`v0.2.0` → `2000`）。

在仓库 Settings → Secrets and variables → Actions 中添加：

| Secret | 内容 |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | `base64 -w0 release.jks` 的输出 |
| `RELEASE_STORE_PASSWORD` | keystore 密码 |
| `RELEASE_KEY_ALIAS` | key alias |
| `RELEASE_KEY_PASSWORD` | key 密码 |

推送标签即可触发：

```sh
git tag -a v0.2.0 -m "Cardfolio v0.2.0"
git push origin v0.2.0
```

四个 secret 缺任意一个时工作流会在构建前失败，不会发布未签名 APK。CI 生成的 `keystore.properties` 与 `release.jks` 只存在于 runner 上。本地 `keystore.properties` 以及 `-PcardfolioVersionName` / `-PcardfolioVersionCode` 覆盖仍然可用；默认本地构建只产出单一 universal APK，传入 `-PcardfolioAbiSplits=true` 可生成与 CI 相同的 ABI 拆分产物。

仓库的 Nix flake 提供最小空开发环境，运行 `nix develop` 进入。它不安装 JDK 或 Android SDK，构建前仍需自行提供这些工具。

## 当前功能

- 系统图片选择器导入卡面，并复制到应用私有目录；新增卡片也可以不选择图片，改用 Material 风格预设卡面。
- 新建、编辑和删除条目，设置名称、描述、提供方、类型、消费币种、裁剪或适配、比例和圆角；卡片名称允许重复。提供方输入时联想已有值；类型固定为借记卡、信用卡或预付卡；消费币种可多选，也可设为「自动」跟随该卡自己的余额显示币种，只作为卡片信息展示，不影响账户绑定或余额。预览支持双指缩放、拖动与重置，裁剪参数会保存，原图不被修改。
- 绑定账户的卡面可显示无底色账户名称和金额，默认名称在左下角、金额在右下角。编辑卡面时可分别关闭名称或金额，直接在预览中拖动两段文字调整位置，并可恢复默认位置。
- 一张卡片可以同时绑定多个 Manual 或 Wealthfolio 账户；账户币种由账户或上游数据决定。同一账户再绑定到当前卡包的其他卡片时会列出冲突账户和已绑定卡片，取消不写入任何改动，确认后才允许重复绑定；既有绑定不会自动清除。每张卡使用自己的余额显示币种折算卡面大号余额与详情页金额，不再回退「设置 → 主要币种」；旧数据尚未显式设置时先按当前余额最大的已绑定账户币种取值。详情页按币种列出原币余额和折合金额；顶栏总额按账户身份去重，同一账户只计算一次，再按原币汇总并折算主要币种。汇率来自免费的 Frankfurter 欧洲央行参考汇率，缺失或账户不可用时明确提示，不伪造完整总额。详情页菜单可逐卡切换「计入总额统计」，关闭后该卡的余额照常显示，但不再参与顶栏总额。
- 每个 Profile 独立保存名称、卡片顺序、余额显示设置及 Stack、Grid、Carousel 布局。Carousel 底部使用手机主屏幕式圆点指示当前卡片；卡片较多时圆点窗口随当前页滑动，不显示页码。
- 卡片素材库支持按名称、提供方、分类或描述搜索；设置中的「关于」进入独立页面，展示版本、构建类型、包名与数据安全说明。
- 卡片编辑器按基本信息、卡类型与币种、图片、余额显示和卡面版式分组，预览区使用裁切标记的工作台样式。卡片币种必须选择，用于卡面大号余额折算；消费币种可多选，也可设为「自动」跟随卡片币种，对所有卡片类型都可设置，并在详情页显示；仍只作为卡片信息展示，不影响账户绑定或余额。
- 点击卡片打开详情；详情页轻点卡面即可翻转，再点翻回。翻转后的背面显示绑定的 Wealthfolio REST 账户历史余额曲线，默认近一年，可切换 1 天/1 周/1 月/3 月/1 年；曲线按账户原币每日总估值（含现金）绘制，触点可查看日期和金额。同币种多账户只在共同完整日期合计，跨币种分开展示，不补零或做历史汇率折算。Manual 账户、MCP 连接和信用卡不生成曲线，并明确说明原因；每次翻面只读取一次，失败可重试。开启「隐藏余额」时背面只显示已隐藏提示，不发起请求。右上角菜单提供编辑、绑定账户和从卡包移除；名称、描述、提供方、类型、消费币种与卡片信息合并在同一张“卡片信息”中展示。编辑页面可在「选择图片」旁恢复默认卡面。Stack 以垂直堆叠展示：一张卡片占据前景并完整显示，其余卡片压在其后，每张只露出底部一条边缘；向上拖动前景卡片时下一张从堆叠中逐渐露出，松手后停在最近的一张。一次拖动可以连续穿过几张卡片，向下拖动则返回；点击露出的边缘可直接切换到该卡片。卡片顺序也可以在详情页用上下按钮调整。Stack 和 Grid 顶部保留一点列表留白，卡片不会贴顶；顶部边缘会渐隐，滚动或滑动时叠加模糊，避免卡片在裁切处生硬消失；Android 12 以下只保留渐隐。Grid 列表底部也保留空间，最后一张卡片不会贴底。
- 支持 Android 预测性返回手势：设置、账户列表、账户详情/编辑、账本列表/记录编辑、备份、远程卡包设置与卡片编辑器都会随手指回退，松手后完成返回；卡片详情在入场动画结束后由同一手势驱动卡面与卡包的过渡，入场动画尚未结束时按普通返回处理。
- 备份可导出为 `.cardfolio` 文件，默认未加密，也可使用密码加密；加密使用 AES-256-GCM 和 PBKDF2-HMAC-SHA256，密码不保存在应用中，丢失后无法恢复。恢复前验证容器、记录和图片，然后整体替换当前工作区。远程连接凭据不进入备份，恢复后需要重新认证。
- 账户详情提供快照、收入、支出、调整和历史余额查询。
- 卡片详情的溢出菜单提供「余额管理」：手动账户可在快照模式设置某一时刻的真实余额，或在交易模式录入收入和支出；两种模式共用同一账本，切换只改变显示，不清空或重复计算记录。金额按账户原币种保存并校验小数位，多个账户分别显示，不跨币种相加。Wealthfolio 账户使用同一入口但只读：显示当前选中连接的原币余额、上游更新时间和缓存时间，不向远程服务器写入，也不把缓存转换为本地账本。Wealthfolio 卡包中未绑定远程账户的卡片也可以在同一页创建本地账户，使用快照和交易账本；这些记录只保存在本机、不上传。卡片一旦绑定 Wealthfolio 账户，本地账本转为只读，卡面余额与历史优先使用远程账户。本地账户可在同一页删除：删除会移除账户、快照、交易以及所有卡片绑定，手动卡包与 Wealthfolio 卡包一致。
- 设置中可切换跟随系统、English (United States)、English (United Kingdom)、English (Australia)、简体中文（中国）、简体中文（新加坡）、繁體中文（台灣）、繁體中文（香港）、日本語、한국어、Español、Français 或 Deutsch；应用语言单独保存，Android 13 及以上同时写入系统「应用语言」设置，Android 8–12 通过应用内 locale 覆盖实现。英语基准资源位于 `values`，英式与澳式拼写覆盖位于 `values-en-rGB` / `values-en-rAU`；简体中文位于 `values-zh`，中国与新加坡共用简体资源并按 `zh-CN` / `zh-SG` 格式化；繁體中文分別位于 `values-zh-rTW` / `values-zh-rHK`；日本語、한국어、Español、Français、Deutsch 分别位于 `values-ja`、`values-ko`、`values-es`、`values-fr`、`values-de`。未覆盖的系统语言回退到英语。切换语言不会改动账户 ISO 币种、主要币种、卡面显示币种、备份格式或任何账本记录。
- 金额录入按当前应用语言的小数与分组格式解析，并严格校验分组位置，例如英语下 `1,23` 会被拒绝而不是读成 `123`；币种小数位仍由 ISO 4217 决定。日期时间按应用 locale 显示，时区使用设备时区；持久化、备份和网络协议继续使用规范的 ISO 代码与格式。
- 设置中可切换跟随系统、浅色或深色主题；配色方案提供跟随系统壁纸，以及青玉、靛蓝、梅红、石板、赭石、墨色六种品牌配色。界面使用 Material 3 的角色、列表项、卡片和系统栏边到边布局。
- 顶栏左上角显示当前卡包可见卡面余额的总金额：先按账户身份去重，再按原币种汇总，最后折算为主要币种相加；单卡显示币种不影响总额，隐藏余额时显示“余额已隐藏”，账户不可用或缺少汇率时明确提示。详情页菜单可逐卡关闭「计入总额统计」，关闭后只跳过该卡本次的账户来源；同一账户若仍被其他计入的卡片绑定，仍按去重规则计算一次。卡包切换、新建卡片、刷新和设置收进一个溢出菜单，卡片样式切换保留在顶栏。
- 卡包切换与重命名只由顶栏溢出菜单的卡包选择提供；设置不再重复这些入口，账户管理负责创建、编辑和绑定账户。

收藏卡面和 Manual Profile 可离线使用；Wealthfolio Profile 需要网络权限。图片选择器的可用格式由系统提供，应用不会请求相册的完整访问权限。

要使用 Wealthfolio REST，在卡包列表选择“添加 Wealthfolio”，输入服务器地址和实例密码，获取并选择远程 Profile；受锁保护的 Profile 还需要其密码或恢复码。已有 Wealthfolio 卡包可在账户管理的“选择远程 Profile”中添加 REST 连接。服务器账户和卡面绑定分开管理，切换连接后需选择对应账户。

## 数据和架构

Compose 界面通过 ViewModel 操作 Repository。Room v22 存储卡面、钱包条目、Profile、Profile 与条目的关联，以及 `financial_accounts`、`account_bindings`、`balance_snapshots`、`transactions`。卡面与账户无关，排序、可见性、消费币种（含自动标记）和余额显示币种保存在关联表；账户信息的显隐、归一化位置、文字大小和文字颜色保存在 `faces` 表。DataStore 保存全局余额隐藏状态、当前 Profile、主要币种和汇率缓存。图片文件保存在应用私有目录，Coil 按显示尺寸加载。

金融领域位于 `com.shettydev.cardfolio.finance`，包含 `Money`、`BalanceCalculator`、`ProfileBalanceSummary`、`BalanceProvider` 和 Repository 接口；Manual 与 Wealthfolio 余额分别由 `ManualBalanceProvider` 和 `WealthfolioBalanceProvider` 提供。Room 实体、DAO 和 Repository 实现位于 `com.shettydev.cardfolio.finance.data`。金额使用 Long 最小单位和 ISO 4217 币种，不使用浮点。余额由最近快照加之后的交易重新计算，不存权威余额字段。账户汇总按账户去重、按币种分组并排除归档账户。

Manual 账本 Repository 接受 Manual Profile；Wealthfolio Profile 中也允许本地账户，但仅限没有远程绑定的卡片，绑定远程账户后本地账本只读。Wealthfolio 缓存独立保存。账户管理界面支持创建、编辑、归档、恢复和删除账户，以及账户与卡片的绑定。Manual Profile 的卡面可以选择显示绑定账户余额，并可全局隐藏。Wealthfolio Profile 支持 REST 密码会话或 MCP 只读令牌，绑定本地卡面，并保留上次成功缓存。REST 会话具有服务器账户的普通权限，应用只调用读取和必要认证接口。连接与协议限制见 [集成文档](docs/integrations/wealthfolio.md)，本地账本见 [架构文档](docs/architecture/phase2.md)。

账户详情可以添加默认模板账户卡。卡片从当前卡包移除后仍保存在素材库，可重新加入；素材库支持确认后永久删除，账户和账本不会随卡片删除。

## 已知限制

- 列表中的图片按视口尺寸解码；卡片详情和编辑器会按缩放级别提升到 2560px 上限，超过后仍可能模糊。列表内的高倍缩放不提升解码，以避免多张卡片同时占用大量内存。
- Stack 的连续翻页、取消和点击边缘切换在 PJF110 有自动化覆盖，仍需要检查其他屏幕尺寸、刷新率和复杂连续操作。
- 保存进行中旋转设备会保持禁用状态；进程被系统终止时，未提交的编辑内容会丢失，已提交的数据不受影响。
- 多 Profile 的编辑与切换交错场景尚需更广泛的并发压力测试；余额查询失败后的重试尚未进行故障注入端到端测试。
- 账户改名会刷新仍与旧模板像素一致的生成账户卡，并改用新的图片路径避免缓存旧图；如果图片已被自定义，则保留自定义图片，避免覆盖用户素材。
- 卡面账户信息的显隐和位置属于卡面本身，同一卡面被多个条目或 Profile 复用时共享同一布局。Stack 中只有前景卡片完整显示，堆叠在后的卡片只露出底部条带并覆盖深色蒙层，避免账户信息抢走焦点，这是预期行为；切换前景卡片后该卡片的信息完整可见。图片卡面使用白色文字和阴影，极亮的卡面图片上对比度可能不足。
- 多账户合计的汇率来自免费的 Frankfurter 欧洲央行参考汇率，仅供展示参考；请求只包含币种代码，不包含账户或金额。汇率缓存 24 小时，需要折算时应用每 6 小时自动刷新一次；请求失败时继续使用缓存，缓存超过 24 小时后从 30 秒开始指数退避重试，最长 30 分钟一次；首次获取期间显示「正在获取汇率」，没有缓存且获取失败时显示各币种小计。卡面默认按设置中的主要币种折算，也可在卡片编辑中指定该卡的余额显示币种。远程卡片只使用当前选中的远程连接，其他连接的绑定会保留但不会参与显示。
- 卸载应用会删除应用私有数据。操作中断可能留下未引用的图片文件。
- 恢复是整体替换而不是合并；事务失败时原数据保持不变。恢复会在修改前写入恢复日志，先写入偏好再替换数据：偏好写入失败会在替换前中止，事务失败会回滚偏好。中断后下次启动会清理未引用的图片、被替换连接的凭据，并根据是否已提交恢复或回滚偏好。日志损坏或磁盘持续写入失败时无法自动完成，需要重新恢复。导入接受数据 schema 10–21；旧备份缺少的卡片支持币种、总额统计开关和主要币种字段分别按未设置、计入总额和未设置处理。
- 不启用 Android 自动备份（`allowBackup=false`），也没有定时备份；请手动导出并保管备份。加密备份的密码丢失后无法恢复。
- 仓库不包含 release keystore；提供本地 `keystore.properties` 后 `assembleRelease` 会签名并启用 R8，否则只能产出 unsigned APK。
- 账户与账本编辑草稿在配置变更和进程终止后通过 `SavedStateHandle` 恢复；保存中的瞬时进度不持久化。余额由 `BalanceProvider` 的 Manual/Wealthfolio 实现提供。
- Wealthfolio MCP 账户列表最多返回 50 条且无分页；页面会提示截断。REST 可读取完整账户列表，并显示完整估值中的原币现金或不含现金的投资市值；信用卡欠款仍不可用。REST 响应超过 2 MB 会被拒绝，账户搜索仅覆盖本地已加载数据。MCP 未提供 Profile 列表或身份回显，需填写并核对 ID。REST 密码登录不支持仅启用 OIDC 的服务器。
- 卡片背面的历史余额只使用 REST 的每日估值：MCP 历史工具只返回基础币种 `f64` 且没有完整性状态，因此不显示；Manual 账户和信用卡也不支持。缺失日期不补零，PARTIAL/UNAVAILABLE 日期不绘制；结果只缓存在当前 ViewModel 会话中，离线或进程重启后需要重新读取。

## 真机验收清单

Phase 1 RC 的独立审查、PJF110 验收和性能记录见 [验收报告](docs/quality/2026-11-07-phase1-acceptance.md)。性能原始记录在 `docs/performance/2026-11-07-rc/`，复现脚本是 `tools/performance/measure-pjf110.sh`。它是 Debug 构建的单设备采样，不是发布构建的性能结论。

- 从系统图片选择器导入不同宽高比的 PNG、JPEG、WebP 和大尺寸图片。缩放、平移、保存、退出并重新编辑，确认预览和卡面一致。
- 在 Stack 中上下滑动，确认一次拖动可以连续穿过几张卡片并在松手后停在最近的一张；检查拖动中断、快速连续滑动、第一张和最后一张的边界，以及卡片数量较多时的表现。点击露出的边缘应直接切换。在详情页用上下按钮调整顺序后重启应用，确认顺序。
- 分别检查 Grid 和 Carousel 的选择、编辑和返回。旋转设备并确认编辑内容仍在。
- 使用包含真实图片的卡包，在目标设备的目标刷新率下采集帧耗时和卡顿数据。分别记录卡片数量、图片大小、构建类型、操作步骤、帧数和刷新率。占位卡片的单次测试不能代表真实图片的性能。
