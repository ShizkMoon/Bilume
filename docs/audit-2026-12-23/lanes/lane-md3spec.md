# MD3 规范提取 · Bilume 设计审计用

> 来源知识库：`C:/Repos/Android-MD3-Knowledge`（只读提取，2026-12-23）
> 版本归属以 `00-Metadata/version-tracking.md` 当前快照（2026-12-20 复核）为准。
> 每行格式：**规则 | 数值/内容 | 来源文件:章节**。查不到的内容标注「知识库未覆盖」，不做推断。

## 0. 版本归属与命名前提

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 当前稳定版本 | Compose Material 3 **1.5.0**；Compose UI / Foundation / Runtime / Animation 1.13.1；Material 3 Adaptive 1.3.0 | `00-Metadata/version-tracking.md:当前快照（2026-12-20 复核）` |
| 当前预发布版本 | Compose Material 3 **1.6.0-alpha03**；UI 1.14.0-alpha03；Adaptive 1.4.0-alpha03 | `00-Metadata/version-tracking.md:当前快照` |
| BOM 映射 | `compose-bom 2026.12.00` → UI 1.13.1 / Material3 1.5.0 / Adaptive 1.3.0；`compose-bom-alpha 2026.12.01` → 1.14.0-alpha03 / 1.6.0-alpha03 / 1.4.0-alpha03 | `00-Metadata/version-tracking.md:BOM 约束与例外` |
| 设计值与实现值分层 | 写规格、做评审用设计值（m3.material.io 官方页面）；截图回归、像素对照用 Compose 实现值。两者不互相覆盖 | `03-Android-Compose/implementation-deltas.md:开头` |
| Expressive 主题入口 | `MaterialExpressiveTheme`，无实验注解（1.5.0-rc01 源码实证）；`expressiveLightColorScheme()` 存在，**未找到** `expressiveDarkColorScheme()`，深色分支显式传 `darkColorScheme()` 或项目方案 | `02-Components/expressive-components.md:接入方式` |
| Expressive 组件注解状态 | Wavy 进度条 / 悬浮工具栏 / `ToggleButton` / `ButtonGroup` / `MaterialExpressiveTheme` 无 `@ExperimentalMaterial3ExpressiveApi`；`LoadingIndicator` / `ContainedLoadingIndicator` / `MaterialShapes` / `Morph` **仍标注**实验注解 | `02-Components/expressive-components.md:组件清单与状态`（1.5.0-rc01 源码，2026-12-20 在 1.6.0-alpha03 复核 LoadingIndicator 仍标注） |
| Expressive 定位 | M3 的表现力扩展（「expansion pack」），非 M4；可选择接入，改默认主题值、动效强度、形状变化幅度、字阶扩展 | `02-Components/expressive-components.md:它是什么` |
| 导航命名差异 | 知识库使用 **flexible navigation bar / collapsed navigation rail / expanded navigation rail / short navigation bar（Compose 变体 64dp）**；`WideNavigationRail`、`ShortNavigationBar` 作为 Compose 类名在知识库中仅 XR 章节与 Compose 1.13 变更日志出现过，**面向手机的 API 类名知识库未覆盖** | `02-Components/navigation-bar.md:变体`；`02-Components/navigation-rail.md:变体`；`03-Android-Compose/implementation-deltas.md:二`；`01-Foundations/xr.md:…`（SpatialWideNavigationRail）；`03-Android-Compose/compose-1-13.md:116` |
| 知识库核验日期 | 组件与基础规范核验于 2026-11-16 / 2026-11-22 / 2026-12-20；官方站点为动态抓取，项目实际依赖以 `gradle/libs.versions.toml` 为准 | `AI-INSTRUCTIONS.md:依据与版本` |

---

## 1. 布局

### 1.1 断点（官方已更名为 breakpoint，旧称 window size class）

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 宽度断点五档（左闭右开） | Compact **< 600dp**；Medium **600–839dp**；Expanded **840–1199dp**；Large **1200–1599dp**；Extra-large **1600dp+**（600 归 medium，840 归 expanded，1200 归 large，1600 归 XL） | `01-Foundations/layout.md:断点系统 → 宽度断点` |
| 各档常见设备 | Compact：Phone portrait；Medium：Tablet portrait、Foldable portrait (unfolded)；Expanded：Phone landscape、Tablet landscape、Foldable landscape (unfolded)、Desktop；Large/XL：Desktop | `01-Foundations/layout.md:宽度断点` |
| 各档推荐窗格数 | Compact 1；Medium 1（可选 2）；Expanded 2（可选 1）；Large 2（可选 1）；XL 2（可选 1, 3） | `01-Foundations/layout.md:宽度断点` |
| 各档导航形态 | Compact：Navigation bar 或 modal expanded navigation rail（导航元素放底部）；Medium：Navigation bar 或 modal expanded navigation rail；Expanded 起：modal 或 standard expanded navigation rail；排序/筛选/次级导航改用 tabs 或组件直接放窗格内 | `01-Foundations/layout.md:每档的导航 / 沟通 / 操作形态` |
| 各档沟通/操作浮层 | Compact：Simple dialog / Full-screen dialog，Bottom sheet；Medium：Simple dialog，Menu；Expanded 起：Simple dialog，Menu | `01-Foundations/layout.md:每档的导航 / 沟通 / 操作形态` |
| 高度断点 | 存在 compact / medium / expanded 三档，但**官方未给 dp 值**（不要写 480dp / 900dp） | `01-Foundations/layout.md:高度断点` |
| 动态切换触发事件（运行时） | 折叠/展开、旋转、进/出分屏、进入多窗口、自由窗口缩放，五类都必须动态切换布局；判断依据是窗口宽度不是设备型号 | `01-Foundations/layout.md:为什么要按断点`；`03-Android-Compose/adaptive-layout.md:判断依据` |

### 1.2 页面边距、间距与窗格

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 页面左右 margin | Compact **16dp**；Medium / Expanded / Large / XL 一律 **24dp**（官方只有 16 / 24 两档，不存在 8/32/48 的断点级边距） | `01-Foundations/layout.md:边距与栏间距` |
| 窗格间 spacer（官方不叫 gutter） | Medium 及以上 **24dp**；compact 单窗格不存在 | `01-Foundations/layout.md:边距与栏间距 → 关于「gutter」` |
| 固定窗格默认宽 | Expanded **360dp**；Large / XL **412dp**；拖拽吸附推荐 **360dp / 412dp**；XL 第三窗格 side sheet 默认最大 **400dp** | `01-Foundations/layout.md:固定窗格宽度` |
| Split-pane 默认比例 | 两窗格各 **50%**，「Avoid setting custom widths」；有导航 rail/drawer 时只缩一个窗格以保证 spacer 居中 | `01-Foundations/layout.md:拖拽与吸附` |
| 窗格数与约束 | 布局 **1–3 个可见窗格**；至少一个 flexible pane；固定/可变、永久/临时（permanent/temporary） | `01-Foundations/layout.md:Panes` |
| 柱网格列数 | 官方只给定性描述，**未给 4/8/12 列数字**（旧版 responsive grid 的 4/8/12 不是当前 M3 规范） | `01-Foundations/layout.md:列数规则` |
| 间距系统基线 | **8dp 基线**，`space100 = 8dp`；4dp 是 `space50`（nested unit），不是第二套基线 | `01-Foundations/spacing.md:一句话结论 / 先纠正` |
| 18 个 spacing token | space0 0、space25 2、space50 4、space75 6、space100 8、space125 10、space150 12、space175 14、space200 16、space250 20、space300 24、space400 32、space450 36、space500 40、space600 48、space700 56、space800 64、space900 72（单位 dp） | `01-Foundations/spacing.md:18 个 system token` |
| Token 命名公式 | `space + (dp ÷ 8 × 100)`，反推 `dp = N / 100 × 8`；官方扩展示例 `space225 = 18dp` | `01-Foundations/spacing.md:18 个 system token` |
| padding / gap / margin | Padding：元素内部；Gap：grid/container 内同级元素之间；Margin：元素外（与父容器或屏幕边缘）；**组件内优先 padding 与 gap，最后才 margin** | `01-Foundations/spacing.md:三种间距 / 什么时候用哪种` |
| Search 容器官方数值范例 | 垂直 padding **8dp**；水平 gap **8dp**；水平 margin 未聚焦 **24dp**、聚焦 **12dp**（获焦时只动 margin） | `01-Foundations/spacing.md:边缘与元素间距` |
| Spacing token 平台可用性 | **只有 Jetpack Compose** 落地；Android Views (MDC-Android) Unavailable | `01-Foundations/spacing.md:Token 在代码里的位置` |

### 1.3 触控目标、密度、内容宽度

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 触控目标 | 最小 **48×48dp**；指针目标最小 **44×44dp**；相邻目标间隔 **≥ 8dp**；视觉 state layer **40dp** 而热区 48dp | `01-Foundations/layout.md:designing 四篇`；`01-Foundations/accessibility.md:触控目标` |
| 密度档位 | `0`（默认）/ `-1` / `-2` / `-3`，每一档 = 上下 padding 或整体高度 **−4dp**；默认不得变密，用户主动选择才启用 | `01-Foundations/layout.md:密度` |
| 密度硬约束 | 不得跨断点/方向自动变密；菜单等聚焦任务、snackbar、dialog 不得加密；文字不随容器缩放；设置入口本身保持 48×48 | `01-Foundations/layout.md:密度` |
| 行宽建议 | 每行文字 **40–60 字符**（调整 margin 与字级实现）；列表大屏最大 **120 字符**，接近 120 时增加行高 | `01-Foundations/layout.md:跨断点的五个问题`；`02-Components/lists.md:自适应`；`02-Components/snackbar.md:规格` |
| 内容最大宽度 | 官方规范**未给固定 dp 上限**；知识库的实现示例用 `Modifier.widthIn(max = 640.dp).fillMaxWidth()` 限制可读文本区（工程示例，非官方数值） | `03-Android-Compose/adaptive-layout.md:内容最大宽度` |
| 触达分区 | medium 页原文：屏幕顶部 25% 区域可能够不到，限制该区域交互；上部 = Inconvenient，中部 Comfortable，最下缘 Challenging | `01-Foundations/layout.md:触达与动态切换` |
| 层叠/浮层 | Floating 适合临时任务（dialog 无论断点都 floating）；Docked 如 bottom sheet，大屏可改 co-planar | `01-Foundations/layout.md:Panes → 呈现方式` |

### 1.4 Edge-to-edge 与 insets

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 现代写法 | `enableEdgeToEdge()`（`androidx.activity`，activity-compose 1.8+）在 `onCreate` 调用；不再用 `statusBarColor` / `WindowCompat.setDecorFitsSystemWindows` / 主题 `windowTranslucentStatus` / 手动 `OnApplyWindowInsetsListener` | `03-Android-Compose/window-insets.md:现代写法只有一条路` |
| 消费 Scaffold padding | **必须消费 `paddingValues`**；用 `contentPadding` 而不是 `Modifier.padding`（列表可滚到系统栏下但不被遮挡） | `03-Android-Compose/window-insets.md:Scaffold 已经帮你处理了大部分` |
| 常用 inset | `safeDrawing`（状态栏+导航栏+刘海+IME，推荐）、`systemBars`、`statusBars`、`navigationBars`、`ime`、`safeContent`（不含 IME）、`displayCutout` | `03-Android-Compose/window-insets.md:常用 inset` |
| IME | `imePadding()` 与滚动容器一起用；不要同时 `imePadding()` + `navigationBarsPadding()` 造成双倍间距；用 `safeDrawing` 或 union 合并 | `03-Android-Compose/window-insets.md:IME（键盘）` |
| 避免重复消费 | 父容器处理过某 inset 后，子元素用 `consumeWindowInsets(padding)` 防双倍空白 | `03-Android-Compose/window-insets.md:消费（consume）inset` |
| 沉浸式内容 | 内容可延伸到系统栏下，但可读内容仍在安全区内（例：`AsyncImage` 延伸 + `TopAppBar` 加 `statusBarsPadding()`） | `03-Android-Compose/window-insets.md:沉浸式内容` |
| 版本注意 | 新 targetSdk 强制 edge-to-edge 不可退出；三键/手势导航高度不同都要验；折叠屏展开 inset 会变，需监听窗口变化 | `03-Android-Compose/window-insets.md:逐版本注意事项` |
| 安全区 | Safety region（系统 UI 区域，顶部与底部边缘在 compact 上都算）不应放主内容 | `01-Foundations/layout.md:Scaffold → Bars` |

---

## 2. 导航组件

### 2.1 Navigation bar

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 代际 | baseline navigation bar 不再推荐，被 **flexible navigation bar** 取代（「shorter and supports horizontal navigation items in medium windows」）；baseline 仍可用属过渡 | `02-Components/navigation-bar.md:变体` |
| 目的地数量 | **3–5 个**同等重要的顶层页面；少于 3 用 tabs，超过 5 元素拥挤 | `02-Components/navigation-bar.md:使用规则`；`02-Components/navigation.md:选型` |
| 适用断点 | 只用于 **compact / medium**；桌面/大屏改用 rail 或 tabs | `02-Components/navigation-bar.md:使用规则` |
| 容器宽度与位置 | 容器宽 **100% 窗口宽**，始终窗口底部 | `02-Components/navigation-bar.md:尺寸` |
| Baseline 高度 | **80dp**（12 + 32 + 4 + 标签 + 16）；上内边距 12、下 16、图标-标签间距 4 | `02-Components/navigation-bar.md:Baseline navigation bar` |
| Baseline 选中指示器 | **64 × 32dp** | 同上 |
| Baseline 图标 / 徽标 | 图标 24dp；徽标 16dp，小徽标 6dp | 同上 |
| Flexible 高度 | 官方**未给整条高度**；Compose short 变体 `ContainerHeight = 64dp`（baseline 用 `TallContainerHeight = 80dp`，Compose 默认走 80dp） | `02-Components/navigation-bar.md:Flexible navigation bar`；`03-Android-Compose/implementation-deltas.md:二` |
| Flexible 竖排项数值（视觉判读） | 项上下 padding 6/6；图标区 32；图标-标签 4；选中指示器 56；顶部到图标偏移 16（⚠️ 判读） | `02-Components/navigation-bar.md:Flexible 竖排项` |
| Flexible 横排项（medium 窗口） | 项上下 padding 12/12；指示器高 40；图标-标签 4；指示器内左留白 20（⚠️ 判读）；横排项固定宽度、居中于导航栏，多余空间加在两端；竖排项动态等分宽度 | `02-Components/navigation-bar.md:Flexible 横排项 / 两种项布局` |
| 项构成 | Container · Icon（必需，选中实心/未选中描边，无实心版用 semibold）· Label（必需，**1–2 个词**）· Active indicator（仅当前目的地）· 可选徽标 | `02-Components/navigation-bar.md:结构` |
| 选中指示器 | 指示器双色进度，选中项图标实心 + 变色；指示器动画**只在一个轴上**（"should only apply on one axis to better represent a flat, shared plane"） | `02-Components/navigation-bar.md:行为` |
| 状态层 | Hover 8%、Focus 10%、Press 10% | `02-Components/navigation-bar.md:尺寸` |
| 颜色（flexible 当前） | Container `surfaceContainer`；选中图标 `onSecondaryContainer`；选中标签 `secondary`；指示器 `secondaryContainer`；未选中 `onSurfaceVariant` | `02-Components/navigation-bar.md:颜色角色` |
| 颜色（baseline） | Container `surface`；选中图标 `onSecondaryContainer`；选中标签 `onSurface`；指示器 `secondaryContainer`；未选中 `onSurfaceVariant` | 同上 |
| 对比度 | 选中与未选中图标对容器 ≥ 3:1 | `02-Components/navigation-bar.md:结构` |
| 行为 | 点击未选中项 → top level 转场；可保留或重置状态；重复点击当前项 → 滚回顶部；**不支持横滑切换目的地** | `02-Components/navigation-bar.md:行为` |
| 滚动隐藏 | 可随滚动隐藏/显示，但**读屏开启时不得隐藏** | `02-Components/navigation-bar.md:使用规则` |
| 禁止 | 去掉标签、目的地可滚动或改顺序、用于桌面、FAB 盖住导航栏、多色/低对比区分目的地 | 同上 |
| FAB 位置 | 放在导航栏上方、右对齐 | 同上 |
| 无障碍 | 文字缩放 2× 以内标签完整可见、容器纵向增高可换行；初始焦点落第一个导航项；Tab 移动，Space/Enter 选中；语义标签默认等于目的地名，含糊时补充（"Music library"） | `02-Components/navigation-bar.md:无障碍` |
| Compose | `NavigationBar` + `NavigationBarItem`（icon 的 `contentDescription = null` 因 label 已提供语义）；不要自己 `height(80.dp)` 固定高度 | `02-Components/navigation-bar.md:Compose 实现` |

### 2.2 Navigation rail（collapsed / expanded）

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 代际 | baseline rail 不再推荐，被 **collapsed navigation rail** 取代；**expanded navigation rail** 取代 navigation drawer | `02-Components/navigation-rail.md:变体` |
| Expanded 两种模态 | Standard（默认，与正文并排占位，适合大窗口）；Modal（覆盖正文配 scrim，适合信息密集小窗口） | `02-Components/navigation-rail.md:变体` |
| 收起行为 | collapsed rail **不应被隐藏**；「hide when collapsed」只有 expanded 形态可整体隐藏（Expressive 支持） | `02-Components/navigation-rail.md:变体` |
| 目的地数量 | **3–7** + 可选 FAB；>5 且空间紧张用 modal expanded rail | `02-Components/navigation-rail.md:数量与断点` |
| 断点 | Compact **不要用标准 rail**（用 bar）；Medium 及以上用 rail；Expanded 起用它不用 bar | 同上 |
| Baseline 宽度 | **80dp**；指示器 **56×32dp**；指示器左右边距 12/12；指示器→标签 4dp；项与项间距 12dp；图标 24dp；菜单图标到首项 56dp；项目标高度 56dp；徽标 24dp | `02-Components/navigation-rail.md:Baseline navigation rail` |
| Flexible expanded 宽度 | **220–360dp** | `02-Components/navigation-rail.md:Flexible (collapsed / expanded)` |
| Flexible collapsed 宽度 | **96dp**（⚠️ 视觉判读，建议 Figma Kit 复核） | 同上 |
| Flexible 其他数值 | 选中项指示器（含标签）高 **56dp**；FAB→首项间距 36dp；选中项→下一项 16dp；section header 上/下 12/8dp；徽标 24dp；收起态项内纵向节奏 4/8/6（⚠️ 判读） | 同上 |
| 指示器 | Expanded 指示器**包裹标签文字**不铺满；项的目标区始终横跨 rail 全宽 | `02-Components/navigation-rail.md:Flexible … 表` |
| 颜色 | Container（可选）`surfaceContainer`；选中图标 `onSecondaryContainer`；指示器 `secondaryContainer`；选中标签 `secondary`（竖排）/`onSecondaryContainer`（横排）；未选中 `onSurfaceVariant`；徽标 `error`/`onError`/`error` | `02-Components/navigation-rail.md:颜色角色` |
| 无容器填充 | 容器填充可关闭；此时所有项对比 ≥ 3:1 | 同上 |
| 位置/结构 | 始终前缘（LTR 左、RTL 右），纵向，不能横向；Menu 图标只顶部；FAB 只顶部位于所有目的地之上；标签必需、**一个词**（断行用连字符或词间断，不缩字号、不省略号）；徽标收起时图标右上、展开时标签旁；分隔线靠内容侧 | `02-Components/navigation-rail.md:结构` |
| 用法规则 | medium+ 的唯一可见导航元素，放在所有 pane 之外前缘；可与 tabs 共存（第二层）；窗口变小 rail→bar 需有转场；展开/收起时内容重排；**禁止 rail 与 bar 同时出现** | `02-Components/navigation-rail.md:使用规则` |
| 滚动/返回 | 纵向滚动目的地固定；横向滚动可滚走或固定（固定时用分隔线或 level 1 阴影）；predictive back 只对 modal expanded rail 生效 | 同上 |
| FAB 层级 | 嵌在 rail 内 resting elevation = **level 0**；rail 与横滑内容分离可加分隔线或抬到 **level 1** | `02-Components/navigation-rail.md:Flexible … 表（其余布局约束）` |
| 无障碍 | 目标区横跨全宽；2× 字号标签完整可见；初始焦点第一个可交互元素（可能是菜单或 FAB）；Tab/Arrow 移动；Space/Enter 选中；选中实心未选中描边 | `02-Components/navigation-rail.md:无障碍` |

### 2.3 导航选型（三组件职责）

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 职责对照 | Navigation bar：底部通栏，3–5 目的地，compact/medium，不收纳二级；Navigation rail：前缘，3–7 + 可选 FAB，medium+（compact 禁用），仅 expanded 收纳二级；Navigation drawer：前缘抽屉+scrim，5+，任意（standard 用于 expanded+），可收纳二级 | `02-Components/navigation.md:三个组件的职责` |
| 目的地数 × 断点矩阵 | 2：全断点用 tabs；3–5：Compact bar / Medium bar（横向项）或 rail / Expanded+ collapsed rail；6–7：Compact 不用 bar（tabs 分组或 modal expanded rail）/ Medium rail / Expanded+ rail 或 expanded rail；≥8 或多级：Compact modal expanded rail / Medium expanded rail(modal) / Expanded+ expanded rail | `02-Components/navigation.md:选型：窗口宽度 × 目的地数量` |
| 三条跨组件硬规则 | 一屏只用一个主导航组件（例外：medium/expanded 下 rail + modal drawer 组合）；位置固定不随屏变；标签不可省（1–2 词） | `02-Components/navigation.md:三条跨组件硬规则` |
| 状态保持 | 顶层目的地切换用 **top level transition**；可选保持（滚动位置/tab/搜索）或重置，频繁切换产品应保留；再次点击当前项回顶部 | `02-Components/navigation.md:状态保持与返回栈` |
| 选中态多重指示 | 图标实心 + 颜色加深 + 指示器形状，至少两重，不单靠颜色；无实心图标用 semibold 字重 | `02-Components/navigation.md:无障碍通则` |
| 无障碍通则 | 文字缩放 1.5×/2× 容器纵向增高、标签可换行；2× 内完整可见；初始焦点第一个导航项；Tab/Arrow + Space/Enter；对比 ≥ 3:1 | 同上 |
| Compose 自适应 | `NavigationSuiteScaffold`（`material3-adaptive-navigation-suite`）按窗口尺寸类自动切换；API 曾为 experimental；`NavHost` 在 `when` 之外只创建一次，避免断点切换重建返回栈 | `02-Components/navigation-bar.md:Compose 实现`；`03-Android-Compose/adaptive-layout.md:导航形态切换` |
| 状态保存写法 | `popUpTo(startDestination) { saveState = true }` + `launchSingleTop = true` + `restoreState = true`（⚠️ 推断：官方只说可记住或重置，这是 Compose 侧实现语义的既有做法） | `02-Components/navigation.md:状态保持与返回栈` |

---

## 3. Top app bar（Expressive 更名 app bar）

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 变体（Expressive 推荐） | Search app bar / Small / Medium flexible / Large flexible；baseline medium、large 不再推荐；center-aligned 并入 small 的居中配置 | `02-Components/app-bars.md:变体与代际` |
| 高度（官方测量图 / 文字） | Search **64dp**；Small **64dp**；Medium flexible **112dp**；Large flexible **120dp**；baseline medium **112dp**（文字明示） | `02-Components/app-bars.md:规格` |
| Large baseline 高度 | Compose `AppBarLargeTokens.ContainerHeight = **152dp**`（baseline 实现值；设计侧 flexible large 为 120dp） | `02-Components/app-bars.md:规格`；`03-Android-Compose/implementation-deltas.md:二` |
| 标题 style | Search **Body large**；Small **Title large**；Medium flexible **Headline medium**；Large flexible **Display small** | `02-Components/app-bars.md:排版样式（guidelines 明示）` |
| 副标题 style | Search —（用搜索提示文字）；Small **Label medium**；Medium flexible **Label large**；Large flexible **Title medium** | 同上 |
| Medium flexible 布局数值 | 图标按钮目标 48dp、图标 24dp；目标距顶 leading 4 / trailing 8dp；trailing 图标间距 4dp；左右内边距 **16dp**；底部内边距 **12dp** | `02-Components/app-bars.md:Medium flexible app bar` |
| Small 布局数值 | 图标按钮目标 48dp；容器边缘→图标目标 4dp；图标↔标题 24dp；菜单图标 24dp；头像容器 32dp（居中布局） | `02-Components/app-bars.md:Small app bar` |
| Search app bar 数值 | 高 64dp；leading/trailing 目标 48dp；边缘→目标 4dp；目标↔搜索容器/avatar 8dp；菜单图标↔搜索容器 24dp（部分配置）；trailing 多图标间距 4dp；搜索容器内文字起始 padding 24dp（⚠️ 判读） | `02-Components/app-bars.md:Search app bar` |
| Search 容器宽度规则 | 先填满 leading/trailing 间全部空间，上限 **312dp**；之后只增长到该空间的 **50%** | `02-Components/app-bars.md:宽度与自适应` |
| Trailing 图标上限 | 大屏 search app bar 最多 **4 个**；手机最多 **2 个** + 1 个头像 | 同上 |
| 标题换行 | flexible 最多 **2 行**；small 不换行、不截断 | 同上；`使用规则 → 标题与副标题` |
| Baseline 内边距 | medium：上 20 / 下 24 / 左右 16dp，动作图标 24dp，动作间距 24dp；large：下内边距 28dp | `02-Components/app-bars.md:Baseline medium / large` |
| 容器规则 | **直角**，不加圆角（圆角暗示可展开）；始终 100% 窗口宽；使用默认高度，不能更矮 | `02-Components/app-bars.md:容器` |
| 颜色 | 容器（flat）`surface`；标题 `onSurface`；副标题/图标 `onSurfaceVariant`；**滚动后容器变 `surfaceContainer`**；search 搜索容器 `surfaceContainer`；深色背景搜索容器替代 `surfaceBright` | `02-Components/app-bars.md:颜色角色` |
| 动作规则 | 只放 **1 个动作，必要时 2 个**；避免溢出菜单；trailing 最多 2 个；同时最多一个 filled/tonal 按钮 | `02-Components/app-bars.md:动作` |
| Leading 按钮 | 菜单图标 → 打开 modal expanded navigation rail；返回箭头 → 上一屏 | `02-Components/app-bars.md:Leading 按钮` |
| 滚动行为 | medium/large flexible 滚动时可**压缩为 small app bar** 并保持到滚回顶部；可随滚动隐藏/重现；滚动后保持透明时内部图标按钮必须有容器填充 | `02-Components/app-bars.md:滚动行为` |
| 无障碍 | 初始焦点落**leading 按钮**；Tab 移动、Space/Enter 激活；所有可交互元素有 focus ring；读屏先读 UI 文本再读角色；搜索栏与提示文字对比 ≥ 3:1；内容滚动后仍能访问 app bar 动作 | `02-Components/app-bars.md:无障碍` |
| Compose | `TopAppBar` / `CenterAlignedTopAppBar` / `MediumTopAppBar` / `LargeTopAppBar` 稳定；`MediumFlexibleTopAppBar` / `LargeFlexibleTopAppBar` 需 `@OptIn(ExperimentalMaterial3ExpressiveApi::class)`；flexible 的 `subtitle` 参数需按版本核验；`Scaffold` 的 padding 必须消费；返回图标 `Icons.AutoMirrored.Filled.ArrowBack` | `02-Components/app-bars.md:Compose 对应 API` |
| 与 toolbar 分界 | app bar 在顶部：页面标题 + 导航按钮 + 1–2 核心动作；toolbar 在底部/悬浮：承载大量页面操作；动作多改 toolbar | `02-Components/app-bars.md:它是什么`；`02-Components/toolbars.md:先分清` |

---

## 4. Tabs（Primary / Secondary）

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 用途 | 同一层级并列内容分组（页面内导航）；不用于有先后顺序的连续内容 | `02-Components/tabs.md:用途` |
| Primary vs Secondary 分工 | Primary：内容区顶部、App bar 之下，主内容目的地（`PrimaryTabRow`）；Secondary：内容区内部，在 Primary 之下再分层（`SecondaryTabRow`），「always be placed below primary tabs」 | `02-Components/tabs.md:两个变体` |
| 容器高度 | 仅文字 **48dp**；图标+文字 **64dp**（设计值） | `02-Components/tabs.md:尺寸（官方 Measurements 原值）` |
| Compose 实际渲染 | 图标+文字时 `Tab.kt` 用硬编码 `LargeTabHeight = **72dp**`（设计值 64，运行时 72） | `02-Components/tabs.md:尺寸（Compose 实现差异）`；`03-Android-Compose/implementation-deltas.md:一` |
| 图标 / 分隔线 | 图标 **24dp**；分隔线 **1dp**，包含在容器高度内、位于容器底缘；内容可从容器下方滚过 | `02-Components/tabs.md:尺寸 / 结构` |
| 指示器 | Primary 高 **3dp**；Secondary 高 **2dp**；形状 **3, 3, 0, 0**（上两角全圆、下两角直角）；最小长度 **24dp**；左右各内缩 **2dp** | `02-Components/tabs.md:尺寸` |
| 间距 | 图标与文字 **8dp**；文字与角标 **4dp**；角标叠在图标上重叠 **6dp** | 同上 |
| 容器规则 | 容器始终撑满窗口宽并等分（固定 tabs）；分隔线在容器高度内 | `02-Components/tabs.md:结构` |
| 数量 | **2–4** 固定均分；**≥ 5** 改用可滚动 tabs（`ScrollableTabRow`），tab 宽由标签长度决定 | `02-Components/tabs.md:数量：4 是硬门槛` |
| 可滚动 tabs | 第一个可见 tab 距前缘 **52dp**；不要无限循环滚动 | `02-Components/tabs.md:行为规则` |
| 行为 | 固定 tabs 内容区可左右滑切换；内容区不要再放可横滑组件；tabs 可随内容滚出/滚回，但**不能滚到 App bar 后面**（附着时作为一个整体移动） | 同上 |
| 图标与标签 | 纯图标仅限全球通用图标且要有无障碍标签；同一屏要么全部图标+文字、要么全部纯文字；图标+文字垂直居中 | `02-Components/tabs.md:图标与标签的搭配` |
| 标签 | 单行，必要时第二行并截断；可滚动 tabs 有更长空间；不要无故截断 | `02-Components/tabs.md:行为规则` |
| 角标 | 最多 **4 个字符**（含 `+`）；看过该 tab 内容后更新或消失 | 同上 |
| 颜色 Primary | 容器 `surface`；选中图标/文字 `primary`；未选中 `onSurfaceVariant`；分隔线 `outlineVariant`；指示器 `primary`（映射为 ⚠️ 推断） | `02-Components/tabs.md:颜色角色` |
| 颜色 Secondary | 容器 `surface`；无图标；选中文字 `onSurface`；未选中 `onSurfaceVariant`；分隔线 `outlineVariant`；指示器 `primary` | 同上 |
| 无障碍 | 焦点先到第一个可交互项、指示器随之出现；Arrow 下一个、Space/Enter 仅激活（不用于遍历）；纯图标 tab 的标签补意图（如 "Video format media content"）；默认不开密度（否则目标低于 48×48） | `02-Components/tabs.md:无障碍` |
| Compose | `PrimaryTabRow` / `SecondaryTabRow`（不得传 `icon`）；5+ 用 `ScrollableTabRow` + `edgePadding` 实现 52dp 首项偏移；精确指示器用 `TabRowDefaults.PrimaryIndicator`；配 `HorizontalPager` 双向同步 `selectedIndex`/`currentPage` | `02-Components/tabs.md:Compose 实现` |

---

## 5. 排版

### 5.1 15 档 baseline（数值为 M3 长期通行值；官网逐档数值表未取到，Compose 1.5.0 源码值已核）

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 字阶总结构 | **30 档 = 15 baseline + 15 emphasized**，同一套字阶从 Display Large 到 Label Small；「No single product will use all the styles」 | `01-Foundations/typography.md:先记住结论 / 30 档结构` |
| Display Large | 57sp / 行高 64sp / 400 / -0.25sp（Compose 1.5.0 tracking -0.2） | `01-Foundations/typography.md:Baseline 15 档`；`05-Design-Tokens/typography.json:styles / compose_values` |
| Display Medium | 45 / 52 / 400 / 0 | 同上 |
| Display Small | 36 / 44 / 400 / 0 | 同上 |
| Headline Large | 32 / 40 / 400 / 0 | 同上 |
| Headline Medium | 28 / 36 / 400 / 0 | 同上 |
| Headline Small | 24 / 32 / 400 / 0 | 同上 |
| Title Large | 22 / 28 / 400 / 0 | 同上 |
| Title Medium | 16 / 24 / 500 / 0.15sp（Compose 1.5.0 tracking 0.2；1.6.0-alpha02 修正为 0.15） | 同上；`typography.json:letterSpacing_fix_1_6_0_alpha02` |
| Title Small | 14 / 20 / 500 / 0.1 | 同上 |
| Body Large | 16 / 24 / 400 / 0.5 | 同上 |
| Body Medium | 14 / 20 / 400 / 0.25（Compose 1.5.0 tracking 0.2；1.6.0-alpha02 修正为 0.25） | 同上 |
| Body Small | 12 / 16 / 400 / 0.4 | 同上 |
| Label Large | 14 / 20 / 500 / 0.1 | 同上 |
| Label Medium | 12 / 16 / 500 / 0.5 | 同上 |
| Label Small | 11 / 16 / 500 / 0.5 | 同上 |
| 字重规律 | Display / Headline / Title Large / Body 用 400；Title Medium、Title Small 与全部 Label 用 500；字号越小正字距越大 | `01-Foundations/typography.md:Baseline 15 档` |
| 字距双值 | 设计值 vs Compose 1.5.0 差异：displayLarge -0.25 vs -0.2；titleMedium 0.15 vs 0.2；bodyMedium 0.25 vs 0.2。官方在 1.6.0-alpha02 修正为规范值，1.5.0 及更早仍为旧值 | `05-Design-Tokens/typography.json:letterSpacing_fix_1_6_0_alpha02`；`05-Design-Tokens/crosscheck-2026-11-22.md:字距差异` |

### 5.2 Emphasized 规则

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 定义 | 同档、更高字重 + 微调；「higher weight and other minor adjustments compared to the baseline styles」，**不是改字号** | `01-Foundations/typography.md:Emphasized 字阶` |
| 数值 | 字号、行高与 baseline **完全相同**；字重：400 档 → **500**，500/700 档 → **700**；样式名 `displayLargeEmphasized … labelSmallEmphasized`（15 个） | `05-Design-Tokens/typography.json:compose_values.emphasized`；`02-Components/expressive-components.md:组件清单与状态` |
| 适用位置 | selection、actions、headlines 及其他 editorial treatments；用于**已经在用字重（medium/bold）的文字**上再表达层级；Weight 与 Context 可同时使用 | `01-Foundations/typography.md:Emphasized 字阶 → 两条使用维度` |
| 官方点名组件 | Badges；Buttons（仅 primary actions）；Extended FAB；Selected list items；Selected menu items | `01-Foundations/typography.md:哪些组件该用` |
| 默认不吃 emphasized | 「Material components don't use emphasized type styles by default」——必须手动把 baseline 令牌换成 `md.sys.typescale.emphasized.*` | 同上 |
| 禁止做法 | 为强调写 `fontSize = 18.sp` / 改字号（会影响组件渲染与重排）；强调段落词用同档 Emphasized 或换宽度轴 | `01-Foundations/typography.md:Emphasized 字阶 → 判断规则` |
| 自定一致性 | baseline 与 emphasized 可用不同字体；自定时保持视觉一致（如 emphasized 统一更宽）；自定字阶可能无法接收官方 typography token 更新 | `01-Foundations/typography.md:自定时的一致性要求` |

### 5.3 中文排版与语言高度

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 语言高度分类 | Small ×1.00（拉丁、西里尔、希腊、希伯来等）；**Medium ×1.07（中文、日文、韩文、阿拉伯等）**；Large ×1.30（缅甸语、泰卢固语）；Extra large ×2.00（Nastaliq） | `01-Foundations/typography.md:语言高度` |
| 默认处理 | 默认按 medium 处理再按语言切换；带垂直内边距的组件自动适配；**固定高度组件不自动适配**，会文字重叠 | 同上 |
| 中文固定高度风险 | 固定高度容器是字体缩放与语言高度的共同杀手，改用 `heightIn(min = ...)`；中文界面沿用 Latin 行高会拥挤 | `01-Foundations/typography.md:语言高度 / 文本缩放` |
| 行高比例（仅自定字号时） | Title/Headline/Display 大类建议 **1.2×** 字号；Body/Label 小字建议约 **1.5×**；没改字号就照抄令牌行高 | `01-Foundations/typography.md:行高比例` |
| 数字 | 表格、时钟用 **tabular figures（等宽数字）**，不用 proportional digits | `01-Foundations/typography.md:数字` |
| 链接 | surface 上链接用 `primary`（或不抢眼用 `tertiary`）；**超链接必须加下划线**，不能只靠颜色区分 | `01-Foundations/typography.md:颜色与对比度` |
| 正文颜色 | 默认 `onSurface`；`onSurfaceVariant` 是强替代 | 同上 |
| 字重建议 | 常规层级只用 400/500；要更强强调优先 Emphasized 同档，其次升字阶，最后才加字重（700 在中文里易糊） | `01-Foundations/typography.md:字重` |
| 海报字体 | 默认 Roboto，M3 用 Roboto Flex 可变轴；品牌字体可与正文/强调样式分开；中文由系统回退，各厂商不同需实机确认 | `01-Foundations/typography.md:字体族与回退` |
| 中文黑体字重坑 | 很多中文黑体只有 400/700，指定 500 会 fallback 或合成加粗，标题粗细中英混排不一致 | `03-Android-Compose/typography.md:换品牌字体` |
| 商务字阶误用 | 按语义选样式不按字号选；常见误用：拿字阶当字号表；一屏超过 4 档字阶层级模糊；用 ALL CAPS 强调 | `01-Foundations/typography.md:按用途选样式 / 常见错误` |
| 用法对照 | 页面主标题 Headline Small/Medium；分区标题 Title Large；列表项标题 Title Medium；正文 Body Large/Body Medium；辅助/时间戳 Body Small；按钮/Chip/Tab Label Large；角标 Label Small | `01-Foundations/typography.md:按用途选样式` |
| 文本缩放 | 全部用 `sp`，**禁止 dp 写字号**；必须 200% 字号验证；不要禁用系统字体缩放；固定高度改 `heightIn(min=...)`；`maxLines=1` 硬截不让用 | `01-Foundations/typography.md:文本缩放`；`03-Android-Compose/typography.md:文本缩放` |
| 局部覆盖边界 | 允许 `copy(color=...)`、`textAlign`、`maxLines`、`overflow`、轻微 `fontWeight`；**不允许** `fontSize = 17.sp` 或 `.copy(fontSize=...)`；只覆盖个别档位，不全量手写 15/30 档 | `03-Android-Compose/typography.md:局部调整的边界 / 构造` |
| 1.6.0-alpha03 预发布 | `Typography()` 或只传基线时，`*Emphasized` 默认读强调字阶；旧版重载可能复制基线样式 | `03-Android-Compose/typography.md:构造（预发布变化）` |
| 垂直排版方法 | Android 用 **baseline**（上一行 baseline 到下一下 baseline），不要量到 baseline 的距离 | `01-Foundations/typography.md:排版落地` |

---

## 6. 颜色

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 角色总数与分组 | **26 个标准角色**，六组：primary、secondary、tertiary、error、surface、outline；另有可选 add-on | `01-Foundations/color-system.md:一句话结论` |
| primary 分工 | 最重要的组件：FAB、高强调按钮、激活态；`primaryContainer` 为相对 surface 的醒目填充 | `01-Foundations/color-system.md:强调三组` |
| secondary 分工 | 不那么突出的组件：Filter Chip、导航图标选中态、次要按钮；`secondaryContainer` 低强调填充（Tonal 按钮类退后的组件） | 同上 |
| tertiary 分工 | 与 primary/secondary 对比的强调色，用于 **badge、通知等小元素**；**输入框用 `tertiaryContainer`**（不是 tertiary） | 同上 |
| Container 用法禁令 | Container 是**前景元素的填充色**，**官方明确禁止当文字色** | `01-Foundations/color-system.md:先分清四个词` |
| On 配对保证 | 「Any color roles starting with "on-" are guaranteed to have sufficient contrast with the corresponding color role」；其他自创配对必须实测 | `01-Foundations/color-system.md:必须修正的一处既有结论` |
| Variant 误用 | Variant 是同名角色低强调版本；不要用 `outlineVariant` 定义可点击边界 | `01-Foundations/color-system.md:先分清四个词` |
| Surface 角色 | `surface`（背景默认）、`onSurface`、`onSurfaceVariant` | `01-Foundations/color-system.md:Surface（3 + 5 容器 = 8）` |
| Surface container 五档 | `surfaceContainerLowest`（最低）、`surfaceContainerLow`（低）、`surfaceContainer`（**默认**）、`surfaceContainerHigh`（高）、`surfaceContainerHighest`（最高） | 同上 |
| 容器使用规则 | 五个容器色用于在展开尺寸屏幕上**建立层级与嵌套容器** | 同上 |
| 跨断点映射必须守住 | 正文区用 `surface`，导航区用 `surfaceContainer`，手机与平板一致；窗口变大可增加容器色层次但这两个映射不变 | 同上 |
| 重叠容器规则 | 「Any overlapping containment areas or components should have different color roles」；颜色角色**与 elevation 解耦** | `01-Foundations/elevation.md:落地规则（Applying elevation）` |
| outline vs outlineVariant | ① 不要用 `outline` 做分割线 → 用 `outlineVariant`；② 不要用 `outline` 做卡片等多元素组件边框 → 用 `outlineVariant`；③ 不要用 `outlineVariant` 建立视觉层级或定义可点击目标边界 → 用 `outline` 或与 surface 达 3:1 的颜色；④ Caution：Chip/Button 边框可用 `outlineVariant`，前提是内部图标文字已达 4.5:1 | `01-Foundations/color-system.md:Outline 的四条禁令` |
| Error 色 | **静态色**，在任何 dynamic color scheme 下默认不变（仍随浅/深主题适配） | `01-Foundations/color-system.md:Error（4 个）` |
| Add-on：Fixed | 12 个（primaryFixed/FixedDim/onFixed/onFixedVariant 及 secondary、tertiary 同构）；浅深主题保持同一色调；对比风险高，需要对比度时仍用 primary/secondary/tertiary | `01-Foundations/color-system.md:Fixed 强调色` |
| Add-on：surfaceDim/Bright | 保持相对明度；surfaceBright 在浅/深都最亮；典型：导航栏用 surfaceDim 背景，聊天窗口用 surfaceBright | `01-Foundations/color-system.md:表面 add-on` |
| Inverse | `inverseSurface` / `inverseOnSurface` / `inversePrimary`；Snackbar 背景、文字、文字按钮用这三个；不属于 add-on 小节也不计入 26 | `01-Foundations/color-system.md:Inverse` |
| 功能色 | `scrim`（模态遮罩）、`shadow`（阴影色），不在 26 角色与 add-on 清单中 | `01-Foundations/color-system.md:两个功能色` |
| 色彩机制 | 一个 source color → 5 个 key colors（primary/secondary/tertiary/neutral/neutral variant）→ 各自 tonal palette → 角色；浅深各一套 | `01-Foundations/color-system.md:色彩系统怎么运作` |
| HCT 三维 | Hue 0–360；Chroma 0–∞（HCT 实际上限约 120）；Tone 0–100；**HCT 不能与 HSL/RGB 互换**；tone 决定对比度 | `01-Foundations/color-system.md:HCT` |
| 三档对比度 | Standard（默认）/ Medium（最低 3:1）/ High（7:1，仅要害内容）；用户设置，不是产品自选；档位同时作用于浅深主题且已 token 化 | `01-Foundations/color-system.md:三档对比度` |
| 对比度门槛 | 小号文字 **4.5:1**；大号文字与图形 **3:1**；成组（clustered）容器对背景 **3:1**；独立组件（如 FAB）不要求；Disabled 豁免；大号文字定义为 14pt bold / 18pt regular 及以上 | `01-Foundations/color-system.md:对比度` |
| 硬规则 | ① Container 不当文字色；② 只在官方配对/层级内用色；③ 颜色不是唯一信息载体；④ 不用 tone 值或十六进制代替角色 | `01-Foundations/color-system.md:四条硬规则` |
| 动态取色 | 必须有 fallback（关闭动态色、旧设备）；开启动态色后用户可调对比度档位需重新验可读性；品牌色只落 primary/tertiary 一族不污染 surface；动态取色 API 31+ | `01-Foundations/color-system.md:落地到 Compose / 动态取色` |
| 多源限制 | 一屏最多两种不同来源类型的 scheme；内容色紧跟源内容出现；不用内容色替换语义色（红错误/绿成功） | `01-Foundations/color-system.md:三条落地约束` |
| 色彩方案 | 静态（baseline/custom brand，一致性）vs 动态（个性化，设备间不一致）；即使上动态也先用 baseline 设计；「color role mappings remain the same across dynamic color schemes」 | `01-Foundations/color-system.md:配色方案怎么选` |
| 自定义 baseline 惯例 | primary 与 tertiary 最醒目（tertiary 靠换 hue 互补）；secondary → neutralVariant → neutral 与 primary 同 hue、彩度递减 | `01-Foundations/color-system.md:自定义 baseline 的配色惯例` |
| harmonize | 动态 scheme 下自动调静态色色相；有 hue 偏移量保护；**品牌色不要 harmonize** | `01-Foundations/color-system.md:Harmonize` |
| 废弃角色 | `background` / `onBackground` 在 material3 已 deprecated，改用 `surface` 系列 | `01-Foundations/color-system.md:常见错误` |
| 硬色值禁令 | 不写裸 `Color(0xFF...)`；不用 tonal palette tone 值当组件色；「Always apply color roles rather than static values」 | `01-Foundations/color-system.md:常见错误 / 落地到 Compose` |
| 对比度换算 | tone 差 **40** 保证 ≥ 3.0；tone 差 **50** 保证 ≥ 4.5 | `01-Foundations/accessibility.md:色调差换算` |
| Baseline 历史修正（2023-02） | 浅色 surface 默认 tone 99→98，neutral chroma 4→6，深色 surface 略压暗；旧 baseline 十六进制值对不上 | `01-Foundations/color-system.md:Baseline` |

### 6.1 Tonal elevation 规则

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| `surfaceTint` 已废弃 | 「Surface tint color is deprecated. Use elevation level tokens (0–5) instead」；新代码不依赖 `tonalElevation` 染色表达层级 | `01-Foundations/elevation.md:1. surfaceTint 已废弃 / Compose 使用` |
| elevation 六级 | Level 0 0dp；1 1dp；2 3dp；3 6dp；4 8dp（未分配给静止态）；5 12dp（未分配给静止态）；hover/dragged 才可出现 +4/+5 | `01-Foundations/elevation.md:层级表` |
| 组件分级要点 | 模态 Dialog Level 3（6dp）；Navigation bar Level 2；Navigation rail Level 0；FAB Level 3（放进 rail 后 Level 0）；Snackbar 不在表里；Tabs Level 0 | `01-Foundations/elevation.md:Level 0–5 组件列表` |
| 默认表达手段 | **Tonal difference（色调差）**是默认手段；shadow 仅特定场景补充；scrim 固定 **32%** 不透明度（`scrim` role） | `01-Foundations/elevation.md:落地规则（Applying elevation）` |
| 交互抬升 | FAB hover 从 level 3 → level 4；所有 Material 按钮 hover 增加 1 level；不要改组件默认 resting elevation | `01-Foundations/elevation.md:hover / 规则` |
| 深色主题 | 层级差异在深色主题只能靠 surface container 色阶体现（阴影几乎不可见不能作为唯一手段） | `01-Foundations/elevation.md:落地规则` |
| 阴影用法 | 少而有效；小而锐的阴影表示近，大而软表示远；protect elements（背景嘈杂）与 encourage interaction 两种场景 | `01-Foundations/elevation.md:阴影（Shadows）` |

---

## 7. 形状

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 档数 | **十档**（不是七档）：None 0、Extra small 4、Small 8、Medium 12、Large 16、**Large increased 20**、Extra large 28、**Extra large increased 32**、**Extra extra large 48**、Full（短边一半/胶囊） | `01-Foundations/shape-system.md:十档（官方原文）`；`05-Design-Tokens/shapes.json:shapes` |
| 依据 | M3 依据的是圆角的圆润程度（非容器尺寸）；对称与非对称共用同一套十档 | `01-Foundations/shape-system.md:先纠正一个常见错误` |
| 非对称档位 | `Extra small top rounding`、`Large top rounding`、`Extra large top rounding`、`Large start rounding`、`Large end rounding`（只作用于部分角，不是新档位） | `01-Foundations/shape-system.md:对称与非对称` |
| Compose 1.5.0 映射 | 主题 `Shapes` 八档：extraSmall 4、small 8、medium 12、large 16、largeIncreased 20、extraLarge 28、extraLargeIncreased 32、extraExtraLarge 48；`none`/`full` 用 `RectangleShape`/`CircleShape`；1.6.0-alpha02+ 增加 `none`/`full` 属性 | `01-Foundations/shape-system.md:Compose 主题如何映射`；`05-Design-Tokens/shapes.json:compose_mapping` |
| 复制主题 | 1.5.0 有五参数与八参数 `copy` 重载；走五参数重载会让 20/32/48 回默认；自定义后需显式传新属性并验证 | `01-Foundations/shape-system.md:复制主题时` |
| 组件默认形状 | Button（round）Full；Button（square，Expressive）XS/S 12 · M 16 · L/XL 28；Button **按下态** XS/S 8 · M 12 · L/XL 16；Chip 8dp；Card 12dp（通行值）、Dialog 28dp（extraLarge）；Bottom sheet 顶部圆角（非对称） | `01-Foundations/shape-system.md:已验证的组件默认值`；`05-Design-Tokens/shapes.json:verified_component_defaults` |
| 形状 morph 组件（官方点名仅两处） | Standard button group（展示交互状态）、Loading indicator（展示进度）；「The Material shape library contains many types of shapes that can all morph seamlessly」 | `01-Foundations/shape-system.md:哪些组件会 morph` |
| Morph 应传达 | Interaction states（如按钮选中）、Actions in progress（打字、加载）、Changes in the environment（声音、温度、时间）；响应的交互：tapping、swiping、scrolling、releasing、long pressing | `01-Foundations/shape-system.md:什么时机做 morph` |
| Morph 动效归属 | **默认使用 expressive motion scheme**（弹簧，不是 easing/duration），可切 standard；官方未给 morph 专用时长/曲线数值；圆角变化属 spatial 类 token | 同上；`01-Foundations/shape-system.md:morph 的时长与曲线归属` |
| Morph 幅度 | 官方未给取值范围；按钮案例为按下时圆角往小走（12→8、28→16）；`MaterialShapes` 下是 35 个形状之间互变 | `01-Foundations/shape-system.md:morph 的取值范围` |
| 平台可用性 | Android（Compose MaterialShapes）Available；Web Not currently available | `01-Foundations/shape-system.md:API 与平台可用性` |
| 35 形状 + morph | M3 Expressive（2025-05）新增 35 个形状与 shape morph，并新增 20/32/48 三档圆角 | `01-Foundations/shape-system.md:背景：Expressive 更新` |
| 同心/嵌套圆角 | 嵌套容器内层圆角应小于外层（示例 外 16 内 12），否则同心感破坏；圆角值只从十档取，不出现 10/11/13dp | `01-Foundations/shape-system.md:同一屏的形状选择（项目建议）` |
| 禁止 | 为凑 full 改 `extraLarge`；手写 `RoundedCornerShape(10.dp)`；`clip()` 改形状不改背景；纯装饰 morph | `01-Foundations/shape-system.md:常见错误` |

---

## 8. 动效

### 8.1 弹簧（motion physics，当前推荐）

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 范式 | M3 Expressive 引入 **motion physics system**，「replacing the previous system based on easing and duration」；组件内动效（按下、展开、状态切换、形状变化）用 spring；平台转场暂仍用 easing+duration | `01-Foundations/motion.md:最重要的一条` |
| 两轴 | `spatial`：位置 x/y、旋转、尺寸、圆角，**会过冲**；`effects`：颜色、透明度，**不允许过冲** | `01-Foundations/motion.md:两个轴` |
| 令牌命名 | `md.sys.motion.spring.{speed}.{type}`；scheme（expressive/standard）不进令牌名，产品层统一指定 | `01-Foundations/motion.md:令牌命名` |
| 速度选择 | fast：小组件（开关、按钮）；default：大多数，部分覆盖屏幕（底部弹层、展开的导航栏）或透明度；slow：全屏动画、全屏刷新 | `01-Foundations/motion.md:速度怎么选` |
| Standard spatial | fast damping **0.9** / stiffness **1400**；default 0.9 / 700；slow 0.9 / 300 | `01-Foundations/motion.md:具体数值（AndroidX 源码）`；`05-Design-Tokens/motion.json:spring.compose_mapping.values` |
| Standard effects | fast 1.0 / 3800；default 1.0 / 1600；slow 1.0 / 800 | 同上 |
| Expressive spatial | fast damping **0.6** / stiffness **800**；default **0.8** / **380**；slow **0.8** / **200** | 同上 |
| Expressive effects | fast 1.0 / 3800；default 1.0 / 1600；slow 1.0 / 800（两个 scheme 的 effects 完全相同） | 同上 |
| 读数值结论 | effects damping 恒 1.0（临界阻尼，不可能过冲）；spatial 0.6–0.9（欠阻尼回弹）；Expressive 仅 spatial 不同 | `01-Foundations/motion.md:具体数值` |
| Compose 写法 | `spring(dampingRatio = 0.8f, stiffness = 380f)` 等价 Expressive default spatial；内置组件在 `MaterialTheme`/`MaterialExpressiveTheme` 下自动应用；只有自定义动画才手写 | 同上 |
| 组件侧 | Jetpack Compose **21 个内置组件**默认使用 motion physics；「All component motion is driven by two tokens: expressive fast spatial and expressive fast effects」 | `01-Foundations/motion.md:组件侧现状` |
| 自定义层级 | Level 1 用默认 scheme；Level 2 自建 `MotionScheme` 对象全局替换；Level 3 按元素 override `CompositionLocal` | `01-Foundations/motion.md:官方给的三档自定义层级` |
| Web 等效曲线 | Expressive fast spatial `0.42,1.67,0.21,0.90` 350ms；default spatial `0.38,1.21,0.22,1.00` 500ms；slow spatial `0.39,1.29,0.35,0.98` 650ms；fast effects `0.31,0.94,0.34,1.00` 150ms；default effects `0.34,0.80,0.34,1.00` 200ms；slow effects `0.34,0.88,0.34,1.00` 300ms | `01-Foundations/motion.md:弹簧的等效曲线与时长` |
| Web 等效曲线（Standard） | fast/default spatial 均 `0.27,1.06,0.18,1.00`（350 / 500ms）；slow spatial 同曲线 750ms；effects 与 Expressive 相同（150/200/300ms） | 同上 |
| 平台 | Compose ✅；Android Views ✅（未进组件，需自用 spring token）；Web Compatible；**Flutter Unavailable** | `01-Foundations/motion.md:跨设备 / How it works` |
| 跨设备 | 同一令牌在手表/手机/平板实际数值不同，相对关系不变 | `01-Foundations/motion.md:跨设备` |

### 8.2 Easing 与 duration（legacy，供平台转场/存量）

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 状态 | easing/duration/system 仍用于 transitions，「no longer maintained」 | `01-Foundations/motion.md:最重要的一条` |
| Easing：emphasized | Android `pathInterpolator(M 0,0 C 0.05,0, 0.133333,0.06, 0.166666,0.4 C 0.208333,0.82, 0.25,1, 1,1)`；CSS 无对应值用 standard 兜底 | `01-Foundations/motion.md:Easing` |
| Easing：emphasized.decelerate / accelerate | decelerate `PathInterpolator(0.05f,0.7f,0.1f,1f)`；accelerate `PathInterpolator(0.3f,0f,0.8f,0.15f)` | 同上 |
| Easing：standard | `PathInterpolator(0.2f,0f,0f,1f)`；decelerate `(0f,0f,0f,1f)`；accelerate `(0.3f,0f,1f,1f)` | 同上 |
| Duration 16 档 | short1 50 / short2 100 / short3 150 / short4 200；medium1 250 / medium2 300 / medium3 350 / medium4 400；long1 450 / long2 500 / long3 550 / long4 600；extra-long1 700 / 2 800 / 3 900 / 4 1000（ms） | `01-Foundations/motion.md:Duration` |
| Duration 典型用途 | short4 选择类控件（开关）配 Standard；medium4 FAB 展开为 Sheet 配 Emphasized；long2 Card 展开全屏配 Emphasized；extra-long4 环境型转场（轮播自动切换） | 同上 |
| 建议配对 | Emphasized 500ms（屏上起止）；Emphasized decelerate 400ms（进入）；Emphasized accelerate 200ms（退出）；Standard 300ms（屏上起止）；Standard decelerate 250ms（进入）；Standard accelerate 200ms（退出） | `01-Foundations/motion.md:官方建议配对` |
| 选型规则 | 屏上起止 Emphasized；进入 decelerate；永久退出 accelerate；临时退出 Emphasized；按覆盖面积选时长（小 200ms、大 500ms）；进入长于退出（进入 500ms / 退出 200ms） | `01-Foundations/motion.md:配套的选型规则` |

### 8.3 六种转场模式

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 前提 | 「M3 transitions use the legacy easing and duration system. They'll eventually be updated to use the motion physics system」；转场是 motion 实现的首要优先级 | `01-Foundations/motion.md:转场前提` |
| Container transform | 元素无缝变形（Card→详情）；持久元素连接起止；适用于整屏之间与屏内（搜索框展开、FAB 转场、Sheet 展开）；**深层级、高频场景不要用**，需自定义实现 | `01-Foundations/motion.md:1. Container transform` |
| Forward and backward | 水平滑动表示层级前进后退；Android 平台默认 = 滑动 + 淡入淡出；建议直接用平台默认 | `01-Foundations/motion.md:2. Forward and backward` |
| Lateral | 同级间滑动，**无 fade/parallax**，成组整体滑动；不要用于层级间导航 | `01-Foundations/motion.md:3. Lateral` |
| Top level | 退出屏快速淡出、进入屏淡入；无分组/持久元素；顶级导航不要用 lateral | `01-Foundations/motion.md:4. Top level` |
| Enter and exit | 屏内：沿 x/y 轴 expand/collapse，**避免 scale 与 z 轴**（暗示 elevation 变化，不符 M3 reduced elevation）；方向从最近设备边缘向外展开；跨屏边界：滑入滑出同时沿 x/y expand/collapse；不要用于层级导航 | `01-Foundations/motion.md:5. Enter and exit` |
| Skeleton loaders | 微弱脉动，从屏幕左上向右下推进；加载完成后快速淡入覆盖 | `01-Foundations/motion.md:6. Skeleton loaders` |

### 8.4 好转场八条 / Reduce Motion / shared element

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 好转场八条 | ① 遵循无障碍设置；② 同类转场全 app 一致；③ 稳定布局（skeleton 避免位移/pop in）；④ 不要 jump cut 作为默认；⑤ 连贯空间模型；⑥ 统一方向单主轴；⑦ 干净淡入淡出（先完全淡出再淡入；不半透明叠加；**不给 bottom sheet 加淡入淡出**；Dialog 进场短 duration）；⑧ 简单风格（常见转场不要用 bouncy springs） | `01-Foundations/motion.md:转场质量八条` |
| Reduce Motion（官方 Applying transitions） | 开启「移除动画」后：用 **subtle fades** 取代 intense sliding/scaling；**禁用** decorative effects 如 parallax 或 **shape morphing**；不依赖动画完成业务逻辑 | `01-Foundations/motion.md:减少动态效果` |
| Reduce Motion（Compose 工程） | 弹簧降级为 `snap()`（⚠️ 推断，页面只讲 fades 与禁用装饰）；提供无动画分支：`LocalMotionDurationScale.current.scaleFactor == 0f` 时用 `snap()`；不要用 `delay()` 承担业务时序 | `01-Foundations/motion.md:减少动态效果`；`03-Android-Compose/animations.md:减少动态效果` |
| 动效必要性自检 | 每个动画回答「来自哪里 / 去了哪里 / 状态变了 / 注意力转移」，答不上就是装饰 | `01-Foundations/motion.md:动效必须回答一个问题` |
| 经验规则 | 退出约为进入的 **60%-70%**（官方示例进入 500 / 退出 200）；同屏并列动画时长差 **≤ 3 倍**；超过 **400ms** 的等待必须有中间状态 | `01-Foundations/motion.md:三条经验规则` |
| Compose 原则 | 用一个 `Transition` 驱动相关属性；`targetValue` 必须来自状态，不在 `LaunchedEffect` 手动 `snapTo`；长列表慎用 `animateContentSize()`；只动 transform/alpha，不动 width/height/padding；列表滚动不给每 item 加进场动画 | `01-Foundations/motion.md:Compose 实现`；`03-Android-Compose/animations.md:性能` |
| Shared element（Compose） | `SharedTransitionLayout` + `Modifier.sharedElement()`，依赖 `ExperimentalSharedTransitionApi`，签名可能变；两侧元素尺寸/形状/内容尽量一致否则跳变；转场中两侧都存在同一份数据时注意不要触发两次加载 | `03-Android-Compose/animations.md:共享元素（实验性）` |
| Shared element 官方规范 | 知识库仅有平台级说明（平台级转场用 easing+duration，将来换 physics）；Material 官方 shared-element 数值规范**知识库未覆盖** | `01-Foundations/motion.md:最重要的一条` |
| 测试 | 不用 `Thread.sleep` 等动画结束，用 idle 等待；断言最终状态而非中间帧；`AnimatedVisibility` 测试先设 visible=true | `03-Android-Compose/animations.md:测试` |
| 常见错误 | 新代码抄 easing 数值；用带弹性的 spring 做透明度/颜色；每属性单独写时长不一致；长度列表 item 进场动画；低端机掉帧；动画掩盖加载慢 | `01-Foundations/motion.md:常见错误` |

---

## 9. 组件细则（与 Bilume 审计相关）

### 9.1 Bottom sheet

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 用途 | 补充性内容锚定底部；**不要装应用主内容**；用于 compact / medium 断点 | `02-Components/bottom-sheet.md:用途与边界` |
| 变体 | Standard（与主内容共存，无 scrim，不阻断）；Modal（有 scrim，阻断其他功能，**mobile apps only**） | `02-Components/bottom-sheet.md:使用规则` |
| 宽度 | 撑满窗口，**最大 640dp**；窗口宽 > 640dp 时上边距 56dp、左右边距 56dp；默认上边距 72dp | `02-Components/bottom-sheet.md:规格（Specs 原值）` |
| 高度 | 可变；**modal 初始高度不得超过屏幕高度的 50%**，超过时可上拉到全屏再内部滚动 | `02-Components/bottom-sheet.md:Modal 的初始高度与关闭方式` |
| 顶部圆角 | **28dp**（仅顶部两角，非对称） | `02-Components/bottom-sheet.md:规格` |
| Drag handle | 居中；上下内边距 **22dp**；颜色 `onSurfaceVariant`；可选，有它才暗示可拖；**顶部 48dp 区域可交互**（用户可调高度时），不能只给手柄 8dp 点击区 | `02-Components/bottom-sheet.md:规格 / 触控目标` |
| 颜色 | 容器 **`surfaceContainerLow`**；Drag handle `onSurfaceVariant`；Scrim 仅 modal | `02-Components/bottom-sheet.md:颜色角色` |
| 关闭方式 | ① 点面板内菜单/动作；② 点遮罩（**始终关闭**）；③ 向下滑动；④ 全屏 modal 需有 close affordance | `02-Components/bottom-sheet.md:Modal 的初始高度与关闭方式` |
| 高度切换 | 拖拽手柄应循环切换预设高度并可完全关闭（无需拖动）；不支持手柄时提供**单指针替代方案**（按钮）；`enabledValues` 指定停靠状态 | `02-Components/bottom-sheet.md:高度切换与拖拽 / Compose` |
| 滚动 | 面板内部滚动独立于背景；内容超过可视高度必须可滚 | `02-Components/bottom-sheet.md:滚动` |
| 响应式 | Compact 全宽贴底；Medium/Expanded 默认最大宽 640dp；Desktop/Expanded 可换 side sheet；不要大屏仍用 modal | `02-Components/bottom-sheet.md:响应式与替代方案` |
| 预测式返回 | Android predictive back：左右滑动时面板从左右两侧脱离屏幕边缘 | `02-Components/bottom-sheet.md:Android 返回手势` |
| 读屏语义 | **只给 drag handle 加标签**，角色为 **button**（标签写「展开/收起」类动作）；面板内容按各组件规范标注；不要给整个面板套可点击语义 | `02-Components/bottom-sheet.md:读屏语义` |
| 焦点/键盘 | 手柄可聚焦（Tab 落手柄，Space/Enter 切换高度）；模态打开后焦点进入面板属 ⚠️ 推断通用要求，仍应做焦点圈定并在关闭后归还触发元素 | `02-Components/bottom-sheet.md:焦点与键盘` |
| Compose | `rememberModalBottomSheetState` 已弃用 → `rememberBottomSheetState`（1.5.0）；`ModalBottomSheet` 仍 `@ExperimentalMaterial3Api`；`BottomSheetDefaults.SheetMaxWidth = 640dp`；用 `sheetState.hide()` 后再移出组合 | `02-Components/bottom-sheet.md:Compose 对应 API` |
| Elevation | 模态 bottom sheet 为 Level 1（关联索引） | `02-Components/bottom-sheet.md:来源（关联）` |

### 9.2 Search bar

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 命名 | Search bar（输入框）+ search view 统称 **search**；Focused search 含建议/历史/结果；Style：**Contained（Expressive 唯一选择）** / Divided（baseline，Not recommended）；Layout：full-screen（compact 默认）/ docked（medium+） | `02-Components/search-bar.md:命名与概念 / 两种 Style / 两种 Layout` |
| 尺寸（未聚焦） | 容器宽 **最小 360dp，最大 720dp**；高 **56dp**；leading/trailing padding 未聚焦 24dp / 聚焦 12dp；图标/标签到点击区、标签到尾图标 4dp；Avatar 30dp | `02-Components/search-bar.md:未聚焦的 search bar` |
| 尺寸（聚焦后） | Full-screen 全宽全高；Docked 宽 360–720dp、高 **最小 240dp，最大屏幕高度 2/3**；search bar 容器高 56dp；leading/trailing padding **16dp** | `02-Components/search-bar.md:聚焦后的容器` |
| 三组值不叠加 | 24/12（边距）、16（聚焦容器 padding）、8（垂直/水平 gap）是三套量，不要叠加 | `02-Components/search-bar.md:未聚焦 / 聚焦后` |
| 圆角 | 官方四页**未给数值**（只说 persistent rounded corners）；divided 的测量页无数值 | `02-Components/search-bar.md:官网缺数字的部分` |
| 颜色 | Search bar 容器 **`surfaceContainerHigh`**；避免在 `surfaceContainer` 背景上用（会融进去）；前置图标/hint `onSurfaceVariant`；输入文字 `onSurface`；结果容器 `surfaceContainerHigh`；full-screen 底层 `surfaceContainerLow`（⚠️ 推断） | `02-Components/search-bar.md:颜色角色` |
| 容器底色对比 | 容器颜色与背景至少差**两级** surface container 角色 | `02-Components/search-bar.md:容器` |
| 入口选择 | Search bar 搜特定视图；Search app bar 搜全局主要功能；Search icon button 次要动作 | `02-Components/search-bar.md:入口形式怎么选` |
| 图标 | Leading：导航型 icon button 或非功能性搜索图标；Trailing 最多 **2 个**；Avatar 可与最多一个尾图标组合 | `02-Components/search-bar.md:图标` |
| 文案 | hint 说明能搜什么（「搜索回复」）；聚焦未输入可显示历史/边输边显示/执行后显示，三选一并保持一致 | `02-Components/search-bar.md:文案 / 结果` |
| 结果 | 默认放 list；结果滚动时输入文字保持可见但不再聚焦；Enter 或点建议执行 | `02-Components/search-bar.md:结果` |
| 自适应 | 宽度随 pane 缩放，内部左右锚定，不横贯整个窗口；predictive back 让搜索面从边缘脱离并缩放 | `02-Components/search-bar.md:滚动与自适应` |
| 无障碍 | 初始焦点第一个可交互元素（常有前导图标时先落图标）；**hinted text 即无障碍标签**；建议/结果出现时读屏必须播报变化；输入框角色 Android 为 Text field；结果用 list 语义 | `02-Components/search-bar.md:无障碍` |
| Compose | `SearchBar` / `DockedSearchBar` 多版本 `@ExperimentalMaterial3Api`；Expressive：`ExpandedFullScreenSearchBar` / `ExpandedDockedSearchBar` + `rememberSearchBarState()`；输入即搜防抖 **250–400ms** 自己做 | `02-Components/search-bar.md:Compose 对应 API` |

### 9.3 Loading indicator 与 Progress（含 wavy）

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 等待时间选控件 | < 200ms 不显示；**200ms–5s Loading indicator**；> 5s Progress indicator | `02-Components/loading-indicator.md:用途与代际` |
| Loading indicator 定位 | M3 Expressive 新增，替代大多数 indeterminate circular；表示进度不可知；**不得从 loading indicator 过渡到 determinate progress**；用于 pull-to-refresh | 同上 |
| Loading 尺寸 | 默认占位 **48dp**，形状容器可见部分 **38dp**；尺寸范围 **24–240dp**；active indicator 是 7 个 M3 形状的循环 morph 序列 | `02-Components/loading-indicator.md:结构与规格` |
| Loading 颜色 | Default：indicator `primary`；Contained：容器 `primaryContainer`，indicator `onPrimaryContainer`；容器用于叠在内容上/PRF 必须带容器；容器圆形 | `02-Components/loading-indicator.md:颜色角色` |
| Loading 无障碍 | indicator 对背景至少 **3:1**（容器不要求）；用 **progress bar 角色**；标签写明对象（"loading news article"）；PRF 必须提供非手势替代入口 | `02-Components/loading-indicator.md:无障碍` |
| Loading Compose | `LoadingIndicator` / `ContainedLoadingIndicator` 仍 `@ExperimentalMaterial3ExpressiveApi`；稳定线无安全替身，可用 `CircularProgressIndicator()` 功能等价 | `02-Components/loading-indicator.md:Compose 实现` |
| Progress 维度 | 行为 determinate（默认）/ indeterminate；厚度 fixed **4dp** / configurable（Expressive）；形状 flat（默认）/ **Wavy**（Expressive） | `02-Components/progress-indicator.md:行为、形状、厚度三选一` |
| Progress 规则 | 能拿总量就用 determinate；过程信息增多时**可以**从 indeterminate 切到 determinate（与 loading 不同）；旧 circular/linear 两套 token 不再推荐 | 同上 |
| Progress 数值 | 默认轨道厚度 **4dp**；线性指示器与屏幕边缘内缩 4dp；stop indicator **4dp 圆点**（仅线性 determinate）；circular 尺寸范围 **24–240dp**；linear 最小元素宽 **40dp**；两端 padding 4dp 起 | `02-Components/progress-indicator.md:数值（官方原值）` |
| Progress Compose 值 | linear：Height=ActiveThickness=StopSize=4dp、TrackActiveSpace=4dp；circular：Size=40dp、TrackThickness=ActiveThickness=4dp、WaveSize=48dp、振幅 1.6dp / 波长 15dp | 同上 |
| Wavy | 会让整体高度变大，很小尺寸下波浪不明显（小按钮用 flat）；官方未给 amplitude/wavelength 数值（Compose 值见上） | 同上；`02-Components/progress-indicator.md:行为、形状、厚度` |
| Progress 颜色 | Active indicator `primary`；Track `secondaryContainer`；按钮内使用时 indicator 改用按钮图标/文字同色并**去掉 track**（保证 3:1） | `02-Components/progress-indicator.md:颜色角色` |
| Progress 用法 | 多条一起加载只用一个指示器；同一过程全产品同一变体；linear 贴容器边缘；circular 居中；按钮内用 circular；不给列表每按钮挂进度；RTL linear 镜像、circular 不镜像；超大号（≤240dp）留桌面 | `02-Components/progress-indicator.md:使用规则` |
| Progress Compose | `LinearProgressIndicator` / `CircularProgressIndicator` 稳定；`LinearWavyProgressIndicator` / `CircularWavyProgressIndicator` Expressive | 同上; `02-Components/expressive-components.md:组件清单与状态` |

### 9.4 Button / Toggle button / Button group / Split button

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 尺寸档 | XS / S（M3 唯一档，默认）/ M / L / XL；高度 **32 / 40 / 56 / 96 / 136dp**；Small 高度 40dp 官方文字值 | `02-Components/buttons.md:尺寸档与高度` |
| 内边距与图标 | 纯文字左右 padding XS 12 / S 16 / M 24 / L 48 / XL 64dp；图标尺寸 XS 20 / S 20 / M 24 / L 32 / XL 40；图标→文字 4 / 8 / 8 / 12 / 16dp；标准前后图标 20dp | `02-Components/buttons.md:测量图逐档数值` |
| 形状 | Round 全档 Full；Square XS/S 12 · M 16 · L/XL 28；**按下态** XS/S 8 · M 12 · L/XL 16；round 与 square 按下形状必须一致 | `02-Components/buttons.md:圆角` |
| Shape morph | 按下时变方；Toggle 静止也变形（未选中圆→选中方，或反之）；形状变化是**状态反馈**；关动效后静态形状仍合理 | `02-Components/buttons.md:形状 morph` |
| 颜色 Default | Elevated `surfaceContainerLow`/`primary`；Filled `primary`/`onPrimary`；Tonal `secondaryContainer`/`onSecondaryContainer`；Outlined 透明+`outlineVariant`描边/`onSurfaceVariant`；Text 透明/`primary`；图标与文字同色 | `02-Components/buttons.md:Default 按钮` |
| 颜色 Toggle（仅 Expressive，无 text 样式） | Elevated 未选 `surfaceContainerLow`/`primary` → 选中 `primary`/`onPrimary`；Filled 未选 `surfaceContainer`/`onSurfaceVariant` → `primary`/`onPrimary`；Tonal 未选 `secondaryContainer`/`onSecondaryContainer` → `secondary`/`onSecondary`；Outlined 未选 `outlineVariant`/`onSurfaceVariant` → `inverseSurface`/`inverseOnSurface`；容器与文字需 3:1 | `02-Components/buttons.md:Toggle 按钮` |
| 状态 | Elevated 默认 elevation 1，禁用 0；状态层百分比（icon-button specs）：hover 8%、focused/pressed/disabled 10%（按钮同值 ⚠️ 推断） | `02-Components/buttons.md:状态`；`02-Components/icon-buttons.md:状态层` |
| 使用规则 | 一页最好只有一个 filled 主操作；按钮宽随标签、不能窄于文字；标签 1–3 词 sentence case，不截断不换行；图标放 leading，一按钮最多一个图标；Toggle 用于二元选择，选中 filled 图标未选 outlined；大屏元素顺序不变 | `02-Components/buttons.md:使用规则` |
| 无障碍 | 启用态按钮与背景 ≥ 3:1（elevated/filled/tonal 按容器算，outlined/text 按文字算）；200% 字号标签不超过两行，截断需单击可达完整内容；XS/S 图标按钮触控目标 ≥ 48×48；Tab 聚焦，Space/Enter 激活；读屏标签与可见文案一致 | `02-Components/buttons.md:无障碍` |
| 按钮内图标 | `contentDescription = null`（标签已表达动作） | `02-Components/buttons.md:Compose 实现` |
| Icon button 尺寸 | XS 32 / S 40 / M 56 / L 96 / XL 136dp；`IconButton` 默认 **48×48dp** 触控目标，不要 `Modifier.size(24.dp)` 覆写整体尺寸；状态层 Disabled 10 / Hovered 8 / Focused 10 / Pressed 10% | `02-Components/icon-buttons.md:尺寸 / 状态层 / Compose` |
| Button group 两变体 | Standard（独立动作，间距 18/12/8/8/8dp，按下/选中会改变自身与相邻按钮宽度形状）；Connected（选项，取代 segmented button，间距统一 **2dp**，XS/S 最小宽 48dp；圆角内/外 XS 4 / S 8 / M 8 / L 16 / XL 20dp；撑满容器宽） | `02-Components/button-group.md:两个变体 / 规格` |
| Button group 颜色 | 「Button groups have no color properties」；用内部按钮颜色样式；避免 standard 图标按钮和 text 按钮；connected 不混用颜色样式 | `02-Components/button-group.md:颜色` |
| Split button | Expressive 新增；leading 可有图标/文字/两者，trailing 必须是展开/收起菜单图标；尺寸 XS–XL 同按钮（32/40/56/96/136dp）；间隙恒 **2dp**；内圆角 XS/S 4 · M 4 · L 8 · XL 12（扇形 hover 态 8/12/12/20/20）；无 text 样式；颜色复用普通按钮 | `02-Components/split-button.md:规格 / 配置` |
| Toolbar | 默认高 **64dp**，垂直居中，外侧最小内边距 **16dp**，元素最小目标 **48×48dp**；项目间距 specs 8dp vs guidelines 32dp 口径不一致（外侧 16dp 是硬约束）；docked 铺满宽度直角；floating 横向距窗口边缘 ≥16dp、纵向 ≥24dp；Standard 容器 `surfaceContainer`，Vibrant 容器 `primaryContainer` | `02-Components/toolbars.md:规格 / 颜色角色` |

### 9.5 Badge / Snackbar / Dialog / Slider / Lists

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| Badge 尺寸 | Small：**6dp**，3dp 圆角；Large：单位数字 **16×16dp**（8dp 圆角），最大字符 **16×34dp**；Small 偏移 6×6dp；Large 偏移 14×12dp；文字容器 padding 4dp | `02-Components/badge.md:规格` |
| Badge 字符与颜色 | 标签最多 **4 个字符**（含 `+`）；容器 `error`，内容 `onError`；自定义需 ≥3:1；选中目的地后隐藏 badge | `02-Components/badge.md:颜色角色 / 使用规则` |
| Snackbar 高度 | Compact 单行 **48dp**，双行 **64dp**（Compose 1.5.0 `TwoLinesContainerHeight = **68dp**`，设计值按 64 记） | `02-Components/snackbar.md:规格`；`03-Android-Compose/implementation-deltas.md:一` |
| Snackbar 时长 | 无 action 自动消失 **4–10 秒**；有 action 应停留到用户操作/关闭（`duration = Indefinite`）；有 action 不应自动消失 | `02-Components/snackbar.md:规格 / 出现与消失 / 超时与暂停` |
| Snackbar 颜色 | Container `inverseSurface`；text `inverseOnSurface`；action `inversePrimary`；close `inverseOnSurface`；**不在 elevation 分级表**（靠反色对比） | `02-Components/snackbar.md:颜色角色` |
| Snackbar 规则 | 最多一个 text button action；一行优先，手机最多 2 行；不加图标；不富文本/内联链接；放底部，可在 FAB 之上（在 FAB 上方、不挡导航/焦点）；不贴边；只有无常驻导航（app bar / navigation bar）才可全宽；不要带动其他组件一起动 | `02-Components/snackbar.md:使用规则` |
| Snackbar 无障碍 | 出现只播报不移动焦点；停留期间焦点可自由进出；消失后回原焦点；Esc 在条内聚焦时关闭；有 action 不自动消失；`actionLabel` + `Short` 是坑 | `02-Components/snackbar.md:无障碍 / Compose` |
| Dialog 规格（basic） | 圆角 **28dp**；宽 **280–560dp**；divider 1dp；icon 24dp；内边距 **24dp**；按钮间距 8dp；标题-正文 16dp；图标-标题 16dp；正文-操作区 24dp；有图标居中无图标起始 | `02-Components/dialogs.md:Basic dialog` |
| Dialog（full-screen） | 圆角 0dp；宽最大 560dp；header 56dp；底部操作栏 56dp；divider 1dp；关闭图标 24dp；内边距 24dp；元素间距 8dp；**仅 compact 断点用** | `02-Components/dialogs.md:Full-screen dialog` |
| Dialog 颜色 | 容器 **`surfaceContainerHigh`**；icon `secondary`；headline `onSurface`；supporting `onSurfaceVariant`；按钮文字 `primary`；scrim 仅 basic；full-screen 无 scrim | `02-Components/dialogs.md:颜色角色` |
| Dialog 规则 | 最多 **2 个操作**；单操作必须是确认/acknowledge；确认键可禁用，dismiss 永不禁用；确认键最靠 trailing 边缘；dismiss 不放 confirm 右侧；stacked 时 confirm 在上；不加第三个 action；标题避免道歉/警告/含糊；内容尽量不滚，必须滚时标题顶置、按钮底置 | `02-Components/dialogs.md:使用规则` |
| Full-screen dialog 规则 | 用于需要键盘输入/改动不即保存；可叠加其他 dialog 的唯一 dialog；Save 与关闭分离；确认文案用 Send/Create；确认键**不禁用**；未保存关闭必须 basic dialog 二次确认；app bar 仅关闭 X | `02-Components/dialogs.md:Full-screen dialog 的行为` |
| Dialog 大屏 | 默认居中；中等及以上可自定义位置，留 **56dp** 边距；断点变化可换变体（小屏 full-screen，大屏 basic） | `02-Components/dialogs.md:自适应与定位` |
| Dialog 无障碍 | 焦点自动落第一个可交互元素；焦点循环圈定在 dialog、关闭后回触发元素（Compose 需自己 `FocusRequester`）；Escape 关闭；读屏标签等于标题；标题放 `title` 槽；200% 字号标题 ≤ 4 行，超了给单击查看全文 | `02-Components/dialogs.md:无障碍` |
| Dialog 优先级 | 低/中优先级信息用 snackbar；操作成功/可撤销删除/网络错误提示不用 dialog | `02-Components/dialogs.md:用途与边界` |
| Slider 尺寸 | 轨道高 XS 16 / S 24 / M 40 / L 56 / XL 96dp；handle 高 44 / 44 / 52 / 68 / 108dp；**handle 宽全档 4dp**；轨道圆角 8/8/12/16/28dp；inset icon 24（M/L）/32（XL）dp；数值标签容器 44×48dp | `02-Components/slider.md:尺寸` |
| Slider 颜色 | 官方角色：`inverseSurface`、`inverseOnSurface`、`primary`、`onPrimary`、`secondaryContainer`、`onSecondaryContainer`；**页面未出现 `surfaceContainerHighest`** | `02-Components/slider.md:颜色角色` |
| Slider 规则 | 调节立即生效；按下 handle 变窄并弹数值标签；range 一次只显示一个 handle 值；stop indicators 别放太多；inset icon 仅 M/L/XL standard slider（禁用于 XS/S、centered、range）；XL 只用于 hero 时刻 | `02-Components/slider.md:使用规则` |
| List item 高度 | 单行 **56dp**、双行 **72dp**、三行或 ≥88dp **88dp**；≥88dp 或三行以上顶部对齐，其余垂直居中；高度由最高元素决定 | `02-Components/lists.md:高度与对齐` |
| List 内边距 | Label/leading 左 padding 16dp；leading 图标顶部 8dp（≥88dp 时 12dp）；trailing 左 16dp、右 **24dp**；分割线上下留白 0dp；分割线左/右内缩 16/24dp；触控目标 48dp | `02-Components/lists.md:内边距与目标` |
| List expressive 选中 morph | 未选中圆角 **内侧 4dp + 外侧 16dp**；选中四周统一 **16dp** | `02-Components/lists.md:形状 morph` |
| List 颜色 | 容器 `surface`；label `onSurface`；supporting/trailing `onSurfaceVariant`；分割线 `outlineVariant`；选中项容器 `primaryContainer`、内容 `onPrimaryContainer` | `02-Components/lists.md:颜色角色` |
| List 规则 | supporting text 1–3 行；选择模式同时只能一种（single-action/multi-action/single-select/multi-select/non-interactive）；contained 列表用间距分组，分割线只用于 uncontained/复杂列表；compact 边到边，medium/expanded 可并排 list-detail；行宽 40–60 理想、大屏最大 120 | `02-Components/lists.md:使用规则 / 自适应` |
| List Compose | `ListItem(headlineContent, supportingContent, leadingContent, trailingContent, overlineContent)`；56/72/88 由组件自动取，不手写 `height()`；expressive 分段样式需 `@OptIn(ExperimentalMaterial3ExpressiveApi::class)` | `02-Components/lists.md:Compose 对应 API / 常见错误` |

---

## 10. 可访问性最低线

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 四条硬指标 | 触控目标 48×48dp 且相邻 ≥8dp；文字对比度 4.5:1（正文）/ 3:1（≥18pt 或 ≥14pt bold）；图形对比度 3:1；文本缩放 200% 不截断不重叠可滚动 | `01-Foundations/accessibility.md:四条硬指标` |
| 唯一豁免 | Disabled 态不需要满足对比度要求 | 同上 |
| 视觉 vs 热区 | state layer 视觉尺寸 **40dp**，交互目标 **48dp**；图标可 24dp，热区外扩到 48dp | `01-Foundations/accessibility.md:触控目标` |
| 对比度口径 | 小字 4.5:1；大字 3:1（14pt bold / 18pt regular 及以上）；非文本图形（图标、边框）3:1；成组容器对背景 3:1；独立组件（FAB）不要求；tone 差 40→3:1，差 50→4.5:1 | `01-Foundations/accessibility.md:对比度`；`01-Foundations/color-system.md:对比度` |
| 颜色不是唯一载体 | 错误：图标+文案；必填：文字标注（不只星号）；选中：勾选/checkbox/active indicator/形状变化；hover/focus/press：state layer + 形状/描边/高度/焦点环；图表：图案或直接标注 | `01-Foundations/accessibility.md:颜色不是唯一载体` |
| 字体缩放 | 支持下限 **200%**；文字与行高按比例放大；内边距保持 1×；元素间距保持 1×；无文字组件不缩放；14pt @2× = 28pt；固定高度改 `heightIn(min)`；按钮文字 200% 允许换行不强设 `maxLines=1`；空间不足重排而非缩字号；滚动单方向优先垂直 | `01-Foundations/accessibility.md:字体缩放` |
| 省略号底线 | 带省略号但没有查看全文途径的截断**不可访问**；受限区域可用长按 tooltip 展示放大文字 | `01-Foundations/accessibility.md:字体缩放` |
| 焦点顺序 | 默认按组合顺序；视觉与代码顺序不一致**优先改代码顺序**，`traversalIndex` 只作兜底；焦点顺序从左到右、从上到下；焦点态要有环状指示器；一屏只能一个 focused 状态 | `01-Foundations/accessibility.md:焦点顺序` |
| 弹层焦点 | 弹层（Dialog/BottomSheet）出现焦点必须进入弹层，关闭后回到触发元素；Escape 关闭 modal、清焦点；不要用 `focusable` 把不可交互容器塞进焦点链 | 同上 |
| 键盘/遥控 | 所有可交互元素可 Tab/D-pad 到达；焦点态可见指示；触屏与鼠标两套控件不同时出现；自定义 `clickable` 丢按钮语义，优先语义完整组件 | `01-Foundations/accessibility.md:键盘与遥控` |
| 语义 | `contentDescription` 描述结果（「删除这条笔记」）而非控件名；装饰元素 `null`（不用空字符串）；拆成多个 `Text` 用 `mergeDescendants`；自定义 `Canvas` 必须补 `semantics`；`Switch` 用 `stateDescription` | `01-Foundations/accessibility.md:语义` |
| Alt text | ≤ **125 字符**（另一页写 140，取 125 更安全）；不以「图片」开头；不复制 caption；装饰图 `contentDescription = null`；图表公式 `Summary of [data type] + [reason for showing the chart]` | `01-Foundations/accessibility.md:Alt text` |
| 标签规则 | 无可见文字的图标按钮、可交互图片、进度/错误提示需要标签；通用文案补上下文；**标签里不要写控件类型**；装饰图隐藏 | `01-Foundations/layout.md:designing 四篇 → Elements` |
| 辅助技术 | 键盘线性逐项跳转；屏幕阅读器读可见文本、alt、heading，装饰元素可跳过；Switch Access 逐个扫描需线性可达；图里文字读不到，关键信息在 alt 复述；caption 与 alt 不互相复读 | `01-Foundations/accessibility.md:辅助技术类型 / 屏幕阅读器推论` |
| 焦点初始 | app bar 落 leading 按钮；navigation item 落第一项；dialog 落第一个可交互元素；search 落第一个可交互元素（常为前导图标） | `02-Components/app-bars.md:无障碍`；`02-Components/navigation.md:无障碍通则`；`02-Components/dialogs.md:焦点`；`02-Components/search-bar.md:焦点` |
| 密度与目标 | 默认不开密度，否则 tab 目标低于 48×48 | `02-Components/tabs.md:无障碍` |
| 检查项 | 所有图标按钮有 contentDescription；装饰图 null；alt ≤125 且不复制图注；触控 48dp/视觉 40dp/间距 8dp；深浅对比达标；200% 无截断；弹层焦点进出；状态不单靠颜色；键盘可走完；自定义绘制有语义 | `01-Foundations/accessibility.md:检查项` |
| 评审覆盖 | 仅截图可确认层级/遮挡/截断/文案；真实触控、TalkBack、返回、其他字号与状态需另验 | `07-Development-Rules/ui-review-checklist.md:开头表` |

---

## 11. 自适应布局

| 规则 | 数值/内容 | 来源文件:章节 |
|---|---|---|
| 判断依据 | **窗口宽度**不是设备型号（`isTablet` 错误）；手机可分屏、折叠屏展开、平板开小窗 | `03-Android-Compose/adaptive-layout.md:判断依据` |
| 五档阈值与策略 | Compact <600 单栏 + bottom nav；Medium 600–839 双栏起步 + collapsed rail；Expanded 840–1199 多栏 + expanded rail；Large 1200–1599 多栏常驻 rail 正文限宽；XL ≥1600 1–3 窗格 rail 默认展开 | `03-Android-Compose/adaptive-layout.md:五个断点（2026 规范）` |
| API 来源 | `WindowWidthSizeClass` 来自 `androidx.window.core.layout`（不是 material3-adaptive），枚举为大写 `COMPACT/MEDIUM/EXPANDED`；`currentWindowAdaptiveInfo()` 已 deprecated，用 `currentWindowAdaptiveInfoV2()`；旧入口可能只有 3 档，严格五档用 dp 阈值函数（`widthDp < 600/840/1200/1600`）；`screenWidthDp` 反映当前窗口 | `03-Android-Compose/adaptive-layout.md:API 位置实证 / 五档阈值` |
| 导航切换 | `when(widthClass)` 只换外壳，`NavHost` 与 `navController` 在 `when` 之外只创建一次，返回栈不重建；新项目优先 flexible bar + collapsed/expanded rail | `03-Android-Compose/adaptive-layout.md:导航形态切换` |
| List-detail | `ListDetailPaneScaffold` + `rememberListDetailPaneScaffoldNavigator<T>()` 自动单栏/双栏；紧凑宽度压栈导航；展开宽度并排；双栏返回手势先关详情栏；API 参数随版本变动接入前核对 | `03-Android-Compose/adaptive-layout.md:列表-详情` |
| Canonical 三种布局 | Feed（浏览发现、网格，compact 单列堆叠，expanded 增加列数、列宽也增大，顺序由位置决定）；List-detail（长列表进详情）；Supporting pane（次级内容仅相对主内容有意义，主区约 2/3）；「To create a custom layout, build on top of canonical layouts or layer scaffold elements」 | `01-Foundations/layout.md:三种 Canonical Layout` |
| List-detail 窗格数 | Compact（0–599）1 pane；Medium（600–839）1（推荐）或 2；Expanded 840+ / Large / XL 2 panes | `01-Foundations/layout.md:List-detail` |
| List-detail 行为 | 单窗格：返回按钮只在 detail 出现，列表项不显示选中，未选中显示 list，有选中显示 detail+app bar；双窗格：不出现返回按钮，选中态只在 list 显示，未选中 detail 显示占位/空态；「If a layout showed the list view previously, it should return to that view when returning to a single pane」；最近使用的 pane 切回单窗格时保持可见；detail 之间导航保存状态（已读未读、滚动位置） | 同上 |
| Supporting pane 放置 | Below（下方）Flexible，用于 Compact 或 Medium；Leading/Trailing（侧边）**Fixed 360dp**，用于 Expanded；compact 可用 bottom sheet 保持主区焦点 | `01-Foundations/layout.md:Supporting pane` |
| Feed 结构 | compact 单列堆叠（卡片占满窗格宽）；medium 可多列；expanded 起列数增加、列宽增加；窗口变化时 reflow | `01-Foundations/layout.md:Feed` |
| Medium 双窗格限制 | 只在**低信息密度**内容时用；高信息密度不要用（降低可用性） | `01-Foundations/layout.md:跨断点的五个问题 #2` |
| 跨断点五问 | What should be revealed / How should a screen be divided / What should be resized（同时调 margin 与字级保持 40–60 字符）/ What should be repositioned / What should be swapped | `01-Foundations/layout.md:跨断点的五个问题` |
| 组件互换约束 | 只换功能等价组件（如 navigation bar → rail，collapsed → expanded rail）；不要按钮换菜单、list item 换 card；换组件需有功能与人体工学目的 | 同上 |
| 窗格自适应三策略 | Show and hide（窗格进出/并排）；Levitate（升为 floating/docked）；Reflow（重排位置与方向） | `01-Foundations/layout.md:窗格自适应三策略` |
| 组件级三策略 | Resizing（跟随容器）；Showing & hiding（选择性露出）；Presentation changes（换配置/方向/颜色/字体/形状） | `01-Foundations/layout.md:组件级的三条自适应策略` |
| 拖拽/吸附/记忆 | Split-pane 默认 50/50；吸附 **360 / 412dp**；拖拽手柄还应可点击/双击/长按切换尺寸；Persistent resizing 跨断点记忆（折叠后换断点仍折叠）；Temporary resizing 不记忆（用于 supporting pane） | `01-Foundations/layout.md:拖拽与吸附` |
| 折叠屏 | 内容避开折痕（`WindowInsets.displayCutout` 或 folding feature bounds）；半折叠（桌面模式）内容放上半、控件放下半；不要假设折痕在中间 | `03-Android-Compose/adaptive-layout.md:折叠屏` |
| 可调整窗口 | 布局切换阈值滞回（避免 599/600dp 反复重建）；避免在 `onConfigurationChanged` 做重活；`rememberSaveable` 保住输入；双栏不要两栏各自请求数据 | `03-Android-Compose/adaptive-layout.md:可调整窗口 / 常见错误` |
| 换行布局 | `FlexBox`（Compose 1.13 起 stable，BOM 2026.11.01+ 无需写版本）取代 `FlowRow`/`FlowColumn`；二维用 `Grid`；`wrap(FlexWrap.Wrap)` + `gap(8.dp)` + `Modifier.flex { grow(1f) }` | `03-Android-Compose/adaptive-layout.md:换行布局` |
| 内容最大宽度（实现示例） | 大屏可读文本区 `widthIn(max = 640.dp)`；可读文本区限制宽度，容器和背景可铺满；图片/地图/视频不受限 | `03-Android-Compose/adaptive-layout.md:内容最大宽度` |
| 大屏内容 | 正文 40–60 字符；列表大屏最大 120 字符；超大号组件留大窗口；右侧/左侧控件布局随断点改 | `01-Foundations/layout.md:跨断点的五个问题`；`02-Components/lists.md:自适应` |

---

## 附：知识库明确未覆盖 / 待核验项（审计引用时请标注）

| 项 | 状态 | 来源文件:章节 |
|---|---|---|
| Flexible navigation bar 整条高度 | 官方测量图未标注具体 dp，以 Figma Kit 或 Compose 默认值为准 | `02-Components/navigation-bar.md:Flexible navigation bar` |
| Flexible collapsed navigation rail 宽度 96dp | 视觉判读，未复核 | `02-Components/navigation-rail.md:Flexible` |
| WideNavigationRail / ShortNavigationBar 的手机侧 Compose 类名与签名 | 知识库未覆盖（仅在 XR 与 Compose 1.13 变更日志出现过） | `01-Foundations/xr.md`；`03-Android-Compose/compose-1-13.md` |
| 高度断点的 dp 值 | 官方未给 | `01-Foundations/layout.md:高度断点` |
| 网格列数（4/8/12） | 非当前 M3 规范，官方只定性 | `01-Foundations/layout.md:列数规则` |
| 内容最大宽度官方 dp 上限 | 官方未给；知识库仅 640dp 实现示例 | `03-Android-Compose/adaptive-layout.md:内容最大宽度` |
| Flexible app bar 标题字号 pt、圆角 | 未取得数值 | `02-Components/app-bars.md:规格` |
| Search bar 圆角 | 官方四页未给数值 | `02-Components/search-bar.md:官网缺数字的部分` |
| Tab 图标+文字运行时高度 | 设计值 64dp，Compose 实际 72dp | `02-Components/tabs.md:尺寸（Compose 实现差异）` |
| Snackbar 圆角、左右内边距、最大宽度 | 官方 Specs 只有图无数值 | `02-Components/snackbar.md:Specs 页只有图` |
| Morph 专用时长/曲线、圆角变化范围 | 官方未给；默认 expressive scheme | `01-Foundations/shape-system.md:morph 的时长与曲线归属 / 取值范围` |
| Shared element 官方数值规范 | 知识库未覆盖 | `01-Foundations/motion.md:最重要的一条` |
| Baseline 字阶官网逐档数值表 | 官网未以文本输出，数值为 M3 通行值 + Compose 1.5.0 源码值 | `01-Foundations/typography.md:Baseline 15 挡`；`05-Design-Tokens/typography.json:_note` |
| 弯曲进度条 amplitude/wavelength 官方值 | 官方仅定义，无数值（Compose 1.6dp/15dp） | `02-Components/progress-indicator.md:数值` |
| 官方 21 个默认走 physics 的组件清单 | 未取得（只有数量） | `01-Foundations/motion.md:待核验` |
| 平台转场迁移到 physics 时间表 | 官网只说 eventually | 同上 |
