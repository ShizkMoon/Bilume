package app.bilume.feature.video

import app.bilume.core.player.SubtitleCue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleCuesTest {

    private fun cue(fromMs: Long, toMs: Long, text: String = "cue-$fromMs") =
        SubtitleCue(fromMs = fromMs, toMs = toMs, content = text)

    private fun indexOf(vararg cues: SubtitleCue) = SubtitleCueIndex(cues.toList())

    @Test
    fun `empty cue list returns null`() {
        assertNull(SubtitleCueIndex(emptyList()).cueAt(1_000L))
    }

    @Test
    fun `start is inclusive and end is exclusive`() {
        val first = cue(1_000L, 2_000L)
        val second = cue(2_000L, 3_000L)
        val index = indexOf(first, second)

        assertNull(index.cueAt(999L))
        assertEquals(first, index.cueAt(1_000L))
        assertEquals(first, index.cueAt(1_999L))
        assertEquals(second, index.cueAt(2_000L))
        assertEquals(second, index.cueAt(2_999L))
        assertNull(index.cueAt(3_000L))
    }

    @Test
    fun `gap between cues returns null`() {
        val first = cue(1_000L, 2_000L)
        val second = cue(5_000L, 6_000L)
        val index = indexOf(first, second)

        assertNull(index.cueAt(3_000L))
        assertNull(index.cueAt(4_999L))
        assertEquals(second, index.cueAt(5_000L))
    }

    @Test
    fun `overlapping cue does not hide an earlier longer cue`() {
        val long = cue(0L, 10_000L, "A")
        val short = cue(5_000L, 6_000L, "B")
        val index = indexOf(long, short)

        assertEquals(long, index.cueAt(4_999L))
        assertEquals(short, index.cueAt(5_000L))
        assertEquals(short, index.cueAt(5_999L))
        assertEquals(long, index.cueAt(6_000L))
        assertEquals(long, index.cueAt(7_000L))
        assertEquals(long, index.cueAt(9_999L))
        assertNull(index.cueAt(10_000L))
    }

    @Test
    fun `multiple overlapping cues prefer latest start and later entry on equal start`() {
        val long = cue(0L, 10_000L, "A")
        val short = cue(5_000L, 6_000L, "B")
        val medium = cue(5_000L, 9_000L, "D")
        val later = cue(7_000L, 8_000L, "C")
        val index = indexOf(long, short, medium, later)

        // 同一开始时间 B/D 都覆盖时取列表中靠后的 D。
        assertEquals(medium, index.cueAt(5_500L))
        // B 已结束，D 仍覆盖。
        assertEquals(medium, index.cueAt(6_500L))
        // A/D/C 都覆盖，取开始时间最晚的 C。
        assertEquals(later, index.cueAt(7_500L))
        // C 已结束，D 仍覆盖。
        assertEquals(medium, index.cueAt(8_500L))
        assertEquals(long, index.cueAt(9_500L))
        assertNull(index.cueAt(10_000L))
    }

    @Test
    fun `long cue survives many ended shorter cues`() {
        val long = cue(0L, 100_000L, "long")
        val shortCues = (0 until 2_000).map { i ->
            val start = 1_000L + i * 10L
            cue(start, start + 5L, "short-$i")
        }
        val index = SubtitleCueIndex(listOf(long) + shortCues)

        assertEquals(long, index.cueAt(50_000L))
        assertEquals(shortCues.last(), index.cueAt(1_000L + 1_999 * 10L + 1L))
        assertNull(index.cueAt(100_001L))
    }

    @Test
    fun `binary search locates cues in a large ordered list`() {
        val cues = (0 until 1_000).map { index ->
            val start = index * 1_000L
            cue(start, start + 900L, text = "line-$index")
        }
        val index = SubtitleCueIndex(cues)

        assertEquals("line-0", index.cueAt(0L)?.content)
        assertEquals("line-500", index.cueAt(500_500L)?.content)
        assertEquals("line-999", index.cueAt(999_899L)?.content)
        assertNull(index.cueAt(500_950L))
        assertNull(index.cueAt(1_000_000L))
    }

    @Test
    fun `cue flow emits current value immediately and updates while paused`() = runTest {
        val long = cue(0L, 10_000L, "A")
        val short = cue(5_000L, 6_000L, "B")
        val index = indexOf(long, short)
        val positions = MutableStateFlow(1_000L)
        val seen = mutableListOf<SubtitleCue?>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            subtitleCueFlow(index, positions).collect { cue -> seen += cue }
        }

        assertEquals(listOf(long), seen)
        positions.value = 5_500L
        positions.value = 5_800L
        positions.value = 7_000L
        assertEquals(listOf(long, short, long), seen)
        positions.value = 7_500L
        assertEquals(3, seen.size)
        job.cancel()
    }

    @Test
    fun `track change resolves cue at current position immediately`() {
        val chinese = indexOf(cue(0L, 10_000L, "中文"))
        val english = indexOf(cue(0L, 10_000L, "English"))
        val pausedAt = 2_500L

        assertEquals("中文", chinese.cueAt(pausedAt)?.content)
        assertEquals("English", english.cueAt(pausedAt)?.content)
        assertNull(SubtitleCueIndex(emptyList()).cueAt(pausedAt))
    }

    @Test
    fun `index matches brute force latest covering cue across generated overlaps`() {
        val random = Random(7)
        repeat(20) {
            val count = 1 + random.nextInt(40)
            var start = random.nextInt(0, 100)
            val cues = (0 until count).map { index ->
                start += random.nextInt(0, 30)
                val duration = random.nextInt(0, 200)
                cue(start.toLong(), (start + duration).toLong(), "c$index")
            }
            val index = SubtitleCueIndex(cues)
            val maxPosition = cues.last().fromMs + 220
            for (position in 0..maxPosition step 3) {
                val expected = cues
                    .withIndex()
                    .filter { (_, cue) -> cue.fromMs <= position && position < cue.toMs }
                    .maxByOrNull { it.index }
                    ?.value
                assertEquals("position=$position cues=$cues", expected, index.cueAt(position))
            }
        }
    }
}
