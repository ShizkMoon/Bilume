package app.bilume.core.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavigationStackTest {
    private val bv = "BV1xx411c7mD"
    private val video = VideoRoute(bv, page = 2)

    @Test
    fun `initial stack is the requested root`() {
        assertEquals(listOf(HomeRoute), NavigationStack.initial())
        assertEquals(listOf(ProfileRoute), NavigationStack.initial(NavigationDestination.PROFILE))
        assertEquals(5, NavigationDestination.entries.size)
    }

    @Test
    fun `root destinations expose stable icon and label contracts`() {
        assertEquals(
            listOf(
                NavigationDestination.HOME,
                NavigationDestination.BANGUMI,
                NavigationDestination.DYNAMIC,
                NavigationDestination.MESSAGES,
                NavigationDestination.PROFILE,
            ),
            NavigationDestination.entries,
        )
        assertEquals(
            listOf("Home", "OndemandVideo", "Explore", "Chat", "Person"),
            NavigationDestination.entries.map { it.iconKey },
        )
        assertEquals(
            listOf("nav_home", "nav_bangumi", "nav_dynamic", "nav_messages", "nav_profile"),
            NavigationDestination.entries.map { it.labelKey },
        )
        assertEquals(
            listOf(HomeRoute, BangumiRoute, DynamicRoute, MessagesRoute, ProfileRoute),
            NavigationDestination.entries.map { it.route },
        )
        assertTrue(NavigationDestination.MESSAGES in NavigationDestination.entries)
        assertEquals(
            listOf(
                NavigationDestination.HOME,
                NavigationDestination.BANGUMI,
                NavigationDestination.DYNAMIC,
                NavigationDestination.PROFILE,
            ),
            NavigationDestination.navigationEntries,
        )
        assertEquals(
            listOf("nav_home", "nav_bangumi", "nav_dynamic", "nav_profile"),
            NavigationDestination.navigationEntries.map { it.labelKey },
        )
        assertFalse(NavigationDestination.MESSAGES in NavigationDestination.navigationEntries)
        NavigationDestination.entries.forEach { destination ->
            assertEquals(destination, NavigationDestination.fromRoute(destination.route))
            assertEquals(destination, NavigationDestination.fromRouteKey(destination.routeKey))
            assertEquals(destination.routeKey, destination.route.routeKey)
        }
        assertNull(NavigationDestination.fromRoute(video))
        assertNull(NavigationDestination.fromRoute(null))
        assertNull(NavigationDestination.fromRouteKey("video"))
        assertEquals(NavigationDestination.HOME, NavigationDestination.DEFAULT)
    }

    @Test
    fun `isValid enforces root-first and single-root invariants`() {
        assertTrue(NavigationStack.isValid(listOf(HomeRoute)))
        assertTrue(NavigationStack.isValid(listOf(HomeRoute, video, UserSpaceRoute(1L))))
        assertTrue(NavigationStack.isValid(listOf(ProfileRoute, SettingsRoute)))

        assertFalse(NavigationStack.isValid(emptyList()))
        assertFalse(NavigationStack.isValid(listOf(video)))
        assertFalse(NavigationStack.isValid(listOf(HomeRoute, ProfileRoute)))
        assertFalse(NavigationStack.isValid(listOf(HomeRoute, HomeRoute)))
        assertFalse(
            NavigationStack.isValid(
                listOf(HomeRoute) + List(NavigationStack.MAX_DEPTH) { UserSpaceRoute(it + 1L) },
            ),
        )
    }

    @Test
    fun `navigate pushes secondary destinations and applies single top`() {
        val home = NavigationStack.initial()
        val pushed = NavigationStack.navigate(home, video)
        assertEquals(listOf(HomeRoute, video), pushed)

        val again = NavigationStack.navigate(pushed, video)
        assertEquals(pushed, again)

        val user = NavigationStack.navigate(pushed, UserSpaceRoute(5L))
        assertEquals(listOf(HomeRoute, video, UserSpaceRoute(5L)), user)

        val reentered = NavigationStack.navigate(user, video)
        assertEquals(listOf(HomeRoute, video, UserSpaceRoute(5L), video), reentered)
    }

    @Test
    fun `navigate to a root switches root and clears secondary destinations`() {
        val deep = listOf(HomeRoute, video, UserSpaceRoute(5L))
        assertEquals(
            listOf(ProfileRoute),
            NavigationStack.navigate(deep, ProfileRoute),
        )
        assertEquals(
            listOf(BangumiRoute),
            NavigationStack.switchRoot(deep, NavigationDestination.BANGUMI),
        )
        assertEquals(
            listOf(DynamicRoute),
            NavigationStack.switchRoot(NavigationDestination.DYNAMIC),
        )
        assertEquals(
            listOf(MessagesRoute),
            NavigationStack.navigate(listOf(MessagesRoute), MessagesRoute),
        )
    }

    @Test
    fun `navigate from an invalid or empty stack normalizes to home`() {
        assertEquals(
            listOf(HomeRoute, video),
            NavigationStack.navigate(emptyList(), video),
        )
        assertEquals(
            listOf(HomeRoute, search),
            NavigationStack.navigate(listOf(SearchRoute), search),
        )
        assertEquals(
            listOf(HomeRoute, video),
            NavigationStack.navigate(listOf(HomeRoute, video, ProfileRoute, SettingsRoute), video),
        )
    }

    private val search = SearchRoute

    @Test
    fun `navigate enforces the maximum depth`() {
        val full = listOf(HomeRoute) + List(NavigationStack.MAX_DEPTH - 1) { UserSpaceRoute(it + 1L) }
        assertEquals(full, NavigationStack.navigate(full, UserSpaceRoute(999L)))
    }

    @Test
    fun `pop never removes the root`() {
        val root = listOf(HomeRoute)
        assertEquals(root, NavigationStack.pop(root))
        assertEquals(root, NavigationStack.pop(emptyList()))
        assertEquals(listOf(HomeRoute), NavigationStack.pop(listOf(HomeRoute, video)))
        assertEquals(
            listOf(HomeRoute, video),
            NavigationStack.pop(listOf(HomeRoute, video, UserSpaceRoute(2L))),
        )
    }

    @Test
    fun `popToRoot keeps only the root`() {
        assertEquals(
            listOf(BangumiRoute),
            NavigationStack.popToRoot(listOf(BangumiRoute, BangumiDetailRoute(seasonId = 3L))),
        )
        assertEquals(listOf(HomeRoute), NavigationStack.popToRoot(emptyList()))
    }

    @Test
    fun `restoreOrInitial restores saved state or falls back to the requested root`() {
        val saved = RouteCodec.encodeStack(listOf(HomeRoute, video, SettingsRoute))
        assertEquals(
            listOf(HomeRoute, video, SettingsRoute),
            NavigationStack.restoreOrInitial(saved, NavigationDestination.PROFILE),
        )
        assertEquals(
            listOf(ProfileRoute),
            NavigationStack.restoreOrInitial(null, NavigationDestination.PROFILE),
        )
        assertEquals(
            listOf(ProfileRoute),
            NavigationStack.restoreOrInitial("null", NavigationDestination.PROFILE),
        )
    }

    @Test
    fun `NavBackStack extensions navigate switch roots save and restore`() {
        val stack = NavBackStack<NavKey>(HomeRoute)

        stack.navigate(video)
        assertEquals(listOf<NavKey>(HomeRoute, video), stack.toList())
        assertEquals(savedJson(listOf(HomeRoute, video)), stack.saveState())

        stack.navigate(video)
        assertEquals(listOf<NavKey>(HomeRoute, video), stack.toList())

        stack.navigate(ProfileRoute)
        assertEquals(listOf<NavKey>(ProfileRoute), stack.toList())

        stack.navigate(SettingsRoute)
        assertEquals(listOf<NavKey>(ProfileRoute, SettingsRoute), stack.toList())
        assertTrue(stack.popOrStay())
        assertEquals(listOf<NavKey>(ProfileRoute), stack.toList())
        assertFalse(stack.popOrStay())
        assertEquals(listOf<NavKey>(ProfileRoute), stack.toList())

        stack.switchRoot(NavigationDestination.DYNAMIC)
        assertEquals(listOf<NavKey>(DynamicRoute), stack.toList())

        val saved = savedJson(listOf(DynamicRoute, video))
        assertTrue(stack.restoreState(saved))
        assertEquals(listOf<NavKey>(DynamicRoute, video), stack.toList())
        assertFalse(stack.restoreState("corrupt"))
        assertFalse(stack.restoreState(null))
        assertEquals(listOf<NavKey>(DynamicRoute, video), stack.toList())
    }

    private fun savedJson(stack: List<BilumeRoute>): String = RouteCodec.encodeStack(stack)
}
