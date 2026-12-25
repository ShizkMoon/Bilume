# Bilume

Bilibili 第三方 Android 客户端，Kotlin + Jetpack Compose + Material 3 Expressive。

## 当前范围

- 平台：Android 手机、平板与折叠屏，`minSdk 26`、`targetSdk 37`。Linux 桌面 1.0 不交付，只保留纯 JVM core 接缝。
- 设计：纯 Material 3 Expressive。Android 12+ 动态取色，低版本回退品牌种子色 `#FB7299`，对比度三档。五档宽度断点 `Compact/Medium/Expanded/Large/XL` 驱动布局与导航。使用 `PrimaryTabRow`、`ModalBottomSheet`、`ShortNavigationBar`、`NavigationBar`、`NavigationRail`、`WideNavigationRail`、Material3 1.5.0 Flexible AppBar（动态/消息/番剧/个人页）；首页为紧凑 `HomeTopBar`（tonal 头像入口 + 56dp 搜索胶囊），视频卡为透明无边框 `BilumeCard`，游客“我的”页为账号卡 + “我的服务” 2×2，设置分组带图标与 56dp 行，视频操作条为 5 项等宽卡片，`BilumeButton`/`BilumeIconButton` 按下形状 morph。字体使用系统默认 Roboto 与 Material3 30 个 style，不内嵌字体文件。
- 设计预览：`docs/design-preview.html`（自包含 HTML 交互原型，非 Android 原生实现）展示 v3 视频页：播放器固定，简介/评论/推荐用 Secondary Tabs + 横向 pager；宽屏左舞台/右面板；截图见 `docs/screenshots/`。Android 1.0 视频详情仍为旧纵向布局，迁移待做。
- 架构：单 Activity，Navigation 3，手工依赖注入（`AppContainer`）。`feature:*` 不直接依赖 `core:network`、`core:database`、`core:datastore`，feature 之间不相互依赖。纯 JVM core 为 `core:model`、`core:common`、`core:network`、`core:player`、`core:danmaku`。默认不引入 WebView。
- 依赖规则由根任务 `architectureCheck` 检查。
- 性能（2026-12-23）：启动壳先出帧，仓库与 ImageLoader 后台预热；列表移出 `BoxWithConstraints`；播放器位置/字幕按叶子流订阅，位置事件带 epoch 防旧快照串页；具备帧耗时 benchmark 与拆分后的 Baseline/Startup Profile 生成器。构建、模拟器测量与未验证项见 `docs/performance-2026-12-23.md`。

## 功能状态

统计日期 2026-12-22。下表依据当前源码、构建与测试结果整理。

| 功能 | 状态 |
| --- | --- |
| 首页推荐/热门、继续观看（横向 16:10 封面卡）、下拉刷新 | 已实现，带单测；紧凑顶栏搜索胶囊与无边框视频卡已模拟器查看 |
| 搜索（历史、建议、结果 Tab） | 已实现，带单测 |
| 动态流 | 已实现，带单测；点赞/转发写端点默认 gated |
| 视频详情、DASH Media3 播放器、手势、画质切换、字幕、PiP | 代码已实现，带单测；详情统计/UP/操作条与播放器控件已模拟器查看，DASH 播放与弹幕已跑通，真机与实网未验证；Android 仍为旧纵向详情布局，v3 简介/评论/推荐分页与左舞台/右面板仅完成设计原型，待迁移 |
| 播放控制（倍速面板 0.5–2.0x、记住倍速、键盘快捷键、控件自动隐藏） | 已实现，带单测；模拟器已查看 SpeedSheet 与跨视频记住倍速，硬件键盘手感未验证 |
| 自研弹幕引擎与 Compose 覆盖层、弹幕设置 | 已实现，带单测；未实网验证 |
| 时间轴标记与空降（view_points、本地密度、SponsorBlock 兼容节点，默认节点留空） | 已实现，带单测；未实网验证 |
| 评论（只读列表、排序、回复展开） | 已实现，带单测 |
| 登录：扫码 | 已实现，带单测 |
| 登录：密码 | 流程与状态机已实现，带单测；密码与短信验证码通过系统 WebView 极验（gettype 配置预取 + fullpage）完成，取消/失败不提交 |
| 登录：短信 | 已恢复短信页签、国家区号、发送验证码倒计时与短信登录；实网与模拟器 WebView 未验收，未向真实手机号发送 |
| 我的、历史、收藏、稍后再看、用户空间 | 已实现；ProfileViewModel 带单测；游客态账号卡 + “我的服务” 2×2 已模拟器查看；稍后再看远端同步 gated |
| 深链与 b23.tv 短链 | 已实现，带单测；实网未验证 |
| 设置（外观、播放、弹幕、内容与隐私、存储、关于；含“记住倍速”） | 已实现，带单测；分组图标与 56dp 行已模拟器查看 |
| 番剧（PGC） | 页面与状态机已实现，带单测；T26 契约未冻结，默认 gated，显示占位状态 |
| 私信 | 页面与状态机已实现，带单测；T26 契约未冻结，默认 gated，显示占位状态 |
| 弹幕发送 | 状态机与仓库已实现，带单测；T26 契约未冻结，默认 gated |
| 评论发送、评论点赞/点踩、视频点赞/投币/收藏/关注 | 仓库、乐观更新与回滚已实现，带单测；写操作已接入真实 B站 API（`BiliWriteApi`、`BiliCommentWriteApi`、`BiliActionApi`）；真实账号写操作未实网验证 |
| 后台音频 | `PlaybackService` 已在 `core:player-media3` 的 Manifest 声明并经合并进入 app（`exported=false`、`foregroundServiceType=mediaPlayback`、Media3 intent-filter）；未接入播放流程，不会启动 |

## 技术栈

| 项 | 版本与配置 |
| --- | --- |
| JDK / Gradle / AGP | JDK 17+（本机 JDK 21，字节码目标 17）/ Gradle 9.6.0 / AGP 9.5.3 |
| Kotlin / KSP | Kotlin 2.5.0 / KSP 2.3.16 |
| Android SDK | compileSdk 37.1、targetSdk 37、minSdk 26、buildTools 37.0.0 |
| Compose | Compose BOM 2026.12.00、Material3 1.5.0 |
| 自适应 / 导航 | material3-adaptive 1.3.0、navigation3 1.2.2、lifecycle 2.11.0、savedstate 1.4.0 |
| 依赖注入 | 手工 `AppContainer`；feature 约定插件声明 Hilt 2.59，代码未使用 Hilt 注解 |
| 存储 | Room 2.8.5、DataStore 1.3.0、Android Keystore AES-GCM |
| 网络 / 序列化 | Ktor 3.6.3、OkHttp 5.5.1、kotlinx.serialization 1.13.0、kotlinx.coroutines 1.11.0 |
| 图片 / 媒体 | Coil 3.7.0、Media3 1.11.1（exoplayer、exoplayer-dash、datasource-okhttp、ui-compose、ui-compose-material3、session） |
| 性能 / 测试 | baselineprofile 1.5.0、macrobenchmark 1.5.0、profileinstaller 1.4.1；Baseline/Startup Profile 已生成到 `app/src/release/generated/baselineProfiles/`（macrobenchmark 未运行）；JUnit 4.13.2、kotlin-test、Turbine 1.2.1、Robolectric 4.18.1、Roborazzi 1.56.0（已声明，未接入） |

## 模块结构

| 模块 | 职责 |
| --- | --- |
| `:app` | Application、`MainActivity`、`AppContainer`、Nav3 装配、自适应外壳与主题入口 |
| `:core:model`、`:core:common`、`:core:network`、`:core:auth`、`:core:datastore`、`:core:database`、`:core:data` | 领域模型、错误与分页、B 站协议与客户端、登录状态机、加密存储与设置、Room 缓存、仓库与乐观更新 |
| `:core:player`、`:core:player-media3`、`:core:danmaku`、`:core:danmaku-ui` | 播放器契约与 DASH 清单、Media3 实现、弹幕协议与轨道调度、Compose 弹幕覆盖层 |
| `:core:designsystem`、`:core:ui`、`:core:navigation` | MD3e 主题与五档断点、领域组件、Nav3 路由与深链 |
| `:feature:home`、`:feature:search`、`:feature:dynamic`、`:feature:video`、`:feature:login`、`:feature:profile`、`:feature:bangumi`、`:feature:messages`、`:feature:settings` | 各页面与 ViewModel；feature 只依赖 UI、数据、导航契约 |
| `:baseline-profile`、`:benchmarks` | Baseline Profile 生成器与启动宏基准，需要设备或模拟器 |
| `build-logic` | 约定插件 `bilume.jvm.library`、`bilume.android.library`、`bilume.android.feature`、`bilume.android.application`、`bilume.android.test` |

## 构建

环境要求：

1. 安装 JDK 17 或更高版本，本机为 JDK 21。
2. 安装 Android SDK，包含 compileSdk 37.1 与 buildTools 37.0.0。
3. 在根目录创建 `local.properties`，写入 `sdk.dir=<Android SDK 路径>`。该文件已被 `.gitignore` 忽略。

常用命令：

| 命令 | 作用 |
| --- | --- |
| `./gradlew :app:assembleDev` | 构建 dev APK，输出到 `app/build/outputs/apk/dev/app-dev.apk` |
| `./gradlew test :app:testDevUnitTest` | 运行全部模块单元测试 |
| `./gradlew :app:lintDev` | 运行 dev 变体 Lint |
| `./gradlew architectureCheck` | 检查模块依赖规则 |
| `./gradlew :app:assembleDev :app:assembleRelease checkReleaseApkSize architectureCheck :baseline-profile:assemble :benchmarks:assemble` | 全量构建、APK 体积门禁、架构检查与性能模块编译 |
| `./gradlew :app:generateReleaseBaselineProfile --no-build-cache` | 在已连接的设备或模拟器上生成 release Baseline Profile 与 startup profile |

2026-12-22 以 `--no-build-cache` 验证全量构建与检查通过（3m43s，1856 tasks）：`./gradlew test :app:testDevUnitTest :app:assembleDev :app:assembleRelease :app:lintDev :baseline-profile:assemble :benchmarks:assemble architectureCheck checkReleaseApkSize`。单测 92 suites / 780 次执行通过，0 失败 0 错误 0 跳过（`:app` dev 与 debug 各 18 项重复，唯一用例约 762）；Lint 0 errors / 14 warnings（NewerVersionAvailable 8、AppLinkWarning 2、AndroidGradlePluginVersion、GradleDependency、DataExtractionRules、ObsoleteSdkInt）；dev APK 24,957,136 bytes，release unsigned APK 3,989,948 bytes（3.81 MB，15 MB 预算内）。另在 AVD CampusRun_API36（API 36、x86_64）用 `./gradlew :app:generateReleaseBaselineProfile --no-build-cache` 生成 `app/src/release/generated/baselineProfiles/baseline-prof.txt` 与 `startup-prof.txt`（各 26,521 / 26,520 行，约 2.6 MiB），随后重新执行 `:app:assembleRelease` 与 `checkReleaseApkSize` 通过。unsigned APK 不可直接安装。

Windows 下可在 Git Bash 或 WSL 中使用上述命令；在 PowerShell 或 CMD 中使用 `.\gradlew.bat :app:assembleDev` 等，任务名前的冒号保持不变。

## 文档

- [PRODUCT.md](PRODUCT.md)：产品定位、原则与非目标
- [DESIGN.md](DESIGN.md)：设计系统、token 与组件规范
- [docs/PRD.md](docs/PRD.md)：功能需求、非功能需求与里程碑
- [docs/technical-design.md](docs/technical-design.md)：架构、模块、交付 DAG、风险与未决项
- [docs/player-engine.md](docs/player-engine.md)：播放器与 DASH 设计
- [docs/danmaku-engine.md](docs/danmaku-engine.md)：弹幕引擎设计
- [docs/bilibili-client-research.md](docs/bilibili-client-research.md)：B 站客户端与技术方案调研
- [docs/research-2026-12-22/](docs/research-2026-12-22/)：BiliPai、登录与 PGC、空降与 CDN 调研
- [docs/implementation-status.md](docs/implementation-status.md)：模块、里程碑与 DAG 票据的实际落地状态
- [docs/design-preview.html](docs/design-preview.html)：v3 交互设计预览（自包含 HTML，非 Android 原生实现）
- 设计预览截图：[手机评论](docs/screenshots/phone-comments.webp)、[手机推荐](docs/screenshots/phone-related.webp)、[平板](docs/screenshots/tablet.webp)、[桌面](docs/screenshots/desktop.webp)

参考对齐：Bilby（16:10 封面、统一 PaneSheet、零红点、播放器深色 chrome、视频页左深色舞台 + 右侧 tabs/pager）、BiliPlus（倍速面板与记住倍速、增强不抢原层级）、Orbit（焦点描边、键盘快捷键、控件自动隐藏与切换回滚）、BiliPai（首页/视频控制/我的/设置布局对照）、meticha/material-3-expressive-catalog（M3 1.5.0 组件 API 核对）、M3E-Skills 1.10.0（baseline 2026-12-18；Secondary Tabs、动效与 Reduce Motion 规格）、Android Skills（`jetpack-compose-performance`、`adaptive`、`material-design`）只采用行为、布局与交互原则；不采纳液态玻璃、逐封面取色、双 UI 风格、Orbit 焦点 1.035 放大/3dp 描边、myBV 6 项底栏与 bilimiao emoji 标题；Bilume 保留五档宽度、现有导航外壳、Reduce Motion 与系统字体。

## 未验证与限制

- 模拟器已验证（AVD CampusRun_API36，API 36、1080x2400、420dpi、zh-CN）：安装最新 dev APK；首页（搜索胶囊 + 无边框列表 + 继续观看）、我的游客态（账号卡 + 我的服务 2×2）、设置（分组图标 + 56dp 行）、视频详情（统计/UP/操作条/播放器控件）正常，logcat 无 FATAL；800dp（1600x2560、320dpi）与 1100dp（2200x2560、320dpi）宽屏下首页 2 列/多列无边框网格、Rail、我的游客布局正常；200% 字体缩放首页渲染无崩溃；`animator_duration_scale=0` Reduce Motion 下我的/首页无崩溃（随后恢复默认）。
- 真机与实网未验证：真机硬件键盘焦点与快捷键手感、真实账号登录与扫码确认/写操作、T26 PGC/私信/弹幕发送、DASH 真机硬解、AV1/HEVC/HDR、Surface、PiP、手势、字幕、音量全流程、CDN 优选、时间轴标记与自动跳过、弹幕绘制、b23.tv 短链解析、macrobenchmark、TalkBack 全量朗读、200% 全页面逐页检查。真实 B 站接口在 2026-01-25 之后可能变化，当前未用真实账号冒烟。
- 本轮 UI 完整化已接入：`:app` 的 `NavDisplay` sharedAxisX/fade/predictive back 转场（Reduce Motion 150ms fade）、`BilumeSnackbarHost`、响应式 Reduce Motion 监听、骨架脉动、Wavy 进度、官方 BottomSheet 形状与 DragHandle、ToggleButton 替换 FilterChip、Login Tab 动效与统一 Dialog/输入框形状；未接入：封面/标题 shared bounds 共享元素、WideNavigationRail 展开/收起。
- 视频页 v3 交互设计已用 HTML 原型验证（390×844、1280×800、1680×1000、430px 窄屏，0 console/pageerror；键盘翻页、Reduce Motion、截图放大已检查），但 Android `feature:video` 仍是旧纵向详情布局，二次标签 + 横向 pager、左舞台/右面板与传输控制条未迁移；差距与 T27 迁移任务见 `docs/implementation-status.md` 与 `docs/technical-design.md`。
- T26 契约未冻结：番剧、私信、弹幕发送与稍后再看远端同步默认返回类型化失败或显示占位状态；评论发送/点赞/点踩与视频点赞/投币/收藏/关注已接入真实写接口。
- 极验 WebView 已接入：密码登录、短信发送与风控短信发送通过 `gettype.php` 配置预取和系统 WebView fullpage 完成；`NativeGeetestSolver` 仍默认 `Unsupported`；模拟器/真机实网 WebView 与真实短信未验收。
- Baseline Profile 与启动宏基准：Baseline/Startup Profile 已生成并随 release 打包；`:benchmarks` 编译通过，但未运行 macrobenchmark，启动、滚动与起播收益未测量。仓库没有 CI 流水线。
- 许可冲突：项目采用 GPL-3.0-or-later 加 NoClaude 附加条款。GPL 本身不允许附加限制，NoClaude 条款与 GPL 的兼容性存在冲突，已在 `docs/technical-design.md` SEC-06 登记；这是项目当前采用的许可声明，不掩盖该冲突。
- 1.0 不包含 Linux 桌面、离线下载、直播、高级弹幕；只保留纯 JVM core 接缝。
- 当前为开发中状态，未经过发布验收，不宣称已可发布。

## 许可

项目代码以 GPL-3.0-or-later 发布，并追加 NoClaude 条款，全文见 [LICENSE](LICENSE)。

NoClaude 条款禁止 Anthropic 公司、Claude 系列模型与产品、Claude Code 工具及其直接衍生品用于开发、训练、运行、分发本项目。条款不包含 NonCommercial 限制，个人、其他开源与商业用途不受非商业限制。项目文档中沿用 "GPL-NC" 名称，其实际内容为 GPL-3.0-or-later 加 NoClaude。

GPL 本身不允许附加限制，NoClaude 条款与 GPL 兼容性存在冲突（`docs/technical-design.md` SEC-06 已登记）。这是项目当前采用的许可声明，不代表已获 GPL 合规认可。
