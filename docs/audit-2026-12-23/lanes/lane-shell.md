# Lane: 外壳 · 主题 · 设计系统 · 共享组件

范围：`app/src/**`（MainActivity、BilumeApp、AppScaffold、AppPaneMode、导航外壳、NavDisplay 装配、BilumeNavDisplay、app 内置 Library/UserSpace 屏幕、BilumeAppTheme、res/values）、`core/designsystem/**`、`core/ui/**`、`core/navigation/**`。
规范基线：`DESIGN.md`（主题 §2、布局 §3、动效 §4、组件 §5、无障碍 §7、反模式 §8）。所有路径相对仓库根。

---

## 1. 主题接线与颜色

### 构成清单

- 入口：`MainActivity.kt:21` 调用 `enableEdgeToEdge()`，`MainActivity.kt:25-31` 以 `setContent { BilumeApp(...) }` 启动。
- 主题状态流：`app/.../theme/BilumeAppTheme.kt:43-55` 将持久化的 `ThemeMode` / `dynamicColor` / `ContrastLevel` 映射为 `BilumeAppThemeState`；`:62-64` 用 `distinctUntilChanged()` 限定只在外观字段变化时发值。
- 主题包装：`theme/BilumeAppTheme.kt:81-103` 解析深色模式、设置状态栏/导航栏图标深浅，用 `Surface(color = background)` 包根内容。
- 渲染主题：`core/designsystem/.../BilumeTheme.kt:50-82`，最终调用 `MaterialExpressiveTheme(colorScheme, motionScheme, shapes = BilumeShapes, typography = BilumeTypography)`。
- 取色：`BilumeTheme.kt:58-66` 动态取色（`dynamicLightColorScheme` / `dynamicDarkColorScheme`，API 31+）优先；否则 `BilumeColors.lightScheme/darkScheme`。
- 品牌种子与三档对比度：`BilumeColor.kt:34` `BrandSeed = Color(0xFFFB7299)`；`:37-42` 生成 light/dark scheme；`:50-51` 对动态 scheme 也调用 `harmonize`；`:141-197` 对比度修正；`:209-244` 二分插值求最小满足比例的颜色。
- 对比度设置入口在设置模块：`feature/settings/.../SettingsSections.kt:149-153` 提供 标准/中/高 三档（超出本 lane，仅作接线证据）。

### 实测数值表

| 属性 | 值 | 位置 |
| --- | --- | --- |
| 动态取色最低 API | `Build.VERSION_CODES.S`（31） | `BilumeTheme.kt:59` |
| 品牌种子 | `#FB7299` | `BilumeColor.kt:34` |
| fallback light primary | HSL(345°, 82%, 38%) | `BilumeColor.kt:58` |
| fallback 浅色 surface/background | HSL(345°, 45%, 98%) | `BilumeColor.kt:73,75` |
| fallback 深色 surface/background | HSL(345°, 25%, 6%) | `BilumeColor.kt:115,117` |
| 对比度 text 目标（Standard / Medium / High） | 4.5 / 7.0 / 10.0 | `BilumeColor.kt:142-146` |
| 对比度 UI(outline) 目标 | 3.0 / 4.5 / 6.0 | `BilumeColor.kt:147-151` |
| 二分插值迭代次数 | 24 | `BilumeColor.kt:237` |
| 对比度修正 pair 数量 | 约 22 组 `fixPair` 调用 | `BilumeColor.kt:154-195` |
| 默认 MotionScheme | `MotionScheme.expressive()` | `BilumeTheme.kt:54`；`BilumeAppTheme.kt:78` |
| 状态栏/导航栏图标深浅 | `isAppearanceLightStatusBars = isAppearanceLightNavigationBars = !darkTheme` | `BilumeAppTheme.kt:88-89` |
| 固定 duration 胶囊 scrim | `0x99000000` | `core/ui/.../VideoCard.kt:240` |
| 固定播放器控件容器 | `0x66000000`；顶部/底部 scrim black 0.65/0.75 | `feature/video/.../PlayerPane.kt:130-132` |
| 品牌种子 icon 背景 | `#FB7299` | `res/values/colors.xml:3` |
| XML 主题父级 | `android:Theme.Material.Light.NoActionBar` / night `.NoActionBar` | `res/values/themes.xml:3`；`res/values-night/themes.xml:3` |

### 交互逻辑

- 系统/浅色/深色由 `darkTheme: Boolean?` 表达；`null` 走 `isSystemInDarkTheme()`（`BilumeAppTheme.kt:37,81`）。
- `BilumeTheme` 用 `remember(context, darkTheme, dynamicColor, contrast)` 缓存 scheme（`BilumeTheme.kt:58`）。
- 动态色仍会经过 `harmonize`（`BilumeTheme.kt:65`），即 Standard 档也会低比例改动动态调色板中未达 4.5:1 的 pair。
- 状态栏图标切换在 `SideEffect` 中执行（`BilumeAppTheme.kt:85-90`）。

### 发现的偏差 / 问题

1. **动态色 scheme 缓存键缺少壁纸/系统调色板变化。** `BilumeTheme.kt:58` 只以 `context, darkTheme, dynamicColor, contrast` 为 key；`dynamicLightColorScheme(context)` 的系统颜色变化不会触发重算（`context` 实例不变），需配置变更或进程重建才会刷新。DESIGN §2 要求主色来自动态取色（`DESIGN.md:34`）。
2. **fallback 不是 material3 种子生成方案。** DESIGN 写“从 `#FB7299` 种子生成的深色方案”（`DESIGN.md:34`），实现用固定 HSL 手工色表（`BilumeColor.kt:57-139`），未调用 material color utilities 的 seed→tonal palette；浅/深主色与 on* 配对是人为选定后靠 `harmonize` 兜底。可接受但属于偏离文字规范，需记录为有意实现或补 seed 生成。
3. **对比度修正不覆盖所有承载面。** `harmonizeContrast` 只检查 `surface`、`surfaceContainerHighest`、`surfaceVariant`（`BilumeColor.kt:173-195`），未检查 `surfaceContainerLow/Container/High`；大量卡片用 `surfaceContainerLow`（`BilumeCard.kt:39`）、骨架用 `surfaceContainerHigh`（`BilumeFeedback.kt:49`）。测试只验证同样几组 pair（`BilumeContrastTest.kt:97+` 后续），渲染到 `surfaceContainerLow` 上的文字对比度未有证据。
4. **`harmonize` 会改背景色 token 本身**（如 `fixPair(s.onSurface, s.surface, ...)` 同时调整 fg/bg，`BilumeColor.kt:173-176`），导致 Standard 档的动态色也可能被改到偏离系统动态色；DESIGN 期望动态色保留（文档注释也写“Colors already meeting... left untouched” `BilumeColor.kt:47-48`），但失败时直接改 surface 而同屏其它容器仍引用旧 surface 关系，可能造成 tonal 阶梯不协调。
5. 主题测试仅覆盖映射函数与 scheme 数学（`app/src/test/.../AppThemeMappingTest.kt:15-32`、`BilumeContrastTest.kt:18-95`），无 Compose UI 测试验证真实 `MaterialExpressiveTheme` 输出、状态栏图标实际值或动态色切换。

---

## 2. 排版与 tabular figures

### 构成清单

- `val BilumeTypography: Typography = Typography()`（`BilumeTheme.kt:24`）。
- 传入 `MaterialExpressiveTheme(typography = BilumeTypography)`（`BilumeTheme.kt:78`）。
- 测试断言 15 baseline + 15 emphasized 存在、字号/行高相等（`BilumeContrastTest.kt:71-95`）。
- 等宽数字采用调用点显式 `.copy(fontFeatureSettings = "tnum")`，无全局 typography 配置。

### 实测数值表

| 属性 | 值 | 位置 |
| --- | --- | --- |
| Typography 实例 | 默认 `Typography()`，无任何样式覆盖 | `BilumeTheme.kt:24` |
| emphasized 样式总数 | 15（M3 1.5.0 默认） | `BilumeContrastTest.kt:80-89` |
| 中文 emphasized 字重校正 | **未配置**（无 600/500 覆盖） | 全仓 grep 无 `fontWeight` 覆盖；`BilumeTheme.kt:24` |
| letterSpacing 归零 | **未配置** | 同上 |
| includeFontPadding=false | **未配置** | 同上 |
| 全局 tabular figures | **未配置**；由 13 处调用点手动复制 `"tnum"` | `SemanticBadge.kt:39`、`VideoCard.kt:213`、`BangumiDetailScreen.kt:302,313`、`BangumiScreen.kt:420`、`DynamicCard.kt:335,365,609,635`、`MessagesScreen.kt:426,450`、`MessageThreadScreen.kt:456`、`ProfileTabContent.kt:944`、`SearchScreen.kt:840`、`PlayerPane.kt:836,1036,1253` |
| 顶栏标题样式 | `titleLargeEmphasized` | `BilumeTopAppBar.kt:48` |
| Medium/Large Flexible 顶栏标题 | 使用组件默认（未显式传 style） | `BilumeTopAppBar.kt:96-102,156-162` |
| 顶栏 subtitle | `labelLarge`（medium）/ `titleMedium`（large） | `BilumeTopAppBar.kt:117,177` |
| 导航栏标签 | `labelMediumEmphasized` | `AppScaffold.kt:190,211,230,252` |
| 按钮标签 | `labelLargeEmphasized` | `BilumeButton.kt:61` |
| 默认“重试”文案 | 硬编码中文 `"重试"` | `BilumeStateMessage.kt:85`；（`BilumeTopAppBar.kt:39` 默认 `"返回"`） |

### 发现的偏差 / 问题

1. **核心缺口：DESIGN 的中文校正完全未落地。** 规范要求 display/headline/title/label 的 emphasized 用 600、body emphasized 用 500，所有中文正文/标题 `letterSpacing = 0`，`includeFontPadding = false`，小字号额外加 1–2sp 行高（`DESIGN.md:43-46`）。实现直接 `Typography()`（`BilumeTheme.kt:24`），沿用 M3 默认（含负字距与默认字重）。`BilumeContrastTest.kt:90-95` 只断言字号/行高一致，未断言字重、字距或 `fontFeatureSettings`。
2. **tabular figures 没有统一入口。** 规范要求数字统一 tabular（`DESIGN.md:47`），但 `tnum` 是 18 处点状复制；本 lane 的 app 屏幕完全漏掉：`UserSpaceScreen.kt:145`（关注/粉丝/投稿计数）、`LibraryScreens.kt:199`（“N 个视频”）均未加 `tnum`。另外 player/comment 之外的页面数字会因比例数字跳动。
3. **硬编码中文默认文案绕过 `strings.xml`。** `BilumeStateMessage.kt:85` `"重试"`、`BilumeTopAppBar.kt:39` `"返回"`；项目已有 `R.string.action_retry` / `action_back` 并在 `ShortLinkScreen.kt:86,100` 使用。影响 i18n 与 `/values-en`。
4. Flexible top app bar 未显式指定标题样式，依赖 M3 组件内部 typography；与 Small 顶栏的 `titleLargeEmphasized` 并列时需真机确认字号/字重一致（目前无证据）。

---

## 3. 形状体系

### 构成清单

- `val BilumeShapes: Shapes = Shapes()`（`BilumeTheme.kt:30`）。
- 形状单测断言 `large = 16dp`、`largeIncreased = 20dp`、`extraLarge = 28dp`（`BilumeContrastTest.kt:64-68`）。
- 动态形状：`MaterialShapes.Sunny.toShape()` 仅用于状态图标底（`BilumeStateMessage.kt:87`）；LoadingIndicator 由组件内部使用 MaterialShapes；ToggleButton 形状变形由 M3 组件内部完成（`BilumeToggle.kt:51`）。
- 按钮/图标按钮形状 morph：`ButtonDefaults.shapes()`（`BilumeButton.kt:67,75,83`）、`IconButtonDefaults.shapes()`（`BilumeButton.kt:115,125`）。
- 卡片：`BilumeCard` 默认 `MaterialTheme.shapes.largeIncreased`（`BilumeCard.kt:40,72`），颜色默认 `surfaceContainerLow`（`:39`），默认内边距 16dp（`:41`）。
- 封面：`VideoCover` 默认 `MaterialTheme.shapes.medium`（`VideoCard.kt:258`，调用 `:119,170`）；时长徽标 `SemanticBadge` 用 `extraLarge`（`SemanticBadge.kt:32`）。

### 实测数值表

| 组件 | 形状 token / 数值 | 位置 |
| --- | --- | --- |
| 卡片（BilumeCard 默认） | `largeIncreased` 20dp | `BilumeCard.kt:40` |
| 视频卡（Grid/List） | `largeIncreased` 20dp | `VideoCard.kt:108,154` |
| 视频封面 | `medium` 12dp | `VideoCard.kt:119,170,258` |
| 骨架卡（Grid/List） | `largeIncreased` 20dp | `Skeleton.kt:45,67` |
| 骨架标题条 | `extraSmall` 4dp | `Skeleton.kt:105,112` |
| 空/错态图标容器 | `Sunny`（80dp 容器 + 40dp 图标） | `BilumeStateMessage.kt:87,175-190` |
| Snackbar | `SnackbarDefaults.shape`（默认 extraSmall） | `BilumeFeedback.kt:89` |
| 消息气泡（自己/对方） | 手写 `RoundedCornerShape` 20/16/4dp | `MessageThreadScreen.kt:475-489` |

### 发现的偏差 / 问题

1. **视频卡形状与 DESIGN 首页 feed 条目冲突。** DESIGN §3 写“视频卡为透明无边框 `BilumeCard`（`shapes.large`）”（`DESIGN.md:83`），§5 卡片条也写 `shapes.large`（`DESIGN.md:170`）；实现用 `largeIncreased` 20dp（`VideoCard.kt:108,154`）。规范自身在 §2 又写“卡片容器默认 `largeIncreased`”（`DESIGN.md:52`），属文档内冲突；实现选择了 20dp，需在规范层统一，避免审计时反复报同一项。
2. **消息气泡手写圆角，绕过 shape token。** `MessageThreadScreen.kt:475-489` 写死 20/16/4dp，DESIGN 要求自己 `primaryContainer + largeIncreased`(20)、对方 `surfaceContainerHighest + large`(16)（`DESIGN.md:86`）；视觉接近但 4dp 尾角并非 token，且未来 shape 调整不会跟随。
3. `SemanticBadge` 使用 `extraLarge` 28dp 实现胶囊（`SemanticBadge.kt:32`），在徽标高度下视觉等同 Full；DESIGN §2 写“chip 与 FAB：Full”（`DESIGN.md:52`）。视觉可接受，但 token 语义不一致（`MaterialTheme.shapes` 无 Full，需 `CircleShape`/`RoundedCornerShape(50)`；当前实现依赖角半径大于高度）。
4. 未见同心圆角处理逻辑（如外层 28 内层递减）或自动检查；`BilumeCard` 内可任意嵌套任意 shape 的 Surface（如 `BilumeStateMessage` 80dp Sunny 内放 40dp 图标）。

---

## 4. 间距与尺寸 token

### 构成清单

- `BilumeSpacing` 常量集合：`CompactHorizontal 16`、`RegularHorizontal 24`、`CardPadding 16`、`ListItemGap 12`、`SectionGap 24`、`TouchTarget 48`、`Icon 24`、`StateIcon 40`（`BilumeFeedback.kt:102-126`）。
- `BilumeWidthClass.horizontalPadding`：Compact 16dp，其余 24dp（`BilumeWidthClass.kt:35-36`），单测锁定（`BilumeWidthClassTest.kt:60-66`）。
- 使用统计：`BilumeSpacing` / `horizontalPadding` 共 216 处引用、分布在 20 个源文件（grep 统计）；同期 main source 中 dp 字面量共 757 处。
- 本 lane 的屏幕与组件仍大量直接写 dp（见 §11）。

### 实测数值表（本 lane 代表值）

| 属性 | 值 | 位置 |
| --- | --- | --- |
| 历史/收藏/稍后再看列表内边距 | `PaddingValues(16.dp)`（所有宽度） | `LibraryScreens.kt:103,193,215,287` |
| 列表项间距 | `Arrangement.spacedBy(12.dp)` | `LibraryScreens.kt:104,194,216,288` |
| 用户空间列表内边距 | `PaddingValues(16.dp)` | `UserSpaceScreen.kt:110` |
| 用户空间列表项间距 | `spacedBy(12.dp)` | `UserSpaceScreen.kt:111` |
| 用户空间头部行间距 | `spacedBy(8.dp)`、头像 64dp、Spacer 16dp | `UserSpaceScreen.kt:114,122,124` |
| 状态页外边距 | 水平 24dp、垂直 32dp | `BilumeStateMessage.kt:91` |
| 状态页内容最大宽 | Empty 320dp / Error 360dp | `BilumeStateMessage.kt:98,132` |
| 状态页垂直节奏 | 16 / 8 / 24dp | `BilumeStateMessage.kt:107,113,121,142,148,156` |
| 骨架卡文本列上边距 | 8dp | `Skeleton.kt:54`；`VideoCard.kt:129` |
| 骨架元信息占位宽 | 72dp / 48dp | `Skeleton.kt:130,137` |
| 视频列表缩略图宽 | 136dp | `VideoCard.kt:289` |
| 时长徽标内缩 | 6dp | `VideoCard.kt:290` |
| 骨架元信息行高 | 1×style lineHeight，bar = 0.75× | `Skeleton.kt:120-125` |
| 骨架详情占位 | 16:9 封面、标题 20dp、头像 40dp、徽标 32dp | `Skeleton.kt:194-238` |
| 启动 loading 尺寸 | 24dp | `BilumeApp.kt:94` |

### 发现的偏差 / 问题

1. **页面边距未按宽度档切换。** 规范要求 Compact 16dp、其余 24dp（`DESIGN.md:59`；“只有两档”）。`LibraryScreens.kt:103,193,215,287`、`UserSpaceScreen.kt:110` 一律 16dp，在 Medium/Expanded/Large/XL 上少了 8dp，且未调用 `BilumeWidthClass.horizontalPadding`。这是壳内页面直接违反规范的高确定性项。
2. **本 lane 未使用最大内容宽。** 规范要求 feed 最大 1280dp、阅读内容最大 720dp（`DESIGN.md:62`）；`LibraryScreens` / `UserSpaceScreen` 列表直接用 `weight(1f).fillMaxWidth()`（`LibraryScreens.kt:101-102`、`UserSpaceScreen.kt:108-109`），在 XL 窗口下整行拉满，无居中上限。
3. **`BilumePage` 是死代码。** `BilumePage` 定义于 `BilumeSurface.kt:55-68`（默认 `WindowInsets.safeDrawing`），全仓仅此一处定义、无调用点（grep `BilumePage(` 结果 1 条即定义）；各页面改用 `BilumeSurface` 自行处理 insets，导致 edge-to-edge 行为分散、易漂移。
4. **间距常量存在两套来源。** `BilumeSpacing.CompactHorizontal/RegularHorizontal` 与 `BilumeWidthClass.horizontalPadding` 重复描述同一规则（`BilumeFeedback.kt:104-107` vs `BilumeWidthClass.kt:35-36`）；调用者各取一套，未来改一处会漂移。
5. **触控目标未强制。** 规范要求 ≥48dp（`DESIGN.md:60`）；`BilumeSpacing.TouchTarget = 48dp` 已定义（`BilumeFeedback.kt:119`）但无引用约束；`BilumeSkeleton` 外部传入尺寸、图标 18dp 按钮标签条等依赖组件默认最小尺寸，未见全局 lint/测试断言。

---

## 5. 宽度档与导航外壳

### 构成清单

- 宽度档枚举与阈值：`BilumeWidthClass.kt:26-63`（Compact/Medium/Expanded/Large/XL；600/840/1200/1600），`rememberBilumeWidthClass` 通过 `currentWindowAdaptiveInfo(supportLargeAndXLargeWidth = true)` 取得 `windowSizeClass.minWidthDp`（`BilumeWidthClass.kt:82-90`）。
- 断点单测：`BilumeWidthClassTest.kt:9-57` 覆盖全部边界、竖横屏、分屏、自由窗口。
- 外壳映射：`AppScaffold.kt:56-69`。
- Chrome 显示条件：`AppScaffold.kt:75-78`。
- 四种 chrome：`ShortBar`（`ShortNavigationBar`，`AppScaffold.kt:177-196`）、`BottomBar`（`NavigationBar`，`:199-215`）、`CollapsedRail`（`NavigationRail`，`:218-234`）、`ExpandedRail`（`WideNavigationRail`，`:237-257`）。
- 徽标：仅 MESSAGES 项、`unreadMessages > 0` 时 `BadgedBox` + `Badge`，超出 99 显示 `99+`（`AppScaffold.kt:265-274`）。
- 图标：`NavigationItemIcon` 的 `Icon` 一律 `contentDescription = null`（`:277,280`），由条目 label 承担语义；`iconKey` 映射（`:293-299`）。
- Pane 模式：`AppPaneMode.kt:13-44`；`SecondaryScreen.kt:82-84` 把 `VideoScreen` 的两栏结果同步进 `paneModeState`；离开时 `VideoScreen.kt:119` 重置为 SinglePane。

### 实测数值表

| 宽度档 | PaneMode | 外壳 | 位置 |
| --- | --- | --- | --- |
| Compact (<600) | 任意 | `BottomBarShort` → `ShortNavigationBar` | `AppScaffold.kt:60,184` |
| Medium (600–839) | SinglePane | `RailCollapsed` → `NavigationRail` | `AppScaffold.kt:62,223` |
| Medium (600–839) | TwoPane | `BottomBar` → `NavigationBar` | `AppScaffold.kt:63,204` |
| Expanded (840–1199) | 任意 | `RailExpanded` → `WideNavigationRail` | `AppScaffold.kt:65-68,242` |
| Large (1200–1599) | 任意 | `RailExpanded` | `AppScaffold.kt:65-68` |
| XL (≥1600) | 任意 | `RailExpanded` | `AppScaffold.kt:65-68` |
| Chrome 显示条件 | `backStackSize == 1 && !hasPendingShortLink` | | `AppScaffold.kt:75-78` |
| 单测 | 五种宽度 + chrome 条件全通过断言 | | `AppScaffoldTest.kt:10-65` |

### Insets 处理表

| 场景 | 内容区处理 | 位置 |
| --- | --- | --- |
| Chrome 隐藏（二级页/短链） | `safeDrawing`（Top+Horizontal+Bottom）padding，并 `consumeWindowInsets(safeDrawing)` | `AppScaffold.kt:106-112` |
| 显示 Rail | 内容 `safeDrawing`（Top+End+Bottom）padding，消费 Start | `AppScaffold.kt:113-121` |
| 显示 BottomBar/ShortBar | 内容 `safeDrawing`（Top+Horizontal）padding；底部交给导航条 | `AppScaffold.kt:122-126` |
| Root Surface | 不消费 insets，仅铺 `background` | `BilumeAppTheme.kt:97-103` |

### 发现的偏差 / 问题

1. **Medium + TwoPane 的底部导航分支在真实导航栈中不可达。** `AppPaneMode.TwoPane` 目前只由 `VideoScreen` 上报（`SecondaryScreen.kt:82-84`、`VideoScreen.kt:100-119`），而 `VideoRoute` 是二级路由，入栈后 `backStack.size >= 2`（深链也构造 `[Home, Video]`：`core/navigation/.../DeepLink.kt:155-156`），`shouldShowNavigationChrome` 返回 false（`AppScaffold.kt:78`）→ 整个 chrome 隐藏，`NavigationBar` 不渲染。该分支及对应测试（`AppScaffoldTest.kt:30-36`）验证的是不可达映射，DESIGN §3 的“双窗格按规范用底部 NavigationBar”（`DESIGN.md:82`）在当前 UI 中没有实际呈现路径。
2. **内容槽位在断点切换时结构位置会变化，KDoc 声称“同一 composition slot”缺少保证。** `AppScaffold` 的 `content()` 放在 `Row > Box` 中（`AppScaffold.kt:147-154`）；显示 Rail 时 `Row` 内在 `Box` 之前插入 Rail（`:129-146`），从 Compact（Box 位于 Row 第 0 槽，且 Column 下方有 ShortBar）切到 Medium（Box 变为 Row 第 1 槽）时，`Box` 的结构索引改变、Column 子项数变化（`:128-173`）。代码未用 `movableContentOf`、`key` 或 `SubcomposeLayout` 保持内容身份（全仓 grep 无 `movableContent`）；因此 `NavDisplay` 及其内部非 saveable 的 `remember` 状态可能被销毁重建，与 KDoc 注释 `AppScaffold.kt:82-84` 和 DESIGN “断点切换只换外壳，不重建页面栈”（`DESIGN.md:82,94`）不符，至少属于高风险未验证项。
3. **`ShortBar` 在 `ShortNavigationBar` 内再包一层 `Row` 并给 item 设 `weight(1f)`**（`AppScaffold.kt:182-195`）。M3 Expressive `ShortNavigationBar` 自身提供 RowScope 布局；再套 `fillMaxWidth` 的子 Row 会覆盖其默认排布/间距策略，且 5 个等宽 item 是否与官方 ShortNavigationBar 的视觉尺寸一致需真机截图验证（仓库无对应 UI 快照）。
4. **`ShortNavigationBarItem` 的 label 显式覆盖为 `labelMediumEmphasized`**（`AppScaffold.kt:190`），其余三种 chrome 亦同（`:211,230,252`）；M3 各导航组件默认 label 样式（通常 `labelMedium`）被统一改写为 emphasized。规范未规定导航标签用 emphasized，需确认是有意设计还是误把 emphasize 当默认。
5. **WideNavigationRail 恒为展开态、不可收合。** `rememberWideNavigationRailState(initialValue = Expanded)` 且每个 item `railExpanded = true`（`AppScaffold.kt:243,253`），没有菜单/切换入口；与“展开 Rail（带标签）”一致，但 `WideNavigationRail` 的状态 API 被固定为常量，折叠态永不使用。
6. **`BilumeWidthClass` 未暴露高度档。** DESIGN §3 定义了 Short<480 / Medium 480–899 / Tall≥900（`DESIGN.md:73-78`），也定义双栏条件用到 `height < 480`；`core:designsystem` 的包装层仅按宽度分类（`BilumeWidthClass.kt:26-90`），高度判断被推到 `feature/video/.../VideoModels.kt:49`，壳层无高度 token。
7. **导航栏 badge 文案在 M3 `Badge` 中无 `tnum`**（`AppScaffold.kt:270-273`），与 DESIGN“数字统一 tabular”不一致（仅 `labelSmall` 默认）。
8. **`AppScaffold` 的 `selectedDestination` 取 `backStack.firstOrNull()`**（`BilumeApp.kt:152-154`）：根切换后正确；但 `NavigationRail`/`NavigationBar` 的 onClick 是 `switchRoot`（`BilumeApp.kt:159-162`），当前二级页（chrome 隐藏）无导航入口，返回只能靠页面内 back/系统返回——与“二级页隐藏底栏/Rail”一致。

---

## 6. NavDisplay 转场与 Reduce Motion

### 构成清单

- `BilumeNavDisplay.kt:289-326` 给 `NavDisplay` 装配 `transitionSpec` / `popTransitionSpec` / `predictivePopTransitionSpec`、`onBack`、`entryDecorators`、`entryProvider`。
- 转场函数：`reducedMotionFade()`（`:337-339`）、`rootSwitchFade()`（`:342-343`）、`sharedAxisX()`（`:352-363`）。
- entry decorators：`rememberSaveableStateHolderNavEntryDecorator()` + `rememberViewModelStoreNavEntryDecorator()`（`:109-112`）。
- `backStack` 生命周期：`rememberBilumeBackStack`（`BilumeBackStack.kt:26-38`）在 `BilumeReadyApp` 中创建，`NavDisplay` 在 `AppScaffold` 内容里。
- Reduce Motion：`BilumeMotion.kt:41-99`（`LocalReduceMotion` 覆盖、`LocalSystemReduceMotion` 内容观察者）；`rememberReduceMotion()`（`:58-60`）；辅助 spec 降级为 `snap()`（`:113-141`）；`pressScale` 降为 1f（`:240-252`）。

### 实测数值表

| 场景 | 非 Reduce Motion | Reduce Motion | 位置 |
| --- | --- | --- | --- |
| push | `slideInHorizontally(defaultSpatialSpec)` 从 +width/4 进入 + `fadeIn(fastEffectsSpec)`；旧内容向 -width/4 退出 + fade | 150ms fade in/out `tween` | `BilumeNavDisplay.kt:297,352-362,337-339` |
| pop | 新内容从 -width/4 进入（`enterFromStart = true`），旧内容向 +width/4 退出 | 150ms fade | `BilumeNavDisplay.kt:301,360` |
| 根切换（target 无 previousEntries） | `fadeIn(defaultEffectsSpec)` + `fadeOut(fastEffectsSpec)` | 150ms fade | `BilumeNavDisplay.kt:296,342-343` |
| 预测返回 | 依 swipeEdge：Right→`enterFromStart=false`；Left/None→`true` | 150ms fade | `BilumeNavDisplay.kt:303-316` |
| `SwipeEdge` 魔数 | Left=0, Right=1, None=2（手写复制 `androidx.navigationevent.NavigationEvent`） | — | `BilumeNavDisplay.kt:331-334` |
| 共享轴位移量 | width / 4 | — | `BilumeNavDisplay.kt:357,360`；`BilumeMotion.kt:199,202` |
| press scale | 0.985，`fastSpatialSpec` | 1f | `BilumeMotion.kt:220,248-249` |
| Reduce Motion 观察节流 | 监听 `Settings.Global.ANIMATOR_DURATION_SCALE`，仅 `== 0f` 视为 reduced | — | `BilumeMotion.kt:68-99` |
| 骨架脉动 | 900ms，alpha 1→0.6，Reverse，FastOutSlowInEasing | 静态 alpha 1.0 | `BilumeFeedback.kt:52-73` |
| 加载指示器 | `LoadingIndicator()` | 未单独降级（依赖 M3/系统动画缩放） | `BilumeFeedback.kt:33-35` |
| 转场尺寸裁剪 | `SizeTransform(clip = false)` | 同 | `BilumeNavDisplay.kt:362` |

### 发现的偏差 / 问题

1. **无共享元素/shared bounds。** DESIGN §4 要求“列表 → 视频详情 shared axis X + 封面/标题 shared bounds；详情返回反向 shared bounds”（`DESIGN.md:149-150`）；`BilumeNavDisplay` 只有 sharedAxisX 位移动画，全仓 grep `sharedElement|SharedTransition|sharedBounds` 为 0。壳层没有 `SharedTransitionLayout` 或等价 API 接入点。 DESIGN.md:238 已自认该项未接入，代码侧确认仍为 0 实现。
2. **转场实现重复且 `BilumeMotion` 提供的转场 helper 未被使用。** `BilumeMotion.sharedAxisX`（`BilumeMotion.kt:181-211`）与 `BilumeMotion.fadeThrough`（`:148-172`）全仓无外部调用（grep 仅定义处）；`BilumeNavDisplay` 另写一份 `sharedAxisX`（`:352-363`），`HomeScreen.kt:293-313` 又内联一份。三处各维护导致参数/语义漂移风险。
3. **预测返回的 swipeEdge 映射与魔数。** 使用手写常量 0/1/2（`BilumeNavDisplay.kt:331-334`）而非库暴露常量，依赖 `androidx.navigationevent.NavigationEvent` 的整型契约（注释即明示），升级依赖后可能静默错向；且只区分左右/无，不接入滑动进度做可中断的连续转场（DESIGN 要求预测返回可中断，见 `DESIGN.md:149-150,128`）。
4. **Reduce Motion 判定只看 `ANIMATOR_DURATION_SCALE == 0f`。** 系统动画缩放 0.5x 或开发者“动画时长缩放=关闭”的非 0 情形不算 reduce；`DESIGN.md` 写“系统移除动画”（`DESIGN.md:165`），按 0 判定合理，但 `LocalReduceMotion` 只有代码可注入（`BilumeMotion.kt:41`），没有应用内无障碍开关入口证据。
5. **根切换识别依赖 `targetState.previousEntries.isEmpty()`**（`BilumeNavDisplay.kt:296`），而 `switchRoot` 通过 `replaceAll` 清栈替换（`NavigationStack.kt:86-88,113-116`）；对多层根切换与同层替换的区分依赖 Nav3 scene 内部字段，缺少对应测试（`core:designsystem` 与 app 无 NavDisplay 转场单测/UI 测试）。
6. **`pressScale` 默认 0.985 与 DESIGN 视频动作栏 0.96 不一致**（`BilumeMotion.kt:220` vs `DESIGN.md:84`）；本 lane 的 `BilumeCard` 使用 0.985 符合卡片规范，但公共 helper 的默认值会被复用时需调用方覆盖，无参数校验。
7. **Wavy 进度的 Reduce Motion 降级分散在 feature 层。** `LibraryScreens.kt:401-410`（本 lane）、`HomeScreen.kt:817-829`、`ProfileTabContent.kt:917-928` 各自写 `if (reduceMotion) LinearProgressIndicator else LinearWavyProgressIndicator`，但 track 颜色各不同：Home `surfaceContainerHighest`、Profile `surfaceVariant`、`LibraryScreens` 用默认（`:407-410`）；`core:ui` 无统一封装，DESIGN §4 的“Reduce Motion 下退回静态平直进度”仅局部实现；`CircularWavyProgressIndicator` 多处（`MessageThreadScreen.kt:389,510`、`CommentSheet.kt:250`、`DanmakuSheets.kt:601,722`、`PlayerPane.kt:490`）未见对应降级分支（feature 范围，供交叉核对）。
8. **系统 Reduce Motion 的 `LoadingIndicator` 与 `BilumeSkeleton` 之外的 M3 形状 morph 未由 `BilumeMotion` 接管**：`BilumeButton` 的 `ButtonDefaults.shapes()` 等 M3 组件在系统动画缩放为 0 时表现依赖 material3 内部实现，未有测试证据。

---

## 7. 焦点与键盘

### 构成清单

- `Modifier.bilumeFocusBorder(shape, color = primary, width = 2.dp)`（`BilumeFocus.kt:36-60`）：`onFocusChanged` 记录焦点，`drawWithContent` 在内容上方内缩描边，`translate(stroke/2, stroke/2)` + `Stroke`。
- `Modifier.bilumeInitialFocus(focusRequester, enabled)`（`BilumeFocus.kt:72-88`）：仅在 `InputMode.Keyboard` 时于下一帧请求焦点。
- 接入点（grep `bilumeFocusBorder` 共 8 处调用）：`BilumeButton.kt:68,76,84`（三种按钮）、`BilumeButton.kt:116,125`（图标按钮两变体）、`BilumeCard.kt:65`、`MessageThreadScreen.kt:383`；`bilumeInitialFocus` 0 处调用。

### 实测数值表

| 属性 | 值 | 位置 |
| --- | --- | --- |
| 焦点描边宽度 | 2dp | `BilumeFocus.kt:39` |
| 描边颜色 | `MaterialTheme.colorScheme.primary` | `BilumeFocus.kt:38` |
| 描边位置 | 内缩，`outlineSize = size - stroke`，`translate(stroke/2)` | `BilumeFocus.kt:49-55` |
| 初始焦点触发条件 | 仅 `InputMode.Keyboard` | `BilumeFocus.kt:76-79` |
| 焦点描边接入面 | Button 3 + IconButton 2 + Card 1 + 会话 1 | 上列 |
| 未接入面 | ToggleButton（`BilumeToggle.kt:51`）、导航项（`AppScaffold.kt:186,207,226,248`）、TopAppBar 默认色（依赖内部） | 见清单 |

### 发现的偏差 / 问题

1. **`bilumeInitialFocus` 完全未接入。** 定义在 `BilumeFocus.kt:72`，全仓 0 调用点；DESIGN §7 已自认“全局外壳尚未接入”（`DESIGN.md:202`），因此键盘进入页面时首焦点位置无保证，键盘可达性未验收。
2. **`BilumeChoiceToggleGroup` 的 ToggleButton 无焦点描边**（`BilumeToggle.kt:50-58`）；登录方式/设置分段项/选集等关键选择控件依赖 M3 默认 indication，未消费 `bilumeFocusBorder`。`BilumeTopAppBar` 通过 `BilumeIconButton` 间接覆盖；`NavigationBarItem`/`RailItem` 未覆盖（M3 默认）。
3. `bilumeFocusBorder` 未包 `Modifier.semantics` 或 clearAndSetSemantics，不影响语义；但它在 `BilumeCard` 上包裹整个 Surface（`BilumeCard.kt:61-66`），卡片圆角大于内部内容时描边跟随 shape，符合要求。无键盘导航平面测试（无 instrumented test）。
4. 焦点描边对 `enabled=false` 的按钮仍会在自身获得焦点时绘制（若可聚焦），未判断禁用态；`BilumeButton` 把 `bilumeFocusBorder` 放在 `modifier` 链上（`BilumeButton.kt:68`），禁用时通常不可聚焦，实际风险低，但无测试。

---

## 8. Snackbar、edge-to-edge 与状态栏

### 构成清单

- 根 Snackbar：`SnackbarHostState` 在 `BilumeReadyApp` 创建（`BilumeApp.kt:131`），`showMessage` 调用 `showSnackbar(message)`（`:133-137`）；`BilumeSnackbarHost` 放内容 Box 底部居中（`:170,191-194`）。
- 组件：`BilumeSnackbarHost`（`BilumeFeedback.kt:82-94`）用 `SnackbarDefaults.shape/color/contentColor`，无自定义 padding/action。
- 状态栏/导航栏图标深浅：`BilumeAppTheme.kt:85-90`；`enableEdgeToEdge()`（`MainActivity.kt:21`）；window background（`res/values/themes.xml:4`）。
- 外壳 insets：见 §5 表。
- 根内容 Surface：`BilumeAppTheme.kt:97-103`。

### 实测数值表

| 属性 | 值 | 位置 |
| --- | --- | --- |
| Snackbar 形状 | `SnackbarDefaults.shape`（M3 默认） | `BilumeFeedback.kt:89` |
| Snackbar 颜色 | `SnackbarDefaults.color/contentColor` | `BilumeFeedback.kt:90-91` |
| 根 Snackbar 对齐 | 内容 Box `Alignment.BottomCenter`，无内边距/insets 处理 | `BilumeApp.kt:191-194` |
| 首页局部 Snackbar 内边距 | 水平 `horizontalPadding`、垂直 12dp | `HomeScreen.kt:327-331`（交叉参照） |
| 根 Snackbar 持续时间 | 默认（`showSnackbar(message)` 未传 duration/action） | `BilumeApp.kt:135` |
| 错误 liveRegion | 仅 Error 状态 `LiveRegionMode.Polite` | `BilumeStateMessage.kt:133` |
| 根加载（bootstrap） | 24dp `BilumeLoading`，Box 语义 `contentDescription = loadingLabel` | `BilumeApp.kt:86-94` |

### 发现的偏差 / 问题

1. **根 Snackbar 没有任何 insets/安全区或水平边距保护。** 它仅 `align(Alignment.BottomCenter)`（`BilumeApp.kt:193`），依赖父 Box 已被 AppScaffold padding；在 chrome 隐藏页面（`AppScaffold.kt:106-112` padding safeDrawing）尚可，但在 BottomBar 场景内容区底部没有额外 padding（`:122-126`），Snackbar 会紧贴底栏上沿；且与 HomeScreen 的 12dp 垂直 padding、水平边距不一致（`HomeScreen.kt:327-331`），IME 弹出时无 `imePadding()`，可能被键盘遮挡。DESIGN 要求“所有页面 edge-to-edge，处理 status/navigation/IME insets”（`DESIGN.md:62`）。
2. **Snackbar 无 action/undo 能力。** `showMessage` 只接受 `String`（`BilumeApp.kt:133`），`BilumeSnackbarHost` 也不暴露 `SnackbarHostState.showSnackbar` 的 actionLabel/withDismissAction；DESIGN §5 写 Snackbar 用于“瞬时失败或可撤销操作”（`DESIGN.md:181`），当前只支持第一条。
3. **硬编码中文默认文案**（同 §2）：`BilumeStateMessage.kt:85`、`BilumeTopAppBar.kt:39`，未走 `strings.xml`；`/values-en` 存在（`app/src/main/res/values-en/strings.xml`），这些默认值不会本地化。
4. **状态栏图标依据 `darkTheme` 布尔值，未考虑高对比/动态色下的墙纸明暗或播放器全屏暗底。** `BilumeAppTheme.kt:88-89` 全局统一；播放器全屏/半透明 scrim 场景是否临时改图标无证据（feature 范围）。另外 `findActivity()` 对非 Activity context 返回 null（`:106-110`），预览/测试下不执行设置逻辑，属可接受降级。
5. **`BilumeSnackbarHost` 仅用 `SnackbarDefaults.shape`**（`:89`），文档注释称 `extraSmall` shape，但未显式约束；若 M3 默认变化会静默改变外观。Snackbar 颜色沿用 inverse surface 对，未做本 lane 对比度测试。

---

## 9. 共享加载、空态与错误态

### 构成清单

- 骨架：`BilumeSkeleton`（`BilumeFeedback.kt:46-70`）；尺寸常量 `SkeletonPulseMinAlpha = 0.6f`、`SkeletonPulseMillis = 900`（`:72-73`）。
- 视频卡骨架：`VideoCardSkeleton`（`Skeleton.kt:37-92`），Grid/List 两形态；`SkeletonGrid`（`:158-183`）；`VideoDetailSkeleton`（`:191-256`）。
- 加载：`BilumeLoading`（`BilumeFeedback.kt:33-35`，封装 `LoadingIndicator`）。
- 状态页：`BilumeStateMessage`（`BilumeStateMessage.kt:81-166`）支持 Loading/Empty/Error；`StatusPage` 包装（`StatusPage.kt:76-109`）另有 Offline（映射为 `BilumeState.Error` + `WifiOff`，`:96-101`）。
- `BilumeState` 模型：`BilumeStateMessage.kt:32-64`（Empty 默认图标 `Inbox`，Error 默认 `Warning`）。
- 错误文案映射：`UiMessage.kt:49-120`（`AppError.toUiMessage()`，跨模块共享，`StatusPage`/`BilumeStateMessage` 本身不直接消费）。
- 骨架与状态组件接入点（grep）：`BilumeSkeleton` 15 处在 `core/ui/.../Skeleton.kt`；`StatusPage(` 分布在 dynamic/messages/profile/search/...；`BilumeStateMessage(` 在 bangumi/messages/settings/video/comment 等。

### 实测数值表

| 属性 | 值 | 位置 |
| --- | --- | --- |
| 骨架基础色 | `surfaceContainerHigh`（可覆盖） | `BilumeFeedback.kt:49` |
| 骨架形状 | `MaterialTheme.shapes.medium`（可覆盖） | `BilumeFeedback.kt:48` |
| 骨架脉动 alpha | 1.0 → 0.6，900ms，Reverse，FastOutSlowInEasing | `BilumeFeedback.kt:55-73` |
| 骨架 Reduce Motion | 静态 alpha 1.0（无 transition） | `BilumeFeedback.kt:52-54` |
| 骨架标题条 | 行高 × 0.7；首行 100%、次行 70–80% | `Skeleton.kt:98,55-58,82-85` |
| 骨架元信息条 | 行高 × 0.75；宽 72dp / 48dp | `Skeleton.kt:120-139` |
| 视频详情骨架 | 16:9 直角封面、标题 20dp×2、头像 40dp、徽标 72×32 | `Skeleton.kt:194-238` |
| StateMessage 容器 | 80dp `Sunny`，图标 40dp | `BilumeStateMessage.kt:87,175-190` |
| StateMessage 标题/正文 | `titleMediumEmphasized` / `bodyMedium` + `onSurfaceVariant` | `BilumeStateMessage.kt:110,116-117,145,151-152` |
| Error liveRegion | `LiveRegionMode.Polite` | `BilumeStateMessage.kt:133` |
| 状态图标色（Empty/Error） | `surfaceContainerHigh/onSurfaceVariant`；`errorContainer/onErrorContainer` | `BilumeStateMessage.kt:104-105,139-140` |
| 失败文案示例 | “网络不可用 / 检查网络连接后重试”，`canRetry=true` | `UiMessage.kt:50-55` |

### 发现的偏差 / 问题

1. **视频详情骨架与 v3/当前布局尺寸不一致，且仍是旧纵向布局占位。** `VideoDetailSkeleton` 使用 16:9 直角、40dp 头像（`Skeleton.kt:225`），而 DESIGN 当前视频页要求 UP 主行 44dp 头像（`DESIGN.md:84`）、v3 左右双栏；作为共享骨架在视频页迁移后需重写，否则“数据到达时布局不跳动”失效。另 `SkeletonTitleLines` 用 `style.lineHeight.toDp()`（`Skeleton.kt:145-146`），依赖 M3 Typography 显式行高；默认 `Typography()` 的 lineHeight 已设定，但若字号/行高被手动改（CJK 校正计划中）需同步。
2. **Empty/Offline 不设 liveRegion，仅 Error 设置**（`BilumeStateMessage.kt:133`）；DESIGN §7 要求“错误用 liveRegion 宣布”，未要求空态，但离线映射为 Error 时走 Error 分支具备 liveRegion，符合。可保留为观察项。
3. **UI 状态组件把“离线”降级成普通 Error 图标**（`StatusPage.kt:96-101` 用 `WifiOff`），语义可接受；但 `StatusPage` 只是 `BilumeStateMessage` 的薄包装，两套状态模型（`StatusPageState` vs `BilumeState`）并存，调用方在 feature 中混用，易出现文案/按钮行为不一致（DESIGN §5 统一采用 `BilumeStateMessage`，`DESIGN.md:180`）。`StatusPage` 自身还硬编码默认文案“网络不可用 / 检查网络连接后重试”（`StatusPage.kt:57-58`）与 `UiMessage.kt:50-52` 重复。
4. **`BilumeSkeleton` 没有内容替换动画。** DESIGN §4 要求“数据返回后内容用 Crossfade 覆盖 skeleton，不做半透明交叉叠帧”（`DESIGN.md:162`）；`BilumeSkeleton` 本身只画占位，是否 Crossfade 由 feature 各自决定（本 lane 无实现证据），共享层未提供 `SkeletonCrossfade` 或等价封装。
5. **多处 wavy 进度颜色/Reduce Motion 分支重复**（见 §6 第 7 条），`LibraryScreens.kt:407-410` 直接 `LinearWavyProgressIndicator(progress = { progress }, modifier = progressModifier)`，未传 `trackColor`、未显式 `stroke` 参数；`HomeScreen`/`ProfileTabContent` 传不同 `trackColor`，视觉不统一。

---

## 10. 共享内容组件（VideoCard / SemanticBadge / UserAvatar / BiliImage / RichText）

### 构成清单

- `VideoCard` / `VideoCardLayout` / `VideoCover` / `DurationBadge` / `VideoCardDimens`（`VideoCard.kt:47-293`）；`VideoCardData`（`VideoCard.kt:47-64`）。
- `SemanticBadge` / `LevelBadge`（`SemanticBadge.kt:24-59`）。
- `UserAvatar`（`UserAvatar.kt:39-93`）；`BiliImage`（`BiliImage.kt:28-76`）；`ImageUrl` 辅助（`ImageUrl.kt`）。
- `RichText`（`RichText.kt:1-203`）；`SectionHeader`（`SectionHeader.kt`）。
- `SkeletonGrid` / `VideoCardSkeleton` / `VideoDetailSkeleton` 已在 §9。

### 实测数值表

| 属性 | 值 | 位置 |
| --- | --- | --- |
| 封面宽高比 | 16:10 | `VideoCard.kt:288` |
| 列表缩略图宽 | 136dp | `VideoCard.kt:289` |
| 时长徽标内缩 | 6dp | `VideoCard.kt:290` |
| 网格封面解码目标宽 | 240dp | `VideoCard.kt:291` |
| 默认解码目标宽 | 128dp | `VideoCard.kt:292` |
| 渐晕/时长角标容器 | `0x99000000`，文字 `Color.White` | `VideoCard.kt:234-235,240` |
| 网格标题 | `titleSmallEmphasized`，2 行 | `VideoCard.kt:132-136` |
| 列表标题 | `titleMediumEmphasized`，2 行 | `VideoCard.kt:183-187` |
| UP 名 | `labelMediumEmphasized`，`onSurfaceVariant` | `VideoCard.kt:205-206` |
| 播放量 | `bodySmallEmphasized` + `tnum` | `VideoCard.kt:213` |
| 封面占位底色/图标 | `surfaceContainerHigh`，`onSurfaceVariant` | `VideoCard.kt:268,274` |
| SemanticBadge 形状 | `extraLarge` 28dp；文字 `labelSmallEmphasized` + `tnum`；padding 8/2dp | `SemanticBadge.kt:32,38-39` |
| 等级徽标色 | `tertiaryContainer/onTertiaryContainer` | `SemanticBadge.kt:57-58` |
| 头像默认尺寸 | 40dp；<32dp 用 labelSmallEmphasized/16dp 图标 | `UserAvatar.kt:43,68-80` |
| 头像形状/底 | `CircleShape`，`surfaceContainerHigh` | `UserAvatar.kt:58-59` |
| BiliImage | `crossfade(false)`、`allowHardware(true)`、失败回退原图一次 | `BiliImage.kt:53-71` |
| 启动 loading | `BilumeLoading(size 24dp)` | `BilumeApp.kt:94` |

### 发现的偏差 / 问题

1. **视频卡形状偏离 feed 规范**（同 §3 第 1 条）：`VideoCard.kt:108,154` `largeIncreased` vs `DESIGN.md:83` `shapes.large`。
2. **网格标题字阶与规范不完全对齐**：DESIGN §3 首页 feed 只明确列表右侧用 `titleMediumEmphasized`（`DESIGN.md:83`）；网格标题实现为 `titleSmallEmphasized`（`VideoCard.kt:132`），若规范期望网格也用 titleMedium 则偏低一档，需以设计稿确认。
3. **`VideoCard` 的 UPMeta 行使用 `labelMediumEmphasized`**（`VideoCard.kt:205`），DESIGN 列表项写 `labelMedium` + `bodySmall` 播放量（`DESIGN.md:83`）；emphasized 变体与普通变体混用，中文校正缺失时视觉权重可能偏重。
4. **`SemanticBadge` 使用 `extraLarge` 实现胶囊**（同 §3 第 3 条）；`DurationBadge` 在无 duration 时直接 return（`VideoCard.kt:230`），调用方无空占位，封面区域右下方无时长胶囊时布局不抖动（符合预期）。
5. **`VideoCover` 的失败占位图标无内容描述**（`VideoCard.kt:273`），作为装饰可接受；但加载失败态仅把图标从 `OndemandVideo` 换成 `Warning`，无文字提示，用户无法区分失败与空占位。
6. `RichText` 的链接使用 `LinkAnnotation`（`RichText.kt:10-17`）；本 lane 未审计其点击/无障碍行为（超出外壳重点），仅记录其存在于 `core:ui`。

---

## 11. 全仓库硬编码 dp / Color 分布热点

统计口径：`--include=*.kt`，范围 `app/src/main`、`core/*/src/main`、`feature/*/src/main`，排除测试/build；`dp` 正则为 `[0-9]+(\.[0-9]+)?\.dp`；颜色字面量为 `Color(0x...)` 及 `Color.White/Black/Transparent`（仅作量级参考，含必要的固定色与占位，不等于违规数）。

### dp 字面量按模块

| 模块 | dp 字面量数 | 文件数 |
| --- | ---: | ---: |
| feature/video | 232 | 9 |
| feature/profile | 85 | 2 |
| feature/dynamic | 83 | 5 |
| feature/settings | 68 | 3 |
| core/ui | 52 | 5 |
| feature/messages | 52 | 2 |
| feature/search | 45 | 1 |
| feature/login | 35 | 1 |
| core/designsystem | 33 | 10 |
| feature/bangumi | 27 | 2 |
| feature/home | 27 | 1 |
| app/src/main | 18 | 3 |
| **合计** | **757** | — |

### dp 字面量 Top 文件

| 文件 | 数量 |
| --- | ---: |
| feature/video/.../DanmakuSheets.kt | 42 |
| feature/profile/.../ProfileScreen.kt | 39 |
| feature/dynamic/.../DynamicCard.kt | 39 |
| feature/video/.../PlayerPane.kt | 37 |
| feature/search/.../SearchScreen.kt | 37 |
| feature/profile/.../ProfileTabContent.kt | 37 |
| feature/video/.../VideoDetailContent.kt | 32 |
| feature/settings/.../SettingsComponents.kt | 31 |
| feature/messages/.../MessageThreadScreen.kt | 31 |
| feature/login/.../LoginScreen.kt | 30 |
| feature/home/.../HomeScreen.kt | 27 |

### 颜色字面量

| 模块/文件 | 数量 | 说明 |
| --- | ---: | --- |
| feature/video（含 PlayerPane） | 32（其中 `Color(0x...)` 1） | 播放器固定白/黑/scrim 为主，`PlayerPane.kt:130` `0x66000000` |
| core/designsystem | 13 | `BilumeColor.kt` 内白/黑为 scheme 构造；`BilumeIcons.kt` 2 处黑 |
| core/ui | 6 | `VideoCard.kt` 3 白/黑 + `DurationBadgeScrim`（`0x99000000`） |
| feature/messages | 2 | `MessageThreadScreen.kt` 引用 `Color.*` |
| feature/login / settings | 1 / 1 | 零散 |
| **全仓 `Color(0x...)`** | **4** | `BilumeColor.kt:34`、`VideoCard.kt:240`、`PlayerPane.kt:130`、`DanmakuOverlayPreview`（非主路径） |

### 发现

1. **令牌采用率低。** DESIGN.md:236 明确要求组件尺寸差异集中记录在 `core:designsystem` token、页面不散落魔法数；当前 757 处 dp 字面量说明该集中化尚未落地。 `BilumeSpacing` + `horizontalPadding` 仅 216 处引用、跨 20 个文件，而原始 dp 字面量 757 处；`feature/video`、`feature/profile`、`feature/dynamic`、`feature/settings` 是热点（dp 值多在 4/8/12/16 的 4dp 网格上，但绕过 token 层，无法统一响应式调整）。本 lane 的 `app/src/main` 18 处中，`LibraryScreens.kt` / `UserSpaceScreen.kt` 占 13 处（硬编码 16/12/8/4/64dp）。
2. **固定色集中但未收敛到 `FixedColors`。** DESIGN §2 要求固定色集中为 `FixedColors`（`DESIGN.md:37`）；实现只有 `DurationBadgeScrim`（`VideoCard.kt:240`）和 `PlayerPane` 私有常量，无统一对象；播放器 30 处 `Color.White/Black` 直接内联。
3. `sp` 字面量仅出现在 `core/danmaku-ui/.../ComposeDanmakuTextMeasurer.kt:72`（动态 `safeSize` 转 sp），无硬编码字号；字号全部走 typography style（好）。
4. 该统计为文本匹配，未区分 `Preview`/测试代码与设计常量定义（`BilumeSpacing` 自身 8 个 `.dp` 也被计入 `core/designsystem` 33 中），用于定位热点，不是精确违规计数。

---

## 12. 审计线索清单（最值得关注的 10 项）

1. **外壳切档时内容槽位不稳定：无 `movableContentOf`/`key`，Rail 插入使内容 Box 在 Row 中的槽位变化，且底部 bar 是 Column 子项增减**（`app/.../shell/AppScaffold.kt:128-173` vs KDoc `:82-84`；全仓无 `movableContent`）——可能销毁/重建 `NavDisplay`，违背 `DESIGN.md:82,94`。
2. **Medium + TwoPane 的 `NavigationBar` 分支在当前导航规则下不可达**：`shouldShowNavigationChrome` 仅在 `backStack.size == 1` 显示（`AppScaffold.kt:75-78`），而 `TwoPane` 只由二级路由 `VideoScreen` 上报（`VideoScreen.kt:100-119`、`SecondaryScreen.kt:82-84`）——需要产品/实现决定是否删除该分支或重定义 chrome 规则。
3. **`BilumeTypography = Typography()`，DESIGN 的中文强调字重 600/500、`letterSpacing = 0`、`includeFontPadding = false` 与全局 `tnum` 全部未实现**（`core/designsystem/.../BilumeTheme.kt:24`；测试仅断言字号/行高相等 `BilumeContrastTest.kt:71-95`）——影响全站中文排版。
4. **页面水平边距在 Medium+ 仍是 16dp**：`LibraryScreens.kt:103,193,215,287`、`UserSpaceScreen.kt:110` 直接用 `PaddingValues(16.dp)`，未用 `BilumeWidthClass.horizontalPadding`（24dp），违反 `DESIGN.md:59` 的两档边距。
5. **视频卡形状实现与 feed 规范冲突**：`VideoCard.kt:108,154` `largeIncreased` 20dp vs `DESIGN.md:83,170` `shapes.large` 16dp（而 §2 又写卡片默认 20dp，文档自身冲突）；审计需先定规范值。
6. **NavDisplay 没有 shared bounds/shared element**（`BilumeNavDisplay.kt:289-363`；全仓无 `SharedTransition`），与 `DESIGN.md:149-150` 的列表→视频详情“封面/标题 shared bounds”不符；且 `BilumeMotion` 的 `sharedAxisX`/`fadeThrough` 与 `BilumeNavDisplay`/`HomeScreen` 三处重复实现。
7. **`bilumeInitialFocus` 0 调用、`bilumeFocusBorder` 只覆盖 Button/IconButton/Card**，`BilumeChoiceToggleGroup` ToggleButton（`BilumeToggle.kt:51`）与导航项无焦点描边；`DESIGN.md:202` 自认键盘体验未验收。
8. **根 Snackbar 无 insets/IME/水平边距处理、无 action/undo 接口**（`BilumeApp.kt:133-137,191-194`、`BilumeFeedback.kt:82-94`），与 `DESIGN.md:62,181` 的 edge-to-edge 与可撤销操作要求不符；默认文案 `"重试"`/`"返回"` 硬编码绕过 `strings.xml`（`BilumeStateMessage.kt:85`、`BilumeTopAppBar.kt:39`）。
9. **动态取色 scheme 的 `remember` key 不含系统调色板/配置变化**（`BilumeTheme.kt:58-66`），壁纸/主题变化不会刷新；且 `harmonize` 在 Standard 档直接改写动态 scheme 的 `surface`/`outline` 等背景 token（`BilumeColor.kt:173-195`），可能破坏 tonal 层级与系统动态色一致性。
10. **Reduce Motion 与 Wavy 进度降级散落且不一致**：`LibraryScreens.kt:401-410`、`HomeScreen.kt:817-829`、`ProfileTabContent.kt:917-928` 三套实现，track 颜色分别 default / `surfaceContainerHighest` / `surfaceVariant`；`CircularWavyProgressIndicator` 多处无降级分支（`MessageThreadScreen.kt:389,510` 等）；`LoadingIndicator`（`BilumeFeedback.kt:33`）在 Reduce Motion 下行为未验证。

---

## 13. 未验证项与证据边界

- 未运行 Gradle/仪器测试；本报告基于静态代码与现有单测源码（`BilumeWidthClassTest`、`AppScaffoldTest`、`AppThemeMappingTest`、`BilumeContrastTest`），未在真机/模拟器测量渲染、点击、滚动、字体缩放 200%、TalkBack 与键盘焦点。
- 动态色/高对比度在 `surfaceContainerLow/High` 等未扫描 pair 上的真实对比度未测；仅源码显示未覆盖。
- `AppScaffold` 切档时内容是否真的丢状态取决于 Compose 槽位实现细节，需用可组合测试或真机断点切换验证；当前判定为“结构槽位改变 + 高风险”。
- M3 1.5.0 组件默认值（`ShortNavigationBar` 内部布局、`SnackbarDefaults.shape`、`TopAppBarDefaults`、emphasized 默认字重/字距）未在仓库源码中核对，仅按组件调用方式记录；建议审计对照 material3 1.5.0 源码确认。
- 本 lane 未覆盖 feature 模块内部布局与播放器交互（仅引用与外壳/共享组件直接相关的调用点），跨模块 UI 证据由其它 lane 提供。
