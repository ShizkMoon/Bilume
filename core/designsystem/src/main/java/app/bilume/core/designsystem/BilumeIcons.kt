package app.bilume.core.designsystem

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * App icon aliases backed by the official Material Icons Rounded set.
 *
 * Every property forwards to a library vector so no hand-drawn paths remain; call sites keep the
 * existing names and [BilumeIcon] tints them with the current content color.
 */
object BilumeIcons {
    val Home: ImageVector get() = Icons.Rounded.Home
    val OndemandVideo: ImageVector get() = Icons.Rounded.OndemandVideo
    val Explore: ImageVector get() = Icons.Rounded.Explore
    val Chat: ImageVector get() = Icons.AutoMirrored.Rounded.Chat
    val Person: ImageVector get() = Icons.Rounded.Person
    val PlayArrow: ImageVector get() = Icons.Rounded.PlayArrow
    val Pause: ImageVector get() = Icons.Rounded.Pause
    val SkipNext: ImageVector get() = Icons.Rounded.SkipNext
    val SkipPrevious: ImageVector get() = Icons.Rounded.SkipPrevious
    val Fullscreen: ImageVector get() = Icons.Rounded.Fullscreen
    val FullscreenExit: ImageVector get() = Icons.Rounded.FullscreenExit
    val VolumeUp: ImageVector get() = Icons.AutoMirrored.Rounded.VolumeUp
    val VolumeOff: ImageVector get() = Icons.AutoMirrored.Rounded.VolumeOff
    val Subtitles: ImageVector get() = Icons.Rounded.Subtitles
    val Speed: ImageVector get() = Icons.Rounded.Speed
    val Search: ImageVector get() = Icons.Rounded.Search
    val Settings: ImageVector get() = Icons.Rounded.Settings
    val ArrowBack: ImageVector get() = Icons.AutoMirrored.Rounded.ArrowBack
    val MoreVert: ImageVector get() = Icons.Rounded.MoreVert
    val ThumbUp: ImageVector get() = Icons.Rounded.ThumbUp
    val ThumbDown: ImageVector get() = Icons.Rounded.ThumbDown
    val Comment: ImageVector get() = Icons.Rounded.Comment
    val Share: ImageVector get() = Icons.Rounded.Share
    val Star: ImageVector get() = Icons.Rounded.Star
    val Favorite: ImageVector get() = Icons.Rounded.Favorite
    val FavoriteBorder: ImageVector get() = Icons.Rounded.FavoriteBorder
    val Add: ImageVector get() = Icons.Rounded.Add
    val Close: ImageVector get() = Icons.Rounded.Close
    val Check: ImageVector get() = Icons.Rounded.Check
    val Refresh: ImageVector get() = Icons.Rounded.Refresh
    val Send: ImageVector get() = Icons.Rounded.Send
    val Delete: ImageVector get() = Icons.Rounded.Delete
    val Download: ImageVector get() = Icons.Rounded.Download
    val Bookmark: ImageVector get() = Icons.Rounded.Bookmark
    val History: ImageVector get() = Icons.Rounded.History
    val AccountCircle: ImageVector get() = Icons.Rounded.AccountCircle
    val Edit: ImageVector get() = Icons.Rounded.Edit
    val Info: ImageVector get() = Icons.Rounded.Info
    val Warning: ImageVector get() = Icons.Rounded.Warning
    val WifiOff: ImageVector get() = Icons.Rounded.WifiOff
    val ExpandMore: ImageVector get() = Icons.Rounded.ExpandMore
    val ChevronRight: ImageVector get() = Icons.Rounded.ChevronRight
    val Lock: ImageVector get() = Icons.Rounded.Lock
    val Visibility: ImageVector get() = Icons.Rounded.Visibility
    val Menu: ImageVector get() = Icons.Rounded.Menu
    val Tune: ImageVector get() = Icons.Rounded.Tune
    val FilterList: ImageVector get() = Icons.Rounded.FilterList
    val Sort: ImageVector get() = Icons.AutoMirrored.Rounded.Sort
    val PictureInPicture: ImageVector get() = Icons.Rounded.PictureInPicture
    val PlaylistPlay: ImageVector get() = Icons.AutoMirrored.Rounded.PlaylistPlay
    val Inbox: ImageVector get() = Icons.Rounded.Inbox
    val MusicNote: ImageVector get() = Icons.Rounded.MusicNote
    val PeopleAlt: ImageVector get() = Icons.Rounded.PeopleAlt
    val Mail: ImageVector get() = Icons.Rounded.Mail
    val Folder: ImageVector get() = Icons.Rounded.Folder
    val ContentCopy: ImageVector get() = Icons.Rounded.ContentCopy
    val MoreHoriz: ImageVector get() = Icons.Rounded.MoreHoriz
}
