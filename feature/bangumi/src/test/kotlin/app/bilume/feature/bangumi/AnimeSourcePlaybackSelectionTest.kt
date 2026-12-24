package app.bilume.feature.bangumi

import app.bilume.core.data.anime.DANMAKU_PROVIDER_BILI
import app.bilume.core.data.anime.DANMAKU_PROVIDER_DANDANPLAY
import app.bilume.core.data.anime.DanmakuCandidate
import app.bilume.core.data.anime.EmbyPlayMediaType
import app.bilume.core.data.anime.EmbyPlayRequest
import app.bilume.core.player.PlayableMedia
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class AnimeSourcePlaybackSelectionTest {

    private fun biliCandidate(cid: Long, bvid: String = "BV1xx411c7mD") = DanmakuCandidate(
        cid = cid,
        bvid = bvid,
        title = "番剧 第1话",
        provider = DANMAKU_PROVIDER_BILI,
    )

    private fun dandanplayCandidate(episodeId: Long) = DanmakuCandidate(
        cid = 0L,
        bvid = "",
        title = "番剧 第1话",
        author = "弹弹play",
        score = 1.0,
        provider = DANMAKU_PROVIDER_DANDANPLAY,
        episodeId = episodeId,
    )

    @Test
    fun `danmaku candidate selection returns null for empty list`() {
        assertNull(selectDanmakuCandidate(emptyList()))
    }

    @Test
    fun `danmaku candidate selection defaults to first valid candidate preserving provider fields`() {
        val first = dandanplayCandidate(episodeId = 42L)
        val selected = selectDanmakuCandidate(listOf(first, biliCandidate(cid = 99L)))
        assertEquals(first, selected)
        assertEquals(DANMAKU_PROVIDER_DANDANPLAY, selected?.provider)
        assertEquals(42L, selected?.episodeId)
        assertEquals(0L, selected?.cid)
    }

    @Test
    fun `danmaku candidate selection skips candidates without usable identifiers`() {
        val invalidDandanplay = dandanplayCandidate(episodeId = 0L)
        val invalidBili = biliCandidate(cid = 0L)
        val validBili = biliCandidate(cid = 123L, bvid = "BV1ab411c7mD")

        assertEquals(
            validBili,
            selectDanmakuCandidate(listOf(invalidDandanplay, invalidBili, validBili)),
        )
        assertNull(selectDanmakuCandidate(listOf(invalidDandanplay, invalidBili)))
    }

    @Test
    fun `emby Hls request resolves to Hls media with headers intact`() {
        val headers = mapOf("X-Emby-Token" to "emby-key")
        val request = EmbyPlayRequest(
            url = "http://emby.local:8096/Videos/42/stream?Static=true&MediaSourceId=42",
            headers = headers,
            mediaType = EmbyPlayMediaType.Hls,
        )

        val media = assertIs<PlayableMedia.Hls>(resolveEmbyMedia(request))

        assertEquals(request.url, media.url)
        assertEquals(headers, media.headers)
    }

    @Test
    fun `emby progressive request resolves to progressive media with headers intact`() {
        val headers = mapOf("X-Emby-Token" to "emby-key")
        val request = EmbyPlayRequest(
            url = "http://emby.local:8096/Videos/42/stream?Static=true&MediaSourceId=42",
            headers = headers,
            mediaType = EmbyPlayMediaType.Progressive,
        )

        val media = assertIs<PlayableMedia.Progressive>(resolveEmbyMedia(request))

        assertEquals(request.url, media.videoUrl)
        assertNull(media.audioUrl)
        assertEquals(headers, media.headers)
    }
}
