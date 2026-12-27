package app.bilume.core.danmaku.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import app.bilume.core.danmaku.DanmakuClock
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.danmaku.DanmakuSession
import app.bilume.core.danmaku.DanmakuViewport
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 弹幕覆盖层（docs/danmaku-engine.md §5–§9）。
 *
 * 唯一的公开绘制入口：接收引擎会话、播放时钟与显示配置，在 Compose `Canvas` 的 draw
 * 阶段调用 [DanmakuSession.frameAt] 并绘制文字。覆盖层不读取播放位置到 composition、
 * 不拦截触摸、不持有定时器线程。
 *
 * - 播放中：`LaunchedEffect` 内用 `withFrameNanos` 每帧读取 [DanmakuOverlayClock.currentPositionMs]
 *   写入 draw 阶段读取的状态；进度变化只重绘 draw，不触发重组/重排。
 * - 暂停：退出帧循环，每 120ms 轮询位置；位置变化（seek）才写入状态并触发一次重绘。
 * - 尺寸/字幕区：`onSizeChanged` 与 [bottomReservePx] 变化时用
 *   [DanmakuOverlayLayout.computeViewport] 重建视口，由引擎重置轨道并从当前位置重新调度。
 * - 测量：会话与绘制共享同一份文本度量缓存（[ComposeDanmakuTextMetrics]），宽度直接取自
 *   布局测量结果，同一 `(content, fontSizePx)` 每帧只测一次；每帧新测量条数由会话按质量
 *   级别控制（12/8/4 条），LRU 上限 4096 条；颜色/透明度/阴影只在绘制参数中传入。
 * - 降级：每帧计时从 `frameAt` 之前开始，覆盖过滤、调度与文本测量；测量耗时另作为
 *   独立样本输入 [DanmakuQualityPolicy]。超标时依次关闭阴影、降低每帧新测量条数、生成上限与活跃上限
 *   （[DanmakuQualityPolicy] 驱动 [DanmakuSession.setQualityLevel]），不改变时间与速度。
 * - 裁剪：只在 Canvas 范围内绘制；换行符在测量前替换为空格，超宽文本由引擎按 `w > W` 调度。
 *
 * @param session 弹幕会话；分段载入、过滤与 pool 规则由会话/引擎处理。
 * @param clock 播放时钟；播放状态用 `StateFlow<Boolean>` 观察，进度每帧直接读取。
 * @param config 显示配置（透明度、字号、速度、区域、过滤、阴影、上限等）。
 * @param modifier 覆盖层修饰符；不拦截指针事件，调用方可在其上叠加控件。
 * @param bottomReservePx 底部保留高度（px，字幕/安全区），从可播放区底部扣除。
 * @param fontFamily 弹幕字体族，默认系统字体 [FontFamily.Default]。
 */
@Composable
fun DanmakuOverlay(
    session: DanmakuSession,
    clock: DanmakuOverlayClock,
    config: DanmakuConfig,
    modifier: Modifier = Modifier,
    bottomReservePx: Float = 0f,
    fontFamily: FontFamily = FontFamily.Default,
) {
    val overlayClock = remember(clock) { FlowOverlayClock(clock) }
    DanmakuOverlayInternal(
        session = session,
        clock = overlayClock,
        config = config,
        modifier = modifier,
        bottomReservePx = bottomReservePx,
        fontFamily = fontFamily,
    )
}

/**
 * [DanmakuOverlay] 的 core:danmaku [DanmakuClock] 重载。
 *
 * 同步 `isPlaying` 时钟在播放循环每帧、暂停轮询每 120ms 同步到内部 `StateFlow`，
 * 行为与 [DanmakuOverlayClock] 重载一致；需要零额外轮询时使用前者。
 */
@Composable
fun DanmakuOverlay(
    session: DanmakuSession,
    clock: DanmakuClock,
    config: DanmakuConfig,
    modifier: Modifier = Modifier,
    bottomReservePx: Float = 0f,
    fontFamily: FontFamily = FontFamily.Default,
) {
    val overlayClock = remember(clock) { PollingOverlayClock(clock) }
    DanmakuOverlayInternal(
        session = session,
        clock = overlayClock,
        config = config,
        modifier = modifier,
        bottomReservePx = bottomReservePx,
        fontFamily = fontFamily,
    )
}

@Composable
private fun DanmakuOverlayInternal(
    session: DanmakuSession,
    clock: OverlayClock,
    config: DanmakuConfig,
    modifier: Modifier,
    bottomReservePx: Float,
    fontFamily: FontFamily,
) {
    val density = LocalDensity.current
    val densityState = rememberUpdatedState(density)
    val textMeasurer = rememberTextMeasurer(cacheSize = 0)
    val measurer = remember(textMeasurer, fontFamily) {
        ComposeDanmakuTextMeasurer(
            textMeasurer = textMeasurer,
            densityProvider = { densityState.value },
            fontFamily = fontFamily,
        )
    }
    val fallbackMetrics = remember(measurer) { ComposeDanmakuTextMetrics(measurer) }
    val sessionMetrics = session.textMetrics as? ComposeDanmakuTextMetrics
    val metrics = sessionMetrics ?: fallbackMetrics
    val quality = remember { DanmakuQualityPolicy() }
    val shadowColor = MaterialTheme.colorScheme.scrim.copy(alpha = SHADOW_ALPHA)
    val textShadow = remember(shadowColor) {
        Shadow(
            color = shadowColor,
            offset = Offset(SHADOW_OFFSET_PX, SHADOW_OFFSET_PX),
            blurRadius = SHADOW_BLUR_PX,
        )
    }

    val nowMs = remember { mutableLongStateOf(clock.currentPositionMs().coerceAtLeast(0L)) }
    val sizeState = remember { mutableStateOf(IntSize.Zero) }
    val viewportState = remember { mutableStateOf<DanmakuViewport?>(null) }
    val buildViewport = remember(density, bottomReservePx) {
        { size: IntSize ->
            DanmakuOverlayLayout.computeViewport(
                widthPx = size.width,
                heightPx = size.height,
                density = density.density,
                fontScale = density.fontScale,
                bottomReservePx = bottomReservePx,
            )
        }
    }
    LaunchedEffect(buildViewport) {
        val size = sizeState.value
        if (size.width > 0 && size.height > 0) {
            viewportState.value = buildViewport(size)
        }
    }

    val playingState = clock.isPlaying.collectAsState()
    val playing = playingState.value
    LaunchedEffect(playing, config.enabled) {
        if (!config.enabled) return@LaunchedEffect
        if (playing) {
            while (isActive) {
                withFrameNanos {
                    clock.refreshPlayingState()
                    nowMs.longValue = clock.currentPositionMs().coerceAtLeast(0L)
                }
            }
        } else {
            while (isActive) {
                clock.refreshPlayingState()
                val position = clock.currentPositionMs().coerceAtLeast(0L)
                if (position != nowMs.longValue) {
                    nowMs.longValue = position
                }
                delay(PAUSED_POLL_INTERVAL_MS)
            }
        }
    }

    val sessionClock = remember(nowMs, playingState) {
        object : DanmakuClock {
            override val isPlaying: Boolean
                get() = playingState.value

            override fun currentPositionMs(): Long = nowMs.longValue
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                sizeState.value = size
                viewportState.value = buildViewport(size)
            },
    ) {
        val viewport = viewportState.value ?: return@Canvas
        if (!config.enabled) {
            session.frameAt(sessionClock, viewport, config)
            return@Canvas
        }
        val frameStartNanos = System.nanoTime()
        session.setQualityLevel(quality.level)
        val effectiveConfig = quality.effectiveConfig(config)
        val frame = session.frameAt(sessionClock, viewport, effectiveConfig)
        quality.recordMeasurement(session.lastFrameMeasurementNanos, frameStartNanos)
        val shadow = if (effectiveConfig.shadow) textShadow else null
        // 共享会话度量时预算已由 frameAt 在首次测量前重置；回退度量在此重置。
        if (sessionMetrics == null) metrics.beginFrame(quality.measurementBudget)
        clipRect(left = 0f, top = 0f, right = size.width, bottom = size.height) {
            val items = frame.items
            var index = 0
            val count = items.size
            while (index < count) {
                val item = items[index]
                val layout = metrics.layoutFor(item.content, item.fontSizePx)
                if (layout != null) {
                    drawText(
                        textLayoutResult = layout,
                        color = Color(item.colorArgb),
                        topLeft = Offset(item.x, item.y),
                        alpha = item.alpha,
                        shadow = if (item.shadow) shadow else null,
                    )
                }
                index++
            }
        }
        quality.recordFrame(System.nanoTime() - frameStartNanos, frameStartNanos)
    }
}

private const val PAUSED_POLL_INTERVAL_MS = 120L
private const val SHADOW_ALPHA = 0.8f
private const val SHADOW_OFFSET_PX = 1.5f
private const val SHADOW_BLUR_PX = 3f
