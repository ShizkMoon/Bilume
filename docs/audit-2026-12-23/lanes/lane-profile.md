# Lane: 我的页 · 登录页 · 设置页

范围：`feature/profile/**`、`feature/login/**`、`feature/settings/**`；只读证据收集，未改任何文件。
规范基线：`DESIGN.md` §2（主题与 token）、§3（间距与布局）、§4（动效）、§5（组件规则）、§6（文案）、§7（无障碍）、§8（反模式）。
测量口径：代码为静态证据；真机证据取自 `docs/audit-2026-12-23/ui-profile.xml` 与 `docs/audit-2026-12-23/shots/profile-guest.png`（1080×2400 px，411dp 宽，density 2.625，按 titleLarge 行高反推 fontScale≈1.1）。只有游客态“我的”页有截图，登录页与设置页仅有代码证据。

### 文件简称（下文所有行号均基于这些路径）

| 简称 | 全路径 |
|---|---|
| PS | `feature/profile/src/main/kotlin/app/bilume/feature/profile/ProfileScreen.kt` |
| PT | `feature/profile/src/main/kotlin/app/bilume/feature/profile/ProfileTabContent.kt` |
| PM | `feature/profile/src/main/kotlin/app/bilume/feature/profile/ProfileModels.kt` |
| PV | `feature/profile/src/main/kotlin/app/bilume/feature/profile/ProfileViewModel.kt` |
| SS | `feature/settings/src/main/java/app/bilume/feature/settings/SettingsScreen.kt` |
| SC | `feature/settings/src/main/java/app/bilume/feature/settings/SettingsComponents.kt` |
| SX | `feature/settings/src/main/java/app/bilume/feature/settings/SettingsSections.kt` |
| SU | `feature/settings/src/main/java/app/bilume/feature/settings/SettingsUiState.kt` |
| LS | `feature/login/src/main/kotlin/app/bilume/feature/login/LoginScreen.kt` |
| LM | `feature/login/src/main/kotlin/app/bilume/feature/login/LoginModels.kt` |
| LV | `feature/login/src/main/kotlin/app/bilume/feature/login/LoginViewModel.kt` |
| BC | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeCard.kt` |
| BB | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeButton.kt` |
| BT | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeToggle.kt` |
| BF | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeFeedback.kt` |
| BTA | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeTopAppBar.kt` |
| BW | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeWidthClass.kt` |
| BM | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeMotion.kt` |
| BSM | `core/designsystem/src/main/java/app/bilume/core/designsystem/BilumeStateMessage.kt` |
| SUA | `core/ui/src/main/java/app/bilume/core/ui/UserAvatar.kt` |
| STP | `core/ui/src/main/java/app/bilume/core/ui/StatusPage.kt` |
| SBD | `core/ui/src/main/java/app/bilume/core/ui/SemanticBadge.kt` |
| XML | `docs/audit-2026-12-23/ui-profile.xml` |
| PNG | `docs/audit-2026-12-23/shots/profile-guest.png` |

---

## 1. 我的页 · 游客态

### 构成清单

- 根容器：`BilumeSurface`（`surface` 底色，无阴影），`Box` 内按 `state.account` 三态分支（PS:191-233）。游客分支为 `Column { ProfileTopAppBar(showActions=true); GuestContent }`（PS:199-205）。
- 顶栏：`BilumeMediumFlexibleTopAppBar(title="我的")`，`actions` 内 1 个设置图标按钮（PS:242-249）。
- 主区：`Box(TopCenter)` → 可滚动 `Column`，最大宽 720dp（PS:292-306）。
  1. `GuestAccountCard`：一张 `BilumeCard`（PS:324-380）。
  2. `GuestServices`：“我的服务”标题 + 2×2 服务卡（PS:382-431）。
  3. 页脚说明文本（PS:314-320）。
- 浮层：底部居中 `BilumeSnackbarHost`（PS:219-224）。
- 底栏由外壳 `AppScaffold` 提供（不在本 lane；截图可见 5 个导航项）。

### 实测数值表

| 属性 | 值 | 位置 |
|---|---|---|
| 页面水平边距 | Compact 16dp / ≥Medium 24dp；实测 16dp | PS:300-301；BW:36 |
| 内容最大宽 | 720dp，水平居中 | PS:297 |
| 内容上下内边距 | top 8dp / bottom 24dp（实测页脚底 651dp + 24dp） | PS:302-303 |
| 区块间距 | 24dp（`BilumeSpacing.SectionGap`） | PS:306；BF:113 |
| 账号卡 | `BilumeCard`，`surfaceContainerLow`，`largeIncreased` 20dp，内边距 20dp；实测 379×168dp（16→395dp，169→337dp） | PS:325-329 |
| 账号卡头像 | 64dp 圆形 `primaryContainer`，图标 AccountCircle 36dp；实测 64×64dp @(36,189) | PS:336-350 |
| 标题“登录 Bilume” | `titleLargeEmphasized`，`onSurface`；实测字块 115×31dp @(116,193) | PS:356-360 |
| 副标题 | `bodyMedium`，`onSurfaceVariant`；实测 195×20dp @(116,229) | PS:362-366 |
| 行内间距 | 头像/文字 16dp；文字列间 4dp；行→按钮 16dp | PS:333, 354, 369 |
| 主按钮“登录 / 注册” | `BilumeButton` Primary，`fillMaxWidth`，min 48dp；实测 339×48dp @(36,269) | PS:370-376 |
| “我的服务”标题 | `titleMediumEmphasized`，水平 padding 4dp；实测 @(20,361) | PS:386-390 |
| 服务网格 | 2 行 `Row`，各 2 张 `weight(1f)` 卡，行内/行间 12dp | PS:391-431 |
| 服务卡 | `BilumeCard(onClick)`，`surfaceContainerLow`，`largeIncreased`，内边距 16dp；实测 183.5×101dp | PS:439-446 |
| 服务卡图标块 | 40dp，`shapes.medium`，`secondaryContainer`；图标 22dp | PS:446-461 |
| 服务卡标签 | `titleSmallEmphasized`，图标下方 8dp | PS:463-469 |
| 页脚文本 | `bodySmall`，`onSurfaceVariant`，padding 4dp；实测 325×18dp @(20,634) | PS:314-321 |
| 顶栏标题“我的” | MediumFlexible；实测字块 56×41dp @(16,113) | PS:242-243；XML |
| 顶栏设置图标 | 24dp 图标；无障碍节点 40×40dp @(363,61) | PS:246-250；XML 节点 2 |
| SnackbarHost | 底对齐，水平 padding=页面边距，垂直 12dp | PS:219-224 |

### 交互逻辑

- “登录 / 注册”按钮 → `onLogin`（PS:372）。
- 观看历史 / 我的收藏 / 稍后再看三张卡 → `onLogin`（PS:403, 410, 418）。
- “设置”服务卡 → `onOpenSettings`（PS:421-426）；顶栏设置图标同样 → `onOpenSettings`（PS:247-250）。
- 整页 `verticalScroll`，无下拉刷新（PS:298）。
- 无返回按钮（Root 页）；返回由系统/导航外壳处理。

### 发现的偏差 / 问题（对照 DESIGN.md）

1. 顶栏图标按钮在无障碍树里宽 40×40dp（XML 节点 2），低于 DESIGN §7「触控目标 ≥48dp」；代码用 M3 `IconButton` 默认 40dp（BB:117-127），触控扩展依赖 M3 内部 `minimumInteractiveComponentSize`，真机热区需复核。
2. 账号卡内边距 20dp（PS:329）超出 DESIGN §2「卡片内边距 12–16dp」上限。
3. 2×2 服务卡为两行独立 `Row`，行内卡片无等高约束（PS:391-431）；fontScale≥1.3 时标签换行会令同行两卡高度不等（对比 PS:298 的可换行规则）。
4. 页脚 `11` 行文案“登录会话加密保存在本机；Bilume 不集成分析或广告 SDK。”属产品声明，DESIGN §6 未定义此类文案位置；非缺陷，仅记录。
5. 卡片嵌套无；空态整页缺失无（反模式 §8 第 6 条“游客我的页整页空态或不可滚动”已规避，PS:298）。

---

## 2. 我的页 · 已登录态（Compact 与 Expanded）

### 构成清单

- `LoggedInScaffold`：`twoPane` 判定 = `widthClass != Compact && != Medium`，即 Expanded(≥840dp) 起切换双栏（PS:473-503）。
- Compact：`Column { ProfileTopAppBar(showActions=true); ProfileIdentity; ProfileTabs(PrimaryTabRow); ProfileTabContent }`（PS:505-543）。
- Expanded：`Row(maxWidth 1320dp)` → 左栏 300dp（`ProfileIdentity` 72dp 头像 + `ProfileSidebarNav` 三段 `SegmentedListItem` + 设置 Secondary 按钮 + 退出 Destructive 按钮）；右栏 `ProfileTabContent`（max 960dp）（PS:545-618）。
- 顶栏动作：设置图标 + “更多操作”溢出菜单（菜单项“退出登录”，min 高 48dp，菜单 min 宽 160dp、`shapes.large`）（PS:246-279）。
- 对话框：`LogoutConfirmDialog`、`ClearHistoryConfirmDialog`（PS:225-231, 810-905）。

### 实测数值表

| 属性 | 值 | 位置 |
|---|---|---|
| ProfileIdentity 外边距 | 左右 16/24dp，上下 12dp；列内间距 10dp，文本列 4dp，行内 16dp | PS:520-521, 709-716 |
| 头像 | Compact 64dp / Expanded 72dp（`UserAvatar` 圆形） | PS:526, 573；SUA:44 |
| 昵称 | `titleLargeEmphasized`，maxLines 2（fontScale>1.3 不限） | PS:726-731, 909-912 |
| 等级徽标 | `LV1–LV6`，tertiaryContainer，`extraLarge` 胶囊，padding 8/2，`labelSmallEmphasized`+tnum | SBD:52-59, 32-41 |
| 会员徽标 | `primaryContainer`/`onPrimaryContainer`，同胶囊 | PS:744-748 |
| UID 文本 | `labelMedium`，`onSurfaceVariant`，单行 | PS:751-754 |
| 签名 | `RichText`，`bodyMedium`，maxLines 3（>1.3 不限）；空则“暂无签名” | PS:760-768, 766 |
| 资料加载中 | 骨架条 `fillMaxWidth(0.6f)` × 14dp | PS:797-802 |
| 资料失败行 | `bodySmall` 文案 + `TextButton("重试")` min 48dp | PS:772-791 |
| 顶层 Tabs | `PrimaryTabRow`，3 项；`Tab` min 高 48dp；选中 `primary` / 未选 `onSurfaceVariant`；选中 `titleSmallEmphasized` / 未选 `titleSmall`；maxLines 2 | PS:624-648 |
| 侧栏导航 | 列间距 `ListItemDefaults.SegmentedGap`；`SegmentedListItem`，min 48dp，`segmentedShapes(index,count)`；图标无描述（文字自带） | PS:654-688 |
| 侧栏宽度 / 边距 | 300dp；外层左右 16/24dp；侧栏上下 16dp；列间距 16dp；侧栏→内容 24dp | PS:557-571, 604-608 |
| 侧栏按钮 | “设置” Secondary（带 Settings 图标）/“退出登录” Destructive，均 min 48dp，间距 8dp | PS:579-598 |
| 右栏最大宽 | 960dp，左对齐 | PS:612-616 |
| 溢出菜单 | `DropdownMenu` min 宽 160dp、`shapes.large`；菜单项文字 `bodyLarge`，min 高 48dp | PS:258-277 |
| 退出确认框 | `AlertDialog`，`extraLarge`，`surfaceContainerHigh`；标题 `headlineSmallEmphasized`，正文 `bodyMedium`；确认用 Destructive（提交中改“正在退出…”并禁用），取消 `TextButton` min 48dp | PS:814-858 |
| 清空确认框 | 同上结构，确认 Destructive“清空”/“正在清空…” | PS:864-905 |

### 交互逻辑

- 顶栏溢出“退出登录”→ 确认框 → `onLogoutConfirm`（PS:270-275, 810-858）；退出中 `onDismissRequest` 被屏蔽（PS:815-818）。
- Compact 用 PrimaryTabRow 切换；Expanded 用 `SegmentedListItem` 切换，同一 `state.selectedTab` 驱动（PS:661-662, 627）。
- Tab 切换不发网络请求（PV:234-242 仅改 `selectedTab`）。
- 设置按钮进入设置路由（PS:584-588）。
- 资料加载失败在身份区给“重试”（PS:772-791）。

### 发现的偏差 / 问题

1. `ProfileIdentity` 的 UID 数字未用 tabular figures（PS:752-753），DESIGN §2「数字用 tabular figures（tnum）」；本 lane 只有 `PT:944` 的时长胶囊设置了 `fontFeatureSettings = "tnum"`。
2. Compact 顶栏把破坏性“退出登录”收进溢出菜单，同一动作在 Expanded 是常驻 Destructive 按钮（PS:589-597 / PS:270-275）；两条路径视觉语言不一致，DESIGN §5 未定义此种切换。
3. 侧栏 300dp 与设置页 264dp 导航宽并存（PS:563 / SS:57），均为自造“列表 + 内容”双栏，未使用 M3 `NavigationRail(80dp)` / `NavigationDrawer(360dp)` 的官方宽度与选中态语义（`SegmentedListItem` 仅靠 `selected` 参数）。
4. UID / 昵称等字段在 `account.profile` 为空时回退会话值（PS:704-707），资料加载期间昵称先出现、签名随后补入 → 身份区会因签名出现而增高（PS:760-768），没有占位保持高度；DESIGN §4「用 skeleton 保持布局稳定」精神未覆盖此区。

---

## 3. 我的页 · 三个内容列表（历史 / 收藏 / 稍后再看）

### 构成清单

- `ProfileTabContent` 按 `selectedTab` 分派（PT:74-100）；每个 tab 走 `ProfileListPane`：可选 header + `PullToRefreshBox` + `LazyColumn`（PT:268-332）。
- 历史：`ProfileSectionHeader("历史记录", action="清空")` + `HistoryRow` 卡 + `LoadMoreItem`（PT:105-152）。
- 收藏：文件夹列表 → 点击进入后同一 tab 内替换为 `FavoriteFolderHeader`（返回 IconButton + 标题）+ `FavoriteItemRow`（PT:154-228, 391-417）。
- 稍后再看：`ProfileSectionHeader("稍后再看")` + `WatchLaterRow`（PT:231-266）。
- 状态：骨架（PT:478-538）、空态 `StatusPage`（PT:299-306）、首屏错误/离线 `StatusPage`（PT:334-349）、带缓存时的顶部内联错误条（PT:421-467）。

### 实测数值表

| 属性 | 值 | 位置 |
|---|---|---|
| 列表 contentPadding | 左右 16/24dp，top 8dp，bottom 16dp | PT:309-314 |
| 列表项间距 | 12dp（`ListItemGap`） | PT:315；BF:110 |
| Section header | 顶部 4dp，标题 `titleMediumEmphasized`，动作 `TextButton` min 48dp，`labelLargeEmphasized` | PT:353-388 |
| 返回头（收藏夹） | `BilumeIconButton(ArrowBack)` + 标题 `titleMediumEmphasized`，上下 4dp | PT:391-416 |
| 行卡 | `BilumeCard(onClick)`，`contentPadding 12dp`（文件夹行为 16dp） | PT:583-586, 665-668 |
| 封面 | 112dp 宽，16:10，`shapes.medium`；加载占位 `surfaceContainerHigh`；失败图标 Warning | PT:840, 590-593, 848-852 |
| 历史进度条 | 顶部 3dp 区域？—— 实为 4dp 高（Reduce Motion 用静态 Linear），其余用 `LinearWavyProgressIndicator` | PT:905-931 |
| 时长胶囊 | `extraSmall` 形状，`surfaceContainerHighest`，内缩 start 4/end 4/top 4/bottom 6dp，内 padding 6/2dp，`labelSmall`+tnum | PT:934-948 |
| 行标题 | `titleMediumEmphasized`，maxLines 2（fontScale>1.3 不限） | PT:600-606, 953-956 |
| UP 名 | `labelMedium`，单行 | PT:608-613 |
| 元信息 | `labelSmall`：历史“看到 mm:ss / mm:ss”“相对时间”；收藏“收藏于 …”；稍后“添加于 …” | PT:623-639, 726-729, 750-754, 819-823 |
| 行尾图标按钮 | `BilumeIconButton`：删除/取消收藏/移出，contentDescription 含视频标题 | PT:641-645, 757-761, 830-834 |
| 加载更多 | 自动 `LaunchedEffect` 触发；容器 min 高 56dp；加载中 `BilumeLoading`，否则 `TextButton` | PT:542-573 |
| 骨架 | 4 行，`largeIncreased`，`surfaceContainerLow`，padding 12dp，封面 112dp，4 根条 16/16/12/12dp | PT:478-538 |
| 内联错误条 | `shapes.medium`；errorContainer 或 offline 的 secondaryContainer；左右 16/8、上下 8dp；`liveRegion = Polite`；重试 `TextButton` min 48dp | PT:421-467 |
| 空态 | `StatusPage(Empty)`，`fillParentMaxSize`；由 `BilumeStateMessage` 画 80dp Sunny 形块 + 40dp 图标 | PT:299-306；BSM:69, 176-188 |

### 交互逻辑

- 整页下拉刷新：`PullToRefreshBox`（PT:282-286）；`isRefreshing` 来自状态（PT:283）。
- 点击行卡 → `onVideoClick(bvid)`；行尾按钮独立点击（不触发卡片点击，IconButton 自身可点）（PT:641-645）。
- 历史“清空”→ 确认框（PT:125-131, PS:860-905）；历史删除立即提交，成功提示“已删除”，无撤销（PV:464-475）；稍后再看移出走可撤销 snackbar（PV:1016-1018；PS:138-144 `actionLabel="撤销"`, `SnackbarDuration.Long`）。
- 收藏夹进入/返回：同一 tab 内状态切换（PT:161-216）；`onFolderBack` 只挂在返回头图标按钮（PT:402-406）。
- 列表触底：`LoadMoreItem` 出现即触发 `onLoadMore`（PT:548-553）。

### 发现的偏差 / 问题

1. 收藏夹内没有 `BackHandler`（本 lane 搜索 `BackHandler` 无命中）：系统返回键走 Navigation3 的 pop 根路由，无法回到收藏夹列表；交互上与“同一 tab 内的子层”语义不符。
2. 历史“看到 mm:ss / mm:ss”等数字文本未用 tnum（PT:623-630），DESIGN §2 明确要求时间/计数用 tabular figures。
3. 历史删除没有撤销、稍后再看删除有撤销（PV:464-475 / 1016-1018）：同一列表的删除语义不对称。
4. 空态文案“还没有观看历史 / 看过的视频会显示在这里”（PT:110-113）未说明“如何开始”，DESIGN §6 要求空态说明“为什么空与如何开始”；对比稍后再看空态（PT:236-239）已写“在视频页点稍后再看”。
5. 元信息使用 `labelSmall`（PT:625 等）而 DESIGN §2 指定“元信息 `labelMedium`”。
6. `ProfileInlineError` 为离线用 `secondaryContainer`（PT:426-432），与 DESIGN §2「secondary 给分类与辅助」不冲突但弱化错误可辨识性；非缺陷，仅记录。

---

## 4. 登录页

### 构成清单

- 外壳：`BilumeSurface` → `Scaffold(containerColor=surface)`，`topBar = BilumeTopAppBar(title="登录", onNavigationClick=onBack)`（小号 TopAppBar），`snackbarHost = BilumeSnackbarHost`；内容区 `padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()`（LS:231-252）。
- `LoginBody`：`BoxWithConstraints` 解析宽度类（LS:265-320）。
  - Compact（<600dp）：`Column(maxWidth 420dp, spacedBy 20dp)` → `CompactBrandHeader` + `LoginCard`（LS:285-298）。
  - 宽屏：`Row(maxWidth 1120dp)` → `BrandPanel(weight 1f)` + `LoginCard(width = contentWidth×0.46，夹在 320–420dp)`，间距 48dp（≥Large）或 32dp（LS:300-317）。
- `LoginCard`：`BilumeCard`（默认 `surfaceContainerLow`、`largeIncreased`、16dp 内边距）内含 `BilumeChoiceToggleGroup`（3 个 ToggleButton）+ 16dp 间隔 + `AnimatedContent` 切三个面板（LS:363-404）。
- 三个面板：`QrPanel`（23 项状态）、`PasswordPanel`、`SmsPanel`（含 `CountrySelector`）。
- 安全验证对话框 `SecurityChallengeDialog`（LS:917-962）。

### 实测数值表

| 属性 | 值 | 位置 |
|---|---|---|
| 页面水平/垂直边距 | 水平 16/24dp；垂直 Compact 16dp / 其它 24dp | LS:274-282 |
| 单栏内容宽 | 最大 420dp | LS:113, 288 |
| 双栏最大宽 / 间距 | 1120dp；≥Large 48dp，否则 32dp；卡宽 46%，320–420dp | LS:114, 301-316 |
| 品牌标题 | `headlineMediumEmphasized`（Compact）/ `displaySmallEmphasized`（双栏），副文案 `bodyMedium` | LS:330-341, 349-360 |
| 登录方式切换 | `BilumeChoiceToggleGroup`：`Row` 间距 8dp，每项 `weight(1f)`，`ToggleButton`，文字 `labelLargeEmphasized` maxLines 1 ellipsis，水平 padding 8dp，`role = RadioButton` | LS:370-373；BT:44-61 |
| 面板切换动效 | `AnimatedContent`：Reduce Motion → 150ms fade；否则 `slideInHorizontally(defaultSpatialSpec)` 位移 `width/8` + `fadeIn(defaultEffectsSpec)`，退出 `fadeOut(fastEffectsSpec)` + 反向位移；`SizeTransform(clip=false)` | LS:376-397；BM:111 |
| 二维码容器 | 最大 240dp，`aspectRatio(1f)`，`shapes.extraLarge`，**`Color.White` 硬编码** | LS:115, 449-455 |
| 二维码图 | `Image(ContentScale.Fit)`，`contentDescription = "登录二维码，$statusText"` | LS:456-461 |
| 扫码状态文案 | `titleLargeEmphasized`，居中；Waiting 用 `onSurface`，其余用 `primary`；`liveRegion=Polite` | LS:462-475 |
| 二维码链接文本 | `SelectionContainer` + `bodySmall`，`onSurfaceVariant` | LS:476-483 |
| 链接操作 | `FlowRow` 居中：`TextButton("复制链接")`，条件性 `TextButton("在浏览器打开")`，均 min 48dp | LS:485-517 |
| 加载态 | 容器 min 高 260dp；`BilumeLoading()` + `bodyMedium`“正在生成二维码…” | LS:543-561 |
| 过期/错误态 | min 高 260dp；40dp 图标（error 色用于错误）；`titleLargeEmphasized`；`bodyMedium`；`BilumeButton`“刷新二维码”/“重试” | LS:563-611 |
| 输入框 | `OutlinedTextField`，`shapes.extraLarge`，容器色 `surfaceContainerHigh`（focused/unfocused/disabled/error 同色），文字 `bodyLarge`，标签 `bodyLarge`，`singleLine` | LS:615-667, 860-866 |
| 密码可见性切换 | `trailingIcon` 内 `TextButton("显示"/"隐藏")`，min 高 48dp | LS:646-658 |
| 手机号/验证码 | `KeyboardType.Phone` + `ImeAction.Next`；验证码 `KeyboardType.Number` + `ImeAction.Done` 提交 | LS:700-746 |
| 国家/地区选择 | `OutlinedButton` min 高 56dp，`shapes.extraLarge`，`surfaceContainerHigh`，padding 16/8dp；`DropdownMenu` min 宽 240dp、`shapes.large`，每项 min 48dp | LS:781-835 |
| 获取验证码按钮 | `BilumeButton` Secondary，min 48dp，全宽；文案三态“发送中… / N 秒后可重发 / 获取验证码” | LS:726-735, 690-696 |
| 表单错误 | `bodyMedium`，`error` 色，`liveRegion=Polite` | LS:868-882 |
| 短信提示 | `bodyMedium`，`primary` 色，`liveRegion=Polite` | LS:751-759 |
| 提交按钮 | 原生 `Button`：min 高 56dp、`ButtonDefaults.shapes()`、contentPadding 24/12dp；提交中内嵌 18dp `LoadingIndicator` + 8dp + `labelLargeEmphasized` | LS:885-915 |
| 安全验证框 | `AlertDialog`，`extraLarge`，`surfaceContainerHigh`；标题 `headlineSmallEmphasized`，正文 `bodyMedium`；主按钮“使用扫码登录”，次按钮“关闭” min 48dp | LS:917-962 |
| 倒计时 | 60 秒，1 秒步进 | LM:99；LV:543-551 |
| 扫码轮询 | 1500ms | `core/auth/.../AuthModels.kt:7`; LV:49 |

### 交互逻辑

- 生命周期：`ON_START` → `viewModel.onScreenStarted()`（启动扫码轮询/倒计时），`ON_STOP` → `onScreenStopped()`（LS:146-164）。
- Tab 切换：`onTabSelected`（LS:181-183），并清空 `securityChallenge`（LV:123）。
- 二维码状态机：Idle/LoadingQr → `QrLoading`；QrReady → 图 + 状态文案 + 链接 + 复制/外链；Expired → QrTerminal（刷新）；Error → QrTerminal（重试）（LM:20-40；LS:437-540）。
- 外链策略：仅 https、主机 ∈ {passport.bilibili.com, account.bilibili.com}、端口 443 或默认时显示“在浏览器打开”（`LoginUrlPolicy.kt:14-30`；LS:504）。
- 键盘：账号/手机号 `ImeAction.Next` 下移焦点；密码/验证码 `Done` 清焦点并提交（LS:629-633, 652-660, 736-744）。
- 提交中禁用输入与按钮（`enabled = !form.isSubmitting`；LS:621, 638, 700, 714）。
- 安全验证（极验/风控不可用）弹框：主按钮切到扫码 tab 并关闭弹框（LS:931-936）。

### 发现的偏差 / 问题

1. `Color.White` 直接写在二维码容器（LS:454），DESIGN §2 要求固定色“集中为 `FixedColors`”；当前不在集中表内（二维码白底这一语义本身正确）。
2. `SubmitButton` 是手写 `Button`（LS:885-915），未复用 `BilumeButton`（BB:53-92）；大小/形状一致（`ButtonDefaults.shapes()`），但按钮实现两套并行，后续无法统一拿到 `BilumeButton` 的焦点描边等能力。
3. “获取验证码”是全宽按钮，排在验证码输入框**下方**（LS:726-735），未与验证码框同行（常见 M3 登录表单为 trailing 按钮）；视觉层级上弱化了“先获取再填写”的顺序。
4. 登录页没有“注册”入口（本 lane 检索 `注册`/`忘记` 均无命中）；但游客页主按钮文案是“登录 / 注册”（PS:371），文案承诺与流程不一致。
5. Compact 顶栏标题“登录”（LS:235）与品牌头“登录哔哩哔哩”（LS:330-333）重复表达同一信息，层级冗余。
6. QR 加载态固定占位 260dp（LS:546），二维码就绪区（240dp 图 + 状态 + 链接 + 按钮）高度更大；状态切换无 AnimatedContent 包裹，切换瞬间卡片高度跳变，与 DESIGN §4「用 skeleton 保持布局稳定」不一致。
7. `BilumeChoiceToggleGroup` 每项 `weight(1f)` + `maxLines = 1` + ellipsis（BT:50-58）：Compact 卡宽 347dp 内容区三等分约 110dp/项，fontScale 2.0 时“扫码登录”会被截断，DESIGN §7「200% 字号不截断关键信息」不满足。
8. 国家/地区选择是 `OutlinedButton` + `DropdownMenu` 自造下拉（LS:782-833），未用 `ExposedDropdownMenuBox`（设置页同一类控件用 ExposedDropdownMenu，SC:282-339），两处样式/语义不一致，且没有 `menuAnchor` 语义锚点。
9. 密码错误同时标红两个输入框（`isError = form.error != null`，LS:634, 641），无法定位到具体字段。

---

## 5. 设置页

### 构成清单

- 根：`BilumeSurface` → `Box` → `Column { BilumeMediumFlexibleTopAppBar("设置", onNavigationClick = onBack); 分支 }` + 底部 `BilumeSnackbarHost`（SS:101-148）。
- 分支顺序：`loadError` → `BilumeStateMessage(Error)`；`preferences == null` → `SettingsLoadingSkeleton`；宽度类 ∈ {Expanded, Large, XL} → `SettingsTwoPane`；否则 `SettingsSingleColumn`（SS:108-135）。
- 单栏：`LazyColumn`，6 个条目（`SettingsSection.entries`），每条 = `SettingsSectionTitle` + `SettingsSectionContent`，列内 8dp 间距；末尾 24dp spacer（SS:160-190）。
- 双栏：左 `LazyColumn`（264dp 宽，6 个 `SettingsNavigationItem`，4dp 间距）+ 右 `LazyColumn`（max 720dp，`SettingsSectionContent`，底部 24dp）（SS:197-244）。
- 分区枚举（图标）：外观 Tune / 播放 PlayArrow / 弹幕 Subtitles / 内容与隐私 Lock / 存储 Download / 关于 Info（SX:50-60）。

### 实测数值表

| 属性 | 值 | 位置 |
|---|---|---|
| 阅读宽度上限 | 720dp | SS:56, 213 |
| 单栏内容内边距 | 水平 16/24dp，垂直 16dp | SS:168 |
| 区块间距 | 24dp（SectionGap） | SS:169 |
| 区块内标题→组 | 8dp | SS:179 |
| 列表底部留白 | 24dp | SS:185-187 |
| 双栏导航宽 | 264dp | SS:57, 216 |
| 双栏外边距 / 列间距 | 水平 16/24dp，垂直 16dp；列间距 24dp | SS:209-212 |
| 双栏导航项 | `Surface(onClick)`；min 高 48dp；`largeIncreased`；选中 `secondaryContainer`/`onSecondaryContainer`，未选透明/`onSurfaceVariant`；内边距 16/12dp；图文间距 12dp；`titleMediumEmphasized` | SS:255-292 |
| 双栏内容底部留白 | 24dp | SS:232 |
| 加载骨架 | 3 组：标题条 20dp 高（35% 宽）+ 两行 64dp；`semantics(mergeDescendants)` `contentDescription="正在读取设置"` | SS:296-322 |
| `SettingsGroup` | `BilumeCard`（默认 `surfaceContainerLow`、`largeIncreased`），内边距 **4dp**，行间 2dp | SC:64-78 |
| `SettingsSectionTitle` | 行内 4dp；间距 12dp；32dp 图标块 `shapes.medium` + `secondaryContainer`；图标 18dp；文字 `titleMediumEmphasized` `onSurface` | SC:81-107 |
| `SettingsGroupLabel` | `titleSmallEmphasized`，`onSurfaceVariant`，padding 4dp | SC:115-124 |
| `SettingsRow` | min 56dp；padding 水平 12 / 垂直 10dp；间距 12dp；文本列 2dp | SC:132-152 |
| 行主文案 | `bodyLarge` | SC:180, 214, 236, 250 等 |
| 行内 supporting | `bodyMedium`，`onSurfaceVariant` | SC:161-168 |
| Switch 行 | 整行 `toggleable(role = Switch)`，尾部 `Switch(onCheckedChange = null)` | SC:174-196 |
| 分段行 | `Column` min 56dp，padding 12/10dp，间距 8dp + `BilumeChoiceToggleGroup`（ToggleButton） | SC:247-266 |
| 下拉行 | `ExposedDropdownMenuBox` + 只读 `OutlinedTextField`（`extraLarge`、`surfaceContainerHigh`、`bodyLargeEmphasized`）；菜单 `shapes.large`，项 min 48dp | SC:272-341 |
| 滑块行 | `SliderState(value, steps, range)`；标题与数值一行（`labelLargeEmphasized`）；`Slider` 语义 `contentDescription = label` | SC:346-404 |
| 可选胶囊 | `ToggleButton`，水平 padding 16dp，`labelLargeEmphasized`，单行 | SC:406-424 |
| 可移除胶囊 | `Surface(onClick)`，`shapes.small`，`surfaceContainerHighest`，min 高 48dp，padding start 12 / end 8dp；关闭图标 18dp；`contentDescription="移除 $label"` | SC:427-460 |
| 列表编辑器 | 输入框 + `BilumeButton("添加")` Secondary；错误/supporting `bodySmall`；溢出时“已达上限（N 条）” | SC:467-601 |

### 各分区各行构成（实测类型）

| 分区 | 组 | 行（控件类型） | 位置 |
|---|---|---|---|
| 外观 | 主组 | 主题模式（分段：系统/浅色/深色）；动态取色（开关 + supporting，仅 API31+）；对比度（分段：标准/中/高） | SX:127-157 |
| 播放 | 主组 | 默认画质（下拉，7 项）；编码偏好（下拉，4 项 + supporting）；自动播放（开关）；自动连播（开关+supporting）；后台自动进入画中画（开关+supporting）；启用手势（开关+supporting）；记住倍速（开关+supporting） | SX:173-216 |
| 播放 | 字幕 | 显示字幕（开关）；字幕语言偏好（下拉，5 项 + 动态当前值）；字幕字号（滑块 steps=4）；字幕背景不透明度（滑块 0..1 steps=9）；字幕位置（分段：底部/顶部） | SX:217-272 |
| 弹幕 | 主组 | 弹幕开关（开关）；不透明度（滑块 .2–1 steps=7）；字号（滑块 .75–1.5 steps=14）；速度（滑块 .5–1.5 steps=9）；显示区域（分段 1/4、1/2、3/4、全屏）；弹幕阴影（开关）；显示特殊弹幕池（开关+supporting） | SX:285-333 |
| 弹幕 | 过滤 | 屏蔽的弹幕类型（横向滚动 `SettingsSelectableChip`）；关键词屏蔽（条目编辑器，上限 100）；正则屏蔽（条目编辑器，≤64 字符）；颜色屏蔽（条目编辑器 + 12dp 色点）；最低权重（滑块 0..10 steps=9 + supporting） | SX:340-435；`core/danmaku/.../DanmakuFilter.kt:89-91` |
| 内容与隐私 | 主组 | 搜索历史（开关+supporting）；播放历史（开关+supporting） | SX:447-461 |
| 内容与隐私 | 空降助手与 CDN | 空降标记（开关+supporting）；SponsorBlock 兼容节点（动作行 → AlertDialog）；自动跳过分类（横向滚动胶囊 + 说明）；CDN 优选（开关+supporting） | SX:462-511 |
| 存储 | 主组 | 图片缓存上限（滑块 0..MAX steps=127，MB）；视频缓存上限（同） | SX:622-641 |
| 存储 | 清除缓存与本地数据 | 每个 `CacheClearTarget` 一行动作行（trailing 用 Delete 图标而非 Chevron），确认类走 AlertDialog；组下方“重置为默认设置” Destructive 按钮（padding start 4dp） | SX:642-670 |
| 关于 | 主组 | Bilume（信息行，supporting “版本 x”）；许可证（动作行 → 对话框）；开源依赖声明（动作行 → 对话框）；隐私说明（动作行 → 对话框） | SX:757-783 |

### 交互逻辑

- 载入失败：`BilumeStateMessage(Error, canRetry)` → `SettingsEvent.RetryLoad`（SS:108-116）。
- 即时提交：分段/下拉/开关 → `SettingsEvent` 或 `Toggle`（SX:110-113 等）；滑块拖动只更新本地 `SliderState`，`onValueChangeFinished` 才提交（SC:383-393）；`remember(value, syncKey)` 使 `revision` 变化或保存失败后回弹到已提交值（SU:17-25；SC:358-360）。
- 缓存清理：`CacheClearTarget` 中 `SearchHistory/PlaybackHistory/LocalData` 需确认（`CONFIRM_CLEAR_TARGETS`，SX:68-72），其余直接执行（SX:646-657）。
- 重置：按钮 → AlertDialog → `ResetToDefaults`（SX:661-719）。
- 双栏选中项用 `rememberSaveable` 保存，不随 ViewModel 变化（SS:205-208）。
- 事件反馈统一走 snackbar：`SettingsEffect` 五种文案（SS:325-332）。

### 发现的偏差 / 问题

1. `SettingsGroup` 内边距 4dp（SC:70），低于 DESIGN §2「卡片内边距 12–16dp」；行内 12dp 水平 padding 叠加后视觉为 16dp，但卡片 token 本身不符规范。
2. 双栏右栏直接渲染 `SettingsSectionContent`，**没有 `SettingsSectionTitle`**（SS:226-236）；左侧导航项已带图标+标题，但右侧内容顶部缺少设计系统要求的 32dp 图标块语义，与单栏首屏标题不一致。
3. 双栏导航为 264dp 自造列表（SS:216, 255-292），不是 M3 `NavigationRail`(80dp)/`NavigationDrawer`(360dp)，选中态仅用容器色（`secondaryContainer`），无选中指示条；DESIGN §5 未覆盖该形态。
4. `SettingsSegmentedItem`（SC:247-266）与 `SettingsSliderItem`/`SettingsDropdownItem`/`SettingsEntryEditorItem` 使用各自的 `heightIn(min=56)` + 12/10 padding 重复定义（SC:252, 358, 283, 528），没有复用 `SettingsRow`，行高的 token 一致性靠拷贝。
5. `SettingsSelectableChip`（SC:406-424）是 `ToggleButton` + `contentPadding(16, 0)`，未在本地设 min 高度，实际高度依赖 M3 `ToggleButton` 默认（需真机核对是否 ≥48dp；DESIGN §7 触控目标 ≥48dp）。
6. 弹幕类型、自动跳过分类的胶囊列表用 `Row.horizontalScroll`（SX:349-357, 492-499），横向滚动里没有可见的滚动提示；同类 M3 `FilterChip` 用 `FlowRow` 换行或 `LazyRow` 更为常见。
7. 滑块无 `steps` 的语义范围/步长说明（SC:383-392 只有 `contentDescription = label`），TalkBack 能读值但无“步进”说明；DESIGN §7「进度条提供可读值」基本满足。
8. 下拉行 `OutlinedTextField` 的 `shape = extraLarge`（SC:297）与设置页其它行（无形状，靠容器圆角）混搭；视觉上输入框比行更“圆”。
9. 设置应用标题“设置”是 MediumFlexible（展开 112dp），而关于/分支页无任何 secondary nav 语义（非问题，记录）。

---

## 6. 设置 · 关于

### 构成清单

- `AboutSection`：单组 `SettingsGroup`（`SettingsInfoItem` + 3 个 `SettingsActionItem`）+ 三个 `AlertDialog` 分支（SX:751-802）。
- 无独立路由/页面；版本号通过 `packageManager.getPackageInfo` 读取（SX:839-846）。

### 实测数值表

| 属性 | 值 | 位置 |
|---|---|---|
| Bilume 信息行 | `SettingsInfoItem`，supporting `版本 $versionName`，读取失败回退“未知” | SX:759-762, 839-846 |
| 许可证行 | supporting “GPL-NC（含 NoClaude 条款）”，默认 trailing ChevronRight | SX:763-767 |
| 开源依赖声明行 | supporting “第三方依赖与许可证清单” | SX:768-772 |
| 隐私说明行 | supporting “无分析 SDK，数据保存在本机” | SX:773-777 |
| 关于对话框 | `AlertDialog`，`extraLarge`，`surfaceContainerHigh`；标题 `headlineSmallEmphasized`；正文 `bodyMedium`；唯一按钮“关闭”（Primary） | SX:804-837 |
| 正文长文本 | 纯 `Text`，无滚动容器 | SX:819-828 |

### 交互逻辑

- 点击三行动作项 → 切换 `dialog` 状态 → 显示对应 `AboutDialog` → “关闭”或外点关闭（SX:786-800, 804-837）。

### 发现的偏差 / 问题

1. `AboutDialog` 的 `text = { Text(text) }` 没有 `verticalScroll`（SX:819-828），`LICENSE_TEXT`/`DEPENDENCIES_TEXT` 这类长文本在 AlertDialog 内会溢出/被裁切（`AlertDialog` 的 text 槽默认不滚动）。
2. 关于对话框仅有一个“关闭”按钮，DESIGN §5「对话框…主操作 FilledButton」一致；但无“复制/查看原文”类动作，信息密度偏高。
3. 关于分区没有独立页，均通过弹框；DESIGN §5 未要求独立页，不判偏差。

---

## 7. 审计线索清单（按优先级）

1. **登录页数字与文本键截断**：`BilumeChoiceToggleGroup` 的 `labelLargeEmphasized` + `maxLines=1` + ellipsis（BT:56-58）在 fontScale 200% 下截断“扫码登录/密码登录/短信登录”，违反 DESIGN §7「200% 字号不截断关键信息」。
2. **登录页缺注册/忘记密码入口**：`LS` 全文无“注册/忘记”命中，而游客页按钮承诺“登录 / 注册”（PS:371）。
3. **收藏夹子层无返回键处理**：`feature/profile` 无 `BackHandler`，仅 `FavoriteFolderHeader` 的返回按钮（PT:402-406）；系统返回会退出根页。
4. **关于对话框文本不可滚动**：`AboutDialog` 的 `Text`（SX:819-828）没有 scroll，长许可文本会被裁切。
5. **设置双栏右栏缺 `SettingsSectionTitle`**（SS:226-236）且自造 264dp 导航（SS:57, 255-292），与 M3 rail/drawer 规范不符。
6. **`SettingsGroup` 内边距 4dp**（SC:70）低于 DESIGN §2 卡片 12–16dp 规定；`SettingsRow` 又自定 56dp/12-10dp（SC:136-140），两套 token 并行。
7. **数字未用 tabular figures**：UID（PS:752-753）、历史“看到 mm:ss / mm:ss”（PT:625-630）、“N 个视频”（PT:659）、“N 秒后可重发”等，仅时长胶囊 PT:944 有 `tnum`。
8. **游客态 2×2 服务卡无等高约束**（PS:391-431）且图标 40dp/22dp 与设置分区图标 32dp/18dp 两套尺度；fontScale 大时同行高度不齐。
9. **二维码状态切换的布局跳变**：`QrLoading` 固定 `heightIn(min=260)`（LS:546）与 `QrReady` 实际高度不一致，且 QR 状态切换不在 `AnimatedContent` 内（LS:379-397 只包 tab）。
10. **设置页滑块/下拉/可移除胶囊的触控与字号**：`SettingsSelectableChip` 未显式设 48dp 最小高（SC:406-424）；`Slider` 只有 `contentDescription=label` 无步长语义（SC:383-392）。
11. **`Color.White` 绕过 FixedColors**（LS:454）；`SubmitButton` 手写 `Button` 未复用 `BilumeButton`（LS:885-915）。
12. **登录页国家/地区选择自造 OutlinedButton+DropdownMenu**（LS:782-833），与设置页 `ExposedDropdownMenuBox`（SC:282-339）不一致。

---

*证据限制：仅有游客态“我的”页真机截图（`profile-guest.png` / `ui-profile.xml`），登录页与设置页数值均为代码静态值，未在真机/模拟器渲染验证；fontScale 由截图行高反推约 1.1，非系统属性直接来源。*
