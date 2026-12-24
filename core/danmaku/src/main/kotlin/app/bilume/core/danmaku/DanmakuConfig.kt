package app.bilume.core.danmaku

/**
 * 弹幕显示配置（docs/danmaku-engine.md §4 与 §9）。
 *
 * 默认值即产品默认；[DanmakuSession] 在应用前调用 [sanitized] 把越界值夹回合法区间，
 * 因此设置页传入任意值都不会破坏调度不变量。所有字段变化在下一帧生效。
 */
data class DanmakuConfig(
    val enabled: Boolean = true,
    /** 不透明度，0.2..1.0（20%–100%）。 */
    val opacity: Float = 1f,
    /** 字号缩放，0.75..1.5；基准 16sp 对应协议 25 号。 */
    val fontScale: Float = 1f,
    /** 速度倍率，0.5..1.5；滚动穿越时间 = 7000ms / speed。 */
    val speed: Float = 1f,
    /** 显示区域占可播放高度的比例，0.25..1.0（1/4、1/2、3/4、全屏）。 */
    val areaFraction: Float = 0.75f,
    /** 屏蔽的模式；[DanmakuMode.Unknown] 无论是否列入都会被过滤。 */
    val blockedModes: Set<DanmakuMode> = DEFAULT_BLOCKED_MODES,
    /** 关键词屏蔽，忽略大小写子串匹配，最多 100 条。 */
    val blockedKeywords: List<String> = emptyList(),
    /** 正则屏蔽，最多 20 条、单条不超过 64 字符；非法正则被忽略。 */
    val blockedRegex: List<String> = emptyList(),
    /** 屏蔽的颜色（RGB888，低 24 位有效）。 */
    val blockedColors: Set<Int> = emptySet(),
    /** 最低权重（0..10），低于该值的条目被过滤。 */
    val minWeight: Int = 0,
    /** 放行的弹幕池；默认只放行 0。 */
    val allowedPools: Set<Int> = setOf(0),
    /** 是否绘制文字阴影（由绘制层消费，引擎透传到帧数据）。 */
    val shadow: Boolean = true,
    /** 同时在场弹幕上限，默认 300。 */
    val maxActive: Int = DEFAULT_MAX_ACTIVE,
    /** 单帧最多调度条数，超出本帧丢弃。 */
    val maxSpawnPerFrame: Int = DEFAULT_MAX_SPAWN_PER_FRAME,
) {
    /** 返回把数值字段夹回合法区间、集合/列表去重并截断的副本；幂等。 */
    fun sanitized(): DanmakuConfig {
        val safeOpacity = opacity.finiteOr(1f).coerceIn(MIN_OPACITY, MAX_OPACITY)
        val safeFontScale = fontScale.finiteOr(1f).coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
        val safeSpeed = speed.finiteOr(1f).coerceIn(MIN_SPEED, MAX_SPEED)
        val safeArea = areaFraction.finiteOr(DEFAULT_AREA_FRACTION).coerceIn(MIN_AREA_FRACTION, MAX_AREA_FRACTION)
        val safeMaxActive = maxActive.coerceIn(0, MAX_ACTIVE_LIMIT)
        val safeMaxSpawn = maxSpawnPerFrame.coerceIn(0, MAX_SPAWN_PER_FRAME_LIMIT)
        val safeMinWeight = minWeight.coerceAtLeast(0)
        val safeKeywords = normalizeList(blockedKeywords, DanmakuFilter.MAX_KEYWORDS)
        val safeRegex = normalizeList(blockedRegex, DanmakuFilter.MAX_REGEXES)
        val safeColors = normalizeSet(blockedColors, DanmakuFilter.MAX_BLOCKED_COLORS) { it and Danmaku.RGB_MASK }
        val safePools = normalizeSet(allowedPools, DanmakuFilter.MAX_ALLOWED_POOLS)
        if (safeOpacity == opacity &&
            safeFontScale == fontScale &&
            safeSpeed == speed &&
            safeArea == areaFraction &&
            safeMaxActive == maxActive &&
            safeMaxSpawn == maxSpawnPerFrame &&
            safeMinWeight == minWeight &&
            safeKeywords == blockedKeywords &&
            safeRegex == blockedRegex &&
            safeColors == blockedColors &&
            safePools == allowedPools
        ) {
            return this
        }
        return copy(
            opacity = safeOpacity,
            fontScale = safeFontScale,
            speed = safeSpeed,
            areaFraction = safeArea,
            minWeight = safeMinWeight,
            maxActive = safeMaxActive,
            maxSpawnPerFrame = safeMaxSpawn,
            blockedKeywords = safeKeywords,
            blockedRegex = safeRegex,
            blockedColors = safeColors,
            allowedPools = safePools,
        )
    }

    companion object {
        const val MIN_OPACITY = 0.2f
        const val MAX_OPACITY = 1f
        const val MIN_FONT_SCALE = 0.75f
        const val MAX_FONT_SCALE = 1.5f
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 1.5f
        const val MIN_AREA_FRACTION = 0.25f
        const val DEFAULT_AREA_FRACTION = 0.75f
        const val MAX_AREA_FRACTION = 1f
        const val DEFAULT_MAX_ACTIVE = 300
        const val DEFAULT_MAX_SPAWN_PER_FRAME = 64
        const val MAX_ACTIVE_LIMIT = 600
        const val MAX_SPAWN_PER_FRAME_LIMIT = 128

        val DEFAULT_BLOCKED_MODES: Set<DanmakuMode> = setOf(
            DanmakuMode.Advanced,
            DanmakuMode.Code,
            DanmakuMode.Bas,
        )
    }
}

private fun Float.finiteOr(default: Float): Float = if (isFinite()) this else default

private fun <T> normalizeList(values: Collection<T>, limit: Int): List<T> {
    val result = LinkedHashSet<T>(minOf(values.size, limit))
    for (value in values) {
        result.add(value)
        if (result.size >= limit) break
    }
    return result.toList()
}

private fun <T> normalizeSet(
    values: Collection<T>,
    limit: Int,
    transform: (T) -> T = { it },
): Set<T> {
    val result = LinkedHashSet<T>(minOf(values.size, limit))
    for (value in values) {
        result.add(transform(value))
        if (result.size >= limit) break
    }
    return result
}
