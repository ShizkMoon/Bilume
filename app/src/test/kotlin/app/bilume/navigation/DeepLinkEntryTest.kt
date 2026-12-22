package app.bilume.navigation

import app.bilume.core.navigation.HomeRoute
import app.bilume.core.navigation.NavigationStack
import app.bilume.core.navigation.VideoRoute
import kotlin.test.Test
import kotlin.test.assertEquals

class DeepLinkEntryTest {
    @Test
    fun `missing or invalid links produce None`() {
        assertEquals(DeepLinkEntry.None, DeepLinkEntry.parse(null))
        assertEquals(DeepLinkEntry.None, DeepLinkEntry.parse(""))
        assertEquals(DeepLinkEntry.None, DeepLinkEntry.parse("https://example.com/video/BV1xx411c7mD"))
    }

    @Test
    fun `video link starts from home and pushes the video route`() {
        assertEquals(
            DeepLinkEntry.Route(
                listOf(HomeRoute, VideoRoute(bvid = "BV1xx411c7mD")),
            ),
            DeepLinkEntry.parse("https://www.bilibili.com/video/BV1xx411c7mD"),
        )
    }

    @Test
    fun `short link is kept as a placeholder code`() {
        assertEquals(
            DeepLinkEntry.ShortLink("abc123"),
            DeepLinkEntry.parse("https://b23.tv/abc123"),
        )
    }

    @Test
    fun `initial stack falls back to the home root for short links`() {
        assertEquals(
            NavigationStack.initial(),
            DeepLinkEntry.ShortLink("abc123").initialStack(),
        )
        assertEquals(
            NavigationStack.initial(),
            DeepLinkEntry.None.initialStack(),
        )
    }
}
