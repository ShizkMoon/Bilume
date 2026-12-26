package app.bilume.navigation

import app.bilume.AuthCleanupGate
import app.bilume.core.navigation.AnimeDetailRoute
import app.bilume.core.navigation.AnimeEmbyDetailRoute
import app.bilume.core.navigation.AnimeEmbyPlayerRoute
import app.bilume.core.navigation.AnimePlayerRoute
import app.bilume.core.navigation.AnimeRulesRoute
import app.bilume.core.navigation.FavoritesRoute
import app.bilume.core.navigation.LoginRoute
import app.bilume.core.navigation.MessageThreadRoute
import app.bilume.core.navigation.NavigationDestination
import app.bilume.core.navigation.RouteCodec
import app.bilume.core.navigation.VideoRoute
import app.bilume.core.auth.AuthState
import app.bilume.core.navigation.HomeRoute
import app.bilume.feature.bangumi.AnimePlayRequest
import app.bilume.feature.bangumi.EmbyPlayTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RouteCallbacksTest {
    private val bvid = "BV1xx411c7mD"

    @Test
    fun `video route accepts valid bvid and normalizes optional values`() {
        assertEquals(
            VideoRoute(bvid = bvid, cid = null, page = 1),
            safeVideoRoute(bvid, cid = 0L, page = 0),
        )
        assertEquals(
            VideoRoute(bvid = bvid, cid = 123L, page = 2),
            safeVideoRoute(bvid, cid = 123L, page = 2),
        )
        assertNull(safeVideoRoute("not-a-bvid"))
        assertNull(safeVideoRoute("BV123"))
    }

    @Test
    fun `message thread route keeps trimmed string session ids`() {
        assertEquals(MessageThreadRoute(sessionId = "42"), messageThreadRoute("42"))
        assertEquals(MessageThreadRoute(sessionId = "session-abc"), messageThreadRoute("  session-abc  "))
        assertEquals(MessageThreadRoute(sessionId = null), messageThreadRoute(""))
        assertEquals(MessageThreadRoute(sessionId = null), messageThreadRoute(null))
        assertNull(messageThreadRoute("bad id"))
        assertNull(messageThreadRoute("bad\u0001id"))
        assertNull(messageThreadRoute("a".repeat(129)))
    }

    @Test
    fun `favorites route accepts only valid folder media ids`() {
        assertEquals(FavoritesRoute(), safeFavoritesRoute(null))
        assertEquals(FavoritesRoute(mediaId = "88"), safeFavoritesRoute("88"))
        assertEquals(FavoritesRoute(mediaId = "9".repeat(128)), safeFavoritesRoute("9".repeat(128)))
        assertNull(safeFavoritesRoute(""))
        assertNull(safeFavoritesRoute(" 88"))
        assertNull(safeFavoritesRoute("88 "))
        assertNull(safeFavoritesRoute("8 8"))
        assertNull(safeFavoritesRoute("8\u00008"))
        assertNull(safeFavoritesRoute("9".repeat(129)))
    }

    @Test
    fun `logout cleanup gate ignores initial guest and clears after authenticated states`() {
        val gate = AuthCleanupGate()
        assertFalse(gate.onState(AuthState.Unknown))
        assertFalse(gate.onState(AuthState.Guest))
        assertFalse(gate.onState(AuthState.LoggedIn(mid = 1L, uname = "u")))
        assertFalse(gate.onState(AuthState.Refreshing))
        assertFalse(gate.onState(AuthState.LoggedIn(mid = 1L, uname = "u")))
        assertTrue(gate.onState(AuthState.Guest))
        assertFalse(gate.onState(AuthState.Guest))
        assertFalse(gate.onState(AuthState.Refreshing))
        assertTrue(gate.onState(AuthState.Guest))
    }

    @Test
    fun `short link request only accepts exact b23 tv codes`() {
        assertEquals("https://b23.tv/abc123", shortLinkRequestUrl("abc123"))
        assertNull(shortLinkRequestUrl("abc/def"))
        assertNull(shortLinkRequestUrl("abc?x=1"))
        assertNull(shortLinkRequestUrl("abc def"))
        assertNull(shortLinkRequestUrl(""))
    }

    @Test
    fun `resolved short link target only accepts www video routes`() {
        assertEquals(
            VideoRoute(bvid = bvid, page = 2),
            parseShortLinkRoute("https://www.bilibili.com/video/$bvid?p=2"),
        )
        assertNull(parseShortLinkRoute("https://m.bilibili.com/video/$bvid"))
        assertNull(parseShortLinkRoute("https://www.bilibili.com/bangumi/play/ep1"))
    }

    @Test
    fun `login returnTo uses route key for roots and codec for secondary routes`() {
        val video = VideoRoute(bvid = bvid, cid = 9L, page = 1)
        assertEquals("home", loginReturnTo(HomeRoute))
        assertEquals(RouteCodec.encode(video), loginReturnTo(video))
        assertNull(loginReturnTo(LoginRoute(returnTo = "home")))
        assertNull(loginReturnTo(null))
    }

    @Test
    fun `anime play request maps every field onto the player route`() {
        val request = AnimePlayRequest(
            subjectId = 42L,
            subjectTitle = "葬送的芙莉莲",
            episodeLabel = "第1话",
            episodeSort = 1.0,
            ruleId = "rule-1",
            ruleName = "示例源",
            matchedTitle = "葬送的芙莉莲 第1话",
            chapterTitle = "第1话",
            pageUrl = "https://example.com/play/1",
        )
        assertEquals(
            AnimePlayerRoute(
                subjectId = 42L,
                subjectTitle = "葬送的芙莉莲",
                episodeLabel = "第1话",
                episodeSort = 1.0,
                ruleId = "rule-1",
                ruleName = "示例源",
                matchedTitle = "葬送的芙莉莲 第1话",
                chapterTitle = "第1话",
                pageUrl = "https://example.com/play/1",
            ),
            animePlayerRoute(request),
        )
    }

    @Test
    fun `anime secondary routes round trip through the route codec`() {
        val routes = listOf(
            AnimeDetailRoute(bgmId = 42L),
            AnimeRulesRoute,
            animePlayerRoute(
                AnimePlayRequest(
                    subjectId = 42L,
                    subjectTitle = "葬送的芙莉莲",
                    episodeLabel = "第1话",
                    episodeSort = 1.0,
                    ruleId = "rule-1",
                    ruleName = "示例源",
                    matchedTitle = "葬送的芙莉莲 第1话",
                    chapterTitle = "第1话",
                    pageUrl = "https://example.com/play/1",
                ),
            ),
            AnimeEmbyDetailRoute(seriesId = "emby-series-01"),
            animeEmbyPlayerRoute(
                EmbyPlayTarget(
                    subjectId = 42L,
                    subjectTitle = "葬送的芙莉莲",
                    episodeLabel = "第1话",
                    episodeSort = 1.0,
                    seriesId = "emby-series-01",
                    episodeExternalId = "emby-episode-01",
                ),
            ),
        )
        routes.forEach { route ->
            assertEquals(route, RouteCodec.decode(RouteCodec.encode(route)))
            assertEquals(RouteCodec.encode(route), loginReturnTo(route))
            assertNull(NavigationDestination.fromRoute(route))
        }
    }

    @Test
    fun `emby detail route trims series id and rejects unusable input`() {
        assertEquals(
            AnimeEmbyDetailRoute(seriesId = "series-1"),
            embyDetailRoute("  series-1  "),
        )
        assertNull(embyDetailRoute(""))
        assertNull(embyDetailRoute("   "))
        assertNull(embyDetailRoute("bad id"))
        assertNull(embyDetailRoute("bad\u0001id"))
        assertNull(embyDetailRoute("a".repeat(129)))
    }

    @Test
    fun `emby play target maps every field onto the emby player route without headers`() {
        val target = EmbyPlayTarget(
            subjectId = 42L,
            subjectTitle = "葬送的芙莉莲",
            episodeLabel = "第2话",
            episodeSort = 2.5,
            seriesId = "emby-series-01",
            episodeExternalId = "emby-episode-02",
        )

        val route = animeEmbyPlayerRoute(target)

        assertEquals(
            AnimeEmbyPlayerRoute(
                subjectId = 42L,
                subjectTitle = "葬送的芙莉莲",
                episodeLabel = "第2话",
                episodeSort = 2.5,
                seriesId = "emby-series-01",
                episodeExternalId = "emby-episode-02",
            ),
            route,
        )
        assertTrue(!RouteCodec.encode(route).contains("Token"))
        assertTrue(!RouteCodec.encode(route).contains("apiKey"))
    }
}
