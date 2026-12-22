@file:Suppress("UnstableApiUsage")

package app.bilume.core.player.media3

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.bilume.core.player.PlayerEngine

/**
 * 与 docs/player-engine.md 及 core:player 命名对齐的兼容入口，委托给 [BilumeVideoSurface]。
 */
@Composable
fun BilumePlayerSurface(
    engine: PlayerEngine,
    modifier: Modifier = Modifier,
    surfaceType: BilumeVideoSurfaceType = BilumeVideoSurfaceType.SurfaceView,
) {
    BilumeVideoSurface(
        engine = engine,
        modifier = modifier,
        surfaceType = surfaceType,
    )
}
