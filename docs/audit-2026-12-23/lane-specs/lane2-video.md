你是 Bilume 视频页 v3 迁移泳道的执行者（Kotlin+Compose Material3 Expressive 1.5.0）。仓库 C:/Repos/Bilume。这是审计修复的核心战役：把视频详情页从旧纵向堆叠迁移到 v3 设计。你独占 feature/video/ 模块，别人不会碰。

## 必读输入（先读）
- docs/audit-2026-12-23/draft/03-video.md.log —— 视频章审计全文，4.4 节是你的任务清单，逐条执行
- docs/audit-2026-12-23/draft/09-roadmap.md 9.3 节（四步顺序与验收）
- DESIGN.md 视频页小节（约 101-120 行区域）与 chrome/手势/无障碍相关行
- feature/video 现有源码全景（VideoScreen.kt、VideoDetailContent.kt、PlayerPane.kt、CommentSheet.kt、DanmakuSheets.kt、VideoModels.kt）
- core/designsystem 新 API：BilumePaneSheet、BilumeFixedColors、BilumeStateMessage、骨架门控、bilumeInitialFocus/bilumeFocusBorder（第一泳道已落地，用它们，不要自造）

## 任务（按依赖分四步，全部用 Material3/M3E 原生组件：SecondaryTabRow、HorizontalPager、ModalBottomSheet 等）

### 第一步 · 信息架构迁移（P0）
1. Compact/Medium 单栏：固定顶 16:9 播放器（不随内容滚动），下方 48dp SecondaryTabRow（3dp primary 指示条、1dp outlineVariant 分隔线）+ HorizontalPager，简介/评论/推荐三个互斥分页。弃用「评论预览+查看全部+相关推荐纵向堆叠」结构。
2. Expanded 双栏：左侧固定深色舞台（容器色 #08080B 量级、shapes.medium 外裁切）内嵌 16:9 播放器；右侧面板宽 clamp(360dp, 34%, 460dp)，顶部同一套 SecondaryTabRow+pager。
3. 切页不重置播放进度/弹幕状态；分页内容各自独立滚动；隐藏页不得进入 TalkBack/Tab 焦点链。

### 第二步 · chrome 与控件层（P0）
4. 播放器控件容器/scrim 改用 BilumeFixedColors：容器 ≥#8C000000，scrim 自适应高度不重叠覆盖画面。
5. chrome 重排为单行（竖屏）：播放/时间/进度条/倍速/画质/音量/锁定/弹幕/全屏；画质 chip 上移顶栏或并入底栏单行；编码 pill 收进画质次级菜单。两个「自动」按钮改名为「画质 自动」「编码 自动」（VideoModels.kt:67,80）。
6. 320dp/360dp 宽不横向滚动不溢出；宽屏/全屏才允许堆叠两行。

### 第三步 · 输入模式与自动隐藏（P0/P1）
7. 键鼠模式隐藏中央大播放按钮，播放/暂停并入底栏最左；所有控件 2dp primary 焦点描边（bilumeFocusBorder）；Space 激活聚焦按钮而非全局播放暂停；方向键按焦点上下文分配。
8. 自动隐藏改请求源机制：菜单打开、拖动中、键盘焦点停留、读屏探索、鼠标悬停都注册请求暂停计时，退出后恢复；键鼠不沿用固定 3 秒。
9. 返回改预测返回兼容：不用常驻 BackHandler 始终拦截；返回顺序弹层→全屏→页面，允许中途取消。
10. 全屏复用同一播放器实例与弹幕会话（只改布局占比，不重挂）；无黑帧跳切。
11. Manifest 声明 supportsPictureInPicture="true"；PiP 失败给可见反馈并停留当前页。

### 第四步 · 面板与连续性（P1）
12. 倍速/弹幕/评论/清晰度/时间轴 5 个面板统一迁 BilumePaneSheet：宽屏侧面板或右栏内嵌；输入场景跳过半开；评论输入条放 footer 槽。
13. 评论页统一 6 行折叠规则；置顶/UP 改小型 tonal 标签。
14. 空态/错误态统一 BilumeStateMessage；播放器错误面板移到控制层上方避开自动隐藏控件；评论发送中按钮内 inline 进度指示。
15. 手势轴锁定：播放器内横滑不切 pager，竖滑优先滚动页面；保留关闭手势的设置项。
16. 未登录点高画质给「登录后可选 1080P 及以上」提示+登录入口；字幕按钮语义改名并可调字号/位置。
17. 弹幕设置改分组容器，去掉逐行 28dp 嵌套卡片，行高 ≥56dp；「文字描边」改「文字阴影」或实现真描边。
18. 跳过 pill bottom=112dp 改跟随底栏实测高度。
19. 视频信息排版：标题 display/headline 强调最多 2 行、meta labelMedium、统计数字 tnum、阅读区 ≤720dp 居中。

## 验收（逐条在报告里给证据）
1. ./gradlew compileDebugKotlin 全绿。
2. 每项改动给 路径:行号 与依据（audit 条目编号）。
3. 无法实证的项（如真机手势）标注「逻辑已实现，真机验证待截图泳道」。
4. 禁止 TODO/stub；禁止自绘替代标准控件；动画用 motionScheme 弹簧。