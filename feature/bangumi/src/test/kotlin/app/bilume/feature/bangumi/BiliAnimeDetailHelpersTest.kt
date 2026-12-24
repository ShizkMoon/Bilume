package app.bilume.feature.bangumi

import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSource
import app.bilume.core.model.AnimeSubject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliAnimeDetailHelpersTest {

    @Test
    fun `episode label formats numeric titles and falls back to sort`() {
        assertEquals(
            "第12话",
            biliEpisodeLabel(AnimeEpisode(id = 1, subjectId = 1, sort = 12.0, title = "12")),
        )
        assertEquals(
            "特别篇",
            biliEpisodeLabel(AnimeEpisode(id = 2, subjectId = 1, sort = 2.0, title = "特别篇")),
        )
        assertEquals(
            "第3话",
            biliEpisodeLabel(AnimeEpisode(id = 3, subjectId = 1, sort = 3.2, title = " ")),
        )
    }

    @Test
    fun `episode meta joins only present fields and playability requires bvid and cid`() {
        val playable = AnimeEpisode(
            id = 4,
            subjectId = 1,
            sort = 4.0,
            title = "4",
            bvid = "BV1xx411c7mD",
            cid = 9001,
            duration = "24:00",
            airDate = "2024-01-05",
            badge = "会员",
        )
        assertEquals("24:00 · 2024-01-05 · 会员", biliEpisodeMeta(playable))
        assertTrue(playable.playable)

        val noCid = playable.copy(bvid = "BV1", cid = 0)
        assertFalse(noCid.playable)
        val noBvid = playable.copy(bvid = " ", cid = 9001)
        assertFalse(noBvid.playable)
        assertEquals("24:00", biliEpisodeMeta(AnimeEpisode(id = 5, subjectId = 1, sort = 5.0, title = "", duration = "24:00")))
    }

    @Test
    fun `subject info line prefers score and index show then total`() {
        val base = AnimeSubject(
            id = 6,
            name = "Frieren",
            nameCn = "葬送的芙莉莲",
            source = AnimeSource.BILIBILI,
        )

        assertEquals("9.7 分 · 全28话", biliSubjectInfoLine(base.copy(rating = 9.7, indexShow = "全28话")))
        assertEquals("全 28 话", biliSubjectInfoLine(base.copy(totalEpisodes = 28)))
        assertEquals("9.7 分", biliSubjectInfoLine(base.copy(rating = 9.7, totalEpisodes = 28)))
        assertEquals("", biliSubjectInfoLine(base))
    }
}
