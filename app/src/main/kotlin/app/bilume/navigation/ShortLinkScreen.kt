package app.bilume.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.bilume.AppContainer
import app.bilume.R
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.designsystem.BilumeSurface
import app.bilume.core.designsystem.BilumeTopAppBar
import app.bilume.core.navigation.BilumeRoute
import app.bilume.core.navigation.DeepLinkParser
import app.bilume.core.navigation.DeepLinkResult
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState

internal sealed interface ShortLinkUiState {
    data object Loading : ShortLinkUiState
    data class Failed(val error: AppError) : ShortLinkUiState
    data object Unsupported : ShortLinkUiState
}

/**
 * Returns the exact whitelisted `https://b23.tv/<code>` URL for [code], or null when the
 * constructed URL is not parsed as a single short-link code (for example extra path/query).
 */
internal fun shortLinkRequestUrl(code: String): String? {
    val url = "https://b23.tv/$code"
    val parsed = DeepLinkParser.parse(url)
    return url.takeIf { parsed is DeepLinkResult.ShortLink && parsed.code == code }
}

/**
 * Converts a resolved short-link target URL to a route. Targets outside the supported
 * `www.bilibili.com/video/BV...` shape (including `m.bilibili.com`) return null.
 */
internal fun parseShortLinkRoute(resolvedUrl: String): BilumeRoute? =
    (DeepLinkParser.parse(resolvedUrl) as? DeepLinkResult.Route)?.route

/** Resolves a validated b23.tv short code over the network and opens the resulting route. */
@Composable
fun ShortLinkScreen(
    container: AppContainer,
    code: String,
    onBack: () -> Unit,
    onOpenRoute: (BilumeRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    var attempt by remember(code) { mutableIntStateOf(0) }
    var state by remember(code) { mutableStateOf<ShortLinkUiState>(ShortLinkUiState.Loading) }

    LaunchedEffect(code, attempt) {
        val requestUrl = shortLinkRequestUrl(code)
        if (requestUrl == null) {
            state = ShortLinkUiState.Unsupported
            return@LaunchedEffect
        }
        state = ShortLinkUiState.Loading
        when (val result = container.network.resolveShortLink(requestUrl)) {
            is AppResult.Failure -> state = ShortLinkUiState.Failed(result.error)
            is AppResult.Success -> {
                val route = parseShortLinkRoute(result.value)
                if (route == null) {
                    state = ShortLinkUiState.Unsupported
                } else {
                    onOpenRoute(route)
                }
            }
        }
    }

    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            BilumeTopAppBar(
                title = stringResource(R.string.short_link_title),
                onNavigationClick = onBack,
                navigationContentDescription = stringResource(R.string.action_back),
            )
            when (val current = state) {
                ShortLinkUiState.Loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.short_link_loading),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                is ShortLinkUiState.Failed -> StatusPage(
                    state = StatusPageState.Error(
                        title = stringResource(R.string.short_link_failed_title),
                        description = stringResource(R.string.short_link_failed_description),
                    ),
                    onRetry = { attempt += 1 },
                    retryLabel = stringResource(R.string.action_retry),
                    modifier = Modifier.weight(1f),
                )

                ShortLinkUiState.Unsupported -> StatusPage(
                    state = StatusPageState.Error(
                        title = stringResource(R.string.short_link_unsupported_title),
                        description = stringResource(R.string.short_link_unsupported_description),
                        canRetry = false,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
