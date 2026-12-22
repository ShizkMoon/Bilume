package app.bilume.navigation

import app.bilume.core.navigation.BilumeRoute
import app.bilume.core.navigation.DeepLinkParser
import app.bilume.core.navigation.DeepLinkResult
import app.bilume.core.navigation.NavigationDestination
import app.bilume.core.navigation.NavigationStack
import app.bilume.core.navigation.toInitialBackStack

/**
 * Result of parsing the Activity launch intent with [DeepLinkParser].
 */
sealed interface DeepLinkEntry {
    data object None : DeepLinkEntry
    data class Route(val stack: List<BilumeRoute>) : DeepLinkEntry
    data class ShortLink(val code: String) : DeepLinkEntry

    /** Back stack used when the app starts without restored state. */
    fun initialStack(
        defaultRoot: NavigationDestination = NavigationDestination.DEFAULT,
    ): List<BilumeRoute> = when (this) {
        None -> NavigationStack.initial(defaultRoot)
        is Route -> stack
        is ShortLink -> NavigationStack.initial(defaultRoot)
    }

    companion object {
        fun parse(raw: String?): DeepLinkEntry {
            if (raw.isNullOrEmpty()) return None
            return when (val result = DeepLinkParser.parse(raw)) {
                is DeepLinkResult.Route ->
                    Route(result.toInitialBackStack() ?: NavigationStack.initial())
                is DeepLinkResult.ShortLink -> ShortLink(result.code)
                null -> None
            }
        }
    }
}
