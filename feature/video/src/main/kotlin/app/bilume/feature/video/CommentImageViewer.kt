package app.bilume.feature.video

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeMediaTheme
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter

/**
 * 评论图片的全屏查看器。
 *
 * 单张图支持捏合缩放与双击放大/还原；多张图可左右翻页。打开时隐藏状态栏，关闭后恢复。
 */
@Composable
internal fun CommentImageViewer(
    images: List<String>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val validImages = remember(images) { validCommentImageUrls(images) }
    if (validImages.isEmpty()) return
    val startIndex = remember(initialIndex, validImages) {
        initialIndex.coerceIn(0, validImages.lastIndex)
    }
    val pagerState = rememberPagerState(initialPage = startIndex) { validImages.size }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            dialogWindow?.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
            )
            val controller = dialogWindow?.let {
                WindowCompat.getInsetsController(it, it.decorView)
            }
            var wasHidden = false
            if (controller != null) {
                controller.hide(WindowInsetsCompat.Type.statusBars())
                wasHidden = true
            }
            onDispose {
                if (wasHidden) controller?.show(WindowInsetsCompat.Type.statusBars())
            }
        }

        BilumeMediaTheme {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim)
                .semantics { contentDescription = "图片查看器" },
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                ZoomableCommentImage(
                    url = validImages[page],
                    contentDescription = "评论图片 ${page + 1}",
                )
            }
            if (validImages.size > 1) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${validImages.size}",
                    style = MaterialTheme.typography.labelMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 24.dp)
                        .semantics { contentDescription = "第 ${pagerState.currentPage + 1} 张，共 ${validImages.size} 张" },
                )
            }
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(12.dp)
                        .size(48.dp)
                        .semantics { contentDescription = "关闭图片" },
                ) {
                    BilumeIcon(
                        icon = BilumeIcons.Close,
                        contentDescription = null,
                        size = 24.dp,
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun ZoomableCommentImage(
    url: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var imageState by remember(url) {
        mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(url) {
                detectTapGestures(
                    onDoubleTap = { tap ->
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = ViewerDoubleTapScale
                            val dx = (containerSize.width / 2f - tap.x) * (ViewerDoubleTapScale - 1f)
                            val dy = (containerSize.height / 2f - tap.y) * (ViewerDoubleTapScale - 1f)
                            offset = Offset(
                                x = clampViewerOffset(dx, containerSize.width, ViewerDoubleTapScale),
                                y = clampViewerOffset(dy, containerSize.height, ViewerDoubleTapScale),
                            )
                        }
                    },
                )
            }
            // 双指缩放或已经放大时才接管手势；1x 下的单指横滑放行给 HorizontalPager 翻页。
            .pointerInput(url) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        val multiTouch = event.changes.count { it.pressed } > 1
                        if (!multiTouch && scale <= ViewerMinScale) continue

                        val nextScale = (scale * zoom).coerceIn(ViewerMinScale, ViewerMaxScale)
                        scale = nextScale
                        offset = if (nextScale <= ViewerMinScale) {
                            Offset.Zero
                        } else {
                            Offset(
                                x = clampViewerOffset(offset.x + pan.x, containerSize.width, nextScale),
                                y = clampViewerOffset(offset.y + pan.y, containerSize.height, nextScale),
                            )
                        }
                        event.changes.forEach { if (it.pressed) it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        AsyncImage(
            model = url,
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentScale = ContentScale.Fit,
            onState = { imageState = it },
        )
        CommentImageLoadPlaceholder(
            state = imageState,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private fun clampViewerOffset(value: Float, extent: Int, currentScale: Float): Float {
    val max = (extent * (currentScale - 1f) / 2f).coerceAtLeast(0f)
    return value.coerceIn(-max, max)
}

private const val ViewerMinScale = 1f
private const val ViewerMaxScale = 4f
private const val ViewerDoubleTapScale = 2f
