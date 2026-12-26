package app.bilume.feature.video

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeCircularWavyProgressIndicator
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.ui.BiliImageUrl
import app.bilume.core.ui.RichText
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter

/** 规范化评论图片地址：过滤空白与非法链接，缩略图与全屏查看器共用同一列表。 */
internal fun validCommentImageUrls(images: List<String>): List<String> =
    images.mapNotNull { BiliImageUrl.normalize(it) }

/** 评论图片加载中/失败占位，覆盖在图片请求层上方。 */
@Composable
internal fun CommentImageLoadPlaceholder(
    state: AsyncImagePainter.State,
    modifier: Modifier = Modifier,
) {
    when (state) {
        AsyncImagePainter.State.Empty, is AsyncImagePainter.State.Loading -> Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            BilumeCircularWavyProgressIndicator(modifier = Modifier.size(20.dp))
        }

        is AsyncImagePainter.State.Error -> Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            BilumeIcon(
                icon = BilumeIcons.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                size = 20.dp,
            )
        }

        is AsyncImagePainter.State.Success -> Unit
    }
}

/**
 * 评论正文的原生展示：表情图片、富文本（含链接）与评论图片。
 *
 * 表情占位符从正文文本中移除，改以图片展示；图片直接排列，不套用卡片容器。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CommentBody(
    content: String,
    images: List<String>,
    emotes: Map<String, String>,
    textStyle: TextStyle,
    textColor: Color,
    maxLines: Int,
    overflow: TextOverflow,
    modifier: Modifier = Modifier,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    onImageClick: (Int) -> Unit = {},
) {
    val displayText = remember(content, emotes) {
        emotes.keys.fold(content) { acc, token -> acc.replace(token, "") }.trim()
    }
    val validEmotes = remember(emotes) {
        emotes.mapNotNull { (name, url) -> BiliImageUrl.normalize(url)?.let { name to it } }
    }
    val validImages = remember(images) { validCommentImageUrls(images) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (validEmotes.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                validEmotes.forEach { (name, url) ->
                    AsyncImage(
                        model = url,
                        contentDescription = "表情 $name",
                        modifier = Modifier
                            .size(24.dp)
                            .semantics { contentDescription = "表情 $name" },
                        contentScale = ContentScale.Fit,
                    )
                }
            }
        }
        if (displayText.isNotEmpty()) {
            RichText(
                text = displayText,
                style = textStyle,
                color = textColor,
                maxLines = maxLines,
                overflow = overflow,
                onTextLayout = onTextLayout,
            )
        }
        if (validImages.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                validImages.forEachIndexed { index, url ->
                    CommentImageThumbnail(
                        url = url,
                        contentDescription = "评论图片 ${index + 1}",
                        onClick = { onImageClick(index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentImageThumbnail(
    url: String,
    contentDescription: String,
    onClick: () -> Unit,
) {
    var imageState by remember(url) {
        mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
    }
    Box(
        modifier = Modifier
            .size(96.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(
                onClickLabel = "查看大图",
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
    ) {
        AsyncImage(
            model = url,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            onState = { imageState = it },
        )
        CommentImageLoadPlaceholder(
            state = imageState,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
