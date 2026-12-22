package app.bilume.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade

/**
 * 内部远程图片：用 [sizedUrl] 请求；失败后回退原图一次；再次失败时通知调用方显示占位。
 *
 * 不重试同一个失败地址，不循环请求。
 *
 * @param url 原始地址，用于回退原图与重置重试状态。
 * @param sizedUrl 已拼接 CDN 尺寸后缀的地址；为 null 时不发起请求。
 * @param widthPx 目标宽度像素；与 [heightPx] 都大于 0 时显式设置解码尺寸。
 * @param onLoadFailed true 表示尺寸地址与原图都失败；false 表示加载成功。
 */
@Composable
internal fun BiliImage(
    url: String?,
    sizedUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    widthPx: Int = 0,
    heightPx: Int = 0,
    contentScale: ContentScale = ContentScale.Crop,
    onLoadFailed: (Boolean) -> Unit = {},
) {
    if (sizedUrl == null) return
    val context = LocalPlatformContext.current
    var retriedOriginal by remember(sizedUrl) { mutableStateOf(false) }
    val fallbackUrl = remember(url) { BiliImageUrl.original(url) }
    val requestUrl = remember(sizedUrl, fallbackUrl, retriedOriginal) {
        if (retriedOriginal) fallbackUrl ?: sizedUrl else sizedUrl
    }
    val request = remember(context, requestUrl, widthPx, heightPx) {
        ImageRequest.Builder(context)
            .data(requestUrl)
            .apply {
                if (widthPx > 0 && heightPx > 0) {
                    size(widthPx, heightPx)
                }
            }
            .crossfade(false)
            .allowHardware(true)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        onState = { state ->
            when (state) {
                is AsyncImagePainter.State.Success -> onLoadFailed(false)
                is AsyncImagePainter.State.Error -> {
                    if (!retriedOriginal && fallbackUrl != null && fallbackUrl != requestUrl) {
                        retriedOriginal = true
                    } else {
                        onLoadFailed(true)
                    }
                }
                else -> Unit
            }
        },
    )
}
