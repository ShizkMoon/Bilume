# Bilume 技术设计 — Android 1.0

- 状态：设计稿，待确认
- 关联：PRODUCT.md、DESIGN.md、docs/PRD.md、docs/player-engine.md、docs/danmaku-engine.md、docs/bilibili-client-research.md、docs/research-2026-12-22/bilipai.md、docs/research-2026-12-22/login-pgc.md、docs/research-2026-12-22/jump-cdn.md、docs/design-preview.html、docs/performance-2026-12-23.md
- 版本基准：2026-12-22 调研；实现时以构建校验与真机验证为准

## 1. 范围与约束

- 交付 Android 手机与平板应用（API 26–37），严格 Kotlin + Jetpack Compose + Material3 1.5.0。
- Linux 桌面不在 1.0 交付；核心模块保持平台无关，播放器/存储/网络保留替换边界，UI 只用 Jetpack Material3 1.5 与 CMP 1.13 共有的 API。
- 不引入 FFmpeg/libmpv 原生库到 Android 安装包；Android 播放器用 Media3 1.11.1。
- 不引入分析、广告、崩溃上报 SDK；仅保留本地调试能力。
- 无自建后端；所有服务端能力直接调用 B 站网页接口。
- 产品名与包名：正式名 Bilume；包名/namespace/applicationId 为 `app.bilume`；dev 变体为 `app.bilume.dev`，benchmark 变体为 `app.bilume.benchmark`。
- 性能优先选型：所有库、模块、交互与视觉选择以冷启动、首帧、帧耗时、内存、包体、网络延迟和输入延迟为硬门槛；同等功能默认最少依赖、最少层、最少动画，没有实测收益的复杂度不加。
- 项目许可为 GPL-NC（以 GPL 为基础并附加 NoClaude 条款：禁止 Anthropic、Claude、ClaudeCode 使用；非 OSI 许可，非标准 GPL/AGPL 合规附加条款）；GPL/LGPL/AGPL 代码与 GPL-only 原生库可评估和引入并保留许可声明，SEC-06 登记；与 GPL/AGPL 组合的冲突在 T18/T21 记录（ADR-005）。
- 1.0 默认不含 WebView；仅当 T04 证明无法在不使用 WebView 完成极验与登录时，启用 AUTH-09 隔离 GeetestHost 条件回退（ADR-003）。
- 1.0 导航为 5 个目的地：首页、番剧、动态、消息、我的；未读只用于“消息”导航项与会话列表。

## 2. 关键决策

| 决策 | 选择 | 备选与拒绝原因 |
|---|---|---|
| Android 播放器内核 | Media3 1.11.1（ExoPlayer + DASH） | libmpv/mpv-android：APK arm64 已 32.7MB、非 AAR、需复用 MPVLib+JNI、DASH 走 FFmpeg demuxer 且 SegmentBase/seek 有已知问题、无内置 MediaSession/Cache。1.0 不引入；桌面立项时按性能与许可评估，异常流仅按需另评估独立模块 |
| 弹幕引擎 | 自研纯 Kotlin 引擎 + Compose 绘制层 | DFM 2018 年后停更；tdanmaku pre-1.0、2 stars；compose-danmaku 不处理追尾/超宽/对象池；均无法保证 M3e 与性能预算 |
| 跨平台策略 | 先 Android-only 构建，纯 Kotlin 核心 + 接口预留；第二阶段再 CMP | 一开始全 KMP+CMP 会引入桌面构建、DI、媒体与打包复杂度，拖慢 1.0；纯核心足以避免重写 |
| 导航 | Navigation3 1.2.x + adaptive 1.3.0 场景策略 | Navigation Compose 2.8 对 list-detail/supporting pane 与新场景支持较弱；Navigation3 为当前 androidx 方向 |
| DI | 手工 DI：`AppContainer` 在 `BilumeApplication` 进程内 lazy 单例；core 模块构造函数注入 | Hilt 2.59 原为选型，1.0 改用 `AppContainer` 以减少构建期注解处理与二进制体积（ADR-006）；Koin/Metro 便于跨端但当前无 desktop 目标；桌面阶段在 app 层另建图 |
| 网络 | Ktor 3.6.3（OkHttp 引擎）+ kotlinx.serialization 1.13.0 | OkHttp-only 更小，但 KMP 复用需重写；体积超预算时按 ADR 回退 OkHttp-only，接口不变 |
| 分页 | 自研 `CursorPager`（纯 Kotlin，状态机单测） | Paging 3 能力过剩、与快照/去重/预取/PiP 状态耦合复杂；列表域只有 5 个，自研可控 |
| 存储 | Room 2.8.5（本地缓存与历史）+ DataStore 1.3.0（设置/加密会话） | 不引 SQLDelight；Room 已有 KMP 制品，后续可迁移 |
| 字体与图标 | M3 默认 Roboto、精选 Material Symbols Rounded ≤60 个 | 不打包字体；不引 material-icons-extended（体积大）；图标按需内联 |
| 主题 | 动态取色优先，品牌粉 `#FB7299` 作 fallback；M3e `MotionScheme.expressive()` | 不加自造皮肤、不打包字体、不做玻璃/渐变；纯 MD3e |
| 视频页内容分区 | 播放器固定；简介/评论/推荐用 `SecondaryTabRow` + 横向 pager 互斥分页；宽屏左 watch stage + 右内容面板，共用内容 composable（ADR-008，v3 设计目标） | 纵向堆叠三块内容使手机首屏过载、评论与推荐竞争注意力；已由 HTML 原型验证；Android 迁移见 T27 |

### ADR-001 播放器内核：Android 用 Media3，桌面媒体栈后续评估

- 背景：目标同时要求 B 站 DASH、硬件解码、快速起播、小体积、Compose 原生集成与后台播放。
- 事实：Media3 1.11.1 原生支持 DASH、SegmentBase、Cache、MediaSession、`media3-ui-compose`；libmpv Android 只有独立构建，mpv-android APK arm64 32.7MB，DASH 由 FFmpeg demuxer 处理且有 SegmentBase/seek 已知缺陷。
- 决定：`core:player` 只定义接口；Android 实现 `core:player-media3`；未来桌面实现 `core:player-desktop`，桌面媒体栈不在 1.0，立项时按性能与 SEC-06 许可复核 mediamp/MPV 等 GPL 栈（见 ADR-005）。
- 后果：Android 安装包无额外原生库；Android 不提供 mpv 高级选项（如自定义 shader）；后续如确有特殊流需求，可作为按需下载的独立模块评估，不进主包。桌面播放器的具体栈留待桌面立项时按性能与许可复核。

### ADR-002 弹幕引擎自研

- 背景：弹幕是核心体验；要求高密度防重叠、独立绘制、零重组、低帧耗时、可跨端复用。
- 决定：协议解码、过滤、时间轴、轨道分配全部放纯 Kotlin 的 `core:danmaku`；Compose 绘制放 `core:danmaku-ui`；播放器只提供媒体时间与播放状态。
- 后果：需要自己维护协议解码与测试样本；换来可控的性能、正确的追尾/超宽处理、M3e 一致样式与后续 CMP 复用。详见 docs/danmaku-engine.md。

### ADR-003 登录极验优先原生实现，隔离 WebView 仅作条件回退

- 背景：2026 年密码与短信登录均要求先通过极验（geetest）交互校验，并取得 `token/challenge/validate/seccode`；项目其余部分保持无 WebView（外链走 Custom Tabs/系统浏览器）。
- 事实：2026-12 活跃实现（biliup、yutto、CurrentMusicX）仍采用网页极验与 `passport-login` 端点；成功率先前未真机实测，风控可能要求二次手机号验证（docs/research-2026-12-22/login-pgc.md）。原生极验可行性由 T04 优先验证，不做不可行断言。
- 决定：T04 首先验证并实现无 WebView 的原生极验/登录方案；密码与短信登录默认走原生实现。仅当 T04 证明无法在不使用 WebView 完成极验与登录时，才启用 AUTH-09 隔离 `GeetestHost`（`feature:login`）作为条件回退：只加载 geetest 官方资源或随包本地壳；域名按白名单拦截；JS bridge 仅有回传 `validate`/`seccode` 的窄方法；退出/成功/失败立即销毁并清理 Cookie/存储；系统 WebView 不可用时禁用密码与短信并提示，扫码保持可用。
- 后果：若 T04 证明原生可行，1.0 不含任何 WebView、不引入 `androidx.webkit`；若门禁未通过，才增加 `androidx.webkit`（版本由 T01 核实）与 WebView 测试面；任何情况下其他模块与 :app 不得创建 WebView 或把远端 HTML 交给 WebView。安全要求写入 §8 SEC-04。

### ADR-004 播放增强：Media3 保持、CDN 只择优签名候选、时间轴标记独立

- 背景：1.0 新增 CDN 优选/回退与空降助手（VID-15、VID-16），同时保持安装包小、播放稳定、无原生库负担。
- 事实：Android 侧 mpv/FFmpeg 链路体积大（mpv-android APK arm64 约 32.7MB）、非 AAR，FFmpeg DASH demuxer 对 SegmentBase/seek 有已知问题；GPL 不再预禁，Android 不引入 mpv/FFmpeg 的依据是体积与 DASH 能力。B 站 playurl 返回的 `baseUrl`/`backupUrl` 带时效签名，社区主流做法只对完整签名 URL 测速后重排主备，不改 host、不伪造签名（docs/research-2026-12-22/jump-cdn.md、bilipai.md）。
- 决定：Android 继续用 Media3 1.11.1，不引 mpv/FFmpeg 原生库。`core:player` 新增纯 Kotlin 的 `CdnCandidateSelector` 与 `TimelineMark` 模型/接口；CDN 只对 playurl 返回的签名 `baseUrl`/`backupUrl` 排序、探测与失败切换，不修改 host/path/签名；空降/时间轴标记作为独立层，不进入弹幕引擎与媒体管线。
- 后果：探测不得阻塞首帧（预算见 §6.3）；默认只显示标记，自动跳过按分类 opt-in 且默认关闭；所有远端失败都能降级到本地/无标记状态，不影响播放。

### ADR-005 许可证 GPL-NC 与依赖许可门禁

- 背景：项目采用 GPL-NC（以 GPL 为基础并附加 NoClaude 条款：禁止 Anthropic、Claude、ClaudeCode 使用）；非 OSI 认可许可，需要明确依赖边界与分发义务。
- 事实：GPL-NC 的附加限制不是标准 GPL/AGPL 合规附加条款，与 GPL/AGPL 代码组合存在法律兼容性问题；该冲突由 SEC-06 在 T18/T21 记录与处理，不视为已获法律认可。BiliPai、Bilby、mediamp 等项目的 GPL 代码不再预禁，可按需引入并保留许可、版权与源码获取义务（docs/research-2026-12-22/bilipai.md）。
- 决定：项目代码按 GPL-NC 发布；GPL/LGPL/AGPL 代码与 GPL-only 原生库可以评估和引入，不再预禁，引入时保留原许可、版权与源码获取等义务并在 SEC-06 登记；Apache-2.0、MIT、BSD、ISC 依赖同样登记。当前文档对 BiliPai/Bilby/mediamp 仍只作协议事实与行为参考，不强制引入代码。`androidx.webkit` 仅在 T04 门禁未通过、启用 AUTH-09 条件回退时引入（Apache-2.0）。桌面媒体栈不在 1.0；立项时按性能与 SEC-06 许可复核 mediamp/MPV 等 GPL 栈。
- 后果：新增依赖必须登记许可、用途、体积与替代方案（§7）；CI 许可扫描（SEC-06）在 T18/T21 执行：未知许可失败，Apache/MIT/BSD/ISC 与 GPL 系均登记，GPL/AGPL 依赖保留声明并输出清单但不自动失败；关于页展示 GPL-NC 与第三方许可清单；GPL-NC 与 GPL/AGPL 组合的冲突按 SEC-06 记录与处理。

### ADR-006 依赖注入：1.0 使用手工 DI（AppContainer）

- 背景：设计初期选择 Hilt 2.59；实际实现全部采用构造函数注入，并在 `BilumeApplication` 内用 lazy `AppContainer` 单例组装网络、存储、数据库、仓库与播放器依赖。`feature:*` 约定插件虽仍应用 Hilt 插件并引入 Hilt 依赖，但源码中没有 Hilt 注解。
- 决定：1.0 采用 `AppContainer` 手工 DI，不引入 Hilt 注解处理；`AppContainer` 在进程内 lazy 单例。保留 Hilt 2.59 的历史选型记录与 feature 约定插件现状。
- 后果：减少构建期注解处理与二进制体积；依赖图在 `AppContainer` 显式可读；后续若依赖数量增长再评估 Hilt，不在 1.0 引入。

### ADR-007 播放倍速、键盘策略与切换回滚

- 背景：播放器需统一 0.5–2.0x 倍速、跨视频记忆、硬件键盘快捷键与源切换失败恢复，同时避免把平台键码与业务状态绑进 UI。
- 决定：`PlaybackPreferences` 增加 `rememberSpeed`（默认 false）与 `lastSpeed`（默认 1f，非法值归 1f 并限制在 0.5–2.0）；`DataStoreSettingsRepository` 新增 `REMEMBER_SPEED`/`LAST_SPEED`。`VideoViewModel` 以 0.05 步进量化，只在 `rememberSpeed=true` 且非临时倍速时持久化；首次读取偏好时应用一次 `lastSpeed`。临时 2x 不持久化。键盘映射由纯 Kotlin `PlaybackKeyPolicy` 决定，repeat 事件不触发切换类操作。清晰度/分 P 切换失败时恢复 `selectedQuality`/`selectedCid`/`selectedPage` 并提示“切换播放源失败，已恢复原选择”。
- 后果：倍速范围与持久化规则集中可测；回滚后原字幕轨道可能需要重试或重载；编码切换失败暂不回滚；真机硬件键盘手感与宏基准收益待验证。

### ADR-008 视频页内容分页与左舞台/右面板

- 背景：Android 1.0 现有视频详情把简介、评论预览与相关推荐纵向堆叠；手机首屏信息过载，宽屏左右两列也各自堆叠多块内容。v3 交互原型验证“一个播放器，三块内容平面”：简介 / 评论 / 推荐互斥分页。
- 事实：HTML 原型（`docs/design-preview.html`，390×844、1280×800、1680×1000 与 430px 窄屏）控制台 0 错误；material3 1.5.0 提供 `SecondaryTabRow`（48dp 容器、3dp `primary` 指示条、1dp `outlineVariant` 分隔线）与 `HorizontalPager`；Bilby 采用左深色舞台 + 右侧 tabs/pager。Android 1.0 的 `feature:video` 当前仍为旧纵向布局（T11/T19 未迁移）。
- 决定：播放器固定区与内容分页区分离。手机为固定 16:9 播放器 + 48dp 二级标签 + 横向 pager；宽屏为左深色 watch stage（固定 16:9 播放器 + 底部传输控制条）+ 右面板 `clamp(360dp,34%,460dp)`，手机 pager 与宽屏右面板共用同一套内容 composable。当前页索引与各页滚动位置存于 `VideoViewModel`/`SavedStateHandle`。不可见页不参与语义与焦点；播放器区域手势不触发 pager。
- 后果：Android 迁移分两步（T27，依赖 T11/T19）：先手机 tabs/pager，再宽屏舞台/右面板；迁移前 Android 1.0 视频页仍按旧布局验收，不宣称已实现 v3；原型与 4 张截图作为迁移验收基准；旧 `VideoCommentsPreviewSection` 不再嵌入“简介”页，评论与推荐拆为独立页。

## 3. 架构总览

```mermaid
flowchart TD
  App[":app<br/>MainActivity / AppContainer / NavDisplay"] --> Nav[":core:navigation"]
  App --> DS[":core:designsystem"]
  App --> Features["feature:* 模块"]
  Features --> UI[":core:ui"]
  Features --> DS
  Features --> Data[":core:data"]
  Features --> DanmakuUi[":core:danmaku-ui"]
  Features --> PlayerApi[":core:player"]
  Data --> Network[":core:network"]
  Data --> Auth[":core:auth"]
  Data --> DB[":core:database"]
  Data --> Store[":core:datastore"]
  Data -->|实现 core:player 注入接口| PlayerApi
  Data --> Danmaku[":core:danmaku"]
  PlayerMedia3[":core:player-media3"] -. 实现 .-> PlayerApi
  DanmakuUi --> Danmaku
  Network --> Ktor["Ktor + OkHttp"]
  Data --> Image["Coil 3 + OkHttp(CDN)"]
```

分层规则：

- UI 层（feature）只依赖 UI 状态与领域模型，不接触 DTO、Room entity、Ktor、Media3 类型。
- 状态持有者是 ViewModel（`androidx.lifecycle:lifecycle-viewmodel`，构造注入 repository 接口）；UiState 为不可变数据类。
- 数据层 `core:data` 负责缓存策略、分页、去重、并发合并、乐观更新与回滚；不依赖 Compose。
- 平台实现只在最外侧：`core:player-media3`、`core:datastore`、`core:database` 的 Android 源集、`core:designsystem` 与 feature 的 Compose UI。
- 依赖方向单向；feature 之间禁止互相依赖，路由契约集中在 `core:navigation`。

## 4. 模块与依赖

| 模块 | 类型 | 职责 | 依赖 |
|---|---|---|---|
| :app | Android app | Application、MainActivity、手工 DI（AppContainer）、NavDisplay 装配、通知服务入口 | 全部 feature + core 基础设施 |
| :core:model | JVM/Kotlin | 领域模型、ID 类型、值对象、状态枚举 | 无 |
| :core:common | JVM/Kotlin | AppResult/AppError、CursorPager、Dispatcher 抽象、时间与数字格式化 | model |
| :core:network | JVM/Kotlin | Ktor 客户端、BiliApi、DTO、WbiSigner、CookieJar 契约、错误映射、协议常量；Auth（密码/短信/风控/极验参数）、PGC、IM（契约冻结后）与 DanmakuSend API | model、common |
| :core:auth | Android lib | 二维码/密码/短信/风控二次验证登录状态机、会话刷新/失效、CSRF、Cookie 管理协调 | network、datastore 契约、model |
| :core:datastore | Android lib | 设置 DataStore、Keystore 加密的 SessionStore | model |
| :core:database | Android lib | Room 数据库、DAO、entity、迁移、缓存修剪 | model |
| :core:data | Android lib | Feed/Video/Playback/Comment/Search/Dynamic/User/Library/Pgc/Message/TimelineMark 仓库、快照、缓存、分页、乐观更新；实现 core:player 的 PlaybackMediaResolver、PlaybackHistoryStore、PlaybackQueueSource | network、auth、datastore、database、player API、danmaku、model、common |
| :core:player | JVM/Kotlin | PlayerEngine 接口、PlayerClock、PlayerState、PlayableMedia、DashManifestBuilder、字幕模型、PlaybackController、CdnCandidateSelector、TimelineMark 模型/接口、注入接口（PlaybackMediaResolver、PlaybackHistoryStore、PlaybackQueueSource） | model、common |
| :core:player-media3 | Android lib | Media3 ExoPlayer 实现、数据源、缓存、`PlaybackService` 类（Manifest 已声明，未接入播放流程） | player、media3 |
| :core:danmaku | JVM/Kotlin | 协议解码、过滤、时间轴、轨道调度、配置模型 | model、common |
| :core:danmaku-ui | Android lib | Compose 弹幕覆盖层、TextLayoutResult 缓存、绘制循环 | danmaku、designsystem |
| :core:designsystem | Android lib | BilumeTheme、BilumeWidthClass 五档断点、颜色/字体/形状/动效、基础组件、图标集 | compose/material3/adaptive |
| :core:ui | Android lib | 领域组件：VideoCard、UserAvatar、RichText、状态页、骨架、弹幕布局辅助；AppError.toUiMessage 归此层 | designsystem、model、common、coil |
| :core:navigation | Android lib | NavKey 定义（根路由 HomeRoute、BangumiRoute、DynamicRoute、MessagesRoute、ProfileRoute）、路由序列化、深链解析、跳转 helper | navigation3、model |
| :feature:home | Android lib | 推荐/热门、继续观看、搜索入口、feed 交互 | core:ui/data/navigation/designsystem |
| :feature:bangumi | Android lib | 番剧首页、追番入口、番剧详情、选集与权限提示；共用 core:player 的 PlaybackController | core:ui/data/navigation/designsystem、player |
| :feature:dynamic | Android lib | 关注动态流、动态卡片、用户动态、动态点赞/转发 | core:ui/data/navigation |
| :feature:messages | Android lib | 会话列表、会话详情、文本发送、未读 Badge | core:ui/data/navigation/designsystem |
| :feature:search | Android lib | 搜索页、历史、建议、结果 tabs | core:ui/data/navigation |
| :feature:video | Android lib | 视频详情、播放器宿主、控制/手势、字幕、弹幕 UI、评论/回复、相关推荐 | core:ui/data/navigation、danmaku-ui、player |
| :feature:profile | Android lib | 我的、历史、收藏、稍后再看、用户空间 | core:ui/data/navigation |
| :feature:login | Android lib | 扫码/密码/短信登录页；默认原生极验；仅 T04 门禁未通过时含条件回退 WebView 容器 GeetestHost（androidx.webkit） | core:ui/auth/navigation；仅 AUTH-09 回退启用时加 webkit |
| :feature:settings | Android lib | 外观、播放、弹幕、存储、关于 | core:ui/data/navigation、data |
| :benchmarks | Android test | Macrobenchmark、基线测试 | app |
| :baseline-profile | Android lib | Baseline/Startup Profile 生成器 | app |
| :build-logic:convention | Gradle | 约定插件与版本校验 | — |

### 4.1 依赖规则（CI 检查）

1. `core:model`、`core:common`、`core:network`、`core:player`、`core:danmaku` 为纯 JVM core，不出现 `android.*`、`androidx.compose.*`、`androidx.media3.*` 导入；`core:auth`、`core:data` 当前为 Android library。
2. `core:designsystem` 不依赖任何数据/模型模块（除通用 `@Immutable` 标注外）；feature 不直接依赖 `core:network`/`core:database`/`core:datastore`。
3. feature 之间零依赖；跨 feature 跳转只用 `core:navigation` 的 NavKey。
4. 除 `core:designsystem` 外禁止实例化 `Color(...)`（测试与预览除外）；主题色一律来自 `MaterialTheme.colorScheme`。
5. 新增第三方依赖必须在版本目录登记，并记录许可、APK 体积变化与替代方案；Apache-2.0/MIT/BSD/ISC 与 GPL/LGPL/AGPL 均可评估和引入，引入 GPL 系保留原许可、版权与源码获取义务并在 SEC-06 登记（ADR-005）。
6. `core:player` 不依赖 `core:data`；`PlaybackController` 只依赖 core:player 内定义的注入接口（PlaybackMediaResolver、PlaybackHistoryStore、PlaybackQueueSource），实现位于 `core:data`。`core:ui` 依赖 `core:common`（AppError.toUiMessage），无环。
7. 仅当 T04 门禁未通过、AUTH-09 条件回退启用时，`feature:login` 才可依赖 `androidx.webkit` 并创建 WebView（GeetestHost）；T04 证明原生可行时 1.0 不引入该依赖，任何模块与 :app 禁止 WebView。

## 5. 核心模块设计

### 5.1 网络与协议层（core:network）

**职责**：把 B 站网页接口的 JSON/protobuf、WBI 签名、Cookie、错误码封装在一个可替换的适配层里。DTO 只在模块内部可见；对外暴露 `BiliApi` 与领域模型。

**双客户端**：

| 客户端 | 用途 | Cookie | 额外 Header | 缓存 |
|---|---|---|---|---|
| ApiClient（Ktor + OkHttp 引擎） | api.bilibili.com / passport | BiliCookieJar | UA、Referer、Origin（必要处） | 不启用 OkHttp 缓存 |
| CdnClient（OkHttp，不装 CookieJar） | 媒体流、封面、表情 | 无 | UA、Referer: https://www.bilibili.com/ | 由 Media3 SimpleCache 与 Coil 管理 |

- 超时：连接 10s、请求 15s、socket 15s（媒体请求另设）。上传/写操作不自动重试；幂等 GET 最多重试 2 次，退避 300ms、900ms 加抖动。
- 取消：所有请求通过 ViewModel 的 `viewModelScope` 或仓库内部 scope；取消不产生错误 UI。
- 响应模型：统一 `BiliEnvelope`（code/message/data/result）；未知字段忽略；异构列表（首页 feed item、动态 item、评论预览）先解析为 JSON 对象再按 type 分派，未知类型保留占位或跳过，避免序列化崩溃。所有 JSON 解析在 `Dispatchers.Default`。
- 错误模型：

```kotlin
sealed interface AppError {
    data object NetworkUnavailable : AppError
    data object Timeout : AppError
    data class Http(val status: Int) : AppError
    data class Api(val code: Int, val message: String, val kind: ApiErrorKind) : AppError
    data class Parse(val path: String, val cause: String) : AppError
    data class Media(val code: Int, val kind: MediaErrorKind) : AppError
    data object LoginRequired : AppError
    data class Unknown(val cause: Throwable?) : AppError
}
enum class ApiErrorKind { Unauthorized, RiskControl, Forbidden, NotFound, RateLimited, Server, Unknown }
```

  映射：账号相关接口（nav/用户信息等）返回 -101/-111 → Unauthorized 并触发会话失效、切游客态；playurl 的 -101/-111 表示当前身份无权请求该资源/清晰度，不得全局登出，由播放器按游客或降档清晰度重试一次并提示；-352/-412/-799 → RiskControl；-403 → Forbidden；-404/62002/62004 → NotFound；5xx → Server；其余按 message 记录并归 Unknown。错误到 UI 的映射集中在 `core:ui` 的 `AppError.toUiMessage()`，重试能力由错误类型决定。
- 登录失效回调：`KtorBiliApi` / `BiliNetwork` 提供 `onAuthRequired`，仅在 -101/-111 与 playurl `LoginRequired` 的最终 failure 回调一次（不随重试重复）；`AppContainer` 仅在 `authState` 为 `LoggedIn` 时经 `Mutex` 调用 `authRepository.handleAuthError`。
- 短链：`BiliNetwork.resolveShortLink` 调用 `ShortLinkResolver`（独立无 Cookie 的 OkHttpClient，`CookieJar.NO_COOKIES`；仅接受 `https://b23.tv/...` 与 `https://www.b23.tv/...`，落点主机白名单 `bilibili.com` / `www.bilibili.com` / `m.bilibili.com`，非法输入或失败安全降级）。`:app` 的 `ShortLinkScreen` 处理加载、失败重试与不支持状态，成功后交给 `DeepLinkParser`。

**WBI 签名**：

- `WbiKeyStore` 保存 `imgKey/subKey`（来自 nav 的 `wbi_img.img_url/sub_url`，取最后一段文件名去扩展名）与抓取时间；缓存 ≤24h 时冷启动可直接用缓存 key 发 feed 请求，后台再刷新 nav。
- `WbiSigner.sign(url, params, wtsEpochSeconds)`：追加 `wts` → 过滤值中的 `!'()*` → 按 key 排序 → RFC3986 编码（空格 %20）→ query 拼接 → 用 64 项 `MIXIN_KEY_ENC_TAB` 重排 `imgKey+subKey` 取前 32 位得 `mixinKey` → `w_rid = md5(query + mixinKey)` 小写 → 附加 `w_rid`。
- 签名失败（code -403 且信息指向签名）时刷新 nav 重试一次，不循环。
- 协议常量表 `ProtocolConfig`：WBI 表、bili_ticket key/hmac secret、User-Agent、Referer；集中一处并可用单测 fixture 验证。若线上捕获到新值，只改这一处。

**启动引导**：

1. 读取本地加密会话、`buvid3/4`、`bili_ticket`（若未过期）、WBI keys（若有）。
2. 缺 `buvid3`：GET `/x/frontend/finger/spi` 写入 cookie；缺 `bili_ticket` 或过期：POST `/bapis/bilibili.api.ticket.v1.Ticket/GenWebTicket`（key_id=ec02，ts + HMAC-SHA256，ttl 3 天）后写入 cookie。两者可在后台完成，不阻塞首屏（接口若强制需要时再等待）。
3. nav 在后台刷新：更新 WBI keys、登录态、用户信息；若 -101 则置未登录。
4. 上述引导由 `BootstrapRepository` 串行化并去重，任何失败只记录原因，不阻断游客浏览。

**BiliApi 契约（对外）**：

| 方法 | 上游（路径） | 说明 |
|---|---|---|
| `nav()` | /x/web-interface/nav | 登录态、用户信息、wbi keys |
| `qrGenerate()` / `qrPoll(key)` | passport /x/passport-login/web/qrcode/* | 扫码登录；状态码 86101/86090/0/86038 |
| `captcha()` / `passwordKey()` | GET /x/passport-login/captcha?source=main_web；GET /x/passport-login/web/key | 极验 `token/gt/challenge`；`hash`（20s 有效）与 PEM RSA 公钥 |
| `passwordLogin(...)` | POST /x/passport-login/web/login | 密码为 Base64(RSA/ECB/PKCS1Padding(`hash+密码`))；携带极验 `token/challenge/validate/seccode` |
| `smsCountryList()` / `smsSend(...)` / `smsLogin(...)` | /web/generic/country/list、/x/passport-login/web/sms/send、/x/passport-login/web/login/sms | 短信需极验；60s 冷却、验证码 5min 有效 |
| `riskCaptcha()` / `riskSmsSend(...)` / `riskTelVerify(...)` / `exchangeCookie(...)` | /x/safecenter/captcha/pre、/common/sms/send、/login/tel/verify；/x/passport-login/web/exchange_cookie | 登录 `data.status != 0` 时的风控二次验证链 |
| `cookieRefresh()` | passport /x/passport-login/web/cookie/* | info → refresh → confirm；失败转退出 |
| `feedRecommend(key, refresh)` | /x/web-interface/wbi/index/top/feed/rcmd | 推荐流，返回 items + 下一页 key |
| `popular(page)` | /x/web-interface/popular | 热门 |
| `videoView(bvid)` | /x/web-interface/view | 详情、分P、cid、统计 |
| `playUrl(bvid, cid, qn)` | /x/player/wbi/playurl | fnval=4048、fnver=0、fourk=1；返回 DASH 轨与 segment_base |
| `playerV2(bvid, cid)` | /x/player/wbi/v2 | 字幕列表、`view_points` 章节（秒）；非高能进度条 |
| `pgcSeason(seasonId \| epId)` / `pgcSection(seasonId)` | /pgc/view/web/season、/pgc/web/season/section | 番剧详情、剧集分组与徽标；DTO 由 T26 抓包冻结；`section` 文档称需 SESSDATA（未核实），游客不可用时降级为 season 主剧集 |
| `pgcPlayUrl(epId, qn)` | /pgc/player/web/v2/playurl | ep_id、fnval=4048、fnver=0、fourk=1、support_multi_audio=true、from_client=BROWSER、drm_tech_type=2（2026 实现证据，T26 冻结）；读取 `result.video_info` |
| `danmakuSegment(cid, index)` | /x/v2/dm/web/seg.so（必要时 wbi 变体） | protobuf 字节；6 分钟一段 |
| `danmakuSend(...)` | 2026 端点/签名/风控未核实，T26 抓包冻结（供 T13 消费；候选如 /x/v2/dm/post） | 契约冻结前只保留接口与错误分类，不伪造成功 |
| `imSessions(...)` / `imMessages(...)` / `imSend(...)` / `imUnread()` | 候选社区端点见 5.1 私信小节；T26 抓包冻结（供 T23 消费） | 契约确认前不出实现；只做前台刷新 |
| `comments(oid, cursor, sort)` | /x/v2/reply/wbi/main | 游标分页；置顶与回复预览 |
| `replies(root, cursor)` | /x/v2/reply/reply | 子回复分页 |
| `search(keyword, type, page)` | /x/web-interface/wbi/search/type | 综合/视频/用户 |
| `searchSuggest(keyword)` | 搜索建议接口 | 可失败降级 |
| `dynamicFeed(offset)` | /x/polymer/web-dynamic/v1/feed/all | 关注动态 |
| `userInfo(mid)` / `userVideos(mid, page)` | /x/space/wbi/acc/info、/x/space/wbi/arc/search | 用户空间 |
| `relationModify(mid, follow)` | /x/relation/modify | 需 csrf |
| `like/coin/favorite` | /x/web-interface/archive/like、/x/web-interface/coin/add、/x/v3/fav/resource/deal | 需登录与 csrf；乐观更新后回滚 |
| `favoriteFolders(mid)` / `favList(mediaId, page)` | /x/v3/fav/folder/created/list-all、/x/v3/fav/resource/list | 收藏夹 |
| `history(cursor)` / `reportProgress(...)` | 历史列表接口、/x/v2/history/report、/x/click-interface/web/heartbeat | 列表以实测为准；心跳周期上报 |
| `watchLater(page)` / `watchLaterAdd/Remove` | 稍后再看接口 | 以实测为准 |

注意：表中部分路径为调研报告归纳，未冻结 DTO 或路径由 T26 抓包/实测结果统一修正；所有变更限定在 `core:network`，不触碰 feature。

**Cookie 与会话**：

- `BiliCookieJar` 实现 OkHttp `CookieJar`：仅接受与返回 `.bilibili.com` 域的 cookie；域名匹配按 host-only/域后缀；过期清理；变更立即写回加密 `SessionStore`。
- Cookie 字段：SESSDATA、bili_jct（csrf）、DedeUserID、DedeUserID__ckMd5、sid、buvid3、buvid4、bili_ticket、b_nut 等；不硬编码集合，按服务端 Set-Cookie 持久化。
- `SessionStore` 用 Android Keystore AES-256-GCM 加密（每次写入随机 IV，密文+IV 存 DataStore）；设备恢复导致密钥失效时视为未登录并清空旧密文。
- 登出：清 API client cookie、加密存储、Room 中用户相关缓存（历史/收藏/搜索历史可配置）、内存中的 StateFlow；触发 `SessionState.LoggedOut`；不删除图片缓存（按需清）。
- CSRF：写操作从 cookie `bili_jct` 取值作为 `csrf` 参数/表单字段；缺失则先刷新会话。

**扫码登录流程（AUTH-01）**：

```mermaid
stateDiagram-v2
  [*] --> Generating
  Generating --> Waiting: qr url + key
  Generating --> Failed: 网络错误
  Waiting --> Scanned: 86090
  Waiting --> Expired: 86038
  Waiting --> Success: 0
  Scanned --> Success: 0（poll 返回登录 cookie）
  Scanned --> Expired: 86038
  Expired --> Generating: 刷新二维码
  Failed --> Generating: 重试
  Success --> [*]: 保存 cookie -> nav 校验 -> 返回
```

- 轮询间隔 1.5s（可退避到 3s），页面不可见或离开立即取消；二维码用 ZXing core 生成位图（版本与体积在实现时评估，必要时换自研编码器）。
- 登录成功后：解析 poll 返回的 cookie/url 参数 → 保存 → 调 nav 验证 → 更新 `SessionRepository` 状态 → 触发相关仓库刷新 → 返回发起页面并恢复被中断的操作（评论文本由 ViewModel 保留）。

#### 密码、短信与风控协议（AUTH-07/08/10）

协议事实来自 docs/research-2026-12-22/login-pgc.md；密码/短信在 2026 年活跃实现中采用，但未由本项目线上实测；实现前在 T04/T05 真机冒烟确认。

| 步骤 | 端点 | 关键参数/响应 |
|---|---|---|
| 极验参数 | `GET /x/passport-login/captcha?source=main_web` | `data.type=geetest`、`token`、`geetest.gt`、`geetest.challenge` |
| RSA 公钥 | `GET /x/passport-login/web/key` | `hash`（16 字符盐，20s 有效）、`key`（PEM RSA 公钥） |
| 密码登录 | `POST /x/passport-login/web/login`（form） | `username`、`password=Base64(RSA/ECB/PKCS1Padding(hash+明文密码))`、`keep=0`、`token`、`challenge`、`validate`、`seccode=validate+"\|jordan"`；可选 `go_url`、`source=main_web\|main_mini` |
| 短信区号 | `GET /web/generic/country/list` | `data.common[]`、`data.others[]`（`id`、`cname`、`country_id`） |
| 发送短信 | `POST /x/passport-login/web/sms/send` | 必填 `cid`、`tel`、`source`、`token`、`challenge`、`validate`、`seccode`；返回 `data.captcha_key` |
| 短信登录 | `POST /x/passport-login/web/login/sms` | 必填 `cid`、`tel`、`code`、`source`、`captcha_key`；可选 `go_url`、`keep` |
| 风控极验 | `POST /x/safecenter/captcha/pre` | 登录响应 `data.status != 0` 后触发；`recaptcha_type=geetest`、`recaptcha_token`、`gee_gt`、`gee_challenge` |
| 风控短信 | `POST /x/safecenter/common/sms/send` | `tmp_code`、`sms_type=loginTelCheck`、`recaptcha_token`、`gee_challenge`、`gee_validate`、`gee_seccode` → `captcha_key` |
| 校验手机号 | `POST /x/safecenter/login/tel/verify` | `tmp_code`、`captcha_key`、`type=loginTelCheck`、`code`、`request_id`、`source=risk` |
| 换取 Cookie | `POST /x/passport-login/web/exchange_cookie` | `code`、`source=risk`；成功设置登录 Cookie。整条 safecenter 链由文档与 2026 活跃实现证实，**未线上实测** |

- 短信规则：同手机号 60s 冷却；验证码 5min 有效；`captcha_key` 必须与发送时一致；退出页面停止倒计时。
- 密码/短信登录成功均设置 `sid`、`DedeUserID`、`DedeUserID__ckMd5`、`SESSDATA`、`bili_jct`；随后走 nav 校验与 AUTH-02 持久化。

| 错误码 | 含义 | 处理分类 |
|---|---|---|
| `-629` | 账号或密码错误 | 凭据错误，留在密码页，不清极验 token |
| `-105` | 验证码错误 | 极验失败，重新取 captcha |
| `-653` / `-400` / `-2001` | 参数缺失或格式错误 | 客户端参数错误，记录并提示修正 |
| `-662` | 提交超时 | 提示重试，不自动重放 |
| `-2100` | 需验证手机号或邮箱 | 引导绑定/验证，不当作密码错误 |
| `2400` / `86000` | 登录密钥错误 / RSA 解密失败 | 重新取 `/web/key` 后由用户重试一次，不循环 |
| `2406` | 极验服务出错 | 极验不可用，可回退扫码 |
| `1002` / `1003` / `1025` / `86203` | 手机号格式错误 / 验证码已发送 / 永久封禁 / 发送次数上限 | 表单校验、冷却、封禁提示、限流冷却 |
| `1006` / `1007` | 验证码错误 / 验证码过期 | 保留手机号，提示重发或重新输入 |
| `data.status != 0`（`code=0`） | 登录环境风控，需手机号二次验证 | 进入 5.9 风控状态机，最多一次；失败回落扫码/短信，不循环 |

#### PGC 接口（PGC-01..04）

| 方法 | 端点 | 说明 |
|---|---|---|
| `pgcSeason` | `GET /pgc/view/web/season?season_id=…` 或 `?ep_id=…` | `result.episodes[]`：`id/ep_id/cid/aid/bvid/title/long_title/pub_time/status/badge/badge_type/badge_info/rights`；`result.rights.is_preview`、`payment`、`user_status`；`total=-1` 表示未完结 |
| `pgcSection` | `GET /pgc/web/season/section?season_id=…` | 需 SESSDATA；`main_section.episodes[]` 与 `section[]`（`type` 0 正片、1 PV&其他、2 OP&ED）；剧集 `id/cid/badge/badge_info/is_premiere/status` |
| `pgcPlayUrl` | `GET /pgc/player/web/v2/playurl?ep_id=…&qn=…&fnval=4048&fnver=0&fourk=1&support_multi_audio=true&from_client=BROWSER&drm_tech_type=2` | 读 `result.video_info.{quality,accept_quality,support_formats[],is_preview,is_drm,dash,durl}`；`result` 或 `video_info` 为空视为无权限。2026 活跃实现不强求 WBI；仅遇 `-403/-352` 时做一次 WBI 重试 |

- 错误/权限映射：`-101` → 需登录；`87008` → 仅充电/付费；`-404/-403/-10403` → 未登录按需登录、登录后按不可用/受限处理；`is_preview` → 试看片段与可看范围提示；`support_formats[]` 的 `need_login`/`need_vip` → 登录/VIP 提示；`is_drm=true` → 明确提示“DRM 内容 1.0 不支持”，不静默失败。
- 播放地址约 120 分钟后过期，过期由 `PgcRepository` 重取 playurl；播放进度上报使用 `aid/cid`。
- 番剧首页/时间表接口本次未核实：由 T26 真机抓包冻结（T22 消费）；确认前只做追番入口与可配置剧集列表降级，不编造 DTO。

#### 私信与弹幕发送（契约待抓包）

- 私信：候选社区端点仅作抓包线索——`api.vc.bilibili.com` 的 `get_sessions`、`single_unread`、`fetch_session_msgs`、`web_im/send_msg`。2026 年可用性、鉴权（cookie/csrf）、DTO 未核实；T26 用真机抓包并冻结 DTO 样本，T23 只消费冻结契约，确认前不出实现。
- 弹幕发送：2026 年发送端点、签名与风控未核实；由 T26 统一抓包冻结（T13 消费；候选如 `POST /x/v2/dm/post` 等）。冻结前只定义 DTO 校验、错误分类与发送状态机，不伪造成功响应。

### 5.2 数据层、分页与缓存（core:data）

**CursorPager**（`core:common`）：

```kotlin
data class PageResult<Key, Item>(val items: List<Item>, val nextKey: Key?, val end: Boolean)

data class PagingState<Item>(
    val items: List<Item> = emptyList(),
    val nextKey: Any? = null,
    val end: Boolean = false,
    val initialized: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val error: AppError? = null,
    val loadMoreError: AppError? = null,
)

class CursorPager<Key, Item>(
    private val keyOf: (Item) -> Any,
    private val load: suspend (Key?) -> PageResult<Key, Item>,
) {
    val state: StateFlow<PagingState<Item>>
    fun refresh()
    fun loadMore()
    fun retry()
    fun retryLoadMore()
    fun onVisibleIndexChanged(lastVisibleIndex: Int) // 距末尾 ≤8 触发预取
}
```

- 行为：同一时刻只有一个刷新/加载任务；`refresh` 取消进行中的 `loadMore`，保留旧 items 直到新页返回或失败（失败保留旧数据 + error）；`loadMore` 去重（按 keyOf 集合）；`end` 后不再请求；`loadingMore` 失败不丢已有 items。所有调用主线程安全（内部切换 dispatcher）。
- 测试：空页、重复页、无序页、最后一页、刷新与加载并发、重复触发、取消、失败与重试。

**仓库与缓存策略**：

| 仓库 | 职责 | 缓存 |
|---|---|---|
| FeedRepository | 推荐流与热门、快照、过滤非视频 | 第一页快照文件（filesDir/feed/*.json，原子写，24h 过期）+ 内存 |
| VideoRepository | 详情、分P、相关推荐；实现 PlaybackQueueSource | 内存 LRU（最近 8 个详情，进程内） |
| PlaybackRepository | playurl、player/v2、字幕、清单生成；实现 PlaybackMediaResolver；提供 CDN 候选与时间轴标记输入 | playurl 按 (bvid,cid,qn) 内存 2 分钟，签名 URL 仅在有效期内复用；MPD 写 cacheDir/manifests，按内容 hash 命名 |
| PgcRepository | 番剧 season/section、PGC playurl、剧集进度与追番状态；共用播放器 | season 内存 LRU；playurl 内存 2 分钟；过期（约 120min）重取；追番/历史走 LibraryRepository 单一数据源 |
| DanmakuRepository | 分段拉取与解析、内存 LRU | 每 cid ≤8 段内存；不做磁盘缓存 |
| DanmakuSendRepository | 弹幕发送状态机、pending 条目、失败回滚与去重 | 不落盘；草稿由 ViewModel/SavedStateHandle 保留 |
| MessageRepository | 会话列表、消息分页、文本发送、未读汇总 | 内存缓存；无离线消息库；退出登录清空 |
| TimelineMarkRepository | 自定义 SponsorBlock 兼容节点（默认留空）哈希前缀查询、view_points 解析、本地弹幕密度；节点为空或开关关闭时不发请求；合并与缓存 | Room 24h + 内存；离线回退旧缓存；可一键清除 |
| CommentRepository | 主评论与回复分页、发送/点赞 | 内存 pager；无离线 |
| SearchRepository | 结果分页、建议、历史 | 历史存 Room，最多 20 条 |
| DynamicRepository | 动态流解析 | 内存 pager |
| UserRepository | 用户资料、投稿、关注 | 内存 |
| LibraryRepository | 历史、收藏、稍后再看、观看进度上报；实现 PlaybackHistoryStore；收藏夹同步 `syncFavoriteItems(mediaId)` | Room 缓存 + 网络同步；操作后单一数据源更新 |
| ActionRepository | 点赞/投币/收藏/关注/分享/转发辅助 | 调接口 + 更新 Library/Video/Dynamic 状态；失败回滚 |

- 登录失效与清理：`authState` 从 `LoggedIn` / `Refreshing` 转为 `Guest` 时，`AppContainer` 经 `AuthCleanupGate`、`Mutex` 与 `NonCancellable` 串行执行 `DataRepositories.clearForLogout()`；启动首次的 `Unknown` / `Guest` 不清理。`ProfileViewModel` 不再重复清理；启动恢复 `LoggedIn` 后调用 `refreshCookieIfNeeded`。
- 缓存清理：设置页通过 `SettingsViewModel.factory` 的可选 `clearCache` 回调等待 `DataRepositories.clear(target)` 的真实 `AppResult`，成功或失败都提示真实结果；`DataRepositoryFactory.create` 新增 `onClearImageCache`。Coil 3 单例 `ImageLoader`（内存 24MB、磁盘 96MB，`cacheDir/image_cache`）由 `app/AppContainer` 创建并持有，`onClearImageCache` 清理 memory/disk。
- 依赖倒置：`core:player` 的 `PlaybackController` 不依赖 `core:data`；它只依赖 core:player 内定义的注入接口 `PlaybackMediaResolver`、`PlaybackHistoryStore`、`PlaybackQueueSource`，实现分别位于 `PlaybackRepository`、`LibraryRepository`（含 `PlaybackProgressReporter`）、`VideoRepository`，由 DI 注入。
- 单一数据源：收藏、历史、稍后再看、关注状态由 `LibraryRepository` 或 `ActionRepository` 的内存 StateFlow + Room 缓存维护；详情页读初始状态后订阅变更，列表页从 Room 流读取并在进入时刷新。
- 观看进度：`PlaybackProgressReporter`（`PlaybackHistoryStore` 实现）在播放中每 15s 上报一次心跳（若接口要求更短则按服务端），暂停/退出/切视频时立即补报；失败最多重试 2 次（下一次心跳覆盖）；不阻塞播放主线程。
- 快照：`FeedSnapshotStore` 把第一页 (`List<VideoCard>`) 序列化为独立 snapshot DTO（不序列化 domain 注解），写入 temp 后 rename；读取在 IO 线程，超过 24h 或解析失败则丢弃；用户退出登录/切换账号时可清理。
- Room 表（初版）：`history(bvid PK, cid, title, cover, upName, progressMs, durationMs, updatedAt)`、`search_history(query PK, updatedAt)`、`fav_folders(mediaId PK, title, count, updatedAt)`、`fav_items(mediaId, bvid, title, cover, upName, addedAt, PRIMARY KEY(mediaId,bvid))`、`watch_later(bvid PK, title, cover, progressMs, addedAt)`、`timeline_marks(bvid, startMs, endMs, kind, label, source, fetchedAt, PRIMARY KEY(bvid, startMs, endMs, kind, source))`。仅存展示所需字段；图片不落库；时间轴缓存 24h TTL，读时修剪过期行。迁移用 Room auto-migration/手写测试覆盖。

### 5.3 首页推荐流

- 状态机：`HomeUiState(tab, feed: PagingState<VideoCard>, continueWatching, isOffline, loginState)`；tab 切换保留各自 pager 与滚动位置（每个 tab 独立 CursorPager + LazyGridState）。
- 首屏：先读快照（≤24h）→ 立即渲染 → 后台 refresh；无快照时 skeleton；刷新成功后原子替换；刷新失败保留旧数据 + inline 错误条；离线且无缓存显示错误态。
- 过滤与映射：只保留视频类 item（按 `goto` / 类型字段白名单），跳过直播、广告、横幅、游戏推广；bvid 缺失或标题为空丢弃；封面 URL 走 `BiliImageUrl.cover(url, widthPx)`；统计数字格式化（万/亿，保留 1 位小数）。
- 预取：最后一个可见 item index ≥ size-8 时调用 `loadMore()`；同时预热下 8 个封面的 Coil 请求（同一尺寸桶）；滚动中不触发动画。
- 继续观看：从 `LibraryRepository.historyFlow` 取最近 10 条中 progress 有效（>5s 且 <95%）的 3–10 条；data 变化时仅更新首项，不重建 pager。UI 为横向卡片（Compact 300dp、宽屏 340dp）：左 128dp 16:10 `VideoCover`（空 URL 用 tonal 占位，右下时长胶囊），右 `titleMediumEmphasized` 标题 2 行、`labelMedium` UP 与 4dp `LinearProgressIndicator`，不显示“已看 XX%”；数据项含 `coverUrl`/`durationMs`/`progressMs`。
- UI：按 `BilumeWidthClass` 固定列数：Compact 用单列 `LazyColumn` 行式卡片（左侧 16:10 封面 136dp 宽、`shapes.medium` 12dp 圆角，右侧 `titleMediumEmphasized` 2 行标题 + `labelMedium` UP + `bodySmall` tabular 播放量）；Medium 2 列、Expanded 3 列、Large 4 列、XL 5 列 `LazyVerticalGrid`；feed 内容最大宽 1280dp 居中。封面一律 16:10、`shapes.medium` 12dp，时长胶囊内缩 6dp；Grid/List 均为透明无边框 `BilumeCard`（`Color.Transparent`、`shapes.large`、`contentPadding = 0`），网格封面下 8dp 文本列；去掉盒中盒与外层 `surfaceContainerLow` 底；卡片固定高度，避免图片加载后跳动；骨架卡与当前列数一致且同结构；`key = bvid`，`contentType = "video"`。首页顶栏为紧凑 `HomeTopBar`：`TopAppBar` 左侧 tonal 头像按钮（`BilumeIcons.AccountCircle`，contentDescription “我的”，`onProfile`），标题槽 48dp `CircleShape` 搜索胶囊（`surfaceContainerHigh`，Search 图标 + “搜索视频、UP 主”，`onSearch`），保留推荐/热门 `PrimaryTabRow`；`RefreshErrorBanner` 用 `BilumeCard`（`surfaceContainerLow`、`largeIncreased`）。

### 5.4 视频详情、评论与动态

**视频详情加载**：进入页面即并行发起 view、playurl（默认 qn）、player/v2、弹幕首段、评论第一页；各块独立 `LoadState`，一块失败不阻塞其他块；页面顶部播放器占位保持 16:9，不因数据到达重排。

**播放宿主**：`VideoViewModel` 持有 `PlaybackController`（封装 PlayerEngine + 画质/字幕/弹幕状态，只依赖 core:player 的 PlayerClock 与注入接口），播放器实例通过 `:app` 的单例 `PlaybackSessionHolder` 管理，确保全局只有一个 Media3 实例；离开详情并停止播放后释放。倍速面板、记住倍速、键盘快捷键与切换回滚见 §5.8 与 docs/player-engine.md。

**视频详情 UI**：顶部统计行只保留播放/弹幕，不再重复操作条计数；UP 主行头像 44dp、名字 `titleMediumEmphasized`、粉丝数 `labelMedium`（可为 0）、48dp 关注按钮；操作条 `BilumeCard`（`surfaceContainerLow`、`largeIncreased`、4dp 内边距）内 5 项等宽（点赞/投币/收藏/转发/分享），24dp 图标 + `labelMediumEmphasized` + `labelSmallEmphasized` 计数（分享无计数，按压 0.96），最小 48×64dp；点赞/收藏 `toggleable` 激活态 `secondaryContainer`/`onSecondaryContainer`，转发已转发强调态并带 `stateDescription`，语义合并 `contentDescription`/`stateDescription`。播放器缓冲使用白色 `CircularWavyProgressIndicator`；5 个 ModalBottomSheet 使用官方 shape 与 `DragHandle`；控制层 `AnimatedVisibility` 在 Reduce Motion 下 150ms fade，普通模式沿用原动画。公共 State/Callback 契约未变。

**内容分页（VID-18，v3 设计目标，待 Android 迁移）**：

以下为设计级描述，当前 `feature:video` 未实现（仍是单栏 `LazyColumn` 堆叠 `VideoInfoSection`、`VideoCommentsPreviewSection` 与相关推荐；双栏 `TwoPaneVideoContent` 左列播放器+信息、右列评论预览+推荐），迁移由 T27 承担。

- 结构：播放器固定区与内容分页区分离。`VideoScreen` 拆为固定播放器区与 `VideoContentPane`（目标名，迁移时定稿），后者含 `SecondaryTabRow` + `HorizontalPager`，手机 pager 与宽屏右面板复用同一 composable 与同一页签状态。
- 手机（Compact 与 Medium 竖屏）：`Column` 固定 16:9 播放器 → 48dp 二级标签 → `HorizontalPager` 占剩余高度；只有当前页内部 `LazyColumn` 滚动。点击标签、触屏左右滑、键盘 ←/→/Home/End 切换；每次只显示一页。
- 宽屏（`useTwoPaneMediaLayout` 为真：Expanded+ 或短高 Medium）：`Row` 左深色 watch stage（固定 16:9 播放器居中 + 底部传输控制条：进度、播放/暂停、时间、弹幕输入、倍速、清晰度、音量、弹幕、字幕、全屏）+ 右面板宽 `clamp(360dp,34%,460dp)`；右面板顶部同为 `SecondaryTabRow` + `HorizontalPager`，简介/评论/推荐互斥。传输控制条复用 `PlayerPane` 的控制动作与 `PlaybackController`，不新增播放状态。
- 页签与状态：目标枚举 `VideoContentTab { INTRO, COMMENTS, RELATED }`（设计级命名）；选中的页签存 `VideoViewModel` 并经 `SavedStateHandle` 恢复，各页滚动位置用 `rememberSaveable`/`LazyListState` 保存；旋转、折叠、分屏、断点切换保留标签与滚动位置，不重建播放器。手机切到宽屏或反向时映射同一选中索引，不重置。
- 手势冲突：播放器区域消费全部播放器手势（水平 seek、亮度/音量、双击、长按 2x、点击控件），pager 只包内容区，因此播放器内横滑不触发切页；页内纵向滚动与横向 pager 由手势轴锁定区分，不嵌套横向滚动容器；键盘 ←/→ 在播放器焦点下维持 seek，仅在标签焦点下切页，Home/End 只在标签焦点生效。
- 无障碍与语义：`SecondaryTabRow` 提供 tab 语义与选中状态；当前页暴露 tab panel 语义并由标签命名；非当前页不参与语义树与焦点顺序（稳定页外隐藏语义并取消可聚焦，具体 Compose API 在迁移时校验；HTML 原型用 `inert` + `aria-hidden`）；切页后焦点留在标签，Tab 进入当前页。
- 性能：页签/指示条动画只读 `pagerState.currentPage`/`currentPageOffsetFraction`；播放进度不进 pager 页组合；页内容使用不可变状态与稳定 lambda；只在稳定页组合可聚焦节点；避免页切换触发播放器重组。
- 迁移验收：Compose UI 测试覆盖一次一页、点击标签/滑动/键盘切换、播放器区滑动不切页、隐藏页不可聚焦、旋转与折叠恢复页签/滚动位置；Roborazzi 390/600/840/1280/1680dp 截图对照 `docs/design-preview.html` 与 `docs/screenshots/`；Reduce Motion 150ms fade；TalkBack 脚本。

**评论**：

- 主评论 `CursorPager`，排序切换（热门/最新）时新建 pager 或调用 refresh(key)；置顶评论固定在首项，不计入分页去重冲突（单独字段存储）。
- 回复：主评论预览最多 2 条；打开 `ModalBottomSheet` 后的回复列表独立 pager；发送回复成功后在 sheet 内插入，同时更新主评论的 reply 计数（通过 `CommentStore` 的事件同步）。
- 富文本解析 `CommentContentParser`：输入原始 content + emote map + rich_text（若有）→ 输出不可变节点列表（Text/Emote/Mention/Link/LineBreak）；在 ViewModel/后台解析并缓存；UI 用 `AnnotatedString` 渲染，表情走 `InlineTextContent` 占位 + Coil 异步加载（失败回退 `[名称]` 文本）；链接仅 http/https，站内 BV/av 链接转应用内跳转，其余交外部浏览器。
- 输入：底部“写评论”条打开 composer sheet；字数上限按接口；发送中禁用重复点击；失败保留文本并提供重试；未登录先登录并保留草稿。
- 性能：评论项固定 key（rpid），contentType（comment/replyPreview/header/footer）；头像 40dp 固定尺寸；文本在 item 之间不共享可变 state；emoji 图片按 24dp 高度请求。

**动态**：

- 解析器按 item type 分派：视频、图文（DRAW）、纯文字（WORD）、转发（FORWARD）、文章/opus；未知类型保留紧凑提示卡；模块（module_dynamic）字段缺失时降级为文字卡。
- 图片网格按 1/2/3/4/9 布局（每格 1:1 或 4:3 固定比例），Coil 小图尺寸桶；长文超过 6 行折叠。
- 转发引用用一个 tonal 子容器承载，不再套完整卡片阴影。
- 互动（DYN-05 MUST）：动态点赞/转发需登录；点击后立即乐观更新计数/状态并禁用重复提交（同一动态同一操作只保留一个在途请求），失败回滚并提示；动作结果同步回动态流与转发列表；未登录引导登录并恢复操作。

### 5.5 图片管线

- URL 处理 `BiliImageUrl`：补全 `//` → `https://`；封面追加 `@<w>w_<h>h_1c.webp`（w/h 按 16:10 封面目标像素计算，取卡片目标像素的 1.5–2 倍）；头像 `@<n>w_<n>h_1c.webp`；表情保留原始格式（不追加）；不写死任何 CDN 主机名；失败时不反复重试，显示占位。
- Coil 3.7.0 配置：`app/AppContainer` 创建单例 `ImageLoader` 并通过 `SingletonImageLoader.setSafe` 注册；OkHttp 使用无 Cookie 客户端；memoryCache 24MB；diskCache 96MB LRU，目录 `cacheDir/image_cache`；`onClearImageCache` 清理 memory/disk；feed 封面 `allowHardware(true)`、不 crossfade；详情大图可按需 crossfade 100ms；不启用 RGB565（避免渐变色带），极低内存设备可在设置中开启。
- 尺寸桶：封面 320/480/720px 三档（按卡片宽度与密度选择）；头像 96px；表情按原始宽高 × density；所有 `ImageRequest` 显式 `size()`，避免解码原图。
- 预取：首页/动态下一页前 8 张封面提前入队；离开页面不取消已在进行的解码（Coil 管理），但 pager 不再触发新预取。

### 5.6 导航与自适应

- `core:navigation` 定义可序列化 NavKey：5 个根路由 `HomeRoute`、`BangumiRoute`、`DynamicRoute`、`MessagesRoute`、`ProfileRoute`，以及 `SearchRoute`、`VideoRoute(bvid, cid?, page?)`、`BangumiDetailRoute(seasonId?, epId?)`、`MessageThreadRoute(sessionId?)`、`UserRoute(mid)`、`HistoryRoute`、`FavoritesRoute(mediaId?)`、`WatchLaterRoute`、`SettingsRoute`、`LoginRoute`。`MessageThreadRoute.sessionId` 与 `FavoritesRoute.mediaId` 经 `core:navigation` 校验：非空、已 trim、长度 ≤128、禁止控制字符与空白。`BiliApi.favList(mediaId: String)`、`LibraryRepository.syncFavoriteItems(mediaId: String)` 均以 `mediaId` 为参数。feature 之间不互相跳转，跨 feature 只用这些 NavKey。
- `NavDisplay` 1.2.2 在 `:app` 装配，使用 `entryDecorators = SaveableStateHolder + ViewModelStoreNavEntryDecorator`（`lifecycle-viewmodel-navigation3` 2.11.0），每个 entry 拥有独立 `ViewModelStore`；`ListDetailSceneStrategy`（adaptive-navigation3）用于列表-详情型页面，视频页不使用列表-详情：Compact 全屏 push/pop，返回按弹层 → 全屏 → 页面逐级。视频详情双栏条件 `useTwoPaneMediaLayout = Expanded+（≥840dp）或（Medium 且窗口高度 <480dp）`；宽屏双栏为左深色 watch stage（固定 16:9 播放器 + 底部传输控制条）+ 右内容面板 `clamp(360dp,34%,460dp)`（顶部 Secondary Tabs + 横向 pager，简介/评论/推荐互斥，ADR-008）；Large 目标 96dp rail、XL 目标 240dp 展开 rail，Android 1.0 当前 Expanded/Large/XL 均为展开 `WideNavigationRail`（待 T27 迁移）；Medium 竖屏（高度 ≥480dp）单列（固定播放器 + 二级标签 + 横向 pager）。
- 顶栏与导航由 `AppScaffold` 统一：Compact 用 `ShortNavigationBar`，5 个目的地（首页、番剧、动态、消息、我的）；Medium 单窗格用折叠 `NavigationRail`，双窗格（视频详情短高窗口）用底部 `NavigationBar`；Expanded/Large/XL 用展开 `NavigationRail`（带标签，XL 优先）；1.0 不使用抽屉式导航。未读只在“消息”导航项与会话列表使用 M3 Badge，其余导航项与页面不加红点/角标。`NavDisplay`/`NavBackStack` 在 scaffold 外创建，断点切换只换导航外壳、不重建返回栈；搜索作为首页顶栏常驻胶囊入口与独立 route；首页顶栏为紧凑 `HomeTopBar`（头像入口 + 56dp 搜索胶囊），其余根页用 `BilumeMediumFlexibleTopAppBar`；未登录时“我的”页显示登录引导而不是隐藏入口。Compact 底栏 5 项等宽槽位保证全部显示并可点；二级页面或短链覆盖时由 `shouldShowNavigationChrome(backStackSize, hasPendingShortLink)` 隐藏底栏/Rail。`BilumeAppTheme` 在实际主题的 `SideEffect` 中设置 `isAppearanceLightStatusBars`/`isAppearanceLightNavigationBars`，并用 `Surface(background)` 包裹避免浅色主题状态栏白带。
- 布局切换：窗口尺寸变化只用 `BilumeWidthClass` 当前值重排，不使用动画；`BilumeWidthClass` 在 `core:designsystem` 定义，基于 material3-adaptive 1.3.0 `currentWindowAdaptiveInfo()` 的窗口宽度（或等价 `WindowMetrics`）做显式 dp 判断，不依赖设备类型；不使用其 V2 变体函数；如采用 `supportLargeAndXLargeWidth` 参数需在 T01 验证。五档（左闭右开）：Compact <600dp、Medium 600–839dp、Expanded 840–1199dp、Large 1200–1599dp、XL ≥1600dp；页面水平边距仅两档：Compact 16dp、其余 24dp。折叠屏 posture 只影响是否分栏；所有关键状态保存到 ViewModel/SavedStateHandle；`rememberSaveable` 用于滚动位置与输入框。
- 预测返回：Nav3 默认 Scene 过渡配合系统预测返回；确认返回手势不吞事件；视频全屏/弹层返回顺序：弹层 → 全屏 → 页面。

### 5.7 设计系统实现（core:designsystem）

- `BilumeTheme(darkTheme, dynamicColor, contrast, content)` 内部调用 `MaterialExpressiveTheme(colorScheme, motionScheme = MotionScheme.expressive(), typography = BilumeTypography, shapes = BilumeShapes)`；ColorScheme 来源：动态（API 31+）或 brand seed `#FB7299`；对比度三档（标准/中/高）必须实现：优先使用 Material3 1.5 的对比度能力；若 API 不可用，在 `core:designsystem` 内按 WCAG 对比度调整生成三档，并用对比度测试覆盖；不得降级为单档。
- 字体直接使用 M3 默认 `Typography()`，不内嵌字体；`BilumeTypography` 使用系统 Roboto 与 Material3 30 个 style，页面上按语义使用 emphasized 样式。
- 动效：在 designsystem 内封装 `BilumeMotion` 的 transition 工厂（fadeThrough、sharedAxisX、sharedBounds、pressScale），全部从 `MaterialTheme.motionScheme` 读取 spec；feature 不写自定义时长/曲线。`BilumeCard` 按压缩放 0.985（Reduce Motion 自动禁用）；`BilumeCard`/`BilumeButton`/`BilumeIconButton` 接入 `Modifier.bilumeFocusBorder(shape)`（`onFocusChanged` + `drawWithContent` 画 2dp `primary` 描边，不改布局）；`BilumeButton` 三样式用 `ButtonDefaults.shapes()`、`BilumeIconButton` 两变体用 `IconButtonDefaults.shapes()` 做按下形状 morph；`BilumeChoiceToggleGroup` 未接 shapes（1.5.0 无公开无参 shapes API）；`:app` 的 `NavDisplay` 已接 transitionSpec/popTransitionSpec/predictivePopTransitionSpec，`SnackbarHost` 已换 `BilumeSnackbarHost`，`rememberReduceMotion` 响应系统设置变化；`BilumeFocus.kt` 另提供 `Modifier.bilumeInitialFocus(focusRequester, enabled)`，仅在 `InputMode.Keyboard` 请求焦点，尚未接入 app shell。
- 基础组件：`BilumeTopAppBar`、`BilumeMediumFlexibleTopAppBar`、`BilumeLargeFlexibleTopAppBar`（Material3 1.5.0 Flexible AppBar；首页已改用紧凑 `HomeTopBar`，不再用 Large）、`BilumeShortNavigationBar`、`BilumeRail`、`BilumeCard`（默认 `largeIncreased` 20dp）、`BilumeButton`（`labelLargeEmphasized`，三样式 `ButtonDefaults.shapes()`）、`BilumeIconButton`（tonal/standard，`IconButtonDefaults.shapes()`）、`BilumeChoiceToggleGroup`（ToggleButton，用于登录方式、设置分段、弹幕模式、选集）、`BilumeStateMessage`（Empty 用 `MaterialShapes.Sunny` + 可选 `actionLabel`）、`BilumeSkeleton`、`BilumeLoading`（共享加载指示器，播放器缓冲复用）、`BilumeSnackbarHost`（已改用 `SnackbarDefaults`）、`BilumeBottomSheet`、`BilumeIcon`（精选 Material Symbols Rounded）。
- 实验 API：`MaterialShapes`、`LoadingIndicator` 在 1.5.0 为实验；只在 designsystem 内使用并加 `@OptIn`，用接口封装以便降级到稳定实现；其余 feature 不用实验 API。
- 图标：从 Material Symbols Rounded 选 ≤60 个，以 vector drawable 形式放入 `core:designsystem/res/drawable`，通过 `BilumeIcon` 引用；禁止引入 material-icons-extended。
- 产品组件（core:ui）：`VideoCard`、`VideoStatRow`、`UserAvatar`、`LevelBadge`、`RichText`、`CommentItem`（无状态渲染）、`DynamicCard`、`SkeletonGrid`。全部接受不可变数据 + 稳定 lambda。`VideoCard` 的 Grid/List 均为透明无边框 `BilumeCard`，封面 `shapes.medium`（12dp），Grid 封面下 8dp 文本列，List 左 136dp 封面；`Skeleton` 同步同结构，公共 API 不变。

### 5.8 播放器与弹幕（摘要）

- 播放器：见 docs/player-engine.md。要点：Media3 1.11.1；`DashManifestBuilder` 用 API 返回的 `segment_base.initialization/indexRange` 与多 `BaseURL` 生成 MPD；`DashMediaSource`；缺失时回退 `MergingMediaSource` 的渐进流；CDN 客户端无 Cookie；SimpleCache 256MB；硬解优先、失败回退；画质/分 P 切换保持位置，失败回滚；字幕自绘 overlay；单实例；`CdnCandidateSelector` 只对签名 `baseUrl`/`backupUrl` 排序/探测/切换；`TimelineMark` 独立层默认只显示标记。
- 播放控制：`PlaybackPreferences` 的 `rememberSpeed`（默认 false）/`lastSpeed`（默认 1f）经 DataStore 持久化；速度统一 0.5–2.0、0.05 步进（`quantizePlaybackSpeed`），`formatSpeed` 处理四舍五入与补零；首次读取偏好时仅应用一次 `lastSpeed`，`setSpeed` 只在 `rememberSpeed=true` 且非临时倍速时写入 `lastSpeed`，长按临时 2x 不持久化。`SpeedSheet.kt` 为底部 `ModalBottomSheet`（`extraLarge`、底角 0、`surfaceContainerLow`），含当前速度、0.5–2.0 Slider（拖动草稿、松手量化提交）、两行预设 ToggleButton 与重置 1x；底部速度 pill 打开该面板，临时 2x 时显示 2x 并切容器色。`PlaybackKeyPolicy.kt` 为纯 Kotlin 键位映射（Space/K、A/D ±5s、J/L ±10s、F、R、0–9，repeat 忽略切换类）；`PlayerPane` 根布局焦点请求仅在 `InputMode.Keyboard`，任一播放器菜单/倍速面板打开时不自动隐藏，关闭后重新计时。`TimelineSheet` 用自适应高度 `Column` + `LazyColumn(weight(1f, fill = false))`，条目少不留空白。清晰度/分 P 切换失败回滚 `selectedQuality`/`selectedCid`/`selectedPage` 并提示；回滚后原字幕轨道需重试/重载，编码切换失败暂不回滚。设置“播放”分组新增“记住倍速”开关，编码偏好/自动连播/后台自动进入 PiP 等项补单行 supporting 文案。
- 后台音频：`PlaybackService` 已在 `core:player-media3` 的 Manifest 声明（`exported=false`、`foregroundServiceType=mediaPlayback`、Media3 `MediaSessionService` intent-filter），权限与 Service 随 manifest 合并进入 app；尚未接入播放流程，不会启动。
- 弹幕：见 docs/danmaku-engine.md。要点：6 分钟分段；自研手写 protobuf 解码（零依赖）；纯 Kotlin 时间轴/轨道调度；Compose 绘制层从 draw 阶段读取时钟；300 活跃条 p95 ≤2ms；模式 1–6，7–9 默认跳过；设置即时生效；发送为 1.0 MUST（本地 pending 弹幕、TTL、刷新去重）。

### 5.9 登录极验、条件回退容器与风控状态机

**安全边界（AUTH-09 条件回退 / SEC-04）**：密码与短信登录默认走 T04 验证并实现的原生极验/登录方案；仅当 T04 证明无法在不使用 WebView 完成极验与登录时，才启用 AUTH-09 隔离 `GeetestHost` 回退；扫码保持默认入口且不依赖 WebView。

若启用回退，`GeetestHost` 的安全契约：

- `GeetestHost` 位于 `feature:login`，是唯一创建 WebView 的地方；不得导出、不得被其他页面复用。
- 加载范围：本地壳页面（通过 `WebViewAssetLoader` 映射到 `appassets` 域，不开启 `file://` 访问）与极验官方资源域白名单（`*.geetest.com` 官方子域；完整域名清单在 T09 冻结并写入测试）。其余请求在 `shouldInterceptRequest` 直接拒绝；`shouldOverrideUrlLoading` 禁止离开白名单。
- WebSettings：`javaScriptEnabled=true`（仅本地壳与极验），`allowFileAccess=false`、`allowContentAccess=false`、`allowFileAccessFromFileURLs=false`、`allowUniversalAccessFromFileURLs=false`、`mixedContentMode=MIXED_CONTENT_NEVER_ALLOW`、`setSupportMultipleWindows(false)`；不授予定位/摄像头/麦克风等权限；release 禁用 WebView 调试（`WebContentsDebuggingEnabled=false`）。
- JS bridge 仅暴露一个方法 `onResult(validate, seccode)`；校验字符串字符集与长度上限，只接受首次回调，不做任意反射/文件/网络桥接。
- 与原生网络隔离：WebView 不加载 B 站域名、不注入会话 Cookie；退出/成功/失败/超时时移除视图、停止加载、`destroy()`，随后清理 WebView 的 Cookie、WebStorage、表单数据与缓存；不保留静态引用。
- 可用性（仅回退启用时）：通过系统 WebView 包信息检查可用性；不可用时密码/短信入口禁用并提示，扫码保持可用。

条件回退容器状态机（仅 T04 门禁未通过、启用 AUTH-09 时）：

```mermaid
stateDiagram-v2
  [*] --> Checking
  Checking --> Unavailable: 无可用 WebView
  Checking --> LoadingShell: 可用
  LoadingShell --> AwaitingGeetest: 加载本地壳 + 官方资源
  AwaitingGeetest --> Result: onResult(validate, seccode)
  AwaitingGeetest --> Closed: 关闭/超时/白名单拦截
  Result --> Closed: 回调 AuthRepository 后销毁
  Unavailable --> [*]
  Closed --> [*]: 清理 Cookie/Storage/缓存并 destroy
```

**AuthRepository 状态机（AUTH-07/08/10）**：

```mermaid
stateDiagram-v2
  [*] --> Idle
  Idle --> RequestingCaptcha: 选择密码/短信
  RequestingCaptcha --> AwaitingGeetest: token/gt/challenge
  AwaitingGeetest --> SubmittingPassword: validate/seccode（密码）
  AwaitingGeetest --> SendingSms: validate/seccode（短信）
  SubmittingPassword --> Success: code=0 且 status=0
  SubmittingPassword --> RiskChallenge: code=0 且 status!=0
  SubmittingPassword --> Failed: 错误码分类
  SendingSms --> CodeSent: captcha_key
  CodeSent --> VerifyingSms: 用户输入验证码
  VerifyingSms --> Success: code=0 且 status=0
  VerifyingSms --> RiskChallenge: code=0 且 status!=0
  VerifyingSms --> Failed: 错误码分类
  RiskChallenge --> RiskVerified: 极验 → 风控短信 → tel/verify → exchange_cookie
  RiskVerified --> Success
  RiskChallenge --> Fallback: 失败/超时
  Success --> [*]: nav 校验 → 保存 Cookie → 清理回退容器（如启用）
  Failed --> Idle: 用户修正后重试（不自动重放）
  Fallback --> [*]: 回落扫码或短信，不循环重试
```

- 密码流程：进入时并行取 `captcha` 与 `/web/key`；`hash` 有 20s 有效期，提交前若已过期则重新获取 key 并重新加密一次；RSA 加密在内存完成，原文、RSA 输入、`validate`/`seccode`/`captcha_key`/验证码不写日志、不进 Crash 上报。
- 短信流程：区号列表缓存内存；发送成功返回 `captcha_key` 后启动 60s 冷却倒计时（离开页面/进程重建不恢复倒计时，以服务端提示为准）；验证码 5min 有效；同一 `captcha_key` 用于登录，失败重发需重新过极验。
- 风控流程：仅对当前登录尝试执行一次；入口 URL 参数只取 `tmp_token/request_id/source` 所需字段，不跟随任意跳转；失败或超时直接回落，不再自动触发。
- 连续错误不自动重试提交；每次用户主动提交都重新获取极验参数；登录成功统一走保存 Cookie → nav 校验 → AuthRepository 推送状态 → 相关仓库刷新。

### 5.10 番剧（PGC）

- 模型（core:model）：`PgcSeason(seasonId, title, cover, rating, summary, total, isFinish, episodes, rights)`；`PgcEpisode(epId, cid, aid, bvid?, title, longTitle, pubTime, status, badge, badgeType, badgeInfo)`；`PgcSection(type, title, episodes)`；`PgcRights(allowDemand, allowDm, allowDownload, areaLimit, isPreview)`。DTO 字段缺失时降级显示，不因新字段崩溃。
- 详情：`season_id` 或 `ep_id` 解析；主剧集与 `section` 分组（正片/PV&其他/OP&ED）；分组接口需登录或字段不可用时游客降级为 season 主剧集列表；`badge`（如会员/限免）用 tonal/文本徽标，不靠自定义颜色；长简介折叠；`ep` 选中态用容器+文本双提示。
- 权限判定优先级：`is_drm=true`（不支持）> 付费/充电（`87008`）> 地区/不可用（`-403/-10403`）> 需登录（`-101`/`need_login`）> 需 VIP（`need_vip`）> 试看（`is_preview`）> 可播。每类给出明确文案与下一步（登录/开通/换集/重试），不静默失败；登录后重算一次，不循环请求。
- 播放：`PgcRepository` 将 `result.video_info.dash` 映射为与 UGC 相同的 `PlayableMedia.Dash`，由 `DashManifestBuilder`、`PlaybackController`、`CdnCandidateSelector` 与 Media3 引擎复用，不新建播放器；`ep_id` 为主参数，播放队列按剧集分组；切换剧集保持/续播策略与普通视频一致。
- 过期与进度：playurl 内签名 URL 约 120min 过期，播放错误分类为过期/失效时 `PgcRepository` 重新取 playurl 一次；进度上报用 `aid/cid` 走 `PlaybackHistoryStore`，历史与普通视频共享单一数据源。
- 首页/时间表：接口未核实前只做追番入口与可配置剧集列表（数据来自已确认的 season/section 或用户追番列表），标注降级；T26 抓包冻结后再加时间表，不编造 DTO。
- 追番（PGC-04）：乐观更新 + 失败回滚，与 Library/ActionRepository 共享状态；未登录先引导登录并恢复操作。

### 5.11 私信（MSG-01..04）

- 契约门禁：由 T26 真机抓包冻结端点、鉴权（Cookie/csrf）、分页游标与消息类型；T23 只消费冻结契约，冻结前不编写 DTO 与实现，只保留候选端点列表。
- 模型：`Conversation(sessionId, peerMid, peerName, avatarUrl, lastMessagePreview, lastTimeSec, unreadCount)`；`Message(msgId, sessionId, senderUid, timestampSec, kind, content, state)`；`kind` 仅显式识别文本与已知卡片，其余落 `Unknown`；`state` 为 `Sending/Sent/Failed`。
- 会话列表：按最近活跃排序；头像、昵称、最近消息、时间、未读 Badge；分页与下拉刷新；未登录显示登录引导；空态可行动；未知/缺失字段占位。
- 会话详情：消息按时间分组；下拉加载更早消息，游标分页按 `msgId` 去重，不清空已有消息；发送文本后才刷新最新页；输入草稿按会话保存在 ViewModel/SavedStateHandle，失败保留。
- 发送：每会话同时最多一个在途请求；按钮在发送中禁用；客户端生成 `localId` 先显示 pending，服务端确认后替换为 `msgId`；失败标记 Failed 并由用户显式重试（重试复用 `localId` 去重，不自动重发）；限流返回冷却时间；成功后清空草稿，滚动到底部。
- 未读：只有“消息”导航项与会话列表使用 M3 Badge 展示真实未读数；其余页面/导航项不加红点或角标。仅前台刷新：进入消息页、回到前台时各拉一次；消息列表前台可见时轮询间隔不低于 30s，退后台/离开页面立即停止；不用 WorkManager、无后台唤醒、无推送（PERF-09）。退出登录或清空会话清除 Badge 与内存缓存。
- 渲染安全：纯文本气泡使用 `Text`/安全 `AnnotatedString`，链接仅 http/https 且站内 BV 走应用内跳转；卡片/图片消息只显示紧凑文本占位或安全解析后的字段，不加载远端 HTML、不用 WebView；超长文本折叠。
- 降级：未登录、错误、限流、空态、未知类型与离线（无缓存时）均有明确状态；错误可重试，限流显示倒计时。

### 5.12 时间轴标记与空降助手

```kotlin
data class TimelineMark(
    val startMs: Long,
    val endMs: Long,
    val kind: TimelineMarkKind,
    val label: String,
    val source: TimelineMarkSource,
)

enum class TimelineMarkKind { Chapter, HighEnergy, Sponsor, Intro, Outro, Filler, SelfPromo, Interaction, Preview, Other }
enum class TimelineMarkSource { SponsorBlock, ViewPoints, LocalDanmaku, Custom }
```

- 数据源与顺序：
  1. **SponsorBlock 兼容节点**：默认节点留空，不内置任何第三方 SponsorBlock 节点；仅当用户手动配置自定义节点后才请求；开关关闭或节点为空时不发请求，仅用官方 `view_points` 与本地密度，标记仍可用。请求为 `GET {node}/api/skipSegments/{sha256(bvid) hex 前 4 位}`；响应为 `[{videoID, segments[]}]`，按 `videoID == bvid` 过滤。`segment` 为秒级 `[start, end]`（`poi` 可 `[t, t]`），转 ms 并裁剪到 `[0, durationMs]`。`actionType=skip` → 可自动跳过候选；`actionType=poi` 且 `category=poi_highlight` → `HighEnergy` 高能点；`mute`/`full` 忽略或仅降级为静态标签，不参与自动跳过；其他分类按映射降落 `Other`。请求不带 Cookie，超时 2s，失败最多重试 1 次，不阻塞播放。
  2. **官方 `view_points`**：来自 `player/v2`，`from/to` 秒转 ms，`content` 作 label，`kind=Chapter`；可为空数组；只用于章节显示与章节 sheet，不默认自动跳过。
  3. **本地弹幕密度兜底**：仅在远端口与 `view_points` 均无 `HighEnergy` 标记时计算。取已拉取分段（模式 1–6），按 5s 桶统计 `progressMs`；阈值 `max(6, ceil(桶均值 × 2))`；合并相邻达标桶为区间，按峰值排序最多保留 8 条，`kind=HighEnergy`、`source=LocalDanmaku`；不上传任何计算结果。
- 合并与去重：统一转 ms，丢弃 `start<0` 或 `end<start` 的片段（`start==end` 的 poi 保留作单点标记）；先按 `startMs` 排序，同 `kind` 重叠超过 50% 或起点相差 ≤1s 时按来源优先级 `SponsorBlock > ViewPoints > LocalDanmaku > Custom` 保留一条；不同分类分别保留；合并结果缓存并去重。
- 缓存：Room 表 `timeline_marks` 存合并后的标记，TTL 24h；进入视频先读缓存并立即渲染，过期则后台刷新；网络失败可回退到旧缓存（离线回退），成功替换；设置“清除标记缓存”删除该 bvid 或全部行；缓存不保存原始响应。
- 渲染与交互：进度条上方显示刻度（短段用点/竖线，区间用细条），不改变播放器控件布局高度；点击刻度或“章节/看点”按钮打开 `ModalBottomSheet` 列表（label + 相对时间），点击条目 `seekTo(startMs)`；当前所在条目标记选中。
- 自动跳过（opt-in）：默认只显示标记；按分类开关默认全关，开启后仅对该分类生效；`sponsor/selfpromo` 等 `skip` 片段在播放位置进入区间时跳至 `endMs`，每段每次播放只跳一次，跳过后 3s 内不再触发；不跳过 `HighEnergy`/`Chapter`；用户拖回片段前部不重新自动跳过，除非重新加载视频。
- 隐私与降级：向节点只发送路径中的 4 位 hex 哈希前缀与固定 Header（`User-Agent: Bilume/<version>`、`Accept`，不含设备/系统标识）；不发送完整 bvid、Cookie、Referer、播放地址或设备信息；接受哈希前缀碰撞与节点可见 IP 的事实；默认节点留空，支持关闭或改为自定义节点；节点为空、不可用、离线、超时均不影响播放；本地密度标记永不上传。

### 5.13 许可与依赖门禁

- 项目代码按 GPL-NC（以 GPL 为基础 + NoClaude 条款：禁止 Anthropic、Claude、ClaudeCode 使用）发布；非 OSI 许可，不是标准 GPL/AGPL 合规附加条款；`LICENSE` 与源码头部在 T01/T21 落地；分发保留版权、许可与源码获取义务。
- 依赖许可：Apache-2.0、MIT、BSD、ISC 与 GPL/LGPL/AGPL 均可评估和引入，不再预禁；引入 GPL 系依赖或 GPL-only 原生库时保留原许可、版权与源码获取等义务，并在 SEC-06 登记；`androidx.webkit` 仅在 AUTH-09 条件回退启用时引入（版本由 T01 核实，不预填）。
- 参考实现边界：BiliPai、Bilby、mediamp 等 GPL 项目的代码可按需引入并保留声明；当前只作公开接口事实与行为结论参考；归档的 bilibili-API-collect 文档（CC-BY-NC）不整段复制。
- 许可冲突：GPL-NC 与 GPL/AGPL 代码组合存在法律兼容性问题；由 SEC-06 在 T18/T21 记录冲突并处理分发义务，不写成已法律认可。
- 桌面：1.0 不含桌面；桌面立项时按性能与 SEC-06 许可复核 mediamp/MPV 等 GPL 栈。
- CI 门禁：许可扫描（依赖许可证元数据/报告）在 T18 首跑、T21 发布前阻断；未知许可即失败；Apache/MIT/BSD/ISC 与 GPL 系均登记；GPL/AGPL 依赖保留声明并输出清单，不自动失败；许可清单与 GPL-NC 声明在关于页展示；新增依赖提交用途、许可、体积增量与替代方案。

## 6. 性能工程

### 6.1 预算与验证映射

| 预算（PRD） | 主要手段 | 验证 |
|---|---|---|
| PERF-01 冷启动 | Application 极简；首帧壳先出；缓存 WBI/会话/Feed 快照；Baseline + Startup Profile；R8 full；延迟非关键初始化；不阻塞读 DataStore | Macrobenchmark StartupTimingMetric；Perfetto 冷启动 trace |
| PERF-02 首页首屏 | 目标：无快照冷启动到首屏可见 p50 ≤1.2s、p95 ≤2.0s；有快照 p95 ≤400ms；快照先渲染、网络刷新后替换；封面小图尺寸桶；骨架固定高度；网络并行与去重 | Macrobenchmark + 截图时间戳；CI 抓包计数 |
| PERF-03 Feed 滚动 | 稳定 UI 模型（`ImmutableList` + `@Immutable`）；item key/contentType；固定封面比例；无逐帧重组；图片硬件位图 | Macrobenchmark FrameTimingMetric（10 次 fling，10 次 scroll）；Compose 重组计数测试 |
| PERF-04 起播 | 进入详情即预取 playurl/清单；Media3 prepare 提前；硬解；CDN 连接复用；单实例 | Perfetto + 播放器事件打点；真机 1080P 矩阵 |
| PERF-05 弹幕 | 纯引擎无分配；TextLayoutResult 缓存；draw 阶段读取时钟；活跃项上限；必要时自动降密度 | 真机基准 + Allocation Count；Macrobenchmark 弹幕覆盖层 |
| PERF-06 内存 | 图片缓存上限；段落 LRU；活跃弹幕上限；单播放器；避免大 JSON 常驻；Bitmap 降采样 | Macrobenchmark MemoryUsageMetric；Perfetto 堆采样 |
| PERF-07 APK | 无原生多媒体库；无图标扩展包；无字体；R8 资源压缩；AAB 按 ABI 拆分；依赖登记清单 | CI 体积门禁（每个变体记录差值） |
| PERF-08 存储 | SimpleCache 256MB + Coil 96MB（内存 24MB）；Room 修剪；设置页显示/清理 | 单元测试 + 设置页实测 |
| PERF-09 后台 | 播放外无定时任务；协程作用域跟随生命周期；WorkManager 不引入 | 电池历史 / Perfetto 待机 5 分钟 |
| PERF-10 网络 | 缓存 WBI key；首屏最多 nav + feed 两个关键请求；去重；重试上限 2 | 单测 + 抓包 |

### 6.2 Compose 稳定性与重组控制

- UI 状态：所有 UiState 用不可变 data class；集合用 `kotlinx.collections.immutable` 的 `ImmutableList` / `PersistentList`（或只读 List 且模型 @Immutable，以编译器报告为准）；模型字段只用基本类型/枚举/不可变模型。
- 事件：ViewModel 暴露方法引用或稳定的 `onEvent: (Event) -> Unit`；列表项 lambda 不在循环中每次新建捕获不稳定对象的匿名函数（使用 rememberUpdatedState 或把 id 传入稳定回调）。
- 编译器报告：所有 Compose 模块启用 `reportsDestination`；CI 保存并对比，出现非预期 unstable 参数时失败或标注；第三方类型需要时加入 `stabilityConfigurationFiles`。
- 重组控制：高频值（播放进度、弹幕时钟、拖动位置）不进 composition：通过 `State` 传入并在 `Canvas` 的 draw/layout lambda 或 `graphicsLayer` block 中读取；`derivedStateOf` 只用于从高频输入推导低频结果；`snapshotFlow` 用于跨系统事件（搜索防抖、播放器事件）。
- 列表：`LazyColumn`/`LazyVerticalGrid` 必填稳定 key 与 contentType；避免嵌套可滚动容器；header/footer 用 item(span) 或 contentType 区分；固定 header 高度，防止内容加载后抖动。
- 副作用：`LaunchedEffect(key)` 粒度最小；不在 composition 中启动网络/读数据库；`remember` 不用于昂贵计算的简单替换（用 `derivedStateOf` 或 ViewModel）；避免 `Modifier.composed`；不滥用 `SubcomposeLayout`。
- 屏幕隔离：视频页把“播放器控制层”“弹幕层”“内容分页页签 + 当前页”“简介/评论/推荐页内容”拆为独立 composable，分别读取各自状态；播放器位置变化只触发控制层或弹幕层，不触发当前页内容，页签拖动不触发播放器重组。
- 内容分页：页签/指示条动画只读取 pager 偏移；当前页消费不可变状态与稳定 lambda；非稳定页不组合可聚焦/语义节点（T27 迁移后落地）。

### 6.3 播放器与媒体

- 进入详情即预取 playurl + 生成 MPD；用户点播放或自动播放时直接 `prepare`；首帧后淡入播放器表面覆盖封面占位（避免闪白）。
- CDN 探测预算（VID-15）：先用 API 返回的首选 `baseUrl` 起播，不用探测结果阻塞首帧；起播后在后台并行探测最多 2 个备份候选，总截止 800ms；每个探测只对完整签名 URL 发 `Range: bytes=0-0`（或 HEAD）并主动中止，不下载整段；蜂窝网络跳过主动探测，仅在播放错误时按 API 候选顺序切换；探测失败或超时按候选顺序切换，全部失败恢复 API 原顺序；结果按 (host, network) TTL 10min（不存 URL/IP/SSID）。
- Media3 配置起点：`DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 45_000, 1_500, 2_500)`（min 15s / max 45s / 起播 1.5s / 卡顿回缓 2.5s，作为起点在真机调优并记录）；`DefaultTrackSelector` 限 `setMaxVideoSize`、`setMaxVideoBitrate`、`setMaxVideoFrameRate`、`setMaxAudioChannelCount(2)`；`DefaultRenderersFactory.setEnableDecoderFallback(true)`；`SimpleCache` 256MB LRU；CDN 使用独立 OkHttp（HTTP/2、连接池、超时）。
- 编解码：硬解优先，失败回退；`AV1/HEVC` 仅在设备硬解支持且用户偏好允许时优先；不引 FFmpeg 扩展。媒体错误按错误码映射；解码失败自动切换 AVC/下一档。
- 缓存与预加载：SimpleCache 用于回看/seek（LRU）；不做整集预下载；1.0 不使用 `DefaultPreloadManager` 全量预载；仅可在 Wi-Fi 下评估首段预载（带开关与宏基准证据），默认关闭。
- 释放：离开详情页、进入后台（非后台音频模式）暂停/释放；`Player.Listener` 与 `release()` 在唯一宿主；避免持有 Activity/View 引用。

### 6.4 弹幕

细节见 docs/danmaku-engine.md。关键工程约束：

- 引擎为纯 Kotlin，可在 JVM 单测；帧计算 O(active)；轨道分配 O(lanes)；无逐帧对象分配。
- Compose 层每帧只做 `withFrameNanos` 取时钟 → `DanmakuSession.frameAt(nowMs, viewport, config)` → 绘制；绘制读 `State`，不触发 composition。
- TextLayoutResult 以 `(content, fontSizePx, shadowEnabled)` 缓存；LRU 1500；颜色不进测量缓存键，在绘制参数传入；若当前 Compose 版本的 `drawText` 不支持颜色重载，则把颜色并入键并降低缓存上限。
- 不可见/暂停时不驱动帧循环；暂停时由低频轮询（120ms）刷新位置，保证 seek 在 120ms 内触发跳变重置；退出页面释放会话与缓存。
- 发送不参与绘制帧：发送 UI、草稿、网络请求与 pending 管理都不在 `frameAt`/draw 循环内；pending 弹幕在新帧开始前由会话插入，绘制循环不等待网络；刷新去重与 TTL 回收在帧外完成。

### 6.5 网络、存储与图片

- ApiClient 复用连接；首屏并行 nav（仅首次或缓存过期）与 feed；播放器/图片共用 CdnClient 连接池（无 Cookie）。
- playurl 短时缓存：内存仅保留最多 2 分钟（PGC 同样），签名 URL 有效期约 120 分钟，过期/播放错误时重取而非常驻；不缓存请求原始响应。
- 时间轴缓存：`timeline_marks` Room 表 24h TTL，先读缓存再刷新；离线回退旧缓存；清理设置可删除；本地密度标记只存本机、不上传。
- 空降隐私：默认节点留空，仅用户手动配置自定义节点后才请求，开关开启但节点为空时不发请求；请求只含路径中的 `sha256(bvid)` 前 4 位 hex，Header 白名单仅 `User-Agent: Bilume/<version>` 与 `Accept`（不含设备/系统标识），不带 Cookie、Referer、完整 bvid、播放地址或设备信息；节点可配置、可关闭；失败不影响播放。
- JSON 解析在 `Dispatchers.Default`；大响应（feed 50 条、评论 20 条）不缓存原始字符串，只缓存映射后的模型/快照。
- Room 只在 IO 写入；历史/收藏批量同步用事务；UI 读 Flow。
- Coil 显式 size；封面尺寸桶；无 crossfade；磁盘 96MB、内存 24MB；预取下一页前 8 张；不在滚动中解码原图。
- 日志：release 无调试日志；dev 构建日志分级，播放器统计只在调试浮层展示。

### 6.6 启动基线

- `:baseline-profile` 覆盖：冷启动到首页可交互、切换首页/动态 tab、滚动 feed、打开视频详情、播放/暂停、打开评论、搜索。
- `StartupProfile` 覆盖 Application/Activity 首帧路径；AGP 9.5 的 startup profile 配置与 profileinstaller 1.4.1 对齐。
- 基线配置随 release 打包；CI 在模拟器验证生成，真机验证收益（不把模拟器收益当真实结果）。
- 当前实现状态（2026-12-22）：`:app` 已应用 `androidx.baselineprofile` 插件，`baselineProfile { dexLayoutOptimization = true; saveInSrc = true }`，并依赖 `:baseline-profile`；`:baseline-profile` 使用 `bilume.android.test` 与 `useConnectedDevices = true`，`BaselineProfileGenerator` 设 `includeInStartupProfile = true`。已用 `./gradlew :app:generateReleaseBaselineProfile --no-build-cache` 在 AVD CampusRun_API36（API 36、x86_64、1080x2400 420dpi、zh-CN）生成 `app/src/release/generated/baselineProfiles/baseline-prof.txt` 与 `startup-prof.txt`（各 26,521 / 26,520 行，约 2.6 MiB），并重新执行 `:app:assembleRelease` 与 `checkReleaseApkSize` 通过。`:benchmarks` 编译通过，但未运行 macrobenchmark，收益未测量。

## 7. 构建与工具链

| 项 | 版本/配置 | 备注 |
|---|---|---|
| JDK / Gradle / AGP | JDK 17 / Gradle 9.6.0 / AGP 9.5.3 | 以实际兼容矩阵校验 |
| Kotlin / KSP | Kotlin 2.5.0 / KSP 2.3.16 | Compose 编译器插件随 Kotlin |
| SDK | compileSdk 37.1、targetSdk 37、minSdk 26、buildTools 37.0.0 | compileSdk 以 Compose 1.13.1 要求为准；实际构建已验证 |
| Compose | BOM 2026.12.00（UI 1.13.1）+ Material3 1.5.0 | M3 显式锁定 1.5.0 |
| 自适应/导航 | material3-adaptive 1.3.0、navigation3 1.2.2、lifecycle 2.11.0（含 `lifecycle-viewmodel-navigation3`）、savedstate 1.4.0 | adaptive-navigation3 场景策略；NavDisplay entryDecorators 使用 lifecycle-viewmodel-navigation3 |
| DI / 存储 | 手工 DI（`AppContainer`，ADR-006）、Room 2.8.5、DataStore 1.3.0 | KSP 用于 Room；feature 约定插件仍应用 Hilt 插件但代码不使用 Hilt 注解 |
| 网络 / 序列化 | Ktor 3.6.3（core/okhttp/content-negotiation/serialization-json）、kotlinx.serialization 1.13.0 | CDN/图片用 OkHttp |
| 图片 | Coil 3.7.0（compose、network-okhttp） | 不引 gif/video 扩展 |
| 媒体 | Media3 1.11.1（exoplayer、exoplayer-dash、datasource-okhttp、ui-compose、ui-compose-material3、session） | 版本固定，升级需宏基准 |
| 性能 | baselineprofile 1.5.0、macrobenchmark 1.5.0、profileinstaller 1.4.1 | 已生成 Baseline/Startup Profile（AVD CampusRun_API36）；macrobenchmark 未运行 |
| WebView（条件） | androidx.webkit（仅当 T04 门禁未通过、启用 AUTH-09 条件回退时引入；版本由 T01 核实，不预填） | 仅用于 feature:login 的 GeetestHost 回退；Apache-2.0 |
| 测试 | Roborazzi 1.56.0、kotlin.test/JUnit、Turbine、MockWebServer（仅测试） | 不增加运行时依赖 |

约定插件（`build-logic:convention`）：

- `bilume.jvm.library`：纯 Kotlin/JVM，强制无 Android 依赖（classpath 检查 + 架构测试）。
- `bilume.android.library`：Android 库，Compose 可选，统一 compile/target/min、Kotlin 选项、Lint、显式 API 检查。
- `bilume.android.feature`：在 library 基础上加 Compose、Hilt（插件与依赖，当前代码未使用注解）、Navigation 依赖与资源命名空间。
- `bilume.android.application`：app 模块，签名、BuildConfig、release 优化。
- `bilume.android.test`：测试模块。

构建类型与发布：

- `dev`：可调试、applicationId 为 `app.bilume.dev`；调试面板、日志、测试环境网络开关；无混淆；不发布。
- `release`：applicationId 为 `app.bilume`，`isMinifyEnabled = true`、`isShrinkResources = true`、R8 full mode、`profileinstaller`、资源语言裁剪（保留中/英）；禁止 debuggable；不发布调试内容。
- `benchmark`：基于 release、applicationId 为 `app.bilume.benchmark`、profileable、非 debuggable、使用调试签名；供 Macrobenchmark 使用，不发布。
- AAB 发布，按 ABI 拆分；release APK 门禁 ≤15MB（目标 12MB）；`allowBackup=false` 或备份规则排除会话与缓存。
- 签名密钥不入库；CI 用环境变量；本地构建不要求 release 签名。

依赖策略：

- 白名单优先：AndroidX、Kotlin、Google、Square（OkHttp/Wire 仅在必要时）；包名与 namespace 统一 `app.bilume`；每新增一个运行时依赖记录：用途、许可、APK 增量、替代方案、是否 KMP 可用。
- Android 1.0 主包不引入：FFmpeg/mpv 原生库（体积/DASH/API 理由见 ADR-001）、material-icons-extended、分析/广告 SDK、图片加载库并存、JSON 库并存；桌面阶段按 ADR-001 评估。
- 许可：项目代码按 GPL-NC 发布（ADR-005）；Apache/MIT/BSD/ISC 与 GPL 系依赖均登记，GPL/AGPL 保留原许可、版权与源码获取义务并输出清单；第三方许可自动生成清单展示在设置页关于页，含项目许可与第三方声明；不整段复制归档文档（CC-BY-NC）；GPL-NC 与 GPL/AGPL 组合冲突由 SEC-06 在 T18/T21 记录处理；CI 许可扫描（SEC-06）在 T18/T21 阻断未知许可。

## 8. 安全与隐私

- 密钥：Android Keystore 生成不可导出 AES-256 密钥；AES/GCM/NoPadding；IV 每次随机；密文与 IV 仅存应用私有 DataStore；`allowBackup=false`。
- 会话：Cookie 仅由 ApiClient 的 BiliCookieJar 管理并只向 `*.bilibili.com` 发送；CdnClient 不装 CookieJar；重定向时 OkHttp 不跨域带 Cookie（Cookie 按域匹配）；WebView 与原生 Cookie 不互通；若启用 AUTH-09 回退，极验容器不加载 B 站域。
- 输入与输出（SEC-04）：1.0 默认不含 WebView；仅当 T04 门禁未通过、启用 AUTH-09 条件回退时，`feature:login` 的隔离 GeetestHost 是唯一 WebView：只加载极验官方资源（白名单域 `*.geetest.com` 官方子域）与本地 asset 壳（WebViewAssetLoader，不走 `file://`）；禁止 file/content 访问、禁止混合内容、关闭调试、禁用多窗口与无关权限；JS bridge 只回传 `validate`/`seccode`（窄接口、输入校验、单次回调）；退出/成功/失败后清理 Cookie、WebStorage、表单与缓存并销毁 WebView；系统 WebView 不可用时禁用密码/短信并提示。其他页面与所有远端内容不使用 WebView：远端文本按纯文本渲染，举报/协议/隐私页用 Custom Tabs 或系统浏览器，不注入 JS，不把 Cookie 交给外部页面；外链仅 http/https；跳转前解析 BV/av；Room 参数化查询。
- 登录敏感数据：密码明文、RSA 输入/密文、`hash`、`validate`/`seccode`、`captcha_key`、短信验证码只在内存中短暂存在，不写日志/不持久化/不进 Crash 上报；登录成功或退出立即清理。
- 空降与 CDN：默认节点留空，不内置任何第三方 SponsorBlock 节点，仅用户手动配置自定义节点后请求；节点只接收路径中的 `sha256(bvid)` 前 4 位 hex；固定 Header 仅 `User-Agent: Bilume/<version>` 与 `Accept`，不带 Cookie、Referer、完整 bvid、播放地址、设备或系统信息；节点可配置、可关闭，开关开启但节点为空时不发请求；本地密度标记不上传；CDN 探测只请求 playurl 返回的签名 URL，不存 URL/IP/SSID。
- 许可与依赖（SEC-06）：Apache-2.0/MIT/BSD/ISC 与 GPL/LGPL/AGPL 均登记；未知许可失败；GPL/AGPL 依赖保留声明并输出清单，不自动失败；GPL-NC 与 GPL/AGPL 组合的冲突由 SEC-06 在 T18/T21 记录与处理；CI 扫描依赖许可与参考实现复制，关于页展示 GPL-NC 与第三方清单。
- 导出组件：仅 launcher Activity；如加 PiP 不需要新组件；MediaSessionService（后台音频，1.0 SHOULD）设置 `exported=false` 且受权限保护；不使用 FileProvider（无文件分享）。
- 权限：INTERNET、ACCESS_NETWORK_STATE；`POST_NOTIFICATIONS` 与 `FOREGROUND_SERVICE_MEDIA_PLAYBACK` 仅在启用后台播放时声明/请求；其余无。
- 日志：禁止记录 Cookie、csrf、播放地址签名与完整 URL 查询串、密码/RSA 密文、极验 validate/seccode、验证码、`captcha_key`；release 关闭调试日志；崩溃栈不自动上传。
- 隐私：无分析、无广告 ID、无设备指纹；设置页隐私说明列出本地存储与网络目标（含极验域名、默认留空的自定义空降节点、CDN 域）。

## 9. 测试策略

| 层 | 范围 | 工具 | 门禁 |
|---|---|---|---|
| 纯 JVM 单测 | WBI 签名/表、Cookie 域匹配、DTO fixture（脱敏录制）、CursorPager 状态机、AuthRepository/Geetest 状态机（假 captcha 服务：密码/短信/风控/降级）、评论富文本解析、链接清洗、Bilibili 图片 URL、MPD 生成 golden、CdnCandidateSelector 排序/探测缓存/失败切换、TimelineMark 解析/合并/去重/缓存/密度兜底、PGC 权限与错误映射、私信分页/发送去重、DAN-07 发送状态机与去重、protobuf 解码、弹幕调度不变量、播放键位映射（PlaybackKeyPolicy）、倍速量化/格式化与偏好-sanitize、错误映射 | kotlin.test/JUnit、Turbine | 每次提交 |
| 网络集成 | MockWebServer 模拟登录（密码/短信/风控/错误码）/feed/playurl/PGC/私信 fixtures/评论/SponsorBlock 节点/错误码/超时/重试 | Ktor MockEngine 或 MockWebServer（仅测试） | 每次提交 |
| Compose UI | 登录状态页（扫码/密码/短信/极验取消；WebView 不可用仅在 AUTH-09 回退启用时）、feed 状态矩阵、视频页内容分页（一次一页、隐藏页不可聚焦、键盘 ←/→/Home/End 仅标签焦点生效、播放器区不切页、页签状态恢复；T27 迁移后落地）、评论展开、设置开关（空降/CDN）、番剧页与选集、私信列表/会话、自适应（390/600/840/1280/1680dp） | Compose UI Test + Robolectric/Roborazzi | 每次提交 + 截图审核 |
| 截图回归 | 浅/深、动态色关闭（品牌色）、加载/空/错、200% 字体、平板双栏、视频页、番剧页/剧集徽标、私信列表/会话、登录三方式、设置页 | Roborazzi 1.56.0 | 变化需人工确认 |
| 设备仪器 | 真机播放入口（真实网络冒烟，人工/夜间）、真机扫码/密码/短信与极验（原生；回退容器仅在 AUTH-09 启用时）、CDN 探测抓包、空降标记与章节 sheet（默认节点留空不发请求）、PiP、后台音频、旋转/分屏/折叠、danmaku 绘制与发送 | Android Instrumentation + 真机 | 每日/发布前 |
| 性能 | 启动、feed 滚动、视频起播、弹幕、内存、APK 体积 | Macrobenchmark、Perfetto、基准脚本、CI size 报告 | 每晚/发布前，回退 >10% 阻断 |
| 无障碍 | TalkBack 脚本、200% 字体、Reduce Motion、键盘全流程、视频页 tab/panel 语义与隐藏页焦点、对比度扫描 | 手工脚本 + Accessibility Scanner | 发布前 |
| 发布 | R8 release 冒烟、权限与 manifest 检查、许可清单、迁移测试 | 脚本 + 手工 | 每次发布 |

- 测试数据：录制响应必须脱敏（去掉 cookie、uid、真实 token、播放 URL 的签名参数），放入 `src/test/resources/fixtures`；不得提交抓包原文件。
- 模拟器只用于 UI/逻辑；性能结论以真机（Pixel 8、Pixel Tablet + 一台中端机）为准。
- 2026-12-22 全量验证：`./gradlew test :app:testDevUnitTest :app:assembleDev :app:assembleRelease :app:lintDev :baseline-profile:assemble :benchmarks:assemble architectureCheck checkReleaseApkSize --no-build-cache` 通过（3m43s，1856 tasks）；92 suites / 780 次执行，0 失败 0 错误 0 跳过（`:app` dev 与 debug 各 18 项重复，唯一约 762）；Lint 0 errors / 14 warnings。本轮设备侧在 AVD CampusRun_API36（1080x2400、420dpi、zh-CN）验证深色首页（搜索胶囊/无边框列表/继续观看）、我的游客态（账号卡 + 服务 2×2）、设置（分组图标 + 56dp 行）、动态游客空态、视频详情（DASH 播放/统计/UP/操作条/控件/SpeedSheet）；此前 800dp/1100dp 宽屏与 200% 字体首页、Reduce Motion 首页/我的无崩溃；真机硬件键盘、真实账号、写操作、T26 与完整宽屏/全页无障碍矩阵未验证。
- 线上无遥测；用户反馈通过 GitHub Issues（附版本与日志，不自动上传）。

## 10. 交付 DAG 与票据

```mermaid
flowchart LR
  T01[T01 构建骨架] --> T02[T02 model/common]
  T01 --> T03[T03 designsystem]
  T02 --> T04[T04 network]
  T04 --> T05[T05 auth/datastore]
  T04 --> T06[T06 data: feed/video/comment]
  T01 --> T07[T07 app shell/nav]
  T06 --> T08[T08 feature home]
  T05 --> T09[T09 feature login]
  T02 --> T10[T10 player API + Media3]
  T10 --> T11[T11 feature video + player]
  T06 --> T11
  T02 --> T12[T12 danmaku engine]
  T11 --> T13[T13 danmaku UI 集成]
  T12 --> T13
  T06 --> T14[T14 comments + actions]
  T11 --> T14
  T06 --> T15[T15 dynamic]
  T06 --> T16[T16 search]
  T06 --> T17[T17 profile/library/settings]
  T06 --> T22[T22 feature:bangumi]
  T07 --> T22
  T10 --> T22
  T11 --> T22
  T05 --> T23[T23 feature:messages]
  T06 --> T23
  T07 --> T23
  T04 --> T26[T26 契约冻结: PGC/私信/弹幕发送]
  T05 --> T26
  T26 --> T13
  T26 --> T22
  T26 --> T23
  T05 --> T24
  T10 --> T24[T24 CDN 优选/播放器调优]
  T11 --> T24
  T05 --> T25
  T11 --> T25[T25 时间轴标记/空降]
  T12 --> T25
  T24 --> T17
  T25 --> T17
  T04 --> T18[T18 安全与隐私收尾]
  T05 --> T18
  T07 --> T18
  T09 --> T18
  T08 --> T19[T19 adaptive/keyboard]
  T11 --> T19
  T11 --> T27
  T14 --> T19
  T15 --> T19
  T16 --> T19
  T17 --> T19
  T22 --> T19
  T23 --> T19
  T25 --> T19
  T19 --> T27
  T19 --> T20[T20 perf/baseline]
  T13 --> T20
  T24 --> T20
  T25 --> T20
  T18 --> T21[T21 QA/release]
  T20 --> T21
  T27[T27 视频页 v3 分页迁移] --> T21
```

| 票据 | 交付物 | 依赖 | 验收（可观察） | 覆盖需求 |
|---|---|---|---|---|
| T01 | 版本目录、约定插件、模块骨架、CI（build/lint/test/size 占位） | — | `assembleDev`、`lint`、单测通过；空模块依赖规则检查通过；验证 material3-adaptive 1.3.0 `currentWindowAdaptiveInfo()` 与 `supportLargeAndXLargeWidth` 参数 | 平台约束、TAB-01 |
| T02 | core:model/common：领域模型、AppError、CursorPager、格式化 | T01 | Pager 状态机单测覆盖 10 类边界；无 Android 导入 | 数据契约 |
| T03 | core:designsystem：BilumeWidthClass、主题（动态/品牌/对比度三档）、字体/形状/动效、基础组件、图标集、Roborazzi 骨架 | T01 | 主题切换测试；浅/深/品牌截图；对比度三档测试；组件用 M3 API 无自定义色 | DESIGN.md、SET-01 |
| T04 | core:network：双客户端、WbiSigner、BiliApi（nav/登录/密码/短信/风控/feed）、CookieJar、错误、fixtures；原生极验/登录可行性验证（无 WebView 门禁）；PGC/私信/发送只保留接口与候选，DTO/fixtures 待 T26 冻结后补 | T02 | 签名向量测试；fixture 解析；MockWebServer 登录/风控错误矩阵；原生极验/登录真机通过无 WebView 门禁；仅当证明不可行才记录证据并启用 AUTH-09 回退；不实现未冻结 DTO | AUTH-01、AUTH-02、AUTH-03、AUTH-04、AUTH-05、AUTH-07、AUTH-08、AUTH-10、HOME-01、SEC-01..02 |
| T05 | 加密 SessionStore、设置 DataStore（含 SET-08 行为键默认值与持久化）、AuthRepository（QR/密码/短信/风控/刷新/失效） | T04 | 加密往返/密钥失效测试；登录状态机；风控单次验证与回落；登出清理；SET-08 键默认值与持久化 | AUTH-01、AUTH-02、AUTH-03、AUTH-04、AUTH-07、AUTH-08、AUTH-09（条件回退启用时）、AUTH-10、SET-01、SET-06、SET-08（键） |
| T06 | core:data：Feed/Video/Playback/Comment/Danmaku 仓库、快照、图片 URL | T04 | 快照 stale-while-revalidate；分页去重/取消；URL 构建测试 | HOME-02..04、VID-01、CMT-05、PERF-02、PERF-10 |
| T07 | app 壳：手工 DI（`AppContainer`）、Nav3、AppScaffold（ShortNavigationBar/NavigationRail/NavigationBar）、主题与启动入口 | T01、T03 | 五档导航外壳可用；旋转保持状态；断点切换不重建返回栈；首帧壳 <500ms 初测 | TAB-01、PERF-01 |
| T08 | feature:home：推荐/热门、卡片、骨架、继续观看、下拉刷新 | T03、T06、T07 | 状态矩阵 UI 测试；截图；滚动无跳动 | HOME-01..08、PERF-03 |
| T09 | feature:login：扫码、密码、短信；默认原生极验，GeetestHost 隔离容器仅在 T04 门禁未通过时实现 | T05、T07、T04 门禁结论 | 状态机 UI 测试；真机扫码；密码/短信任一真机冒烟；T04 门禁通过时确认 1.0 无 WebView 且未引入 `androidx.webkit`；仅回退启用时验证 WebView 不可用降级、退出销毁无残留；返回原页面 | AUTH-01、AUTH-05、AUTH-07、AUTH-08、AUTH-09（条件）、AUTH-10 |
| T10 | core:player + player-media3：接口、MPD 生成、Media3、缓存、字幕模型 | T02、T04 | MPD golden；真机 1080P 硬解播放；错误映射 | VID-03、VID-05、VID-09、PERF-04 |
| T11 | feature:video：详情、播放控制、手势、字幕、画质切换、分P、PiP | T10、T06、T07 | 真机核心流程；状态机测试；旋转不丢进度 | VID-01..13（VID-14 COULD，1.0 不做）、PERF-04/06 |
| T12 | core:danmaku：解码、过滤、时间轴、轨道、配置 | T02 | 解码 fixture；调度不变量测试；300 条基准 | DAN-01..06 |
| T13 | core:danmaku-ui + feature:video 集成：覆盖层、设置 sheet、发送弹幕（DAN-07 MUST；发送契约由 T26 冻结） | T11、T12、T26 | 独立绘制验证；设置即时生效；发送状态机与去重单测；真机发送；性能预算 | DAN-01..06、DAN-07、PERF-05（DAN-08/09 COULD，1.0 不做） |
| T14 | 评论：主/子回复、富文本、发送、点赞；视频动作组 | T06、T11 | 评论 UI 测试；乐观更新回滚；草稿保留 | CMT-01..06、VID-* 操作 |
| T15 | feature:dynamic + 仓库映射 + 点赞/转发（DYN-05） | T06、T07 | 各类型动态截图；未知类型占位；分页；点赞/转发乐观更新与回滚 | DYN-01、DYN-02、DYN-03、DYN-04、DYN-05 |
| T16 | feature:search + 仓库/历史 | T06、T07 | 搜索流 UI 测试；高亮清洗；历史 | SRCH-01..04 |
| T17 | profile/library/settings：历史、收藏、稍后再看、用户空间、设置（含 SET-08 空降/CDN 设置页） | T05、T06、T07、T24、T25 | 单一数据源同步测试；存储清理；设置生效；空降/CDN 开关与缓存清除 | LIB-01..06、USR-01..02、SET-01..06、SET-08 |
| T18 | 安全与隐私收尾：Keystore、allowBackup=false、exported、外链清洗、SEC-04 审计（仅在 AUTH-09 回退启用时审计 GeetestHost）、依赖许可扫描（SEC-06） | T04、T05、T07、T09 | 加密与键失效测试；manifest/exported；外链清洗；WebView 白名单/bridge/销毁检查（仅启用回退时）；许可扫描未知许可用例、GPL/AGPL 清单与 GPL-NC 冲突记录；CI 门禁 | SEC-01..06、AUTH-09（条件）、许可证清单 |
| T19 | 自适应与键盘：list-detail、video 双栏、快捷键、焦点；视频页 v3 内容分页迁移见 T27 | T08、T11、T14、T15、T16、T17、T22、T23、T25 | 平板/折叠屏/键盘脚本；TAB 验收 | TAB-01..05、A11Y-05 |
| T20 | 性能基线：Baseline/Startup Profile、宏基准、稳定性配置、预取、CI 门禁 | T13、T19、T24、T25 | PERF-01..10 达标；CDN 探测不推迟起播；宏基准无回退 | PERF-01..10 |
| T21 | QA/发布：错误矩阵、R8、无障碍、许可、真机矩阵、迁移 | T18、T20 | 发布清单全绿；SEC-06 无未知许可，GPL/AGPL 声明与 GPL-NC 冲突记录齐备；无 P0/P1 | 全量 |
| T22 | feature:bangumi：番剧页、详情/选集（游客无分组权限时降级主剧集）、PGC 播放与权限、追番/历史；契约由 T26 冻结 | T06、T07、T10、T11、T26 | 消费 T26 冻结契约；游客降级主剧集；状态矩阵；权限分类文案；徽标截图；追番回滚；真机 1080P | PGC-01、PGC-02、PGC-03、PGC-04 |
| T23 | feature:messages：会话列表、会话详情、文本发送、未读 Badge；契约由 T26 冻结 | T05、T06、T07、T26 | 只消费冻结契约；分页去重；发送状态与重试；未读 Badge 仅“消息”导航项与会话列表；无后台轮询 | MSG-01、MSG-02、MSG-03、MSG-04 |
| T24 | CDN 优选与播放器调优：CdnCandidateSelector、探测预算、失败切换、缓存、Media3 参数起点、读取 CDN 总开关 | T05、T10、T11 | 抓包确认只请求签名 URL；蜂窝不探测；≤2 并发/800ms 截止且不推迟首帧；失败切换；真机起播/弱网 | VID-15、PERF-04 |
| T25 | 时间轴标记/空降助手：TimelineMark、SponsorBlock 兼容节点（默认留空，用户手动配置自定义节点）、view_points、本地密度、缓存、自动跳过 opt-in、读取 SET-08 行为键 | T05、T11、T12 | 解析/合并/缓存单测；默认节点留空且开关开启时不发请求，标记仍由 view_points/本地密度提供；节点失败不影响播放；默认不跳转；分类开关仅影响该分类；固定 Header 白名单抓包；离线回退 | VID-16、SET-08 |
| T26 | 契约冻结（先于实现）：PGC 首页/时间表、season/section/playurl；私信会话/历史/发送/未读；弹幕发送端点/参数/风控。真机抓包，脱敏记录，冻结 DTO/fixtures | T04、T05 | 每域有抓包记录与冻结 DTO/fixtures；游客与登录态分别验证 PGC；确认私信鉴权与游标、发送鉴权字段、弹幕发送参数/字数/冷却；未确认域不进入实现 | PGC-01..03、MSG-01..02、DAN-07（契约门禁） |
| T27 | 视频页 v3 迁移：`SecondaryTabRow` + `HorizontalPager` 内容分页（简介/评论/推荐）；手机固定播放器；宽屏左舞台 + 右面板与底部传输控制条；手势隔离、语义与状态保持；4 张原型截图对照 | T03、T07、T11、T19 | 390/600/840/1280/1680dp 截图与 `docs/design-preview.html` 一致；Compose UI 测试：一次一页、播放器区不切页、←/→/Home/End 仅标签焦点生效、隐藏页不可聚焦、旋转/折叠保留页签与滚动位置；TalkBack 脚本；Reduce Motion 150ms fade | VID-01、VID-17、VID-18、TAB-02、A11Y-02、A11Y-04、A11Y-05 |

并行宽度：T02/T03、T04/T07、T05/T06、T08/T09/T10 可并行；T26 在 T04/T05 后可并行启动；T11/T12 完成后可并行 T13/T14/T22/T23/T24/T25（T13/T22/T23 等 T26 契约冻结）；T17 等 T24/T25 后与 T15/T16 并行；T18 在 T04/T05/T07/T09 后收尾；T11 是关键路径枢纽；T19 汇合 T17/T22/T23/T25 后进入 T20；T24/T25 并行进入 T20；T27 依赖 T11 与 T19，在 T21 前完成。

## 11. 追踪矩阵（需求 → 实现 → 测试）

| 需求组 | 主要实现位置 | 关键测试/证据 |
|---|---|---|
| AUTH-01、AUTH-02、AUTH-03、AUTH-04、AUTH-05、AUTH-07、AUTH-08、AUTH-09（条件）、AUTH-10、AUTH-11（AUTH-06 COULD，1.0 不做） | core:network、core:auth、feature:login、feature:profile | WbiSignerTest、AuthRepositoryTest（MockWebServer + 假 captcha 服务）、T04 原生极验无 WebView 门禁证据、GeetestHostTest（仅 AUTH-09 回退启用时：白名单/bridge/销毁）、LoginScreenTest、ProfileViewModelTest、模拟器游客态检查、真机扫码/密码/短信冒烟 |
| HOME-01..09 | core:data FeedRepository/CursorPager、feature:home、core:ui VideoCard | PagerTest、HomeViewModelTest、HomeScreenshot、模拟器首页顶栏/搜索胶囊/无边框列表检查、Macrobenchmark feed |
| DYN-01..04 | core:data DynamicRepository、feature:dynamic、core:ui DynamicCard | 类型映射 fixtures、DynamicScreenshot |
| DYN-05 | core:data ActionRepository、feature:dynamic | DynamicActionTest（乐观更新/回滚/防重复提交）、MockWebServer 失败用例 |
| PGC-01、PGC-02、PGC-03、PGC-04 | feature:bangumi（T22）、core:data PgcRepository、core:network、core:player | PgcRepositoryTest、PgcViewModelTest、PGC fixture、番剧截图、真机 1080P |
| MSG-01、MSG-02、MSG-03、MSG-04 | feature:messages（T23）、core:data MessageRepository、core:network | MessageRepositoryTest、MessageViewModelTest、未读 Badge 截图、MockWebServer 限流/错误 |
| VID-01..13、VID-17（VID-14 COULD，1.0 不做，不阻塞） | feature:video、core:player、core:player-media3、feature:video SpeedSheet/PlaybackKeyPolicy | PlayerStateMachineTest、DashManifestBuilderTest、PlaybackKeyPolicyTest、VideoModelsTest、VideoViewModelTest、Media3 真机测试、PlayerPerfTrace、模拟器视频详情/操作条/播放器控件检查（当前为旧纵向布局） |
| VID-15 | core:player CdnCandidateSelector、core:player-media3、PlaybackRepository（T24） | CdnCandidateSelectorTest（排序/探测预算/缓存/失败切换）、抓包验证只请求签名 URL、真机弱网 |
| VID-16 | core:player TimelineMark、core:data TimelineMarkRepository、feature:video、feature:settings（T25） | TimelineMarkTest（解析/合并/去重/密度）、默认节点留空时不发请求、缓存 TTL/离线回退、节点失败不阻断播放、自动跳过 opt-in 真机 |
| VID-18（v3 设计目标，Android 迁移由 T27 完成） | feature:video 内容分页（待迁移）、docs/design-preview.html、docs/screenshots/ | 原型验证 390×844/1280×800/1680×1000/430px、0 console 错误；迁移后 Compose UI 测试（一次一页、播放器区不切页、隐藏页不可聚焦、键盘 ←/→/Home/End 仅标签焦点生效、状态保持）与多宽度截图 |
| DAN-01..06（DAN-08/09 COULD，1.0 不做，不阻塞） | core:danmaku、core:danmaku-ui | DanmakuDecoderTest、DanmakuSchedulerTest、DanmakuBenchmark、DanmakuScreenshot |
| DAN-07 | core:data DanmakuSendRepository、core:network、core:danmaku-ui、feature:video | DanmakuSendStateMachineTest（防重复提交/失败保留草稿/pending TTL/刷新去重）、MockWebServer、真机发送 |
| CMT-01..06 | core:data CommentRepository、feature:video comments、core:ui RichText | CommentParserTest、CommentViewModelTest、ReplySheetTest |
| SRCH-01..04 | core:data SearchRepository、feature:search | SearchViewModelTest、SearchScreenshot |
| USR-01..02 | core:data UserRepository、feature:profile | UserSpaceViewModelTest |
| LIB-01..06 | core:data LibraryRepository、core:database、feature:profile | Room 迁移测试、LibrarySyncTest、ProgressReporterTest |
| SET-01..06 | core:datastore、feature:settings | SettingsViewModelTest、SettingsSectionTest、截图（主题/对比度）、模拟器设置分组图标与 56dp 行检查 |
| SET-08 | core:datastore（T05 行为键）、feature:settings（T17 设置页）、T24/T25 消费、core:data TimelineMarkRepository | SettingsViewModelTest（空降/CDN 开关与清除缓存）、空降节点默认留空持久化与自定义节点配置、开关开启但节点为空时无请求、缓存清理生效；开关默认值与播放行为一致 |
| TAB-01..05 | core:navigation、core:ui、feature 布局、feature:video PlaybackKeyPolicy、视频页双栏（T27） | 多宽度 Roborazzi、设备脚本、键盘脚本、PlaybackKeyPolicyTest、视频页左舞台/右面板截图对照 |
| SEC-01..05 | core:datastore、core:network、manifest、core:ui | 加密往返测试、Cookie 域测试、manifest 检查、链接清洗测试、SEC-04 WebView 白名单/bridge/销毁检查（仅 AUTH-09 回退启用时） |
| SEC-06 | build-logic 许可检查、CI、feature:settings 关于页 | 依赖许可扫描（未知许可失败用例）、GPL/AGPL 依赖登记与清单用例、GPL-NC 冲突记录、关于页许可清单截图与发布门禁 |
| REL-01..05 | core:network 错误映射与超时、core:data 快照/缓存、core:database 迁移与自愈、core:player 重试/释放、core:common 协程边界 | MockWebServer 错误/超时/取消矩阵、Room 迁移与损坏自愈测试、PlayerStateMachineTest、20 视频切换泄漏测试、配置变化/进程重建恢复测试 |
| I18N-01 | 资源文件（`values/values-zh-rCN`）、core:common 日期/数字格式化 | 资源 lint（无硬编码文案）、日期/数字格式化单测、默认 zh-CN 截图 |
| OBS-01..02 | core:common 日志与脱敏、:app 调试浮层、feature:settings 关于页 | dev 日志/浮层冒烟、release 日志无 PII 检查、About 版本/许可/隐私截图与清单校验 |
| PERF-01..10 | 全模块 | Macrobenchmark、Perfetto、APK 体积 CI、Allocation 统计 |
| A11Y-01..06 | designsystem、core:ui、feature | 对比度扫描、TalkBack 脚本、200% 字体截图、键盘流程、视频页 tab/panel 语义与隐藏页焦点 |
| LINUX-01 | 纯模块边界、接口、依赖规则 | 架构测试（无 Android 导入）、JVM 单测 |

PRD 全部 MUST 组均在上表有映射；COULD 组（AUTH-06、VID-14、DAN-08/09、CMT-07、USR-03、SET-07、LINUX-01）标明 1.0 不做，不阻塞发布。

## 12. 风险、未决项与验证计划

| 项 | 状态 | 验证/缓解 |
|---|---|---|
| compileSdk 37.1 是否可用、AGP 9.5.3 对应 DSL | 未核实 | T01 第一次构建验证；不可用则 Compose 1.12 + M3 1.5.0 并记录 |
| KSP 2.3.16 与 Kotlin 2.5.0、Hilt 2.59、Room 2.8.5 兼容 | 构建验证通过（2026-12-22） | 保留版本记录；1.0 不使用 Hilt 注解 |
| Material3 1.5.0 emphasized style API 名称、对比度生成 API | 调研仅确认概念 | T03 编译校验；对比度 API 不可用时在 `core:designsystem` 按 WCAG 生成三档并测试，不得降级为单档 |
| material3-adaptive 1.3.0 `currentWindowAdaptiveInfo()` 与 `supportLargeAndXLargeWidth` 参数形态 | 以 1.3.0 为准，参数待验证 | T01 编译校验；`BilumeWidthClass` 在 `core:designsystem` 内显式 dp 判断 |
| Media3 1.11.1 对 B 站 MPD 的 SegmentBase/indexRange 解析 | 调研推断 | T10 真机样本（多清晰度/多 encoding/多设备）；失败回退 MergingMediaSource 并记录 |
| 弹幕 protobuf 字段全集与 segment_index 起始值 | 部分未核实 | T12 抓取多 cid 样本校验；解析器跳过未知字段；起始值做成常量并测试 |
| 2026-01-25 后 WBI 表/appkey/bili_ticket/接口字段变化 | 未核实 | T04 用真机样本冒烟；协议常量集中；错误码监控（本地日志）与快速修复路径 |
| 用户空间动态接口路径（PRD §8 的 space dynamic，BiliApi 契约暂未列出） | 未核实，无经核验路径 | T15 前用真机样本确认并补 BiliApi 契约；未知类型/错误时降级占位，不臆造路径 |
| 评论表情 InlineTextContent 渲染方案 | 依赖 Compose 1.13 API | T14 原型验证；不可行则回退分段富文本 |
| 平板/折叠屏/键盘设备覆盖 | 逻辑、单测与模拟器部分验证；真机硬件键盘/宽屏矩阵未验证 | T19 真机矩阵；Roborazzi 多宽度；发布前补齐 |
| 视频页 v3 设计目标与 Android 1.0 实现差距 | 设计 + HTML 原型已验证（390×844/1280×800/1680×1000/430px，0 console 错误）；Android 仍为旧纵向布局（单栏 `LazyColumn` 堆叠详情/评论预览/推荐；宽屏左播放器+信息、右评论预览+推荐） | T27 迁移：先手机 tabs/pager，再宽屏左舞台/右面板；以 `docs/design-preview.html` 与 4 张截图为验收基准；迁移前 VID-18 不判通过 |
| APK ≤15MB / 内存预算 | release unsigned APK 3,989,948 bytes（3.81 MB，预算内）；dev APK 24,957,136 bytes；内存未测 | 超标时优先移除 Ktor→OkHttp、审查依赖；真机内存待测 |
| Baseline Profile 与宏基准 | Baseline/Startup Profile 已由 AVD CampusRun_API36 生成（各 26,521 / 26,520 行）；macrobenchmark 未运行，收益未测 | 运行 `:benchmarks` macrobenchmark 验证启动/滚动收益；真机复测 |
| 真机与实网验证 | 模拟器已验证首页（搜索胶囊/无边框列表）、我的游客态（账号卡 + 服务 2×2）、设置（分组图标 + 56dp 行）、视频详情（统计/UP/操作条/控件）、800/1100dp 宽屏、200% 字体首页与 Reduce Motion 首页/我的；真实账号/扫码/写操作、T26、真机未验证 | 真机 DASH 硬解、AV1/HEVC/HDR、Surface、PiP、手势、焦点与键盘手感、字幕、音量、短链解析、macrobenchmark、TalkBack 全量朗读、200% 全页面与 2026-01-25 后真实接口待设备/实网验证 |
| 二维码编码库选择与体积 | 未定 | T09 评估 ZXing core 体积/许可；必要时自研薄编码器 |
| 密码/短信登录 2026 实际成功率与风控强度 | 调研证实接口仍被活跃实现采用，未线上实测 | T04 真机冒烟；错误分类；保留扫码默认入口；可关开关；不自动重放 |
| 原生极验可行性（T04 门禁）与条件回退 WebView 可用性/域名变化 | T04 待验证；仅证明原生方案不可行时才启用 AUTH-09 回退（回退依赖设备与外部资源） | T04 首先验证并实现无 WebView 原生方案，不可行才启用 AUTH-09；回退启用时 T09 真机矩阵与白名单测试，不可用时禁用密码/短信；T18 审计 SEC-04 |
| `androidx.webkit` 版本与 Compose/AGP 兼容性 | 仅在 AUTH-09 条件回退启用时引入，版本未定 | T04 门禁通过则不引入；启用时 T01 编译校验，仅 feature:login 使用，记录 APK 增量 |
| PGC 首页时间表接口与 season/section 字段变化 | 接口未核实 | T26 真机抓包冻结（T22 消费）；先做追番入口/可配置列表降级；不编造 DTO |
| 私信端点/鉴权/分页与发送契约 | 2026 未核实 | T26 真机抓包冻结 DTO；T23 只消费冻结契约；开关可关 |
| 弹幕发送端点/签名/风控与字数限制 | 2026 未核实 | T26 抓包冻结（T13 消费）；错误分类；失败保留草稿；可关开关 |
| SponsorBlock 节点可用性、数据质量与隐私 | 默认节点留空；社区节点波动；hash 前缀仅 k-匿名非强匿名 | T25 超时 2s/重试 1 次/不阻塞；默认节点为空时不发请求；缓存 24h 与离线回退；本地密度与官方 view_points 兜底；节点可配置可关；只发 hash 前缀无 Cookie |
| CDN 探测与播放争抢带宽或误判 | 社区经验风险 | T24 只用签名 URL；≤2 并发/800ms 截止；蜂窝跳过；Range 1 字节；失败恢复 API 顺序；结果缓存 10min |
| 许可与依赖变更 | 新增依赖可能引入未知许可或与 GPL-NC 冲突 | T01 覆盖版本记录；T18 许可扫描首跑；T21 发布前阻断（SEC-06）；未知许可失败；GPL/AGPL 依赖保留声明并输出清单；GPL-NC 与 GPL/AGPL 组合冲突由 SEC-06 在 T18/T21 记录处理 |
| 后续 Linux CMP 阶段 | 不在 1.0 | 迁移时：纯模块加 jvm target、Compose UI 迁 commonMain、Ktor OkHttp→CIO/OkHttp(JVM)；桌面媒体栈立项时按性能与 SEC-06 许可复核 mediamp/MPV 等 GPL 栈 |

## 13. 未决问题（需实现前确认）

1. T04 原生极验可行性门禁：T04 首先验证并实现无 WebView 的原生极验/登录；仅当证明无法在不使用 WebView 完成极验与登录时，才启用 AUTH-09 隔离 GeetestHost 条件回退。
2. T26 抓包冻结 PGC 首页/时间表、私信与弹幕发送接口契约：由 T26 统一真机抓包冻结，供 T22/T23/T13 消费；抓包前不出实现。
3. GPL-NC 与 GPL/AGPL 代码组合的许可冲突：GPL-NC 非 OSI 许可，附加限制不是标准 GPL/AGPL 合规附加条款；由 SEC-06 在 T18/T21 记录冲突并处理分发义务。
4. 桌面媒体栈不在 1.0：立项时按性能与 SEC-06 许可复核 mediamp/MPV 等 GPL 栈（GPL 不再预禁，待桌面阶段选型）。
5. T25 社区空降节点可用性与本地密度阈值校准：默认节点留空为硬约束，不内置第三方节点；用户手动配置后才请求；密度阈值与缓存效果需用真实弹幕样本验证。
6. 真机硬件键盘焦点/快捷键手感、跨视频记住倍速的真机持久化回归、以及 Baseline/Startup Profile 的 macrobenchmark 收益尚未验证。
7. 视频页 v3 迁移顺序与轨道宽度：T27 在 Android 落地时确认 Large 96dp / XL 240dp 轨道是否替换现有 `WideNavigationRail` 展开外壳，或仅视频页采用；未确认前其他页面保持现有导航外壳，视频页以旧布局验收。
