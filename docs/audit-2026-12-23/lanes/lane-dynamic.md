# Lane dynamic — 动态 / 番剧 / 私信 前端设计审计证据

- 仓库：`C:/Repos/Bilume`，基线 commit `81b02eb`（`git rev-parse --short HEAD`）。
- 设计基线：`DESIGN.md`（2026-12-23 版，239 行）。
- 方法：只读源码审查。下表所有数值均为源码声明值，**未在真机/模拟器运行测量**；Compose/M3 默认值不来自本仓代码时单独标注。
- 范围：`feature/dynamic/**`、`feature/bangumi/**`、`feature/messages/**`（不含 ViewModel 业务逻辑，仅记录直接驱动 UI 状态的部分）。

## 只读调研方法说明

本次结论全部来自对三个 feature 模块源码、`core:designsystem` / `core:ui` 共享组件以及 `app` 装配层的静态读取。未运行构建、未启动模拟器、未截图、未做对比度测量。性能/动效实际帧率、TalkBack 实际朗读结果、真机字号缩放表现均未验证，列入末节。

页面默认外壳（导航栏、系统栏 insets、NavDisplay 转场）位于 `app` 模块，不在本 lane 范围；本报告只记录 feature 页面自身。

## 结论摘要

1. 动态卡片为三层嵌套容器（外层 `surfaceContainerLow` 20dp → 内块 `surfaceContainerHigh` 16dp → 转发引用 `surfaceContainerHighest` 12dp），正面命中 `DESIGN.md` §8「卡片里套卡片」反模式。
2. 番剧列表、番剧详情、私信列表、会话页在真实装配路径下都处于 T26 门禁占位：网关错误被映射成 `StatusPageState.Error(canRetry = true)`，文案含「接口待校验」「T26 契约冻结」等工程用语，重试按钮不可成功。
3. 番剧 UI 模型没有封面字段，封面是固定 16:10 灰底 + 40dp 图标的占位；列表、详情、加载骨架都围绕占位搭建。
4. 私信气泡圆角为页面内手写值（20/4、16/4），最大宽 320dp 也写死；会话页直接调用实验 API `CircularWavyProgressIndicator`，绕过 `core:designsystem` 封装。
5. 三页均无硬件键盘快捷键、无初始焦点、无返回拦截；作者行与可点图片不使用 `bilumeFocusBorder`，键盘焦点不可见。动态 feed 空态和番剧空态未提供行动按钮。

---

## 1. 动态页（feature/dynamic）

### 1.1 构成清单

- **页面外壳**：`BilumeSurface` → `Box` → `Column` → `BilumeMediumFlexibleTopAppBar`（标题「动态」+ 刷新 `BilumeIconButton`）→ 内容区 `Box`（水平页面边距）→ `Column(widthIn 720dp)` → 状态分支（`DynamicScreen.kt:156-177`、`DynamicScreen.kt:159-168`）。
- **状态分支**：登录引导 `StatusPageState.Empty`（`AccountCircle` + 「去登录」）/ 首次加载 `DynamicFeedSkeleton` / 列表空且刷新失败 `FeedErrorContent` / 列表空 `StatusPageState.Empty`（`Inbox`，无 actionLabel）/ 有数据 `DynamicFeedList`（`DynamicScreen.kt:182-213`）。
- **列表**：`PullToRefreshBox` → `LazyColumn(top 8, bottom 24, spacedBy 12)`；可选的顶部刷新错误 banner、卡片项、底部加载中 `BilumeLoading`、加载更多错误、结束文案（`DynamicScreen.kt:273-337`）。
- **卡片**：`BilumeCard`（`surfaceContainerLow`、`largeIncreased`、内边距 16）内含 `DynamicAuthorHeader`、`DynamicItemBody`、`DynamicActionBar`（`DynamicCard.kt:66-101`）。
- **作者头**：头像 40dp + 昵称 `titleMediumEmphasized` + VIP `SemanticBadge` + 相对时间 `labelMedium`；整块可点（最小高 48dp，`medium` 圆角裁剪）；右侧关注按钮（`DynamicCard.kt:107-206`）。
- **正文块**：`ExpandableRichText`、视频块 `surfaceContainerHigh` + 16:10 封面 +「视频」角标 + 时长角标、图文块（标题 + 正文 + 1/2/3 列图片网格）、纯文字、转发块（正文 + `surfaceContainerHighest` 引用容器，引用内递归正文、depth≥2 只显示「转发内容已折叠」）、文章块（`surfaceContainerHigh` + 16:10 封面 + 标题 + 摘要）、未知块（`DynamicCard.kt:209-512`）。
- **操作栏**：`FlowRow`，`评论` 始终显示；视频项显示 `评论/点赞/转发` 三个 `TextButton`，非视频项点赞/转发退化为不可点 `Row`（`DynamicCard.kt:517-575`）。
- **图片查看器**：`Dialog(usePlatformDefaultWidth = false)` + 全屏 `scrim` 背景 + 安全区适配 + 右上角圆形关闭 `BilumeIconButton`，可点图片或返回键关闭（`DynamicScreen.kt:503-570`）。
- **骨架**：3 张卡片（头像圆 40dp、两行文字条、16:10 图块）；骨架脉冲由公共 `BilumeSkeleton` 提供（`DynamicScreen.kt:437-500`）。

### 1.2 实测数值表（源码声明值）

| 属性 | 值 | 位置 |
|---|---|---|
| 页面水平边距 | Compact 16dp / 其余 24dp | `core/designsystem/.../BilumeWidthClass.kt:35-36`；`DynamicScreen.kt:173` |
| 阅读列上限 | 720dp 居中 | `DynamicScreen.kt:82`、`DynamicScreen.kt:178` |
| 列表内边距 / 项间距 | top 8dp / bottom 24dp / 12dp | `DynamicScreen.kt:281-282` |
| 卡片外层 | `shapes.largeIncreased`(20dp)、`surfaceContainerLow`、padding 16dp | `DynamicCard.kt:75-77` |
| 作者行 | minHeight 48dp，裁剪 `shapes.medium`(12dp)，头像 40dp，图文间距 12dp | `DynamicCard.kt:121-137` |
| 作者昵称 / 时间 | `titleMediumEmphasized` / `labelMedium`（`onSurfaceVariant`） | `DynamicCard.kt:141-160` |
| 关注按钮 | minHeight 48dp，水平 padding 12dp，未关注 `FilledTonalButton`、已关注 `OutlinedButton`，`ButtonDefaults.shapes()` | `DynamicCard.kt:180-206` |
| 正文文字 | `ExpandableRichText` 默认 `bodyLarge` / `onSurface`；根级 6 行，嵌套 3 行（纯文字嵌套 4 行） | `DynamicText.kt:39-50`、`DynamicCard.kt:219,237,252,257` |
| 展开按钮 | `TextButton` minHeight 48dp，水平/垂直 padding 0 | `DynamicText.kt:86-89` |
| 视频块 | `shapes.large`(16dp)、`surfaceContainerHigh`、padding 12dp、封面 16:10、封面圆角 `shapes.medium`(12dp) | `DynamicCard.kt:291-305` |
| 视频「视频」角标 | `shapes.extraLarge`、`secondaryContainer`、`labelSmall`、padding 8×2dp、内缩 6dp | `DynamicCard.kt:307-322` |
| 视频时长角标 | `shapes.medium`、`inverseSurface`、`labelSmall` + tnum、padding 6×2dp、内缩 6dp | `DynamicCard.kt:323-338` |
| 视频标题 / UP / 播放量 | 标题 `titleMediumEmphasized` ≤2 行；UP 与播放量 `labelMedium` + `tnum` | `DynamicCard.kt:340-369` |
| 文章块 | `shapes.large`、`surfaceContainerHigh`、padding 12dp、16:10 封面、标题 `titleMediumEmphasized` ≤2 行、摘要 `bodyMedium` ≤3 行 | `DynamicCard.kt:448-483` |
| 转发引用块 | `shapes.large`、`surfaceContainerHighest`、padding 12dp；引用头像 24dp；昵称 `titleSmallEmphasized`；时间 `labelSmall` | `DynamicCard.kt:384-425` |
| 单图 | 4:3，最大 480dp，圆角 `shapes.medium` | `DynamicImage.kt:127,185-198` |
| 多图网格 | 列数 1/2/3/2/3（1/2/3/4/9+ 张），方形格，间距 4dp，最多 9 张，圆角 `shapes.medium` | `DynamicImage.kt:154-160,181-227` |
| 嵌套图片宽度扣减 | 每层额外 `DynamicContentNestedInset = 24dp` | `DynamicImage.kt:124`、`DynamicCard.kt:240-247` |
| 操作栏 | `FlowRow` 间距 4dp；可点项 `TextButton` minHeight 48dp、水平 padding 8dp、`ButtonDefaults.shapes()`；图标 24dp；图标与计数间距 6dp；计数 `labelMediumEmphasized` + tnum | `DynamicCard.kt:526-529,594-628` |
| 操作项选中色 | `MaterialTheme.colorScheme.primary`（图标与文字） | `DynamicCard.kt:585-589,624` |
| 不可点点赞/转发行 | minHeight 48dp，水平 padding 8dp，图标 24dp，间距 6dp | `DynamicCard.kt:594-611` |
| 骨架 | 3 张卡；头像 40dp 圆；元素圆角 `shapes.small` / `shapes.medium`；卡内间距 12/8/12dp | `DynamicScreen.kt:437-500` |
| 骨架脉动 | 1.0 ↔ 0.6 alpha，900ms，Reverse；Reduce Motion 静态 | `core/designsystem/.../BilumeFeedback.kt:51-73` |
| 图片查看器 | 全屏 `scrim` 背景；`WindowInsets.safeDrawing`；关闭按钮内缩 8dp；进入 `defaultEffectsSpec` fade + `defaultSpatialSpec` scale 0.92→1；退出 `fastEffectsSpec` + `fastSpatialSpec` scale→0.92 | `DynamicScreen.kt:507-563` |
| 图片查看器 Reduce Motion | `fadeIn/fadeOut(tween(BilumeMotion.ReducedMotionFadeMillis))` = 150ms | `DynamicScreen.kt:524-540`、`core/designsystem/.../BilumeMotion.kt:111` |
| 空态容器 | `BilumeStateMessage`：Sunny 形状 80dp 图标容器内 40dp 图标；Empty 列最大宽 320dp；页面 padding 24/32dp；标题 `titleMediumEmphasized`、说明 `bodyMedium`；行动按钮 `BilumeButton Primary` | `core/designsystem/.../BilumeStateMessage.kt:81-118`、`core/ui/.../StatusPage.kt:76-120` |

### 1.3 交互逻辑

- **刷新**：顶栏刷新按钮 `enabled = !state.refreshing && !state.loginRequired`（`DynamicScreen.kt:166`）；列表存在时下拉刷新 `PullToRefreshBox(isRefreshing = state.refreshing && state.items.isNotEmpty())`（`DynamicScreen.kt:273-277`）。
- **加载更多**：`snapshotFlow` 监听最后可见项索引，回调 `onVisibleIndexChanged`；底部三态（失败重试 / `BilumeLoading` / 「没有更多动态了」）（`DynamicScreen.kt:262-271,310-336`）。
- **点击**：作者行 → 用户主页；关注 → 关注/取消；视频块 → 视频；视频项评论 → 评论区；点赞/转发仅视频项可点；图片 → 全屏查看器；正文中的 http(s) 链接通过 `LinkAnnotation.Url` 交给系统（`DynamicCard.kt:123-130,176-206,291-297,526-566`、`DynamicText.kt:39-68`）。
- **登录**：`DynamicEffect.RequireLogin` → 外层 `onLoginClick`；登录为空态可点「去登录」（`DynamicScreen.kt:113-119,183-194`）。
- **返回**：页面为根页签，无页内返回；图片查看器通过 `onDismissRequest` / 关闭按钮 / 点图片关闭（`DynamicScreen.kt:513-541`）。
- **键盘 / 焦点**：三个模块源码中检索不到 `FocusRequester`、`keyboard`、`onPreviewKeyEvent`、`BackHandler`（grep 结果为空）。动态页未使用 `bilumeInitialFocus`，无键盘快捷键或焦点顺序声明。

### 1.4 发现的偏差/问题（对照 DESIGN.md）

| ID | 偏差 | 证据 | 对照 |
|---|---|---|---|
| D-01 | 三层嵌套卡片容器：外层 `surfaceContainerLow` + 内块 `surfaceContainerHigh` + 转发块 `surfaceContainerHighest`，圆角 20 → 16 → 12；内块再用 12dp padding。 | `DynamicCard.kt:75-77`、`DynamicCard.kt:292-294`、`DynamicCard.kt:385-386`、`DynamicCard.kt:448-449` | §8「卡片里套卡片」反模式；§5「卡片内不再套卡」 (`DESIGN.md:172,208`) |
| D-02 | 嵌套圆角非同心：外层 20dp，仅 16dp padding；16dp 圆角对 16dp padding 的同心值应为 4dp；内部再 12dp + 24dp 额外 inset。 | `DynamicCard.kt:75-77`、`DynamicCard.kt:292-294`、`DynamicImage.kt:124`、`DynamicCard.kt:240-247` | §2「同心圆角：外层 28dp 时内层按 padding 递减」 (`DESIGN.md:55`) |
| D-03 | 点赞/转发选中态用 `primary` 文字色 + `textButtonColors`，未用 `toggleable`，未使用 `secondaryContainer`/`onSecondaryContainer` 激活底；非视频项没有 `stateDescription`。 | `DynamicCard.kt:585-589,615-626,557-567` | §4 动效表「点赞/收藏 `toggleable` 激活态 `secondaryContainer`/`onSecondaryContainer` + `stateDescription`；转发强调态」 (`DESIGN.md:151`)、§5 视频动作栏 (`DESIGN.md:171`) |
| D-04 | 动态空态（无关注动态）未传 `actionLabel`，只有文案没有「去发现/去登录」按钮。 | `DynamicScreen.kt:205-213`；`StatusPageState.Empty` 默认无 actionLabel (`core/ui/.../StatusPage.kt:21-33`) | §5「空/错/离线 = 40dp 图标 + 标题 + 一句可行动文案 + 重试/行动按钮」 (`DESIGN.md:180`) |
| D-05 | 作者行（`clickable`）与可点图片（`Modifier.clickable`）均未调用 `bilumeFocusBorder`；页面内所有 `TextButton` 同样无可见焦点描边（仅 `BilumeIconButton` / `BilumeCard` 自带）。 | `DynamicCard.kt:123-130`、`DynamicImage.kt:91-102`、`DynamicScreen.kt:405`、`DynamicCard.kt:615-628` | §4「焦点可见：`bilumeFocusBorder(shape)`…2dp `primary` 描边」；§7「可见焦点；键盘完整可达」 (`DESIGN.md:160,196`) |
| D-06 | 错误 banner 内「重试」`TextButton` 未设置 48dp 最小高度，且行上下 padding 仅 4dp。 | `DynamicScreen.kt:389-407` | §7「触控目标 ≥48dp」 (`DESIGN.md:196`)；M3 `TextButton` 默认最小高 40dp（未在本仓复核） |
| D-07 | 动态骨架无 `contentDescription`/`clearAndSetSemantics`，TalkBack 读不到「正在加载」；同为载入态，番剧与私信骨架均设置了描述。 | `DynamicScreen.kt:437-446`（无语义块）对比 `BangumiScreen.kt:183-185`、`MessagesScreen.kt:469-470` | §7 TalkBack / 加载状态可读 (`DESIGN.md:197`) |
| D-08 | 首次未初始化直接渲染骨架，没有 200ms 延迟或防闪烁处理。 | `DynamicScreen.kt:195-196` | §4「延迟 200ms 才显示指示器，防闪烁」 (`DESIGN.md:164`) |
| D-09 | 错误 banner 在三页各自实现且结构不一致：动态是单行 `"title，description"`，番剧/私信是标题 + 描述两行；组件未复用。 | `DynamicScreen.kt:377-410` vs `BangumiScreen.kt:434-478` vs `MessageThreadScreen.kt:566-616` | §5 共享组件一致性（`BilumeStateMessage` 注释口径） |
| D-10 | 大图 `contentDescription = "动态大图"` 不包含索引或来源，与缩略图的「动态图片 N」不连续；`onClick` role 为 `Role.Image` 而点击语义是「查看大图」。 | `DynamicScreen.kt:551-558`、`DynamicImage.kt:91-102` | §7 TalkBack 语义 (`DESIGN.md:197`) |

---

## 2. 番剧列表页（feature/bangumi — BangumiScreen）

### 2.1 构成清单

- **页面外壳**：`Scaffold(containerColor = surface)` + `BilumeMediumFlexibleTopAppBar(title = "番剧")`，无 actions、无 navigation icon（根页）；内容 `Box` 应用 `innerPadding` + `consumeWindowInsets`（`BangumiScreen.kt:116-126`）。
- **状态**：`Loading` → `BangumiLoading`；`GateUnavailable` → `StatusPage(Error, canRetry = true)`；`Empty` → `StatusPage(Empty, OndemandVideo)`；`Error` → `StatusPage`；`Seasons` → `BangumiList`（`BangumiScreen.kt:128-156`）。
- **列表**：`PullToRefreshBox` 限宽 1280dp；`Column` 应用页面水平边距；可选顶部 `RefreshErrorBanner`；Compact 用 `LazyColumn`（标题头 + 行式 `BilumeCard`），其余用 `LazyVerticalGrid(GridCells.Fixed(2 或 3))`（全宽标题头 + 网格卡）（`BangumiScreen.kt:200-238,270-322`）。
- **列表头**：`我的追番`（`titleMediumEmphasized`）+ 降级标签「时间表接口待校验，当前展示已配置剧集」（`labelMedium`）（`BangumiScreen.kt:242-267`）。
- **行式卡**：`BilumeCard` padding 12dp；左 136dp 封面占位，间距 12dp；右列标题 `titleMediumEmphasized` ≤2 行 + 8dp + 元信息（状态 `SemanticBadge` + 集数 `labelMedium` tnum）。
- **网格卡**：`BilumeCard` padding 12dp；封面占满宽 16:10，12dp，标题 `titleMediumEmphasized` minLines 2/maxLines 2，8dp，元信息同左（`BangumiScreen.kt:360-430`）。
- **封面占位**：`Surface(shapes.medium, surfaceContainerHigh, aspectRatio 16:10)` 内居中 40dp `OndemandVideo` 图标（`BangumiScreen.kt:383-407`）。
- **加载**：`SkeletonGrid(columns = 1 Compact / 2 Medium / 3 其余, rows = 3)`，宽限 1280dp，`clearAndSetSemantics("正在加载番剧")`（`BangumiScreen.kt:176-196`）。
- **刷新错误 banner**：`Surface(surfaceContainerHigh, shapes.large)`，左 icon 24dp error 色，标题 `titleSmallEmphasized` + 描述 `bodySmall`，尾部 `TextButton` 重试（`BangumiScreen.kt:434-478`）。

### 2.2 实测数值表

| 属性 | 值 | 位置 |
|---|---|---|
| 顶栏 | `BilumeMediumFlexibleTopAppBar` 标题「番剧」，无 actions | `BangumiScreen.kt:119` |
| 页面水平边距 | Compact 16dp / 其余 24dp | `BangumiScreen.kt:182,220`、`BilumeWidthClass.kt:35-36` |
| 内容最大宽 | 1280dp（列表、骨架、网格） | `BangumiScreen.kt:189,214,222` |
| 加载骨架 | 列数 1（Compact）/2（Medium）/3（其余），3 行；容器水平 padding 16/24dp、垂直 12dp | `BangumiScreen.kt:176-196` |
| 列表 / 网格间距 | 纵向 contentPadding 12dp；项间 12dp；网格横纵 12dp | `BangumiScreen.kt:278-279,303-305` |
| 卡片 | `BilumeCard` 默认 `shapes.largeIncreased`(20dp)、`surfaceContainerLow`；内容 padding 12dp；可点（0.985 按压缩放） | `BangumiScreen.kt:330-333,364-366`、`core/designsystem/.../BilumeCard.kt:35-49` |
| 行式封面 | 宽 136dp，比例 16:10，圆角 `shapes.medium`(12dp) | `BangumiScreen.kt:341,383-390` |
| 网格封面 | 满宽，比例 16:10，圆角 `shapes.medium` | `BangumiScreen.kt:367,383-390` |
| 封面占位内容 | `surfaceContainerHigh` 底，40dp `OndemandVideo` 图标，`onSurfaceVariant` | `BangumiScreen.kt:388-402` |
| 标题 | `titleMediumEmphasized` 2 行；网格 `minLines = 2`，行式为顶部对齐 | `BangumiScreen.kt:342-349,371-375` |
| 元信息 | 状态 `SemanticBadge`（`secondaryContainer`、`extraLarge`、`labelSmallEmphasized`）+ 集数 `labelMedium` + tnum，间距 8dp | `BangumiScreen.kt:410-430`、`core/ui/.../SemanticBadge.kt:24-43` |
| 列表头 | 标题 `titleMediumEmphasized` + 降级说明 `labelMedium`，间距 2dp | `BangumiScreen.kt:242-267` |
| 刷新错误 banner | `shapes.large`、`surfaceContainerHigh`、padding start 12/end 4/top 4/bottom 4dp、正文列垂直 8dp；`liveRegion = Polite` | `BangumiScreen.kt:434-478` |
| 门禁/空/错误态 | `StatusPage` → `BilumeStateMessage` 全页居中，页面 padding 24×32dp，图标容器 Sunny 80dp（图标 40dp），Empty 列最大宽 320dp，Error 最大宽 360dp | `core/designsystem/.../BilumeStateMessage.kt:89-169`、`BangumiScreen.kt:129-155` |

### 2.3 交互逻辑

- **门禁来源**：`RootScreen` 调用 `BangumiScreen(repository, onBangumiClick, modifier)`，未传 `seasonIds`（`app/src/main/kotlin/app/bilume/navigation/RootScreen.kt:50-57`）；`BangumiScreen` 透传默认 `seasonIds = emptyList()`（`BangumiScreen.kt:72-79`）；`BangumiViewModel.fetchSeasons` 对空 ids 调 `repository.season()`（`BangumiViewModel.kt:100-103`），仓库对缺少 seasonId/epId 的调用返回 `invalidArgument`（`PgcRepository.kt:111-113`），`isPgcGate()` 将 `IllegalArgumentException` 视为门禁（`BangumiModels.kt:111-113`），因此真实入口固定落到 `GateUnavailable`。
- **刷新/重试**：仅 `Seasons` 与错误态有回调；门禁态重试调用同一 `onRetry`，仍在未配置 seasonIds 时重复失败（`BangumiScreen.kt:129-137`、`BangumiViewModel.kt:41-48`）。
- **点击**：卡片/行整行 `BilumeCard(onClick, mergeDescendants = true)` → `onBangumiClick(seasonId)`（`BangumiScreen.kt:330-336,364-368`）。
- **层级**：Compact 单列，Medium 2 列，Expanded+ 固定 3 列；无按设备的断点分支（使用 `BilumeWidthClass`）。
- **键盘/焦点**：无快捷键、无初始焦点；卡片通过 `BilumeCard` 获得 `bilumeFocusBorder`。

### 2.4 发现的偏差/问题

| ID | 偏差 | 证据 | 对照 |
|---|---|---|---|
| B-01 | T26 门禁以「错误」呈现并提供必败的重试：`StatusPageState.Error(canRetry = true)` + `onRetry`，用户点击后仍在同一占位态。 | `BangumiScreen.kt:129-137`、`BangumiViewModel.kt:100-103` | §5 空/错/离线的「行动」应为可执行动作；§8 禁止误导性操作口径（`DESIGN.md:180`） |
| B-02 | 门禁与空态文案含工程用语「接口待校验」「时间表接口待校验」。 | `BangumiModels.kt:19-23`、`BangumiScreen.kt:242-267` | §6「中文为主；简洁、动词开头、可行动；错误说明发生了什么与下一步」 (`DESIGN.md:187-192`) |
| B-03 | 空态没有 `actionLabel`，「去搜索页找到番剧」只是文案，无按钮可执行。 | `BangumiScreen.kt:139-146`、`BangumiModels.kt:22` | §5 空态「标题 + 一句可行动文案 + 重试/行动按钮」 (`DESIGN.md:180`) |
| B-04 | 封面无真实图片来源：`BangumiItemUi` 仅有 `seasonId/title/episodeLabel/statusLabel`，无 `coverUrl`；列表与网格只能渲染占位图标。 | `BangumiModels.kt:27-32`、`BangumiScreen.kt:383-407` | §5「视频卡…16:10 封面」；完成度差距，非纯样式偏差 |
| B-05 | 加载骨架无 200ms 延迟，首次直接显示骨架。 | `BangumiScreen.kt:128,176-196` | §4「延迟 200ms 才显示指示器」 (`DESIGN.md:164`) |
| B-06 | 行式卡封面宽度 136dp 与「8dp」类纵向间距为页面内硬编码；136dp 仅视频卡规范提及，本页直接复用未定义 token。 | `BangumiScreen.kt:341,342,376` | §2 仅定义 4dp 基线与 16/24/12/24 档位 (`DESIGN.md:59`) |
| B-07 | 刷新错误 banner 与动态、私信同名但各自实现，结构和字体（`titleSmallEmphasized`+`bodySmall` vs 单行 `bodyMedium`）不一致。 | `BangumiScreen.kt:434-478`、`DynamicScreen.kt:377-410`、`MessageThreadScreen.kt:566-616` | §5 共享组件一致性 |
| B-08 | `BangumiItemUi` 只有单层信息，网格卡在 Medium 2 列与 Expanded+ 3 列间不随 1280 上限重算——XL 下 3 列每卡约 400dp 宽、16:10 封面高约 250dp；大屏信息密度偏低。 | `BangumiScreen.kt:222,301,360-380` | §3 大屏信息密度与断点行为（推断，无截图） |

---

## 3. 番剧详情（feature/bangumi — BangumiDetailScreen）

### 3.1 构成清单

- **页面外壳**：`Scaffold(surface)` + `BilumeMediumFlexibleTopAppBar(title = "番剧详情", onNavigationClick = onBack)`；内容 `Box` + `innerPadding` + `consumeWindowInsets`（`BangumiDetailScreen.kt:120-130`）。
- **状态**：`Loading` → `StatusPage(Loading)`；`GateUnavailable` → `StatusPage(Error, canRetry)`；`Empty` → `StatusPage(Empty, "暂无番剧信息", OndemandVideo)`；`Error` → `StatusPage`；`Loaded` → `BangumiDetailBody`（`BangumiDetailScreen.kt:132-166`）。
- **内容**：居中 `LazyColumn`（最大宽 840dp，水平页面边距，纵向 contentPadding 16dp，项间距 12dp）（`BangumiDetailScreen.kt:174-192`）。
  - **头部**：Compact 为封面 16:10 满宽 + 信息列（间距 12dp）；非 Compact 为 240dp 宽封面 + 右侧信息（间距 16dp）（`BangumiDetailScreen.kt:229-258`）。
  - **信息列**：标题 `headlineSmallEmphasized`；评分/状态/集数一行（`labelLargeEmphasized` + tnum、`SemanticBadge`、`labelLargeEmphasized` + tnum，间距 8dp）；简介 `bodyMedium` 最多 4 行（`BangumiDetailScreen.kt:281-326`）。
  - **剧集分组**：分组标题 `titleMediumEmphasized`，顶部 8dp；剧集为整行 `ToggleButton`，`minHeight 48dp`，padding 16×8dp，标题 `titleSmallEmphasized` ≤2 行，可选 `SemanticBadge`，选中时尾部 `"当前"` `labelSmall`（`BangumiDetailScreen.kt:195-225,332-361`）。
  - **无剧集**：列表内 `BilumeStateMessage(Empty, "暂无可播放剧集")`（`BangumiDetailScreen.kt:195-204`）。
- **封面占位**：`Surface(shapes.medium, surfaceContainerHigh, 16:10)` + 40dp `OndemandVideo` 图标（`BangumiDetailScreen.kt:261-278`）。

### 3.2 实测数值表

| 属性 | 值 | 位置 |
|---|---|---|
| 顶栏 | `BilumeMediumFlexibleTopAppBar`，标题「番剧详情」，返回按钮 `ArrowBack`（默认 contentDescription「返回」） | `BangumiDetailScreen.kt:118-124`、`BilumeTopAppBar.kt:84-111` |
| 内容最大宽 | 840dp 居中（规范未定义该档） | `BangumiDetailScreen.kt:185` |
| 横向边距 / 项间距 | Compact 16dp / 其余 24dp；contentPadding 垂直 16dp；项间 12dp | `BangumiDetailScreen.kt:187-189` |
| 头部封面 | Compact 满宽，非 Compact 240dp；比例 16:10；圆角 `shapes.medium`(12dp) | `BangumiDetailScreen.kt:237-250,263-265` |
| 头部信息列 | 间距 8dp；标题 `headlineSmallEmphasized`；元信息 `labelLargeEmphasized` + tnum；简介 `bodyMedium` 4 行省略 | `BangumiDetailScreen.kt:285-326` |
| 分组标题 | `titleMediumEmphasized`，顶部 padding 8dp | `BangumiDetailScreen.kt:207-214` |
| 剧集行 | `ToggleButton`，`heightIn(min = 48.dp)`，padding 16×8dp，行间距 12dp；标题 `titleSmallEmphasized`，徽标 `SemanticBadge`，选中文案 `labelSmall` | `BangumiDetailScreen.kt:336-360`、`BangumiDetailScreen.kt:189` |
| 封面占位图标 | 40dp，`onSurfaceVariant` | `BangumiDetailScreen.kt:270-276` |
| 门禁/错误态 | 全页 `StatusPage`；Error 图标容器 `errorContainer` + `onErrorContainer`；重试 `BilumeButton Primary`「重试」 | `BangumiDetailScreen.kt:136-145`、`BilumeStateMessage.kt:132-169` |

### 3.3 交互逻辑

- **返回**：顶栏返回按钮 → `onBack`；系统返回由导航层处理（`BangumiDetailScreen.kt:121-123`）。
- **重试**：门禁态、错误态（`message.canRetry` 为真时）→ `onRetry`（`BangumiDetailScreen.kt:142,159`）。
- **剧集选择**：`ToggleButton(checked = episode.selected, onCheckedChange = { checked -> if (checked) onClick() })`；未选中项被点击时 `checked=true` 触发 `onPlay(epId)`；已选中项再点击会得到 `checked=false` 但不触发回调，视觉依赖 状态回写保持选中（`BangumiDetailScreen.kt:336-345`）。
- **语义**：行 `mergeDescendants = true`；仅选中项写入 `stateDescription = "当前剧集"`（`BangumiDetailScreen.kt:341-344`）。
- **键盘/焦点**：无快捷键、无初始焦点；`ToggleButton` 无 `bilumeFocusBorder`。

### 3.4 发现的偏差/问题

| ID | 偏差 | 证据 | 对照 |
|---|---|---|---|
| BD-01 | 门禁态以错误 + 必败重试呈现，文案为工程用语「番剧接口待校验，暂不可用」「稍后重试，或先到搜索页查找其他番剧」。 | `BangumiDetailScreen.kt:136-145`、`BangumiModels.kt:19-20` | §6 文案；§5 空/错态可行动要求 (`DESIGN.md:180,187-192`) |
| BD-02 | 详情页无封面字段（`BangumiDetailUi` 无 coverUrl），只能显示占位图标；标题、评分、简介全部依赖真实接口，T26 期间不可达。 | `BangumiModels.kt:75-84`、`BangumiDetailScreen.kt:261-278` | 完成度差距（非规范条款） |
| BD-03 | 用 `ToggleButton` 表示「点击播放剧集」的导航动作：语义角色为复选/开关；`onCheckedChange` 仅在 `checked == true` 时回调，已选中项点击被吞；未选中项无 `stateDescription`。 | `BangumiDetailScreen.kt:336-345` | §7「整行可点合并语义并给出 stateDescription」；按钮语义 (`DESIGN.md:197`) |
| BD-04 | 最大内容宽 840dp、封面 240dp、分组标题顶部 8dp、间距 8/4dp 都是页面硬编码，未落在 `DESIGN.md` 的 720/1280 或 token 中。 | `BangumiDetailScreen.kt:185,249,212,294,304` | §2 间距与布局 (`DESIGN.md:59-61`) |
| BD-05 | `ToggleButton`、`TextButton` 等直接调用 M3 组件，未使用 `bilumeFocusBorder`；键盘焦点不可见。 | `BangumiDetailScreen.kt:336-345` | §4 焦点可见；§7「可见焦点；键盘完整可达」 (`DESIGN.md:160,196`) |
| BD-06 | 简介固定 4 行省略，无展开入口；对长简介用户无法查看全文。 | `BangumiDetailScreen.kt:315-322` | §2「长简介折叠」未规定是否可展开；列为可用性风险 (`DESIGN.md:50`) |
| BD-07 | 无剧集空态在 `LazyColumn` item 内使用全页 `BilumeStateMessage`（自带 padding 24×32dp），会在列表中部产生较大块空白。 | `BangumiDetailScreen.kt:195-204`、`BilumeStateMessage.kt:89-93` | 版式影响，需实机确认（推断） |

---

## 4. 私信列表（feature/messages — MessagesScreen）

### 4.1 构成清单

- **页面外壳**：`Scaffold(surface)` + `BilumeMediumFlexibleTopAppBar(title = "消息")`，无 actions；内容 `Box` + `innerPadding` + `consumeWindowInsets` + `imePadding`（`MessagesScreen.kt:173-180`）。
- **状态**：`Loading` → `MessagesLoading`；`LoggedOut` → `LoginRequiredState`（Empty + Lock + 「去登录」）；`GateUnavailable` → `StatusPage(Error, canRetry)`；`Empty` → `StatusPage(Empty, Chat)`；`Error` → `StatusPage`；`Conversations` → `ConversationsRoute`（`MessagesScreen.kt:181-229`）。
- **单栏（Compact/Medium）**：居中 `Box` 最大宽 840dp + 页面水平边距 → `ConversationPane`（`MessagesScreen.kt:251-273`）。
- **双栏（Expanded 及以上）**：`Box` 最大宽 1280dp → `Row`（水平页面边距）：`ConversationPane` 固定宽 320dp（Expanded）或 360dp（Large/XL）+ 24dp `Spacer` + 右侧 `weight(1f)`：未选会话显示 `SelectionPlaceholder`（Empty「选择一个会话」），已选显示 `MessageThreadPane`（`MessagesScreen.kt:276-322`）。
- **会话列表**：可选顶部 `RefreshErrorBanner`（下 padding 12dp）；`PullToRefreshBox` → `LazyColumn(contentPadding 垂直 12dp, spacedBy 12dp)`；每行 `BilumeCard`（选中 `surfaceContainerHigh` / 未选 `surfaceContainerLow`），padding 12dp，头像 40dp，间距 12dp，昵称 `titleMediumEmphasized`，时间 `labelSmall` + tnum，预览 `bodyMedium` 1 行，未读 `Badge`（`labelSmall` + tnum，>99 显示 `99+`，`clearAndSetSemantics`）（`MessagesScreen.kt:330-458`）。
- **加载骨架**：最大宽 840dp，4 张 12dp padding 的卡片；头像圆形 40dp 骨架；两行文字骨架（高 16/14dp）；容器 `clearAndSetSemantics("正在加载私信")`（`MessagesScreen.kt:461-507`）。

### 4.2 实测数值表

| 属性 | 值 | 位置 |
|---|---|---|
| 顶栏 | `BilumeMediumFlexibleTopAppBar`，标题「消息」，无 actions | `MessagesScreen.kt:177` |
| 水平边距 | Compact 16dp / 其余 24dp | `MessagesScreen.kt:261,286`、`BilumeWidthClass.kt:35-36` |
| 单栏最大宽 / 双栏最大宽 | 840dp / 1280dp | `MessagesScreen.kt:259,284` |
| 双栏列表宽 / 分栏间距 | Expanded 320dp，Large/XL 360dp；间距 24dp（`SectionGap`） | `MessagesScreen.kt:277,299`、`BilumeFeedback.kt:116` |
| 会话卡 | `BilumeCard` 默认 `shapes.largeIncreased`(20dp)，padding 12dp；选中底色 `surfaceContainerHigh` | `MessagesScreen.kt:386-396` |
| 头像 / 间隔 | 40dp；12dp | `MessagesScreen.kt:402-407` |
| 昵称 / 时间 | `titleMediumEmphasized` 1 行 / `labelSmall` + tnum，`onSurfaceVariant` | `MessagesScreen.kt:415-432` |
| 预览 | `bodyMedium` 1 行省略，`onSurfaceVariant` | `MessagesScreen.kt:435-442` |
| 未读 Badge | M3 `Badge`；文本 `labelSmall` + tnum；>99 为 `99+`；语义清空，由行 `stateDescription` 朗读「N 条未读」 | `MessagesScreen.kt:443-455`、`MessagesScreen.kt:378-384` |
| 行语义 | `mergeDescendants = true`；`stateDescription = "已选中，N 条未读"` / `"N 条未读"` / `"无未读"` | `MessagesScreen.kt:395,378-384` |
| 列表间距 | 表项 12dp；contentPadding 垂直 12dp | `MessagesScreen.kt:357-358` |
| 双栏状态保留 | `rememberSaveable { mutableStateOf<String?>(null) }` 记录 `selectedSessionId` | `MessagesScreen.kt:119` |
| 加载骨架 | 4 张卡；头像 40dp 圆；文字条高 16dp / 14dp；间距 8dp | `MessagesScreen.kt:461-507` |
| 门禁/空/登录/错误态 | 全页 `StatusPage`，同上 | `MessagesScreen.kt:182-212,511-524` |

### 4.3 交互逻辑

- **登录态驱动**：`MessagesViewModel` 监听 `authState`；Guest → `LoggedOut`（`MessagesViewModel.kt:41-45,100-104`）；`LoginRequiredState` 「去登录」→ `onLogin`（`MessagesScreen.kt:511-524`）。
- **刷新/重试**：顶部 banner 重试；`PullToRefreshBox` 刷新保留旧列表；错误态 `canRetry` 才显示重试（`MessagesScreen.kt:338-368,221-226`）。
- **选择会话**：单栏点击行 → `onConversationClick(sessionId)`（导航到线程路由）；双栏点击行 → `onSelectConversation`（更新 `selectedSessionId`），并通过 `LaunchedEffect(selectedSessionId, selectedPeerName)` 调 `paneThreadViewModel.openSession`（`MessagesScreen.kt:119-155,264-271,290-297`）。
- **双栏右侧**：无选中 → `SelectionPlaceholder`；选中但线程状态未就绪 → 以 `MessageThreadUiState(Loading)` 兜底显示（`MessagesScreen.kt:306-321`）。
- **未读**：仅会话行用 M3 `Badge` 呈现真实 `unreadCount`，`clearAndSetSemantics` 避免重复朗读（`MessagesScreen.kt:443-455`）。
- **键盘/焦点**：无快捷键、无初始焦点；会话卡通过 `BilumeCard` 获得焦点描边；双栏选中态没有 `Modifier.selected` 语义属性。

### 4.4 发现的偏差/问题

| ID | 偏差 | 证据 | 对照 |
|---|---|---|---|
| M-01 | 门禁错误文案含内部流程词「T26 契约冻结后自动启用」；错误态仍提供必败的重试。 | `MessagesModels.kt:25-26`、`MessagesScreen.kt:196-203` | §6 文案 (`DESIGN.md:187-192`)；§5 行动性 (`DESIGN.md:180`) |
| M-02 | 空态文案「去视频页找到 UP 主后发起私信」但没有 `actionLabel` 行动按钮。 | `MessagesScreen.kt:205-212`、`MessagesModels.kt:29` | §5 空态行动按钮 (`DESIGN.md:180`) |
| M-03 | 选中态只有颜色（`surfaceContainerLow` → `surfaceContainerHigh`）；无 `Modifier.selected`/`selectable` 语义，状态仅通过 `stateDescription` 文本传递；`stateDescription` 把「已选中」当描述而非选中属性。 | `MessagesScreen.kt:386-395` | §7「状态有非颜色提示」；`DESIGN.md:196-197` |
| M-04 | 单栏最大宽 840dp、双栏最大宽 1280dp、双栏 320/360dp、间距 24dp 中的前三个是硬编码，无 token/规范出处。 | `MessagesScreen.kt:259,277,284` | §2 间距与布局 (`DESIGN.md:59-61`)；§3 断点仅定义窗口档位 |
| M-05 | 时间用 `labelSmall` 而非规范元信息的 `labelMedium`；预览 1 行截断与时间共用一行布局，长昵称会先被昵称 `weight(1f)` 压缩，时间不可省略。 | `MessagesScreen.kt:415-432` | §2「元信息 `labelMedium`」 (`DESIGN.md:47`) |
| M-06 | 首次加载直接显示 4 张骨架，无 200ms 阈值。 | `MessagesScreen.kt:183,461-507` | §4「延迟 200ms」 (`DESIGN.md:164`) |
| M-07 | 空闲时 `ConversationPane` 只有列表滚动；`RefreshErrorBanner` 作为列表外独立块，顶部与列表 contentPadding 叠加 12+12dp。 | `MessagesScreen.kt:350-359` | 版式细节（推断，需截图确认） |

---

## 5. 会话详情（feature/messages — MessageThreadScreen）

### 5.1 构成清单

- **页面外壳（单栏路由）**：`Scaffold(surface)` + `BilumeMediumFlexibleTopAppBar(title = peerName ?: "私信", onNavigationClick = onBack)`；内容 `Box` + `innerPadding` + `consumeWindowInsets` + `imePadding`，顶部居中；`MessageThreadBody` 限宽 840dp（`MessageThreadScreen.kt:151-189`）。
- **双栏右侧 pane**：`MessageThreadPane`：顶部 `peerName`（`titleLargeEmphasized`，上 12dp / 下 4dp）+ `MessageThreadBody(horizontalPadding = 0)`（`MessageThreadScreen.kt:192-218`）。
- **状态**：`Loading` → `StatusPage(Loading)`；`NoSession` → Empty「未选择会话」；`LoggedOut` → `LoginRequiredState`；`GateUnavailable` → `ThreadWithComposer { StatusPage(Error, canRetry) }`（仍渲染输入条）；`Error` → 同样包输入条；`Loaded` → `ThreadWithComposer`：空气泡 → `BilumeStateMessage(Empty, "还没有消息")`，否则 `MessageBubbleList`（`MessageThreadScreen.kt:222-313`）。
- **气泡列表**：`LazyColumn`，横向 contentPadding = 页面边距，纵向 12dp，项间 8dp；项 key 为 `bubble.key`，contentType 为 `"own"`/`"peer"`（`MessageThreadScreen.kt:408-443`）。
- **气泡行**：可选居中时间标签（`labelSmall` + tnum，`onSurfaceVariant`，下 4dp）；`Box` 按 own/peer 左右对齐；内层 `Column` 最大宽 320dp；`Surface` 气泡；发送中/失败状态挂在气泡下方（`MessageThreadScreen.kt:446-563`）。
- **气泡样式**：自己 `primaryContainer`/`onPrimaryContainer`，圆角手写 `(topStart 20, topEnd 20, bottomStart 20, bottomEnd 4)`；对方 `surfaceContainerHighest`/`onSurface`，圆角 `(16, 16, 4, 16)`；正文 `bodyLarge`，padding 12×8dp（`MessageThreadScreen.kt:470-505`）。
- **输入条**：`Surface(surface)` → `Column`（水平页面边距，垂直 8dp）→ 可选 `MessageNotice`（发送错误 + 「重试」，下 8dp）→ `Row`（间距 8dp，底部对齐）：`OutlinedTextField`（weight 1，placeholder「输入私信内容」，maxLines 4，`shapes.extraLarge`(28dp)，`bodyLarge`）+ `FilledIconButton`（48dp、`IconButtonDefaults.shapes()`、`bilumeFocusBorder`、semantics「发送」/「正在发送」）（`MessageThreadScreen.kt:335-405`）。
- **发送中指示**：按钮内 `CircularWavyProgressIndicator(18dp, stroke 2dp, onSurfaceVariant, track transparent)`；气泡下同为 16dp 环形指示 + 「发送中」`labelSmall`（`MessageThreadScreen.kt:388-395,508-523`）。
- **失败状态**：气泡下方「发送失败」`labelSmall` error 色 + `TextButton`「重试」「删除」（水平 padding 8dp，垂直 0）（`MessageThreadScreen.kt:525-551`）。
- **MessageNotice**：`Surface(surfaceContainerHigh, shapes.large)`，padding start 12/end 4/top 4/bottom 4dp，`liveRegion = Polite`，图标 24dp error 色，标题 `titleSmallEmphasized`、描述 `bodySmall`，尾部 `TextButton`（`MessageThreadScreen.kt:566-616`）。

### 5.2 实测数值表

| 属性 | 值 | 位置 |
|---|---|---|
| 顶栏 | 标题 `peerName ?: "私信"`，返回按钮；`BilumeMediumFlexibleTopAppBar` | `MessageThreadScreen.kt:161-167` |
| 内容最大宽 | 840dp（单栏路由） | `MessageThreadScreen.kt:183` |
| 水平边距（单栏） | Compact 16dp / 其余 24dp | `MessageThreadScreen.kt:166,184` |
| 双栏 pane 标题 | `titleLargeEmphasized`，上 12dp / 下 4dp | `MessageThreadScreen.kt:194-208` |
| 气泡列表间距 | contentPadding 垂直 12dp，项间 8dp | `MessageThreadScreen.kt:424-429` |
| 时间标签 | `labelSmall` + tnum，居中，下 4dp | `MessageThreadScreen.kt:455-462` |
| 气泡最大宽 | 320dp | `MessageThreadScreen.kt:469` |
| 气泡圆角 | 自己 20/20/20/4dp；对方 16/16/4/16dp（`RoundedCornerShape` 手写） | `MessageThreadScreen.kt:475-486` |
| 气泡配色 | 自己 `primaryContainer`/`onPrimaryContainer`；对方 `surfaceContainerHighest`/`onSurface` | `MessageThreadScreen.kt:491-500` |
| 气泡内边距 / 文字 | 12×8dp；`bodyLarge` | `MessageThreadScreen.kt:500-504` |
| 发送中/无发送状态 | 发送中：16dp 环 + `labelSmall`；失败：`labelSmall` error + 两个 `TextButton` | `MessageThreadScreen.kt:507-551` |
| 输入条 | `Surface(surface)`，垂直 8dp，行间距 8dp | `MessageThreadScreen.kt:344-366` |
| 文本输入 | `OutlinedTextField`，`shapes.extraLarge`(28dp)，`bodyLarge`，maxLines 4 | `MessageThreadScreen.kt:368-376` |
| 发送按钮 | `FilledIconButton` 48dp，`IconButtonDefaults.shapes()`，`bilumeFocusBorder(IconButtonDefaults.filledShape)`；发送中 18dp 环、2dp stroke | `MessageThreadScreen.kt:377-399` |
| MessageNotice | `shapes.large`、`surfaceContainerHigh`、padding 12/4/4/4dp、正文列垂直 8dp、`liveRegion Polite` | `MessageThreadScreen.kt:566-616` |

### 5.3 交互逻辑

- **发送**：`enabled = state.draftText.isNotBlank() && !state.isSending`（`MessageThreadScreen.kt:380`）；点击 → `onSend`；发送中按钮内换 18dp 环形指示并改写语义「正在发送」。
- **IM 输入**：内容区已 `imePadding()`（`MessageThreadScreen.kt:174`）；`OutlinedTextField` 未设置 `keyboardOptions`/`keyboardActions`/`singleLine`，IME 动作保持默认（换行），不能从键盘直接发送（`MessageThreadScreen.kt:368-376`）。
- **自动滚动**：`LaunchedEffect(bubbles.size, lastBubble?.key, lastBubble?.state)` 中 `listState.animateScrollToItem(bubbles.lastIndex)`，新消息/发送状态变化都会滚动到底部（`MessageThreadScreen.kt:412-418`）。
- **失败消息**：「重试」→ `onRetry(localId)`；「删除」→ `onDiscard(localId)`（`MessageThreadScreen.kt:532-552`）。
- **门禁下仍可输入**：`GateUnavailable` 分支用 `ThreadWithComposer` 包裹错误页，输入条保留且可编辑/可点发送（`MessageThreadScreen.kt:249-266,316-332`）。
- **返回**：顶栏返回 → `onBack`；无 `BackHandler`；键盘无快捷键；无初始焦点。
- **双栏**：`MessageThreadPane` 没有自己的输入框焦点请求；进入双栏后在右侧输入。

### 5.4 发现的偏差/问题

| ID | 偏差 | 证据 | 对照 |
|---|---|---|---|
| T-01 | 气泡圆角用页面内 `RoundedCornerShape` 手写（20/4、16/4），未经 `MaterialTheme.shapes`；且自己气泡 20dp 顶角、对方 16dp 顶角不一致。 | `MessageThreadScreen.kt:475-486` | §2「只用 `MaterialTheme.shapes` 与少量 `MaterialShapes`」 (`DESIGN.md:52`) |
| T-02 | Feature 页面直接 import 并使用实验 API `CircularWavyProgressIndicator` 并 `@OptIn(ExperimentalMaterial3ExpressiveApi)`；规范要求此类实验 API「只在 `core:designsystem` 内使用 @OptIn 封装，页面不直接引用」。 | `MessageThreadScreen.kt:25-27`、`MessageThreadScreen.kt:334,388-395,509-514` | §9「`LoadingIndicator` 在 1.5.0 仍属实验 API：只在 `core:designsystem` 内使用 @OptIn 封装，页面不直接引用」 (`DESIGN.md:237`) |
| T-03 | 气泡最大宽 320dp、指示器 18dp/16dp、`MessageNotice` 内边距、双栏 pane 宽度等大量页面私有数值无 token。 | `MessageThreadScreen.kt:469,390,511,580` | §2 4dp 基线 / token 化 (`DESIGN.md:59`) |
| T-04 | 失败气泡的「重试」「删除」`TextButton` 未设 48dp 最小高，垂直 padding 为 0；「删除」是破坏性操作却用普通 `TextButton`，仅 `labelSmall`「发送失败」有 error 色。 | `MessageThreadScreen.kt:532-551` | §7「触控目标 ≥48dp」；§5「破坏性操作 `OutlinedButton` + error 色」 (`DESIGN.md:170,196`) |
| T-05 | 门禁/错误态仍渲染输入条，用户可以输入并点发送；发送结果仍是失败，输入框与按钮不反映不可用状态。 | `MessageThreadScreen.kt:249-266,316-332,368-383` | §5 空/错态应给出可行动路径；交互一致性（推断） |
| T-06 | IME 没有「发送」动作；`OutlinedTextField` 默认 IME 为换行，只能点按钮发送；进入会话不请求焦点。 | `MessageThreadScreen.kt:368-376` | §7 键盘完整可达 (`DESIGN.md:196`) |
| T-07 | 自动滚动用 `animateScrollToItem`，未判断 `rememberReduceMotion()`；系统移除动画时仍执行滚动动画（Compose 滚动动画可能随系统动画缩放归零，但代码未显式降级）。 | `MessageThreadScreen.kt:412-418` | §4「Reduce Motion：位移…全部去掉，改为约 150ms 淡入或 snap」 (`DESIGN.md:166`) |
| T-08 | 「加载中」用裸 `StatusPageState.Loading`，`BilumeLoading` 无 `contentDescription`/语义；TalkBack 无「正在加载」提示。 | `MessageThreadScreen.kt:241-244`、`core/designsystem/.../BilumeFeedback.kt:31-35` | §7 TalkBack (`DESIGN.md:197`) |
| T-09 | 时间标签 `labelSmall`、气泡状态文案 `labelSmall`，小于规范元信息 `labelMedium`；失败操作行与正文同一列，密集时易误触。 | `MessageThreadScreen.kt:455-462,517-551` | §2 排版 (`DESIGN.md:47`) |

---

## 6. 跨页共性问题

| 问题 | 涉及页面 | 证据 | DESIGN.md |
|---|---|---|---|
| T26 门禁统一映射为 `Error(canRetry = true)`，正常路径永远无法到达内容态 | 番剧列表、番剧详情、私信列表、会话页 | `BangumiScreen.kt:129-137`、`BangumiDetailScreen.kt:136-145`、`MessagesScreen.kt:196-203`、`MessageThreadScreen.kt:249-266`；门禁判定 `BangumiModels.kt:111-113` / `MessagesModels.kt` 对应函数 | §5 空/错/离线、§6 文案 |
| 用户文案含内部工程词：「接口待校验」「T26 契约冻结」「时间表接口」 | 同上 | `BangumiModels.kt:19-23`、`MessagesModels.kt:25-26` | §6 (`DESIGN.md:187-192`) |
| 没有卡片内再用的统一 error/refresh banner 组件，三个模块各写一份 | 动态、番剧、私信 | `DynamicScreen.kt:377-435`、`BangumiScreen.kt:434-478`、`MessageThreadScreen.kt:566-630` | §5 共享组件一致性 |
| 键盘/焦点：三个 feature 源码无任何 `FocusRequester` / `keyboard` / `BackHandler` 引用；M3 `TextButton`、`ToggleButton`、`OutlinedButton`、`FilledTonalButton` 不走 `bilumeFocusBorder` | 全部 | grep 无命中；`DynamicCard.kt:123-130`、`DynamicImage.kt:91-102`、`BangumiDetailScreen.kt:336-345`、`MessageThreadScreen.kt:368-377` | §4 焦点可见 / §7 可见焦点、键盘完整可达 (`DESIGN.md:160,196`) |
| 触控目标：多个 `TextButton` 未设 48dp 最小高度（默认 40dp） | 动态 banner、失败气泡、刷新 banner | `DynamicScreen.kt:405`、`MessageThreadScreen.kt:535-551`、`BangumiScreen.kt:471-477` | §7 (`DESIGN.md:196`) |
| 无首个 200ms 防闪屏延迟，首次直接骨架/加载 | 动态、番剧列表、私信列表 | `DynamicScreen.kt:195-196`、`BangumiScreen.kt:128,176-196`、`MessagesScreen.kt:183,461-507` | §4 (`DESIGN.md:164`) |
| 颜色/形状 token 使用总体良好：三个 feature 主源码无 `Color(0x...)`、无写死 hex；容器底色使用 `surfaceContainer*` 系列；卡片用 `BilumeCard` 默认 token | 全部 | grep `Color(0x` 无命中；`DynamicCard.kt:59-101`、`BangumiScreen.kt:330-380`、`MessagesScreen.kt:386-396` | §2 颜色/形状 |
| 顶栏统一 `BilumeMediumFlexibleTopAppBar`（根页与二级页）、返回按钮 contentDescription「返回」 | 全部 | `DynamicScreen.kt:159-168`、`BangumiScreen.kt:119`、`BangumiDetailScreen.kt:121-124`、`MessagesScreen.kt:177`、`MessageThreadScreen.kt:163-166` | §5 顶栏规则 |
| 骨架脉冲与 Reduce Motion 使用公共 `BilumeSkeleton`，900ms/0.6 alpha/静态降级正确 | 动态、番剧、私信 | `BilumeFeedback.kt:51-73`、`DynamicScreen.kt:437-500`、`BangumiScreen.kt:176-196`、`MessagesScreen.kt:461-507` | §4 加载 (`DESIGN.md:164`) |
| 动态操作栏未按视频页 5 项动作栏处理（动态仅 3 项：评论/点赞/转发，且无投币/收藏/分享；规范未要求动态具备这 5 项，属于页面差异，非缺漏） | 动态 | `DynamicCard.kt:526-566` | —（口径记录，避免误判） |

---

## 7. 审计线索清单（按审计价值排序）

1. **动态卡片三层嵌套容器**（`surfaceContainerLow` 20dp → `surfaceContainerHigh` 16dp → `surfaceContainerHighest` 12dp + 12dp padding），命中 `DESIGN.md` §8 反模式「卡片里套卡片」：`DynamicCard.kt:66-77,292-294,385-386,448-449`。
2. **动态点赞/转发激活态用 `primary` 文字按钮**，不是 `toggleable` + `secondaryContainer`/`onSecondaryContainer`：`DynamicCard.kt:585-589,615-626` vs `DESIGN.md:151`。
3. **T26 门禁以 Error + 必败重试呈现，且文案泄露内部流程**（「接口待校验」「T26 契约冻结后自动启用」）：`BangumiScreen.kt:129-137`、`MessagesScreen.kt:196-203`、`MessagesModels.kt:26`、`BangumiModels.kt:19-23`。
4. **番剧全程占位、无封面数据字段**（`BangumiItemUi`、`BangumiDetailUi` 均无 coverUrl）：`BangumiModels.kt:27-32,75-84`、`BangumiScreen.kt:383-407`、`BangumiDetailScreen.kt:261-278`。
5. **私信气泡手写圆角与 320dp 固定宽度**（20/4 与 16/4 两套半径、绕过 `MaterialTheme.shapes`）：`MessageThreadScreen.kt:469-486`。
6. **Feature 层直接调用实验 API `CircularWavyProgressIndicator`**，违反「只在 `core:designsystem` 内 `@OptIn` 封装」：`MessageThreadScreen.kt:25-27,334,388-395,509-514`。
7. **多个 `TextButton` 无 48dp 最小高度**（动态错误 banner 重试、失败气泡重试/删除、番剧刷新 banner 重试）：`DynamicScreen.kt:405`、`MessageThreadScreen.kt:535-551`、`BangumiScreen.kt:471-477`。
8. **可点击作者行、图片、M3 `TextButton`/`ToggleButton` 无可见焦点描边，且三页无任何键盘/初始焦点实现**：`DynamicCard.kt:123-130`、`DynamicImage.kt:91-102`、`BangumiDetailScreen.kt:336-345`、`MessageThreadScreen.kt:368-377`。
9. **动态空态、番剧空态、私信空态均无行动按钮**（`StatusPageState.Empty` 未传 `actionLabel`），文案却写「去搜索页」「去视频页」：`DynamicScreen.kt:205-213`、`BangumiScreen.kt:139-146`、`MessagesScreen.kt:205-212`。
10. **动态骨架无加载语义且无 200ms 延迟**（番剧/私信骨架有 `clearAndSetSemantics`，动态没有）：`DynamicScreen.kt:195-196,437-446` vs `BangumiScreen.kt:183-185`、`MessagesScreen.kt:469-470`。

---

## 8. 未验证项与残留风险

- 本报告为静态源码审查，**未运行**任何构建、Lint、截图或真机验证；所有「实测数值」均为源码声明值，实际渲染尺寸（字体缩放、字号 200%、动态取色增益后的对比度）未验证。
- M3 `TextButton` 默认最小高度 40dp 为 Material3 组件默认值知识，未在本仓依赖源码中复核；`T-04`/`D-06` 的触控目标结论需在真机或 Compose 语义树中确认。
- 「动态骨架首帧直接显示、无 200ms 延迟」由页面状态分支静态推断，`DynamicViewModel` 的 `initialized` 切换时机未逐行追踪，可能存在外部延迟；需运行时确认。
- 三页均依赖 `app` 外壳处理导航栏 insets、NavDisplay 转场与返回栈；本报告未覆盖外壳，未验证边缘到边缘/IME 实际避让。
- 番剧/私信在真实装配路径下不可达内容态，其列表、详情、气泡、会话的视觉只在预览与测试夹具中有数据；`@Preview` 与 `Fake*` 中的示例数据不代表真实长文、超长昵称、多图、错误态的真实渲染。
- `T-07`（`animateScrollToItem` 对 Reduce Motion 的行为）依赖 Compose 自身对系统动画缩放的响应，结论为静态风险，未在真机 Reduce Motion 模式下验证。
- 对比度：未计算任何色对（如 `labelSmall` `onSurfaceVariant` on `surfaceContainerHighest`、`primary` 文字 on `surfaceContainerLow`、禁用态发送按钮上的 `onSurfaceVariant` 指示环）的 WCAG 比值；`D-03` 的选中色差异也需真机高对比度/单色模式确认。
