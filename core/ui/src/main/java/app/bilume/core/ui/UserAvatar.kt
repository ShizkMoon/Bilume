package app.bilume.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons

/**
 * 圆形用户头像。
 *
 * 用 Coil 加载头像（追加 96px CDN 尺寸后缀，失败回退原图一次）；加载中或失败时显示
 * tonal 圆形占位，有昵称时显示首字，否则显示人物图标。
 *
 * @param url 头像地址；空白时直接显示占位。
 * @param name 昵称；用于占位首字，不自动作为无障碍描述。
 * @param size 头像直径；评论顶层 32–40dp，回复 24dp。
 * @param contentDescription Avatar 单独出现时的 TalkBack 描述；旁有昵称文本时保持 null。
 */
@Composable
fun UserAvatar(
    url: String?,
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    contentDescription: String? = null,
) {
    val density = LocalDensity.current
    val sizePx = with(density) { size.roundToPx() }.coerceAtLeast(1)
    val sizedUrl = remember(url) { BiliImageUrl.avatar(url) }
    var loadFailed by remember(url) { mutableStateOf(false) }
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(semanticsModifier),
        contentAlignment = Alignment.Center,
    ) {
        val initial = name.trim().firstOrNull()?.toString().orEmpty()
        if (initial.isNotEmpty()) {
            Text(
                text = initial,
                modifier = Modifier.clearAndSetSemantics {},
                style = if (size < 32.dp) {
                    MaterialTheme.typography.labelSmallEmphasized
                } else {
                    MaterialTheme.typography.titleSmallEmphasized
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            BilumeIcon(
                icon = if (loadFailed) BilumeIcons.Warning else BilumeIcons.Person,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                size = if (size < 32.dp) 16.dp else 24.dp,
            )
        }
        BiliImage(
            url = url,
            sizedUrl = sizedUrl,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            widthPx = sizePx,
            heightPx = sizePx,
            onLoadFailed = { loadFailed = it },
        )
    }
}
