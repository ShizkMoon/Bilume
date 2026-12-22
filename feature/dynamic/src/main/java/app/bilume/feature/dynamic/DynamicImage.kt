package app.bilume.feature.dynamic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bilume.core.ui.BiliImageUrl
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade

/**
 * Remote image with explicit downsampling size, tonal placeholder and a single original-URL
 * retry when the sized URL fails. [coverBucket] appends the cover CDN size suffix.
 *
 * Pass [onClick] for tappable thumbnails; the clickable node carries [contentDescription] and
 * the image inside stays unlabelled to avoid duplicate TalkBack announcements.
 */
@Composable
internal fun DynamicRemoteImage(
    url: String?,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    shape: Shape = RectangleShape,
    contentScale: ContentScale = ContentScale.Crop,
    coverBucket: Boolean = false,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
) {
    val density = LocalDensity.current
    val widthPx = with(density) { width.roundToPx() }.coerceAtLeast(1)
    val heightPx = with(density) { height.roundToPx() }.coerceAtLeast(1)
    val context = LocalPlatformContext.current
    var useOriginal by remember(url) { mutableStateOf(false) }
    val original = remember(url) { BiliImageUrl.original(url) }
    val sized = remember(url, widthPx, coverBucket) {
        if (coverBucket) BiliImageUrl.cover(url, widthPx) else BiliImageUrl.normalize(url)
    }
    val data = if (useOriginal) original ?: sized else sized ?: original
    val request = remember(context, data, widthPx, heightPx) {
        if (data == null) {
            null
        } else {
            ImageRequest.Builder(context)
                .data(data)
                .size(widthPx, heightPx)
                .crossfade(false)
                .allowHardware(true)
                .build()
        }
    }
    val descriptionModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    val imageModifier = modifier
        .size(width, height)
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .then(
            if (onClick != null) {
                Modifier.clickable(
                    onClickLabel = onClickLabel,
                    role = Role.Image,
                    onClick = onClick,
                )
            } else {
                Modifier
            },
        )
        .then(descriptionModifier)
    Box(modifier = imageModifier) {
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = contentScale,
                onState = { state ->
                    if (state is AsyncImagePainter.State.Error && !useOriginal) {
                        val fallback = BiliImageUrl.original(url)
                        if (fallback != null && fallback != data) useOriginal = true
                    }
                },
            )
        }
    }
}

private const val MAX_GRID_IMAGES = 9

/** Column count for the 1/2/3/4/9 dynamic image grid. */
internal fun imageGridColumns(count: Int): Int = when (count) {
    0 -> 0
    1 -> 1
    2 -> 2
    3 -> 3
    4 -> 2
    else -> 3
}

/** Caps the displayed thumbnails at nine; extra images stay available in the source model. */
internal fun displayedImages(images: List<String>): List<String> = images.take(MAX_GRID_IMAGES)

/**
 * Adaptive 1/2/3/4/9 thumbnail grid.
 *
 * The cell size is derived from the available width: a single image uses 4:3 up to 480dp, and
 * multi-image grids use square cells with 4dp gaps. Only thumbnails are shown; tapping one
 * opens the fullscreen viewer.
 */
@Composable
internal fun DynamicImageGrid(
    images: List<String>,
    onImageClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible = displayedImages(images)
    if (visible.isEmpty()) return
    val spacing = 4.dp
    val shape = MaterialTheme.shapes.medium
    if (visible.size == 1) {
        val url = visible.first()
        BoxWithConstraints(modifier = modifier) {
            val width = minOf(maxWidth, 480.dp)
            DynamicRemoteImage(
                url = url,
                width = width,
                height = width * 3 / 4,
                shape = shape,
                contentDescription = "动态图片 1",
                onClick = { onImageClick(url) },
                onClickLabel = "查看大图",
            )
        }
        return
    }
    val columns = imageGridColumns(visible.size)
    BoxWithConstraints(modifier = modifier) {
        val cell = ((maxWidth - spacing * (columns - 1)) / columns).coerceAtLeast(1.dp)
        Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
            visible.chunked(columns).forEachIndexed { rowIndex, rowImages ->
                Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    rowImages.forEachIndexed { columnIndex, url ->
                        val index = rowIndex * columns + columnIndex
                        DynamicRemoteImage(
                            url = url,
                            width = cell,
                            height = cell,
                            shape = shape,
                            contentDescription = "动态图片 ${index + 1}",
                            onClick = { onImageClick(url) },
                            onClickLabel = "查看大图",
                        )
                    }
                }
            }
        }
    }
}
