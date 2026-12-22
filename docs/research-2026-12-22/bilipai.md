# BiliPai 调研（`main` @ `db33bc9`）

已核实来源：GitHub API、`git clone --depth 1 https://github.com/jay3-yy/BiliPai.git` 到本地临时目录后在本地检索。最新提交为 `db33bc904932676056ad98e0e1e1b28be17a5d35`，最新 Release 为 `v0.14.9`（2026-12-21）。

## 1. 许可证与版本

| 项目 | 结果 | 证据 |
|---|---|---|
| 默认分支 | `main` | GitHub API |
| 许可证 | **GPL-3.0** | GitHub API `license.spdx_id=gpl-3.0`；`LICENSE` 开头为 GNU GPL v3；README 写明 GPLv3 |
| 最新 Release | `v0.14.9`（versionCode 691） | https://github.com/jay3-yy/BiliPai/releases/tag/v0.14.9 |
| 最新提交 | `db33bc904932676056ad98e0e1e1b28be17a5d35`，2026-12-21 22:23:06 +0800 | 本地 `git log -1`；https://github.com/jay3-yy/BiliPai/commit/db33bc904932676056ad98e0e1e1b28be17a5d35 |
| 应用版本 | `versionName "0.14.9"`，`versionCode 691`，`minSdk 26`，`targetSdk 37` | `app/build.gradle.kts`（依赖/版本块；未记录行号） |

## 2. CDN 优选实现

### 入口与开关

- 内置插件：`app/src/main/java/com/android/purebilibili/feature/plugin/CdnRegionPlugin.kt:102`，类名为 `CdnRegionPlugin : BuiltinPlugin, PlaybackCdnPlugin, CdnTransferControls`。
- 改写入口：`CdnRegionPlugin.kt:166-215` 的 `rewritePlaybackCandidates(videoUrls, audioUrls)`。
- 插件内重写默认关闭：`CdnRegionPlugin.kt:1047` 的 `experimentalRewriteEnabled: Boolean = false`。
- 非实验路径：`CdnRegionPlugin.kt:175-188`，按签名候选安全排序，结合健康度和 `CdnSpeedTest.recommendedPreference()`，交给 `CdnTransferRuntime.rank()`。
- 实验路径：`CdnRegionPlugin.kt:190-215`，先应用自定义规则，再按区域主机改写，最后按来源优先级和健康分排序。
- 插件调用位置：`VideoPlaybackViewModel.kt:10297-10300`；番剧 `BangumiPlayerViewModel.kt:1515-1517`；直播 `LivePlayerViewModel.kt:1051-1056`。
- 播放 DataSource 包装：`PlaybackMediaCache.kt:250`、`:316`；自定义 DataSource 定义于 `CdnPlaybackDataSource.kt:46`。

### URL 选择与回退

- 首选 URL 选择：`network-core/src/main/java/com/android/purebilibili/core/network/cdn/CdnUrlClassifier.kt:205-232`。
  1. 在 `baseUrl + backupUrls` 原顺序中取第一个非高风险 URL。
  2. 全部为高风险时，从候选 URL 推断网络区域，取区域 fallback 主机。
  3. MCDN `/v1/resource` 可转 `proxy-tf-all-ws.bilivideo.com` TF 代理。
  4. `szbdyd.com` 可从 `xy_usource` 还原上游主机。
  5. `/upgcxcode/` 可重写为 fallback UPOS 主机。
- DASH 多 BaseURL 顺序：`CdnUrlClassifier.kt:237-262`，首选 URL 在前，最多拼接 3 个不同主机。
- 调用：`core-data/.../VideoResponse.kt:356-359` 的 `preferredBiliMediaUrl()`；本地 DASH 清单 `core-player/.../dash/LocalDashManifestBuilder.kt:73`。
- 节点目录与节点池：`network-core/.../CdnNodeCatalog.kt:25-230`；包含大陆/香港/海外节点、默认节点池和 fallback 主机。
- 播放数据准备阶段重写轨道：`app/.../data/repository/VideoRepository.kt:1562-1595`，`withPreferredCdnTracks()` 会把 `baseUrl` 替换为优选地址，并保留被替换的原始地址到 `backupUrl`。

### 测速与记忆

- 测速实现：`app/.../feature/plugin/CdnSpeedTest.kt:120-250`。
- 固定样本：`BV1fK4y1t7hj`、cid `196018899`、取 512 KiB Range（`CdnSpeedTest.kt:24-27`）。
- 遍历 `PlaybackCdnPreference` 中除 `AUTO` 外的线路；单次请求 `callTimeout=4s`；按字节测速并记录首字节时间；网络切换会中止。
- 结果排序：`CdnSpeedTest.kt:97-118`，默认按 bytes/s 降序。
- 持久速度记忆：`app/.../feature/plugin/CdnHostSpeedMemory.kt`。
  - TTL 12 小时、半衰期 3 小时、最多 4 个网络桶、每桶 16 个主机、样本至少 128 KiB：`:18-23`。
  - 衰减函数：`:46-56`，按半衰期做位右移衰减。
  - 写入与推荐：`:118-190`，按匿名网络指纹存储主机 EWMA，不存 SSID/IP/签名 URL。
- 健康评分：`app/.../feature/plugin/CdnRegionPolicy.kt:482-491`：
  `1000 + min(speedKbps/128, 500) + min(readyCount,10)*25 - min(latencyMs/20,250) - error*220 - firstFrameTimeout*180 - buffering*55`。
- 排序：`CdnRegionPolicy.kt:422-460`，先按来源优先级（CUSTOM=3，REGION=2，ORIGINAL=1），再按健康分，最后按原顺序。

### 并发分块与故障切换

- 镜像池构造：`CdnMirrorPoolPolicy.kt:236-315`。按模式生成候选：`SAFE_SIGNED`、`AUTO_ADAPTIVE`、`HYBRID_OVERSEAS`、`MAINLAND_UPOS`、`OVERSEAS_UPOS`、`CUSTOM_HOSTS`；可通过 `/upgcxcode/` 替换主机生成镜像。
- 节点失败封禁：`CdnMirrorPoolPolicy.kt:317-409`，对 0 字节失败按 `(host, pathAndQuery)` 记过，区分节点/地址/节点+地址，避免 4xx 误伤。
- EWMA：`CdnMirrorPoolPolicy.kt:411-419`，新样本权重 35%，旧值 65%。
- 并发候选选择：`CdnMirrorPoolPolicy.kt:421-463`，新鲜测速节点按速度排序，保留 1–2 个探索位给未测/过期节点。
- 分片分配：`CdnMirrorPoolPolicy.kt:465-523`，按测速比例分配片段数，未测节点最多给 1 个试探片段，快节点优先放在启动窗口。
- 运行时排名：`CdnTransferRuntime.kt:268-320`。排序优先级：未被封禁、不在冷却、当前 preferredHost、实时节点速度、本地测速记忆。
- 播放器底层：`CdnPlaybackDataSource.kt:46-1144`。
  - `open()`：`:75-151`；`read()`：`:153-240`。
  - 并行升级：`:285-342`。
  - Range 会话、分片调度：`:584-905`；最多 3 轮换线（增强模式）；包含主节点慢时启动竞速/对冲（hedge）。
  - 单次 Range 请求与 `Content-Range` 校验：`:911-1060`。

### 区域/属地优选

- IP 属地来源：`CdnRegionPlugin.kt:986` 调用 `NetworkModule.api.getIpZone()`。
- 属地选择与缓存：`CdnRegionPlugin.kt:948-1028`；仅实验模式执行。
- 区域主机目录：`app/src/main/res/raw/cdn_region_catalog.json`；加载函数在 `CdnRegionPlugin.kt:1077`。
- 探测：播放候选用 32 KiB Range 测首字节和速率（`CdnRegionPlugin.kt:913-929`）；设置页主机探测为 TCP 443 连接（`:931-946`）。每次最多测 3 个候选，手动探测冷却 10 分钟（`:273-280`，常量见 `CdnRegionPolicy.kt:687-688`）。

## 3. 空降助手（SponsorBlock）

已核实的定位：`app/.../domain/usecase/SponsorBlockUseCase.kt:20` 注释直接写着“空降助手 (SponsorBlock) UseCase”。

### 远端数据源与 API

| 项目 | 实现 |
|---|---|
| 默认服务器 | `https://bsb.prts.cc/api`（`SponsorBlockRepository.kt:119`） |
| 备用服务器 | `https://bsb.mugendaimewtype.com/api`（`SponsorBlockRepository.kt:120`） |
| 分段查询 URL | `$baseUrl/skipSegments?videoID={bvid}&cid={cid}&category=...`（`SponsorBlockRepository.kt:72-88`） |
| 哈希查询 | `sha256(bvid).hex().take(4)`（`SponsorBlockSegmentLoader.kt:26-27`），请求 `$server/skipSegments/{prefix}`（`:130-230`） |
| 回退直查 | 不支持哈希的服务器改用 `skipSegments?videoID=...&cid=...`（`SponsorBlockSegmentLoader.kt:141-159`） |
| 提交/投票/观看 | `/skipSegments` POST（`SponsorBlockRepository.kt:506`）；`/voteOnSponsorTime`（`:521`）；`/viewedVideoSponsorTime`；`/portVideo`；`/wrapped`；`/userInfo` |
| 服务器列表 | `https://nkbe.top/bilisponsorblock/servers.v4.json`；`https://raw.githubusercontent.com/BilibiliSponsorBlock/server_list/main/data/servers.json`（`SponsorBlockServerCatalog.kt:331-332`） |
| 缓存/失败处理 | ETag 条件请求；404 视为空；SEGMENTS TTL 5 分钟，空结果 2 分钟；`SponsorBlockSegmentLoader.kt:263-312` |
| 多节点故障切换 | `SponsorBlockServerRouter.kt`；读取/写入节点筛选、冷却和熔断逻辑在 `SponsorBlockRepository.kt:119-160, 506-525` |

分段模型和分类位于 `core-data/.../data/model/response/SponsorBlockModels.kt`，包含 `intro`、`outro`、`sponsor` 等分类及投票/来源字段（如 `:165-189`）。

### 播放跳过流程

- 播放会话：`SponsorBlockPlaybackSession.kt:51` 的 `onVideoLoad()` 加载远端、本地和合并后的片段。
- 位置检测与跳过动作：`SponsorBlockPlaybackSession.kt:212-312`。
  - 自动跳过返回 `SkipAction.SkipTo`。
  - 静音类片段返回 `SkipAction.Mute`。
  - 手动模式返回 `SkipAction.ShowButton`。
  - 回拉超过 2 秒会重置已跳过状态；自动跳过后有 3 秒保护期。
- 实际执行：`core/player/BasePlayerViewModel.kt:96-150`，调用 `player.seekTo()`、静音/恢复音量、显示跳过按钮。
- 普通视频调用点：`VideoPlaybackViewModel.kt:9430-9434`。
- 番剧页面每 500ms 轮询一次 `checkAndSkipSponsor()`（`BangumiPlayerScreen.kt:616-625`）。
- 本地配置与用户规则：`SponsorBlockConfigStore.kt`；UP 主片头片尾规则在 `LocalSponsorStore.kt:67-68, 505-515`。

### 本地推断数据源

`app/.../feature/plugin/LocalSponsorDetector.kt:824-960` 的 `resolveLocalSegments()` 聚合以下来源：

- 章节/看点：`viewPoints`，检测函数 `LocalSponsorDetector.kt:193`。
- AI 总结：`VideoRepository.getAiSummary()`，检测函数 `:230`。
- 评论：`CommentRepository.getComments(aid, page=1, ps=20, mode=3)`，检测函数 `:304`；包含“空降/指路/正片/跳过”等关键词（`:123-125`）。
- 字幕：`SubtitleContentRepository.cues()`，检测函数 `:461`。
- 弹幕：`DanmakuContentRepository.getDanmakuSegment()` + `DanmakuParser.parseProtobuf()`，检测函数 `:582`。
- 置顶推广链接/UP 主规则：`:682`。
- 汇总入口：`detectAllLocalInferredSegments()` 位于 `:708`。

## 4. 高能进度条与跳过片头片尾

### 高能进度条（PBP）

- 官方接口：`GET https://bvc.bilivideo.com/pbp/data?cid=&bvid=&aid=`，声明在 `core-data/.../network/ApiClient.kt:1069-1074`。
- 模型：`core-data/.../data/model/response/PbpModels.kt:7-29`。
- 拉取：`VideoRepository.getPbpProgressData()`，`VideoRepository.kt:1907-1927`。
- 代码注释明确说明官方 PBP 接口已 404，因此有兜底：`VideoRepository.kt:1933-1968` 的 `getDanmakuDensityProgressData()`。
  - 拉取全部分段弹幕；
  - `DanmakuParser.parseProtobuf()` 解析；
  - 时间桶 `stepSeconds = clamp(duration/240, 2, 10)`；
  - 按秒桶统计弹幕密度并归一化。
- 播放器状态：`VideoPlaybackViewModel.kt:798-799`；加载和失败回退在 `:6225-6262`、`:6368-6420`。
- 进度条绘制：`VideoProgressBar.kt:227, 702-723`；底部控制栏传入热度样本 `BottomControlBar.kt:221, 327`。
- 开关：`SettingsManager.getProgressPeakDanmakuEnabled`，设置面板见 `VideoSettingsPanel.kt:466, 1577-1578`。

### 跳过片头片尾

- 番剧官方字段：`core-data/.../data/model/response/BangumiModels.kt:343-355`，`EpisodeSkip(op, ed)`，`SkipRange(start, end)`。
- 解析策略：`app/.../feature/bangumi/policy/BangumiEpisodeSkipPolicy.kt:20-58`。当前位置落入 `[start, end)` 时返回 `seekTo=end`；片头/片尾每集分别记录是否已跳过。
- 执行：`BangumiPlayerViewModel.kt:420-436` 的 `checkAndSkipEpisodeOpEd()`，`player.seekTo(action.seekToMs)`。
- 轮询：`BangumiPlayerScreen.kt:629-643`，开启 `getAutoSkipOpEd` 且当前集有 `skip` 时每 250ms 检查一次。
- 设置项：`SettingsManager.kt:5101` 的“自动跳过片头片尾”块；设置目录 `PlaybackSettingDirectory.kt:158`。
- 普通视频的片头/片尾跳过主要走 SponsorBlock 的 `intro`/`outro` 分类；番剧 `EpisodeSkip` 是独立实现。
- 未在本次检索中确认名为“跳看”的独立功能模块；相近实现为 SponsorBlock 跳转、PBP 热度跳转和番剧片头片尾跳过。

## 5. 播放器与弹幕技术栈

### 播放器

- Kotlin + Jetpack Compose，Android 原生应用；播放器使用 **AndroidX Media3 / ExoPlayer 1.11.1**。
- 依赖：`media3-exoplayer`、`media3-exoplayer-dash`、`media3-exoplayer-hls`、`media3-datasource-okhttp`、`media3-session`、`media3-cast`、`media3-transformer`、`media3-effect`；版本变量 `media3Version = "1.11.1"`。来源：`app/build.gradle.kts` 依赖块（已核实内容，未记录精确行号）。
- 网络：OkHttp 5.5.0、Retrofit 3.0.0、kotlinx.serialization 1.11.0；`app/build.gradle.kts` 未声明 Cronet artifact。
- 音频：项目内模块 `dolby-ffmpeg-decoder`；`app/build.gradle.kts` 注释说明 FFmpegKit 已停止维护，改用 ExoPlayer 播放分离音视频轨。
- 自定义播放数据源：`CdnPlaybackDataSource` 包装 Media3 `DataSource`，用于 CDN 分片/重试/并发；`PlaybackMediaCache.kt:250, 316`。
- 播放专用模块：`core-player`、`danmaku-engine`、`dolby-ffmpeg-decoder`、`plugin-sdk`。

### 弹幕

- 独立模块 `danmaku-engine`，上游为 **bytedance/DanmakuRenderEngine**，固定在提交 `577d3f4e170283a5bdb198af3ca924b8c32d1ab4`，上游许可证 **Apache-2.0**；`danmaku-engine/UPSTREAM.md` 说明上游已归档，BiliPai 在模块内维护 adapter、cursor、reverse-track、mask 等修改。上游地址：https://github.com/bytedance/DanmakuRenderEngine
- 核心文件：`danmaku-engine/.../danmaku/engine/ByteDanceDanmakuEngine.kt`、`DanmakuEngine.kt`、`DanmakuRenderView.kt`；解析器在 `danmaku-engine/.../danmaku/parser/`，包含 protobuf 解析与 BAS 高级弹幕解析。
- 应用通过项目自有接口 `com.android.purebilibili.danmaku.engine` 使用引擎，不直接依赖上游包名；`app/build.gradle.kts` 注释说明便于后续替换引擎。
- 视频弹幕数据拉取在应用层使用 `DanmakuContentRepository.getDanmakuSegment()`、`DanmakuRepository.getDanmakuSegments()` 与 `DanmakuParser.parseProtobuf()`；具体 HTTP 端点本次未核实。
- 直播弹幕：依赖 `org.brotli:dec:0.1.2`，`app/build.gradle.kts` 注释写明用于 B 站直播弹幕 `ProtoVer=3` 的 Brotli 解压。

## 6. GPL 与非商业（NC）许可复用分析（历史，已废弃）

> 2026-12-22 后续决定：项目许可改为 GPL-NC（NoClaude，限制 Anthropic/Claude/ClaudeCode，不再含非商业语义）；GPL/AGPL 依赖不再预禁并按 SEC-06 登记冲突。下文旧 NC 分析仅作历史记录，以 docs/technical-design.md ADR-005 与 §5.13 为准。

**旧结论：不能直接复用并继续按 NC 许可发布。**

- BiliPai 仓库整体为 **GPL-3.0**。GPLv3 允许商业使用，但要求衍生作品对外分发时整体按 GPLv3 提供，并 prohibition 附加额外限制。
- NC 许可的“禁止商业使用”属于 GPLv3 不允许的 further restriction。把 BiliPai 的 GPLv3 代码并入 NC 项目后对外分发，不能保持 NC 许可，必须按 GPLv3 发布整个衍生作品。
- 可选路径：
  1. 项目改用 **GPLv3** 并履行源码、许可证、版权声明等义务，再复用 BiliPai 代码。
  2. 只复用上游 `bytedance/DanmakuRenderEngine` 的 Apache-2.0 代码，遵守 Apache-2.0 的版权声明和 NOTICE 要求；这部分同样不能附加 NC 限制。BiliPai 对弹幕引擎的修改处于 GPLv3 仓库中，不应默认为 Apache-2.0。
  3. 不复制 BiliPai 代码，独立实现相同功能；算法思想本身不受版权保护，但代码表达不能照搬。
  4. 向 BiliPai 版权持有人取得单独授权。

## 未核实项

- `app/build.gradle.kts` 的依赖行号未记录，仅核实了版本和依赖内容。
- 番剧 `EpisodeSkip` 字段具体来自哪个 B 站接口未追踪；只核实了模型字段和播放器消费逻辑。
- 视频弹幕的具体 HTTP 端点和直播弹幕实现细节未核实。
- `DownloadCdnPolicy.kt`、`LiveCdnHealthStore.kt`、DLNA/投屏等 CDN 路径只确认文件存在，未深入算法。
- 未构建 APK、未运行测试；本次为只读代码调研。
- 未找到独立的“跳看”功能模块，但不排除该名称对应看点/章节/进度条跳转的其他 UI 入口。