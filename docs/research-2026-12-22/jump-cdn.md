# 调研：B 站空降助手、高能接口与 CDN 优选（2026-12-22）

## 结论摘要

- **空降助手（BiliFlashDrop / 小电视空降助手）使用 SponsorBlock 协议的自建众包服务端**。客户端请求 `GET {node}/api/skipSegments/{sha256(bvid) 前 4 位}`，响应按视频分组返回片段；跳到高能时刻对应 `category=poi_highlight`、`actionType=poi`。
- **官方高能进度条使用 PBP 接口**，数据来源是弹幕发送量在时间轴上的聚合。文档端点 `bvc.bilivideo.com/pbp/data` 与 `api.bilibili.com/pbp/data` 在 2026-12-22 的匿名测试中都返回 404，当前可用性未核实。
- **官方视频总结接口为 `x/web-interface/view/conclusion/get`**，需要 Cookie 与 WBI 签名；`outline` 提供带秒级时间戳的分段标题和要点。
- **官方 `view_points` 是章节/分段，不是高能进度条**。字段 `view_progress` 未在官方文档与 `player/v2` 响应键中发现。
- **CDN 优选的主流做法是直接使用 playurl 返回的已签名 URL，保留 `backupUrl`，在 URL 级别做测速后重排主备，不在客户端伪造签名或随意替换 host**。测速失败的兜底顺序通常为：原始主备链、API 原生顺序、PCDN 降权、全部失败时恢复原样。

---

## 1. 空降助手的数据源与协议

### 1.1 请求与响应

| 项目 | 内容 | 证据 |
|---|---|---|
| 服务端 | 自建 SponsorBlock 兼容节点；当前主节点包括 `https://bsb.prts.cc`、`https://bsb.mugendaimewtype.com` | 实测服务器列表与 `/api/mirror/nodes` |
| 请求 | `GET /api/skipSegments/{hashPrefix}` | `BilibiliSponsorBlock/plugin` `src/requests/background/segmentRequest.ts:35` |
| hashPrefix | `SHA-256(bvid)` 的 hex 前 4 位 | `segmentRequest.ts:52`；`src/utils/hash.ts` 的 `getVideoIDHash()` 调用一次 `getHash(videoID, 1)` |
| 响应 | `[{ videoID, segments: Segment[] }]` | 实测 `https://bsb.prts.cc/api/skipSegments/7520` |
| Segment 字段 | `UUID, actionType, category, cid, description, locked, segment, videoDuration, votes` | 实测响应；服务端 `internal/server/segments.go` 的 `readSegments()` 响应构造 |
| `segment` | 秒级 `[start, end]`；`poi` 可为单点 `[t, t]` | 实测 `BV1ouat6QEL3` |
| `actionType` | `skip`, `mute`, `full`, `poi` | `plugin/src/requests/background/segmentRequest.ts:12-18`；服务端 `actions` 数组 |
| 高能看点 | `category=poi_highlight` 且 `actionType=poi` | 服务端 `defaults.json`；实测片段 |
| 分类 | `sponsor`, `filler`, `selfpromo`, `outro`, `interaction`, `intro`, `preview`, `poi_highlight` 等 | 服务端 `defaults.json`；实测响应 |

**请求示例**

```http
GET https://bsb.prts.cc/api/skipSegments/7520
```

`7520` 是 `BV1bY4y1v7Mb` 的 SHA-256 前缀。实测响应包含 4 个视频，客户端再用 `videoID == bvid` 过滤出目标视频。

**实测片段**

```json
{
  "UUID": "fd462dc13e60387de0f8cf7f8d35a10fffd3a0abbb930e18564fea96d08e27aa9",
  "actionType": "poi",
  "category": "poi_highlight",
  "cid": "42232777491",
  "segment": [369, 369],
  "videoDuration": 884,
  "votes": 0
}
```

该条来自 `BV1ouat6QEL3`，证明“高能片段”在空降助手中可以是起点与终点相同的 `poi` 标记。

### 1.2 搬运视频联动

插件还提供 `GET /api/portVideo/{hashPrefix}` 与 `POST /api/portVideo`，用于把原 YouTube 视频的 SponsorBlock 片段映射到 B 站搬运视频。入口见 `plugin/src/requests/portVideo.ts:15` 与 `:34`。

### 1.3 节点发现与切换

插件从 OTA 配置获取节点：

```text
https://nkbe.top/bilisponsorblock/servers.v4.json
```

2026-12-17 的配置包含主节点与多个社区镜像节点；节点字段包括 `owner`、`url`、`role`、`region`、`mode`、`ipStack`、`provider`。插件路由层实现节点健康状态、退避与恢复探测，相关代码在 `plugin/src/requests/serverRouter.ts`。

---

## 2. 官方高能、总结与章节接口

### 2.1 高能进度条：PBP

文档：`pskdje/bilibili-API-collect` `docs/video/pbp.md`。

| 项目 | 内容 | 证据 |
|---|---|---|
| 含义 | 单位时间弹幕发送量趋势，用于绘制曲线顶点 | `docs/video/pbp.md:3-5` |
| 文档端点 | `GET https://bvc.bilivideo.com/pbp/data` | `pbp.md:7-9` |
| 文档示例端点 | `GET https://api.bilibili.com/pbp/data` | `pbp.md:57` 附近 |
| 参数 | `cid` 必要；`aid`、`bvid` 非必要 | `pbp.md:13-19` |
| 响应 | `step_sec`, `tagstr`, `events.default[]`, `debug` | `pbp.md:21-40` |
| `step_sec` | 采样间隔，单位秒 | 文档字段表；示例为 `3` |
| `events.default` | 顶点数值数组；个数由视频时长和采样间隔决定 | 文档字段表 |
| `debug` | JSON 字符串，示例含 `max_time`、`zero_points_ratio`、`total_dm`、`event_count` | `pbp.md` 示例 |

文档未说明 `events.default` 数值的单位或归一化方式。示例中 `debug.total_dm=1000`，而数组值达到 `18838`，因此这些值不能直接当作原始弹幕条数。

**当前状态：未核实可用。** 2026-12-22 使用普通 UA 与 `Referer: https://www.bilibili.com/` 请求以下地址均返回 404 HTML：

```text
https://api.bilibili.com/pbp/data?cid=1335073288
https://bvc.bilivideo.com/pbp/data?cid=1335073288
```

这可能是接口下线、迁移、鉴权或边缘策略变化；仅凭匿名请求无法判断封装是否仍对登录浏览器开放。

### 2.2 AI 视频总结：conclusion

文档：`docs/video/summary.md`。

| 项目 | 内容 | 证据 |
|---|---|---|
| 端点 | `GET https://api.bilibili.com/x/web-interface/view/conclusion/get` | `summary.md:7` |
| 认证 | Cookie `SESSDATA` | `summary.md:11` |
| 鉴权 | WBI 签名；`w_rid`、`wts` 必要 | `summary.md:13`、`:23-24` |
| 参数 | `aid` 或 `bvid` 二选一；`cid` 必要；`up_mid` 可选 | `summary.md:15-24` |
| 顶层 | `code`, `message`, `ttl`, `data` | `summary.md:30-35` |
| `data` | `code`, `model_result`, `stid`, `status`, `like_num`, `dislike_num` | `summary.md:37-46` |
| `data.code` | `-1` 不支持/异常，`0` 有摘要，`1` 无摘要或未识别语音 | `summary.md` 字段表 |
| `model_result` | `result_type` 0/1/2，`summary`，`outline`，`subtitle` | `summary.md:48-56` |
| `outline[]` | `title`、`part_outline`、`timestamp`；时间单位为秒 | `summary.md:60-84` |
| `part_outline[]` | `timestamp`、`content` | `summary.md:86-95` |
| `subtitle[]` | `part_subtitle`、`timestamp`、`title` | `summary.md:97-103` |
| `part_subtitle[]` | `content`、`start_timestamp`、`end_timestamp` | `summary.md:105-116` |

该接口可用于生成“看点列表”：取 `model_result.outline[].timestamp` 与 `title`，或取 `part_outline[].timestamp` 与 `content`。其时间精度为秒，字段性质是 AI 摘要分段，不是弹幕密度曲线。

**当前状态：未做匿名实测。** 文档明确要求登录 Cookie 与 WBI，因此未登录请求预计返回 `-101`；这一点未被本次实测覆盖。

### 2.3 章节/看点：view_points

文档：`docs/video/player.md`。

| 项目 | 内容 | 证据 |
|---|---|---|
| 端点 | `GET /x/player/wbi/v2`、`GET /x/player/v2` | `player.md:7-8` |
| 参数 | `aid` 或 `bvid`；`cid`；`season_id`、`ep_id` 可选；`w_rid`、`wts` 可选 | `player.md:14-25` |
| 字段 | `data.view_points` | `player.md:46` |
| 元素字段 | `content`, `from`, `to`, `type`, `imgUrl`, `logoUrl`, `team_type`, `team_name` | `player.md` 约 130-140 行 |

实测 `https://api.bilibili.com/x/player/v2?bvid=BV1tKUpz7ETa&cid=...` 返回 6 条 `view_points`，示例：

```json
{
  "type": 2,
  "from": 0,
  "to": 110,
  "content": "开场白",
  "imgUrl": "http://i0.hdslb.com/bfs/vchapter/...jpg",
  "logoUrl": "",
  "team_type": "",
  "team_name": ""
}
```

这些数据是 UP 主上传的视频章节，`from` 和 `to` 的单位为秒。并非所有视频都有：文档示例视频和多个热门视频的 `view_points` 为 `[]`。

### 2.4 `view_progress`

在 `pskdje/bilibili-API-collect` 的视频文档与实测 `player/v2` 响应键中均未发现 `view_progress`。目前只能确认存在 `view_points`。不能排除 B 站内部或其他客户端接口使用该名称，但本次调研未取得证据。

---

## 3. 第三方客户端的 CDN 优选

### 3.1 playurl 返回结构

文档：`docs/video/videostream_url.md`。

- Web 取流端点：`GET https://api.bilibili.com/x/player/wbi/playurl`，旧端点 `x/player/playurl`。证据：`videostream_url.md:78-80`。
- `fnval` 控制流格式，DASH 值包含 `16`；4K/HDR/杜比/8K 需要对应位与大会员权限。证据：`videostream_url.md:36-56`。
- DASH 字段：`data.dash.video[]`、`audio[]`；每项有 `baseUrl`/`base_url`、`backupUrl`/`backup_url`、`id`、`bandwidth`、`codecs`、`codecid` 等。证据：`videostream_url.md:493-560`。
- `baseUrl` 有效期文档标注为 120 分钟；`backup_url` 同为备用流 URL。证据：`videostream_url.md:528-531`。

实测与代码均表明：playurl 返回的 URL 带有时效签名，客户端不应自行拼接路径或随意替换 host。

### 3.2 实现对比

| 实现 | 测速方式 | 主备重排 | 失败回退 | 关键限制 |
|---|---|---|---|---|
| `SanJerry007/bilibili-cdn-optimizer` | 对 API 返回的完整 URL 做串行 GET 吞吐测试；先丢弃热身数据，再测量窗口 | 将赢家写入 `baseUrl`，其余写入 `backupUrl` | 实测赢家优先，其次 `PREFER`（默认 `akamaized.net`），最后 B 站原始顺序；保留落选地址在 `backupUrl` | 不使用 Range，因为 Range 会触发 CORS 预检；通过中止请求来限制流量；每 10 分钟最多约 12 MB 测试流量 |
| `stabruriss/bilibili-accelerator` | 对真实签名 URL 串行发送两个 256 KiB Range；要求返回 206 | 按成功率、最慢耗时排序；差距在 15% 内保持 API 原顺序 | 全部失败恢复原始链路；PCDN 排在官方 CDN 后；失败缓存 15 分钟、成功缓存 4 小时 | Akamai 必须使用 API 原生 `hdnts` 签名 URL，禁止通过替换 host 合成；普通 UPOS 仅允许白名单 host |
| `nilaoda/BBDown` | 不做在线测速 | 从 `base_url + backup_url` 中优先选择非 PCDN 的 URL；可指定 `--upos-host` | 默认将 PCDN/部分 Akamai 替换为固定 `BACKUP_HOST`；`--allow-pcdn` 仅在正常方式与 `--upos-host` 都失败时考虑 PCDN | 直接改 host，要求路径与签名参数仍有效；换到无该资源的节点会失败 |
| `Kanda-Akihito-kun/ccb` | 不内置批量测速；用户手动选择节点 | 强制替换普通视频的 `baseUrl` 与 `backupUrl` | 可关闭“强力替换模式”回退 | 节点无资源、锁区视频、跨运营商节点均会失败；番剧与直播需额外适配 |
| `the1812/Bilibili-Evolved` | 不做 CDN 测速 | 下载时收集 `baseUrl + backupUrl` 作为候选 URL | 下载失败时可尝试备用 URL | 属于下载器回退，不是播放器实时优选 |

**代码路径与关键行**

- cdn-optimizer：
  - 热身与窗口：`bilibili-cdn-optimizer.user.js:29-44`
  - 不使用 Range、不拼接 `_sp` 时间戳：`:161-163`
  - `AbortController` + `fetch(..., cache:'no-store')`：`:172-182`
  - 串行测速：`:219`
  - 选择赢家与兜底：`:311-322`
  - 改写 `baseUrl`/`backupUrl`：`:349-351`
  - 收集候选 URL：`:358-360`
- Bilibili Accelerator：
  - TTL、双 Range、超时、延迟：`bilibili-accelerator.user.js:51-65`
  - 普通 UPOS 白名单：`:73-77`
  - PCDN 降权与原始顺序：`:492-512`
  - 成功率、最慢耗时、15% 阈值：`:514-534`
  - 全部失败时保留原链：`:536-600`
  - 原生签名 Akamai 判定：`:603-610`
  - 写回 `baseUrl`/`base_url`/`backupUrl`/`backup_url`：`:659-685`
  - Range 探测实现：`:2885-2950`
- BBDown：
  - 拼接 `backup_url` 并选非 PCDN URL：`BBDown.Core/Parser.cs:123`、`:130`
  - PCDN 正则 `http.*:\d+`：`Parser.cs:467`
  - 固定备份 host：`BBDown/Program.cs:27`
  - 默认 host 替换逻辑：`Program.cs:596-602`
  - `HandlePcdn()`：`BBDown/Program.Methods.cs:360-405`
  - 参数 `--allow-pcdn`、`--upos-host`、`--force-replace-host`：`README.md:71`、`:108-109`
- Bilibili-Evolved：
  - 读取 `view_points`：`registry/lib/components/video/metadata/metadata.ts:48`
  - 收集 DASH `backupUrl`/`backup_url`：`registry/lib/components/video/download/apis/dash.ts:187`、`:202`
  - UPOS host 正则：`registry/lib/components/video/download/url-type.ts:12`

### 3.3 共同模式

1. **候选来源不自行拼接**：从 `window.__playinfo__` 或 playurl 响应取得 `baseUrl` 与 `backupUrl`。
2. **测速对象使用完整 URL**：因为签名与路径绑定，只测 hostname 无法代表实际可播放质量。
3. **保持主备链完整**：胜出 URL 放主位，其余 URL 仍保留在备用数组，播放器自身故障转移继续有效。
4. **失败分类处理**：超时、403、CORS 失败进入短期黑名单；PCDN 排在官方 CDN 后；全部失败时恢复 API 原始顺序。
5. **避免在缓冲期测速**：`cdn-optimizer` 与 `accelerator` 都延迟测速并等待播放器缓冲，避免抢首屏带宽。
6. **避免并发测速**：多个镜像并发测速会共享同一条出口带宽，结果不可比。

---

## 4. 隐私与稳定性限制

### 4.1 隐私

| 事实 | 说明 | 证据 |
|---|---|---|
| 请求只发送 4 位 hash 前缀 | 插件声明采用 k-匿名，不上传完整视频 ID | `plugin/PrivacyPolicy.html:65`；`segmentRequest.ts:52` |
| 4 位 hex 只有 16 位空间 | 同一前缀会覆盖多个视频；实测 `7520` 返回 4 个视频 | 数学事实与实测 |
| 服务端仍可见 IP 与请求时间 | k-匿名隐藏完整视频 ID，但不隐藏来源 IP；连续请求可被关联 | 基于 HTTP 请求事实的推断；服务端代码使用 `RemoteAddr` / `X-Forwarded-For` |
| 节点由社区维护 | 主节点与第三方镜像均可接收片段查询；节点运营方可见访问日志 | `servers.v4.json` 实测 |
| WebDAV 默认不含私人 User ID | 用户主动勾选才包含 | `PrivacyPolicy.html:68` |
| 声明不收集账号密码、Cookie、手机号、支付信息 | 也不向广告商出售数据 | `PrivacyPolicy.html:81-84` |

“4 位前缀可被关联”属于研究者推断，并非插件隐私政策原文。插件声明的是“不发送完整浏览记录”，这一目标成立；但“强匿名”并不成立。

### 4.2 稳定性与数据质量

- **依赖社区标注**：片段覆盖率、投票与锁定状态由用户决定。实测 `poi_highlight` 片段可以是 `votes=0`，因此不能保证每条高能点都可靠。
- **镜像节点可用性波动**：客户端通过多节点与路由重试降低风险，但每次切换都改变信任边界与延迟表现。
- **官方 API 文档来源已消失**：`SocialSisterYi/bilibili-API-collect` 已归档，README 说明 2026-01-28 收到律师函警告后停止维护并删除文档与源码。本报告引用的接口文档来自社区 fork `pskdje/bilibili-API-collect`。
- **PBP 当前匿名请求不可用**：两个文档端点均返回 404，可能已废弃或要求新的鉴权；使用前必须重新验证。
- **`view_points` 覆盖不稳定**：多个视频返回空数组；它是 UP 主章节数据，不是自动生成的高能点。
- **conclusion 受登录与 WBI 限制**：文档要求 `SESSDATA`；未登录、敏感内容、未识别语音都可能返回非 0 的 `data.code`。
- **CDN 换 host 风险**：
  - Akamai 依赖 API 原生 `hdnts` 签名，客户端合成 host 会 403。
  - PCDN 或跨运营商节点可能没有目标视频资源。
  - 锁区视频切到错误区域节点会直接失败。
  - Range 探测可能触发 CORS 预检；普通 GET 测速又可能被 CDN 忽略 Range，导致整片下载，因此需要字节上限与主动中止。
  - 测速会与播放器争抢带宽，必须串行、延迟并限制总流量。

---

## 5. 已核实与未核实

| 状态 | 结论 |
|---|---|
| 已核实 | 空降助手请求 `/api/skipSegments/{sha256(bvid)[:4]}`，响应结构与 `poi_highlight` 片段 |
| 已核实 | 当前节点 `bsb.prts.cc` 可返回片段；节点列表包含多个社区镜像 |
| 已核实 | 官方 `player/v2` 可返回 `view_points`；数据为章节而非高能进度条 |
| 已核实 | `conclusion` 文档端点、参数、鉴权与原文字段 |
| 已核实 | PBP 文档端点与字段；匿名实测 404 |
| 已核实 | cdn-optimizer、Bilibili Accelerator、BBDown 的测速与回退代码 |
| 未核实 | `conclusion` 在当前登录状态下的实际响应与字段变化 |
| 未核实 | PBP 是否已更换端点、是否仅对带 Cookie 的浏览器开放 |
| 未核实 | `view_progress` 是否存在于未公开接口 |
| 未核实 | 各社区节点当前的数据完整率与长期可用性 |
| 未核实 | `ccb` 的具体代码行号；本次仅核对其 README 描述 |

---

## 主要来源

- `BilibiliSponsorBlock/plugin`：`src/requests/background/segmentRequest.ts`、`src/utils/hash.ts`、`src/requests/portVideo.ts`、`PrivacyPolicy.html`、`README.md`
- `BilibiliSponsorBlock/server`：`internal/server/segments.go`、`internal/server/defaults.json`、`internal/server/server.go`
- `pskdje/bilibili-API-collect`：`docs/video/pbp.md`、`docs/video/summary.md`、`docs/video/player.md`、`docs/video/videostream_url.md`
- `the1812/Bilibili-Evolved`：`metadata.ts`、`apis/dash.ts`、`url-type.ts`
- `nilaoda/BBDown`：`Parser.cs`、`Program.cs`、`Program.Methods.cs`、`README.md`
- `SanJerry007/bilibili-cdn-optimizer`：`bilibili-cdn-optimizer.user.js`、`README.md`
- `stabruriss/bilibili-accelerator`：`bilibili-accelerator.user.js`、`README.md`
- `Kanda-Akihito-kun/ccb`：`readme.md`
- 实测端点：`https://bsb.prts.cc/api/skipSegments/7520`、`https://nkbe.top/bilisponsorblock/servers.v4.json`、`https://api.bilibili.com/x/player/v2`