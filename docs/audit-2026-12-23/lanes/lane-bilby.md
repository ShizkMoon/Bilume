# Bilby UI / 交互实现解剖（lane-bilby）

- 目标仓库：`C:/Repos/bilby`（`NihilDigit/bilby`）
- 基线 commit：`118cf0ded0b4f9cdbd02b8db1c68e0ba60659b88`（与 `docs/ui-style-guide.md` 同步）
- 方法：先读 `docs/ui-style-guide.md`，再逐项到 `shared/src/commonMain/kotlin/dev/bilby/ui/` 核对实际落地；标注了文档与源码不一致处（见末节）。
- 范围：仅 Android / Windows 双端共享 Compose UI（`commonMain`），不含 `androidMain`/`desktopMain` 平台壳细节（已核对字体与主题实际值）。

---

## 1. 布局体系

| 做法 | 具体数值/机制 | 证据位置 |
|---|---|---|
| 间距按语义分六档，不写裸 dp | `Hair 4`、`Tight 8`、`Cozy 12`、`Comfortable 16`、`Loose 24`、`Spacious 32`；`16dp` 是屏幕边距的默认值 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Dimens.kt:12-30` |
| 断点取 M3 window size class，按窗口宽度判 | `Medium 600`、`Expanded 840`、`Large 1200`、`ExtraLarge 1600`；判据是 `LocalWindowInfo.containerSize` 而非设备类型 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Dimens.kt:37-46`；`shared/src/commonMain/kotlin/dev/bilby/ui/AdaptiveLayout.kt:48-66` |
| 内容宽度分三种上限，按内容类型选用 | 长文/对话 `ReadableWidth = 1040dp`；播放画面与听视频封面 `MediaWidth = 720dp`；视频网格单行 `VideoRowMaxWidth = 480dp`；动态流单列下限 `DynamicColumnMinWidth = 400dp`；控制条给档名的最小宽度 `StackedControlBar = 480dp` | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Dimens.kt:48-82` |
| 16:10 封面的来由 | B 站上传封面原图就是 16:10（如 1146×717）；按 16:9 裁切会切掉封面顶部常见标题字。仅播放画面容器用 16:9 | `shared/src/commonMain/kotlin/dev/bilby/ui/components/Media.kt:113-121`；`shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoScreen.kt:1538-1544` |
| 封面实现 | 统一 `VideoCover`：`Modifier.aspectRatio(16f/10f).clip(RoundedCornerShape(cornerRadius))`，列表圆角 `10dp`，宽屏网格 `14dp`；封面请求固定带 `Referer: https://www.bilibili.com`，`http://`/`//` 规范化为 `https://` | `shared/src/commonMain/kotlin/dev/bilby/ui/components/Media.kt:41-58, 113-146`；`shared/src/commonMain/kotlin/dev/bilby/ui/theme/Dimens.kt:147` |
| 列表封面宽度是用算术定的 | `ListCoverWidth = 128dp`（16:10 下高 80dp，加上下 8dp 即 96dp 行高）；`ListCoverMaxWidth = 176dp`；文字列上限 `ListTextMaxWidth = 260dp`；360dp 屏下文字区 `360−16×2−128−12=188dp≈11 汉字×2 行` | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Dimens.kt:88-119` |
| 头像五档按用途命名、统一走 `Avatar` | `AvatarNested 24`、`AvatarRow 36`、`AvatarStack 48`、`AvatarHeader 56`、`AvatarHero 72`；`Avatar` 自带圆形裁切与 `ContentScale.Crop` | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Dimens.kt:124-156`；`shared/src/commonMain/kotlin/dev/bilby/ui/components/Media.kt:256` |
| 网格列数反向计算（不超过最大列宽） | `MaxWidthGridCells` 向上取整列数并均分余宽（对照 PiliPlus `SliverGridDelegateWithMaxCrossAxisExtent`）；视频网格按「显示器全宽 × 每行列数」折算，`ceil(configured × available / display)` 并受 `164dp` 最小格宽约束 | `shared/src/commonMain/kotlin/dev/bilby/ui/AdaptiveLayout.kt:95-118, 191-235` |
| 宽屏列表不重复限宽 | `AdaptiveListContent`：`Expanded+` 不再限宽、交给 `maxWidthGridCells(480dp)`；窄屏才限 `1040dp` 单列；两档布局树同形，避免跨断点重建丢滚动位置 | `shared/src/commonMain/kotlin/dev/bilby/ui/AdaptiveLayout.kt:139-165` |
| 限宽正确写法 | `readableWidth()` = `fillMaxWidth().wrapContentWidth(Center).widthIn(max).fillMaxWidth()`；先夹上限再填满，顺序反了上限不生效 | `shared/src/commonMain/kotlin/dev/bilby/ui/AdaptiveLayout.kt:120-137` |
| 元信息分隔符 | 禁用 `·`/`•`，统一 `MetaSeparator = "  "`（两个空格），避免截断/换行留下悬空点 | `shared/src/commonMain/kotlin/dev/bilby/ui/components/VideoRow.kt:329`；`docs/ui-style-guide.md §1.5` |
| 桌面内容岛 | 桌面窗口（`LocalWindowCaption.current != null`）：`surfaceContainer` 底框、`8dp` 顶栏拖拽边 + 四周 `8dp` 间隙；根页/压栈页/双栏两栏分别包在 `shapes.large`（16dp）圆角岛内 | `shared/src/commonMain/kotlin/dev/bilby/ui/BilbyApp.kt:2008-2072`；`docs/ui-style-guide.md §6` |

---

## 2. PaneSheet 统一二级面板契约

| 做法 | 具体数值/机制 | 证据位置 |
|---|---|---|
| 全应用二级面板唯一入口 | `PaneSheet(onDismissRequest, title, headerTrailing, subheader, footer, persistent, maxHeightFraction, content)`；文档明确禁止直接调 `ModalBottomSheet` | `shared/src/commonMain/kotlin/dev/bilby/ui/components/PaneSheet.kt:275-304`；`docs/ui-style-guide.md §2.6` |
| 三种形态按上下文自动选 | ① `LocalSidePane.current != null && hosted` → 画在右栏内（`inPane = true`）；② 否则 `useTwoPaneMediaLayout` → `ModalSideSheet`；③ 其余 → `ModalBottomSheet` | `shared/src/commonMain/kotlin/dev/bilby/ui/components/PaneSheet.kt:305-342` |
| 统一槽位在三种形态复用 | 标题行（`title` + `headerTrailing`）、固定 `subheader`、主体 `weight(1f)`、粘性 `footer`；`SheetFooterSlot` 用 `surfaceContainer` 承托并处理导航条/IME padding | `shared/src/commonMain/kotlin/dev/bilby/ui/components/PaneSheet.kt:195-252, 539-550` |
| 右栏内嵌面板的行为 | `SidePaneLayer` 从右侧 `slideInHorizontally { it } + fadeIn`；标题行 `[←] [标题] [trailing] [窗口键]`，自动承接桌面窗口拖拽；`SidePaneDismissLayer` 覆盖左栏并吃掉点击/滚轮，不压暗视频画面 | `shared/src/commonMain/kotlin/dev/bilby/ui/components/PaneSheet.kt:101-190, 195-252` |
| 右栏内嵌状态存储 | 面板不画在调用方组合位置，用 `neverEqualPolicy` 的 `mutableStateOf(PaneSlots)` + `SideEffect` 把新值推到右栏；同一时刻只留一块，后开顶掉先开 | `shared/src/commonMain/kotlin/dev/bilby/ui/components/PaneSheet.kt:110-136, 305-329` |
| 悬浮模态侧边面板 | `surfaceContainerLow`、`shapes.large`（16dp）、最大宽 `400dp`、周边 `16dp` 悬浮边距、背景 `0.32f` 遮罩、自动避让 `barsAndCutout.union(ime)`；顶栏单行 `56dp`，`[title] [trailing] [Close]` | `shared/src/commonMain/kotlin/dev/bilby/ui/components/PaneSheet.kt:566-692`（常量 `681, 690-692`） |
| 底部面板 | `surfaceContainerLow`、`shapes.extraLarge`（28dp）顶角；实际 `skipPartiallyExpanded` 在 `footer != null || !isTouchLike` 时强制为真（键鼠永不停在半开）；`WheelStopsAtSheet` 阻止鼠标滚轮把面板拖到一半；已可拉满时与顶栏融合（`mergeFraction`） | `shared/src/commonMain/kotlin/dev/bilby/ui/components/PaneSheet.kt:255-262, 342-365, 678-688` |
| 全屏播放器内侧滑面板 | `PlayerSidePanel`：右侧贴边铺满高、`surfaceContainerLow`、仅左侧 `16dp` 圆角、宽度 `0.42 × 窗宽` 夹在 `280..380dp`（窄款 `240dp`）；遮罩 `ScrimOnMedia` 并接管点击关闭；`PlayerSidePanelHeader` 统一标题 + `.tabular` 徽章 + 关闭键 | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerSidePanel.kt:58-136, 138-219` |
| 常驻面板 | `persistent = true` 时左栏不装 dismiss 层、不画统一返回标题行，标题由内容自绘（如「找相关」） | `shared/src/commonMain/kotlin/dev/bilby/ui/components/PaneSheet.kt:173-176, 197-201`；`shared/src/commonMain/kotlin/dev/bilby/ui/components/PaneSheet.kt:293-296` |

---

## 3. 视频页：左深色舞台 + 右栏 tabs/pager

| 做法 | 具体数值/机制 | 证据位置 |
|---|---|---|
| 根容器与舞台 | 根 `fillMaxSize().background(surface)`；左栏播放器容器 `Box(paneModifier.background(Color.Black))`，左栏整列权重 `1f`；全屏时右栏不组合、左栏权重给满，布局树形状不变，播放器不重挂 | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoScreen.kt:983-990, 1361-1368, 1416-1429, 1506-1520` |
| 双栏触发 | `useTwoPaneMediaLayout = isExpanded || (isMedium && isHeightCompact)`，高度 `< 480dp` 视为紧凑横屏 | `shared/src/commonMain/kotlin/dev/bilby/ui/AdaptiveLayout.kt:74-93` |
| 右栏宽度可调并持久化 | 默认 `effectiveWidth / 3` 夹在 `320..440dp`；最小 `320dp`，最大 `effectiveWidth − 440dp`；`SplitPaneResizeHandle` 拖动实时改宽，松手回写 `onPanelWidthChange` | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoScreen.kt:1374-1379, 1468-1477` |
| 右栏圆角/岛 | 移动端右栏直接 `surface` 全出血；桌面端左右两栏各自进 `DesktopIslandSurface`（`shapes.large` 16dp），栏间 `8dp` 间隙；桌面端外框底色 `surfaceContainer` | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoScreen.kt:1381-1420, 1480-1496` |
| 状态栏/insets 语义 | 两栏时根不垫 inset，右栏只躲 `End + Top`（左缘挨着画面，不躲 start）；底部不躲，由列表/FAB 自己让；单栏逻辑只填黑状态栏高度且画面从其下沿开始；全屏由 `FullscreenEffect` 隐藏系统栏并切 `SHORT_EDGES` | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoScreen.kt:963-983, 1453-1459, 1506-1520`；`docs/ui-style-guide.md §4.1b-e` |
| 竖屏内嵌画面 | 画面 `clipToBounds().collapsingHeader(playerScroll).fillMaxWidth().aspectRatio(16f/9f).consumeWindowInsets(safeInsets)`；下方文字区 `weight(1f)` 而非 `fillMaxWidth()`，防止超出一屏；面板压住画面底边并顶角圆起 | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoScreen.kt:1538-1544, 1574-1612` |
| 标签栏的两种形态 | 窄屏/单栏：左侧 M3E `ButtonGroup` 连接 `ToggleButton`（切页签）+ 右侧弹幕胶囊，一行一个整体、无底线；宽屏/双栏：`CompactPrimaryTabStrip`，按字宽靠左、不铺满、无底线，指示条 3dp 高、左右各留 16dp、最小 24dp 宽、`1dp` 底圆角 | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoTabs.kt:415-448, 517-568, 642-720` |
| 指示条跟手插值 | `pos = currentPage + currentPageOffsetFraction`，对相邻标签的 `left/width` 线性插值后画 `Path`（圆角矩形） | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoTabs.kt:677-705` |
| Pager 行为 | `HorizontalPager` 使用 `weight(1f).fillMaxWidth()`；`userScrollEnabled = isTouchLike`，键鼠模式禁用滑动翻页 | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoTabs.kt:580-586` |
| 双栏顶部整条留给拖拽 | 宽屏 `CompactPrimaryTabStrip` 只占标签实际宽度，其后 `weight(1f).height(48dp).windowDragArea`；宽度按 `ReadableWidth` 计算 `leadingInset`，使文字左沿对齐内容页边 | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoTabs.kt:465-507` |
| 简介页单列表连续滚动 | `TitleBlock → UpRow → 五格 ActionButtonsRow → 分 P 横条 → 内联队列预览` 同一条 `LazyColumn`；展开简介用 `expandVertically(defaultSpatialSpec) + fadeIn(defaultEffectsSpec)` 原地展开，不卸载下方队列；标签进入页面即并发预热 | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoTabs.kt:1028-1135, 1730-1736`；`docs/ui-style-guide.md §4.3` |
| 五格动作栏 | M3E `ButtonGroup` + 每格 `weight(1f).animateWidth(interaction)`；点赞长按 `TripleHoldMillis = 1500`，前 `TapMaxMillis = 200` 不计，进度环从 200ms 到 1500ms 线性填充；选中态实心图标 + 容器色；写操作本地乐观更新 | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoTabs.kt:1999-2064, 2484, 2495`；`docs/ui-style-guide.md §2.3` |

---

## 4. 播放器 chrome

| 做法 | 具体数值/机制 | 证据位置 |
|---|---|---|
| 深色局部主题固定 | `PlayerTheme` 始终取外层配色的深色版（`LocalPlayerColorScheme`），外层纯黑开关也同步；暖/冷主题色仍是用户那一套；动效固定 `MotionScheme.standard()`，避免 expressive 过冲抢画面 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Theme.kt:132-170` |
| 控制条渐变底 | `playerControlBar`：`Brush.verticalGradient(Transparent, PlayerControlScrim, ControlScrimBottom)`；`PlayerControlScrim = 0x73000000`、`ControlScrimBottom = 0xB3000000` | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerControls.kt:123-142`；`shared/src/commonMain/kotlin/dev/bilby/ui/theme/Color.kt:145-146`；`shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerShell.kt:2098-2099` |
| 浮在画面上的控件用容器保证对比度 | `mediaControlContainer = surfaceContainerHighest.copy(alpha = 0.72f)`，不依赖下面那一帧；HUD 胶囊统一 `1dp` `White(alpha=0.08)` 内侧高光边 | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerControls.kt:543-558` |
| 顶部渐变与 z 序 | `MediaTopScrim` 高 `72dp`（`ScrimOnMedia` 到透明），由 `PlayerShell` 画在弹幕之下，顺序为「画面 → 渐变 → 弹幕 → 返回/分享按钮」 | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerControls.kt:266-286` |
| 输入模式分化：触屏 vs 键鼠 | 触屏：画面正中显示 `CenterPlayButton`（暂停圆 → 播放态形变圆角方块）；键鼠：隐藏正中播放键，改在底栏最左侧显示 `ControlBarPlayButton`，`isTouchLike` 判定；键鼠才带 `PlayerTooltip` 快捷键提示；键鼠才显示 `PlayerCursor` | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerControls.kt:996-1146`；`shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerShell.kt:1404-1406, 1017, 1694-1705`；`docs/ui-style-guide.md §6` |
| 播放/暂停按钮形变参数 | `ControlBarPlayButton`：高 `36dp`（紧凑 `28dp`）、图标 `22dp`；播放态宽高比 `1.24`、圆角比 `0.29`（圆 ↔ 圆角方块），宽度/圆角用 `fastSpatialSpec()`，底色/前景色用 `fastEffectsSpec()`；暂停态 `primary/onPrimary`，播放态 `primaryContainer/onPrimaryContainer` | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerControls.kt:1058-1146` |
| 中央播放键 | 进入 `scaleIn(initialScale = 0.6f) + fadeIn(effects)`，退出同理；`PLAY_TOGGLE_FLASH_MILLIS = 700`；加载态用 `primaryContainer` | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerControls.kt:996-1056`；`shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerShell.kt:1651-1705, 2020, 2029-2030` |
| 控制条布局三档 | 画中画：单行 `播放键 + 时间 + 进度条 + 时长`；非堆叠：单行按布局配置；堆叠（全屏或双栏整列高）：两行、`Arrangement.spacedBy(-ControlRowOverlap)` 负间距叠放，进度条独占行；`barWidth ≥ 480dp` 给档名 chip，宽排 ≥ 820dp 才常驻内联弹幕输入框 | `shared/src/commonMain/kotlin/dev/bilby/ui/video/BilbyPlayer.kt:805-845, 1016-1060` |
| 传输控制簇组成 | 五槽一体 `[外左][内左][播放/暂停][内右][外右]`：默认两侧为上一集/下一集，可配置为快退/快进等；键鼠模式整簇迁移到底栏 `PlayPause` 位置 | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerControls.kt:1151-1220`；`shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerShell.kt:1152-1154` |
| 自动隐藏策略 | `CONTROLS_HIDE_DELAY_MILLIS = 3000`，并按系统无障碍 `calculateRecommendedTimeoutMillis(containsIcons/Text/Controls=true)` 放宽；**暂停时常驻不隐藏**；拖进度、菜单开启、鼠标悬停时不计时；进画中画立即收起；键鼠光标移出播放器立即收起（不等 3s） | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerShell.kt:706-733, 821-856, 2014` |
| 鼠标唤出/焦点 | 鼠标在播放器内移动即唤出并重新计时；控制层在 `PointerEventPass.Initial` 只观察不消费；仅按下时抓键盘焦点，移动不抢焦点；控制层隐藏且菜单关闭后把焦点还给播放器 | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerShell.kt:799-856` |
| 内嵌返回/分享常驻 | `MediaBackButton` 在左上角独立常驻，不随控制层隐藏；分享固定右上角，不进动作栏；自带 `PlayerTheme` 与安全 inset | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerControls.kt:195-264` |
| 进度条形态 | 自绘 `Canvas`（不用 M3 Slider）：槽高 `4dp`，悬停/拖动 `6dp`，滑块半径 `5→8dp`，终点圆点 `2dp`；触控高 `48dp`（紧凑 `32dp`）；拖拽中只本地预览、松手才一次 seek；拖动是相对位移不是绝对落点；播放中可叠加 M3E 波浪（振幅 `3dp`、波长 `28dp`、周期 `3200ms`、帧间隔 `33ms`），暂停/减弱动效时振幅归 0 且撤出帧循环 | `shared/src/commonMain/kotlin/dev/bilby/ui/components/SeekBar.kt:63-95, 198-231, 355-450, 512-530` |
| 进度条避让系统返回手势 | 全屏时在进度条两端加 `WindowInsets.systemGestures.only(Horizontal)`，内嵌不加 | `shared/src/commonMain/kotlin/dev/bilby/ui/video/BilbyPlayer.kt:782-793` |
| 状态/时钟读取节流 | 控件可见或拖动：`200ms`；仅字幕激活：`150ms`；息屏/后台：`500ms`；拖拽进度条单独叶子组件，避免外层 60fps 重组 | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerShell.kt:691-704, 2090-2096`；`shared/src/commonMain/kotlin/dev/bilby/ui/video/BilbyPlayer.kt:1246-1270` |
| 全屏系统状态胶囊 | 仅在 `isFullscreen && !pip` 时监听/采样；三项 `.tabular` 读数（网络类型 / 电池% / 对齐整分的 `HH:mm`，间距 8dp 无中点）；无电池设备隐藏电量块 | `docs/ui-style-guide.md §4.1b-e` |

---

## 5. 中文排版处理

| 做法 | 具体数值/机制 | 证据位置 |
|---|---|---|
| 不动 M3 字号，只调行高与字距 | 字号作为组件布局输入保持基线；正文/标题 `letterSpacing = 0`，仅 `label*` 保留 `0.1sp/0.5sp` 承载数字/短英文 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Type.kt:11-55`；`docs/ui-style-guide.md §1.3` |
| 小字号行高补偿 | `bodyMedium 14/22`、`bodySmall 12/18`、`titleSmall 14/22`（较基线 +2sp）；全表 `includeFontPadding = false`、`LineHeightStyle.Alignment.Center`、`Trim.None` | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Type.kt:35-55, 85-95` |
| 15 档 emphasized 层级 | display/headline/title/label `Emphasized` = `SemiBold 600`；body `Emphasized` = `Medium 500`；同字号同行高只换字重，避免放大破坏行高 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Type.kt:63-74, 102-116` |
| 常用锚点 | 专栏标题 `headlineMediumEmphasized 28/36`；顶栏/UP 名/听视频曲名/登录卡 `headlineSmallEmphasized 24/32`；播放页标题/面板标题/卡头 `titleMediumEmphasized 16/24`；视频行与网格卡标题 `bodyLargeEmphasized 16/24`（Medium）；评论昵称 `labelLargeEmphasized` | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Type.kt:102-116`；`docs/ui-style-guide.md §1.3` |
| 等宽数字扩展 | `TextStyle.tabular` 设置 `fontFeatureSettings = "tnum"`；用于时长角标、播放/弹幕/点赞计数、`X / N` 队列、BV/AV/UID、硬币流水、全屏时钟/电量、倒计时 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Type.kt:60-61`；`docs/ui-style-guide.md §1.3` |
| 长文行高单独拉宽 | 评论正文 `14/24`，动态正文 `16/26`，专栏正文 `16/28`；不改全局 Typography | `docs/ui-style-guide.md §1.3` |
| 字体族 | Android 用 `FontFamily.Default`；Windows 桌面用系统「Microsoft YaHei UI」Regular/Bold 两档（不为其他桌面系统准备字体名）；未启用 `NoFontPadding`（桌面为 null） | `shared/src/desktopMain/kotlin/dev/bilby/ui/theme/PlatformTheme.desktop.kt:14-22`；`shared/src/androidMain/kotlin/dev/bilby/ui/theme/PlatformTheme.android.kt:22-24` |
| 可变字体 Roboto Flex 作为特例 | 随包 `roboto_flex.ttf`（OFL）；轴值量化（`WeightStep`/`WidthStep`）后复用实例；可动画字重/字宽/数字高度 `YTFI`/四条 `ink` 轴；用于听视频大读数、搜索页 wordmark、时钟 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/FlexFont.kt:13-60`；`shared/src/commonMain/kotlin/dev/bilby/ui/listen/ListenScreen.kt:480`；`shared/src/commonMain/kotlin/dev/bilby/ui/search/SearchChatScreen.kt:762` |

---

## 6. 颜色策略

| 做法 | 具体数值/机制 | 证据位置 |
|---|---|---|
| 基线种子色与启动窗口同源 | 种子 `#4A5C92`，`spec_version="2021"`（Tonal Spot）；浅色背景 `#FAF8FF`、深色 `#121318`；Android 12+ 默认跟随壁纸动态取色，也提供 10 套内置传统色板（Bilby/紅/山吹/若竹/浅葱/桔梗/萱草/萌黄/牡丹） | `docs/ui-style-guide.md §1.1`；`shared/src/commonMain/kotlin/dev/bilby/ui/theme/Color.kt:20-95`（浅色 20-58、深色 59-95） |
| 容器色阶规则 | 只用 `surfaceContainerLowest..Highest` 表达层次；严禁 `surfaceVariant` 当容器底色；不用 `color.copy(alpha=0.15f)` 兑底色；徽章/提示成对取 `*Container/*On*Container` | `docs/ui-style-guide.md §1.1` |
| 纯黑模式重排四档容器 | `background/surface/surfaceDim/surfaceContainerLowest` 压到 `#000`；`Low/Container/High/Highest` 在 Oklab 空间以 `0.2/0.35/0.65/0.75` 插值重排，保留色相并拉开均匀明度 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Theme.kt:113-130` |
| 固定色判据 | 颜色是「给机器识别」的，还是「压在不可控媒体画面上」的；满足其一就不随主题反色 | `docs/ui-style-guide.md §1.2`；`shared/src/commonMain/kotlin/dev/bilby/ui/theme/Color.kt:98-104` |
| 固定色清单与数值 | `ScrimOnMedia 0x8C000000`（0.55）、`ScrimOnLyrics 0xB8000000`（0.72）、`OnMedia #FFFFFF`、`PlayerControlScrim 0x73000000`、`QrBackground #FFFFFF`、黑胶 `VinylBody #141414`/`VinylGroove 0x14FFFFFF`/`VinylHole #2A2A2A` | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Color.kt:105-173`；`docs/ui-style-guide.md §1.2` |
| 语义链接色分深浅两套 | `MentionLight #00739A`、`MentionDark #1FA9DF`（同色相 233、彩度 51，tone 45/65；实测对比 5.09:1 与 6.89:1）；经 `LocalMentionColor` 注入，不在组件里判断深浅 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Color.kt:155-168`；`shared/src/commonMain/kotlin/dev/bilby/ui/theme/Theme.kt:26, 84, 165` |
| B 站身份色固定 | `LevelBadge` 等级底色按等级固定（`#C0C0C0/#8BD29B/#7BCDEF/#FEBB8B/#EE672A/#F04C49`），不随主题或动态取色 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Color.kt:170-182` |
| 品牌色使用克制 | 动作栏选中态、浮层 cta、进度条播放态、指示条、筛选已选项才上 `primary`；主要内容容器保持中性 `surfaceContainer*`；玩家主题里也仅用 `primary`/`primaryContainer` 做状态强调 | `docs/ui-style-guide.md §1.1, §2.1, §2.3`；`shared/src/commonMain/kotlin/dev/bilby/ui/theme/Shape.kt:15-16`；`shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerControls.kt:1022-1035` |
| 夜间静息专属固定深色 | 进入夜间模式始终用 `BilbyNightSanctuaryTheme`：`surface #0C0E14`、`surfaceContainer #161A24`、`surfaceContainerHigh #1F2432`、`primary #B8C4E8`、`onSurface #DCE1EE`，与日间外观解耦 | `docs/ui-style-guide.md §1.1` |
| 播放器强制深色 | `PlayerTheme` 取外层配色的深色方案；画面/黑底上永远深色控件，避免浅色主题 `primary` 压黑底对比不足与浅灰进度条扎眼 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Theme.kt:141-169` |

---

## 7. 导航与信息架构

| 做法 | 具体数值/机制 | 证据位置 |
|---|---|---|
| 三个顶层目的地 | `RootTab`：订阅 `Feed`、搜索 `Search`、我的/媒体库 `Profile`；无「随便看看」推荐入口；设置不占底栏，入口在顶栏/我的 | `shared/src/commonMain/kotlin/dev/bilby/ui/BilbyApp.kt:1962-1993, 2091-2093`；`shared/src/commonMain/kotlin/dev/bilby/ui/Destinations.kt:84-89` |
| 选中/未选中不只换色 | M3 要求选中实心图标、未选中线性图标；Profile 在侧栏时标签改「媒体库」、图标改 `VideoLibrary` | `shared/src/commonMain/kotlin/dev/bilby/ui/BilbyApp.kt:1962-1993` |
| 紧凑底栏 vs 侧栏 | `<600dp` 用 `ShortNavigationBar` + `ShortNavigationBarItem` 三格；`≥600dp` 改用 `80dp` 宽精简 `NavigationRail`，顶部账号头像、中间标签、底部实用入口；高度不足时改为可滚动、紧凑间距 | `shared/src/commonMain/kotlin/dev/bilby/ui/BilbyApp.kt:2201-2214, 2351-2467` |
| 零红点政策 | 全应用不绘制红点、未读数字、提醒类 `Badge`；消息/推送/会话入口均不带计数，未读只靠服务端排序自然靠前；设置更新提示升为实心 `Button` 不挂 `Badge`；`LevelBadge`/置顶/充电专属/转载/直播中等为静态属性标签 | `docs/ui-style-guide.md §4.2`；`shared/src/commonMain/kotlin/dev/bilby/ui/message/MessageScreen.kt:72-73, 269`；`shared/src/commonMain/kotlin/dev/bilby/ui/profile/ProfileScreen.kt:293, 726`；`shared/src/commonMain/kotlin/dev/bilby/ui/settings/SettingsScreen.kt:600`；`shared/src/commonMain/kotlin/dev/bilby/ui/components/Bars.kt:450` |
| 无推荐流/无相关推荐侧栏 | 列表只来自关注与主动检索；「找相关」仅在配置模型后由用户显式点一次、答完即止；`Followings`/`FavFolderContents` 增加前先按机制表核对 | `shared/src/commonMain/kotlin/dev/bilby/ui/Destinations.kt:14-19`；`docs/ui-style-guide.md §4.2`；`README.md:20, 76, 153` |
| 空态/错误不给导流 | 静态 `StateBackdropIcon` 区分空与错误，不放「去逛逛」；加载 200ms 内不闪指示器 | `docs/ui-style-guide.md §2.7b, §4.2` |
| 单播放器、听视频是页内状态 | `ListenScreen` 是视频页内部状态而非独立导航目的地；全局唯一播放器由服务持有 | `docs/ui-style-guide.md §4.3`；`AGENTS.md` Product/Architecture 段 |
| 扁平目的地族 | `Destination` 密封接口；视频页身份只有 `bvid` + `listening` + `context` + `frame`（`frame` 压栈时分配，用于队列栈每页独立）；`pushUnique` 统一压栈 | `shared/src/commonMain/kotlin/dev/bilby/ui/Destinations.kt:21-99`；`AGENTS.md` Architecture Invariants |

---

## 8. 动效

| 做法 | 具体数值/机制 | 证据位置 |
|---|---|---|
| 两套动效分工 | 整屏转场用 `Motion` 的缓动+时长；组件交互用 `MaterialTheme.motionScheme` 的 spring（spatial 管位移/尺寸，effects 管透明度，effects 无回弹）；两者不混用 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Motion.kt:28-43`；`shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerShell.kt:436-448` |
| 缓动与时长 token | `EmphasizedDecelerate (0.05,0.7,0.1,1)`、`EmphasizedAccelerate (0.3,0,0.8,0.15)`、`StandardDecelerate (0,0,0,1)`；时长 `Short3 150`、`Medium1 250`、`Medium4 400`、桌面进入 `220` | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Motion.kt:50-85` |
| 压栈/返回转场 | 滑动 + 淡入淡出，滑动幅度仅屏宽 `1/5`（`ForwardSlideFraction = 5`）；触控端 `400ms`，桌面指针端 `220ms` 进 / `150ms` 出 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Motion.kt:88-114`；`shared/src/commonMain/kotlin/dev/bilby/ui/BilbyApp.kt:1376-1396` |
| 根目的地切换 | 先 `150ms` 快速淡出，再延迟 `150ms` 后进入（进入 `250ms`，桌面 `220ms`），不横滑、不用持续元素 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Motion.kt:116-134`；`shared/src/commonMain/kotlin/dev/bilby/ui/BilbyApp.kt:2797-2803` |
| 预测式返回 | 同五分之一屏滑动+淡出，`tween(400, StandardDecelerate)`；明确不能用 `snap()`（否则手势第一帧直接跳完不跟手） | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Motion.kt:136-156`；`shared/src/commonMain/kotlin/dev/bilby/ui/BilbyApp.kt:1402-1414` |
| 卡片悬停/按压 | `Modifier.interactiveCard`：`PointerEventPass.Final` 被动观察，不消费；悬停平滑换底色，按压 `0.985f` 弹簧微缩（spatial spring），减弱动效时关闭缩放 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Motion.kt:159-250`；`docs/ui-style-guide.md §1.4` |
| 播放器中央键进出 | `scaleIn/scaleOut(initialScale = 0.6f)` + `fadeIn/fadeOut`，spatial 用 `fastSpatialSpec`、效果用 `fastEffectsSpec` | `shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerShell.kt:1651-1705, 2029-2030` |
| 桌面菜单刻意去回弹 | 非触屏 `DesktopMenuMotionTheme`：spatial 全部 `snap()`，effects 仅 `tween(80)`，删掉移动端 `0.8→1.0` 缩放弹簧，点即出 | `shared/src/commonMain/kotlin/dev/bilby/ui/components/ContextMenuBox.kt:97-120` |
| 减弱动效降级 | 主题根统一读取系统设置（Android `TRANSITION_ANIMATION_SCALE==0` 并监听变化；Windows 读系统动画开关）与设置项，注入 `LocalReducedMotion`；转场退化为淡入淡出，缩放/波浪/循环动画关闭 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Theme.kt:28-32, 70-89`；`shared/src/androidMain/kotlin/dev/bilby/ui/theme/PlatformTheme.android.kt:36-74`；`shared/src/desktopMain/kotlin/dev/bilby/ui/theme/PlatformTheme.desktop.kt:31-36` |
| 刻意不做：空闲/呼吸循环 | 连续循环动画只允许真实活跃态（骨架脉冲、播放中 `PlayingIndicator`、播放中进度条波浪），且全部以 `!rememberReducedMotion()` 门控；暂停/静息/空态/静态标识/暂停唱盘不得挂 `rememberInfiniteTransition` | `docs/ui-style-guide.md §5`；`shared/src/commonMain/kotlin/dev/bilby/ui/components/Skeleton.kt:73-77`（唯一骨架一处）；`shared/src/commonMain/kotlin/dev/bilby/ui/listen/ListenScreen.kt:975`（不可见时撤出） |
| 刻意不做：控件隐藏时动画抢画面 | 播放器内层固定 `MotionScheme.standard()`，不用 expressive 过冲；暂停时控件常驻不隐藏；全屏返回键/分享常驻不自动隐藏 | `shared/src/commonMain/kotlin/dev/bilby/ui/theme/Theme.kt:157-160`；`shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerShell.kt:720-721`；`shared/src/commonMain/kotlin/dev/bilby/ui/player/PlayerControls.kt:199-209` |
| 尚未落地：共享元素转场 | 听视频/全屏/内嵌三态为三段返回的独立子树，`animateBounds`/`SharedTransitionLayout` 依赖已在但没有共同布局树；源码保留 TODO 说明要先把三态合成一棵树 | `shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoScreen.kt:707-719` |

---

## 9. 响应式

| 做法 | 具体数值/机制 | 证据位置 |
|---|---|---|
| 只按窗口实时尺寸分支 | `rememberBilbyWindowSize()` 读 `LocalWindowInfo.containerSize`；不按设备型号/平板硬编码 | `shared/src/commonMain/kotlin/dev/bilby/ui/AdaptiveLayout.kt:39-66`；`docs/ui-style-guide.md §6` |
| Compact `< 600dp` | 底部三格导航；单列 `VideoRow`；二级面板底部 sheet | `docs/ui-style-guide.md §6`；`shared/src/commonMain/kotlin/dev/bilby/ui/BilbyApp.kt:2201-2214` |
| Medium `600..<840dp` | 精简 `80dp` 侧栏；视频列表切多列纵向 `VideoGridCard`；高度 `<480dp` 时媒体页切双栏，面板改 `ModalSideSheet` | `shared/src/commonMain/kotlin/dev/bilby/ui/AdaptiveLayout.kt:88-93`；`docs/ui-style-guide.md §6` |
| Expanded+ `≥840dp` | 同一套 `80dp` 侧栏（无展开抽屉/切换钮）；播放页/直播间/听视频左右双栏、右栏托管 `PaneSheet`；空间动态可开持久化可调宽侧栏；设置/消息主从双栏 | `docs/ui-style-guide.md §6`；`shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoScreen.kt:1361-1392` |
| 列表网格策略分内容类型 | 视频/合集网格 `AdaptiveVideoGridContent`（按显示器全宽比例折算列数，3–7 可调默认 5）；非视频列表 `AdaptiveListContent`（`480dp` 最大格宽）；长文/对话 `AdaptiveContent`（`1040dp`）；动态瀑布流最小列宽 `400dp` | `shared/src/commonMain/kotlin/dev/bilby/ui/AdaptiveLayout.kt:139-261`；`docs/ui-style-guide.md §6` |
| 不重复入口 | 双栏场景左右栏不重复放同一功能（如听视频双栏隐藏左栏重复来源胶囊、空间页宽屏把排序/听全部收归标签行） | `docs/ui-style-guide.md §6`；`shared/src/commonMain/kotlin/dev/bilby/ui/video/VideoTabs.kt:448-454` |
| 桌面窗口拖动防抖 | 桌面拖边框期间 `LocalWindowInfo.containerSize` 冻结，仅少数需实时的位置读 `LocalLiveWindowInfo`；`LocalWindowResizing` 标记 | `shared/src/commonMain/kotlin/dev/bilby/ui/AdaptiveLayout.kt:30-37` |
| 窄高窗口单独处理 | 高度 `< 480dp` 判紧凑横屏；侧栏在高度不足时自动紧凑化并可滚动（阈值桌面 `500dp`、带 insets `540dp`） | `shared/src/commonMain/kotlin/dev/bilby/ui/BilbyApp.kt:2379-2392, 2355-2356` |
| 桌面悬浮岛/双栏岛 | 桌面外框 `surfaceContainer` + `8dp` 顶栏拖拽 + 四周 `8dp`；内容岛 `shapes.large(16dp)` + `surfaceContainerLowest` 浅色底；双栏两岛间 `8dp` 间隙 | `shared/src/commonMain/kotlin/dev/bilby/ui/BilbyApp.kt:2008-2072`；`docs/ui-style-guide.md §6` |

---

## 10. 反模式清单（Bilby 明确不做）

| 反模式 | 明确规则 | 证据位置 |
|---|---|---|
| 推荐流、常驻相关视频栏、本地个性化 | 列表内容严格只来自关注与用户主动检索；「找相关」单次点击、不持久、不「再找一批」 | `README.md:20, 76, 153`；`docs/ui-style-guide.md §4.2`；`AGENTS.md` Product Boundaries |
| 任何红点、未读计数、提醒类 `Badge` | 全应用零红点；消息/推送/更新/设置一律不挂计数；仅保留静态属性标签 | `AGENTS.md` Product Boundaries；`docs/ui-style-guide.md §4.2`；`shared/src/commonMain/kotlin/dev/bilby/ui/message/MessageScreen.kt:72-73` |
| `·` / `•` 作为元信息分隔符 | 一律 `MetaSeparator = "  "`（两空格） | `AGENTS.md` Product Boundaries；`shared/src/commonMain/kotlin/dev/bilby/ui/components/VideoRow.kt:329` |
| 分割线 / 竖条分区 | 全项目零 `HorizontalDivider`/`VerticalDivider`、无 Tab 底线、无引用左侧竖条；只靠留白、容器色阶、滚动触发底色 | `docs/ui-style-guide.md §2.3c`；在 `shared/src/commonMain/kotlin/dev/bilby/ui` 下 grep 两个 Divider 符号无命中 |
| `surfaceVariant` 当容器底色、`copy(alpha)` 兑底色 | 容器只用 `surfaceContainerLowest..Highest`；徽章成对取容器/前景色 | `docs/ui-style-guide.md §1.1` |
| 直接调用 `ModalBottomSheet` | 所有二级面板必须走 `PaneSheet` | `docs/ui-style-guide.md §2.6`；`AGENTS.md` Adaptive & Desktop UI |
| 面板停在 50% 半开截断操作按钮 | 有 `footer`、输入框或键鼠操作时强制 `skipPartiallyExpanded = true` | `docs/ui-style-guide.md §2.6`；`shared/src/commonMain/kotlin/dev/bilby/ui/components/PaneSheet.kt:343-351` |
| 空闲呼吸/环境循环动画 | 非真实活跃态禁止 `rememberInfiniteTransition`；暂停/静止/空态/暂停唱盘不得挂循环 | `docs/ui-style-guide.md §5` |
| 暴露连接器/防盗链问题 | 所有 B 站图片必须走 `Media.kt` 统一加 `Referer`、规范化 `https://`；禁止裸 `AsyncImage`；头像必须走 `Avatar` | `docs/ui-style-guide.md §1.3b`；`shared/src/commonMain/kotlin/dev/bilby/ui/components/Media.kt:41-58, 256` |
| 写操作后整页重拉导致数字闪 | 点赞/投币/收藏/稍后看/关注/拉黑全部本地乐观更新（失败回滚） | `docs/ui-style-guide.md §2.3`；`AGENTS.md` API/Logging |
| 口语化界面文案 | 只写书面语动作（「取消关注」「删除这条评论?」），不用「刷视频」「删掉」 | `AGENTS.md` Product Boundaries；`docs/ui-style-guide.md §3` |
| 无文字纯图标无描述 / 重复念读 | 相邻可见文字的图传 `contentDescription = null`；纯图标必须给动作描述；方向图标用 `AutoMirrored` | `docs/ui-style-guide.md §3` |
| 触摸目标小于 48dp | 最小触控 `48dp × 48dp`，视觉可 16–32dp 但热区补足 | `docs/ui-style-guide.md §3`；`shared/src/commonMain/kotlin/dev/bilby/ui/theme/Dimens.kt:158-162` |
| 小于 700dp 时使用空态导流 | 空/错态只陈述事实，不放「去逛逛」 | `docs/ui-style-guide.md §4.2` |
| 给设置加产品边界开关 | 「设置只调怎么做，不给违背产品边界的功能开关」；检查更新不挂红点 | `docs/ui-style-guide.md §2.7b` |

---

## 11. Bilume 可借鉴的 10 条（按价值排序）

1. **把「内容宽度」拆成 3 个语义上限而非一个 max-width**：长文 `1040dp`、媒体 `720dp`、网格单行 `480dp`、动态列下限 `400dp`。先定义内容类型，再让容器读对应的常量，可避免全站 `max-width: 1200px` 造成长文扫行或视频过大。
2. **一套 `PaneSheet` 统一二级面板契约（3 形态 + 统一槽位）**：同一套 `title/headerTrailing/subheader/body/footer` 在窄屏底 sheet、宽屏侧 sheet、双栏内嵌面板复用；同时把「带 `footer` 永远跳过半开」「键鼠禁用半开」「滚轮不拖 sheet」写进组件内部，交互细节自然一致。
3. **播放器输入模式分化**：触屏保留中央大播放键；键鼠隐藏中央键并把形变播放键移到控制条最左，避免遮挡画面；鼠标移出立即收起控件、暂停时常驻。可按 `pointer: coarse` 做同等分支。
4. **中文排版四件套**：字号保持基线、字距归零、小字号行高 `+2`、`includeFontPadding=false` + 行高居中；字重只用 `SemiBold/Medium` 两档做层级；数字全部 `tnum`。这是中文界面「贵」的最低成本来源。
5. **固定色判据（机器识别 / 压在媒体上）**：把 QR 底、媒体遮罩、白字、唱片实体、站内链接蓝从主题里隔离为 `FixedColors`；尤其 `Mention` 用同色相 HCT tone 45/65 分深浅，避免动态主题带走语义色。
6. **16:10 封面 + 统一 `Media` 入口**：封面比例跟源图一致，裁切不切标题；所有图片统一走一个组件补 `Referer`/协议规范化/圆角/占位，消灭散落裸 `<img>` 导致的 403 与裂图。
7. **全站零分割线，用 Containment 分层**：用 `surfaceContainerLow..Highest` 色阶 + 留白替代 Divider；既能省掉大量 1px 线，又在深色/纯黑下保持层次。配套规则：不用 `surfaceVariant` 当容器底。
8. **反成瘾 IA**：3 个显式顶层入口、零红点/零未读计数、无推荐流、空态不导流。把「不制造回访焦虑」写成硬约束，比加任何「专注模式」都更彻底。
9. **动效两套体系 + 减弱动效与空闲循环禁令**：转场用缓动 token、组件用 spring；转场只走 1/5 屏滑+淡；桌面菜单 `snap` + 80ms 淡入；禁止非活跃态无限循环。落地到实现就是「转场/组件」两个入口和统一 `reducedMotion` 门控。
10. **响应式断点 + 同形布局树**：600/840 断点；同一组件跨断点只换修饰符与列数，不 `if/else` 重挂子树，避免转屏/拖窗丢失滚动位置；宽屏列表按「最大格宽反算列数」而不是固定列数。

---

## 12. 核对记录与差异

- **已验证一致**：以上所有数值与行为均在源码或风格指南中找到对应实现；`HorizontalDivider`/`VerticalDivider` 在 `shared/src/commonMain/kotlin/dev/bilby/ui` 下无命中；`Badge(`/`BadgedBox` 无用于未读提醒的调用（仅 `LevelBadge`/`MediaBadge`/`GuardLevelBadge`/`KeycapBadge` 等静态属性）。
- **文档与源码不一致（需在 Bilume 侧以源码为准）**：
  1. `docs/ui-style-guide.md §2.6` 写底部面板高度上限默认 `0.88f`；实际 `PaneSheet.kt:678` `DefaultBottomSheetMaxHeightFraction = 1f`，`min = 0.4f`（`PaneSheet.kt:680`）。
  2. `docs/ui-style-guide.md §2.2` 写播放页「简介/评论」用 `SecondaryTabRow`；实际播放页标签栏是窄屏 `ToggleButton` 连接组 + 宽屏自绘 `CompactPrimaryTabStrip`（`VideoTabs.kt:415-448, 642-720`），全仓库未检索到 `SecondaryTabRow` 使用。
  3. `docs/ui-style-guide.md §2.6` 写 `PaneSheet` 的 `inPane == true` 形态 `Modifier.weight(1f, fill = false)`；实际 `PaneSheet.kt:245` 主体列写的是 `Modifier.fillMaxWidth().weight(1f)`，`fill = false` 未出现（以源码为准）。
- **已知未完成/限制**：共享元素转场（内嵌 ↔ 全屏 ↔ 听视频）留有 TODO，未实现（`VideoScreen.kt:707-719`）。
- **验证方式**：`git rev-parse HEAD` = `118cf0ded0b4f9cdbd02b8db1c68e0ba60659b88`；以 `grep -n` / `cat -n` 读取上述文件行号；未运行 Gradle 构建（只读调研任务，未修改 bilby 仓库）。

```acceptance-report
{
  "criteriaSatisfied": [
    {
      "id": "criterion-1",
      "status": "satisfied",
      "evidence": "Wrote complete lane-bilby.md with 12 sections covering layout, PaneSheet contract, video page, player chrome, CJK typography, color strategy, navigation/zero-red-dot, motion, responsive, anti-patterns, 10 ranked recommendations, and verified doc/code discrepancies with exact path:line evidence."
    }
  ],
  "changedFiles": [
    "C:/Repos/Bilume/docs/audit-2026-12-23/lanes/lane-bilby.md"
  ],
  "testsAddedOrUpdated": [],
  "commandsRun": [
    {
      "command": "cd C:/Repos/bilby && git rev-parse HEAD",
      "result": "passed",
      "summary": "Confirmed baseline commit 118cf0ded0b4f9cdbd02b8db1c68e0ba60659b88"
    },
    {
      "command": "grep -rn \"HorizontalDivider\\|VerticalDivider\" shared/src/commonMain/kotlin/dev/bilby/ui --include=*.kt",
      "result": "passed",
      "summary": "No matches; verified zero-divider policy in shared UI source"
    },
    {
      "command": "grep -rn \"BadgedBox\\|Badge(\" shared/src/commonMain/kotlin/dev/bilby/ui --include=*.kt",
      "result": "passed",
      "summary": "Only static attribute badges (LevelBadge/MediaBadge/GuardLevelBadge/KeycapBadge), no unread/red-dot badges"
    }
  ],
  "validationOutput": [
    "Guide headings enumerated (lines 11-259) and all key token/constant line numbers verified against source with cat -n.",
    "Confirmed three doc/code mismatches: PaneSheet maxHeightFraction default (0.88f doc vs 1f code), play-page tab implementation (SecondaryTabRow doc vs ToggleButton/custom strip), PaneSheet body weight (fill=false doc vs weight(1f) code)."
  ],
  "residualRisks": [
    "Read-only source survey; no runtime/device verification performed under this task.",
    "Some large tool outputs were truncated by the harness; every cited line range was re-read in smaller chunks and cross-checked, but exhaustive call-site coverage of every panel/sheet usage was not performed.",
    "Bilby's docs reference a DESIGN document not present in the repository; anti-addiction rules were verified from README.md, AGENTS.md, docs/ui-style-guide.md, and source comments instead."
  ],
  "noStagedFiles": true,
  "diffSummary": "Added docs/audit-2026-12-23/lanes/lane-bilby.md in Bilume repository; no files modified in the bilby reference repository.",
  "reviewFindings": [
    "no blockers: findings are evidence-backed against commit 118cf0d; three doc/source discrepancies are explicitly flagged for downstream consumers."
  ],
  "manualNotes": "Output written to authoritative path C:/Repos/Bilume/docs/audit-2026-12-23/lanes/lane-bilby.md. bilby repo untouched."
}
```