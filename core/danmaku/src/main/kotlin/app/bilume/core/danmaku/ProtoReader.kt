package app.bilume.core.danmaku

import java.nio.charset.StandardCharsets

/**
 * 手写 protobuf wire 读取器，只覆盖本引擎用到的四种 wire type。
 *
 * 每次读取前做边界检查；任何越界或结构错误以 [ProtoException] 表示，
 * 由 [DanmakuSegmentDecoder] 统一转换为 [DanmakuDecodeResult.Failure] 或丢弃当前条目。
 */
internal class ProtoReader(
    private val buffer: ByteArray,
    start: Int,
    private val end: Int,
) {
    private var position: Int = start

    val remaining: Int
        get() = end - position

    val hasRemaining: Boolean
        get() = position < end

    /** 读取 tag（字段号 << 3 | wire type）；字段号越界或为 0 判为结构错误。 */
    fun readTag(): Long {
        val tag = readVarint64()
        if (tag <= 0L) throw ProtoException(DanmakuDecodeError.Malformed)
        val fieldNumber = tag ushr 3
        if (fieldNumber == 0L || fieldNumber > MAX_FIELD_NUMBER) {
            throw ProtoException(DanmakuDecodeError.Malformed)
        }
        return tag
    }

    /** 读取 varint；最多 10 字节，第 10 字节只允许最低位，截断或溢出均判失败。 */
    fun readVarint64(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (position >= end) throw ProtoException(DanmakuDecodeError.Truncated)
            val byte = buffer[position++].toInt()
            if (shift == 63) {
                if ((byte and 0xFE) != 0) throw ProtoException(DanmakuDecodeError.Malformed)
                return result or ((byte and 0x01).toLong() shl 63)
            }
            result = result or ((byte and 0x7F).toLong() shl shift)
            if ((byte and 0x80) == 0) return result
            shift += 7
        }
    }

    /** 读取 length-delimited 字段的长度；负数、溢出或越过缓冲区末尾均判失败。 */
    fun readLength(): Int {
        val length = readVarint64()
        if (length < 0L || length > Int.MAX_VALUE.toLong()) throw ProtoException(DanmakuDecodeError.Malformed)
        val intLength = length.toInt()
        if (intLength > remaining) throw ProtoException(DanmakuDecodeError.Truncated)
        return intLength
    }

    /** 读取一个嵌套消息的只读切片。 */
    fun readSubReader(): ProtoReader {
        val length = readLength()
        val start = position
        position += length
        return ProtoReader(buffer, start, start + length)
    }

    /**
     * 读取 UTF-8 字符串。超过 [maxBytes] 时抛 [DanmakuDecodeError.Malformed]，由调用方丢弃条目。
     * 非法 UTF-8 字节由标准库替换为 U+FFFD，不抛异常。
     */
    fun readString(maxBytes: Int): String {
        val length = readLength()
        if (length > maxBytes) throw ProtoException(DanmakuDecodeError.Malformed)
        val value = String(buffer, position, length, StandardCharsets.UTF_8)
        position += length
        return value
    }

    /** 按 wire type 跳过一个字段；group（3/4）与其他非法 wire type 拒绝。 */
    fun skipField(wireType: Int) {
        when (wireType) {
            WireType.VARINT -> readVarint64()
            WireType.FIXED64 -> skip(8)
            WireType.LENGTH_DELIMITED -> skip(readLength())
            WireType.FIXED32 -> skip(4)
            else -> throw ProtoException(DanmakuDecodeError.UnsupportedWireType)
        }
    }

    private fun skip(count: Int) {
        if (count > remaining) throw ProtoException(DanmakuDecodeError.Truncated)
        position += count
    }

    private companion object {
        const val MAX_FIELD_NUMBER = (1L shl 29) - 1L
    }
}
