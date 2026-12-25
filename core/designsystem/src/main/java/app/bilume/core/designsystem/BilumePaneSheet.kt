package app.bilume.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CornerSize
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Unified pane container for video menus, comment threads, and other secondary panels.
 *
 * Compact and Medium windows use a [ModalBottomSheet] with a drag handle and no top-right close
 * button. Expanded and Large windows, or short-height windows whose caller passes `isWide = true`,
 * use a fixed-width side pane on the right. Both variants expose optional fixed header slots
 * ([title], [headerTrailing], [subheader]) above the scrolling content and a footer slot painted
 * with `surfaceContainer` for input bars or confirm button rows. The drag handle is touch-only: it
 * never dismisses the sheet and no close button is added.
 *
 * Text input, confirm actions, and keyboard/mouse sessions must skip the half-expanded state:
 * pass [requiresFullExpansion] for the first two, a non-null [footer] forces it automatically, and
 * keyboard input mode forces it as well.
 *
 * @param isWide true for the right-side fixed-width pane; false for the modal bottom sheet.
 * @param onDismissRequest called when the user dismisses the pane via scrim, back, or drag.
 * @param modifier layout modifier for the container.
 * @param requiresFullExpansion true when the bottom sheet contains text input or confirm buttons;
 * forces `skipPartiallyExpanded = true`. A non-null [footer] and keyboard input mode force the
 * same even when false.
 * @param wideWidth fixed width of the right side pane. When [Dp.Unspecified], the width is
 * clamp(320dp, available * 0.42, 460dp) from the dialog's available width.
 * @param title optional fixed title slot above the scrolling content.
 * @param headerTrailing optional trailing action slot aligned with [title].
 * @param subheader optional fixed slot below [title], above the scrolling content.
 * @param footer optional footer slot painted with `surfaceContainer`, typically an input bar or
 * action button row; placed below the scrollable content area. A non-null footer forces full
 * expansion of the bottom sheet.
 * @param content pane content; scrolling is the caller's responsibility (use `verticalScroll` or a
 * `LazyColumn` inside this [ColumnScope]).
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
    if (isWide) {
        BilumeSidePane(
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            width = wideWidth,
            title = title,
            headerTrailing = headerTrailing,
            subheader = subheader,
            footer = footer,
            content = content,
        )
    } else {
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
private fun BilumeSidePane(
    onDismissRequest: () -> Unit,
    modifier: Modifier,
    width: Dp,
    title: (@Composable () -> Unit)?,
    headerTrailing: (@Composable () -> Unit)?,
    subheader: (@Composable () -> Unit)?,
    footer: (@Composable () -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val hasHeader = title != null || headerTrailing != null || subheader != null
    val sheetShape = MaterialTheme.shapes.extraLarge
    val sideShape = sheetShape.copy(
        topEnd = CornerSize(0.dp),
        bottomEnd = CornerSize(0.dp),
    )
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val resolvedWidth = if (width == Dp.Unspecified) {
                bilumeSidePaneWidth(maxWidth)
            } else {
                width
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                    .pointerInput(onDismissRequest) {
                        detectTapGestures { onDismissRequest() }
                    },
            )
            Surface(
                modifier = modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(resolvedWidth)
                    .pointerInput(Unit) {
                        // Block scrim dismissal for taps inside the side pane while leaving child
                        // controls free to receive input.
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent()
                            }
                        }
                    },
                shape = sideShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (hasHeader) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(
                                        WindowInsetsSides.Top + WindowInsetsSides.End,
                                    ),
                                ),
                        ) {
                            PaneHeader(
                                title = title,
                                headerTrailing = headerTrailing,
                                subheader = subheader,
                                horizontalPadding = 24.dp,
                            )
                        }
                    }
                    val contentSides = when {
                        hasHeader && footer != null -> WindowInsetsSides.End
                        hasHeader -> WindowInsetsSides.End + WindowInsetsSides.Bottom
                        footer != null -> WindowInsetsSides.Top + WindowInsetsSides.End
                        else -> WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(contentSides))
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        content = content,
                    )
                    if (footer != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .windowInsetsPadding(
                                        WindowInsets.safeDrawing.only(
                                            WindowInsetsSides.Bottom + WindowInsetsSides.End,
                                        ),
                                    )
                                    .padding(horizontal = 24.dp, vertical = 12.dp),
                            ) {
                                footer()
                            }
                        }
                    }
                }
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
