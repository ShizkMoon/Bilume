# Bilume 前端设计审计

日期：2026-12-23 ｜ 对象：C:/Repos/Bilume 工作树（Android 1.0，Compose material3 1.5.0）｜ 方式：只读审计，未修改任何源码

## 0. 总览

### 0.1 一句话结论

实现的工程底子干净——动态取色、对比度三档、五档宽度外壳、Reduce Motion 管线都已接线；但「高级原生」的感知品质还没有形成：排版主题是空壳、强调色几乎缺席、形状与动效个性没有落地、键盘焦点体系基本缺失，而最重要的视频页仍停留在旧纵向堆叠布局，v3 设计（固定播放器 + 二级标签 + 宽屏舞台）尚未开始迁移。当前状态是「及格的 M3 实现」，距离「优秀的 M3E 实现」差一轮以排版、动效、视频页为主线的系统性收口。

### 0.2 证据基础

| 证据层 | 内容 | 位置 |
|---|---|---|
| 实现盘点（5 条泳道） | 外壳/主题、首页/搜索、视频页/播放器、我的/登录/设置、动态/番剧/私信，全部数值带 路径:行号 | lanes/lane-shell.md 等 5 份 |
| 规范提取（2 条泳道） | Android-MD3-Knowledge 官网核验 11 主题；M3E-Skills 基线 2026-12-18 | lanes/lane-md3spec.md、lane-m3e.md |
| 参考实现（2 条泳道） | Bilby 解剖；biliplus/Orbit/BiliPai/myBV/bilimiao2/M3E-catalog 横评 | lanes/lane-bilby.md、lane-refs.md |
| 真机渲染证据 | 20 张模拟器截图（Compact/800dp/900dp × 深浅色），真实 B 站数据 | shots/*.png、lanes/lane-shots.md |
| 志向参照 | TwilightEcho（Rust+GPUI 桌面播放器）Nova 界面——安静表面、大数字层级、克制的单强调色 | 用户提供的演示截图 |

未验证项在各章标注：动态色实机对比度、TalkBack 朗读、200% 字号、帧率与弹簧曲线实机表现、PiP 行为。

### 0.3 维度评分

评分锚点：5 = 可达到的 MD3E 上限（以 Bilby 与官方 catalog 为参照）；3 = 规范正确但无个性；1 = 缺失或违反规范。

| 维度 | 评分 | 一句话依据 |
|---|---|---|
| 主题与颜色接线 | 3.5 | 动态取色+三档对比度是亮点；对比度扫描漏了主要承载面，固定色无集中管理 |
| 排版 | 1.5 | `BilumeTypography = Typography()` 空壳：无中文校正、无 tnum 基线、emphasized 层级被默认字重压平——全站性影响 |
| 形状与间距 | 2.5 | 4dp 网格大体遵守，但 757 处硬编码绕过 token；规范自身有 16/20dp 冲突未收口；无 35 形状与同心圆角纪律 |
| 导航外壳 | 3.0 | 五档切换正确；槽位不稳定丢状态风险、无共享元素、标签字重偏离、英文系统下导航与正文语言分裂 |
| 动效 | 2.5 | 转场方向正确并已接线；无 shared bounds、无 shape morph 使用、列表无弹簧、降级三套分裂 |
| 触控与手势 | 3.5 | 48dp 基本达标，播放器手势系统完整；个别 TextButton 40dp、搜索框点空白不聚焦 |
| 键盘与焦点 | 1.0 | `bilumeInitialFocus` 全仓 0 调用；焦点描边只接 8 处；Space 被预拦截；BackHandler 手写拦截挡预测返回 |
| 反馈系统（加载/空/错误） | 2.5 | 三件套存在且克制；组件两套并存、骨架无 200ms 门控、工程文案外泄到用户界面 |
| 可访问性 | 2.0 | 语义碎片化：装饰图未置空、计数无描述、加载更多无标签；200% 字号未验证 |
| 视频页架构 | 1.0 | 命中 v3 明确禁止的反模式：播放器随滚动消失、评论推荐同屏、右栏 3:2 无 clamp、无舞台 |
| 视觉引导与轻重 | 2.0 | 各页普遍「干净但平」：强调色缺席、辅助区块压过主内容、宽屏大面积死白 |

### 0.4 与志向参照的差距

对照 TwilightEcho Nova 界面体现的「高级原生」质感，差距集中在四处：

1. **层级靠排版，不靠色块。** Nova 用超大数字与字重落差建立层级；Bilume 的 emphasized 被默认 700 字重压平，标题与元信息轻重倒挂，且没有 tnum 数字基线。
2. **强调色有预算。** Nova 全屏一个强调色，只给关键动作与关键数据；Bilume 的 primary 几乎只出现在链接与按钮上，页面没有视觉锚点，反过来错误/清空等破坏性动作常常成为最重的色块。
3. **媒体是第一公民。** Nova 的封面与播放区占最大视觉权重；Bilume 视频页播放器随滚动消失，宽屏无舞台，封面标题层级弱。
4. **每屏有呼吸。** Nova 边距慷慨、密度受控；Bilume 宽屏死白与紧凑页拥挤并存——视频宽屏下半屏空白，登录/设置控件挤压，间距 token 化只有 216/973。

### 0.5 Top 10 优先问题

| # | 问题 | 严重度 | 证据 |
|---|---|---|---|
| 1 | 视频页信息架构未迁移 v3：播放器随滚动消失、评论推荐同屏堆叠、双栏 3:2 无 clamp、无深色舞台 | P0 | draft/03-video.md §4.1 |
| 2 | `BilumeTypography` 空壳：中文校正、tnum、emphasized 600/500 全部缺席，全站层级扁平 | P0 | draft/01-global.md §1.1 |
| 3 | 键盘/焦点体系缺失：initialFocus 零接入、焦点描边 8 处碎片、Space 预拦截、BackHandler 挡预测返回 | P0 | draft/01-global.md §1.2、draft/03-video.md §4.2 |
| 4 | 番剧/私信门禁映射成必败错误页，工程文案（「接口待校验」「T26 契约冻结」）直接面向用户 | P0 | draft/04-others.md §6 |
| 5 | Reduce Motion 降级三套分裂，环形进度与 LoadingIndicator 未覆盖 | P0 | draft/01-global.md §1.1 |
| 6 | Snackbar 根 host 无 insets/IME 处理，底栏场景贴栏、IME 遮挡 | P0 | draft/01-global.md §1.1 |
| 7 | 动态卡片三层嵌套容器命中反模式，嵌套圆角不同心 | P0 | draft/04-others.md §5.1 |
| 8 | 播放器 chrome 两个「自动」按钮不可区分；控件容器黑透明度实测对比度约 2.85:1 不达标；弹层不暂停自动隐藏 | P0/P1 | draft/03-video.md §4.1/4.2 |
| 9 | 搜索加载更多无语义标签（读屏静默）；建议分组标题误写「历史记录」 | P0/P1 | draft/02-home-search.md §3.1 |
| 10 | 内容槽位随断点换槽且无 movableContent 保护，返回栈/滚动位置有丢态风险 | P0 | draft/01-global.md §1.1 |

### 0.6 改进主线（详见第 9 章路线图）

- **主线 A 排版与 token 收口**（1 周量级）：落地 BilumeTypography 中文校正 + tnum；间距/形状/固定色 token 唯一真源；收口 DESIGN.md 自身 16/20dp、48/56dp 冲突。收益是全站性的，改动面小。
- **主线 B 视频页 v3 迁移**（核心战役）：固定播放器 + Secondary Tabs + 横向 pager + 宽屏深色舞台 + clamp 右栏；顺手解决 chrome 单行化、弹层暂停隐藏、「自动」改名。
- **主线 C 键盘与焦点**：接入 initialFocus、补齐焦点描边、解除 Space 预拦截、BackHandler 改预测返回兼容。
- **主线 D 反馈与文案**：Snackbar insets、骨架 200ms 门控、状态组件合一、门禁页文案与行动改造。
- **主线 E 表现层个性**（最后做）：shared bounds、shape morph 点睛、35 形状 1–2 处高亮、列表弹簧——在 A–D 之上才有意义。

---

## 1. 全局系统：主题 · 排版 · 形状 · 间距 · 导航外壳 · 动效 · 反馈

全局系统最大的差距是设计 token 尚未成为唯一真源，中文排版、间距、焦点与 Reduce Motion 由组件和页面分别补丁，外壳无法给全站稳定基线。

### 1.1 空间与构成对比

路径均为仓库相对路径；行号按 2026-12-23 工作树核对，规范读取自 `DESIGN.md`、`docs/audit-2026-12-23/lanes/lane-md3spec.md`、`docs/audit-2026-12-23/lanes/lane-m3e.md`。

| 部位 | 现状（数值+证据 路径:行号） | 规范目标（DESIGN.md/MD3E 数值+出处） | 优秀参考（Bilby/Orbit 等做法+出处） | 差距 |
|---|---|---|---|---|
| 排版主题 | `BilumeTypography = Typography()` 无任何覆盖（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeTheme.kt:24`）；无中文 600/500 字重、字距归零、`includeFontPadding=false`；`tnum` 靠调用点 `.copy(fontFeatureSettings = "tnum")`，`app/src/main/kotlin/app/bilume/screen/UserSpaceScreen.kt:145` 与 `app/src/main/kotlin/app/bilume/screen/LibraryScreens.kt:199` 漏加；单测只验字号/行高（`core/designsystem/src/test/java/app/bilume/core/designsystem/BilumeContrastTest.kt:71-95`） | 30 槽位（`docs/audit-2026-12-23/lanes/lane-md3spec.md:205`）；中文 emphasized 用 600/500、字距 0、小字行高加 1–2sp、`includeFontPadding=false`（`DESIGN.md:45`）；数字统一 tnum（`DESIGN.md:47`） | Bilby 不动字号，只调行高与字距；emphasized 用 SemiBold 600 / Medium 500；`TextStyle.tabular` 统一 tnum（`docs/audit-2026-12-23/lanes/lane-bilby.md:91-95`） | P0｜全站中文强调和数字排版没有主题级基线，页面依赖逐点覆盖。 |
| 动态取色 | API 31+ 优先（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeTheme.kt:58-66`）；`remember(context, darkTheme, dynamicColor, contrast)` 不含系统调色板键（`:58`）；fallback 为手写 HSL（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeColor.kt:57-139`），种子 `#FB7299`（`:34`），未走 seed→tonal palette | API 31+ 动态取色；关闭或旧设备回退；浅色 `expressiveLightColorScheme()`，深色从 `#FB7299` 种子生成（`DESIGN.md:34`）；动态取色必须有 fallback，品牌色只落 primary/tertiary（`docs/audit-2026-12-23/lanes/lane-md3spec.md:286`） | Bilby 种子 `#4A5C92`、`spec_version="2021"`，动态取色之外另备 10 套色板（`docs/audit-2026-12-23/lanes/lane-bilby.md:106`） | P1｜壁纸或系统调色板变化不会重算 scheme；fallback 与“种子生成”的文字规范不符。 |
| 对比度三档 | 文本目标 4.5/7/10、UI 目标 3/4.5/6（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeColor.kt:142-151`）；`harmonizeContrast` 只扫 `surface`、`surfaceContainerHighest`、`surfaceVariant`（`:173-195`），不扫 `Low/Container/High`；Standard 档失败时连背景 token 一起改（`:173-176`） | 三档标准/中/高必须可用；扫描锁定文字 4.5:1、UI 3:1（`DESIGN.md:37`）；动态色下对比档位需重验（`docs/audit-2026-12-23/lanes/lane-md3spec.md:283-286`） | Bilby 容器底只用 `surfaceContainerLowest..Highest`，避免 `surfaceVariant` 当底（`docs/audit-2026-12-23/lanes/lane-bilby.md:107`）；对比度扫描未见记录 | P0｜卡片、骨架、状态页的实际承载面不在扫描内，改写背景还可能破坏 tonal 阶梯。 |
| 固定色 | 无 `FixedColors` 对象；时长胶囊 `0x99000000`（`core/ui/src/main/java/app/bilume/core/ui/VideoCard.kt:240`）；播放器控件容器 `0x66000000`（`feature/video/src/main/kotlin/app/bilume/feature/video/PlayerPane.kt:130-132`）；播放器区域约 30 处 `Color.White/Black` 内联（`docs/audit-2026-12-23/lanes/lane-shell.md:445`） | 固定色集中为 `FixedColors`：视频 scrim `#8C000000`、播放器与时间白色、时长胶囊 `#99000000`、二维码白底黑码（`DESIGN.md:39`） | Bilby 集中导出 `ScrimOnMedia 0x8C000000`、`PlayerControlScrim 0x73000000`、`OnMedia #FFFFFF` 等（`docs/audit-2026-12-23/lanes/lane-bilby.md:110`） | P1｜固定色散落且无校验，亮画面上的可读性依赖各调用方。 |
| 容器色阶 | 卡片默认 `surfaceContainerLow`（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeCard.kt:39`），骨架 `surfaceContainerHigh`（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt:49`），空态/错误态分别用 `surfaceContainerHigh` 与 `errorContainer`（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeStateMessage.kt:104-105,139-140`）；`Low/Container/High` 的对比与深色梯度未验证（`docs/audit-2026-12-23/lanes/lane-shell.md:51,469`） | 层次用 `surfaceContainerLowest/Low/Container/High/Highest`（`DESIGN.md:37`）；正文区 `surface`、导航区 `surfaceContainer`；重叠容器用不同角色（`docs/audit-2026-12-23/lanes/lane-md3spec.md:271-273`） | Bilby 只用五档 SurfaceContainer，并在纯黑模式重排四档明度（`docs/audit-2026-12-23/lanes/lane-bilby.md:107-108`） | P1｜各组件自行选档，缺统一映射表；卡片、骨架、状态页的深浅层级没有扫描证据。 |
| 形状 | `BilumeShapes = Shapes()`（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeTheme.kt:30`）；卡片与视频卡用 `largeIncreased` 20dp（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeCard.kt:40`、`core/ui/src/main/java/app/bilume/core/ui/VideoCard.kt:108,154`），封面 `medium` 12dp；规范 §2 写卡片默认 20dp、§3/§5 又写视频卡 `large` 16dp（`DESIGN.md:53,83,172`）；消息气泡手写 20/16/4dp（`feature/messages/src/main/kotlin/app/bilume/feature/messages/MessageThreadScreen.kt:475-489`）；胶囊徽标用 `extraLarge` 28dp（`core/ui/src/main/java/app/bilume/core/ui/SemanticBadge.kt:32`） | Compose 1.5.0 八档 4/8/12/16/20/28/32/48dp（`docs/audit-2026-12-23/lanes/lane-md3spec.md:314,317`）；只用主题 shapes 与少量 MaterialShapes（`DESIGN.md:52`） | Bilby 以统一 `VideoCover` 封装裁切圆角，列表 10dp、宽屏 14dp（`docs/audit-2026-12-23/lanes/lane-bilby.md:15`） | P1｜规范自身对视频卡形状冲突；气泡手写绕过主题；Full 语义靠 28dp 近似。 |
| 间距 token | 757 处 dp 字面量；`BilumeSpacing` 与 `horizontalPadding` 共 216 处引用、20 个文件（`docs/audit-2026-12-23/lanes/lane-shell.md:131,397-413`）；热点为 video 232、profile 85、dynamic 83；页边距常量存在两套来源（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt:104-107` 与 `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeWidthClass.kt:35-36`） | DESIGN 以 4dp 为基线，卡片 12–16、列表 12、组间 24、分栏 ≥24（`DESIGN.md:59`）；MD3 以 8dp 为基线，4dp 是 `space50` 嵌套单位（`docs/audit-2026-12-23/lanes/lane-md3spec.md:47-49`） | Bilby 用 Hair 4/Tight 8/Cozy 12/Comfortable 16/Loose 24/Spacious 32 六档语义间距，不写裸 dp（`docs/audit-2026-12-23/lanes/lane-bilby.md:14`） | P1｜值大多落在 4dp 网格，却绕过 token 层；两套边距常量会漂移。 |
| 页面边距与内容宽 | `app/src/main/kotlin/app/bilume/screen/LibraryScreens.kt:103,193,215,287`、`app/src/main/kotlin/app/bilume/screen/UserSpaceScreen.kt:110` 所有宽度一律 16dp；列表直接 `weight(1f).fillMaxWidth()`（`app/src/main/kotlin/app/bilume/screen/LibraryScreens.kt:101-102`、`app/src/main/kotlin/app/bilume/screen/UserSpaceScreen.kt:108-109`）；`BilumePage` 定义后无调用（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeSurface.kt:55-68`） | Compact 16dp、Medium 及以上 24dp（`DESIGN.md:59`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:41`）；feed 1280dp、阅读内容 720dp 居中（`DESIGN.md:61`）；MD3 无官方固定上限，工程示例 640dp（`docs/audit-2026-12-23/lanes/lane-md3spec.md:563-565`） | Bilby 长文 1040dp、媒体 720dp、网格单行 480dp；宽屏列表不重复限宽（`docs/audit-2026-12-23/lanes/lane-bilby.md:16,22`） | P1｜Medium 起少 8dp 边距；XL 下内容整行拉伸，阅读宽与 feed 宽没有上限。 |
| 导航外壳 | 五档 600/840/1200/1600；Compact 用 `ShortNavigationBar`，Medium 单窗格用 `NavigationRail`、双窗格用 `NavigationBar`，Expanded 起恒为展开 `WideNavigationRail`（`app/src/main/kotlin/app/bilume/shell/AppScaffold.kt:56-69,237-257`）；chrome 仅在 `backStack.size == 1 && !hasPendingShortLink` 显示（`:75-78`）；导航标签全用 `labelMediumEmphasized`（`:190,211,230,252`）；5 个目的地 | Compact 用 `ShortNavigationBar`、Medium 单窗格折叠 Rail、双窗格底部 `NavigationBar`、Expanded 起展开 Rail；二级页或短链隐藏 chrome（`DESIGN.md:82`）；NavigationBar 适用 3–5 项、Rail 3–7 项（`docs/audit-2026-12-23/lanes/lane-md3spec.md:88-89,117`）；ShortNavigationBar 标签默认 `labelMedium`（`docs/audit-2026-12-23/lanes/lane-m3e.md:81`） | Bilby <600dp 用 3 格 `ShortNavigationBar`，≥600dp 用 80dp 精简 Rail；选中实心图标、未选中线性图标（`docs/audit-2026-12-23/lanes/lane-bilby.md:124-125`） | P1｜Medium 双窗格底栏分支在当前导航栈不可达；`ShortBar` 外包 `Row` 覆盖组件排布；导航标签字重偏离默认。 |
| 内容槽位稳定性 | `content()` 位于 `Row > Box`（`app/src/main/kotlin/app/bilume/shell/AppScaffold.kt:147-154`）；Rail 在 `Box` 前插入（`:129-146`），Compact 切 Medium 时 Box 从 Row 第 0 槽变第 1 槽，Column 子项也增减（`:128-173`）；全仓无 `movableContentOf`/`key` 保持内容身份（`docs/audit-2026-12-23/lanes/lane-shell.md:202`） | 断点变化只换外壳，不重建 `NavDisplay`/返回栈；状态留 ViewModel 与 SavedState（`DESIGN.md:82,93`）；`NavHost` 在 `when` 外只创建一次（`docs/audit-2026-12-23/lanes/lane-md3spec.md:540`） | Bilby 两档布局树同形，只改修饰符与列数，不重挂子树（`docs/audit-2026-12-23/lanes/lane-bilby.md:22`） | P0｜结构槽位改变且无保持手段；实际是否丢栈未验证，但已无结构保证。 |
| 转场与按压 | `NavDisplay` push 用 1/4 屏宽 `sharedAxisX` + fast effects fade（`app/src/main/kotlin/app/bilume/navigation/BilumeNavDisplay.kt:297,352-363`）；根切换用 `fadeIn` + `fadeOut`（`:342-343`）；预测返回只按 `swipeEdge` 选方向（`:303-334`）；无 shared element；`sharedAxisX` 在 `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeMotion.kt:181-211`、`app/src/main/kotlin/app/bilume/navigation/BilumeNavDisplay.kt:352-363`、`feature/home/src/main/kotlin/app/bilume/feature/home/HomeScreen.kt:293-313` 三份重复；`BilumeMotion.fadeThrough`（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeMotion.kt:148-172`）无外部调用；按压默认 0.985 与视频动作栏 0.96 双值（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeMotion.kt:220`、`DESIGN.md:84`） | 底部主导航 fade through；列表→视频详情 shared axis X + 封面/标题 shared bounds；返回反向且预测返回可中断（`DESIGN.md:148-150`）；共享元素由 `SharedTransitionLayout` + `sharedElement` 承担（`docs/audit-2026-12-23/lanes/lane-md3spec.md:389`） | Bilby 压栈转场滑 1/5 屏宽、400ms，根切换先出 150ms 再进 250ms，预测返回 400ms；共享元素尚未落地（`docs/audit-2026-12-23/lanes/lane-bilby.md:140-142,149`） | P1｜没有 shared bounds；转场 helper 三份；预测返回不跟随手势进度；按压默认值不统一。 |
| Reduce Motion | 主题用 `LocalReduceMotion` 覆盖并监听 `ANIMATOR_DURATION_SCALE == 0f`（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeMotion.kt:41-99`）；Nav 降为 150ms fade，骨架静态，按压缩放 1f；但 wavy 降级在 Home/Profile/Library 各写一份、track 色不同，`CircularWavyProgressIndicator` 多处无分支，`LoadingIndicator` 行为未验证（`docs/audit-2026-12-23/lanes/lane-shell.md:246,462`） | 系统移除动画后位移、缩放、形状变形、stagger 全去，改 150ms fade 或 snap；弹簧降为 `snap()`；不依赖动画完成业务（`DESIGN.md:165`）；官方允许 subtle fade，禁装饰 morph（`docs/audit-2026-12-23/lanes/lane-md3spec.md:384`）；M3E 手机端 spatial 退化、effects 可留（`docs/audit-2026-12-23/lanes/lane-m3e.md:186`） | Bilby 在主题根注入 `LocalReducedMotion`，转场退化为 fade，缩放/波浪/循环统一关闭；骨架循环只在真实活跃态开启（`docs/audit-2026-12-23/lanes/lane-bilby.md:146-147`） | P0｜降级入口分散，环形进度与 LoadingIndicator 未覆盖；同一行为出现三套实现。 |
| 焦点与键盘 | `bilumeFocusBorder` 为 2dp `primary` 内缩描边，接入 8 处：Button 3、IconButton 2、Card、会话 1（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFocus.kt:36-60`；`docs/audit-2026-12-23/lanes/lane-shell.md:257`）；ToggleButton（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeToggle.kt:50-58`）与导航项未接入；`bilumeInitialFocus` 0 调用（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFocus.kt:72-88`；`docs/audit-2026-12-23/lanes/lane-shell.md:272`）；无键盘导航仪器测试 | WCAG 可见焦点、键盘完整可达（`DESIGN.md:196`）；app bar 初始焦点落 leading 按钮，导航落第一项（`docs/audit-2026-12-23/lanes/lane-md3spec.md:526`）；焦点不能只靠默认 indication | Orbit 统一 `visionFocusBorder` 2dp `primary`，键盘模式等一帧后请求焦点；键盘最小高度 48dp，弹层关闭按来源回收焦点（`docs/audit-2026-12-23/lanes/lane-refs.md:34,37`） | P0｜进入页面无首焦点保证；ToggleButton 与导航项缺可见环；无实测。 |
| Snackbar | 根 host 放内容 Box 底部居中，无 Insets、IME 或水平边距（`app/src/main/kotlin/app/bilume/BilumeApp.kt:191-194`）；`showSnackbar(message)` 无 action/duration（`:133-137`）；`BilumeSnackbarHost` 只传默认 shape/color（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt:82-94`）；Home 局部另有 12dp 垂直 padding（`feature/home/src/main/kotlin/app/bilume/feature/home/HomeScreen.kt:327-331`）；`重试`/`返回` 硬编码（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeStateMessage.kt:85`、`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeTopAppBar.kt:39`） | 所有页面 edge-to-edge，处理 status/navigation/IME insets（`DESIGN.md:62`）；Snackbar 用于瞬时失败或可撤销操作（`DESIGN.md:181`） | Bilby 不暴露散落 Snackbar，底部面板统一 `SheetFooterSlot` 处理导航条与 IME padding（`docs/audit-2026-12-23/lanes/lane-bilby.md:32`）；Snackbar undo 未见记录 | P0｜底栏场景会贴栏，IME 弹出时可能被挡；同时缺撤销接口且文案未走资源。 |
| 骨架与进度 | `BilumeSkeleton` 900ms alpha 1→0.6，Reduce Motion 下静态（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt:46-73`）；`VideoDetailSkeleton` 仍用 16:9/40dp 头像（`core/ui/src/main/java/app/bilume/core/ui/Skeleton.kt:225`），与 v3 44dp 头像和双栏不符（`DESIGN.md:84`）；共享层无 skeleton→内容 Crossfade（`docs/audit-2026-12-23/lanes/lane-shell.md:345`）；wavy 三条分支 track 色不同（`:246`） | 骨架保持布局稳定，数据回来用 Crossfade，不做半透明叠帧（`DESIGN.md:162,164`）；wavy 进度 Reduce Motion 下退静态平直（`DESIGN.md:164`）；延迟 200ms 防闪（`DESIGN.md:164`） | Bilby 骨架循环只在活跃态且用统一组件；进度条波浪在暂停/减弱动效时振幅归 0 并撤出帧循环（`docs/audit-2026-12-23/lanes/lane-bilby.md:80,147`） | P1｜视频骨架即将与 v3 布局错位；共享层无替换动画；进度条降级不一致。 |
| 空/错/重试 | `BilumeStateMessage` 与 `StatusPage` 两套状态模型并存；Offline 映射为 Error + `WifiOff`（`core/ui/src/main/java/app/bilume/core/ui/StatusPage.kt:96-101`）；`core/ui/src/main/java/app/bilume/core/ui/StatusPage.kt:57-58` 硬编码网络文案，`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeStateMessage.kt:85` 硬编码“重试”；`UiMessage` 跨模块映射未由二者直接消费（`docs/audit-2026-12-23/lanes/lane-shell.md:318-321,344`） | 统一用 `BilumeStateMessage`；空/错/离线 = 40dp 图标 + 标题 + 可行动文案 + 重试/行动按钮（`DESIGN.md:180`）；错误用 liveRegion（`DESIGN.md:197`） | Bilby 静态 `StateBackdropIcon` 区分空与错，不放“去逛逛”，加载 200ms 内不闪指示器（`docs/audit-2026-12-23/lanes/lane-bilby.md:128`） | P1｜重试、离线与文案存在两套行为，调用方混用时反馈会漂移；错误/空态没有单入口。 |

### 1.2 人机交互逻辑对比

| 交互点 | 现状行为（证据） | 直觉/规范预期 | 优秀参考 | 差距 |
|---|---|---|---|---|
| 二级页/双窗格 chrome | chrome 显示条件只有 `backStack.size == 1 && !hasPendingShortLink`（`app/src/main/kotlin/app/bilume/shell/AppScaffold.kt:75-78`）；视频 `TwoPane` 是二级路由，入栈即隐藏整个 chrome，Medium 双窗格底部 `NavigationBar` 永远不渲染（`docs/audit-2026-12-23/lanes/lane-shell.md:201`） | DESIGN 要求 Medium 短高双窗格显示底部 `NavigationBar`，其余二级页隐藏 chrome（`DESIGN.md:82`） | Bilby 在 600–839dp 的双栏媒体页仍保留 80dp Rail（`docs/audit-2026-12-23/lanes/lane-bilby.md:159`） | P1｜DESIGN 期望的双窗格导航没有实际呈现路径；参考实现选择了 Rail，与 DESIGN 的底栏路线也不一致。 |
| 根目的地切换 | `switchRoot` 用 `replaceAll` 换根（`app/src/main/kotlin/app/bilume/navigation/BilumeBackStack.kt:86-88,113-116`），`NavDisplay` 以 `previousEntries.isEmpty()` 识别并执行 `fadeIn` + `fadeOut`（`app/src/main/kotlin/app/bilume/navigation/BilumeNavDisplay.kt:296,342-343`） | 底部主导航切换为 fade through，无方向滑动；先出后进，不半透明叠帧（`DESIGN.md:148,166`） | Bilby 根切换先快速淡出 150ms，再延迟 150ms 进入 250ms（`docs/audit-2026-12-23/lanes/lane-bilby.md:141`） | P1｜当前两个 fade 由同一 Transition 同时驱动，是否先出后进未验证；没有根切换测试。 |
| 预测返回 | 给 `predictivePopTransitionSpec` 传方向参数，靠手写 `SwipeEdge` 0/1/2 决定从起始/末尾进入（`app/src/main/kotlin/app/bilume/navigation/BilumeNavDisplay.kt:303-316,331-334`）；未按手势位移进度驱动画面 | 预测返回跟手、可取消，返回过程反向 shared bounds（`DESIGN.md:150`）；共享元素可中断 | Bilby 预测返回用 1/5 屏宽滑出 + 400ms `StandardDecelerate`，且明确不能用 `snap()`（`docs/audit-2026-12-23/lanes/lane-bilby.md:142`） | P1｜动画进度由时间驱动，与手指进度脱节；魔数依赖库内部整型契约。 |
| 当前导航项重复点击 | 五个 item 的 `onClick` 统一走 `switchRoot`（`app/src/main/kotlin/app/bilume/BilumeApp.kt:159-162`）；代码中没有当前项回顶分支 | 重复点击当前项应滚回顶部；导航项不横滑切目的地（`docs/audit-2026-12-23/lanes/lane-md3spec.md:103`） | — | P2｜未验证：缺回顶实现证据与行为测试。 |
| 键盘首焦点 | `bilumeInitialFocus` 只在 `InputMode.Keyboard` 时下一帧请求焦点（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFocus.kt:72-88`），全仓 0 调用（`docs/audit-2026-12-23/lanes/lane-shell.md:272`） | 进入页面把焦点放到 app bar leading 或第一个导航项；键盘可逐项 Tab（`docs/audit-2026-12-23/lanes/lane-md3spec.md:526`；`DESIGN.md:196`） | Orbit 在键盘输入模式等 `withFrameNanos` 后请求焦点，并按弹层来源回收焦点（`docs/audit-2026-12-23/lanes/lane-refs.md:34,37`） | P0｜键盘进入页面后首焦点位置不可预测，焦点起点依赖组合顺序。 |
| 焦点可见 | 2dp primary 描边只覆盖 Button/IconButton/Card/会话（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFocus.kt:36-60`）；`BilumeChoiceToggleGroup` 的 ToggleButton（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeToggle.kt:50-58`）与导航项没有该描边 | 所有可交互元素都有可见焦点环；一屏只有一个 focused 对象（`docs/audit-2026-12-23/lanes/lane-md3spec.md:512,518`） | Orbit 统一 `visionFocusBorder`，键盘/触摸用同一焦点策略（`docs/audit-2026-12-23/lanes/lane-refs.md:34`） | P0｜设置分段、登录方式、选集与导航项在键盘下依赖 M3 默认 indication，焦点可见性不完整。 |
| 触控目标与防误触 | `BilumeSpacing.TouchTarget = 48dp` 已定义（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt:119`）但无约束引用；组件依赖默认最小尺寸，未见全局 lint 或测试（`docs/audit-2026-12-23/lanes/lane-shell.md:160`） | 触控目标至少 48×48dp，相邻目标间隔 ≥8dp；200% 字号不能压缩热区（`DESIGN.md:60`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:58,512`） | Bilby 明确 48dp 最小热区，视觉尺寸可小但热区补足（`docs/audit-2026-12-23/lanes/lane-bilby.md:185`） | P1｜没有全局约束证明，18dp 图标按钮标签条等依赖默认值；需实测所有可点区域。 |
| Snackbar 遮挡 | 根 Snackbar 只 `align(BottomCenter)`（`app/src/main/kotlin/app/bilume/BilumeApp.kt:193`），在底栏场景内容区底部无额外 padding；IME 弹出时无 `imePadding()`；Home 局部另加 12dp（`feature/home/src/main/kotlin/app/bilume/feature/home/HomeScreen.kt:327-331`） | Snackbar 应在导航栏/IME 之上，保持水平安全边距；不压住关键操作（`DESIGN.md:62,181`） | Bilby 底部面板 footer 统一处理导航条与 IME padding（`docs/audit-2026-12-23/lanes/lane-bilby.md:32`） | P0｜底栏上沿和键盘都可能遮住 Snackbar，位置在不同页面也不一致。 |
| Snackbar 撤销 | `showMessage` 只接收 `String`，`BilumeSnackbarHost` 不暴露 `actionLabel`、`withDismissAction`、duration（`app/src/main/kotlin/app/bilume/BilumeApp.kt:133-137`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt:82-94`） | 瞬时失败或可撤销操作提供 action/undo；持续错误用 inline banner（`DESIGN.md:181`） | — | P1｜删除、收藏等可撤销操作只能整条提示，不能撤销。 |
| 错误重试 | `StatusPage` 与 `BilumeStateMessage` 都提供空/错态；前者把离线折进 Error（`core/ui/src/main/java/app/bilume/core/ui/StatusPage.kt:96-101`），重试文案硬编码；后者也有自己的默认重试按钮（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeStateMessage.kt:85`） | 状态组件统一；重试/行动按钮明确可点；错误态读屏宣布（`DESIGN.md:180,197`） | Bilby 单一空/错状态背景，不让空态承担导流（`docs/audit-2026-12-23/lanes/lane-bilby.md:128`） | P1｜同一错误在不同页面可能出现不同文案、重试按钮和离线语义。 |
| 加载到内容 | 共享层只有 `BilumeSkeleton` 和 `VideoDetailSkeleton`，无 skeleton→内容替换组件（`docs/audit-2026-12-23/lanes/lane-shell.md:345`）；视频详情骨架仍是旧纵向布局 | 数据返回后用 Crossfade 覆盖骨架，不做半透明叠帧；骨架保持布局稳定（`DESIGN.md:162,164`） | Bilby 一个统一骨架入口，循环只在真实活跃态开启（`docs/audit-2026-12-23/lanes/lane-bilby.md:147`） | P1｜加载完成是否 Crossfade 由各 feature 自定，视频页迁移时会先出现一次布局跳动。 |
| Reduce Motion | 系统动画缩放为 0 时 Nav fade、骨架静态、按压 1f 已做；wavy 进度只在 Home/Profile/Library 三处各自降级，CircularWavy 多处无分支，LoadingIndicator 未验证（`docs/audit-2026-12-23/lanes/lane-shell.md:246,462`） | Reduce Motion 下位移、缩放、形状变形、循环与波浪都关闭，保留约 150ms fade 或 snap（`DESIGN.md:164-165`；`docs/audit-2026-12-23/lanes/lane-m3e.md:186`） | Bilby 主题根统一注入 `LocalReducedMotion`，转场、波浪、循环在同一门控下退化（`docs/audit-2026-12-23/lanes/lane-bilby.md:146-147`） | P0｜用户打开系统移除动画后，评论、弹幕、播放器仍会出现未降级的环形波浪或加载形态。 |

### 1.3 视觉引导与轻重

全局外壳把强调字阶当作默认字重：顶栏用 `titleLargeEmphasized`，导航标签统一 `labelMediumEmphasized`，按钮用 `labelLargeEmphasized`（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeTopAppBar.kt:48`、`app/src/main/kotlin/app/bilume/shell/AppScaffold.kt:190,211,230,252`、`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeButton.kt:61`）。视频卡标题、UP 名和播放量也密集使用 emphasized（`core/ui/src/main/java/app/bilume/core/ui/VideoCard.kt:132,183,205,213`），字号阶梯仍在，但粗字重把视觉权重摊到每个标签上，封面和主标题不再自然先被看到。`Typography()` 缺中文校正时，这一偏差会随系统回退字体放大。

颜色与空间没有把重心收回内容：播放器 30 处固定白/黑内联，卡片与骨架的容器对比度未扫描（`feature/video/src/main/kotlin/app/bilume/feature/video/PlayerPane.kt:130-132`、`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt:49`）。页边距在中等宽度仍是 16dp，757 处裸 dp 让大屏留白无法形成内容峰，视线更多落在控件和分隔带上（`app/src/main/kotlin/app/bilume/screen/LibraryScreens.kt:103`、`docs/audit-2026-12-23/lanes/lane-shell.md:397-413`）。

### 1.4 改进建议

| 优先级 | 改进项 | 依据（规范/参考出处） | 验收方式 |
|---|---|---|---|
| P0 | 用显式 30 槽位替换 `Typography()`，落实中文 600/500、字距归零、小字行高补偿与 `includeFontPadding=false`；提供全局 `tnum` 入口 | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeTheme.kt:24`；`DESIGN.md:45,47`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:205`；`docs/audit-2026-12-23/lanes/lane-bilby.md:91-95` | 单测断言 15 个 emphasized 的字重/字距/行高与 `includeFontPadding`；UI 截图验中文标题；校验关注/粉丝、视频数、时间、时长全部带 tnum |
| P0 | 对比度扫描覆盖 `surfaceContainerLowest/Low/Container/High/Highest`、Snackbar 与固定 scrim；Standard 档不改背景 token | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeColor.kt:142-195`；`DESIGN.md:37,196`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:283-286`；`docs/audit-2026-12-23/lanes/lane-bilby.md:107` | `BilumeContrastTest` 遍历五档容器 × onSurface/onSurfaceVariant/outline/error 与三档对比度；Compose UI 测试渲染后抽测；固定色亮度对比快照 |
| P0 | 在 `AppScaffold` 保持内容槽位身份，保证 599→600、839→840dp 切换不重建 `NavDisplay` | `app/src/main/kotlin/app/bilume/shell/AppScaffold.kt:128-173`；`DESIGN.md:82,93`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:540`；`docs/audit-2026-12-23/lanes/lane-bilby.md:22` | 写窗口宽度切换测试；断言 back stack 条数、当前路由、滚动位置、焦点节点不变；观察 `NavDisplay` 无重组日志 |
| P0 | 接入 `bilumeInitialFocus` 到所有根页与二级页；ToggleButton 与导航项补 `bilumeFocusBorder` | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFocus.kt:72-88`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeToggle.kt:50-58`；`DESIGN.md:196,202`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:526`；`docs/audit-2026-12-23/lanes/lane-refs.md:34` | 键盘 Tab 可走完每个页面；首焦点落 app bar leading 或首个导航项；ToggleButton/导航项在键盘模式有 2dp primary 环；TalkBack 焦点顺序测试 |
| P0 | Reduce Motion 收口到根级开关；`CircularWavyProgressIndicator`、`LoadingIndicator` 与所有 feature 进度接入同一降级 | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeMotion.kt:41-99`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt:33`；`DESIGN.md:164-165`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:384`；`docs/audit-2026-12-23/lanes/lane-bilby.md:146-147` | 系统动画缩放 0 时遍历 Home/Library/Profile/评论/弹幕/播放器，确认无缩放、morph、波浪、循环，仅 fade/snap；UI 测试覆盖 |
| P0 | 根 Snackbar 补 `navigationBarsPadding`/`imePadding` 与水平安全边距，底栏场景抬到栏上方 | `app/src/main/kotlin/app/bilume/BilumeApp.kt:191-194`；`DESIGN.md:62`；`docs/audit-2026-12-23/lanes/lane-bilby.md:32` | 截图验证底栏、chrome 隐藏、IME 三种场景；Snackbar 距底栏与键盘至少 12dp，左右至少 16dp；旋转与 200% 字号不遮挡 |
| P1 | 动态色缓存键加入系统调色板/配置版本；fallback 按 DESIGN 改为 seed→tonal palette 或明确记录偏离 | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeTheme.kt:58-66`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeColor.kt:57-139`；`DESIGN.md:34`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:286`；`docs/audit-2026-12-23/lanes/lane-bilby.md:106` | 模拟壁纸/系统调色板变化后下一帧刷新 scheme；fallback 快照与种子生成一致；用测试锁定配置变化触发 recompute |
| P1 | 建立 `FixedColors` 对象，收拢播放器白/黑、scrim、时长胶囊与二维码色值，禁止 feature 内联裸色 | `core/ui/src/main/java/app/bilume/core/ui/VideoCard.kt:240`；`feature/video/src/main/kotlin/app/bilume/feature/video/PlayerPane.kt:130-132`；`DESIGN.md:39`；`docs/audit-2026-12-23/lanes/lane-bilby.md:110` | grep feature 无 `Color(0x...)`、无播放器裸白/黑；固定色对比测试覆盖亮/暗画面；主题切换不改变值 |
| P1 | 页面边距按宽度档切换 16/24dp；feed 加 1280dp 居上限，阅读内容加 720dp 上限；清理死代码 `BilumePage` 或接管 insets | `app/src/main/kotlin/app/bilume/screen/LibraryScreens.kt:103,193,215,287`；`app/src/main/kotlin/app/bilume/screen/UserSpaceScreen.kt:110`；`DESIGN.md:59,61`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:41`；`docs/audit-2026-12-23/lanes/lane-bilby.md:16,22` | 600/840/1200 窗口截图与测量：页边距 24dp、feed 不超 1280、阅读不超 720；`BilumePage` 有调用或删除；宽屏列表不拉伸 |
| P1 | 迁移 757 处裸 dp：先清零 video/profile/dynamic/settings 热点中的 4/8/12/16/24dp；合并两套页边距常量 | `docs/audit-2026-12-23/lanes/lane-shell.md:131,397-413,444`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt:104-107`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeWidthClass.kt:35-36`；`DESIGN.md:59,236`；`docs/audit-2026-12-23/lanes/lane-bilby.md:14`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:47-49` | grep 四热点模块无 4/8/12/16/24 裸 dp；`BilumeSpacing` 引用随迁移上升；CI lint 禁止新增同值字面量 |
| P1 | 导航壳先处理不可达的 Medium+TwoPane 分支，再修 `ShortBar` 额外 Row/weight 与导航标签字重 | `app/src/main/kotlin/app/bilume/shell/AppScaffold.kt:62-63,75-78,182-195,243-253`；`DESIGN.md:82`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:540`；`docs/audit-2026-12-23/lanes/lane-m3e.md:34,81`；`docs/audit-2026-12-23/lanes/lane-bilby.md:125` | 做 宽度档×路由×paneMode 矩阵测试；每个 chrome 分支可达且有截图；ShortBar 5 项每项 ≥48dp 且无多余 Row；Rail 档位与 DESIGN 矩阵一致；标签用 labelMedium |
| P1 | 列表→视频详情接 shared bounds，统一一份转场 helper，预测返回接手势进度并移除 swipeEdge 魔数；处理 0.985/0.96 双按压值 | `app/src/main/kotlin/app/bilume/navigation/BilumeNavDisplay.kt:289-363`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeMotion.kt:220`；`DESIGN.md:84,148-150`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:389`；`docs/audit-2026-12-23/lanes/lane-bilby.md:140-142,149` | 列表进入详情时封面与标题连续变形，返回反向；全仓只保留一个 `sharedAxisX` 定义；预测返回中途取消不跳帧；按压值只有一套 token |
| P1 | Snackbar 支持 action/undo 与 duration；删除硬编码“重试/返回”，统一走字符串资源 | `app/src/main/kotlin/app/bilume/BilumeApp.kt:133-137`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt:82-94`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeStateMessage.kt:85`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeTopAppBar.kt:39`；`DESIGN.md:181`；`docs/audit-2026-12-23/lanes/lane-bilby.md:32` | 删除/收藏后 Snackbar 出现“撤销”，点击回滚；中英文资源切换无硬编码；长按/读屏可触发 action；duration 可配 |
| P1 | 合并 `StatusPage` 与 `BilumeStateMessage`，统一 `UiMessage` 映射；离线、空、错各自文案与重试行为；错误状态 liveRegion | `core/ui/src/main/java/app/bilume/core/ui/StatusPage.kt:57-58,96-101`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeStateMessage.kt:85,133`；`core/ui/src/main/java/app/bilume/core/ui/UiMessage.kt:49-120`；`DESIGN.md:180,197`；`docs/audit-2026-12-23/lanes/lane-bilby.md:128` | 全仓只有一个状态组件入口；Offline 不落普通 Error 图标；错误/重试文案来自资源；TalkBack 能宣布错误；空/错/离线截图各一张 |
| P1 | 先统一视频卡形状规范（16 还是 20dp），再收口消息气泡 20/16/4dp 到 shapes token；徽标胶囊改用 Full/CircleShape | `DESIGN.md:53,83,172`；`core/ui/src/main/java/app/bilume/core/ui/VideoCard.kt:108,154`；`feature/messages/src/main/kotlin/app/bilume/feature/messages/MessageThreadScreen.kt:475-489`；`core/ui/src/main/java/app/bilume/core/ui/SemanticBadge.kt:32`；`docs/audit-2026-12-23/lanes/lane-md3spec.md:326`；`docs/audit-2026-12-23/lanes/lane-bilby.md:15` | DESIGN 只保留一个视频卡形状值；grep 无手写 `RoundedCornerShape` 气泡；徽标圆角等于高度一半；截图回归 |
| P2 | 随 v3 迁移重写 `VideoDetailSkeleton` 为双栏、16:9 舞台与 44dp 头像，并补共享 skeleton→内容 Crossfade | `core/ui/src/main/java/app/bilume/core/ui/Skeleton.kt:191-256`；`DESIGN.md:84,162,164`；`docs/audit-2026-12-23/lanes/lane-shell.md:342,345`；`docs/audit-2026-12-23/lanes/lane-bilby.md:147` | 视频页迁移验收时，加载完成无布局跳动；骨架与真实布局逐块对齐；内容淡入覆盖骨架；截图与帧时间记录 |

未验证：未在真机或模拟器测量渲染、200% 字体缩放、TalkBack、键盘焦点、动态色与实际高对比度，也未确认断点切换是否真的重建 `NavDisplay`；以上结论以 `docs/audit-2026-12-23/lanes/lane-shell.md` 的静态代码与现有单测源码为界。

规范与计数冲突按原样保留：`DESIGN.md:53` 写卡片默认 `largeIncreased` 20dp，`DESIGN.md:83` 与 `DESIGN.md:172` 写视频卡 `shapes.large` 16dp；`DESIGN.md:73-78` 给高度断点 480/900dp，`docs/audit-2026-12-23/lanes/lane-md3spec.md:34` 记 MD3 官方未给高度断点 dp 值；`DESIGN.md:59` 以 4dp 为基线，`docs/audit-2026-12-23/lanes/lane-md3spec.md:47` 以 8dp 为基线并把 4dp 作为 `space50` 嵌套单位；`docs/audit-2026-12-23/lanes/lane-shell.md` §2 对 `tnum` 调用点同时记 13 处与 18 处，计数口径未统一；`docs/audit-2026-12-23/lanes/lane-m3e.md:34` 将 `NavigationBar` 列为退役组件，`DESIGN.md:82` 仍指定 Medium 双窗格使用底部 `NavigationBar`。

---

## 2. 首页

首页的骨架布局与 DESIGN 对齐，最大差距集中在规范冲突尚未收口、CJK 排版校正未落地，以及同一错误在整页、行内条与 Snackbar 三套反馈间重复出现。

证据边界：以下为 2026-12-23 源码静态读取，未上机截图。动态色实际对比度、TalkBack 朗读顺序、200% 字号下的布局、下拉刷新默认指示器的 200ms 门控、预测返回动画均未验证；文中「推导」数值由源码常量换算。

### 2.1 空间与构成对比

| 部位 | 现状（数值+证据 路径:行号） | 规范目标（DESIGN.md/MD3E 数值+出处） | 优秀参考（Bilby/Orbit 等做法+出处） | 差距 |
|---|---|---|---|---|
| 页宽与内容上限 | feed 最大宽 1280dp 居中；水平页边距 Compact 16dp、其余 24dp；纵向 12dp（`feature/home/src/main/kotlin/app/bilume/feature/home/HomeScreen.kt:631-637`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeWidthClass.kt:35-37`） | 页面边距 16/24 两档，feed 1280dp 居中（`DESIGN.md:57,62`）；MD3 边距同为 16/24，内容最大宽无固定 dp（`lane-md3spec.md` §1.2-1.3） | 16dp 屏边距，内容上限按类型分 1040/720/480dp（`lane-bilby.md` §1） | 达标。Bilume 用单一 1280dp feed 上限，Bilby 按内容类型分档。 |
| 顶栏高度与动作 | `TopAppBar` 最小 64dp；头像 `BilumeIconButton(tonal)` 48dp，contentDescription“我的”；actions 12dp 占位（`HomeScreen.kt:344-383`） | MD3 Small app bar 高 64dp、leading 目标 48dp、图标 24dp（`lane-md3spec.md` §3）；DESIGN 要求 64dp 紧凑顶栏（`DESIGN.md:88`） | — | 达标。 |
| 顶栏滚动层级 | 普通态与 scrolled 态容器均为 `surface`，滚动无色变（`HomeScreen.kt:353-356`） | 滚动后容器从 `surface` 切到 `surfaceContainer`（`lane-md3spec.md` §3） | — | P2。滚动全程无层级变化，内容与顶栏缺少分界。 |
| 搜索胶囊高度 | `HomeSearchPillHeight = 56.dp`（`HomeScreen.kt:109`） | DESIGN 首页顶栏条写 48dp（`DESIGN.md:88`）、搜索条写 56dp（`DESIGN.md:177`）；PRD HOME-09 写 48dp（`docs/PRD.md:81`）；MD3 search bar 高 56dp（`lane-md3spec.md` §9.2） | — | P1。文档自身 48/56 冲突；实现取 56dp，与 MD3 一致，与 `DESIGN.md:88`、PRD 冲突。 |
| 搜索胶囊构成与语义 | `CircleShape`、`surfaceContainerHigh`、`onSurfaceVariant`，水平内边距 24dp，图标 24dp、图文间距 12dp，`bodyLarge`，最大宽 720dp，按压缩放 0.985；容器 `contentDescription="搜索视频、UP 主"` 与可见文本同串；未接 `bilumeFocusBorder`（`HomeScreen.kt:109-113,391-426`） | DESIGN 圆胶囊、`surfaceContainerHigh`、未聚焦 24dp 内边距、最大宽 720dp、0.985（`DESIGN.md:177`）；MD3 容器 56dp、hint `onSurfaceVariant`（`lane-md3spec.md` §9.2）；相邻可见文字时图标语义置空（`lane-md3spec.md` §10） | Bilby 相邻可见文字的图标 `contentDescription = null`（`lane-bilby.md` §10） | P1。容器语义与可见文字重复，TalkBack 读序未验证；键盘焦点无统一描边。宽屏左对齐（`HomeScreen.kt:368-378`）未确认，记 P2。 |
| 标签行 | `PrimaryTabRow` 2 项，最小高 48dp；选中 `titleSmallEmphasized`+`primary`，未选 `titleSmall`+`onSurfaceVariant`；切换用 `AnimatedContent` 横向 width/4 加 fade（`HomeScreen.kt:431-463,289-308`） | Primary tab 纯文字高 48dp、3dp 指示条、选中 `primary`（`lane-md3spec.md` §4）；M3E 固定 tab 2–5 项、不销毁内容状态（`lane-m3e.md` §2.9）；DESIGN 保留推荐/热门 `PrimaryTabRow`（`DESIGN.md:88`） | — | 达标。`SaveableStateProvider` 保留各 Tab 状态（`HomeScreen.kt:309-310`）。 |
| Feed 列数阶梯 | Compact 1、Medium 2、Expanded 3、Large 4、XL 5，`GridCells.Fixed`（`HomeScreen.kt:132-139,631-632`） | DESIGN 同阶梯，要求不用 `GridCells.Adaptive`（`DESIGN.md:83`）；MD3 未给网格列数（`lane-md3spec.md` §1.2） | Bilby 按最小格宽 164dp 反算列数（`lane-bilby.md` §1） | 达标于 DESIGN；P2。固定档位不约束单元格最大宽，600dp 两列时单卡约 270dp（推导）。 |
| Feed 间距 | 横向 16/24dp、纵向 12dp；横纵排列均为 `spacedBy(12dp)`（`HomeScreen.kt:637-639`） | 列表项间距 12dp（`DESIGN.md:57`）；MD3 `space150 = 12dp`（`lane-md3spec.md` §1.2） | Bilby Cozy 12dp（`lane-bilby.md` §1） | 达标。 |
| 视频卡容器形状 | Grid/List 均用 `shapes.largeIncreased` 20dp；骨架同值（`core/ui/src/main/java/app/bilume/core/ui/VideoCard.kt:108,154`；`core/ui/src/main/java/app/bilume/core/ui/Skeleton.kt:45,67`） | 首页 feed 视频卡要求 `shapes.large` 16dp（`DESIGN.md:83`；`docs/PRD.md:78`）；DESIGN 卡片默认又写 `largeIncreased` 20dp（`DESIGN.md:53`） | Bilby 封面圆角列表 10dp、宽屏网格 14dp（`lane-bilby.md` §1） | P1。规范两处冲突，实现取 20dp，16/20 待定。 |
| 视频卡组合与文字 | 透明 `BilumeCard`、内边距 0；16:10 封面 `shapes.medium` 12dp；时长角标 `0x99000000`+白字 `labelSmallEmphasized` tnum，内缩 6dp；Grid 标题 `titleSmallEmphasized`，List 封面 136dp、标题 `titleMediumEmphasized`；UP `labelMediumEmphasized`，播放量 `bodySmallEmphasized` tnum（`VideoCard.kt:105-229,157-216,287-291`） | DESIGN：List 标题 `titleMediumEmphasized`，UP `labelMedium`，播放量 `bodySmall` tabular，封面 16:10/12dp，角标内缩 6dp（`DESIGN.md:83`）；Grid 标题未规定 | Bilby 16:10 封面、ListCoverWidth 128dp、元信息分隔用两空格而非“·”（`lane-bilby.md` §1） | P1。UP 与播放量用了 emphasized 变体，超出 DESIGN；Grid 标题 14sp/700 与 List 16sp/700 两种口径。List 封面 136 与 Bilby 128 的差异由 DESIGN 定了 136。 |
| CJK 排版校正 | `val BilumeTypography: Typography = Typography()`，无字重、字距、`includeFontPadding` 覆盖（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeTheme.kt:24`） | DESIGN 要求 display/headline/title/label emphasized 600、body emphasized 500、中文 `letterSpacing=0`、小字号行高 +1–2sp、`includeFontPadding=false`（`DESIGN.md:44-46`）；MD3 emphasized 规则为 400→500、500/700→700（`lane-md3spec.md` §5.2） | Bilby 同值 600/500，`letterSpacing=0`（label 保留），行高 +2sp，`includeFontPadding=false`（`lane-bilby.md` §5） | P1。默认 M3 的 title/label emphasized 落到 700，超过 DESIGN 的 600，全站标题与元信息字重偏重。 |
| 继续观看卡 | 区块标题 `titleMediumEmphasized`；卡宽 Compact 300dp、非 Compact 340dp，上限为屏宽减水平页边距；`surfaceContainerLow`+`largeIncreased`，内边距 16dp；封面 128dp、16:10；标题 `titleMediumEmphasized`、minLines=2；UP `labelMedium`；进度外层容器 10dp，`LinearWavyProgressIndicator` `primary`/`surfaceContainerHighest`，Reduce Motion 退回 4dp `LinearProgressIndicator`（`HomeScreen.kt:114,698-833`） | DESIGN 要求 4dp 进度条，不显示“已看 XX%”（`DESIGN.md:83`）；M3E wavy 线性 token：轨道与激活厚度 4dp、`WaveHeight` 10dp、振幅 3dp、轨道色 `secondaryContainer`（`lane-m3e.md` §2.7） | — | P1。10dp 容器与 DESIGN 的 4dp 冲突，但与 M3E `WaveHeight` 10dp 对齐；轨道色用 `surfaceContainerHighest`，偏离 M3E 的 `secondaryContainer`。 |
| 骨架屏 | `SkeletonGrid` 用 `Column`（非 Lazy），Compact 6 行、其余 3 行；卡透明、封面 `medium`；标题条高 0.7×lineHeight，meta 条 0.75×；卡形状 `largeIncreased`；脉动 900ms、alpha 1.0→0.6，Reduce Motion 静态（`HomeScreen.kt:555-569`；`Skeleton.kt:37-143,158-183`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt:46-73`） | DESIGN 要求 tonal skeleton 900ms 克制脉动、Reduce Motion 静态（`DESIGN.md:164`） | Bilby 加载指示器 200ms 内不闪（`lane-bilby.md` §7） | P2。形状继承 20dp 冲突；加载态不可滚动，无法下拉刷新；200ms 门控未实现。 |
| 错误呈现与重试 | 无数据整页 `StatusPage`；有数据用行内 `RefreshErrorBanner`（`surfaceContainerLow`+`error` 文本+`TextButton`）；每次 refreshError 同时发长时 Snackbar+“重试”（`HomeScreen.kt:185-198,512-527,653-666,836-870`） | Snackbar 用于瞬时失败或可撤销操作，持续错误用页内 inline banner（`DESIGN.md:181`）；空/错/离线需图标+标题+行动文案+按钮（`DESIGN.md:180`）；错误用 liveRegion（`DESIGN.md:197`） | Bilby 空/错态只陈述事实、不放导流按钮（`lane-bilby.md` §7） | P1。同一错误同时出现 Snackbar 与 banner/整页两种；行内重试用裸 `TextButton`，与搜索页的 `BilumeButton` 分裂。 |
| 空态 | `Empty(title="还没有内容", description="下拉刷新或稍后再试")`，`onRetry = null`（`HomeScreen.kt:529-536`） | 空/错/离线为 40dp 图标+标题+一句可行动文案+重试/行动按钮，`actionLabel` 可选（`DESIGN.md:180`） | Bilby 空/错态不放“去逛逛”等导流（`lane-bilby.md` §7） | P1。无可点按钮，只能下拉刷新；与 Bilby 的无导流原则不一致，需确认保留文案式空态还是补按钮。 |
| 列表尾与分页 | 加载更多最小高 56dp，语义“正在加载更多”；失败“加载更多失败”+`TextButton("重试")`；到底“没有更多了”`labelMedium`、48dp（`HomeScreen.kt:872-921`） | 进度条提供可读值（`DESIGN.md:197`） | — | P1。重试按钮未走 `BilumeButton`，无形状 morph 与统一焦点描边；其余达标。 |
| 刷新与预取 | `PullToRefreshBox` 默认指示器；最后可见索引触发 `onVisibleItemChanged`；PRD 要求的最后 8 项预取距离由 pager 决定，未验证（`HomeScreen.kt:494-498,617-628`；`docs/PRD.md:75-76`） | 下拉刷新用 `PullToRefreshBox`+M3E `LoadingIndicator`，200ms 内不闪现（`DESIGN.md:157`） | Bilby 加载 200ms 内不闪指示器（`lane-bilby.md` §7） | P1/未验证。默认指示器是否满足 200ms 门控无证据；骨架态不可下拉。 |
| 尺寸 token 化 | HomeScreen.kt 有 27 个 dp 字面量（`lane-shell.md` §11） | 4dp 基线，间距走 token（`DESIGN.md:57`；`BilumeFeedback.kt:102-122`） | Bilby 六档命名尺寸，不写裸 dp（`lane-bilby.md` §1） | P2。尺寸散落，调整基线需逐处改。 |

### 2.2 人机交互逻辑对比

| 交互点 | 现状行为（证据） | 直觉/规范预期 | 优秀参考 | 差距 |
|---|---|---|---|---|
| 入口点击 | 头像 → 个人页；搜索胶囊 → `SearchRoute`（`app/src/main/kotlin/app/bilume/navigation/RootScreen.kt:40-45`） | 一级入口单次点击到达，符合 DESIGN 根页顶栏（`DESIGN.md:88`） | Bilby 把搜索列为顶层目的地（`lane-bilby.md` §7） | 达标。Bilume 搜索为二级路由，返回回首页。 |
| 搜索胶囊焦点 | `Surface(onClick)` 加按压缩放，未接 `bilumeFocusBorder`；`bilumeInitialFocus` 全仓 0 调用（`HomeScreen.kt:391-401`；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFocus.kt:72-88`） | 所有可交互元素有可见焦点；键盘进入页面有确定首焦点（`DESIGN.md:196`；`lane-md3spec.md` §10） | Orbit 仅在键盘模式请求首焦点，焦点用 2dp primary 边框（`lane-refs.md` §2） | P1。默认 indication 是否可见未验证，搜索胶囊无统一描边。 |
| 键盘首焦点 | 首页无显式 `bilumeInitialFocus`；卡片/按钮有 2dp primary 焦点描边，Tab 依赖 M3 默认（`HomeScreen.kt` 全文无相关调用；`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeCard.kt:61-65`） | 首焦点落在顶栏 leading 或首个可交互项（`lane-md3spec.md` §3、§10） | Orbit 键盘模式用 `withFrameNanos` 后请求焦点（`lane-refs.md` §2） | P1。键盘用户进入首页的落点未定义。 |
| 标签切换 | 首次进入懒加载；已加载 Tab 保留列表，`SaveableStateProvider` 保留状态（`HomeScreen.kt:310-320`） | 切换分区不销毁内容状态（`lane-m3e.md` §2.9） | — | 达标。 |
| 下拉刷新 | 下拉刷新当前 Tab；成功回第一页，失败保留旧列表并显示 inline banner（`HomeScreen.kt:494-498`；`feature/home/src/main/kotlin/app/bilume/feature/home/HomeViewModel.kt:91-96,157-177`） | 刷新不阻塞滚动，失败保留旧内容（`DESIGN.md:157`） | Bilby 200ms 内不闪指示器（`lane-bilby.md` §7） | 达标。错误重复提示见下一行。 |
| 刷新失败反馈 | 无数据走整页错误，有数据走 banner；每次 refreshError 另发长时 Snackbar+重试（`HomeScreen.kt:185-198,512-527,653-666`） | Snackbar 只用于瞬时失败或可撤销操作，持续错误走页内 banner（`DESIGN.md:181`） | — | P1。同一次失败同时占两处，用户需判断以哪条为准。 |
| 重试入口 | 整页、banner、Snackbar action、加载更多四处均可重试，按钮组件分别为 `StatusPage` 默认、`TextButton`、Snackbar action、`TextButton`（`HomeScreen.kt:185-198,512-527,836-870,893-906`） | 错误状态统一提供重试按钮（`DESIGN.md:180`） | — | P1。同一动作的按钮形态和焦点样式不统一。 |
| 空态动作 | 只有“下拉刷新或稍后再试”文案，无按钮（`HomeScreen.kt:529-536`） | 提供可行动文案与重试/行动按钮（`DESIGN.md:180`） | Bilby 空/错态不放导流（`lane-bilby.md` §7） | P1。无可点动作，依赖手势。 |
| 继续观看进度可读性 | 只画进度条，无“已看 XX%”文本；进度值语义未验证（`HomeScreen.kt:739-803`） | 进度条提供可读值（`DESIGN.md:197`） | — | P1/未验证。TalkBack 是否读出进度值无证据。 |
| 列表到详情的连续性 | `NavDisplay` 只有 shared axis X，无封面/标题 shared bounds（`lane-shell.md` §6-1；`DESIGN.md:149-150`） | 列表→视频详情做 shared bounds，返回反向（`DESIGN.md:149-150`） | — | P1。点击视频卡时封面与标题没有位置延续。 |
| 返回行为 | 首页无 `BackHandler`，由 Navigation3 处理；预测返回动画未验证（`HomeScreen.kt` 全文无 BackHandler） | 预测返回可中断，逐级退出（`DESIGN.md:150`） | — | 未验证。 |
| 视频卡点击语义 | 整卡可点，时长角标无 contentDescription；是否合并语义由卡片决定，TalkBack 结果未验证（`VideoCard.kt:103-110,229-236`） | 整卡合并语义并给出可读时长（`DESIGN.md:197`） | Bilby 相邻可见文字图标语义置空（`lane-bilby.md` §10） | 未验证。 |

### 2.3 视觉引导与轻重

内容态的第一落点是 feed 封面。16:10 大图加右下角时长胶囊构成最强色块与最大面积，符合选视频的任务；加载态由 `surfaceContainerHigh` 骨架条承接，顶栏搜索胶囊 56dp 是首屏唯一的大容器，内容出现后退为第二层级。

字重层级被默认 Typography 压平。标题 `titleSmallEmphasized`、UP `labelMediumEmphasized`、播放量 `bodySmallEmphasized` 全部走 M3 默认 emphasized，title/label 落到 700，而 DESIGN 目标为标题 600、元信息 `labelMedium` 500（`DESIGN.md:44-46`；`VideoCard.kt:132,205,213`）。Grid 标题 14sp/700 与 UP 12sp/700 只差 2sp，字重相同；播放量虽落到默认 500，也比 DESIGN 的 `bodySmall` 基线 400 重一档。

继续观看区块比主 feed 更重。它的卡片带 `surfaceContainerLow` 底、20dp 圆角、16dp 内边距与 128dp 封面，主 feed 视频卡是透明容器（`HomeScreen.kt:741-775`；`DESIGN.md:83`）；区块标题与卡片标题又同为 `titleMediumEmphasized`。辅助区块先于主内容形成矩形色块，视线在首屏先停在继续观看。

错误出现时同时有两处红色信号。行内 banner 用 `error` 文本的浅容器，底部 Snackbar 又重复同一错误与“重试”；两者同屏时，用户需要分辨哪条是持续状态（`HomeScreen.kt:185-198,653-666`）。首页 banner 用 `surfaceContainerLow` 底，搜索页行内错误用 `errorContainer` 底，同一类错误在两页的重量不同。

空态与骨架的视觉语言克制。Empty 用 80dp `Sunny` 图标容器加 40dp 图标，居中排版（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeStateMessage.kt:87,175-190`）；骨架用 900ms 1.0→0.6 脉动，未加额外装饰。问题不在装饰，而在空态缺少可点的行动按钮与骨架不可滚动。

### 2.4 改进建议

| 优先级 | 改进项 | 依据（规范/参考出处） | 验收方式 |
|---|---|---|---|
| P1 | 在 `BilumeTypography` 落地中文校正：display/headline/title/label emphasized 600、body emphasized 500、`letterSpacing=0`、小字号行高 +1–2sp、`includeFontPadding=false` | `DESIGN.md:44-46`；`lane-md3spec.md` §5.2；Bilby 同值实现（`lane-bilby.md` §5） | 单测断言 emphasized 字重、letterSpacing 与行高；200% 字号截图检查首页卡片标题/元信息及搜索用户行不截断。 |
| P1 | 收口搜索胶囊高度：在 DESIGN 首页条、搜索条与 PRD HOME-09 中统一为同一值；若取 56dp，改 `DESIGN.md:88` 与 `docs/PRD.md:81` | `DESIGN.md:88,177`；`docs/PRD.md:81`；MD3 search bar 56dp（`lane-md3spec.md` §9.2） | 设计文档、PRD、单测断言、412dp 预览四处值一致；并在预览标出测量线。 |
| P1 | 收口视频卡形状：统一 DESIGN 卡片默认与 feed 条目的 16/20dp 规则，再决定是否改 `VideoCard` 与 `Skeleton` | `DESIGN.md:53,83`；`docs/PRD.md:78`；实现 `VideoCard.kt:108,154`、`Skeleton.kt:45,67` | 代码、预览与规范只保留一个 token；截图量取卡片外角 16 或 20dp。 |
| P1 | 对齐继续观看进度条：要么把 DESIGN 的 4dp 改为与 M3E wavy 一致的 10dp 容器/4dp 轨道，要么改回 4dp 直线；轨道色对齐 `secondaryContainer` | `DESIGN.md:83`；`lane-m3e.md` §2.7；实现 `HomeScreen.kt:114,805-833` | 真机截图量取波浪外包高度与轨道厚度；切换 Reduce Motion 后为 4dp 直线；深浅主题各一张。 |
| P1 | 合并错误通道：有数据时只保留 inline banner，无数据只保留整页错误；去掉重复 Snackbar，或仅保留 Snackbar 并去掉 banner；重试统一用 `BilumeButton(Secondary)` | `DESIGN.md:180-181`；实现 `HomeScreen.kt:185-198,512-527,653-666,836-870` | 注入刷新失败：有数据时同屏只出现一种错误表面；按钮语义节点为 `FilledTonalButton`；键盘聚焦显示 2dp 描边。 |
| P1 | 首页空态补可行动按钮（如“重新加载”），`onRetry` 接到刷新入口；若确定采用纯文案空态，在 DESIGN 里写明例外 | `DESIGN.md:180`；实现 `HomeScreen.kt:529-536`；Bilby 无导流原则（`lane-bilby.md` §7） | Empty 状态下找到 ≥48dp 可点按钮并触发刷新；截图确认按钮与描述间距清晰。 |
| P1 | 加载态可下拉刷新，并给刷新指示器加 200ms 门控；Loading 骨架改为可滚动容器或让 `PullToRefreshBox` 覆盖骨架态 | `DESIGN.md:157,164`；实现 `HomeScreen.kt:555-569`；Bilby 200ms（`lane-bilby.md` §7） | Loading 态执行下拉触发刷新；假时钟推进 100ms 不显示指示器、200ms 后显示。 |
| P1 | 搜索胶囊去掉与可见文字重复的容器 `contentDescription`，让文本承担标签；补 `bilumeFocusBorder`，并验证 `Surface(onClick)` 的焦点态 | `lane-md3spec.md` §9.2、§10；`DESIGN.md:197`；`HomeScreen.kt:391-426`；Bilby 图标语义（`lane-bilby.md` §10） | TalkBack 聚焦胶囊只朗读一次“搜索视频、UP 主”；键盘 Tab 到胶囊出现 2dp `primary` 描边。 |
| P1 | 元信息降回非 emphasized：视频卡 UP 用 `labelMedium`、播放量用 `bodySmall`，Grid 标题样式与 List 一并确认 | `DESIGN.md:45,83`；实现 `VideoCard.kt:132,205,213` | 单测或截图对比视频卡标题与 UP 的字重；TalkBack 与视觉均能区分标题/元信息。 |
| P1 | 首页视频卡接入列表→详情 shared bounds（封面与标题），返回反向；壳层提供入口 | `DESIGN.md:149-150`；`lane-shell.md` §6-1；实现 `lane-shell.md` 无 `SharedTransition` | 在 600dp 窗口点击视频卡：封面矩形平滑变到详情封面，返回反向；Reduce Motion 下只保留 150ms fade。 |
| P2 | 顶栏滚动后容器色改 `surfaceContainer` | `lane-md3spec.md` §3；实现 `HomeScreen.kt:353-356` | 滚动 1px 前后截图采样顶栏底色，颜色角色不同。 |
| P2 | 继续观看标题改为 maxLines=2、去掉 minLines=2 强制两行；确认是否降低卡容器层级以让主 feed 先被看到 | `DESIGN.md:83`（无 minLines 要求）；实现 `HomeScreen.kt:779-780,741-748` | 短标题卡片高度收至单行；截图对比继续观看与 feed 首卡的视觉重量。 |
| P2 | 确认宽屏搜索胶囊左对齐还是居中；若居中，在顶栏 title 槽内加 `wrapContentWidth(Center)` | `DESIGN.md:177`；实现 `HomeScreen.kt:368-378`；`lane-home-search.md` §1.8-13 | 1600×900 截图胶囊水平居中，或设计确认保留左对齐并写进规范。 |
| P2 | 把 HomeScreen 的 27 个 dp 字面量收敛到 `BilumeSpacing`/局部常量 | `DESIGN.md:57`；`lane-shell.md` §11；Bilby 命名尺寸（`lane-bilby.md` §1） | 静态检查 HomeScreen 裸 dp 数量下降；修改 `ListItemGap` 后间距一处生效。 |

## 3. 搜索

搜索页的骨架与 DESIGN 搜索条基本一致，最大差距在状态与语义的粗糙处：建议分组标题写成“历史记录”、列表间距与首页分裂、加载更多没有可读标签，以及返回与 IME 两套行为。

证据边界：以下为 2026-12-23 源码静态读取，未上机截图。动态色对比度、TalkBack 朗读、200% 字号、硬件键盘输入、预测返回手势均未验证。任务简报把结果列表写作 8dp 间距，lane 实测结果网格为 12dp（`SearchScreen.kt:721-727`），8dp 位于搜索历史与建议列表（`SearchScreen.kt:398-399,494-495`）；下文按实测记录。

### 3.1 空间与构成对比

| 部位 | 现状（数值+证据 路径:行号） | 规范目标（DESIGN.md/MD3E 数值+出处） | 优秀参考（Bilby/Orbit 等做法+出处） | 差距 |
|---|---|---|---|---|
| 页面框架与宽度 | `Scaffold(contentWindowInsets = safeDrawing)`；`Column` 消费 insets 并 `imePadding()`；搜索栏水平 16/24dp、纵向 8dp；搜索行最大宽 720dp；结果区最大宽 1280/720dp（`feature/search/src/main/java/app/bilume/feature/search/SearchScreen.kt:200-227,96-98`） | DESIGN 页面边距 16/24、feed 1280、阅读 720（`DESIGN.md:57,62`）；MD3 search 宽 360–720dp，布局用 safeDrawing/IME（`lane-md3spec.md` §1.4、§9.2） | Bilby 阅读 1040、媒体 720、视频行 480dp（`lane-bilby.md` §1） | 达标。 |
| 搜索栏布局 | 返回 `BilumeIconButton` 48dp + 4dp + `Surface` 高 56dp、`CircleShape`、`surfaceContainerHigh`；图标 24dp；未聚焦水平 24dp、聚焦 12dp；清除按钮 48dp（`SearchScreen.kt:275-367`） | DESIGN 搜索框 56dp、Circle、`surfaceContainerHigh`、聚焦 12dp/未聚焦 24dp、最大宽 720dp（`DESIGN.md:177`）；MD3 search bar 56dp、内边距 24/12（`lane-md3spec.md` §9.2） | — | 达标。 |
| 输入框与占位语义 | `BasicTextField` `bodyLarge` `onSurface`、单行、`ImeAction.Search`；占位“搜索”`bodyLarge` `onSurfaceVariant`；输入框 `contentDescription="搜索"`（`SearchScreen.kt:323-357`） | DESIGN 搜索语义自绘 `BasicTextField`（`DESIGN.md:177`）；MD3 hint 即无障碍标签，输入框角色 Text field（`lane-md3spec.md` §9.2、§10） | — | P1。占位、contentDescription、可编辑文本三处“搜索”，TalkBack 可能重复朗读（未验证）。 |
| 输入框触达区 | `Surface` 无 `onClick`；仅 `BasicTextField` 自身可获焦，未聚焦 24dp 内边距与搜索图标不响应点击（`SearchScreen.kt:301-322`） | MD3 search bar 整个容器是交互面，点图标或内边距应聚焦（`lane-md3spec.md` §9.2） | — | P1。触屏点搜索框空白处无反应，需点进文字区域。 |
| 自动聚焦与输入模式 | 首次组合 `requestFocus()`+`keyboard.show()`，只做一次，不区分触屏/键鼠（`SearchScreen.kt:131-137`） | PRD SRCH-01 触屏进入弹 IME；`bilumeInitialFocus` 仅在 `InputMode.Keyboard` 请求焦点（`core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFocus.kt:72-88`） | Orbit 键盘模式才请求焦点（`lane-refs.md` §2） | P1。硬件键盘场景是否弹 IME 无判断，与全局焦点策略不一致。 |
| 历史空态 | `StatusPage(Empty("暂无搜索历史", "搜索视频或用户后，记录会显示在这里", icon=History))`，无按钮（`SearchScreen.kt:377-388`） | 空态为 40dp 图标+标题+可行动文案+行动按钮（`DESIGN.md:180`） | Bilby 空/错态不放导流（`lane-bilby.md` §7） | P2。页面已自动聚焦输入框，补按钮的必要性低于首页空态。 |
| 历史标题行 | 最小高 48dp；“搜索历史”`titleMediumEmphasized` `onSurfaceVariant`、weight(1f)；右侧“清空”`BilumeButton(Secondary)`；标题未设 maxLines（`SearchScreen.kt:403-417`） | DESIGN 历史行用 `BilumeCard`+`titleMediumEmphasized`，未规定标题行（`DESIGN.md:177`）；200% 字号需重排（`lane-md3spec.md` §10） | — | P2。大字号/窄屏下标题可能被 48dp 的“清空”按钮挤压，需真机验证；破坏性动作与标题同排，视觉偏重。 |
| 历史列表 | 每项 `BilumeCard`、`largeIncreased`、`surfaceContainerLow`、内边距 start16/end4/top4/bottom4、最小高 48dp；History 图标 24dp；文本 `titleMediumEmphasized`；尾部删除 48dp，语义“删除历史记录：$query”；`LazyColumn` 垂直 padding 8dp、项间距 8dp（`SearchScreen.kt:390-474`） | 列表项间距 12dp（`DESIGN.md:57`）；MD3 间距基线 8dp、`space150=12dp`（`lane-md3spec.md` §1.2） | Bilby Cozy 12dp（`lane-bilby.md` §1） | P1。8dp 间距与 DESIGN 12dp 冲突，且比首页 feed 的 12dp 更密。 |
| 搜索建议 | 直达卡 `secondaryContainer`、`largeIncreased`、内边距 16/12dp、最小高 48dp、`titleMediumEmphasized`；分组标题文案“历史记录”`onSurfaceVariant`；建议行复用 History 图标与 `HighlightedText` `titleMediumEmphasized`；间距 8dp；仅本地历史过滤、最多 8 条、300ms 去抖（`SearchScreen.kt:479-576`；`feature/search/src/main/java/app/bilume/feature/search/SearchViewModel.kt:69-89`） | DESIGN 历史/建议行用 `BilumeCard`+`titleMediumEmphasized`（`DESIGN.md:177`）；MD3 输入即搜去抖 250–400ms（`lane-md3spec.md` §9.2） | — | P1。分组标题“历史记录”与建议内容不符，又复用 History 图标，建议与历史视觉同形；去抖值达标。 |
| 结果 Tab | `PrimaryTabRow` 综合/视频/用户 3 项，最小高 48dp；选中 `titleSmallEmphasized`、未选 `titleSmall`；选中/未选颜色写在 `Text` 上（`primary`/`onSurfaceVariant`）；Tab 行最大宽 1280/720dp（`SearchScreen.kt:597-638`） | DESIGN 结果 Tab 用 emphasized 样式（`DESIGN.md:177`）；MD3 Primary tab 高 48dp、选中 `primary`、未选 `onSurfaceVariant`（`lane-md3spec.md` §4）；M3E 固定 tab 不换行（`lane-m3e.md` §2.9） | — | P2。绕开 Tab API 在 Text 上写色，当前视觉与默认一致。 |
| 结果网格列数与间距 | Compact 1、Medium 2、Expanded/Large/XL 3；User Tab 强制 1 列；All/Video 最大宽 1280dp、User 720dp；水平 16/24dp、纵向 12dp、横纵间距 12dp（`SearchScreen.kt:590-596,721-727`） | DESIGN 未规定搜索结果列数；首页对应 1/2/3/4/5（`DESIGN.md:83`）；MD3 未给列数（`lane-md3spec.md` §1.2） | Bilby 以 164dp 最小格宽反算列数（`lane-bilby.md` §1） | P1。1280dp 下 3 列时单卡约 403dp（推导），大屏稀疏，与首页 4/5 列不一致。结果网格间距实测 12dp，达标。 |
| 用户行 | `BilumeCard` 最小高 72dp、`largeIncreased`、`surfaceContainerLow`、内边距 16/12dp；头像 48dp；昵称 `titleMediumEmphasized`；签名 `labelMediumEmphasized` 2 行；meta `labelMediumEmphasized` tnum，格式“{粉丝}粉丝 · {投稿}投稿”（`SearchScreen.kt:790-856`） | DESIGN 用户行用 `BilumeCard`+`titleMediumEmphasized`（`DESIGN.md:177`）；元信息 `labelMedium`（`DESIGN.md:45`） | Bilby 元信息分隔采用两空格，禁用“·”（`lane-bilby.md` §1） | P1。签名与 meta 用了 emphasized；meta 的“·”夹杂在数字之间。 |
| 状态页与错误条 | 初始加载 `StatusPage(Loading)`；初始错误 `StatusPage(error, onRetry)`；空结果 `StatusPage(Empty)` 无按钮；行内错误 `BilumeCard(errorContainer)` 内边距 16/12dp + `BilumeButton(Secondary)`（`SearchScreen.kt:648-665,912-943`） | 空/错状态含行动按钮（`DESIGN.md:180`）；持续错误用 inline banner（`DESIGN.md:181`）；错误用 liveRegion（`DESIGN.md:197`） | Bilby 空/错态不放导流（`lane-bilby.md` §7） | P1。空结果无行动按钮；错误条用 `errorContainer`，首页同类错误条用 `surfaceContainerLow`+`error` 文本，两页不同。 |
| 清空历史对话框 | `AlertDialog`、`extraLarge` 28dp、`surfaceContainerHigh`；标题“清空搜索历史”`headlineSmallEmphasized`；正文 `bodyMedium`；确认 `BilumeButton(Destructive)` 文案“清空”；取消 `TextButton`（`SearchScreen.kt:978-1040`） | DESIGN 对话框用 `extraLarge`（`DESIGN.md:53`）；MD3 弹层初始焦点进弹层，关闭回触发元素（`lane-md3spec.md` §10） | — | 达标（焦点回收未验证）。 |
| 结果列表尾 | 加载更多 `BilumeLoading()`、最小高 56dp，**无 contentDescription**；失败“加载更多失败”+`BilumeButton(Secondary)`；到底“没有更多了”`labelMedium` 48dp（`SearchScreen.kt:860-907`） | 进度条提供可读值（`DESIGN.md:197`）；进度提示需要标签（`lane-md3spec.md` §10） | 首页同类加载有“正在加载更多”（`HomeScreen.kt:885-887`） | P0。读屏用户听不到正在加载更多；首页已有同类标签，搜索漏接。 |
| 尺寸 token 化 | SearchScreen.kt 有 37 个 dp 字面量，feature/search 共 45 个，进入全仓文件 Top 5（`lane-shell.md` §11） | 4dp 基线，间距走 token（`DESIGN.md:57`；`BilumeFeedback.kt:102-122`） | Bilby 命名尺寸，不写裸 dp（`lane-bilby.md` §1） | P2。尺寸散落，页面间距与首页同步困难。 |

### 3.2 人机交互逻辑对比

| 交互点 | 现状行为（证据） | 直觉/规范预期 | 优秀参考 | 差距 |
|---|---|---|---|---|
| 进入页面 | 自动 `requestFocus` 并弹 IME，不判断输入模式（`SearchScreen.kt:131-137`） | 触屏进入即弹 IME（PRD SRCH-01）；硬件键盘/大屏不强制弹（`BilumeFocus.kt:72-88`） | Orbit 键盘模式才请求首焦点（`lane-refs.md` §2） | P1。硬件键盘场景无证据。 |
| 系统返回与箭头 | 系统返回：IME 可见先 `clearFocus`+`hide`，再按才 `onBack`；顶栏箭头始终直接 `onBack`（`SearchScreen.kt:140-155,295-299`） | 两种返回路径对“先收键盘还是离开”给一致反馈；预测返回可中断（`DESIGN.md:150`） | Orbit 返回键优先收控件，再退出页面（`lane-refs.md` §2） | P1。键盘可见时点箭头直接离开；自定义 `BackHandler` 是否阻断 Navigation3 预测返回动画未验证。 |
| 点搜索框空白/图标 | 不聚焦；只有文字输入区可点（`SearchScreen.kt:301-322`） | 整条 search bar 可点聚焦（`lane-md3spec.md` §9.2） | — | P1。未聚焦时要点到文字行才弹键盘。 |
| 输入即搜 | 取消旧去抖，清空建议；query 为空且有提交结果时清结果；非空 300ms 后本地历史过滤，最多 8 条（`SearchScreen.kt:324-325`；`SearchViewModel.kt:69-89`） | 输入即搜去抖 250–400ms（`lane-md3spec.md` §9.2） | — | 达标。建议仅来自本地历史，未发网络请求。 |
| IME 搜索 | `ImeAction.Search` → 提交、清焦点、隐藏键盘；结果回到顶部（`SearchScreen.kt:153-158,341-342`） | 执行搜索后结果替换建议并保持输入可见（`lane-md3spec.md` §9.2） | — | 达标。 |
| 清除输入 | 点清除 → 清 query、重新聚焦、显示键盘；清 submitted/results/pager（`SearchScreen.kt:160-164,358-365`） | 一键回到输入态（`lane-md3spec.md` §9.2） | — | 达标。 |
| 点历史/建议 | 设置 query 并立即提交；写入历史、重置到综合 Tab、刷新结果（`SearchViewModel.kt:108-115,171-206`） | 点建议即执行，点历史即重搜（`lane-md3spec.md` §9.2） | — | 达标。建议行复用 History 图标，视觉上像历史。 |
| 删除单条/清空历史 | 单条删除直接删，无确认；清空先生成 `AlertDialog`，确认才删（`SearchViewModel.kt:117-134`；`SearchScreen.kt:978-1039`） | 破坏性批量操作二次确认（`DESIGN.md:181` 可撤销语义） | — | 达标。 |
| 切换结果 Tab | 重置 results 与分页，rebind pager 并刷新，滚动到 0；选中态跟随（`SearchViewModel.kt:136-154`；`SearchScreen.kt:621-623,701-703`） | 切换 Tab 展示对应结果列表并回到顶部，重新绑定该 Tab pager | — | 达标。 |
| 初始错误与重试 | 整页 `StatusPage` 有重试；行内错误与加载更多失败均有重试（`SearchScreen.kt:653-658,886-891,933-938`） | 错误可重试（`DESIGN.md:180`） | — | 达标。 |
| 空结果 | “没有找到相关结果”加按 Tab 变化的描述，无按钮（`SearchScreen.kt:660-665`） | 提供行动按钮（`DESIGN.md:180`） | Bilby 空态无 CTA（`lane-bilby.md` §7） | P1。只能手动改词。 |
| 返回保留 | 返回由 Navigation3 路由栈保留 `SearchViewModel`，输入与结果保留（`app/src/main/kotlin/app/bilume/navigation/SecondaryScreen.kt:60-69`；`docs/PRD.md:146`） | 返回不丢输入与结果（`DESIGN.md:177`；PRD SRCH） | — | 达标（进程重建场景未验证）。 |
| 分页触发 | 最后可见索引扣除 header 后回调 `onListScrolled`；预取距离由 pager 决定，未验证（`SearchScreen.kt:704-716`） | 接近底部预取，PRD 要求见 HOME-03 | — | 未验证。 |
| 键盘与焦点 | 全仓 `bilumeInitialFocus` 0 调用；卡片/按钮有 2dp primary 焦点描边；Tab 用 M3 默认（`BilumeFocus.kt:72-88`；`SearchScreen.kt` 无调用） | 初始焦点、可见焦点、键盘可达（`DESIGN.md:196`；`lane-md3spec.md` §10） | Orbit 键盘模式请求首焦点与 2dp 边框（`lane-refs.md` §2） | P1。键盘进入搜索页首焦点仅由文本输入抢得，结果区与清空按钮无顺序验证。 |
| 语义 | 搜索框 contentDescription 与占位重复；加载更多无描述；建议标题写“历史记录”（`SearchScreen.kt:331,346-348,532-534,870-878`） | 不用重复语义；进度有标签；标题与内容一致（`lane-md3spec.md` §10；`DESIGN.md:197`） | Bilby 相邻可见文字图标语义置空（`lane-bilby.md` §10） | P0/P1。加载更多缺标签为 P0；其余两项为 P1。 |

### 3.3 视觉引导与轻重

首屏第一落点是顶部搜索框与光标。56dp `surfaceContainerHigh` 容器加自动聚焦，搜索任务明确；清空按钮只在有输入时出现，未抢初始注意力（`SearchScreen.kt:301-365`）。

历史态里标题行与列表的重量倒挂。“搜索历史”是 `onSurfaceVariant`，右侧“清空”是带容器的 `BilumeButton(Secondary)`，同处 48dp 高行（`SearchScreen.kt:403-417`）；破坏性动作成为该区域最重的色块。历史项又每行一张 20dp 圆角卡、间距 8dp，卡片串形成密集阵列，与首页透明视频卡的语言不同。

建议态的核心动作是正确的视觉重点。直达搜索卡用 `secondaryContainer`、占满宽度，是屏幕上唯一的高强调容器（`SearchScreen.kt:502-528`）。问题在它下面的分组标题写“历史记录”，建议行又复用 History 图标（`SearchScreen.kt:529-576`）；建议与历史在颜色、图标、卡片形态上无法区分，用户看不清点的是历史还是猜测词。

结果区在大屏被封面压住。1280dp 最大宽下 3 列，单卡约 403dp 宽、16:10 封面约 252dp 高，标题只用 14sp `titleSmallEmphasized`（推导；`SearchScreen.kt:590-596,721-727`；`VideoCard.kt:132`）；首页同宽是 5 列、单卡约 237dp。封面高 252dp，标题一行 14sp，标题占比很低，结果列表的标题层次偏弱。

用户行内文字层级靠字号硬撑。昵称、签名、粉丝/投稿计数分别为 `titleMediumEmphasized`、`labelMediumEmphasized`、`labelMediumEmphasized`（`SearchScreen.kt:802-856`），在默认 Typography 下后两者字重同为 700；签名与计数并不比昵称轻多少，计数里的“·”又打断数字串。

### 3.4 改进建议

| 优先级 | 改进项 | 依据（规范/参考出处） | 验收方式 |
|---|---|---|---|
| P0 | 给结果列表加载更多补语义标签（如“正在加载更多”），或加可见“加载中”文本与 liveRegion | `DESIGN.md:197`；`lane-md3spec.md` §10；实现 `SearchScreen.kt:870-878`；对照 `HomeScreen.kt:885-887` | TalkBack 聚焦/切换时朗读“正在加载更多”；Compose 测试在 footer 找到带描述节点。 |
| P1 | 建议分组标题改为“搜索建议”或直接删除；不要再用“历史记录” | 实现 `SearchScreen.kt:532-534`；`lane-home-search.md` §2.8-1 | 360dp 与 700dp 截图该标题为“搜索建议”；字符串测试无“历史记录”误用。 |
| P1 | 搜索历史与建议列表间距 8dp 改为 12dp，与首页及 DESIGN 一致；若保留 8dp 需在规范里声明例外 | `DESIGN.md:57`；实现 `SearchScreen.kt:398-399,494-495`；对照 `HomeScreen.kt:638-639`；MD3 8dp 基线（`lane-md3spec.md` §1.2） | 截图量取卡片间距 12dp；`verticalArrangement` 单测或预览断言。 |
| P1 | 结果网格在大屏扩到 4/5 列，或按 164dp 最小格宽反算；同步调整标题字号与列宽关系 | 首页阶梯 `DESIGN.md:83`；Bilby 164dp 最小格宽（`lane-bilby.md` §1）；实现 `SearchScreen.kt:590-596` | 1200dp 与 1600dp 截图数出 4/5 列；单卡宽与首页同档差不超过 20%。 |
| P1 | 让整个 56dp 搜索栏可点聚焦（Surface 包一层 clickable，或把内边距/图标纳入点击区），同时保留输入框文本点击 | MD3 整条 search bar 交互（`lane-md3spec.md` §9.2）；实现 `SearchScreen.kt:301-322` | 点搜索图标、左侧 24dp 空白均聚焦并弹 IME；点击清除按钮仍只清内容。 |
| P1 | 统一返回：键盘可见时箭头与系统返回都先收 IME；评估移除 `BackHandler` 改由 Navigation3 预测返回处理 | `DESIGN.md:150`；实现 `SearchScreen.kt:140-155,295-299`；Orbit 返回优先收控件（`lane-refs.md` §2）；MD3 predictive back（`lane-md3spec.md` §9.2） | 键盘可见时点箭头只收键盘，第二次或再点才退出；预测返回手势过程中搜索面跟随手势，取消则复原。 |
| P1 | 自动聚焦按输入模式分流：触屏弹 IME；硬件键盘只给焦点不强制 `keyboard.show()` | PRD SRCH-01；`BilumeFocus.kt:72-88`；实现 `SearchScreen.kt:131-137`；Orbit 键盘模式（`lane-refs.md` §2） | 接硬件键盘进入：输入框有焦点、IME 不出现；纯触屏进入：IME 出现。 |
| P1 | 空结果补行动按钮（如“修改关键词”重新聚焦输入框），或把空态文案改为可执行的下一步；若保留无按钮，在 DESIGN 写明例外 | `DESIGN.md:180`；实现 `SearchScreen.kt:660-665`；Bilby 无导流（`lane-bilby.md` §7） | 空结果页有 ≥48dp 可点按钮，点击后聚焦输入框并弹 IME。 |
| P1 | 错误条与首页统一容器角色与按钮形态（建议 `errorContainer` + `BilumeButton(Secondary)`，同时改首页） | `DESIGN.md:181,197`；对照 `SearchScreen.kt:912-943`、`HomeScreen.kt:836-870` | 两页注入同类错误后截图同形；按钮语义均为 `FilledTonalButton`。 |
| P1 | 用户行签名与计数改用 `labelMedium`，去掉“·”，用 8dp 间距分隔 | `DESIGN.md:45`；Bilby 分隔符规范（`lane-bilby.md` §1）；实现 `SearchScreen.kt:831,840` | 截图/字重断言元信息为非 emphasized；数字串无“·”。 |
| P1 | 移除输入框重复的 `contentDescription="搜索"`，让占位/提示文字承担无障碍标签 | `lane-md3spec.md` §9.2、§10；实现 `SearchScreen.kt:331,346-348`；Bilby 图标语义（`lane-bilby.md` §10） | TalkBack 进入输入框只读一次提示；空输入时朗读“搜索，编辑框”。 |
| P2 | 历史标题行给标题设 `maxLines=1` 与 `weight(1f)` 一起使用，验证 200% 字号不挤；考虑把“清空”降为文字按钮 | 200% 字号重排（`lane-md3spec.md` §10）；实现 `SearchScreen.kt:403-417` | 200% 字号 320dp 截图标题不被按钮挤压，按钮仍 ≥48dp。 |
| P2 | 建议行改用搜索/趋势图标，不与历史行同图标 | 实现 `SearchScreen.kt:539-576`；MD3 语义（`lane-md3spec.md` §10） | 建议态截图与历史态可凭图标区分。 |
| P2 | 结果 Tab 颜色走 `PrimaryTabRow` 的 `selectedContentColor`/`unselectedContentColor`，不直接给 Text 写色 | `lane-md3spec.md` §4；实现 `SearchScreen.kt:621-628` | 代码审查无 Text 硬写色；选中/未选截图与现在一致。 |
| P2 | 把 SearchScreen 的 37 个 dp 字面量收敛到 `BilumeSpacing`/局部常量 | `DESIGN.md:57`；`lane-shell.md` §11；Bilby 命名尺寸（`lane-bilby.md` §1） | 静态检查 SearchScreen 裸 dp 数量下降；改 `ListItemGap` 后历史/建议/结果间距一处生效。 |

---

## 4. 视频页与播放器

视频页当前最大的差距仍在信息架构：单栏把播放器、简介、评论预览、相关推荐纵向堆叠，双栏又把评论与推荐放在同一列，v3 的固定舞台与三页互斥尚未迁移。

证据边界：以下为源码静态读取，未上机截图。标注「推导」的数值按源码常量换算，真机像素对比度、200% 字号布局、TalkBack 顺序、PiP 行为与帧耗时均未验证。

### 4.1 空间与构成对比

| 部位 | 现状（数值+证据 路径:行号） | 规范目标（DESIGN.md/MD3E 数值+出处） | 优秀参考（Bilby/Orbit 等做法+出处） | 差距 |
|---|---|---|---|---|
| 单栏内容分区 | 单个 `LazyColumn` 依次放播放器、信息、评论预览、相关推荐，无二级标签与 pager（`feature/video/src/main/kotlin/app/bilume/feature/video/VideoScreen.kt:443-582`） | 简介、评论、推荐为互斥三页，`SecondaryTabRow` 高 48dp、3dp `primary` 指示条、1dp `outlineVariant` 分隔线，配横向 pager（`DESIGN.md:101-117`；`lane-m3e.md:266-277`） | Bilby 右栏用 tabs 与 `HorizontalPager`，指示条按 `currentPage + currentPageOffsetFraction` 连续插值（`lane-bilby.md:56-57`） | P0. 直接命中反模式「简介、评论、推荐纵向堆叠」（`DESIGN.md:210`） |
| 手机播放器位置 | 播放器是 `LazyColumn` 第 0 项，16:9，随内容整体滚出（`VideoScreen.kt:470-493`） | 手机播放器固定在页顶，内容区独立滚动（`DESIGN.md:101,108`） | Bilby 竖屏画面用 `collapsingHeader(playerScroll)` 可折叠（`lane-bilby.md:54`），与本项目固定顶要求不同 | P0. 播放控制与弹幕随页面滚走，观看上下文中断 |
| 宽屏内容分区 | 右列 `LazyColumn` 先放评论预览，再放相关推荐，两区同列滚动（`VideoScreen.kt:674-733`） | 右面板顶部二级标签加横向 pager，一次只显示一页，评论与推荐不得同页（`DESIGN.md:102,106`） | Bilby 右栏 tabs 与 pager 同属信息区（`lane-bilby.md:56-57`） | P0. 评论与推荐同屏，命中 `DESIGN.md:210` 反模式 |
| 双栏宽度 | 左 `weight(3f)`、右 `weight(2f)`；840dp 时右宽 336dp，1600dp 时右宽 640dp（推导，`VideoScreen.kt:611-613,675-677`） | 右面板 `clamp(360dp,34%,460dp)`（`DESIGN.md:102`；`docs/PRD.md:188` TAB-02） | Bilby 右栏默认窗宽三分之一，夹在 320–440dp，并可拖动调宽后持久化（`lane-bilby.md:51`） | P0. 840dp 低于下限 24dp，1600dp 高于上限 180dp |
| 左舞台容器 | 左列 `verticalScroll` 连播放器一起滚；16:9 黑底直接贴顶，无 `#08080B` 舞台，无 `shapes.medium` 外容器（`VideoScreen.kt:608-637`） | 左舞台固定，16:9 播放器居中不加圆角，深色底 `#08080B` 量级，容器用 `shapes.medium` 裁切（`DESIGN.md:107`） | Bilby 左栏整列为黑底 `Box`，全屏时右栏不组合、左栏权重给满，布局树形状不变（`lane-bilby.md:49`） | P0. 舞台与内容没有容器分界，播放器跟着左列滚动 |
| 阅读宽度上限 | 信息区只有 16/24dp 水平边距，无 `widthIn(max = 720dp)`；XL 左列 960dp 时简介行宽约 900dp（推导，`feature/video/src/main/kotlin/app/bilume/feature/video/VideoDetailContent.kt:84,474-476`；`VideoScreen.kt:611-613`） | 评论、简介等阅读内容最大 720dp 并居中（`DESIGN.md:61`）；MD3 采样实现为可读文本区 `widthIn(max = 640dp)`（`lane-md3spec.md:556`） | — | P1. 大屏文本行长超阅读舒适区，视线回扫距离过大 |
| 评论入口形态 | 评论为主页 88% 高 `ModalBottomSheet`，`skipPartiallyExpanded = true`，无独立评论页（`feature/video/src/main/kotlin/app/bilume/feature/video/CommentSheet.kt:71-81`；`VideoScreen.kt:394-407`） | 评论是独立页，含排序、列表与输入条（`DESIGN.md:106`；`docs/PRD.md:114` VID-18） | Bilby 用右栏 tabs 加 pager 管理内容页（`lane-bilby.md:56-57`） | P0. 主内容被装进 88% 弹层，页面分区没有体现 |
| 二级面板统一契约 | 5 个面板各自直接调用 `ModalBottomSheet`：倍速、弹幕设置、发送弹幕、时间轴、评论（`SpeedSheet.kt:54`；`DanmakuSheets.kt:109,510`；`TimelineSheet.kt:45`；`CommentSheet.kt:72`）；仓库无 `PaneSheet` 与 `ModalSideSheet` | 播放器设置、弹幕设置、评论回复、分享、更多统一走 `PaneSheet`；默认底 sheet `surfaceContainerLow`、`extraLarge` 顶角、最大高度 88%、统一 drag handle，Expanded/Large 用侧面板（`DESIGN.md:178`） | Bilby `PaneSheet` 自动选右栏内嵌、`ModalSideSheet`、`ModalBottomSheet` 三种形态，标题、主体、footer 槽位共用（`lane-bilby.md:33-35`） | P1. 5 处标题行、内边距、关闭按钮重复实现，大屏仍走底 sheet |
| 面板高度与大屏形态 | 评论 sheet 设 `skipPartiallyExpanded = true` 并以 `fillMaxHeight(0.88f)` 完全展开；弹幕设置用默认 partial；大屏均不切侧面板（`CommentSheet.kt:71-81`；`DanmakuSheets.kt:102-109`） | modal 初始高度不得超过屏高 50%；Medium/Expanded 最大宽 640dp，Desktop/Expanded 可换 side sheet，大屏不继续用底 modal（`lane-md3spec.md:405,412`） | Bilby 悬浮侧边面板最大宽 400dp，底面板在键鼠或带 footer 时强制跳过半开（`lane-bilby.md:38-39`） | P1. 评论 sheet 跳过半开直接以 88% 起步，高于 MD3 初始 50% 上限；大屏形态未分流 |
| 弹幕设置逐行套卡 | 每行设置是 `Surface(shapes.extraLarge 28dp, surfaceContainerHigh)`，外层也是 28dp 顶角 sheet（`DanmakuSheets.kt:303-308,339-344`） | 不允许卡片里套卡片，同心圆角按 padding 递减（`DESIGN.md:55,207`） | — | P1. 28dp 外角内重复 28dp 卡片，层次被压平 |
| 播放器 scrim 高度 | 顶部 scrim 高 120dp，`Black` 65%；底部高 184dp，`Black` 75%（`feature/video/src/main/kotlin/app/bilume/feature/video/PlayerPane.kt:130-132,528-548`）；360dp 宽时 16:9 画面高 202.5dp，两层 scrim 合计 304dp，已覆盖整幅画面（推导） | 固定色 scrim 为 `#8C000000`，只作功能性可读衬底（`DESIGN.md:39,183`） | Bilby 顶部 `MediaTopScrim` 高 72dp，底部控件条用 `0x73000000` 到 `0xB3000000` 渐变（`lane-bilby.md:66-67,71`） | P1. 手机竖屏上下遮罩重叠，画面几乎全被压暗 |
| 控件容器对比度 | `PlayerControlContainer = Color(0x66000000)`，白字叠纯白画面合成约 `#999999`，对比度约 2.85:1（推导，`PlayerPane.kt:130`） | 固定色 scrim `#8C000000` 保证白字在纯白画面上至少 4.5:1（`DESIGN.md:39,196`）；WCAG 文字 4.5:1、UI 图形 3:1（`lane-md3spec.md:512`） | Bilby 浮层控件用 `surfaceContainerHighest` 72% 不透明，并加 1dp 白色 8% 内高光边（`lane-bilby.md:70`） | P0. 控件底色随画面变化，亮画面上低于文字与图形对比线 |
| 播放器 chrome 组成 | 底栏有进度、播放暂停、倍速、清晰度、编码、字幕、弹幕开关、发送弹幕、全屏；无音量、无锁定；锁定藏在更多菜单；顶部无画质 chip（`PlayerPane.kt:657-760,849-1022`） | 顶部返回、标题、弹幕开关、画质 chip、更多；底部进度、时间、倍速、字幕、全屏与锁定；VID-06 另有音量与锁定（`DESIGN.md:183`；`docs/PRD.md:102`） | Bilby 传输控制簇为五槽一体，按屏宽决定是否给档名 chip 与内联弹幕输入；播放器设置分类清晰（`lane-bilby.md:74-75,79`） | P1. 底栏缺音量与锁定，多出编码 pill，功能层级与原定顺序不符 |
| 底栏高度与画面占比 | TopBar 约 56dp；BottomBar 两行推导约 104–108dp；360dp 宽画面高 202.5dp，两者合计约占画面 78%–82%（推导，`PlayerPane.kt:675-678,800-804`；`VideoScreen.kt:490-491`） | 触控目标不得小于 48dp，控件可自动隐藏，不得压缩触控目标（`DESIGN.md:183,199`） | Bilby 普通状态用单行控制条，只有全屏或双栏整列高时才堆成两行，并用负间距叠放（`lane-bilby.md:75`） | P1. 手机非全屏也占两行，视频可见区被控制层挤占 |
| 中央播放按钮输入模式 | `FilledIconButton` 64dp、图标 36dp，任何输入模式都渲染在画面中心（`PlayerPane.kt:569-591`）；只有 Keyboard 模式请求根焦点（`PlayerPane.kt:193-201`） | 触屏保留画面中央播放按钮；键鼠模式隐藏中央按钮，改用底栏最左按钮（`DESIGN.md:161,183`） | Bilby 按 `isTouchLike` 判定，触屏显示中央键，键鼠隐藏并改到底栏最左，另给快捷键提示与鼠标指针（`lane-bilby.md:72`） | P1. 键鼠模式中央按钮遮挡画面，也缺少对应底栏按钮的形态 |
| 全屏切换与重建 | 全屏、PiP、普通三处分别渲染 `VideoPlayerPane`；切分支会重建 `DanmakuSession`、重挂 `PlayerSurface`，无过渡动画（`VideoScreen.kt:279-349`；`core/danmaku-ui/src/main/kotlin/app/bilume/core/danmaku/ui/ComposeDanmakuTextMeasurer.kt:132-139`；`core/player-media3/src/main/kotlin/app/bilume/core/player/media3/BilumeVideoSurface.kt:45-53`） | 旋转、分屏、折叠、断点切换保留标签与滚动位置，不重建播放器；默认不用 jump cut（`DESIGN.md:117-118,166`） | Bilby 全屏时右栏不组合、左栏权重给满，布局树形状不变，播放器不重挂（`lane-bilby.md:49`） | P0. 全屏切换重建播放器会话，状态与画面连续性受损 |
| 标题与元信息排版 | 标题 `titleLargeEmphasized`（默认 22/28sp）最多 3 行；播放与弹幕统计、日期分区、bvid 用 `bodySmall`（12/16sp）；统计、计数无 `tnum`（`VideoDetailContent.kt:87-104,133-149`；`VideoDetailContent.kt:400-414`） | display/headline 强调样式用于视频标题；标题最多 2 行；元信息用 `labelMedium`；数字用 tabular figures（`DESIGN.md:46-48`） | — | P1. 标题字级偏小却可占 3 行，元信息字号低一档，关键计数未对齐 |
| 评论长文与标签 | 预览 `maxContentLines = 3` 直接截断，无展开；评论 sheet 内正文 `Int.MAX_VALUE`，无限拉长；置顶用 `primary` 纯文本 `labelSmall`（`CommentRow.kt:49-50,82-88`；`CommentSheet.kt:140-147`；`VideoDetailContent.kt:548-558`） | 长文超过 6 行给“展开”；`UP`、置顶用小型 tonal 标签（`DESIGN.md:48,179,182`） | — | P1. 预览 3 行不可读全，sheet 内又完全展开，两个端点都不符合 6 行折叠规则 |
| 空态与错误态 | 评论空态、推荐空态是裸 `Text`；详情错误自造 Column，无 `liveRegion`；播放器错误面板无 `liveRegion`，且绘制在控制层之前（`VideoDetailContent.kt:541-545`；`VideoScreen.kt:558-567,735-774`；`PlayerPane.kt:479,511,1175-1204`） | 空、错、离线统一 `BilumeStateMessage`：40dp 图标、标题、一句可行动文案、行动按钮；Empty 用 `Sunny`；错误用 `liveRegion` 宣布（`DESIGN.md:180,197`） | — | P1. 错误信息被控件与 scrim 压住，读屏也不会主动播报 |
| 弹幕覆盖层 | Canvas 实现，无 `semantics` 节点；设置文案“文字描边”实际写 `prefs.shadow`，绘制为 1.5px 偏移、3px 模糊阴影；顶部 120dp scrim 与 TopBar 会压住顶部弹幕（`core/danmaku-ui/src/main/kotlin/app/bilume/core/danmaku/ui/DanmakuOverlay.kt:129-133,189-228`；`DanmakuSheets.kt:146-150`；`PlayerPane.kt:310-319`） | 弹幕层可关闭；TalkBack 可操作；固定色只用于播放器，避免亮底反色（`DESIGN.md:39,197`） | — | P2. 控件名与视觉行为不一致，覆盖层在语义树中缺少说明 |

### 4.2 人机交互逻辑对比

| 交互点 | 现状行为（证据） | 直觉/规范预期 | 优秀参考 | 差距 |
|---|---|---|---|---|
| 系统返回与预测返回 | `BackHandler(enabled = !inPip)` 始终启用，按锁定、全屏、控件可见、离页顺序消费并手动 `onBack()`（`VideoScreen.kt:226-236`） | 详情返回可预测、可中断，按层级先弹层、再全屏、最后页面（`DESIGN.md:151,160`；`docs/PRD.md:188`） | Orbit 返回键优先收控件，再退出播放器（`lane-refs.md:38`） | P0. 外层已接 `predictivePopTransitionSpec`，该页被 `BackHandler` 挡住，滑动预览与取消不可用 |
| 全屏切换 | 直接切 composition 分支，无动画，重建播放器、弹幕会话与本地状态（`VideoScreen.kt:279-349`） | 保留播放与页面状态，不重建播放器（`DESIGN.md:117-118`） | Bilby 全屏只收起右栏、左栏权重给满，播放器不重挂（`lane-bilby.md:49`） | P0. 全屏与退出出现 jump cut，播放器会话重来 |
| 画中画入口 | Manifest 未声明 `supportsPictureInPicture`；`enterPictureInPictureMode` 失败被 `catch (_: Throwable)` 吞掉；自动 PiP 失败还执行 `viewModel.onLeave()`（`app/src/main/AndroidManifest.xml:15-20`；`VideoScreen.kt:135-186`） | 播放中可进入 PiP，返回恢复；失败需要有可见反馈（`docs/PRD.md:106` VID-10） | — | P0. 入口点击无反馈，自动 PiP 失败会把用户带离播放页 |
| 控制层自动隐藏 | 固定 3000ms；条件含控件可见、锁定、缓冲、错误、菜单、倍速面板；没有按来源登记的请求机制，未检查键盘焦点、鼠标悬停与读屏计时（`PlayerPane.kt:129,178-183,273-289`） | 暂停、缓冲、拖动、菜单打开时不隐藏，关闭后重新计时；焦点与无障碍操作不被移出（`DESIGN.md:161,183`） | bilimiao2 用 `alwaysOnRequests`、`progressBarRequesters`、`inlineProgressSliderRequesters` 三组请求源，并随 `DisposableEffect` 自动取消（`lane-refs.md:108-109`）；Bilby 3000ms 加 `calculateRecommendedTimeoutMillis`，暂停常驻，菜单与悬停不计时（`lane-bilby.md:77`）；biliplus 移出后 260ms 延时收起，焦点留在控件内时不收起（`lane-refs.md:15`） | P1. 键盘焦点落到控件后 3 秒仍会被隐藏，焦点丢失；菜单、悬停、读屏没有独立请求来源 |
| 空格键与聚焦按钮 | 根 `Box` 的 `onPreviewKeyEvent` 先处理 Space/K，焦点在底栏按钮上按空格仍触发播放暂停（`PlayerPane.kt:231-250,302`） | 聚焦按钮应由 Space/Enter 激活；播放器快捷键只在玩家区域或无冲突焦点下生效（`DESIGN.md:161-162`；`docs/PRD.md:189` TAB-03） | Orbit 在控件可见时把左右、确认、上下交给焦点系统，控件隐藏时才处理播放器动作（`lane-refs.md:30`） | P0. 键盘用户无法用空格操作任何聚焦控件 |
| 方向键与焦点移动 | 父级把 `DirectionLeft/Right` 映射为 ±5s；底栏 `horizontalScroll` 不能滚动，也无法用方向键移入（`PlayerPane.kt:236-243,845`） | 焦点在标签或控件上时方向键走焦点；播放器获得焦点时才 seek；弹幕与标签页的左右键只在控件或标签范围内生效（`DESIGN.md:113-116`；`docs/PRD.md:189`） | Orbit 控件可见时左右键交给焦点系统，隐藏时左右键快退快进（`lane-refs.md:30`） | P0. 方向键被统一吞作 seek，底栏横向内容键盘不可达 |
| 焦点可见与回收 | 播放器控件用原生 `Button`/`FilledIconButton`，未接 `bilumeFocusBorder`；根 `focusable()` 无 role；控件隐藏后未归还焦点（`PlayerPane.kt:178-183,273-303,1092-1166`） | 获得焦点显示 2dp `primary` 描边；键盘可达；隐藏控件时焦点回到合理节点（`DESIGN.md:162,196`） | Orbit `visionFocusBorder` 提供 2dp primary 边框，收起后按状态回收焦点（`lane-refs.md:34,37`）；Bilby 控制层隐藏且菜单关闭后把焦点还给播放器（`lane-bilby.md:78`） | P0. 焦点不可见，焦点还会被自动隐藏移除 |
| 纵向手势与页面滚动 | 单栏播放器在 `LazyColumn` 内；播放器垂直拖动算亮度或音量，页面纵向滚动无优先级判断，两个 drag detector 不读 `isConsumed`（`VideoScreen.kt:470-493`；`PlayerPane.kt:423-467`） | 页内纵向滚动优先于播放器手势，轴锁定后不串手势（`DESIGN.md:113-116`） | — | P1. 在播放器上起手想滚页面，可能先改亮度或音量 |
| 横向手势与 pager | 水平 drag 与垂直 drag 独立挂载，均未处理 `isConsumed`；水平窗口固定 60s；当前无 pager（`PlayerPane.kt:385-414`） | 播放器区域横滑只归播放器，内容区 pager 才响应；轴锁定后不串页（`DESIGN.md:113-116`） | Bilby pager 在键鼠模式禁用滑动，触屏才允许（`lane-bilby.md:57`） | P1. 接入 pager 后会与 seek 手势争抢，当前没有隔离基础 |
| 亮度与音量手势 | 左半垂直拖窗口亮度，系统默认 `-1` 时按 0.5 起步；右半只改引擎音量，不改系统媒体音量；未检查修饰键（`PlayerPane.kt:421-467`） | 起始值不跳变；音量符合系统媒体音量预期；可关闭整套手势（`docs/PRD.md:103` VID-07） | — | P2. 第一次亮度拖动会从 50% 起跳，音量与系统音量不同步 |
| 未登录清晰度 | 登录档显示“（登录）”并 `enabled = false`，无提示文案与跳转入口（`PlayerPane.kt:885-919`） | 未登录高画质要被明确提示，不能静默失败（`docs/PRD.md:100` VID-04） | Orbit 请求画质未获授权时用实际画质文案提示，不静默成功（`lane-refs.md:40`） | P1. 用户只能看到一个灰掉的文字项，不知道下一步做什么 |
| 字幕按钮与独立设置 | 点击字幕按钮只打开 `DropdownMenu`，不直接开关；`contentDescription` 随状态写“关闭字幕”或“字幕”；播放器内没有字号与位置入口，设置页可达路径未核对（`PlayerPane.kt:953-999`） | 字幕独立于弹幕，有开关、字号、位置设置；按钮语义与动作一致（`DESIGN.md:183,200`） | — | P1. 读屏把菜单入口播成开关，播放器内没有字幕字号与位置入口 |
| 评论预览与展开 | 预览最多 5 条、每条 3 行截断，无展开；“查看全部”打开 88% sheet；sheet 内不限行数并自动分页（`VideoDetailContent.kt:548-558`；`CommentSheet.kt:71-81,140-147`） | 独立评论页；长文 6 行后展开；置顶与 UP 用 tonal 标签（`DESIGN.md:48,106,179,182`） | — | P1. 预览读不全，sheet 内又无限拉长，两个入口的阅读节奏都不对 |
| 评论输入与发送 | 输入框 `extraLarge` 加 `surfaceContainerHigh`；发送中只把按钮文案改成“发送中…”；错误文本无 `liveRegion`；底部仅 `navigationBarsPadding + imePadding`（`CommentSheet.kt:310-314,336-396`） | 输入条放 footer 槽；按钮内用 inline indicator；错误用 `liveRegion` 宣布（`DESIGN.md:178,180,197`） | Bilby `PaneSheet` 的 footer 槽由 `surfaceContainer` 承托并处理导航条与 IME padding（`lane-bilby.md:35`） | P1. 发送状态缺少进度指示，错误不被读屏播报，键盘弹起时输入区无固定承托 |
| 弹幕设置面板 | 默认 `rememberModalBottomSheetState()`，无 `skipPartiallyExpanded`，固定 88% 高；每次修改立即持久化，无保存或取消；输入框与正则编辑器实时校验（`DanmakuSheets.kt:108,151-186,379-465`） | 带输入框或确认按钮的面板 `skipPartiallyExpanded = true`，不得 50% 半开截出操作区（`DESIGN.md:178`）；modal 初始高度不超过 50%（`lane-md3spec.md:405`） | Bilby 带 footer 或键鼠操作时强制跳过半开，滚轮也不会把面板拖到一半（`lane-bilby.md:39`） | P1. 输入区可能停在半开状态，键盘出现时编辑项与底部操作被截断 |

### 4.3 视觉引导与轻重

手机首屏的视觉重心落在控制层。360dp 宽时 16:9 画面高 202.5dp，顶部 120dp 与底部 184dp 两层 scrim 合计 304dp，已经超过整幅画面；TopBar 与两行 BottomBar 合计约占画面 78%–82%（推导，`PlayerPane.kt:528-548,675-678,800-804`）。画面只剩一条窄带，视线先落在按钮与遮罩上。

色彩层级被写死的黑色继续压低。控件容器 `0x66000000` 在纯白画面上合成约 `#999999`，白色图标对比度约 2.85:1；错误面板 α0.6 又画在控制层下方，出错时文字让位给进度条和按钮（`PlayerPane.kt:130,479,511,1178-1189`）。界面最需要读清的控件和报错反而最弱。

信息区的主次也倒置。标题用 `titleLargeEmphasized` 22/28sp 且可占 3 行，播放与弹幕统计用 `bodySmall` 12/16sp，操作条计数使用 `labelSmall` 且未开 `tnum`（`VideoDetailContent.kt:87-104,133-149,400-414`）。标题占据最大权重，关键数字却落在最小字级。

宽屏没有舞台与内容的明暗分界。左列 60% 与右列 40% 共用同一表面，无 `#08080B` 舞台容器（`VideoScreen.kt:608-637,675-677`）；右列又把评论预览和相关推荐串在一起（`VideoScreen.kt:683-732`）。视线没有先落在播放画面，而是在两栏之间平均分配。

弹层内部同样缺少主次。弹幕设置每行设置再套 28dp `extraLarge` 卡片，外层也是 28dp 顶角 sheet（`DanmakuSheets.kt:303-308,339-344`）。相同圆角、相同容器角色连续出现，分组只能靠内容辨认。

### 4.4 改进建议

| 优先级 | 改进项 | 依据（规范/参考出处） | 验收方式 |
|---|---|---|---|
| P0 | 迁移单栏为 v3 结构：固定顶 16:9 播放器、48dp `SecondaryTabRow`、横向 pager，把简介、评论、推荐拆成三个互斥页 | `DESIGN.md:101-117,210`；`docs/PRD.md:114,188`；`lane-m3e.md:266-277`；Bilby tabs 与 pager 指示条插值（`lane-bilby.md:56-57`） | 390×844 长度超过一屏时滚动内容，播放器仍停在页顶；检查同一时刻只存在一个内容页；TalkBack 与 Tab 焦点不进入隐藏页；播放进度与弹幕状态不因切页重置 |
| P0 | 双栏改为固定左舞台加右面板，右宽 `clamp(360dp,34%,460dp)`，右面板顶部二级标签加 pager；左舞台加深色 `#08080B` 容器与 `shapes.medium` 裁切 | `DESIGN.md:102,106-107`；`docs/PRD.md:188`；Bilby 左栏黑底与右栏宽度约束（`lane-bilby.md:49,51`） | 在 840dp 与 1600dp 窗口截图量取右栏宽分别为 360dp 与 460dp；长简介滚动时播放器位置不变；右面板一次仅出现一页 |
| P0 | 播放器控件容器与 scrim 改用固定色 token：容器至少达到 `#8C000000`，scrim 改为自适应高度，手机竖屏不得重叠覆盖整幅画面 | `DESIGN.md:39,183,196`；`lane-md3spec.md:512`；Bilby 浮层容器用 `surfaceContainerHighest` 72% 与 72dp 顶 scrim（`lane-bilby.md:70-71`） | 在 360dp 宽纯白画面截图取色，文字对比度 ≥4.5:1、图形 ≥3:1；上下 scrim 不重叠；暂停、错误、全屏三态分别检查画面可见区 |
| P0 | 重做键盘焦点模型：键鼠隐藏中央按钮并移到底栏最左；所有玩家控件接 2dp `primary` 焦点描边；Space 激活聚焦按钮；方向键按焦点上下文分配；控件隐藏前归还焦点 | `DESIGN.md:161-162,183,196`；`docs/PRD.md:189`；Orbit 焦点可见与控件可见时交给焦点系统（`lane-refs.md:30,34,37`）；Bilby 输入模式分化（`lane-bilby.md:72,78`） | 只接键盘完成播放、切清晰度、开字幕、全屏；Tab 焦点全程可见；聚焦底栏按钮按 Space 不触发播放暂停；切控件隐藏后焦点回到播放器或触发节点 |
| P0 | 返回键改走预测返回，不再用常驻 `BackHandler` 始终拦截；返回顺序保持弹层、全屏、页面，并允许中途取消 | `DESIGN.md:151,160`；`docs/PRD.md:188`；`VideoScreen.kt:226-236` | 从屏幕边缘滑入出现预测返回预览，中途松手取消不退出；打开面板或全屏时返回只退当前一层 |
| P0 | 全屏复用同一播放器实例与弹幕会话，只改变布局占比；加入与页面一致的转场，避免跳切 | `DESIGN.md:117-118,166`；`VideoScreen.kt:279-349`；Bilby 全屏只隐藏右栏、不重挂播放器（`lane-bilby.md:49`） | 全屏与退出时记录播放器/弹幕会话创建次数不变；进度、弹幕、倍速、字幕状态连续；录屏检查无 1 帧黑场或跳切 |
| P0 | 给 Manifest 声明 `supportsPictureInPicture="true"`；PiP 进入失败给出可见反馈；自动 PiP 失败不得直接离页 | `app/src/main/AndroidManifest.xml:15-20`；`VideoScreen.kt:135-186`；`docs/PRD.md:106` | API 26 模拟器点击 PiP 成功缩小并保留播放；模拟失败时出现明确文案且停留在当前页；PiP 中不渲染弹幕 |
| P1 | 实现统一 `PaneSheet` 契约，5 个面板接入；Expanded/Large 与短高窗口改侧面板或右栏内嵌；带输入框、确认按钮或键鼠操作时强制跳过半开；输入条放 `surfaceContainer` footer | `DESIGN.md:178`；`lane-md3spec.md:405,412`；Bilby 三形态与 footer 槽（`lane-bilby.md:33-39`） | 1280×800 打开倍速、弹幕、评论、时间轴，均以侧面板或内嵌面板出现；弹幕设置与评论输入框不出现 50% 半开截断；IME 弹起时输入条与发送按钮始终完整可见 |
| P1 | 按 `DESIGN.md:183` 重排 chrome：顶部加画质 chip，底部补音量与锁定，移出编码文字 pill 或收入音质次级菜单；常规手机保持单行控制条，仅在宽屏或全屏堆叠 | `DESIGN.md:183`；`docs/PRD.md:102`；Bilby 控制条三档与宽屏 chip（`lane-bilby.md:75`） | 320dp 与 360dp 截图检查底栏不横向滚动、不溢出；检查音量、锁定、画质 chip 入口均在预期位置；全屏与非全屏分别确认行数 |
| P1 | 自动隐藏改为请求源机制：菜单、拖动、键盘焦点、读屏探索、鼠标悬停都注册请求并刷新或取消计时，并使用系统无障碍超时；键鼠不沿用固定 3 秒 | `DESIGN.md:161,183,196`；`lane-bilby.md:77`；`lane-refs.md:15,36,61,108-109` | 菜单打开超过 3 秒不隐藏；键盘焦点停留超过 3 秒不隐藏；读屏开启时按推荐超时延长；退出控件后按预期重新计时 |
| P1 | 视频信息排版按规范重排：标题改 display/headline 强调并最多 2 行，元信息改 `labelMedium`，统计、计数、操作条数字统一开 `tnum`；阅读区限制 720dp 居中 | `DESIGN.md:46-48,61`；`lane-md3spec.md:556`；`VideoDetailContent.kt:87-104,400-414` | 在 430dp 与 1600dp 截图量取标题行数 ≤2、内容行宽 ≤720dp；检查所有播放量、评论数、粉丝数、操作条计数等宽对齐 |
| P1 | 评论预览与评论页统一 6 行折叠规则，置顶与 UP 改小型 tonal 标签；评论入口从 88% sheet 迁移为独立页 | `DESIGN.md:48,106,179,182`；`CommentRow.kt:49-50,82-88`；`CommentSheet.kt:71-81,140-147` | 构造 20 行评论，预览与评论页均先显示 6 行并出现“展开”，展开后不撑破容器；检查置顶/UP 标签不是 `primary` 纯文本；从“查看全部”进入内容页，不再打开 sheet |
| P1 | 空态、错误态统一迁到 `BilumeStateMessage`，错误加 `liveRegion`；播放器错误面板移到控制层上方并避开自动隐藏控件；评论发送按钮加入 inline indicator | `DESIGN.md:180,197`；`VideoDetailContent.kt:541-545`；`VideoScreen.kt:735-774`；`PlayerPane.kt:479,511,1175-1204` | 断网、空评论、空推荐、播放失败四态截图结构一致；TalkBack 自动读出错误且焦点可到重试；错误面板不被进度条或 scrim 遮挡；发送中按钮内出现进度指示 |
| P1 | 建立手势隔离：先轴锁定再分派，播放器内横滑不切 pager；播放器上纵向拖动优先滚动页面；保留关闭整套手势的设置 | `DESIGN.md:113-116`；`docs/PRD.md:103`；`VideoScreen.kt:470-493`；`PlayerPane.kt:385-467` | 在播放器区域左右滑不切内容页；在播放器上竖滑优先滚动页面；关闭手势设置后左右上下拖动均不改变亮度、音量或进度；记录误触测试结果 |
| P1 | 未登录清晰度点击给出“登录后可选 1080P 及以上”一类提示与登录入口；字幕按钮改为语义明确的菜单入口，并在播放器内提供字号、位置入口 | `docs/PRD.md:100,104`；`DESIGN.md:183,200`；`PlayerPane.kt:885-919,953-999` | 未登录点高画质出现提示与可点入口，不出现无响应；读屏读字幕按钮为“字幕设置”，不读作“关闭字幕”；能从播放器直接调整字号与位置 |
| P1 | 弹幕设置改为分组容器，去掉逐行 28dp 嵌套卡片，列表行高至少 56dp；把“文字描边”改名为“文字阴影”或实现真正的描边 | `DESIGN.md:55,174,207`；`DanmakuSheets.kt:146-150,303-344` | 弹幕设置截图检查不出现卡片套卡片；每行高度 ≥56dp；开关文案与画面对应，开启后视觉表现与文案一致 |
| P2 | 跳过 pill 的 `bottom = 112dp` 改为跟随底栏实测高度，避免大字号下重叠；控件图标统一按 24dp 设计网格取形 | `DESIGN.md:199`；`PlayerPane.kt:627-636` | 系统字体放大到 200% 与 150% 时截图，跳过 pill 与底栏不重叠；计数与时间不截断 |
| P2 | 弹幕 Canvas 加 semantics 说明或从无障碍树剔除为装饰层；亮度手势首次从系统默认值起步，音量手势写系统媒体音量 | `DESIGN.md:197`；`docs/PRD.md:103`；`PlayerPane.kt:421-467`；`DanmakuOverlay.kt:189-228` | TalkBack 浏览播放器时不把弹幕 Canvas 读成空白节点；首次亮度拖动不跳 50%；音量手势改变系统音量条并保持应用内一致 |

---

## 5. 动态

动态页最大的差距是卡片容器三层嵌套（`surfaceContainerLow` 20dp → `surfaceContainerHigh` 16dp → `surfaceContainerHighest` 12dp），命中 DESIGN.md §8「卡片里套卡片」反模式；点赞/转发激活态只换文字色、不可点项与可点项同形、空态无行动按钮、骨架无 200ms 延迟，作为根页签缺少可见焦点。

证据路径约定：`dynamic/`、`bangumi/`、`messages/`、`profile/`、`login/`、`settings/` 分别指 `feature/<模块>/src/main/...` 下对应包目录，`designsystem/` 指 `core/designsystem`，`ui/` 指 `core/ui`。

### 5.1 空间与构成对比

| 部位 | 现状（数值+证据 路径:行号） | 规范目标（DESIGN.md/MD3E 数值+出处） | 优秀参考（Bilby/Orbit 等做法+出处） | 差距 |
|---|---|---|---|---|
| 卡片容器层级 | 外层 `BilumeCard` 为 `surfaceContainerLow`、`shapes.largeIncreased`(20dp)、padding 16dp；视频/文章块 `surfaceContainerHigh` 16dp、padding 12dp；转发引用块 `surfaceContainerHighest` 12dp、padding 12dp（`dynamic/DynamicCard.kt:75-77,292-294,385-386,448-449`） | §8 反模式「卡片里套卡片」；§5 卡片内不再套卡（`DESIGN.md:207,172`） | Bilby 全站零 `HorizontalDivider`，只用 `surfaceContainerLowest..Highest` 色阶与留白分层（`lane-bilby.md` §10，`docs/ui-style-guide.md` §2.3c） | **P0** 一条动态最多叠三层容器底，层级依赖三层嵌套色块，留白与缩进不承担分层。 |
| 嵌套圆角 | 外层 20dp、内块 16dp、引用块 12dp；外层 padding 16dp 时 16dp 内块同心值应约 4dp；嵌套图片每层再扣 `DynamicContentNestedInset = 24dp`（`dynamic/DynamicCard.kt:75-77,240-247`；`dynamic/DynamicImage.kt:124`） | §2 同心圆角按 padding 递减，不出现外层 28 内层 8 的乱配（`DESIGN.md:55`） | — | **P1** 20→16→12 的半径阶梯不随 12→16dp 内边距递减，内层边缘相对外层偏心。 |
| 页边距与阅读列 | Compact 16dp、其余 24dp；内容列上限 720dp 居中（`dynamic/DynamicScreen.kt:82,173,178`；`designsystem/BilumeWidthClass.kt:35-36`） | §2 页面水平边距 16/24dp；阅读内容 720dp 居中（`DESIGN.md:59,61`） | — | 符合。 |
| 列表间距 | contentPadding top 8dp、bottom 24dp；项间 12dp（`dynamic/DynamicScreen.kt:281-282`） | §2 列表项间距 12dp（`DESIGN.md:59`） | — | 符合。 |
| 卡片内边距 | 外层 16dp、内块 12dp（`dynamic/DynamicCard.kt:77,294,449`） | §2 卡片内边距 12–16dp（`DESIGN.md:59`） | — | **P2** 单看数值合规，两层叠加后最内文字相对卡片边缘缩进 28dp。 |
| 视频/文章块 | `shapes.large`(16dp)、`surfaceContainerHigh`、padding 12dp、16:10 封面 `shapes.medium`(12dp)；「视频」角标 `shapes.extraLarge`/`secondaryContainer`，时长角标 `shapes.medium`/`inverseSurface`（`dynamic/DynamicCard.kt:291-338,448-483`） | §5 视频卡 16:10 封面 `shapes.medium`，时长胶囊内缩 6dp（`DESIGN.md:172`） | Bilby 所有封面统一走 `Media` 入口，16:10 比例与源图一致（`lane-bilby.md` §11 第 6 条） | **P1** 内容块自带整块容器底，在卡片内形成第二层外壳。 |
| 转发引用块 | `shapes.large`(16dp)、`surfaceContainerHighest`、padding 12dp；引用头像 24dp；昵称 `titleSmallEmphasized`；时间 `labelSmall`（`dynamic/DynamicCard.kt:384-425`） | §2 元信息 `labelMedium`（`DESIGN.md:46`） | — | **P2** 12dp 内边距再叠 24dp 嵌套图片缩进；引用时间用 `labelSmall`，低于元信息档。 |
| 作者行 | minHeight 48dp、`shapes.medium` 裁剪；头像 40dp；昵称 `titleMediumEmphasized`；时间 `labelMedium`（`dynamic/DynamicCard.kt:121-160`） | §5 触控目标 ≥48dp；§2 元信息 `labelMedium`（`DESIGN.md:60,46`） | — | 符合；整行可点但未接焦点描边，见 5.2。 |
| 关注按钮 | minHeight 48dp、水平 padding 12dp；未关注 `FilledTonalButton`、已关注 `OutlinedButton`、`ButtonDefaults.shapes()`（`dynamic/DynamicCard.kt:180-206`） | §7 触控 ≥48dp；§5 次操作用 `FilledTonalButton`（`DESIGN.md:196,170`） | — | **P2** 尺寸与样式达标；M3 按钮未接 `bilumeFocusBorder`。 |
| 正文排版 | `ExpandableRichText` 默认 `bodyLarge`/`onSurface`；根级折叠 6 行、嵌套 3 行、纯文字嵌套 4 行（`dynamic/DynamicCard.kt:219,237,252,257`；`dynamic/DynamicText.kt:39-50`） | §2 正文 `bodyLarge`；评论长文超过 6 行给展开（`DESIGN.md:46,49`） | — | **P2** 同一页面存在 6/3/4 三套截断阈值，嵌套正文的可读行数无规范出处。 |
| 多图网格 | 列数 1/2/3/2/3（1/2/3/4–9 张），方形格间距 4dp，最多 9 张，`shapes.medium`（`dynamic/DynamicImage.kt:154-160,181-227`） | §2 4dp 基线，`space50` 可用（`DESIGN.md:59`） | — | **P2** 4dp 网格缝与 12/16dp 卡片内边距混在同一容器，留白节奏突变。 |
| 操作栏布局 | `FlowRow` 水平间距 4dp；可点项 `TextButton` minHeight 48dp、水平 padding 8dp、图标 24dp；计数 `labelMediumEmphasized` + tnum（`dynamic/DynamicCard.kt:526-575,594-628`） | §5 视频动作栏 5 项等宽，最小 48×64dp（`DESIGN.md:171`） | Bilby 五格动作栏 `ButtonGroup` 每格 `weight(1f)` 并 `animateWidth`（`lane-bilby.md` §3） | **P1** 只有 3 项且宽度随计数文字变化，各行操作栏位置对不齐。 |
| 操作栏颜色 | 选中项图标与文字改 `primary`，未选 `onSurfaceVariant`；非视频项点赞/转发 `onClick = null`，退化为不可点 `Row`（`dynamic/DynamicCard.kt:557-567,577-628`） | §4 点赞/收藏 `toggleable` 激活态 `secondaryContainer`/`onSecondaryContainer` + `stateDescription`；§5 视频动作栏同（`DESIGN.md:151,171`） | Bilby 选中态实心图标 + 容器色，写操作本地乐观更新（`lane-bilby.md` §3、§10） | **P0** 激活态借用 `primary` 主操作色，非视频项的点赞/转发外观可点却无点击能力。 |
| 图片查看器 | 全屏 `scrim`、`WindowInsets.safeDrawing`、右上圆形关闭键内缩 8dp；进入 fade + scale 0.92→1，退出 `fast` 档；Reduce Motion 150ms fade（`dynamic/DynamicScreen.kt:507-563`；`designsystem/BilumeMotion.kt:111`） | §4 Reduce Motion 位移/缩放改为约 150ms 淡入或 snap（`DESIGN.md:166`） | — | **P2** 动效降级正确；内容语义为「动态大图」、`Role.Image`，见 5.2。 |
| 骨架结构 | 3 张卡；头像 40dp 圆、两行文字条、16:10 图块；`BilumeSkeleton` 900ms 0.6↔1.0 alpha，Reduce Motion 静态（`dynamic/DynamicScreen.kt:437-500`；`designsystem/BilumeFeedback.kt:51-73`） | §4 900ms 克制脉动，Reduce Motion 静态（`DESIGN.md:164`） | — | 结构符合；缺 200ms 延迟与加载语义，见 5.2。 |
| 空/错态容器 | `StatusPage` → `BilumeStateMessage`：Empty 列最大宽 320dp、Error 360dp、页面 padding 24/32dp、Sunny 图标容器 80dp（`designsystem/BilumeStateMessage.kt:89-169`；`ui/StatusPage.kt:76-120`） | §5 空/错/离线 = 40dp 图标 + 标题 + 一句可行动文案 + 重试/行动按钮（`DESIGN.md:180`） | — | **P1** 无关注动态空态未传 `actionLabel`，只有标题与说明（`dynamic/DynamicScreen.kt:205-213`）。 |

### 5.2 人机交互逻辑对比

| 交互点 | 现状行为（证据） | 直觉/规范预期 | 优秀参考 | 差距 |
|---|---|---|---|---|
| 点赞/转发反馈 | `ActionCount` 用 `TextButton`，`selected` 只把图标、计数换成 `primary`；非视频项 `onClick = null` 且无 `stateDescription`（`dynamic/DynamicCard.kt:526-628,585-589`） | 可切换控件用 `toggleable`，选中态 `secondaryContainer`/`onSecondaryContainer`，读屏有 `stateDescription`（`DESIGN.md:151`） | Bilby 动作栏选中用实心图标 + 容器色，点赞/收藏本地乐观更新并失败回滚（`lane-bilby.md` §3、§10） | **P1** 状态只靠文字颜色；非视频项 TalkBack 读不到已点赞/已转发。 |
| 首屏加载 | `!state.initialized && refreshError == null` 直接渲染 `DynamicFeedSkeleton`，无 200ms 延迟（`dynamic/DynamicScreen.kt:195-196`） | 延迟 200ms 才显示指示器，防闪烁（`DESIGN.md:164`） | Bilby 加载 200ms 内不闪指示器（`lane-bilby.md` §7） | **P1** 缓存命中或快速返回时骨架一闪而过。 |
| 骨架读屏 | `DynamicFeedSkeleton` 无 `clearAndSetSemantics`/`contentDescription`（`dynamic/DynamicScreen.kt:437-446`） | 加载状态可读，TalkBack 读出正在加载（`DESIGN.md:197`） | 番剧、私信骨架均已设「正在加载」语义，可作本仓基准（`bangumi/BangumiScreen.kt:183-185`；`messages/MessagesScreen.kt:469-470`） | **P2** 同为骨架，动态缺加载描述。 |
| 空态行动 | 「还没有关注动态」空态只有 `title`、`description`、`icon`，无 `actionLabel`（`dynamic/DynamicScreen.kt:205-213`）；登录空态有「去登录」（182-194） | 空态提供可执行按钮（`DESIGN.md:180`） | — | **P1** 文案说关注 UP 主后会有更新，页面没有去搜索或发现 UP 主的入口。 |
| 刷新与加载更多 | 顶栏刷新在 `refreshing`/`loginRequired` 时禁用；列表非空才启用 `PullToRefreshBox`；末项可见触发 `onVisibleIndexChanged`；底部三态为失败重试、`BilumeLoading`、「没有更多动态了」（`dynamic/DynamicScreen.kt:166,262-277,310-336`） | 刷新与加载更多互斥，失败可就地重试（`DESIGN.md:180`） | — | 符合；底部失败重试复用 `BilumeButton` 未核对，标未验证。 |
| 错误 banner 重试 | banner 行 padding start 12/end 4/top 4/bottom 4dp，尾部 `TextButton("重试")` 未设最小高（`dynamic/DynamicScreen.kt:389-407`） | 触控目标 ≥48dp（`DESIGN.md:60,196`） | Bilby 最小触控 48×48dp，视觉可小但热区补足（`lane-bilby.md` §10） | **P0** `TextButton` 默认约 40dp（M3 默认值，未在本仓复核），重试热区不足。 |
| 焦点可见 | 作者行 `clickable`、图片 `clickable`、操作栏 `TextButton` 均未调用 `bilumeFocusBorder`（`dynamic/DynamicCard.kt:123-130,615-628`；`dynamic/DynamicImage.kt:91-102`） | 获焦绘制 2dp `primary` 描边，不改布局（`DESIGN.md:162`） | Orbit 统一用 `visionFocusBorder` 2dp primary 边框（`lane-refs.md` §2） | **P1** 键盘焦点落在这些元素上不可见。 |
| 键盘操作 | 模块源码检索不到 `FocusRequester`、`keyboard`、`onPreviewKeyEvent`、`BackHandler`（`lane-dynamic.md` §1.3、§6 grep 无命中） | 键盘完整可达，Tab 能走到全部交互元素（`DESIGN.md:196-197`） | Orbit 键盘模式自动请求焦点，最小高度 48dp（`lane-refs.md` §2） | **P1** 键盘模式无初始焦点与快捷键。 |
| 非视频项点击 | 点赞/转发行显示 24dp 图标与计数，`onClick = null`，`semantics(mergeDescendants)` 无点击动作（`dynamic/DynamicCard.kt:557-611`） | 不可点项与可点项在视觉、语义上可区分（`DESIGN.md:196`） | — | **P1** 外观与可点项相同，点击无任何反馈。 |
| 图片查看器 | 点击图片打开全屏 `Dialog`；关闭键、点图、系统返回均关闭；大图 `contentDescription = "动态大图"`，`onClick` 语义 `Role.Image`（`dynamic/DynamicScreen.kt:503-570`） | 可交互图片描述动作与序号，标签不写控件类型（`DESIGN.md:197`） | — | **P2** TalkBack 只读「动态大图」，与缩略图「动态图片 N」不连续。 |
| 错误 banner 一致性 | 动态 banner 单行 `"标题，描述"`、`bodyMedium`；番剧与私信为两行 `titleSmallEmphasized` + `bodySmall`，三处各写一份（`dynamic/DynamicScreen.kt:377-410`；`bangumi/BangumiScreen.kt:434-478`；`messages/MessageThreadScreen.kt:566-616`） | 共享组件结构统一（`DESIGN.md:180`） | Bilby 二级面板统一走 `PaneSheet` 的 `title/subheader/body/footer` 槽位（`lane-bilby.md` §2） | **P2** 同名 banner 三种结构与字号。 |
| 返回行为 | 根页签无返回；图片查看器由 `Dialog` `onDismissRequest` 与关闭按钮处理返回（`dynamic/DynamicScreen.kt:182-213,513-541`） | 根页无返回，浮层返回关闭浮层 | — | 符合。 |

### 5.3 视觉引导与轻重

`surfaceContainerLow` 外层上又叠 `surfaceContainerHigh` 视频块和 `surfaceContainerHighest` 转发块，视线先落在三块不同亮度的矩形边界，作者与正文退到第二落点。视频块 16:10 封面面积最大，权重合理；它自带 16dp 圆角、12dp 内边距，外层只留 16dp，两层边界同时可见，读起来像列表卡里又嵌了一张卡。操作栏选中态用 `primary` 给图标和数字上色，与页面主操作争夺颜色；非视频项的点赞/转发无点击能力却与可点项同形，视觉权重给错了对象。作者头 40dp 头像加 `titleMediumEmphasized` 昵称、`labelMedium` 时间在卡片顶部形成清楚起点，正文 `bodyLarge` 的层级成立。

### 5.4 改进建议

| 优先级 | 改进项 | 依据（规范/参考出处） | 验收方式 |
|---|---|---|---|
| P0 | 去掉视频/文章/转发块的内嵌容器底，卡片内只保留一层 `BilumeCard`；转发引用用缩进、间距与字重区分，不另铺 `surfaceContainerHighest` | `DESIGN.md:207,172,55` | 截图与语义树检查：一条动态内 `surfaceContainer*` 容器最多一层；圆角同心，不出现 20→16→12 阶梯。 |
| P0 | 点赞/转发改用 `toggleable` + `secondaryContainer`/`onSecondaryContainer` + `stateDescription`；非视频项要么同样可点，要么收起点赞/转发计数，不留不可点的可点外观 | `DESIGN.md:151,171`；`lane-bilby.md` §3 | TalkBack 读出已点赞/未点赞；选中态有容器底色；非视频项点击有状态变化或整项不显示。 |
| P0 | banner 重试 `TextButton` 设 `heightIn(min = 48.dp)`，行高随内容增长 | `DESIGN.md:60,196` | Compose 语义树节点高 ≥48dp；fontScale 200% 文本不重叠。 |
| P1 | 无关注动态空态补 `actionLabel`「去搜索」，接到搜索页路由 | `DESIGN.md:180` | 空态出现 Primary 按钮，点击进入搜索页；文案与按钮动作一致。 |
| P1 | 首屏骨架加 200ms 延迟门控，200ms 内数据返回不渲染骨架 | `DESIGN.md:164`；`lane-bilby.md` §7 | 假数据 150ms 返回无骨架闪烁；300ms 返回显示骨架。 |
| P1 | 作者行、图片、操作栏按钮接 `bilumeFocusBorder`；键盘模式给首屏可见元素初始焦点 | `DESIGN.md:162,196-196`；`lane-refs.md` §2 | Tab 逐项移动时 2dp primary 描边可见；语义树焦点顺序自顶向下。 |
| P1 | 点赞/转发操作栏由 `FlowRow` 改等宽布局，或给每个操作固定最小宽，消除计数跳动 | `DESIGN.md:171`；`lane-bilby.md` §3 | 计数从 99 到 9999 时操作栏各项位置不移动。 |
| P2 | 动态骨架补「正在加载动态」语义；嵌套正文统一一套折叠行数 | `DESIGN.md:197,48` | TalkBack 首屏读出加载描述；根级与嵌套截断阈值一致。 |
| P2 | 图片查看器 `contentDescription` 带序号与动作，揭示语义改为按钮；引用时间改 `labelMedium` | `DESIGN.md:197,46` | TalkBack 读「查看第 N 张动态图片」；引用时间样式为 `labelMedium`。 |
| P2 | 抽出共享错误 banner 组件，三 feature 统一两行结构与 `liveRegion` | `DESIGN.md:180`；`lane-bilby.md` §2 | 动态、番剧、私信 banner 复用同一可组合项，结构与字号一致。 |

跨页共性：三个 feature 源码均无 `FocusRequester`/`keyboard`/`BackHandler` 实现，M3 `TextButton` 等控件不走 `bilumeFocusBorder`；`TextButton` 触控低于 48dp 出现在动态 banner、私信失败气泡、番剧刷新 banner；错误 banner 三处各写一份；动态、番剧、私信首屏骨架均无 200ms 延迟（`lane-dynamic.md` §6）。

## 6. 番剧与私信

番剧与私信最大的差距是真实装配路径下 T26 门禁把所有内容页固定映射为 `StatusPageState.Error(canRetry = true)` 加必败重试，并把「接口待校验」「T26 契约冻结」这类内部工程词直接写给用户；番剧没有封面字段、全程占位，私信气泡手写圆角、固定 320dp 宽，feature 层直接调用实验 API `CircularWavyProgressIndicator`。

### 6.1 空间与构成对比

| 部位 | 现状（数值+证据 路径:行号） | 规范目标（DESIGN.md/MD3E 数值+出处） | 优秀参考（Bilby/Orbit 等做法+出处） | 差距 |
|---|---|---|---|---|
| T26 门禁映射 | 番剧列表、番剧详情、私信列表、会话页的 `GateUnavailable` 全部渲染 `StatusPageState.Error(canRetry = true)`，重试回调在同一配置下重复失败（`bangumi/BangumiScreen.kt:129-137`；`bangumi/BangumiDetailScreen.kt:136-145`；`messages/MessagesScreen.kt:196-203`；`messages/MessageThreadScreen.kt:249-266`） | §5 空/错/离线 = 标题 + 一句可行动文案 + 重试/行动按钮，行动必须可执行（`DESIGN.md:180`） | Bilby 空/错只陈述事实，不做导流（`lane-bilby.md` §10） | **P0** 页面以错误态占位且给必败重试，内容态在真实路径永远不可达。 |
| 门禁文案 | 标题「番剧接口待校验，暂不可用」、描述「稍后重试，或先到搜索页查找其他番剧」；「T26 契约冻结后自动启用，稍后重试或先使用其他功能」；列表头「时间表接口待校验，当前展示已配置剧集」（`bangumi/BangumiModels.kt:19-23`；`messages/MessagesModels.kt:25-26`；`bangumi/BangumiScreen.kt:242-267`） | §6 中文为主、动作开头、可行动，错误说明发生了什么与下一步（`DESIGN.md:188-190`） | Bilby 只写书面语动作，不用口语和内部流程词（`lane-bilby.md` §10）；Orbit 失败提示写实际值（`lane-refs.md` §2） | **P0** 内部里程碑词与端点状态直接暴露给用户，用户无法据文案采取动作。 |
| 番剧封面数据 | `BangumiItemUi` 只有 `seasonId/title/episodeLabel/statusLabel`，`BangumiDetailUi` 无 `coverUrl` 字段（`bangumi/BangumiModels.kt:27-32,75-84`） | §5 视频卡 16:10 封面，封面加载带 Referer 并统一 https（`DESIGN.md:172`） | Bilby 所有图片走统一 `Media` 入口补 Referer、协议与占位（`lane-bilby.md` §11 第 6 条、§10） | **P1** 封面数据缺失，列表、网格、详情、骨架都围绕占位搭建。 |
| 番剧封面占位 | `Surface(shapes.medium, surfaceContainerHigh, aspectRatio 16:10)` + 40dp `OndemandVideo` 图标，列表、网格、详情、骨架同一形态（`bangumi/BangumiScreen.kt:383-407`；`bangumi/BangumiDetailScreen.kt:261-278`） | §5 封面 16:10、`shapes.medium`(12dp)（`DESIGN.md:172`） | — | **P1** 大块 16:10 灰底加同款图标重复出现，占位灰块主导页面，标题被压住。 |
| 番剧卡片 | `BilumeCard` 默认 20dp 圆角、`surfaceContainerLow`、padding 12dp；行式封面宽 136dp、16:10；标题 `titleMediumEmphasized` 2 行；状态 `SemanticBadge` + 集数 `labelMedium`（`bangumi/BangumiScreen.kt:330-333,341-349,364-366,410-430`） | §5 列表左 136dp 封面；卡片内边距 12–16dp（`DESIGN.md:172,59`） | — | **P2** 136dp、8dp 纵向间距为页面硬编码，没有 token 出处。 |
| 番剧网格列数 | Compact 1 列、Medium 2 列、Expanded 及以上固定 3 列，内容最大宽 1280dp（`bangumi/BangumiScreen.kt:222,301`） | §3 断点由窗口宽度决定，Expanded 2 窗格、Large/XL 可 2–3（`lane-md3spec.md` §1.1） | Bilby 按最大格宽反算列数，不固定列数（`lane-bilby.md` §11 第 10 条） | **P2** XL 下 3 列每卡约 400dp 宽，信息密度偏低（`lane-dynamic.md` B-08，推断未截图）。 |
| 番剧详情头部 | 内容最大宽 840dp；Compact 满宽封面，非 Compact 240dp；标题 `headlineSmallEmphasized`；元信息 `labelLargeEmphasized` + tnum；简介 `bodyMedium` 固定 4 行省略无展开（`bangumi/BangumiDetailScreen.kt:185,237-250,285-326`） | §2 阅读内容 720dp 居中；长简介折叠，长文提供展开（`DESIGN.md:61,49`） | Bilby 简介展开用 `expandVertically` + `fadeIn` 原地展开，下方队列不卸载（`lane-bilby.md` §3） | **P2** 840dp、240dp、4 行省略均为硬编码，长简介无法查看全文。 |
| 剧集行 | 整行 `ToggleButton`，minHeight 48dp，padding 16×8dp；标题 `titleSmallEmphasized`；仅选中项写 `stateDescription = "当前剧集"`；已选中项点击得到 `checked=false` 但不触发回调（`bangumi/BangumiDetailScreen.kt:336-361`） | §7 整行可点合并语义并给 `stateDescription`；触控 ≥48dp（`DESIGN.md:197,196`） | Orbit 选集项聚焦同时改形状、3dp 边框与 `Role.RadioButton`（`lane-refs.md` §2）；catalog 连体组给每项 `Role.RadioButton`（`lane-refs.md` §6） | **P1** 播放动作挂在开关控件上，语义为复选，已选中点击被吞且无反馈。 |
| 番剧空态 | Empty 文案「去搜索页找到番剧」但不传 `actionLabel`（`bangumi/BangumiScreen.kt:139-146`；`bangumi/BangumiModels.kt:22`） | §5 空态需标题 + 可行动文案 + 行动按钮（`DESIGN.md:180`） | — | **P1** 文案承诺搜索入口，页面上只有静态文字。 |
| 私信双栏窗格 | 单栏最大宽 840dp；双栏最大宽 1280dp，左栏 Expanded 320dp、Large/XL 360dp，分栏间距 24dp（`messages/MessagesScreen.kt:259,277,284,299`） | MD3 固定窗格 Expanded 360dp、Large/XL 412dp，分栏 24dp（`lane-md3spec.md` §1.2；`DESIGN.md:59`） | Bilby 右栏宽夹 320–440dp、可拖拽并持久化（`lane-bilby.md` §3） | **P1** 左栏两侧硬编码宽度均小于 M3 固定窗格，且不可调。 |
| 会话行 | `BilumeCard` 20dp、padding 12dp；选中 `surfaceContainerHigh`、未选 `surfaceContainerLow`；头像 40dp；昵称 `titleMediumEmphasized`；时间 `labelSmall` + tnum；预览 `bodyMedium` 1 行；未读 M3 `Badge`，`stateDescription` 写「已选中，N 条未读」（`messages/MessagesScreen.kt:378-455`） | §2 元信息 `labelMedium`；§7 状态有非颜色提示（`DESIGN.md:46,196`） | — | **P1** 选中态只换底色，无 `Modifier.selected`/`selectable` 选中语义；时间 `labelSmall` 小于元信息档。 |
| 未读 Badge | M3 `Badge`，`labelSmall` + tnum，>99 显示「99+」，语义清空，由行 `stateDescription` 朗读未读数（`messages/MessagesScreen.kt:443-455,378-384`） | §5 未读只在「消息」导航项与会话列表用 M3 Badge 呈现真实未读（`DESIGN.md:181`） | — | 符合。 |
| 私信气泡 | 列最大宽写死 320dp；自己 `RoundedCornerShape(20,20,20,4)` + `primaryContainer`；对方 `(16,16,4,16)` + `surfaceContainerHighest`；正文 `bodyLarge`、padding 12×8dp（`messages/MessageThreadScreen.kt:469-505`） | §2 只用 `MaterialTheme.shapes` 与少量 `MaterialShapes`（`DESIGN.md:52`） | Bilby 面板容器与列表项均用 `MaterialTheme.shapes` token，不手写半径（`lane-bilby.md` §2） | **P1** 两套手写半径并存，自己气泡 20dp 顶角与对方 16dp 顶角不一致。 |
| 私信输入条 | `OutlinedTextField` 圆角 `shapes.extraLarge`(28dp)、`bodyLarge`、maxLines 4，未设 `keyboardOptions`/`keyboardActions`；发送 `FilledIconButton` 48dp、`bilumeFocusBorder`（`messages/MessageThreadScreen.kt:335-405`） | §7 键盘完整可达，触控 ≥48dp（`DESIGN.md:197,196`） | — | **P1** 输入框圆角 28dp 为全应用最大，IME 动作默认换行，不能从键盘发送。 |
| 发送中指示 | feature 页 `@OptIn(ExperimentalMaterial3ExpressiveApi)` 直接使用 `CircularWavyProgressIndicator`：按钮内 18dp、气泡下 16dp、stroke 2dp、`onSurfaceVariant`、透明 track（`messages/MessageThreadScreen.kt:25-27,334,388-395,509-514`） | §9 `LoadingIndicator` 仍属实验 API，只在 `core:designsystem` 内 `@OptIn` 封装，页面不直接引用（`DESIGN.md:237`） | catalog 波浪圆形指示器示例放 52dp、8dp 圆头描边；MD3 指出小尺寸下波浪不明显，小按钮用 flat（`lane-md3spec.md` §9.3；`lane-refs.md` §6） | **P0** 实验 API 泄漏到 feature 层；16/18dp 小尺寸波浪被描边宽度淹没。 |
| 失败气泡操作 | 气泡下「发送失败」`labelSmall` + `TextButton("重试")`、`TextButton("删除")`，水平 padding 8dp、垂直 0，未设最小高（`messages/MessageThreadScreen.kt:525-551`） | §7 触控 ≥48dp；§5 破坏性操作用 `OutlinedButton` + error 色（`DESIGN.md:196,170`） | Bilby 最小触控 48×48dp（`lane-bilby.md` §10） | **P0** 两个按钮均低于 48dp；删除是破坏性动作却用普通文字按钮。 |
| 门禁下的会话输入 | `GateUnavailable` 与 `Error` 分支包 `ThreadWithComposer`，输入条保留且可编辑、可点发送（`messages/MessageThreadScreen.kt:249-266,316-332`） | §5 错误态给出可行动路径，不保留必失败操作（`DESIGN.md:180`） | — | **P1** 用户可输入并发送，结果仍然失败，控件不反映不可用状态。 |
| 骨架与加载 | 番剧骨架 `clearAndSetSemantics("正在加载番剧")`，私信骨架「正在加载私信」；首屏无 200ms 延迟（`bangumi/BangumiScreen.kt:176-196`；`messages/MessagesScreen.kt:461-507`） | §4 延迟 200ms 才显示指示器（`DESIGN.md:164`） | Bilby 200ms 内不闪指示器（`lane-bilby.md` §7） | **P1** 骨架语义完整，但快速返回时会闪烁。 |

### 6.2 人机交互逻辑对比

| 交互点 | 现状行为（证据） | 直觉/规范预期 | 优秀参考 | 差距 |
|---|---|---|---|---|
| 门禁重试 | 番剧列表、番剧详情、私信列表的门禁态提供「重试」，点击调用同一 `onRetry`，未配置 seasonId 时重复失败（`bangumi/BangumiScreen.kt:129-137`；`bangumi/BangumiViewModel.kt:100-103`；`messages/MessagesScreen.kt:196-203`） | 重试按钮必须通向成功或改变状态（`DESIGN.md:180`） | — | **P0** 按钮承诺恢复，结果停在原错误态。 |
| 错误态下一步 | 门禁描述写「再试一次或到搜索页找其他番剧」，页面上只有重试按钮，没有去搜索页的动作（`bangumi/BangumiModels.kt:20`） | 文案提到的动作在页面上可执行（`DESIGN.md:180,188`） | — | **P1** 文案与可操作控件不对应。 |
| 空态行动 | 番剧空态、私信空态均无 `actionLabel`，文案分别写「去搜索页」「去视频页找到 UP 主」（`bangumi/BangumiScreen.kt:139-146`；`messages/MessagesScreen.kt:205-212`） | 空态给行动按钮（`DESIGN.md:180`） | — | **P1** 两处空态都不能一键到达文案所说的页面。 |
| 剧集选择 | `ToggleButton(checked = episode.selected, onCheckedChange = { checked -> if (checked) onClick() })`，未选中项点击播放，已选中项点击被吞，仅选中项带状态描述（`bangumi/BangumiDetailScreen.kt:336-345`） | 列表项点击执行单一动作，选中态由数据决定（`DESIGN.md:197`） | Orbit 选集项用 `Role.RadioButton` + `selected` + 3dp 边框 + 形状变化（`lane-refs.md` §2） | **P1** 开关语义与播放动作错配，重复点击无反馈。 |
| 剧集焦点 | `ToggleButton` 未走 `bilumeFocusBorder`（`bangumi/BangumiDetailScreen.kt:336-345`） | 键盘焦点可见（`DESIGN.md:162,196`） | Orbit `visionFocusBorder` 统一 2dp primary 边框（`lane-refs.md` §2） | **P1** 键盘选中剧集时看不到焦点。 |
| IME 与发送 | 会话输入框未设 `keyboardOptions`/`keyboardActions`，IME 动作为默认换行；进入会话不请求焦点（`messages/MessageThreadScreen.kt:368-376`） | 键盘能完成发送，键盘模式焦点落入输入框（`DESIGN.md:196-197`） | — | **P1** 键盘用户只能点击发送按钮，输入前需多按一次 Tab 或点屏。 |
| 自动滚动 | `LaunchedEffect(bubbles.size, lastBubble.key, state)` 调 `listState.animateScrollToItem(lastIndex)`，未判断 `rememberReduceMotion()`（`messages/MessageThreadScreen.kt:412-418`） | Reduce Motion 下位移改 150ms fade 或 snap（`DESIGN.md:166`） | Bilby 统一由主题 `LocalReducedMotion` 门控动画（`lane-bilby.md` §8） | **P2** 代码层没有显式降级，实际依赖 Compose 对系统动画缩放的处理，未真机验证。 |
| 双栏选中 | 双栏选中会话写入 `rememberSaveable`；点击行更新 `selectedSessionId` 并调 `openSession`；选中但线程未就绪时以 Loading 兜底（`messages/MessagesScreen.kt:119-155,290-321`） | 配置变化保留选中，切换不丢上下文 | — | 符合；选中项无 `Modifier.selected` 语义属性（`lane-dynamic.md` M-03）。 |
| 双栏选中语义 | 选中只有 `surfaceContainerLow`→`High` 底色变化，另在 `stateDescription` 写「已选中」（`messages/MessagesScreen.kt:386-395`） | 状态有非颜色提示，选中用语义属性（`DESIGN.md:196,197`） | — | **P2** 选中状态放在描述文本里，没有选中语义。 |
| 失败气泡操作 | 「重试」「删除」`TextButton` 垂直 padding 0、未设最小高（`messages/MessageThreadScreen.kt:532-551`） | 触控 ≥48dp，破坏性动作 `OutlinedButton` + error 色（`DESIGN.md:196,170`） | — | **P0** 按钮热区不足，重试与删除无视觉区分。 |
| 门禁会话输入 | 输入条在门禁和错误状态下保持可编辑、发送按钮可点（`messages/MessageThreadScreen.kt:249-266,316-332,368-383`） | 不可用状态下禁用或隐藏输入（`DESIGN.md:180`） | — | **P1** 输入与发送必然失败，状态与能力不符。 |
| 骨架与加载 | 番剧与私信首屏直接骨架，无 200ms 延迟；会话页加载用裸 `StatusPageState.Loading`，`BilumeLoading` 无语义（`bangumi/BangumiScreen.kt:128,176-196`；`messages/MessagesScreen.kt:183,461-507`；`messages/MessageThreadScreen.kt:241-244`；`designsystem/BilumeFeedback.kt:31-35`） | 延迟 200ms 显示；TalkBack 读加载描述（`DESIGN.md:164,197`） | Bilby 200ms 内不闪指示器（`lane-bilby.md` §7） | **P1** 首屏闪烁风险；会话加载对 TalkBack 无提示（代码层）。 |
| banner 一致性 | 番剧、私信刷新错误条与动态各写一份，结构与字体不一致（`bangumi/BangumiScreen.kt:434-478`；`messages/MessageThreadScreen.kt:566-616`；`dynamic/DynamicScreen.kt:377-410`） | 共享组件一致性（`DESIGN.md:180`） | Bilby 二级面板统一槽位（`lane-bilby.md` §2） | **P2** 同名组件三套实现。 |
| 返回 | 详情与会话顶栏返回按钮调 `onBack`，无 `BackHandler`；导航栈由外壳处理（`bangumi/BangumiDetailScreen.kt:121-123`；`messages/MessageThreadScreen.kt:161-167`） | 返回按层级回退 | — | 符合（外壳转场不在本 lane 范围，未验证）。 |

### 6.3 视觉引导与轻重

门禁页把 80dp Sunny 色块、40dp 图标、`titleLargeEmphasized` 标题和 Primary 重试按钮放在整屏中央，用户的第一眼全部落在一条内部接口错误上，番剧与私信的内容从未进入视野。番剧列表的 16:10 灰底封面加 40dp 图标在行式卡里占 136dp 宽，在网格卡里铺满整宽，连续几张下来，重复的灰块成为页面最重的面积，标题 `titleMediumEmphasized` 的层级被压住。会话行用 `surfaceContainerHigh` 与 `surfaceContainerLow` 区分选中，色差比正文标题小得多，选中位置在快速扫视时不够明确。私信气泡里 `primaryContainer` 是页面最重的颜色，自己发送的消息因此自然优先，权重合理；28dp 输入框圆角比 20dp 卡片还圆，视觉上把输入区抬成了第二个焦点。

### 6.4 改进建议

| 优先级 | 改进项 | 依据（规范/参考出处） | 验收方式 |
|---|---|---|---|
| P0 | 门禁态改为中性不可用提示或入口隐藏，移除 `Error` 图标与必败重试；用户文案删除「接口待校验」「T26」「契约冻结」「时间表接口」等工程词 | `DESIGN.md:180,188-190` | 装配路径下界面无 Error 图标、无重试按钮、无工程词；组件测试断言门禁文案与操作。 |
| P0 | 失败气泡「重试」「删除」设 48dp 最小高；删除改 `OutlinedButton` + `error` 色 | `DESIGN.md:170,196` | 语义树节点高 ≥48dp；截图删除按钮为描边 error 样式。 |
| P0 | `CircularWavyProgressIndicator` 收敛进 `core:designsystem` 封装，feature 移除 `@OptIn(ExperimentalMaterial3ExpressiveApi)`；按钮内小尺寸改用平面指示器或同色无 track 版本 | `DESIGN.md:237`；`lane-md3spec.md` §9.3 | `grep` feature 无 `CircularWavyProgressIndicator` 与实验 API 注解；指示器在按钮内仍可辨。 |
| P1 | `BangumiItemUi`、`BangumiDetailUi` 增加 `coverUrl`，通过统一图片组件加载，16:10、`shapes.medium`，加载中与失败占位同结构 | `DESIGN.md:172`；`lane-bilby.md` §11 第 6 条 | 真机或截图有真实封面；断网时回到统一占位；骨架与成卡结构一致。 |
| P1 | 番剧空态、私信空态补 `actionLabel`，分别导航到搜索页与视频页 | `DESIGN.md:180` | 空态出现主按钮，点击到达文案所述页面。 |
| P1 | 剧集行改为单一播放动作的列表项语义（`selectable` 或 `Role.Button`），选中项保留 `stateDescription "当前剧集"`，点击已选中项有明确反馈或不显示为开关 | `DESIGN.md:196`；`lane-refs.md` §2 | TalkBack 读出当前剧集；键盘可聚焦并播放任一剧集；重复点击已选中项有确定结果。 |
| P1 | 私信气泡圆角改为 `MaterialTheme.shapes` token，自己的与对方的气泡各定一个 token；320dp 最大宽改共享 token | `DESIGN.md:52` | `grep` 页面无 `RoundedCornerShape`；四角取自 shape token；宽屏与 fontScale 下气泡不溢出。 |
| P1 | 门禁与错误态下禁用输入条或整条隐藏 | `DESIGN.md:180` | 不可输入、发送按钮禁用；截图输入区呈不可用或不存在。 |
| P1 | 输入框设 `ImeAction.Send` + `keyboardActions`，键盘模式下进入会话请求输入焦点 | `DESIGN.md:196-197` | 软键盘回车发送草稿；键盘模式打开会话后焦点落在输入框。 |
| P1 | 私信双栏窗格宽改 Expanded 360dp、Large/XL 412dp 或提供可调宽；骨架补 200ms 延迟 | `lane-md3spec.md` §1.2；`DESIGN.md:164` | 840/1200/1600dp 窗口实测列宽符合档位；快速返回无骨架闪烁。 |
| P2 | 会话行时间、引用时间、失败状态文案升到 `labelMedium`，数字统一 tnum | `DESIGN.md:46` | 样式中无 `labelSmall` 元信息；时间数字等宽对齐。 |
| P2 | 会话列表选中态补 `Modifier.selected`/`selectable`；双栏左栏选中不靠 `stateDescription` 充当选中属性 | `DESIGN.md:196-197` | TalkBack 读出选中状态；语义树包含 selected 属性。 |
| P2 | 详情简介支持原地展开/收起；抽出共享错误 banner 组件 | `DESIGN.md:48`；`lane-bilby.md` §3 | 长简介展开不重置列表滚动；三 feature 复用同一 banner。 |

跨页共性：同第 5 章列出的零键盘实现、`TextButton` 低于 48dp、banner 各写一份、骨架无 200ms 延迟；本章另有私信独有的实验 API 直调，以及番剧与私信共有的门禁错误映射和工程文案（`lane-dynamic.md` §6）。

## 7. 我的与登录

我的与登录最大的差距是登录页缺少注册与忘记密码入口，游客页主按钮却写「登录 / 注册」，同时三个登录方式 Tab 在 fontScale 200% 下截断；游客 2×2 服务卡不等高、二维码切换高度跳变、国家码控件自造、`Color.White` 绕过 `FixedColors`、`SubmitButton` 未复用 `BilumeButton` 叠加在同一流程。

### 7.1 空间与构成对比

| 部位 | 现状（数值+证据 路径:行号） | 规范目标（DESIGN.md/MD3E 数值+出处） | 优秀参考（Bilby/Orbit 等做法+出处） | 差距 |
|---|---|---|---|---|
| 游客账号卡内边距 | `BilumeCard` padding 20dp，`shapes.largeIncreased`，`surfaceContainerLow`（`profile/ProfileScreen.kt:325-329`） | §2 卡片内边距 12–16dp（`DESIGN.md:59`） | — | **P2** 20dp 超出规范上限，与下方 16dp 服务卡不等边。 |
| 游客 2×2 服务卡 | 两行独立 `Row`，每行两张 `weight(1f)`，行内与行间 12dp；无等高约束（`profile/ProfileScreen.kt:391-431`） | §7 字体缩放 200% 不截断、不重叠（`DESIGN.md:199`） | — | **P1** fontScale≥1.3 标签换行后同行两卡高度不等。 |
| 服务卡图标尺度 | 图标块 40dp、图标 22dp（`profile/ProfileScreen.kt:446-461`） | §5 设置分区图标块 32dp、图标 18dp（`DESIGN.md:174`） | — | **P2** 服务入口与设置分区两套图标尺度，无共享 token。 |
| 游客页排版骨架 | 页边距 16/24dp；内容最大宽 720dp；top 8dp、bottom 24dp；区块间距 24dp（`profile/ProfileScreen.kt:297-306`） | §2 页面边距 16/24dp、组间 24dp、阅读内容 720dp（`DESIGN.md:59,61`） | — | 符合。 |
| 账号卡内容 | 64dp 圆形头像 `primaryContainer`、36dp 图标；标题 `titleLargeEmphasized`；副标题 `bodyMedium`；主按钮 `BilumeButton Primary` min 48dp、实测 339×48dp（`profile/ProfileScreen.kt:336-376`） | §5 主操作 `FilledButton`，触控 ≥48dp（`DESIGN.md:170,60`） | — | 符合。 |
| 顶栏设置图标 | `IconButton` 24dp 图标；无障碍树节点 40×40dp（`profile/ProfileScreen.kt:246-250`；`docs/audit-2026-12-23/ui-profile.xml` 节点 2） | §7 触控目标 ≥48dp（`DESIGN.md:196`） | Bilby 最小触控 48×48dp，图标可小但热区补足（`lane-bilby.md` §10） | **P0** 无障碍树节点仅 40×40dp；M3 热区扩展未在真机复核。 |
| 已登录双栏 | `widthClass != Compact && != Medium` 起双栏；容器最大宽 1320dp，左栏 300dp，右栏最大 960dp（`profile/ProfileScreen.kt:473-503,557-571,612-616`） | MD3 Expanded 起 2 窗格，固定窗格 360/412dp，导航 rail collapsed 80dp（`lane-md3spec.md` §1.2、§2.2） | myBV 平板设置左列 380dp、右栏圆角 28 分栏（`lane-refs.md` §4） | **P1** 300dp 自造侧栏与设置页 264dp 并存，均不对应 M3 rail。 |
| 侧栏导航 | 三段 `SegmentedListItem`，min 48dp，`segmentedShapes(index,count)`，列间距 `ListItemDefaults.SegmentedGap`（`profile/ProfileScreen.kt:654-688`） | MD3 rail 选中指示器 56×32dp、项高 56dp、选中至少两重提示（`lane-md3spec.md` §2.2；§2.3） | Bilby ≥600dp 改用 80dp 精简 `NavigationRail`（`lane-bilby.md` §7） | **P2** 选中只体现在 `selected` 参数，视觉无 M3 rail 指示器规格。 |
| 顶栏退出入口 | Compact 顶栏溢出菜单「退出登录」，菜单 min 宽 160dp、`shapes.large`、项 min 48dp；Expanded 侧栏常驻 Destructive「退出登录」（`profile/ProfileScreen.kt:246-279,579-598`） | §5 顶栏与侧栏操作一致性 | — | **P2** 同一破坏性动作在两种布局的入口位置与视觉语言不一致。 |
| 登录页布局 | 水平边距 16/24dp；Compact 单栏最大 420dp；宽屏 `Row` 最大 1120dp、品牌区 + 卡宽 46% 夹 320–420dp、间距 32/48dp（`login/LoginScreen.kt:274-320`） | MD3 split-pane 两窗格默认 50%，避免自定义宽度（`lane-md3spec.md` §1.2） | Bilby 右栏宽 320–440dp 可拖拽持久化（`lane-bilby.md` §3） | **P2** 420/1120/46% 均为硬编码，宽屏卡宽随窗口比例漂移。 |
| 登录方式切换 | `BilumeChoiceToggleGroup`：`Row` 间距 8dp、每项 `weight(1f)`、`ToggleButton`、`labelLargeEmphasized`、`maxLines = 1` + ellipsis（`login/LoginScreen.kt:370-373`；`designsystem/BilumeToggle.kt:44-61`） | §7 字体缩放 200% 不截断关键信息（`DESIGN.md:199`）；按钮标签不截断不换行（`lane-md3spec.md` §9.4） | — | **P0** 200% 字号下「扫码登录 / 密码登录 / 短信登录」会截断。 |
| 二维码容器 | `widthIn(max = 240dp)`、`aspectRatio(1f)`、`shapes.extraLarge`、硬编码 `Color.White`（`login/LoginScreen.kt:449-455`） | §2 固定色集中为 `FixedColors`，二维码白底黑码加 4 模块静区（`DESIGN.md:39`） | Bilby 把 QR 底、媒体遮罩等固定色隔离在固定色表（`lane-bilby.md` §11 第 5 条） | **P1** 颜色正确但绕开集中表，主题或固定色表变更时遗漏。 |
| 二维码状态布局 | `QrLoading` 固定 `heightIn(min = 260dp)`；`QrReady` 含 240dp 图、状态文案、链接、复制/打开按钮；状态切换不在 `AnimatedContent` 内，只有 Tab 用了 `AnimatedContent`（`login/LoginScreen.kt:379-397,437-561`） | §4 用 skeleton/稳定占位，状态切换不跳动（`DESIGN.md:167`） | — | **P1** 加载、就绪、过期三种状态高度不同，切换瞬间卡片高度跳变。 |
| 表单输入框 | `OutlinedTextField` 圆角 `shapes.extraLarge`(28dp)、容器 `surfaceContainerHigh`，密码错误时密码与账号两个输入框同时标红（`login/LoginScreen.kt:615-667,634,641`） | §6 错误说明发生了什么与下一步；`error` 只给错误（`DESIGN.md:38,190`） | — | **P2** 两个字段同时报错，用户无法判断是账号还是密码出错。 |
| 国家码选择 | `OutlinedButton` min 56dp、`shapes.extraLarge`、`surfaceContainerHigh` + `DropdownMenu` min 宽 240dp、项 48dp；无 `menuAnchor` 语义（`login/LoginScreen.kt:781-835`） | MD3 下拉用 `ExposedDropdownMenuBox`；同仓设置页已用该组件（`settings/SettingsComponents.kt:282-341`） | — | **P1** 自造下拉与设置页下拉两套外观与语义，TalkBack 无菜单锚点。 |
| 提交按钮 | 手写 `Button`，min 高 56dp、`ButtonDefaults.shapes()`、contentPadding 24/12dp，提交中内嵌 18dp `LoadingIndicator` + `labelLargeEmphasized`（`login/LoginScreen.kt:885-915`） | §5 主操作 `FilledButton`；`BilumeButton` 统一形状与焦点能力（`DESIGN.md:170`） | — | **P1** 未复用 `BilumeButton`，焦点描边与后续按钮能力无法统一获得。 |
| 身份区数字 | UID 用 `labelMedium`，未设 tabular figures（`profile/ProfileScreen.kt:751-754`）；仅时长胶囊有 `tnum`（`profile/ProfileTabContent.kt:944`） | §2 数字用 tabular figures（`DESIGN.md:47`） | — | **P2** UID 数字宽度随内容变化。 |
| 确认对话框 | 退出/清空 `AlertDialog`，`extraLarge`、`surfaceContainerHigh`；标题 `headlineSmallEmphasized`、正文 `bodyMedium`；确认 Destructive，取消 `TextButton` min 48dp（`profile/ProfileScreen.kt:814-858,864-905`） | MD3 容器 `surfaceContainerHigh`，最多 2 个操作，确认可禁用、dismiss 不禁用（`lane-md3spec.md` §9.5） | — | 符合。 |

### 7.2 人机交互逻辑对比

| 交互点 | 现状行为（证据） | 直觉/规范预期 | 优秀参考 | 差距 |
|---|---|---|---|---|
| 注册入口 | 游客主按钮写「登录 / 注册」（`profile/ProfileScreen.kt:371`）；登录页全文无注册、忘记密码入口（`lane-profile.md` §4 检索 `注册`/`忘记` 无命中） | 按钮承诺的动作在流程中存在（`DESIGN.md:188`） | — | **P0** 点「登录 / 注册」只到登录表单，无注册与找回密码路径。 |
| 登录方式 Tab | 三项等宽、`maxLines = 1`、ellipsis（`designsystem/BilumeToggle.kt:50-58`） | 200% 字号不截断关键信息（`DESIGN.md:199`） | — | **P0** 200% 字号下三项标签截断，关键选择不可读。 |
| 设置图标触控 | 顶栏设置按钮语义节点 40×40dp（`docs/audit-2026-12-23/ui-profile.xml` 节点 2） | 触控目标 ≥48dp（`DESIGN.md:196`） | Bilby 视觉可小、热区补足 48dp（`lane-bilby.md` §10） | **P0** 语义节点尺寸低于 48dp，真机热区需复核。 |
| 服务卡高度 | 两行 `Row` 无 `IntrinsicSize`、无等高约束（`profile/ProfileScreen.kt:391-431`） | 同行卡片高度一致，字号放大不破版（`DESIGN.md:199`） | — | **P1** fontScale≥1.3 时同行服务卡高低不齐。 |
| 二维码切换 | 加载态固定 260dp，就绪态由 240dp 图与外部元素撑开，切换无过渡容器（`login/LoginScreen.kt:543-611`） | 用稳定占位与 Crossfade 保持布局稳定（`DESIGN.md:167`） | — | **P1** 扫码成功、过期、刷新时卡片高度跳变。 |
| 国家码下拉 | `OutlinedButton` + `DropdownMenu`，无 `menuAnchor` 语义（`login/LoginScreen.kt:781-835`） | 使用 M3 `ExposedDropdownMenuBox`，与设置页同一类控件一致（`settings/SettingsComponents.kt:282-341`） | — | **P1** 登录页与设置页两套下拉，TalkBack 语义与外观不一致。 |
| 收藏夹子层返回 | 收藏夹进入后同一 tab 内切换，仅返回头 `BilumeIconButton` 调 `onFolderBack`；页面无 `BackHandler`（`profile/ProfileTabContent.kt:402-406`；`lane-profile.md` §3） | 系统返回回到子层上一级，而非退出整页 | — | **P1** 在收藏夹内按系统返回会退出到外层导航，无法回到收藏夹列表。 |
| 密码错误定位 | `isError = form.error != null` 同时作用于账号与密码输入框（`login/LoginScreen.kt:634,641`） | 错误只标对应字段，文案说明下一步（`DESIGN.md:38,190`） | — | **P2** 两个输入框同时标红，用户不知道改哪项。 |
| 验证码按钮顺序 | 全宽「获取验证码」放在验证码输入框下方（`login/LoginScreen.kt:726-735`） | 验证码输入与获取按钮相邻，先获取后填写 | — | **P2** 按钮视觉顺序与填写顺序相反。 |
| 删除撤销一致性 | 历史删除立即提交，成功 toast「已删除」，无撤销；稍后再看移出带「撤销」snackbar（`profile/ProfileViewModel.kt:464-475,1016-1018`；`profile/ProfileScreen.kt:138-144`） | 同类破坏性操作给同等撤销能力 | — | **P2** 两个列表的删除行为不对称。 |
| 二维码链接与外链 | 仅 https 且主机为 `passport.bilibili.com`、`account.bilibili.com` 时显示「在浏览器打开」；支持复制链接与刷新/重试（`login/LoginUrlPolicy.kt:14-30`；`login/LoginScreen.kt:485-517,563-611`） | 外链只打开受信域名，过期可刷新 | — | 符合。 |
| 表单键盘 | 账号/手机号 `ImeAction.Next`，密码/验证码 `ImeAction.Done` 提交并清焦点；提交中禁用输入与按钮（`login/LoginScreen.kt:629-660,736-744`；`login/LoginScreen.kt:621,638,700,714`） | IME 动作推进并提交，提交中防重复 | — | 符合。 |
| Tab 切换状态 | `onTabSelected` 清空 `securityChallenge`，切换登录方式后需要重走安全验证（`login/LoginViewModel.kt:123`） | 切换方式保留或明确提示已重置 | — | **P2** 用户在验证框弹出时误切方式会丢失验证进度。 |
| 标题层级 | Compact 顶栏标题「登录」与品牌头「登录哔哩哔哩」重复（`login/LoginScreen.kt:235,330-333`） | 页面同一信息不重复表达（`lane-md3spec.md` §3 顶栏规则） | — | **P2** 首屏顶部出现两遍登录标题。 |

### 7.3 视觉引导与轻重

游客页第一眼落在 64dp 头像、`titleLargeEmphasized` 「登录 Bilume」和 339×48dp 全宽主按钮上，层级正确；下方四张同权重服务卡与「我的服务」标题同处一屏，「设置」与「观看历史」的视觉权重相同，设置入口在卡片区重复了顶栏图标一次。登录页 Compact 顶栏「登录」压在品牌头「登录哔哩哔哩」上方，两行大标题占掉卡片上方空间；卡片内三 Tab 每项等宽，选中态只有容器色，二维码区 `Color.White` 在深色主题下成为卡片里唯一的纯白块，视线先于标题被吸走。二维码状态文本在非等待态使用 `primary`，同一张卡里与唯一主按钮争主色，提示语权重高于它承担的信息量。服务卡 40dp 图标块与设置页 32dp 分区图标两种尺度并存，进入不同页面时同类入口的视觉分量不同。

### 7.4 改进建议

| 优先级 | 改进项 | 依据（规范/参考出处） | 验收方式 |
|---|---|---|---|
| P0 | 登录页补「注册」「忘记密码」入口，或把游客页主按钮文案改成与现有流程一致的「登录」 | `profile/ProfileScreen.kt:371`；`DESIGN.md:188` | 游客页按钮文案对应的每个动作都能在登录页找到入口；两条路径各有可点控件。 |
| P0 | 登录方式三 Tab 允许换行或不强制等宽，超长标签不截断 | `DESIGN.md:199`；`lane-md3spec.md` §9.4 | fontScale 200% 下三项标签完整显示、不重叠；320dp 窄屏可用。 |
| P0 | 顶栏设置图标触控热区补到 48×48dp（用 `BilumeIconButton` 或最小交互尺寸），并在真机核对 | `DESIGN.md:196`；`lane-bilby.md` §10 | 无障碍树节点 ≥48×48dp；真机点击边缘区域可命中。 |
| P1 | 游客 2×2 服务卡改等高布局（同行 `IntrinsicSize.Min` 或统一网格），标签允许 2 行 | `DESIGN.md:199` | fontScale 1.3 与 2.0 下同行卡片上下边缘对齐。 |
| P1 | 二维码加载、就绪、过期三态放同一 `AnimatedContent`，容器保留稳定最小高度，切换不改变卡片高度 | `DESIGN.md:167` | 状态切换录屏逐帧高度不变；长状态文案不撑破容器。 |
| P1 | `Color.White` 收进 `FixedColors`，二维码容器引用固定色 token | `DESIGN.md:39`；`lane-bilby.md` §11 第 5 条 | `grep` feature 无 `Color.White`；固定色表含二维码白底。 |
| P1 | `SubmitButton` 改用 `BilumeButton`，保留 18dp 内嵌进度与禁用逻辑 | `DESIGN.md:170` | 登录页无手写 `Button`；键盘焦点出现 2dp primary 描边；按下形状 morph 与全站一致。 |
| P1 | 国家码选择改用 `ExposedDropdownMenuBox`，与设置页下拉同一组件与语义 | `settings/SettingsComponents.kt:282-341` | 两页下拉外观一致；TalkBack 读出菜单锚点与当前国家码。 |
| P1 | 收藏夹子层加 `BackHandler`，系统返回回到收藏夹列表，再返回才退出页面 | `lane-profile.md` §3 | 收藏夹内按系统返回先回列表；返回头按钮与系统返回结果一致。 |
| P2 | UID、时长、验证码倒计时等数字统一加 `tnum` | `DESIGN.md:47` | 样式检索所有数字文本均带 tabular figures。 |
| P2 | 密码错误只标对应字段；登录方式切换弹框流程保留或提示验证已重置 | `DESIGN.md:38,190` | 仅错误字段标红并读屏；切换 Tab 时验证进度有明确状态。 |
| P2 | 登录页 Compact 去掉重复的顶栏或品牌标题；验证码按钮与输入框同行或上下顺序符合先获取后填写 | `lane-md3spec.md` §3 | 首屏只有一个登录标题；验证码输入与获取按钮的视觉顺序与操作顺序一致。 |

跨页共性：本章的问题集中在登录表单、游客服务卡与 profile 子层；零键盘实现、按钮/图标焦点描边与 TextButton 触控问题同第 5 章（`lane-dynamic.md` §6）。登录页国家码下拉与设置页下拉的两套实现跨第 7、8 两章。

## 8. 设置

设置最大的差距是双栏用自造 264dp 导航列代替 M3 rail/drawer，右栏直接渲染分区内容而缺 `SettingsSectionTitle`，叠加 `SettingsGroup` 4dp 内边距、56dp 行高四套重复定义、`AboutDialog` 长文本不可滚动，以及滑块与胶囊的触控和语义不完整。

### 8.1 空间与构成对比

| 部位 | 现状（数值+证据 路径:行号） | 规范目标（DESIGN.md/MD3E 数值+出处） | 优秀参考（Bilby/Orbit 等做法+出处） | 差距 |
|---|---|---|---|---|
| 双栏导航列 | 自造 `LazyColumn` 宽 264dp，6 个 `SettingsNavigationItem`（`Surface(onClick)`、min 48dp、`largeIncreased`、选中 `secondaryContainer`/`onSecondaryContainer`、padding 16/12dp、图文间距 12dp、`titleMediumEmphasized`）（`settings/SettingsScreen.kt:57,216,255-292`） | MD3 rail collapsed 80dp、flexible 220–360dp，选中指示器 56×32dp、目标横跨 rail 全宽、选中至少两重提示（`lane-md3spec.md` §2.2、§2.3）；Bilby ≥600dp 用 80dp rail（`lane-bilby.md` §7） | myBV 平板设置左列 380dp、右栏圆角 28 分栏（`lane-refs.md` §4） | **P1** 自造导航列不对应 rail/drawer 宽度与指示器规格，也没有导航层语义。 |
| 双栏右栏标题 | 右栏 `LazyColumn` 首项直接渲染 `SettingsSectionContent`，没有 `SettingsSectionTitle`（`settings/SettingsScreen.kt:226-236`） | §5 设置分组用 `SettingsSectionTitle`（32dp 图标块 + 18dp 图标）与 `SettingsRow`（`DESIGN.md:174`） | — | **P1** 宽屏下当前分区缺标题、图标与定位信息，单栏与双栏首项不一致。 |
| 单栏结构 | 6 个条目的 `LazyColumn`，每条 `SettingsSectionTitle` + `SettingsSectionContent`，列内 8dp，页面边距 16/24dp，区块间距 24dp，底部留白 24dp（`settings/SettingsScreen.kt:160-190`） | §2 页面边距 16/24dp，组间 24dp（`DESIGN.md:59`） | — | 符合。 |
| 阅读宽度 | 单栏与双栏右栏最大宽 720dp（`settings/SettingsScreen.kt:56,213`） | §2 阅读内容 720dp 居中（`DESIGN.md:61`） | Bilby 长文、媒体、网格按语义分别设宽（`lane-bilby.md` §11 第 1 条） | 符合。 |
| 分区图标块 | `SettingsSectionTitle`：32dp 图标块 `shapes.medium` + `secondaryContainer`、图标 18dp、间距 12dp、`titleMediumEmphasized`（`settings/SettingsComponents.kt:81-107`） | §5 列出 6 个分区图标与 32dp 图标块（`DESIGN.md:174`） | — | 符合。 |
| SettingsGroup 内边距 | `BilumeCard` 默认 `surfaceContainerLow`、`largeIncreased`，`contentPadding = 4dp`，行间 2dp（`settings/SettingsComponents.kt:64-78`） | §2 卡片内边距 12–16dp（`DESIGN.md:59`） | — | **P1** 卡片内边距仅 4dp，靠行内 12dp padding 补到 16dp，容器 token 名不副实。 |
| 行高 token | `SettingsRow` min 56dp、padding 水平 12/垂直 10dp；`SettingsSegmentedItem`、`SettingsDropdownItem`、`SettingsSliderItem`、`SettingsEntryEditorItem` 各自重复 `heightIn(min = 56.dp)` 与 12/10dp padding（`settings/SettingsComponents.kt:132-152,247-266,272-341,346-404,467-601`） | §5 `SettingsRow` 最小高 56dp、垂直 padding 10dp（`DESIGN.md:174`） | — | **P2** 一个行高规格四份拷贝，改一处易漏其余。 |
| 开关行 | 整行 `toggleable(role = Switch)`，尾部 `Switch(onCheckedChange = null)`（`settings/SettingsComponents.kt:174-196`） | §5 整行可点用 `selectable/toggleable` 合并语义（`DESIGN.md:174`） | — | 符合。 |
| 下拉行 | `ExposedDropdownMenuBox` + 只读 `OutlinedTextField`，`shapes.extraLarge`、`surfaceContainerHigh`、`bodyLargeEmphasized`；菜单 `shapes.large`、项 min 48dp（`settings/SettingsComponents.kt:272-341`） | MD3 下拉菜单与文本字段标准组合（`lane-md3spec.md` §9.5 通用项） | Bilby 菜单统一走组件契约（`lane-bilby.md` §2） | **P2** 输入框 28dp 圆角比所在卡片 20dp 更圆，同一行两套圆角。 |
| 滑块行 | `SliderState(value, steps, range)`；标题与数值一行 `labelLargeEmphasized`；`Slider` 仅 `contentDescription = label`（`settings/SettingsComponents.kt:346-404`） | §7 进度条提供可读值（`DESIGN.md:197`）；MD3 Slider 数值标签容器 44×48dp（`lane-md3spec.md` §9.5） | — | **P2** TalkBack 只读标签，不读范围与步进；没有步长说明。 |
| 可选胶囊 | `ToggleButton`，水平 padding 16dp、`labelLargeEmphasized`、单行，未显式设最小高（`settings/SettingsComponents.kt:406-424`） | §7 触控目标 ≥48dp（`DESIGN.md:196`）；MD3 Toggle 按钮按组件默认值（`lane-md3spec.md` §9.4） | Bilby 最小触控 48×48dp（`lane-bilby.md` §10） | **P1** 未显式设 48dp，实际高度依赖 M3 默认，未在真机或语义树核对。 |
| 可移除胶囊 | `Surface(onClick)`、`shapes.small`、`surfaceContainerHighest`、min 48dp、padding start 12/end 8dp；关闭图标 18dp 带「移除 $label」描述（`settings/SettingsComponents.kt:427-460`） | §7 触控 ≥48dp、图标旁有文字时描述归整（`DESIGN.md:196,197`） | — | **P2** 尺寸达标；胶囊 `shapes.small` 与同页可选胶囊 `ToggleButton` 的圆角不统一，两种胶囊并存。 |
| 横向滚动胶囊 | 弹幕类型屏蔽、自动跳过分类用 `Row.horizontalScroll`，没有滚动指示（`settings/SettingsSections.kt:349-357,492-499`） | §5 chip 用 `FilterChip` 分类筛选（`DESIGN.md:175`） | — | **P2** 横向列表可发现性低，右侧隐藏项无提示。 |
| 关于对话框 | `AboutDialog`：`AlertDialog`、`extraLarge`、`surfaceContainerHigh`，正文 `Text` 纯文本无滚动容器（`settings/SettingsSections.kt:804-837,819-828`） | MD3 Dialog 内容尽量不滚，必须滚时标题顶置、按钮底置（`lane-md3spec.md` §9.5）；§4 用 skeleton/稳定结构（`DESIGN.md:167`） | Bilby 面板主体 `weight(1f)` 独立滚动，footer 粘底（`lane-bilby.md` §2） | **P1** 许可证与依赖声明文本会溢出或被裁切，用户无法读全文。 |
| 清除缓存动作行 | 每个 `CacheClearTarget` 一行动作行，trailing 用 Delete 图标而非 Chevron；重置默认设置走组下方 Destructive 按钮 + 确认框（`settings/SettingsSections.kt:642-670`） | §5 破坏性操作 `OutlinedButton` + error 色，确认类走对话框（`DESIGN.md:170`） | — | **P2** 动作行尾图标语义不统一，删除用图标而非统一动作行图形。 |
| 骨架 | 3 组：标题条 20dp 高（35% 宽）+ 两行 64dp；`semantics(mergeDescendants)` 含「正在读取设置」（`settings/SettingsScreen.kt:296-322`） | §4 skeleton 保持布局稳定（`DESIGN.md:167`）；§7 加载状态可读（`DESIGN.md:196`） | — | 结构符合；200ms 延迟未在本 lane 核对，标未验证。 |
| 页顶栏 | `BilumeMediumFlexibleTopAppBar("设置", onNavigationClick = onBack)`，底部 `BilumeSnackbarHost`（`settings/SettingsScreen.kt:101-148`） | §5 除首页外根页用 `BilumeMediumFlexibleTopAppBar`（`DESIGN.md:170`） | — | 符合。 |

### 8.2 人机交互逻辑对比

| 交互点 | 现状行为（证据） | 直觉/规范预期 | 优秀参考 | 差距 |
|---|---|---|---|---|
| 关于对话框滚动 | 正文 `Text` 无 `verticalScroll`，长文本在 `AlertDialog` 文本槽内溢出（`settings/SettingsSections.kt:819-828`） | 长内容可滚动阅读，按钮保持可见（`lane-md3spec.md` §9.5；`lane-bilby.md` §2） | Bilby 面板主体 `weight(1f)` 滚动，`footer` 固定（`lane-bilby.md` §2） | **P1** 长许可证文本被裁切，无法读完。 |
| 双栏导航语义 | 导航项为 `Surface(onClick)`，选中只改容器色；无 rail 的选中指示器与 Tab/方向键语义说明（`settings/SettingsScreen.kt:255-292`） | 导航项提供导航语义与选中态，选中至少两重提示（`lane-md3spec.md` §2.2、§2.3） | Bilby 宽屏 `NavigationRail` 80dp（`lane-bilby.md` §7）；catalog 宽 rail 折叠态给 `stateDescription`（`lane-refs.md` §6） | **P1** 读屏只读出可点击项，选中状态与导航层级不明确。 |
| 可选胶囊触控 | `SettingsSelectableChip` 只设 `contentPadding(16, 0)`，未设 min 高（`settings/SettingsComponents.kt:406-424`） | 触控目标 ≥48dp（`DESIGN.md:196`） | Bilby 最小触控 48×48dp（`lane-bilby.md` §10） | **P1** 高度依赖 `ToggleButton` 默认值，需在语义树与真机核对。 |
| 滑块语义 | 只传 `contentDescription = label`；数值变化由 TalkBack 读当前值，读不到范围与步进（`settings/SettingsComponents.kt:383-392`） | 进度条提供可读值与范围，设置项说明步进（`DESIGN.md:197`） | — | **P2** 字幕字号、弹幕速度等滑块无法通过读屏判断可选范围。 |
| 滑块提交 | 拖动只更新本地 `SliderState`，`onValueChangeFinished` 提交；保存失败或 revision 变化时按 `syncKey` 回弹（`settings/SettingsComponents.kt:358-393`；`settings/SettingsUiState.kt:17-25`） | 拖动即时预览、松手提交，失败回滚 | — | 符合。 |
| 横向胶囊滚动 | 横向 `Row.horizontalScroll` 无滚动提示，最右项被裁出屏幕（`settings/SettingsSections.kt:349-357,492-499`） | 隐藏内容有可发现性提示，或换行展示 | — | **P2** 用户不知道还有更多可选项。 |
| 下拉行操作 | `ExposedDropdownMenuBox` + 只读输入框，菜单项 48dp，选择后立即提交 `SettingsEvent`（`settings/SettingsComponents.kt:272-341`） | 下拉选择即时生效，菜单项触控达标 | — | 符合。 |
| 双栏选中保持 | 选中分区用 `rememberSaveable` 保存，不随 ViewModel 变化（`settings/SettingsScreen.kt:205-208`） | 配置变化保留当前分区；外部导航不能直接定位分区 | — | 符合；跨路由深层链接未验证。 |
| 清除缓存确认 | `SearchHistory`、`PlaybackHistory`、`LocalData` 先弹确认框，其余目标直接执行（`settings/SettingsSections.kt:68-72,646-657`） | 破坏性动作有确认，可逆或低风险动作即时执行 | — | 符合。 |
| 重置默认设置 | 组下方 Destructive「重置为默认设置」→ `AlertDialog` → `ResetToDefaults`（`settings/SettingsSections.kt:661-719`） | 破坏性重置需二次确认 | — | 符合。 |
| 错误恢复 | 载入失败显示 `BilumeStateMessage(Error, canRetry)` → `SettingsEvent.RetryLoad`（`settings/SettingsScreen.kt:108-116`） | 错误可重试且重试有效 | — | 符合。 |
| 键盘与焦点 | 设置页未在 lane-profile 中审查键盘/焦点；`SettingsNavigationItem`、`ToggleButton`、滑块等未提及 `bilumeFocusBorder` 接入 | 键盘可达、焦点可见（`DESIGN.md:196-197`） | Orbit 统一焦点描边工具（`lane-refs.md` §2） | 未验证，需在真机键盘模式逐项确认。 |

### 8.3 视觉引导与轻重

单栏设置页把 6 个分区的标题块与内容组顺序排进 720dp 列，区块间距 24dp，首屏可见「外观」「播放」两个完整分区和「弹幕」开头，节奏均匀；`SettingsGroup` 卡片只留 4dp 内边距，行内容靠自身 12dp 水平 padding 撑到 16dp，卡片边界几乎贴着文字，容器层级的视觉重量很轻。双栏模式下左栏 6 个导航项是 264dp 宽的整块 `Surface`，选中项铺 `secondaryContainer`，每个导航项像一张卡，导航区的色块密度高于右栏内容；右栏顶部没有 `SettingsSectionTitle`，第一行直接是设置行，用户的视线落不到分区标题上。设置页控件以 `ToggleButton`、`Switch`、滑块为主，`primary` 只出现在滑块激活轨道与开关上，颜色配重克制；风险点在于 `SettingsSelectableChip` 的 `ToggleButton` 无显式最小高，可点区域与视觉尺寸的对应关系未在真机确认。

### 8.4 改进建议

| 优先级 | 改进项 | 依据（规范/参考出处） | 验收方式 |
|---|---|---|---|
| P0 | `SettingsSelectableChip` 显式设 `heightIn(min = 48.dp)`，并允许标签在 200% 字号下换行；真机确认可点区域 ≥48dp | `DESIGN.md:196,199`；`lane-bilby.md` §10 | 语义树胶囊节点高 ≥48dp；fontScale 200% 标签完整不截断。 |
| P0 | `AboutDialog` 文本槽加 `verticalScroll` 与最大高度约束，标题与按钮保持固定可见 | `lane-md3spec.md` §9.5；`lane-bilby.md` §2 | 最长许可证文本可滚到底部；滚动时「关闭」按钮始终可见且可点。 |
| P1 | 双栏右栏首项补 `SettingsSectionTitle`，与单栏当前分区标题一致（图标块 + 标题） | `DESIGN.md:174` | 宽屏切换分区时右栏顶部出现对应分区标题与 32dp 图标块。 |
| P1 | 双栏导航改用 M3 `NavigationRail`（collapsed 80dp / flexible 220–360dp）或对齐 `NarrowNavigationRail` 规格，补选中指示器与导航语义 | `lane-md3spec.md` §2.2、§2.3；`lane-bilby.md` §7 | 键盘 Tab/方向键可移动选中项；TalkBack 读出导航项与选中状态；宽度符合档位。 |
| P1 | `SettingsGroup` 卡片内边距改为 12 或 16dp，行 padding 随之调整，保持行内容距卡片边缘 12–16dp | `DESIGN.md:59` | 截图与代码检查卡片 contentPadding 为 12/16dp；行首文字与卡片边缘距离一致。 |
| P1 | 分段、下拉、滑块、条目编辑器四类行改用 `SettingsRow` 或共享行高/padding token，删除重复的 56dp/12/10dp 定义 | `DESIGN.md:174` | 全模块只有一处定义 56dp 行高与 12/10dp padding；新增行型直接复用。 |
| P1 | 滑块补范围、步进与当前值的读屏语义（`stateDescription` 或进度条语义），TalkBack 可读出最小值、最大值、步长 | `DESIGN.md:197` | TalkBack 聚焦滑块读出标签、当前值、范围与步进；调节时值变化可听。 |
| P2 | 横向滚动胶囊改 `FlowRow` 换行或加边缘渐隐/滚动提示 | `DESIGN.md:175` | 所有选项在屏幕内可见或明确可滚；无内容被静默裁切。 |
| P2 | 统一下拉行输入框圆角与所在卡片半径，去掉 28dp 与 20dp 的混搭 | `DESIGN.md:52,55` | 截图与代码检查下拉输入框圆角与同页其他行一致。 |
| P2 | 设置页键盘/焦点逐项验证，并给导航项、胶囊、滑块接入 `bilumeFocusBorder` 与 `bilumeInitialFocus` 工具 | `DESIGN.md:162,196-196`；`lane-refs.md` §2 | 键盘模式下 Tab 遍历全部设置项，焦点 2dp primary 描边可见；进入设置页首项可聚焦。 |

跨页共性：登录页国家码下拉与设置页 `ExposedDropdownMenuBox` 两套下拉（第 7、8 章）；设置页的 `TextButton`/`ToggleButton`/滑块是否接入 `bilumeFocusBorder` 在 lane-profile 中未覆盖，归入第 5 章所列三 feature 焦点共性问题；骨架 200ms 延迟在设置页未核对，标未验证。

---

## 9. 改进路线图

五条主线按「收益 ÷ 成本」排序：A、C、D 是低成本全站收益，先行；B 是核心战役，工作量大但单点收益最高；E 是表现层个性，必须建立在 A–D 之上，否则弹簧和形状只是装饰。

### 9.1 主线排布

| 主线 | 内容 | 量级估计 | 依赖 | 收益面 |
|---|---|---|---|---|
| A · 排版与 token 收口 | BilumeTypography 中文校正+tnum；间距/形状/固定色 token 唯一真源；DESIGN.md 冲突收口 | 小（1–2 周） | 无 | 全站每一页 |
| B · 视频页 v3 迁移 | 固定播放器+Secondary Tabs+pager+宽屏舞台+clamp 右栏；chrome 单行化；PaneSheet | 大（3–5 周） | A 的排版与 token | 核心观看场景 |
| C · 键盘与焦点 | initialFocus 接线、焦点描边补齐、Space 预拦截解除、预测返回 | 中（1–2 周） | 无 | 桌面/平板/键盘用户、无障碍 |
| D · 反馈与文案 | Snackbar insets、骨架门控、状态组件合一、门禁页改造、文案规范执行 | 小（1 周） | 无 | 全站、新手第一印象 |
| E · 表现层个性 | shared bounds、shape morph 点睛、35 形状高亮、列表弹簧 | 中 | A–D 完成 | 质感上限 |

### 9.2 主线 A · 排版与 token 收口

1. 落地 `BilumeTypography`：中文 emphasized 600/500 字重、字距归零、小字行高 +1–2sp、`includeFontPadding=false`、统计与计数类 style 统一 tnum；删掉各页面散落的 `.copy(fontFeatureSettings="tnum")` 补丁。验收：UserSpace 与 Library 数字不再跳动；首页 meta 行字重与标题拉开层级。
2. 间距 token 收口：`BilumeSpacing` 成为唯一来源，757 处硬编码按热点模块分批迁移（视频 187、设置 117、播放器 116、弹幕 102 先行）；新增硬编码由 lint 拦截。验收：热点模块硬编码清零，`grep -c '\.dp'` 持续下降。
3. 规范冲突收口：卡片圆角 16 vs 20dp、首页顶栏搜索胶囊 48 vs 56dp、继续观看进度 4 vs 10dp、分页宽度上限 840 vs 1080dp——逐条在 DESIGN.md 里定案（建议：卡片 large 16dp、搜索 56dp 与 MD3 对齐、继续观看 4dp 直线、网格 840dp）。验收：DESIGN.md 与实现一致，文档冲突清零。
4. 固定色与表面阶梯：播放器 chrome、跳过按钮、角标等固定色集中到 token；颜色对比度修正的目标面按表面阶梯角色而非背景白扫。验收：纯白/纯黑画面下 chrome 实测对比度 ≥4.5:1。

### 9.3 主线 B · 视频页 v3 迁移（核心战役）

按依赖顺序分四步，每步可独立验收：

1. **信息架构迁移**（P0）：单栏改固定播放器 + 48dp SecondaryTabRow + 横向 pager 三互斥页；双栏改左固定舞台 + 右 clamp(360dp,34%,460dp) 面板，深色 `#08080B` 容器、`shapes.medium` 裁切。验收：390×844 滚动时播放器停页顶；840dp/1600dp 右栏宽 360/460dp。
2. **chrome 与控件层**（P0/P1）：控件容器改固定色 token（≥#8C000000）、scrim 自适应高度、单行控制条（播放/时间/进度/倍速/画质/音量/锁定/弹幕/全屏）、画质 chip 上移、编码 pill 收起、「自动」改名「画质 自动」「编码 自动」。验收：320dp 不溢出；纯白画面对比度达标。
3. **输入模式与自动隐藏**（P0/P1）：请求源机制（菜单/拖动/焦点/读屏/悬停注册暂停隐藏）、键鼠隐藏中央按钮并移到底栏最左、焦点描边、Space 激活焦点按钮、预测返回兼容。验收：菜单开 3 秒以上控件不消失；全程键盘可操作；边缘滑动出现预测返回预览。
4. **面板与连续性**（P1/P2）：5 个 sheet 统一迁 PaneSheet 契约（宽屏侧面板、输入场景跳过半开、footer 输入条）；全屏复用播放器实例不重挂；PiP manifest 声明与失败反馈；手势轴锁定隔离。验收：宽屏面板不遮画面；全屏无黑帧；API 26 进 PiP 成功。

### 9.4 主线 C · 键盘与焦点

1. `bilumeInitialFocus` 接入各页主内容区与 dialogs/sheets（当前 0 调用）。
2. `bilumeFocusBorder` 补齐所有自定义可点区域（当前 8 处）：动态作者行、图片、番剧卡、搜索结果卡。
3. 解除播放器 `onPreviewKeyEvent` 对 Space 的预拦截，Space 激活聚焦按钮；方向键按焦点上下文分派。
4. 视频页与搜索页 `BackHandler` 改预测返回兼容（条件启用、可中途取消），首页根页签不拦截。
5. 验收：全程只用键盘完成「打开视频→播放→切清晰度→看评论→返回首页」；焦点全程可见；边缘返回手势有系统预览。

### 9.5 主线 D · 反馈与文案

1. Snackbar 根 host 接入 navigationBars/IME insets，底部偏移跟随导航 chrome 实测高度。
2. 骨架统一 200ms 门控（超过 200ms 的加载才显示骨架，避免闪烁）；动态/搜索/番剧接入。
3. `BilumeStateMessage` 与 `StatusPageState` 两套状态组件合一；错误态加 `liveRegion`。
4. 番剧/私信门禁页改造：文案去工程语（「接口待校验」「T26 契约冻结」删除），空态改为说明+行动（去搜索/查看官方番剧页），门禁不映射成 Error 不再出现必败重试。
5. 文案规范执行：按钮写动作不写承诺（登录页「登录/注册」与实际只有登录不符）；「建议」分组标题改正；清空历史改 text 样式。验收：断网/空态/门禁/加载四态截图结构一致，无工程词汇。

### 9.6 主线 E · 表现层个性（A–D 完成后）

1. 导航转场加 shared bounds：底部导航/rail 指示 pill 跨页连续；视频卡→视频页播放器封面 container transform。
2. shape morph 点睛：播放/暂停按钮按压 morph、关注按钮态 morph；全站 1–2 处 35 形状高亮（徽标/空态插画），不铺满。
3. 列表项出现/消失弹簧（expressive spatial fast）； pager 指示条随 offset 连续插值（Bilby 做法）。
4. 验收：对照 M3E catalog 的 motion 示例逐屏走查；Reduce Motion 开启后全部退化为 150ms 淡入淡出。

### 9.7 验证基建（贯穿）

- 截图对比测试：Compact/Medium/Expanded/900dp × 深浅色 × 200% 字号的关键页 golden。
- 对比度真机实测脚本（纯白/纯黑/视频帧三种背景）。
- TalkBack 走查清单与键盘路径清单纳入 PR 模板。
- 帧率与弹簧实测：JankStats 接入后对照 motionScheme 档位抽查。
