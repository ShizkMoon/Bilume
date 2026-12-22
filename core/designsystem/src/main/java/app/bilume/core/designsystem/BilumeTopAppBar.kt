package app.bilume.core.designsystem

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow

/**
 * Bilume top app bar wrapping Material 3 [TopAppBar].
 *
 * Shows a back/up [BilumeIconButton] when [onNavigationClick] is provided. The title uses
 * `titleLargeEmphasized` on a single line, as required for a small app bar. Default colors follow
 * the Material 3 surface tokens; no custom shadow or border is applied.
 *
 * @param title page title.
 * @param onNavigationClick when non-null shows the navigation icon and invokes this callback.
 * @param navigationIcon icon for the navigation button; defaults to [BilumeIcons.ArrowBack].
 * @param navigationContentDescription TalkBack label for the navigation button.
 * @param actions trailing action icons; each action supplies its own content description.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BilumeTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    onNavigationClick: (() -> Unit)? = null,
    navigationIcon: ImageVector = BilumeIcons.ArrowBack,
    navigationContentDescription: String = "返回",
    actions: @Composable RowScope.() -> Unit = {},
    colors: TopAppBarColors = TopAppBarDefaults.topAppBarColors(),
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLargeEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        modifier = modifier,
        navigationIcon = {
            if (onNavigationClick != null) {
                BilumeIconButton(
                    icon = navigationIcon,
                    contentDescription = navigationContentDescription,
                    onClick = onNavigationClick,
                )
            }
        },
        actions = actions,
        colors = colors,
        scrollBehavior = scrollBehavior,
    )
}

/**
 * Bilume medium flexible top app bar wrapping Material 3 [MediumFlexibleTopAppBar].
 *
 * Keeps the built-in expressive title typography and shows an optional [subtitle] below the
 * title. The title wraps to at most two lines; the subtitle stays on one line.
 *
 * @param title page title.
 * @param subtitle optional supporting line under the title.
 * @param onNavigationClick when non-null shows the navigation icon and invokes this callback.
 * @param navigationIcon icon for the navigation button; defaults to [BilumeIcons.ArrowBack].
 * @param navigationContentDescription TalkBack label for the navigation button.
 * @param actions trailing action icons; each action supplies its own content description.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BilumeMediumFlexibleTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onNavigationClick: (() -> Unit)? = null,
    navigationIcon: ImageVector = BilumeIcons.ArrowBack,
    navigationContentDescription: String = "返回",
    actions: @Composable RowScope.() -> Unit = {},
    colors: TopAppBarColors = TopAppBarDefaults.topAppBarColors(),
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    MediumFlexibleTopAppBar(
        title = {
            Text(
                text = title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        modifier = modifier,
        navigationIcon = {
            if (onNavigationClick != null) {
                BilumeIconButton(
                    icon = navigationIcon,
                    contentDescription = navigationContentDescription,
                    onClick = onNavigationClick,
                )
            }
        },
        subtitle = subtitle?.let { text ->
            {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        actions = actions,
        colors = colors,
        scrollBehavior = scrollBehavior,
    )
}

/**
 * Bilume large flexible top app bar wrapping Material 3 [LargeFlexibleTopAppBar].
 *
 * Keeps the built-in expressive title typography and shows an optional [subtitle] below the
 * title. The title wraps to at most two lines; the subtitle stays on one line.
 *
 * @param title page title.
 * @param subtitle optional supporting line under the title.
 * @param onNavigationClick when non-null shows the navigation icon and invokes this callback.
 * @param navigationIcon icon for the navigation button; defaults to [BilumeIcons.ArrowBack].
 * @param navigationContentDescription TalkBack label for the navigation button.
 * @param actions trailing action icons; each action supplies its own content description.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BilumeLargeFlexibleTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onNavigationClick: (() -> Unit)? = null,
    navigationIcon: ImageVector = BilumeIcons.ArrowBack,
    navigationContentDescription: String = "返回",
    actions: @Composable RowScope.() -> Unit = {},
    colors: TopAppBarColors = TopAppBarDefaults.topAppBarColors(),
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    LargeFlexibleTopAppBar(
        title = {
            Text(
                text = title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        modifier = modifier,
        navigationIcon = {
            if (onNavigationClick != null) {
                BilumeIconButton(
                    icon = navigationIcon,
                    contentDescription = navigationContentDescription,
                    onClick = onNavigationClick,
                )
            }
        },
        subtitle = subtitle?.let { text ->
            {
                Text(
                    text = text,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        actions = actions,
        colors = colors,
        scrollBehavior = scrollBehavior,
    )
}
