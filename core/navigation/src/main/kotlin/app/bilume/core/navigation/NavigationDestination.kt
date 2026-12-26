package app.bilume.core.navigation

/**
 * Stable contract for the five root navigation destinations.
 *
 * [iconKey] is the property name in `app.bilume.core.designsystem.BilumeIcons`; [labelKey] is the
 * stable string key the app maps to its localized navigation label.
 */
enum class NavigationDestination(
    val routeKey: String,
    val iconKey: String,
    val labelKey: String,
    val route: BilumeRoute,
) {
    HOME(
        routeKey = RouteKeys.HOME,
        iconKey = "Home",
        labelKey = "nav_home",
        route = HomeRoute,
    ),
    BANGUMI(
        routeKey = RouteKeys.BANGUMI,
        iconKey = "OndemandVideo",
        labelKey = "nav_bangumi",
        route = BangumiRoute,
    ),
    DYNAMIC(
        routeKey = RouteKeys.DYNAMIC,
        iconKey = "Explore",
        labelKey = "nav_dynamic",
        route = DynamicRoute,
    ),
    MESSAGES(
        routeKey = RouteKeys.MESSAGES,
        iconKey = "Chat",
        labelKey = "nav_messages",
        route = MessagesRoute,
    ),
    PROFILE(
        routeKey = RouteKeys.PROFILE,
        iconKey = "Person",
        labelKey = "nav_profile",
        route = ProfileRoute,
    ),
    ;

    companion object {
        val DEFAULT: NavigationDestination = HOME

        /**
         * Destinations rendered in the bottom bar and rails. [MESSAGES] remains a valid root
         * route and keeps its [fromRoute] mapping; home exposes its entry point in the top bar.
         */
        val navigationEntries: List<NavigationDestination> = listOf(HOME, BANGUMI, DYNAMIC, PROFILE)

        fun fromRoute(route: BilumeRoute?): NavigationDestination? = when (route) {
            HomeRoute -> HOME
            BangumiRoute -> BANGUMI
            DynamicRoute -> DYNAMIC
            MessagesRoute -> MESSAGES
            ProfileRoute -> PROFILE
            else -> null
        }

        fun fromRouteKey(routeKey: String?): NavigationDestination? =
            entries.firstOrNull { it.routeKey == routeKey }
    }
}
