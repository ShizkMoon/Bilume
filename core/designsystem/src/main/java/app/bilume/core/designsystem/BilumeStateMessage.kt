package app.bilume.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Content state for [BilumeStateMessage].
 */
sealed interface BilumeState {
    /** Full-area loading state using the Material 3 Expressive loading indicator. */
    data object Loading : BilumeState

    /**
     * Empty state: explain why the page is empty and how to start.
     *
     * @param title short state title, for example "还没有收藏".
     * @param description one actionable sentence, for example "去视频页点收藏".
     * @param actionLabel optional primary action label, for example "去登录"; shown when
     * [BilumeStateMessage] receives `onRetry`.
     */
    data class Empty(
        val title: String,
        val description: String,
        val icon: ImageVector = BilumeIcons.Inbox,
        val actionLabel: String? = null,
    ) : BilumeState

    /**
     * Error or offline state: explain what happened and the next step.
     *
     * @param title short error title.
     * @param description one actionable sentence, for example "检查网络连接后重试".
     * @param canRetry when true and [BilumeStateMessage] receives `onRetry`, shows a retry button.
     */
    data class Error(
        val title: String,
        val description: String,
        val icon: ImageVector = BilumeIcons.Warning,
        val canRetry: Boolean = true,
    ) : BilumeState
}

/**
 * Full-area or inline state page for loading, empty, error, and offline states.
 *
 * Layout follows the Bilume guidance: a 40dp icon inside an 80dp expressive shape container,
 * title, one actionable sentence, and an optional retry button. Error content is announced as a
 * polite live region. Callers pass localised copy; the default retry label is "重试".
 *
 * @param state which state to show.
 * @param modifier layout modifier; defaults to filling the available space.
 * @param onRetry optional action or retry handler; used for [BilumeState.Empty] with `actionLabel`
 * and for [BilumeState.Error] with `canRetry = true`.
 * @param retryLabel label of the retry button.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BilumeStateMessage(
    state: BilumeState,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "重试",
) {
    val iconShape: Shape = MaterialShapes.Sunny.toShape()
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            BilumeState.Loading -> BilumeLoading()

            is BilumeState.Empty -> Column(
                modifier = Modifier.widthIn(max = 320.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                StateIcon(
                    icon = state.icon,
                    shape = iconShape,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = state.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (state.actionLabel != null && onRetry != null) {
                    Spacer(Modifier.height(24.dp))
                    BilumeButton(
                        text = state.actionLabel,
                        onClick = onRetry,
                        style = BilumeButtonStyle.Primary,
                    )
                }
            }

            is BilumeState.Error -> Column(
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                StateIcon(
                    icon = state.icon,
                    shape = iconShape,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = state.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (state.canRetry && onRetry != null) {
                    Spacer(Modifier.height(24.dp))
                    BilumeButton(
                        text = retryLabel,
                        onClick = onRetry,
                        style = BilumeButtonStyle.Primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun StateIcon(
    icon: ImageVector,
    shape: Shape,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        modifier = Modifier.size(80.dp),
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            BilumeIcon(
                icon = icon,
                contentDescription = null,
                size = 40.dp,
                tint = contentColor,
            )
        }
    }
}
