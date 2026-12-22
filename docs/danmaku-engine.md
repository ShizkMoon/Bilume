# Bilume 弹幕引擎设计（自研）

关联：docs/technical-design.md、docs/PRD.md、docs/bilibili-client-research.md

## 1. 目标与非目标

**目标**

- 用纯 Kotlin（`core:danmaku`）实现协议解码、过滤、时间轴与轨道调度；Compose 绘制层（`core:danmaku-ui`）独立于视频控件与页面。
- 高密度下不重叠、不追尾、可预测；与播放位置严格同步；seek/暂停/倍速正确。
- 稳态零逐帧分配；参考机 300 条活跃弹幕绘制 p95 ≤ 2ms；不触发页面重组。
- 支持模式 1–6；设置即时生效；可复用到未来 CMP 桌面端。

**非目标（1.0）**

- 模式 7 高级弹幕（JSON 定位/动画）、模式 8 代码弹幕、模式 9 BAS 弹幕：默认跳过，不崩溃。
- 点按弹幕交互、举报、屏蔽发送者、AI 过滤、智能防挡（COULD）。
- 弹幕录制/导出。

## 2. 架构与数据流

```mermaid
flowchart LR
  subgraph Network
    API["/x/v2/dm/web/seg.so"] --> DEC["DanmakuSegmentDecoder<br/>(手写 protobuf 解码)"]
  end
  subgraph Engine["core:danmaku（纯 Kotlin）"]
    STORE["SegmentStore<br/>LRU 8 段"] --> SESSION["DanmakuSession"]
    FILTER["DanmakuFilter<br/>模式/关键词/正则/权重"] --> SESSION
    SESSION --> SCHED["LaneScheduler"]
    SCHED --> FRAME["DanmakuFrame（复用缓冲）"]
  end
  DEC --> STORE
  subgraph UI["core:danmaku-ui（Compose）"]
    CLOCK["帧时钟<br/>withFrameNanos + currentPositionMs"] --> OVERLAY["DanmakuOverlay<br/>Canvas draw 阶段"]
    LAYOUT["TextLayoutResult LRU"] --> OVERLAY
    OVERLAY --> FRAME
  end
  VIDEO["播放器表面"] --> CLOCK
```

- 网络与协议在 `core:network` / `core:data`：`DanmakuRepository` 拉取、调用解码器、存 `SegmentStore`。
- 引擎只依赖 `core:model` 与 `core:common`，无 Android/Compose 依赖；绘制在 `core:danmaku-ui`。
- UI 只有一个公开 composable：`DanmakuOverlay(session, clock: PlayerClock, config, modifier, bottomReservePx)`；播放器/视频页不接触调度细节。

## 3. 协议与解码

### 3.1 分段拉取

- 时间轴按 6 分钟（360,000ms）分段；每段上限 6000 条；请求参数 `type=1`、`oid=cid`、`segment_index`；接口路径以 `/x/v2/dm/web/seg.so` 为主，如线上需要 WBI 变体则只在 `core:network` 切换。
- `segment_index` 起始值社区文档未明确（0/1 两种可能）：`DanmakuProtocolConfig.segmentBase` 常量化，先用 1 并写探测测试；若首段为空且更多段存在，自动对 0 基偏移重试一次并记录（仅调试日志）。
- 调度：
  - 进入视频：解析 cid 后拉取当前段；当前段剩余 < 90s 时预取下一段；剩余 < 20s 可再多取一段（倍速 >1.5x 时）。
  - seek：立即请求目标段与下一段；取消不相关在途请求。
  - 段总数 = ceil(durationMs / 360000)；越界不再请求。
  - 并发上限 2；LRU 最多 8 段（约 48000 条原始条目，按对象 ≈ 数 MB）；离开页面释放。
- 解析在 `Dispatchers.Default`；网络错误不打断播放，弹幕静默缺省；用户可在设置/弹幕菜单重试。

### 3.2 Protobuf 解码（零依赖）

响应 `DmSegMobileReply` 的 `elems`（field 1，repeated message）；每条 `DanmakuElem` 只解析需要字段，未知字段按 wire type 跳过。

| 字段 | 类型 | 说明 |
|---|---|---|
| id | int64 | 弹幕 ID |
| progress | int32 | 出现时间（ms） |
| mode | int32 | 1–3 滚动、4 底部、5 顶部、6 逆向、7 高级、8 代码、9 BAS |
| fontsize | int32 | 18/25/36 |
| color | uint32 | RGB888（0xRRGGBB） |
| midHash | string | 发送者哈希 |
| content | string | 文本 |
| ctime | int64 | 发送时间（秒） |
| weight | int32 | 权重/热度（0–10） |
| action | string | 保留/跳过 |
| pool | int32 | 弹幕池（语义以样本校验） |
| idStr | string | 字符串 ID |
| attr | int32 | 属性位（保护/举报等，1.0 不解释） |
| animStr | string | 保留/跳过 |

> 字段号以公开 proto 记录与 T12 真机抓包样本校验；新增字段一律跳过。若 schema 未来膨胀，可平滑替换为 Wire 生成的解码器，接口不变。

实现要点（`core:danmaku/ProtoReader.kt`）：

- 支持 wire type 0（varint）、1（64-bit）、2（length-delimited）、5（32-bit）；其他（3/4 group）直接拒绝该段。
- 每次读取前边界检查；长度上限：单段原始字节 ≤ 8MB，单字符串 ≤ 32KB；超限丢弃该条目/该段，不抛到 UI。
- UTF-8 解码用标准库；无反射、无流包装对象；输出 `MutableList<Danmaku>` 后转为只读列表并按 `(progress, id)` 排序。
- 过滤非法值：progress < 0 或 > duration + 60min 丢弃；content 为空丢弃；mode 不在 1–9 标记 Unknown（默认不渲染）。
- 单测：真实样本（脱敏字节）逐字段比对；截断字节；超长长度；未知字段；未知 wire type；6000 条性能 < 30ms（参考机）。

## 4. 模型与过滤

```kotlin
@Immutable
data class Danmaku(
    val id: Long,
    val progressMs: Int,
    val mode: DanmakuMode,
    val fontSize: Int,        // 18 / 25 / 36
    val color: Int,           // RGB888
    val content: String,
    val weight: Int,
    val pool: Int,
    val attr: Int,
    val midHash: String,
    val ctimeSec: Long,
)

enum class DanmakuMode { Scroll, Bottom, Top, Reverse, Advanced, Code, Bas, Unknown }

data class DanmakuConfig(
    val enabled: Boolean = true,
    val opacity: Float = 1f,
    val fontScale: Float = 1f,          // 0.75f..1.5f，基准 16sp 对应 API 25 号
    val speed: Float = 1f,              // 0.5f..1.5f；duration = 7000 / speed
    val areaFraction: Float = 0.75f,    // 0.25 / 0.5 / 0.75 / 1.0
    val blockedModes: Set<DanmakuMode> = setOf(DanmakuMode.Advanced, DanmakuMode.Code, DanmakuMode.Bas),
    val blockedKeywords: List<String> = emptyList(),
    val blockedRegex: List<String> = emptyList(),
    val minWeight: Int = 0,
    val allowedPools: Set<Int> = setOf(0),
    val shadow: Boolean = true,
    val maxActive: Int = 300,
)
```

- `DanmakuFilter` 在配置变化时编译一次：关键词小写 `contains`（≤100 条）；正则 `Regex`（≤20 条、单条 ≤64 字符）；语法错误在设置页标红并忽略该条，不崩溃。
- 过滤时机：调度新条目时判断；配置变化时移除活跃区中不再通过的条目。原始段保留未过滤列表，避免反复网络请求。
- `allowedPools` 默认只放行 `0`；pool 1 是否为字幕池待真实样本确认（设置提供“显示特殊弹幕池”高级项）。
- 模式 7/8/9 默认被 `blockedModes` 拦截；即使用户打开，渲染层也只绘制为顶部固定文本的降级形式或跳过（1.0 不实现高级布局）。

## 5. 视口与字号

```kotlin
data class DanmakuViewport(
    val widthPx: Int,
    val heightPx: Int,
    val playableTopPx: Int,
    val playableBottomPx: Int,   // 含字幕/底部安全区扣除
    val density: Float,
    val fontScale: Float,        // 系统字体缩放，参与字号
)
```

- 可播放区高度 = (`playableBottomPx - playableTopPx`) × `areaFraction`，从顶部向下取；`areaFraction` 1/4、1/2、3/4、全屏。
- 字号：API 25 号 → 基准 16sp × `config.fontScale` × 系统 `fontScale`；18/36 按 `fontSize / 25f` 缩放；最终 px = sp × density。默认 16sp 是设计起点，真机样本校准后写入常量。
- 行高 `laneHeightPx = ceil(maxTextHeightPx + 6dp)`，`maxTextHeightPx` 取当前允许的最大字号（通常 36 号）对应测量高度；这样不同字号共轨不重叠。轨道数 `laneCount = floor(playableHeightPx / laneHeightPx)`，限制 0..40。
- 视口变化（全屏/分屏/旋转/字体缩放/显示区域/字幕出现）：立即重算 `laneHeight/laneCount`；活跃条目保留相对时间但按新视口重新定位（同一 spawn 时间与新速度 -> 新 x），轨道分配重置，避免越界。实现上 `DanmakuSession.updateViewport(viewport)` 触发 `seekTo(currentPosition)` 的轻量重置（丢弃活跃区，从当前时间重新调度）。
- 字幕出现：底部 inset 增加字幕高度（约 `2 × bodyLarge 行高 + 16dp`），由上层通过 `playableBottomPx` 传入，弹幕区相应收缩。

## 6. 轨道调度算法

原则：所有类型共享一个轨道数组（`laneCount` 条），每条轨道记录占用状态；调度只发生在条目“开始出现”时，帧循环不做分配。

```kotlin
class Lane(
    var blockedUntilMs: Long = Long.MIN_VALUE,  // 顶部/底部固定弹幕占用截止
    var last: ActiveScroll? = null,             // 最近一条滚动/逆向弹幕
    var lastExitMs: Long = Long.MIN_VALUE,      // 该轨道最后一条（含固定）完全离开的时间
)

class ActiveScroll(
    val dir: ScrollDir,        // LeftToRight(滚动) / RightToLeft(逆向)
    val spawnMs: Long,
    val widthPx: Int,
    val speedPxPerMs: Float,
    val durationMs: Long,      // 固定穿越时间 D
    val exitMs: Long,
)
```

### 6.1 滚动弹幕（模式 1–3）

- 穿越时间 `D = 7000 / speed` 毫秒（0.5x→14s，1.5x→4.67s）。条目总行程 = `W + w`，速度 `v = (W + w) / D`（长弹幕更快，保证不长时间滞留）。
- 从右向左（`LeftToRight` 指运动方向为屏幕坐标左移，命名以“前进方向”为准，实现里统一定义）：
  - 出生：`x(t) = W - v × (t - spawn)`，边界为左边缘；右边缘 `x + w`；在 `spawn + D` 时刻右边缘到 0（完全离开）。
  - 轨道可用判定（gap = 6dp）：
    1. `lane.blockedUntilMs <= t0` 且没有反向条目未离开（若 `lane.last?.dir` 与当前不同，要求 `lane.lastExitMs <= t0`）。
    2. 与 `lane.last` 同向时：
       - 不重叠：`prevRight(t0) = W - v_p × (t0 - spawn_p) + w_p ≤ W - gap`。
       - 不追尾：若 `v_new ≤ v_p` 安全；否则追尾时间 `tHit = (W - prevRight(t0)) / (v_new - v_p)`，要求 `t0 + tHit ≥ prev.exitMs`。
    3. 通过则占用该轨并替换 `last`。
  - 逆向（模式 6）：镜像处理，`x(t) = -w + v × (t - spawn)`；以左边缘为尾部、右边缘为引导边，检查 `prevLeft(t) - gap ≥ 0` 与追尾条件同上（把 `W` 换成 `0`，符号镜像）。
- 轨道选择：从 0 向上扫描，取第一个可用轨道；全部占用则丢弃（`dropped++`），不覆盖任何在场弹幕。
- 起点时间：帧循环取当前播放位置 `t0`；对 `progress ≤ t0` 的条目按 `t0` 出生（最多晚一帧），不追溯补画。

### 6.2 固定弹幕（模式 4 底部、5 顶部）

- 固定显示 `4500ms`；水平居中 `x = (W - w) / 2`。
- 选轨：顶部从 0 向上、底部从 `laneCount-1` 向下，取第一个满足 `blockedUntilMs <= t0` 且 `lastExitMs <= t0` 的轨道；无可用则丢弃。
- 占用：`blockedUntilMs = t0 + 4500`，`lastExitMs = max(lastExitMs, blockedUntilMs)`，`last = null`。
- 固定弹幕与滚动弹幕共享轨道并互斥，保证任何类型都不重叠；高密度时顶部/底部弹幕可能被丢弃，这符合“不覆盖在场弹幕”的优先级。

### 6.3 帧推进伪代码

```kotlin
fun frameAt(nowMs: Long, viewport: DanmakuViewport, config: DanmakuConfig): DanmakuFrame {
    if (viewport != lastViewport || config != lastConfig) {
        updateViewport(viewport)
        updateConfig(config)
        lastViewport = viewport
        lastConfig = config
    }
    if (lastFrameMs != UNSET && (nowMs < lastFrameMs - 80 || nowMs - lastFrameMs > 1500)) seekTo(nowMs)
    // 1) 到点调度
    while (nextIndex < items.size && items[nextIndex].progressMs <= nowMs) {
        val item = items[nextIndex++]
        if (filter.allows(item)) schedule(item, nowMs)
    }
    // 2) 过期回收（原地压缩，无分配）
    var write = 0
    for (read in active.indices) {
        val it = active[read]
        if (nowMs < it.exitMs) active[write++] = it
    }
    while (active.size > write) active.removeAt(active.size - 1)
    lastFrameMs = nowMs
    return frameView(active, nowMs, viewport) // 复用缓冲的只读视图
}

fun seekTo(positionMs: Long) {
    active.clear()
    for (lane in lanes) { lane.blockedUntilMs = Long.MIN_VALUE; lane.last = null; lane.lastExitMs = Long.MIN_VALUE }
    nextIndex = lowerBound(items, positionMs)
    nextId = 0
    lastFrameMs = UNSET
}
```

- 帧跳变判定：回退 >80ms 或前进 >1500ms 视为 seek/卡顿后跳变并重置；正常 60/120Hz 帧间隔远小于阈值。暂停恢复不触发（位置连续）。
- 自动倍速：`progress` 始终与媒体时间比较；倍速只影响媒体时间前进速度，无需改调度参数（穿越时间 D 以媒体时间计）。若希望 2x 播放时弹幕屏幕速度也 2x，这自然成立（媒体时间每真实秒走 2 秒，x 按媒体时间算）。
- 调度复杂度：每条目 O(laneCount) ≈ ≤40；每帧回收 O(active) ≈ ≤300，无分配。

## 7. 帧循环与 Compose 渲染

```kotlin
@Composable
fun DanmakuOverlay(
    session: DanmakuSession,
    clock: PlayerClock,          // isPlaying: StateFlow<Boolean> + currentPositionMs()
    config: DanmakuConfig,
    modifier: Modifier = Modifier,
    bottomReservePx: Int = 0,
) {
    val nowMs = remember { mutableLongStateOf(clock.currentPositionMs()) }
    val viewportState = remember { mutableStateOf<DanmakuViewport?>(null) }
    val layoutCache = remember { DanmakuLayoutCache(maxEntries = 1500) }
    val textMeasurer = rememberTextMeasurer()
    val playing by clock.isPlaying.collectAsState()   // 仅播放/暂停切换时重组一次

    LaunchedEffect(playing, config.enabled) {
        if (!config.enabled) return@LaunchedEffect
        if (playing) {
            while (isActive) withFrameNanos { nowMs.longValue = clock.currentPositionMs() }
        } else {
            // 暂停/缓冲：低频轮询，位置变化才写入，保证暂停时 seek 在 120ms 内刷新
            while (isActive) {
                val position = clock.currentPositionMs()
                if (position != nowMs.longValue) nowMs.longValue = position
                delay(120)
            }
        }
    }

    Canvas(
        modifier
            .fillMaxSize()
            .onSizeChanged { viewportState.value = computeViewport(it, config, bottomReservePx) }
    ) {
        val now = nowMs.longValue                       // 只在 draw 阶段读取
        val viewport = viewportState.value ?: return@Canvas
        val frame = session.frameAt(now, viewport, config)
        layoutCache.draw(this, frame, textMeasurer, config) { layout, x, y, color, alpha ->
            drawText(layout, topLeft = Offset(x, y), color = color, alpha = alpha)
        }
    }
}
```

关键约束：

1. **零重组**：`nowMs` 与 `viewportState` 只在 `Canvas` 的 draw lambda 中读取；进度变化只使绘制失效，不触发 composition/layout（Compose 的 snapshot 读取在 draw 阶段只重跑 draw）。外层 composable 不接收播放位置参数。
2. **时钟**：播放状态来自 `clock.isPlaying: StateFlow<Boolean>`，用 `collectAsState()` 观察，只在播放/暂停切换时触发一次重组，不随进度重组；播放中每帧读 `clock.currentPositionMs()`；暂停/缓冲（`playing=false`）时退出帧循环，改为每 120ms 低频轮询，位置变化才写入状态，使暂停时 seek 也能在 120ms 内触发 `session.frameAt(nowMs, viewport, config)` 的跳变重置。
3. **布局缓存**：键为 `(content, fontSizePx, shadowEnabled)`；颜色不进键；测量 `maxLines=1, softWrap=false`；缓存命中直接绘制。未命中：调度时先查，缺失则测量（每帧最多 12 个新测量，其余延迟一帧），避免密集帧峰值。颜色在 `drawText` 绘制参数中传入（若当前 Compose 版本的 `drawText` 不支持颜色重载，则把颜色并入键并降低条目上限）。
4. **可读性**：默认黑字阴影（`Shadow(black 80%, offset 1.5px, blur 3px)`）；不画描边以省一次绘制；设置/性能策略可关阴影。深色弹幕在亮画面上可能仍不清晰，后续可选“强制白字/高对比”开关（COULD）。
5. **裁剪与透明度**：只在 `Canvas` 内绘制并裁剪到视口；透明度通过绘制 alpha 传递，不需要层合并（或对 overlay 设 `graphicsLayer(alpha)` 一次性处理，按实现性能选择）。
6. **不拦截输入**：`Canvas` 无 pointerInput；点击/拖动交给播放器手势层。
7. **视图切换**：`DanmakuOverlay` 置入视频 `Box` 的固定位置；在 PiP 中整个 overlay 不组合（不耗费时钟）；在后台不可见时协程暂停（`LaunchedEffect` 随组合离开取消；可见性可用 `Lifecycle` 控制）。

## 8. 性能工程与自适应

预算：

| 指标 | 目标 | 验证 |
|---|---|---|
| 帧计算 | 300 活跃、40 轨道：`frameAt` CPU p95 ≤ 0.3ms | 仪器基准 / JVM 微基准 |
| 绘制 | 300 条、1080p：p95 绘制调度加文字 GPU ≤ 2ms | 参考机基准 + Perfetto |
| 分配 | 稳态每帧 0 次堆分配（不含首次测量） | Allocation Count / Perfetto |
| 内存 | 8 段缓存 + 1500 布局缓存 + 活跃条目 ≤ 20MB | 堆转储 |
| 掉帧 | 弹幕压力场景 janky frames ≤ 1% | Macrobenchmark |
| 空闲 | 暂停/不可见时无帧回调、无 CPU | Perfetto |

手段：

- 引擎内部使用预分配数组与对象复用（`ActiveScroll` 池、帧缓冲视图）；`Danmaku` 为不可变数据类，只在解析时分配。
- 文本测量走缓存；颜色/透明度在绘制时传入；每个条目仅一次 `drawText`。
- 订阅只在播放且可见时运行；离开页面释放会话与缓存。
- 低端设备自适应（`DanmakuQualityPolicy`）：按帧回调耗时滑动窗口，超标时依次关闭阴影 → 活跃上限 300→200→120 → 减少轨道最大字号；恢复平滑 30s 后逐步恢复。不改变时间/速度，避免跳动。
- 防止异常输入：单段原始 ≤8MB；单帧最多调度 64 条，超出部分本帧丢弃（记录 dropped 计数，dev 构建可见）。

## 9. 设置与即时生效

- 设置项（DataStore 持久化）：开关、透明度（20%–100%）、字号（基准 12–24sp 或 小/标准/大/特大）、速度（0.5x–1.5x）、显示区域（1/4、1/2、3/4、全屏）、屏蔽类型（滚动/顶部/底部/逆向/彩色/高级）、关键词屏蔽（≤100）、正则屏蔽（≤20）、最低权重、显示特殊池（高级）。
- 修改后 `DanmakuRepository.config` Flow 更新 → `DanmakuSession.updateConfig`：重编译过滤（如有屏蔽规则变化）、移除不再通过的活跃条目、下一帧生效；开关关闭时清空活跃区并停止时钟循环；重新开启从当前位置重新调度。
- 设置页（feature:settings）与播放器弹幕弹层共用同一 `DanmakuSettingsRepository`，两处实时同步。

## 10. 发送弹幕（1.0 MUST，DAN-07）

**范围与契约门禁**：发送属于 `core:data` 的 `DanmakuSendRepository` 与 `core:danmaku-ui` 的输入面板，不进入 `core:danmaku` 的帧调度。2026 年发送端点、签名与风控未核实；由 T26 完成真机抓包并冻结 DTO（候选如 `POST /x/v2/dm/post` 等；T13 只消费冻结契约），冻结前只实现状态机、UI 与错误分类，不伪造成功响应。

**UI 状态**：

- 入口：播放器弹幕开关旁的发送按钮；点击打开底部弹层，包含文本输入、模式（1 滚动/4 底部/5 顶部）、字号（18/25/36）、颜色色板、字数计数与发送按钮。
- 状态：`Closed / Editing / Submitting / Cooldown(remainSec) / Failed(message)`；草稿保存在 ViewModel/SavedStateHandle，失败或离开页面后回来仍在；成功后清空草稿并记住上次颜色/模式。
- 限制：内容为空或超字数不能发送；字数上限、发送冷却、模式限制以服务端返回/抓包为准，契约冻结前不写死常量；未登录点击先引导登录，登录成功后保留草稿并回到本页面。
- 发送中禁用按钮与输入提交重复触发；冷却显示倒计时，离开页面停止计时（以服务端提示为准）。

**API 契约（T26 抓包冻结，T13 消费）**：

- 候选字段：`progress`（ms，取发送面板打开时的播放位置）、`mode`、`fontsize`、`color`、`cid`、`bvid`、`msg`、`pool`、`csrf` 等；实际端点、字段名/单位、签名、是否需要 WBI、是否需要额外参数均以真机抓包为准。
- 响应需解析成功标识与弹幕 ID（`dmid` 或等价字段），并保留原始错误码供分类映射；未知字段忽略，不因新增字段崩溃。
- 登录限制：需有效 Cookie 与 `bili_jct` 作为 csrf；凭据缺失在本地拦截，不发出无效请求。

**错误映射**（具体码值以 T26 冻结结果为准，先按类别实现）：

| 类别 | 触发示例 | UI/行为 |
|---|---|---|
| 未登录 | 登录失效/-101 | 提示登录并保留草稿，登录后返回可重发 |
| 内容非法 | 空内容、超长、敏感词 | 行内错误，保留草稿，不改本地弹幕 |
| 禁发/权限 | 视频不允许发送、已下架 | 禁用发送并说明 |
| 限流 | 发送频率过快 | 冷却倒计时，不自动重试 |
| 风控 | 需验证码/验证流程 | 按服务端返回进入验证或提示稍后重试，不循环 |
| 网络/超时 | 连接失败、超时 | 移除 pending，提示重试并保留草稿 |
| 未知错误 | 未归类非 0 错误 | 通用失败提示，记录本地调试信息 |

**发送状态机与并发**：

```mermaid
stateDiagram-v2
  [*] --> Editing
  Editing --> Submitting: 点击发送（仅一个在途请求）
  Submitting --> Confirmed: 成功（服务端 ID）
  Submitting --> Failed: 失败/超时/取消
  Confirmed --> Cooldown: 服务端冷却
  Cooldown --> Editing: 冷却结束
  Failed --> Editing: 用户修正/重试
```

- 同一会话同时最多一个在途发送；在途时重复点击/回车直接忽略；失败后不自动重发，由用户显式重试。
- 服务端成功后写入冷却并更新“上次颜色/模式”；失败移除本地 pending，保留草稿与错误，不清空输入。

**本地 pending 与收敛**：

- 提交时立即以临时负 ID 构造 `Danmaku` 加入当前会话，在 1s 内（实际下一帧）随弹幕层显示；样式与发送参数一致。
- pending TTL 常量（起点 30s，可调）：`Confirmed` 时立即移除 pending 并插入服务端条目（或等待下一次分段刷新）；超时未确认则移除 pending，保留草稿，不显示幽灵弹幕。
- 分段刷新去重：将新段条目与当前 pending/已插入条目按 `(content 相同, mode 相同, |progress - pending.progress| ≤ 1000ms)` 合并；命中则用服务端条目替换 pending，不重复显示；不依赖服务端 ID 一定出现在当前段。
- 失败或页面离开取消请求时立即移除 pending；若服务端实际已接受，由后续分段刷新自然出现。
- 发送、pending 插入与去重均在帧循环外完成，不参与每帧绘制（见 technical-design.md §6.4）；pending 不写入磁盘。

## 11. 测试

**纯 JVM（core:danmaku）**

- `DanmakuDecoderTest`：真实脱敏 fixture 字段比对；截断/空/未知字段/未知 wire type/超长字符串/超大段拒绝；6000 条性能。
- `DanmakuSchedulerTest`：构造合成轨道，按 16ms 步进模拟：
  - 同轨任意两条滚动在共同存活期不重叠（含追尾边界：`tHit == exit` 通过，`tHit < exit` 拒绝）；
  - 超宽弹幕（w > W）仍可调度且不重叠；
  - 逆向与滚动不同向不共轨；
  - 顶部/底部固定互斥与对滚动轨道的占用；
  - 满轨丢弃不覆盖；活跃数不超过上限；
  - seek 重置：无旧条目；暂停帧时间不变；跳变阈值触发重置；
  - 容量：300 活跃 p95 计算时间。
- `DanmakuFilterTest`：模式、关键词、非法正则、池、权重。
- `DanmakuConfigTest`：修改有效期/透明度/字号，即时生效边界。
- `DanmakuLayoutCacheTest`：命中/淘汰/不同字号与阴影键。
- `DanmakuSendStateMachineTest`（core:data）：草稿保留、空/超长拒绝、单在途防重复提交、冷却、错误分类、不自动重放、成功清理草稿。
- `DanmakuPendingTest`：提交后 1s 内可见；成功替换 pending；失败/取消移除 pending 且保留草稿；TTL 到期移除；分段刷新按内容+模式+±1s 时间窗去重，不重复显示；服务端 ID 到达后收敛。
- `DanmakuSendRepositoryTest`（MockWebServer）：登录/csrf 必填、请求字段 fixture（以 T26 冻结结果为准）、未登录/限流/风控/网络错误映射、超时与取消、取消不产生幽灵弹幕。

**UI 与设备**

- Roborazzi 截图：空、普通、高密度、顶/底、逆向、透明度、字号 200%、四档显示区域、字幕占位；发送面板（编辑/发送中/冷却/失败/超字数）；假时钟固定位置以保证稳定。
- 仪器压力页（仅 dev 构建）：合成 300 活跃条目循环，Perfetto/Allocation 采样；真机 60/120Hz。
- 与播放器联调：播放/暂停/2x/seek 10 次、全屏切换、旋转、分屏、字幕开关；检查同步与无重叠；真机发送成功并在 1s 内看到本地弹幕。
- 验收对应 DAN-01..07、PERF-05。

## 12. CMP/桌面复用（预留）

- 引擎纯 Kotlin，直接进入 `commonMain`；解码器无平台依赖。
- 绘制用 Compose `TextMeasurer` + `DrawScope.drawText` + `withFrameNanos`，CMP 1.13 桌面可用；Android 与 Skiko 的字形度量差异由运行时视口与布局缓存自然吸收，不共享像素常量。
- 桌面字体可能缺少中文 fallback，需要显式 FontFamily 回退（迁移时处理）；输入/设置入口复用。

## 13. 未决与待验证

1. `segment_index` 起始值（0 或 1）与 pool 语义：由 T12 在真机抓包样本上验证，常量集中。
2. 字号基准（API 25 号 → 16sp）需在 6–7 寸 1080p 与平板 2K 屏上对照官方观感校准。
3. Compose `drawText` 颜色/透明度重载与 `TextLayoutResult` 复用的实际 API 形态（1.13）需原型确认；不满足时启用“颜色并入缓存键”的退路。
4. 模式 7 高级弹幕是否在 1.1 支持（JSON 坐标/动画）需单独设计；1.0 默认跳过。
5. 弹幕点按交互需要命中测试与遮挡策略，1.0 不做。
6. 弹幕发送端点、签名、字段名/单位（`progress` 等）、字数上限与冷却、风控与错误码：由 T26 真机抓包冻结；候选端点仅作线索，不写死未核实契约。
