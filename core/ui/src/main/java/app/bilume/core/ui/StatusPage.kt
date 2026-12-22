package app.bilume.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage

/**
 * 页面级状态：加载、空、错误、离线。
 *
 * 文案由调用方提供；[Offline] 使用默认文案“网络不可用 / 检查网络连接后重试”。
 */
@Immutable
sealed interface StatusPageState {
    /** 全页加载中，使用 designsystem 的 LoadingIndicator。 */
    @Immutable
    data object Loading : StatusPageState

    /**
     * 空态：说明为什么空与如何开始。
     *
     * @param title 短标题，例如“还没有收藏”。
     * @param description 一句可行动的说明，例如“去视频页点收藏”。
     * @param actionLabel 可选主操作文案，例如“去登录”；[StatusPage] 收到 `onRetry` 时显示按钮。
     */
    @Immutable
    data class Empty(
        val title: String,
        val description: String,
        val icon: ImageVector = BilumeIcons.Inbox,
        val actionLabel: String? = null,
    ) : StatusPageState

    /**
     * 错误态：说明发生了什么与下一步。
     *
     * @param canRetry 为 true 且 [StatusPage] 收到 `onRetry` 时显示重试按钮。
     */
    @Immutable
    data class Error(
        val title: String,
        val description: String,
        val icon: ImageVector = BilumeIcons.Warning,
        val canRetry: Boolean = true,
    ) : StatusPageState

    /**
     * 离线态：检查网络后重试。
     *
     * @param canRetry 为 true 且 [StatusPage] 收到 `onRetry` 时显示重试按钮。
     */
    @Immutable
    data class Offline(
        val title: String = "网络不可用",
        val description: String = "检查网络连接后重试",
        val canRetry: Boolean = true,
    ) : StatusPageState
}

/**
 * 全页或分块状态页，复用 designsystem 的 [BilumeStateMessage]。
 *
 * 布局为 80dp expressive 形状容器内的 40dp 图标 + 标题 + 一句可行动文案 + 可选重试按钮；
 * 错误内容以 polite liveRegion 宣布。加载态显示 LoadingIndicator。
 *
 * @param state 要展示的状态。
 * @param modifier 布局修饰符；默认填满可用空间。
 * @param onRetry 可选操作或重试回调；用于带 `actionLabel` 的 [StatusPageState.Empty]、
 * 可重试的 [StatusPageState.Error] 或 [StatusPageState.Offline]。
 * @param retryLabel 重试按钮文案，默认“重试”。
 */
@Composable
fun StatusPage(
    state: StatusPageState,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "重试",
) {
    val bilumeState: BilumeState = when (state) {
        StatusPageState.Loading -> BilumeState.Loading
        is StatusPageState.Empty -> BilumeState.Empty(
            title = state.title,
            description = state.description,
            icon = state.icon,
            actionLabel = state.actionLabel,
        )
        is StatusPageState.Error -> BilumeState.Error(
            title = state.title,
            description = state.description,
            icon = state.icon,
            canRetry = state.canRetry,
        )
        is StatusPageState.Offline -> BilumeState.Error(
            title = state.title,
            description = state.description,
            icon = BilumeIcons.WifiOff,
            canRetry = state.canRetry,
        )
    }
    BilumeStateMessage(
        state = bilumeState,
        modifier = modifier,
        onRetry = onRetry,
        retryLabel = retryLabel,
    )
}
