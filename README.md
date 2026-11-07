# Cardfolio

Cardfolio 是离线 Android 私人卡面收藏应用，不提供支付或银行卡认证功能。Phase 1 正在开发，当前版本用于验证核心交互。

## 构建

需要 JDK 17、Android SDK Platform 36 和 Android SDK Build Tools。设置 `ANDROID_HOME` 或在本地的 `local.properties` 中指定 `sdk.dir`，然后运行：

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:connectedDebugAndroidTest
```

调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。设备测试需要已连接设备或运行中的模拟器。最低支持 Android 8.0（API 26）。

仓库的 Nix flake 提供最小空开发环境，运行 `nix develop` 进入。它不安装 JDK 或 Android SDK，构建前仍需自行提供这些工具。

## 当前功能

- 系统图片选择器导入卡面，并复制到应用私有目录。
- 新建、编辑和删除条目，设置名称、描述、分类、裁剪或适配、比例和圆角。
- 默认 Profile 持久化名称、卡片顺序和 Stack、Grid、Carousel 布局。
- 点击卡片展开操作，翻转查看描述。长按拖动排序，也可以通过上下按钮调整。
- 跟随系统明暗模式，Android 12 及以上使用动态配色。

应用不需要服务器或网络权限。图片选择器的可用格式由系统提供，应用不会请求相册的完整访问权限。

## 数据和架构

Compose 界面通过 ViewModel 操作 Repository，Room 存储卡面、钱包条目、Profile 和 Profile 与条目的关联。卡面与账户无关，排序与可见性保存在关联表。DataStore 用于未来的显示偏好。图片文件保存在应用私有目录，Coil 按显示尺寸加载。

此阶段没有账户、余额计算或网络连接器。后续账户映射应独立于卡面和 Profile 展示关系，汇总时按账户去重。Wealthfolio 集成必须先验证目标服务版本的官方 API、认证和响应模型，不能依靠推测实现。

## 已知限制

- 裁剪目前为居中填充，尚不支持交互式裁剪位置和缩放。
- Stack 使用重叠列表和展开操作，尚未完成完整的 Apple Wallet 式展开、切换及拖拽跟手效果，也没有帧率测量。
- 暂无 Profile 创建与切换界面，数据库只初始化默认 Profile。
- 卸载应用会删除应用私有数据。操作中断可能留下未引用的图片文件。
- Phase 2 的本地账户、余额事件和余额隐藏，以及 Phase 3 的 Wealthfolio 集成尚未实现。
