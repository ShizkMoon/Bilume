package app.bilume.core.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SubtitleTest {

    @Test
    fun `subtitle parser converts bilibili body cues to ms sorted by start`() {
        val json = """
            {
              "font_size": 0.4,
              "body": [
                {"from": 5.5, "to": 7.25, "content": "第二句", "location": 2},
                {"from": 0.0, "to": 1.5, "content": "第一句"},
                {"from": 8.0, "to": 9.0, "content": "   "},
                {"from": 3.0, "to": 2.0, "content": "倒置"},
                {"from": -1.0, "to": 1.0, "content": "负起点"}
              ]
            }
        """.trimIndent()

        val cues = SubtitleParser.parse(json)

        assertEquals(
            listOf(
                SubtitleCue(0L, 1_500L, "第一句"),
                SubtitleCue(5_500L, 7_250L, "第二句"),
            ),
            cues,
        )
        assertTrue(SubtitleParser.parse("").isEmpty())
        assertTrue(SubtitleParser.parse("not json").isEmpty())
        assertTrue(SubtitleParser.parse("{}").isEmpty())
        assertTrue(SubtitleParser.parse("{\"body\":\"bad\"}").isEmpty())
    }

    @Test
    fun `subtitle url normalizes protocol relative and http to https`() {
        assertEquals("https://i0.hdslb.com/bfs/subtitle/a.json", SubtitleParser.normalizeUrl("//i0.hdslb.com/bfs/subtitle/a.json"))
        assertEquals("https://i0.hdslb.com/bfs/subtitle/a.json", SubtitleParser.normalizeUrl("http://i0.hdslb.com/bfs/subtitle/a.json"))
        assertEquals("https://i0.hdslb.com/bfs/subtitle/a.json", SubtitleParser.normalizeUrl(" https://i0.hdslb.com/bfs/subtitle/a.json "))
    }

    @Test
    fun `subtitle controller is off by default and prefers zh-Hans zh-CN ai-zh then chinese then first`() {
        val controller = SubtitleController(
            initialTracks = listOf(
                track("en-US", "English"),
                track("zh-Hant", "中文（繁體）"),
                track("ai-zh", "中文（AI）"),
                track("zh-CN", "中文（中国）"),
            ),
        )

        assertFalse(controller.state.value.enabled)
        assertEquals("zh-CN", controller.state.value.selectedTrack?.lan)

        controller.setTracks(
            listOf(
                track("en-US", "English"),
                track("ai-zh", "中文（AI）"),
            ),
        )
        assertEquals("ai-zh", controller.state.value.selectedTrack?.lan)
        assertFalse(controller.state.value.enabled)

        controller.setTracks(listOf(track("ja-JP", "日本語"), track("en-US", "English")))
        assertEquals("ja-JP", controller.state.value.selectedTrack?.lan)

        controller.selectLanguage("en-US")
        assertTrue(controller.state.value.enabled)
        assertEquals("en-US", controller.state.value.selectedTrack?.lan)

        controller.selectLanguage(null)
        assertFalse(controller.state.value.enabled)
    }

    @Test
    fun `subtitle controller remembers language and falls back when missing`() {
        val controller = SubtitleController(
            initialTracks = listOf(track("en-US", "English"), track("zh-CN", "中文")),
        )
        controller.selectLanguage("en-US")
        controller.setTracks(listOf(track("zh-CN", "中文"), track("en-US", "English")))
        assertEquals("en-US", controller.state.value.selectedTrack?.lan)

        controller.setTracks(listOf(track("zh-CN", "中文"), track("zh-Hans", "中文（简）")))
        assertEquals("zh-Hans", controller.state.value.selectedTrack?.lan)
        assertTrue(controller.state.value.enabled)
    }

    @Test
    fun `subtitle controller binary searches cue boundaries and ignores stale language cues`() {
        val controller = SubtitleController(initialTracks = listOf(track("zh-CN", "中文")))
        controller.setEnabled(true)
        controller.setCuesJson(
            "zh-CN",
            """{"body":[{"from":1.0,"to":2.0,"content":"a"},{"from":3.0,"to":4.0,"content":"b"}]}""",
        )

        assertEquals("a", controller.cueAt(1_000L)?.content)
        assertEquals("a", controller.cueAt(1_999L)?.content)
        assertNull(controller.cueAt(2_000L))
        assertNull(controller.cueAt(2_999L))
        assertEquals("b", controller.cueAt(3_000L)?.content)
        assertEquals("b", controller.cueAt(3_500L)?.content)
        assertNull(controller.cueAt(4_000L))
        assertNull(controller.cueAt(0L))

        controller.setCues("en-US", listOf(SubtitleCue(0L, 10_000L, "stale")))
        assertEquals(2, controller.state.value.cues.size)

        controller.selectLanguage("zh-CN")
        assertEquals(2, controller.state.value.cues.size)
    }

    @Test
    fun `subtitle controller exposes availability and handles empty tracks`() {
        val controller = SubtitleController()
        assertFalse(controller.state.value.isAvailable)
        controller.setEnabled(true)
        assertFalse(controller.state.value.enabled)
        assertNull(controller.state.value.selectedTrack)

        controller.setTracks(listOf(track("zh-CN", "中文")))
        assertTrue(controller.state.value.isAvailable)
        assertNotNull(controller.state.value.selectedTrack)
    }

    private fun track(lan: String, lanDoc: String): SubtitleTrack = SubtitleTrack(
        id = lan.hashCode().toLong(),
        lan = lan,
        lanDoc = lanDoc,
        url = "//i0.hdslb.com/bfs/subtitle/$lan.json",
    )
}
