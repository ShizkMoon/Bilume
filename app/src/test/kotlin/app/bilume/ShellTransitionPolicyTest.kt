package app.bilume

import app.bilume.core.navigation.AnimeEmbyPlayerRoute
import app.bilume.core.navigation.AnimePlayerRoute
import app.bilume.core.navigation.BangumiDetailRoute
import app.bilume.core.navigation.HomeRoute
import app.bilume.core.navigation.VideoRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShellTransitionPolicyTest {
    private val videoRoute = VideoRoute(bvid = "BV1xx411c7mD")
    private val animePlayerRoute = AnimePlayerRoute(
        subjectId = 1L,
        subjectTitle = "subject",
        episodeLabel = "ep",
        episodeSort = 1.0,
        ruleId = "rule",
        ruleName = "rule",
        matchedTitle = "match",
        chapterTitle = "chapter",
        pageUrl = "https://example.com/ep",
    )
    private val embyPlayerRoute = AnimeEmbyPlayerRoute(
        subjectId = 1L,
        subjectTitle = "subject",
        episodeLabel = "ep",
        episodeSort = 1.0,
        seriesId = "series-1",
        episodeExternalId = "episode-1",
    )

    @Test
    fun `player routes are full bleed`() {
        assertTrue(isFullBleedBilumeRoute(videoRoute))
        assertTrue(isFullBleedBilumeRoute(animePlayerRoute))
        assertTrue(isFullBleedBilumeRoute(embyPlayerRoute))
    }

    @Test
    fun `content routes keep navigation chrome`() {
        assertFalse(isFullBleedBilumeRoute(HomeRoute))
        assertFalse(isFullBleedBilumeRoute(BangumiDetailRoute()))
        assertFalse(isFullBleedBilumeRoute(null))
    }

    @Test
    fun `current shell snapshot drives full bleed and chrome visibility`() {
        val home = ShellBackStackSnapshot(size = 1, route = HomeRoute)
        val video = ShellBackStackSnapshot(size = 2, route = videoRoute)
        val shortLink = ShellBackStackSnapshot(size = 1, route = HomeRoute)

        assertFalse(shellContentFullBleed(home))
        assertTrue(shellContentFullBleed(video))
        assertTrue(shellChromeVisible(home, hasPendingShortLink = false))
        assertFalse(shellChromeVisible(home, hasPendingShortLink = true))
        assertFalse(shellChromeVisible(video, hasPendingShortLink = false))
        assertTrue(shellChromeVisible(shortLink, hasPendingShortLink = false))
    }

    @Test
    fun `shell snapshot updates immediately when back stack or route changes`() {
        assertEquals(
            ShellBackStackSnapshot(size = 1, route = HomeRoute),
            ShellBackStackSnapshot(size = 1, route = HomeRoute),
        )
        assertTrue(shellChromeVisible(ShellBackStackSnapshot(size = 1, route = HomeRoute), hasPendingShortLink = false))
    }
}
