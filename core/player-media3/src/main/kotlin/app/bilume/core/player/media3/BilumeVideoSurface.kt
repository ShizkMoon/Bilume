@file:Suppress("UnstableApiUsage")

package app.bilume.core.player.media3

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import app.bilume.core.player.BilumePlayerSurface
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState

/**
 * 视频表面类型。
 */
enum class BilumeVideoSurfaceType {
    SurfaceView,
    TextureView,
}

/**
 * Bilume 唯一的 Compose 视频表面入口（docs/player-engine.md §2、§9）。
 *
 * 使用 media3-ui-compose 的 [PlayerSurface] 绑定 [engine] 的底层 Player：
 * - 只管理表面挂载/卸载，不创建、不释放引擎；表面销毁不会停止播放；
 * - 切换表面类型或重组时保持同一个 Player，播放不中断；
 * - 按视频宽高比等比缩放并在容器内居中，不拉伸画面；尺寸未知时铺满容器；
 * - 传入非 Media3 引擎或已释放引擎时渲染空 [Box]；
 * - 画中画模式由 feature 宿主负责，本组件不声明 PiP 参数。
 */
@Composable
fun BilumeVideoSurface(
    engine: PlayerEngine,
    modifier: Modifier = Modifier,
    surfaceType: BilumeVideoSurfaceType = BilumeVideoSurfaceType.SurfaceView,
) {
    val observable = engine as? Media3ObservablePlayerAccess
    val player = if (observable != null) {
        val surfaceState by observable.media3PlayerSurfaceFlow.collectAsState()
        surfaceState
    } else {
        (engine as? Media3PlayerAccess)?.media3PlayerForSurface
    }
    if (player == null) {
        Box(modifier)
        return
    }
    val playerState by engine.state.collectAsState()
    val aspectRatio = (playerState as? PlayerState.Ready)?.let {
        videoSurfaceAspectRatio(it.videoWidth, it.videoHeight)
    }
    val surfaceOwner = engine as? BilumePlayerSurface
    DisposableEffect(surfaceOwner, player) {
        surfaceOwner?.attach()
        onDispose {
            surfaceOwner?.detach()
        }
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        PlayerSurface(
            player = player,
            modifier = if (aspectRatio != null) {
                Modifier.aspectRatio(aspectRatio)
            } else {
                Modifier.matchParentSize()
            },
            surfaceType = when (surfaceType) {
                BilumeVideoSurfaceType.SurfaceView -> SURFACE_TYPE_SURFACE_VIEW
                BilumeVideoSurfaceType.TextureView -> SURFACE_TYPE_TEXTURE_VIEW
            },
        )
    }
}

internal fun videoSurfaceAspectRatio(videoWidth: Int, videoHeight: Int): Float? =
    if (videoWidth > 0 && videoHeight > 0) {
        videoWidth.toFloat() / videoHeight.toFloat()
    } else {
        null
    }
