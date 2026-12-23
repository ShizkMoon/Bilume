# Material 3 Expressive 规范提取（Bilume 设计审计用）

调研日期：2026-12-23。两份资料内容逐文件一致（仅仓库根多出 `.git` / `audit_run.py` / `CONTRIBUTING.md` / `PUBLISH.md`），下文来源路径在两处均成立：
- A：`C:/Repos/M3E-Skills/`
- B：`C:/Users/Administrator/.agents/skills/m3e/`

知识基线 2026-12-18，目标 `material3` 1.5.0（stable，2026-11-18）/ Compose 1.13.1。

---

## 1. M3E 与 M3 差异总览

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 定位 | M3E 是 M3 的**扩展**，不是替换；很多组件仍只有 M3 规格，优先用 M3E API，缺省回退 M3 | `SKILL.md`；`m3-vs-m3e-diff.md` |
| 主题入口 | `MaterialTheme` → `MaterialExpressiveTheme`（1.5.0-alpha18 起，1.5.0 稳定无 opt-in） | `m3-vs-m3e-diff.md`；`m3e/compose-api.md` |
| 配色入口 | `lightColorScheme()` / `darkColorScheme()`，M3E 仅新增 `expressiveLightColorScheme()`（**无** expressive 深色方案，深色仍用 `darkColorScheme()`） | `m3-vs-m3e-diff.md`；`compose-api-full.md` L1160-1190 |
| 色板数量 | `ColorScheme` 48 色角色：30 → +18 Fixed（primary/secondary/tertiary × Fixed/FixedDim/onFixed/onFixedVariant）+ 7 Surface Container（surfaceDim、surfaceBright、surfaceContainerLowest/Low/Default/High/Highest） | `design-tokens.md` §1.1；`m3-vs-m3e-diff.md` §1.2 |
| Fixed 角色 | 明暗不变（tone 90/80/10/30），用于品牌元素、插画等必须两套主题一致的内容 | `design-tokens.md` §1.1；`expressive-design-tactics.md` §2 |
| Surface Container | 取代旧 tonal elevation 叠加系统做分层；1.3.0 起组件默认使用 `SurfaceContainer*`，不再受 tonalElevation 影响 | `design-tokens.md` §1.3/§5；`version-baseline.md` §2 |
| 形状档位 | `Shapes` 5 → **8**：M3 5 档 + `largeIncreased` 20dp、`extraLargeIncreased` 32dp、`extraExtraLarge` 48dp（8 档：4/8/12/16/20/28/32/48dp） | `design-tokens.md` §3；`m3e/color-typography-shape.md` §3.1 |
| 形状库 | `MaterialShapes` 暴露 35 个 `RoundedPolygon` 预设（表现性形状），与主题 8 档 `Shapes` 是两套东西 | `recipes/shapes.md` §0/§1 |
| Shape morph | 组件按压 morph（`ButtonShapes`/`IconButtonShapes`/`ToggleButtonShapes`），`PolygonShape`/`MorphPolygonShape` 做状态形变 | `recipes/shapes.md`；`m3e/motion-physics.md` §6.2 |
| 形状原则 | 鼓励混用圆角/方角、打破统一；1-2 个高亮时刻 | `design-tokens.md` §3；`recipes/shapes.md` §4 |
| 动效 | 缓动曲线 + 时长 → `MotionScheme` 弹簧物理（spatial / effects × fast / default / slow，六个 spec 函数）；自 1.4.0 起组件动画统一走 `MotionScheme` | `m3e/motion-physics.md` §一~§三；`design-tokens.md` §4 |
| 排版 | 15 → **30 槽位**（15 base + 15 `*Emphasized`）；`Typography` 支持可变字体、无 `defaultFontFamily` 属性 | `design-tokens.md` §2；`m3e/color-typography-shape.md` §2 |
| 实验注解 | `@ExperimentalMaterial3Api` → 新增 `@ExperimentalMaterial3ExpressiveApi`；1.5.0 稳定线仅少数 API 仍带该注解（见 §6） | `m3-vs-m3e-diff.md` §Summary；`version-baseline.md` §6 |
| 版本线 | 1.5.0 = 完整 M3E；1.4.0 = M3 + `MotionScheme` + 部分 Expressive，且 1.4.0-beta01 移除了全部公共 Expressive 实验 API | `version-baseline.md` §2/§3 |
| 新增组件 | 见 §2；14 个新/更新的官方 Expressive 组件：App bars、Button groups、Common buttons、Extended FAB、FAB menu、FABs、Icon buttons、Loading indicator、Navigation bar、Navigation rail、Progress indicators、Sliders、Split button、Toolbars | `m3-vs-m3e-diff.md` §4.6 |
| 文本输入增强 | `TextFieldDefaults`/`OutlinedTextFieldDefaults` 新增 `roundedShape` 与 `tonalColors()`；新 label 位置 `Inside`/`Cutout`（`Attached` 弃用）；`contentPaddingWithLabel()`/`contentPaddingWithoutLabel()` | `m3-vs-m3e-diff.md` §1.7 |
| 对比度档位 | Android 16 系统级 Default / Medium / High 三档 | `m3-vs-m3e-diff.md` §1.8；`design-tokens.md` §1.3 |
| 布局（I/O 2026） | 新间距系统基于 **8dp 尺度**（`space050=4`、`space100=8`、`space200=16`、`space225=18`、`space300=24`）；Compose 无 spacing 主题对象 | `m3-vs-m3e-diff.md` §4.1；`design-tokens.md` §6.1 |
| 形状原则补充 | 只用主题 8 档，不写业务侧魔法值；组件级改走 `XxxDefaults.shape`/参数 | `m3e/color-typography-shape.md` §3.3 |
| 已退役（设计层，编译仍通过） | `SegmentedButton`→connected `ButtonGroup`；NavigationDrawer→`WideNavigationRail`/`ModalWideNavigationRail`；`NavigationBar`→`ShortNavigationBar`；`NavigationRail`→`WideNavigationRail`；`Medium/LargeTopAppBar`→`Medium/LargeFlexibleTopAppBar`；`BottomAppBar`→docked `HorizontalFloatingToolbar`；40dp `SmallFloatingActionButton`→56dp FAB；baseline Extended FAB→small extended FAB；surface 色 FAB→任意容器色 FAB；neutral `TextButton`→新色彩映射；24dp 内容内边距→16dp | `SKILL.md` §Deprecated；`m3-vs-m3e-diff.md` §2 注 |
| 编译层重命名/移除 | `TopSearchBar`→`AppBarWithSearch`；`LocalMotionScheme` 移除；`TonalToggleButton`→`FilledTonalToggleButton`；`RichTimePickerDialog`→`VibrantTimePickerDialog`；`WavyProgressIndicator` 拆为 `Linear/CircularWavyProgressIndicator`；`SplitButton(...)` 不存在；ComponentOverride 移除；`material-icons-core` 不再传递 | `SKILL.md` §APIs renamed |
| 图标 | 优先 Material Symbols；若仍用 `androidx.compose.material.icons` 需显式声明 `material-icons-core`（1.4.0 起非传递） | `SKILL.md` 原则 8；`version-baseline.md` §2 |
| 8 项设计原则 | 颜色层级、形状多样、弹簧动效、可变字体、容器分组、自适应组件、1-2 个高亮时刻、Material Symbols | `SKILL.md` §Design Principles |

---

## 2. 新组件规格

### 2.1 ButtonGroup

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 两种变体 | standard = `ButtonGroup { ... }`；connected = `FlowRow` + `ToggleButton` + `connected*ButtonShapes()`（两套实现，不是样式切换） | `recipes/button-groups.md` §0 |
| 状态 | standard 推荐；connected 推荐（SegmentedButton 官方替代）；`SegmentedButton` 不再推荐 | `recipes/button-groups.md` §0/§8 |
| standard 尺寸 | `ContainerHeight` XS 32dp / S(源码) 40dp；`BetweenSpace` XS 18dp / S 12dp；组**无 `size` 参数**，高度由组内按钮决定 | `recipes/button-groups.md` §1 |
| connected 尺寸 | `BetweenSpace` **+2dp**（正间距，不是负 margin）；`ContainerShape` `CornerFull` | `recipes/button-groups.md` §1 |
| `ButtonGroupDefaults` | `HorizontalArrangement`=`spacedBy(12dp)`；`ConnectedSpaceBetween`=+2dp；`ExpandedRatio`=**0.15f**；`OverflowIndicator(menuState)`；`connectedLeadingButtonShapes()` / `connectedMiddleButtonShapes()` / `connectedTrailingButtonShapes()`；`connectedButtonCheckedShape`=`CornerFull` | `recipes/button-groups.md` §1/§2；`m3e-api-signatures.md` §4 |
| 按压行为 | standard：被按按钮变宽 +expandedRatio，邻居被压缩；connected：仅改自身形状 | `recipes/button-groups.md` §0/§4 |
| 溢出 | `overflowIndicator` **必填**；放不下自动进溢出菜单；次要动作进溢出，主操作留在组内 | `recipes/button-groups.md` §1/§6.4/§9 |
| item DSL | `clickableItem`、`toggleableItem`、`customItem`（另有 `Modifier.weight`、两个 `animateWidth`、`align`）；内置 item 固定 Small 40dp/round/默认色，其他尺寸形状配色用 `customItem` | `recipes/button-groups.md` §1/§5.1；`m3e-api-signatures.md` §4 |
| 形状 | standard 整组统一形状：`ButtonDefaults.shape`（round）或 `ButtonDefaults.squareShape`（固定 Small 方角 12dp）；connected 三件套按位置齐全；选中态形状**翻转**（round↔square） | `recipes/button-groups.md` §2；`recipes/buttons.md` §2 |
| 颜色 | 组本身无颜色属性、容器透明；connected 组**不要混色** | `recipes/button-groups.md` §3 |
| 语义 | 单选 `Role.RadioButton`，多选 `Role.Checkbox`，必选模式在 `onCheckedChange` 拒绝取消 | `recipes/button-groups.md` §5.3/§7 |
| 布局禁忌 | 按钮组单行不换行；connected 组撑满宽度（大窗口加 `widthIn(max=...)`）；不要混搭尺寸；形状差异只留给选中/强调 | `recipes/button-groups.md` §6.2/§6.3 |
| 触控 | 组内每个按钮 ≥ 48×48dp；XS/S 内边距本来就加大来凑触控目标，**不要手减** | `recipes/button-groups.md` §7 |
| 无 toggle 不要用 | 按钮都不能被 toggle 时，不要用连通组 | `recipes/button-groups.md` §6.1 |
| 已知限制 | 只有 `ButtonGroup`（standard）与单项 `ToggleButton`；无组级 composable 承载 connected（无 `ToggleButtonGroup`）；组级 `shapes` 通过 `connected*ButtonShapes()` 工厂按位置传 | `recipes/button-groups.md` §0/§5.2；`api-index.md`（无 ToggleButtonGroup） |

### 2.2 SplitButtonLayout

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 入口 | 只有 `SplitButtonLayout(leadingButton, trailingButton, modifier, spacing)`；**无 `SplitButton` composable** | `m3e-api-signatures.md` §4；`recipes/buttons.md` §5.8 |
| 两半 | `SplitButtonDefaults.LeadingButton` / `TrailingButton`（含 `Tonal*`/`Outlined*`/`Elevated*`）；Trailing 有 `checked`/`onCheckedChange` 重载 | `recipes/buttons.md` §5.8；`m3e-api-signatures.md` §4 |
| 尺寸（Small） | `ContainerHeight` 40dp；`ContainerShape` `CornerFull`；两半 `BetweenSpace` **2dp**；leading 内边距 16dp 左/12dp 右；trailing 图标 22dp；trailing 内边距 13dp 对称；五档 XS/S/M/L/XL | `recipes/buttons.md` §5.8 |
| 形状 | 外角大圆角、内角小圆角（Small 档 `CornerValueExtraSmall` 4dp，按压更大，非直角）；用 `leadingButtonShapesFor(height)`/`trailingButtonShapesFor(height)`，不要手写圆角 | `recipes/buttons.md` §5.8；`m3e-api-signatures.md` §4 |
| 使用场景 | 主操作 + 附加菜单（“发送” + 下拉） | `SKILL.md` §Quick Reference；`m3e/components.md` §十一 |

### 2.3 ShortNavigationBar

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 角色 | compact 底栏，替代基线 `NavigationBar`；`ShortNavigationBar` + `ShortNavigationBarItem` | `recipes/navigation.md` §0；`m3e-api-signatures.md` §6 |
| 尺寸 | 无独立 token 文件，复用 `NavigationBarTokens`：`ContainerHeight` **64dp**，`TallContainerHeight` **80dp** | `recipes/navigation.md` §1 |
| 形状 | 容器直角 `CornerNone`；激活指示器 `CornerFull`；激活指示器颜色 `secondaryContainer`，内容 `onSecondaryContainer`；未激活 `onSurfaceVariant` | `recipes/navigation.md` §2/§3 |
| elevation | token `Level2`，但 `NavigationBarDefaults.Elevation` 实际默认 `Level0`（0dp） | `recipes/navigation.md` §1 |
| 字体/图标 | `LabelTextFont` `labelMedium`；激活 filled 图标、未激活 outlined（无 filled 版本时激活图施加 semibold）；`iconPosition` 默认 `NavigationItemIconPosition.Top` | `recipes/navigation.md` §1/§6.4；`m3e-api-signatures.md` §6 |
| 窗口 / 数量 | compact <600dp、≤5 项（**少于 3 项用 tabs，不要用底栏**）；medium/expanded 用 rail | `recipes/navigation.md` §6.1/§6.2 |
| 标签 | 所有 item 必需 label，1-2 词，禁止换行/截断/缩字号 | `recipes/navigation.md` §6.3 |
| 禁忌 | 不支持左右滑动切 destination；同屏不用两个导航组件；FAB 右对齐悬在栏上方不遮挡 | `recipes/navigation.md` §6.5/§6.6 |
| 触控/语义 | 每项 ≥48×48dp；`Role.Tab`；选中态 `selected` | `recipes/navigation.md` §7 |
| 交互 | 重按当前项滚回顶部；指示器动画只沿一个轴 | `recipes/navigation.md` §4/§6.6 |
| 组件清单 | `ShortNavigationBarDefaults`（containerColor/contentColor/windowInsets/arrangement）、`ShortNavigationBarArrangement` | `components-catalog.md` §Navigation |

### 2.4 WideNavigationRail / ModalWideNavigationRail

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 角色 | 替代基线 `NavigationRail` 与 NavigationDrawer（Modal/Permanent/Dismissible）；medium 600–839dp 与 expanded ≥840dp 使用 | `recipes/navigation.md` §0/§6.1 |
| 尺寸 | Collapsed 宽 **96dp**（narrow 变体 80dp）；Expanded 宽 **220–360dp**（区间，非固定）；`TopSpace` 44dp；`ItemVerticalSpace` 4dp | `recipes/navigation.md` §1/§9.3 |
| 形状 / elevation | 内嵌 rail：`CornerNone` + `Level0`；**仅 Modal 宽轨**：`CornerLarge` 16dp + `Level2` | `recipes/navigation.md` §1/§2/§9.4 |
| 容器色 | 折叠态 rail 与 modal 宽轨用 `surfaceContainer`；`WideNavigationRail` 折叠用 `surface` | `recipes/navigation.md` §3 |
| Item | 必须用 **`WideNavigationRailItem`**（用 `NavigationRailItem` 会缺 `railExpanded`，编译能过但视觉错）；`railExpanded` 无默认值，须显式传 `state.currentValue == WideNavigationRailValue.Expanded` | `recipes/navigation.md` §9.8/§9.9 |
| 组件清单 | `WideNavigationRailDefaults.shape/colors/windowInsets/arrangement/ContentPadding/modalCollapsedShape/modalExpandedShape/ModalExpandedProperties`；`WideNavigationRailState`、`rememberWideNavigationRailState()`；`ModalWideNavigationRail` 有 `hideOnCollapse`、`expandedHeaderTopPadding` | `m3e-api-signatures.md` §6 |
| 选择场景 | 5+ 顶级 destination 或 >1 级层级用展开态（原 drawer 场景） | `recipes/navigation.md` §6.1 |
| `NavigationSuiteScaffold` | 独立 artifact `material3-adaptive-navigation-suite`；1.5.0-alpha28 起实际渲染 `ShortNavigationBarCompact`（Compact）/`WideNavigationRailCollapsed`（其余） | `m3e/components.md` §十；`recipes/navigation.md` §9.7 |

### 2.5 Flexible / MediumFlexible / LargeFlexible AppBar 和 TwoRowsTopAppBar / FlexibleBottomAppBar

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 入口 | `MediumFlexibleTopAppBar`、`LargeFlexibleTopAppBar`、`TwoRowsTopAppBar`、`FlexibleBottomAppBar`；1.5.0-alpha23 毕业（非实验） | `recipes/app-bars.md` §0；`version-baseline.md` §3 |
| 顶部高度 | 全部可折叠 app bar 折叠 **64dp**；MediumFlexible 展开 **112dp**（有副标题 **136dp**）；LargeFlexible 展开 **120dp**（有副标题 **152dp**） | `recipes/app-bars.md` §1 |
| 字体 | MediumFlexible：标题 `headlineMedium`、副标题 `labelLarge`；LargeFlexible：标题 `displaySmall`、副标题 `titleMedium`；Small `TopAppBar` `titleLarge`/`labelMedium` | `recipes/app-bars.md` §1 |
| 通用内部尺寸 | `IconSize` 24dp；`AvatarSize` 32dp；`LeadingSpace`/`TrailingSpace` 4dp；`IconButtonSpace` 0dp；elevation `Level0`（滚动后 `Level2`） | `recipes/app-bars.md` §1 |
| 形状 | app bar 容器直角 `CornerNone`（圆角暗示“可展开”，app bar 不应暗示） | `recipes/app-bars.md` §2/§9 |
| 颜色/滚动 | 静止与背景同色无容器感；滚动后填 `surfaceContainer` 一档 + `Level2`；折叠跟随 `TopAppBarScrollBehavior`，不要手动动画高度 | `recipes/app-bars.md` §3/§4 |
| 滚动行为 | `pinnedScrollBehavior`、`enterAlwaysScrollBehavior`、`exitUntilCollapsedScrollBehavior`（不存在 `enterAlwaysCollapsedScrollBehavior`） | `recipes/app-bars.md` §3 |
| 参数 | `Medium/LargeFlexibleTopAppBar` 有 `subtitle`、`collapsedHeight`/`expandedHeight`；`TwoRowsTopAppBar` 的 `title`/`subtitle` 带 `expanded: Boolean`；`FlexibleBottomAppBar` 有 `expandedHeight`=`BottomAppBarDefaults.FlexibleBottomAppBarHeight` | `m3e-api-signatures.md` §7 |
| 底部 | `BottomAppBar` 80dp 不再推荐；改为 docked `HorizontalFloatingToolbar` 64dp（`CornerFull` pill、内容左右 8dp、`ContainerExternalPadding` 16dp）；`FlexibleBottomAppBar` 保留 | `recipes/app-bars.md` §0/§1/§2 |
| 禁忌 | 不再推荐 `MediumTopAppBar`/`LargeTopAppBar`（折叠 64 / 展开 112 / 152） | `recipes/app-bars.md` §0 |
| 未覆盖 | `FlexibleBottomAppBarHeight` 的具体 dp 值（仓库只给常量名） | `m3e-api-signatures.md` §7 |

### 2.6 LoadingIndicator / ContainedLoadingIndicator（含形状变换）

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 入口 | `LoadingIndicator`（无参=不确定；`progress: () -> Float`=确定）；`ContainedLoadingIndicator`（带容器）；`PullToRefreshDefaults.LoadingIndicator(state, isRefreshing)` | `m3e-api-signatures.md` §9；`m3e/components.md` §九 |
| 形状变换机制 | 形状通过 `polygons: List<RoundedPolygon>` 传入（默认 `LoadingIndicatorDefaults.IndeterminateIndicatorPolygons` / `DeterminateIndicatorPolygons`）；具体形变序列与多边形个数**未覆盖** | `m3e-api-signatures.md` §9 |
| 尺寸 | `ContainerWidth × ContainerHeight` **48dp × 48dp**；`ActiveSize` **38dp**；`ContainerShape` `CornerFull` | `recipes/feedback.md` §2 |
| 颜色 | 独立：`primary`；容器内：容器 `primaryContainer` / 指示器 `onPrimaryContainer` | `recipes/feedback.md` §4 |
| 使用场景 | 等待 200ms–5s 用 `LoadingIndicator`（不确定态）；<200ms 不显示；>5s 用 determinate `Linear/CircularProgressIndicator`；按钮/卡片内部用 `ContainedLoadingIndicator` | `recipes/feedback.md` §0/§1 |
| `progress` | 必须 lambda `() -> Float`（deferred read）；传普通 Float 每帧重组 | `m3e-api-signatures.md` §9；`compose-patterns.md` §11 |
| 实验标注 | 1.5.0 与 1.6.0-alpha03 仍带 `@ExperimentalMaterial3ExpressiveApi`（含 `LoadingIndicatorDefaults`、`PullToRefreshDefaults.LoadingIndicator`） | `version-baseline.md` §6；`recipes/feedback.md` §5.3 |

### 2.7 Wavy Progress

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 名称 | `LinearWavyProgressIndicator` / `CircularWavyProgressIndicator`（**不是** `WavyProgressIndicator`） | `m3e-api-signatures.md` §9；`version-baseline.md` §6 |
| 线性 token | `Height`/`TrackThickness`/`ActiveThickness` 4dp；`TrackActiveSpace` 4dp；`StopSize` 4dp；`ActiveWaveAmplitude` **3dp**；`ActiveWaveWavelength` **40dp**（不定态 20dp）；`WaveHeight` 10dp | `recipes/feedback.md` §2 |
| 圆形 token | `Size` **40dp**（可 24–240dp）；`TrackThickness`/`ActiveThickness` 4dp；`TrackActiveSpace` 4dp；`ActiveWaveAmplitude` **1.6dp**；`ActiveWaveWavelength` **15dp**；`WaveSize` 48dp | `recipes/feedback.md` §2 |
| API | 确定版有 `stroke`/`trackStroke`/`gapSize`/`stopSize`（线性）/`amplitude: (Float) -> Float`/`wavelength`/`waveSpeed`；不确定版 `amplitude: Float`（0–1）；圆形同构无 `stopSize` | `m3e-api-signatures.md` §9 |
| 形状 | 全圆 `CornerFull` | `recipes/feedback.md` §3 |
| 颜色 | 已进度 `primary`；轨道 `secondaryContainer`（圆形不定轨道透明） | `recipes/feedback.md` §4 |
| 使用规则 | 同一流程只用一种变体（官方要求） | `recipes/feedback.md` §5.2 |
| Reduce Motion | 减少动效模式下波浪振幅应关闭或弱化 | `recipes/feedback.md` §7 |
| 触发默认 | 1.5.0 稳定线无 opt-in（未列入 §6 残留列表） | `version-baseline.md` §6 |

### 2.8 ToggleButton（胶囊）与 Connected 组

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 入口 | `ToggleButton`、`FilledTonalToggleButton`、`ElevatedToggleButton`、`OutlinedToggleButton`；**无 text 样式**；`FilledTonalToggleButton` 原名 `TonalToggleButton`（alpha25 重命名） | `recipes/buttons.md` §0.2；`m3e-api-signatures.md` §4 |
| 默认形状 | `CornerFull` = **`CircleShape` 真 pill**，不是 `RoundedCornerShape(20.dp)` | `recipes/buttons.md` §9.7；`components-catalog.md` §Buttons |
| 尺寸 | `ToggleButtonSize` 是 value class（仅 `height: Dp`），五档 = 32/40/56/96/136dp；默认 `ToggleButtonDefaults.size` = **Small（40dp）**；`buttonSize` 同时决定默认 shapes、contentPadding、图标尺寸与排版 | `m3e-api-signatures.md` §4；`recipes/buttons.md` §5.5 |
| 形状翻转 | 默认选中（selected）= square 档对应圆角（12/12/16/28/28dp）；pressed = 8/8/12/12/16；round/square 选中互换 → “round 选中变方、square 选中变圆” | `recipes/buttons.md` §2；`recipes/icon-buttons.md` §2 |
| 颜色 | Filled 未选中 `surfaceContainer`→`onSurfaceVariant`，选中 `primary`→`onPrimary`；Tonal 未选中 `secondaryContainer`→`onSecondaryContainer`，选中 `secondary`→`onSecondary`；Elevated 未选中 `surfaceContainerLow`→`primary`，选中 `primary`→`onPrimary`；Outlined 未选中 `outlineVariant` 描边→`onSurfaceVariant`，选中 `inverseSurface`→`inverseOnSurface` | `recipes/buttons.md` §0.2 |
| 图标 | 未选中 outlined，选中 filled（无 filled 时加粗） | `recipes/buttons.md` §6.6 |
| 标签 | 两个状态 label 长度接近，避免宽度跳动；切换二元选择，label/颜色/形状可同时变化 | `recipes/buttons.md` §6.6 |
| 形状 API | `ToggleButton(shapes: ToggleButtonShapes = ToggleButtonDefaults.shapesFor(buttonSize))`，`ToggleButtonDefaults.pressedShape`；连通组用 `ButtonGroupDefaults.connected*ButtonShapes()`（返回 `ToggleButtonShapes`：default/pressed/checked 三态） | `m3e-api-signatures.md` §4；`compose-patterns.md` §8 |
| 已知限制 | 无 `ToggleButtonGroup` 组组件；connected 选择组需自行 `FlowRow` + 逐项传同一 position shapes 并加语义；`ToggleButtonDefaults.size` 默认 Small 而非 Medium | `recipes/button-groups.md` §0/§5.2/§9.4；`api-index.md` |
| 场景 | 设置项用 `Switch`，工具条用 `ToggleButton`；只确实存在选中态时用 toggle | `m3e/components.md` §十一；`recipes/icon-buttons.md` §6.3 |

### 2.9 PrimaryTabRow / SecondaryTabRow

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 变体 | `PrimaryTabRow`（页面主分区，短指示条默认 24dp 宽 × 3dp 高）；`SecondaryTabRow`（页面内次级分区，3dp 主色指示条整 Tab 宽 + 1dp 分隔线）；可滚动为 `PrimaryScrollableTabRow` / `SecondaryScrollableTabRow` | `recipes/tabs.md` §0/§1 |
| 废弃 | `TabRow` `@Deprecated` → `SecondaryTabRow`；`ScrollableTabRow` → `SecondaryScrollableTabRow`（**替代是 Secondary 不是 Primary**） | `recipes/tabs.md` §0/§8 |
| 可滚动宽度 | `minTabWidth` 默认 `TabRowDefaults.ScrollableTabRowMinTabWidth` = **90dp**；`edgePadding` 默认 `TabRowDefaults.ScrollableTabRowEdgeStartPadding`（非 16dp）；旧 9 参重载 `@Deprecated(HIDDEN)` | `recipes/tabs.md` §0/§5.4/§9.4/§9.5 |
| 图标在文字前 | `LeadingIconTab`（`icon` **必填**，水平布局保持 48dp 高）；`Tab(icon=...)` 图标在文字上方，行高变 **72dp**（`LargeTabHeight`；token `IconAndLabelTextContainerHeight` 64dp 未被布局使用） | `recipes/tabs.md` §1/§5.5/§9.1 |
| 使用规则 | 2–5 个分区用固定 tab，>5 可滚动或改用导航栏；tab 标签短（1–2 词）不换行；tab 是分区切换不是分页 | `recipes/tabs.md` §6/§8 |
| 陷阱 | Secondary 也有 3dp 主色指示条，选中文字/图标是 `onSurface` 不是 `primary`；不要给 tab 容器套圆角；切 tab 不销毁内容状态（`rememberSaveable`/`pagerState`） | `recipes/tabs.md` §9.2/§9.3/§9.7 |

---

## 3. 动效（Motion Physics）

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 接口 | `MotionScheme` 是 interface：`defaultSpatialSpec()`/`fastSpatialSpec()`/`slowSpatialSpec()` + `defaultEffectsSpec()`/`fastEffectsSpec()`/`slowEffectsSpec()`（各 `<T> : FiniteAnimationSpec<T>`）；companion `standard()` / `expressive()` | `m3e-api-signatures.md` §1 |
| 取用 | `MaterialTheme.motionScheme.xxxSpec<T>()`；`LocalMotionScheme` 自 1.5.0-alpha27 已移除 | `m3e-api-signatures.md` §1；`m3e/components.md` §二注 |
| 两套方案 | `MotionScheme.expressive()`：更有表现力，**MaterialExpressiveTheme 默认且官方推荐**；`MotionScheme.standard()`：更克制、接近传统观感 | `design-tokens.md` §4.3/§4.10；`m3e/motion-physics.md` §三 |
| **确切 spring 常量** | **未覆盖**。仓库明确声明 `stiffness`/`dampingRatio` 常量在 `StandardMotionTokens`/`ExpressiveMotionTokens` 源码中，且“本文件不抄数值，不要把数值抄进代码”；仅位置标注为 `MotionSchemeKeyTokens` | `m3e/motion-physics.md` §首表/§五；`m3e/compose-api.md` §七；`recipes/shapes.md` |
| 自定义示例数值 | `design-tokens.md` §4.9 的 `playfulMotionScheme()` 是**自定义示例**，不是框架 standard/expressive 值：default effects `DampingRatioNoBouncy/1600`；default spatial `0.6/700`；fast effects `NoBouncy/3800`；fast spatial `0.6/1400`；slow effects `NoBouncy/800`；slow spatial `0.6/300` | `design-tokens.md` §4.9 |
| spatial / effects | Spatial = 位置、尺寸、旋转、圆角等位移类（expressive 允许过冲回弹，standard 收敛）；Effects = 颜色、透明度、内容淡入淡出（**无过冲，禁止 bouncy**） | `m3e/motion-physics.md` §二；`m3e-api-signatures.md` §1；`design-tokens.md` §4.4 |
| 速度档映射 | Bottom sheet 展开 / Navigation rail 展开 → default spatial；Rail 内容透明度 → default effects；Switch 手柄位移 / Button 按压位移（小组件）→ fast spatial；Switch 颜色变化 → fast effects；**整屏动画/全屏内容刷新 → slow**（spatial 或 effects 按属性） | `m3e/motion-physics.md` §6.1 |
| 档位原则 | 多数动效留 default；fast 只给小组件即时反馈；slow 只给全屏叙事 | `m3e/motion-physics.md` §6.1 |
| 禁止事项 | 禁止 `tween(300)` 包弹簧或为弹簧补 `delay`；禁止硬编码 `spring(dampingRatio=...)`；同屏同类交互同档；不要自己写时长 | `m3e/motion-physics.md` §四；`compose-patterns.md` §10 |
| 可中断 | 手势驱动动画须支持中途接管（`DeferredAnimatedContent`/`DeferredAnimatedVisibility`，速度传递） | `m3e/motion-physics.md` §四 |
| Reduce Motion（手机） | 无官方手机 Compose 指南；检测 `Settings.Global.ANIMATOR_DURATION_SCALE == 0f`（或 `LocalMotionDurationScale`）；**spatial 退化为瞬时/极短，effects（颜色/透明度）可保留**；`MotionScheme` 组件自动继承降级，自写 `spring(...)` 需自己接 | `recipes/foundations.md` §4.2；`m3e/motion-physics.md` §6.3 |
| Reduce Motion（组件侧） | 系统开启移除动画时弹簧自动退化；`compose-patterns.md` 称“不要自己再加 `if (animationsDisabled)` 分支”（与上条自写动画的处理不矛盾） | `compose-patterns.md` §10 |
| 大转场禁 bouncy | **未覆盖**（仓库无“大转场禁用 bouncy”原句）。最接近规则：整屏/大转场用 slow 档，slow 只给全屏叙事 | `m3e/motion-physics.md` §6.1 |
| 触觉 | M3E 无专属 haptics 规范；点击 `VIRTUAL_KEY`，成功/失败 `CONFIRM`/`REJECT`，长按 `LONG_PRESS`，picker 用 `CLOCK_TICK`；过度使用造成不适 | `recipes/foundations.md` §4.1 |
| 旧缓动令牌 | 未删除，仅弹簧不适用处回退；具体时长/曲线值**未覆盖**（仓库要求读 `MotionTokens` 源码） | `m3e/motion-physics.md` §五 |
| 组件自动接入 | `MaterialExpressiveTheme` 内组件自动使用所选 motionScheme；`MaterialExpressiveTheme` 默认 `MotionScheme.expressive()` | `design-tokens.md` §4.3/§4.10 |
| 测试 | 动画测试用 `runWithoutImplicitWait` + 手动推进时钟；`hasPendingWork` 判断待处理工作 | `m3e/motion-physics.md` §四 |

---

## 4. 形状 morph

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 三个层级 | 主题 `Shapes`（8 档，`MaterialTheme.shapes.*`）；`MaterialShapes`（35 个 `RoundedPolygon`，表现性预设）；`PolygonShape`/`MorphPolygonShape`（`androidx.compose.foundation.shape`，**不在 material3**） | `recipes/shapes.md` §0 |
| 按压 morph 机制 | 组件接受 `XxxShapes`（含 default/pressed/selected 多态形状）；`Button`/`IconButton` 的 `shapes =` 重载才有按压收缩动画，`shape =` 旧重载不变形；按下切 `pressedShape`，通过 `interactionSource` 驱动 | `recipes/buttons.md` §5.6/§9.5；`m3e-api-signatures.md` §4；`recipes/icon-buttons.md` §0 |
| `ButtonDefaults.shapes()` / `shapesFor(height)` | 返回 `ButtonShapes`；`ButtonDefaults.shapesFor(buttonHeight)` 按高度给 round 外框 + 对应 pressedShape；`IconButtonDefaults.shapes(shape = IconButtonDefaults.standardShape, pressedShape = IconButtonDefaults.mediumPressedShape)` 显式构造；无按高度取 square 的公开工厂（`ButtonDefaults.squareShape` 固定 12dp） | `m3e-api-signatures.md` §4；`recipes/icon-buttons.md` §5.4；`recipes/buttons.md` §5.4/§5.6 |
| 支持的组件 | `Button`/`FilledTonalButton`/`ElevatedButton`/`OutlinedButton`/`TextButton`（`ButtonShapes`）；`IconButton` 族（`IconButtonShapes`、`IconToggleButtonShapes`）；`ToggleButton` 族（`ToggleButtonShapes`）；`SplitButtonLayout`（`SplitButtonShapes`）；`Chip`（`ChipShapes`）；`VerticalDragHandleDefaults.shapes()`（`DragHandleShapes`） | `api-index.md` L226/253/255/296/314；`recipes/containers.md` §173/181；`m3e-api-signatures.md` §4 |
| 选中翻转 | 按钮/图标/切换按钮选中态形状翻转（round↔square），是官方有意设计（“selected buttons should change shape”） | `recipes/buttons.md` §2；`recipes/icon-buttons.md` §2；`recipes/button-groups.md` §2 |
| 35 个 MaterialShapes | `Circle`、`Square`、`Slanted`、`Arch`、`Fan`、`Arrow`、`SemiCircle`、`Oval`、`Pill`、`Triangle`、`Diamond`、`ClamShell`、`Pentagon`、`Gem`、`Sunny`、`VerySunny`、`Cookie4Sided`、`Cookie6Sided`、`Cookie7Sided`、`Cookie9Sided`、`Cookie12Sided`、`Ghostish`、`Clover4Leaf`、`Clover8Leaf`、`Burst`、`SoftBurst`、`Boom`、`SoftBoom`、`Flower`、`Puffy`、`PuffyDiamond`、`PixelCircle`、`PixelTriangle`、`Bun`、`Heart` | `recipes/shapes.md` §1；`m3e-api-signatures.md` §2 |
| MaterialShapes 使用范围 | 作为表现性形状/装饰容器/高亮时刻使用；可原样用或以 `toShape(startAngle)`/`toPath(startAngle)` 取 Shape/Path（**均为 `@Composable` 扩展且需 `@ExperimentalMaterial3ExpressiveApi`**）；也可做 Morph 端点 | `recipes/shapes.md` §1/§3；`m3e-api-signatures.md` §2 |
| 形状 Do / Don't | Do：仅给 1-2 个高亮时刻用表现性形状；morph 表达状态翻转（录制↔停止、收藏↔取消）；选中态同时保留颜色/图标；Do：配 `*Container` 角色。Don't：给普通容器/卡片套奇形（shape scale 才是全局语言）；纯装饰循环 morph；只靠形状区分选中（TalkBack 读不到）；表现性形状上叠竞争色彩 | `recipes/shapes.md` §4 |
| 许可/使用禁忌 | **未覆盖**“许可”层面的授权声明；仅见上述使用范围与 Do/Don't | `recipes/shapes.md` |
| MorphPolygonShape | `MorphPolygonShape(start, end, progress)` 在 draw 阶段读 progress，不触发重组；端点须**结构相似**（任意互变会中间帧破碎）；progress spec 取 `MaterialTheme.motionScheme.fastSpatialSpec()`；`CornerRounding` 有 `radius`+`smoothing`（1.5.0-beta01 起 `dp()`/`fraction()` 工厂） | `recipes/shapes.md` §3；`m3e/motion-physics.md` §6.2 |
| PolygonShape | `PolygonShape`（`androidx.compose.foundation.shape`）`transform {}` 在 outline 解析时执行，不触发重组；`copy()` 保留原形；Compose 1.13 工厂 `PolygonShape.circle()` / `PolygonShape.star(...)`；旧 `transformed()`/`scaledToFit()` 已删 | `recipes/shapes.md` §2；`m3e-api-signatures.md` §2 |
| 陷阱 | `MaterialShapes` ≠ `Shapes`（不能塞进 `MaterialTheme(shapes=...)`）；`toShape()` 只认归一化几何；不要绕过主题自建形状体系 | `recipes/shapes.md` §5 |
| 1.6.0-alpha02 | `Shapes` 新增 `full`/`none` 槽位（`ShapeDefaults.Full`/`.None`）；修复 `Shapes.copy()` 重置 M3E 三档的问题；1.5.0 稳定线仍为 8 档 | `recipes/shapes.md` §0；`version-baseline.md` §3 |

---

## 5. Typography emphasized

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 槽位数 | 1.5.0 线 30 槽位 = 15 base（Display/Headline/Title/Body/Label × Large/Medium/Small）+ 15 `*Emphasized`（`displayLargeEmphasized` … `labelSmallEmphasized`，与基础样式一一对应）；1.4.0 仅 15 | `design-tokens.md` §2；`m3e/color-typography-shape.md` §2.1 |
| 访问 | `MaterialTheme.typography.titleLargeEmphasized` | `design-tokens.md` §2 |
| 与 baseline 关系 | 不是简单加粗，token 值在 `TypographyTokens`；仓库未给出 15 个 emphasized 的具体字号/字重/行高 → **数值未覆盖** | `design-tokens.md` §2 |
| 1.6.0-alpha03 行为变更 | 只传基础样式时，`*Emphasized` 改为按 M3 强调字阶派生（不再复制基础样式）；影响默认 `MaterialTheme` 与 `TimePicker` 滚动字段；自定义应显式传或 `Typography(fontFamily=…)` | `m3e/color-typography-shape.md` §2.2；`version-baseline.md` §4 |
| 字距修正 | 1.5.0 发 `displayLarge` -0.2sp / `titleMedium` 0.2sp / `bodyMedium` 0.2sp；1.6.0-alpha02 改为 -0.25sp / 0.15sp / 0.25sp；同批 `displayLargeEmphasized` -0.25sp、`bodyLargeEmphasized` 0.5sp | `design-tokens.md` §2；`version-baseline.md` §4 |
| 15 基础样式值 | displayLarge 57/64/400/-0.25sp；displayMedium 45/52/400/0；displaySmall 36/44/400/0；headlineLarge 32/40/400/0；headlineMedium 28/36/400/0；headlineSmall 24/32/400/0；titleLarge 22/28/400/0；titleMedium 16/24/500/0.15sp；titleSmall 14/20/500/0.1sp；bodyLarge 16/24/400/0.5sp；bodyMedium 14/20/400/0.25sp；bodySmall 12/16/400/0.4sp；labelLarge 14/20/500/0.1sp；labelMedium 12/16/500/0.5sp；labelSmall 11/16/500/0.5sp | `design-tokens.md` §2 |
| 默认字体 | `FontFamily.SansSerif`（Android 上 Roboto）；`Typography` 无 `defaultFontFamily` 属性，用 `Typography(fontFamily = …)` 重载或逐个 `TextStyle.fontFamily` | `design-tokens.md` §2；`m3e/color-typography-shape.md` §2.2 |
| 何时用 emphasized | 用于**引导注意**：headline、标题与关键动作（headlines and actions）；重量更重、字号更大、颜色与间距配合；编辑式标题层级。**未覆盖**逐字阶的“标题/标签/正文分别何时用 emphasized”细分规则 | `expressive-design-tactics.md` §3；`design-tokens.md` §2 |
| 使用原则 | 用强调字阶创造 editorial-like moments；用不同基础样式建立层级；可变字体轴（M3E 排版靠可变字体轴增强表现力，移动侧细节待查） | `expressive-design-tactics.md` §3；`m3e/color-typography-shape.md` §2.2 |
| 其他 | 1.2.0-alpha03 起 `includeFontPadding` 默认 `false`，行高 `Trim.None` + `Alignment.Center`；Compose 1.12 起可下载字体支持 font variation settings；无障碍须验证系统大字号布局 | `m3e/color-typography-shape.md` §2.2 |
| 文本强调替代 | 1.3.0 前可用 `Surface/surfaceVariant` + `onSurface/onSurfaceVariant` 中性组合与字重区分 | `m3e/design-system.md` §三 |

---

## 6. material3 1.5.0 API 事实与限制

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| `expressiveLightColorScheme` | 存在；`fun expressiveLightColorScheme(): ColorScheme`，1.5.0-alpha18 引入（API 参考标注 1.5.0-alpha23）；1.5.0 稳定线无 opt-in；KDoc：MaterialExpressiveTheme 的默认浅色方案，深色用 `darkColorScheme()` | `compose-api-full.md` L1160-1190；`m3e/compose-api.md` §一；`m3e/color-typography-shape.md` §1.4 |
| `expressiveDarkColorScheme` | **不存在（未覆盖任何记录）**；全部深色示例使用 `darkColorScheme()` | `SKILL.md` §Standard theme scaffold；`m3e-api-signatures.md` §1 |
| `MaterialExpressiveTheme` 签名 | `MaterialExpressiveTheme(colorScheme: ColorScheme? = null, motionScheme: MotionScheme? = null, shapes: Shapes? = null, typography: Typography? = null, content: @Composable () -> Unit)` | `m3e-api-signatures.md` §1 |
| 默认回退 | 全部参数可空：`null` → `expressiveLightColorScheme()` / `MotionScheme.expressive()` / `Shapes()` / `Typography()`；嵌套在已有 expressive 主题内时 `null` **继承外层**而非重置 | `m3e-api-signatures.md` §1；`version-baseline.md` §6 |
| 用法示例 | `MaterialExpressiveTheme(colorScheme = if (dark) darkColorScheme() else expressiveLightColorScheme(), motionScheme = MotionScheme.expressive(), typography = …, shapes = …, content = content)` | `SKILL.md` §Standard theme scaffold；`compose-api-full.md` L1172-1190 |
| 主题兼容 | 向后兼容，所有 M3 组件可在 `MaterialExpressiveTheme` 内工作；动态取色 API 31+ 需回退 | `m3-vs-m3e-diff.md` §3 Notes；`m3e/compose-api.md` §一 |
| 1.5.0 仍带 `@ExperimentalMaterial3ExpressiveApi` | `LoadingIndicator` / `ContainedLoadingIndicator` / `LoadingIndicatorDefaults`；`MaterialShapes`、`RoundedPolygon.toShape()`/`.toPath()`、`Morph.toPath()`；`PullToRefreshDefaults.LoadingIndicator` 及其两个颜色属性；`SliderDefaults.Thumb`；已 `@Deprecated(HIDDEN)` 的 `DropdownMenuItem(shapes=…)` 旧重载；`AppBarWithSearch` 带 `@ExperimentalMaterial3Api` | `m3e-api-signatures.md` §opt-in；`version-baseline.md` §6 |
| Opt-in 规则 | 先不写，编译报 “requires opt-in” 时再加 `@OptIn(ExperimentalMaterial3ExpressiveApi::class)` | `m3e-api-signatures.md` §opt-in |
| 已毕业（1.5.0 非实验） | `MaterialExpressiveTheme`、`expressiveLightColorScheme`、`ToggleButton`、FAB Menu、`ButtonGroup`、`SplitButtonLayout`、Flexible AppBar 系列、`FlexibleBottomAppBar`、`Horizontal/VerticalFloatingToolbar`、slot `SearchBar`+`SearchBarState`、`carouselParallaxScrollEffect`（1.5.0-alpha28 引入） | `version-baseline.md` §3；`m3e/components.md` §一~§十 |
| Shapes API 限制 | `Button` 无 `size` 参数，五档靠 `shapesFor(height)`+`contentPaddingFor(height)`+`Modifier.heightIn(min=height)`；无 `ButtonDefaults.SmallContainerHeight`；`ButtonDefaults.MinHeight` 默认 40dp，仅开启默认关闭的 `ComposeMaterial3Flags.isPrecisionPointerComponentSizingEnabled` 且精确指针时才 36dp；`ButtonDefaults.squareShape` 公开固定 12dp，无按高度方角工厂 | `recipes/buttons.md` §1/§5.4/§9；`m3e-api-signatures.md` §4 |
| `ButtonGroup` 限制 | 无 `size` 参数；`overflowIndicator` 必填；无组级 composable 容器承载 connected；connected 需手动 `FlowRow` + `ToggleButton` + 三个位置 shapes | `recipes/button-groups.md` §1/§9.1/§9.3/§9.7 |
| `SplitButton` 限制 | 无 `SplitButton` composable | `version-baseline.md` §6；`m3e-api-signatures.md` §4 |
| 其他 API 限制 | `DateInput` 无公开 composable（日期输入用 `DatePicker`+`DisplayMode.Input`）；`TimeInput` 仍用 `TimePickerState`；`SearchBarState.animateToExpanded()/animateToCollapsed()` 是 suspend（无 `show()/hide()`）；`ScrollField` 1.6.0-alpha03 才有 `flingBehavior`；`RangeSliderState.activeRangeStart/End` → `startValue/endValue`；`Slider`/`RangeSlider` 自 alpha29 `onValueChange` 必填、参数顺序变 | `m3e/components.md` §四/§九；`version-baseline.md` §6；`m3e/compose-api.md` §四 |
| 1.5.0 行为变更 | `Slider`/`RangeSlider` 无状态重载弃用；`SecureTextField` 默认 `TextObfuscationMode.System`；`BottomSheet` 不再自动移除 `PartiallyExpanded` anchor；`LocalMotionScheme` 弃用改 `MaterialTheme.motionScheme`；`Checkbox` 尺寸/对齐重校（`ComposeMaterial3Flags.isCheckboxStylingFixEnabled`）；`TopAppBarDefaults` 的 `isAtTop` 改名 **`isAtStart`**；水平 `NavigationItem` 高对比标签色用 `selectedTextColorStartIconPosition` | `version-baseline.md` §4 |
| `NavigationBarItem`/`NavigationRailItem` 选中标签色 | 1.4.0 起 `onSurface` → `secondary`；恢复需手设 `selectedTextColor = MaterialTheme.colorScheme.onSurface` | `version-baseline.md` §2；`m3e/color-typography-shape.md` §1.4 |
| 颜色不可变 | 1.2.0-alpha08 起 `ColorScheme` 不可变，必须重建 | `version-baseline.md` §2 |
| 1.6.0 预览线（非稳定） | `Shapes.full`/`none`、`Typography` 派生变更、`carouselParallaxScrollEffect` 重构、`ScrollField` 新参数 | `version-baseline.md` §4 |
| 1.5.0 仍无 | `material3-a2ui`（1.0.0-alpha03 独立 artifact）；`navigation3` 不存在（`navigation3-runtime`/`navigation3-ui`） | `version-baseline.md` §1 |
| ToggleButton 组无公开 shapes API | **未覆盖**该表述。实际：`ToggleButtonShapes`/`ToggleButtonDefaults.shapesFor(size)` 与 `ButtonGroupDefaults.connected*ButtonShapes()` 均公开，但无组级 composable | `m3e-api-signatures.md` §4；`api-index.md` |
| `ColorScheme` 48 角色 | 见 §1；注意 `design-tokens.md` 将 Fixed 与 SurfaceContainer 标为 [M3E] | `design-tokens.md` §1.1 |

---

## 7. Secondary Tabs 全部 token 与规格

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| 入口 | `SecondaryTabRow(selectedTabIndex) { Tab(...) }`；可滚动 `SecondaryScrollableTabRow(selectedTabIndex, minTabWidth = 90dp)` | `recipes/tabs.md` §0/§5.3/§5.4 |
| 容器高度 | `ContainerHeight` **48dp** | `recipes/tabs.md` §1 |
| 带图标 + 文字高度 | `Tab(icon=...)` 实际 **72dp**（`LargeTabHeight`；token `IconAndLabelTextContainerHeight` 64dp 未使用） | `recipes/tabs.md` §1/§9.1 |
| 分隔线 | `DividerHeight` **1dp**（整行下方 `HorizontalDivider`，色 `outlineVariant`） | `recipes/tabs.md` §1/§3 |
| 指示条 | `SecondaryIndicator` 默认 **3dp** 高、`primary` 色、宽度跟随整个选中 Tab（`matchContentSize = false`），整 Tab 宽度滑动 | `recipes/tabs.md` §1/§3 |
| Primary 对比 | Primary 指示条默认 24dp 宽 × 3dp 高，**3dp 圆角**（`RoundedCornerShape(3.dp)`） | `recipes/tabs.md` §1/§2 |
| 图标尺寸 | `IconSize` **24dp** | `recipes/tabs.md` §1 |
| 标签字体 | `LabelTextFont` **`titleSmall`** | `recipes/tabs.md` §1 |
| 容器形状 | **直角**（`CornerNone`） | `recipes/tabs.md` §1/§2 |
| elevation | Secondary 行未单列（Primary `ContainerElevation` = `Level0`） | `recipes/tabs.md` §1 |
| 容器背景 | `surface`（透明） | `recipes/tabs.md` §3 |
| 选中色（文字/图标） | Secondary **`onSurface`**（Primary 为 `primary`）；别写反 | `recipes/tabs.md` §3/§9.2 |
| 未选中色（规范） | `onSurfaceVariant` | `recipes/tabs.md` §3/§4 |
| 源码实际默认 | `TabRow` 的 `contentColor` 取 Active 色（Primary=`primary` / Secondary=`onSurface`）；`Tab` 的 `unselectedContentColor` 默认等于 `selectedContentColor`；要严格 `onSurfaceVariant` 须显式 `Tab(unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant)` | `recipes/tabs.md` §3 |
| 状态 | 未选中：规范 onSurfaceVariant / 默认继承选中色；选中：Secondary `onSurface` + 3dp 指示条；按下：全 Tab 区域 state layer；禁用：降透明度不可点；切换指示条平滑滑动不瞬跳 | `recipes/tabs.md` §4 |
| 无障碍 | `Role.Tab`；文字可见、纯图标 tab 需 `contentDescription`；键盘 Tab 进组、左右方向键切换；触控 48dp 高、滚动 tab 宽不小于 48dp；对比度文字 ≥4.5:1、指示条 ≥3:1；切换后保留各 tab 滚动位置 | `recipes/tabs.md` §7 |
| 废弃替代 | `TabRow`→`SecondaryTabRow`、`ScrollableTabRow`→`SecondaryScrollableTabRow`（`@ReplaceWith`）；圆角 tab 是设计错误；用 tab 做分页是用法错误 | `recipes/tabs.md` §8 |
| 陷阱 | tab 容器不可套圆角；`minTabWidth` 默认 90dp 无需显式传；`edgePadding` 默认非 16dp；`LeadingIconTab.icon` 必填；切 tab 不销毁状态 | `recipes/tabs.md` §9 |

---

## 8. 反模式 / 过度使用警告

| 规则 | 内容/数值 | 来源文件 |
| --- | --- | --- |
| Hero moments 上限 | **每产品最多 1-2 个**，过多会分散注意；保持短而惊喜；hero moments 只是聚焦机制 | `expressive-design-tactics.md` §7；`SKILL.md` 原则 7 |
| 形状过度 | 不要给普通容器/卡片套奇形；morph 不要纯装饰；不要只靠形状区分选中；表现性形状上不要叠竞争色彩 | `recipes/shapes.md` §4 |
| 动效过度 | 多数动效留 default；fast 只给小组件即时反馈；slow 只给全屏叙事；不要硬编码 `spring(dampingRatio=...)`；effects 过冲是视觉噪点（禁止）；effects 不用 spatial spec | `m3e/motion-physics.md` §二/§6.1；`compose-patterns.md` §10 |
| 按钮过度 | Filled 一页只放一个主操作（过度破层级）；Elevated 阴影强别滥用；Outlined 与 chips 视觉接近能用 filled/tonal 就别用；不要用按钮堆满界面 | `recipes/buttons.md` §6.1/§6.2 |
| IconButton 过度 | filled 样式不要滥用（一屏一个主操作）；重要性相同的按钮同尺寸 | `recipes/icon-buttons.md` §6.1/§6.2 |
| 导航过度/错误 | 少于 3 个 destination 用底栏是反例（用 tabs）；5+ 用展开 rail 不用 drawer；不要横滑切 destination；同屏不用两个导航组件；`WideNavigationRail` 里用 `NavigationRailItem` 视觉错 | `recipes/navigation.md` §6/§8/§9 |
| 按钮组误用 | connected 组不要混色；不要混搭尺寸；按钮不能 toggle 时不用 connected；不要给 `ButtonGroup` 传 `size`；`ConnectedSpaceBetween` 不是负间距 | `recipes/button-groups.md` §6/§9 |
| 动效/弹簧反模式 | 用 `tween(300)` 包弹簧；`LocalMotionScheme.current`（已移除）；`LoadingIndicator(progress = value)` 每帧重组 | `m3e/motion-physics.md` §四；`compose-patterns.md` §11 |
| 颜色反模式 | `tertiaryContainer` + `primaryContainer` 对比度不足（官方点名）；手写 `Color(0xFF...)`；`Text(color=primary)` 放在 primaryContainer 上 | `compose-patterns.md` §11/§12；`m3e/design-system.md` §四 |
| 触觉过度 | 过度使用会造成不适；只在系统模式未覆盖时创造新模式；遵循系统开关不绕过 | `recipes/foundations.md` §4.1 |
| 动效设计原则映射 | 五条隔离规则：禁止时长卡弹簧、统一从主题取 spec、分类要对（位移/尺寸/旋转=spatial，透明度/颜色=effects）、速度档要一致、可中断 | `m3e/motion-physics.md` §四 |
| M3 外观反模式 | 在 Expressive 目标下选用退役组件（SegmentedButton、NavigationDrawer、基线 NavigationBar/NavigationRail、Medium/LargeTopAppBar、BottomAppBar、40dp SmallFAB、neutral TextButton）会产出“M3-looking”而非“M3E-looking”界面 | `SKILL.md` §Deprecated；`m3-vs-m3e-diff.md` §2 注 |
| 布局反模式 | 给某个组件永久设 8dp elevation（跳过层级非提升强调，官方层级 4/5 只在过渡经过）；自造间距（写 15dp/22dp 而不用 8dp 倍率） | `design-tokens.md` §5/§6.1 |
| Tabs 反模式 | 圆角 tab；用 tab 做分页；纯图标 tab 无 `contentDescription` | `recipes/tabs.md` §7/§8 |
| 未覆盖 | 仓库无独立的“M3E 过度使用清单”章节；以上为分散在 recipes/tactics/motion 文件中的明确警告 | — |

---

## 9. 未覆盖项汇总

| 项 | 说明 | 来源 |
| --- | --- | --- |
| `MotionScheme.expressive()`/`standard()` 的精确 stiffness/dampingRatio 常量 | 仓库明确不抄数值，指向 `StandardMotionTokens`/`ExpressiveMotionTokens`/`MotionSchemeKeyTokens` 源码 | `m3e/motion-physics.md` §首表；`m3e/compose-api.md` §七 |
| 15 个 `*Emphasized` 的具体字号/行高/字重/字距 | 只说明在 `TypographyTokens`、不是简单加粗 | `design-tokens.md` §2 |
| 标题/标签/正文分别何时用 emphasized 的分场景规则 | 只有总原则（headline、标题和动作、editorial moments） | `expressive-design-tactics.md` §3 |
| “大转场禁用 bouncy” 原句 | 只有“全屏/大转场用 slow 档”与 spatial/effects 分离 | `m3e/motion-physics.md` §6.1 |
| `FlexibleBottomAppBarHeight` 具体 dp | 只给常量名 | `m3e-api-signatures.md` §7 |
| `LoadingIndicator` 形变多边形序列/个数 | 只给 `polygons: List<RoundedPolygon>` 参数与默认列表名 | `m3e-api-signatures.md` §9 |
| MaterialShapes 的“许可”声明 | 只有使用范围与 Do/Don't，无授权条款记录 | `recipes/shapes.md` |
| ToggleButton 组无公开 shapes API 的限制表述 | 与该表述相反，相关工厂 API 均公开，但无组级 composable | `m3e-api-signatures.md` §4；`api-index.md` |
| 旧缓动/时长令牌具体数值 | 仓库要求读 `MotionTokens` 源码 | `m3e/motion-physics.md` §五 |
