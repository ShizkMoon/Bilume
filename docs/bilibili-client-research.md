# 哔哩哔哩第三方开源客户端与技术方案调研

截至 2026-12-22，没有开源项目同时满足 Kotlin + 严格 Material 3 Expressive（MD3e）+ Android 手机/平板深度适配 + Linux 桌面 + 全套极限性能优化。最接近全部条件的是 Orbit Vision（Compose Multiplatform + 明示 MD3e + Android 手机/平板/电视与 Windows/macOS/Linux，0.6.0-Alpha，111 stars）和 bilby（CMP + Material3 1.5.0-rc01 + Compose 稳定性配置，仅 Android/Windows，82 stars）。分项看，bilimiao2 的弹幕引擎、benchmark 与 Baseline Profile 证据最完整，BiliPai 的手机/平板适配最成熟，Linux 原生客户端只有 GiliGili（Rust/GPUI）和 bilibili-linux（Electron）这类非 Kotlin 方案。

除标注“未核实”的项目外，以下版本号、star 数、仓库状态、发布日期均为 2026-12-22 抓取值；star 数会随时间变化。

## 一、结论摘要

| 问题 | 结论 |
|---|---|
| 有没有 Kotlin + Jetpack Compose + Material 3 的开源 B 站客户端 | 有。Android：bilimiao2、BiliPai、myBV、Orbit；Compose Multiplatform：bilby、BiliCompose、Orbit Vision、BiliPai-Windows |
| 有没有严格/完整 MD3e 的 | 没有可证实的。最接近的是 bilby（material3 1.5.0-rc01，版本目录注释列出 M3 Expressive API）、Orbit Vision（README 明示 MD3e）、myBV（topics 含 material-3-expressive 并含 expressive redesign 文档） |
| 有没有平板/横屏适配 | 有。BiliPai 明示手机/平板/折叠屏与大屏分栏、横屏布局；bilby 采用响应式布局与 adaptive-navigation3；Orbit Vision 覆盖手机/平板/电视/桌面；PiliPlus 勾选 Pad；BiliSail 手机/平板/电视共用 APK；myBV 覆盖移动端与 Android TV |
| 有没有 Linux 原生开源 B 站客户端 | 有，但都不是 Kotlin/Compose 全平台方案：GiliGili（Rust + GPUI）、bilibili-linux（Electron 官方客户端移植）、PiliPlus/BiliSail/PiliPala（Flutter，Linux）、Orbit Vision（CMP，Linux DEB）、BiliCompose（CMP，Linux 测试中） |
| MD3e 技术底座是否够用 | 够用。Compose Material3 1.5.0（2026-11-18）已稳定主要 MD3e API；adaptive 1.3.0（2026-08-12）；CMP 1.13.0（2026-12-01）的 material3 基于 1.5.0 |
| 接口文档现状 | 主文档 SocialSisterYi/bilibili-API-collect 在 2026-01-28 收到律师函后删除并归档；镜像停在 2026-01-25；Nemo2011/bilibili-api 于 2026-07-06 收到《侵权告知函》后关停；没有维护中的 Kotlin 库 |
| 桌面端是否可行 | CMP 1.13.0 可打包 Linux Deb/Rpm，但须在 Linux 上构建，桌面经 XWayland 运行；桌面播放可用 mediamp 0.6.0 + MPV（Linux 运行时 GPL-3.0）或 VLCJ 4.12.1 + VLC 3.x（GPL-3.0-or-later 或商业许可） |

## 二、现有开源客户端对比

| 项目 | 技术栈 | 平台 | MD3e | 最新活跃（2026-12-22） | 完成度 | 主要局限 |
|---|---|---|---|---|---|---|
| [Orbit / Orbit Vision](https://github.com/PianoEthan/Orbit) | KMP `:core` + Compose Multiplatform；ijkplayer 硬解 + Media3 DASH；DFM-Next/DanmakuFlameMaster 弹幕；Coil | Android 手机/平板/电视、Windows x64、macOS 15+ arm64、Ubuntu 24.04 x64 DEB；另有 Wear OS | README 明示 Vision 使用 Compose Multiplatform + Material 3 Expressive | 111 stars；v0.6.0-Alpha（2026-12-06）；pushed 2026-12 | Alpha | 版本早；Compose 稳定性配置、Baseline Profile、图片降采样未获证实；严格 MD3e 仅 README 自述 |
| [bilby](https://github.com/NihilDigit/bilby) | KMP + CMP 1.13.0-rc01；material3 1.5.0-rc01；Media3 1.11.1；Coil 3.6.3；compose_stability.conf；桌面 MPV | Android 10+、Windows 10+（x64/ARM64） | README 徽章与版本目录注释列出 Material 3 Expressive / M3e API | 82 stars；v1.2.1（2026-11-30）；pushed 2026-12-01 | 中 | 无 Linux/TV；Baseline Profile 与图片降采样未核实；体量小 |
| [bilimiao2](https://github.com/10miaomiao/bilimiao2) | Kotlin + CMP 1.12.0；Media3 1.9.0（含 DASH）；mediamp 0.5.0；`:danmaku-engine`；`:benchmark`；baseline-prof.txt | Android；`:desktop-app` 仅 Windows | 使用 M3 组件（BOM 2026.08.00），无 MD3e 证据 | 3,068 stars；v2.5.4（2026-11-20）；pushed 2026-12-19 | 中高 | 无 Linux 桌面；无 MD3e；平板适配未核实 |
| [BiliPai](https://github.com/jay3-yy/BiliPai) | Kotlin + Jetpack Compose；DASH；Material 3 / Miuix / 液态玻璃；含 app-tv、app-wear 模块 | Android 8.0+ 手机/平板/折叠屏 | README 写 Google Material 3，未出现 MD3e 表述 | 约 5.8k stars；源码 0.14.9（2026-12-21），安装包走 Telegram | 高 | 无桌面端；MD3e 未证实；Baseline Profile、图片降采样、稳定性配置未核实 |
| [myBV](https://github.com/mytv-android/myBV) | Jetpack Compose；ExoPlayer；Coil 2.7.0；自研 DanmakuEngine；baselineProfiles；compose_compiler_config.conf | Android 移动端 + Android TV | topics 含 material-3-expressive，含 expressive redesign 文档 | 160 stars；alpha-r1250（2026-12-21） | 中高 | 无桌面；README 称中国大陆智能电视不可用；material3 版本未核实 |
| [PiliPlus](https://github.com/bggRGjQaUbCoE/PiliPlus) | Flutter/Dart；media_kit 1.11.11；canvas_danmaku；dynamic_color | Android、iOS、Pad、Windows、Linux | 未证实 | 22,402 stars；2.2.1（2026-11-14）；pushed 2026-12-18 | 高 | 非 Kotlin/Compose；无 MD3e 证据 |
| [PiliPala](https://github.com/guozhigq/pilipala) | Flutter/Dart；media_kit | Android、iOS（README 明示未适配桌面/Pad/手表） | 未证实 | 13,649 stars；已归档；最后 push 2025-05-14 | 高但停更 | 已归档 |
| [BiliSail](https://github.com/CKopoer/BiliSail) | Flutter + Riverpod；media_kit 分支；本地 bili_danmaku 包；mpv 补丁 | Android 手机/平板/电视、Windows x64/ARM64、macOS、iOS、Linux x64 | 未证实 | 约 1.3k stars；v1.3.4+0（2026-12-20） | 中高 | 非 Kotlin/Compose；TV 适配仍在验证 |
| [BiliCompose](https://github.com/linzhelan/BiliCompose) | CMP + KMP；mediamp | Android、Windows；Linux/macOS 测试中 | 未证实 | 47 stars；pushed 2026-12-02；无 Release | 早期 | 未发布；桌面音画同步问题自述 |
| [GiliGili](https://github.com/mengdehong/GiliGili) | Rust + GPUI + libmpv | Linux（AppImage/Flatpak）、Windows、macOS | 无（自绘 UI） | 308 stars；v0.1.23（2026-12-21） | 早期 | 非 Kotlin/Compose；非移动端 |
| [bilibili-linux](https://github.com/msojocs/bilibili-linux) | TypeScript + Electron（官方客户端移植） | Linux | 官方 UI | 1,409 stars；pushed 2026-12-19 | 高 | 非 Compose；Electron；仅桌面 |
| [BiliPai-Windows](https://github.com/myqf789/BiliPai-Windows) | KMP + Compose Desktop + libmpv + libass | 仅 Windows 10 x64 | 未证实 | 17 stars；pushed 2026-12-19 | 中 | 仅 Windows，无 Linux |
| [BBLL](https://github.com/xiaye13579/BBLL) | 未公开源码（仓库仅 README） | Android 5.0+（TV 场景） | 无 | 17,494 stars；最后更新 2025-02-28 | 中 | 未开源、无 license；仅硬解；无弹幕实现说明 |
| [Kazumi](https://github.com/Predidit/Kazumi) | Flutter；media_kit；Anime4K 超分 | Android、Windows、macOS、Linux（实验性）、iOS、HarmonyOS/Web 分支 | 无 | 46,665 stars；2.5.1（2026-12-21） | 高 | 非 B 站客户端（番剧规则采集），仅作跨端播放参考 |
| [BiliRoaming](https://github.com/yujincheng08/BiliRoaming) / [BiliRoamingX](https://github.com/BiliRoamingX/BiliRoamingX) | Kotlin Xposed 模块 / ReVanced 补丁 | Android（宿主为官方客户端） | 不适用 | 11,497 stars（已归档）/ 3,995 stars | 参考用途 | 非独立客户端 |

补充：`michaelwucoc/BiliYou` 原仓库 2026-12-22 返回 404，无法核实；`HotBitmapGG/bilibili-android-client`（Java，4,453 stars）最后 push 为 2021-03-17，已停止维护。

最接近全部条件的三条路线：

- **Orbit Vision**：平台覆盖最全（手机/平板/电视/Windows/macOS/Linux），README 明示 MD3e，Android 侧有 ijkplayer 硬解与 Media3 DASH 回退、DFM-Next 60 帧弹幕、Coil。差距在 0.6.0-Alpha、111 stars，性能工程没有源码级证据，严格 MD3e 未核实。
- **bilby**：MD3e API + `compose_stability.conf` + `adaptive-navigation3` + Media3 1.11.1 + Coil 3.6.3，手机/平板响应式与 Windows 桌面共用 CMP。差距在没有 Linux/TV，Baseline Profile 与图片降采样未核实，82 stars。
- **bilimiao2**：`:danmaku-engine`、`:benchmark`、`baseline-prof.txt`、Media3 1.9.0 DASH、mediamp 桌面播放，性能与弹幕工程证据在现有项目中较完整。差距在桌面仅 Windows，且无 MD3e 证据。

## 三、MD3e 与响应式布局

### 3.1 版本基线

| 组件 / 库 | 稳定版 | 预发布 | 日期与来源 |
|---|---|---|---|
| `androidx.compose.material3:material3` | 1.5.0 | 1.6.0-alpha03 | 1.5.0 发布于 2026-11-18；alpha 2026-12-16（[AndroidX releases](https://developer.android.google.cn/jetpack/androidx/releases/compose-material3)） |
| `material3-adaptive:adaptive*`（adaptive、adaptive-layout、adaptive-navigation、adaptive-navigation3） | 1.3.0 | 1.4.0-alpha03 | 1.3.0 发布于 2026-08-12；alpha 2026-10-07（[Compose Material 3 Adaptive releases](https://developer.android.google.cn/jetpack/androidx/releases/compose-material3-adaptive)） |
| `material3-window-size-class` | 1.5.0 | 1.6.0-alpha03 | 随 material3 组发布；未发现正式弃用标记 |
| `androidx.window:window` / `window-core` | 1.5.1 | 1.6.0-alpha06 | alpha 2026-12-16；1.5.1 精确日期未核实 |
| Compose Multiplatform | 1.13.0 | 1.14.0-alpha01 | 1.13.0 发布于 2026-12-01；其 `material3` 对应 Jetpack Material3 1.5.0 |
| Compose UI / BOM | 1.13.1 / 2026.12.00 | 1.14.0-alpha03 | 2026-12-02 |
| Kotlin | 2.5.0 | — | 2026-12-02 |
| AGP | 9.5.3 | 9.7.0-alpha01 | AGP 9.5.3 要求 Gradle 9.6.0、JDK 17、Build Tools 36.0.0，最高支持 API 37 |

关键陷阱：2025 年教程常用的 `1.4.0-alphaXX` Expressive API 在 1.4.0 稳定化时被移出，转入 1.5.0 alpha 线；MD3e 公共 API 到 1.5.0 才稳定。项目应直接以 1.5.0 为基线，不要按旧教程使用 1.4.0。

### 3.2 MD3e API 状态（1.5.0）

| API / 组件 | 状态 | 说明 |
|---|---|---|
| `MaterialExpressiveTheme` | 稳定 | 参数为 colorScheme、motionScheme、shapes、typography；默认为 expressiveLight/darkColorScheme 与 MotionScheme.expressive() |
| `MotionScheme` | 稳定 | `standard()` / `expressive()`；提供 default/fast/slow 的 spatialSpec 与 effectsSpec |
| `ButtonGroup` | 稳定（1.5.0 新增） | 支持 `animateWidth(compressionLimit)` 与溢出指示 |
| `SplitButtonLayout` | 稳定（1.5.0 新增） | 1.5.0 发布说明写“SplitButton 替代 SplitButtonLayout”，但 1.5.0/1.6.0-alpha03 源码与 API 文档只有 `SplitButtonLayout`；按可核实 API 使用 `SplitButtonLayout` |
| `FloatingActionButtonMenu` / `FloatingActionButtonMenuItem` | 稳定（1.5.0 新增） | 传 expanded、主 FAB 与内容 |
| `FloatingToolbar`、`HorizontalFloatingToolbar`、`VerticalFloatingToolbar` | 稳定（1.5.0 新增） | 内置溢出处理、FloatingToolbarState |
| `ToggleButton` 族 | 稳定（1.5.0 新增） | ToggleButton、Elevated/FilledTonal/OutlinedToggleButton，支持形状变形与 ButtonSize |
| `MaterialShapes` + `toShape()/toPath()` | 实验（`@ExperimentalMaterial3ExpressiveApi`） | 35 个预定义 RoundedPolygon，如 Arch、Cookie4Sided、PixelCircle |
| `LoadingIndicator` / `ContainedLoadingIndicator` | 实验 | 确定/不确定进度、下拉刷新变体，默认在多边形间 morph |
| `AppBarWithSearch` | 实验 | 顶栏与搜索一体化 |
| Expressive 文本字段、Chips、菜单项 | 稳定（1.5.0 新增） | TextField roundedShape/tonalColors/Inside/Cutout；FilterChip 等选择时形状变形；Selectable/CheckableDropdownMenuItem |

最小用法：

```kotlin
MaterialExpressiveTheme(motionScheme = MotionScheme.expressive()) {
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    // 组件自动使用 expressive 主题
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
val arch = MaterialShapes.Arch.toShape()
```

其他变更：新增 `material3-ripple` artifact（inset focus rings）；`LocalMotionScheme` 已弃用，改读 `MaterialTheme.motionScheme`；1.5.0 同时稳定化 BottomAppBar、SearchBar、Slider/RangeSlider、Carousel 等。

动效参数（来源：1.5.0 源码 `ExpressiveMotionTokens` / `StandardMotionTokens`）：

| 组 | Token | Expressive damping / stiffness | Standard damping / stiffness |
|---|---|---|---|
| Spatial | default | 0.8 / 380 | 0.9 / 700 |
| Spatial | fast | 0.6 / 800 | 0.9 / 1400 |
| Spatial | slow | 0.8 / 200 | 0.9 / 300 |
| Effects | default | 1.0 / 1600 | 1.0 / 1600 |
| Effects | fast | 1.0 / 3800 | 1.0 / 3800 |
| Effects | slow | 1.0 / 800 | 1.0 / 800 |

形状与排版：35 个 MaterialShapes 形状；圆角 10 档（None 0、XS 4、S 8、M 12、L 16、L increased 20、XL 28、XL increased 32、XXL 48、Full）；shape morph 应克制，主要用于 ToggleButton、FilterChip、ButtonGroup、LoadingIndicator。Typography 有 30 个 style（15 baseline + 15 emphasized），默认 Roboto，回退 Roboto Flex → Roboto → Noto Sans。

### 3.3 自适应与大屏

- adaptive 1.3.0 提供 `ListDetailPaneScaffold`、`SupportingPaneScaffold`、`ListDetailSceneStrategy`、`SupportingPaneSceneStrategy`，并新增 `adaptive-navigation3`。feed 没有专用 Scaffold，官方示例用可配置列数的 `LazyVerticalGrid`。
- 新代码使用 `currentWindowAdaptiveInfoV2().windowSizeClass`；旧 `currentWindowAdaptiveInfo()` 在 1.3.0 已弃用。`NavigationSuiteScaffold` 在 `material3-adaptive-navigation-suite`（1.5.0）中，不在 `.adaptive` 组。
- 窗口断点为 5 档宽度：Compact <600dp、Medium 600–840、Expanded 840–1200、Large 1200–1600、Extra-large ≥1600dp；高度 3 档：Compact <480、Medium 480–900、Expanded ≥900dp。窗口尺寸类是应用窗口可用空间，分屏、自由窗口、折叠展开都会改变它，不要用 `isTablet` 判断设备类型。
- Android 16（API 36）对最小宽度 ≥600dp 的显示区域忽略 orientation、resizability、aspect ratio 限制；Android 17（API 37）移除 Android 16 的开发者 opt-out。目标是 API 37 的应用必须适配大屏方向和可调整大小。Google Play 新应用与更新需在 2027-08 前 target API 37（按调研抓取的 Android Developers Blog）。

### 3.4 参考应用与设计资源

| 参考 | 数据（2026-12-22） | 可借鉴点 |
|---|---|---|
| [android/androidify](https://github.com/android/androidify) | 2,015 stars；Apache-2.0；pushed 2026-12-20；material3 1.5.0-alpha20、adaptive 1.2.0、Navigation3 1.1.2、Media3 1.10.1、Hilt 2.59.2、baselineprofile 1.5.0-alpha06 | 官方 MD3e 展示应用：MD3e 组件与动效最全；`build-plugin/` 三个约定插件；core/theme 承载主题；Navigation3 + Media3 Compose |
| [android/nowinandroid](https://github.com/android/nowinandroid) | 22,222 stars；Apache-2.0；pushed 2026-12-21；Compose BOM 2025.09.01 | 模块化架构与约定插件权威参考；`app + feature + core + sync + benchmarks + lint`；Hilt、Room、DataStore、Baseline Profile、Roborazzi；不是 MD3e 参考（版本目录偏旧） |
| [meticha/material-3-expressive-catalog](https://github.com/meticha/material-3-expressive-catalog)、[gojoyadav/m3-expressive-catalog](https://github.com/gojoyadav/m3-expressive-catalog) | 社区组件图库 | 组件与主题 API 的快速对照；gojoyadav 版本附带 AI 可读的规范文档；优先级低于 Androidify 与官方文档 |
| [Perf Gym Coach](https://github.com/alessioGalatolo/PerfectGymCoach)、[FaceDown](https://github.com/arekbauer/FaceDown) 等 | 社区应用 | 2026 年 MD3e 实际落地案例；具体动效实现需逐个核对源码 |

顺序建议：Androidify（MD3e 组件与动效）> 官方 adaptive 文档与 sample > 社区 catalog > Now in Android（只取架构与自适应导航）。CMP 侧 1.13.0 的 material3 基于 1.5.0，API 索引已列出 LoadingIndicator、ButtonGroup、SplitButtonLayout、FloatingToolbar 与 motion scheme 描述，但 `MaterialExpressiveTheme` 标识符未直接出现在该索引页；跨平台项目应以 CMP 1.13.0 实际 API 为准并做编译验证。

## 四、模块化架构

### 4.1 Now in Android 的模块与约定（2026-12-22 状态）

模块：`app`、`app-nia-catalog`、`benchmarks`、`lint`、`ui-test-hilt-manifest`、`tools`、`build-logic/convention`；`core/` 含 analytics、common、data、data-test、database、datastore、datastore-proto、datastore-test、designsystem、domain、model、navigation、network、notifications、screenshot-testing、testing、ui；`feature/` 含 bookmarks、foryou、interests、search、settings、topic；`sync/` 含 work、sync-test。

约定插件（`build-logic/convention`）：
`nowinandroid.android.application(.compose/.firebase/.flavors/.jacoco)`、`nowinandroid.android.feature.api`、`nowinandroid.android.feature.impl`、`nowinandroid.android.library(.compose/.jacoco)`、`nowinandroid.android.lint`、`nowinandroid.android.room`、`nowinandroid.android.test`、`nowinandroid.hilt`、`nowinandroid.jvm.library`、`nowinandroid.root`。

技术选择：Hilt（`HiltConventionPlugin`）；`core/database` 用 Room；`core/datastore-proto` + `core/datastore` 用 Proto DataStore；`core/navigation`；依赖同时有 Navigation 2.8.5 与 Navigation3 1.2.0（迁移期并存）；`benchmarks` + `androidx.baselineprofile` 1.5.0-alpha01；`core/screenshot-testing` + Roborazzi 1.56.0。版本目录：AGP 9.3.2、Kotlin 2.3.0、KSP 2.3.4、Hilt 2.59、Room 2.8.3、DataStore 1.2.0、pushed 2026-12-21。

### 4.2 Androidify 与官方架构样例

- Androidify：`app`、`data`、`feature/{camera,creation,home,results}`、`core/{network,testing,theme,util,xr}`、`watchface`、`wear`、`benchmark`；没有 `build-logic/`，用 `build-plugin/` 三个插件 `androidify.androidApplication`、`androidify.androidComposeLibrary`、`androidify.androidLibrary`。版本：AGP 9.3.2、Kotlin 2.3.21、KSP 2.3.6、Hilt 2.59.2、Navigation3 1.1.2、Media3 1.10.1、Coil 3.4.0、baselineprofile 1.5.0-alpha06。适合参考更小粒度的约定插件和 MD3e 主题组织。
- `android/architecture-samples`：单 Activity + Navigation Compose，每屏 View + ViewModel，Flow + 协程，Repository 组合 Room 与假远端，Hilt；没有独立 domain/usecase 模块。官方架构指南页面在调研时抓取失败，正文未核实。
- 共同分层仍是 UI → ViewModel →（Domain）→ Repository → DataSource，`app + feature + core` 多模块；2025-2026 的更新集中在 Navigation3、Hilt 2.59、AGP 9、Kotlin 2.3/2.5、KSP2、Baseline Profile 与截图测试模块化。

### 4.3 KMP 共享代码的拆分

建议按 NIA 的结构映射到 KMP：

- `commonMain`：core:model、core:domain、core:data、core:network、core:database、core:datastore、core:designsystem、core:ui、feature 的 screen 与 ViewModel。
- `androidMain` / `desktopMain`：播放器实现、登录 WebView 或二维码入口、文件与通知、平台设置；`expect/actual` 只暴露最小接口。
- `feature/*` 保留 `feature-api`（导航入口与契约）+ `feature-impl`；`app` 只做装配。
- DI：Hilt 仅 Android 可用；跨平台共享模块用 Koin 4.2.2 或 Metro 1.6.1（社区方案）。若坚持 Hilt，在 `androidMain` 使用 `@HiltAndroidApp`，`commonMain` 只放接口。
- build-logic：把 NIA 的约定插件改为 KMP 版（给 Android library 插件增加 `jvm("desktop")` 与 `compose.desktop.currentOs`），或沿用 Androidify 的轻量 `build-plugin`。
- 测试：`commonTest` + `core/testing`；Android 侧保留 `benchmarks`、baselineprofile；UI 截图用 Roborazzi。

KMP 生态版本（2026-12-22）：Ktor 3.6.3、kotlinx.serialization 1.13.0、SQLDelight 2.4.1、Room 2.8.5（已发布 `room-runtime-jvm`、`-linuxx64`、`-linuxarm64` 等 artifact，桌面 JVM 可用）、DataStore 1.3.0、Coil 3.7.0、Koin 4.2.2、Metro 1.6.1、Navigation 2.10.0、Navigation3 1.2.0、Lifecycle 2.11.0、Savedstate 1.4.0、window-core 1.5.1、Skiko 0.156.2、Compose Hot Reload 1.3.0（随 CMP 1.13.0）。CMP 1.13.0 的 adaptive 制品为 1.4.0-alpha01，与 AndroidX 1.4.0-alpha03 版本不同，跨平台使用前需实测。

## 五、B 站 API、登录与签名

### 5.1 文档现状与时间线

| 时间 | 事件 |
|---|---|
| 2026-01-28 | [SocialSisterYi/bilibili-API-collect](https://github.com/SocialSisterYi/bilibili-API-collect) 维护者称收到 B 站委托律所的律师函，指控仓库“通过技术手段对哔哩哔哩平台非公开的API接口及其调用逻辑、参数结构、访问控制及安全认证机制进行系统性收集、整理，并以技术文档、代码示例等形式向不特定公众传播”构成侵权，即日起停止维护并删除文档及源代码 |
| 2026-01-30 | 主仓库归档（`archived: true`，默认分支 `deprecated`），20,064 stars、2,912 forks，仅剩 README.md 与 reason.jpg；文档站返回 404 |
| 2026-01-25 前后 | 镜像仓库停止更新：`pskdje/bilibili-API-collect`（archived，312 stars，457 forks，193 个 md 文件）、`Celestials316/bilibili-API`、`bitxeno/bilibili-API-collect`；镜像 README 声明 CC-BY-NC 4.0（仅供学习与测试），主仓库当前 license 字段为 null |
| 2026-07-06 | [Nemo2011/bilibili-api](https://github.com/Nemo2011/bilibili-api) 收到上海市弘安律师事务所《侵权告知函》，要求停止开发、维护、更新及传播，删除或回滚代码、补丁、脚本、文档及功能模块；仓库改为停维护声明。PyPI 最后版本 17.4.2（2026-06-19，GPL-3.0+） |

调研使用的协议细节全部来自 2026-01-25 前的镜像文档与 2025-05 归档的 PiliPala 源码。2026-01-25 之后 WBI 重排表、`bili_ticket` 密钥、App appkey 是否调整，未核实。

### 5.2 签名与风控

**WBI（Web）**：自 2023-03 起部分 Web 接口要求 `w_rid` 与 `wts`。流程：

1. `GET https://api.bilibili.com/x/web-interface/nav`，从 `data.wbi_img.img_url`、`sub_url` 取文件名（去掉扩展名）得到 `img_key`、`sub_key`；未登录 `code=-101` 也会返回。密钥全站统一、约每日更替，应缓存并刷新。
2. `raw = img_key + sub_key`，按 64 项 `MIXIN_KEY_ENC_TAB`（`46,47,18,2,53,8,...`，完整表见镜像 `docs/misc/sign/wbi.md`）重排后截前 32 位得到 `mixin_key`。
3. 复制参数，加入 `wts`（Unix 秒）；按参数名升序排序；过滤值中的 `!'()*`；按 `encodeURIComponent` 规则编码（百分号大写、空格为 `%20`）；`w_rid = MD5(query + mixin_key)`，小写十六进制。
4. 最终请求把 `w_rid`、`wts` 追加到原 Query，原参数无需排序。签名错误常返回 `-352` 或 `-403`，也可能返回 `data.v_voucher`。

**App 签名**：`sign = MD5(urlencode(sort(params ∪ {appkey})) + appsec)`，参数尾部附 `sign`；`ts` 与 `sign` 通常成对出现。常用 appkey：

| 名称 | appkey | appsec |
|---|---|---|
| 粉版 Android（通用） | 1d8b6e7d45233436 | 560c52ccd288fed045859ed18bffd973 |
| 概念版 android_b | 07da50c9a0bf829f | 25bdede4e1581c836cab73a48790ca6e |
| 白版 android_i | bb3101000e232e27 | 36efcfed79309338ced0380abd824ac1 |
| 云视听小电视（TV） | 4409e2ce8ffd12b8 | 59b43e04ad6965f34319062b478f83dd |

用某组 appkey 获取的 `access_token`，在需要签名的接口上必须使用同一组，否则返回 `{"code":-663,"message":"鉴权失败，请联系账号组"}`；例外是 783bbb7264451d82 获取的 token 可配粉版 1d8b6e7d45233436 使用（据归档文档）。`platform`、`mobi_app` 需按抓包确认。

**bili_ticket**：`POST https://api.bilibili.com/bapis/bilibili.api.ticket.v1.Ticket/GenWebTicket`，参数 `key_id=ec02`、`hexsign`、`context[ts]`、`csrf`（可空）；`hexsign = HMAC-SHA256(key="XgwSnGZ1p", msg="ts"+timestamp)`。返回 JWT 格式 `data.ticket`（`ttl=259200`，3 天）以及 `data.nav.img`、`data.nav.sub`。写入 Cookie `bili_ticket`；非必需，可降低风控概率。

**buvid 与设备指纹**：
- `GET https://api.bilibili.com/x/frontend/finger/spi` 返回 `data.b_3`、`data.b_4` 对应 `buvid3`、`buvid4`；`x/web-frontend/getbuvid` 返回 `buvid`；首页响应 `Set-Cookie` 也可下发 `buvid3` 与 `b_nut`。
- App 端 BUVID 为 37 位大写，由前缀 + ID 的 MD5 派生；`fp_local`/`fp_remote` 由 `md5(BUVID + Build.MODEL + Build.getRadioVersion())` + 时间戳 + 随机 hex + 校验位组成。
- `buvid_fp`、`buvid_fp_plain`、`_uuid`、`b_lsid`、`ExClimbWuzhi` 的生成算法与接口未核实，归档文档未收录。

**错误码**：`-101` 未登录、`-111` csrf 校验失败、`-352` 风控校验失败（UA 或 WBI 参数不合法）、`-403` 权限不足、`-412` 请求被风控拦截、`-663` 鉴权失败或账号组不匹配、`-799` 请求过于频繁；`-352` 常见触发包括短时间重复请求、WBI 缺失或错误、UA/Referer 异常、`bili_ticket`/`b_nut`/`buvid` 缺失。`v_voucher` 解除流程：`POST x/gaia-vgate/v1/register` 取 token/challenge，完成验证码后 `POST x/gaia-vgate/v1/validate` 换 `grisk_id`（`gaia_vtoken`），原请求带 URL 参数 `gaia_vtoken` 与 Cookie `x-bili-gaia-vtoken` 重试。HTTP 412 与业务码 `-412` 的官方区分未核实。

### 5.3 登录

| 方式 | 接口 | 关键点 |
|---|---|---|
| 网页二维码 | `x/passport-login/web/qrcode/generate`；`x/passport-login/web/qrcode/poll`（`qrcode_key`） | 状态码 `86101` 未扫码、`86090` 已扫码待确认、`86038` 已过期、`0` 成功；成功后从返回与 Set-Cookie 保存 `SESSDATA`、`bili_jct`、`DedeUserID`、`DedeUserID__ckMd5`、`sid` 及 `buvid3`、`buvid4` |
| Cookie 刷新 | `x/passport-login/web/cookie/info`；`x/passport-login/web/cookie/refresh`；`x/passport-login/web/confirm/refresh` | 刷新类 POST 需 `csrf=bili_jct`；`refresh_csrf` 与 `refresh_token` 由 info 接口返回 |
| TV 扫码 | `x/passport-tv-login/qrcode/auth_code`；`x/passport-tv-login/qrcode/poll`；确认接口 | 使用 `appkey=4409e2ce8ffd12b8`、`appsec=59b43e04ad6965f34319062b478f83dd`；返回 `access_token`、`refresh_token`、`cookie_info`；App 接口以 `access_key` 鉴权，需与 appkey 同组；`-663` 即账号组不匹配 |
| App 密码/短信登录、`access_key` 直接签发 | 未从归档文档核实 | 本次只确认 TV 登录返回 `access_token` 这一条路径 |

### 5.4 自研客户端核心接口

| 模块 | 接口 | 关键参数 / 说明 |
|---|---|---|
| 视频详情 | `GET x/web-interface/view` | `bvid` 或 `aid`；返回 cid、分 P、标题、UP 主、封面等 |
| 取流（DASH） | `GET x/player/wbi/playurl` | `bvid`、`cid`、`qn`、`fnval=4048`、`fnver=0`、`fourk=1`、`wts`、`w_rid`；DASH 返回 `data.dash`；登录与大会员影响可用清晰度 |
| 播放器信息与字幕 | `GET x/player/wbi/v2` | `bvid`、`cid`；字幕位于 `data.subtitle.subtitles[].subtitle_url`；另有 `data.dash`、视频分 P 信息 |
| 首页推荐 | `GET x/web-interface/wbi/index/top/feed/rcmd` | 需 WBI 与 Cookie；返回推荐卡片流 |
| 热门 | `GET x/web-interface/popular` | `pn`、`ps` |
| 搜索 | `GET x/web-interface/wbi/search/type` | `search_type=video`、`keyword`、`page`、`page_size`；需 WBI |
| 动态 | `GET x/polymer/web-dynamic/v1/feed/all` | 关注动态流；`type`、`offset` |
| 评论区 | `GET x/v2/reply/wbi/main` | `oid`、`type=1`、`mode`、`pagination_str`；需 WBI |
| 用户空间 | `GET x/space/wbi/acc/info`；`GET x/space/wbi/arc/search` | `mid`、`pn`、`ps`；需 WBI |
| 收藏与历史 | `GET x/v3/fav/resource/list`；`GET x/v2/history/report`；`GET x/click-interface/web/heartbeat` | `media_id`、`bvid`、`aid`、`cid`、`played_time`、`csrf` |
| 番剧取流 | `GET pgc/player/web/playurl` | `ep_id` 或 `cid`、`qn`、`fnval=4048`；未登录或非会员仅低清晰度 |
| 弹幕 | `GET x/v2/dm/web/seg.so`；`GET x/v2/dm/wbi/web/seg.so`；`GET x/v2/dm/web/history/seg.so` | `type=1`、`oid={cid}`、`pid={avid}`、`segment_index`；`wbi` 版需签名；历史版需 `SESSDATA` 与 `date=YYYY-MM-DD` |

弹幕分段按 6 分钟一包，首包覆盖 `progress` 0–360000ms，镜像文档称每包最多 6000 条；`segment_index` 起始值文档未明确（常见实现从 1 开始），需要真实 cid 端到端验证。弹幕 protobuf 关键字段：

```proto
message DanmakuElem {
  int64 id = 1;
  int32 progress = 2;   // 毫秒
  int32 mode = 3;       // 1-3 滚动，4 底部，5 顶部，6 逆向，7 高级，8 代码，9 BAS
  int32 fontsize = 4;   // 18 小，25 标准，36 大
  uint32 color = 5;     // RGB888
  string midHash = 6;
  string content = 7;
  int64 ctime = 8;
  int32 weight = 9;
  string action = 10;
  int32 pool = 11;
  string idStr = 12;
  int32 attr = 13;      // bit0 保护，bit1 直播，bit2 高赞
  string animation = 22;
  DmColorfulType colorful = 24;
}

message DmSegMobileReply {
  repeated DanmakuElem elems = 1;
  int32 state = 2;
  DanmakuAIFlag ai_flag = 3;
  repeated DmColorful colorfulSrc = 5;
}
```

镜像文档说明该接口只返回普通弹幕（`pool=1`、`mode=1-7`）与代码弹幕（`pool=2`、`mode=8`），不含 BAS 弹幕（`mode=9`）与交互弹幕；字段表又把 `pool` 写成 0 普通、1 字幕、2 特殊，两处枚举冲突，需按真实响应处理。

### 5.5 Kotlin / Java / 其他语言参考库

| 仓库 | 状态（2026-12-22） | 许可 | 能力 |
|---|---|---|---|
| [czp3009/bilibili-api](https://github.com/czp3009/bilibili-api)（Kotlin） | 523 stars；最后 push 2020-10-04 | GPL-3.0 | 停更于 WBI 出现前，无 WBI 与新版登录 |
| SDLMoe/Yabapi（Kotlin） | 29 stars；最后 push 2023-02-11 | CC0-1.0 | 已归档 |
| SOCK-MAGIC/bilibili-api（Kotlin） | 0 stars；push 2025-12-17 | Apache-2.0 | 2025 年新建，规模极小 |
| [abcLiyew/BiliBili-API](https://github.com/abcLiyew/BiliBili-API)（Java） | 10 stars；push 2026-10-02 | MIT | 扫码/密码/短信登录、WBI 签名、视频、动态、搜索、AI 摘要等 |
| [guozhigq/pilipala](https://github.com/guozhigq/pilipala)（Dart，已归档） | 13,649 stars；最后 push 2025-05-14 | GPL-3.0 | WBI：`lib/utils/wbi_sign.dart`；接口常量：`lib/http/api.dart`；登录：`lib/http/login.dart`；播放/心跳：`lib/http/video.dart` |
| [CKopoer/BiliSail](https://github.com/CKopoer/BiliSail)（Dart） | 约 1.3k stars；push 2026-12-21 | GPL-3.0 | 2026 年活跃客户端，可参考其最新接口调用方式 |
| [rongyuio/bilibili](https://pkg.go.dev/github.com/rongyuio/bilibili)（Go） | v0.15.0；活跃 | AGPL-3.0 | WBI 自动缓存刷新、Cookie 导入保存、扫码/密码/短信登录 |
| Nemo2011/bilibili-api（Python） | 已关停；PyPI 17.4.2（2026-06-19） | GPL-3.0+ | 关停前覆盖 WBI、弹幕、字幕、登录、Cookie 刷新 |

结论：没有维护中的 Kotlin 库覆盖 WBI、网页/TV 登录、DASH playurl 与弹幕 protobuf。WBI 算法约 60 行，可自行实现；protobuf 用 `protobuf-kotlin` 或 Square Wire 从镜像中的 `dm.proto` 生成。

### 5.6 合规相关已核实事实

- 2026-01-28 的律师函与 2026-07-06 的《侵权告知函》直接指向“非公开 API 接口及其调用逻辑、参数结构、访问控制及安全认证机制”的收集、整理与传播；两个原始仓库均已停止维护并删除或清空内容。这是截至调研日可核实的最直接官方立场表达。
- 公开文档站已 404；镜像内容停在 2026-01-25；镜像原文档采用 CC-BY-NC 4.0（仅供学习与测试），主仓库 license 字段为 null。
- B 站官方《用户协议》《社区规范》《隐私政策》页面在 2026-12-22 抓取时返回 404 或为 JS 动态渲染，未能取得正文；其中关于非官方客户端、接口调用、账号出借、视频下载与二次分发的具体条号与原文未核实。`open.bilibili.com` 未取得开放 API 文档，是否存在可申请的开放 API 未核实。
- 因此，自研客户端所需的接口文档、签名参数与 appkey 集合全部依赖关停前的镜像或第三方源码；“接口是否可用、是否被风控、2026 年是否有协议变更”均无法通过公开权威渠道确认。

## 六、播放器与弹幕

### 6.1 Media3 / ExoPlayer（Android）

版本：最新稳定 1.11.1（2026-09-10），1.12.0-rc02（2026-12-21）；Google Maven group index 还能看到 1.11.2，与发布页不一致，锁定版本前需核对依赖解析。1.9.0 新增 `media3-ui-compose-material3`（PlayPauseButton、SeekBackButton、TimeText 等）。

依赖：

```kotlin
implementation("androidx.media3:media3-exoplayer:1.11.1")
implementation("androidx.media3:media3-exoplayer-dash:1.11.1")
implementation("androidx.media3:media3-ui:1.11.1")
implementation("androidx.media3:media3-ui-compose:1.11.1")
implementation("androidx.media3:media3-ui-compose-material3:1.11.1")
implementation("androidx.media3:media3-session:1.11.1")
implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
```

DASH 最小接入：

```kotlin
val cache = SimpleCache(
    File(context.cacheDir, "media"),
    LeastRecentlyUsedCacheEvictor(512L * 1024 * 1024),
    StandaloneDatabaseProvider(context), // 进程内单例
)
val cacheFactory = CacheDataSource.Factory()
    .setCache(cache)
    .setUpstreamDataSourceFactory(DefaultHttpDataSource.Factory())

val mediaSource = DashMediaSource.Factory(cacheFactory)
    .createMediaSource(MediaItem.fromUri(dashUri)) // 无 .mpd 后缀时显式 setMimeType(MimeTypes.APPLICATION_MPD)
player.setMediaSource(mediaSource)
player.prepare()
```

硬解与 Renderer：
- `DefaultRenderersFactory`：`setExtensionRendererMode(ON/PREFER)`、`setEnableDecoderFallback(true)`、`setMediaCodecSelector()`、强制异步/同步 MediaCodec 队列，以及实验 API `experimentalSetEnableMediaCodecVideoRendererPrewarming()`、`setVideoRendererEarlySchedulingThresholdUs()`、`experimentalSetLateThresholdToDropDecoderInputUs()`。
- 1.8.0 公开 `experimentalSetEnableMediaCodecBufferDecodeOnlyFlag`，scrubbing 默认使用 `BUFFER_FLAG_DECODE_ONLY`；1.11.0 新增 `MediaCodecVideoRenderer.Builder.setMaxEarlyUsThreshold()` 并默认启用动态调度。
- FFmpeg 扩展（`decoder_ffmpeg`）是音频解码扩展（`FfmpegAudioRenderer`），不发布到 Google Maven，需要本地构建，官方 README 只支持 Linux/macOS 构建，不支持 Windows；1.9.0 将 AV1 扩展从 libgav1 切换为 dav1d。不要把 FFmpeg 扩展当作视频硬解替代。

轨道选择（`DefaultTrackSelector`）：

```kotlin
val selector = DefaultTrackSelector(context)
val player = ExoPlayer.Builder(context).setTrackSelector(selector).build()
player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
    .setMaxVideoSize(1920, 1080)
    .setMaxVideoBitrate(4_000_000)
    .setMaxVideoFrameRate(60)
    .setMaxAudioChannelCount(2)
    .setMaxAudioBitrate(192_000)
    .setPreferredAudioLanguage("zh")
    .setPreferredTextLanguage("zh")
    .setTunnelingEnabled(true)
    .build()
```

HDR 没有专用 setter（抓取日 API 页面未列出），需用 `TrackSelectionOverride` 强制并真机验证；语言偏好不保证轨道存在，应检查 `Tracks` 后回退。

缓存与预加载：`SimpleCache` + LRU 驱逐用于播放缓存；离线下载用 `NoOpCacheEvictor`；`DefaultLoadControl.Builder` 可按流媒体/本地播放分别设置 `minBufferMs/maxBufferMs/bufferForPlaybackMs/bufferForPlaybackAfterRebufferMs`、目标缓冲字节、back buffer；`DefaultPreloadManager` 用于列表预加载，必须先设置 `Cache`，否则相关 API 抛 `IllegalStateException`，并通过 `TargetPreloadStatusControl` 观察 `PreloadStatus`。

版本要点：1.8.0 拖动预览 `setScrubbingModeEnabled`、`PreCacheHelper`、`DownloadHelper.Factory`；1.9.0 `StuckPlayerException` 卡死检测、默认 wake lock、`setAudioCodecParameters` / `setVideoCodecParameters`、轨道标签偏好；1.10.0 动态调度、Dolby Vision Profile 10、VVC in MP4、`media3-inspector-frame`、`media3-effect-lottie`；1.11.0 预加载排序器、`MediaSource.prepareSource(..., BandwidthMeter)`、HAGC 元数据、DASH CEA 字幕分组与多 Location 回退、`media3-datasource-ktor`、`PlayerPool` / `rememberPooledPlayer`。

### 6.2 弹幕引擎与渲染

| 项目 | 版本 / 状态 | 实现与许可 | 结论 |
|---|---|---|---|
| [bilibili/DanmakuFlameMaster](https://github.com/bilibili/DanmakuFlameMaster) | 0.9.25；最后提交 2018-03-01；约 8,000+ stars（未核实精确值） | Android View/SurfaceView/TextureView；多核优化与预缓存；支持 mode7；Apache-2.0 | 功能成熟但停更，只作协议与轨道算法参考，不建议新项目直接依赖 |
| [NihilDigit/tdanmaku](https://github.com/NihilDigit/tdanmaku) | 2 stars；pushed 2026-11-12；API 未稳定 | Compose Multiplatform 原生绘制；预排版、display list、时间轴查询、确定性 hash；GPL-3.0 | 架构先进但早期；GPL 需评估；iOS 仅验证到 klib 编译 |
| [larkz-hh/compose-danmaku](https://github.com/larkz-hh/compose-danmaku) | 0.2.0；2 stars；pushed 2026-10-04 | Compose overlay；按时间顺序贪心分轨；文本测量缓存；绘制阶段读状态；Apache-2.0 | 轻量，可作自研起点；点击仅在占用带生效、溢出可能重叠或丢弃、超宽不换行 |
| [open-ani/animeko](https://github.com/open-ani/animeko) | 22,727 stars；pushed 2026-12-13 | 100% Kotlin/Compose Multiplatform 应用 | CMP 应用架构参考，不是可复用弹幕库 |

自研渲染建议：用 `rememberTextMeasurer()` 测量并按弹幕样式缓存 `TextLayoutResult`，在独立层用 `DrawScope.drawText(...)` 绘制；把播放进度和弹幕状态放在绘制阶段读取（Compose 1.9 的 `@FrequentlyChangingValue` 可评估），避免每帧触发整页重组；用对象池复用弹幕对象，轨道分配按时间与速度做贪心，固定/顶部/底部弹幕单列；视频层与弹幕层分离（SurfaceView/TextureView 独立层或 Compose 独立 Canvas 层）。参考实现可直接看 myBV 的 `player/shared/.../player/danmaku/DanmakuEngine.kt`、bilimiao2 的 `:danmaku-engine` 模块与 Orbit 的 DFM-Next（README 称 60 帧平滑渲染）。

### 6.3 图片加载与降采样

- Coil 3.7.0（Maven 元数据 2026-12-08）：支持 Android、JVM、iOS、macOS、JS、WASM；`coil-gif` / `coil-video` 仍仅 Android，`coil-svg` 跨平台。Android/JVM 网络层可用 `coil-network-okhttp`，CMP 全平台用 `coil-network-ktor3`。
- `ImageRequest.Builder` 可用：`size`、`precision`、`maxBitmapSize`、`scale`、`allowHardware`、`bitmapConfig`、`allowRgb565`、`premultipliedAlpha`、`allowConversionToBitmap`、`memoryCachePolicy`、`memoryCacheKey*`、`decoderFactory` 等。
- 列表缩略图必须显式设 `size`，不要按原图解码；需要读取像素或变换时关闭 `allowHardware`；`allowRgb565` 省内存但损失色彩，应测试；列表缩略图与大图详情分开设置内存缓存策略。
- B 站 CDN 图片可在原图后缀追加参数：`...jpg@672w_378h_1c.webp`、`@672w_378h_1c_100q.webp`、`@672w_378h_1c_!web-home-common-cover.avif`。这些是 CDN 私有约定，完整语义未核实；封装成 URL 构造器，优先请求约 2× 容器尺寸的 WebP/AVIF，失败回退原图，不要写死单个 `i0` 域名。
- 备选 Kamel 1.0.9（Maven 最后更新 2026-01-17，Apache-2.0），活跃度明显低于 Coil 3.7.0，新项目优先 Coil。

## 七、Compose 性能与启动优化

### 7.1 Compose 版本与编译器

- Compose UI 1.13.1（2026-12-02）、BOM 2026.12.00；1.14.0-alpha03 是最新 alpha。Compose 1.12.0 要求 compileSdk 37、AGP 9.2.0 最低；1.13.0 要求 compileSdk 37.1；1.10 将 minSdk 从 21 提到 23。
- Strong skipping 自 Kotlin 2.0.20 起默认开启：稳定参数用 `equals` 比较，不稳定参数用 `===` 比较，所有 restartable composable 自动可跳过。`@Immutable` / `@Stable` 只应在 equals 便宜且真实不可变时使用；`MutableState`、`SnapshotStateMap`、`SnapshotStateList` 被视为稳定。
- 打开编译器报告与稳定性配置：

```kotlin
composeCompiler {
    reportsDestination = layout.buildDirectory.dir("compose_compiler")
    stabilityConfigurationFiles.add(
        rootProject.layout.projectDirectory.file("compose_stability.conf"),
    )
}
```

插件 ID 为 `org.jetbrains.kotlin.plugin.compose`。先看报告定位不稳定参数与不可跳过 composable，再决定是否加稳定性配置；不要把实际可变类型标成稳定。bilby 的 `compose_stability.conf` 是现成样例（13 条规则，覆盖 `kotlin.collections.List/Set/Map`、`java.time.*`、`kotlinx.coroutines.flow.*`、弹幕与 data/player 包）。

### 7.2 稳定性与重组控制

- 标准 `List/Set/Map` 对 Compose 编译器不稳定；`kotlinx.collections.immutable` 集合稳定但 equals 可能昂贵，不要无差别替换。
- `derivedStateOf` 只适合“输入变化频率高于 UI 需要”的场景（如 `listState.firstVisibleItemIndex > 0`），官方文档指出其开销较高，不要用来简单组合多个状态。
- `rememberUpdatedState` 用于在长生命周期 lambda 中读取最新值；`snapshotFlow` 把 Snapshot 状态转成 Flow。
- `LazyColumn` 提供稳定 `key`（如 avid/bvid）与 `contentType`；不要用 index 作 key。
- 播放位置与弹幕位置不要放进驱动整页重组的 `State`，用绘制阶段读取或独立层隔离；`PausableComposition`（1.8）适合不可见页面的组合暂停，不要替代播放器业务暂停。
- Compose 1.7 启用 strong skipping 与 `nonSkippingGroupOptimization`；1.8 `PausableComposition`；1.9 `@FrequentlyChangingValue`、`@RememberInComposition`、`@Stable` / `@Immutable` 迁移到 `runtime-annotation`、`PausableComposition.isApplied/isCancelled`；1.10 重构 Retain API（`RetainedValuesStore`、`RetainedEffect`、`@DoNotRetain`）；1.11 实验性重写 `SlotTable`（长列表重排超过 2 倍加速，多数操作约 10% 加速，默认关闭）；1.12 实验性 `LinkTable`；1.13 `computedStateOf {}` / `ComputedState`、`produceState` / `collectAsState` 支持 `SnapshotMutationPolicy`、`RecompositionTracer`。生产项目不要启用实验性 SlotTable/LinkTable；`computedStateOf` 可评估替代 `derivedStateOf`。

### 7.3 Baseline Profiles、Startup Profiles 与 Macrobenchmark

| 项 | 版本 / 要求 |
|---|---|
| `androidx.baselineprofile` Gradle 插件 | 稳定 1.5.0；alpha 1.6.0-alpha04 |
| `androidx.benchmark:benchmark-macro-junit4` | 1.5.0（2026-09-09） |
| `androidx.profileinstaller:profileinstaller` | 1.4.1 |
| AGP | 最低 8.0；8.2 起支持 startup profile；8.3 起 DEX layout 优化默认开启；9.1 起库模块支持完整 source-set；当前稳定 9.5.3 |
| Benchmark 1.5.0 | UiAutomator 2.4；Perfetto v56；AGP 9 下不再需要 `newDsl=false`；支持 KMP 部分 baseline profile |

生成器配置（`baseline-profile` 模块）：

```kotlin
plugins {
    id("com.android.test")
    id("androidx.baselineprofile")
}

android {
    targetProjectPath = ":app"
}

baselineProfile {
    managedDevices += "pixel6Api31"
    useConnectedDevices = false
}
```

`app` 模块应用 `androidx.baselineprofile` 并添加 `baselineProfile(project(":baseline-profile"))`。规则覆盖启动、首页、视频详情、播放、弹幕加载五条路径；用 UiAutomator 驱动真实交互：

```kotlin
@get:Rule
val baselineProfileRule = BaselineProfileRule()

@Test
fun generateBaselineProfile() = baselineProfileRule.collect(
    packageName = "com.example.app",
) {
    uiAutomator {
        startApp("com.example.app")
        onElement { text("Home") }.click()
        // 进入视频详情、开始播放、加载弹幕
    }
}
```

Startup Profile 需要 AGP 8.2+ 与 Macrobenchmark 1.2+；对启动路径依赖设置 `includeInStartupProfile=true`，生成文件位于 `src/<variant>/generated/baselineProfiles/startup-prof.txt`。官方文档称 startup profile 相比仅 baseline profile 可带来约 15%–30% 的启动提升，DEX layout 优化自 AGP 8.3 默认开启；库模块不能贡献 startup profile，需由应用模块统一生成。实际收益必须在自己的启动路径上用 Macrobenchmark 测量（`StartupTimingMetric`、`FrameTimingMetric`、`TraceSectionMetric`，看 p50/p95）。

### 7.4 R8 与线上卡顿

- R8 full mode 自 AGP 8.0 起默认开启；移除 `android.enableR8.fullMode=false`，并用启动基准验证反射/序列化 keep 规则。
- JankStats 稳定坐标为 `androidx.metrics:metrics-performance:1.0.0`；`JankStats.createAndTrack(window, listener)`，监听 `OnFrameListener` 的 `FrameData`（`isJank`、`frameDurationUiNanos`、`frameStartNanos`、`states`）。`FrameData` 会被复用，回调不能保存引用或做重活；页面不可见时设 `isTrackingEnabled = false`。API 24 用 CPU 时间、API 31+ 用 overrun 判断，跨 API 的卡顿归因不能直接比较。
- 桌面端：CMP 1.13.0 支持 AppCDS/AOT（`buildTypes.release.aot { mode = AotMode.AotPrebuild }`），官方数据 macOS M1 Ultra 冷启动 2017→424ms（4.8×），Windows 1356→650ms（2.1×），建议 JBR 25。

## 八、跨平台桌面方案

### 8.1 Compose Multiplatform 1.13.0 现状

- 最新稳定 1.13.0（2026-12-01），1.14.0-alpha01 已预发布。1.13.0 要求 Kotlin 2.4.20（k/native 最低 2.4.0，js/wasm 最低 2.4.20），生态最新 Kotlin 为 2.5.0；兼容性文档仍写最低 Kotlin 2.1.0，与 release notes 冲突，以 release notes 为准。Android 最低 SDK 提到 24，compileSdk 37.1。
- 支持平台：Linux Ubuntu 20.04（x86-64、arm64）、Windows 10（x86-64、arm64）、macOS 13 arm64。JDK 运行需 11+，打包需 17+。
- 1.13.0 变化：Skottie 不再随包提供（需显式加 `org.jetbrains.skiko:skiko-skottie` 与桌面 runtime）；移除 `ComposeUiFlags.useLegacyRenderNodeLayers`；桌面 `CenteredOnScreen` / `AlignedToScreen` 重命名；1.12.0 起 Skia 升级到 Milestone 150；1.12.0 新增实验性 `androidx.compose.ui.window.v2` 的 `WindowState` / `DialogState`（多窗口定位、尺寸约束、相对父窗口对话框）。

### 8.2 Linux 运行时与打包

- Wayland：未发现官方原生 Wayland 支持声明；issue 日志显示走 AWT-XAWT / XToolkit，经 XWayland 运行（#119 GNOME 黑边、#1631 SIGSEGV、#2475 缩放卡顿已关闭）。IME 历史 issue（#1741、#2758）已关闭，当前 Linux IME 状态未核实。
- 托盘：`Tray()`、`rememberTrayState()`、`TrayState.sendNotification()`、`rememberNotification()`、`Item(...)`、`exitApplication()`、`isTraySupported`；无托盘时向 stderr 报错不抛异常；通知仅 None/Info/Warning/Error 四种。
- 帧节奏：`ComposePanel` + `RenderSettings.SwingGraphics` 的帧节奏默认关闭，Linux 可设 `skiko.swing.frame.pacing=true`，必要时 `skiko.swing.frame.pacing.forceTimer=true`；Linux 没有 macOS/Windows 那样的同步 live-resize 开关。
- 打包：`packageDeb`、`packageRpm`、`packageDistributionForCurrentOS`、`createDistributable`、`runDistributable`；输出在 `build/compose/binaries`。交叉编译不支持，Linux 包必须在 Linux 上构建。jlink 不会自动探测模块，需 `modules("java.sql")` 或 `includeAllModules = true`；ProGuard 7.8.0 默认（JDK 25 需要 ≥7.8.0）；资源按 `common`、`<os>`、`<os>-<arch>` 放置，运行时读 `compose.application.resources.dir`。Linux arm64 在打包文档中没有专项说明，未核实；mediamp Linux 后端只列 x86_64。

### 8.3 桌面媒体播放方案

| 方案 | 版本 / 状态（2026-12-22） | 许可 | 适用性 |
|---|---|---|---|
| [mediamp](https://github.com/open-ani/mediamp) | README 记录 0.6.0（对应 CMP 1.13.0、Kotlin 2.5.0）；GitHub Releases 最新 0.5.1（发布日期未核实）；159 stars；pushed 2026-12-21 | 代码 Apache-2.0；`mediamp-mpv` Android AAR Apache-2.0 + LGPL-2.1-or-later；`mediamp-mpv-runtime-linux-x64` 为 GPL-3.0；VLC 后端已弃用 | Android=ExoPlayer，JVM Windows/macOS/Linux x86_64=MPV，iOS=AVKit，wasm=HTMLVideoElement；提供 `MediampPlayerSurface`、`rememberMediampPlayer()`；pre-1.0，API 可能破坏性变更 |
| [vlcj](https://github.com/caprica/vlcj) | 4.12.1 稳定；5.0.0-M6；VLCJ 4.x 需 VLC 3.0.0+，5.x 需 VLC 4.0（仍在开发） | GPL-3.0-or-later；可购商业许可 | JVM AWT/Swing/JavaFX；CMP 集成需通过 Swing 互操作；生产用 4.12.1 + VLC 3.x |
| libmpv + JNA | 未发现成熟独立 JNA 绑定（`libmpv language:Java` 仅 6 个仓库，均为播放器/模块） | libmpv 按构建为 GPL/LGPL | 需自封装事件循环、渲染上下文、音视频同步与打包，首版不建议 |
| [JavaCV](https://github.com/bytedeco/javacv) | Maven 最新 1.5.11（2024-11-16）；README 出现 1.5.14 但 Maven 未验证 | 未核实（按模块分别核对） | 转码、抽帧、滤镜、自定义解码管线，不是开箱播放器 |
| JavaFX Media | 稳定线 27.0.1.1；最新 28-ea+12（2026-11-17） | 未核实 | 简单播放；DASH/HDR/字幕/编解码覆盖需实测 |
| [GStreamer gst1-java-core](https://github.com/gstreamer-java/gst1-java-core) | 1.4.0（Maven 时间 2021-01-14） | 未核实 | 需本机安装 GStreamer；适合自定义管线与 Linux 原生集成，打包复杂 |

结论：需要开箱可播的 CMP 桌面 Linux 方案时，`mediamp 0.6.0 + MPV` 是当前 README 明确列出 Linux x86_64 的 CMP 原生方案，但 Linux 运行时 GPL-3.0 会影响分发方式；能接受 VLC 依赖与 GPL 或商业许可时用 vlcj 4.12.1。arm64 Linux 无现成媒体后端声明（未核实）。

## 九、若自研：建议的技术路线

```mermaid
flowchart TB
    UI["Compose UI<br/>MaterialExpressiveTheme · adaptive · Navigation3"] --> VM["ViewModel / 状态持有者"]
    VM --> DOMAIN["core:domain"]
    DOMAIN --> DATA["core:data / Repository"]
    DATA --> NET["core:network<br/>Ktor + kotlinx.serialization + WBI/App 签名"]
    DATA --> DB["core:database / datastore<br/>Room KMP · DataStore KMP"]
    UI --> PLAYERAPI["core:player 接口<br/>expect/actual"]
    PLAYERAPI --> M3["androidMain: Media3 1.11.1 DASH"]
    PLAYERAPI --> MPV["desktopMain: mediamp 0.6.0 + MPV"]
    UI --> DANMAKU["core:danmaku<br/>Compose Canvas + TextMeasurer"]
    UI --> IMG["Coil 3.7.0"]
```

推荐基线（2026-12-22 的可用版本）：

| 层 | 选型 | 版本 |
|---|---|---|
| 构建 | AGP / Gradle / JDK / Kotlin / KSP | AGP 9.5.3；Gradle 9.6.0；JDK 17；Kotlin 2.5.0（CMP 1.13 要求 ≥2.4.20）；KSP 2.3.16；compileSdk 37 |
| UI | CMP + Material3；Android 专用页面可直接用 AndroidX Material3 | CMP 1.13.0；`org.jetbrains.compose.material3:material3:1.13.0`（基于 Jetpack Material3 1.5.0）；AndroidX `material3` 1.5.0；adaptive 1.3.0（CMP adaptive 1.4.0-alpha01）；Navigation3 1.2.x；Lifecycle 2.11.0 |
| DI | Android 端 Hilt；共享模块 Koin 或 Metro | Hilt 2.59；Koin 4.2.2；Metro 1.6.1 |
| 网络与序列化 | Ktor + kotlinx.serialization + OkHttp（Coil 用） | Ktor 3.6.3；serialization 1.13.0；Coil 3.7.0 |
| 存储 | Room KMP + DataStore KMP | Room 2.8.5（含 JVM/Linux artifacts）；DataStore 1.3.0；SQLDelight 2.4.1 备选 |
| 播放 | Android Media3；桌面 mediamp + MPV 或 vlcj | Media3 1.11.1；mediamp 0.6.0；vlcj 4.12.1 |
| 弹幕 | 自研 protobuf 解析 + Compose Canvas 层 | protobuf-kotlin 或 Wire；`rememberTextMeasurer()` + `drawText` |
| 图片 | Coil 3 | `coil-compose` + `coil-network-okhttp`（Android/JVM）或 `coil-network-ktor3` |
| 性能 | Compose 编译器报告 + 稳定性配置；Baseline/Startup Profile；JankStats；R8 full | baselineprofile 1.5.0；macrobenchmark 1.5.0；profileinstaller 1.4.1；metrics-performance 1.0.0 |

按模块可借鉴的项目：

| 模块 | 参考项目 | 借鉴内容 |
|---|---|---|
| MD3e 与响应式布局 | Androidify、bilby、BiliPai、Orbit Vision、Now in Android（仅架构/自适应导航） | MaterialExpressiveTheme/MotionScheme、adaptive navigation 与 ListDetail/SupportingPane、大屏分栏、`currentWindowAdaptiveInfoV2()`；Androidify 的 `build-plugin`；bilby 的稳定性配置；BiliPai 的手机/平板布局 |
| 模块化架构 | Now in Android、Androidify、architecture-samples | `app + feature-api/impl + core:*` 模块边界；约定插件；Hilt/Room/DataStore/Baseline Profile/Roborazzi 的模块化接入 |
| B 站 API、登录与签名 | PiliPala（已归档，`lib/utils/wbi_sign.dart`、`lib/http/api.dart`、`lib/http/login.dart`、`lib/http/video.dart`）、BiliSail（2026 活跃）、abcLiyew/BiliBili-API（Java）、rongyuio/bilibili（Go）、bilibili-API-collect 的 pskdje 镜像 | WBI 与 App 签名、网页/TV 扫码、Cookie 刷新、playurl、弹幕 proto；接口行为需自行端到端验证 |
| 播放器与弹幕 | Media3 官方文档、bilimiao2（`:danmaku-engine`、`:benchmark`、baseline-prof）、myBV（DanmakuEngine、compose_compiler_config）、Orbit（DFM-Next/Media3 DASH）、tdanmaku、compose-danmaku、DanmakuFlameMaster（算法参考） | DASH 缓存/轨道/解码器调优；独立弹幕层与轨道算法；性能测量与 Baseline Profile 规则 |
| 跨平台桌面 | mediamp、bilimiao2 `desktop-app`、BiliCompose、BiliPai-Windows、GiliGili、bilibili-linux | CMP 桌面 + MPV 集成；桌面打包与资源布局；Linux 原生方案/Electron 对照 |

落地顺序（按依赖与风险）：

1. KMP 工程骨架：`core:designsystem` 放 MaterialExpressiveTheme/MotionScheme 与 adaptive 导航；`core:network` 实现 WBI、App 签名、网页/电视扫码登录；`core:player` 只留最小接口；先做 Android 纵向切片（首页、详情、Media3 DASH、弹幕分片 + Compose Canvas、Coil 显式尺寸）。
2. 大屏适配：`currentWindowAdaptiveInfoV2()` + `ListDetailPaneScaffold` / `SupportingPaneScaffold` + `NavigationSuiteScaffold`；按 Android 16/17 规则验证 ≥600dp 窗口的方向变化与自由窗口。
3. 性能工程：打开 compose 编译器报告并加 `compose_stability.conf`；`:baseline-profile` 模块覆盖启动、首页、详情、播放、弹幕；启用 Startup Profile；Macrobenchmark + JankStats 验收；Media3 预加载与 SimpleCache；图片全部走显式 `size` 与 CDN 缩放后缀。
4. 桌面端：`desktopMain` 接 CMP 1.13.0，播放用 mediamp 0.6.0 + MPV（评估 GPL 运行时），在 Linux 上构建 `packageDeb`；验证 XWayland、IME、托盘与 arm64 缺口；与 Android 共用 `commonMain` 的 ViewModel、Repository 与弹幕引擎。
5. 出口前复核：由于协议文档停更且原仓库已被要求停止传播，接口层需把签名、端点和错误码集中封装，保留真实响应测试；对每个接口做可用性回归，不把 2026-01-25 前的文档当作 2026-12 后的行为保证。

## 十、未核实与冲突清单

| 项 | 状态 / 差异 | 处理建议 |
|---|---|---|
| MD3e 严格实现程度 | 没有项目能被证实“严格/完整”MD3e；Orbit Vision 为 README 自述，bilby 为依赖与注释证据，myBV 为 topics 与设计文档 | 自研时以 Material3 1.5.0 API 参考与 Androidify 源码为准，逐个组件核对，不采信 README 文案 |
| 客户端性能证据 | 各项目的 Compose 稳定性配置、Baseline Profile、图片降采样、硬解启用率多数未核实；BiliPai 与 BiliSail 的 stars 只有 shields 取整值 | 只把可读源码与文件树当作证据；自建 macrobenchmark 验收 |
| API 文档有效性 | 镜像停在 2026-01-25；WBI 表、`bili_ticket` 密钥、appkey、`ExClimbWuzhi`、`buvid_fp` / `_uuid` / `b_lsid` 在 2026 年是否变化未核实 | 用真实账号/真实 cid 做端到端探测；对未知字段不编造算法 |
| 弹幕 `pool` 枚举 | 文档字段表写 0 普通/1 字幕/2 特殊，接口说明写返回 `pool=1` 普通与 `pool=2` 代码弹幕 | 按实际响应建模，先记录原始 protobuf 再解析 |
| 弹幕 `segment_index` 起始值 | 文档未明确，常见实现从 1 开始 | 实测确认，处理 0/1 两种可能 |
| Media3 版本 | 发布页 1.11.1，Google Maven group index 出现 1.11.2 | 依赖解析确认后再锁定；1.12.0-rc02 仅预研 |
| Material3 SplitButton | 发布说明写 `SplitButton` 替代 `SplitButtonLayout`，1.5.0/1.6.0-alpha03 源码与 API 文档只有 `SplitButtonLayout` | 以源码与 API 文档为准，使用 `SplitButtonLayout` |
| CMP 与 Material3/Adaptive 版本 | CMP 1.13.0 的 material3 基于 1.5.0；CMP adaptive 1.4.0-alpha01 与 AndroidX 1.4.0-alpha03 不同；`MaterialExpressiveTheme` 未直接出现在 CMP API 索引页 | 在 CMP 1.13.0 工程内做编译验证；跨平台 adaptive 先小范围试点 |
| CMP 兼容性文档冲突 | 文档写最低 Kotlin 2.1.0、Android 5.0；1.13.0 release notes 写 Kotlin 2.4.20、Android 最低 24、compileSdk 37.1 | 以 release notes 为准 |
| CMP Linux arm64 | 兼容性文档列 Linux arm64；打包文档无专项说明；mediamp Linux 仅 x86_64 | 先支持 x86_64；arm64 需实机验证打包与媒体后端 |
| mediamp 版本 | README 记录 0.6.0，GitHub Releases 最新 0.5.1 | 用 Maven 依赖解析与源码 tag 确认；pre-1.0 锁定版本 |
| vlcj 5.x 前提 | 5.0.0-M6 已发布，但要求 VLC 4.0，而 VLC 4 仍在开发 | 生产使用 4.12.1 + VLC 3.x |
| JavaCV 版本 | Maven 最新 1.5.11（2024-11-16），README 示例出现 1.5.14 | 以 Maven 解析结果为准 |
| 官方协议与开放平台 | 官方《用户协议》《社区规范》《隐私政策》页面 404 或 JS 渲染；`open.bilibili.com` 未取得开放 API 文档 | 具体条号与开放 API 申请路径未核实，不引用二手转述 |
| NIA 版本目录 | Compose BOM 2025.09.01，比 Androidify 的 2026.05.01 旧，可能仓库迭代慢或镜像缓存 | 以 GitHub 实时文件为准再核对 |
