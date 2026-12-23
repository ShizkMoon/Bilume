# 参考实现对照：Bilume 设计审计

调研范围：8 个本地仓库只读扫描，路径均相对各仓库根。未找到的内容在对应小节标注「未找到」。

## 1. biliplus（0xlau/biliplus，浏览器扩展）

### 可借鉴做法

- 倍速范围、夹紧与格式化集中在一处：`RATE_MIN = 0.1`、`RATE_MAX = 5`、`RATE_STEP = 0.1`；`normalizeRate` 夹紧后保留两位小数，`formatRate` 整数补 `.0`、小数去尾 0。`scripts/stepless-video-rate.js:13-16`, `scripts/stepless-video-rate.js:55-69`
- 倍速面板三个入口各司其职：滑杆与数字输入步进 0.05，键盘与滚轮步进 0.1；双击倍速按钮回 1.0x；输入框 Enter 提交并收起，Esc 还原并收起。`scripts/stepless-video-rate.js:586-590`, `scripts/stepless-video-rate.js:617-658`
- 全局倍速快捷键限定在播放器存在且焦点不在可编辑控件时生效：`-` / `+` 微调，`0` 重置，忽略 Ctrl/Meta/Alt 与输入法组合。`scripts/stepless-video-rate.js:75-107`, `scripts/stepless-video-rate.js:690-703`
- 倍速记忆是独立开关，持久化只在「记住上次倍速」开启时发生；关闭总开关只暂停功能，不采纳站点当前 1.0x，也不覆盖已保存倍速。`scripts/stepless-video-rate.js:503-509`, `scripts/stepless-video-rate.js:951-953`
- 切换视频的过渡保护完整：`loadstart`、`emptied`、`loadedmetadata`、`canplay`、`playing` 都触发重设，设 3200ms 守卫窗口并按 `[0, 80, 260, 800, 1800, 3000]`ms 重放，应对 SPA 替换 video 元素。`scripts/stepless-video-rate.js:16-17`, `scripts/stepless-video-rate.js:205-233`, `scripts/stepless-video-rate.js:300-318`
- 尊重原生入口的选择：守卫窗口外的 `ratechange` 视为用户通过 B 站原生菜单设置的倍速，采纳并同步 UI。`scripts/stepless-video-rate.js:163-167`, `scripts/stepless-video-rate.js:335-352`
- 面板贴在触发按钮上方，避免指针移入面板时穿过死区反复触发显隐；移出后 260ms 延时收起，且焦点仍在控件内时不收起。`css/stepless-video-rate-btn.css:41-48`, `scripts/stepless-video-rate.js:511-535`
- 可访问性基础齐全：`aria-haspopup="dialog"`、`aria-expanded`、`aria-hidden`、滑块 `aria-label`、sr-only 标签、`:focus-visible` 1px 描边、`prefers-reduced-motion` 去掉 80ms 过渡。`scripts/stepless-video-rate.js:553-600`, `css/stepless-video-rate-btn.css:28-37`, `css/stepless-video-rate-btn.css:167-177`, `css/stepless-video-rate-btn.css:209-212`
- 克制原则写明并落地：设计原则为「不影响原始外观、保持哔哩哔哩的一贯风格」；首页清爽模式只切属性不删节点，关闭后可恢复；播放设置收成一组而非一排开关；连播默认 `keep`。`README.zh.md:81-84`, `scripts/clean-home-page.js:1-4`, `settings/settings.html:119-123`, `settings/js/settings.js:1-4`

### 反面/不采纳项

- 倍速面板没有预设档位，0.1x 到 5x 长距离调值依赖拖滑杆或连续按键；对遥控器/触屏不友好。`scripts/stepless-video-rate.js:586-590`, `scripts/stepless-video-rate.js:649-657`
- 滑杆步进 0.05 与键盘/滚轮步进 0.1 不一致，同一档位在不同入口的可达值不同，UI 会显示 0.05 精度而键盘跳 0.1。`scripts/stepless-video-rate.js:588`, `scripts/stepless-video-rate.js:15`, `scripts/stepless-video-rate.js:654`
- 倍速恢复靠 6 次硬编码定时器补丁，属于针对站点 SPA 的兼容手段；Bilume 自有播放器不应照搬。`scripts/stepless-video-rate.js:17`, `scripts/stepless-video-rate.js:300-318`
- 全应用仅倍速与「换一换 R」等零散键位，未找到统一的快捷键清单或帮助面板。`scripts/stepless-video-rate.js:86-107`, `README.zh.md:135`

## 2. Orbit（B 站客户端参考实现，重点 Vision 模块）

### 可借鉴做法

- 键位与动作分为两层：`PlaybackKey` 映射物理键，`playbackKeyAction(key, controlsVisible)` 纯函数决定行为；控件可见时左右/确认/上下交给焦点系统（`PASS`），控件隐藏时左右快退快进 10 秒，确认/上下唤出控件。`vision/src/commonMain/kotlin/com/qx/orbit/bili/vision/VisionPlaybackPolicy.kt:107-126`, `vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:408-429`
- 平台键位映射明确：Android 遥控器 DPAD/Enter/Media 键与空格；桌面 Enter/方向键/空格。`vision/src/androidMain/kotlin/com/qx/orbit/bili/vision/VisionAndroidPlayback.kt:52-64`, `vision/src/desktopMain/kotlin/com/qx/orbit/bili/vision/VisionDesktopPlayback.kt:65-72`
- 键位说明直接列在设置页「遥控器与键盘」，含九键输入与播放器键位。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionSettingsScreen.kt:327-344`
- 按键消费防护：`KeyUp` 时归还上一次消费的键，避免抬起事件被焦点系统再次处理。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:405-408`
- 焦点可见性统一由两个工具承担：键盘输入模式下 `withFrameNanos` 后请求焦点；`visionFocusBorder` 给 2dp primary 边框；键盘模式最小高度 48dp、触摸 40dp。`vision/src/commonMain/kotlin/com/qx/orbit/bili/vision/VisionFocusPolicy.kt:21-42`
- 列表项聚焦同时改形状、边框与语义：`shapes.medium` 到 `extraLarge`、3dp primary 边框、`selected` 与 `Role.RadioButton`。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerEpisodePicker.kt:55-70`
- 自动隐藏条件完整：仅播放中、非缓冲、无错误、未拖动、超时大于 0，且未打开画质/倍速/选集/字幕/弹幕输入时才倒计时。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:326-331`
- 收起后的焦点回收按状态分流：错误去重试、控件隐藏去根节点、选集/倍速弹窗关闭后回原触发器。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:333-343`
- 返回键优先收控件，再退出播放器。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:184-186`
- 画质/分 P 切换失败回滚完整：保留旧 `playback` 继续播放，给「画质切换失败，继续播放原画质」或「选集切换失败，继续保留原集」提示；新分 P 时由 `playbackSwitchPosition` 把进度清零。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:187-216`, `vision/src/commonMain/kotlin/com/qx/orbit/bili/vision/VisionPlaybackPolicy.kt:15-16`
- 请求画质未获授权时不静默成功，用实际画质文案提示。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:205`
- 轮询随可见性伸缩：控件可见或有字幕才 250/200ms 轮询 UI 与字幕，弹幕 100ms，进度 15s，且仅前台播放中。`vision/src/commonMain/kotlin/com/qx/orbit/bili/vision/VisionPlaybackPolicy.kt:77-91`, `vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:288-325`
- 桌面帧背压：`framePending` 原子标记丢弃渲染未跟上时的旧帧，发布时关闭上一张 `Image`，防止帧堆积。`vision/src/desktopMain/kotlin/com/qx/orbit/bili/vision/DesktopMpvPlayerAdapter.kt:137-156`, `vision/src/desktopMain/kotlin/com/qx/orbit/bili/vision/DesktopVisionPlayerAdapter.kt:203-226`
- 弹幕帧节奏有实机测试：按 Choreographer vsync 采样，验证 0.5/1/2 倍速保持同一显示节奏、暂停即停。`vision/src/androidDeviceTest/kotlin/com/qx/orbit/bili/vision/VisionDanmakuFramePacingTest.kt:26-31`, `vision/src/androidDeviceTest/kotlin/com/qx/orbit/bili/vision/VisionDanmakuFramePacingTest.kt:79-92`
- 播放器设置项保持少量：自动隐藏提供 4.5 秒 / 8 秒 / 不自动隐藏，并注明暂停、缓冲、拖动、异常时不隐藏。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionSettingsScreen.kt:309-317`, `vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPreferences.kt:25`, `vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPreferences.kt:51`
- 自适应导航：窄屏底部 NavigationBar 5 项，宽屏 NavigationRail，消息入口带 99+ 徽标。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionHomeScreen.kt:109-165`
- 播放器图标按钮聚焦同时改色与圆角：56dp 按钮，聚焦时 28dp 到 16dp 圆角并加 3dp 边框，用 `fastSpatialSpec`/`fastEffectsSpec`。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:570-591`

### 反面/不采纳项

- 播放器倍速只有 6 个固定档，没有无级调速和手势/滚轮微调。`vision/src/commonMain/kotlin/com/qx/orbit/bili/vision/VisionPlaybackPolicy.kt:11-13`, `vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:391-404`
- 快进快退硬编码 10 秒不可配置；桌面未映射 Media 键，跨端键位不齐。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:424-425`, `vision/src/desktopMain/kotlin/com/qx/orbit/bili/vision/VisionDesktopPlayback.kt:65-72`
- 弹窗关闭后的焦点回收依赖 `restoreEpisodeFocus` / `restoreSpeedFocus` 布尔中转位，状态位随弹窗类型增长易漏。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:91-94`, `vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:333-343`
- `VisionPlayerScreen.kt` 单文件 596 行，集弹窗、焦点、轮询、手势入口于一体，可拆。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:1-596`
- 桌面帧发布用 `SwingUtilities.invokeLater` 逐帧投递，无显式帧率目标，仅靠背压丢帧；高刷新率适配未验证。`vision/src/desktopMain/kotlin/com/qx/orbit/bili/vision/DesktopVisionPlayerAdapter.kt:213-225`
- 除播放器与九键输入、图片翻页外，未找到全应用级键盘快捷键映射表或帮助浮层；设置页只以文字说明播放器键位。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionSettingsScreen.kt:327-344`

## 3. BiliPai

### 可借鉴做法

- 自动隐藏接入无障碍与窗口状态：焦点在控件内、读屏探索开启、窗口失焦、非 RESUMED 都取消计时，并用 `calculateRecommendedTimeoutMillis` 放大超时。`app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PlayerControlsAutoHide.kt:30-73`
- 自动隐藏支持用户选择 -1/8/15/30 秒或默认值，未选择时走调用方默认。`app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PlayerControlsAutoHide.kt:23-28`
- 听视频形成完整能力清单：沉浸式与黑胶模式、歌词、队列、定时关闭、系统媒体控制、Android Auto、桌面小组件、后台播放、画中画、DLNA/Google Cast。`README.md:25-26`, `docs/wiki/SYSTEM_MEDIA.md:1-50`
- 定时关闭淡出有边界、预设与恢复：默认 12s，范围 3 到 120s，预设 5/12/20/30s，200ms 步进，剩余时长不足时按比例缩短，取消时恢复原音量。`app/src/main/java/com/android/purebilibili/feature/audio/player/SleepTimerFadePolicy.kt:9-40`, `app/src/main/java/com/android/purebilibili/feature/audio/player/PlayerVolumeFadeController.kt:12-30`
- 封面取色按面积与色相聚合：先取面积最大 swatch，再合并 24° 内色相人口并设 20% 面积阈值，低彩度或过暗过亮不参与。`app/src/main/java/com/android/purebilibili/feature/home/components/cards/VideoCardCoverColorStore.kt:179-224`
- 取色成本有上限：512 条内存 LRU、磁盘 1024 条、2 路并发、同封面 in-flight 去重、命中缓存不排队。`app/src/main/java/com/android/purebilibili/feature/home/components/cards/VideoCardCoverColorStore.kt:29-100`, `app/src/main/java/com/android/purebilibili/feature/home/components/cards/VideoCardCoverColorDiskCache.kt:70`
- 取色区域覆盖整张封面，避免字幕、边缘高光或底部渐变主导；壁纸取色开启时封面色只作回退。`app/src/main/java/com/android/purebilibili/feature/home/components/cards/VideoCardAdaptiveTintPolicy.kt:103-116`, `app/src/main/java/com/android/purebilibili/feature/home/components/cards/VideoCardAdaptiveTintPolicy.kt:124-129`
- 播放器快捷键做成可自定义槽位：动作枚举覆盖播放、快进、音量、静音、剧场、全屏、弹幕、三连、截图、锁屏、上下 P、倍速；短/长跳 5s/10s。`app/src/main/java/com/android/purebilibili/feature/video/player/PlayerKeyboardPolicy.kt:40-62`, `app/src/main/java/com/android/purebilibili/feature/video/player/PlayerKeyboardPolicy.kt:64-80`

### 反面/不采纳项

- 液态玻璃可调参数爆炸：`LiquidGlassTuning` 25 个字段，覆盖模式、进度、强度、渐进模糊、着色、折射、色散、可读性、畸变；另有 0.01 色散死区补偿和 3-tap/7-tap 分支。`app/src/main/java/com/android/purebilibili/feature/home/components/LiquidGlassTuning.kt:14-40`, `app/src/main/java/com/android/purebilibili/feature/home/components/LiquidGlassTuning.kt:53-80`, `app/src/main/java/com/android/purebilibili/feature/home/components/LiquidGlassShader.kt:15-56`
- 玻璃可读性用 PixelCopy 抓 24x8 区域并在独立 HandlerThread 轮询，按亮度 0.58/0.42 双阈值反向调色，带 Mutex、350ms 初始延迟与 1500ms 最小采样间隔。`app/src/main/java/com/android/purebilibili/feature/home/components/LiquidGlassAdaptiveReadability.kt:52-62`, `app/src/main/java/com/android/purebilibili/feature/home/components/LiquidGlassAdaptiveReadability.kt:277-300`, `app/src/main/java/com/android/purebilibili/feature/home/components/LiquidGlassReadabilitySampling.kt:7-8`
- 组件体量失控：`BottomBar.kt` 6647 行，`ProfileScreen.kt` 7341 行，`HomeScreen.kt` 4282 行；设置拆成 40 个 screen 文件，`PlaybackSettingsScreen.kt` 5222 行、`AppearanceSettingsScreen.kt` 3479 行。`app/src/main/java/com/android/purebilibili/feature/home/components/BottomBar.kt:1-6647`, `app/src/main/java/com/android/purebilibili/feature/profile/ProfileScreen.kt:1-7341`, `app/src/main/java/com/android/purebilibili/feature/settings/screen/PlaybackSettingsScreen.kt:1-5222`, `app/src/main/java/com/android/purebilibili/feature/settings/screen/AppearanceSettingsScreen.kt:1-3479`
- `BottomControlBar` 单函数 50+ 参数，把进度、倍速、画质、字幕、AI 音频、Anime4K、热力、章节、AB 循环、弹幕、菜单源与 10 个回调塞进同一入口。`app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/BottomControlBar.kt:180-250`
- 底栏并列 6 项（推荐/动态/刷视频/历史/听视频/我的），历史占一级入口，主次失衡。`app/src/main/java/com/android/purebilibili/feature/home/components/BottomBar.kt:253-298`
- 主题三套并存（Material 3 / Miuix / 液态玻璃）再叠加动态取色、皮肤包与颜色过渡，外观设置变成主题实验室。`README.md:32`, `app/src/main/java/com/android/purebilibili/core/theme/Theme.kt:194`, `app/src/main/java/com/android/purebilibili/core/store/home/LiquidGlassSettingsStore.kt:17`
- 设置页覆盖 M3E 之外的自造样式与预设（外观配方、卡片动效编辑器、图标实时取色编辑），可维护面远大于收益。`app/src/main/java/com/android/purebilibili/feature/settings/AppearanceRecipeDialog.kt`, `app/src/main/java/com/android/purebilibili/feature/settings/CardMotionEditor.kt`, `app/src/main/java/com/android/purebilibili/feature/settings/BiliPaiIconLiveColorEditor.kt`

## 4. myBV（BV Expressive 重设计）

### 可借鉴做法

- 三端结构集中在一个 `AppShell`：手机 `PhoneNavBar` 叠底、平板 `WideNavigationRail` 收起 96dp / 展开 220dp、电视自绘 `TvRail` 聚焦展开 76dp 到 196dp；非一级页隐藏导航。`docs/design/IMPLEMENTATION_PROMPT.md:991-1034`
- 一级页滚动内容通过 `LocalBottomBarPadding` 预留 64dp + navigationBars inset；刷刷页底栏改黑 α0.72 叠在视频上，视频不让位。`docs/design/IMPLEMENTATION_PROMPT.md:997-999`, `docs/design/IMPLEMENTATION_PROMPT.md:1006-1010`, `docs/design/IMPLEMENTATION_PROMPT.md:1169`
- 焦点效果只在 DPad 输入模式出现，触摸无放大无描边；视频卡只给封面区域画 3dp 外描边，封面圆角 16dp 到 22dp 弹簧变形。`docs/design/IMPLEMENTATION_PROMPT.md:574-590`, `docs/design/IMPLEMENTATION_PROMPT.md:792`
- 焦点规则收敛为一个 `focusRing` 与一个 `bvFocus`，按组件类型给参数，避免各处重复实现。`docs/design/IMPLEMENTATION_PROMPT.md:596-668`
- 设置固定 8 个分类且顺序、图标、颜色不变；图标容器统一 `Cookie9Sided` 形状，三种容器色轮转。`docs/design/IMPLEMENTATION_PROMPT.md:1484-1500`
- 手机设置列表进详情，平板左列 380dp、右栏圆角 28 分栏，电视左列 300dp、右栏圆角 28 且「左列聚焦即切换右栏」。`docs/design/IMPLEMENTATION_PROMPT.md:1513-1517`
- 首页层级固定：头像 40dp 加搜索框，三 tab（推荐/热门/分区），精选轮播、继续观看、为你推荐；未登录或无历史时整块隐藏，不留空壳。`docs/design/IMPLEMENTATION_PROMPT.md:1063-1145`
- 封面局部主题成本受控：112px 小图、URL 缓存 256 条、materialkolor 取色、失败回退 primary、取到后颜色过渡，且只在详情/播放器/刷刷生效并可在设置关闭。`docs/design/IMPLEMENTATION_PROMPT.md:488-545`, `docs/design/IMPLEMENTATION_PROMPT.md:1508`
- 播放器控制层统一：单击显隐、3 秒无操作淡出；菜单一律右侧面板，平板 340dp、电视 300dp 双列分类；电视菜单打开时底部控件 `end` 改 340dp 让位。`docs/design/IMPLEMENTATION_PROMPT.md:1276-1330`
- 电视菜单内容按分类组织（画面/弹幕/字幕/其他），每类单选项显示 ✓ 与 `secondaryContainer`。`docs/design/IMPLEMENTATION_PROMPT.md:1318-1330`
- 落地验证有实测数据：电视焦点死锁用修复前后 93.7 万像素变化验证，风控 -352 用带/不带 Referer 的 curl 对照定位。`bv-redesign-test-report.md:20-32`, `bv-redesign-test-report.md:50-80`

### 反面/不采纳项

- 实现提示词大量使用绝对坐标（left 96 / top 74、宽 340、高 266 等），跨尺寸适配空间小，换设备需重调。`docs/design/IMPLEMENTATION_PROMPT.md:1063-1145`, `docs/design/IMPLEMENTATION_PROMPT.md:1276-1330`
- 电视焦点放大 1.08 到 1.10 加 14dp 光晕与 zIndex，未给低端电视绘制成本或帧时间预算。`docs/design/IMPLEMENTATION_PROMPT.md:580-582`
- 封面局部主题连播放器一起换色，视频切换时整屏色彩变化，阅读稳定性依赖取色时序，未见实测记录。`docs/design/IMPLEMENTATION_PROMPT.md:488-574`, `docs/design/IMPLEMENTATION_PROMPT.md:1278`

## 5. bilimiao2

### 可借鉴做法

- 首页 tab 可配置：时光姬（默认首位）、推荐、热门，可分别关闭，并可用 `entryView` 指定初始页。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/pages/home/HomePage.kt:120-200`
- 首页 tab 用 `TabRow` + `DrawerAwareHorizontalPager` + `SaveableStateProvider`，切 tab 保留滚动与状态；双击 tab 发回顶事件。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/pages/home/HomePage.kt:328-405`
- 控制器可见性用请求源模型：`alwaysOnRequests`、`progressBarRequesters`、`inlineProgressSliderRequesters` 三组优先级；`rememberAlwaysOnRequester` 用 `DisposableEffect` 在销毁时自动取消请求。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/PlayerControllerState.kt:220-345`
- 菜单展开期间请求 `alwaysOn`，关闭自动恢复隐藏；长按全屏菜单、更多菜单、顶栏与底栏 hover 都注册 requester。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/BiliVideoScaffold.kt:449-452`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/BiliVideoScaffold.kt:683-685`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/BiliVideoScaffold.kt:903-905`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/VideoScaffold.kt:256`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/VideoScaffold.kt:310`
- 自动隐藏 3 秒，触摸与桌面鼠标两套触发；控制器可见时隐藏底部细进度条，控制器隐藏时细条接管进度，避免双进度。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/gesture/PlayerGestureHost.kt:53-54`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/gesture/PlayerGestureHost.kt:236-257`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/VideoScaffold.kt:81`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/VideoScaffold.kt:124`
- 键盘快捷键有单一键位表并映射到帮助浮层，H/? 切换、展示 5 秒：Space/K、H/?、方向/Shift+方向/PageUp/PageDown/Home/End、1-9/0、音量、A/D/S/M、F/Esc/B。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/gesture/PlayerKeyboardShortcutSpec.kt:24-62`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/BiliVideoScaffold.kt:811`
- 倍速预览与提交分离：拖动 Slider 调 `previewSpeed` 实时改播放器，松手 `commitSpeed` 才回调持久化；范围 0.5 到 2.5 可配置，键盘步长 0.1 与 Slider 一致。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/PlaybackSpeedControls.kt:10-70`
- 一级路由只有首页与动态，`BottomBarBackStack` 给每个一级路由独立返回栈，切 tab 不互相污染。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/MainComposeHost.kt:94-95`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/common/navigation/BottomBarBackStack.kt:20-29`
- 返回语义分层：播放中长按返回弹网格面板（返回首页/退出播放），未播放长按回当前 tab 根；先收浮层再改导航。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/MainComposeHost.kt:253-270`

### 反面/不采纳项

- Compose 源码中未找到实际底栏 UI，只有 `BottomBarBackStack` 状态类；iOS 侧 `IsNavigationBarHidden` 指系统导航栏，不等于应用底栏。导航呈现主要在页面菜单与 `NavDisplay`，与「底栏」直觉不一致。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/MainComposeHost.kt:427-446`, `ios-app/shared/src/iosMain/kotlin/cn/a10miaomiao/bilimiao/ios/MainViewController.kt:165`
- 首页标题用 `"bilimiao\n-\n首页"` 拼接，界面标题依赖字符串 hack。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/pages/home/HomePage.kt:309-313`
- 关闭推荐与热门后首页只剩时光姬，设置允许把首页削成单页；`TabRow` 仍固定渲染。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/pages/home/HomePage.kt:187-200`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/pages/home/HomePage.kt:364-392`
- 控制器有四档 `ControllerVisibility` 与三组请求列表，理解成本高于 Orbit 的单一超时条件；未见对应架构文档。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/PlayerControllerState.kt:220-345`
- 未找到平板/电视导航轨或大屏自适应导航实现；当前只有手机单栏页面结构。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/MainComposeHost.kt:427-446`

## 6. material-3-expressive-catalog

### 可借鉴做法

- `ButtonGroup` 标准用法：`overflowIndicator` 接收 `menuState`，展开/收起菜单；超出项自动折叠到「更多」。`app/src/main/java/com/cavin/material3expressivecatalog/components/buttongroup/ButtonGroupComposable.kt:26-49`
- 连体 `ButtonGroup` 用 `ToggleButton` 加 `ButtonGroupDefaults.connectedLeadingButtonShapes()` / `Middle` / `Trailing`，项间距 `ConnectedSpaceBetween`，并给每项 `Role.RadioButton` 语义。`app/src/main/java/com/cavin/material3expressivecatalog/components/buttongroup/ConnectedButtonGroupComposable.kt:47-84`
- 连体组内不等宽用权重 1 / 1.5 / 1，选中项图标从 Outlined 切 Filled，文字不变。`app/src/main/java/com/cavin/material3expressivecatalog/components/buttongroup/ConnectedButtonGroupComposable.kt:58-83`
- `ToggleButton` 的图标切换与形状：`FilledIconToggleButton` 用 `IconButtonDefaults.toggleableShapes()`，未选中 Outlined、选中 Filled；普通按钮用 `ButtonDefaults.shapes()` 获得 M3E 形变。`app/src/main/java/com/cavin/material3expressivecatalog/components/buttons/ButtonComposables.kt:72-137`
- `LoadingIndicator`、`ContainedLoadingIndicator` 与波浪进度示例齐全：容器加载带确定性进度用 `spring(DampingRatioNoBouncy, StiffnessVeryLow, visibilityThreshold = 1/1000f)`；圆形波浪容器比默认尺寸放大到 52dp 并用 8dp 圆头描边。`app/src/main/java/com/cavin/material3expressivecatalog/components/progressindicators/ProgressIndicatorComposables.kt:53-125`
- 下拉刷新示例用 `PullToRefreshDefaults`、`rememberPullToRefreshState`、`LinearOutSlowInEasing` 计算指示器位移。`app/src/main/java/com/cavin/material3expressivecatalog/components/progressindicators/RefreshIndicatorComposable.kt:42-80`
- `FlexibleBottomAppBar` 加 `AppBarRow` 的溢出模式：内容 `PaddingValues(horizontal = 96.dp)`，`BottomAppBarDefaults.FlexibleFixedHorizontalArrangement`，溢出用 IconButton 展开菜单。`app/src/main/java/com/cavin/material3expressivecatalog/components/bottomappbar/BottomAppBarVariant1.kt:37-90`
- 宽导航轨折叠态的无障碍：顶部按钮提供 `stateDescription` 为 Expanded/Collapsed，图标随目标态切换 Menu/MenuOpen。`app/src/main/java/com/cavin/material3expressivecatalog/components/widenavigationrail/WideNavigationRail.kt:57-110`
- 底部栏随滚动隐藏的示例：用 `isScrollingUp` 与 `isScrollInProgress` 计算可见性，600ms 级滑入滑出（示例 300ms tween）。`app/src/main/java/com/cavin/material3expressivecatalog/components/bottomappbar/BottomAppBarExpressiveFAB.kt:42-100`

### 反面/不采纳项

- 未找到 Flexible AppBar（`FlexibleTopAppBar`）示例；全站只有普通 `TopAppBar`。`app/src/main/java/com/cavin/material3expressivecatalog/home/HomeScreen.kt:121-127`
- 未找到形状 morph（`MaterialShapes` / `shape` 动画）示例；表达性只体现为 `ButtonDefaults.shapes()` 默认形变。`app/src/main/java/com/cavin/material3expressivecatalog/components/buttons/ButtonComposables.kt:75`
- 未找到「紧凑顶栏 + 无边框视频卡」布局示例；目录只有组件列表页与 2 列网格首页，没有视频卡组件。`app/src/main/java/com/cavin/material3expressivecatalog/home/HomeScreen.kt:121-138`
- 未找到 `MaterialTheme.motionScheme` 的显式使用；动效示例用裸 `spring(...)` 与 `tween(300)`，与 M3E 动效令牌体系脱节。`app/src/main/java/com/cavin/material3expressivecatalog/components/bottomappbar/BottomAppBarExpressiveFAB.kt:46-52`
- 表达性 FAB 用 `CutCornerShape` 自定形状加 `scale` 1.2 弹簧，不是官方形状/尺寸过渡；只能当用法参考，不能当规范。`app/src/main/java/com/cavin/material3expressivecatalog/components/bottomappbar/BottomAppBarExpressiveFAB.kt:46-52`, `app/src/main/java/com/cavin/material3expressivecatalog/components/bottomappbar/BottomAppBarExpressiveFAB.kt:93`
- 全项目仅 2 处 `ExperimentalMaterial3ExpressiveApi`，部分组件处于 alpha（BOM `2025.06.02` 的 `compose-bom-alpha`）；迁移前需核对 API 稳定性。`gradle/libs.versions.toml:10`, `gradle/libs.versions.toml:31`

## 7. 对审计最有价值的 10 条跨仓库观察

1. 自动隐藏要用「请求源」而非单个布尔：bilimiao 的 `rememberAlwaysOnRequester` + `DisposableEffect` 自动清理，Orbit 用弹窗状态列表，BiliPai 再叠加焦点、读屏、窗口失活保护；Bilume 应收敛为一个带 reason 的请求接口并配单元测试。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/PlayerControllerState.kt:315-345`, `vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:327-331`, `app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PlayerControlsAutoHide.kt:30-73`
2. 画质/分 P 切换失败必须保留上一次成功状态并告知实际值：Orbit 保留旧 `playback` 与旧集继续播放，同时提示实际画质；Bilume 的切换流程应照此设计回滚路径。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:187-216`
3. 倍速设计要统一范围、步进、入口与记忆开关：biliplus 的三入口与 opt-in 记忆最完整，bilimiao 的预览/提交分离适合滑杆；Orbit 只有 6 档是明显短板。`scripts/stepless-video-rate.js:13-17`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/components/player/videoplayer/PlaybackSpeedControls.kt:38-70`, `vision/src/commonMain/kotlin/com/qx/orbit/bili/vision/VisionPlaybackPolicy.kt:11-13`
4. 焦点可见性只在键盘/DPad 输入模式强化，触摸不放大量：myBV 在 `BvInputMode.DPad` 才放大描边，Orbit 只在 Keyboard 模式自动请求焦点并放大触控高度到 48dp；焦点样式应集中在一个 Modifier。`docs/design/IMPLEMENTATION_PROMPT.md:574-590`, `vision/src/commonMain/kotlin/com/qx/orbit/bili/vision/VisionFocusPolicy.kt:21-42`
5. 菜单/弹窗打开期间暂停隐藏，关闭后焦点回到触发器：Orbit 对画质、倍速、选集、字幕、弹幕输入逐个排除倒计时，myBV 用侧边面板保持控制层；Bilume 需要同等覆盖每个弹层。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerScreen.kt:326-343`, `docs/design/IMPLEMENTATION_PROMPT.md:1276-1330`
6. 导航层级以 4 到 5 个一级入口为宜：Orbit 手机 5 项加宽屏 Rail，myBV 手机 5 项加三端 Rail，BiliPai 6 项且历史占一级是反例，bilimiao 仅 2 个一级路由。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionHomeScreen.kt:149-165`, `docs/design/IMPLEMENTATION_PROMPT.md:1006-1010`, `app/src/main/java/com/android/purebilibili/feature/home/components/BottomBar.kt:253-298`, `bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/MainComposeHost.kt:94-95`
7. 设置信息架构应固定少量分类：myBV 固定 8 类且顺序颜色不变，Orbit 用分组列表加简短支持文案；BiliPai 40 个设置 screen 与 5000 行单页是膨胀反例。`docs/design/IMPLEMENTATION_PROMPT.md:1484-1518`, `vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionSettingsScreen.kt:309-344`, `app/src/main/java/com/android/purebilibili/feature/settings/screen/PlaybackSettingsScreen.kt:1-5222`
8. 参考实现里没有现成的「紧凑顶栏 + 无边框视频卡」范例：catalog 无视频卡与 Flexible AppBar，最接近的是 myBV 首页与 Orbit 首页；Bilume 这部分需自建并补实机验收。`app/src/main/java/com/cavin/material3expressivecatalog/home/HomeScreen.kt:121-138`, `docs/design/IMPLEMENTATION_PROMPT.md:1063-1145`, `vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionHomeScreen.kt:109-165`
9. 列表项聚焦应同时改形状与语义：Orbit 选集项 `medium` 到 `extraLarge` 加 3dp 边框与 `Role.RadioButton`，catalog 的连体 ToggleButton 用连接形状加 `Role.RadioButton`，myBV 封面圆角 16 到 22；Bilume 列表项可直接借鉴这三组参数。`vision/src/jvmAndAndroidMain/kotlin/com/qx/orbit/bili/vision/VisionPlayerEpisodePicker.kt:55-70`, `app/src/main/java/com/cavin/material3expressivecatalog/components/buttongroup/ConnectedButtonGroupComposable.kt:65-75`, `docs/design/IMPLEMENTATION_PROMPT.md:580`
10. 内容驱动取色要有成本上限且默认克制：myBV 用 112px 缩略图、256 条 LRU、只覆盖详情/播放器/刷刷并可关闭；BiliPai 叠加 512 条内存、1024 条磁盘、2 路并发、in-flight 去重与 PixelCopy 轮询，属于过度工程；Bilume 若做封面取色，按 myBV 档位起步。`docs/design/IMPLEMENTATION_PROMPT.md:488-545`, `app/src/main/java/com/android/purebilibili/feature/home/components/cards/VideoCardCoverColorStore.kt:29-100`, `app/src/main/java/com/android/purebilibili/feature/home/components/LiquidGlassAdaptiveReadability.kt:52-62`

## 8. 封面取色专项对比（myBV 对照 BiliPai）

| 维度 | myBV | BiliPai |
| --- | --- | --- |
| 输入 | 112px 小图 `CoverSeedCache.get` `docs/design/IMPLEMENTATION_PROMPT.md:515-531` | 封面图 48x48 区域缩放聚类 `VideoCardCoverColorStore.kt:179-186` |
| 算法 | materialkolor `themeColors` 取首色 `docs/design/IMPLEMENTATION_PROMPT.md:526` | Palette 聚类后按 24° 色相合并人口与 20% 面积阈值 `VideoCardCoverColorStore.kt:194-224` |
| 缓存 | URL 到 Color 的 256 条 LRU `docs/design/IMPLEMENTATION_PROMPT.md:515-516` | 512 条内存 LRU、1024 条磁盘、in-flight 去重、2 路并发 `VideoCardCoverColorStore.kt:31-60` |
| 生效范围 | 仅详情、播放器、刷刷，可设置关闭 `docs/design/IMPLEMENTATION_PROMPT.md:1508` | 首页卡片动态着色与磨砂底图共用取色 `VideoCardCoverColorStore.kt:43-44` |
| 失败回退 | `Color.Unspecified` 时用当前 primary 并动画过渡 `docs/design/IMPLEMENTATION_PROMPT.md:538-541` | 失败返回 null，由调用方决定 `VideoCardCoverColorStore.kt:179-192` |
| 反面风险 | 播放器整屏随封面换色 `docs/design/IMPLEMENTATION_PROMPT.md:1278` | 多层缓存、并发与采样策略复杂度高 `VideoCardCoverColorStore.kt:31-40` |

## 9. 明确未找到项

- biliplus：未找到预设倍速档位；未找到全站统一快捷键帮助。`scripts/stepless-video-rate.js:586-590`, `README.zh.md:135`
- Orbit：未找到播放器无级倍速；未找到桌面 Media 键映射；未找到除播放器外的全局快捷键表。`vision/src/commonMain/kotlin/com/qx/orbit/bili/vision/VisionPlaybackPolicy.kt:11-13`, `vision/src/desktopMain/kotlin/com/qx/orbit/bili/vision/VisionDesktopPlayback.kt:65-72`
- BiliPai：未找到布局与信息层级的独立设计文档或截图说明文档；仅有截图文件与 README 功能表。`docs/images/`, `README.md:25-32`
- bilimiao2：未找到 Compose 底栏 UI 与平板/电视 Rail 实现。`bilimiao-compose/src/commonMain/kotlin/cn/a10miaomiao/bilimiao/compose/MainComposeHost.kt:427-446`
- material-3-expressive-catalog：未找到 Flexible AppBar、形状 morph、LoadingIndicator 之外的加载页规范、紧凑顶栏加无边框视频卡布局。`app/src/main/java/com/cavin/material3expressivecatalog/home/HomeScreen.kt:121-138`, `app/src/main/java/com/cavin/material3expressivecatalog/components/progressindicators/ProgressIndicatorComposables.kt:94-109`
