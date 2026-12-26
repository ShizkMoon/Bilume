package app.bilume.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.unit.dp

/**
 * Bilume icon set: hand-picked Material Symbols Rounded style vectors drawn inline with
 * [ImageVector.Builder].
 *
 * The set contains 56 icons (limit: 60), is drawn on a 24x24 viewport with round caps and joins,
 * and keeps the app free of `material-icons-extended`. Icons are tinted by [BilumeIcon].
 *
 * Navigation mapping: [Home], [OndemandVideo], [Explore] (动态), [Chat] (消息), [Person] (我的).
 */
object BilumeIcons {
    // Navigation
    val Home: ImageVector by lazy {
        icon("Home") {
            moveTo(4f, 11f)
            lineTo(12f, 4f)
            lineTo(20f, 11f)
            moveTo(6f, 9.5f)
            lineTo(6f, 20f)
            lineTo(18f, 20f)
            lineTo(18f, 9.5f)
            moveTo(10f, 20f)
            lineTo(10f, 14f)
            lineTo(14f, 14f)
            lineTo(14f, 20f)
        }
    }

    val OndemandVideo: ImageVector by lazy {
        icon("OndemandVideo") {
            moveTo(4f, 5f)
            lineTo(20f, 5f)
            lineTo(20f, 19f)
            lineTo(4f, 19f)
            close()
            moveTo(10f, 9f)
            lineTo(15f, 12f)
            lineTo(10f, 15f)
            close()
        }
    }

    val Explore: ImageVector by lazy {
        icon("Explore") {
            circle(12f, 12f, 9f)
            moveTo(15.5f, 8.5f)
            lineTo(13.5f, 13.5f)
            lineTo(8.5f, 15.5f)
            lineTo(10.5f, 10.5f)
            close()
        }
    }

    val Chat: ImageVector by lazy {
        icon("Chat") {
            moveTo(4f, 6f)
            curveTo(4f, 4.9f, 4.9f, 4f, 6f, 4f)
            lineTo(18f, 4f)
            curveTo(19.1f, 4f, 20f, 4.9f, 20f, 6f)
            lineTo(20f, 15f)
            curveTo(20f, 16.1f, 19.1f, 17f, 18f, 17f)
            lineTo(10f, 17f)
            lineTo(5f, 21f)
            lineTo(5f, 17f)
            curveTo(4.4f, 16.7f, 4f, 16f, 4f, 15f)
            close()
        }
    }

    val Person: ImageVector by lazy {
        icon("Person") {
            circle(12f, 8f, 4f)
            moveTo(4f, 20f)
            curveTo(4f, 16f, 8f, 14f, 12f, 14f)
            curveTo(16f, 14f, 20f, 16f, 20f, 20f)
        }
    }

    // Playback controls
    val PlayArrow: ImageVector by lazy {
        icon("PlayArrow", filled = true) {
            moveTo(8f, 5f)
            lineTo(19f, 12f)
            lineTo(8f, 19f)
            close()
        }
    }

    val Pause: ImageVector by lazy {
        icon("Pause", filled = true) {
            moveTo(7f, 5f)
            lineTo(10f, 5f)
            lineTo(10f, 19f)
            lineTo(7f, 19f)
            close()
            moveTo(14f, 5f)
            lineTo(17f, 5f)
            lineTo(17f, 19f)
            lineTo(14f, 19f)
            close()
        }
    }

    val SkipNext: ImageVector by lazy {
        icon("SkipNext", filled = true, autoMirrored = true) {
            moveTo(5f, 5f)
            lineTo(15f, 12f)
            lineTo(5f, 19f)
            close()
            moveTo(17f, 5f)
            lineTo(19f, 5f)
            lineTo(19f, 19f)
            lineTo(17f, 19f)
            close()
        }
    }

    val SkipPrevious: ImageVector by lazy {
        icon("SkipPrevious", filled = true, autoMirrored = true) {
            moveTo(19f, 5f)
            lineTo(9f, 12f)
            lineTo(19f, 19f)
            close()
            moveTo(7f, 5f)
            lineTo(5f, 5f)
            lineTo(5f, 19f)
            lineTo(7f, 19f)
            close()
        }
    }

    val Fullscreen: ImageVector by lazy {
        icon("Fullscreen") {
            moveTo(4f, 9f)
            lineTo(4f, 4f)
            lineTo(9f, 4f)
            moveTo(15f, 4f)
            lineTo(20f, 4f)
            lineTo(20f, 9f)
            moveTo(20f, 15f)
            lineTo(20f, 20f)
            lineTo(15f, 20f)
            moveTo(9f, 20f)
            lineTo(4f, 20f)
            lineTo(4f, 15f)
        }
    }

    val FullscreenExit: ImageVector by lazy {
        icon("FullscreenExit") {
            moveTo(9f, 4f)
            lineTo(9f, 9f)
            lineTo(4f, 9f)
            moveTo(15f, 4f)
            lineTo(15f, 9f)
            lineTo(20f, 9f)
            moveTo(20f, 15f)
            lineTo(15f, 15f)
            lineTo(15f, 20f)
            moveTo(4f, 15f)
            lineTo(9f, 15f)
            lineTo(9f, 20f)
        }
    }

    val VolumeUp: ImageVector by lazy {
        icon("VolumeUp") {
            moveTo(4f, 9f)
            lineTo(8f, 9f)
            lineTo(13f, 5f)
            lineTo(13f, 19f)
            lineTo(8f, 15f)
            lineTo(4f, 15f)
            close()
            moveTo(16f, 9f)
            curveTo(17.5f, 10.5f, 17.5f, 13.5f, 16f, 15f)
            moveTo(18.5f, 6.5f)
            curveTo(21f, 9.5f, 21f, 14.5f, 18.5f, 17.5f)
        }
    }

    val VolumeOff: ImageVector by lazy {
        icon("VolumeOff") {
            moveTo(4f, 9f)
            lineTo(8f, 9f)
            lineTo(13f, 5f)
            lineTo(13f, 19f)
            lineTo(8f, 15f)
            lineTo(4f, 15f)
            close()
            moveTo(16f, 9f)
            lineTo(21f, 15f)
            moveTo(21f, 9f)
            lineTo(16f, 15f)
        }
    }

    val Subtitles: ImageVector by lazy {
        icon("Subtitles") {
            moveTo(4f, 5f)
            lineTo(20f, 5f)
            lineTo(20f, 19f)
            lineTo(4f, 19f)
            close()
            moveTo(7f, 15f)
            lineTo(11f, 15f)
            moveTo(13f, 15f)
            lineTo(17f, 15f)
        }
    }

    val Speed: ImageVector by lazy {
        icon("Speed") {
            circle(12f, 12f, 8f)
            moveTo(12f, 12f)
            lineTo(16.5f, 7.5f)
            moveTo(12f, 4f)
            lineTo(12f, 5f)
        }
    }

    // Actions
    val Search: ImageVector by lazy {
        icon("Search") {
            circle(11f, 11f, 6f)
            moveTo(15.5f, 15.5f)
            lineTo(20f, 20f)
        }
    }

    val Settings: ImageVector by lazy {
        icon("Settings") {
            circle(12f, 12f, 6.3f)
            circle(12f, 12f, 2.4f)
            moveTo(12f, 2.5f)
            lineTo(12f, 4.8f)
            moveTo(12f, 19.2f)
            lineTo(12f, 21.5f)
            moveTo(2.5f, 12f)
            lineTo(4.8f, 12f)
            moveTo(19.2f, 12f)
            lineTo(21.5f, 12f)
            moveTo(5.3f, 5.3f)
            lineTo(6.9f, 6.9f)
            moveTo(17.1f, 17.1f)
            lineTo(18.7f, 18.7f)
            moveTo(18.7f, 5.3f)
            lineTo(17.1f, 6.9f)
            moveTo(6.9f, 17.1f)
            lineTo(5.3f, 18.7f)
        }
    }

    val ArrowBack: ImageVector by lazy {
        icon("ArrowBack", autoMirrored = true) {
            moveTo(19f, 12f)
            lineTo(5f, 12f)
            moveTo(11f, 6f)
            lineTo(5f, 12f)
            lineTo(11f, 18f)
        }
    }

    val MoreVert: ImageVector by lazy {
        icon("MoreVert", filled = true) {
            circle(12f, 5f, 1.7f)
            circle(12f, 12f, 1.7f)
            circle(12f, 19f, 1.7f)
        }
    }

    val ThumbUp: ImageVector by lazy {
        icon("ThumbUp") {
            moveTo(7f, 10f)
            lineTo(11f, 10f)
            lineTo(13.5f, 4.5f)
            curveTo(15.5f, 4.5f, 16.5f, 5.8f, 16f, 7.5f)
            lineTo(15.2f, 10f)
            lineTo(19f, 10f)
            curveTo(20.6f, 10f, 21.3f, 11.5f, 20.8f, 13f)
            lineTo(19.2f, 18.2f)
            curveTo(18.8f, 19.4f, 17.8f, 20f, 16.6f, 20f)
            lineTo(7f, 20f)
            close()
            moveTo(7f, 10f)
            lineTo(7f, 20f)
        }
    }

    val ThumbDown: ImageVector by lazy {
        icon("ThumbDown") {
            moveTo(7f, 14f)
            lineTo(11f, 14f)
            lineTo(13.5f, 19.5f)
            curveTo(15.5f, 19.5f, 16.5f, 18.2f, 16f, 16.5f)
            lineTo(15.2f, 14f)
            lineTo(19f, 14f)
            curveTo(20.6f, 14f, 21.3f, 12.5f, 20.8f, 11f)
            lineTo(19.2f, 5.8f)
            curveTo(18.8f, 4.6f, 17.8f, 4f, 16.6f, 4f)
            lineTo(7f, 4f)
            close()
            moveTo(7f, 14f)
            lineTo(7f, 4f)
        }
    }

    val Comment: ImageVector by lazy {
        icon("Comment") {
            moveTo(4f, 6f)
            curveTo(4f, 4.9f, 4.9f, 4f, 6f, 4f)
            lineTo(18f, 4f)
            curveTo(19.1f, 4f, 20f, 4.9f, 20f, 6f)
            lineTo(20f, 15f)
            curveTo(20f, 16.1f, 19.1f, 17f, 18f, 17f)
            lineTo(10f, 17f)
            lineTo(5f, 21f)
            lineTo(5f, 17f)
            curveTo(4.4f, 16.7f, 4f, 16f, 4f, 15f)
            close()
        }
    }

    val Share: ImageVector by lazy {
        icon("Share") {
            circle(6f, 12f, 2f)
            circle(17f, 6f, 2f)
            circle(17f, 18f, 2f)
            moveTo(7.8f, 11f)
            lineTo(15.2f, 7f)
            moveTo(7.8f, 13f)
            lineTo(15.2f, 17f)
        }
    }

    val Star: ImageVector by lazy {
        icon("Star", filled = true) {
            moveTo(12f, 3.5f)
            lineTo(14.6f, 9.3f)
            lineTo(20.5f, 10f)
            lineTo(16f, 14f)
            lineTo(17.2f, 20f)
            lineTo(12f, 16.8f)
            lineTo(6.8f, 20f)
            lineTo(8f, 14f)
            lineTo(3.5f, 10f)
            lineTo(9.4f, 9.3f)
            close()
        }
    }

    val Favorite: ImageVector by lazy {
        icon("Favorite", filled = true) {
            heartPath()
        }
    }

    val FavoriteBorder: ImageVector by lazy {
        icon("FavoriteBorder") {
            heartPath()
        }
    }

    val Add: ImageVector by lazy {
        icon("Add") {
            moveTo(12f, 5f)
            lineTo(12f, 19f)
            moveTo(5f, 12f)
            lineTo(19f, 12f)
        }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            moveTo(6f, 6f)
            lineTo(18f, 18f)
            moveTo(18f, 6f)
            lineTo(6f, 18f)
        }
    }

    val Check: ImageVector by lazy {
        icon("Check") {
            moveTo(5f, 12.5f)
            lineTo(10f, 17.5f)
            lineTo(19f, 7f)
        }
    }

    val Refresh: ImageVector by lazy {
        icon("Refresh") {
            moveTo(20f, 12f)
            curveTo(20f, 16.4f, 16.4f, 20f, 12f, 20f)
            curveTo(7.6f, 20f, 4f, 16.4f, 4f, 12f)
            curveTo(4f, 7.6f, 7.6f, 4f, 12f, 4f)
            curveTo(14.5f, 4f, 16.7f, 5.1f, 18.2f, 6.8f)
            moveTo(18.5f, 3f)
            lineTo(18.5f, 7f)
            lineTo(14.5f, 7f)
        }
    }

    val Send: ImageVector by lazy {
        icon("Send", autoMirrored = true) {
            moveTo(4f, 5f)
            lineTo(20f, 12f)
            lineTo(4f, 19f)
            lineTo(7f, 12f)
            close()
            moveTo(7f, 12f)
            lineTo(20f, 12f)
        }
    }

    val Delete: ImageVector by lazy {
        icon("Delete") {
            moveTo(5f, 7f)
            lineTo(19f, 7f)
            moveTo(9f, 7f)
            lineTo(9f, 5f)
            lineTo(15f, 5f)
            lineTo(15f, 7f)
            moveTo(7f, 7f)
            lineTo(8f, 19f)
            lineTo(16f, 19f)
            lineTo(17f, 7f)
            moveTo(10f, 11f)
            lineTo(10f, 16f)
            moveTo(14f, 11f)
            lineTo(14f, 16f)
        }
    }

    val Download: ImageVector by lazy {
        icon("Download") {
            moveTo(12f, 4f)
            lineTo(12f, 15f)
            moveTo(7f, 10f)
            lineTo(12f, 15f)
            lineTo(17f, 10f)
            moveTo(4f, 20f)
            lineTo(20f, 20f)
        }
    }

    val Bookmark: ImageVector by lazy {
        icon("Bookmark") {
            moveTo(7f, 4f)
            lineTo(17f, 4f)
            lineTo(17f, 20f)
            lineTo(12f, 16.5f)
            lineTo(7f, 20f)
            close()
        }
    }

    val History: ImageVector by lazy {
        icon("History") {
            moveTo(4f, 12f)
            curveTo(4f, 16.4f, 7.6f, 20f, 12f, 20f)
            curveTo(16.4f, 20f, 20f, 16.4f, 20f, 12f)
            curveTo(20f, 7.6f, 16.4f, 4f, 12f, 4f)
            curveTo(9f, 4f, 6.4f, 5.6f, 5f, 8f)
            moveTo(4f, 4f)
            lineTo(4f, 8f)
            lineTo(8f, 8f)
            moveTo(12f, 8f)
            lineTo(12f, 12f)
            lineTo(15f, 14f)
        }
    }

    val AccountCircle: ImageVector by lazy {
        icon("AccountCircle") {
            circle(12f, 12f, 9f)
            circle(12f, 9f, 3f)
            moveTo(6.5f, 18.5f)
            curveTo(8.2f, 15.8f, 10f, 14.8f, 12f, 14.8f)
            curveTo(14f, 14.8f, 15.8f, 15.8f, 17.5f, 18.5f)
        }
    }

    val Edit: ImageVector by lazy {
        icon("Edit") {
            moveTo(4f, 20f)
            lineTo(5f, 15f)
            lineTo(16f, 4f)
            lineTo(20f, 8f)
            lineTo(9f, 19f)
            close()
            moveTo(14f, 6f)
            lineTo(18f, 10f)
        }
    }

    val Info: ImageVector by lazy {
        icon("Info") {
            circle(12f, 12f, 9f)
            moveTo(12f, 11f)
            lineTo(12f, 17f)
            moveTo(12f, 7.2f)
            lineTo(12f, 7.5f)
        }
    }

    val Warning: ImageVector by lazy {
        icon("Warning") {
            moveTo(12f, 4f)
            lineTo(21f, 19f)
            lineTo(3f, 19f)
            close()
            moveTo(12f, 9f)
            lineTo(12f, 14f)
            moveTo(12f, 16.8f)
            lineTo(12f, 17.1f)
        }
    }

    val WifiOff: ImageVector by lazy {
        icon("WifiOff") {
            moveTo(4f, 4f)
            lineTo(20f, 20f)
            moveTo(5f, 10f)
            curveTo(9f, 6.5f, 15f, 6.5f, 19f, 10f)
            moveTo(8f, 13.5f)
            curveTo(10.2f, 11.4f, 13.8f, 11.4f, 16f, 13.5f)
            moveTo(12f, 17.5f)
            lineTo(12f, 17.8f)
        }
    }

    val ExpandMore: ImageVector by lazy {
        icon("ExpandMore") {
            moveTo(6f, 9f)
            lineTo(12f, 15f)
            lineTo(18f, 9f)
        }
    }

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight", autoMirrored = true) {
            moveTo(9f, 6f)
            lineTo(15f, 12f)
            lineTo(9f, 18f)
        }
    }

    val Lock: ImageVector by lazy {
        icon("Lock") {
            moveTo(5f, 11f)
            lineTo(19f, 11f)
            lineTo(19f, 20f)
            lineTo(5f, 20f)
            close()
            moveTo(8f, 11f)
            lineTo(8f, 8f)
            curveTo(8f, 5.8f, 9.8f, 4f, 12f, 4f)
            curveTo(14.2f, 4f, 16f, 5.8f, 16f, 8f)
            lineTo(16f, 11f)
            moveTo(12f, 15f)
            lineTo(12f, 16.5f)
        }
    }

    val Visibility: ImageVector by lazy {
        icon("Visibility") {
            moveTo(3f, 12f)
            curveTo(6f, 7f, 9f, 5f, 12f, 5f)
            curveTo(15f, 5f, 18f, 7f, 21f, 12f)
            curveTo(18f, 17f, 15f, 19f, 12f, 19f)
            curveTo(9f, 19f, 6f, 17f, 3f, 12f)
            close()
            circle(12f, 12f, 3f)
        }
    }

    val Menu: ImageVector by lazy {
        icon("Menu") {
            moveTo(4f, 6f)
            lineTo(20f, 6f)
            moveTo(4f, 12f)
            lineTo(20f, 12f)
            moveTo(4f, 18f)
            lineTo(20f, 18f)
        }
    }

    val Tune: ImageVector by lazy {
        icon("Tune") {
            moveTo(4f, 6f)
            lineTo(20f, 6f)
            moveTo(4f, 12f)
            lineTo(20f, 12f)
            moveTo(4f, 18f)
            lineTo(20f, 18f)
            circle(9f, 6f, 2f)
            circle(15f, 12f, 2f)
            circle(7f, 18f, 2f)
        }
    }

    val FilterList: ImageVector by lazy {
        icon("FilterList") {
            moveTo(4f, 6f)
            lineTo(20f, 6f)
            moveTo(7f, 12f)
            lineTo(17f, 12f)
            moveTo(10f, 18f)
            lineTo(14f, 18f)
        }
    }

    val Sort: ImageVector by lazy {
        icon("Sort") {
            moveTo(4f, 6f)
            lineTo(14f, 6f)
            moveTo(4f, 12f)
            lineTo(12f, 12f)
            moveTo(4f, 18f)
            lineTo(9f, 18f)
        }
    }

    val PictureInPicture: ImageVector by lazy {
        icon("PictureInPicture") {
            moveTo(4f, 5f)
            lineTo(20f, 5f)
            lineTo(20f, 19f)
            lineTo(4f, 19f)
            close()
            moveTo(12f, 12f)
            lineTo(17f, 12f)
            lineTo(17f, 16f)
            lineTo(12f, 16f)
            close()
        }
    }

    val PlaylistPlay: ImageVector by lazy {
        icon("PlaylistPlay") {
            moveTo(4f, 6f)
            lineTo(14f, 6f)
            moveTo(4f, 11f)
            lineTo(14f, 11f)
            moveTo(4f, 16f)
            lineTo(9f, 16f)
            moveTo(14f, 13f)
            lineTo(20f, 16f)
            lineTo(14f, 19f)
            close()
        }
    }

    val Inbox: ImageVector by lazy {
        icon("Inbox") {
            moveTo(4f, 13f)
            lineTo(4f, 5f)
            lineTo(20f, 5f)
            lineTo(20f, 13f)
            lineTo(17f, 19f)
            lineTo(7f, 19f)
            close()
            moveTo(4f, 13f)
            lineTo(9f, 13f)
            lineTo(10f, 16f)
            lineTo(14f, 16f)
            lineTo(15f, 13f)
            lineTo(20f, 13f)
        }
    }

    val MusicNote: ImageVector by lazy {
        icon("MusicNote") {
            moveTo(9f, 18f)
            lineTo(9f, 5f)
            lineTo(19f, 3f)
            lineTo(19f, 16f)
            circle(6.5f, 18f, 2.5f)
            circle(16.5f, 16f, 2.5f)
        }
    }

    val PeopleAlt: ImageVector by lazy {
        icon("PeopleAlt") {
            circle(9f, 8f, 3f)
            moveTo(3.5f, 19f)
            curveTo(3.5f, 15f, 6f, 13f, 9f, 13f)
            curveTo(12f, 13f, 14.5f, 15f, 14.5f, 19f)
            moveTo(15f, 6f)
            curveTo(16.8f, 6f, 18f, 7.4f, 18f, 9f)
            curveTo(18f, 10.6f, 16.8f, 12f, 15f, 12f)
            moveTo(17f, 14f)
            curveTo(19.5f, 14.5f, 20.5f, 16.5f, 20.5f, 19f)
        }
    }

    val Mail: ImageVector by lazy {
        icon("Mail") {
            moveTo(4f, 6f)
            lineTo(20f, 6f)
            lineTo(20f, 18f)
            lineTo(4f, 18f)
            close()
            moveTo(4f, 7f)
            lineTo(12f, 13f)
            lineTo(20f, 7f)
        }
    }

    val Folder: ImageVector by lazy {
        icon("Folder") {
            moveTo(3f, 7f)
            lineTo(10f, 7f)
            lineTo(12f, 9f)
            lineTo(21f, 9f)
            lineTo(21f, 19f)
            lineTo(3f, 19f)
            close()
        }
    }

    val ContentCopy: ImageVector by lazy {
        icon("ContentCopy") {
            moveTo(9f, 9f)
            lineTo(19f, 9f)
            lineTo(19f, 19f)
            lineTo(9f, 19f)
            close()
            moveTo(5f, 15f)
            lineTo(5f, 5f)
            lineTo(15f, 5f)
        }
    }

    val MoreHoriz: ImageVector by lazy {
        icon("MoreHoriz") {
            circle(5f, 12f, 1.2f)
            circle(12f, 12f, 1.2f)
            circle(19f, 12f, 1.2f)
        }
    }

    internal val all: List<ImageVector> by lazy {
        listOf(
            Home, OndemandVideo, Explore, Chat, Person,
            PlayArrow, Pause, SkipNext, SkipPrevious, Fullscreen, FullscreenExit,
            VolumeUp, VolumeOff, Subtitles, Speed,
            Search, Settings, ArrowBack, MoreVert, ThumbUp, ThumbDown, Comment, Share, Star,
            Favorite, FavoriteBorder, Add, Close, Check, Refresh, Send, Delete, Download,
            Bookmark, History, AccountCircle, Edit, Info, Warning, WifiOff, ExpandMore,
            ChevronRight, Lock, Visibility, Menu, Tune, FilterList, Sort, PictureInPicture,
            PlaylistPlay, Inbox, MusicNote,
            PeopleAlt, Mail, Folder, ContentCopy, MoreHoriz,
        )
    }
}

private fun icon(
    name: String,
    filled: Boolean = false,
    autoMirrored: Boolean = false,
    path: PathBuilder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
    autoMirror = autoMirrored,
).addPath(
    pathData = PathBuilder().apply(path).nodes,
    fill = if (filled) SolidColor(Color.Black) else null,
    stroke = SolidColor(Color.Black),
    strokeLineWidth = if (filled) 1.5f else 2f,
    strokeLineCap = StrokeCap.Round,
    strokeLineJoin = StrokeJoin.Round,
).build()

private fun PathBuilder.circle(centerX: Float, centerY: Float, radius: Float) {
    moveTo(centerX + radius, centerY)
    arcTo(radius, radius, 0f, true, true, centerX - radius, centerY)
    arcTo(radius, radius, 0f, true, true, centerX + radius, centerY)
    close()
}

private fun PathBuilder.heartPath() {
    moveTo(12f, 20f)
    curveTo(10f, 18f, 3.5f, 14f, 3.5f, 8.5f)
    curveTo(3.5f, 5.8f, 5.6f, 4f, 8f, 4f)
    curveTo(9.8f, 4f, 11.2f, 5f, 12f, 6.3f)
    curveTo(12.8f, 5f, 14.2f, 4f, 16f, 4f)
    curveTo(18.4f, 4f, 20.5f, 5.8f, 20.5f, 8.5f)
    curveTo(20.5f, 14f, 14f, 18f, 12f, 20f)
    close()
}
