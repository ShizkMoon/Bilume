# Lane: 视频页（feature/video、core/danmaku-ui、core/player-media3 UI 部分）

审计日期：2026-12-23。方法：静态读取源码与 DESIGN.md 基线，未上机截图；所有数值来自代码常量与 Composable 参数。带「推导」的数值按代码常量计算，需真机复核。

规范基线（DESIGN.md）：

- 视频页 v3 目标：`DESIGN.md:95-138`（单列“播放器→48dp 二级标签→横向 pager”；双栏左舞台 + 右面板 `clamp(360dp,34%,460dp)`；三页互斥；评论与推荐不同页）
- 播放器内部：`DESIGN.md:161`、`183`（chrome 组成、3s 自动隐藏、150ms 淡入淡出、键鼠隐藏中央按钮）
- 倍速面板：`DESIGN.md:163`
- 二级面板契约 PaneSheet：`DESIGN.md:178`
- 评论：`DESIGN.md:179`
- 空/错态：`DESIGN.md:180`
- 间距/触控/内容宽度：`DESIGN.md:59-62`
- 固定色：`DESIGN.md:39-40`
- 无障碍：`DESIGN.md:196-202`
- 反模式：`DESIGN.md:207-210`
- PRD：`docs/PRD.md:102-113`（VID-06/07/08/09/10/12/17）、`docs/PRD.md:189`（TAB-03）、`docs/PRD.md:465`（v3 差距记录）

---

## 1. 页面容器与宽度自适应（VideoScreen）

### 构成清单

- `VideoScreen` 顶层：`Surface` 背景的 `Box`；分支 `inPip || isFullscreen` 直接渲染铺满的 `VideoPlayerPane`，否则渲染带 `statusBarsPadding + navigationBarsPadding` 的内容容器（`feature/video/src/main/kotlin/app/bilume/feature/video/VideoScreen.kt:275-350`）。
- 内容容器内二选一：`TwoPaneVideoContent`（`twoPane == true`，line 310）或 `SinglePaneVideoContent`（line 333）。
- 页面级浮层：`BilumeSnackbarHost`（底部居中，`navigationBarsPadding` + 16dp，line 360-366）；5 个 `ModalBottomSheet` 由 `showDanmakuSettings` / `showDanmakuSend` / `showTimeline` / `commentSheet.visible` 控制（line 368-407）；倍速 sheet 在 `VideoPlayerPane` 内部（`PlayerPane.kt:641-647`）。
- 全屏/沉浸：`isFullscreen` 时 `WindowInsetsControllerCompat.hide(systemBars)` + `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`（line 190-207）；播放中 `FLAG_KEEP_SCREEN_ON`（line 211-222）。
- 无 Scaffold、无页内 TopAppBar（视频信息全部在滚动内容中）。

### 数值表（属性 | 值 | 位置）

| 属性 | 值 | 位置 |
|---|---|---|
| 宽度档 | `rememberBilumeWidthClass()`（`minWidthDp`） | `feature/video/src/main/kotlin/app/bilume/feature/video/VideoScreen.kt:99` |
| 双栏判定输入 | `LocalConfiguration.screenWidthDp` / `screenHeightDp` | `VideoScreen.kt:100-103` |
| 双栏规则 | Expanded/Large/XL 或（Medium 且高 <480dp） | `feature/video/src/main/kotlin/app/bilume/feature/video/VideoModels.kt:49-57` |
| 水平边距 | Compact 16dp，其他 24dp | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeWidthClass.kt:35-37` |
| 页面底部留白 | SinglePane `LazyColumn` bottom 24dp | `VideoScreen.kt:467-468` |
| 页面根 insets | 非全屏 `statusBarsPadding()` + `navigationBarsPadding()` | `VideoScreen.kt:303-308` |
| Snackbar 边距 | 底部居中，16dp | `VideoScreen.kt:360-366` |
| PiP 宽高比 | 固定 `Rational(16, 9)` | `VideoScreen.kt:143` |
| 播放器表面 | 16:9，`Color.Black` 底，无圆角 | `VideoScreen.kt:490-491`；`PlayerPane.kt:294-300` |

### 交互逻辑

- 系统返回：`BackHandler(enabled = !inPip)` 按 `locked → 解锁`、`isFullscreen → 退出全屏`、`controlsVisible → 隐藏控件`、否则 `onLeave() + onBack()` 顺序消费（`VideoScreen.kt:226-236`）。
- 全屏：顶部返回先退出全屏（`VideoScreen.kt:241-247`）；进入/退出为直接切分支，无过渡动画。
- 生命周期：`ON_PAUSE` 时若 `pipAutoEnter && playing` 调 `enterPip()`，失败则 `onLeave()`（`VideoScreen.kt:160-186`）；配置变更（旋转/分屏）不触发 leave。
- 双栏状态回传：`onTwoPaneChange(twoPane)` 同步给外壳 `AppPaneMode.TwoPane/SinglePane`（`app/src/main/kotlin/app/bilume/navigation/SecondaryScreen.kt:82-84`）。

### 偏差/问题（对照 DESIGN.md）

1. **双栏判定使用两套窗口度量**：`twoPane` 用 `LocalConfiguration.screenWidthDp/screenHeightDp`，宽度档用 `rememberBilumeWidthClass()`（`minWidthDp`）；DESIGN 要求同一 `BilumeWidthClass` 入口（`DESIGN.md:68-72`；`VideoScreen.kt:99-103`）。在自由窗口/分屏下两者可能给出不同档位。
2. **预测返回不可用**：`BackHandler(enabled = !inPip)` 始终拦截系统返回并手动 `onBack()`（`VideoScreen.kt:226-236`），使应用层已接入的 `predictivePopTransitionSpec`（`DESIGN.md:160`）在视频页失效；DESIGN 要求详情返回“预测返回可中断”（`DESIGN.md:151`）。
3. **全屏切换重建播放器 chrome/弹幕会话**：`inPip || isFullscreen` 与单栏/双栏是三个不同 `VideoPlayerPane` 调用点（`VideoScreen.kt:280-349`）；`rememberDanmakuSession()` 是 composition 局部（`core/danmaku-ui/src/main/kotlin/app/bilume/core/danmaku/ui/ComposeDanmakuTextMeasurer.kt:132-139`），切全屏会重建 `DanmakuSession`、`DanmakuOverlay` 帧循环与 `showSpeedSheet`（`PlayerPane.kt:186-190,641`）等本地状态，并重新 attach `PlayerSurface`（`core/player-media3/src/main/kotlin/app/bilume/core/player/media3/BilumeVideoSurface.kt:45-53`）。DESIGN 要求状态保持且不重建播放器（`DESIGN.md:118`）。
4. **v3 目标完全未落地**：单栏没有 `SecondaryTabRow`/横向 pager，双栏右面板同时放评论与推荐（见 §2、§3）。
5. **不知道该页面内容宽度上限**：DESIGN 要求评论/简介等阅读内容 720dp 居中（`DESIGN.md:61`），`VideoInfoSection` / `VideoCommentsPreviewSection` 只有水平边距，没有 `widthIn(max = …)`（`VideoDetailContent.kt:84,474-476`）。双栏 XL 左列宽 960dp 时简介行宽超 900dp（推导：1600×3/5=960）。
6. **无骨架屏**：详情加载态是居中 `BilumeLoading`（`VideoScreen.kt:507-517`），符合 `DESIGN.md:164/180` 的全屏加载口，但无 skeleton，与“数据到达后无布局跳动”（`docs/PRD.md:97`）存在跳变风险。

---

## 2. 单栏详情页（Compact / Medium 竖屏，当前主路径）

### 构成清单（自上而下，`LazyColumn`）

1. `player`：`VideoPlayerPane`，`fillMaxWidth().aspectRatio(16f/9f)`（`VideoScreen.kt:470-493`）。
2. `detail-error` 或 `detail-loading` 或 `info`（`VideoScreen.kt:495-531`）：
   - `VideoInfoSection`：标题 → 统计行 → 元信息行 → 分 P 选择（>1 P 时）→ UP 行 → 操作条 → 简介（`VideoDetailContent.kt:67-131`）。
3. `comments-preview`：`VideoCommentsPreviewSection`，标题 + “查看全部” + 最多 5 条评论（`VideoScreen.kt:532-539`；`VideoDetailContent.kt:463-563`）。
4. `related-header`：“相关推荐”标题（`VideoScreen.kt:540-557`）。
5. `related-empty` 文本或 `items(related)`，每条 `VideoRelatedItem`（复用 `VideoCard` List）（`VideoScreen.kt:558-580`；`VideoDetailContent.kt:567-580`）。

### 数值表（属性 | 值 | 位置）

| 区域/属性 | 值 | 位置 |
|---|---|---|
| 信息区外边距 | 水平 16/24dp，垂直 16dp，条目间距 12dp | `VideoDetailContent.kt:82-85` |
| 视频标题 | `titleLargeEmphasized`（M3 默认 22/28sp），`onSurface`，**maxLines 3** | `VideoDetailContent.kt:87-92` |
| 统计行 | “播放 x”“弹幕 y”，`bodySmall`（12/16sp），`onSurfaceVariant`，间距 12dp | `VideoDetailContent.kt:133-149` |
| 元信息行 | “日期 · 分区 · bvid”，`bodySmall`，`onSurfaceVariant` | `VideoDetailContent.kt:94-105` |
| 分 P 标题 | `titleMediumEmphasized`，间距 4dp | `VideoDetailContent.kt:151-162` |
| 分 P 项 | `ToggleButton`，水平内边距 12dp，最小 48×48dp，`labelLargeEmphasized`，横向滚动间距 8dp | `VideoDetailContent.kt:163-186` |
| UP 头像 | 44dp（`UserAvatar`） | `VideoDetailContent.kt:215-219` |
| UP 行 | 行高 ≥48dp，头像-文字间距 12dp；昵称 `titleMediumEmphasized`；粉丝 `labelMedium`；整行可点并合并语义 | `VideoDetailContent.kt:190-263` |
| 关注按钮 | `BilumeButton` Primary/Secondary（已关注），最小高 48dp | `VideoDetailContent.kt:255-263` |
| VIP 标签 | 纯文本 `labelSmall`，`primary` | `VideoDetailContent.kt:225-232` |
| 操作条容器 | `BilumeCard`：`surfaceContainerLow`，`largeIncreased` 20dp，内边距 4dp，5 项 `weight(1f)`，间距 2dp | `VideoDetailContent.kt:273-329` |
| 操作项 | 最小 48×64dp，图标 24dp + `labelMediumEmphasized` + `labelSmallEmphasized` 计数（固定 16dp 高度占位），按压缩放 0.96 | `VideoDetailContent.kt:331-425` |
| 操作项激活态 | `secondaryContainer` / `onSecondaryContainer`（点赞、收藏、转发） | `VideoDetailContent.kt:344-370` |
| 简介 | `bodyMedium`，折叠 **3 行**，`TextButton` “展开简介/收起简介” 最小 48dp | `VideoDetailContent.kt:429-460` |
| 评论预览区 | 水平 16/24dp，垂直 12dp，条目间距 4dp | `VideoDetailContent.kt:471-477` |
| 评论标题行 | “评论 N” `titleMediumEmphasized` + “查看全部” `TextButton`（≥48dp） | `VideoDetailContent.kt:478-495` |
| 评论预览项 | 头像容器 48dp / 头像 36dp，正文 `bodyMedium` **max 3 行**，最多 5 条，`showReplies = false` | `VideoDetailContent.kt:548-558`；`CommentRow.kt:43-105` |
| 相关推荐标题 | `titleMediumEmphasized`，上 12dp 下 8dp | `VideoScreen.kt:540-557` |
| 相关推荐项 | `VideoCard(List)`：左 136dp 封面 16:10，外间距 4dp | `VideoScreen.kt:571-580`；`core/ui/src/main/java/app/bilume/core/ui/VideoCard.kt:71,288-289` |
| 评论空态 | 纯文本 “还没有评论，来抢沙发吧” | `VideoDetailContent.kt:536-553` |
| 推荐空态 | 纯文本 “暂无相关推荐” | `VideoScreen.kt:558-567` |
| 详情错误 | 自定义 Column：40dp 图标 + `titleMediumEmphasized` + `bodyMedium` + `BilumeButton`（≥48dp），垂直 32dp | `VideoScreen.kt:735-774` |
| 详情加载 | 居中 `BilumeLoading()`，垂直 32dp | `VideoScreen.kt:507-517` |

### 交互逻辑

- 分 P：`ToggleButton` 选中即 `selectPage`；无二次确认。
- 关注：已关注切 Secondary + `Check` 图标；点赞/收藏走 `toggleable` + `stateDescription`；转发走 `clickable` + `active` 色 + `stateDescription`；分享调系统 chooser（`VideoDetailContent.kt:390-425,581-594`）。
- 简介：“展开简介/收起简介”始终显示（不看文本是否截断），`rememberSaveable(description)` 保存展开态（`VideoDetailContent.kt:431-459`）。
- 评论预览：“查看全部”优先 `onOpenComments`，否则 `viewModel.openComments()` 打开 88% 高评论 `ModalBottomSheet`（`VideoScreen.kt:252-256`；`CommentSheet.kt:71-81`）。
- 相关推荐点击 `openVideoAction`。

### 偏差/问题（对照 DESIGN.md）

1. **纵向堆叠违反 v3 与反模式**：简介、评论预览、推荐在同一 `LazyColumn`（`VideoScreen.kt:470-580`），对应 `DESIGN.md:210` 明确拒绝的“简介、评论、推荐纵向堆叠在同一页”。`docs/PRD.md:465` 也记录 v3/VID-18 未实现。
2. **标题超 2 行**：`maxLines = 3`（`VideoDetailContent.kt:91`）违反 `DESIGN.md:48`“标题最多 2 行”。
3. **标题样级偏小**：用 `titleLargeEmphasized`（`VideoDetailContent.kt:89`），DESIGN 要求视频标题用 display/headline emphasized（`DESIGN.md:46`）。
4. **元信息用 `bodySmall`**：统计行与日期分区行应为 `labelMedium`（`DESIGN.md:46`；`VideoDetailContent.kt:102,138,143`）。
5. **计数未用 tabular figures**：播放/弹幕统计、操作条计数、评论计数、UP 粉丝数均未加 `fontFeatureSettings = "tnum"`（`DESIGN.md:47`）；视频 lane 内仅播放器时间加 tnum（`PlayerPane.kt:836,1036,1253`）。
6. **VIP、置顶用纯色文本而非 tonal badge**：`DESIGN.md:179,182` 要求小型 tonal 标签；现状为 `labelSmall`/`primary` 文本（`VideoDetailContent.kt:225-232`；`CommentRow.kt:82-88`）。
7. **长简介 3 行折叠且按钮常驻**：DESIGN 只说“长简介折叠”（`DESIGN.md:48`），未规定行数；但无论是否溢出都显示“展开简介”（`VideoDetailContent.kt:444-459`），短简介也出现无意义操作。
8. **评论预览 3 行截断且不可展开**：DESIGN 要求评论长文 6 行后展开（`DESIGN.md:48,179`）；预览 3 行直接省略（`VideoDetailContent.kt:553`），评论 sheet 内又完全不截断（`CommentSheet.kt:140-147`）。
9. **空态未用 `BilumeStateMessage`**：评论空态、推荐空态是裸 `Text`（`VideoDetailContent.kt:541-545`；`VideoScreen.kt:560-566`），违反 `DESIGN.md:180`（40dp 图标 + 标题 + 可行动文案 + 行动按钮，Empty 用 `Sunny` 形状）。
10. **错误态自造，未用 `BilumeStateMessage`**：`VideoDetailError` 重复实现图标/标题/描述/按钮（`VideoScreen.kt:735-774`），图标 40dp、间距 8dp 与规范一致，但没有 `liveRegion` 宣布（DESIGN `DESIGN.md:197`），且无 `Sunny`/统一组件。
11. **播放器会随内容滚出**：单栏播放器是 `LazyColumn` 第 0 项（`VideoScreen.kt:470`），v3 要求手机播放器固定在页顶（`DESIGN.md:109`）。
12. **相关推荐无加载/错误态**：`related` 随详情返回（`VideoViewModel.kt:490`），仅空列表文案（`VideoScreen.kt:558-567`）。

---

## 3. 双栏详情页（Expanded+ / 短高 Medium）

### 构成清单

- 左列 `Column(weight(3f), fillMaxHeight, verticalScroll)`：`VideoPlayerPane`（16:9）+ 详情错误/加载/`VideoInfoSection`（`VideoScreen.kt:608-672`）。
- 右列 `LazyColumn(weight(2f), fillMaxHeight, bottom padding 24dp)`：`VideoCommentsPreviewSection` → “相关推荐”标题 → 相关推荐列表（`VideoScreen.kt:674-733`）。
- 两列 `Row(horizontalArrangement = Arrangement.spacedBy(0.dp))`（`VideoScreen.kt:605-607`）。

### 数值表（属性 | 值 | 位置）

| 属性 | 值 | 位置 |
|---|---|---|
| 分栏比例 | 左 `weight(3f)` / 右 `weight(2f)`（约 60/40） | `VideoScreen.kt:611-613,675-677` |
| 分栏间距 | 0dp（由两侧各自 24dp 边距形成视觉 48dp） | `VideoScreen.kt:606-607`；`VideoDetailContent.kt:84,474-476` |
| 左列滚动 | `verticalScroll(rememberScrollState())`，播放器同滚 | `VideoScreen.kt:613-615` |
| 右列内容 | 评论预览（最多 5 条）+ 推荐列表 | `VideoScreen.kt:683-732` |
| 右列底部留白 | 24dp | `VideoScreen.kt:678-679` |
| 信息区底部 | 双栏额外 `padding(bottom = 24.dp)` | `VideoScreen.kt:669` |

### 交互逻辑

- 左右两列独立纵向滚动，无同步；无标签切换。
- 评论“查看全部”仍打开 ModalBottomSheet（同一 `openCommentsAction`）。

### 偏差/问题（对照 DESIGN.md）

1. **与 v3 双栏模型差距最大处**：v3 要求左舞台固定播放器 + 底部传输控制条、右面板 `clamp(360dp,34%,460dp)` 且三页互斥（`DESIGN.md:101-107`）。现状左列整体可滚（`VideoScreen.kt:613-615`）、右列评论与推荐同屏（`VideoScreen.kt:683-732`），直接违反 `DESIGN.md:106`“评论与推荐不得同页出现”和 `DESIGN.md:210`。
2. **右面板宽度不 clamp**：按 3:2 推导，Expanded 840dp → 右 336dp（低于 360dp 下限）；XL 1600dp → 右 640dp（高于 460dp 上限）。证据：`VideoScreen.kt:675-677` 与 `DESIGN.md:102`。
3. **分栏间距 0dp**：DESIGN 要求分栏间距 ≥24dp（`DESIGN.md:59`）；现状靠左右各 24dp 内边距，左列播放器与右列之间仍无显式沟槽（`VideoScreen.kt:605-607`）。
4. **左列播放器非“台”**：v3 左舞台深色底 `#08080B`、16:9 居中、容器 `shapes.medium` 裁切（`DESIGN.md:107`）；现状只是 16:9 黑底表面直接贴左列顶（`VideoScreen.kt:629-637`），无舞台容器与圆角。
5. **无 720dp 阅读宽度上限**：右面板在 XL 上标题/评论行宽 640dp 内，但左列简介可达 960dp（`DESIGN.md:61`）。
6. **大屏未走 `ModalSideSheet`/嵌入面板**：PaneSheet 契约要求 Expanded/Large 用侧面板（`DESIGN.md:178`），现状双栏仍用模态 BottomSheet（见 §9）。

---

## 4. 播放器画面与叠加层（`VideoPlayerPane` 前半）

### 构成清单

- `BilumeVideoSurface`（matchParentSize）→ `DanmakuOverlay`（可选）→ `SubtitleOverlay`（可选）→ 手势层 `Box` → `GestureFeedback` → `PlayerErrorOverlay` / `PlayerEndedOverlay` / 缓冲指示器 → 锁定解锁 pill 或 `AnimatedVisibility` 控制层（TopBar、中央按钮、BottomBar）→ “跳过片段” pill（`PlayerPane.kt:296-639`）。
- 控制层：顶部 scrim（120dp）+ 底部 scrim（184dp）+ `PlayerTopBar` + 中央 64dp 按钮 + `PlayerBottomBar`（`PlayerPane.kt:511-624`）。

### 数值表（属性 | 值 | 位置）

| 属性 | 值 | 位置 |
|---|---|---|
| 表面底色 | `Color.Black` | `PlayerPane.kt:300` |
| 非全屏画框 | `fillMaxWidth().aspectRatio(16f/9f)` | `PlayerPane.kt:291-295` |
| 全屏画框 | `fillMaxSize()` | `PlayerPane.kt:291-293` |
| 顶部 scrim | 高 120dp，`Black` α0.65 → 透明 线性渐变 | `PlayerPane.kt:130,528-536` |
| 底部 scrim | 高 184dp，透明 → `Black` α0.75 | `PlayerPane.kt:132,538-548` |
| 弹幕底部保留 | 字幕开启时 72dp（换算 px） | `PlayerPane.kt:310-319` |
| 字幕容器 | 底部 `maxHeight * 0.12` 内边距（顶部 64dp）；`surfaceContainer` × `backgroundOpacity`（默认 0.6）；`shapes.small`；水平 16dp、内 8×4dp | `PlayerPane.kt:1261-1313`；`VideoModels.kt:237-239` |
| 字幕字号 | `bodyLarge`（16sp）× `fontScale`，夹在 0.5–2.0；最多 2 行 | `PlayerPane.kt:1289-1309` |
| 字幕位置 | 默认底部；设置项 `subtitleAtTop` | `VideoModels.kt:239` |

### 交互逻辑

- 弹幕层不拦截指针（`DanmakuOverlay.kt` 注释与 Canvas 实现，无 pointerInput）；手势层位于控制层下方（`PlayerPane.kt:333-338`），控件可见时点击由控件消费。
- 字幕由 `positionMs` 流驱动二分查找 + 位置流收集（`SubtitleCues.kt`；`PlayerPane.kt:1273-1286`）。

### 偏差/问题（对照 DESIGN.md）

1. **固定 scrim 高度在手机上覆盖整个画面**：120 + 184 = 304dp；16:9 画面高度 = 宽 × 0.5625，宽 <540dp 时高度 <304dp，即 Compact 手机（320–480dp 宽，画面高 180–270dp）上下 scrim 重叠并覆盖全画面（推导，`PlayerPane.kt:530-547`）。无 `BoxWithConstraints` 自适应。
2. **scrim 非固定色 token**：DESIGN 固定色为 `#8C000000`（`DESIGN.md:39`），现状为 `0.65f`/`0.75f` 黑（≈`#A6000000`/`#BF000000`）硬编码（`PlayerPane.kt:131-132`）；`FixedColors` 在仓库不存在（仅 `VideoCard.kt:240` 的时长胶囊 `0x99000000`）。
3. **字幕叠层主题色非固定色**：使用 `surfaceContainer`+`onSurface` 与主题反色（`PlayerPane.kt:1295-1305`），与 `DESIGN.md:39`“播放器区域固定色、不随主题反色”不一致；亮主题下字幕为浅底。
4. **字幕独立设置未在播放器内暴露**：只可见开关/选轨（`PlayerPane.kt:953-999`）；字号/背景/位置仅在设置页（`feature/settings/.../SettingsSections.kt:261-265` 附近），与 `DESIGN.md:200`（字幕独立：有开关、字号、位置设置）在播放页可达性不足。
5. **播放器内部角标无“内高光描边”**：DESIGN 允许“亮画面上可选 1dp 内高光描边”（`DESIGN.md:183`），未实现，非 MUST。

---

## 5. 播放器控制层（chrome）

### 构成清单

- **TopBar**（`PlayerPane.kt:657-760`）：返回 `PlayerIconButton` → 标题 `Text`（`titleMediumEmphasized`，单行省略，标题含 ` P{n}`）→ 弹幕开关 `PlayerIconButton(Chat)` → 更多 `PlayerIconButton(MoreVert)` + `DropdownMenu`（弹幕设置 / 发送弹幕 / 章节与空降（仅 marks 非空）/ 画中画 / 锁定屏幕）。
- **中央按钮**（`PlayerPane.kt:569-591`）：`FilledIconButton` 64dp，图标 36dp，底色 `0x66000000`，`IconButtonDefaults.shapes()`；非缓冲/错误/结束时显示。
- **BottomBar**（`PlayerPane.kt:766-1024`）：
  - 进度行：当前时间 `PositionText`（minWidth 40dp）— `Column`[`TimelineMarksTrack` 4dp 高 + `PositionSlider`] — 总时长（minWidth 40dp）。
  - 控件行（横向滚动，间距 4dp）：播放/暂停 `PlayerIconButton` → 倍速 `PlayerTextButton`（临时 2x 时 `primaryContainer`/`onPrimaryContainer`）→ 清晰度 `PlayerTextButton` + `DropdownMenu`（7 档，登录档 disabled + “（登录）”）→ 编码 `PlayerTextButton` + `DropdownMenu`（Auto/AVC/HEVC/AV1）→ 字幕 `PlayerIconButton` + `DropdownMenu`（关闭字幕 / 轨道列表 / “暂无字幕”）→ 弹幕开关 `PlayerIconButton(Chat)` → 发送弹幕 `PlayerIconButton(Send)` → 全屏 `PlayerIconButton`。
- **锁定态**：`PlayerPillButton("解锁", Lock)` 在 `CenterStart` + 8dp（`PlayerPane.kt:499-509`）；其余控件、手势、跳过 pill 全部隐藏。
- **跳过 pill**：`BottomEnd`，右 16dp，`bottom = if (controlsVisible) 112.dp else 16.dp`，全屏时 `navigationBarsPadding`（`PlayerPane.kt:627-636`）。

### 数值表（属性 | 值 | 位置）

| 属性 | 值 | 位置 |
|---|---|---|
| 控件圆角底色 | `PlayerControlContainer = Color(0x66000000)` | `PlayerPane.kt:130` |
| TopBar 内边距 | 水平 8dp，垂直 4dp；全屏加 `statusBarsPadding` | `PlayerPane.kt:675-678` |
| 标题 | `titleMediumEmphasized`，单行 Ellipsis | `PlayerPane.kt:689-696` |
| 图标按钮 | `FilledIconButton`，`IconButtonDefaults.shapes()`，图标 22dp（中央 36dp） | `PlayerPane.kt:1143-1166,571-590` |
| Pill 按钮 | `Button`，`ButtonDefaults.shapes()`，最小 48×48dp，水平内边距 16dp、垂直 8dp，`labelLargeEmphasized` | `PlayerPane.kt:1092-1140` |
| BottomBar 内边距 | 水平 12dp，垂直 4dp；全屏加 `navigationBarsPadding` | `PlayerPane.kt:800-804` |
| 进度条 | `Slider`，白轨/白滑块/轨道 32% 白；`contentDescription = "播放进度"` | `PlayerPane.kt:792-798,1043-1070` |
| 时间文本 | `labelMediumEmphasized` + `tnum`，白色；未知时长 `--:--` | `PlayerPane.kt:834-839,1027-1040`；`VideoModels.kt:119-121` |
| 标记轨道 | 高 4dp，水平内边距 10dp；Chapter=`primary`、HighEnergy=`tertiary`、其他=`secondary` | `PlayerPane.kt:816-823,1315-1347` |
| 控件行 | `horizontalScroll` + 间距 4dp | `PlayerPane.kt:842-848` |
| 跳过 pill 位置 | `bottom = 112dp`（控件可见）/ `16dp`（隐藏） | `PlayerPane.kt:633-635` |
| 控件自动隐藏 | 3000ms | `PlayerPane.kt:129,273-289` |
| 淡入淡出 | 非 Reduce：`fadeIn()/fadeOut()` 默认；Reduce：`tween(150ms)` | `PlayerPane.kt:511-522`；`BilumeMotion.kt:111` |

### 交互逻辑

- 自动隐藏条件：`!controlsVisible || locked || keepControlsVisible || menuOpen || showSpeedSheet` 时不隐藏；`keepControlsVisible` = Preparing/Error/Ended 或 Ready 且（缓冲或未播放）（`PlayerPane.kt:178-183,273-289`）。`interactionTick++` 重计时。
- 菜单：任一 `DropdownMenu` 打开置 `menuOpen = true`，关闭置 false；`DropdownMenu` 用 M3 默认定位与动效。
- 弹幕开关：TopBar 与 BottomBar 各一个，直接 `toggleDanmaku`；发送弹幕图标常显（未登录时点开 sheet 后再引导登录）。
- 清晰度：未登录档 `enabled = false` 并显示“（登录）”；切源失败回滚由 ViewModel 处理。
- 字幕按钮：点击打开菜单，不是直接开/关；文案随 `subtitlesEnabled` 变“关闭字幕/字幕”。
- 返回按钮：全屏时退出全屏，否则 `onLeave()+onBack()`（`VideoScreen.kt:241-247`）。

### 偏差/问题（对照 DESIGN.md）

1. **键鼠模式仍显示中央按钮**：`FilledIconButton` 无条件渲染（`PlayerPane.kt:569-591`），DESIGN 要求键鼠模式隐藏中央按钮、改用底部最左按钮（`DESIGN.md:161,183`）。也没有按 `inputMode` 的视觉分化。
2. **底栏组成与顺序不符**：DESIGN 要求“进度、播放/暂停、时间、弹幕输入、倍速、清晰度、音量、弹幕、字幕、全屏、锁定”（`DESIGN.md:183`）；现状缺少“音量”和“锁定”按钮，字幕在弹幕之前，且新增“编码”文字 pill（`PlayerPane.kt:849-1022`）。锁定只在“更多”菜单（`PlayerPane.kt:743-749`）。
3. **TopBar 无画质 chip**：DESIGN 顶部含“画质 chip”（`DESIGN.md:183`）；画质在底栏（`PlayerPane.kt:885-919`）。
4. **控制容器对比度不足**：`0x66000000` 叠在纯白画面上合成 `#999999`，白字对比度约 2.85:1（推导），低于文字 4.5:1 / UI 3:1；DESIGN 固定 scrim `#8C000000` 才满足 4.5:1（`DESIGN.md:39,196`）。`PlayerControlContainer` 硬编码（`PlayerPane.kt:130`）。
5. **固定 scrim 高度与小屏控件密度**：手机 360dp 宽 → 画面高 202.5dp；TopBar（≥48dp 控件 + 上下 8dp）与 BottomBar（进度行 + 48dp 控件行 + 上下 8dp，推导约 104–108dp）合计约占画面 78%–82%，视频可见区被压缩；`height(120.dp)`/`height(184.dp)` 与底栏 `padding` 为硬编码（`PlayerPane.kt:531,543,677,803`）。
6. **跳过 pill 的 112dp 写死**：依赖底栏固定高度；大字号/200% 字体时底栏增高会重叠（`PlayerPane.kt:634`；`DESIGN.md:199`）。
7. **控件淡入淡出时长未显式对齐**：非 Reduce 用默认 `fadeIn()/fadeOut()`（`PlayerPane.kt:514-521`），DESIGN 写 150ms（`DESIGN.md:161`）；Reduce 150ms 正确（`DESIGN.md:201`）。
8. **字幕按钮语义误导**：`contentDescription = if (subtitlesEnabled) "关闭字幕" else "字幕"`，但点击只是打开菜单（`PlayerPane.kt:955-964`），读屏会理解为开关动作。
9. **未登录画质是 disabled 项**：只有“（登录）”后缀，没有提示文案/跳转登录（`PlayerPane.kt:896-916`），VID-04 要求“未登录给提示不静默失败”（`docs/PRD.md:100`）。
10. **“更多”菜单图标项**：`BilumeIcons.Send` 用于发送弹幕、`BilumeIcons.History` 用于章节、`Lock` 用于锁定；`BilumeIcon` 均置 `contentDescription = null`，菜单项由文字承载，符合 `DESIGN.md:197`。
11. **锁定入口不可从底栏到达且无状态提示**：锁定后只显示“解锁”胶囊（`PlayerPane.kt:499-509`），无“已锁定”读屏提示（`liveRegion`/state）。
12. **时间与进度条语义**：进度条只有 `contentDescription = "播放进度"`，但 Slider 自带可读值；可接受。时间文本 `defaultMinSize(minWidth = 40.dp)`（`PlayerPane.kt:813,838`），大字号下可能被截断（无 `maxLines`）。

---

## 6. 手势系统

### 构成清单

一个 `Box(matchParentSize)` 上叠 3 个 `pointerInput`，仅当 `uiState.gesturesEnabled && !locked` 时接入（`PlayerPane.kt:333-470`）：

1. `detectTapGestures`：双击、长按、单击、抬起（`PlayerPane.kt:342-380`）。
2. `detectHorizontalDragGestures`：水平 seek 预览（`PlayerPane.kt:385-414`）。
3. `detectVerticalDragGestures`：左半亮度 / 右半音量（`PlayerPane.kt:423-467`）。

### 数值表（属性 | 值 | 位置）

| 属性 | 值 | 位置 |
|---|---|---|
| 双击快进/快退 | 左 1/3 区域 −10s，右 2/3 区域 +10s，中 1/3 切换播放 | `PlayerPane.kt:128,343-357` |
| 长按 | 按住期间临时 2x（`beginTemporarySpeed`），松手/结束恢复 | `PlayerPane.kt:359-378` |
| 水平拖动 | 全宽拖动窗口 = 60s，按拖动比例计算目标 | `PlayerPane.kt:127,385-407` |
| 垂直拖动 | 左半亮度（窗口 `screenBrightness`，∈[0,1]），右半音量（引擎音量） | `PlayerPane.kt:421-463` |
| 单击 | 切换控制层显隐 + 重置隐藏计时（锁定或锁定时忽略） | `PlayerPane.kt:379-384` |
| 手势反馈 | 中央 `Surface`，黑 α0.65，`shapes.medium`，`titleMediumEmphasized` + tnum；文字“亮度 45%”“音量 80%”“mm:ss / mm:ss” | `PlayerPane.kt:1233-1258` |
| 手势开关 | `uiState.gesturesEnabled`（设置项） | `VideoModels.kt:230`；`PlayerPane.kt:338` |

### 交互逻辑

- 双击在中央 1/3 切换播放/暂停；两侧显示 seek 不弹预览（无 `GestureFeedback` 更新，直接 seek）。
- 水平拖动开始显示 `SeekPreview`，结束才 `onSeek`，取消不提交。
- 长按 `onLongPress` 置 `longPressActive`，`onPress` 在 `tryAwaitRelease()` 后调用 `onEndTemporarySpeed()`；若事件被取消、`onPress` 仍会走到 release，`longPressActive` 复位。
- 垂直拖动 `onDragStart` 用触摸起点 x 与宽度一半比较锁定模式；每帧写 `window.attributes` 或 `engine.setVolume`，并更新 `GestureHud`。
- 锁定后手势层为空 `Modifier`（`PlayerPane.kt:465-468`）。

### 偏差/问题（对照 DESIGN.md）

1. **水平手势无“轴锁定后再判别”的显式处理**：两个 drag detector 独立挂载、都未读取 `change.isConsumed`（`PlayerPane.kt:385,423`）；当前页面无横向 pager，但 v3 引入 pager 后需显式轴锁与手势隔离（`DESIGN.md:116`）。
2. **单栏播放器在 `LazyColumn` 内**：播放器内垂直拖动（亮度/音量）与页面纵向滚动竞争（`VideoScreen.kt:470-493`；`PlayerPane.kt:423-467`），DESIGN 要求页内纵向滚动优先且不串手势（`DESIGN.md:116`）。
3. **音量手势只改引擎音量**：不调系统媒体音量（`PlayerPane.kt:456-459`），与用户预期的系统音量条不一致；亮度写 `window.attributes.screenBrightness`（0..1）而非系统亮度（`PlayerPane.kt:441-452`）。
4. **亮度起始值回退 0.5**：窗口亮度为系统默认（`-1f`）时按 0.5 起步，第一次拖动会跳到 50%（`PlayerPane.kt:428-431`）。
5. **无手势提示/首次使用引导**：DESIGN 未强制，但存在误触（VID-07 验收“误触率测试”）。
6. **手势反馈色非 token**：`Color.Black.copy(alpha = 0.65f)`（`PlayerPane.kt:1245`），对应固定色应为 `#8C000000`（`DESIGN.md:39`）。
7. **水平拖动窗口 60s 与常见“整段进度”不同**：代码注释明确 60s（`PlayerPane.kt:127`）；无需改，但属于审计关注点。

---

## 7. 键盘、焦点与输入模式

### 构成清单

- `PlaybackKeyPolicy.kt`：纯 Kotlin 键码→动作映射（`feature/video/src/main/kotlin/app/bilume/feature/video/PlaybackKeyPolicy.kt:15-71`）。
- `PlayerPane` 根 `Box`：`focusRequester` + `onPreviewKeyEvent` + `focusable()`（`PlayerPane.kt:290-303`）。
- `LaunchedEffect(inputMode)`：仅 `InputMode.Keyboard` 时 `withFrameNanos {}` 后 `requestFocus()`（`PlayerPane.kt:193-201`）。
- 键盘焦点可见：播放器内所有按钮均为原生 `Button`/`FilledIconButton`，未接 `bilumeFocusBorder`（`PlayerPane.kt:1092-1166`）。

### 数值表（属性 | 值 | 位置）

| 快捷键 | 动作 | 位置 |
|---|---|---|
| Space / K | 播放/暂停 | `PlaybackKeyPolicy.kt:48-49` |
| A / Left | −5s | `PlaybackKeyPolicy.kt:50` |
| D / Right | +5s | `PlaybackKeyPolicy.kt:51` |
| J / L | −10s / +10s | `PlaybackKeyPolicy.kt:52-53` |
| F | 全屏切换 | `PlaybackKeyPolicy.kt:54` |
| R | 重播（Ended 走 `onReplay`，否则 seek 0 + 暂停则播放） | `PlaybackKeyPolicy.kt:55`；`PlayerPane.kt:255-264` |
| 0–9 | 跳至 0%–90% | `PlaybackKeyPolicy.kt:56-65`；`PlayerPane.kt:266-277` |
| repeat 处理 | 切换类动作（播放/暂停、全屏、重播）忽略 repeat | `PlaybackKeyPolicy.kt:66-77` |
| 屏蔽条件 | `KeyDown` 且未锁、非 PiP、无菜单、无倍速 sheet 才处理 | `PlayerPane.kt:231-235` |
| 焦点请求 | 仅 `InputMode.Keyboard`，下一帧后请求 | `PlayerPane.kt:193-201` |
| 焦点描边 | 无（原生 Material 组件默认 focus indication，非 2dp primary 描边） | `PlayerPane.kt:1092-1166`；`DESIGN.md:162` |

### 交互逻辑

- `onPreviewKeyEvent` 在子控件之前处理所有匹配键；未匹配返回 false。
- 键盘/鼠标输入模式切回触屏不处理；`LaunchedEffect(inputMode)` 重新进入 Keyboard 时再次请求根焦点。
- 菜单打开（`menuOpen`）与倍速 sheet 打开（`showSpeedSheet`）时不处理快捷键。

### 偏差/问题（对照 DESIGN.md）

1. **播放器控件无 2dp `primary` 焦点描边**：播放器用原生 `FilledIconButton`/`Button`（`PlayerPane.kt:1092-1166`），未套 `BilumeIconButton`/`BilumeButton` 或 `bilumeFocusBorder`；DESIGN 要求可见焦点（`DESIGN.md:162,196,202`；`docs/PRD.md:189` TAB-03）。
2. **中央按钮未按输入模式隐藏**：见 §5 第 1 条。
3. **Space 被父级预拦截**：根 `Box` 的 `onPreviewKeyEvent` 先于任何聚焦按钮处理 Space/K（`PlayerPane.kt:231-250,302`）；当焦点在底栏按钮上按 Space 会播放/暂停而非激活按钮，与键盘可达性冲突。
4. **方向键被 seek 吞掉，底栏横向滚动不可键盘到达**：底栏 `horizontalScroll`（`PlayerPane.kt:845`）无法用 ←/→ 滚动或移动焦点，因父级将所有 `DirectionLeft/Right` 映射为 ±5s（`PlayerPane.kt:236-243`）。
5. **自动隐藏不感知键盘焦点**：`keepControlsVisible` 未检查焦点（`PlayerPane.kt:178-183`）；键盘 Tab 聚焦控件后 3s 控件仍会被移出组合，焦点丢失（`PlayerPane.kt:273-289,511`）。也没有“按某键显示控件”的快捷键。
6. **无修饰键判断**：`Ctrl+F`、`Ctrl+A` 等同样触发播放器动作（`PlayerPane.kt:236-244`），可能与应用快捷键冲突。
7. **根 `focusable()` 无语义**：根 Box 可聚焦但无 role/描述（`PlayerPane.kt:303`），TalkBack 可能遇到空节点；读屏下无“显示/隐藏控件”动作。
8. **`bilumeInitialFocus` 未接入**：符合 DESIGN 当前差异记录（`DESIGN.md:162`），但播放器自己手写了 `requestFocus` 逻辑（`PlayerPane.kt:193-201`），与设计系统工具重复。

---

## 8. 播放器状态反馈（缓冲 / 错误 / 结束 / 跳过 / 锁定）

### 构成清单

- 缓冲：居中 `CircularWavyProgressIndicator` 48dp，白，轨道 24% 白（`PlayerPane.kt:489-497`）。
- 错误：`PlayerErrorOverlay` 黑色 α0.6 圆角 `medium`（12dp）面板，16dp 内边距；标题 `titleMediumEmphasized` 白，描述白 85%；操作 `PlayerPillButton` “登录”“重试”条件显示（`PlayerPane.kt:1168-1206`）。
- 结束：`PlayerEndedOverlay` 同款容器；标题“播放结束”；按钮“重播”“下一个”（`PlayerPane.kt:1208-1231`）。
- 跳过：`PlayerPillButton("跳过 {label}", SkipNext)`（`PlayerPane.kt:627-636`）。
- 锁定：解锁 pill（见 §5）。
- 继续播放状态：`keepControlsVisible` 保证暂停/缓冲/错误/结束时控件常显（`PlayerPane.kt:178-183`）。

### 数值表（属性 | 值 | 位置）

| 属性 | 值 | 位置 |
|---|---|---|
| 缓冲指示器 | 48dp，`Color.White`，track 白 α0.24 | `PlayerPane.kt:490-496` |
| 错误面板 | 底色 `Black` α0.6，`shapes.medium`（12dp），外层 16dp + 内 16dp | `PlayerPane.kt:1175-1181` |
| 错误标题/描述 | 白 / 白 α0.85，`titleMediumEmphasized` / `bodyMedium` | `PlayerPane.kt:1182-1190` |
| 结束面板 | 同款；按钮间距 8dp | `PlayerPane.kt:1216-1228` |
| 跳过 pill | 底部 112dp/16dp 动态偏移，右 16dp | `PlayerPane.kt:631-635` |

### 交互逻辑

- 错误态：若 `nextAction == Login` 或 `error.isLoginRelated()` 显示“登录”；`message.canRetry` 显示“重试”（`PlayerPane.kt:1192-1204`）。
- 结束态：“重播”调 `onReplay`，“下一个”调 `onNext`（`PlayerPane.kt:1224-1227`）。
- 跳过 pill：点击 `actions.onSkipMark(mark)`；不自动跳过（`PlayerPane.kt:627-636`；`VideoViewModel.kt:362-372`）。
- 缓冲/错误/结束时中央播放按钮隐藏（`PlayerPane.kt:569` 条件）。

### 偏差/问题（对照 DESIGN.md）

1. **错误面板未提供“换线路/画质”**：VID-09 要求提供重试与换线路/画质（`docs/PRD.md:105`）；现状只有登录/重试（`PlayerPane.kt:1192-1204`）。
2. **错误/结束面板未用 `BilumeStateMessage` 且无 `liveRegion`**（`DESIGN.md:180,197`）；在播放器内自造黑色浮层可理解，但语义缺失。
3. **对比度不可保证**：错误面板 α0.6 黑叠在任意亮画面上，白 α0.85 描述文本背景合成可能低于 4.5:1（`PlayerPane.kt:1178,1189`）；点为固定色应使用 `#8C000000`（`DESIGN.md:39`）。
4. **错误面板被控制层压制**：错误 overlay 绘制在控制层之前（`PlayerPane.kt:479` vs `511`），而 `keepControlsVisible` 在 Error 时为 true；Top/Bottom scrim 与控制条覆盖错误内容，尤其小屏（画面 202dp、scrim 304dp）。
5. **错误态未在 PiP 中显示**：`!inPip` 包裹所有浮层，PiP 仅画面（`PlayerPane.kt:310`）；可接受（PiP 不渲染弹幕，VID-10）。
6. **空态/错误态使用英文省略号“…”**：发送弹幕“发送中…”、CommentSheet“发送中…”等与 `DESIGN.md:186` 的简洁中文文案要求无冲突，非缺陷。

---

## 9. 五个 ModalBottomSheet 与菜单入口

> 前提校正：当前视频页实际共有 **5 个 `ModalBottomSheet`**：倍速、弹幕设置、发送弹幕、时间轴/空降、评论。清晰度、编码、字幕、更多是 `DropdownMenu`（`PlayerPane.kt:714,896,930,962`），选集是信息区内的 `ToggleButton` 横向行（`VideoDetailContent.kt:151-186`），没有独立“选集/字幕”底部 sheet。

### 构成清单与数值

| # | Sheet | 入口 | 状态/高度 | 主要构成 | 位置 |
|---|---|---|---|---|---|
| 1 | `VideoSpeedSheet` | 底栏倍速 pill | `rememberModalBottomSheetState()`（默认 partial）；无固定高度；内边距 16/16/24，条目间距 12dp | 标题 `titleLargeEmphasized` + 关闭；`displaySmallEmphasized` 当前速度 + “当前” badge（`extraLarge` 圆角、`secondaryContainer`）+ “0.5x–2.0x”；`Slider` 0.5–2.0 `steps = 29`；预设 `ToggleButton` 两行×3（0.5/0.75/1/1.25/1.5/2，48dp 高）；“重置为 1x” `TextButton` | `SpeedSheet.kt:44-201` |
| 2 | `VideoDanmakuSettingsSheet` | 更多菜单“弹幕设置” | 默认 partial；`fillMaxHeight(0.88f)` + `verticalScroll` + `imePadding` | 标题 + 关闭；2 个 `DanmakuSwitchRow`（显示弹幕、文字描边）；5 个 `DanmakuSliderRow`（不透明度 0.2–1、字号 0.75–1.5、速度 0.5–1.5、显示区域 0.25–1、最低权重 0–10 steps 9）；屏蔽类型 7 个 ToggleButton FlowRow；屏蔽颜色 8 个 ToggleButton FlowRow（14dp 色点 + 1dp outline）；屏蔽关键词/正则两个 `DanmakuListEditor`（上限 100/20，正则 ≤64） | `DanmakuSheets.kt:102-297` |
| 3 | `VideoDanmakuSendSheet` | 底栏发送弹幕图标 / 更多菜单 | `skipPartiallyExpanded = true`；无滚动；16/16/24 | 标题 + 关闭；发送位置文本；“滚动/顶部/底部” ToggleButton；`OutlinedTextField`（`extraLarge`、maxLines 4、字数计数 supportingText）；发送中指示器 + 错误/冷却文案；pending 列表（最多 5，行高 32dp）；“清空草稿” TextButton + “登录后发送”/“发送” Button（`ButtonDefaults.shapes()`，48dp） | `DanmakuSheets.kt:481-744` |
| 4 | `VideoTimelineSheet` | 更多菜单“章节与空降”（marks 非空时） | 默认 partial；`Column` + `LazyColumn(weight(1f, fill=false))` | 标题 + 关闭；“章节与空降”；空态 `BilumeStateMessage`（min 200/max 260dp）；行：时间 `labelLargeEmphasized` `primary` + 标题 `titleSmallEmphasized` + 类型 `labelMediumEmphasized` + Chevron 18dp；行高 48dp，`shapes.medium`，间距 4dp，列表 padding 8dp | `TimelineSheet.kt:38-166` |
| 5 | `VideoCommentSheet` | 评论预览“查看全部”/`openComments` | `skipPartiallyExpanded = true`；`fillMaxHeight(0.88f)` | 标题“评论” + 关闭；热门/最新 `ToggleButton` 48dp；加载中 `BilumeLoading` / `BilumeStateMessage` 空或错；`LazyColumn`（padding 16/8，间距 8dp）+ `VideoCommentRow` + “加载更多”自动分页；底部 `CommentComposer`（回复目标行、`OutlinedTextField` `extraLarge` maxLines 4、错误文本、登录后评论/发送 Button） | `CommentSheet.kt:71-398` |

| 公共属性 | 值 | 位置 |
|---|---|---|
| Sheet 容器 | 未传 `containerColor`/`shape` → M3 `ModalBottomSheet` 默认（`surfaceContainerLow`，顶部 `extraLarge` 28dp） | `SpeedSheet.kt:54`；`TimelineSheet.kt:45`；`DanmakuSheets.kt:109,510`；`CommentSheet.kt:72` |
| Drag handle | 5 个均 `BottomSheetDefaults.DragHandle()` | 同上 |
| 与 `PaneSheet` 契约 | 仓库无 `PaneSheet` / `ModalSideSheet` 实现（全仓 grep 无结果） | — |

### 交互逻辑

- **倍速**：拖动 `Slider` 只改本地 `draft`，大数字实时跟随；`onValueChangeFinished` 调用 `quantizePlaybackSpeed`（步进 0.05）后再 `onSpeedChange`；预设点击立即提交并同步 `draft`；重置为 1x。sheet 关闭不额外提交。
- **弹幕设置**：每次修改立即 `onUpdate`（ViewModel 立即生效并持久化），无“保存/取消”；输入编辑器 `ImeAction.Done` 提交，非法时 supportingText 报错；正则实时 `runCatching { Regex(value) }` 校验。
- **发送弹幕**：草稿 `rememberSaveable(cid)` + ViewModel 草稿回填；长度超限时截断；`Confirmed` 后清空输入；未登录显示“登录后发送”而不是发送按钮；发送中禁用输入与按钮并显示 18dp `CircularWavyProgressIndicator`。
- **时间轴**：点击行 `onSeek(startMs)` + `onDismiss()` 关闭；空态不滚动；列表最小高度由内容决定。
- **评论**：排序切换重载列表；滚动到底由 footer `LaunchedEffect(itemCount)` 自动 `loadMore`；回复目标在 header 下显示“回复 @name”与“取消回复”；`ImeAction.Send` 触发发送（需登录且非空）；发送中按钮文案“发送中…”。
- **菜单**：画质/编码/字幕/更多均为 `DropdownMenu`，选中项前置 `BilumeIcons.Check` 18dp？实际 `BilumeIcon` 默认 size 24dp（未传 size）—— 见 `PlayerPane.kt:898-903,934-940,967-970,992-996`。

### 偏差/问题（对照 DESIGN.md）

1. **`PaneSheet` 契约整体未实现**：5 个 sheet 各自复制标题行、关闭按钮、内边距；DESIGN 要求统一 `PaneSheet`（`DESIGN.md:178`）。无 `ModalSideSheet` 大屏分支。
2. **弹幕设置含输入框却未 `skipPartiallyExpanded = true`**：`DanmakuSheets.kt:108` 用默认 state；DESIGN 明确“带输入框或确认按钮的面板 `skipPartiallyExpanded = true`”（`DESIGN.md:178`），并有 50% 半开截断输入区的风险。
3. **无 footer 槽**：评论输入条、发送弹幕操作行、弹幕编辑器的输入行都直接放在 `Column` 内，未用 `surfaceContainer` 承托 footer + insets（`DESIGN.md:178`）；评论 composer 只有 `navigationBarsPadding + imePadding`（`CommentSheet.kt:310-314`）。
4. **弹幕设置“卡片里套卡片”**：每个设置行是 `Surface(shapes.extraLarge 28dp, surfaceContainerHigh)`（`DanmakuSheets.kt:303-308,339-344`），在外层顶部 28dp 的 sheet 内再套 28dp 行，违反 `DESIGN.md:207` 与同心圆角 `DESIGN.md:55`。
5. **弹幕设置行高**：Switch 行 `heightIn(min = 48.dp)`（`DanmakuSheets.kt:314`），低于 DESIGN 的列表行 56dp（`DESIGN.md:174`；设置行适用，弹幕设置是否属设置分组可商榷）。
6. **滑块无步进但文案显示百分比**：不透明度/字号/速度/区域是连续 Slider（`DanmakuSheets.kt:151-186`），显示 `%` 取整；引擎注释“区域 1/4、1/2、3/4、全屏”（`core/danmaku/.../DanmakuConfig.kt:14-15`）与 UI 不一致。
7. **“文字描边”名不副实**：开关写 `prefs.shadow`（`DanmakuSheets.kt:146-150`），绘制层实现为 `Shadow`（偏移 1.5px、模糊 3px、α0.8，`DanmakuOverlay.kt:129-133,230-233`），不是描边（stroke）；且降级时会被自动关闭（`DanmakuQualityPolicy.kt:72-78`）。
8. **时间轴空态硬限制高度**：`heightIn(min = 200.dp, max = 260.dp)`（`TimelineSheet.kt:83`），大字号 200% 下可能截断。
9. **Sheet 关闭按钮统一 40dp 视觉**：`BilumeIconButton`（`core/designsystem/.../BilumeButton.kt:116`），触控 48dp；符合。
10. **无“选集” sheet**：DESIGN 的 `BilumeChoiceToggleGroup` 用于“选集等互斥选择”（`DESIGN.md:170`）；现状用 `ToggleButton` 横向滚动（`VideoDetailContent.kt:163-186`），与 ToggleButton 可接受，但未做 `BilumeChoiceToggleGroup`。

---

## 10. 评论区（页内预览 + sheet + 行）

### 构成清单

- 页内预览：标题行（`评论 N` + `查看全部`）→ 加载 / 错误 / 空 / `take(5)` 列表（`VideoDetailContent.kt:463-563`）。
- 评论 sheet：Header（标题 + 关闭 + 热门/最新）→ 内容区（loading / error / empty / `LazyColumn`）→ `CommentComposer`（`CommentSheet.kt:74-163`）。
- 评论行：`VideoCommentRow`（头像容器 48dp / 头像 36dp；昵称 `titleSmallEmphasized` + 置顶 + 相对时间；正文 `RichText` `bodyMedium`；操作行：点赞 `TextButton`（18dp 图标 + 计数）、回复数文本、回复按钮；可选前 2 条回复）（`CommentRow.kt:43-163`）。
- 回复行：头像 24dp，昵称 `labelMediumEmphasized`，正文 `bodySmall`，时间 `labelSmall`，行高 ≥36dp（`CommentRow.kt:167-209`）。

### 数值表（属性 | 值 | 位置）

| 属性 | 值 | 位置 |
|---|---|---|
| Sheet 高度 | `fillMaxHeight(0.88f)` | `CommentSheet.kt:81` |
| 列表内容内边距 | 水平 16dp，垂直 8dp，间距 8dp | `CommentSheet.kt:123-124` |
| 排序按钮 | `ToggleButton`，水平内边距 12dp，最小 48×48dp，`labelLargeEmphasized` | `CommentSheet.kt:214-236` |
| 头像 | 容器 48dp / 头像 36dp（列表）；回复 24dp | `CommentRow.kt:59-66,181-185` |
| 置顶标记 | 纯文本 `labelSmallEmphasized`，`primary` | `CommentRow.kt:82-88` |
| 时间 | `formatRelativeTime`，`labelSmall`，`onSurfaceVariant` | `CommentRow.kt:91-96` |
| 点赞按钮 | `TextButton`，最小 48×48dp，`contentPadding 8/4`，图标 18dp，`primary`（已赞）/`onSurfaceVariant`；`contentDescription` 含状态与计数 | `CommentRow.kt:117-141` |
| 回复数 | 纯 `Text`，`labelMediumEmphasized` | `CommentRow.kt:144-149` |
| 回复按钮 | `TextButton` 最小 48×48dp，右侧对齐 | `CommentRow.kt:152-163` |
| 正文 | `bodyMedium`，`onSurface`；预览 max 3 行，sheet 内 `Int.MAX_VALUE` | `CommentRow.kt:49-50,98-103`；`CommentSheet.kt:140-147` |
| 评论输入框 | `OutlinedTextField`，`shapes.extraLarge`，容器 `surfaceContainerHigh`，maxLines 4，`ImeAction.Send` | `CommentSheet.kt:336-368` |
| 输入区 | `navigationBarsPadding + imePadding`，水平 16dp，垂直 8dp，间距 4dp | `CommentSheet.kt:307-315` |
| 发送按钮 | `BilumeButton` Primary，最小 48dp；未登录“登录后评论” | `CommentSheet.kt:381-397` |
| 加载更多 | 32dp `CircularWavyProgressIndicator`；失败 `TextButton` “加载失败，点击重试”；结束即停止 | `CommentSheet.kt:241-273` |
| 预览纵向节奏 | 区域垂直 12dp，条目间距 4dp | `VideoDetailContent.kt:474-476,559` |

### 交互逻辑

- 点赞：`TextButton` 直接 `onLike(comment)`；已赞时图标与文字变 `primary` 并用 contentDescription 表达状态（非颜色单通道？内容描述包含状态，通过）。
- 回复：预览不显示回复入口（`onReply = null`）；sheet 中点击“回复”→ `replyTarget` → composer 顶部显示“回复 @name” + “取消回复”，placeholder 同步。
- 发送：`CommentComposer` 发送按钮调用 `onSend()`；`sendError` 显示 `bodySmall` error 色。
- 空态/错误：`BilumeStateMessage`（`CommentSheet.kt:108-116,283-292`）；刷新错误且列表非空时在列表顶部插入错误块。
- 自动分页：footer 在 `!end && !loadingMore && loadMoreError == null` 时 `LaunchedEffect(itemCount) { onLoadMore() }`（`CommentSheet.kt:272`）。

### 偏差/问题（对照 DESIGN.md）

1. **评论仍以 88% sheet 存在，不是 v3“评论页”**：v3 要求评论页含排序、列表、输入条且与简介/推荐互斥（`DESIGN.md:106`；`docs/PRD.md:114`）。现状（`CommentSheet.kt:71-81`）。
2. **长文 6 行展开缺失**：sheet 内 `maxContentLines = Int.MAX_VALUE`（`CommentRow.kt:50`；`CommentSheet.kt:140-147`），长评论无限拉长；预览 3 行不可展开（`VideoDetailContent.kt:553`）；违反 `DESIGN.md:48,179`。
3. **`UP`/置顶无 tonal badge**：置顶是 `primary` 文本（`CommentRow.kt:82-88`），违反 `DESIGN.md:179,182`。
4. **评论阅读宽度未 720dp 居中**：sheet 全宽（`CommentSheet.kt:74-82`），大屏横向过宽；`DESIGN.md:61`。
5. **头像容器 48dp 但视觉 36dp 顶部对齐**：符合 `DESIGN.md:179`；但回复行 `heightIn(min = 36.dp)`（`CommentRow.kt:176`）低于 48dp 触控，不过回复行本身不可点，可接受。
6. **“评论 N”与“回复 N”的非颜色状态/计数**：数字未 tnum（`VideoDetailContent.kt:484-487`；`CommentRow.kt:144-149`）；`DESIGN.md:47`。
7. **输入框 `OutlinedTextField` + 填充容器**：同时使用 outline 与 `surfaceContainerHigh` 容器（`CommentSheet.kt:336-351`），与 MD3 Outlined 语义不一致；DESIGN 未指定，按 M3 规范列为偏差。
8. **发送按钮无 inline loading**：`CommentComposer` 发送中仅文案“发送中…”（`CommentSheet.kt:388-396`），无 `CircularWavyProgressIndicator`；DESIGN 要求按钮内用 inline indicator（`DESIGN.md:180`）。
9. **错误文本无 `liveRegion`**：`sendError` 的 `Text` 未宣布（`CommentSheet.kt:370-378`）；`DESIGN.md:197`。
10. **CommentSheet 没有“刷新”可见入口**：`onRefresh` 只在错误重试调用（`CommentSheet.kt:283-292`），没有下拉刷新/排序刷新指示；`DESIGN.md` 未强制。
11. **`nowSec` 在 composition 时冻结**：`remember { System.currentTimeMillis() / 1000L }`（`CommentRow.kt:51-52`），长时停留相对时间不更新（可接受）。
12. **列表项 key 正确**：`key = { it.rpid }`（`CommentSheet.kt:132-136`），符合反模式要求（`DESIGN.md:216`）。

---

## 11. 弹幕覆盖层（core/danmaku-ui）

### 构成清单

- `DanmakuOverlay(session, clock, config, modifier, bottomReservePx, fontFamily)` 两个重载（`DanmakuOverlayClock` / core `DanmakuClock`），内部共用 `DanmakuOverlayInternal`（`core/danmaku-ui/src/main/kotlin/app/bilume/core/danmaku/ui/DanmakuOverlay.kt:58-116`）。
- 绘制：`Canvas` + `drawText(textLayoutResult)`，裁剪到自身尺寸；每帧读时钟（`DanmakuOverlay.kt:189-228`）。
- 状态同步：播放中 `withFrameNanos` 每帧写 `nowMs`；暂停退出帧循环，每 120ms 轮询位置（`DanmakuOverlay.kt:157-177,230`）。
- 视口：`onSizeChanged` + `bottomReservePx` → `DanmakuOverlayLayout.computeViewport`（`DanmakuOverlayLayout.kt:17-49`）；换行/制表符替换为空格（`DanmakuOverlayLayout.kt:55-81`）。
- 质量降级：`DanmakuQualityPolicy`（`DanmakuQualityPolicy.kt:24-119`）。
- 缓存：`DanmakuLayoutCache<TextLayoutResult>`，上限 1500，键 `(content, fontSizePx)`；每帧新测量预算 12/8/4（`DanmakuLayoutCache.kt:13-15,119-120`；`DanmakuOverlay.kt:121-125,207`）。
- 文本测量：`ComposeDanmakuTextMeasurer` 用系统默认字体、`TextStyle(fontSize = sp, fontFamily)`、单行 `softWrap=false`（`ComposeDanmakuTextMeasurer.kt:50-90`）。

### 数值表（属性 | 值 | 位置）

| 属性 | 值 | 位置 |
|---|---|---|
| 默认配置 | enabled=true，opacity 1，fontScale 1（基准 16sp/协议 25 号），speed 1，area 0.75，shadow=true，maxActive 300 | `core/danmaku/src/main/kotlin/app/bilume/core/danmaku/DanmakuConfig.kt:9-35` |
| 弹幕协议字号 | 18/25/36，调度缩放夹在 12..36 | `core/danmaku/src/main/kotlin/app/bilume/core/danmaku/Danmaku.kt:50,59` |
| 滚动时长 | 7000ms / speed | `DanmakuConfig.kt:14-15` |
| 阴影 | `Black` α0.8，偏移 1.5px，模糊半径 3px | `DanmakuOverlay.kt:129-133,230-233` |
| 暂停轮询 | 120ms | `DanmakuOverlay.kt:230` |
| 布局缓存 | 1500 条 | `DanmakuLayoutCache.kt:119` |
| 每帧新测量 | 12 条（降级 8 / 4） | `DanmakuQualityPolicy.kt:108-110` |
| 降级阈值 | 30 帧窗口内 15 帧 ≥4ms 降级；≤2ms 持续 30s 恢复；最多 2 级 | `DanmakuQualityPolicy.kt:103-107` |
| 字幕避让 | 字幕开启时底部保留 72dp | `PlayerPane.kt:311-313` |
| 绘制裁剪 | 仅 Canvas 范围内 | `DanmakuOverlay.kt:210-222` |
| 与控件关系 | 不拦截指针（无 pointerInput） | `DanmakuOverlay.kt:189-228` |

### 交互逻辑

- 弹幕开关同时存在于 TopBar/BottomBar，关闭时 `PlayerPane` 不组合 `DanmakuOverlay`（`PlayerPane.kt:311`），开启时立即按引擎时钟渲染。
- 配置变更（设置 sheet 每次滑动/切换）立即 `session.updateConfig`（`PlayerPane.kt:170-172`），下一帧生效。
- 切段（`currentDanmakuSegment`）载入预取的分段数据（`PlayerPane.kt:167-169`）。
- 暂停时位置轮询，seek 触发重绘；播放中每帧刷新，不触发重组（只在 draw 阶段读状态）。
- 降级只关闭阴影并降低测量预算，不改时间/速度/轨道（`DanmakuQualityPolicy.kt:67-78`）。

### 偏差/问题（对照 DESIGN.md）

1. **“文字描边”设置实现为阴影**：见 §9 第 7 条；与用户界面文案、`DESIGN.md:39` 固定色无关但语义不符。
2. **弹幕位置在上/下区域无避让顶部控制层**：`bottomReservePx` 只避让字幕（`PlayerPane.kt:311-314`）；控制层显示时顶部 120dp scrim/TopBar 会压住顶部弹幕，属可预期的 DOM 叠层，但 `DESIGN.md:40` 允许黑色 scrim；无顶部避让选项。
3. **无障碍**：弹幕 Canvas 无 `semantics`，但有独立开关（顶部/底部、设置里）；`DESIGN.md:197`“弹幕层可关闭”满足。Canvas 没有对 TalkBack 隐藏/说明，可能会成为无障碍树中的空白节点（无 `clearAndSetSemantics`）。
4. **弹幕不受 Reduce Motion 影响**：符合 `DESIGN.md:165`；无问题。
5. **字号/速度/区域默认值来自引擎，UI 默认显示**：设置 sheet 初始即显示 `prefs`；一致性由 DataStore 单一来源保证。
6. **颜色预设 8 种固定 RGB**（`DanmakuSheets.kt:86-95`），屏蔽颜色包含白色；白色色点在浅色主题下仅 1dp `outline` 圈（`DanmakuSheets.kt:257-262`），可辨识但对比度依赖 outline 3:1。

---

## 12. PiP 与全屏过渡

### 构成清单

- PiP 入口：更多菜单“画中画” → `actions.onEnterPip()` → `enterPip()`（`PlayerPane.kt:744-750`；`VideoScreen.kt:135-156`）；自动进入：`uiState.pipAutoEnter && playing` 时 `ON_PAUSE`（`VideoScreen.kt:167-178`）。
- PiP 画面：`inPip || isFullscreen` 分支渲染 `VideoPlayerPane(fillMaxSize)`；`if (!inPip)` 包裹弹幕/字幕/手势/浮层/控件 → PiP 仅视频表面（`VideoScreen.kt:280-300`；`PlayerPane.kt:310-640`）。
- 全屏：`isFullscreen` 状态（`rememberSaveable`）→ 全分支；系统栏隐藏；TopBar `statusBarsPadding`，BottomBar `navigationBarsPadding`；无常驻按钮之外的过渡。
- 系统栏恢复：`DisposableEffect(window, immersive)` 在离开全屏/PiP 时 `show(systemBars)`（`VideoScreen.kt:190-207`）。

### 数值表（属性 | 值 | 位置）

| 属性 | 值 | 位置 |
|---|---|---|
| PiP 宽高比 | 16:9 | `VideoScreen.kt:143` |
| PiP 自动进入 | 设置 `pipAutoEnter`，默认关闭 | `VideoModels.kt:231`；`VideoScreen.kt:168` |
| 系统栏行为 | `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`，隐藏 `systemBars` | `VideoScreen.kt:193-197` |
| 全屏返回 | 第一级返回退出全屏 | `VideoScreen.kt:229` |
| Manifest PiP 声明 | **缺失 `android:supportsPictureInPicture="true"`** | `app/src/main/AndroidManifest.xml:15-20` |
| 全屏过渡 | 无动画（直接切分支） | `VideoScreen.kt:279-349` |

### 交互逻辑

- PiP 进入后生命周期 `ON_RESUME` 重新读取 `activity.isInPictureInPictureMode`（`VideoScreen.kt:179-182`）。
- PiP 中 `BackHandler` 禁用（`enabled = !inPip`），用户通过 PiP 窗口关闭/展开。
- 全屏：返回按钮与系统返回都先退出全屏；隐藏控件的一级返回在 `controlsVisible` 时先隐藏控件。

### 偏差/问题（对照 DESIGN.md）

1. **PiP 不可用（Manifest 缺失声明）**：`MainActivity` 未声明 `supportsPictureInPicture`（`app/src/main/AndroidManifest.xml:15-20`）；`enterPictureInPictureMode` 失败被 `catch (_: Throwable)` 吞掉并返回 false（`VideoScreen.kt:139-154`），菜单点击无反馈；`pipAutoEnter` 失败还会执行 `viewModel.onLeave()`（`VideoScreen.kt:169-176`），导致退出播放页。VID-10（`docs/PRD.md:106`）。
2. **全屏无过渡动画**：直接切换 composition 分支（`VideoScreen.kt:279-349`），无 shared element / fade；DESIGN 要求“同类转场一致、不使用 jump cut”，全屏属于状态变化但可接受；更关键是重建 chrome/session（见 §1 第 3 条）。
3. **全屏不强制/不请求横屏**：未调用 `requestedOrientation`（全仓无调用），竖屏下全屏画面为 `fillMaxSize` 拉伸/letterbox 由 PlayerSurface 默认处理；DESIGN 未要求强制横屏，`TAB-05` 要求“全屏播放仅用户触发或延续已全屏状态”（`docs/PRD.md:191`），现状满足。
4. **PiP 进入无预览参数**：`PictureInPictureParams.Builder` 仅设置宽高比，未设 `setActions`/`setSeekToEnabled`（`VideoScreen.kt:141-144`）；`DESIGN.md` 未要求，但 MediaSession 通知栏控制另行实现（`core/player-media3/.../PlaybackService.kt`）。
5. **系统返回在 PiP 中禁用**：符合 PiP 行为。
6. **全屏顶栏/底栏内边距只靠 `isFullscreen` 条件**：非全屏 inset 由外层 Box 加（`VideoScreen.kt:303-308`），全屏由子条各自加（`PlayerPane.kt:677,803`）；实现正确但分散，无 display cutout 特殊处理（`DESIGN.md:62`）。

---

## 13. 现状 vs v3 目标差距排序（最大差距）

| 排序 | 差距 | 现状证据 | v3 目标 |
|---|---|---|---|
| 1 | 内容页未分页：单栏纵向堆叠，双栏评论+推荐同列 | `VideoScreen.kt:470-580`、`683-732` | `DESIGN.md:101-107,210`（Secondary Tabs + 横向 pager，三页互斥） |
| 2 | 手机播放器随内容滚动，不固定 | `VideoScreen.kt:470-493` | `DESIGN.md:109` |
| 3 | 评论是 88% ModalBottomSheet，不是独立评论页 | `CommentSheet.kt:71-81`；`VideoScreen.kt:394-407` | `DESIGN.md:106`；`docs/PRD.md:114` |
| 4 | 双栏右面板比例 3:2 不 clamp，左舞台可滚、无深色舞台容器 | `VideoScreen.kt:611-615,675-677` | `DESIGN.md:102,107` |
| 5 | 二级面板未统一 PaneSheet，大屏仍 BottomSheet；含输入框的弹幕设置未 skipPartiallyExpanded | `DanmakuSheets.kt:108`；全仓无 `PaneSheet` | `DESIGN.md:178` |
| 6 | 播放器 chrome 组成/键鼠分化/顶部画质 chip/底栏音量+锁定缺失 | `PlayerPane.kt:569-591,849-1022` | `DESIGN.md:161,183` |
| 7 | 播放器键鼠焦点不可见、方向键/空格冲突；返回禁用预测返回 | `PlayerPane.kt:231-303,1092-1166`；`VideoScreen.kt:226-236` | `DESIGN.md:151,162,196`；`docs/PRD.md:189` |
| 8 | 标题/元信息/计数样式与 tabular figures 未对齐 | `VideoDetailContent.kt:89-102,138-143` | `DESIGN.md:46-48` |
| 9 | 评论长文 6 行展开缺失、置顶/UP 非 tonal 标签 | `CommentRow.kt:50,82-88` | `DESIGN.md:48,179,182` |
| 10 | PiP manifest 缺失声明，入口失败无反馈 | `AndroidManifest.xml:15-20`；`VideoScreen.kt:139-154` | `docs/PRD.md:106`（VID-10） |

---

## 14. 审计线索清单

1. **单栏详情页是 LazyColumn 堆叠（播放器→信息→评论预览→推荐），无 SecondaryTabRow/HorizontalPager** — `feature/video/src/main/kotlin/app/bilume/feature/video/VideoScreen.kt:443-582`；对照 `DESIGN.md:101-107,210`。
2. **双栏为左 `weight(3f)` 可滚列 + 右 `weight(2f)` 评论与推荐同列，右宽无 360–460dp clamp** — `feature/video/src/main/kotlin/app/bilume/feature/video/VideoScreen.kt:608-733`；对照 `DESIGN.md:102,106`。
3. **手机播放器在 LazyColumn 第 0 项，会随页面滚出** — `feature/video/src/main/kotlin/app/bilume/feature/video/VideoScreen.kt:470-493`；对照 `DESIGN.md:109`。
4. **全屏通过切换 composition 分支重建 `VideoPlayerPane`/`DanmakuSession`，且无过渡动画** — `feature/video/src/main/kotlin/app/bilume/feature/video/VideoScreen.kt:279-349`；`core/danmaku-ui/src/main/kotlin/app/bilume/core/danmaku/ui/ComposeDanmakuTextMeasurer.kt:132-139`；对照 `DESIGN.md:118,151`。
5. **播放器控件容器 `0x66000000` 白字对比度约 2.85:1（推导），scrim 写死 120dp/184dp、α0.65/0.75 而非 `#8C000000`；在 16:9 手机画面（<540dp 宽）上上下 scrim 重叠覆盖全画面** — `feature/video/src/main/kotlin/app/bilume/feature/video/PlayerPane.kt:130-132,528-548`；对照 `DESIGN.md:39,196`。
6. **键鼠模式仍显示中央按钮；Space 被根 `onPreviewKeyEvent` 预拦截；方向键被 seek 吞掉；无 2dp 焦点描边；自动隐藏不感知焦点** — `feature/video/src/main/kotlin/app/bilume/feature/video/PlayerPane.kt:178-201,231-303,569-591,845,1092-1166`；对照 `DESIGN.md:161-162,196`。
7. **弹幕设置含输入框却未 `skipPartiallyExpanded`，且以 28dp 圆角 Surface 逐行套卡；5 个 sheet 未走 PaneSheet** — `feature/video/src/main/kotlin/app/bilume/feature/video/DanmakuSheets.kt:108,300-345,379-465`；`feature/video/src/main/kotlin/app/bilume/feature/video/CommentSheet.kt:71-81`；`feature/video/src/main/kotlin/app/bilume/feature/video/SpeedSheet.kt:44-56`；`feature/video/src/main/kotlin/app/bilume/feature/video/TimelineSheet.kt:38-45`；对照 `DESIGN.md:55,178,207`。
8. **评论长文 6 行展开缺失（sheet 全量展开、预览 3 行截断），置顶/UP 为纯色文本；评论仍为 88% sheet** — `feature/video/src/main/kotlin/app/bilume/feature/video/CommentRow.kt:49-50,82-88`；`feature/video/src/main/kotlin/app/bilume/feature/video/CommentSheet.kt:71-81,140-147`；`feature/video/src/main/kotlin/app/bilume/feature/video/VideoDetailContent.kt:548-558`；对照 `DESIGN.md:48,106,179,182`。
9. **标题 `maxLines = 3` 且用 `titleLargeEmphasized`，统计/元信息用 `bodySmall`，计数无 tnum** — `feature/video/src/main/kotlin/app/bilume/feature/video/VideoDetailContent.kt:87-104,133-149,400-414`；对照 `DESIGN.md:46-48`。
10. **Manifest 未声明 `supportsPictureInPicture`，PiP 入口失败静默吞掉且自动 PiP 失败会 `onLeave()`；`BackHandler` 始终拦截返回使预测返回失效** — `app/src/main/AndroidManifest.xml:15-20`；`feature/video/src/main/kotlin/app/bilume/feature/video/VideoScreen.kt:135-186,226-236`；对照 `docs/PRD.md:106`、`DESIGN.md:151,160`。

## 15. 证据边界与未验证项

- 所有数值为源码静态读取；**未**在真机/模拟器运行截图，未测实际像素对比度、帧耗时、PiP 真实行为、字体缩放 200% 布局、TalkBack 朗读顺序。
- `PlayerBottomBar` 两行高度 ~104–108dp 为按 M3 48dp 触控高度推导，未测真实 Helvetica 行高与 `Slider` 实际高度。
- 双栏 clamp 推导基于 `weight(3f)/weight(2f)` 与 840dp/1600dp 窗口宽度，未计系统导航栏/任务栏宽度。
- 未核对 `feature/settings` 中字幕设置的全部可达路径，仅确认播放器内没有字幕字号/位置入口。
