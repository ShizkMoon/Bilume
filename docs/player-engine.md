# Bilume 播放器设计（Android：Media3）

关联：docs/technical-design.md、docs/danmaku-engine.md、docs/PRD.md、docs/bilibili-client-research.md、docs/research-2026-12-22/jump-cdn.md、docs/research-2026-12-22/bilipai.md、docs/research-2026-12-22/login-pgc.md

## 1. 目标

- Android 手机/平板上稳定播放 B 站 DASH 流：硬解优先、起播快、seek 准确、画质切换不丢进度。
- 与纯 MD3e 控制层集成：Compose 自绘控件、手势、字幕、PiP、后台音频（SHOULD）。
- 不增加原生库负担：Android 用 Media3 1.11.1；桌面不在 1.0，GPL 不再预禁，桌面立项时按性能与 SEC-06 许可复核 mediamp/MPV 等 GPL 栈（见 §14）。
- CDN 优选仅使用 playurl 返回的签名 `baseUrl`/`backupUrl` 排序、探测与失败切换；不改 host、不伪造签名。
- 时间轴标记/空降助手作为独立层与播放器共用时间轴：默认只显示标记，自动跳过按分类 opt-in。
- 接口边界清晰：`core:player` 纯 Kotlin；`core:player-media3` 是唯一接触 Media3 的模块。

## 2. 组件与依赖

```mermaid
flowchart LR
  VM[VideoViewModel] --> C[PlaybackController]
  C --> P[Playback 注入接口<br/>PlaybackMediaResolver / PlaybackHistoryStore / PlaybackQueueSource]
  R[PlaybackRepository / LibraryRepository / VideoRepository<br/>core:data 实现] -. 实现 .-> P
  R --> NET[BiliApi playurl/player-v2]
  C --> M[MPD Builder + PlayableMedia]
  C --> E[PlayerEngine 接口]
  E -. 实现 .-> M3[Media3PlayerEngine]
  M3 --> EXO[ExoPlayer + DashMediaSource]
  EXO --> DS[CacheDataSource / OkHttp CDN]
  UI[VideoScreen / Controls / Danmaku / Subtitles] --> C
  UI --> S[BilumePlayerSurface]
```

| 组件 | 模块 | 职责 |
|---|---|---|
| PlaybackController | core:player | 上层状态机：质量、分P、字幕、重试、错误映射、进度上报触发；只依赖 core:player 注入接口，不依赖 core:data/Media3 |
| PlaybackMediaResolver / PlaybackHistoryStore / PlaybackQueueSource | core:player（注入接口，core:data 实现） | PlaybackController 对播放源、进度存储、连播队列的依赖；实现分别为 PlaybackRepository、LibraryRepository、VideoRepository |
| PlayableMedia / DashManifestBuilder | core:player | 把 PlayInfo 转成 MPD XML（纯 Kotlin）或 progressive 回退 |
| PlayerClock | core:player | 弹幕/字幕时钟接口：`isPlaying: StateFlow<Boolean>` 与 `currentPositionMs()`；由 PlayerEngine 实现 |
| PlayerEngine | core:player | 播放最小接口（见第 3 节），继承 PlayerClock |
| Media3PlayerEngine | core:player-media3 | ExoPlayer 配置、MediaSource 替换、监听、错误码映射、缓存 |
| BilumePlayerSurface | core:player-media3 | 暴露给 feature 的唯一 Compose 入口：渲染视频表面，内部用 media3-ui-compose 的 PlayerSurface |
| PlaybackSessionHolder | :app | 进程内单例播放器宿主；同一时刻只存在一个活动 PlayerEngine |
| SubtitleController | core:player | 字幕列表、选中语言、cue 数据；UI 侧绘制 |
| CdnCandidateSelector / TimelineMark | core:player | CDN 候选排序/探测策略接口与时间轴标记模型（`TimelineMark(startMs, endMs, kind, label, source)`）；纯 Kotlin |
| PlaybackService（SHOULD） | core:player-media3 | MediaSessionService + MediaController 适配，用于后台音频；模块 Manifest 已声明（`exported=false`、`foregroundServiceType=mediaPlayback`、Media3 intent-filter），未接入播放流程、不会启动 |

### 2.1 为什么 Android 不引入 mpv

- 体积：mpv-android 仅 arm64 APK 已约 32.7MB，非 AAR，需要自维护 MPVLib/JNI 与打包，直接破坏 ≤15MB 的安装包预算（ADR-001）。
- 许可：GPL 不再预禁；1.0 不含桌面，桌面立项时可按性能与 SEC-06 许可复核 mediamp/MPV 等 GPL 栈。Android 不引入 mpv/FFmpeg 的依据是上面的体积与下面的 DASH 能力，不是许可证。
- DASH 能力：mpv 的 DASH 走 FFmpeg demuxer，对 B 站单文件 `segment_base` 的 seek/range 有已知问题；Media3 原生支持 SegmentBase、多 BaseURL、Cache 与 MediaSession。
- 结论：Android 继续 Media3 1.11.1；`core:player` 保持纯 Kotlin 接口，播放增强（CDN 优选、时间轴标记）不依赖 mpv。

## 3. PlayerEngine 接口（core:player，纯 Kotlin）

```kotlin
interface PlayerClock {
    val isPlaying: StateFlow<Boolean>   // 实际播放状态；暂停/缓冲为 false，可被 Compose collectAsState 观察
    fun currentPositionMs(): Long
}

interface PlayerEngine : PlayerClock {
    val state: StateFlow<PlayerState>
    val positionMs: StateFlow<Long>       // UI 用节流值；弹幕/字幕直接按帧读 currentPositionMs
    val durationMs: Long

    fun load(media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun setSpeed(speed: Float)
    fun setVolume(volume: Float)           // 0f..1f
    fun release()
}

sealed interface PlayerState {
    data object Idle : PlayerState
    data object Preparing : PlayerState
    data class Ready(
        val durationMs: Long,
        val playWhenReady: Boolean,
        val isPlaying: Boolean,
        val isBuffering: Boolean,
        val speed: Float,
    ) : PlayerState
    data class Ended(val durationMs: Long) : PlayerState
    data class Error(val error: AppError) : PlayerState
    data object Released : PlayerState
}

sealed interface PlayableMedia {
    data class Dash(
        val manifestXml: String,
        val cacheKey: String,
        val mimeType: String = "application/dash+xml",
        val fallback: Progressive? = null,
    ) : PlayableMedia
    data class Progressive(val videoUrl: String, val audioUrl: String?) : PlayableMedia
}
```

- `core:player` 不依赖 Android/Media3；MPD XML 生成、时长解析、音轨语言等均为纯函数，可 JVM 单测。
- `Media3PlayerEngine` 内部实现 `PlayerEngine` 并暴露 `@Composable fun BilumePlayerSurface(engine, modifier, surfaceType)`；feature 只拿接口 + 该 composable，不接触 `ExoPlayer`、`MediaSource`、`PlayerView`。
- `PlayerEngine` 继承 `PlayerClock`；`isPlaying` 是 `StateFlow<Boolean>`，表示实际播放状态（暂停/缓冲为 false），与 `PlayerState.Ready.isPlaying` 同源，供 Compose `collectAsState()` 观察播放/暂停切换。`positionMs` 用 `StateFlow` 节流到 `10Hz` 只给进度条/时间文字，不作为弹幕时钟；弹幕与字幕每帧调用 `PlayerClock.currentPositionMs()`，避免推进 `StateFlow` 引发的上游开销。`Media3` 的 `player.currentPosition` 可在主线程读取。速度范围为 0.5–2.0，UI 以 0.05 步进量化后传入 `setSpeed`。
- 弹幕覆盖层契约见 docs/danmaku-engine.md：`DanmakuOverlay(session, clock: PlayerClock, config, modifier, bottomReservePx)` 与 `DanmakuSession.frameAt(nowMs, viewport, config)`。

## 4. 起播管线

### 4.1 请求

- 进入视频详情立即并行请求：`view`、`playurl(bvid, cid, qn)`、`player/wbi/v2`；默认 qn 来自设置（自动策略见第 5 节）。
- playurl 参数：`bvid`、`cid`、`qn`、`fnval=4048`、`fnver=0`、`fourk=1`，按 WBI 签名；带登录 Cookie（决定可用清晰度）。
- 解析 `data.dash`：`duration`、`video[]`、`audio[]`、`dolby`、`flac`（1.0 只用 video/audio，忽略杜比/无损）；每个轨包含 `id`、`baseUrl`、`backupUrl[]`、`bandwidth`、`mimeType`、`codecs`、`codecid`、`width`、`height`、`frameRate`、`segment_base.initialization`、`segment_base.indexRange`。
- 失败分类：`-101/-111` 表示当前身份无权请求该资源/清晰度（不得全局登出），按游客或降档清晰度重试一次并提示；`-403` 权限/地区、`-404` 稿件不存在、`-412/-352` 风控；映射到 `AppError`，由 UI 显示“重试 / 切换画质 / 登录”。

### 4.2 DASH 清单生成（DashManifestBuilder）

B 站 DASH 流是单文件 fMP4，用 `segment_base` 给出初始化段与索引段；据此生成静态 MPD，而不是直接用 `ProgressiveMediaSource`。

```xml
<MPD xmlns="urn:mpeg:dash:schema:mpd:2011"
     type="static" mediaPresentationDuration="PT123.4S" minBufferTime="PT1.5S"
     profiles="urn:mpeg:dash:profile:isoff-on-demand:2011">
  <Period>
    <AdaptationSet mimeType="video/mp4" contentType="video"
                   segmentAlignment="true" startWithSAP="1">
      <Representation id="v-80-12" bandwidth="2500000"
                      codecs="hev1.1.6.L120.90" width="1920" height="1080" frameRate="30">
        <BaseURL>https://upos-....bilivideo.com/....m4s?....</BaseURL>
        <BaseURL>https://upos-....bilivideo.com/....m4s?....</BaseURL>
        <SegmentBase indexRange="1234-5678">
          <Initialization range="0-1233"/>
        </SegmentBase>
      </Representation>
    </AdaptationSet>
    <AdaptationSet mimeType="audio/mp4" contentType="audio" lang="und"
                   segmentAlignment="true" startWithSAP="1">
      <Representation id="a-30280" bandwidth="192000" codecs="mp4a.40.2"
                      audioSamplingRate="48000">
        <BaseURL>https://upos-....bilivideo.com/....m4s?....</BaseURL>
        <SegmentBase indexRange="..." ><Initialization range="..."/></SegmentBase>
      </Representation>
    </AdaptationSet>
  </Period>
</MPD>
```

- 规则：
  - 全部 XML 属性与 URL 转义（`&` → `&amp;` 等）；只接受 `https` URL；过滤空 URL；`baseUrl` 在前，`backupUrl` 依次作备用 `BaseURL`。
  - 视频按 API 返回的轨逐条生成 `Representation`；`id` 用 `v-{qn}-{codecid}`；`codecs` 使用 API 字段，缺失时按 `codecid` 推断（7→avc1，12→hev1/hvc1，13→av01；具体 profile 字符串需真机校验，缺失且无法推断则跳过该轨）。
  - 音频同理，`id` 用 `a-{id}`；`lang` 取 API 或 `und`；`audioSamplingRate` 有则写。
  - 只有同时具备 `initialization` 与 `indexRange` 的轨才走 DASH `SegmentBase`；任一缺失则把整次播放降级为 `PlayableMedia.Progressive(videoUrl, audioUrl)`，由 `MergingMediaSource(ProgressiveMediaSource(video), ProgressiveMediaSource(audio))` 播放。
  - `mediaPresentationDuration` 来自 `dash.duration`（秒，保留 3 位小数），并校验大于 0。
  - 清单写入 `cacheDir/manifests/{cacheKey}.mpd`（`cacheKey = sha256(xml).take(24)`），临时文件写入后原子 rename；写失败回退 progressive。
  - 单元测试：golden XML（多视频轨/多音频轨/多 BaseURL/转义/缺 range 回退/非法 URL 拒绝）；用 `DashManifestParser` 或 Media3 真机验证解析。
- MediaItem：`MediaItem.Builder().setUri(Uri.fromFile(file)).setMimeType("application/dash+xml").setMediaId(bvid).build()`。
- 清单是本地文件，不经过网络；播放 URL 内含签名与过期时间，不在日志输出。

### 4.3 MediaSource 装配

- `DashMediaSource.Factory(dataSourceFactory).setLoadErrorHandlingPolicy(...).createMediaSource(mediaItem)`。
- `dataSourceFactory`：`OkHttpDataSource.Factory(cdnClient)`（独立无 Cookie 客户端），默认请求头 `User-Agent`、`Referer: https://www.bilibili.com/`；`setAllowCrossProtocolRedirects(false)`；缓存用 `CacheDataSource.Factory().setCache(simpleCache).setUpstreamDataSourceFactory(okHttpFactory).setFlags(FLAG_IGNORE_CACHE_ON_ERROR)`。
- 渐进回退：`MergingMediaSource(ProgressiveMediaSource(video), ProgressiveMediaSource(audio))`；audio 为空则仅 video；用 `DefaultExtractorsFactory`，不启用 FFmpeg 扩展。
- 切换质量/分P：新建 `MediaSource` → `player.setMediaSource(newSource, positionMs)` → `player.prepare()` → 恢复 `playWhenReady` 与倍速。旧源自动释放；失败回滚 `selectedQuality`/`selectedCid`/`selectedPage` 并提示“切换播放源失败，已恢复原选择”；回滚后原字幕轨道需重试或重载，编码切换失败暂不回滚。

## 5. 画质、编码与轨道选择

- qn 参考：16=360P、32=480P、64=720P、80=1080P、112=1080P+、116=1080P60、120=4K、125=HDR、126=杜比、127=8K（以接口返回 `accept_quality` 为准，不硬编码可用性）。
- **自动策略**：在接口 `accept_quality` 内选择不高于屏幕短边分辨率对应档位与用户上限（默认 1080P）的最高 qn；未登录/无权限时取接口实际返回的最高档并在 UI 标注“登录可见更高画质”。4K/HDR 只有在设置中允许且设备支持（Display HDR/解码能力）时才自动选。
- **手动**：底部弹层列出 `accept_quality`，标注当前项与需登录/会员项；选中即走第 4.3 切换流程，切换中在画质 chip 上显示小 spinner，不弹全屏加载。
- **编码偏好**（设置：自动/AVC/HEVC/AV1）：
  - 自动：在同一 qn 的多个 `Representation` 中，按设备解码能力（`MediaCodecList(REGULAR_CODECS)` 查询编码器对 `video/avc`、`video/hevc`、`video/av01` 的支持、最大分辨率与帧率）过滤不支持的；优先硬件解码；在硬件都支持时默认 HEVC → AVC → AV1（AV1 仅在硬件解码可用时优先，软解 AV1 1080P 视为不可选）；最终由 ExoPlayer TrackSelector 选择。
  - 用户强制编码时，仅保留对应轨；无可用轨则回退自动。
- **TrackSelector 约束**：`DefaultTrackSelector.ParametersBuilder` 设置 `setMaxVideoSizeSd` 不套用；用 `setMaxVideoSize(displayW, displayH)`（4K 例外）、`setMaxVideoBitrate`（不限或按设置）、`setMaxVideoFrameRate(displayRefresh)`、`setMaxAudioChannelCount(2)`、`setPreferredAudioLanguage("zh")`；音频只选一条；字幕不用 Media3 文本轨（自绘）。
- **HDR/杜比**：1.0 过滤 HDR/Dolby Vision/杜比全景声轨（避免花屏/无声音）；作为 COULD 保留在设置中提示。
- 切档取消：快速连续切换以最后一次请求为准，取消前一次 playurl 与 prepare。

## 6. 播放状态机与错误恢复

```mermaid
stateDiagram-v2
  [*] --> Idle
  Idle --> Preparing: load(media, position)
  Preparing --> Ready: onPlaybackStateChanged(READY)
  Preparing --> Error: error
  Ready --> Playing: play()
  Playing --> Ready: pause() 仍为 READY
  Playing --> Buffering: STATE_BUFFERING
  Buffering --> Playing: READY 且 playWhenReady
  Playing --> Ended: STATE_ENDED
  Ready --> Error: error
  Playing --> Error: error
  Buffering --> Error: error/timeout
  Error --> Preparing: retry() / 降级重试
  Idle --> Released: release()
  Preparing --> Idle: release()
  Ready --> Idle: release()
  Playing --> Idle: release()
  Ended --> Idle: release()
  Error --> Idle: release()
```

- 图中没有独立的 Paused 状态：PRD 播放器状态机里的 Paused 是 UI 派生态，对应 `PlayerState.Ready(playWhenReady = false)`。
- 对外 `PlayerState` 由 `Player.Listener` + `playWhenReady` 推导；`isBuffering` 与 `isPlaying` 分离，避免按钮在缓冲时闪跳。
- 错误映射（`PlaybackException`）：
  - `ERROR_CODE_IO_NETWORK_CONNECTION_FAILED/TIMEOUT`、`ERROR_CODE_IO_BAD_HTTP_STATUS` → 网络/HTTP；用户重试或切备用 BaseURL（MPD 内已列）。
  - `ERROR_CODE_DECODING_FAILED`、`ERROR_CODE_DECODING_FORMAT_UNSUPPORTED`、`ERROR_CODE_DECODER_INIT_FAILED` → 解码；自动回退：编码偏好为自动时切到 AVC/另一档 qn 重试一次；失败后显示错误面板。
  - `ERROR_CODE_PARSING_CONTAINER_MALFORMED` / `ERROR_CODE_PARSING_MANIFEST_MALFORMED` → 源/清单；回退 progressive 或降档重试一次。
  - `ERROR_CODE_DRM_*` → 不支持；明确提示。
  - 其它 → `MediaErrorKind.Unknown` + 可展开错误码（仅 dev 构建显示 detail）。
- 重试策略：每次 `load` 允许一次自动降级重试；之后只由用户触发；不允许无限重试。
- 结束：`Ended` 时显示结束页（重播 + 相关推荐首项）；自动连播由 `VideoViewModel` 触发，调用前重置状态。

## 7. 字幕

- 数据源：`player/wbi/v2` 的 `subtitle.subtitles[]`：`lan`、`lan_doc`、`subtitle_url`、`id`；`subtitle_url` 补全为 `https`；异步拉取 JSON `{ body: [{ from, to, content }] }`。
- 默认：字幕默认关闭，由用户手动开启；用户开启后优先 `zh-Hans/zh-CN/ai-zh`，其次任意中文，再其次首条可用字幕；记住上次语言（该语言不存在时回退）。
- 渲染：不使用 Media3 文本渲染器；`SubtitleController` 持有按 `from` 排序的 cue 列表；Compose `SubtitleOverlay` 每帧读取播放位置，二分查找当前 cue，绘制在弹幕层之上、控制层之下；底部留 `12%` 安全边距；最多 2 行，超长截断并允许在设置里调字号（小/标准/大）。
- 样式：M3 `surfaceContainer` 75% 透明底 + `shape.small`（8dp）+ `bodyLarge` 白字；不画描边；不与弹幕重叠：字幕显示时把弹幕可视区底部 inset 增加字幕高度。
- 无字幕：不占位；错误拉取静默失败并在字幕菜单标灰。

## 8. 控制层、手势与沉浸式

### 8.1 图层顺序

1. 视频表面（`BilumePlayerSurface`，SurfaceView 优先，TextureView 可配置）。
2. 弹幕层（`core:danmaku-ui`，不拦截指针）。
3. 字幕层（不拦截指针）。
4. 手势层（只在非锁定状态响应拖动/双击/长按；单击负责显隐控件）。
5. 控件层（按钮、进度条、底部弹层触发器）。
6. HUD（亮度/音量/seek/倍速提示，M3e tonal pill）。

### 8.2 控件

- 顶部：返回、标题（单行省略）、弹幕开关（ToggleButton）、画质 chip、更多（字幕/PiP/后台/设置）；倍速不再放顶部菜单。
- 中央：播放/暂停（大号 Filled 图标按钮，M3e 形状与按压反馈）；缓冲时显示共享 `BilumeLoading()`（封装 M3e `LoadingIndicator`），不显示播放按钮旋转。
- 底部：当前时间 / 进度条（SeekBar 基于 Material3 `Slider` 或自绘 M3 轨道，拖动时显示目标时间）/ 总时长 / 倍速 pill / 字幕 / 全屏；平板与横屏可加“锁定”按钮。倍速 pill 打开 `SpeedSheet`（`ModalBottomSheet`，`extraLarge`、底角 0、`surfaceContainerLow`）：显示当前速度 `formatSpeed` 与“0.5x–2.0x”，Slider 0.5–2.0 步进 0.05（拖动草稿、松手量化提交），两行预设 ToggleButton（0.5/0.75/1/1.25/1.5/2）与“重置为 1x”；临时 2x 时 pill 显示“2x”并切 `primaryContainer`/`onPrimaryContainer`。
- 自动隐藏：播放中 3s 无操作隐藏；暂停或拖动时常显；点击控件重置计时；任一播放器菜单（画质/编码/字幕）或倍速面板打开时不隐藏，关闭后重新计时。控制层 `AnimatedVisibility` 在 Reduce Motion 下改为 150ms fade，普通模式沿用原动画。
- 键盘（硬件键盘）：纯 Kotlin `PlaybackKeyPolicy` 映射 Space/K 播放暂停、A/Left −5s、D/Right +5s、J −10s、L +10s、F 全屏、R 重播、0–9 跳到 0%–90%；repeat 事件不触发切换类操作，允许 seek；仅在 `InputMode.Keyboard` 请求焦点。
- 状态：全部用 `MaterialTheme` 颜色；控件背景用 `surfaceContainer` 或黑色半透明遮罩；无自定义皮肤。

### 8.3 手势

| 手势 | 行为 | 约束 |
|---|---|---|
| 单击 | 显示/隐藏控件 | 锁定状态只显示锁按钮 |
| 水平拖动 | 快进/快退（按水平距离映射时长），松手 seek；拖动中 HUD 显示目标时间 | 起始 16dp 阈值判定水平或垂直；总时长未知时禁用 |
| 左半屏垂直拖动 | 调整窗口亮度（0–1，不改系统设置） | 起始点在左 50% |
| 右半屏垂直拖动 | 调整媒体音量（AudioManager STREAM_MUSIC） | 起始点在右 50% |
| 双击左/右侧 | 后退/前进 10s（可设置 5/10/15s） | 显示 HUD；播放未开始不响应 |
| 长按 | 2x 临时倍速，松手恢复 | 临时倍速固定 2x，松手恢复长按前的倍速设置值；临时 2x 不写入记住倍速 |
| 滑动返回 | 系统返回：退出全屏 → 退出页面 | 不拦截 |

- 手势设置可整体关闭；播放器锁定时除“单击显示锁”外全部禁用手势。
- 亮度只在 Activity window 生效，离开恢复；音量通过系统 MediaVolume 调整。
- 触觉反馈：seek ±10s、长按 2x、锁定时轻触一次；其余不用。

### 8.4 全屏、方向与窗口

- MainActivity 声明处理 `orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden` 配置变化（Compose 按新约束重排），避免旋转重建播放器；播放器仍在 ViewModel/进程单例中。
- 进入全屏：`WindowInsetsControllerCompat` 隐藏 system bars（behaviors：BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE）；视频按比例 FIT_CENTER 填满；返回先退全屏。
- 退出全屏：恢复系统栏与用户原方向（不强制竖屏）；平板上视频详情双栏（Expanded+ 或 Medium 短高窗口）时提供“全屏”按钮。
- 平板/折叠屏：视频页默认嵌在分栏中；全屏只在用户点击后进入；分屏模式下不强行方向变化。
- 视频比例：使用视频轨 width/height 计算宽高比；未知时 16:9；竖屏视频（9:16）居中显示并允许全屏铺满，周围留黑。

### 8.5 画中画（SHOULD）

- API 26+：`enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(...).build())`；播放中且用户按 Home 或点击 PiP 按钮时进入（默认关闭自动进入，设置可开）。
- PiP 中隐藏全部 Compose 覆盖层（弹幕、字幕、控件由系统绘制），只显示视频表面；`onPictureInPictureModeChanged` 更新状态。
- 退出 PiP 回到详情页，恢复弹幕与控件状态。

### 8.6 后台音频（SHOULD，架构先定）

- `PlaybackService : MediaSessionService` 在 `core:player-media3` 内持有 ExoPlayer 与 `MediaSession`；通知使用 Media3 默认媒体通知（后续可定制为 M3 风格）。
- 当前实现状态：`PlaybackService` 已在 `core:player-media3/src/main/AndroidManifest.xml` 声明（`exported=false`、`foregroundServiceType=mediaPlayback`、Media3 `MediaSessionService` intent-filter），`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK`、`POST_NOTIFICATIONS` 随 manifest 合并进入 app；尚未接入播放流程，不会启动。
- 启用后台模式时，UI 通过 `MediaController` 连接；`MediaControllerPlayerEngine` 实现 `PlayerEngine`，把命令转发给 Service；详情页与通知共享同一会话。
- 未启用时使用本地 `Media3PlayerEngine`（不启动 Service）；两者由 `PlaybackSessionHolder` 按设置选择。1.0 按 SHOULD 交付；若发布前阻塞，按 PRD §1.3 走功能开关与用户可见说明，不延后。
- 音频焦点：`AudioAttributes(USAGE_MEDIA, CONTENT_TYPE_MOVIE)` + `handleAudioFocus=true`；来电/其他音频获得焦点自动暂停；耳机拔出暂停（`setHandleAudioBecomingNoisy(true)`）。
- 通知权限（API 33+）与 `FOREGROUND_SERVICE_MEDIA_PLAYBACK` 声明已随模块 Manifest 合并；运行时通知权限仍只在后台音频启用时请求，不默认阻塞首次启动。

## 9. 生命周期、单实例与释放

- `PlaybackSessionHolder`（:app）持有唯一活动引擎；打开新视频时若已有其它视频在播，先停止并替换源。
- 离开详情页：若在 PiP 或后台音频模式，继续；否则暂停并延迟 1–2s 释放（避免快速返回重复初始化），最终在 `onCleared` 释放。
- 应用进后台：默认暂停；用户开启后台音频则交给 Service；PiP 继续。
- 屏幕常亮：播放中在当前 Window 设置 `FLAG_KEEP_SCREEN_ON`，暂停/离开清除。
- 不持有 Activity Context（使用 Application Context 初始化 ExoPlayer/Cache/AudioManager）；Surface 由 UI 层管理与解绑。

## 10. 性能

| 项 | 手段 | 验证 |
|---|---|---|
| 起播 | 详情页预取 playurl + 预生成清单；点击播放只做 prepare；CDN 连接池预热；硬解优先 | 事件打点：detailEntered → playUrlReady → manifestReady → prepared → firstFrame；Perfetto |
| 流畅 | 进度 StateFlow 节流 10Hz；弹幕/字幕按帧读 `PlayerClock.currentPositionMs()`；控件最小重组；视频表面用 SurfaceView | Macrobenchmark + JankStats（dev） |
| 内存 | 单引擎；SimpleCache 256MB；Coil 128MB；离开释放；不保留大 JSON | Perfetto 堆；Macrobenchmark MemoryUsageMetric |
| 网络 | 切档取消旧请求；同一视频 playurl 内存缓存 2 分钟；MPD 本地文件；不重复拉字幕 | 抓包计数 |
| 省电 | 硬解；不播放时无定时器/网络；后台仅 Service 模式运行 | 电池历史 / Perfetto 待机 |
| APK | Media3 模块按需引入（不引 HLS/RTMP/FFmpeg）；不引 media3-ui 完整 PlayerView 若不必要 | 体积门禁 |

- 不默认开启 Media3 的实验性预热/预加载特性（如 prewarm、early scheduling、preload manager）；需要时用 A/B 宏基准在参考机上证明收益后再启用，并记录开关与默认值。

## 11. CDN 优选与故障切换

### 11.1 接口与模型（core:player，纯 Kotlin）

```kotlin
enum class CdnOrigin { Primary, Backup }
enum class NetworkClass { Wifi, Cellular, Ethernet, Unknown }

data class CdnCandidate(
    val url: String,          // playurl 返回的完整签名 URL，原样使用
    val host: String,         // 仅用于统计/显示，不改写 URL
    val origin: CdnOrigin,
    val order: Int,           // API 原始顺序
)

data class CdnProbeRecord(
    val host: String,
    val network: NetworkClass,
    val ok: Boolean,
    val latencyMs: Long?,
    val bytesPerSec: Long?,
    val measuredAtMs: Long,
)

data class CdnSelectionContext(
    val enabled: Boolean,
    val network: NetworkClass,
    val nowMs: Long,
)

interface CdnCandidateSelector {
    /** 返回候选排序；只能重排已有 URL，不得修改 host/path/query/签名。 */
    fun order(
        candidates: List<CdnCandidate>,
        cached: List<CdnProbeRecord>,
        context: CdnSelectionContext,
    ): List<CdnCandidate>
}
```

- `PlaybackRepository` 从 playurl 的 `baseUrl`/`backupUrl` 构造候选：`baseUrl` 为主选，`backupUrl` 按 API 顺序为备份；去重、只收 `https`，保留完整 URL 与签名参数。不拼接路径、不替换 host、不生成新签名。
- `CdnCandidateSelector` 只做排序决策；探测由 `core:data` 的 `OkHttp` 实现（独立无 Cookie 客户端，复用 CdnClient 连接池），结果转为 `CdnProbeRecord` 回调并写缓存。
- 排序：有效缓存内可达候选按延迟/吞吐优先于不可达候选；同类按 API 原始 `order` 保持稳定；全部未知时保持 API 原顺序。任何排序都不得超出原候选集合。

### 11.2 探测预算与策略

- 首帧：先用 API 首选 `baseUrl` 起播，探测在后台进行，**不得阻塞首帧**；开始时机为 `Ready` 且首帧已渲染（或缓冲充足），不在缓冲/卡顿期间启动。
- 并发与截止：一次只做一轮探测，最多 2 个备份候选并行，总截止 800ms；超时即取消剩余请求并使用已有结果/原顺序。
- 探测方式：对完整签名 URL 发 `Range: bytes=0-0`（Range 被拒/返回异常时回退 `HEAD`）并在收到响应头/首字节后主动中止；不下载整段；不启用缓存；请求带 CDN 客户端 UA/Referer，不带 Cookie。
- 蜂窝网络：跳过全部主动探测，只按 API 顺序播放，仅在播放错误时按顺序切换；这是硬规则，不提供开关（SET-08 的 CDN 总开关不影响该规则）。
- 开关：CDN 优选关闭时直接用 API 顺序，不发任何探测请求；切换设置后仅影响下一次请求/下一视频。
- 结果缓存：按 `(host, network)` 缓存探测结果，TTL 10min；只存主机名、成功/失败、延迟/吞吐与时间戳，不存完整签名 URL、IP 或 SSID；缓存不作为唯一决策依据。

### 11.3 失败切换与签名有效期

- 失败判定：连接失败、超时、HTTP 403/404/5xx、响应体读取错误；单次请求内按当前排序选择下一个候选重试一次，不改变 URL 的签名；全部失败则把原始错误交给 `PlaybackController` 映射。
- 播放中不因为探测结果主动切节点；下一次切画质/切分P/重建 MediaSource 时使用新排序。当前候选在后续请求失败时按排序切换，不重新起播。
- 签名有效期：playurl URL 约 120min 过期；URL 仅在所属 playurl 有效期内使用，过期/签名失效类错误由 `PlaybackRepository` 重取 playurl，然后重新构建候选与 MPD；不从缓存恢复旧 URL。
- 隐私：探测不发送 Cookie、不发送完整页面 URL、不写日志到 release；观测数据只在本机内存/短期缓存。

### 11.4 缓冲与解码调优起点

- `DefaultLoadControl`：`setBufferDurationsMs(15_000, 45_000, 1_500, 2_500)`（依次为最小缓冲、最大缓冲、起播缓冲、重缓冲后起播）作为真机调优起点，每次调参记录机型/网络/结果。
- `DefaultTrackSelector`：`setMaxVideoSize`（按屏幕，不启用 SD 模式）、`setMaxVideoBitrate`（用户上限/默认 1080P 对应值）、`setMaxVideoFrameRate`（屏幕刷新率）、`setMaxAudioChannelCount(2)`；只选单音轨。
- 解码：硬解优先；`AV1/HEVC` 仅在设备硬解支持且用户偏好允许时优先；`DefaultRenderersFactory.setEnableDecoderFallback(true)`；解码失败切 AVC/下一档重试一次；不引入 FFmpeg 扩展。
- 预加载：1.0 不使用 `DefaultPreloadManager` 全量预载；仅在 Wi-Fi 下评估首段预载，默认关闭，需 Macrobenchmark 证明收益并带开关。

## 12. 时间轴标记与空降助手

### 12.1 模型与来源

```kotlin
enum class TimelineMarkKind { Chapter, HighEnergy, Sponsor, Intro, Outro, Filler, SelfPromo, Interaction, Preview, Other }
enum class TimelineMarkSource { SponsorBlock, ViewPoints, LocalDanmaku, Custom }

data class TimelineMark(
    val startMs: Long,
    val endMs: Long,
    val kind: TimelineMarkKind,
    val label: String,
    val source: TimelineMarkSource,
)
```

- 来源优先级：SponsorBlock 兼容节点 > 官方 `view_points` > 本地弹幕密度 > 自定义；本地密度只在无远端高能标记时作为兜底。
- `view_points` 来自 `player/wbi/v2` 的 `from/to`（秒）与 `content`，转为 ms、`kind=Chapter`；现实上很多视频返回空数组，空则不占用时间轴。
- `Custom` 为用户/设置提供的本地时间段，本地保存，不上传。

### 12.2 SponsorBlock 兼容节点

- 默认节点留空，不内置任何第三方 SponsorBlock 节点；仅当用户手动配置自定义节点后才请求。
- 请求：`GET {node}/api/skipSegments/{sha256(bvid) hex 前 4 位}`；Header 仅 `User-Agent: Bilume/<version>` 与 `Accept`；不带 Cookie、Referer、完整 bvid、播放地址、设备或系统信息；超时 2s，失败最多重试 1 次，异步执行，不阻塞播放；开关关闭或节点为空时不请求。
- 响应：`[{ videoID, segments: Segment[] }]`，按 `videoID == bvid` 过滤；`Segment` 字段含 `UUID, actionType, category, cid, description, locked, segment, videoDuration, votes`。
- `segment` 为秒级 `[start, end]`，转 ms 并裁剪到 `[0, durationMs]`；`poi` 可以是 `[t, t]`（单点）。
- `actionType`：`skip` → 自动跳过候选（需分类 opt-in）；`poi` + `category=poi_highlight` → `HighEnergy` 高能点；其他 `poi` 按 labels 降级显示；`mute`/`full` 忽略或仅降级为静态标签，不参与自动跳过。
- 分类映射：`sponsor/selfpromo/intro/outro/filler/interaction/preview` 映射到同义 `TimelineMarkKind`，未知分类落 `Other`；`category` 保留用于分类开关。
- 节点失败/超时/空响应：静默降级，不影响播放与已有本地/章节标记。

### 12.3 本地弹幕密度兜底

- 仅在 SponsorBlock 与 `view_points` 均无 `HighEnergy` 标记时计算；输入为当前视频已拉取分段的模式 1–6 弹幕（不额外请求网络）。
- 算法：按 `progressMs / 5000` 分 5s 桶计数；`threshold = max(6, ceil(桶均值 × 2))`；合并相邻达标桶成区间；按峰值降序取最多 8 条，`kind=HighEnergy`、`source=LocalDanmaku`、`label="弹幕高能"`；最终仍按时间排序。
- 阈值与最多条数作为常量集中并单测；计算结果只存本机缓存，**不上传**。

### 12.4 合并、缓存与隐私

- 合并：丢弃非法范围（`startMs < 0` 或 `endMs < startMs`）；按 `startMs` 排序；同 `kind` 且时间重叠超过 50% 或起点相差 ≤1s 时按来源优先级保留一条；不同类别分别保留；同一来源去重；最多 64 条。
- 缓存：Room `timeline_marks` 表 TTL 24h；进入视频立即读缓存渲染，过期后台刷新；网络失败或离线回退旧缓存；设置“清除标记缓存”删除。
- 隐私：Header 仅 `User-Agent: Bilume/<version>` 与 `Accept`，只向节点发送路径中 4 位 hex 哈希前缀；不发送 Cookie、Referer、完整 bvid、播放地址、设备或系统信息；响应包含多个视频时只保留 `videoID == bvid`；哈希前缀碰撞与节点可见 IP 为已知限制；默认节点留空，支持关闭或自定义节点。

### 12.5 时间轴渲染与自动跳过

- 进度条上方绘制刻度：短段用点/竖线，区间用细条；不改变控件布局高度；点击刻度打开章节/看点 `ModalBottomSheet`，列 label 与时间，点击条目 `seekTo(startMs)`；当前所在条目高亮。面板用自适应高度 `Column` + `LazyColumn(weight(1f, fill = false))`；条目少不留底部空白，条目多只在列表内部滚动。
- 默认只显示标记，不自动跳过；设置页按分类开关（默认全关）才能开启；自动跳过仅对解析阶段标记为 `skip` 的 SponsorBlock 片段生效（`kind` 为 Sponsor/Intro/Outro/Filler/SelfPromo/Interaction/Preview 且 `source=SponsorBlock`）；`HighEnergy`/`Chapter`/`LocalDanmaku` 永不自动跳过。
- 跳转规则：播放位置进入片段起点时跳到 `endMs`；每段每次播放只跳一次，跳过后 3s 内不再触发；用户手动拖回片段前不重新触发（除非重新加载视频）；`HighEnergy`/`Chapter`/`LocalDanmaku` 永不自动跳过。
- 降级：节点不可用、离线、超时、空数据均不影响播放；标记缺失时控件仍可用；开关关闭或节点为空不发起请求，标记仍由官方 `view_points` 与本地密度提供。

## 13. 测试

- **纯 JVM**：MPD 生成 golden（视频/音频多轨、多 BaseURL、XML 转义、缺 range 回退、非法 URL）；qn 自动策略表；编码选择策略（模拟设备能力表）；错误映射；字幕 cue 解析与查找；`CdnCandidateSelector` 排序/缓存 TTL/失败切换/关闭开关/蜂窝一律不探测；`TimelineMark` 解析（SponsorBlock `skip/poi/mute/full`、`view_points`、本地 5s 密度）、合并优先级/去重、自动跳过一次性与 3s 保护。
- **MockWebServer**：playurl 错误码、超时、取消；切档并发只保留最后一次；字幕 URL 补全；CDN 探测 `Range`/`HEAD` 回退与 800ms 截止；SponsorBlock 节点响应过滤、超时/重试 1 次、无 Cookie、默认节点为空时不发请求；只发 hash 前缀断言。
- **倍速/键盘/回滚单测**：0.5–2.0 量化到 0.05、`formatSpeed` 四舍五入与补零、`PlaybackPreferences` 非法值 sanitize、`PlaybackKeyPolicy` 映射与 repeat 行为、仅 rememberSpeed 且非临时倍速时持久化、切源失败回滚。
- **真机/仪器**：
  - 1080P AVC/HEVC 播放各 2 分钟，记录 codec 名称、掉帧、seek 10 次、切换画质 5 次保持进度误差 ≤1s；
  - 弱网/断网重试、切后台、旋转、全屏、平板双栏、PiP、耳机拔出；
  - 连续打开 20 个视频后检查线程/内存/Surface 泄漏；
  - 与 danmaku 合并场景（弹幕开启 + 字幕）帧耗时；
  - CDN 探测抓包（只请求签名 URL、蜂窝无探测、首帧不被拖延）；空降标记显示、章节 sheet、按分类自动跳过与关闭或节点为空后无请求；真机硬件键盘焦点与快捷键手感。
- **性能**：宏基准脚本覆盖详情进入→首帧；Perfetto 采样；输出报告归档。

## 14. 桌面（Linux）迁移路径（不在 1.0）

- `PlayerEngine` 与 `PlaybackController` 保持纯 Kotlin，可直接复用；`core:player-media3` 只服务 Android。
- 桌面媒体栈不在 1.0：桌面立项时按性能与 SEC-06 许可复核 mediamp/MPV 等 GPL 栈（GPL 不再预禁；引入时保留原许可、版权与源码获取义务）；先做原型与许可复核，不预填依赖。
- UI 侧把 `BilumePlayerSurface` 换成 expect/actual 的桌面实现；媒体时间读取方式保持 `currentPositionMs()`；`PlayableMedia` 可继续用 MPD XML 或直接 URL。
- 差异：桌面无 MediaSessionService，使用 MPRIS/系统媒体能力；缓存由桌面播放实现替代；分辨率限制由窗口尺寸计算；时间轴标记/CDN 选择器仍可复用纯接口。

## 15. 未决与待验证

1. B 站实际 MPD/SegmentBase 行为（多清晰度、HEVC/AV1、部分视频缺 `indexRange`）需真机样本验证；回退路径已设计。
2. `codecs` 字段缺失时的 codecid 映射与 profile 字符串需要以真实响应校准。
3. Media3 1.11.1 与 `media3-ui-compose-material3` 的 `PlayerSurface` 在 Compose 1.13 下的稳定性需原型验证；若不可用，使用 `media3-ui-compose` 的 `PlayerSurface` 或自建 `AndroidView(SurfaceView)`。
4. 后台音频 Service 与本地播放器的切换细节（`MediaController` 位置同步、通知权限流程）在 M2 之后单独票据验证。
5. CDN 探测：`Range` 1 字节与 `HEAD` 在不同 CDN/PCDN 上的响应差异、800ms 截止/2 并发与真机起播的平衡、`(host, network)` 缓存效果；T24 抓包与真机验证。
6. 空降节点：已定默认留空，不内置任何第三方 SponsorBlock 节点；用户可手动配置自定义节点，开关开启但节点为空时不发请求，仅用本地密度与官方 `view_points`；社区节点可用性与数据质量、哈希前缀碰撞与隐私说明；本地密度阈值需用真实弹幕样本校准；T25 验证。
7. `DefaultLoadControl` 15s/45s/1.5s/2.5s 与 Wi-Fi 首段预载收益需在各机型/网络调优；未证实前保持默认/关闭。
8. 2026-12-22 模拟器（AVD CampusRun_API36）已验证真实 DASH 播放与弹幕、SpeedSheet 与 1.5x 切换、记住倍速跨视频生效；真机硬件键盘焦点/快捷键手感、DASH AV1/HEVC/HDR、音量与 PiP 全流程、回滚后字幕重载未在真机验证。
