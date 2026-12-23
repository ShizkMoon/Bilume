# Lane V · 修复后验证报告（verify-after）

- 基线提交：`1297b8e`（feat(navigation): 接线 onOpenSearch）
- 构建与安装：`./gradlew installDebug` 成功（2026-12-23 14:27，`app/build/outputs/apk/debug/app-debug.apk`），设备 `emulator-5554`，Android 16（API 36）
- 新截图：`docs/audit-2026-12-23/shots-after/`（42 张）；旧图：`docs/audit-2026-12-23/shots/`（20 张）
- 验证期间仓库前进：main HEAD 于 15:29 变为 `f6d4eaf`（laneE 表现层点睛）。本报告截图全部来自 `1297b8e` 安装包；对阻断级问题另在 `f6d4eaf` 重新 `installDebug` 复测一次（见 §1）。
- 设备环境：测试全程未登录访客态；compact 组为 1080×2400 @420dpi，宽屏组为 1800×2560 @320dpi（900dp），另补拍 800dp（1600×2560）、840dp（1680×2560）、1600dp（3200×2560）。

## 修复追踪（后续提交）

| 残留项 | 处置 | 提交 | 复测截图 |
|---|---|---|---|
| P0 compact 底栏只渲染「首页」 | `AppScaffold.kt` ShortBar 恢复 `Row + weight(1f)` 包裹 | `bffe765` | `shots-after/home-compact-fixed.png`（5 项中文标签齐全） |
| P1 200% 字号视频底栏「倍速 1x」消失 | `PlayerPane.kt` 按实测文字宽度判定内联或收入「更多」；非 compact 形态固定内联；首帧宽度为 0 回退旧判断 | `d7569f9` | `shots-after/video-font200-chrome-fixed.png`、`video-font100-fixed.png` |
| P1 200% 字号操作条计数被固定高度裁切 | `VideoDetailContent.kt` 计数容器改 `heightIn(min = 16.dp)`，操作条 Row 改顶部对齐 | `d7569f9` | `shots-after/video-font200-info-fixed.png` |
| P2 推荐 Tab 空态无行动按钮 | `VideoScreen.kt` 空态补「刷新」→ `VideoViewModel.refreshRelated()`（只刷新推荐，不重载播放、不动进度，失败走 snackbar） | `d7569f9` | `shots-after/review-recommend.png`、`video-recommend-fixed.png` |
| P2 旧 `video-recommend-fixed.png` 疑似双栏残影 | 为点击后动画中间帧，非回归；稳态见 `review-recommend.png` | — | — |
| 未验证项（登录态/读屏/键盘焦点/预测返回/Reduce Motion 动效） | 仍待人工或后续录屏 | — | — |

## 结论

v3 视频结构（固定播放器 + 简介/评论/推荐分页、双栏右栏宽度、全屏返回顺序）、门禁文案去工程词、搜索空态行动、设置分段控件、深色与 200% 字号大部分命中。

**阻断级回归**：compact（<600dp）底部导航只剩「首页」一项并占满整条底栏，其余 4 个目的地不可达。该项在 `1297b8e` 与 `f6d4eaf` 均复现。

次要残留：200% 字号下视频底栏「倍速 1x」等控件消失、操作条计数被裁；推荐 Tab 空态无行动按钮；验证中段模拟器外网间歇中断导致部分播放器截图带「网络不可用」错误态。

## 1. 阻断级发现：compact 底部导航仅渲染「首页」

| 项目 | 记录 |
|---|---|
| 现象 | compact 根页底栏高度 171px（`[0,2166][1080,2337]`），只有一个导航项节点，「首页」图标与标签居中（文本 bounds `[509,2276][571,2321]`）；其余 4 项在 uiautomator 无障碍树中完全不存在。点击底栏不能切换目的地。 |
| 范围 | 所有 compact 根页：首页（`home-compact.png`、`home-dark.png`、`home-font200.png`、`home-skeleton.png`）、番剧（`bangumi.png`）、动态（`dynamic.png`）、消息（`messages.png`）、我的（`profile-guest.png`，由 900dp rail 导航后缩回 compact 拍摄）。搜索/设置/视频详情为二级页，按设计无底栏。 |
| 对照 | 宽屏 rail 正常渲染 5 项：`home-expanded.png`（800dp，`RailCollapsed`）、`home-expanded-900dp.png`（900dp）、`profile-expanded-900dp.png`、`bangumi-expanded-900dp.png` 等，均为「首页/番剧/动态/消息/我的」。旧审计图（`../shots/home-compact.png`）旧实现为 M3 `NavigationBar`，5 项齐全（英文标签 Home/Anime/Feed/Messages/Me）。 |
| 源码线索 | `app/src/main/kotlin/app/bilume/shell/AppScaffold.kt:227` 的 `ShortBar` 在 `ShortNavigationBar`（M3 1.5.0，内部使用 `EqualWeightContentMeasurePolicy` 等分直接子项）内 `NavigationDestination.entries.forEach` 发射 5 个 `ShortNavigationBarItem`。`CollapsedRail`/`ExpandedRail`（同文件 `:258`、`:282`）用同一份 `entries`、同样循环，渲染正常。`7445b8d` 之前为 `NavigationBar`（旧图可用）。 |
| 复测 | `f6d4eaf` 重新 `installDebug` 后启动，底栏仍只有「首页」一项，bounds 同上。 |
| 影响 | compact 窗口用户无法通过 UI 进入番剧/动态/消息/我的；仅能经二级页（如「我的」→设置）或宽屏窗口绕行。 |

建议修复方向：对照 `git show 7445b8d -- app/src/main/kotlin/app/bilume/shell/AppScaffold.kt` 复核 `ShortNavigationBar` 内容槽位（是否恢复 `NavigationBar` 或为 `ShortNavigationBarItem` 显式分配等宽）；修复后在 compact 窗口复测底栏 5 项可点且标签完整中文。

## 2. 逐场景对比

状态定义：命中 = 审计问题在截图中可验证已修；部分 = 主项已修但仍有可证残留；未命中 = 未见修复或回归。

### 2.1 Compact 场景（1080×2400 @420dpi）

| 场景 | 审计问题 | 修复证据(截图名) | 状态 | 残留 |
|---|---|---|---|---|
| 首页（浅色） | 2.4 视频卡 meta 层级与间距统一、顶栏搜索胶囊；1.4 导航标签中文化 | `home-compact.png` | 部分 | meta 改为「UP 名 播放量」单行、缩进与缩略图对齐；底栏只剩「首页」（见 §1） |
| 首页 骨架→内容 | 2.4 加载骨架结构一致、200ms 门控、骨架可滚动 | `home-splash.png`、`home-skeleton.png`、`home-compact.png` | 命中（视觉） | 200ms 门控时长与骨架可滚动无法由静帧验证；底栏在骨架态同样只剩「首页」 |
| 首页 深色 | 1.4 深色 token 与对比度 | `home-dark.png` | 命中（目视） | 未做像素级对比度扫描；未出现旧图的「继续观看」卡（访客无历史记录，非回归） |
| 首页 200% 字号 | 2.4/3.4 大字号 meta 截断与卡片不重叠 | `home-font200.png` | 命中 | 标题 2 行省略、UP 名省略但播放量保留、无重叠；底栏仍是单「首页」（§1） |
| 搜索 输入态 | 3.4 自动聚焦弹 IME、空态行动按钮、建议分组、去掉重复 contentDescription | `search-input.png`、`search-typed.png` | 命中 | 空态「暂无搜索历史 / 可以先去首页逛逛… / 去逛逛」，键盘自动弹出；输入态出现「搜索“MAD”」建议行与清除按钮。键盘态系统返回优先收 IME 未测；无历史时的建议分组标题无法验证 |
| 搜索 结果态 | 3.4 结果 Tab 用 PrimaryTabRow 色、用户行 meta 去「·」、标题截断、加载更多语义 | `search-results.png` | 命中（列表结构） | 综合/视频/用户 Tab、指示器、用户行、视频行两行截断与播放量正常；「加载更多」语义与空结果行动按钮未截取；900dp 搜索未重拍 |
| 视频详情（竖屏） | 4.4 迁移 v3 单栏：固定 16:9 播放器 + 48dp SecondaryTabRow + 横向 pager（简介/评论/推荐互斥）；标题 2 行、元信息 labelMedium、5 操作等宽 | `video-playing.png`、`video-detail.png` | 命中 | 播放器 `[0,256][1080,864]`，Tabs 在 `y=901..953`；评论区不再嵌在简介下方。状态栏下到播放器有约 63px 空白，旧图同样（`video-playing.png` 旧图首行约 264px vs 新 256px），非新回归 |
| 视频 chrome 展开态 | 4.4 顶部画质 chip、底部倍速/全屏；scrim 不遮整幅；移除旧「自动」编码 pill | `player-controls.png` | 命中 | 顶部：返回/标题/画质自动/弹幕/更多；底部：播放/时间/进度/1x/全屏/更多。compact 单行无音量与锁定（设计允许常规手机简化；宽屏版本见 §2.2） |
| 倍速 sheet | 4.4 底栏 sheet 当前值、滑块、预设、重置 | `speed-sheet.png` | 命中 | 「播放速度 / 1x 当前 / 0.5x–2.0x / 滑块 / 0.5x 0.75x 1x 1.25x 1.5x 2x / 重置为 1x」；返回键先关 sheet 再回页面（实测） |
| 视频 评论页 | 4.4 评论独立页、热门/最新、置顶与 UP 标签、输入条与登录提示 | `video-comments-fresh.png`、`video-comments.png`、`video-comments-scrolltop.png` | 命中 | 首次切到评论 Tab 列表位于顶部（「评论」标题 y=1011，热门/最新 y=1093，首条评论 y=1351，无初始偏移）；吸顶筛选行与底部输入条在位。6 行折叠/置顶/UP 标签缺样本未验证 |
| 视频 推荐页 | 4.4 推荐 Tab 空态统一 | `video-recommend.png`、`video-recommend-scrolled.png` | 部分 | 空态「暂无相关推荐 / 稍后再来看看」，无行动按钮；访客/断网下始终为空，未验证有数据时的推荐列表 |
| 视频 全屏 | 4.4 全屏复用同一播放器实例、返回顺序 弹层→全屏→页面 | `video-fullscreen.png`、`video-after-back-fullscreen.png` | 部分 | 全屏布局与「返回退出全屏仍留在视频页」正常；截屏时模拟器外网中断，画面中央叠加「网络不可用 / 检查网络连接后重试 / 重试」，无法得到干净的全屏播放帧；全屏过渡动画未测 |
| 动态 | 5.4 空态/门禁：去工程词、补行动、去 Error 图标 | `dynamic.png` | 部分 | 「登录后查看关注动态 / 登录后会自动刷新关注动态 / 去登录」；未登录显示「去登录」，审计要求补的「去搜索」对应登录后无关注空态，未验证；底栏仅「首页」（§1） |
| 番剧门禁 | 6.4 门禁改中性提示、移除 Error 图标与「接口待校验/T26」等工程词、补行动入口 | `bangumi.png` | 命中（内容） | 「番剧功能暂未开放 / 可以先去搜索页找想看的番剧 / 去搜索」，中性图标；底栏仅「首页」（§1） |
| 私信门禁 | 6.4 私信门禁文案、错误态禁用/隐藏输入条 | `messages.png` | 命中（内容） | 「登录后查看私信 / 登录后可查看会话历史并发送私信 / 去登录」，无输入条；底栏仅「首页」（§1）；双栏会话需登录未验证 |
| 我的（游客） | 7.4 主按钮文案改「登录」、2×2 服务卡等高、顶栏设置热区 ≥48dp | `profile-guest.png` | 命中 | 主按钮「登录」；服务卡 2×2 等高单行标签；顶部设置 `BilumeIconButton`。底栏仅「首页」（§1）；登录页/验证码/收藏夹子层需登录未验证 |
| 设置 | 8.4 分段控件、下拉行、开关行、滑块区、内容边距、去嵌套卡片 | `settings.png`、`settings-scrolled.png` | 命中（视觉） | 主题模式/对比度改为 SegmentedButton；下拉/开关行 56dp 级行高；字幕区 字号 100% 滑块与背景不透明度 60% 滑块可见。滑块读屏范围/步进语义、键盘焦点未用 TalkBack 验证；「关于」弹窗滚动未截取 |
| 设置 深色 | 1.4 深色 token | `settings-dark.png` | 命中（目视） | 未做对比度扫描 |
| 设置 800dp | 8.4 单栏最大阅读宽度 | `settings-expanded.png` | 命中 | — |

### 2.2 宽屏场景（1800×2560 @320dpi = 900dp；另附 800dp/840dp/1600dp 对照）

| 场景 | 审计问题 | 修复证据(截图名) | 状态 | 残留 |
|---|---|---|---|---|
| 首页 900dp | 1.4 宽屏 rail + 3 列网格 | `home-expanded-900dp.png` | 命中 | 左 rail 5 项中文可点（进入「我的」等页面成功）；3 列网格 |
| 首页 800dp | 1.4 Medium 用 80dp 折叠 rail | `home-expanded.png` | 命中 | rail 5 项图标+标签；2 列网格 |
| 视频 900dp | 4.4 双栏：固定左深色舞台 + 右面板，右宽 `clamp(360dp,34%,460dp)` | `video-expanded-900dp.png` | 命中 | 实测右栏 `[1080,1800]=720px=360dp`；播放器已加载出画面帧（含弹幕与控制条：音量/锁定/全屏等宽屏控件齐全）。左舞台高约 830dp，16:9 播放器垂直居中，上下大片深色舞台为设计结果 |
| 视频 840dp | 839→840dp 切换不重建内容、双栏右栏下限 360dp | `video-expanded-840dp.png` | 命中 | 实测右栏 `[960,1680]=720px=360dp`；截图时网络错误面板在播放器内 |
| 视频 1600dp | 大屏右栏上限 460dp | `video-expanded-1600dp.png` | 命中 | 实测右栏 920px=460dp；截图时播放器显示网络错误面板 |
| 视频 800dp | Medium 单栏（<840dp 断点） | `video-expanded.png` | 命中 | 单栏：播放器 + Tabs + 内容；截图时播放器显示「网络不可用」错误面板 |
| 番剧/动态/消息/我的 900dp | 6.4/7.4 宽屏 rail + 居中状态/单栏内容 | `bangumi-expanded-900dp.png`、`dynamic-expanded-900dp.png`、`messages-expanded-900dp.png`、`profile-expanded-900dp.png` | 命中 | rail 5 项正常；门禁文案同 compact |
| 设置 900dp | 8.4 双栏：M3 NavigationRail + 右栏首项 SettingsSectionTitle | `settings-expanded-900dp.png` | 命中 | 左 rail 6 分区（外观/播放/弹幕/内容与隐私/存储/关于）+ 选中指示器；右栏以「外观」SectionTitle 开头 |
| 设置 800dp | 单栏 | `settings-expanded.png` | 命中 | 同上 §2.1 |

### 2.3 深色与字体 200% 专项

| 场景 | 检查点 | 修复证据(截图名) | 状态 | 残留 |
|---|---|---|---|---|
| 深色 首页 | 深色 token、文字对比 | `home-dark.png` | 命中 | 见 §2.1；底栏单「首页」 |
| 深色 视频 | 播放器 chrome 固定色、深色背景 | `video-dark.png` | 命中 | — |
| 深色 设置 | 深色卡片与分段控件 | `settings-dark.png` | 命中 | — |
| 200% 首页 | meta 截断检查 | `home-font200.png` | 命中 | UP 名省略、播放量保留、无重叠；底栏单「首页」 |
| 200% 视频 chrome | 控件溢出检查 | `video-font200-chrome.png` | 部分 | 顶栏：返回 + 标题截断「捡的石...」+ 画质自动 + 弹幕 + 更多（可接受）。底栏只剩 播放 / 00:00 / 进度 / 全屏 / 更多：**倍速 1x 消失**（compact 常规态有的控件被挤出或隐藏） |
| 200% 视频 简介 | 操作条与简介区检查 | `video-font200-info.png` | 部分 | 操作条 5 项标签完整，但计数行（14.9万 / 4713 / 9791 / 1623）被操作条固定高度下边缘横向裁切一半；「展开简介」落在首屏折叠线以下（可滚动到达） |

## 3. 交互抽查与量取

| 检查项 | 方法 | 实测 | 判定 |
|---|---|---|---|
| 视频页滚动时播放器固定页顶（v3 验收） | uiautomator：评论 Tab 内连续两次上滑（540,1800→540,900），对比滚动前后节点 bounds | 滚动前/后「播放器」均为 `[0,256][1080,864]`；Tabs（简介/评论/推荐）固定在 `y=901..953`；评论标题与热门/最新筛选 `y=1011..1219` 保持不动；评论列表内容上移（首条「大原老院院长」滚出，回复节点上移）。截图 `video-scrolled.png` | 命中 |
| 宽屏右栏宽度 | 按 `calculateVideoGeometry` 公式 + 实测 uiautomator/截图像素换算（dp = px / 2 @320dpi） | 840dp 屏：右栏 720px = 360dp（`[960,1680]`）；900dp：720px = 360dp（`[1080,1800]`）；1600dp：920px = 460dp（`[2280,3200]`）。与 `clamp(360dp, 34%, 460dp)` 一致：840×0.34=285.6→360，900×0.34=306→360，1600×0.34=544→460 | 命中 |
| 返回键行为 | adb `input keyevent 4` | ① 倍速 sheet 打开时返回：先关 sheet，仍停留在视频页。② 全屏时返回：退出全屏，仍在视频页（播放器回到 `[0,256][1080,864]`，`video-after-back-fullscreen.png`）。③ 视频页返回：回到上一页面（800dp 下返回后出现首页「推荐/热门」）。④ 预测返回动画/手势中途取消：adb 无法验证，需人工录屏 | 命中（①②③）；④ 标注未验证 |
| 窗口尺寸切换 | `wm size`/`wm density` 连续切换 compact(1080×2400@420) → 1800×2560@320 → 1680×2560@320 → 3200×2560@320 → 1600×2560@320 → compact | 全程无崩溃、无黑屏、无 Activity 重建症状；播放中（compact）切到 900dp 后视频继续渲染（`video-expanded-900dp.png`） | 命中 |
| 播放能力 | MediaCodec/ExoPlayer logcat + 截图 | compact 下 `c2.goldfish.h264.decoder` 启动并出画面（`video-playing.png`、`video-detail.png`、`player-controls.png`）。验证中段（约 15:17 起）模拟器外网中断：`logcat` 有 `NetworkMonitor PROBE_HTTPS / PROBE_FALLBACK … SocketTimeoutException`，`ping 223.5.5.5` 100% 丢包；播放器内显示「网络不可用 / 检查网络连接后重试 / 重试」错误面板，点击「重试」后因网络未恢复仍停留错误态 | 播放此前已验证；后续播放器画面受环境网络影响（非应用崩溃）；错误面板可显示 |
| 底栏可点项 | uiautomator 节点统计 | compact 底栏 1 个可交互项（首页），宽屏 rail 5 项 | 未命中（§1） |

## 4. 残留问题清单

| 级别 | 问题 | 证据 | 建议 |
|---|---|---|---|
| P0 | compact 底部导航只渲染「首页」一项，其余 4 项缺失；`1297b8e` 与 `f6d4eaf` 均复现 | `home-compact.png`、`bangumi.png`、`dynamic.png`、`messages.png`、`profile-guest.png`、uiautomator bounds（§1） | 修 `AppScaffold.kt:227` `ShortBar`（回退/修正 `ShortNavigationBar` 用法），修后复测 5 项可点 |
| P1 | 200% 字号下视频底栏「倍速 1x」消失（仅余播放/进度/全屏/更多） | `video-font200-chrome.png` | 底栏在大字号下改滚动/更多菜单收纳并保留倍速入口 |
| P1 | 200% 字号下视频操作条计数被固定高度裁切 | `video-font200-info.png` | 操作条高度随字号增长或计数换行/隐藏 |
| P2 | 推荐 Tab 空态无行动按钮，且当前访客/网络下始终为空 | `video-recommend.png` | 确认推荐接口是否接线；空态补行动入口或与审计说明对齐 |
| P2 | 900dp 双栏左舞台内 16:9 播放器上下大量深色留白 | `video-expanded-900dp.png`、`video-expanded-840dp.png` | 属「固定深色舞台 + 居中播放器」设计结果，记录供设计确认 |
| P2 | 验证期间模拟器外网间歇中断，部分截图播放器显示「网络不可用」错误面板 | `video-fullscreen.png`、`video-expanded.png`、`video-expanded-840dp.png`、`video-expanded-1600dp.png`、`video-after-back-fullscreen.png` | 在稳定网络下补拍全屏/900dp+ 播放帧（如需要） |
| — | 未验证项（需登录/需人工）：登录页三 Tab 与注册/忘记密码、验证码流程、收藏夹子层返回、私信双栏与发送、评论发送与折叠 6 行、关注/点赞状态、TalkBack 读屏与键盘焦点/预测返回动画/Reduce Motion 与 laneE 动效 | — | 交由后续入口测试或人工录屏补齐 |

## 5. 旧/新截图并排对照

> 左：`../shots/`（审计旧图）；右：`../shots-after/`（修复后新图）。

| 旧图 | 新图 |
|---|---|
| ![](../shots/home-compact.png) | ![](../shots-after/home-compact.png) |
| ![](../shots/home-dark.png) | ![](../shots-after/home-dark.png) |
| ![](../shots/home-expanded.png) | ![](../shots-after/home-expanded.png) |
| ![](../shots/home-expanded-900dp.png) | ![](../shots-after/home-expanded-900dp.png) |
| ![](../shots/search.png) | ![](../shots-after/search-input.png) ![](../shots-after/search-results.png) |
| ![](../shots/video-detail.png) | ![](../shots-after/video-detail.png) |
| ![](../shots/video-playing.png) | ![](../shots-after/video-playing.png) |
| ![](../shots/player-controls.png) | ![](../shots-after/player-controls.png) |
| ![](../shots/speed-sheet.png) | ![](../shots-after/speed-sheet.png) |
| ![](../shots/video-dark.png) | ![](../shots-after/video-dark.png) |
| ![](../shots/video-expanded.png) | ![](../shots-after/video-expanded.png) |
| ![](../shots/video-expanded-900dp.png) | ![](../shots-after/video-expanded-900dp.png) |
| ![](../shots/dynamic.png) | ![](../shots-after/dynamic.png) |
| ![](../shots/bangumi.png) | ![](../shots-after/bangumi.png) |
| ![](../shots/messages.png) | ![](../shots-after/messages.png) |
| ![](../shots/profile-guest.png) | ![](../shots-after/profile-guest.png) |
| ![](../shots/settings.png) | ![](../shots-after/settings.png) |
| ![](../shots/settings-scrolled.png) | ![](../shots-after/settings-scrolled.png) |
| ![](../shots/settings-expanded.png) | ![](../shots-after/settings-expanded.png) |
| ![](../shots/settings-expanded-900dp.png) | ![](../shots-after/settings-expanded-900dp.png) |

补充新图（旧审计无对应旧图）：`home-splash.png`、`home-skeleton.png`、`home-font200.png`、`search-typed.png`、`video-comments.png`、`video-comments-fresh.png`、`video-comments-scrolltop.png`、`video-recommend.png`、`video-recommend-scrolled.png`、`video-scrolled.png`、`video-fullscreen.png`、`video-after-back-fullscreen.png`、`video-expanded-840dp.png`、`video-expanded-1600dp.png`、`video-font200-chrome.png`、`video-font200-info.png`、`settings-dark.png`、`bangumi-expanded-900dp.png`、`dynamic-expanded-900dp.png`、`messages-expanded-900dp.png`、`profile-expanded-900dp.png`。

## 6. 证据清单（shots-after）

| 分组 | 文件 |
|---|---|
| 首页 | `home-splash.png`、`home-skeleton.png`、`home-compact.png`、`home-dark.png`、`home-font200.png`、`home-expanded.png`、`home-expanded-900dp.png` |
| 搜索 | `search-input.png`、`search-typed.png`、`search-results.png` |
| 视频 | `video-playing.png`、`video-detail.png`、`player-controls.png`、`speed-sheet.png`、`video-scrolled.png`、`video-comments.png`、`video-comments-fresh.png`、`video-comments-scrolltop.png`、`video-recommend.png`、`video-recommend-scrolled.png`、`video-fullscreen.png`、`video-after-back-fullscreen.png`、`video-dark.png`、`video-expanded.png`、`video-expanded-840dp.png`、`video-expanded-900dp.png`、`video-expanded-1600dp.png`、`video-font200-chrome.png`、`video-font200-info.png` |
| 动态/番剧/私信 | `dynamic.png`、`dynamic-expanded-900dp.png`、`bangumi.png`、`bangumi-expanded-900dp.png`、`messages.png`、`messages-expanded-900dp.png` |
| 我的/设置 | `profile-guest.png`、`profile-expanded-900dp.png`、`settings.png`、`settings-scrolled.png`、`settings-dark.png`、`settings-expanded.png`、`settings-expanded-900dp.png` |

## 7. 复现命令

```bash
ADB="/c/Users/Administrator/.local/bin/adb.cmd"
cd C:/Repos/Bilume
./gradlew installDebug
$ADB shell am force-stop app.bilume
$ADB shell am start -n app.bilume/.MainActivity
# compact 组
$ADB shell wm size reset && $ADB shell wm density reset
# 900dp 组
$ADB shell wm size 1800x2560 && $ADB shell wm density 320
# 深色 / 字体 200%
$ADB shell cmd uimode night yes            # 恢复 no
$ADB shell settings put system font_scale 2.0   # 恢复 1.0
# 截图 / 节点树
$ADB exec-out screencap -p > out.png
$ADB shell uiautomator dump /sdcard/uir.xml && $ADB shell cat /sdcard/uir.xml
```

环境恢复状态：`wm size` 已 reset（Physical 1080×2400）、`wm density` reset（420）、`cmd uimode night no`、`font_scale 1.0`；当前安装包为 `f6d4eaf`（阻断项复测用），截图来自 `1297b8e`。未改动任何仓库源码（`git status` 仅新增 `docs/audit-2026-12-23/shots-after/` 与本报告）。
