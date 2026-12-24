package app.bilume.core.danmaku

/**
 * 弹幕会话：持有当前分段条目、调度器、宽度缓存与播放状态（docs/danmaku-engine.md §6、§7）。
 *
 * 典型用法：
 * ```
 * val session = DanmakuSession()
 * session.loadSegment(segmentIndex, decoded.items)
 * val frame = session.frameAt(positionMs, viewport, config)
 * for (item in frame) draw(item.content, item.x, item.y, item.alpha, item.scale, item.colorArgb)
 * ```
 *
 * 线程模型：非线程安全，只在绘制线程调用。
 * 帧快照与其中条目由内部池复用，只在下一次 [frameAt] 前有效。
 *
 * 播放状态由调用方驱动：直接传媒体时间（[frameAt] 的 `nowMs` 重载），或传 [DanmakuClock]（时钟重载，
 * 同步播放/暂停）。[pause] 后会话冻结在暂停位置，`frameAt` 忽略前进的 `nowMs`；[play] 从冻结位置继续。
 */
class DanmakuSession(
    /** 文本度量存储；绘制层传入共享实现以复用宽度与布局测量。 */
    val textMetrics: DanmakuTextMetrics = DanmakuWidthCache(),
) {
    private val scheduler = LaneScheduler()
    private val snapshot = FrameSnapshot(scheduler.activeItems)

    private var items: List<Danmaku> = emptyList()
    private val processedIds = HashSet<Long>()
    private var nextIndex: Int = 0
    private var floorMs: Long = 0L
    private var anchorMs: Long = 0L

    private var segmentIndex: Int = NO_SEGMENT
    private var effectiveConfig: DanmakuConfig = DanmakuConfig()
    private var lastRawConfig: DanmakuConfig = DanmakuConfig()
    private var filter: DanmakuFilter = DanmakuFilter(effectiveConfig)
    /** 与 [items] 同下标的过滤结果，于分段准备阶段计算，绘制帧只读。 */
    private var filterAllowed: BooleanArray = EMPTY_BOOLEAN_ARRAY
    private var loadedDataVersion: Long = NO_DATA_VERSION
    private var frameMeasureNanos: Long = 0L
    private var viewport: DanmakuViewport? = null
    private var layout: LaneLayout = LaneLayout.EMPTY

    private var lastFrameMs: Long = UNSET
    private var scheduleEpochMs: Long = 0L
    private var paused: Boolean = false
    private var pausedAtMs: Long = 0L

    /** 已成功放入轨道的累计条数（含已离场）。 */
    var spawnedCount: Long = 0L
        private set

    /** 因过滤、过期或超出短时间窗而丢弃的累计条数。 */
    var droppedCount: Long = 0L
        private set

    /** 因名额、轨道或测量预算暂满而推迟到后续帧重试的累计次数。 */
    var deferredCount: Long = 0L
        private set

    /** 当前质量降级级别（0 正常，最大 [MAX_QUALITY_LEVEL]），由绘制层按帧耗时设置。 */
    var qualityLevel: Int = 0
        private set

    /** 当前级别允许的每帧新测量条数。 */
    val measurementBudget: Int
        get() = when (qualityLevel) {
            0 -> MEASUREMENT_BUDGET_LEVEL_0
            1 -> MEASUREMENT_BUDGET_LEVEL_1
            else -> MEASUREMENT_BUDGET_LEVEL_2
        }

    /** 最近一次 [loadSegment] 的分段下标；未加载为 [NO_SEGMENT]。 */
    val loadedSegmentIndex: Int
        get() = segmentIndex

    val isPaused: Boolean
        get() = paused

    val activeCount: Int
        get() = scheduler.activeCount

    /** 当前媒体位置（ms）：暂停时为冻结位置，否则为最近一帧位置。 */
    val positionMs: Long
        get() = currentPosition()

    /** 当前分段已载入的条目数。 */
    val itemCount: Int
        get() = items.size

    /** 最近一帧文本测量（宽度/行高）累计耗时（纳秒），供质量策略作为独立样本。 */
    var lastFrameMeasurementNanos: Long = 0L
        private set

    /**
     * 载入分段数据，替换已有条目并按当前位置重置调度（seek 语义）。
     *
     * 同一分段且 [dataVersion] 相同（默认按条目内容计算）时不重置调度，保留活跃条目；
     * 输入变化后由调用方传入新列表使版本变化。单段超过 [DanmakuProtocolConfig.MAX_SEGMENT_ENTRIES]
     * 时按时间顺序截断；超长文本裁剪到 [DanmakuDisplayLimits.MAX_CONTENT_CODE_POINTS] 码点。
     */
    fun loadSegment(segmentIndex: Int, items: List<Danmaku>, dataVersion: Long = danmakuDataVersion(items)) {
        if (segmentIndex == this.segmentIndex && dataVersion == loadedDataVersion) return
        this.segmentIndex = segmentIndex
        this.items = normalizeItems(items)
        filterAllowed = filter.prepare(this.items)
        loadedDataVersion = dataVersion
        resetScheduling(currentPosition())
    }

    /**
     * 向当前分段追加条目（例如预取或实时拉取），保持按 (progressMs, id) 排序并跳过已存在 id。
     *
     * 已处理进度（含当前帧前已调度或丢弃的位置）之前的追加条目视为过期，不会再调度；
     * 与已处理进度同进度或之后的条目正常参与调度。
     */
    fun append(additional: List<Danmaku>) {
        if (additional.isEmpty()) return
        val seen = HashSet<Long>(items.size * 2 + additional.size * 2)
        for (index in items.indices) {
            seen.add(items[index].id)
        }
        val additions = ArrayList<Danmaku>(additional.size)
        for (index in additional.indices) {
            val item = fitDisplay(additional[index])
            if (seen.add(item.id)) additions.add(item)
        }
        if (additions.isEmpty()) return
        additions.sortWith(DanmakuSegmentDecoder.DANMAKU_ORDER)

        val merged = ArrayList<Danmaku>(items.size + additions.size)
        var left = 0
        var right = 0
        while (left < items.size && right < additions.size) {
            if (DanmakuSegmentDecoder.DANMAKU_ORDER.compare(items[left], additions[right]) <= 0) {
                merged.add(items[left++])
            } else {
                merged.add(additions[right++])
            }
        }
        while (left < items.size) merged.add(items[left++])
        while (right < additions.size) merged.add(additions[right++])
        items = if (merged.size > DanmakuProtocolConfig.MAX_SEGMENT_ENTRIES) {
            ArrayList(merged.subList(0, DanmakuProtocolConfig.MAX_SEGMENT_ENTRIES))
        } else {
            merged
        }
        filterAllowed = filter.prepare(items)
        loadedDataVersion = danmakuDataVersion(items)
        nextIndex = findNextUnprocessed()
    }

    /**
     * 更新视口（尺寸、旋转、字幕区变化）。几何变化按轻量重置处理：
     * 清空活跃区，并从当前位置重新调度。
     */
    fun updateViewport(viewport: DanmakuViewport) {
        if (this.viewport == viewport) return
        this.viewport = viewport
        rebuildLayout(reset = true)
    }

    /**
     * 更新显示配置，下一帧立即生效。
     *
     * - 关闭显示：清空活跃区并冻结调度；重新开启时从当前位置重新调度。
     * - 字号或显示区域比例变化：重建轨道并重置（轨道高度/数量已改变）。
     * - 透明度、速度、阴影：只影响帧数据；已出场条目的速度不变，新调度条目使用新值。
     * - 过滤相关字段变化：立即移除不再放行的活跃条目。
     * - [DanmakuConfig.maxActive] 降低：裁剪超出部分。
     */
    fun updateConfig(newConfig: DanmakuConfig) {
        if (newConfig === lastRawConfig) return
        lastRawConfig = newConfig
        val sanitized = newConfig.sanitized()
        if (sanitized == effectiveConfig) return
        val previous = effectiveConfig
        effectiveConfig = sanitized
        filter = DanmakuFilter(sanitized)
        val filterFieldsChanged = hasFilterFieldsChanged(previous, sanitized)
        if (filterFieldsChanged) filterAllowed = filter.prepare(items)

        val disabledNow = previous.enabled && !sanitized.enabled
        val enabledNow = !previous.enabled && sanitized.enabled

        if (disabledNow) {
            scheduler.reset()
            snapshot.update(snapshot.nowMs)
            return
        }
        if (enabledNow) {
            if (viewport != null) rebuildLayout(reset = true) else resetScheduling(currentPosition())
            return
        }

        val geometryChanged = previous.fontScale != sanitized.fontScale ||
            previous.areaFraction != sanitized.areaFraction
        if (geometryChanged && viewport != null) {
            rebuildLayout(reset = true)
            return
        }
        val currentViewport = viewport
        if (currentViewport != null) {
            layout = LaneLayout.create(currentViewport, sanitized, textMetrics)
            scheduler.updateLayout(layout)
        }
        if (filterFieldsChanged) {
            scheduler.prune(filter)
        }
        trimActiveToCap()
    }

    /**
     * 设置质量降级级别（钳在 0..[MAX_QUALITY_LEVEL]）。
     *
     * 级别提高时同步降低每帧新测量预算、生成上限与活跃上限，并立即裁剪超出新上限的活跃条目；
     * 不改变时间、速度与轨道几何。
     */
    fun setQualityLevel(level: Int) {
        val clamped = level.coerceIn(0, MAX_QUALITY_LEVEL)
        if (clamped == qualityLevel) return
        qualityLevel = clamped
        trimActiveToCap()
    }

    /** 跳转到指定媒体位置：清空活跃区与轨道，从新位置重新开始调度。 */
    fun seekTo(positionMs: Long) {
        val position = positionMs.coerceAtLeast(0L)
        resetScheduling(position)
        if (paused) pausedAtMs = position
    }

    /** 暂停：冻结当前位置，后续 `frameAt` 不再推进，但已在场条目停在冻结时刻的画面。 */
    fun pause() {
        if (paused) return
        val position = currentPosition()
        paused = true
        pausedAtMs = position
    }

    /** 继续播放：从暂停位置恢复推进。 */
    fun play() {
        paused = false
    }

    /** 清空会话全部状态（离开页面时调用），并清空宽度缓存。 */
    fun clear() {
        items = emptyList()
        filterAllowed = EMPTY_BOOLEAN_ARRAY
        processedIds.clear()
        scheduler.reset()
        textMetrics.clear()
        segmentIndex = NO_SEGMENT
        loadedDataVersion = NO_DATA_VERSION
        lastFrameMeasurementNanos = 0L
        frameMeasureNanos = 0L
        floorMs = 0L
        nextIndex = 0
        anchorMs = 0L
        lastFrameMs = UNSET
        paused = false
        pausedAtMs = 0L
        snapshot.update(0L)
    }

    /**
     * 推进到媒体位置 [nowMs] 并返回本帧快照。
     *
     * 自动处理跳变：位置回退超过 [SEEK_BACKWARD_THRESHOLD_MS] 或前瞻超过
     * [JUMP_FORWARD_THRESHOLD_MS] 时按 seek 重置轨道。配置与视口参数随帧传入并即时生效。
     */
    fun frameAt(nowMs: Long, viewport: DanmakuViewport, config: DanmakuConfig): FrameSnapshot {
        val position = nowMs.coerceAtLeast(0L)
        applyConfig(config)
        applyViewport(viewport)

        val frameMs = if (paused) pausedAtMs else position
        if (!effectiveConfig.enabled) {
            lastFrameMs = frameMs
            lastFrameMeasurementNanos = 0L
            snapshot.update(frameMs)
            return snapshot
        }

        if (lastFrameMs == UNSET) {
            if (frameMs < anchorMs - SEEK_BACKWARD_THRESHOLD_MS || frameMs > anchorMs + JUMP_FORWARD_THRESHOLD_MS) {
                resetScheduling(frameMs)
            }
            scheduleEpochMs = frameMs
        } else if (frameMs < lastFrameMs - SEEK_BACKWARD_THRESHOLD_MS ||
            frameMs > lastFrameMs + JUMP_FORWARD_THRESHOLD_MS
        ) {
            resetScheduling(frameMs)
        }

        textMetrics.beginFrame(measurementBudget)
        frameMeasureNanos = 0L
        scheduler.sweep(frameMs)
        spawnDue(frameMs)
        lastFrameMeasurementNanos = frameMeasureNanos
        scheduler.updateFrame(frameMs)
        lastFrameMs = frameMs
        snapshot.update(frameMs)
        return snapshot
    }

    /**
     * 由 [DanmakuClock] 驱动的一帧：同步播放/暂停状态并取时钟位置。
     *
     * 时钟暂停且位置未变时保持冻结画面；暂停时位置变化（拖动进度条）按 seek 处理。
     */
    fun frameAt(clock: DanmakuClock, viewport: DanmakuViewport, config: DanmakuConfig): FrameSnapshot {
        val position = clock.currentPositionMs().coerceAtLeast(0L)
        if (clock.isPlaying) {
            if (paused) play()
            return frameAt(position, viewport, config)
        }
        if (!paused) {
            val reference = lastFrameMs
            paused = true
            pausedAtMs = position
            if (reference == UNSET ||
                position < reference - SEEK_BACKWARD_THRESHOLD_MS ||
                position > reference + JUMP_FORWARD_THRESHOLD_MS
            ) {
                resetScheduling(position)
            }
        } else if (position != pausedAtMs) {
            pausedAtMs = position
            resetScheduling(position)
        }
        return frameAt(pausedAtMs, viewport, config)
    }

    private fun applyConfig(config: DanmakuConfig) {
        if (config !== lastRawConfig && config != lastRawConfig) {
            updateConfig(config)
        }
    }

    private fun applyViewport(viewport: DanmakuViewport) {
        if (this.viewport != viewport) {
            updateViewport(viewport)
        }
    }

    private fun rebuildLayout(reset: Boolean) {
        val currentViewport = viewport ?: return
        layout = LaneLayout.create(currentViewport, effectiveConfig, textMetrics)
        scheduler.updateLayout(layout)
        if (reset) resetScheduling(currentPosition())
    }

    private fun resetScheduling(positionMs: Long) {
        val position = positionMs.coerceAtLeast(0L)
        scheduler.reset()
        processedIds.clear()
        floorMs = position
        nextIndex = lowerBound(position)
        anchorMs = position
        lastFrameMs = UNSET
        scheduleEpochMs = position
    }

    private fun lowerBound(progressMs: Long): Int {
        var low = 0
        var high = items.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (items[mid].progressMs.toLong() < progressMs) low = mid + 1 else high = mid
        }
        return low
    }

    private fun findNextUnprocessed(): Int {
        for (index in items.indices) {
            val item = items[index]
            if (item.progressMs.toLong() >= floorMs && item.id !in processedIds) return index
        }
        return items.size
    }

    /**
     * 调度到点条目。名额、轨道或测量预算不足时把条目保留在队列头并在后续帧重试；
     * 超过 [DEFER_GRACE_MS] 仍无法落位才永久丢弃，避免长期积压与同帧死循环。
     */
    private fun spawnDue(nowMs: Long) {
        val maxActive = effectiveMaxActive()
        val maxSpawn = effectiveMaxSpawnPerFrame()
        var scheduledThisFrame = 0
        val itemCount = items.size
        while (nextIndex < itemCount) {
            val item = items[nextIndex]
            val progress = item.progressMs.toLong()
            if (progress > nowMs) break
            val id = item.id
            if (progress < floorMs || id in processedIds) {
                processedIds.add(id)
                nextIndex++
                continue
            }
            if (!filterAllowed[nextIndex]) {
                markProcessed(item)
                nextIndex++
                droppedCount++
                continue
            }
            if (nowMs - maxOf(progress, scheduleEpochMs) > DEFER_GRACE_MS) {
                markProcessed(item)
                nextIndex++
                droppedCount++
                continue
            }
            if (scheduler.activeCount >= maxActive || scheduledThisFrame >= maxSpawn) {
                deferredCount++
                break
            }
            val fontSizePx = layout.fontPxFor(item.fontSizeSp)
            val measureStart = System.nanoTime()
            val widthPx = textMetrics.widthPx(item.content, fontSizePx)
            if (widthPx == null) {
                frameMeasureNanos += System.nanoTime() - measureStart
                deferredCount++
                break
            }
            val heightPx = textMetrics.heightPx(fontSizePx)
            frameMeasureNanos += System.nanoTime() - measureStart
            if (!scheduler.schedule(item, nowMs, widthPx, heightPx, fontSizePx)) {
                deferredCount++
                break
            }
            markProcessed(item)
            nextIndex++
            scheduledThisFrame++
            spawnedCount++
        }
    }

    /** 质量降级与活跃上限共同决定的同时在场条数上限。 */
    private fun effectiveMaxActive(): Int {
        val configured = effectiveConfig.maxActive
        if (configured <= 0) return 0
        return when (qualityLevel) {
            0 -> configured
            1 -> maxOf(1, configured * 3 / 4)
            else -> maxOf(1, configured / 2)
        }
    }

    /** 配置、轨道数与质量级别共同决定的单帧最多调度条数。 */
    private fun effectiveMaxSpawnPerFrame(): Int {
        val configured = effectiveConfig.maxSpawnPerFrame
        if (configured <= 0) return 0
        val lanes = layout.laneCount
        if (lanes <= 0) return 0
        val base = minOf(configured, lanes * MAX_SPAWN_PER_LANE)
        return when (qualityLevel) {
            0 -> base
            1 -> maxOf(1, base * 3 / 4)
            else -> maxOf(1, base / 2)
        }
    }

    private fun trimActiveToCap() {
        val cap = effectiveMaxActive()
        if (cap < scheduler.activeCount) scheduler.trimTo(cap)
    }

    /** 标记条目已处理，并把已处理进度推进为后续 append 的过期下界。 */
    private fun markProcessed(item: Danmaku) {
        processedIds.add(item.id)
        val progress = item.progressMs.toLong()
        if (progress > floorMs) floorMs = progress
    }

    /**
     * 规范化条目为按 (progressMs, id) 严格递增且 id 唯一的列表。
     *
     * 解码器已按同一顺序输出，常见路径一次 O(n) 扫描即可确认有序且无重复，避免主线程排序；
     * 乱序输入回退到排序加去重。
     */
    private fun normalizeItems(input: List<Danmaku>): List<Danmaku> {
        if (input.isEmpty()) return emptyList()
        val fitted = fitDisplayContent(input)
        val normalized = if (isOrderedDistinct(fitted)) {
            ArrayList(fitted)
        } else {
            val sorted = fitted.sortedWith(DanmakuSegmentDecoder.DANMAKU_ORDER)
            val distinct = ArrayList<Danmaku>(sorted.size)
            val ids = HashSet<Long>(sorted.size * 2)
            for (index in sorted.indices) {
                val item = sorted[index]
                if (ids.add(item.id)) distinct.add(item)
            }
            distinct
        }
        if (normalized.size <= DanmakuProtocolConfig.MAX_SEGMENT_ENTRIES) return normalized
        return ArrayList(normalized.subList(0, DanmakuProtocolConfig.MAX_SEGMENT_ENTRIES))
    }

    /** 超长文本只裁剪显示副本；未超限时返回原列表。 */
    private fun fitDisplayContent(input: List<Danmaku>): List<Danmaku> {
        var needsCopy = false
        for (index in input.indices) {
            if (DanmakuDisplayLimits.exceeds(input[index].content)) {
                needsCopy = true
                break
            }
        }
        if (!needsCopy) return input
        val result = ArrayList<Danmaku>(input.size)
        for (index in input.indices) {
            result.add(fitDisplay(input[index]))
        }
        return result
    }

    private fun fitDisplay(item: Danmaku): Danmaku =
        if (DanmakuDisplayLimits.exceeds(item.content)) {
            item.copy(content = DanmakuDisplayLimits.truncate(item.content))
        } else {
            item
        }

    private fun isOrderedDistinct(input: List<Danmaku>): Boolean {
        val ids = HashSet<Long>(input.size * 2)
        var previousProgress = Long.MIN_VALUE
        var previousId = Long.MIN_VALUE
        var hasPrevious = false
        for (index in input.indices) {
            val item = input[index]
            if (!ids.add(item.id)) return false
            val progress = item.progressMs.toLong()
            if (hasPrevious) {
                if (progress < previousProgress) return false
                if (progress == previousProgress && item.id <= previousId) return false
            }
            previousProgress = progress
            previousId = item.id
            hasPrevious = true
        }
        return true
    }

    private fun hasFilterFieldsChanged(previous: DanmakuConfig, current: DanmakuConfig): Boolean =
        previous.blockedModes != current.blockedModes ||
            previous.blockedKeywords != current.blockedKeywords ||
            previous.blockedRegex != current.blockedRegex ||
            previous.blockedColors != current.blockedColors ||
            previous.minWeight != current.minWeight ||
            previous.allowedPools != current.allowedPools

    private fun currentPosition(): Long = when {
        paused -> pausedAtMs
        lastFrameMs != UNSET -> lastFrameMs
        else -> anchorMs
    }

    companion object {
        const val NO_SEGMENT: Int = -1

        /** 位置回退超过该值视为 seek（ms）。 */
        const val SEEK_BACKWARD_THRESHOLD_MS: Long = 80L

        /** 位置前瞻超过该值视为 seek（ms）。 */
        const val JUMP_FORWARD_THRESHOLD_MS: Long = 1500L

        /** 质量降级最大级别，与绘制层 [DanmakuQualityPolicy.MAX_LEVEL] 一致。 */
        const val MAX_QUALITY_LEVEL: Int = 2

        /** 条目被推迟后允许等待的最长时间（ms）；超过后视为过期丢弃。 */
        const val DEFER_GRACE_MS: Long = 250L

        /** 每条轨道单帧最多新调度的条数；轨道少时限制无效测量。 */
        private const val MAX_SPAWN_PER_LANE: Int = 2

        private const val MEASUREMENT_BUDGET_LEVEL_0: Int = 12
        private const val MEASUREMENT_BUDGET_LEVEL_1: Int = 8
        private const val MEASUREMENT_BUDGET_LEVEL_2: Int = 4

        private const val UNSET: Long = Long.MIN_VALUE

        private const val NO_DATA_VERSION: Long = Long.MIN_VALUE

        private val EMPTY_BOOLEAN_ARRAY = BooleanArray(0)
    }
}

/**
 * 分段数据版本：对影响渲染与调度的字段做 FNV-1a 64 位哈希（不分配对象）。
 * 内容与顺序相同则版本相同，用于 [DanmakuSession.loadSegment] 跳过重复加载。
 */
internal fun danmakuDataVersion(items: List<Danmaku>): Long {
    var hash = FNV_OFFSET_BASIS
    hash = (hash xor items.size.toLong()) * FNV_PRIME
    for (index in items.indices) {
        val item = items[index]
        hash = (hash xor item.id) * FNV_PRIME
        hash = (hash xor item.progressMs.toLong()) * FNV_PRIME
        hash = (hash xor item.mode.ordinal.toLong()) * FNV_PRIME
        hash = (hash xor item.fontSizeSp.toLong()) * FNV_PRIME
        hash = (hash xor item.colorRgb.toLong()) * FNV_PRIME
        hash = (hash xor item.weight.toLong()) * FNV_PRIME
        hash = (hash xor item.pool.toLong()) * FNV_PRIME
        hash = (hash xor item.content.hashCode().toLong()) * FNV_PRIME
    }
    return hash
}

private const val FNV_OFFSET_BASIS: Long = -0x340d631b7bdddcdbL
private const val FNV_PRIME: Long = 0x100000001b3L
