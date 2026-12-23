# Bilume — Design System

方向：Pure Material 3 Expressive，内容优先，安静的表面，准确的动效。

对齐依据（2026-12 拉取）：

- **Android-MD3-Knowledge**（`C:\Repos\Android-MD3-Knowledge`，lwhhz/Android-MD3-Knowledge，commit `747ebb5`）：`AI-INSTRUCTIONS.md`、`00-Metadata/version-tracking.md`、`01-Foundations/layout.md` / `motion.md` / `typography.md` / `color-system.md`、`02-Components/expressive-components.md`、`03-Android-Compose/adaptive-layout.md` / `implementation-deltas.md`、`07-Development-Rules/*`。
- **Bilby**（NihilDigit/bilby，本地 `C:\Repos\bilby\docs\ui-style-guide.md`，commit `118cf0d`，2026-12）：采用与纯 MD3e 不冲突的实现经验（中文排版、封面比例、固定语义色、面板契约、播放器明暗与输入模式分化、响应式细节）。
- **BiliPlus**（0xlau/biliplus，Chrome/Edge 扩展，2026-12-22 检索）：采纳其对原有页面的细节克制、保持既有视觉层级、不破坏原风格的原则，以及自定义倍速面板与记住倍速；不采纳网页 CSS/扩展脚本实现，不得盖过 MD3e 官方 token 优先级。
- **Orbit**（参考实现，2026-12）：采纳焦点可见描边、纯 Kotlin 键盘快捷键策略、菜单打开时暂停控件自动隐藏、切画质/分 P 失败回滚；不采纳全局初始焦点接线、焦点 1.035 放大与 3dp 描边（保留 2dp `primary` 描边），以及尚未完成的帧节奏/滚动基准。
- **BiliPai**（`C:\Repos\bilipai`，2026-12 实机截图）：参考首页/视频控制/我的/设置布局与信息层级，以及播放器音频能力（LoudnessAwareRenderersFactory、AudioOffload、AudioEffect 等）；不采纳液态玻璃、逐封面取色、双 UI 风格与音频后处理。
- **meticha/material-3-expressive-catalog**（`C:\Repos\material-3-expressive-catalog`，Compose + Nav3 + Hilt，API 31+ 示例/教程仓库）：核对 M3 1.5.0 组件 API 与用法（`ButtonDefaults.shapes()`、`IconButtonDefaults.shapes()`、`ToggleButton` 胶囊、紧凑顶栏与无边框视频卡布局）；不采用其 Hilt 架构与示例产品结构。
- **myBV / bilimiao2**（`C:\Repos\myBV`、`C:\Repos\bilimiao2`）：仅作底栏/首页/视频布局对照；不采纳 myBV 6 项底栏与 bilimiao emoji 标题。
- **docs/research-2026-12-22/**：`login-pgc.md`（密码/短信/极验风控与 PGC 接口）、`jump-cdn.md`（空降/SponsorBlock 与 `view_points`）、`bilipai.md`（参考实现的空降与 CDN 行为）；只取协议事实与行为结论，不采用其代码。
- **M3E-Skills 1.10.0**（`C:\Repos\M3E-Skills`，commit `b75de1a`，知识基线 2026-12-18，面向 material3 1.5.0 / Compose 1.13.1）：Secondary Tabs、形状、动效与 Reduce Motion 规格来源；具体 spring 常量以运行时 `MotionScheme.expressive()` 为准。
- **Android Skills**（Google：`C:\Repos\android-skills` 与 `~/.agents/skills`）：`jetpack-compose-performance`（重组与状态读取）、`adaptive`（窗口尺寸、状态保持与多窗格）、`material-design`（M3 语义与可访问性）作设计与评审依据。
- **设计交互预览 v3**（`docs/design-preview.html`，2026-12-23，自包含 HTML，设计预览非 Android 原生实现；截图见 `docs/screenshots/`）：验证视频页“一个播放器，三块内容平面”的 Secondary Tabs + 横向 pager 与左舞台/右面板模型。
- 优先级：Material 3 Expressive 官方组件与令牌 > Android-MD3-Knowledge 官网核验条目 > Bilby/BiliPlus/Orbit/BiliPai 实现经验。Bilby 的品牌种子 `#4A5C92`、纯黑阶梯、自定义转场曲线与商品结构不采用。

## 1. 设计论点

- 表面使用 M3 tonal surface；主色来自 Android 12+ 的动态取色，不可用或关闭时用 Bilibili 粉 `#FB7299` 生成的 fallback 种子色。
- 封面、视频画面、弹幕是画面里主要的高饱和来源；UI 色只用于状态、主操作与选中。
- 内容优先：首页用紧凑顶栏与常驻搜索胶囊，视频卡直接落在页面表面，不用盒中盒。
- 形状与动效只出现在状态变化和关键操作上，不做装饰性动画。
- 不用玻璃拟态、装饰渐变、发光、重阴影、双层卡片与彩色描边。
- 所有页面都能在 MD3e 组件与令牌里找到出处，不引入第三套视觉体系。
- 性能优先：库、模块、交互与视觉选择以冷启动、首帧、帧耗时、内存、包体、网络延迟与输入延迟为硬门槛；同等功能默认最少依赖、最少层、最少动画，没有实测收益的复杂度不加。

## 2. 主题与 token

### 颜色

- 使用 `MaterialExpressiveTheme(colorScheme = if (isSystemInDarkTheme()) darkScheme else expressiveLightColorScheme(), motionScheme = MotionScheme.expressive())`。material3 1.5.0 只有 `expressiveLightColorScheme()`，没有 `expressiveDarkColorScheme()`；深色方案用 `darkColorScheme()` 或由种子/动态色生成的深色 `ColorScheme`，显式传入。
- 动态取色：`dynamicLightColorScheme(context)` / `dynamicDarkColorScheme(context)`（API 31+）。关闭或不可用时，浅色用 `expressiveLightColorScheme()`，深色用从 `#FB7299` 种子生成的深色方案。
- 主题模式：跟随系统 / 浅色 / 深色。动态取色开关只在可用设备显示。
- 对比度三档（标准 / 中 / 高，SET-01 MUST）：优选 material3 1.5.0 的对比度能力；API 不足时在 `core:designsystem` 内按 WCAG 调整 scheme tone 生成三档，并用对比度扫描测试锁定文字 4.5:1、UI 3:1。不得只提供标准档。
- 语义：`primary` 只给主操作（登录、播放/暂停、发送）；`secondary`/`tertiary` 给分类与辅助；`error` 只给错误；层次用 `surfaceContainerLowest/Low/Container/High/Highest`。禁止把 `surfaceVariant` 当容器底色；`outline` 只用于可交互边界，`outlineVariant` 才用于分割线。
- 固定色（不随主题反色，集中为 `FixedColors`）：视频上的 scrim `#8C000000`（白色文字在纯白画面上仍 ≥4.5:1）、播放器控件与时间文字白色、时长胶囊 `#99000000`、二维码白底黑码加 4 模块静区。这些颜色不读取 light/dark 主题。
- 播放器区域使用黑色底；控制层允许功能性黑色渐变 scrim（只为可读性，不做装饰渐变）。

### 字体

- 不内置字体文件，直接用 Material3 默认 Roboto 与 30 个 style（15 baseline + 15 emphasized）；已落实到 `BilumeTypography`，无字体资源。emphasized 与 baseline 的字号、行高相同，只改变字重。
- 中文校正：display/headline/title/label 的 emphasized 用 600（SemiBold），body emphasized 用 500，避免中文字重 700 的糊边；所有中文正文与标题 `letterSpacing = 0`；`labelMedium/labelLarge/bodySmall` 等小字号额外加 1–2sp 行高；`includeFontPadding = false`，行高对齐居中。字号阶梯不变。
- display/headline 用 emphasized style 做页面大标题与视频标题；正文 `bodyLarge`；元信息 `labelMedium`。
- 数字用 tabular figures（`fontFeatureSettings = "tnum"`），播放量、时长、时间、计数对齐；不用等宽字体。
- 标题最多 2 行；长简介折叠；评论长文超过 6 行给“展开”。

### 形状

- 只用 `MaterialTheme.shapes` 与少量 `MaterialShapes`；具体数值以 Compose 1.5.0 的 shape token 为准（如 `large` 16dp、`largeIncreased` 20dp、`extraLarge` 28dp）。
- 卡片容器：默认 `largeIncreased`（20dp）；底部弹层/对话框：`extraLarge`；chip 与 FAB：Full。feed 封面（网格与行式缩略图）统一 `shapes.medium`（12dp）；视频播放器表面 16:9 不加圆角。`BilumeButton` 三样式与 `BilumeIconButton` 两变体使用 `ButtonDefaults.shapes()` / `IconButtonDefaults.shapes()`，按下时形状 morph；Reduce Motion 下关闭形状变形。
- `MaterialShapes`（35 个）只用于 LoadingIndicator、ToggleButton/FilterChip 的状态变形、播放/暂停主按钮底形，以及 `BilumeStateMessage` 空态的 `Sunny` 形状；Reduce Motion 下关闭形状变形。
- 同心圆角：外层 28dp 时内层按 padding 递减，不出现外层 28 内层 8 的乱配。

### 间距与布局

- 4dp 基线。页面水平边距只有两档：Compact 16dp，其余宽度 24dp。卡片内边距 12–16dp；列表项间距 12dp；组间 24dp；分栏间距 ≥24dp。
- 触控目标 ≥48dp；图标 24dp（空态可用 40dp）。
- 最大内容宽度：feed 1280dp 居中；评论、简介、动态等阅读内容 720dp 居中。
- 所有页面 edge-to-edge，处理 status/navigation/IME insets 与 display cutout；内容不落在三键导航下。

### 高度与阴影

- 只用 tonal elevation（surfaceContainer 系列）；不自定义阴影。ModalBottomSheet、Dialog 用 M3 默认 elevation。

## 3. 布局与自适应

断点由窗口宽度决定，左闭右开；不按设备类型判断（手机能分屏、折叠屏会展开、平板可开小窗）：

| 类别 | 宽度 (dp) | 高度 (dp) |
|---|---|---|
| Compact | <600 | Short <480 |
| Medium | 600–839 | Medium 480–899 |
| Expanded | 840–1199 | Tall ≥900 |
| Large | 1200–1599 | |
| XL | ≥1600 | |

实现为 `core:designsystem` 的 `BilumeWidthClass` 包装层，基于 material3-adaptive 1.3.0 的 `currentWindowAdaptiveInfo()`（或等价 window metrics）按上表显式判断；不依赖该版本 artifact 的档位枚举名，不使用 `currentWindowAdaptiveInfoV2()`。分屏、旋转、自由窗口都走同一入口。

- **导航**：Compact 用 `ShortNavigationBar`，5 个目的地（首页、番剧、动态、消息、我的），在 `ShortNavigationBar` 上限内；Medium 单窗格用折叠 `NavigationRail`，双窗格（视频详情短高窗口）按规范用底部 `NavigationBar`；Expanded/Large/XL 用展开 `NavigationRail`（带标签，XL 优先）。1.0 不用 `NavigationDrawer`。未读只在“消息”导航项与会话列表用 M3 Badge 呈现真实未读，其余导航项无红点/角标/营销提示。`NavDisplay`/`NavBackStack` 在 scaffold 外创建，断点切换只换外壳，不重建页面栈；不锁方向、不依赖 `orientation`/`resizability` 配置。Compact 底栏 5 项等宽显示与可点；二级页或短链覆盖时隐藏底栏/Rail（`shouldShowNavigationChrome`）。`BilumeAppTheme` 按实际主题设置系统状态栏/导航栏图标深浅，浅色主题以 `Surface(background)` 包裹，避免状态栏出现白带。
- **首页 feed**：Compact 用单列列表行（左侧 16:10 封面 136dp 宽、`shapes.medium` 12dp 圆角，右侧 `titleMediumEmphasized` 标题 2 行 + `labelMedium` UP + `bodySmall` tabular 播放量）；Medium 2 列、Expanded 3 列、Large 4 列、XL 5 列网格；列数按宽度类别固定，不用 `GridCells.Adaptive`。封面统一 16:10、`shapes.medium` 12dp，时长胶囊内缩 6dp；视频卡为透明无边框 `BilumeCard`（`color = Color.Transparent`、`shapes.large`、`contentPadding = 0`），网格封面下 8dp 文本列，去掉盒中盒与外层 `surfaceContainerLow` 底。feed 最大宽 1280dp 居中。可选“继续观看”横向卡片置顶，位置在 feed 之前：Compact 300dp、宽屏 340dp；左侧 128dp 16:10 封面（空 URL 用 tonal 占位，右下时长胶囊），右侧标题 2 行（`titleMediumEmphasized`）、UP（`labelMedium`）与 4dp 进度条；不显示“已看 XX%”。
- **视频详情（v3 设计目标；Android 1.0 仍为旧纵向布局，待迁移）**：简介 / 评论 / 推荐为互斥的三页，规则见本节“视频页内容分区（v3）”。双栏条件 `useTwoPaneMediaLayout = Expanded+（≥840dp） || (Medium && height < 480dp)`：左侧深色 watch stage 固定 16:9 播放器与底部传输控制条，右侧内容面板宽 `clamp(360dp,34%,460dp)`，顶部同为二级标签 + 横向 pager；Compact 与 Medium 竖屏单列（固定播放器 → 48dp 二级标签 → 横向 pager）。预测返回逐级：弹层 → 全屏 → 页面。标题、顶部统计、UP 主行、操作条、简介、标签、章节与高能点均位于“简介”页。标题用 `titleLargeEmphasized`；顶部统计行只保留播放/弹幕，不再重复操作条已有的点赞/投币/收藏/分享计数；UP 主行 44dp 头像 + `titleMediumEmphasized` 名字 + `labelMedium` 粉丝数（可为 0）+ 48dp 关注按钮；操作条为 `BilumeCard`（`surfaceContainerLow`、`largeIncreased`、4dp 内边距）内 5 项等宽（点赞/投币/收藏/转发/分享），24dp 图标 + `labelMediumEmphasized` 标签 + `labelSmallEmphasized` 计数（分享无计数），最小 48×64dp，按压缩放 0.96；点赞/收藏 `toggleable` 激活态 `secondaryContainer`/`onSecondaryContainer`，转发已转发强调态并带 `stateDescription`，语义合并 `contentDescription`/`stateDescription`；评论排序、弹幕发送模式、分 P 选集、弹幕屏蔽类型/颜色用 `ToggleButton`（颜色为 FlowRow 色块+文字）；评论输入框为 `extraLarge` 28dp + `surfaceContainerHigh`，弹幕输入框胶囊化；5 个 ModalBottomSheet 用官方 shape 与 `DragHandle`，缓冲/加载用白色 `CircularWavyProgressIndicator`。标题用 `titleLargeEmphasized`；顶部统计行只保留播放/弹幕，不再重复操作条已有的点赞/投币/收藏/分享计数；UP 主行 44dp 头像 + `titleMediumEmphasized` 名字 + `labelMedium` 粉丝数（可为 0）+ 48dp 关注按钮；操作条为 `BilumeCard`（`surfaceContainerLow`、`largeIncreased`、4dp 内边距）内 5 项等宽（点赞/投币/收藏/转发/分享），24dp 图标 + `labelMediumEmphasized` 标签 + `labelSmallEmphasized` 计数（分享无计数），最小 48×64dp，按压缩放 0.96；点赞/收藏 `toggleable` 激活态 `secondaryContainer`/`onSecondaryContainer`，转发已转发强调态并带 `stateDescription`，语义合并 `contentDescription`/`stateDescription`；评论排序、弹幕发送模式、分 P 选集、弹幕屏蔽类型/颜色用 `ToggleButton`（颜色为 FlowRow 色块+文字）；评论输入框为 `extraLarge` 28dp + `surfaceContainerHigh`，弹幕输入框胶囊化；5 个 ModalBottomSheet 用官方 shape 与 `DragHandle`，缓冲/加载用白色 `CircularWavyProgressIndicator`。
- **评论与动态**：单列，阅读宽度上限 720dp。动态卡外层 `surfaceContainerLow` + 20dp，内部区块 `surfaceContainerHigh` + 16dp，转发块 `surfaceContainerHighest` + 12dp；评论回复收在同一个容器里，不为每条回复套卡。
- **番剧页与番剧详情**：沿用 16:10 封面与 feed 列表语法；详情头部用 16:10 封面 + 标题与评分，评分用文本数字（tabular），不用自定义星色；剧集按正片/PV/OP&ED 分组，会员、限免等用 tonal/文本徽标，不新增自定义色；当前集用选中容器与文本双提示。
- **私信列表与会话**：会话头像 40dp 圆形；未读用 M3 Badge；会话气泡对方 `surfaceContainerHighest` + `large`、自己 `primaryContainer` + `largeIncreased`，无描边；输入区走 `PaneSheet`/IME 规则（`imePadding()`），发送按钮随输入态启用。
- **根页顶栏**：首页用紧凑 `HomeTopBar`（`TopAppBar`，最小高 64dp）：`navigationIcon` 为 tonal `BilumeIconButton` 头像入口（`BilumeIcons.AccountCircle`，contentDescription “我的”，点击进入个人页），`title` 槽为 48dp `CircleShape` 搜索胶囊（`surfaceContainerHigh`，Search 图标 + “搜索视频、UP 主”，点击进入搜索），下方保留推荐/热门 `PrimaryTabRow`；首页不再使用 `BilumeLargeFlexibleTopAppBar`，刷新失败条改为 `BilumeCard`（`surfaceContainerLow`、`largeIncreased`）。搜索页用独立搜索框（非根页 Flexible AppBar），动态、消息、番剧、个人页用 `BilumeMediumFlexibleTopAppBar`（Material3 1.5.0，`BilumeLargeFlexibleTopAppBar` 保留在 designsystem）；分区标题与作者用 `titleMediumEmphasized`；番剧卡片标题 `titleMediumEmphasized`。
- **个人页（游客）**：`GuestContent` 可滚动、最大宽 720dp 居中：账号卡 `BilumeCard`（`surfaceContainerLow`、`largeIncreased`、20dp 内边距）含 64dp `primaryContainer` 头像块（`largeIncreased`）、“登录 Bilume”（`titleLargeEmphasized`）、“同步观看历史、收藏与稍后再看”（`bodyMedium`）与全宽主按钮“登录 / 注册”；“我的服务”标题（`titleMediumEmphasized`）下 2×2 服务卡（观看历史/我的收藏/稍后再看点击进入登录，设置进入设置页；每张 `BilumeCard` `surfaceContainerLow`/`largeIncreased`/16dp + 40dp `secondaryContainer` `shapes.medium` 图标块 + `titleSmallEmphasized`）；底部说明“登录会话加密保存在本机；Bilume 不集成分析或广告 SDK。”（`bodySmall`、`onSurfaceVariant`）。已登录布局不变。
- **登录页**：扫码（默认）/ 密码 / 短信三选，用 `PrimaryTabRow` 切换；密码与短信默认走原生极验；仅当 T04 门禁未通过、启用 AUTH-09 条件回退时，密码与短信才依赖极验隔离 WebView 容器，系统 WebView 不可用时禁用密码与短信并给一句提示，扫码保留。回退容器为中性 tonal surface 容器，只放 geetest 内容，无自定义浏览器 chrome（无地址栏、无额外导航按钮），关闭即销毁。
- **横屏手机**：视频页可全屏；其他页面按窗口宽度类别处理。
- **折叠屏**：按窗口尺寸决定分栏；posture 只影响铰链处分隔与是否展开，不做设备型号表；铰链是分隔不是装饰。
- **分屏/自由窗口/旋转/外接键鼠**：状态在 ViewModel 与 SavedState；断点变化直接重排，不播放布局动画、不重建 NavDisplay/返回栈；键盘焦点留在原语义节点。

### 视频页内容分区（v3）

状态：设计完成，HTML 交互原型已验证（`docs/design-preview.html`）；Android 1.0 的 `feature:video` 仍是旧纵向布局，迁移见 `docs/implementation-status.md`，以下为迁移验收基准。

| 宽度档 | 内容布局 | 导航 chrome（v3 原型目标） |
|---|---|---|
| Compact（<600dp）与 Medium 竖屏（高度 ≥480dp） | 单列：固定 16:9 播放器 → 48dp 二级标签 → 横向 pager；只有当前页内部纵向滚动 | Compact 用 `ShortNavigationBar`；Medium 单窗格用折叠 `NavigationRail` |
| 短高 Medium（高度 <480dp）与 Expanded（840–1199dp） | 左舞台（固定 16:9 播放器 + 底部传输控制条）+ 右面板 `clamp(360dp,34%,460dp)` | 短高双窗格用 `NavigationBar`；Expanded 沿用现有展开 `WideNavigationRail` |
| Large（1200–1599dp） | 同上双栏 | 左侧 96dp 带标签轨道（Android 1.0 当前为展开 `WideNavigationRail`，待 T27 迁移） |
| XL（≥1600dp） | 同上双栏 | 左侧展开 240dp 轨道（Android 1.0 当前为展开 `WideNavigationRail`，待 T27 迁移） |

- 三页互斥：简介、评论、推荐一次只显示一页。简介页含标题、元信息、作者关注、5 项动作、简介、标签、章节与高能点；评论页含排序、评论列表与输入条；推荐页含推荐列表。评论与推荐不得同页出现。
- 大屏左舞台为深色底（`#08080B` 量级），16:9 播放器居中不加圆角，容器圆角用 `shapes.medium` 裁切；底部传输控制条含进度、播放/暂停、时间、弹幕输入、倍速、清晰度、音量、弹幕、字幕、全屏，最小高 48dp。播放器状态与手机共用同一 `PlaybackController`，不复制播放状态。
- 手机播放器固定在页顶，不随内容滚动；横向 pager 只在内容区响应滑动。
- HTML 原型只作视觉与交互验收基准，不打包进应用。

#### 二级标签与横向 pager

- 语义：`SecondaryTabRow`（Secondary Tabs），标签为“简介 / 评论 / 推荐”，评论标签可带计数（tabular figures）。容器高 48dp、直角；指示条 3dp `primary`；分隔线 1dp `outlineVariant`；选中文字 `onSurface`，未选中 `onSurfaceVariant`（Compose `Tab` 需显式传 `unselectedContentColor`）；文字 `titleSmall`。
- 指示条跟随 `currentPage + currentPageOffsetFraction` 连续插值，拖动时实时移动，不跳变。
- 切换：点击标签；触屏左右滑；键盘焦点在标签上时 ←/→ 循环切换、Home/End 跳首末页。每次只显示一页，不做多页并排。
- 手势隔离：播放器区域内的水平拖动、双击、长按、亮度/音量手势归播放器，不触发 pager；pager 只在内容区（手机播放器下方或宽屏右面板）接收水平滑动。页内纵向滚动优先于水平翻页，轴锁定后不串页。键盘 ←/→ 在播放器焦点下仍是 seek ±5s，焦点在标签上才切页，不双触发。
- 状态保持：当前页索引存于 `VideoViewModel` 与 `SavedStateHandle`，各页滚动位置随页面保存；旋转、分屏、折叠、断点切换后保留已选标签与各页滚动位置，不重建播放器；断点变化直接重排，不播布局动画。
- 数据：各页独立加载/错误/空态；评论首屏仍并行预取，切换标签不重复请求；错误域互不阻塞。

#### 可访问性

- 标签列语义为 tab list，每项 `Role.Tab` 且带选中状态（TalkBack 读出“简介，标签页，1/3，已选中”）；内容页为 tab panel，由对应标签命名。
- 非当前页不参与语义树与焦点顺序：HTML 原型用 `inert` + `aria-hidden`；Compose 侧只让稳定页暴露语义与焦点，隐藏页不进入 TalkBack 遍历与 Tab 焦点顺序。
- 焦点顺序：标签按 简介 → 评论 → 推荐，Tab 进入当前页内容；切页后焦点留在标签，不落到隐藏页；返回按弹层 → 全屏 → 页面逐级。
- 标签触控高度 ≥48dp；选中状态不只靠颜色，需有指示条与语义状态。

#### 动效与 Reduce Motion

- 标签指示条与选中色用 `MaterialTheme.motionScheme`：spatial default 380/0.8、fast 800/0.6、slow 200/0.8（stiffness/dampingRatio 参考值），透明度/颜色用 effects（damping 1.0）；不手写 tween 或分散 spring。
- 点击标签或滑动翻页由 pager 自身惯性完成，指示条同步；页面内容进入不加额外 stagger 或装饰淡入。
- Reduce Motion：去除指示条滑动、翻页动画与按压变形，切页为约 150ms fade 或 snap；语义与状态切换保持。

#### 参考对齐

- Bilby：左深色 watch stage + 右侧同级 tabs/pager；播放器深色 chrome；不引入 Bilby 品牌色、自定义转场与商品结构。
- BiliPlus：克制、精确倍速、增强不盖过原层级；不采用网页 CSS/扩展脚本。
- M3E-Skills 1.10.0（baseline 2026-12-18）：Secondary Tabs token、形状 morph 与 Reduce Motion 规格；Android Skills：`jetpack-compose-performance`（稳定 lambda、页滑动不读播放进度）、`adaptive`（断点重排与状态保持）、`material-design`（tab/panel 语义）。
- 原型验证：390×844（Compact）、1280×800（Large 平板）、1680×1000（XL 桌面预留）、430px 窄屏不溢出；0 console 错误与 0 pageerror；平板/桌面截图、截图放大对话框、键盘翻页与 Reduce Motion 已检查。

## 4. 动效

- 组件内动效（按下、展开、状态切换、形状变化、选中）用 `MaterialTheme.motionScheme` 的弹簧，不手写 damping/stiffness。平台级转场（页面进出、共享元素）当前仍用 easing + duration，走 Navigation3 scene transition/共享元素 API，不自创曲线。
- 读取 `MotionScheme.expressive()` 的默认档；小范围用 fast，大范围用 slow，不按设备分级。透明度、颜色只用 effects（damping 恒 1.0，永不过冲）；位移、尺寸、圆角用 spatial。
- 同一组属性用一个 `Transition` 驱动；`targetValue` 来自状态，不用 `LaunchedEffect + snapTo` 序列；动画必须可中断，不阻塞输入。

| 场景 | 模式 |
|---|---|
| 底部主导航切换 | fade through，无方向滑动 |
| 列表 → 视频详情 | shared axis X + 封面/标题 shared bounds；播放器表面 ≤120ms 淡入，避免封面闪断 |
| 详情返回 | 反向 shared bounds；预测返回可中断 |
| 点赞/收藏 | `toggleable` 激活态 `secondaryContainer`/`onSecondaryContainer` + `stateDescription`；转发强调态；不加弹跳 |
| 播放/暂停 | 图标 scale 0.9→1.0 加 alpha；缓冲用共享 `BilumeLoading()`（封装实验 API `LoadingIndicator`） |
| 播放器控制层 | `AnimatedVisibility` 默认 M3 动效；Reduce Motion 下 150ms fade |
| 视频页内容切换 | 标签指示条跟随 pager 偏移，用 `MotionScheme.expressive` spatial；Reduce Motion 下 150ms fade 或 snap |
| 卡片按压 | 0.985 缩小（spatial fast），hover 抬到 `surfaceContainer`，不改变布局 |
| 底部弹层/对话框 | M3 默认动效；不加自定义淡入淡出 |
| 下拉刷新 | `PullToRefreshBox` + M3e LoadingIndicator；200ms 内不闪现指示器 |
| 首屏列表进入 | 最多一次 20–50ms stagger，只一次；滚动与刷新不加动画 |

- **当前实现差异（2026-12-22，本轮已更新）**：`:app` 的 `NavDisplay` 已接入 `transitionSpec`/`popTransitionSpec`/`predictivePopTransitionSpec`（push sharedAxisX 位移 width/4 + fastEffects fade，根切换 fade，pop 反向，预测返回按 swipeEdge 方向，Reduce Motion 150ms fade）；`SnackbarHost` 已换成 `BilumeSnackbarHost`（使用 `SnackbarDefaults`）；`rememberReduceMotion` 通过 ContentObserver 响应系统动画缩放变化；`BilumeChoiceToggleGroup` 仍无公开无参 shapes API（material3 1.5.0 限制），不接形状 morph；`BilumeButton` 三样式与 `BilumeIconButton` 两变体已用 M3 shapes API 做按下形状 morph。
- **播放器内部**用 `MotionScheme.standard`（不弹跳）；控件淡入淡出 150ms，自动 3s 隐藏；任一播放器菜单（画质/编码/字幕）或倍速面板打开时不隐藏，关闭后重新计时。触屏保留画面中央播放按钮，键鼠模式隐藏中央按钮、改用底部控制栏最左按钮（具备 M3e 圆形↔圆角方块形变）。硬件键盘：Space/K 播放暂停，A/Left −5s，D/Right +5s，J −10s，L +10s，F 全屏，R 重播，0–9 跳到 0%–90%；仅 `InputMode.Keyboard` 请求焦点，repeat 事件不触发切换类操作。
- **焦点可见**：`bilumeFocusBorder(shape)` 在获得焦点时绘制 2dp `primary` 描边，不改布局；`BilumeCard`、`BilumeButton`、`BilumeIconButton` 已接入。`bilumeInitialFocus(focusRequester, enabled)` 只在 `InputMode.Keyboard` 请求焦点，工具已提供，未接入全局外壳。
- **倍速面板**：底部 speed pill 打开 `ModalBottomSheet`（`extraLarge`、底角 0、`surfaceContainerLow`）；大号当前速度 `formatSpeed` + “0.5x–2.0x”；Slider 0.5–2.0 步进 0.05（拖动显示草稿，松手量化提交）；两行预设 `ToggleButton`（0.5/0.75/1/1.25/1.5/2）与“重置为 1x”；临时 2x 时 pill 显示“2x”并切 `primaryContainer`/`onPrimaryContainer`。
- **加载**：skeleton 用 tonal 形状并做 0.6–1.0 alpha 的 900ms 克制脉动（Reduce Motion 下静态）；不确定进度用 LoadingIndicator，横向进度用 `LinearWavyProgressIndicator`、环形用 `CircularWavyProgressIndicator`，Reduce Motion 下退回静态平直进度；数据返回后内容用 Crossfade 覆盖 skeleton，不做半透明交叉叠帧。延迟 200ms 才显示指示器，防闪烁。
- **Reduce Motion（系统移除动画）**：位移、缩放、shared element、视差、形状变形、stagger 全部去掉，改为约 150ms 淡入或 snap；弹簧降级为 `snap()`；弹幕本身不受 MotionScheme 影响；不依赖动画完成业务逻辑。
- **转场质量**：同类转场一致；用 skeleton 保持布局稳定；默认不用 jump cut；元素成组沿单一主轴运动；先淡出旧内容再淡入新内容，cross-fade 只在最快段且时间短；bottom sheet 不做淡入淡出；大转场不用 bouncy spring。

## 5. 组件规则

- **按钮**：主操作 `FilledButton`，次操作 `FilledTonalButton`，破坏性操作 `OutlinedButton` + error 色，图标按钮 `IconButton`。2–5 个相关操作可用 `ButtonGroup`；主操作 + 菜单用 `SplitButtonLayout`；选择用 `ToggleButton`。不造 FAB。`BilumeButton` 文案用 `labelLargeEmphasized`，三样式用 `ButtonDefaults.shapes()`；`BilumeIconButton` 两变体用 `IconButtonDefaults.shapes()`，按下形状 morph；共享 `BilumeCard` 默认 `largeIncreased` 20dp、按压缩放 0.985（Reduce Motion 自动禁用）；顶栏标题 `titleLargeEmphasized`；除首页外根页用 `BilumeMediumFlexibleTopAppBar`；`BilumeChoiceToggleGroup` 用于登录方式、设置分段项、弹幕模式、选集等互斥选择；设置页可选胶囊 `SettingsSelectableChip` 用 `ToggleButton`。
- **视频动作栏**：`BilumeCard`（`surfaceContainerLow`、`largeIncreased`、4dp 内边距）内 5 项等宽（点赞/投币/收藏/转发/分享）；图标 24dp + `labelMediumEmphasized` 标签 + `labelSmallEmphasized` 计数（分享无计数），最小 48×64dp，按压 0.96；点赞/收藏 `toggleable` 激活态 `secondaryContainer`/`onSecondaryContainer`，转发已转发强调态并带 `stateDescription`；语义合并 `contentDescription`/`stateDescription`；数字 tabular。
- **卡片**：`Surface` + `surfaceContainerLow` 或 `surfaceContainerHigh` + large 形状；卡片内不再套卡。视频卡（Grid/List）用透明无边框 `BilumeCard`（`Color.Transparent`、`shapes.large`、`contentPadding = 0`），16:10 封面 `shapes.medium`（12dp）、时长胶囊内缩 6dp、标题 2 行、UP 与播放量一行、可选已看进度条；网格封面下 8dp 文本列，列表左 136dp 封面；骨架卡同步同结构；封面加载必需带 Referer 并统一 https（实现细节见 technical-design）。
- **分割线**：默认不用；靠间距、容器与对齐分组。只有语义分组无法用容器表达时才用 `HorizontalDivider`（`outlineVariant`，1dp）；禁止 `outline` 画线。
- **列表项**：设置分组用 `SettingsSectionTitle`（32dp `secondaryContainer` `shapes.medium` 图标块 + 18dp 图标：外观 Tune、播放 PlayArrow、弹幕 Subtitles、内容与隐私 Lock、存储 Download、关于 Info）与 `SettingsRow`（最小高 56dp、垂直内边距 10dp）放在容器里；队列项用 `ListItem` + 尾部拖动柄；整行可点用 `Modifier.selectable/toggleable` 合并语义，行内不放大面积 IconButton。
- **Chip**：`FilterChip` 做分类与筛选，`AssistChip` 做标签，`InputChip` 做可删除条件；不自定义 chip 形状。
- **Tabs**：页面顶层用 `PrimaryTabRow`；视频页“简介 / 评论 / 推荐”等页内分区用 `SecondaryTabRow`（48dp、3dp `primary` 指示条、1dp `outlineVariant` 分隔线；选中 `onSurface`、未选 `onSurfaceVariant`），与横向 `HorizontalPager` 绑定，指示条跟随 `currentPage + currentPageOffsetFraction` 连续插值。
- **搜索**：首页顶栏常驻 56dp 圆形搜索胶囊作为入口（`CircleShape`、`surfaceContainerHigh`、未聚焦 24dp 内边距、最大宽 720dp、按压缩放 0.985）；搜索页用 `SearchBar` 语义的自绘 `BasicTextField` 容器，搜索框 56dp 高、`CircleShape`、`surfaceContainerHigh`、聚焦 12dp/未聚焦 24dp 内边距；历史/建议/用户行用 `BilumeCard` + `titleMediumEmphasized`；结果 Tab 用 emphasized 样式；返回保留输入与结果。
- **二级面板契约（统一 `PaneSheet`，core:ui）**：播放器设置、弹幕设置、评论回复、分享、更多都走同一契约。默认 `ModalBottomSheet`（`surfaceContainerLow` 底、`extraLarge` 顶角、最大高度 88%、drag handle）；Expanded/Large 或短高窗口用 `ModalSideSheet` 或嵌入右侧面板；带输入框或确认按钮的面板 `skipPartiallyExpanded = true`；底部按钮/输入条放 footer 槽（`surfaceContainer` 承托 + `navigationBarsPadding()` + `imePadding()`）；不允许 50% 半开把操作按钮截出屏幕。
- **评论**：排序用 `ToggleButton`（热门/最新）；顶层头像 48dp 容器/36dp 头像，回复头像 24dp；回复挂在同一容器内用缩进区分，不逐条套卡；长文 6 行后展开；`UP`/置顶用小型 tonal 标签；操作行用 tonal 图标按钮。
- **加载/空/错/离线**：feed 用 tonal skeleton 脉动（Reduce Motion 静态）；全屏加载用 LoadingIndicator；按钮内用 inline indicator。`BilumeStateMessage` 的 Empty 用 `MaterialShapes.Sunny` 形状并支持可选 `actionLabel`；空/错/离线 = 40dp 图标 + 标题 + 一句可行动文案 + 重试/行动按钮，不写“抱歉”，不画大插画，不把“未登录”说成网络错误。
- **Snackbar**：瞬时失败或可撤销操作；持续错误用页内 inline banner；不用于阻塞式关键错误。
- **头像**：圆形；UP/置顶/热门等属性用小的 tonal badge/AccessibilityChip 风格，不用图片徽章。未读只在“消息”导航项与会话列表用 M3 Badge 呈现真实未读，其余页面与导航项不出现红点、角标或营销提示。
- **播放器 chrome**：顶部返回/标题/弹幕开关/画质 chip/更多；中央播放/暂停；底部进度、时间、倍速 pill（打开 SpeedSheet）、字幕、全屏与锁定；控件自动隐藏（暂停/缓冲/拖动时常显，任一播放器菜单或倍速面板打开时不隐藏，关闭后重新计时），手势区不遮挡控件；深色主题 + 固定 scrim，亮画面上可选 1dp 内高光描边；键鼠模式隐藏中央按钮。进度条叠加章节/空降标记，用 `primary` 小刻度，点击标记跳转；有高能点时才显示空降入口；默认只显示标记、不自动跳过。字幕与弹幕相互独立。
- **时间轴/看点面板**：`ModalBottomSheet` 内用自适应高度 `Column` + `LazyColumn(weight(1f, fill = false))`；条目少不留底部空白，条目多只在列表内部滚动。

## 6. 文案

- 中文为主；简洁、动词开头、可行动。避免感叹号、营销词、网络流行语。按钮用动词（重试、登录、发送、保存）。
- 错误说明发生了什么与下一步：“网络不可用，检查连接后重试”。
- 空态说明为什么空与如何开始：“还没有收藏，去视频页点收藏”。
- 设置项可带单行 supporting 文案，例如“记住倍速”的“离开播放页后保留最近一次倍速”；编码偏好、自动连播、后台自动进入画中画各补一行说明。
- 数字用万/亿并保留一位小数，时间用 `mm:ss`；计数与时长使用 tabular figures。

## 7. 无障碍

- WCAG 2.2 AA：文字 4.5:1、大文字/UI 3:1（固定色同样检查）；触控目标 ≥48dp；可见焦点；键盘完整可达；状态有非颜色提示。
- TalkBack：图标按钮有 contentDescription；图标旁已有可见文字时该图标 contentDescription 置空；整行可点合并语义并给出 stateDescription；进度条提供可读值；弹幕层可关闭；错误用 liveRegion 宣布；方向性图标使用 autoMirrored。
- 视频页内容分区：标签具 tab 语义与选中状态，内容页具 tab panel 语义；非当前页不参与语义与焦点顺序（`inert`/`aria-hidden`；Compose 隐藏语义并取消可聚焦）；TalkBack 读出标签名、序号与选中态；标签触控 ≥48dp。
- 字体缩放至 200% 不截断关键信息；按钮与列表项高度随内容增长；标题省略只用于非关键文本。显示区域受限时不压缩触控目标。
- 字幕独立于弹幕：有开关、字号、位置设置；字幕默认关闭（开启时优先中文）。
- Reduce Motion 按第 4 节执行；播放器控制层 `AnimatedVisibility` 在 Reduce Motion 下改为 150ms fade；播放器控件不与系统动效设置对抗。
- 焦点可见：Card/Button/IconButton 已用 2dp `primary` 描边（不改布局）；硬件键盘快捷键与 `bilumeInitialFocus` 工具已提供，全局外壳尚未接入，真机键盘手感未验收。

## 8. 反模式（评审直接拒绝）

- 液态玻璃、模糊、装饰渐变、发光边框、霓虹色、超大阴影。
- 卡片里套卡片；视频卡套 `surfaceContainerLow` 外框；每段都加分割线；胶囊按钮泛滥；把分割线画成 `outline`。
- 首页用大号 Flexible AppBar 或“Bilume”大标题挤压首屏；顶栏不放常驻搜索入口。
- 视频详情顶部重复展示操作条已有的点赞/投币/收藏/分享计数；操作条用 wrap content 按钮组；分享项显示计数。
- 视频详情把简介、评论、推荐纵向堆叠在同一页；评论与推荐同屏并排；在播放器区域横滑误触内容 pager；隐藏页仍可被 TalkBack 或键盘聚焦；切页时重建播放器。
- 游客“我的”页整页空态或不可滚动；服务入口缺失或把设置藏起来。
- 设置分组无图标、行高低于 56dp、分段项自造 chip 形状；按钮/图标按钮按下不用 M3 shapes morph 而自造缩放。
- 把 `MaterialShapes` 当随机装饰；绕过 MotionScheme 写死 spring 参数；给透明度/颜色用 spatial 弹簧。
- 用 `expressiveDarkColorScheme()`（不存在）；把 `surfaceVariant` 当容器底。
- 平板拉伸手机布局；用设备型号或 `orientation`/`resizability` 判断布局；`<= 600dp` 之类断点写法；固定 32dp 页边距；`GridCells.Adaptive` 导致列数偏离设计；Compact 用多列 feed。
- 封面按 16:9 裁切；在“消息”导航项与会话列表之外加红点、未读角标或营销提示；装饰性图片徽章。
- 列表用 index 做 key；在 composition 中读取播放进度；把弹幕渲染层放进会触发页面重组的 state。
- 用位移动画做透明度；把弹幕/视频控件接入 MotionScheme 弹性；动画阻止输入或用 `delay()` 驱动业务。

## 9. 参考对齐记录

| 来源 | 采纳 | 不采纳 |
|---|---|---|
| Android-MD3-Knowledge | 五档断点与窗口宽度判断；页边距 16/24dp；Compact 单列 feed 的规范布局；组件内用弹簧、页面转场用 easing；Reduce Motion 关闭形状变形；48dp 触控；一套 30 style 与 emphasized 只变字重；实现差异（如 Tabs 在 Compose 的高度与设计标注不同）以 Compose 1.5.0 为准 | — |
| Bilby | 16:10 封面；固定媒体色与 scrim；中文排版校正与 tabular figures；统一 PaneSheet 契约（88% 高度、footer、skipPartiallyExpanded）；全应用零红点（仅“消息”导航项与会话列表用真实未读 Badge）；播放器深色 chrome + standard motion；按钮组/胶囊；键鼠隐藏中央播放按钮；两栏条件 `Expanded+ 或短高 Medium`；视频页左深色 watch stage + 右侧同级 tabs/pager | 品牌种子 `#4A5C92`；纯黑阶梯；自定义 400ms 屏幕转场 tween；多产品结构；实验 API 探针与额外组件；Bilume 保持五档宽度、现有 ShortNavigationBar/NavigationRail、Reduce Motion 与系统字体 |
| BiliPlus（0xlau/biliplus，2026-12-22 检索） | 对原有页面的细节克制；保持既有视觉层级；视频页增强不抢原层级（简介/评论/推荐分页不额外加装饰）；自定义倍速面板、记住倍速与设置 supporting 文案 | 网页 CSS/扩展脚本实现；圆角/配色/发光/多步历史；任何盖过 MD3e 官方 token 的做法；NotFound 可行动操作未实现（仍为 Retry） |
| Orbit | 焦点描边工具（`bilumeFocusBorder`）；纯 Kotlin 键盘快捷键策略；播放器菜单打开时暂停自动隐藏；清晰度/分 P 切换失败回滚 | 未接入全局 initialFocus；焦点 1.035 放大与 3dp 描边（保留 2dp `primary` 描边）；未做 androidTest 帧节奏/滚动基准 |
| BiliPai（`C:\Repos\bilipai`，实机截图） | 首页/视频控制/我的/设置布局与信息层级对照；播放器音频能力（LoudnessAwareRenderersFactory、AudioOffload、AudioEffect 等） | 液态玻璃、逐封面取色、双 UI 风格；本周期未引入音频后处理；不移植其实现 |
| meticha/material-3-expressive-catalog（`C:\Repos\material-3-expressive-catalog`，Compose + Nav3 + Hilt，API 31+ 示例/教程仓库） | 核对 M3 1.5.0 组件 API 与用法（`ButtonDefaults.shapes()`、`IconButtonDefaults.shapes()`、`ToggleButton` 胶囊、紧凑顶栏与无边框视频卡布局） | 不采用其 Hilt 架构与示例产品结构 |
| myBV / bilimiao2 | myBV 确认未实际使用 MaterialExpressiveTheme/adaptive API（仅 baseline-prof 命中字符串）；bilimiao2 旧 M2 风格但有 danmaku-engine/benchmark 结构可参考；仅作底栏/首页/视频布局对照 | myBV 6 项底栏、bilimiao emoji 标题；均未直接移植代码 |
| M3E-Skills 1.10.0（`C:\Repos\M3E-Skills`，commit `b75de1a`，baseline 2026-12-18） | Secondary Tabs 48dp / 3dp 指示条 / 1dp 分隔线、选中 `onSurface` / 未选 `onSurfaceVariant`；`MotionScheme.expressive` spatial/effects 分工；Reduce Motion 150ms fade；`MaterialShapes` 与按钮/图标按钮形状 morph | 不照抄具体 spring 常量（以运行时 `MotionScheme` 为准）；不引入示例题库结构 |
| Android Skills（`C:\Repos\android-skills`、`~/.agents\skills`） | `jetpack-compose-performance` 的重组与状态读取约束；`adaptive` 的窗口尺寸、状态保持与多窗格；`material-design` 的 tab/panel 语义与触控规范 | 不引入额外库或脚手架；不改变现有五档断点与导航外壳 |

- 参考截图（`C:/Users/Administrator/bil/`）：`ref-bilipai-home.png`、`refs/uis/bilipai-video-controls.png`、`refs/uis/bilipai-profile.png`、`refs/uis/bilipai-settings.png`、`ref-bilipai-video2.png`、`ref-orbit-home.png`、`refs/uis/orbit-video.png`、`refs/uis/mybv-home.png`、`refs/uis/mybv-video.png`、`ref-bilby-home.png`、`ref-bilimiao-home.png`、`refs/uis/bilume2-*.png`；参考仓库：`C:/Repos/bilipai`、`C:/Repos/Orbit`、`C:/Repos/bilby`、`C:/Repos/myBV`、`C:/Repos/bilimiao2`、`C:/Repos/biliplus`、`C:/Repos/material-3-expressive-catalog`、`C:/Repos/Android-MD3-Knowledge`。BiliPlus 是浏览器扩展，无 Android APK，仅以源码/原则参考。
- 设计预览与原型截图：`docs/design-preview.html`（666,055 bytes，自包含 HTML）与 `docs/screenshots/phone-comments.webp`、`docs/screenshots/phone-related.webp`、`docs/screenshots/tablet.webp`、`docs/screenshots/desktop.webp`；原型验证 390×844、1280×800、1680×1000、430px 窄屏，0 console 错误与 0 pageerror。
- 实现差异记录：Compose 组件尺寸以 `material3 1.5.0` 为准（如 Tabs 在 Compose 中的 72dp 容器 vs 设计规范 64dp、双行 Snackbar 68dp）；这类差异集中记录在 `core:designsystem` 的 token 常量与截图中，页面不散落魔法数。
- `MaterialShapes`、`LoadingIndicator` 在 1.5.0 仍属实验 API：只在 `core:designsystem` 内使用 `@OptIn` 封装，页面不直接引用。
- 2026-12-22 设计升级未接入项：封面/标题 shared bounds 共享元素与 `WideNavigationRail` 展开/收起未接；`BilumeChoiceToggleGroup` 无公开无参 shapes API 未改。`:app` 的 `NavDisplay` 转场与 `BilumeSnackbarHost` 已在第三轮接入。
- 2026-12-23 视频页 v3（简介/评论/推荐分页 + 左舞台/右面板）只有 HTML 原型与设计文档；Android 1.0 的 `feature:video` 仍是旧纵向详情布局（单栏 `LazyColumn` / 双栏左播放器+信息、右评论预览+推荐），迁移任务见 `docs/technical-design.md` T27 与 `docs/implementation-status.md`。
