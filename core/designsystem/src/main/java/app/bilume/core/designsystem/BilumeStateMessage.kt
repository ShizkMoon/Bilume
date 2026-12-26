package app.bilume.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
 *
 * This is the single state model for loading, empty, error, and offline screens. Existing
 * `StatusPageState` callers keep working through their thin wrapper in `core:ui`.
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
     * [BilumeStateMessage] receives an action handler.
     */
    data class Empty(
        val title: String,
        val description: String,
        val icon: ImageVector = BilumeIcons.Inbox,
        val actionLabel: String? = null,
    ) : BilumeState

    /**
     * Error state: explain what happened and the next step.
     *
     * @param title short error title.
     * @param description one actionable sentence, for example "检查网络连接后重试".
     * @param canRetry when true and [BilumeStateMessage] receives a handler, shows a retry button.
     */
    data class Error(
        val title: String,
        val description: String,
        val icon: ImageVector = BilumeIcons.Warning,
        val canRetry: Boolean = true,
    ) : BilumeState

    /**
     * Offline state: the network is unavailable; check the connection and retry.
     *
     * @param canRetry when true and [BilumeStateMessage] receives a handler, shows a retry button.
     */
    data class Offline(
        val title: String = "网络不可用",
        val description: String = "检查网络连接后重试",
        val canRetry: Boolean = true,
    ) : BilumeState
}

/**
 * Full-area state page for loading, empty, error, and offline states.
 *
 * Layout follows the Bilume guidance: a 40dp icon inside an 80dp expressive shape container,
 * title, one actionable sentence, and an optional retry button. Loading content is announced
 * politely through a live region so screen readers report the state without interrupting.
 * Error and offline content are announced as an assertive live region so screen readers report
 * failures immediately. Callers pass localised copy; the default retry label is "重试".
 *
 * @param state which state to show.
 * @param modifier layout modifier; defaults to filling the available space.
 * @param onRetry optional action or retry handler; used for [BilumeState.Empty] with `actionLabel`,
 * for [BilumeState.Error] with `canRetry = true`, and for [BilumeState.Offline] with
 * `canRetry = true`.
 * @param retryLabel label of the retry button; defaults to "重试".
 * @param loadingContentDescription screen-reader label for [BilumeState.Loading]; defaults to
 * "正在加载".
 */
@Composable
fun BilumeStateMessage(
    state: BilumeState,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "重试",
    loadingContentDescription: String = "正在加载",
) {
    when (state) {
        BilumeState.Loading -> Box(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            BilumeLoading(
                contentDescription = loadingContentDescription,
                liveRegion = LiveRegionMode.Polite,
            )
        }

        is BilumeState.Empty -> BilumeStateMessage(
            icon = state.icon,
            title = state.title,
            body = state.description,
            modifier = modifier,
            actionLabel = state.actionLabel.takeIf { onRetry != null },
            onAction = onRetry,
            isError = false,
        )

        is BilumeState.Error -> BilumeStateMessage(
            icon = state.icon,
            title = state.title,
            body = state.description,
            modifier = modifier,
            actionLabel = retryLabel.takeIf { state.canRetry && onRetry != null },
            onAction = onRetry,
            isError = true,
        )

        is BilumeState.Offline -> BilumeStateMessage(
            icon = BilumeIcons.WifiOff,
            title = state.title,
            body = state.description,
            modifier = modifier,
            actionLabel = retryLabel.takeIf { state.canRetry && onRetry != null },
            onAction = onRetry,
            isError = true,
        )
    }
}

/**
 * Complete primitive contract for an icon/title/body/action state message.
 *
 * Use this overload when you already hold the individual fields; it is also the rendering path
 * behind the [BilumeState] overload. Error content gets an assertive live region
 * (`LiveRegionMode.Assertive`). The default 80dp icon container is 40dp inside a `Sunny` shape;
 * the text column caps at 320dp for empty states and 360dp for error states.
 *
 * @param icon 40dp icon shown inside the expressive shape container.
 * @param title short state title.
 * @param body one actionable sentence describing the next step.
 * @param modifier layout modifier; defaults to filling the available space.
 * @param actionLabel optional primary action label; shown only when [onAction] is non-null.
 * @param onAction primary action or retry handler.
 * @param isError true for error and offline content: uses `errorContainer` and an assertive live
 * region; false for empty content using `surfaceContainerHigh` with no live region.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BilumeStateMessage(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    isError: Boolean = false,
) {
    val iconShape: Shape = MaterialShapes.Sunny.toShape()
    val liveRegionModifier = if (isError) {
        Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = if (isError) 360.dp else 320.dp)
                .then(liveRegionModifier),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StateIcon(
                icon = icon,
                shape = iconShape,
                containerColor = if (isError) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMediumEmphasized,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(24.dp))
                BilumeButton(
                    text = actionLabel,
                    onClick = onAction,
                    style = BilumeButtonStyle.Primary,
                )
            }
        }
    }
}

/**
 * Compact inline variant of [BilumeStateMessage] for errors embedded inside loaded content.
 *
 * The row keeps the surrounding list visible while still announcing failures through an assertive
 * live region. Use it for refresh and pagination failures that already have in-memory content; use
 * the full-area [BilumeStateMessage] when the page itself cannot render meaningful content.
 *
 * @param state inline state to render. Error and offline states use error-container colors;
 * empty states use surface-container colors; loading renders a compact progress row.
 * @param modifier layout modifier; the row fills the available width and keeps a 48dp minimum
 * touch height.
 * @param onRetry optional retry or action handler.
 * @param retryLabel retry label for error and offline states; empty states use their own
 * `actionLabel`.
 */
@Composable
fun BilumeInlineStateMessage(
    state: BilumeState,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "重试",
) {
    val content = when (state) {
        BilumeState.Loading -> InlineStateContent(
            icon = null,
            title = "正在加载",
            body = null,
            actionLabel = null,
            isError = false,
        )
        is BilumeState.Empty -> InlineStateContent(
            icon = state.icon,
            title = state.title,
            body = state.description,
            actionLabel = state.actionLabel.takeIf { onRetry != null },
            isError = false,
        )
        is BilumeState.Error -> InlineStateContent(
            icon = state.icon,
            title = state.title,
            body = state.description,
            actionLabel = retryLabel.takeIf { state.canRetry && onRetry != null },
            isError = true,
        )
        is BilumeState.Offline -> InlineStateContent(
            icon = BilumeIcons.WifiOff,
            title = state.title,
            body = state.description,
            actionLabel = retryLabel.takeIf { state.canRetry && onRetry != null },
            isError = true,
        )
    }
    val containerColor = if (content.isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (content.isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val liveRegionModifier = if (content.isError) {
        Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
    } else {
        Modifier
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = BilumeWidthTokens.InlineStateMax)
                .fillMaxWidth()
                .then(liveRegionModifier),
            shape = MaterialTheme.shapes.large,
            color = containerColor,
            contentColor = contentColor,
        ) {
            Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = BilumeSpacing.TouchTarget)
                .padding(
                    start = BilumeSpacing.CardPadding,
                    end = BilumeSpacing.CompactGap,
                    top = BilumeSpacing.FineGap,
                    bottom = BilumeSpacing.FineGap,
                ),
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state == BilumeState.Loading) {
                BilumeLoading()
            } else if (content.icon != null) {
                BilumeIcon(
                    icon = content.icon,
                    contentDescription = null,
                    size = 20.dp,
                    tint = contentColor,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = content.title,
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = contentColor,
                )
                content.body?.let { body ->
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (content.isError) {
                            contentColor
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            if (content.actionLabel != null && onRetry != null) {
                BilumeButton(
                    text = content.actionLabel,
                    onClick = onRetry,
                    style = BilumeButtonStyle.Secondary,
                )
            }
            }
        }
    }
}

private data class InlineStateContent(
    val icon: ImageVector?,
    val title: String,
    val body: String?,
    val actionLabel: String?,
    val isError: Boolean,
)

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
