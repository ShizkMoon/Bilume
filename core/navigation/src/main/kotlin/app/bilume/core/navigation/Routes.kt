package app.bilume.core.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Stable route identifiers shared by deep links, saved state, analytics and UI contracts.
 *
 * The values are serialized as the polymorphic `type` discriminator and must not change once
 * released.
 */
object RouteKeys {
    const val HOME = "home"
    const val BANGUMI = "bangumi"
    const val DYNAMIC = "dynamic"
    const val MESSAGES = "messages"
    const val PROFILE = "profile"

    const val SEARCH = "search"
    const val VIDEO = "video"
    const val BANGUMI_DETAIL = "bangumi_detail"
    const val MESSAGE_THREAD = "message_thread"
    const val USER_SPACE = "user_space"
    const val HISTORY = "history"
    const val FAVORITES = "favorites"
    const val WATCH_LATER = "watch_later"
    const val SETTINGS = "settings"
    const val LOGIN = "login"

    val ALL: Set<String> = setOf(
        HOME,
        BANGUMI,
        DYNAMIC,
        MESSAGES,
        PROFILE,
        SEARCH,
        VIDEO,
        BANGUMI_DETAIL,
        MESSAGE_THREAD,
        USER_SPACE,
        HISTORY,
        FAVORITES,
        WATCH_LATER,
        SETTINGS,
        LOGIN,
    )
}

/**
 * Navigation3 key for every Bilume destination.
 *
 * Features cross boundaries only by reading or constructing these routes; no feature depends on
 * another feature. [routeKey] is the stable identifier of the destination kind.
 */
@Serializable
sealed interface BilumeRoute : NavKey {
    val routeKey: String
}

// Root destinations

@Serializable
@SerialName(RouteKeys.HOME)
data object HomeRoute : BilumeRoute {
    override val routeKey: String get() = RouteKeys.HOME
}

@Serializable
@SerialName(RouteKeys.BANGUMI)
data object BangumiRoute : BilumeRoute {
    override val routeKey: String get() = RouteKeys.BANGUMI
}

@Serializable
@SerialName(RouteKeys.DYNAMIC)
data object DynamicRoute : BilumeRoute {
    override val routeKey: String get() = RouteKeys.DYNAMIC
}

@Serializable
@SerialName(RouteKeys.MESSAGES)
data object MessagesRoute : BilumeRoute {
    override val routeKey: String get() = RouteKeys.MESSAGES
}

@Serializable
@SerialName(RouteKeys.PROFILE)
data object ProfileRoute : BilumeRoute {
    override val routeKey: String get() = RouteKeys.PROFILE
}

// Second-level destinations

@Serializable
@SerialName(RouteKeys.SEARCH)
data object SearchRoute : BilumeRoute {
    override val routeKey: String get() = RouteKeys.SEARCH
}

@Serializable
@SerialName(RouteKeys.VIDEO)
data class VideoRoute(
    val bvid: String,
    val cid: Long? = null,
    val page: Int = 1,
) : BilumeRoute {
    init {
        require(RouteValidation.BVID_REGEX.matches(bvid)) { "Invalid bvid" }
        require(cid == null || cid > 0L) { "cid must be positive" }
        require(page >= 1) { "page must be at least 1" }
    }

    override val routeKey: String get() = RouteKeys.VIDEO
}

@Serializable
@SerialName(RouteKeys.BANGUMI_DETAIL)
data class BangumiDetailRoute(
    val seasonId: Long? = null,
    val epId: Long? = null,
) : BilumeRoute {
    init {
        require(seasonId == null || seasonId > 0L) { "seasonId must be positive" }
        require(epId == null || epId > 0L) { "epId must be positive" }
    }

    override val routeKey: String get() = RouteKeys.BANGUMI_DETAIL
}

@Serializable
@SerialName(RouteKeys.MESSAGE_THREAD)
data class MessageThreadRoute(
    val sessionId: String? = null,
) : BilumeRoute {
    init {
        require(sessionId == null || RouteValidation.isValidRouteId(sessionId)) {
            "sessionId must be non-blank, trimmed and at most ${RouteValidation.MAX_ROUTE_ID_LENGTH} chars"
        }
    }

    override val routeKey: String get() = RouteKeys.MESSAGE_THREAD
}

@Serializable
@SerialName(RouteKeys.USER_SPACE)
data class UserSpaceRoute(
    val mid: Long,
) : BilumeRoute {
    init {
        require(mid > 0L) { "mid must be positive" }
    }

    override val routeKey: String get() = RouteKeys.USER_SPACE
}

/** PRD name kept as an alias for [UserSpaceRoute]. */
typealias UserRoute = UserSpaceRoute

@Serializable
@SerialName(RouteKeys.HISTORY)
data object HistoryRoute : BilumeRoute {
    override val routeKey: String get() = RouteKeys.HISTORY
}

@Serializable
@SerialName(RouteKeys.FAVORITES)
data class FavoritesRoute(
    val mediaId: String? = null,
) : BilumeRoute {
    init {
        require(mediaId == null || RouteValidation.isValidRouteId(mediaId)) {
            "mediaId must be non-blank, trimmed and at most ${RouteValidation.MAX_ROUTE_ID_LENGTH} chars"
        }
    }

    override val routeKey: String get() = RouteKeys.FAVORITES
}

@Serializable
@SerialName(RouteKeys.WATCH_LATER)
data object WatchLaterRoute : BilumeRoute {
    override val routeKey: String get() = RouteKeys.WATCH_LATER
}

@Serializable
@SerialName(RouteKeys.SETTINGS)
data object SettingsRoute : BilumeRoute {
    override val routeKey: String get() = RouteKeys.SETTINGS
}

/**
 * Login destination.
 *
 * [returnTo] is restricted to [RouteKeys] values or a [RouteCodec]-encoded route (never an
 * external URL) so a crafted login request cannot redirect outside the app.
 */
@Serializable
@SerialName(RouteKeys.LOGIN)
data class LoginRoute(
    val returnTo: String? = null,
) : BilumeRoute {
    init {
        if (returnTo != null) {
            require(returnTo.isNotEmpty() && returnTo.length <= RouteValidation.MAX_RETURN_TO_LENGTH) {
                "returnTo length is out of range"
            }
            require(returnTo.none { it.isISOControl() }) { "returnTo must not contain control characters" }
            require(!returnTo.contains("://") && !returnTo.contains("//")) { "returnTo must be an internal route" }
            require(returnTo != RouteKeys.LOGIN) { "returnTo must not point at LoginRoute" }
        }
    }

    override val routeKey: String get() = RouteKeys.LOGIN
}
