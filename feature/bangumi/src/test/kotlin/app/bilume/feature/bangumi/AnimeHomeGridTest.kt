package app.bilume.feature.bangumi

import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.UnifiedAnimeCard
import org.junit.Test
import kotlin.test.assertEquals

class AnimeHomeGridTest {
    private fun card(key: String, name: String) = UnifiedAnimeCard(
        key = key,
        subject = AnimeSubject(
            id = key.hashCode().toLong(),
            name = name,
            nameCn = name,
        ),
    )

    @Test
    fun `duplicate keys keep first card in stable order`() {
        val first = card("bgm:1", "第一")
        val duplicate = card("bgm:1", "重复")
        val second = card("bili:2", "第二")

        val result = distinctUnifiedCardsByKey(listOf(first, duplicate, second))

        assertEquals(listOf(first, second), result)
    }

    @Test
    fun `grid cover uses 16 to 10 ratio`() {
        assertEquals(16f / 10f, AnimeGridCoverAspectRatio)
    }
}
