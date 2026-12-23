# 首页与搜索页 对比审计证据（home/search lane）

> 采集方式：2026-12-23 静态源码核对（未运行真机/模拟器，未截图）。下文数值均由 `dp` / `sp` / 常量、Material3 默认 token 与资源值直接读取；颜色以 token 名记录，动态取色运行时值不可预先写死。源码基线：`DESIGN.md`（2026-12-23 版本）、`docs/PRD.md`。
> 说明：Material3 默认 `Typography()` 提供 baseline + emphasized 30 个 style；`BilumeTypography` 当前直接使用 `Typography()`（`core/designsystem/.../BilumeTheme.kt:24`），因此本文引用的 `titleMediumEmphasized` 等字号/行高/字重为 Material3 1.5.0 默认值，`DESIGN.md:44-46` 所述中文校正并未在 `BilumeTypography` 中实现。

## 0. 共享基线与 token

| 属性 | 实测值 | 位置 |
|---|---|---|
| 宽度档位 | Compact <600dp；Medium 600–839；Expanded 840–1199；Large 1200–1599；XL ≥1600 | `core/designsystem/.../BilumeWidthClass.kt:52-59`；`DESIGN.md:68-78` |
| 页面水平边距 | Compact 16dp；其余 24dp | `BilumeWidthClass.kt:35-37`；`DESIGN.md:57` |
| 4dp 基线/间距 token | CompactHorizontal 16dp、RegularHorizontal 24dp、CardPadding 16dp、ListItemGap 12dp、SectionGap 24dp、TouchTarget 48dp、Icon 24dp | `core/designsystem/.../BilumeFeedback.kt:102-122` |
| 形状 token | `BilumeShapes = Shapes()`，即 Material3 默认：large 16dp、largeIncreased 20dp、extraLarge 28dp、medium 12dp、extraSmall 4dp | `BilumeTheme.kt:30`；`DESIGN.md:52-53`；`core/designsystem/src/test/.../BilumeContrastTest.kt:65-69` |
| 卡片默认 | `surfaceContainerLow`、`shapes.largeIncreased` 20dp、16dp 内边距；按压缩放 0.985；焦点 2dp `primary` 描边 | `core/designsystem/.../BilumeCard.kt:22,32,40-41,46-65,85`；`BilumeFocus.kt:38-39` |
| 按压/弹簧 | pressScale 0.985，非 Reduce Motion 用 `MotionScheme.fastSpatialSpec`，Reduce Motion 用 `snap()` | `core/designsystem/.../BilumeMotion.kt:218-251` |
| Reduce Motion | 全局 `ANIMATOR_DURATION_SCALE == 0`；过渡 150ms fade（`ReducedMotionFadeMillis = 150`） | `BilumeMotion.kt:19-29,49-55,111`；`DESIGN.md:140-168` |
| 骨架 | `surfaceContainerHigh`，900ms 脉动，alpha 1.0→0.6，Reverse；Reduce Motion 静态 | `core/designsystem/.../BilumeFeedback.kt:46-73` |
| 动态色 | 优先 `dynamicLight/DarkColorScheme`（API31+），否则 `#FB7299` 种子生成 light/dark scheme；三档对比度 harmonize | `BilumeTheme.kt:52-70`；`BilumeColor.kt:33-51,141-196` |
| 固定色 | 时长胶囊 `Color(0x99000000)` + 白字 | `core/ui/.../VideoCard.kt:229-240`；`DESIGN.md:37` |
| 错误/空状态容器 | `BilumeStateMessage`：Sunny 80dp 形状 + 40dp 图标 + `titleMediumEmphasized` 标题 + `bodyMedium` 描述；图标容器 empty=`surfaceContainerHigh`，error=`errorContainer`；Error 有 `liveRegion=Polite` | `core/designsystem/.../BilumeStateMessage.kt:87-91,98-160,176-188` |
| 状态页 | `StatusPage` 复用 `BilumeStateMessage`；Offline 用 `WifiOff`，Error/Empty 默认 `Warning`/`Inbox` | `core/ui/.../StatusPage.kt:27-108` |

---

## 1. 首页（Home）

### 1.1 页面构成清单

- 根容器：`BilumeSurface`（`surface`，fillMaxSize）→ `Box` → `Scaffold`（containerColor=`surface`，`contentWindowInsets = WindowInsets(0,0,0,0)`，有 topBar、无 bottomBar）→ `Column`（padding innerPadding）→ `HomeTabRow` + `AnimatedContent` Tab 内容；`BilumeSnackbarHost` 覆盖底部居中（`HomeScreen.kt:266-332`）。
- 顶栏：`HomeTopBar`（紧凑 `TopAppBar`，最小 64dp）→ 左 `BilumeIconButton(tonal=true, AccountCircle, contentDescription="我的")` → title 槽 `Box` → `HomeSearchPill`（56dp 圆角胶囊，最大宽 720dp，start padding 4dp）→ actions 12dp 占位（`HomeScreen.kt:344-383`）。
- 标签：`PrimaryTabRow`（`HomeTabRow`），默认 2 个 Tab：`推荐`、`热门`；选中 `titleSmallEmphasized`，未选 `titleSmall`（`HomeScreen.kt:431-463`；`HomeUiState.kt:53-54`；`HomeScreen.kt:161-163`）。
- 内容：`TabFeed` 使用 `PullToRefreshBox` 包 `Crossfade(FeedContentState)`，状态依次为 `Loading`（骨架）、`Error`（整页状态页）、`Empty`（空态）、`Content`（`FeedGrid`）（`HomeScreen.kt:469-553`）。
- feed 列表：`FeedGrid` 为 `LazyVerticalGrid(GridCells.Fixed(columns))`；首个 item 可为 `ContinueWatchingSection`（全宽 span）、`RefreshErrorBanner`（全宽 span）、视频卡、`FeedFooter`（全宽 span）（`HomeScreen.kt:595-693`）。
- 视频卡：`VideoCard` 两种形态：`VideoCardLayout.Grid`（网格，垂直卡）与 `VideoCardLayout.List`（Compact 行式，左图右文）；`VideoCardSkeleton` 同结构（`core/ui/.../VideoCard.kt:86-196`；`core/ui/.../Skeleton.kt:37-143`）。
- 继续观看：`ContinueWatchingSection` = 标题 + 横向 `LazyRow`，卡片 `ContinueWatchingCard`（`HomeScreen.kt:697-803`）。
- 列表尾：`FeedFooter`：加载更多（`BilumeLoading`）、加载更多失败（文案 + 重试）、到底（“没有更多了”）（`HomeScreen.kt:872-921`）。
- 底部提示：`BilumeSnackbarHost`，底部居中，水平页边距 + 垂直 12dp；刷新错误也走该 host（`HomeScreen.kt:185-198,327-332`）。

### 1.2 顶栏与搜索胶囊

| 属性 | 实测值 | 位置 |
|---|---|---|
| 顶栏类型/最小高 | `TopAppBar`，`heightIn(min = 64.dp)`；container/scrolled container 均为 `surface` | `HomeScreen.kt:108,344-356` |
| 头像入口 | `BilumeIconButton(tonal = true)` → M3 `FilledTonalIconButton`；图标 `AccountCircle` 24dp；contentDescription “我的”；48dp 最小触控目标由 M3 组件保证 | `HomeScreen.kt:358-364`；`BilumeButton.kt:104-130`；`BilumeIcon.kt:22-33` |
| 搜索胶囊外框 | 高 56dp；`CircleShape`；`surfaceContainerHigh`、`onSurfaceVariant`；`Surface(onClick)` | `HomeScreen.kt:109,391-403` |
| 搜索胶囊宽度 | `widthIn(max = 720.dp).fillMaxWidth()`；置于 title 槽，title 内 `padding(start = 4.dp)`；actions 末尾 12dp spacer | `HomeScreen.kt:109-113,368-381` |
| 搜索胶囊内布局 | Row 填满高度，水平 padding 24dp，图标-文字间距 12dp；Search 图标 24dp（`contentDescription = null`）；文本 `"搜索视频、UP 主"`，`bodyLarge`，`onSurfaceVariant`，单行省略 | `HomeScreen.kt:405-426` |
| 搜索胶囊按压/语义 | `BilumeMotion.pressScaleLayer` 0.985；语义 `role = Role.Button`，`contentDescription = "搜索视频、UP 主"`（与可见文字重复） | `HomeScreen.kt:391-401`；`BilumeMotion.kt:228-251` |
| 头像入口形状/描边 | `IconButtonDefaults.shapes()` 形状 morph，2dp `primary` focus border；48dp touch target | `BilumeButton.kt:113-128`；`BilumeFocus.kt:38-39` |
| 顶栏滚动色变 | 未变化（container/scrolled 同色） | `HomeScreen.kt:353-356` |

### 1.3 标签行（推荐 / 热门）

| 属性 | 实测值 | 位置 |
|---|---|---|
| 组件 | `PrimaryTabRow(selectedTabIndex = tabs.indexOf(selectedTab))`，fillMaxWidth | `HomeScreen.kt:438-440` |
| Tab 最小高度 | `heightIn(min = BilumeSpacing.TouchTarget)` = 48dp | `HomeScreen.kt:445-447` |
| 选中/未选颜色 | `selectedContentColor = primary`，`unselectedContentColor = onSurfaceVariant` | `HomeScreen.kt:448-449` |
| 文本样式 | 选中 `titleSmallEmphasized`；未选 `titleSmall`；单行省略 | `HomeScreen.kt:452-460` |
| 文本标签 | `推荐` / `热门` | `HomeScreen.kt:161-163` |
| Tab 内容切换 | `AnimatedContent(targetState=selectedTab)`；非 Reduce Motion：`defaultSpatialSpec` 横向滑动 `width/4` + `fastEffectsSpec` fade，forward 由 ordinal 决定；`SizeTransform(clip=false)`；Reduce Motion：150ms 交叉 fade | `HomeScreen.kt:289-308`；`BilumeMotion.kt:111` |
| 状态保留 | `rememberSaveableStateHolder().SaveableStateProvider(tab.key)` | `HomeScreen.kt:260,309-310` |

### 1.4 Feed 布局与数值

| 属性 | 实测值 | 位置 |
|---|---|---|
| 最大内容宽 | 1280dp（`FeedMaxWidth`） | `HomeScreen.kt:101,631-636` |
| 固定列数 | Compact 1、Medium 2、Expanded 3、Large 4、XL 5；`GridCells.Fixed`，不用 Adaptive | `HomeScreen.kt:132-139,631-632`；`HomeScreen/src/test/.../HomeLayoutTest.kt:9-16` |
| 列表内边距 | 内容区 `contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 12.dp)`（16/24dp 横向，12dp 纵向） | `HomeScreen.kt:637`；`BilumeWidthClass.kt:35-37` |
| 横/纵向间隔 | `horizontalArrangement`/`verticalArrangement = spacedBy(BilumeSpacing.ListItemGap)` = 12dp | `HomeScreen.kt:638-639` |
| feed 骨架 | `SkeletonGrid(columns, rows = if (columns == 1) 6 else 3)`；外宽 1280dp，横向 padding 16/24dp，纵向 12dp | `HomeScreen.kt:555-569` |
| feed 卡片形态 | 1 列时 `VideoCardLayout.List`，否则 `VideoCardLayout.Grid` | `HomeScreen.kt:671-676` |
| 骨架列布局 | `SkeletonGrid` 用 `Column`（非 Lazy）逐行排列，每行 `Row` + weight(1f)；列数 = 入参，行数默认 3 | `core/ui/.../Skeleton.kt:158-183` |
| 骨架 pulse | `BilumeSkeleton`：900ms，alpha 1.0→0.6，FastOutSlowInEasing，Reverse；Reduce Motion 静态；`graphicsLayer` alpha（不改布局） | `core/designsystem/.../BilumeFeedback.kt:46-73` |
| 骨架文字条 | 标题条高 = `lineHeight * 0.7`；两行；第二行宽度 0.7（Grid）/0.8（List）；meta 条高 = `labelMediumEmphasized.lineHeight * 0.75`；UP 占位宽 72dp、播放量占位 48dp | `core/ui/.../Skeleton.kt:96-143` |
| 骨架形状/颜色 | 封面 `shapes.medium`；标题/meta 条 `shapes.extraSmall`；卡片 `surfaceContainerHigh`（骨架默认色） | `Skeleton.kt:37-86`；`BilumeFeedback.kt:49` |
| 首屏加载态 | `FeedContentState.Loading` → `FeedSkeleton`（非滚动容器） | `HomeScreen.kt:489-510` |
| 刷新实现 | `PullToRefreshBox(isRefreshing = feed.refreshing, onRefresh = onRefresh)`；默认 indicator（未自定义） | `HomeScreen.kt:494-498` |
| 内容态切换 | `Crossfade(targetState = contentState)`；非 Reduce Motion `motionScheme.defaultEffectsSpec()`；Reduce Motion `tween(150)` | `HomeScreen.kt:482-503` |
| 视频计数分页触发 | `snapshotFlow` 取 `layoutInfo.visibleItemsInfo.lastOrNull()?.index`，减去 leading items（继续观看/错误条）后回调 `onVisibleItemChanged(index)`；distinctUntilChanged | `HomeScreen.kt:617-628` |
| 空态 | `StatusPageState.Empty(title="还没有内容", description="下拉刷新或稍后再试")`，`onRetry = null`，放在 `ScrollableStatus` 的 `LazyColumn` 内 | `HomeScreen.kt:529-536,576-590` |
| 整页错误 | `fullError != null` → `ScrollableStatus(fullError.toStatusPageState(), onRetry = onRetryRefresh)`；Error/Offline 文案来自 `AppError.toUiMessage()` | `HomeScreen.kt:512-527,940-953` |
| 行内刷新错误 | `inlineError`（保留旧条目时的刷新失败）→ `RefreshErrorBanner`，全宽 span，位于继续观看之后、视频卡之前 | `HomeScreen.kt:653-666` |
| 行内错误条 | `BilumeCard` 默认 `surfaceContainerLow`/`largeIncreased`；内边距 水平 16dp、垂直 4dp；Row 最小高 48dp；文本 `bodyMedium`、`error`、最多 2 行；重试用 `TextButton` + `labelLarge`，前间距 8dp | `HomeScreen.kt:836-870` |
| 加载更多 | `BilumeLoading()`（M3 `LoadingIndicator`），最小高 56dp，语义 `contentDescription = "正在加载更多"` | `HomeScreen.kt:872-891`；`BilumeFeedback.kt:34` |
| 加载更多失败 | 文案 “加载更多失败” `bodyMedium` `onSurfaceVariant` + 8dp + `TextButton("重试")` `labelLarge`；最小高 56dp | `HomeScreen.kt:893-906` |
| 到底 | “没有更多了” `labelMedium` `onSurfaceVariant`，最小高 48dp | `HomeScreen.kt:908-920` |
| 底部 snackbar | 底部居中，水平页边距 `horizontalPadding`，垂直 12dp | `HomeScreen.kt:327-332` |

### 1.5 视频卡（VideoCard）

| 属性 | 实测值 | 位置 |
|---|---|---|
| 外层卡片 | `BilumeCard(onClick)`：`color = Color.Transparent`、`shape = shapes.largeIncreased`（20dp）、`contentPadding = PaddingValues(0.dp)` | `VideoCard.kt:105-110,151-156` |
| 封面比例 | `16f / 10f`（16:10） | `VideoCard.kt:287-291` |
| 封面形状 | `shapes.medium`（12dp） | `VideoCard.kt:119-120,170-171` |
| 时长胶囊 | 右下角内缩 6dp；`DurationBadge`：`Color(0x99000000)` 底 + 白字；`SemanticBadge` 形状 `extraLarge`、文字 `labelSmallEmphasized` + tnum、内边距 水平 8dp/垂直 2dp；`seconds <= 0` 不渲染 | `VideoCard.kt:122-126,175-179,229-240`；`SemanticBadge.kt:32-40` |
| Grid 封面 | `targetWidth = 240.dp`（CDN 降采样档位） | `VideoCard.kt:120,291` |
| Grid 文本列 | 封面下 `padding(top = 8.dp)`；标题 `titleSmallEmphasized`、`onSurface`、minLines=2、maxLines=2、Ellipsis；标题与 meta 间 `Spacer(4.dp)` | `VideoCard.kt:129-139` |
| List 封面 | 宽 `136.dp`，`aspectRatio(16:10)` | `VideoCard.kt:161-165,289` |
| List 行布局 | Row `horizontalArrangement = spacedBy(12.dp)`、垂直居中；右侧 Column weight(1f)；标题 `titleMediumEmphasized`、minLines=2、maxLines=2；meta 间 `Spacer(4.dp)` | `VideoCard.kt:157-191`；`BilumeSpacing.ListItemGap` = 12dp |
| meta 行 | UP：`labelMediumEmphasized`、`onSurfaceVariant`、单行省略、weight(1f)；播放量：`bodySmallEmphasized` + `fontFeatureSettings = "tnum"`、`onSurfaceVariant`；间距 8dp | `VideoCard.kt:197-216` |
| 封面占位 | `surfaceContainerHigh` 底；图标 `OndemandVideo` / 失败 `Warning`，`onSurfaceVariant`；`contentDescription = null` | `VideoCard.kt:264-280` |
| 点击/焦点 | `BilumeCard(onClick = { onClick(data.id) })`，含 0.985 按压与 2dp primary 焦点描边 | `VideoCard.kt:103-110,149-156`；`BilumeCard.kt:46-65` |
| 时长角标可访问性 | `DurationBadge` 无 contentDescription；由卡片合并语义读取标题/时长（实际 TalkBack 结果未验证） | `VideoCard.kt:229-236` |

### 1.6 继续观看（Continue Watching）

| 属性 | 实测值 | 位置 |
|---|---|---|
| 显示条件 | `continueWatching.isNotEmpty()`；数据源最多 10 条；进度仅保留 `progressMs > 5s` 且 `progressFraction < 0.95`（且 durationMs > 0） | `HomeScreen.kt:606,618-629`；`HomeViewModel.kt:209-235,269-276` |
| 区块结构 | Column `spacedBy(8.dp)`：`HomeSectionTitle("继续观看")` + `LazyRow`（横间距 12dp） | `HomeScreen.kt:700-714` |
| 区块标题 | `titleMediumEmphasized`、`onSurface` | `HomeScreen.kt:725-735` |
| 卡片宽度 | Compact 300dp；非 Compact 340dp；不超过 `screenWidthDp - horizontalPadding*2`；由 `LocalConfiguration.screenWidthDp` 计算 | `HomeScreen.kt:102-103,142-150,698-699`；测试断言 320dp 屏得 288dp：`HomeLayoutTest.kt:25-32` |
| 卡片容器 | `BilumeCard(onClick)` 默认 `surfaceContainerLow` + `largeIncreased`；`contentPadding = BilumeSpacing.CardPadding`（16dp） | `HomeScreen.kt:741-748`；`BilumeCard.kt:40-41` |
| 卡片内部 | Row 间距 12dp、垂直居中；左侧封面 Box 宽 `128.dp`、`aspectRatio(16:10)`；封面 `shapes.medium`；时长角标内缩 6dp；右侧 Column weight(1f)、`spacedBy(4.dp)` | `HomeScreen.kt:749-775` |
| 标题 | `titleMediumEmphasized`、`onSurface`、minLines=2、maxLines=2、Ellipsis | `HomeScreen.kt:776-783` |
| UP 名 | `labelMedium`、`onSurfaceVariant`、maxLines=1、Ellipsis；空时回退 “继续观看” | `HomeScreen.kt:784-790` |
| 进度条 | 外层容器高度固定 `10.dp`（`ContinueWatchingProgressHeight`）；非 Reduce Motion 用 `LinearWavyProgressIndicator`，`primary` / `surfaceContainerHighest`；Reduce Motion 用 4dp 高 `LinearProgressIndicator` + `clip(shapes.extraSmall)` | `HomeScreen.kt:114,805-833` |
| 不显示百分比 | 没有“已看 XX%”文案；仅进度条 | `HomeScreen.kt:739-803`（无百分比文本） |

### 1.7 首页交互逻辑

| 交互 | 行为/目标 | 位置 |
|---|---|---|
| 点击头像 | `onProfile` → `onSelectDestination(NavigationDestination.PROFILE)` | `app/src/main/.../navigation/RootScreen.kt:40-45` |
| 点击搜索胶囊 | `onSearch` → `onOpenRoute(SearchRoute)` | `RootScreen.kt:43` |
| 点击视频/继续观看卡 | `onVideoClick(bvid)` → `safeVideoRoute`；无效时提示“视频链接无效”并打开视频页 | `RootScreen.kt:35-38,40-45` |
| 切换推荐/热门 | `viewModel.onTabSelected(tab)`；首次进入的 Tab 懒加载；已加载 Tab 保留列表；`SaveableStateProvider` 保留各 Tab 状态 | `HomeScreen.kt:310-320`；`HomeViewModel.kt:82-89,115-129` |
| 下拉刷新 | `PullToRefreshBox.onRefresh` → `viewModel.onRefresh(tab)` → pager.refresh()；成功后回到第一页；失败保留旧列表并显示 inline banner，无数据时显示整页错误 | `HomeScreen.kt:494-498`；`HomeViewModel.kt:91-96,157-177` |
| 重试 | 整页/行内错误 → `onRetryRefresh(tab)` → pager.retry()；snackbar 的“重试”同样调用该入口；加载更多失败 → `onRetryLoadMore(tab)` | `HomeScreen.kt:185-198,512-527,653-666,836-870,893-906`；`HomeViewModel.kt:98-110` |
| 分页预取 | 最后一个可见 item 索引变化（扣除 leading 项）→ `onVisibleItemChanged(tab,index)` → pager.onVisibleIndexChanged；预取距离由分页器决定（PRD HOME-03 要求最后 8 项预取） | `HomeScreen.kt:617-628`；`HomeViewModel.kt:109-113`；`docs/PRD.md:75-76` |
| Snackbar | `viewModel.messages` 每次新 refreshError 触发 `showSnackbar("${title}，${description}", actionLabel = "重试" 若 canRetry, duration = Long)`；ActionPerformed 时调用 `onRetryRefresh` | `HomeScreen.kt:185-198`；`HomeViewModel.kt:140-150` |
| 滚动/刷新并行 | 刷新在 `PullToRefreshBox` 内进行，不阻塞滚动；Tab 切换用 `AnimatedContent` | `HomeScreen.kt:289-308,494-503` |
| 返回 | 首页无 `BackHandler`；系统返回由 Navigation3 处理 | `HomeScreen.kt` 全文无 BackHandler |
| 键盘/焦点 | `BilumeCard`/按钮提供 focus border；首页无显式 `bilumeInitialFocus`、无快捷键处理；Tab 可通过键盘聚焦（M3 默认） | `BilumeCard.kt:61-65`；`HomeScreen.kt` 无相关调用 |

### 1.8 首页偏差/问题（对照 DESIGN.md 与 PRD）

1. **搜索胶囊高度文档冲突且实现取 56dp**：`DESIGN.md:86`（首页 feed 章节）与 `docs/PRD.md:81`（HOME-09）写 48dp；`DESIGN.md:178` 写 56dp；实现 `HomeSearchPillHeight = 56.dp`（`HomeScreen.kt:109`）。需确认以 56dp 为准并修订前两处或反之。
2. **视频卡容器形状与设计文档不一致**：`DESIGN.md:86`、`docs/PRD.md:78`（HOME-06）要求视频卡 `BilumeCard` 用 `shapes.large`（16dp）；实现 Grid/List 均用 `shapes.largeIncreased`（20dp），骨架同值（`VideoCard.kt:108,154`；`Skeleton.kt:45,67`）。另 `DESIGN.md:54` 默认卡片为 `largeIncreased`，文档内部需统一。
3. **List 行元信息字重超出规范**：`DESIGN.md:86` 要求列表行 UP `labelMedium`、播放量 `bodySmall`（tabular）；实现为 `labelMediumEmphasized` 与 `bodySmallEmphasized`（`VideoCard.kt:205,213`）。Continue Watching 的 UP 使用 `labelMedium`（`HomeScreen.kt:785`），同一首页两种 UP 样式。
4. **Grid 标题样式与列表/规范口径不同**：List 标题为 `titleMediumEmphasized`（符合 `DESIGN.md:86`），Grid 标题为 `titleSmallEmphasized`（`VideoCard.kt:132,183`）；`DESIGN.md` 未明确 Grid 标题字阶，但若按同一 feed 卡片语法，差异需确认。
5. **继续观看进度条高度/形态偏离 “4dp 进度条”**：`DESIGN.md:86` 写 4dp 进度条；实现常驻容器 10dp，默认用 M3 Expressive `LinearWavyProgressIndicator`（`HomeScreen.kt:114,812-830`），仅 Reduce Motion 下退回 4dp 直线进度（`:816-823`）。实际绘制波浪厚度受库默认值影响，需真机核对。
6. **空态没有重试/行动按钮**：`DESIGN.md:186` 要求空/错/离线为 40dp 图标 + 标题 + 可行动文案 + 重试/行动按钮；首页空态 `onRetry = null`（`HomeScreen.kt:530-535`），只有“下拉刷新或稍后再试”文案，没有可点击按钮；在无滚动/不可下拉场景（初始空数据）可行动性弱。
7. **错误 CTA 组件不统一且弱化**：首页行内错误与加载更多失败使用裸 `TextButton` + `labelLarge`（`HomeScreen.kt:859-864,899-904`），未走 `BilumeButton`（Secondary 应有 `FilledTonalButton` + `labelLargeEmphasized` + shapes morph + focus border，见 `BilumeButton.kt:48-77`）；搜索结果与提示条则用 `BilumeButton`（`SearchScreen.kt:886-891,933-938`）。
8. **刷新失败重复提示**：每次 refreshError 都发 snackbar（`HomeScreen.kt:185-198`），同时列表有 inline banner（`:653-666`）或整页错误（`:512-527`）。`DESIGN.md:191` 规定“瞬时失败或可撤销操作用 Snackbar；持续错误用页内 inline banner”，当前同一错误两处同时出现。
9. **搜索胶囊重复语义**：`HomeSearchPill` 在 Surface 上设置 `contentDescription = "搜索视频、UP 主"`，内部又有同文案 Text（`HomeScreen.kt:397-401,418-421`）。TalkBack 可能重复朗读或覆盖子文本；需真机验证（无合并语义显式声明）。
10. **骨架不可滚动与刷新指示**：Loading 态 `FeedSkeleton` 直接是 `Column`/`SkeletonGrid`（非滚动容器，`HomeScreen.kt:555-569`；`Skeleton.kt:158-183`），加载中无法通过下拉触发刷新；`DESIGN.md:154` 要求 `PullToRefreshBox` + M3e LoadingIndicator 且 200ms 内不闪现指示器，代码未自定义 indicator 或 200ms 门控（依赖库默认，未验证）。
11. **字体规范未落到实现**：`BilumeTypography = Typography()`（`BilumeTheme.kt:24`），`DESIGN.md:44-45` 的中文权重大写/lineHeight 1–2sp/letterSpacing=0 修正未实现；影响首页与搜索所有 `Emphasized` 文本。
12. **继续观看卡 minLines=2 强制占两行**：`HomeScreen.kt:779-780` 对短标题也保留两行高度；若追求紧凑可考虑仅 maxLines=2（属设计取舍，非硬性违规）。
13. **Search pill 不支持键盘/焦点入内**（首页整体无显式初始焦点），且顶栏 `TopAppBar` 在宽屏时胶囊左对齐（Box CenterStart，`:368-378`），与 720dp 最大宽居中无关；需与设计稿确认宽屏对齐。

---

## 2. 搜索页（Search）

### 2.1 页面构成清单

- 根容器：`Scaffold(contentWindowInsets = WindowInsets.safeDrawing)`（未显式 containerColor，取 Scaffold 默认 = `background`）→ `Column(fillMaxSize + padding(innerPadding) + consumeWindowInsets(innerPadding) + imePadding())`（`SearchScreen.kt:200-212`）。
- 搜索栏：顶部 Box（水平页边距 16/24dp、垂直 8dp，Center 对齐）→ `SearchField`：`Row(widthIn max 720dp, fillMaxWidth)` = `BilumeIconButton(ArrowBack)`（48dp）+ 4dp + `Surface(CircleShape, 56dp, surfaceContainerHigh)` 内含 Search 图标、BasicTextField、可选清除按钮（`SearchScreen.kt:213-227,275-367`）。
- 内容区（weight 1，TopCenter）：`showingResults` → `SearchResults`；`showHistory` → `SearchHistory`；否则 → `SearchSuggestions`（`SearchScreen.kt:229-263`）。
- 搜索历史：`SearchHistory` 空历史 → `StatusPage` Empty；否则 `LazyColumn`（最大宽 720dp、垂直 padding 8dp、item 间距 8dp）含 “搜索历史” 标题行（最小 48dp + 右侧 “清空” Secondary 按钮）与 `HistoryRow` 列表（`SearchScreen.kt:370-477`）。
- 搜索建议：`SearchSuggestions` 为 `LazyColumn`（最大宽 720dp、垂直 padding 8dp、间距 8dp）：首项“搜索“query””直达卡（secondaryContainer），其后（有建议时）一个标题（文案 “历史记录”）与若干建议卡（`SearchScreen.kt:479-577`）。
- 结果页：`SearchResults` = 顶部 `PrimaryTabRow`（综合/视频/用户，最小 48dp）+ 内容 Box：加载 `StatusPage Loading`、初始错误 `StatusPage Error/Offline`、空 `StatusPage Empty`、否则 `SearchResultGrid`（`SearchScreen.kt:579-681`）。
- 结果网格：Video 用 `VideoCard`（columns==1 时 List，否则 Grid）；User 行用 `UserRow`（卡片内 48dp 头像、昵称高亮、等级徽标、签名、粉丝/投稿 meta）；底部 `ResultsFooter`（`SearchScreen.kt:683-907`）。
- 清空历史对话框：`AlertDialog`（extraLarge，surfaceContainerHigh，headlineSmallEmphasized 标题，bodyMedium 正文，Destructive 确认，TextButton 取消）（`SearchScreen.kt:978-1040`）。

### 2.2 搜索框（SearchField）

| 属性 | 实测值 | 位置 |
|---|---|---|
| 外层 Row 最大宽 | `widthIn(max = 720.dp)` + `fillMaxWidth` | `SearchScreen.kt:96,289-293` |
| 返回按钮 | `BilumeIconButton(ArrowBack, contentDescription="返回")`，默认 48dp 触控目标；后接 `Spacer(4.dp)` | `SearchScreen.kt:295-300` |
| 搜索框容器 | `Surface(weight 1f, height 56.dp, CircleShape, surfaceContainerHigh)`；无 clickable | `SearchScreen.kt:98,301-308` |
| 内边距 | 聚焦时 水平 12dp；未聚焦 24dp；query 非空时 end = 0dp（让位清除按钮）；start 始终为 fieldPadding | `SearchScreen.kt:100-101,283-287,310-316` |
| 图标/占位 | Search 图标 24dp，`onSurfaceVariant`，contentDescription null；后接 12dp | `SearchScreen.kt:317-322` |
| 输入框 | `BasicTextField` weight(1f) fillMaxHeight，singleLine；`textStyle = bodyLarge` 且颜色 `onSurface`；cursorBrush = `primary`；`ImeAction.Search`；`KeyboardActions(onSearch = onSearch)` | `SearchScreen.kt:323-343` |
| 输入框语义 | `.semantics { contentDescription = "搜索" }`；空 query 时显示占位 Text “搜索” `bodyLarge` `onSurfaceVariant` | `SearchScreen.kt:331,344-357` |
| 清除按钮 | query 非空时显示 `BilumeIconButton(Close, contentDescription="清除搜索内容")` | `SearchScreen.kt:358-365` |
| 自动聚焦 | 首次组合 `LaunchedEffect(Unit)`：`focusRequester.requestFocus()` + `keyboard?.show()`；用 `rememberSaveable autoFocused` 只做一次；不区分输入模式（触屏/键鼠） | `SearchScreen.kt:131-137` |
| 状态栏/IME insets | Scaffold `WindowInsets.safeDrawing`；Column `consumeWindowInsets(innerPadding)` + `imePadding()` | `SearchScreen.kt:201-210` |

### 2.3 搜索历史

| 属性 | 实测值 | 位置 |
|---|---|---|
| 空历史 | `StatusPage(StatusPageState.Empty(title="暂无搜索历史", description="搜索视频或用户后，记录会显示在这里", icon=History))`；无行动按钮 | `SearchScreen.kt:377-388` |
| 容器 | Box `padding(horizontal = horizontalPadding)`，TopCenter；LazyColumn `widthIn(max=720dp).fillMaxSize()` | `SearchScreen.kt:390-399` |
| 列表间距 | `contentPadding = PaddingValues(vertical = 8.dp)`；`verticalArrangement = spacedBy(8.dp)` | `SearchScreen.kt:398-399` |
| 标题行 | Row 最小高 48dp；“搜索历史” `titleMediumEmphasized`、`onSurfaceVariant`、weight(1f)；“清空” `BilumeButton(Secondary)` | `SearchScreen.kt:403-417` |
| 历史行卡片 | `BilumeCard(onClick)`；`shape = shapes.largeIncreased`；`color = surfaceContainerLow`；`contentPadding = PaddingValues(start=16,end=4,top=4,bottom=4)` | `SearchScreen.kt:445-452` |
| 历史行内部 | Row 最小高 48dp，垂直居中；History 图标 24dp、`onSurfaceVariant`；间距 12dp；文本 `titleMediumEmphasized`、`onSurface`、maxLines=1、Ellipsis、weight(1f)；尾部删除 `BilumeIconButton(Delete, contentDescription="删除历史记录：$query")` | `SearchScreen.kt:453-474` |
| 行点击 | 整卡可点 → `onHistoryClick(query)` → ViewModel 设置 query 并立即提交 + 记录历史 | `SearchScreen.kt:447`；`SearchViewModel.kt:108-115,171-206` |

### 2.4 搜索建议

| 属性 | 实测值 | 位置 |
|---|---|---|
| 容器 | Box `padding(horizontal = horizontalPadding)`；LazyColumn `widthIn(max=720dp)`、垂直 padding 8dp、间距 8dp | `SearchScreen.kt:489-501` |
| 直达搜索卡 | `BilumeCard(onClick=onSearch)`，`color=secondaryContainer`，`shape=largeIncreased`，内边距 水平 16dp/垂直 12dp；内 Row 最小高 48dp；Search 图标 24dp `onSecondaryContainer`；间距 12dp；文本 `"搜索“${trimmedQuery}”"`，`titleMediumEmphasized`、`onSecondaryContainer`、maxLines=2、Ellipsis | `SearchScreen.kt:502-528` |
| 建议分组标题 | 仅在建议非空时出现；文本 **“历史记录”**（与建议语义不符），`titleMediumEmphasized`、`onSurfaceVariant`，padding top 8dp/start 4dp | `SearchScreen.kt:529-538` |
| 建议行 | `BilumeCard(onClick)`，`surfaceContainerLow`、`largeIncreased`，内边距 16dp/12dp；内 Row 最小高 48dp；History 图标 24dp、`onSurfaceVariant`；12dp；`HighlightedText`（`titleMediumEmphasized`、`onSurface`、maxLines=1、weight(1f)） | `SearchScreen.kt:539-576` |
| 命中高亮 | `HighlightedText`：命中片段 `SpanStyle(color = primary, fontWeight = SemiBold)`；未命中普通文本；`highlightSegments` 为大小写不敏感字面匹配 | `SearchScreen.kt:945-976`；`SearchHighlight.kt:36-57` |
| 建议来源/时机 | 仅本地历史过滤：`history.filter { contains(query) }`、distinct、最多 8 条；输入后 300ms 去抖触发；不发网络请求 | `SearchViewModel.kt:69-89,308-317,321,327` |

### 2.5 结果页（Tabs / 网格 / 用户行）

| 属性 | 实测值 | 位置 |
|---|---|---|
| 结果 Tab | `SearchTab`：综合/视频/用户（按 `ordinal` 排列），`PrimaryTabRow(selectedTabIndex = selectedTab.ordinal)`，置于 Box 内（左右 page padding），`widthIn(max = maxWidth).fillMaxWidth()` | `SearchUiState.kt:9-13`；`SearchScreen.kt:601-613` |
| Tab 最大宽 | Video/All 结果 1280dp；User 结果 720dp（`ReadingMaxWidth`） | `SearchScreen.kt:96-98,598,605-609` |
| Tab 最小高/文字 | 最小高 48dp；选中 `titleSmallEmphasized` + `primary`；未选 `titleSmall` + `onSurfaceVariant`；maxLines=1 | `SearchScreen.kt:614-636` |
| 列数 | 基础值 Compact 1、Medium 2、Expanded/Large/XL 3；User Tab 强制 1 列 | `SearchScreen.kt:590-596` |
| 网格最大宽 | All/Video 1280dp；User 720dp | `SearchScreen.kt:97-98,598,706-710` |
| 网格内边距/间距 | 水平 16/24dp、垂直 12dp；横/纵 spacing 12dp（`BilumeSpacing.ListItemGap`） | `SearchScreen.kt:721-727` |
| 结果项布局 | `items(results, key = item.key)`；Video 在 columns>1 时 span 1，否则 full span；User 始终 full span；`VideoCard(layout = List if columns==1 else Grid)`；User 用 `UserRow`，外包 Box 居中并 `widthIn(max=720dp)` | `SearchScreen.kt:730-775` |
| 结果滚动复位 | `LaunchedEffect(state.selectedTab, state.submittedQuery) { gridState.scrollToItem(0) }` | `SearchScreen.kt:701-703` |
| 分页触发 | 同首页：snapshotFlow 最后可见 index，扣 header（banner）后回调 `onListScrolled`，distinctUntilChanged | `SearchScreen.kt:704-716` |
| 初始加载 | `isInitialLoading` → `StatusPage(StatusPageState.Loading)` 全屏 | `SearchScreen.kt:648-651` |
| 初始错误 | `initialError` → `StatusPage(error.toStatusPageState(), onRetry=onRetry)`；Offline 使用 WifiOff；Error 默认 Warning | `SearchScreen.kt:653-658,1045-1061` |
| 空结果 | `StatusPage(Empty(title="没有找到相关结果", description=按 Tab 变化))`，无行动按钮 | `SearchScreen.kt:660-665,1063-1067` |
| 结果内错误条 | `bannerError = refreshError.takeIf(results.isNotEmpty())`；full span；`BilumeCard(color=errorContainer, contentPadding=16/12)`；文本 `bodyMedium` `onErrorContainer`；重试 `BilumeButton(Secondary)`，间距 8dp | `SearchScreen.kt:693-699,724-729,912-943` |
| 用户行卡片 | `BilumeCard(onClick)`，`heightIn(min=72dp)`，`shape=largeIncreased`，`surfaceContainerLow`，padding 水平 16dp/垂直 12dp | `SearchScreen.kt:790-801` |
| 用户行内容 | `UserAvatar(size=48dp)` + 12dp；Column weight(1f)：昵称高亮 `titleMediumEmphasized`、`onSurface`、max1（weight(1f, fill=false)）+ 6dp + `LevelBadge`（若 level>0）；签名高亮 `labelMediumEmphasized`、`onSurfaceVariant`、max2、top 2dp；meta `labelMediumEmphasized` + tnum、`onSurfaceVariant`、max1、top 2dp；meta 格式：“{粉丝}粉丝 · {投稿}投稿”或“{粉丝}粉丝” | `SearchScreen.kt:802-856`；`UserAvatar.kt:40-90`；`SemanticBadge.kt:46-58` |
| 头像 | 48dp 圆形；加载中/失败 tonal `surfaceContainerHigh` 占位（首字或 Person/Warning 图标） | `UserAvatar.kt:58-90` |
| 加载更多 footer | loading：`BilumeLoading()`，最小高 56dp，**无 contentDescription**；失败：“加载更多失败” + `BilumeButton(Secondary,"重试")`，最小高 56dp；到底：“没有更多了” `labelMedium`，最小高 48dp；其余 Spacer(0) | `SearchScreen.kt:860-907` |

### 2.6 清空历史对话框

| 属性 | 实测值 | 位置 |
|---|---|---|
| 组件/形状/容器 | `AlertDialog`；`shape = shapes.extraLarge`（28dp）；`containerColor = surfaceContainerHigh`；title/text 色 `onSurface`/`onSurfaceVariant` | `SearchScreen.kt:995-1010` |
| 标题 | “清空搜索历史”，`headlineSmallEmphasized` | `SearchScreen.kt:982-990,1011-1015` |
| 正文 | “将删除全部搜索记录，此操作无法撤销。”，`bodyMedium` | `SearchScreen.kt:990-991,1016-1021` |
| 确认 | `BilumeButton(style=Destructive)`，文案 “清空” → OutlinedButton + error content + shapes morph | `SearchScreen.kt:1022-1027`；`BilumeButton.kt:79-90` |
| 取消 | `TextButton` + `labelLargeEmphasized` “取消” | `SearchScreen.kt:1028-1032` |
| 显示条件 | `state.showClearHistoryDialog`（仅历史非空时 `onRequestClearHistory` 置 true） | `SearchScreen.kt:267-273`；`SearchViewModel.kt:122-134` |

### 2.7 搜索页交互逻辑

| 交互 | 行为/目标 | 位置 |
|---|---|---|
| 进入页面 | 首次组合自动 focus 搜索框并弹出键盘（不区分输入模式） | `SearchScreen.kt:131-137` |
| 系统返回 | `BackHandler`：若 IME 可见 → `clearFocus` + `hide`；否则 `onBack()` | `SearchScreen.kt:140-147` |
| 顶栏返回箭头 | 直接 `onBack()`，不先收起键盘 | `SearchScreen.kt:153-155,295-299` |
| 输入变化 | `onQueryChange`：取消去抖，清空建议；若 query 为空且有 submitted/results 则清结果；非空 300ms 后从历史计算 ≤8 条建议 | `SearchScreen.kt:324-325`；`SearchViewModel.kt:69-89` |
| IME 搜索 | `ImeAction.Search` → `onSearch()`；回调中 `viewModel.onSearch()` + 清焦点 + 隐藏键盘 | `SearchScreen.kt:153-158,341-342`；`SearchViewModel.kt:94-96,171-206` |
| 清除输入 | 清除按钮 → `viewModel.onClearQuery()` + 重新 focus + 显示键盘；清 submitted/results/pager | `SearchScreen.kt:160-164,358-365`；`SearchViewModel.kt:98-106,206-225` |
| 点击历史/建议 | 设置 query，立即提交（submit）：写入历史、取消旧 pager、重置到综合 Tab、开始刷新；历史点选同样重新写入历史 | `SearchViewModel.kt:108-115,171-206` |
| 删除单条历史 | 删除按钮 → `dataSource.deleteHistory(query)`；历史列表来自 Flow | `SearchViewModel.kt:117-120`；`SearchScreen.kt:468-472` |
| 清空历史 | 点击 “清空” → 弹 AlertDialog；确认 → `dataSource.clearHistory()`；取消仅关闭 | `SearchViewModel.kt:122-134`；`SearchScreen.kt:978-1039` |
| 切换结果 Tab | `onTabSelected(tab)`：若相同则忽略；重置 results/分页状态并 bindPager 并刷新；滚动 `scrollToItem(0)` | `SearchViewModel.kt:136-154`；`SearchScreen.kt:621-623,701-703` |
| 点击视频结果 | `onVideoClick(bvid)` → `openVideo(bvid, null, 1)` → 视频路由 | `SecondaryScreen.kt:64-69` |
| 点击用户结果 | `onUserClick(mid)` → 若 mid > 0 打开 `UserSpaceRoute(mid)` | `SecondaryScreen.kt:68` |
| 分页滚动 | 网格最后可见 index → `onListScrolled` → `currentPager.onVisibleIndexChanged(index)`；预取距离由分页器 | `SearchScreen.kt:704-716`；`SearchViewModel.kt:156-160` |
| 错误重试 | 初始错误 → `onRetry` → currentPager.retry()；行内错误/加载更多失败 → 对应 retryLoadMore | `SearchViewModel.kt:162-169`；`SearchScreen.kt:653-658,912-943,860-897` |
| 返回保留 | 返回后由 Navigation3 路由栈保留 SearchViewModel（`viewModel(key="route:search")`），输入与结果保留（依赖 Nav3 栈） | `SecondaryScreen.kt:60-69`；`docs/PRD.md:146` |

### 2.8 搜索页偏差/问题（对照 DESIGN.md 与 PRD）

1. **建议分组标题错写为“历史记录”**：建议列表的 header 文案为 `"历史记录"`（`SearchScreen.kt:532-534`），与上方搜索历史区分不清；建议应为“搜索建议”或直接省略该标题。
2. **列表项间距 8dp 不符设计基线**：`DESIGN.md:57` 规定列表项间距 12dp；`SearchHistory` 与 `SearchSuggestions` 的 `LazyColumn` 均用 `verticalArrangement = spacedBy(8.dp)` 且 `contentPadding vertical 8dp`（`SearchScreen.kt:398-399,494-495`）。首页 feed 已用 12dp（`HomeScreen.kt:638-639`），同一 App 两种密度。
3. **隐藏键盘的返回行为不一致**：系统返回先收键盘，再按一次才退出（`SearchScreen.kt:140-147`）；搜索框左侧返回箭头直接 `onBack()`（`:295-299,153-155`），键盘可见时点箭头会直接离开搜索页。另 `BackHandler` 自定义拦截可能与 Navigation3 预测返回动画冲突（DESIGN 预测返回要求见 `DESIGN.md:146-148,155`；未实测）。
4. **自动聚焦/IME 对所有输入模式生效**：进入即 `requestFocus + keyboard.show`（`SearchScreen.kt:131-137`），未按 `BilumeFocus.kt:63-88` 的 `bilumeInitialFocus` 仅在键盘输入模式请求焦点；触屏进入即弹 IME 符合 PRD SRCH-01，但硬件键盘/大屏场景需确认。
5. **搜索框空白区域不可点击聚焦**：`Surface` 仅包裹外观，未设置 `onClick`/focus 触发（`SearchScreen.kt:301-308`）；只有 BasicTextField 自身区域可获焦，前侧 24dp padding + 搜索图标（未聚焦时）不响应点击聚焦。信息架构上对触屏用户不直观。
6. **搜索框重复语义风险**：BasicTextField 自带 editable text/value 语义，同时 `.semantics { contentDescription = "搜索" }`（`SearchScreen.kt:331`），且空 query 下可见占位 Text 也写 “搜索”（`:346-348`）；TalkBack 可能重复朗读 “搜索”。需真机确认。
7. **加载更多无 a11y 描述**：搜索页 `BilumeLoading()` 无 `contentDescription` 或 liveRegion（`SearchScreen.kt:870-878`），而首页对应实现有 `"正在加载更多"`（`HomeScreen.kt:885-887`）；DESIGN 要求进度/加载可读（`DESIGN.md:195-197`）。
8. **错误展示风格与首页不统一**：首页 inline 错误是 `surfaceContainerLow` 卡片 + `error` 色文字（`HomeScreen.kt:836-870`）；搜索行内错误是 `errorContainer` 卡片 + `onErrorContainer` 文字（`SearchScreen.kt:912-943`）。两者都用于可重试的非阻塞错误，视觉语言不统一（`DESIGN.md:197` 仅规定“错误只在 error”；未细化 banner 形式）。
9. **结果网格在 Expanded/Large/XL 封顶 3 列**：`SearchScreen.kt:590-596` 三档均为 3 列；首页对应宽度为 3/4/5 列（`HomeScreen.kt:132-139`）。`DESIGN.md` 未规定搜索结果列数，但若搜索复用 feed 布局语法，大屏会显得过宽/稀疏；需设计确认。
10. **搜索框聚焦时 padding 12dp/24dp 切换导致内容水平跳动**：聚焦切换内边距（`SearchScreen.kt:100-101,283-287`），文本起点横移 12dp；这是 DESIGN 明确要求（`DESIGN.md:178`），但未做过渡动画，输入时视觉跳变（符合“只改状态”原则，需注意不要额外加动画）。
11. **搜索历史/建议空态无行动按钮**：`StatusPageState.Empty` 无 `actionLabel`（`SearchScreen.kt:377-388,660-665`），与 DESIGN 空态行动按钮建议存在缺口；首次进入时用户只能点搜索框输入（且框已自动聚焦）。
12. **结果 Tab 文本颜色硬编码为 `primary`/`onSurfaceVariant`**：Tab 的 `selectedContentColor`/`unselectedContentColor` 未设置，改为在 Text 上显式 `color`（`SearchScreen.kt:621-628`）；M3 PrimaryTabRow 默认即 primary/onSurfaceVariant，效果一致但绕过了 Tab API、且 M3E 可能对选中态用 `onSurface` 等 token（check）。
13. **历史/建议 `BilumeButton` 的“清空”在标题行**：Secondary button 高度 48dp 可能撑高 header，且与标题并排在窄屏/大字体下可能挤压（标题 weight(1f) 可省略但未设 maxLines，`SearchScreen.kt:403-417`）。
14. **用户行 meta 用 `labelMediumEmphasized`（DESIGN 元信息为 `labelMedium`）**：`SearchScreen.kt:831,840`；首页列表元信息也使用 Emphasized（见首页第 3 点），属全局一致性问题。

---

## 3. 审计线索清单（按优先级）

1. **搜索胶囊 48 vs 56dp 的文档冲突**：`DESIGN.md:86` / `docs/PRD.md:81` 写 48dp，`DESIGN.md:178` 与实现 `HomeScreen.kt:109` 为 56dp；明确一个值并同步文档、预览与测试。
2. **视频卡 `shapes.large` vs `largeIncreased`**：`DESIGN.md:86`、`docs/PRD.md:78` 要求 16dp，实现 `VideoCard.kt:108,154` 与 `Skeleton.kt:45,67` 用 20dp；影响所有首页/搜索视频卡及骨架。
3. **中文排版修正是空壳**：`BilumeTheme.kt:24` 仅 `Typography()`，`DESIGN.md:44-46` 的中文专用 weights/lineHeight/letterSpacing 未实现；用字体缩放测试核对标题/元信息换行。
4. **搜索建议标题文案错误**：`SearchScreen.kt:532-534` 建议列表标题写 “历史记录”；建议新增预览/截图 gate 覆盖。
5. **搜索页列表间距 8dp 违背 12dp 基线**：`SearchScreen.kt:398-399,494-495`；与 `HomeScreen.kt:638-639` 不一致。
6. **错误/重试组件分裂**：首页 `TextButton` + `labelLarge`（`HomeScreen.kt:859-864,899-904`）vs 搜索 `BilumeButton(Secondary)`（`SearchScreen.kt:886-891,933-938`）；且首页同一错误同时 snackbar + banner/整页（`HomeScreen.kt:185-198,512-527,653-666`）。
7. **继续观看进度条：10dp 波浪 vs 4dp 直线**：`DESIGN.md:86` 写 4dp；`HomeScreen.kt:114,805-833` 常驻 10dp，Reduce Motion 才 4dp；真机测量视觉厚度与对比度。
8. **无障碍语义缺口/重复**：搜索加载更多无描述（`SearchScreen.kt:870-878`），首页搜索胶囊重复 contentDescription（`HomeScreen.kt:397-401`），搜索框 contentDescription 与占位重复（`SearchScreen.kt:331,346-348`）；用 TalkBack 走查验证。
9. **返回/IME 不一致与预测返回**：系统返回先收键盘（`SearchScreen.kt:140-147`），返回箭头直接退出（`:295-299`）；确认是否破坏 Navigation3 预测返回动画。
10. **结果网格大屏列数封顶 3**：`SearchScreen.kt:590-596` vs 首页 4/5 列（`HomeScreen.kt:132-139`）；确认搜索在大屏是否应遵循相同列数阶梯。
11. **空态缺少行动按钮**：首页空态 `onRetry=null`（`HomeScreen.kt:530-535`）、搜索历史/结果空态无 actionLabel（`SearchScreen.kt:377-388,660-665`）；对照 `DESIGN.md:186`。
12. **搜索框点击区域**：只有输入框本体可聚焦，图标/内边距不可点（`SearchScreen.kt:301-322`）；触屏可用性走查。

---

## 4. 覆盖与残余风险

- 覆盖范围：`feature/home/src/main/kotlin/app/bilume/feature/home/HomeScreen.kt` 全部页面代码（常量、HomeScreen、HomeTopBar、HomeSearchPill、HomeTabRow、TabFeed、FeedSkeleton、ScrollableStatus、FeedGrid、ContinueWatchingSection、HomeSectionTitle、ContinueWatchingCard、ContinueWatchingProgress、RefreshErrorBanner、FeedFooter）；`VideoCard.kt`、`Skeleton.kt`、`StatusPage.kt`、`SemanticBadge.kt`、`UserAvatar.kt`、`BilumeStateMessage.kt`、`BilumeCard.kt`、`BilumeMotion.kt`、`BilumeButton.kt`、`BilumeFeedback.kt`、`BilumeWidthClass.kt`、`BilumeTheme.kt`、`BilumeColor.kt`、`UiMessage.kt`；`feature/search` 的 `SearchScreen.kt`、`SearchUiState.kt`、`SearchViewModel.kt`、`SearchHighlight.kt`、`SearchPreviews.kt`；根导航 `RootScreen.kt`、`SecondaryScreen.kt`。
- 未运行真机/模拟器，以上无截图像素证据；对比度、实际字号渲染、动态色实际色值、M3 库内部的 PullToRefresh 默认 indicator 行为、TalkBack 实际朗读顺序均未验证。
- 残余风险：`BilumeTypography()` 的 Material3 1.5.0 默认 emphasized 权重与 `DESIGN.md` 中文修正的差值仅在设备渲染时可确认；`HomePreviews`/`SearchPreviews` 只覆盖部分宽度/状态（Home 412–1700dp 多状态；Search 360/700/1000dp，含空/错/加载/清空对话框）。

### 可复现命令

```bash
# 静态核对范围
wc -l feature/home/src/main/kotlin/app/bilume/feature/home/*.kt \
      feature/search/src/main/java/app/bilume/feature/search/*.kt

# 关键 token/数值
grep -n "HomeSearchPillHeight\|ContinueWatchingProgressHeight\|VideoCardDimens\|shapes.largeIncreased\|Typography()" \
  feature/home/src/main/kotlin/app/bilume/feature/home/HomeScreen.kt \
  core/ui/src/main/java/app/bilume/core/ui/VideoCard.kt \
  core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeTheme.kt
```
