package app.bilume.core.navigation

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RouteCodecTest {
    private val bv = "BV1xx411c7mD"

    private val allRoutes: List<BilumeRoute> = listOf(
        HomeRoute,
        BangumiRoute,
        DynamicRoute,
        MessagesRoute,
        ProfileRoute,
        SearchRoute,
        VideoRoute(bv),
        VideoRoute(bvid = bv, cid = 123_456L, page = 2),
        BangumiDetailRoute(),
        BangumiDetailRoute(seasonId = 100L),
        BangumiDetailRoute(seasonId = 100L, epId = 200L),
        MessageThreadRoute(),
        MessageThreadRoute(sessionId = "42"),
        MessageThreadRoute(sessionId = "session_abc-09"),
        UserSpaceRoute(123_456L),
        UserRoute(654_321L),
        HistoryRoute,
        FavoritesRoute(),
        FavoritesRoute(mediaId = "9"),
        FavoritesRoute(mediaId = "folder_abc-09"),
        WatchLaterRoute,
        SettingsRoute,
        LoginRoute(),
        LoginRoute(returnTo = RouteKeys.VIDEO),
        LoginRoute(returnTo = RouteCodec.encode(VideoRoute(bv, cid = 7L, page = 2))),
    )

    @Test
    fun `every route round trips through RouteCodec`() {
        allRoutes.forEach { route ->
            val encoded = RouteCodec.encode(route)
            assertEquals(route, RouteCodec.decode(encoded), "round trip failed for $route: $encoded")
            assertEquals(route.routeKey, route.routeKey)
        }
    }

    @Test
    fun `serialized form uses stable route keys instead of class names`() {
        assertEquals("""{"type":"home"}""", RouteCodec.encode(HomeRoute))
        assertEquals("""{"type":"bangumi"}""", RouteCodec.encode(BangumiRoute))
        assertEquals("""{"type":"video","bvid":"$bv"}""", RouteCodec.encode(VideoRoute(bv)))
        assertEquals(
            """{"type":"video","bvid":"$bv","cid":42,"page":3}""",
            RouteCodec.encode(VideoRoute(bv, cid = 42L, page = 3)),
        )
        assertEquals(
            """{"type":"message_thread","sessionId":"42"}""",
            RouteCodec.encode(MessageThreadRoute(sessionId = "42")),
        )
        assertEquals(
            """{"type":"favorites","mediaId":"folder_9"}""",
            RouteCodec.encode(FavoritesRoute(mediaId = "folder_9")),
        )
        assertEquals(
            """{"type":"login","returnTo":"video"}""",
            RouteCodec.encode(LoginRoute(RouteKeys.VIDEO)),
        )
        assertFalse(RouteCodec.encode(HomeRoute).contains("app.bilume"))
    }

    @Test
    fun `route keys are unique and stable`() {
        assertEquals(15, RouteKeys.ALL.size)
        assertEquals(
            setOf(
                RouteKeys.HOME,
                RouteKeys.BANGUMI,
                RouteKeys.DYNAMIC,
                RouteKeys.MESSAGES,
                RouteKeys.PROFILE,
                RouteKeys.SEARCH,
                RouteKeys.VIDEO,
                RouteKeys.BANGUMI_DETAIL,
                RouteKeys.MESSAGE_THREAD,
                RouteKeys.USER_SPACE,
                RouteKeys.HISTORY,
                RouteKeys.FAVORITES,
                RouteKeys.WATCH_LATER,
                RouteKeys.SETTINGS,
                RouteKeys.LOGIN,
            ),
            RouteKeys.ALL,
        )
        allRoutes.map { it.routeKey }.forEach { assertTrue(it in RouteKeys.ALL) }
        assertEquals(5, allRoutes.take(5).map { it.routeKey }.toSet().size)
    }

    @Test
    fun `malformed and unknown payloads decode to null`() {
        val invalidPayloads = listOf(
            "",
            " ",
            "null",
            "[]",
            "{}",
            "{",
            """{"type":"home"} trailing""",
            """{"type":"unknown"}""",
            """{"type":"home","extra":1}""",
            """{"type":"video"}""",
            """{"type":"video","bvid":"not-a-bv"}""",
            """{"type":"video","bvid":"BV123"}""",
            """{"type":"video","bvid":"$bv","page":0}""",
            """{"type":"video","bvid":"$bv","page":1.5}""",
            """{"type":"video","bvid":"$bv","cid":-1}""",
            """{"type":"video","bvid":"$bv","cid":"abc"}""",
            """{"type":"user_space","mid":0}""",
            """{"type":"user_space","mid":-5}""",
            """{"type":"bangumi_detail","seasonId":0}""",
            """{"type":"bangumi_detail","epId":-1}""",
            """{"type":"message_thread","sessionId":0}""",
            """{"type":"message_thread","sessionId":""}""",
            """{"type":"message_thread","sessionId":" 42"}""",
            """{"type":"message_thread","sessionId":"42 "}""",
            """{"type":"message_thread","sessionId":"a b"}""",
            """{"type":"message_thread","sessionId":"42\n"}""",
            """{"type":"message_thread","sessionId":"${"a".repeat(129)}"}""",
            """{"type":"favorites","mediaId":0}""",
            """{"type":"favorites","mediaId":""}""",
            """{"type":"favorites","mediaId":" 9"}""",
            """{"type":"favorites","mediaId":"9 "}""",
            """{"type":"favorites","mediaId":"9\t"}""",
            """{"type":"favorites","mediaId":"${"9".repeat(129)}"}""",
            """{"type":"login","returnTo":"https://evil.example"}""",
            """{"type":"login","returnTo":"javascript:alert(1)"}""",
            """{"type":"login","returnTo":"bogus"}""",
            """{"type":"login","returnTo":"login"}""",
            """{"type":"login","returnTo":"{\"type\":\"login\"}"}""",
            """{"type":"home"}""".repeat(300),
        )
        invalidPayloads.forEach { payload ->
            assertNull(RouteCodec.decode(payload), "payload should be rejected: $payload")
        }
    }

    @Test
    fun `route constructors enforce invariants`() {
        assertFailsWith<IllegalArgumentException> { VideoRoute("BV123") }
        assertFailsWith<IllegalArgumentException> { VideoRoute(bv, cid = 0L) }
        assertFailsWith<IllegalArgumentException> { VideoRoute(bv, page = 0) }
        assertFailsWith<IllegalArgumentException> { UserSpaceRoute(0L) }
        assertFailsWith<IllegalArgumentException> { BangumiDetailRoute(seasonId = 0L) }
        assertFailsWith<IllegalArgumentException> { MessageThreadRoute(sessionId = "") }
        assertFailsWith<IllegalArgumentException> { MessageThreadRoute(sessionId = " 42") }
        assertFailsWith<IllegalArgumentException> { MessageThreadRoute(sessionId = "42 ") }
        assertFailsWith<IllegalArgumentException> { MessageThreadRoute(sessionId = "4 2") }
        assertFailsWith<IllegalArgumentException> { MessageThreadRoute(sessionId = "42\n") }
        assertFailsWith<IllegalArgumentException> { MessageThreadRoute(sessionId = "a".repeat(129)) }
        assertFailsWith<IllegalArgumentException> { FavoritesRoute(mediaId = "") }
        assertFailsWith<IllegalArgumentException> { FavoritesRoute(mediaId = " 9") }
        assertFailsWith<IllegalArgumentException> { FavoritesRoute(mediaId = "9 ") }
        assertFailsWith<IllegalArgumentException> { FavoritesRoute(mediaId = "9\u0000") }
        assertFailsWith<IllegalArgumentException> { FavoritesRoute(mediaId = "9".repeat(129)) }
        assertFailsWith<IllegalArgumentException> { LoginRoute("") }
        assertFailsWith<IllegalArgumentException> { LoginRoute("https://evil.example") }
        assertFailsWith<IllegalArgumentException> { LoginRoute("login") }
    }

    @Test
    fun `login returnTo accepts only internal route keys or encoded routes`() {
        val encoded = RouteCodec.encode(VideoRoute(bv, page = 2))
        val login = LoginRoute(returnTo = encoded)
        assertEquals(login, RouteCodec.decode(RouteCodec.encode(login)))

        assertFailsWith<IllegalArgumentException> { RouteCodec.encode(LoginRoute("bogus")) }
        assertFailsWith<IllegalArgumentException> { RouteCodec.encode(LoginRoute("/video/$bv")) }
        assertFailsWith<IllegalArgumentException> {
            RouteCodec.encode(LoginRoute(RouteCodec.encode(LoginRoute(RouteKeys.VIDEO))))
        }
    }

    @Test
    fun `back stack round trips when it starts at a root and has no later roots`() {
        val stack = listOf(
            HomeRoute,
            VideoRoute(bv, cid = 9L, page = 2),
            UserSpaceRoute(100L),
            FavoritesRoute(mediaId = "5"),
        )
        val encoded = RouteCodec.encodeStack(stack)
        assertEquals(stack, RouteCodec.decodeStack(encoded))
        assertEquals(listOf(ProfileRoute), RouteCodec.decodeStack(RouteCodec.encodeStack(listOf(ProfileRoute))))
    }

    @Test
    fun `invalid back stacks are rejected`() {
        assertNull(RouteCodec.decodeStack(""))
        assertNull(RouteCodec.decodeStack("[]"))
        assertNull(RouteCodec.decodeStack("{}"))
        assertNull(RouteCodec.decodeStack("""[{"type":"video","bvid":"$bv"}]"""))
        assertNull(RouteCodec.decodeStack("""[{"type":"home"},{"type":"profile"}]"""))
        assertNull(RouteCodec.decodeStack("""[{"type":"home"},{"type":"video","bvid":"bad"}]"""))
        assertNull(RouteCodec.decodeStack("""[{"type":"home"},{"type":"home"}]"""))
        assertNull(RouteCodec.decodeStack("[" + """{"type":"video","bvid":"$bv"},""".repeat(40) + """{"type":"home"}]"""))
        assertNull(RouteCodec.decodeStack("[".repeat(300)))

        assertFailsWith<IllegalArgumentException> { RouteCodec.encodeStack(emptyList()) }
        assertFailsWith<IllegalArgumentException> {
            RouteCodec.encodeStack(listOf(VideoRoute(bv)))
        }
        assertFailsWith<IllegalArgumentException> {
            RouteCodec.encodeStack(listOf(HomeRoute, VideoRoute(bv), ProfileRoute))
        }
    }

    @Test
    fun `route stack restores with fallback root`() {
        val saved = RouteCodec.encodeStack(listOf(BangumiRoute, BangumiDetailRoute(seasonId = 8L)))
        assertNotNull(RouteCodec.decodeStack(saved))
        assertEquals(
            listOf(BangumiRoute, BangumiDetailRoute(seasonId = 8L)),
            NavigationStack.restoreOrInitial(saved, NavigationDestination.PROFILE),
        )
        assertEquals(
            listOf(ProfileRoute),
            NavigationStack.restoreOrInitial(null, NavigationDestination.PROFILE),
        )
        assertEquals(
            listOf(ProfileRoute),
            NavigationStack.restoreOrInitial("corrupt", NavigationDestination.PROFILE),
        )
    }
}
