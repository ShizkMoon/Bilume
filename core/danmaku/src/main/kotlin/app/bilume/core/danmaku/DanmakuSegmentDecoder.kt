package app.bilume.core.danmaku

/**
 * 解码失败分类，返回给调用方映射到错误提示或调试日志。
 */
enum class DanmakuDecodeError {
    /** 原始字节数超过上限（默认 8MB），整段拒绝。 */
    TooLarge,

    /** 字段或长度越过了缓冲区末尾，整段拒绝。 */
    Truncated,

    /** 出现 wire type 3/4（group）或 6/7，整段拒绝。 */
    UnsupportedWireType,

    /** 条目数超过单段上限（默认 6000），整段拒绝。 */
    TooManyEntries,

    /** 结构错误：字段号非法、varint 超过 10 字节、长度溢出等。 */
    Malformed,
}

/** 解码限制；测试可缩小上限来覆盖边界分支。 */
data class DanmakuDecodeLimits(
    val maxRawBytes: Int = DanmakuProtocolConfig.MAX_RAW_SEGMENT_BYTES,
    val maxStringBytes: Int = DanmakuProtocolConfig.MAX_STRING_BYTES,
    val maxEntries: Int = DanmakuProtocolConfig.MAX_SEGMENT_ENTRIES,
    /** progress 允许超过时长上限的余量（默认 60 分钟）。 */
    val maxProgressOvershootMs: Long = 60L * 60L * 1000L,
) {
    companion object {
        val Default: DanmakuDecodeLimits = DanmakuDecodeLimits()
    }
}

/** 解码结果：成功携带排序后的条目，失败携带明确错误分类。 */
sealed interface DanmakuDecodeResult {
    val items: List<Danmaku>

    /** 解码成功；[droppedEntries] 为因字段非法或超长被丢弃的条目数。 */
    data class Success(
        override val items: List<Danmaku>,
        val droppedEntries: Int = 0,
    ) : DanmakuDecodeResult

    /** 解码失败，整段不可用；[error] 给出原因。 */
    data class Failure(
        val error: DanmakuDecodeError,
    ) : DanmakuDecodeResult {
        override val items: List<Danmaku>
            get() = emptyList()
    }
}

/**
 * 手写 protobuf 解码器（docs/danmaku-engine.md §3.2），零运行时依赖。
 *
 * 支持 wire type 0/1/2/5；未知字段按 wire type 跳过；group（3/4）拒绝整段。
 * 所有读取都做边界检查，非法输入只返回 [DanmakuDecodeResult.Failure] 或丢弃单条，
 * 不会抛出到调用方。输出按 `(progressMs, id)` 升序。
 */
object DanmakuSegmentDecoder {

    /**
     * 解码 `DmSegMobileReply`。
     *
     * @param bytes 响应原始字节。
     * @param durationMs 视频时长（ms），用于 progress 越界判定；未知时传 0。
     * @param limits 字节、字符串、条目数上限。
     */
    fun decode(
        bytes: ByteArray,
        durationMs: Long = 0L,
        limits: DanmakuDecodeLimits = DanmakuDecodeLimits.Default,
    ): DanmakuDecodeResult {
        if (bytes.size > limits.maxRawBytes) return DanmakuDecodeResult.Failure(DanmakuDecodeError.TooLarge)
        if (bytes.isEmpty()) return DanmakuDecodeResult.Success(emptyList())

        val maxProgress = progressLimit(durationMs, limits)
        val reader = ProtoReader(bytes, 0, bytes.size)
        val result = ArrayList<Danmaku>(minOf(64, limits.maxEntries))
        var dropped = 0
        var seenEntries = 0

        try {
            while (reader.hasRemaining) {
                val tag = reader.readTag()
                if (tag == 0L) return DanmakuDecodeResult.Failure(DanmakuDecodeError.Malformed)
                val fieldNumber = (tag ushr 3).toInt()
                val wireType = (tag and 0x7).toInt()
                if (fieldNumber <= 0) return DanmakuDecodeResult.Failure(DanmakuDecodeError.Malformed)
                if (wireType != WireType.VARINT &&
                    wireType != WireType.FIXED64 &&
                    wireType != WireType.LENGTH_DELIMITED &&
                    wireType != WireType.FIXED32
                ) {
                    return DanmakuDecodeResult.Failure(DanmakuDecodeError.UnsupportedWireType)
                }
                if (fieldNumber == DanmakuProtoFields.SEGMENT_ELEMS && wireType == WireType.LENGTH_DELIMITED) {
                    seenEntries++
                    if (seenEntries > limits.maxEntries) {
                        return DanmakuDecodeResult.Failure(DanmakuDecodeError.TooManyEntries)
                    }
                    val entryReader = reader.readSubReader()
                    val parsed = parseEntry(entryReader, maxProgress, limits)
                    if (parsed != null) {
                        result.add(parsed)
                    } else {
                        dropped++
                    }
                } else {
                    reader.skipField(wireType)
                }
            }
        } catch (e: ProtoException) {
            return DanmakuDecodeResult.Failure(e.error)
        }

        result.sortWith(DANMAKU_ORDER)
        return DanmakuDecodeResult.Success(result, dropped)
    }

    /** 解码并只返回条目；失败时返回空列表。 */
    fun decodeOrEmpty(
        bytes: ByteArray,
        durationMs: Long = 0L,
        limits: DanmakuDecodeLimits = DanmakuDecodeLimits.Default,
    ): List<Danmaku> = (decode(bytes, durationMs, limits) as? DanmakuDecodeResult.Success)?.items ?: emptyList()

    private fun progressLimit(durationMs: Long, limits: DanmakuDecodeLimits): Long {
        val base = durationMs.coerceAtLeast(0L)
        val overshoot = limits.maxProgressOvershootMs.coerceAtLeast(0L)
        val sum = base + overshoot
        return if (sum < 0L) Long.MAX_VALUE else sum
    }

    /**
     * 解析单条 `DanmakuElem`。
     *
     * @return 合法条目；字段非法、字符串超长或进度越界时返回 null（丢弃该条，不影响其他条目）。
     */
    private fun parseEntry(
        reader: ProtoReader,
        maxProgressMs: Long,
        limits: DanmakuDecodeLimits,
    ): Danmaku? {
        var id = 0L
        var progress = 0
        var progressValid = true
        var mode = DanmakuMode.Unknown
        var fontSize = Danmaku.DEFAULT_FONT_SIZE_SP
        var color = Danmaku.DEFAULT_COLOR_RGB
        var midHash = ""
        var content = ""
        var ctime = 0L
        var weight = 0
        var action = ""
        var pool = 0
        var idStr = ""
        var attr = 0
        var animStr = ""

        try {
            while (reader.hasRemaining) {
                val tag = reader.readTag()
                if (tag == 0L) throw ProtoException(DanmakuDecodeError.Malformed)
                val fieldNumber = (tag ushr 3).toInt()
                val wireType = (tag and 0x7).toInt()
                if (fieldNumber <= 0) throw ProtoException(DanmakuDecodeError.Malformed)
                if (wireType != WireType.VARINT &&
                    wireType != WireType.FIXED64 &&
                    wireType != WireType.LENGTH_DELIMITED &&
                    wireType != WireType.FIXED32
                ) {
                    throw ProtoException(DanmakuDecodeError.UnsupportedWireType)
                }
                when {
                    fieldNumber == DanmakuProtoFields.ELEM_ID && wireType == WireType.VARINT ->
                        id = reader.readVarint64()
                    fieldNumber == DanmakuProtoFields.ELEM_PROGRESS && wireType == WireType.VARINT -> {
                        val raw = reader.readVarint64()
                        if (raw < 0L || raw > maxProgressMs) {
                            progressValid = false
                        } else {
                            progress = raw.toInt()
                        }
                    }
                    fieldNumber == DanmakuProtoFields.ELEM_MODE && wireType == WireType.VARINT -> {
                        val raw = reader.readVarint64()
                        mode = if (raw in 1L..9L) DanmakuMode.fromProto(raw.toInt()) else DanmakuMode.Unknown
                    }
                    fieldNumber == DanmakuProtoFields.ELEM_FONTSIZE && wireType == WireType.VARINT ->
                        fontSize = reader.readVarint64().toInt()
                    fieldNumber == DanmakuProtoFields.ELEM_COLOR && wireType == WireType.VARINT ->
                        color = reader.readVarint64().toInt() and Danmaku.RGB_MASK
                    fieldNumber == DanmakuProtoFields.ELEM_MID_HASH && wireType == WireType.LENGTH_DELIMITED ->
                        midHash = reader.readString(limits.maxStringBytes)
                    fieldNumber == DanmakuProtoFields.ELEM_CONTENT && wireType == WireType.LENGTH_DELIMITED ->
                        content = reader.readString(limits.maxStringBytes)
                    fieldNumber == DanmakuProtoFields.ELEM_CTIME && wireType == WireType.VARINT ->
                        ctime = reader.readVarint64()
                    fieldNumber == DanmakuProtoFields.ELEM_WEIGHT && wireType == WireType.VARINT ->
                        weight = clampToInt(reader.readVarint64())
                    fieldNumber == DanmakuProtoFields.ELEM_ACTION && wireType == WireType.LENGTH_DELIMITED ->
                        action = reader.readString(limits.maxStringBytes)
                    fieldNumber == DanmakuProtoFields.ELEM_POOL && wireType == WireType.VARINT ->
                        pool = clampToInt(reader.readVarint64())
                    fieldNumber == DanmakuProtoFields.ELEM_ID_STR && wireType == WireType.LENGTH_DELIMITED ->
                        idStr = reader.readString(limits.maxStringBytes)
                    fieldNumber == DanmakuProtoFields.ELEM_ATTR && wireType == WireType.VARINT ->
                        attr = clampToInt(reader.readVarint64())
                    fieldNumber == DanmakuProtoFields.ELEM_ANIM_STR && wireType == WireType.LENGTH_DELIMITED ->
                        animStr = reader.readString(limits.maxStringBytes)
                    else -> reader.skipField(wireType)
                }
            }
        } catch (e: ProtoException) {
            if (e.error == DanmakuDecodeError.UnsupportedWireType) throw e
            return null
        }

        if (content.isEmpty()) return null
        if (!progressValid || progress < 0 || progress.toLong() > maxProgressMs) return null

        return Danmaku(
            id = id,
            progressMs = progress,
            mode = mode,
            content = content,
            fontSizeSp = fontSize,
            colorRgb = color,
            weight = weight,
            pool = pool,
            attr = attr,
            midHash = midHash,
            ctimeSec = ctime,
            action = action,
            idStr = idStr,
            animationJson = animStr.ifEmpty { null },
        )
    }

    /** 把无符号 varint 夹到 Int 范围；负值（超过 2^63）夹到 0。 */
    private fun clampToInt(raw: Long): Int = when {
        raw < 0L -> 0
        raw > Int.MAX_VALUE.toLong() -> Int.MAX_VALUE
        else -> raw.toInt()
    }

    internal val DANMAKU_ORDER: Comparator<Danmaku> =
        compareBy<Danmaku> { it.progressMs }.thenBy { it.id }
}

/** 内部解码控制流异常：关闭栈回溯，出错路径不产生额外开销。 */
internal class ProtoException(val error: DanmakuDecodeError) : RuntimeException(error.name) {
    override fun fillInStackTrace(): Throwable = this
}
