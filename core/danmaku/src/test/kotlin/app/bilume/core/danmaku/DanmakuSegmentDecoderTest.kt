package app.bilume.core.danmaku

import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DanmakuSegmentDecoderTest {

    private fun decodeSuccess(bytes: ByteArray, durationMs: Long = 0L, limits: DanmakuDecodeLimits = DanmakuDecodeLimits.Default): DanmakuDecodeResult.Success =
        assertIs<DanmakuDecodeResult.Success>(DanmakuSegmentDecoder.decode(bytes, durationMs, limits))

    private fun decodeFailure(bytes: ByteArray, durationMs: Long = 0L, limits: DanmakuDecodeLimits = DanmakuDecodeLimits.Default): DanmakuDecodeError =
        assertIs<DanmakuDecodeResult.Failure>(DanmakuSegmentDecoder.decode(bytes, durationMs, limits)).error

    @Test
    fun `empty input decodes to empty success`() {
        val result = decodeSuccess(ByteArray(0))
        assertTrue(result.items.isEmpty())
        assertEquals(0, result.droppedEntries)
    }

    @Test
    fun `full entry maps every field`() {
        val elem = elemBytes(
            id = 42L,
            progress = 1500L,
            mode = 1L,
            fontSize = 36L,
            color = 0xFF123456L,
            midHash = "abc123",
            content = "弹幕内容",
            ctime = 1_700_000_000L,
            weight = 5L,
            action = "send",
            pool = 0L,
            idStr = "42-str",
            attr = 8L,
            animStr = "[{\"type\":\"translate\"}]",
        )
        val result = decodeSuccess(segReplyBytes(elem))
        assertEquals(1, result.items.size)
        val item = result.items[0]
        assertEquals(42L, item.id)
        assertEquals(1500, item.progressMs)
        assertEquals(DanmakuMode.Scroll, item.mode)
        assertEquals(36, item.fontSizeSp)
        assertEquals(0x123456, item.colorRgb)
        assertEquals(0xFF123456.toInt(), item.colorArgb)
        assertEquals("abc123", item.midHash)
        assertEquals("弹幕内容", item.content)
        assertEquals(1_700_000_000L, item.ctimeSec)
        assertEquals(5, item.weight)
        assertEquals("send", item.action)
        assertEquals(0, item.pool)
        assertEquals("42-str", item.idStr)
        assertEquals(8, item.attr)
        assertEquals("[{\"type\":\"translate\"}]", item.animationJson)
        assertTrue(item.hasAnimation)
    }

    @Test
    fun `entry without optional fields uses defaults and null animation`() {
        val result = decodeSuccess(segReplyBytes(elemBytes(content = "hi")))
        val item = result.items.single()
        assertEquals(0L, item.id)
        assertEquals(0, item.progressMs)
        assertEquals(DanmakuMode.Unknown, item.mode)
        assertEquals(Danmaku.DEFAULT_FONT_SIZE_SP, item.fontSizeSp)
        assertEquals(0xFFFFFF, item.colorRgb)
        assertEquals(0, item.weight)
        assertEquals(0, item.pool)
        assertEquals("", item.midHash)
        assertEquals("", item.action)
        assertEquals("", item.idStr)
        assertEquals(null, item.animationJson)
        assertTrue(!item.hasAnimation)

        val emptyAnim = decodeSuccess(segReplyBytes(elemBytes(content = "hi", animStr = ""))).items.single()
        assertEquals(null, emptyAnim.animationJson)
    }

    @Test
    fun `mode values map to model and unknown values are preserved`() {
        val modes = listOf(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 0L, 10L, 100L, 0x1_0000_0001L)
        val expected = listOf(
            DanmakuMode.Scroll,
            DanmakuMode.Scroll,
            DanmakuMode.Scroll,
            DanmakuMode.Bottom,
            DanmakuMode.Top,
            DanmakuMode.Reverse,
            DanmakuMode.Advanced,
            DanmakuMode.Code,
            DanmakuMode.Bas,
            DanmakuMode.Unknown,
            DanmakuMode.Unknown,
            DanmakuMode.Unknown,
            DanmakuMode.Unknown,
        )
        val entries = modes.mapIndexed { index, mode ->
            elemBytes(id = index.toLong(), progress = index.toLong(), mode = mode, content = "m$index")
        }.toTypedArray()
        val items = decodeSuccess(segReplyBytes(*entries)).items
        assertEquals(modes.size, items.size)
        for (index in expected.indices) {
            assertEquals(expected[index], items[index].mode, "mode ${modes[index]}")
        }
    }

    @Test
    fun `items are sorted by progress then id`() {
        val payload = segReplyBytes(
            elemBytes(id = 9, progress = 500, mode = 1, content = "c"),
            elemBytes(id = 2, progress = 500, mode = 1, content = "a"),
            elemBytes(id = 7, progress = 100, mode = 5, content = "b"),
        )
        val items = decodeSuccess(payload).items
        assertEquals(listOf(7L, 2L, 9L), items.map { it.id })
        assertEquals(listOf(100, 500, 500), items.map { it.progressMs })
    }

    @Test
    fun `unknown fields are skipped at outer and entry level`() {
        val entryWriter = ProtoWriter()
        entryWriter.varintField(DanmakuProtoFields.ELEM_ID, 5L)
        entryWriter.varintField(DanmakuProtoFields.ELEM_PROGRESS, 10L)
        entryWriter.varintField(DanmakuProtoFields.ELEM_MODE, 1L)
        entryWriter.stringField(DanmakuProtoFields.ELEM_CONTENT, "ok")
        entryWriter.varintField(20, 123456789L)
        entryWriter.fixed64Field(21, -1L)
        entryWriter.fixed32Field(22, 0x12345678)
        entryWriter.stringField(23, "future-field")
        // 已知字段但 wire type 不匹配，按未知字段跳过。
        entryWriter.varintField(DanmakuProtoFields.ELEM_CONTENT, 77L)
        entryWriter.stringField(DanmakuProtoFields.ELEM_ID, "not-an-id")
        entryWriter.varintField(536870911, 1L)

        val outer = ProtoWriter()
        outer.varintField(2, 99L)
        outer.fixed64Field(3, 1L)
        outer.fixed32Field(4, 2)
        outer.stringField(5, "outer-unknown")
        outer.bytesField(DanmakuProtoFields.SEGMENT_ELEMS, entryWriter.toByteArray())
        outer.fixed32Field(6, 3)

        val result = decodeSuccess(outer.toByteArray())
        val item = result.items.single()
        assertEquals(5L, item.id)
        assertEquals(10, item.progressMs)
        assertEquals("ok", item.content)
        assertEquals(0, result.droppedEntries)
    }

    @Test
    fun `group and reserved wire types are rejected`() {
        for (wire in listOf(WireType.GROUP_START, 4, 6, 7)) {
            val outer = ProtoWriter().tag(2, wire).rawByte(0x00).toByteArray()
            assertEquals(DanmakuDecodeError.UnsupportedWireType, decodeFailure(outer), "outer wire $wire")
        }
        val entryWithGroup = ProtoWriter()
            .bytesField(
                DanmakuProtoFields.SEGMENT_ELEMS,
                ProtoWriter()
                    .varintField(DanmakuProtoFields.ELEM_ID, 1L)
                    .stringField(DanmakuProtoFields.ELEM_CONTENT, "x")
                    .tag(20, WireType.GROUP_START)
                    .rawByte(0x00)
                    .toByteArray(),
            )
            .toByteArray()
        assertEquals(DanmakuDecodeError.UnsupportedWireType, decodeFailure(entryWithGroup))
    }

    @Test
    fun `truncated inputs fail with truncated error`() {
        // 字段 1 varint 缺后续字节
        assertEquals(DanmakuDecodeError.Truncated, decodeFailure(byteArrayOf(0x08, 0x80.toByte())))
        // 长度前缀声明 5 字节但只剩 1 字节
        assertEquals(DanmakuDecodeError.Truncated, decodeFailure(byteArrayOf(0x0A, 0x05, 0x01)))
        // 嵌套条目内部截断
        val entry = elemBytes(id = 1, progress = 1, mode = 1, content = "abcdef")
        val full = segReplyBytes(entry)
        assertEquals(DanmakuDecodeError.Truncated, decodeFailure(full.copyOf(full.size - 1)))
        // 外层 fixed32 / fixed64 截断
        assertEquals(DanmakuDecodeError.Truncated, decodeFailure(byteArrayOf(0x15, 0x01, 0x02)))
        assertEquals(
            DanmakuDecodeError.Truncated,
            decodeFailure(byteArrayOf(0x11, 0x01, 0x02, 0x03)),
        )
        // 条目内未闭合的 length-delimited 字符串
        val truncatedString = ProtoWriter()
            .bytesField(
                DanmakuProtoFields.SEGMENT_ELEMS,
                byteArrayOf(
                    (DanmakuProtoFields.ELEM_CONTENT shl 3 or WireType.LENGTH_DELIMITED).toByte(),
                    0x10,
                    'a'.code.toByte(),
                ),
            )
            .toByteArray()
        // 字符串截断在条目内部：parseEntry 返回 null，整条丢弃，外层结构完整。
        val dropped = decodeSuccess(truncatedString)
        assertTrue(dropped.items.isEmpty())
        assertEquals(1, dropped.droppedEntries)
    }

    @Test
    fun `every proper prefix of a valid payload never throws`() {
        val payload = segReplyBytes(
            elemBytes(id = 1, progress = 10, mode = 1, fontSize = 25, color = 0xFF0000, content = "弹幕一"),
            elemBytes(id = 2, progress = 20, mode = 5, content = "second"),
        )
        for (length in 0 until payload.size) {
            val result = DanmakuSegmentDecoder.decode(payload.copyOf(length))
            assertTrue(result.items.size <= 2)
        }
        assertEquals(DanmakuDecodeError.Truncated, decodeFailure(payload.copyOf(payload.size - 1)))
    }

    @Test
    fun `malformed varints and tags fail with malformed`() {
        // 11 字节 varint（第 10 字节仍有后续位）
        val longVarint = ByteArray(11) { 0x80.toByte() } + byteArrayOf(0x01)
        assertEquals(DanmakuDecodeError.Malformed, decodeFailure(longVarint))
        // 第 10 字节含高位
        val overflow = ByteArray(9) { 0x80.toByte() } + byteArrayOf(0x02)
        assertEquals(DanmakuDecodeError.Malformed, decodeFailure(overflow))
        // tag 为 0
        assertEquals(DanmakuDecodeError.Malformed, decodeFailure(byteArrayOf(0x00)))
        // 字段号超过 2^29 - 1
        val tooBigField = ProtoWriter().tag(1 shl 29, WireType.VARINT).varint(1).toByteArray()
        assertEquals(DanmakuDecodeError.Malformed, decodeFailure(tooBigField))
        // 负数长度（uint64 全 1 后取负）
        val negativeLength = ProtoWriter()
            .tag(DanmakuProtoFields.SEGMENT_ELEMS, WireType.LENGTH_DELIMITED)
            .varint(-1L)
            .toByteArray()
        assertEquals(DanmakuDecodeError.Malformed, decodeFailure(negativeLength))
        // 长度超过 Int 范围
        val hugeLength = ProtoWriter()
            .tag(DanmakuProtoFields.SEGMENT_ELEMS, WireType.LENGTH_DELIMITED)
            .varint(0x8000_0000L)
            .toByteArray()
        assertEquals(DanmakuDecodeError.Malformed, decodeFailure(hugeLength))
    }

    @Test
    fun `raw size limit rejects whole segment`() {
        val payload = segReplyBytes(simpleElem(1, 0), simpleElem(2, 1))
        assertEquals(DanmakuDecodeError.TooLarge, decodeFailure(payload, limits = DanmakuDecodeLimits(maxRawBytes = payload.size - 1)))
        assertEquals(2, decodeSuccess(payload, limits = DanmakuDecodeLimits(maxRawBytes = payload.size)).items.size)
    }

    @Test
    fun `entry count over limit fails with too many entries`() {
        val three = segReplyBytes(simpleElem(1, 0), simpleElem(2, 1), simpleElem(3, 2))
        assertEquals(
            DanmakuDecodeError.TooManyEntries,
            decodeFailure(three, limits = DanmakuDecodeLimits(maxEntries = 2)),
        )
        assertEquals(3, decodeSuccess(three, limits = DanmakuDecodeLimits(maxEntries = 3)).items.size)

        val entries = Array(6000) { index -> simpleElem(index.toLong(), (index % 360000).toLong()) }
        val atLimit = decodeSuccess(segReplyBytes(*entries))
        assertEquals(6000, atLimit.items.size)

        val overLimit = Array(6001) { index -> simpleElem(index.toLong(), 0L) }
        assertEquals(DanmakuDecodeError.TooManyEntries, decodeFailure(segReplyBytes(*overLimit)))
    }

    @Test
    fun `oversized string drops only the offending entry`() {
        val limits = DanmakuDecodeLimits(maxStringBytes = 8)
        val payload = segReplyBytes(
            elemBytes(id = 1, progress = 1, mode = 1, content = "123456789"),
            elemBytes(id = 2, progress = 2, mode = 1, content = "12345678"),
        )
        val result = decodeSuccess(payload, limits = limits)
        assertEquals(listOf(2L), result.items.map { it.id })
        assertEquals(1, result.droppedEntries)

        val defaultLimit = DanmakuDecodeLimits.Default
        val atLimit = "a".repeat(defaultLimit.maxStringBytes)
        val overLimit = "a".repeat(defaultLimit.maxStringBytes + 1)
        val mixed = decodeSuccess(
            segReplyBytes(
                elemBytes(id = 1, progress = 1, mode = 1, content = atLimit),
                elemBytes(id = 2, progress = 2, mode = 1, content = overLimit),
            ),
        )
        assertEquals(listOf(1L), mixed.items.map { it.id })
        assertEquals(1, mixed.droppedEntries)
    }

    @Test
    fun `progress bounds are enforced`() {
        val duration = 60_000L
        val maxOk = duration + DanmakuDecodeLimits.Default.maxProgressOvershootMs
        val payload = segReplyBytes(
            elemBytes(id = 1, progress = duration, mode = 1, content = "at-duration"),
            elemBytes(id = 2, progress = maxOk, mode = 1, content = "at-max"),
            elemBytes(id = 3, progress = maxOk + 1, mode = 1, content = "over-max"),
            elemBytes(id = 4, progress = -1L, mode = 1, content = "negative"),
            elemBytes(id = 5, progress = 0x1_0000_0000L, mode = 1, content = "wrapped-32"),
            elemBytes(id = 6, progress = Long.MAX_VALUE, mode = 1, content = "huge"),
        )
        val result = decodeSuccess(payload, durationMs = duration)
        assertEquals(listOf(1L, 2L), result.items.map { it.id })
        assertEquals(4, result.droppedEntries)

        val defaultDuration = decodeSuccess(
            segReplyBytes(
                elemBytes(id = 7, progress = 3_600_000L, mode = 1, content = "ok"),
                elemBytes(id = 8, progress = 3_600_001L, mode = 1, content = "bad"),
            ),
        )
        assertEquals(listOf(7L), defaultDuration.items.map { it.id })
    }

    @Test
    fun `empty or missing content drops the entry`() {
        val payload = segReplyBytes(
            elemBytes(id = 1, progress = 0, mode = 1),
            elemBytes(id = 2, progress = 1, mode = 1, content = ""),
            elemBytes(id = 3, progress = 2, mode = 1, content = "ok"),
        )
        val result = decodeSuccess(payload)
        assertEquals(listOf(3L), result.items.map { it.id })
        assertEquals(2, result.droppedEntries)
    }

    @Test
    fun `invalid utf8 is replaced without failing`() {
        val badContent = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 'a'.code.toByte(), 0xC3.toByte())
        val entry = ProtoWriter()
            .varintField(DanmakuProtoFields.ELEM_ID, 1L)
            .varintField(DanmakuProtoFields.ELEM_PROGRESS, 5L)
            .varintField(DanmakuProtoFields.ELEM_MODE, 1L)
            .bytesField(DanmakuProtoFields.ELEM_CONTENT, badContent)
            .toByteArray()
        val item = decodeSuccess(segReplyBytes(entry)).items.single()
        assertTrue(item.content.contains('\uFFFD'))
        assertTrue(item.content.contains('a'))
        assertEquals(1L, item.id)
    }

    @Test
    fun `nonzero varint fields above int range are clamped safely`() {
        val payload = segReplyBytes(
            elemBytes(
                id = 1,
                progress = 10,
                mode = 1,
                weight = -1L,
                pool = 0x8000_0000L,
                attr = -5L,
                content = "x",
            ),
        )
        val item = decodeSuccess(payload).items.single()
        assertEquals(0, item.weight)
        assertEquals(Int.MAX_VALUE, item.pool)
        assertEquals(0, item.attr)
    }

    @Test
    fun `decodeOrEmpty returns empty list on failure and items on success`() {
        assertTrue(DanmakuSegmentDecoder.decodeOrEmpty(byteArrayOf(0x00)).isEmpty())
        val items = DanmakuSegmentDecoder.decodeOrEmpty(segReplyBytes(simpleElem(1, 0)))
        assertEquals(1, items.size)
    }

    @Test
    fun `mutated and random byte arrays never throw`() {
        val random = Random(20240612L)
        val base = segReplyBytes(
            elemBytes(
                id = 11,
                progress = 120,
                mode = 1,
                fontSize = 25,
                color = 0x00FF00,
                midHash = "hash",
                content = "基础弹幕",
                ctime = 1_700_000_000L,
                weight = 3,
                action = "send",
                pool = 0,
                idStr = "11",
                attr = 0,
                animStr = "{}",
            ),
            elemBytes(id = 12, progress = 300, mode = 5, content = "second"),
        )

        for (iteration in 0 until 1500) {
            val mutated = base.copyOf()
            val flips = 1 + random.nextInt(3)
            repeat(flips) {
                mutated[random.nextInt(mutated.size)] = random.nextInt(256).toByte()
            }
            val cut = if (random.nextBoolean()) random.nextInt(mutated.size + 1) else mutated.size
            val candidate = if (cut == mutated.size) mutated else mutated.copyOf(cut)
            val result = DanmakuSegmentDecoder.decode(candidate)
            assertTrue(result.items.size <= 2)
        }

        for (iteration in 0 until 500) {
            val bytes = ByteArray(random.nextInt(80)) { random.nextInt(256).toByte() }
            val result = DanmakuSegmentDecoder.decode(bytes)
            assertTrue(result.items.size <= 6000)
        }
    }
}
