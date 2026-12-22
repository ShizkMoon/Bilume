package app.bilume.core.danmaku

import java.io.ByteArrayOutputStream

/** 测试用手写 protobuf 编码器，产出固定二进制样本，不依赖真实网络数据。 */
internal class ProtoWriter {
    private val out = ByteArrayOutputStream(64)

    fun raw(bytes: ByteArray): ProtoWriter {
        out.write(bytes, 0, bytes.size)
        return this
    }

    fun rawByte(value: Int): ProtoWriter {
        out.write(value)
        return this
    }

    fun varint(value: Long): ProtoWriter {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return this
            }
            out.write((((v and 0x7FL) or 0x80L)).toInt())
            v = v ushr 7
        }
    }

    fun tag(field: Int, wire: Int): ProtoWriter = varint((field.toLong() shl 3) or wire.toLong())

    fun varintField(field: Int, value: Long): ProtoWriter = tag(field, WireType.VARINT).varint(value)

    fun fixed32Field(field: Int, value: Int): ProtoWriter = tag(field, WireType.FIXED32)
        .rawByte(value and 0xFF)
        .rawByte((value ushr 8) and 0xFF)
        .rawByte((value ushr 16) and 0xFF)
        .rawByte((value ushr 24) and 0xFF)

    fun fixed64Field(field: Int, value: Long): ProtoWriter {
        tag(field, WireType.FIXED64)
        for (shift in 0 until 8) {
            out.write(((value ushr (shift * 8)) and 0xFFL).toInt())
        }
        return this
    }

    fun bytesField(field: Int, bytes: ByteArray): ProtoWriter =
        tag(field, WireType.LENGTH_DELIMITED).varint(bytes.size.toLong()).raw(bytes)

    fun stringField(field: Int, value: String): ProtoWriter =
        bytesField(field, value.toByteArray(Charsets.UTF_8))

    fun toByteArray(): ByteArray = out.toByteArray()
}

/** 构造单条 `DanmakuElem` 的编码字节；null 字段不写入。 */
internal fun elemBytes(
    id: Long? = null,
    progress: Long? = null,
    mode: Long? = null,
    fontSize: Long? = null,
    color: Long? = null,
    midHash: String? = null,
    content: String? = null,
    ctime: Long? = null,
    weight: Long? = null,
    action: String? = null,
    pool: Long? = null,
    idStr: String? = null,
    attr: Long? = null,
    animStr: String? = null,
): ByteArray {
    val writer = ProtoWriter()
    if (id != null) writer.varintField(DanmakuProtoFields.ELEM_ID, id)
    if (progress != null) writer.varintField(DanmakuProtoFields.ELEM_PROGRESS, progress)
    if (mode != null) writer.varintField(DanmakuProtoFields.ELEM_MODE, mode)
    if (fontSize != null) writer.varintField(DanmakuProtoFields.ELEM_FONTSIZE, fontSize)
    if (color != null) writer.varintField(DanmakuProtoFields.ELEM_COLOR, color)
    if (midHash != null) writer.stringField(DanmakuProtoFields.ELEM_MID_HASH, midHash)
    if (content != null) writer.stringField(DanmakuProtoFields.ELEM_CONTENT, content)
    if (ctime != null) writer.varintField(DanmakuProtoFields.ELEM_CTIME, ctime)
    if (weight != null) writer.varintField(DanmakuProtoFields.ELEM_WEIGHT, weight)
    if (action != null) writer.stringField(DanmakuProtoFields.ELEM_ACTION, action)
    if (pool != null) writer.varintField(DanmakuProtoFields.ELEM_POOL, pool)
    if (idStr != null) writer.stringField(DanmakuProtoFields.ELEM_ID_STR, idStr)
    if (attr != null) writer.varintField(DanmakuProtoFields.ELEM_ATTR, attr)
    if (animStr != null) writer.stringField(DanmakuProtoFields.ELEM_ANIM_STR, animStr)
    return writer.toByteArray()
}

/** 构造 `DmSegMobileReply`（字段 1 重复 elems）。 */
internal fun segReplyBytes(vararg elems: ByteArray): ByteArray {
    val writer = ProtoWriter()
    for (elem in elems) {
        writer.bytesField(DanmakuProtoFields.SEGMENT_ELEMS, elem)
    }
    return writer.toByteArray()
}

/** 最简合法条目：给定 id 与进度，模式 1，内容 "a"。 */
internal fun simpleElem(id: Long, progress: Long): ByteArray =
    elemBytes(id = id, progress = progress, mode = 1, content = "a")

/** 构造测试弹幕对象。 */
internal fun testDanmaku(
    id: Long,
    progressMs: Int = 0,
    mode: DanmakuMode = DanmakuMode.Scroll,
    content: String = "弹幕$id",
    fontSizeSp: Int = 25,
    colorRgb: Int = 0xFFFFFF,
    weight: Int = 0,
    pool: Int = 0,
): Danmaku = Danmaku(
    id = id,
    progressMs = progressMs,
    mode = mode,
    content = content,
    fontSizeSp = fontSizeSp,
    colorRgb = colorRgb,
    weight = weight,
    pool = pool,
)

/** 宽度 = 字符数 × [charWidthPx]，行高 = ceil(1.3 × 字号) 的确定性测量替身。 */
internal class StubTextMeasurer(
    private val charWidthPx: Float = 10f,
) : DanmakuTextMeasurer {
    var widthCalls: Int = 0
        private set

    override fun measureWidthPx(content: String, fontSizePx: Float): Float {
        widthCalls++
        return content.length * charWidthPx
    }

    override fun measureHeightPx(fontSizePx: Float): Float = kotlin.math.ceil(fontSizePx * 1.3f)
}
