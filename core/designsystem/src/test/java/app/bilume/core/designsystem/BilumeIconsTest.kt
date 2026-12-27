package app.bilume.core.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilumeIconsTest {
    private val all = listOf(
        BilumeIcons.Home, BilumeIcons.OndemandVideo, BilumeIcons.Explore, BilumeIcons.Chat,
        BilumeIcons.Person, BilumeIcons.PlayArrow, BilumeIcons.Pause, BilumeIcons.SkipNext,
        BilumeIcons.SkipPrevious, BilumeIcons.Fullscreen, BilumeIcons.FullscreenExit,
        BilumeIcons.VolumeUp, BilumeIcons.VolumeOff, BilumeIcons.Subtitles, BilumeIcons.Speed,
        BilumeIcons.Search, BilumeIcons.Settings, BilumeIcons.ArrowBack, BilumeIcons.MoreVert,
        BilumeIcons.ThumbUp, BilumeIcons.ThumbDown, BilumeIcons.Comment, BilumeIcons.Share,
        BilumeIcons.Star, BilumeIcons.Favorite, BilumeIcons.FavoriteBorder, BilumeIcons.Add,
        BilumeIcons.Close, BilumeIcons.Check, BilumeIcons.Refresh, BilumeIcons.Send,
        BilumeIcons.Delete, BilumeIcons.Download, BilumeIcons.Bookmark, BilumeIcons.History,
        BilumeIcons.AccountCircle, BilumeIcons.Edit, BilumeIcons.Info, BilumeIcons.Warning,
        BilumeIcons.WifiOff, BilumeIcons.ExpandMore, BilumeIcons.ChevronRight, BilumeIcons.Lock,
        BilumeIcons.Visibility, BilumeIcons.Menu, BilumeIcons.Tune, BilumeIcons.FilterList,
        BilumeIcons.Sort, BilumeIcons.PictureInPicture, BilumeIcons.PlaylistPlay, BilumeIcons.Inbox,
        BilumeIcons.MusicNote, BilumeIcons.PeopleAlt, BilumeIcons.Mail, BilumeIcons.Folder,
        BilumeIcons.ContentCopy, BilumeIcons.MoreHoriz,
    )

    @Test
    fun `all icons come from the official 24dp material set`() {
        assertEquals(57, all.size)
        assertTrue("expected every icon to be 24dp", all.all { it.defaultWidth == 24.dp })
        assertTrue("expected a uniform viewport", all.all { it.viewportWidth == 24f && it.viewportHeight == 24f })
        assertTrue("icon names should be unique", all.map { it.name }.distinct().size == all.size)
    }

    @Test
    fun `directional icons are auto mirrored`() {
        assertTrue(BilumeIcons.ArrowBack.autoMirror)
        assertTrue(BilumeIcons.Chat.autoMirror)
        assertTrue(BilumeIcons.VolumeUp.autoMirror)
    }
}
