# Bilume PRD — Android 1.0

- 状态：设计稿，待确认后进入实现
- 日期：2026-12-22（2026-12-23 同步 v3 视频页交互设计目标）
- 关联：PRODUCT.md、DESIGN.md、docs/technical-design.md、docs/player-engine.md、docs/danmaku-engine.md、docs/bilibili-client-research.md
- 事实基准：版本、第三方项目与协议状态均取自 docs/bilibili-client-research.md（抓取日 2026-12-22）。社区接口文档已于 2026-01 归档，2026-01-25 后协议字段是否变化未核实；所有接口以运行期 DTO 校验和可替换适配层为准。

## 1. 目标与边界

### 1.1 目标

做一个 Android 优先、手机与平板同等重要的第三方哔哩哔哩客户端：严格使用 Kotlin + Jetpack Compose + Material 3 Expressive，性能、体积与完成度达到可日常使用的水准，并提供可复用的纯 Kotlin 核心以便将来通过 KMP/CMP 扩展 Linux 桌面。

### 1.2 非目标（1.0）

- Linux/Windows/macOS 桌面 UI；仅保留接口与模块边界。
- 直播、投稿、会员购、游戏中心、青少年模式。
- 离线视频下载、DRM 内容、投屏。
- 复刻官方 App 的视觉与信息架构。
- 端上推荐算法；直接使用 B 站推荐/热门/动态接口，客户端只做过滤、去重与排序展示。

### 1.3 优先级

- MUST：1.0 必须交付，未通过验收不能发布。
- 条件 MUST：仅当门禁触发时生效；门禁未触发时对应能力不进入 1.0（如 AUTH-09 仅在 T04 门禁未通过时启用）。
- SHOULD：1.0 目标；若阻塞发布可带明确开关切入 1.1，但必须有 issue 与用户可见说明。
- COULD：1.0 不做，设计时预留接口。

## 2. 用户与场景

| 用户 | 场景 | 成功标准 |
|---|---|---|
| 日常通勤用户 | 打开 App 刷推荐，点开视频看几分钟，期间切后台/回消息 | 无快照冷启动到首页首屏内容可见 p50 ≤1.2s、p95 ≤2.0s；有快照 p95 ≤400ms；视频续播位置准确；切回不重启播放 |
| 重度弹幕用户 | 高密度弹幕视频，调节字号、透明度、屏蔽词，横屏观看 | 弹幕不重叠、不卡顿；设置立即生效；seek 后弹幕同步 |
| 平板用户 | 横屏在桌面浏览推荐，点开视频后左舞台看视频，右面板分页看简介/评论/推荐 | 列表-详情分栏、视频页左舞台/右内容面板、键盘可操作 |
| 登录用户 | 扫码/密码/短信登录后看动态、收藏、历史、点赞、发评论/弹幕、私信 | 登录一次持久有效；操作失败可恢复；不丢草稿 |
| 低端/存储敏感用户 | 在地铁无网查看缓存的历史，清理缓存 | 离线可见本地历史；存储占用有上限；APK ≤15MB |

## 3. 平台与硬约束

- 系统：minSdk 26（Android 8.0），targetSdk 37，compileSdk 37.1（以 Compose 1.13 要求为准）。
- UI：Jetpack Compose + Material3 1.5.0，严格 MD3e：只使用 M3 的颜色、字体、形状、动效与组件；详见 DESIGN.md。
- 设备：Android 手机、平板、折叠屏；不锁定方向；适配横竖屏、分屏与自由窗口。
- 性能：见第 7 节预算；参考设备为 Pixel 8（Android 17）与 Pixel Tablet，补充一台中端 Android 机做回归。
- 产品名与包名：正式名 Bilume；包名/namespace/applicationId 为 `app.bilume`；dev 变体为 `app.bilume.dev`，benchmark 变体为 `app.bilume.benchmark`。
- 项目许可：GPL-NC（以 GPL 为基础并附加 NoClaude 条款：禁止 Anthropic、Claude、ClaudeCode 使用）；非 OSI 许可，不是标准 GPL/AGPL 合规附加条款；分发与派生产物保留版权、许可与源码获取声明；与 GPL/AGPL 代码组合的许可冲突由 SEC-06 在 T18/T21 记录并处理。
- 依赖许可：Apache-2.0、MIT、BSD、ISC 与 GPL/LGPL/AGPL 均可评估和引入，新增依赖经许可门禁（SEC-06）登记并保留原许可、版权与源码获取等义务；BiliPai、Bilby、mediamp 等 GPL 项目的代码可按需引入并保留声明，当前文档仍只作协议事实与行为参考；CC-BY-NC 文档不整段复制。
- 版权/商标：不复制归档文档文本或他人代码；协议事实以独立实现为准；项目与产物不使用 B 站商标/Logo 作为应用名或图标。
- 桌面预留：core 模块不依赖 Android；Linux UI 不在 1.0。

## 4. 功能需求

### 4.1 账号与登录

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| AUTH-01 | 网页二维码登录：生成二维码、轮询状态（未扫/已扫待确认/成功/过期）、取消与刷新 | MUST | 真机扫码成功 ≤4s 返回；过期自动刷新；离开页面停止轮询 |
| AUTH-02 | 会话持久化：Cookie 加密存储，冷启动恢复；退出清除会话与个性化数据 | MUST | 杀进程重启仍登录；退出后不显示旧账号数据 |
| AUTH-03 | 账号失效处理：账号相关接口（nav/用户信息等）返回 -101/-111 时切游客态，只在主动操作处提示登录；playurl 的 -101/-111 表示当前身份无权请求该资源/清晰度，不得全局登出，按游客或降档清晰度重试一次并提示 | MUST | 不发生循环弹窗；操作后引导登录；playurl 按游客或降档重试一次 |
| AUTH-04 | Cookie 自动刷新：后台检查 cookie 状态，必要时 refresh/confirm | SHOULD | 有效会话不因短时过期丢失；失败转未登录 |
| AUTH-05 | 游客可用：首页、热门、搜索、视频详情与播放、评论、公开动态可用；需登录操作先登录后继续 | MUST | 登录成功回到原页面；评论草稿保留 |
| AUTH-06 | TV 扫码登录协议封装（桌面端预留） | COULD | 接口单测；1.0 无入口 |
| AUTH-07 | 密码登录：手机号/邮箱 + RSA 加密密码（`/x/passport-login/web/key` 取 hash 与公钥，加密 `hash+密码` 后 Base64）+ 极验（默认走原生实现；仅当 T04 证明无法原生完成时由 AUTH-09 隔离容器提供 validate/seccode）；错误分类（账号密码错误、验证码错误、提交超时、RSA 解密失败）；成功后 Cookie 持久化（AUTH-02） | MUST | 真机密码登录成功并冷启动保持登录；每类错误有明确文案且可重试；连续失败不自动重放 |
| AUTH-08 | 短信验证码登录：国际区号列表、手机号校验、发送验证码（60s 冷却倒计时）、验证码登录（5 分钟有效）、过期/错误/限流/封禁分类提示；极验默认走原生实现（AUTH-09 仅条件回退） | MUST | 区号可选且默认 +86；倒计时与服务端报错一致；过期与错误验证码文案不同；退出页面停止倒计时 |
| AUTH-09 | 极验隔离 WebView 回退容器（条件 MUST）：仅当 T04 证明无法在不使用 WebView 完成极验与登录时启用；启用时是 1.0 唯一允许的 WebView；仅加载 geetest 官方资源或本地壳；域名白名单；窄 JS bridge 只回传 validate/seccode；页面退出即销毁并清理缓存/Cookie；系统 WebView 不可用时禁用密码/短信并提示，扫码仍可用 | 条件 MUST | 门禁：T04 未证明不可行时不得启用，1.0 不含任何 WebView、不引入 `androidx.webkit`；启用时容器只请求白名单域；bridge 无其他方法；退出后无 WebView 实例与残留数据；WebView 不可用路径有截图验证 |
| AUTH-10 | 风控二次验证与降级：登录返回 `code=0` 但 `data.status` 非 0 时走风控手机号验证（极验默认原生，AUTH-09 仅条件回退 → 风控短信 → tel/verify → exchange_cookie），失败或超时回落扫码或短信登录；同一会话不循环重试 | MUST | status 非 0 时进入一次二次验证；失败后回落到其他方式且不自动重试；无死循环 |
| AUTH-11 | 游客“我的”页：可滚动（最大宽 720dp 居中），账号卡含头像块、“登录 Bilume”、同步说明与全宽“登录 / 注册”按钮；“我的服务”2×2 入口（观看历史/我的收藏/稍后再看→登录，设置→设置页），底部说明登录会话加密保存且无分析/广告 SDK | MUST | 游客态可见账号卡与 4 个服务入口；观看历史/收藏/稍后再看点击进登录，设置可进入；小屏可滚动不截断；已登录布局不变 |

### 4.2 首页

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| HOME-01 | 首页含“推荐 / 热门”两个标签；推荐过滤非视频卡片，只渲染视频卡 | MUST | 线上样本连续 50 条无直播/广告/横幅卡片；切换标签保留各自滚动位置 |
| HOME-02 | 首屏 stale-while-revalidate：≤24h 快照先展示再刷新；无快照显示 skeleton | MUST | 无网冷启动显示快照与离线提示；有网刷新后替换 |
| HOME-03 | 分页加载，触底前 8 项预取，bvid 去重；到底显示“没有更多” | MUST | 快速连滑不重复；重复请求只发一次 |
| HOME-04 | 下拉刷新，重置到顶，不阻塞滚动 | MUST | 刷新期间可滑动；失败保留旧列表 |
| HOME-05 | “继续观看”：顶部横滑 3–10 条有进度的视频，横向卡含 16:10 封面、标题、UP 与进度条，不显示百分比 | SHOULD | 点击进入可续播；无记录时不占位 |
| HOME-06 | 视频卡与分档布局：封面一律 16:10、`shapes.medium`（12dp）圆角（播放器表面 16:9）；Grid/List 为透明无边框 `BilumeCard`（`Color.Transparent`、`shapes.large`、`contentPadding = 0`）；Compact 单列行式卡片（左封面 136dp 宽；右 `titleMediumEmphasized` 2 行标题 + `labelMedium` UP + `bodySmall` tabular 播放量），网格封面下 8dp 文本列，Medium 2 列、Expanded 3 列、Large 4 列、XL 5 列；feed 内容最大宽 1280dp 居中；卡片含时长（内缩 6dp）、2 行标题、UP、播放量、可选已看进度；骨架同结构 | MUST | 长标题/缺失封面/加载失败不破版；各宽度档列数与 16:10 比例符合规则；无盒中盒 |
| HOME-07 | 推荐原因等标签以 M3 badge/AssistChip 显示 | SHOULD | 无障碍可读；长标签截断 |
| HOME-08 | 热门列表分页 | MUST | 分页、错误重试、到底与推荐一致 |
| HOME-09 | 首页顶栏：紧凑 `TopAppBar`，左侧 tonal 头像入口进入“我的”，标题槽为 48dp 圆形搜索胶囊（文案“搜索视频、UP 主”）常驻并点击进入搜索；保留推荐/热门 `PrimaryTabRow`；不用大号 Flexible AppBar 挤压首屏 | MUST | 点击胶囊进入搜索并可返回；点击头像进入“我的”；首屏内容高度不被大标题占用；TalkBack 可读出“我的”与搜索文案 |

### 4.3 动态

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| DYN-01 | 关注动态流：视频、图片、纯文字、转发、文章/opus；未知类型显示紧凑占位 | MUST | 每种类型有 golden 截图；未知类型不崩溃 |
| DYN-02 | 动态卡：头像、名字、时间、正文展开/收起、图片网格、视频卡、转发引用、操作入口 | MUST | 长文/9 图/无图/转发嵌套可读且不抖动 |
| DYN-03 | 分页、去重、失败重试、空态、未登录提示 | MUST | 未登录显示登录引导；登录后自动刷新 |
| DYN-04 | 用户空间动态列表 | SHOULD | 从用户空间进入并可返回 |
| DYN-05 | 动态点赞/转发 | MUST | 需登录；乐观更新，失败回滚并提示；同一动态不重复提交；返回列表状态一致 |

### 4.4 视频详情与播放器

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| VID-01 | 视频详情：标题、封面、UP、统计数据、发布时间、简介、分P、相关推荐；v3 起标题/元信息/UP/操作/简介/标签/章节位于“简介”页，相关推荐为独立“推荐”页，评论为独立“评论”页 | MUST | 首屏 300ms 内出骨架/缓存；数据到达后无布局跳动；简介、评论、推荐不混排在同一页 |
| VID-02 | 分P 切换：列表选择，重新取流，进度归零 | MUST | 切换后播放正确分P；不叠加播放器实例 |
| VID-03 | DASH 播放：playurl → 生成 DASH 清单 → Media3 播放；不支持时回退 progressive | MUST | 1080P 硬解起播；日志记录实际源与编解码器 |
| VID-04 | 画质：自动/手动；切画质保持相对进度；无权限明确提示 | MUST | 切换画质位置误差 ≤1s；未登录高画质给提示不静默失败 |
| VID-05 | 解码：硬件优先，失败自动回退；错误可见可重试 | MUST | 模拟解码失败后自动回退并可继续播放 |
| VID-06 | 控制：播放/暂停、拖动预览、倍速 0.5–2.0x（面板滑块 0.05 步进 + 预设）、记住上次倍速（设置开关）、静音、全屏、锁定、常亮 | MUST | 所有控制可用键盘/TalkBack 操作；状态一致；倍速面板可滑块与预设选择，切换源失败恢复原选择并提示 |
| VID-07 | 手势：水平 seek、左右垂直亮度/音量、双击 ±10s、长按 2x | MUST | 误触率测试；设置可整体关闭；长按临时 2x 不写入记住倍速 |
| VID-08 | 字幕：读取字幕列表；默认关闭，用户开启后优先 zh-Hans/zh-CN/ai-zh，其次任一中文，再其次首条可用字幕，并记住上次语言；字号与背景可调 | MUST | 字幕时间轴与视频同步；无字幕时不占位；默认不显示字幕 |
| VID-09 | 播放错误：网络/解码/版权/地区/登录分类提示，提供重试与换线路/画质 | MUST | 错误码全部有映射；重试不无限循环 |
| VID-10 | 画中画：播放中可进入，返回恢复 | SHOULD | API 26+ 真机验证；PiP 中弹幕不渲染 |
| VID-11 | 后台音频：MediaSessionService 通知栏控制、音频焦点、耳机断开暂停 | SHOULD | 锁屏控制可用；来电暂停；通知样式符合 M3 媒体控件 |
| VID-12 | 自动连播相关推荐首项，设置可关闭；结束页显示重播与推荐 | SHOULD | 开关生效；手动切换后不误连播 |
| VID-13 | 单实例播放器，离开页面按策略释放 | MUST | 连续打开 20 个视频不泄漏 Surface/线程/内存 |
| VID-14 | 截图（含/不含弹幕）、投屏 | COULD | 1.0 不做 |
| VID-15 | CDN 优选与回退：只用 playurl 返回的签名 baseUrl/backupUrl 排序、探测与失败切换；不修改 host、不伪造或重写签名；首帧起播不被探测拖延；探测最多 2 并发、800ms 截止；蜂窝网络不主动探测；优选结果按（host, network）缓存并带 10min TTL | MUST | 弱网/单节点故障自动切换且不卡首帧；蜂窝下不发探测请求；缓存过期后重新探测；抓包确认只请求签名 URL |
| VID-16 | 空降助手与时间轴看点：SponsorBlock 兼容节点（`sha256(bvid)` 前 4 位 hex 前缀查询；默认节点留空，不内置任何第三方节点，用户可手动配置自定义节点；开关开启但节点为空时不发请求，仅用本地密度与官方 `view_points`，标记仍可用）+ 官方 player/v2 的 `view_points` 章节 + 本地弹幕密度兜底；默认只显示标记不自动跳过，按分类 opt-in；开关、节点与自定义节点可配置；离线/节点失败不影响播放；外部节点查询固定 Header 仅 `User-Agent: Bilume/<version>` 与 `Accept`，只发送路径中 bvid 的 SHA-256 前 4 位十六进制前缀，不发送 Cookie、Referer、完整 bvid、播放地址、设备或系统信息、播放记录 | MUST | 默认节点为空且开关开启时不发节点请求，标记仍由 `view_points`/本地密度提供；有标记的视频在进度条显示刻度；默认不跳转；开启某分类后仅该分类生效；节点失败/离线仍可播放；抓包确认仅固定 Header，无 Cookie/Referer/完整 bvid/播放地址/设备或系统信息 |
| VID-17 | 视频详情信息与操作条（v3 起位于“简介”页）：顶部统计行只保留播放/弹幕；UP 主行 44dp 头像 + 名字 + 粉丝数 + 48dp 关注按钮；操作条为 `BilumeCard` 内 5 项等宽（点赞/投币/收藏/转发/分享），每项 24dp 图标 + `labelMediumEmphasized` 标签 + `labelSmallEmphasized` 计数（分享无计数）、最小 48×64dp；点赞/收藏激活态与转发强调态有非颜色语义 | MUST | 统计行无重复计数；5 项在 320dp 宽不换行不截断；点赞/收藏/转发状态可由 TalkBack 读出；点击区域 ≥48dp |
| VID-18 | 视频页内容分页（v3 设计目标，Android 1.0 未实现）：简介 / 评论 / 推荐为三个互斥内容页，不再纵向堆叠；手机固定播放器，下方 48dp `SecondaryTabRow`（Secondary Tabs 语义：选中 `onSurface`、未选 `onSurfaceVariant`、3dp `primary` 指示条），内容用横向 pager，点击标签、触屏左右滑、键盘 ←/→/Home/End 切换，每次只显示一页；播放器区域内手势不触发 pager；宽屏双栏（`useTwoPaneMediaLayout`）左侧深色 watch stage 固定 16:9 播放器 + 底部传输控制条（进度、播放/暂停、时间、弹幕输入、倍速、清晰度、音量、弹幕、字幕、全屏），右侧内容面板 `clamp(360dp,34%,460dp)` 顶部同样二级标签 + 横向 pager（简介含标题/元信息/作者关注/5 项动作/简介/标签/章节与高能点；评论独立页；推荐独立页；评论与推荐不同页）；Large 带 96dp rail、XL 展开 240dp rail；当前页索引与各页滚动位置存于 ViewModel/SavedState，旋转/分屏/折叠/断点切换后保留；非当前页不参与语义树与焦点顺序；Reduce Motion 下切页为 150ms fade/snap | MUST | 390×844、1280×800、1680×1000 与 430px 窄屏原型无溢出、0 console 错误；手机一次只显示一页；播放器区域左右滑不切页；键盘 ←/→/Home/End 仅在标签焦点切页；旋转保持页签与滚动位置；TalkBack 读出标签名/序号/选中态且不可见页不可聚焦；Android 迁移后 Roborazzi 多宽度截图与 Compose UI 测试通过（当前 Android 1.0 仍为旧纵向布局，见 docs/implementation-status.md） |

### 4.5 弹幕

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| DAN-01 | 按 6 分钟分段拉取弹幕；当前段优先并预取下一段；seek 后切换并清理过期弹幕 | MUST | 任意 seek 后 1s 内弹幕与新位置匹配；不重复/不遗漏关键段 |
| DAN-02 | 渲染模式 1–6（滚动、底部、顶部、逆向）；模式 7/8/9 默认跳过并在设置说明 | MUST | 高密度样本模式 1–6 正确；7/8/9 不崩溃不卡死 |
| DAN-03 | 独立绘制层：时钟在绘制阶段读取，不触发页面重组；暂停冻结，倍速与 seek 同步 | MUST | Compose 重组计数不随帧增长；倍速 2x 弹幕位置与媒体时间一致 |
| DAN-04 | 轨道防重叠：滚动不重叠/不追尾；顶/底固定不重叠；无轨时丢弃或排队 | MUST | 引擎单测覆盖追尾边界、超宽弹幕、空轨与满轨 |
| DAN-05 | 设置：开关、透明度、字号、速度、显示区域、屏蔽类型、关键词/正则、权重过滤；即时生效并持久化 | MUST | 修改后下一帧生效；重启保留 |
| DAN-06 | 性能：300 条活跃弹幕绘制 p95 ≤2ms，稳态零逐帧分配 | MUST | Macrobenchmark/基准脚本在参考机复现 |
| DAN-07 | 发送弹幕：登录后发送文本弹幕；选模式 1/4/5、字号、颜色；字数上限与发送冷却以服务端返回为准；发送中防重复提交；失败保留草稿；成功后本地临时弹幕 1s 内出现；服务端返回弹幕 ID 时按其收敛，无 ID 时按 内容+模式+时间窗（±1s） 与服务端分段去重 | MUST | 真机发送成功并出现在弹幕层；连点只发一次；失败后草稿仍在；分段刷新不重复显示临时弹幕 |
| DAN-08 | 点按弹幕查看/复制/屏蔽发送者；举报 | COULD | 1.0 不做 |
| DAN-09 | 智能避让（人像/字幕区域）、AI 过滤 | COULD | 1.0 不做 |

### 4.6 评论

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| CMT-01 | 评论列表：置顶、热门/最新排序、UP /等级/会员标识（文本或小图标） | MUST | 两种排序结果正确；置顶恒在首项 |
| CMT-02 | 子回复：主评论显示 2 条预览与总数；点击进入回复面板分页 | MUST | 回复面板可发送/点赞；返回后主列表状态保留 |
| CMT-03 | 富文本：换行、@、链接、表情（异步小图，失败回退 [文字]）、长文折叠 | MUST | 含表情/@/链接样本正确换行且链接可点 |
| CMT-04 | 点赞（乐观更新、失败回滚）、回复、发布评论（登录、字数限制、失败保留草稿） | MUST | 弱网/失败场景状态一致；不重复发送 |
| CMT-05 | 分页、去重、失败重试、空态、到底提示 | MUST | 快速滚动只存在一份数据 |
| CMT-06 | 复制、分享、举报 | SHOULD | 举报等官方页面通过 Custom Tabs 或系统浏览器打开 |
| CMT-07 | 表情选择面板 | COULD | 1.0 不做 |

### 4.7 搜索

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| SRCH-01 | 搜索页：M3e SearchBar 自动聚焦，搜索历史（本地、可清除），IME 搜索触发 | MUST | 返回保留查询与结果；清空输入显示历史/发现 |
| SRCH-02 | 综合/视频/用户结果，分页与关键词高亮 | MUST | HTML 标签被清理且无注入；空结果有说明 |
| SRCH-03 | 搜索建议 | SHOULD | 输入防抖 ≤300ms；失败静默 |
| SRCH-04 | 错误/离线/加载状态完整 | MUST | 重试后恢复；不丢已输入关键词 |

### 4.8 用户空间

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| USR-01 | 用户资料、统计、投稿列表（分页） | MUST | 从视频/评论可进入；返回栈正确 |
| USR-02 | 关注/取关（登录、乐观更新、失败回滚）、用户动态 | SHOULD | 状态与列表同步 |
| USR-03 | 空间搜索/合集 | COULD | 1.0 不做 |

### 4.9 历史、收藏与稍后再看

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| LIB-01 | 历史列表（游标分页、日期分组、进度、单条删除、续播） | MUST | 播放后记录出现；续播位置与上报一致 |
| LIB-02 | 收藏夹列表与内容分页、取消收藏、新建/删除收藏夹 | MUST | 与详情页收藏状态同步；失败回滚 |
| LIB-03 | 稍后再看：列表、添加/移除 | MUST | 与详情页状态同步 |
| LIB-04 | 观看进度心跳：播放中周期上报，暂停/退出补报；失败有限重试 | MUST | 后台/断网不崩溃；不阻塞播放；退出后服务端进度更新 |
| LIB-05 | 最近历史本地缓存（离线可看标题/进度） | SHOULD | 飞行模式显示缓存并标注离线 |
| LIB-06 | 详情/历史/收藏共享单一数据源，操作后各页面一致 | MUST | 收藏后返回历史/收藏页已更新 |

### 4.10 设置

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| SET-01 | 外观：跟随系统/浅/深；动态取色开关；对比度三档；即时生效 | MUST | 修改后无需重启；重启保留；三档对比度均生效 |
| SET-02 | 播放：默认画质、编码偏好（自动/AVC/HEVC/AV1）、自动播放、自动连播、PiP 自动进入、手势开关、记住倍速（默认关闭；开启后新视频应用最近一次倍速，临时 2x 不保存）；各项带单行说明文案（记住倍速为“离开播放页后保留最近一次倍速”） | MUST | 每项有真实效果；不支持项隐藏或说明；记住倍速开启后跨视频生效、关闭后不应用 |
| SET-03 | 弹幕设置页（与 DAN-05 同一数据源） | MUST | 两处修改互相同步 |
| SET-04 | 存储：图片/视频缓存上限与清除、本地数据清除、占用展示 | MUST | 清除后占用下降；上限生效 |
| SET-05 | 关于：版本、许可证（GPL-NC 与第三方许可）、隐私说明、更新入口 | MUST | 许可列表完整（含 GPL-NC 声明与 GPL/AGPL 依赖声明）；无分析 SDK 说明与实现一致 |
| SET-06 | 退出登录并清除会话与个性化数据 | MUST | 退出后回到游客态 |
| SET-07 | 英文界面、设置导入导出 | COULD | 1.0 不做 |
| SET-08 | 空降助手与 CDN：空降标记开关（默认开）、自动跳过分类开关（默认全关）、节点/自定义节点（默认节点留空，不内置任何第三方节点，用户可手动配置自定义节点；开关开启但节点为空时不发请求）、清除标记缓存；CDN 优选总开关（蜂窝永不主动探测为硬规则，不提供开关） | MUST | 默认节点为空且开关开启时无节点请求，标记仍可用；每项有真实效果并持久化；清除缓存后重新拉取；开关与播放器行为一致；蜂窝始终无探测请求 |

### 4.11 平板、大屏与输入

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| TAB-01 | 按 BilumeWidthClass 五档统一自适应（左闭右开）：Compact <600dp、Medium 600–839dp、Expanded 840–1199dp、Large 1200–1599dp、XL ≥1600dp；页面水平边距 Compact 16dp、其余 24dp；导航 5 个目的地（首页、番剧、动态、消息、我的）按档位切换（Compact ShortNavigationBar；Medium 单窗格折叠 NavigationRail、双窗格短高窗口底部 NavigationBar；Expanded/Large/XL 展开 NavigationRail 带标签，XL 优先）；未读只在“消息”导航项与会话列表以 M3 Badge 显示，其余导航项与页面无红点/角标；NavDisplay/NavBackStack 在 scaffold 外创建，断点切换不重建；手机/平板/折叠屏/分屏不出现拉伸布局 | MUST | 4 类设备 golden 截图；无内容截断；断点切换不重建返回栈 |
| TAB-02 | 视频详情双栏条件 useTwoPaneMediaLayout = Expanded+（≥840dp）或（Medium 且窗口高度 <480dp）；宽屏双栏为左深色 watch stage（固定 16:9 播放器 + 底部传输控制条）+ 右内容面板（`clamp(360dp,34%,460dp)`，顶部 Secondary Tabs + 横向 pager，每次只显示简介/评论/推荐中的一页）；Compact 与 Medium 竖屏（高度 ≥480dp）单列为固定播放器 + 48dp 二级标签 + 横向 pager；Large 带 96dp rail、XL 展开 240dp rail（v3 原型目标，Android 1.0 当前为展开 `WideNavigationRail`，待迁移）；返回符合预测返回 | MUST | 平板横屏左舞台播放器固定、右面板一次只显示一个内容页且可独立滚动；手机一次只显示一页；Medium 竖屏不强行双栏；返回只退当前层级；原型 1280×800 与 1680×1000 验证通过 |
| TAB-03 | 键盘/鼠标/触控板：焦点可见（2dp primary 焦点描边）；Space/K 播放暂停、A/Left −5s、D/Right +5s、J −10s、L +10s、F 全屏、R 重播、0–9 跳到 0%–90%；方向键 seek/音量、Esc 返回；repeat 事件不触发切换类操作 | MUST | 无触屏设备可完成播放核心任务；焦点顺序可预测 |
| TAB-04 | 配置变化（旋转/分屏/折叠）不丢进度、弹幕状态、输入与滚动位置 | MUST | 旋转/折叠测试录像验证 |
| TAB-05 | 大屏首页提高列数；全屏播放仅用户触发或延续已全屏状态 | SHOULD | 不强行全屏 |

### 4.12 番剧（PGC）

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| PGC-01 | 番剧页与入口：5 项导航中的“番剧”入口（按宽度档显示为底栏或 Rail）；时间表、追番/我的番剧可达；加载/空/错/离线/未登录状态矩阵完整 | MUST | 底栏/Rail 进入番剧页；各状态有对应界面；断网不崩溃 |
| PGC-02 | 番剧详情与选集：`season_id`/`ep_id` 解析；简介、评分、剧集分组（正片/PV/OP&ED，分组接口需登录时游客降级为 season 主剧集列表）、ep 徽标（会员/限免等，用 tonal/文本）、切换剧集 | MUST | 正片与分组切换正确；游客在分组不可用时仍可看到 season 主剧集列表；徽标不依赖自定义色；长简介折叠 |
| PGC-03 | PGC 播放与权限：`pgc/player/web/v2/playurl` 取流；登录/VIP/试看/地区限制/付费/DRM 分类提示，不静默失败；支持选集续播 | MUST | 未登录/VIP 集/地区限制/试看/DRM 都有明确提示；续播位置准确 |
| PGC-04 | 追番/收藏/观看历史：乐观更新、失败回滚、与历史/收藏共享单一数据源 | MUST | 追番后列表与详情一致；失败回滚；观看后历史出现 |

### 4.13 私信

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| MSG-01 | 会话列表：头像、昵称、最近消息、时间、未读 Badge；分页与下拉刷新；未登录显示登录引导 | MUST | 列表按最近活跃排序；未读与 Badge 一致；空态可行动 |
| MSG-02 | 会话详情：消息气泡与时间分组、发送文本（登录）、下拉加载更早消息、草稿保留、失败重试 | MUST | 发送成功后本地出现并可确认；失败保留草稿；分页无重复 |
| MSG-03 | 未读与刷新：未读只在“消息”导航项与会话列表用 M3 Badge 显示；前台进入页面/回到前台刷新未读；退出登录或清空会话后清除 Badge；不做后台推送，不违反 PERF-09 | MUST | 未读变化与接口一致；无后台唤醒；退出后 Badge 清除 |
| MSG-04 | 状态与降级：未登录、错误、限流、空态、未知消息类型占位；限流提示冷却 | MUST | 未知类型显示紧凑占位不崩溃；限流有倒计时；错误可重试 |

### 4.14 桌面预留（1.0 不交付）

| ID | 需求 | 优先级 | 验收 |
|---|---|---|---|
| LINUX-01 | core:model/network/data/danmaku/player 接口无 Android 依赖；UI 仅用 M3 1.5 与 CMP 1.13 共有 API；可替换 SessionStore、HttpClient、PlayerSurface、ImageLoader | COULD | 纯模块单测在 JVM 运行；依赖检查规则通过 |

## 5. 关键流程

### 5.1 冷启动到首页

```mermaid
flowchart LR
  A[启动/首帧] --> B{本地会话?}
  B -->|有| C[异步恢复会话]
  B -->|无| D[游客态]
  C --> E[读 Feed 快照]
  D --> E
  E -->|有快照| F[立即渲染内容] --> G[后台刷新 Nav + Feed]
  E -->|无快照| H[Skeleton] --> G
  G -->|成功| I[替换状态/分页可用]
  G -->|失败| J[保留旧数据 + 重试提示]
```

### 5.2 扫码登录

```mermaid
sequenceDiagram
  actor U as 用户
  participant App
  participant B as B 站接口
  U->>App: 点击登录
  App->>B: 生成登录二维码
  B-->>App: url + qrcode_key
  loop 每 1.5s，直到终态或取消
    App->>B: 轮询扫码状态
    B-->>App: 86101/86090/0/86038
  end
  App->>B: 校验 nav 并获取用户信息
  App->>App: 保存加密会话
  App-->>U: 返回原页面并恢复操作
```

### 5.3 播放器状态

```mermaid
stateDiagram-v2
  [*] --> Idle
  Idle --> Preparing: load(media, position)
  Preparing --> Ready: prepared
  Ready --> Playing: play()
  Playing --> Paused: pause()
  Paused --> Playing: play()
  Playing --> Buffering: buffer empty
  Buffering --> Playing: buffered
  Playing --> Ended: ended
  Ready --> Ended: end
  Preparing --> Error: media error
  Playing --> Error: media error
  Buffering --> Error: timeout
  Error --> Preparing: retry()
  Idle --> Released: release()
  Ready --> Idle: release()
  Playing --> Idle: release()
  Paused --> Idle: release()
  Ended --> Idle: release()
```

图中 Paused 是 UI 派生态，对应 PlayerState.Ready(playWhenReady=false)；播放器内核状态不单独定义 Paused。

### 5.4 视频页数据并行

```mermaid
sequenceDiagram
  participant V as VideoViewModel
  participant D as 详情接口
  participant P as 播放接口
  participant M as 播放器内核
  participant C as 评论接口
  participant N as 弹幕接口
  V->>D: view(bvid)
  V->>P: playurl(bvid, cid, qn)
  V->>C: reply/main(oid, 排序)
  V->>N: dm seg(seg_index)
  par 并行
    D-->>V: 标题/UP/分P/简介
    P-->>V: DASH 轨
    C-->>V: 首屏评论
    N-->>V: 首段弹幕
  end
  V->>M: 构建清单并 prepare（用户点播放或自动播放）
  M-->>V: Ready/Playing
  V-->>V: 合并 UI 状态（每块数据独立错误域）
```

分页状态：`selectedContentTab`（简介 / 评论 / 推荐）存于 `VideoViewModel`/`SavedStateHandle`，每页滚动位置随页面保存；断点切换复用同一选中索引，不重建播放器。评论首屏仍与详情并行预取，切换标签不重复请求；各页数据与错误域独立，隐藏页不进入语义树与焦点顺序（v3 设计目标，VID-18；Android 迁移见 T27）。

### 5.5 密码与短信登录

登录入口为扫码（默认、最稳）/ 密码 / 短信三选。密码与短信默认走原生极验/登录实现；仅当 T04 证明无法在不使用 WebView 完成极验与登录时，才启用 AUTH-09 隔离 GeetestHost 条件回退。

```mermaid
sequenceDiagram
  actor U as 用户
  participant App
  participant G as 极验（默认原生；条件回退 GeetestHost）
  participant B as B 站接口
  U->>App: 选择密码或短信登录
  App->>B: 取登录参数/公钥与 salt
  alt AUTH-09 条件回退启用且系统 WebView 不可用
    App-->>U: 禁用密码/短信并提示，保留扫码
  else 原生极验（默认）或回退容器可用
    App->>G: 完成极验（默认原生；回退时加载 geetest 官方资源）
    G-->>App: validate + seccode
    alt 密码
      App->>B: RSA(hash+密码) 登录
    else 短信
      App->>B: 发送验证码（冷却/倒计时）
      U->>App: 输入验证码
      App->>B: 验证码登录
    end
    B-->>App: code + data.status
    alt status 非 0
      App->>B: 风控极验 → 风控短信 → tel/verify → exchange_cookie
      B-->>App: 成功或失败
      Note over App: 失败回落扫码或短信，不循环重试
    end
    App->>App: 校验 nav 并持久化加密 Cookie
    App->>G: 如启用回退容器则销毁并清理
    App-->>U: 返回原页面并恢复操作
  end
```

## 6. 页面状态矩阵

| 页面 | Loading | Empty | Error | Offline | 需要登录 |
|---|---|---|---|---|---|
| 首页推荐 | 骨架卡 6–8 个 | 刷新后为空说明并给重试 | 保留旧数据 + inline banner + 重试 | 显示快照 + 离线条 | 可游客浏览 |
| 动态 | 列表骨架 | 无关注/无动态，引导去搜索或关注 | 保留旧数据 + 重试 | 有缓存显示缓存 | 整页登录引导 |
| 视频详情 | 播放器占位 + 当前页骨架（简介：标题/UP；评论：评论骨架；推荐：推荐骨架），每次只显示一页 | 稿件不可见/已删除说明；评论空态“还没有评论”；推荐空态说明 | 分区错误：简介、评论、推荐、播放各自独立，当前页内可重试 | 有缓存显示缓存与离线标识 | 游客可看可播；高画质/操作需登录 |
| 播放器 | 缓冲指示 + 起播 spinner | — | 错误面板 + 重试 + 换线路 | 网络错误提示 + 重试 | 高画质/1080P+ 提示登录 |
| 弹幕 | 首段加载中 | 无弹幕，不占位 | 静默失败 + 弹幕设置内重试 | 已缓存段可显示，否则空 | 可看；发送需登录 |
| 评论 | 评论骨架 | “还没有评论” + 写评论按钮 | 首屏错误 + 重试；分页失败 footer 重试 | 缓存 + 离线说明 | 浏览公开；发/赞需登录 |
| 搜索 | 结果骨架 | 无结果 + 修改关键词建议 | 重试 | 错误提示 | 游客可用 |
| 我的（游客） | — | 账号卡 + “我的服务” 2×2（观看历史/我的收藏/稍后再看→登录，设置→设置页），可滚动 | — | — | 账号卡与全宽“登录 / 注册”引导登录 |
| 历史/收藏/稍后再看 | 列表骨架 | 空态 + 去首页 | 重试 | 历史显示本地缓存 | 整页登录引导 |
| 登录 | 二维码生成中，或极验加载中 | — | 生成失败重试；极验取消可重来 | 断网提示；仅 AUTH-09 回退启用且 WebView 不可用时禁用密码/短信并提示 | — |
| 番剧页 | 列表骨架 | 无追番/无内容，引导去搜索 | 保留旧数据 + 重试 | 显示缓存 + 离线条 | 游客可浏览；追番需登录 |
| 番剧详情 | 详情与选集骨架 | 剧集为空说明 | 独立错误域 + 重试 | 缓存 + 离线标识 | 可浏览（游客无分组权限时显示 season 主剧集）；播放受登录/VIP/地区限制 |
| 私信列表 | 会话骨架 | “还没有私信” | 保留旧数据 + 重试 | 缓存 + 离线说明 | 整页登录引导 |
| 私信会话 | 消息骨架 | 无消息，显示输入区 | 分页失败 footer 重试；发送失败保留草稿 | 本地草稿 + 离线提示 | 登录后可用；会话内不重复登录引导 |

## 7. 非功能需求与验收

实现与验证现状见 [docs/implementation-status.md](implementation-status.md)。

### 7.1 性能（参考机 + release 构建；Macrobenchmark 复现）

| ID | 指标 | 目标 | 验收方法 |
|---|---|---|---|
| PERF-01 | 冷启动首帧 | p50 ≤500ms，p95 ≤800ms | Macrobenchmark StartupTimingMetric，3 次取中位 |
| PERF-02 | 首页首屏内容（无快照冷启动到首页首屏可见） | 有快照 p95 ≤400ms；无快照 p50 ≤1.2s、p95 ≤2.0s | Macrobenchmark 自定义 trace + 截图 |
| PERF-03 | Feed 滚动卡顿 | janky frames ≤1%，无 >32ms 帧；120Hz 设备走高刷 | FrameTimingMetric 10 次滑动 |
| PERF-04 | 视频起播 | playurl 就绪后 p95 ≤800ms；预取命中 ≤500ms；CDN 探测不推迟起播，探测最多 2 并发、800ms 截止 | Perfetto trace + 播放器事件时间戳 |
| PERF-05 | 弹幕绘制 | 300 活跃条 p95 ≤2ms；稳态 0 次/帧堆分配 | 真机基准 + Allocation Count |
| PERF-06 | 内存 | 稳定 PSS：启动 ≤150MB；浏览 ≤300MB；1080P 播放 ≤400MB；弹幕增量 ≤20MB | Macrobenchmark MemoryUsageMetric / Perfetto |
| PERF-07 | 安装包 | arm64 release APK ≤15MB（目标 ≤12MB）；AAB 下载 ≤12MB；无自编译原生库 | CI 产物大小门禁 |
| PERF-08 | 存储 | 图片缓存 ≤128MB；视频缓存 ≤256MB；Room ≤30MB；LRU | 设置页占用 + 单测 |
| PERF-09 | 后台安静 | 无播放/下载时 5 分钟无主动唤醒与请求 | 电池历史 / Perfetto |
| PERF-10 | 网络 | 首屏请求 ≤2 个关键请求；同请求并发去重；失败最多重试 2 次 | 单测 + 抓包 |

验证现状（2026-12-22）：Baseline Profile 与 Startup Profile 已在 AVD CampusRun_API36（API 36、x86_64）生成并随 release 打包；macrobenchmark 未运行，启动、滚动、起播与弹幕收益未测量。release unsigned APK 3,973,676 bytes（3.79 MB，15 MB 预算内）；dev APK 24,786,313 bytes；单测 92 suites / 780 次执行通过；内存与帧耗时未在真机测量。

### 7.2 可靠性

- REL-01 断网、超时、HTTP 5xx、字段缺失、未知 item 类型均不崩溃并显示可恢复状态。
- REL-02 播放器错误有分类与重试；连续切换 20 个视频/画质/分P 无泄漏。
- REL-03 进程回收与配置变化后恢复导航、搜索词、评论草稿与播放位置。
- REL-04 Room 迁移测试覆盖 N→N+1；缓存损坏可自愈（删除重建）。
- REL-05 所有加载有超时（网络 15s、弹幕 10s、图片由 Coil 处理）；取消不泄漏协程。

### 7.3 安全与隐私

- SEC-01 SESSDATA、bili_jct、refresh_token 用 Android Keystore AES-GCM 加密后存储；不写日志、不进备份（allowBackup=false 或备份规则排除）。
- SEC-02 仅 HTTPS；Cookie 只发往 *.bilibili.com；CDN 媒体请求只带 UA/Referer；不携带 Cookie。
- SEC-03 权限最小：INTERNET、ACCESS_NETWORK_STATE；通知/前台媒体权限只在启用后台播放时声明与请求；不请求存储、位置、通讯录、相机、麦克风。
- SEC-04 标题、评论、搜索词按纯文本渲染；外链只放行 http/https 白名单域；禁止 javascript/file 协议；举报、用户协议等官方页面用 Custom Tabs 或系统浏览器打开，不把 Cookie 交给外部页面。1.0 默认不含 WebView；仅当 T04 门禁未通过、启用 AUTH-09 条件回退时，`feature:login` 的隔离 GeetestHost 是唯一内置 WebView：仅加载 geetest 官方资源或本地壳，域名白名单，窄 JS bridge 只回传 validate/seccode，不注入其他脚本，退出即销毁并清理缓存与 Cookie；系统 WebView 不可用时禁用密码/短信并保留扫码。
- SEC-05 无第三方分析、广告、归因 SDK；release 关闭调试日志。
- SEC-06 许可与依赖门禁：CI 对依赖许可扫描登记；未知许可失败；Apache-2.0/MIT/BSD/ISC 与 GPL/LGPL/AGPL 均登记；GPL/AGPL 依赖保留声明并输出清单，不自动失败；GPL-NC 与 GPL/AGPL 组合的许可冲突由 SEC-06 在 T18/T21 记录并处理；产物保留 GPL-NC 与第三方声明。

### 7.4 无障碍

- A11Y-01 对比度符合 WCAG 2.2 AA（文字 4.5:1，大文字/UI 3:1）；触控目标 ≥48dp。
- A11Y-02 TalkBack 覆盖全部核心任务；图标按钮有描述；动态错误有 liveRegion。
- A11Y-03 200% 字体缩放不截断关键信息；按钮/列表项高度自适应。
- A11Y-04 系统 Reduce Motion 下无位移/缩放/shared element，仅 150ms 淡入；播放器控制层 `AnimatedVisibility` 在 Reduce Motion 下改为 150ms fade。
- A11Y-05 键盘与 D-pad 可完成播放、切换 tab、搜索、评论阅读；视频页焦点在标签上时 ←/→/Home/End 切页，播放器焦点下 ←/→ 仍是 seek；隐藏页不参与焦点与语义；焦点环为 2dp `primary` 描边，不改变布局。
- A11Y-06 字幕独立于弹幕，可关闭弹幕只看字幕；控件可放大。

当前实现（2026-12-22）：`bilumeFocusBorder` 已接入 `BilumeCard`、`BilumeButton`、`BilumeIconButton`；`bilumeInitialFocus` 只在键盘输入模式请求焦点，工具已提供但未接入全局外壳；播放器快捷键已由纯 Kotlin `PlaybackKeyPolicy` 实现并带单测，真机硬件键盘手感未验证；视频操作条已合并 `contentDescription`/`stateDescription`，播放器控制层在 Reduce Motion 下使用 150ms fade；TalkBack 全量朗读未验收。

### 7.5 本地化与观测

- I18N-01 文案全部走资源；默认 zh-CN；日期/数字本地化；预留英文。
- OBS-01 dev 构建有结构化日志与性能浮层（FPS、帧耗时、播放器状态）；release 只保留错误日志且不含 PII。
- OBS-02 设置-关于展示版本、构建号、许可证（GPL-NC 与第三方许可）与隐私说明。

### 7.6 兼容性

- API 26–37；arm64-v8a 与 armeabi-v7a 发布，x86_64 仅调试模拟器。
- Android 16/17 大屏规则：≥600dp 不依赖 orientation/resizability/aspect ratio；target 37；分屏/自由窗口可用。
- 120Hz 设备支持高刷；折叠屏开合与 posture 切换不崩溃。

## 8. 数据与接口契约（摘要）

详细 DTO、签名与错误映射见 docs/technical-design.md；协议事实来自 docs/bilibili-client-research.md。

| 域 | 主要接口 | 说明 |
|---|---|---|
| 登录 | passport-login web qrcode generate/poll；web/key；web/login（密码）；web/generic/country/list；web/sms/send；web/login/sms；safecenter/captcha/pre、common/sms/send、login/tel/verify、exchange_cookie；nav；cookie/info/refresh/confirm | 扫码默认；密码 RSA 加密 + 极验（默认原生，AUTH-09 仅条件回退）；短信验证码；status 非 0 走风控二次验证；[待核实] 2026 年密码/短信实际可用性与额外指纹要求 |
| 首页 | x/web-interface/wbi/index/top/feed/rcmd；x/web-interface/popular | WBI 签名；过滤非视频；快照 |
| 视频 | x/web-interface/view；x/player/wbi/playurl；x/player/wbi/v2（含 view_points） | fnval=4048；DASH tracks；字幕；`baseUrl`/`backupUrl` 仅用于排序/探测/失败切换，不改 host、不伪造签名 |
| 播放进度 | x/click-interface/web/heartbeat；x/v2/history/report | 周期上报，退出补报 |
| 弹幕 | x/v2/dm/web/seg.so（必要时 wbi 变体）；发送接口待 T26 真机抓包冻结 | 6 分钟分段；protobuf；纯 Kotlin 解码；发送参数与风控未核实 |
| 评论 | x/v2/reply/wbi/main；reply/reply | 游标分页；子回复 |
| 搜索 | x/web-interface/wbi/search/type | 综合/视频/用户；去 HTML |
| 动态 | x/polymer/web-dynamic/v1/feed/all；space dynamic | 多类型 item 映射 |
| 用户 | x/space/wbi/acc/info；arc/search；relation | WBI；关注状态 |
| 收藏/历史/稍后再看 | fav resource list；history cursor；watch later | 登录态；单一数据源 |
| 番剧（PGC） | pgc/view/web/season；pgc/web/season/section；pgc/player/web/v2/playurl | season_id/ep_id；剧集分组与徽标（游客无分组权限时降级主剧集）；playurl 读 video_info；DTO/字段由 T26 抓包冻结；[待核实] 是否所有分区免 WBI |
| 私信 | api.vc 路径待 T26 真机抓包冻结（会话列表/历史/发送/未读） | 只做前台刷新，不后台轮询 |
| 时间轴/空降 | view_points（player/v2）；SponsorBlock 兼容节点 `GET /api/skipSegments/{sha256(bvid) 前 4 位 hex}`（默认节点留空，仅用户手动配置自定义节点后请求） | 章节与高能点合并；默认节点为空不发请求，仅用 view_points 与本地密度；只发 bvid 哈希前缀；Header 仅固定 UA 与 Accept，不带 Cookie/Referer/播放地址/设备或系统信息 |
| 签名/风控 | WBI（nav 取 key，MIXIN_KEY_ENC_TAB）；bili_ticket；buvid3/4；v_voucher | key 缓存、-352/-412 退避与提示 |

## 9. 依赖、风险与缓解

| 风险 | 影响 | 缓解 |
|---|---|---|
| 社区接口文档已归档，字段/风控可能变化（2026-01-25 后未核实） | 某功能失效 | 协议适配层单点；DTO 未知字段忽略；录制的响应 fixture 单测；按 endpoint 降级；发布前真机冒烟 |
| WBI 表/appkey/bili_ticket 可能调整 | 接口签名失败 | 表内置但可远端/本地覆盖；-403 时刷新 nav 与 key 重试一次；错误上报（手动反馈） |
| 风控 -352/-412、验证码 | 登录/评论/弹幕失败 | bili_ticket、buvid、节流；不自动重放攻击性请求；引导用户完成验证 |
| 高画质/版权/地区限制 | 播放失败或降级 | 错误分类；明确说明；不静默降级；提供切线路/画质 |
| Media3 DASH 清单/流兼容 | 起播失败或 seek 异常 | 生成含 SegmentBase 的 MPD；缺失时回退 MergingMediaSource；1.11.1 固定；真机矩阵 |
| Material3 1.5 实验 API 变更 | 编译/行为变化 | 版本锁定；实验 API 只封装在 core:designsystem；升级前跑截图与宏基准 |
| 依赖膨胀导致 APK/内存超标 | 违背“小”的目标 | 每引入依赖走评审；CI 体积门禁；R8 full；移除未用资源；备选 OkHttp-only |
| 大屏设备碎片化 | 平板体验差 | 从第一版使用 BilumeWidthClass 五档断点与规范布局；平板/折叠屏真机回归 |
| 弹幕高密度设备差异 | 掉帧 | 引擎无分配；按设备能力限制活跃数量/自动降密度；性能基准门禁 |
| 合规与商标 | 下架/侵权 | 独立实现协议；不复制归档文本/代码；不使用 B 站 Logo/商标；GPL-NC 与第三方许可审查（含与 GPL/AGPL 组合冲突记录）；README 声明非官方 |
| 密码/短信登录与 2026 极验风控未实测 | 登录失败或被阻 | M1 前真机冒烟；T04 优先验证并实现无 WebView 原生极验/登录；错误分类与降级；保留扫码默认入口；可关闭密码/短信入口 |
| 原生极验可行性（T04 门禁）与条件回退 WebView | T04 证明原生方案不可行时，回退依赖系统 WebView | T04 优先验证并实现无 WebView 原生方案，不可行才启用 AUTH-09 回退；回退启用时 WebView 不可用则禁用并提示；扫码始终可用 |
| PGC 高画质/VIP/试看/DRM 与番剧首页时间表待验证 | 番剧页数据缺口 | 由 T26 在冻结前真机验证 season/section 与 v2 playurl；权限错误分类；时间表未核实前以追番入口为主 |
| 私信端点待抓包 | 私信不可用 | T26 真机抓包冻结 DTO；适配层单点；可关开关 |
| 弹幕发送接口/风控待抓包 | 发送失败 | T26 真机抓包冻结参数；错误分类；失败保草稿；可关开关 |
| 第三方空降节点可用性与隐私 | 默认节点留空，仅用户手动配置后请求；标记缺失或隐私风险 | 不内置任何第三方节点；用户可配置自定义节点；只发 bvid 哈希前缀，Header 仅固定 UA 与 Accept，不带 Cookie/Referer/播放地址/设备或系统信息；节点为空或失败不影响播放；本地弹幕密度与官方 view_points 兜底 |
| 桌面媒体栈（mediamp/MPV 等 GPL）许可与性能待复核 | 桌面阶段选型与许可组合 | 1.0 不含桌面；立项时按性能与 SEC-06 许可复核 mediamp/MPV 等 GPL 栈；GPL-NC 与 GPL/AGPL 组合冲突在 T18/T21 记录处理 |
| v3 视频页交互与 Android 1.0 实现差距 | 设计已完成并原型验证，Android 仍为旧纵向布局，VID-18/TAB-02 视频部分验收不通过 | T27 迁移（docs/technical-design.md §10）：先手机 tabs/pager，再宽屏左舞台/右面板；以 docs/design-preview.html 与 4 张截图为验收基准；迁移前发布验收不放行 VID-18 |

## 10. 里程碑（交付物 → 验收 → 解锁）

| 里程碑 | 交付物 | 验收 | 解锁 |
|---|---|---|---|
| M1 骨架 | 构建约定插件；主题与自适应壳；登录（扫码 + 密码 + 短信 + 极验原生优先；AUTH-09 仅条件回退）；首页推荐/热门；视频详情 + Media3 DASH 播放；评论只读 | 真机完成“扫码/密码/短信任一登录 → 滚 feed → 进视频 → 播放 1080P → 读评论 → 返回”；首屏/起播预算达 PERF-01/02/04 初值 | 播放器细节、弹幕、写操作 |
| M2 播放与弹幕 | 自研弹幕引擎（模式 1–6）；弹幕设置；手势/字幕/画质切换/PiP；发送弹幕（DAN-07）；CDN 优选与回退（VID-15）；空降助手与时间轴看点（VID-16）；播放内开关与自动跳过 opt-in | PERF-05 达标；DAN-01..07、VID-15/16 行为验收；播放器状态机测试通过；完整 SET-08 设置页随 M3 验收 | 完整体验 |
| M3 完整核心 | 动态（含 DYN-05 点赞/转发）、搜索、用户空间、历史/收藏/稍后再看、点赞/投币/收藏/关注、评论发送、番剧（PGC-01..04）、私信（MSG-01..04）、设置（含 SET-08 完整设置页） | 第 4 节除 COULD 外的功能验收；离线/错误矩阵覆盖 | 平板/大屏打磨 |
| M4 大屏与设计验收 | list-detail、video 双栏、视频页 v3 分页（简介/评论/推荐）+ 左舞台/右面板迁移（VID-18/T27）、键盘快捷键、Roborazzi 截图、无障碍；番剧/私信/空降标记截图纳入验收 | TAB-01..04、A11Y-01..06、VID-18 验收；设计反模式审计通过；v3 原型验证不等于 Android 验收（当前 Android 仍为旧纵向布局） | 性能收尾 |
| M5 性能与发布 | Baseline/Startup Profile；稳定性配置；图像/内存/APK 门禁；宏基准矩阵；许可与依赖门禁（SEC-06） | 第 7 节全部 MUST 达标；无 P0/P1 缺陷 | 发布 |
| M6 后续 | Linux CMP、下载、高级弹幕、直播 | 另行立 PRD | — |

## 11. 发布与回滚

- 构建变体：`dev`（可调试、applicationId 为 `app.bilume.dev`、可连测试环境与调试面板，不发布）、`release`（applicationId 为 `app.bilume`，R8、资源压缩、基线配置）、`benchmark`（基于 release、applicationId 为 `app.bilume.benchmark`、profileable、非 debuggable、使用调试签名，不发布）；发布走 GitHub Release / 可选 F-Droid。
- 灰度：内部 dogfood → 小范围测试 → 公开；风险功能（密码/短信登录、极验条件回退容器（仅启用时）、弹幕发送、空降助手、CDN 优选、私信、PGC、PiP、后台音频）由本地功能开关控制，可单独关闭。
- 回滚：保留上一版 APK；若新版本出现启动崩溃或播放回归，回退发布并关闭相关开关；Room 迁移只前进，发布前备份并验证回滚路径（导出/恢复会话与本地数据的说明）。
- 发布门禁：第 7 节 MUST 全绿；Roborazzi 快照无未审核变化；宏基准无回退 >10%；许可证/隐私说明更新。
