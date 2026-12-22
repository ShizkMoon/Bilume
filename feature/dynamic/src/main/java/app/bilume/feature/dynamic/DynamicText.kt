package app.bilume.feature.dynamic

import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.bilume.core.ui.RichTextSegment
import app.bilume.core.ui.parseRichText

/**
 * Plain text with http/https links; long content collapses to [collapsedMaxLines] lines.
 *
 * Uses the same link sanitising as `core:ui` RichText but keeps an `onTextLayout` callback so
 * the expand control only appears when the text actually overflows.
 */
@Composable
internal fun ExpandableRichText(
    text: String,
    modifier: Modifier = Modifier,
    collapsedMaxLines: Int = 6,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    if (text.isBlank()) return
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var hasOverflow by remember(text) { mutableStateOf(false) }
    val linkColor = MaterialTheme.colorScheme.primary
    val segments = remember(text) { parseRichText(text) }
    val annotated = remember(segments, linkColor) {
        buildAnnotatedString {
            segments.forEach { segment ->
                when (segment) {
                    is RichTextSegment.Plain -> append(segment.text)
                    is RichTextSegment.Link -> {
                        withLink(
                            LinkAnnotation.Url(
                                url = segment.url,
                                styles = TextLinkStyles(
                                    style = SpanStyle(
                                        color = linkColor,
                                        textDecoration = TextDecoration.Underline,
                                    ),
                                ),
                            ),
                        ) {
                            append(segment.text)
                        }
                    }
                }
            }
        }
    }
    Column(modifier = modifier) {
        Text(
            text = annotated,
            style = style,
            color = color,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedMaxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout ->
                if (!expanded) hasOverflow = layout.hasVisualOverflow
            },
        )
        if (hasOverflow || expanded) {
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
            ) {
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
        }
    }
}
