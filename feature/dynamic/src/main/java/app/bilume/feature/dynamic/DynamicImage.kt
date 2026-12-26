package app.bilume.feature.dynamic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.designsystem.bilumeContentWidthClass
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.ui.BiliImageUrl
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade

/**
 * Remote image with CDN downsampling, tonal placeholder and a single original-URL retry when
 * the sized URL fails. [coverBucket] appends the cover CDN size suffix selected from
 * [targetWidth]; the decode size itself follows the layout constraints through Coil.
 *
 * Pass [onClick] for tappable thumbnails; the clickable node carries [contentDescription] and
 * the image inside stays unlabelled to avoid duplicate TalkBack announcements.
 */
@Composable
internal fun DynamicRemoteImage(
    url: String?,
    modifier: Modifier = Modifier,
    targetWidth: Dp = 0.dp,
    contentDescription: String? = null,
    shape: Shape = RectangleShape,
    contentScale: ContentScale = ContentScale.Crop,
    coverBucket: Boolean = false,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
) {
    val density = LocalDensity.current
    val targetWidthPx = with(density) { targetWidth.roundToPx() }.coerceAtLeast(1)
    val context = LocalPlatformContext.current
    var useOriginal by remember(url) { mutableStateOf(false) }
    val original = remember(url) { BiliImageUrl.original(url) }
    val sized = remember(url, targetWidthPx, coverBucket) {
        if (coverBucket) BiliImageUrl.cover(url, targetWidthPx) else BiliImageUrl.normalize(url)
    }
    val bucketWidth = remember(targetWidthPx, coverBucket) {
        if (coverBucket) BiliImageUrl.coverBucket(targetWidthPx) else 0
    }
    val bucketHeight = remember(bucketWidth) {
        if (bucketWidth > 0) BiliImageUrl.coverHeight(bucketWidth) else 0
    }
    val data = if (useOriginal) original ?: sized else sized ?: original
    val request = remember(context, data, bucketWidth, bucketHeight) {
        if (data == null) {
            null
        } else {
            ImageRequest.Builder(context)
                .data(data)
                .apply {
                    if (bucketWidth > 0 && bucketHeight > 0) {
                        size(bucketWidth, bucketHeight)
                    }
                }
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
        .then(if (onClick != null) Modifier.bilumeFocusBorder(shape) else Modifier)
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .then(
            if (onClick != null) {
                Modifier
                    .testTag("dynamic-image")
                    .clickable(
                        onClickLabel = onClickLabel,
                        role = Role.Button,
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
                        if (original != null && original != data) useOriginal = true
                    }
                },
            )
        }
    }
}

private const val MAX_GRID_IMAGES = 9

/** 转发引用块的缩进宽度；嵌套媒体按同一宽度收缩降采样目标。 */
internal val DynamicContentNestedInset: Dp = BilumeSpacing.ListItemGap

/** 单图最大展示宽度，与卡片内容区的上限保持一致。 */
private val SingleImageMaxWidth: Dp = 480.dp

/**
 * 按动态页实际布局估算卡片内容区宽度：
 * 内容宽度减去宽度档位对应的页面水平边距，限制在 720dp 阅读宽度内，再减去卡片 16dp 内边距。
 */
internal fun dynamicContentWidthDp(contentWidth: Dp, widthClass: BilumeWidthClass): Dp {
    val pageWidth = (contentWidth - widthClass.horizontalPadding * 2)
        .coerceAtMost(BilumeWidthTokens.Reading)
        .coerceAtLeast(0.dp)
    return (pageWidth - BilumeSpacing.CardPadding * 2).coerceAtLeast(1.dp)
}

/**
 * 当前动态卡片内容区宽度，供图片降采样档位与单图宽度使用。
 *
 * @param extraInset 嵌套引用/视频/文章块的额外左右留白。
 */
@Composable
internal fun dynamicContentWidth(extraInset: Dp = 0.dp): Dp {
    val contentWidth = currentBilumeContentWidth
    val base = dynamicContentWidthDp(
        contentWidth = contentWidth,
        widthClass = bilumeContentWidthClass(contentWidth),
    )
    return (base - extraInset).coerceAtLeast(1.dp)
}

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
 * A single image uses 4:3 up to 480dp; multi-image grids use square weighted cells with 4dp
 * gaps. Only thumbnails are shown; tapping one opens the fullscreen viewer.
 */
@Composable
internal fun DynamicImageGrid(
    images: List<String>,
    onImageClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    contentInset: Dp = 0.dp,
) {
    val visible = displayedImages(images)
    if (visible.isEmpty()) return
    val spacing = BilumeSpacing.FineGap
    val shape = MaterialTheme.shapes.medium
    val contentWidth = dynamicContentWidth(extraInset = contentInset)
    if (visible.size == 1) {
        val url = visible.first()
        Box(modifier = modifier) {
            DynamicRemoteImage(
                url = url,
                targetWidth = minOf(contentWidth, SingleImageMaxWidth),
                modifier = Modifier
                    .widthIn(max = SingleImageMaxWidth)
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f),
                shape = shape,
                contentDescription = "查看第 1 张动态图片",
                onClick = { onImageClick(url) },
                onClickLabel = "查看大图",
            )
        }
        return
    }
    val columns = imageGridColumns(visible.size)
    val cellTargetWidth = ((contentWidth - spacing * (columns - 1)) / columns).coerceAtLeast(1.dp)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        visible.chunked(columns).forEachIndexed { rowIndex, rowImages ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing),
            ) {
                rowImages.forEachIndexed { columnIndex, url ->
                    val index = rowIndex * columns + columnIndex
                    DynamicRemoteImage(
                        url = url,
                        targetWidth = cellTargetWidth,
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f),
                        shape = shape,
                        contentDescription = "查看第 ${index + 1} 张动态图片",
                        onClick = { onImageClick(url) },
                        onClickLabel = "查看大图",
                    )
                }
                repeat(columns - rowImages.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
