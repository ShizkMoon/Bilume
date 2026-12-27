package app.bilume.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Unified pane container for video menus, comment threads, and other secondary panels.
 *
 * 所有窗口尺寸统一使用官方 [ModalBottomSheet]，由 M3 处理拖拽手柄、遮罩、返回与无障碍。
 * [isWide] 与 [wideWidth] 仅为调用方兼容保留，不再改变组件类型。
 *
 * Text input, confirm actions, and keyboard/mouse sessions must skip the half-expanded state:
 * pass [requiresFullExpansion] for the first two, a non-null [footer] forces it automatically, and
 * keyboard input mode forces it as well.
 */
@Composable
fun BilumePaneSheet(
    isWide: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    requiresFullExpansion: Boolean = false,
    wideWidth: Dp = Dp.Unspecified,
    title: (@Composable () -> Unit)? = null,
    headerTrailing: (@Composable () -> Unit)? = null,
    subheader: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val keyboardInput = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    BilumeBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        forceSkipPartiallyExpanded = bilumePaneSheetSkipsPartialExpansion(
            requiresFullExpansion = requiresFullExpansion,
            hasFooter = footer != null,
            keyboardInput = keyboardInput,
        ),
        title = title,
        headerTrailing = headerTrailing,
        subheader = subheader,
        footer = footer,
        content = content,
    )
}

internal fun bilumePaneSheetSkipsPartialExpansion(
    requiresFullExpansion: Boolean,
    hasFooter: Boolean,
    keyboardInput: Boolean,
): Boolean = requiresFullExpansion || hasFooter || keyboardInput

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BilumeBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier,
    forceSkipPartiallyExpanded: Boolean,
    title: (@Composable () -> Unit)?,
    headerTrailing: (@Composable () -> Unit)?,
    subheader: (@Composable () -> Unit)?,
    footer: (@Composable () -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val enabledValues = if (forceSkipPartiallyExpanded) {
        setOf(SheetValue.Hidden, SheetValue.Expanded)
    } else {
        setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
    }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = enabledValues,
    )
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PaneHeader(
                title = title,
                headerTrailing = headerTrailing,
                subheader = subheader,
                horizontalPadding = 16.dp,
            )
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth(),
                content = content,
            )
            if (footer != null) {
                PaneFooter(footer)
            }
        }
    }
}

@Composable
private fun PaneHeader(
    title: (@Composable () -> Unit)?,
    headerTrailing: (@Composable () -> Unit)?,
    subheader: (@Composable () -> Unit)?,
    horizontalPadding: Dp,
) {
    if (title == null && headerTrailing == null && subheader == null) return
    Column(modifier = Modifier.fillMaxWidth()) {
        if (title != null || headerTrailing != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (title != null) {
                    Box(modifier = Modifier.weight(1f)) {
                        title()
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                if (headerTrailing != null) {
                    Box(modifier = Modifier.padding(start = 8.dp)) {
                        headerTrailing()
                    }
                }
            }
        }
        if (subheader != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = horizontalPadding, end = horizontalPadding, bottom = 8.dp),
            ) {
                subheader()
            }
        }
    }
}

@Composable
private fun PaneFooter(footer: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            footer()
        }
    }
}
