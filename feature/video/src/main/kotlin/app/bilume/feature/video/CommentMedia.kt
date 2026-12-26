package app.bilume.feature.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import app.bilume.core.ui.RichText
import coil3.compose.AsyncImage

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
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (emotes.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                emotes.forEach { (name, url) ->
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
        if (images.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                images.forEachIndexed { index, url ->
                    AsyncImage(
                        model = url,
                        contentDescription = null,
                        modifier = Modifier
                            .size(96.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable(
                                onClickLabel = "查看大图",
                                role = Role.Button,
                            ) { onImageClick(index) }
                            .semantics { contentDescription = "评论图片 ${index + 1}" },
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        }
    }
}
