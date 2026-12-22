package app.bilume.core.danmaku.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.danmaku.DanmakuSession
import app.bilume.core.danmaku.DanmakuWidthCache
import app.bilume.core.danmaku.ManualDanmakuClock
import app.bilume.core.designsystem.BilumeTheme

private const val PREVIEW_WIDTH_DP = 360
private const val PREVIEW_HEIGHT_DP = 200
private const val PREVIEW_POSITION_MS = 1600L
private const val PREVIEW_STEP_MS = 16L

private fun previewDanmaku(): List<Danmaku> = listOf(
    Danmaku(id = 1, progressMs = 0, mode = DanmakuMode.Scroll, content = "前方高能"),
    Danmaku(id = 2, progressMs = 0, mode = DanmakuMode.Scroll, content = "233333", fontSizeSp = 18, colorRgb = 0xFE0302),
    Danmaku(id = 3, progressMs = 0, mode = DanmakuMode.Scroll, content = "这段不看后悔", fontSizeSp = 36, colorRgb = 0xFFD700),
    Danmaku(id = 4, progressMs = 0, mode = DanmakuMode.Top, content = "顶部弹幕", colorRgb = 0xFFFF00),
    Danmaku(id = 5, progressMs = 0, mode = DanmakuMode.Bottom, content = "底部弹幕", colorRgb = 0x00FF00),
    Danmaku(id = 6, progressMs = 0, mode = DanmakuMode.Reverse, content = "逆向弹幕", colorRgb = 0x89D5FF),
)

/**
 * 静态预览：预推到 [PREVIEW_POSITION_MS] 后以暂停时钟绘制，展示滚动、顶部、底部与逆向弹幕。
 * 不访问网络，不依赖真实播放器。
 */
@Preview(name = "Danmaku overlay", showBackground = true, widthDp = PREVIEW_WIDTH_DP, heightDp = PREVIEW_HEIGHT_DP)
@Composable
private fun DanmakuOverlayPreview() {
    BilumeTheme(darkTheme = true, dynamicColor = false) {
        val density = LocalDensity.current
        val config = remember { DanmakuConfig() }
        val measurer = rememberComposeDanmakuTextMeasurer()
        val session = remember(measurer, density, config) {
            createPrewarmedSession(measurer, config, density, PREVIEW_POSITION_MS)
        }
        val clock = remember { ManualDanmakuClock(positionMs = PREVIEW_POSITION_MS, isPlaying = false) }
        Box(
            modifier = Modifier
                .size(PREVIEW_WIDTH_DP.dp, PREVIEW_HEIGHT_DP.dp)
                .background(Color(0xFF141418)),
        ) {
            DanmakuOverlay(
                session = session,
                clock = clock,
                config = config,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun createPrewarmedSession(
    measurer: ComposeDanmakuTextMeasurer,
    config: DanmakuConfig,
    density: Density,
    positionMs: Long,
): DanmakuSession {
    val session = DanmakuSession(DanmakuWidthCache(measurer))
    session.loadSegment(0, previewDanmaku())
    val viewport = DanmakuOverlayLayout.computeViewport(
        widthPx = with(density) { PREVIEW_WIDTH_DP.dp.roundToPx() },
        heightPx = with(density) { PREVIEW_HEIGHT_DP.dp.roundToPx() },
        density = density.density,
        fontScale = density.fontScale,
    )
    var timeMs = 0L
    while (timeMs <= positionMs) {
        session.frameAt(timeMs, viewport, config)
        timeMs += PREVIEW_STEP_MS
    }
    return session
}
