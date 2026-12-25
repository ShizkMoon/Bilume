# Bilume 实现状态

统计日期：2026-12-22；v3 视频页设计同步与性能优化记录：2026-12-23。最新性能改动、构建数字与模拟器测量见 `docs/performance-2026-12-23.md`；以下早于该记录的“验证结果”为历史基线。

## 口径

- 已实现（代码）：源码存在，模块有 `*Test.kt` 单测文件；当前全量单测通过。
- 待真机/待实网：逻辑或 UI 代码存在，验收依赖设备、系统能力或真实 B 站接口。
- 门禁占位：T26 契约未冻结或写端点未启用，默认返回类型化失败或显示占位 UI。
- 未做：仓库中没有对应实现。
- 设计目标/原型验证：设计文档与 HTML 交互原型已完成，Android 代码未实现或未迁移。
- 测试口径：测试文件数按 `find` 统计 `src/test` 下 `*Test.kt`，执行用例数按 `build/test-results` 中 `TEST-*.xml` 汇总。

## 验证结果（2026-12-22）

| 项 | 结果 |
| --- | --- |
| 单元测试 | `./gradlew test :app:testDevUnitTest` 通过，0 失败 0 错误 0 跳过；92 suites / 780 次执行（`:app` dev 与 debug 各 18 项重复，唯一用例约 762） |
| 构建与检查 | `./gradlew test :app:testDevUnitTest :app:assembleDev :app:assembleRelease :app:lintDev :baseline-profile:assemble :benchmarks:assemble architectureCheck checkReleaseApkSize --no-build-cache` 全部 BUILD SUCCESSFUL（3m43s，1856 tasks） |
| Lint | 0 errors / 14 warnings：NewerVersionAvailable x8、AppLinkWarning x2、AndroidGradlePluginVersion、GradleDependency、DataExtractionRules、ObsoleteSdkInt |
| APK 体积 | dev `app-dev.apk` 24,957,136 bytes；release unsigned `app-release-unsigned.apk` 3,989,948 bytes（3.81 MB），`checkReleaseApkSize` 通过（15 MB 预算）；unsigned 不可直接安装 |
| 模拟器（AVD CampusRun_API36） | 已验证（API 36、1080x2400、420dpi、zh-CN）：安装最新 dev APK；Home（搜索胶囊 + 无边框列表 + 继续观看）；Profile 游客态（账号卡 + 我的服务 2×2）；Settings（分组图标 + 56dp 行）；Video 详情（统计/UP/操作条/播放器控件）；logcat 无 FATAL。800dp（1600x2560、320dpi）与 1100dp（2200x2560、320dpi）宽屏下 Home 2 列/多列无边框网格、Rail、Profile 游客布局正常；200% font_scale 首页渲染无崩溃；animator_duration_scale=0 Reduce Motion 下 Profile/首页无崩溃（随后恢复默认） |
| Baseline/Startup Profile | `./gradlew :app:generateReleaseBaselineProfile --no-build-cache` 在 AVD CampusRun_API36（API 36、x86_64）生成 `app/src/release/generated/baselineProfiles/baseline-prof.txt` 与 `startup-prof.txt`（各 26,521 / 26,520 行，约 2.6 MiB）；随后重新执行 `:app:assembleRelease` 与 `checkReleaseApkSize` 通过；macrobenchmark 未运行，启动收益未测 |
| 真机与实网 | 未验证：真实账号/扫码/写操作、T26 PGC/私信/弹幕发送、真机硬件键盘焦点/快捷键手感、真机 DASH 硬解、AV1/HEVC/HDR、Surface、PiP、手势、字幕、音量全流程、CDN 优选、时间轴自动跳过、短链解析、macrobenchmark、TalkBack 全量朗读、200% 全页面逐页检查、2026-01-25 后真实接口 |

## v3 视频页交互设计（2026-12-23）

设计已完成并用 HTML 交互原型验证；Android 实现未迁移。

| 项 | 状态 | 说明 |
| --- | --- | --- |
| 设计文档 | 已同步 | `DESIGN.md` §3 “视频页内容分区（v3）”、`docs/PRD.md` VID-18 与 TAB-02、`docs/technical-design.md` §5.4、ADR-008 与 T27 |
| 交互原型 | 已验证（非 Android） | `docs/design-preview.html`（666,055 bytes，自包含 HTML）；截图 `docs/screenshots/phone-comments.webp`、`docs/screenshots/phone-related.webp`、`docs/screenshots/tablet.webp`、`docs/screenshots/desktop.webp` |
| 原型验证数据 | 通过 | 手机 390×844、平板 1280×800、桌面预留 1680×1000；430px 窄屏不溢出；0 console 错误与 0 pageerror；平板/桌面截图、对话框放大、键盘翻页、Reduce Motion 已检查 |
| 交互模型 | 设计目标 | 播放器固定；简介/评论/推荐为互斥三页；手机 48dp Secondary Tabs + 横向 pager；宽屏左深色 watch stage + 右面板 `clamp(360dp,34%,460dp)`；Large 96dp rail、XL 240dp 展开 rail |
| 设计依据 | 已参考 | M3E-Skills 1.10.0（baseline 2026-12-18）；Android Skills（`jetpack-compose-performance`、`adaptive`、`material-design`）；Bilby（左深色舞台 + 右侧 tabs/pager）；BiliPlus（克制、精确倍速、不抢原层级） |
| Android 实现 | 未迁移 | `feature:video` 仍为旧纵向详情布局：`SinglePaneVideoContent` 用 `LazyColumn` 堆叠 `VideoInfoSection`、`VideoCommentsPreviewSection`（最多 5 条预览）与相关推荐；`TwoPaneVideoContent` 左列播放器+信息、右列评论预览+推荐；无 `SecondaryTabRow`、横向 pager 与页签状态 |
| 验收影响 | 缺口 | VID-18 与 TAB-02 视频部分未验收；迁移任务 T27（`docs/technical-design.md` §10）完成前不宣称 Android 已实现 v3 |

## 设计升级（2026-12-22）

依据实际安装的第三方客户端截图、meticha/material-3-expressive-catalog 与 Android-MD3-Knowledge；详细对齐见 `DESIGN.md` §9。上表视频详情与播放器行为 2026-12-22 的旧纵向布局升级，不含 v3 内容分页（见上节）。

| 范围 | 已实现并验证 |
| --- | --- |
| 首页 | 移除 `LargeFlexibleTopAppBar("Bilume")`；紧凑 `HomeTopBar`（tonal 头像入口 + 56dp 搜索胶囊）；推荐/热门 `PrimaryTabRow` 保留；`RefreshErrorBanner` 用 `BilumeCard`（`surfaceContainerLow`/`largeIncreased`） |
| 视频卡与骨架 | Grid/List 改为透明无边框 `BilumeCard`（`Color.Transparent`、`shapes.large`、`contentPadding = 0`）；封面 16:10 `shapes.medium` 12dp + 时长胶囊 6dp 内缩；Grid 封面下 8dp 文本列；List 左 136dp 封面 + 2 行标题 + UP + 播放量（tnum）；去掉盒中盒与外层底；`Skeleton` 同步；公共 API 不变 |
| 我的（游客） | 可滚动、最大宽 720dp 居中；账号卡（64dp `primaryContainer` 头像块 + “登录 Bilume” + 说明 + 全宽“登录 / 注册”）；“我的服务” 2×2（观看历史/我的收藏/稍后再看→登录，设置→设置页）；底部加密保存与无分析/广告说明；已登录布局不变 |
| 设置 | `SettingsSectionTitle` 支持 `leadingIcon`（32dp `secondaryContainer` `shapes.medium` 图标块 + 18dp 图标：Tune/PlayArrow/Subtitles/Lock/Download/Info）；`SettingsRow` 及子项最小高 56dp、垂直内边距 10dp；`SettingsSelectableChip` 用 M3e `ToggleButton` 胶囊；`SettingsSectionTest` 新增 2 项，原 16 项保留 |
| 视频详情与播放器 | 顶部统计只保留播放/弹幕；UP 主行 44dp 头像 + 48dp 关注；操作条 `BilumeCard`（`surfaceContainerLow`/`largeIncreased`/4dp）内 5 项等宽（24dp 图标 + emphasized 标签 + 计数，分享无计数，最小 48×64dp，按压 0.96）；点赞/收藏 `toggleable` 激活态、转发强调态与 `stateDescription`、语义合并；缓冲用白色 `CircularWavyProgressIndicator`；5 个 ModalBottomSheet 用官方 shape/DragHandle；控制层 `AnimatedVisibility` 在 Reduce Motion 下 150ms fade；公共 State/Callback 契约不变 |
| 设计系统 | `BilumeButton` 三样式用 `ButtonDefaults.shapes()`、`BilumeIconButton` 两变体用 `IconButtonDefaults.shapes()`，按下形状 morph；`BilumeChoiceToggleGroup` 未改（1.5.0 无公开无参 shapes API）；`rememberReduceMotion` 通过 ContentObserver 响应系统动画缩放，`BilumeSkeleton` 0.6–1.0 alpha/900ms 脉动，`BilumeSnackbarHost` 使用 SnackbarDefaults |

未实现/未采纳：Orbit 焦点 1.035 放大与 3dp 描边、BiliPai 液态玻璃/逐封面取色/双 UI 风格、myBV 6 项底栏、bilimiao emoji 标题、Bilby hover/桌面控制；NavDisplay 页面转场与 `BilumeSnackbarHost` 已接入；封面/标题 shared bounds 共享元素与 WideNavigationRail 展开/收起未接入；BiliPlus 为浏览器扩展无 Android APK，仅以源码/原则参考。

## 模块现状

全仓共 88 个 `*Test.kt`，另有 14 个测试辅助文件；执行用例合计 780。

| 模块 | 路径 | 职责 | 主要公开入口 | 测试文件数 | 执行用例数 | 状态 |
| --- | --- | --- | --- | --- | --- | --- |
| `:app` | `app/` | Application、`MainActivity`、手工 DI、Nav3 装配、自适应外壳、主题、短链入口 | `BilumeApplication`、`MainActivity`、`AppContainer`、`BilumeNavDisplay`、`AppScaffold`、`BilumeAppTheme`、`RootScreen`、`SecondaryScreen`、`DeepLinkEntry`、`ShortLinkScreen`、`shouldShowNavigationChrome` | 4 | 36（dev 与 debug 各 18，唯一 18） | 已实现（代码） |
| `:core:model` | `core/model/` | 领域模型与值对象 | `VideoDetail`、`VideoPage`、`Comment`、`Reply`、`FeedPage`、`SearchResult`、`UserSpace`、`PgcSeason`、`Conversation`、`Message` | 1 | 9 | 已实现（代码） |
| `:core:common` | `core/common/` | 结果与错误、分页器、调度器抽象、格式化 | `AppResult`、`AppError`、`CursorPager`、`PagingState`、`DispatcherProvider`、`formatCount`、`formatDuration` | 3 | 24 | 已实现（代码） |
| `:core:network` | `core/network/` | Ktor/OkHttp 客户端、B 站 API、WBI 签名、CookieJar、错误映射、短链解析、T26 候选契约 | `BiliNetwork`、`BiliApi`、`KtorBiliApi`、`WbiSigner`、`ApiClient`、`CdnClient`、`BiliCookieJar`、`ShortLinkResolver`、`T26PendingApi` | 13 | 108 | 已实现（代码）；实网未验证；T26 接口为占位 |
| `:core:auth` | `core/auth/` | 扫码、密码、短信、风控登录状态机，会话刷新与失效 | `AuthRepository`、`DefaultAuthRepository`、`AuthState`、`GeetestSolver`、`NativeGeetestSolver` | 4 | 38 | 部分：扫码、密码、短信状态机齐全；极验配置预取已接入；`NativeGeetestSolver` 默认 `Unsupported`；实网未验证 |
| `:core:datastore` | `core/datastore/` | 设置 DataStore、Keystore AES-GCM 加密会话/Cookie/WBI 存储 | `SettingsRepository`、`DataStoreSettingsRepository`、`PlaybackPreferences`、`SessionManager`、`EncryptedSessionStore`、`EncryptedCookieStore`、`EncryptedWbiKeyStore` | 4 | 36 | 已实现（代码） |
| `:core:database` | `core/database/` | Room 数据库、DAO、实体、缓存 TTL | `BilumeDatabase`、`BilumeDatabaseFactory`、`FeedSnapshotDao`、`HistoryDao`、`FavoriteDao`、`WatchLaterDao`、`TimelineMarkDao` | 1 | 8 | 已实现（代码） |
| `:core:data` | `core/data/` | 仓库、快照、分页、乐观更新与回滚、播放器数据端口、登出与缓存清理 | `DataRepositoryFactory`、`DataRepositories`、`FeedRepository`、`VideoRepository`、`PlaybackRepository`、`CommentRepository`、`DynamicRepository`、`SearchRepository`、`LibraryRepository`、`ActionRepository`、`PgcRepository`、`MessageRepository`、`DanmakuRepository`、`DanmakuSendRepository`、`TimelineMarkRepository` | 9 | 40 | 已实现（代码）；写接口已接入真实 B站 API；T26 端点默认 gated |
| `:core:player` | `core/player/` | 播放器契约、DASH 清单、播放控制、CDN 候选、字幕、时间轴标记模型与解析 | `PlayerEngine`、`PlaybackController`、`DashManifestBuilder`、`DefaultCdnCandidateSelector`、`CdnProbeCache`、`SubtitleController`、`TimelineMarkParsers` | 5 | 55 | 已实现（代码） |
| `:core:player-media3` | `core/player-media3/` | Media3 ExoPlayer 实现、错误映射、视频表面、播放服务类 | `Media3PlayerEngine`、`Media3PlayerFactory`、`Media3ErrorMapper`、`Media3PlayerConfig`、`BilumeVideoSurface`、`PlaybackService` | 4 | 31 | 待真机：DASH 解码与播放未验证；`PlaybackService` 已在模块 Manifest 声明并经合并进入 app，未接入播放流程、不会启动 |
| `:core:danmaku` | `core/danmaku/` | 弹幕协议解码、过滤、时间轴、轨道调度、配置 | `DanmakuSession`、`DanmakuFilter`、`DanmakuConfig`、`DanmakuSegmentDecoder`、`LaneScheduler`、`DanmakuProtocolConfig` | 5 | 85 | 已实现（代码）；真实协议样本待校验 |
| `:core:danmaku-ui` | `core/danmaku-ui/` | Compose 弹幕覆盖层、布局缓存、绘制时钟、质量策略 | `DanmakuOverlay`、`DanmakuLayoutCache`、`DanmakuQualityPolicy`、`ComposeDanmakuTextMeasurer`、`rememberDanmakuSession` | 5 | 22 | 已实现（代码） |
| `:core:designsystem` | `core/designsystem/` | MD3e 主题、五档断点、颜色、形状、动效、图标与基础组件 | `BilumeTheme`、`BilumeWidthClass`、`BilumeColors`、`BilumeShapes`、`BilumeMotion`、`BilumeIcons`、`BilumeButton`、`BilumeTopAppBar`、`BilumeMediumFlexibleTopAppBar`、`BilumeLargeFlexibleTopAppBar`、`BilumeChoiceToggleGroup`、`BilumeFocus` | 3 | 13 | 已实现（代码） |
| `:core:ui` | `core/ui/` | 领域组件、图片加载、富文本、状态页、UiMessage | `VideoCard`、`BiliImage`、`RichText`、`StatusPage`、`UiMessage`、`UserAvatar`、`SkeletonGrid`、`SectionHeader` | 3 | 28 | 已实现（代码） |
| `:core:navigation` | `core/navigation/` | Nav3 路由键、返回栈、深链解析、路由编解码、路由参数校验 | `BilumeRoute`、`NavigationStack`、`RouteCodec`、`DeepLinkParser`、`VideoRoute`、`LoginRoute`、`UserSpaceRoute`、`MessageThreadRoute`、`FavoritesRoute` | 3 | 25 | 已实现（代码） |
| `:feature:home` | `feature/home/` | 首页推荐/热门、继续观看、下拉刷新 | `HomeScreen`、`HomeViewModel`、`HomeUiState`、`HomeFeedState` | 2 | 20 | 已实现（代码）；模拟器已查看 |
| `:feature:search` | `feature/search/` | 搜索页、历史、建议、结果 Tab、高亮清洗 | `SearchScreen`、`SearchViewModel`、`SearchUiState`、`highlightSegments` | 2 | 19 | 已实现（代码） |
| `:feature:dynamic` | `feature/dynamic/` | 关注动态流、动态卡片、分页 | `DynamicScreen`、`DynamicViewModel`、`DynamicActionSource` | 2 | 14 | 已实现（代码）；点赞/转发写端点 gated |
| `:feature:video` | `feature/video/` | 视频详情、播放器宿主、手势、字幕、画质、倍速、键盘策略、PiP、弹幕 UI、评论、时间轴、发送入口 | `VideoScreen`、`VideoViewModel`、`VideoDependencies`、`PlayerPane`、`SpeedSheet`、`PlaybackKeyPolicy`、`CommentSheet`、`DanmakuSheets`、`TimelineSheet` | 3 | 43 | 部分：模拟器验证 DASH 播放、弹幕、SpeedSheet、记住倍速与详情操作条/播放器控件；真机交互未验证；评论写接口已接入；弹幕发送 gated |
| `:feature:login` | `feature/login/` | 扫码、密码、短信登录页与状态机、WebView 极验、二维码编码 | `LoginScreen`、`LoginViewModel`、`GeetestWebView`、`GeetestPage`、`QrEncoder`、`LoginUrlPolicy`、`LoginErrorMapper` | 4 | 47 | 部分：扫码可用；密码与短信验证码走系统 WebView 极验；实网与模拟器 WebView 未验收 |
| `:feature:profile` | `feature/profile/` | 我的、历史、收藏、稍后再看、用户空间入口 | `ProfileScreen`、`ProfileViewModel`、`ProfileTab` | 1 | 26 | 已实现（代码）；游客态账号卡 + 我的服务 2×2 已模拟器查看；稍后再看远端同步 gated |
| `:feature:bangumi` | `feature/bangumi/` | 番剧首页、番剧详情、选集与权限状态 | `BangumiScreen`、`BangumiDetailScreen`、`BangumiViewModel`、`BangumiDetailViewModel` | 2 | 13 | 门禁占位：T26 PGC 端点未冻结，默认显示占位状态 |
| `:feature:messages` | `feature/messages/` | 会话列表、会话详情、文本发送与未读 | `MessagesScreen`、`MessageThreadScreen`、`MessagesViewModel`、`MessageThreadViewModel` | 3 | 22 | 门禁占位：T26 私信端点未冻结，默认显示占位状态 |
| `:feature:settings` | `feature/settings/` | 外观、播放（含记住倍速）、弹幕、内容与隐私、存储、关于 | `SettingsScreen`、`SettingsViewModel`、`SettingsUiState` | 2 | 18 | 已实现（代码）；分组图标与 56dp 行已模拟器查看 |
| `:baseline-profile` | `baseline-profile/` | Baseline Profile 生成器 | `BaselineProfileGenerator` | 0 | 0 | 已在 AVD CampusRun_API36 生成 Baseline/Startup Profile |
| `:benchmarks` | `benchmarks/` | 冷启动 Macrobenchmark | `StartupBenchmarks` | 0 | 0 | 待运行：编译通过，macrobenchmark 未运行 |
| `build-logic` | `build-logic/` | Gradle 约定插件与版本校验 | `bilume.jvm.library`、`bilume.android.library`、`bilume.android.feature`、`bilume.android.application`、`bilume.android.test` | 0 | 0 | 已实现（代码） |

## PRD 里程碑

| 里程碑 | 交付物 | 实际落地 | 状态 |
| --- | --- | --- | --- |
| M1 骨架 | 约定插件、主题与自适应壳、登录、首页、视频详情 + Media3 DASH、评论只读 | 约定插件、主题与自适应壳、扫码登录、短信与密码 WebView 极验登录、首页、视频详情与 Media3 DASH 代码、评论只读均存在；关键模块带单测；真机流程与性能初值未验收 | 部分 |
| M2 播放与弹幕 | 弹幕引擎、弹幕设置、手势/字幕/画质/PiP、发送弹幕、CDN 优选、空降与时间轴、播放内开关 | 弹幕引擎与覆盖层、弹幕设置、手势/字幕/画质/PiP、CDN 候选选择、时间轴标记与自动跳过设置均存在并带单测；弹幕发送 gated T26；真机与实网验收未做 | 部分 |
| M3 完整核心 | 动态、搜索、用户空间、历史/收藏/稍后再看、写操作、评论发送、番剧、私信、设置 | 动态、搜索、用户空间、历史/收藏/稍后再看、设置代码存在；动态、搜索、我的页与设置有单测；评论发送、点赞/投币/收藏/关注已接入真实写接口；稍后再看远端同步 gated；番剧与私信 gated T26 | 部分 |
| M4 大屏与设计验收 | list-detail、视频双栏、键盘快捷键、Roborazzi 截图、无障碍、设计审计 | 五档断点、导航外壳、双栏模式、紧凑首页顶栏与其余根页 Flexible AppBar、无边框视频卡、游客我的页服务入口、设置分组图标与 56dp 行、视频操作条、焦点描边与键盘快捷键已实现，既有模块单测通过；Roborazzi 未接入；NavDisplay 页面转场已接入；视频页 v3 分页（VID-18/T27）设计+HTML 原型已完成、Android 未迁移；真机键盘矩阵、宽屏回归与无障碍未验收 | 部分 |
| M5 性能与发布 | Baseline/Startup Profile、稳定性配置、图像/内存/APK 门禁、宏基准、许可门禁 | release unsigned APK 3.81 MB（15 MB 预算内），dev APK 24,957,136 bytes，Lint 0 errors / 14 warnings；单测 92 suites / 780 tests 通过；Baseline/Startup Profile 已生成，宏基准未运行；无 CI；SEC-06 许可扫描未实现；真机性能预算未测量 | 部分 |
| M6 后续 | Linux CMP、下载、高级弹幕、直播 | 未做；仅保留纯 JVM core 接缝 | 未做 |

## 交付 DAG 票据

| 票据 | 交付物 | 实际落地 | 状态 |
| --- | --- | --- | --- |
| T01 | 版本目录、约定插件、模块骨架、CI 占位 | `build-logic`、`gradle/libs.versions.toml`、`settings.gradle.kts`、根任务 `architectureCheck` 存在；全量构建、单测与 Lint 已通过；仓库无 CI 配置 | 部分 |
| T02 | `core:model`、`core:common` | 模型、`AppResult`/`AppError`、`CursorPager`、格式化与单测存在 | 已完成（代码） |
| T03 | `core:designsystem` 与 Roborazzi 骨架 | 主题、五档断点、对比度、图标、组件（含 `BilumeButton`/`BilumeIconButton` 按下形状 morph）与单测存在；Roborazzi 未接入 | 部分 |
| T04 | `core:network`、WbiSigner、BiliApi、fixtures、极验配置预取 | 客户端、API、签名、CookieJar、错误映射、短链解析、`gettype` 极验配置预取与 fixtures 单测存在；`T26PendingApi` 为占位；原生极验门禁未通过 | 部分 |
| T05 | 加密 SessionStore、设置 DataStore、AuthRepository | 加密存储、设置仓库、登录状态机与单测存在；登录失效回调与串行清理已接入 | 已完成（代码） |
| T06 | `core:data` Feed/Video/Playback/Comment 仓库与快照 | 仓库、快照、分页与单测存在；写接口已接入真实 B站 API | 已完成（代码） |
| T07 | `:app` 外壳、Nav3、主题、启动入口 | 手工 DI `AppContainer`、`BilumeNavDisplay`、`AppScaffold`、主题与单测存在；NavDisplay 配置 entryDecorators | 已完成（代码） |
| T08 | `feature:home` | 推荐/热门、继续观看、紧凑顶栏搜索胶囊与无边框视频卡、刷新与单测存在；模拟器已查看 | 已完成（代码） |
| T09 | `feature:login` | 扫码、密码、短信 UI 与状态机、WebView 极验、QR 编码、URL 策略与单测存在；实网与模拟器 WebView 未验收 | 部分 |
| T10 | `core:player`、`core:player-media3` | 接口、DASH 清单、Media3 引擎、错误映射与单测存在；`PlaybackService` Manifest 已声明但未接入；真机 DASH 播放未验证 | 待真机 |
| T11 | `feature:video` | 详情、播放器宿主、手势、字幕、画质、PiP、详情操作条与播放器 Reduced Motion、单测存在；模拟器已查看详情/操作条/控件；真机流程未验证；当前仍为旧纵向详情布局，v3 内容分页迁移另列 T27 | 待真机 |
| T12 | `core:danmaku` | 解码、过滤、时间轴、轨道、配置与单测存在；真实协议样本待校验 | 部分 |
| T13 | `core:danmaku-ui`、发送弹幕 | 覆盖层、布局缓存、弹幕设置 sheet 存在；发送 gated T26 | 门禁占位 |
| T14 | 评论、视频动作 | 评论只读、排序、回复展开存在；评论发送/点赞/点踩与视频动作已接入真实写接口；真实账号写操作未实网验证 | 已完成（代码） |
| T15 | `feature:dynamic`、点赞/转发 | 动态流、卡片、分页与单测存在；点赞/转发 gated | 门禁占位 |
| T16 | `feature:search` | 搜索页、历史、建议、结果 Tab、高亮清洗与单测存在 | 已完成（代码） |
| T17 | profile/library/settings | 我的、历史、收藏、稍后再看、用户空间、设置代码存在；ProfileViewModel 与 SettingsViewModel/SettingsSectionTest 有单测；游客我的页账号卡 + 我的服务 2×2、设置分组图标与 56dp 行已模拟器查看；设置页缓存清理等待真实结果；稍后再看远端同步 gated | 部分 |
| T18 | 安全与隐私收尾、SEC-06 许可扫描 | `allowBackup=false`、加密存储、CookieJar、外链策略、最小权限存在；SEC-06 许可扫描未实现 | 部分 |
| T19 | 自适应与键盘 | 五档断点、导航外壳、双栏模式、PlaybackKeyPolicy 键盘快捷键与焦点描边工具存在；真机键盘矩阵未验收 | 部分 |
| T20 | 性能基线 | `:app` 已应用 baselineprofile 插件并在 AVD CampusRun_API36 生成 `baseline-prof.txt`/`startup-prof.txt`；`:baseline-profile` 与 `:benchmarks` 编译通过；未运行 macrobenchmark；无 CI | 部分 |
| T21 | QA/发布 | release unsigned APK 约 3.8 MB、Lint 0 errors / 14 warnings 已验证；发布验收、错误矩阵、R8 实测、无障碍、真机矩阵、迁移验证未做 | 部分 |
| T22 | `feature:bangumi` | 页面、ViewModel、状态机与单测存在；PGC 端点 gated T26 | 门禁占位 |
| T23 | `feature:messages` | 会话列表、会话详情、文本发送 UI 与单测存在；私信端点 gated T26 | 门禁占位 |
| T24 | CDN 优选与播放器调优 | `CdnSelection.kt`、`CdnProbeCache`、`DefaultCdnCandidateSelector` 与视频页接入存在；实网与真机未验证 | 待真机 |
| T25 | 时间轴标记与空降 | 模型、解析器、仓库、时间轴 sheet、自动跳过设置与单测存在；默认节点留空；实网未验证 | 待实网 |
| T26 | 契约冻结：PGC、私信、弹幕发送 | 仅有 `T26PendingApi` 注解与 `UnfrozenT26PendingApi` 占位；无抓包记录、冻结 DTO 与 fixtures | 未做 |
| T27 | 视频页 v3 迁移：Secondary Tabs + 横向 pager、手机固定播放器、宽屏左舞台/右面板与传输控制条、手势隔离与语义 | 未开始；仅完成设计文档与 HTML 原型 | 未做 |

## 未决事项

| 项 | 当前状态 | 影响 | 位置 |
| --- | --- | --- | --- |
| 应用名 | Bilume 已定 | 无待决 | `app/src/main/res/values/strings.xml` |
| 包名 | `app.bilume` 已定；dev 后缀 `.dev`，benchmark 后缀 `.benchmark` | 无待决 | `build-logic/convention/` |
| 极验 WebView | 密码、短信发送与风控短信发送使用 `gettype.php` 配置 + 系统 WebView fullpage；`NativeGeetestSolver` 仍默认 `Unsupported` | 模拟器/真机实网 WebView 未验收；真实短信未发送 | `feature/login/GeetestWebView.kt`、`feature/login/GeetestPage.kt`、`core/network/KtorBiliApi.kt` |
| T26 契约冻结 | 未做；PGC、私信、弹幕发送使用 `T26PendingApi` 占位 | 番剧、私信、弹幕发送显示占位状态 | `core/network/T26Pending.kt`、`docs/technical-design.md` §13.2 |
| 写端点启用 | 评论发送、评论点赞/点踩、视频点赞/投币/收藏/关注已接入真实 B站 API（`BiliWriteApi`、`BiliCommentWriteApi`、`BiliActionApi`）；稍后再看远端同步仍默认 `Unsupported*` | 写操作可发起真实请求；真实账号未实网验证 | `core/data/DataRepositories.kt`、`core/network/BiliWriteApi.kt` |
| 许可冲突 | GPL-3.0-or-later 加 NoClaude；与 GPL 兼容性冲突；SEC-06 未执行 | 许可声明存在冲突 | `LICENSE`、`docs/technical-design.md` ADR-005 与 §13.3 |
| 桌面栈 | 1.0 不做；仅预留纯 JVM core 接缝 | 无 1.0 交付 | `docs/technical-design.md` §13.4 |
| 真机与实网验证 | 模拟器已验证首页（搜索胶囊/无边框列表）、我的游客态（账号卡 + 服务 2×2）、设置（分组图标 + 56dp 行）、视频详情（统计/UP/操作条/控件）、宽屏 800/1100dp、200% 字体首页与 Reduce Motion 首页/我的；真机 DASH 解码、AV1/HEVC/HDR、Surface、PiP、手势、硬件键盘焦点/快捷键、CDN 探测、弹幕协议样本、时间轴节点、短链解析、真实账号/扫码/写操作、T26 PGC/私信/弹幕发送、macrobenchmark、TalkBack 全量朗读、200% 全页面逐页未验证 | 验收缺口 | `docs/PRD.md` §7、`docs/technical-design.md` §12 |
| Baseline Profile 与宏基准 | Baseline/Startup Profile 已生成并随 release 打包；macrobenchmark 未运行，启动/滚动收益未测；无 CI | 性能门禁未建立 | `app/src/release/generated/baselineProfiles/`、`benchmarks/` |
| 发布验收 | 构建、单测、Lint、APK 体积门禁已通过；真机矩阵、无障碍、实网验证、SEC-06 许可扫描未完成 | 未达发布验收 | `docs/PRD.md` §7、本文件 |
| 视频页 v3 迁移 | 设计+HTML 原型完成；Android `feature:video` 未迁移；T27 待做 | VID-18/TAB-02 视频部分未验收 | `docs/technical-design.md` §5.4、ADR-008、T27 |

## 参考对齐（2026-12-22）

| 来源 | 采纳 | 不采纳 / 未做 |
| --- | --- | --- |
| Bilby | 16:10 封面、统一 PaneSheet、全应用零红点、播放器深色 chrome、按钮组/胶囊 | 品牌种子、纯黑阶梯、自定义转场；Bilume 保持五档宽度、ShortNavigationBar/NavigationRail、Reduce Motion 与系统字体 |
| BiliPlus | 自定义倍速面板、记住倍速、设置 supporting 文案 | CSS/圆角/配色/发光/多步历史；NotFound 可行动操作未实现（仍为 Retry） |
| Orbit | 焦点描边工具、纯 Kotlin 键盘快捷键策略、控件自动隐藏与菜单联动、清晰度/分 P 失败回滚 | 全局 initialFocus 未接入；焦点 1.035 放大/3dp 描边未采纳（保留 2dp `primary` 描边）；未做 androidTest 帧节奏/滚动基准 |
| BiliPai | 首页/视频控制/我的/设置布局与信息层级对照；播放器音频能力（LoudnessAwareRenderersFactory、AudioOffload、AudioEffect 等） | 液态玻璃、逐封面取色、双 UI 风格未采纳；本周期未引入音频后处理 |
| meticha/material-3-expressive-catalog | 核对 M3 1.5.0 组件 API 与用法（`ButtonDefaults.shapes()`、`IconButtonDefaults.shapes()`、`ToggleButton` 胶囊、紧凑顶栏/无边框视频卡） | 不采用其 Hilt 架构与示例产品结构 |
| M3E-Skills 1.10.0（baseline 2026-12-18） | Secondary Tabs 48dp / 3dp 指示条 / 1dp 分隔线、`MotionScheme.expressive` spatial/effects、Reduce Motion 150ms fade；形状 morph 规格 | 不照抄具体 spring 常量（以运行时 `MotionScheme` 为准）；不引入示例结构 |
| Android Skills | `jetpack-compose-performance`（重组与状态读取）、`adaptive`（窗口尺寸、状态保持、多窗格）、`material-design`（tab/panel 语义）作设计与评审依据 | 不引入额外库或脚手架；不改变现有五档断点与导航外壳 |
| myBV / bilimiao2 | myBV 确认未用 MaterialExpressiveTheme/adaptive API（仅 baseline-prof 命中字符串）；bilimiao2 旧 M2 但有 danmaku-engine/benchmark 结构；仅作底栏/首页/视频布局对照 | myBV 6 项底栏、bilimiao emoji 标题未采纳；均未直接移植代码 |

参考截图与仓库证据见 `DESIGN.md` §9；BiliPlus 为浏览器扩展，无 Android APK，仅以源码/原则参考。

## 实现与设计的已知差异

| 项 | 设计文档 | 当前实现 |
| --- | --- | --- |
| Hilt 插件残留 | 1.0 采用手工 DI `AppContainer`，不引入 Hilt（ADR-006） | feature 约定插件仍应用 Hilt 插件并引入 Hilt 依赖，源码中没有 Hilt 注解 |
| 后台音频 | MediaSessionService | `PlaybackService` 已在 `core:player-media3` 的 Manifest 声明并经合并进入 app（`exported=false`、`foregroundServiceType=mediaPlayback`、Media3 intent-filter、前台/通知权限已合并）；未接入播放流程，不会启动 |
| Baseline Profile 生成 | T20 在模拟器生成并提交 | `:app` 应用 `androidx.baselineprofile` 插件，`baselineProfile { dexLayoutOptimization=true; saveInSrc=true }`；`:baseline-profile` 使用 `bilume.android.test` + `useConnectedDevices=true`，`BaselineProfileGenerator` 设 `includeInStartupProfile=true`；已在 AVD CampusRun_API36 生成 `baseline-prof.txt` 与 `startup-prof.txt`（各 26,521 / 26,520 行）并重新打包 release；`:benchmarks` 编译通过但未运行 macrobenchmark |
| Roborazzi | T03 骨架与截图验收 | 依赖已在版本目录声明，代码未接入 |
| NavDisplay 页面转场 | shared axis/shared bounds 与封面/标题共享元素 | 已接入 sharedAxisX/fade/predictive back 与 Reduce Motion 150ms fade；封面/标题 shared bounds 共享元素未接入 |
| SnackbarHost | `BilumeSnackbarHost` 封装 | 已接入 `BilumeSnackbarHost`（`SnackbarDefaults`） |
| BilumeChoiceToggleGroup | 形状 morph | material3 1.5.0 无公开无参 shapes API，未改；`BilumeButton`/`BilumeIconButton` 已接入 shapes |
| 视频详情内容分区 | v3 目标：简介/评论/推荐互斥分页；手机固定播放器 + 48dp Secondary Tabs + 横向 pager；宽屏左舞台/右面板，Large 96dp rail、XL 240dp 展开 rail | 当前 `feature:video` 仍为旧纵向堆叠：单栏 `LazyColumn`（播放器 → `VideoInfoSection` → `VideoCommentsPreviewSection` → 推荐）；双栏左播放器+信息、右评论预览+推荐；无 v3 分页与页签状态 |
| CI | T01 含 CI 占位 | 无 CI 配置 |
