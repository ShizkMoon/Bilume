package app.bilume.core.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilumeIconsTest {
    @Test
    fun `icon set stays under sixty and builds on a 24dp viewport`() {
        val icons = BilumeIcons.all
        assertTrue("expected at most 60 icons, got ${icons.size}", icons.size <= 60)
        assertTrue("expected every icon to be built", icons.all { it.defaultWidth == 24.dp })
        assertTrue("expected a uniform viewport", icons.all { it.viewportWidth == 24f && it.viewportHeight == 24f })
        assertTrue("icon names should be unique", icons.map { it.name }.distinct().size == icons.size)
    }

    @Test
    fun `essential navigation and action icons are present`() {
        val required = listOf(
            BilumeIcons.Home,
            BilumeIcons.OndemandVideo,
            BilumeIcons.Explore,
            BilumeIcons.Chat,
            BilumeIcons.Person,
            BilumeIcons.PlayArrow,
            BilumeIcons.Search,
            BilumeIcons.Settings,
            BilumeIcons.ArrowBack,
            BilumeIcons.MoreVert,
            BilumeIcons.ThumbUp,
            BilumeIcons.Comment,
            BilumeIcons.PeopleAlt,
            BilumeIcons.Mail,
            BilumeIcons.Folder,
            BilumeIcons.ContentCopy,
            BilumeIcons.MoreHoriz,
        )
        assertEquals(17, required.size)
        assertTrue(BilumeIcons.ArrowBack.autoMirror)
    }
}
