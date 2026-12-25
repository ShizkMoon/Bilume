package app.bilume.core.designsystem

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 不确定进度在 Reduce Motion 下固定的进度帧。
 *
 * Material 确定进度指示器接受固定进度时是静态绘制，因此同一原生控件仍保留进度语义，
 * 同时不再播放旋转、波浪或形状变形动画。
 */
internal const val BilumeRestingProgress: Float = 0.5f

/** 返回 Reduce Motion 下的静止进度；未开启 Reduce Motion 时返回 null，表示正常播放动画。 */
internal fun bilumeRestingProgress(reduceMotion: Boolean): Float? =
    if (reduceMotion) BilumeRestingProgress else null

private fun Modifier.progressSemantics(
    contentDescription: String?,
    liveRegion: LiveRegionMode?,
): Modifier {
    if (contentDescription == null && liveRegion == null) return this
    return semantics {
        if (contentDescription != null) this.contentDescription = contentDescription
        if (liveRegion != null) this.liveRegion = liveRegion
    }
}

/**
 * Material 3 Expressive 加载指示器，开启 Reduce Motion 时绘制静态确定进度帧。
 *
 * @param modifier 布局修饰符。
 * @param contentDescription 可选无障碍说明，例如“正在加载更多”。
 * @param liveRegion 可选无障碍播报策略，加载更多等异步状态使用 [LiveRegionMode.Polite]。
 * @param color 指示器颜色；默认使用 Material 加载指示器颜色。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BilumeLoading(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    liveRegion: LiveRegionMode? = null,
    color: Color = LoadingIndicatorDefaults.indicatorColor,
) {
    val resting = bilumeRestingProgress(rememberReduceMotion())
    val target = modifier.progressSemantics(contentDescription, liveRegion)
    if (resting != null) {
        LoadingIndicator(
            progress = { resting },
            modifier = target,
            color = color,
        )
    } else {
        LoadingIndicator(
            modifier = target,
            color = color,
        )
    }
}

/**
 * 不确定圆形进度指示器；Reduce Motion 下改为固定进度的原生确定指示器。
 */
@Composable
fun BilumeCircularProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.circularColor,
    strokeWidth: Dp = 4.dp,
    trackColor: Color = ProgressIndicatorDefaults.circularTrackColor,
    contentDescription: String? = null,
    liveRegion: LiveRegionMode? = null,
) {
    val resting = bilumeRestingProgress(rememberReduceMotion())
    val target = modifier.progressSemantics(contentDescription, liveRegion)
    if (resting != null) {
        CircularProgressIndicator(
            progress = { resting },
            modifier = target,
            color = color,
            strokeWidth = strokeWidth,
            trackColor = trackColor,
        )
    } else {
        CircularProgressIndicator(
            modifier = target,
            color = color,
            strokeWidth = strokeWidth,
            trackColor = trackColor,
        )
    }
}

/**
 * 不确定波浪圆形进度指示器；Reduce Motion 下退回静态固定进度的原生圆形指示器。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BilumeCircularWavyProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = WavyProgressIndicatorDefaults.indicatorColor,
    trackColor: Color = WavyProgressIndicatorDefaults.trackColor,
    contentDescription: String? = null,
    liveRegion: LiveRegionMode? = null,
) {
    val resting = bilumeRestingProgress(rememberReduceMotion())
    val target = modifier.progressSemantics(contentDescription, liveRegion)
    if (resting != null) {
        CircularProgressIndicator(
            progress = { resting },
            modifier = target,
            color = color,
            trackColor = trackColor,
        )
    } else {
        CircularWavyProgressIndicator(
            modifier = target,
            color = color,
            trackColor = trackColor,
        )
    }
}

/**
 * 确定线性进度指示器；确定进度本身是静态绘制，不依赖 Reduce Motion。
 */
@Composable
fun BilumeLinearProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.linearColor,
    trackColor: Color = ProgressIndicatorDefaults.linearTrackColor,
    contentDescription: String? = null,
) {
    val clamped = { progress().coerceIn(0f, 1f) }
    LinearProgressIndicator(
        progress = clamped,
        modifier = modifier.progressSemantics(contentDescription, null),
        color = color,
        trackColor = trackColor,
    )
}

/**
 * 确定波浪线性进度指示器；Reduce Motion 下退回静态直线进度条，
 * 并保持与 Material 默认一致的 4dp 轨道。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BilumeWavyLinearProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.linearColor,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    val clamped = { progress().coerceIn(0f, 1f) }
    if (rememberReduceMotion()) {
        LinearProgressIndicator(
            progress = clamped,
            modifier = modifier,
            color = color,
            trackColor = trackColor,
        )
    } else {
        LinearWavyProgressIndicator(
            progress = clamped,
            modifier = modifier,
            color = color,
            trackColor = trackColor,
        )
    }
}
