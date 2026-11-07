# Cardfolio Phase 1 验收报告

日期 2026-11-07。基准提交 `13387d6`。设备 PJF110，Android 16（SDK 36），1240×2772，密度 560，120 Hz。

## 环境与素材

测试构建是 Debug APK 0.1.0。20 张卡面是 3600×2400 JPEG 照片，来自 Lorem Picsum，仅作为卡面素材，不含银行卡信息。素材通过 `tools/performance/PerfFixture.kt` 导入，分类标记为 `cardfolio-benchmark-20261107`；清理只删除该分类的条目。设备测试期间保持屏幕常亮并关闭自动旋转。

## 独立代码审查

独立审查由未参与实现的只读审查代理完成，检查了 Compose 界面、Room 数据层、发布配置和测试。审查结论是没有 Critical 或 High 问题。发现三个 Medium 和五个 Low。

| 级别 | 问题 | 状态 |
| --- | --- | --- |
| Medium | 编辑页按系统返回键会退出应用并丢弃未保存编辑 | 已修复，`df90ff0` |
| Medium | 保存按钮没有防重入，快速双击可能创建重复条目或重复导入图片 | 已修复，`df90ff0` |
| Medium | 两个手势测试使用固定像素位移，依赖设备密度 | 已修复，`df90ff0` |
| Low | Grid 多列单元格可能放不下四个操作按钮 | 记录，PJF110 单列无法复现 |
| Low | 拖动已翻转卡片时，拖动浮层显示正面 | 记录，代码路径成立 |
| Low | ViewModel 的通用错误包装吞掉 CancellationException | 已修复，`df90ff0` |
| Low | 保存过程中旋转或退出后立即重进，保存状态可能不同步 | 记录，未修复 |
| Low | MigrationTest 只插入一张卡且未断言 offsetY | 已修复，`df90ff0` |

## 真机验收

| 场景 | 结果 | 证据 |
| --- | --- | --- |
| 导入 20 张不同卡面 | 通过，界面显示 20 张卡片 | `docs/quality/2026-11-07-pjf110/01-seeded.xml` |
| 连续展开、收起、切换卡片 | 通过，操作行出现和消失，快速切换无崩溃 | `02-expanded.xml`、`03-collapsed.xml`、`04-rapid-toggle.xml` |
| 长按拖动改变排序 | 最终构建通过，三次拖拽后数据库顺序均为 2,1,3…20 | `docs/performance/2026-11-07-rc/order-1.txt` 到 `order-3.txt` |
| 拖动中取消 | 最终构建通过，数据库顺序保持 1 到 20 | `final-db-order.txt` |
| 拖到边缘触发自动滚动 | 最终构建通过，卡片 1 移到第 19 位 | `final-db-order.txt` |
| 动画未结束时执行新操作 | 通过，快速点击和切换布局后应用进程存活，无 FATAL 或 ANR | `23-stability.xml` |
| 编辑卡面并反复缩放、平移、保存 | 最终构建通过，初始比例平移后 `offsetY=0.0288326`，重新打开编辑页预览与保存前逐像素一致 | `final-crop-db.txt`，截图像素比较 |
| 编辑页按系统返回 | 最终构建通过，返回钱包，不退出应用 | `final-back.xml` |
| 强制停止并重新打开 | 通过，顺序和布局保持 | `09-after-restart.xml`、`22-carousel-restart.xml` |
| 多次切换 Stack、Grid、Carousel | 通过，Carousel 在重启后仍是选中布局 | `05-grid.xml`、`06-carousel.xml`、`21-carousel.xml`、`22-carousel-restart.xml` |
| 横竖屏与 Activity 重建 | 通过，选中卡片和编辑页在旋转后保持，编辑页字段在转回竖屏后恢复 | `15-portrait-selected.xml`、`16-landscape-selected.xml`、`17-portrait-again.xml`、`18-editor-portrait.xml`、`19-editor-landscape.xml`、`20-editor-portrait-again.xml` |

限制：PJF110 的 Grid 按 160dp 自适应只排一列，因此没有覆盖多列操作行溢出。系统 `input draganddrop` 在长按拖动时会让指针移动到边缘，导致额外自动滚动，所以整机拖动证据使用原始 `motionevent` 序列，精确手势使用 Compose 仪器测试在真机上复跑。

## 最终构建与测试

- 应用构建是 `df90ff0`；最后一次改动 `b862c0e` 只修改 `WalletGestureTest`，不改变应用代码。
- 单元测试 7 个，失败 0，跳过 0。
- 模拟器 Medium_Phone(AVD) 的 `connectedDebugAndroidTest` 14 个，失败 0，跳过 0。
- PJF110 最终完整仪器测试 14 个，失败 0，跳过 0，用时 14.301 秒，记录在 `docs/diagnostics/2026-11-07-pjf110-rc-tests-final.txt`。
- PJF110 第一次完整仪器测试 14 个，1 个失败。失败是 `WalletGestureTest#syntheticStackFrameProbe` 在 560 密度下使用固定 450 px 拖动，没有越过下一张卡的中点；应用手势逻辑没有失败。测试在 `b862c0e` 改为按卡片高度的三倍移动，密度 420 和 560 都通过，并在 PJF110 复跑通过。失败原始输出保留在 `docs/diagnostics/2026-11-07-pjf110-rc-tests-first.txt`。
- 关键压力测试 `WalletGestureTest#syntheticStackFrameProbe` 在 PJF110 和模拟器各连续运行三次，全部通过，记录在 `docs/diagnostics/2026-11-07-rc-stress.txt`。
- 没有 `@Ignore`、`assume` 或跳过测试。

## 发布配置与兼容性

- `compileSdk` 36，`targetSdk` 36，`minSdk` 26，Java 17，Kotlin 2.1.20，AGP 8.10.1。
- 清单没有声明任何权限，`allowBackup=false`，只有启动 Activity 导出。应用不依赖 Google Play Services，动态配色只在 Android 12 及以上启用。
- 图片通过系统 Photo Picker 导入，导入后复制到应用私有目录，不保存原始相册 URI。
- 没有配置 release signingConfig，`assembleRelease` 只能产出 unsigned APK。R8 和 minify 也未配置。源码可以打 RC 标签，但可安装的发布 APK 需要开发者提供 keystore。
- `assembleRelease` 成功，产物是 `app/build/outputs/apk/release/app-release-unsigned.apk`，13 MB；`lintVitalRelease` 通过；AGP 生成了 baseline profiles。APK 的 versionCode 1、versionName 0.1.0、minSdk 26、targetSdk 36。`apksigner verify` 返回 `DOES NOT VERIFY` 和 `Missing META-INF/MANIFEST.MF`，压缩包内没有 RSA、DSA 或 EC 签名文件，确认是 unsigned APK。

## 性能

最终修复构建 `df90ff0` 在 PJF110 上测量。设备 1240×2772，密度 560，显示支持 120、90、60 Hz，启动时 `renderFrameRate` 120，`presDeadline` 13.33 ms。构建是 Debug 0.1.0，20 张 3600×2400 JPEG。每个样本先强制停止并重新启动，回到 Stack 顶部；滚动样本做三次上滑加三次下滑；拖拽样本把第一张卡向下拖一个卡片位置。每次拖拽后从数据库读取顺序，三次均为 `2,1,3…20`，说明测量输入可重复。原始 `gfxinfo`、`meminfo` 和顺序记录在 `docs/performance/2026-11-07-rc/`，复现命令是 `bash tools/performance/measure-pjf110.sh 9a0b93c5 docs/performance/2026-11-07-rc 3`。

| 场景 | 样本 | 帧数 | 系统卡顿 | p50 | p95 | >16 ms* | >33 ms* | Slow UI | Slow Draw | Missed Vsync | Deadline |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Stack 滚动 | 1 | 545 | 9.91% | 15 ms | 30 ms | 31.74% | 3.12% | 50 | 54 | 12 | 54 |
| Stack 滚动 | 2 | 532 | 11.65% | 15 ms | 30 ms | 33.65% | 3.57% | 59 | 62 | 10 | 62 |
| Stack 滚动 | 3 | 514 | 10.12% | 15 ms | 31 ms | 33.46% | 4.09% | 48 | 52 | 7 | 52 |
| Stack 拖拽 | 1 | 168 | 4.17% | 14 ms | 28 ms | 23.21% | 3.57% | 6 | 7 | 0 | 7 |
| Stack 拖拽 | 2 | 165 | 6.06% | 15 ms | 29 ms | 25.45% | 4.24% | 9 | 10 | 0 | 10 |
| Stack 拖拽 | 3 | 170 | 4.12% | 14 ms | 25 ms | 26.47% | 3.53% | 6 | 7 | 0 | 7 |

`*` 是从 gfxinfo 直方图桶近似得到的比例，不是精确逐帧计数。`系统卡顿` 是系统按自己的帧截止时间统计的 Janky frames，不是超过 8.33 ms 的比例。设备支持动态刷新率，120 Hz 的 8.33 ms 预算和 60 Hz 的 16.67 ms 预算不能直接混用。

| 场景 | 样本 | TOTAL PSS | Java Heap | Native Heap | Graphics |
| --- | --- | ---: | ---: | ---: | ---: |
| 滚动 | 1 | 121029 KB | 20272 KB | 16540 KB | 3124 KB |
| 滚动 | 2 | 121742 KB | 20592 KB | 16628 KB | 3120 KB |
| 滚动 | 3 | 121546 KB | 20252 KB | 16688 KB | 3128 KB |
| 拖拽 | 1 | 121671 KB | 22168 KB | 14840 KB | 2808 KB |
| 拖拽 | 2 | 121690 KB | 22140 KB | 14616 KB | 2800 KB |
| 拖拽 | 3 | 121960 KB | 22156 KB | 14908 KB | 2820 KB |

分析：

- 滚动是更重的路径。p95 30 到 31 ms，系统卡顿 9.91% 到 11.65%，Slow UI 48 到 59，Slow Draw 52 到 62，两者都高，说明 UI 线程和 RenderThread 都在参与瓶颈。慢 bitmap upload 为 0，没有证据把问题归到 GPU 上传。
- 拖拽样本包含约 1 秒长按静止，帧数只有 165 到 170，系统卡顿比例被静止帧稀释。移动和回弹阶段的 p99 仍有 53 到 65 ms。
- 内存总量在六次样本中稳定在 121 到 122 MB PSS，Java 堆 20 到 22 MB，Native 堆 14.6 到 16.7 MB，Graphics 2.8 到 3.1 MB。原始 `meminfo` 还有较大的 Unknown RSS，图片解码的归属需要 native heap 或 Perfetto trace，`gfxinfo` 不能把解码和 UI、RenderThread 分开。
- 这些是 Debug 构建的单设备、单图片集探索性数据，不是发布构建的性能结论，也不证明存在内存泄漏。下一步如果继续优化滚动，应优先用 Perfetto 或 `framestats` 做逐帧 UI 与 RenderThread 分解，并检查滚动的图像解码和绘制内容。

## 发布决定

本轮验收通过。应用构建 `df90ff0`，测试修复 `b862c0e`，源码标签是 annotated `v0.1.0`。独立审查没有 Critical 或 High；三个 Medium 已修复，剩余 Low 风险列在上文和 README。

`assembleRelease` 产出的是 unsigned APK，不能作为可分发 release 安装。创建 `v0.1.0` 表示源码 RC 通过本轮验收，不表示已有签名发布包；分发前需要提供 keystore 并配置 release signingConfig。

## 发布决定

待修复合并、完整构建、全部测试和性能测量完成后填写。Release 签名尚未配置，当前只能产出 unsigned release APK。
