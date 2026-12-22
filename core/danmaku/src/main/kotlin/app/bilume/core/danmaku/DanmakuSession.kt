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
    private val widthCache: DanmakuWidthCache = DanmakuWidthCache(),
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
    private var viewport: DanmakuViewport? = null
    private var layout: LaneLayout = LaneLayout.EMPTY

    private var lastFrameMs: Long = UNSET
    private var paused: Boolean = false
    private var pausedAtMs: Long = 0L

    /** 已成功放入轨道的累计条数（含已离场）。 */
    var spawnedCount: Long = 0L
        private set

    /** 因过滤、无可用轨道、超上限或降级跳过而丢弃的累计条数。 */
    var droppedCount: Long = 0L
        private set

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

    /**
     * 载入分段数据，替换已有条目并按当前位置重置调度（seek 语义）。
     *
     * 单分段上限 [DanmakuProtocolConfig.MAX_SEGMENT_ENTRIES] 由调用方或屏显层提示；超出部分按进度截断。
     */
    fun loadSegment(segmentIndex: Int, items: List<Danmaku>) {
        this.segmentIndex = segmentIndex
        this.items = normalizeItems(items)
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
            val item = additional[index]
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
        items = merged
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
            layout = LaneLayout.create(currentViewport, sanitized, widthCache)
            scheduler.updateLayout(layout)
        }
        if (hasFilterFieldsChanged(previous, sanitized)) {
            scheduler.prune(filter)
        }
        if (sanitized.maxActive < scheduler.activeCount) {
            scheduler.trimTo(sanitized.maxActive)
        }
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
        processedIds.clear()
        scheduler.reset()
        widthCache.clear()
        segmentIndex = NO_SEGMENT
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
            snapshot.update(frameMs)
            return snapshot
        }

        if (lastFrameMs == UNSET) {
            if (frameMs < anchorMs - SEEK_BACKWARD_THRESHOLD_MS || frameMs > anchorMs + JUMP_FORWARD_THRESHOLD_MS) {
                resetScheduling(frameMs)
            }
        } else if (frameMs < lastFrameMs - SEEK_BACKWARD_THRESHOLD_MS ||
            frameMs > lastFrameMs + JUMP_FORWARD_THRESHOLD_MS
        ) {
            resetScheduling(frameMs)
        }

        widthCache.beginFrame()
        spawnDue(frameMs)
        scheduler.sweep(frameMs)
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
        layout = LaneLayout.create(currentViewport, effectiveConfig, widthCache)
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

    private fun spawnDue(nowMs: Long) {
        val config = effectiveConfig
        var scheduledThisFrame = 0
        val itemCount = items.size
        while (nextIndex < itemCount) {
            val item = items[nextIndex]
            if (item.progressMs.toLong() > nowMs) break
            val id = item.id
            if (item.progressMs.toLong() < floorMs || id in processedIds) {
                processedIds.add(id)
                nextIndex++
                continue
            }
            if (!filter.allows(item)) {
                markProcessed(item)
                nextIndex++
                droppedCount++
                continue
            }
            if (scheduler.activeCount >= config.maxActive || scheduledThisFrame >= config.maxSpawnPerFrame) {
                markProcessed(item)
                nextIndex++
                droppedCount++
                continue
            }
            val fontSizePx = layout.fontPxFor(item.fontSizeSp)
            val widthPx = widthCache.widthPx(item.content, fontSizePx) ?: break
            val heightPx = widthCache.heightPx(fontSizePx)
            markProcessed(item)
            nextIndex++
            scheduledThisFrame++
            if (scheduler.schedule(item, nowMs, widthPx, heightPx, fontSizePx)) {
                spawnedCount++
            } else {
                droppedCount++
            }
        }
    }

    /** 标记条目已处理，并把已处理进度推进为后续 append 的过期下界。 */
    private fun markProcessed(item: Danmaku) {
        processedIds.add(item.id)
        val progress = item.progressMs.toLong()
        if (progress > floorMs) floorMs = progress
    }

    private fun normalizeItems(input: List<Danmaku>): List<Danmaku> {
        if (input.isEmpty()) return emptyList()
        val sorted = input.sortedWith(DanmakuSegmentDecoder.DANMAKU_ORDER)
        val distinct = ArrayList<Danmaku>(sorted.size)
        val ids = HashSet<Long>(sorted.size * 2)
        for (index in sorted.indices) {
            val item = sorted[index]
            if (ids.add(item.id)) distinct.add(item)
        }
        return distinct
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

        private const val UNSET: Long = Long.MIN_VALUE
    }
}
