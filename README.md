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
- 新建、编辑和删除条目，设置名称、描述、分类、裁剪或适配、比例和圆角。预览支持双指缩放、拖动与重置，裁剪参数会保存，原图不被修改。
- 默认 Profile 持久化名称、卡片顺序和 Stack、Grid、Carousel 布局。
- 点击卡片展开操作，翻转查看描述。Stack 支持长按后跟手拖动排序、松手回弹，也可以通过上下按钮调整。
- 跟随系统明暗模式，Android 12 及以上使用动态配色。

应用不需要服务器或网络权限。图片选择器的可用格式由系统提供，应用不会请求相册的完整访问权限。

## 数据和架构

Compose 界面通过 ViewModel 操作 Repository，Room 存储卡面、钱包条目、Profile 和 Profile 与条目的关联。卡面与账户无关，排序与可见性保存在关联表。DataStore 用于未来的显示偏好。图片文件保存在应用私有目录，Coil 按显示尺寸加载。

此阶段没有账户、余额计算或网络连接器。后续账户映射应独立于卡面和 Profile 展示关系，汇总时按账户去重。Wealthfolio 集成必须先验证目标服务版本的官方 API、认证和响应模型，不能依靠推测实现。

## 已知限制

- 居中填充状态下，需先放大图片才能平移；暂不支持在原始填充缩放比例下调整图片内部的裁剪位置。
- Stack 使用重叠列表、弹簧回弹和跟手拖动，尚未完成 Apple Wallet 式紧密层叠、拖拽边缘自动滚动和所有快速中断场景的验收。连续拖动后滚动的模拟器压力测试在结束时无法退出，原因尚未确定，该测试暂时跳过。
- 暂无 Profile 创建与切换界面，数据库只初始化默认 Profile。
- 卸载应用会删除应用私有数据。操作中断可能留下未引用的图片文件。
- Phase 2 的本地账户、余额事件和余额隐藏，以及 Phase 3 的 Wealthfolio 集成尚未实现。

## 真机验收清单

- 从系统图片选择器导入不同宽高比的 PNG、JPEG、WebP 和大尺寸图片。缩放、平移、保存、退出并重新编辑，确认预览和卡面一致。
- 在 Stack 中点击展开、收起并切换卡片。长按拖动到前后位置后重启应用，确认顺序。检查拖动中断、快速连续操作和卡片数量较多时的滚动。
- 分别检查 Grid 和 Carousel 的选择、编辑和返回。旋转设备并确认编辑内容仍在。
- 使用包含真实图片的卡包，在目标设备的目标刷新率下采集帧耗时和卡顿数据。分别记录卡片数量、图片大小、构建类型、操作步骤、帧数和刷新率。占位卡片的单次测试不能代表真实图片的性能。
