package app.bilume.feature.dynamic

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.ui.RichTextSegment
import app.bilume.core.ui.parseRichText

/**
 * Plain text with http/https links; long content collapses to [collapsedMaxLines] lines.
 *
 * Uses the same link sanitising as `core:ui` RichText. Overflow is measured with
 * [rememberTextMeasurer] inside the layout pass so the expand control only appears when the
 * collapsed text actually overflows, without writing layout results back to composition state.
 */
@Composable
internal fun ExpandableRichText(
    text: String,
    modifier: Modifier = Modifier,
    collapsedMaxLines: Int = 6,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = MaterialTheme.colorScheme.onSurface,
    onLinkClick: ((String) -> Unit)? = null,
) {
    if (text.isBlank()) return
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    val linkColor = MaterialTheme.colorScheme.primary
    val segments = remember(text) { parseRichText(text) }
    val annotated = remember(segments, linkColor, onLinkClick) {
        buildAnnotatedString {
            segments.forEach { segment ->
                when (segment) {
                    is RichTextSegment.Plain -> append(segment.text)
                    is RichTextSegment.Link -> {
                        val linkStyle = TextLinkStyles(
                            style = SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                            ),
                        )
                        val link = if (onLinkClick != null) {
                            LinkAnnotation.Clickable(
                                tag = segment.url,
                                styles = linkStyle,
                                linkInteractionListener = { onLinkClick(segment.url) },
                            )
                        } else {
                            LinkAnnotation.Url(
                                url = segment.url,
                                styles = linkStyle,
                            )
                        }
                        withLink(link) {
                            append(segment.text)
                        }
                    }
                }
            }
        }
    }
    val textMeasurer = rememberTextMeasurer()
    val toggleLabel = expandControlLabel(expanded)
    Layout(
        modifier = modifier,
        content = {
            Text(
                text = annotated,
                style = style,
                color = color,
                maxLines = if (expanded) Int.MAX_VALUE else collapsedMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier
                    .heightIn(min = BilumeSpacing.TouchTarget)
                    .testTag("dynamic-expand"),
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
            ) {
                Text(
                    text = toggleLabel,
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
        },
    ) { measurables, constraints ->
        val textPlaceable = measurables[0].measure(
            constraints.copy(minWidth = 0, minHeight = 0),
        )
        val collapsedOverflow = !expanded && textMeasurer.measure(
            text = annotated,
            style = style,
            overflow = TextOverflow.Ellipsis,
            softWrap = true,
            maxLines = collapsedMaxLines,
            constraints = Constraints(maxWidth = constraints.maxWidth),
            layoutDirection = layoutDirection,
        ).hasVisualOverflow
        val buttonPlaceable = if (expandControlVisible(expanded, collapsedOverflow)) {
            measurables[1].measure(constraints.copy(minWidth = 0, minHeight = 0))
        } else {
            null
        }
        val width = maxOf(textPlaceable.width, buttonPlaceable?.width ?: 0)
            .coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (textPlaceable.height + (buttonPlaceable?.height ?: 0))
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            textPlaceable.placeRelative(0, 0)
            buttonPlaceable?.placeRelative(0, textPlaceable.height)
        }
    }
}

/** 折叠状态下文本确实溢出，或已展开时显示展开/收起控制。 */
internal fun expandControlVisible(expanded: Boolean, collapsedHasOverflow: Boolean): Boolean =
    expanded || collapsedHasOverflow

/** 展开按钮文案随当前状态切换。 */
internal fun expandControlLabel(expanded: Boolean): String = if (expanded) "收起" else "展开"
