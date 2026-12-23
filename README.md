<p align="center">
  <a href="README.md">简体中文</a> ·
  <a href="README.en.md">English</a>
</p>

<p align="center">
  <img src="docs/assets/banner.svg" alt="Cardfolio — 离线优先的私人卡包" width="100%">
</p>

<p align="center">
  <a href="https://github.com/Yttehs-HDX/Cardfolio/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/Yttehs-HDX/Cardfolio/ci.yml?branch=main&label=CI&style=for-the-badge" alt="CI" height="28"></a>
  <a href="https://github.com/Yttehs-HDX/Cardfolio/releases/latest"><img src="https://img.shields.io/github/v/release/Yttehs-HDX/Cardfolio?display_name=tag&amp;label=Release&amp;color=1A2B4F&amp;logo=github&amp;logoColor=white&amp;style=for-the-badge" alt="Release" height="28"></a>
  <a href="https://github.com/Yttehs-HDX/Cardfolio/releases/latest"><img src="https://img.shields.io/badge/Download-APK-3DDC84?logo=android&logoColor=white&style=for-the-badge" alt="Download APK" height="28"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white&style=for-the-badge" alt="Android 8.0+" height="28">
  <img src="https://img.shields.io/badge/languages-13-6E56CF?style=for-the-badge" alt="13 languages" height="28">
  <a href="https://archive.softwareheritage.org/browse/origin/directory/?origin_url=https://github.com/Yttehs-HDX/Cardfolio"><img src="https://img.shields.io/badge/Software%20Heritage-Archived-F36A24?style=for-the-badge" alt="Software Heritage 源代码归档" height="28"></a>
</p>

<p align="center">
  <strong>把银行卡、交通卡与会员卡，收进一个只属于你的卡包。</strong><br>
  离线优先 · 自定义卡面 · 多卡包 · 余额与账本 · 加密备份
</p>

---

## 界面截图

<p align="center">
  <img src="docs/assets/screenshots/layouts.webp" width="100%" alt="同一卡包的四种布局：Stack 重叠卡片、Grid 单列排列、Carousel 居中显示当前卡片、Wheel 呈扇形展开">
</p>

<p align="center"><sub>从左到右：Stack、Grid、Carousel、Wheel。</sub></p>

<p align="center">
  <img src="docs/assets/screenshots/detail.webp" width="250" alt="卡片详情页，显示 NOVA 卡面和卡片属性">
  &nbsp;&nbsp;
  <img src="docs/assets/screenshots/editor.webp" width="250" alt="卡面编辑器，显示预设卡面预览和基本信息字段">
  &nbsp;&nbsp;
  <img src="docs/assets/screenshots/balance-back.webp" width="250" alt="NOVA 卡片背面的近一个月本地账户余额曲线">
</p>

<p align="center"><sub>从左到右：卡片详情、卡面编辑器、卡背余额曲线。所有截图均使用浅色主题、靛蓝配色和虚构演示数据。</sub></p>

## 它是什么

Cardfolio 是一个 **离线优先的 Android 与 iOS 私人卡包**。它把卡面、卡片信息和可选的账户余额放在一起，让你像翻阅实体卡册一样管理自己的卡；它不处理支付，也不读取真实卡号。

- **不是银行 App**：不连接银行、不发起支付、不提供银行卡认证。
- **数据在你手里**：卡片、账户和账本默认只存在本机；没有账号体系、广告或遥测。
- **可选联网**：只有在你配置 Wealthfolio 或需要汇率折算时才会访问网络。

## 功能

### 卡面工作台
从系统图片选择器导入卡面，自由裁剪、缩放与调整圆角；也可以直接使用内置预设卡面。编辑文字大小、颜色、对齐与位置，设置卡片名称、描述、提供方、借记/信用/预付类型、卡组织与等级。一张卡可以绑定多个本地或 Wealthfolio 账户，并在卡面上显示卡片名称与余额。

### 四种浏览方式
点击卡包顶部的布局按钮，在 Stack 堆叠、Grid 网格、Carousel 轮播和 Wheel 轮盘之间切换。每个卡包独立保存布局、卡片顺序和余额显示设置。Stack 打开时完整显示卡叠底部的第一张卡，轻点即可查看详情。上下滑动可浏览整叠卡片。轻点其他卡片的卡头展开卡片，再点一次查看详情。手机上的 Grid 为单列，平板和展开的大折叠屏按宽度增加列数。Carousel 用圆点标记当前位置，每次滑动最多切换一张卡片。

**Wheel** 将卡片呈扇形排列在卡包右侧。上下滑动可以循环浏览，不会改变已保存的卡片顺序。轻点当前卡片可打开详情。卡包少于七张卡片时，选择 Wheel 会显示 Carousel。

### 多卡包与素材库
为不同用途建立独立卡包（例如「日常」「旅行」「收藏」），各自维护名称、排序和可见卡片。卡片从卡包移除后仍保留在素材库，可以重新加入或永久删除；素材库支持按名称、提供方、分类或描述搜索。

### 余额总览
顶栏按账户去重，同一币种的余额先相加，再**只折算一次**到主要币种。进入卡片的「余额管理」，可为每个账户单独开关「计入余额统计」。同一账户绑定多张卡时，共用一个开关。关闭后，卡面仍显示该账户的余额，顶栏总额会排除它。账户归档后自动排除。

每张卡可以指定自己的余额显示币种，不影响顶栏总额。该卡所有账户按当前汇率折算成一个金额，缺少汇率时才逐币种显示。余额可以全局隐藏。

某个已绑定账户取不到余额时，金额只累计可用的账户，并在卡面标出「（部分）」、在详情页逐条列出缺失的账户名与原因，该账户绝不会被当成 0 计入。

### 账本
本地账户支持两种录入方式：在某一时刻记录真实余额的 **快照**，或记录 **收入与支出**。两种方式共用同一份账本，切换视图不会重复计算。金额按账户原币种保存，并按币种校验小数位。

### 余额曲线
卡面背面用折线查看近 1 天到 1 年的余额变化，本地账户与 Wealthfolio 账户都支持；一张卡同时绑定两类账户时两类会一起显示，左下角标出来源是「本地账户」「Wealthfolio」还是两者。曲线按当天结束时刻的余额采样，没有记录的日期跳过而不是补 0，并如实提示有多少天数据不完整。同一币种的多个账户只在所有账户都有数据的那天相加，避免用部分账户凑出一个偏小的总额。多币种卡另有「全部」币种，把各币种曲线按**当前**汇率折算成该卡主要币种的合计曲线，界面会标明这是按当前汇率而非历史汇率折算。

### Wealthfolio 集成
可选的 Wealthfolio 连接支持密码登录或只读令牌。账户与卡面绑定分开管理；余额和每日估值为只读，不会向远程服务器写入。信用卡负债与部分证券账户由上游决定是否提供估值，取不到时会点名而不是显示 0。

### 备份与恢复
导出 `.cardfolio` 备份文件，可选用密码加密（AES-256）。恢复前会校验备份内容，然后整体替换当前数据；远程连接凭据不进入备份，恢复后需要重新认证。

### 外观与语言
浅色、深色或跟随系统；支持系统壁纸动态取色，以及青玉、靛蓝、梅红、石板、赭石、墨色六套品牌配色。界面提供 13 种语言与地区选项，金额和日期按当前语言格式化。

## 下载与安装

从 [GitHub Releases](https://github.com/Yttehs-HDX/Cardfolio/releases/latest) 选择适合设备的签名 APK：

| 项目 | 要求 |
|---|---|
| 系统 | Android 8.0（API 26）及以上 |
| 安装方式 | 允许浏览器或文件管理器「安装未知应用」 |
| 升级 | 安装同签名的新版本即可保留数据 |
| 应用商店 | 暂未上架，仅通过 GitHub Releases 分发 |

发布页同时提供按设备架构拆分的 APK 和一个通用的 `universal` APK：

| APK | 适用设备 |
|---|---|
| `arm64-v8a` | 绝大多数近年来的手机与平板 |
| `armeabi-v7a` | 较旧的 32 位设备 |
| `x86_64` / `x86` | Android 模拟器 |
| `universal` | 不确定设备架构时使用；体积更大，兼容所有设备 |

在 GitHub Release 下载 `Cardfolio-<tag>-ios-sideload.ipa`，用 AltStore 等侧载工具重新签名后安装到 iPhone 或 iPad。这个 IPA 没有 Apple 分发签名，不能直接安装。

每个 APK 和 IPA 都附带同名的 `.sha256` 文件，可在安装或重新签名前校验下载内容。

> [!WARNING]
> 卸载应用会删除应用私有目录中的全部数据。请定期导出并妥善保管备份；加密备份的密码丢失后无法恢复。

安装后首次启动会引导创建第一个卡包。之后可以：

1. 新建卡片，选择预设卡面或导入图片。
2. 在卡片编辑器中裁剪卡面、添加文字并设置卡类型。
3. 可选：创建本地账户并在「余额管理」中记录快照或交易。
4. 可选：添加 Wealthfolio 连接并绑定远程账户。
5. 在「设置 → 备份与恢复」导出第一份备份。

## 隐私与数据

- **本地优先**：卡片、账户、账本和图片保存在 Android 或 iOS 应用的私有目录，不参与 Android 自动备份。
- **没有遥测**：不包含分析、广告或崩溃上报 SDK，也不需要注册账号。
- **网络用途有限**：需要折算币种时向 Frankfurter 请求欧洲央行参考汇率，请求只包含币种代码；配置 Wealthfolio 后访问你填写的服务器。
- **不碰真实卡号**：Cardfolio 不提供支付或银行卡认证，也不会要求输入卡号、CVV 或有效期。
- **可恢复**：备份默认未加密，建议设置密码；恢复是整体替换而不是合并，失败时原数据保持不变。

## 常见问题

**会读取我的卡号或密码吗？**
不会。Cardfolio 不提供支付、转账或银行卡认证，也不需要输入卡号、CVV、有效期或银行密码。

**必须联网吗？**
不需要。卡片、账户和账本默认离线工作。只有需要折算币种，或你主动配置 Wealthfolio 时才会联网。

**卸载应用会怎样？**
会删除本机全部数据。请先在「设置 → 备份与恢复」导出备份；备份密码丢失后无法找回。

**支持哪些设备？**
Android 8.0 及以上，以及 iOS 15 及以上。Android 发布页提供 arm64、armv7 和 x86 版本，不确定时选 universal。iOS 真机使用发布页的侧载 IPA，安装前需重新签名。

**数据会上传到云端吗？**
不会。没有账号体系、广告或遥测；远程连接凭据也不会进入备份。

## 版本说明

Cardfolio 仍在持续更新。新版本会保留升级前的数据，但功能与界面可能继续调整；重要数据请定期导出备份。

## 许可证

Copyright © 2026 Shetty Yttehs。

Cardfolio 采用 [PolyForm Strict License 1.0.0](LICENSE)。该许可证允许非商业使用，但不授予分发、修改或制作衍生作品的权利。

---

<p align="center">
  <sub><strong>Cardfolio</strong> · Local-first, and built for a private collection.</sub>
</p>
