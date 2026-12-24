package app.bilume.core.danmaku

/**
 * 弹幕协议常量（docs/danmaku-engine.md §3）。
 *
 * `segment_index` 起始值社区文档存在 0/1 两种说法，统一由 [SEGMENT_BASE] 决定；
 * 当前取 1，真机抓包验证（ticket T12）后只改这一处。
 */
object DanmakuProtocolConfig {
    /** 时间轴分段长度：6 分钟。 */
    const val SEGMENT_DURATION_MS: Long = 360_000L

    /** 请求参数 `segment_index` 的起始值，待真机样本确认。 */
    const val SEGMENT_BASE: Int = 1

    /** 单段最多条目数；解码超过该值判为异常包。 */
    const val MAX_SEGMENT_ENTRIES: Int = 6000

    /** 单段响应原始字节上限（8MB）。 */
    const val MAX_RAW_SEGMENT_BYTES: Int = 8 * 1024 * 1024

    /** 单个字符串字段上限（32KB）。 */
    const val MAX_STRING_BYTES: Int = 32 * 1024

    /** 显示层单条弹幕最大码点数；超出部分在入队前裁剪，仅影响测量与绘制。 */
    const val MAX_DISPLAY_CODE_POINTS: Int = 200

    /** 分段内存 LRU 容量（段数）。 */
    const val SEGMENT_LRU_CAPACITY: Int = 8

    /** 同时拉取的分段请求上限。 */
    const val MAX_CONCURRENT_REQUESTS: Int = 2

    /** 当前段剩余不足该值时预取下一段。 */
    const val PREFETCH_NEXT_REMAINING_MS: Long = 90_000L

    /** 倍速播放时提前多取一段的阈值。 */
    const val PREFETCH_SECOND_REMAINING_MS: Long = 20_000L

    /** 触发“再多取一段”的播放倍率阈值。 */
    const val FAST_PLAYBACK_SPEED: Float = 1.5f

    /** 总段数 = ceil(durationMs / SEGMENT_DURATION_MS)；durationMs <= 0 时为 0。 */
    fun segmentCount(durationMs: Long): Int {
        if (durationMs <= 0L) return 0
        return ((durationMs - 1L) / SEGMENT_DURATION_MS + 1L).toInt()
    }

    /** 给定播放位置（ms）所在的分段序号；负值按 0 处理。 */
    fun segmentIndexAt(positionMs: Long): Int = (positionMs.coerceAtLeast(0L) / SEGMENT_DURATION_MS).toInt()
}

/** `DmSegMobileReply` 与 `DanmakuElem` 的字段号（手写解码，零依赖）。 */
object DanmakuProtoFields {
    /** DmSegMobileReply.elems，repeated DanmakuElem，wire type 2。 */
    const val SEGMENT_ELEMS = 1

    const val ELEM_ID = 1
    const val ELEM_PROGRESS = 2
    const val ELEM_MODE = 3
    const val ELEM_FONTSIZE = 4
    const val ELEM_COLOR = 5
    const val ELEM_MID_HASH = 6
    const val ELEM_CONTENT = 7
    const val ELEM_CTIME = 8
    const val ELEM_WEIGHT = 9
    const val ELEM_ACTION = 10
    const val ELEM_POOL = 11
    const val ELEM_ID_STR = 12
    const val ELEM_ATTR = 13
    const val ELEM_ANIM_STR = 14
}

/** protobuf wire type。3、4（group）与 6、7 非法，解码时拒绝该段。 */
internal object WireType {
    const val VARINT = 0
    const val FIXED64 = 1
    const val LENGTH_DELIMITED = 2
    const val GROUP_START = 3
    const val GROUP_END = 4
    const val FIXED32 = 5
}
