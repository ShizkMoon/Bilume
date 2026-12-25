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
    const val COMMENT = "comment"
    const val BANGUMI_DETAIL = "bangumi_detail"
    const val MESSAGE_THREAD = "message_thread"
    const val USER_SPACE = "user_space"
    const val HISTORY = "history"
    const val FAVORITES = "favorites"
    const val WATCH_LATER = "watch_later"
    const val SETTINGS = "settings"
    const val DOWNLOADS = "downloads"
    const val LOGIN = "login"

    const val ANIME_DETAIL = "anime_detail"
    const val ANIME_UNIFIED_DETAIL = "anime_unified_detail"
    const val ANIME_BILI_DETAIL = "anime_bili_detail"
    const val ANIME_PLAYER = "anime_player"
    const val ANIME_RULES = "anime_rules"
    const val ANIME_EMBY_DETAIL = "anime_emby_detail"
    const val ANIME_EMBY_PLAYER = "anime_emby_player"

    val ALL: Set<String> = setOf(
        HOME,
        BANGUMI,
        DYNAMIC,
        MESSAGES,
        PROFILE,
        SEARCH,
        VIDEO,
        COMMENT,
        BANGUMI_DETAIL,
        MESSAGE_THREAD,
        USER_SPACE,
        HISTORY,
        FAVORITES,
        WATCH_LATER,
        SETTINGS,
        DOWNLOADS,
        LOGIN,
        ANIME_DETAIL,
        ANIME_UNIFIED_DETAIL,
        ANIME_BILI_DETAIL,
        ANIME_PLAYER,
        ANIME_RULES,
        ANIME_EMBY_DETAIL,
        ANIME_EMBY_PLAYER,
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
    val initialTab: Int = TAB_INFO,
) : BilumeRoute {
    init {
        require(RouteValidation.BVID_REGEX.matches(bvid)) { "Invalid bvid" }
        require(cid == null || cid > 0L) { "cid must be positive" }
        require(page >= 1) { "page must be at least 1" }
        require(initialTab in TAB_INFO..TAB_RELATED) { "initialTab must be $TAB_INFO..$TAB_RELATED" }
    }

    override val routeKey: String get() = RouteKeys.VIDEO

    companion object {
        /** 详情信息页签。 */
        const val TAB_INFO: Int = 0

        /** 评论页签。 */
        const val TAB_COMMENTS: Int = 1

        /** 相关推荐页签。 */
        const val TAB_RELATED: Int = 2
    }
}

/** 独立评论区路由：复用视频评论组件，服务动态/文章等非视频评论目标。 */
@Serializable
@SerialName(RouteKeys.COMMENT)
data class CommentRoute(
    val oid: Long,
    val type: Int,
    val title: String = "评论",
) : BilumeRoute {
    init {
        require(oid > 0L) { "oid must be positive" }
        require(type > 0) { "type must be positive" }
    }

    override val routeKey: String get() = RouteKeys.COMMENT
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
/** 离线下载管理目的地。 */
@Serializable
@SerialName(RouteKeys.DOWNLOADS)
data object DownloadsRoute : BilumeRoute {
    override val routeKey: String get() = RouteKeys.DOWNLOADS
}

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

// Anime external-source destinations

@Serializable
@SerialName(RouteKeys.ANIME_DETAIL)
data class AnimeDetailRoute(
    val bgmId: Long,
) : BilumeRoute {
    override val routeKey: String get() = RouteKeys.ANIME_DETAIL
}

/**
 * 统一番剧详情：只带定位所需字段，来源选择在详情页内完成。
 *
 * [title] 为 1..120 字符的展示标题；其余 ID 可为空，详情页按标题搜索匹配来源。
 */
@Serializable
@SerialName(RouteKeys.ANIME_UNIFIED_DETAIL)
data class AnimeUnifiedDetailRoute(
    val title: String,
    val year: Int? = null,
    val bgmId: Long? = null,
    val biliSeasonId: Long? = null,
    val embySeriesId: String? = null,
) : BilumeRoute {
    init {
        require(title.isNotBlank() && title.length <= 120) {
            "title must contain 1..120 characters"
        }
        require(bgmId == null || bgmId > 0L) { "bgmId must be positive" }
        require(biliSeasonId == null || biliSeasonId > 0L) { "biliSeasonId must be positive" }
        require(embySeriesId == null || RouteValidation.isValidRouteId(embySeriesId)) {
            "embySeriesId must be a valid route id"
        }
    }

    override val routeKey: String get() = RouteKeys.ANIME_UNIFIED_DETAIL
}

@Serializable
@SerialName(RouteKeys.ANIME_BILI_DETAIL)
data class AnimeBiliDetailRoute(
    val seasonId: Long,
) : BilumeRoute {
    init {
        require(seasonId > 0L) { "seasonId must be positive" }
    }

    override val routeKey: String get() = RouteKeys.ANIME_BILI_DETAIL
}

@Serializable
@SerialName(RouteKeys.ANIME_PLAYER)
data class AnimePlayerRoute(
    val subjectId: Long,
    val subjectTitle: String,
    val episodeLabel: String,
    val episodeSort: Double,
    val ruleId: String,
    val ruleName: String,
    val matchedTitle: String,
    val chapterTitle: String,
    val pageUrl: String,
) : BilumeRoute {
    override val routeKey: String get() = RouteKeys.ANIME_PLAYER
}

@Serializable
@SerialName(RouteKeys.ANIME_RULES)
data object AnimeRulesRoute : BilumeRoute {
    override val routeKey: String get() = RouteKeys.ANIME_RULES
}

@Serializable
@SerialName(RouteKeys.ANIME_EMBY_DETAIL)
data class AnimeEmbyDetailRoute(
    val seriesId: String,
) : BilumeRoute {
    init {
        require(RouteValidation.isValidRouteId(seriesId)) { "seriesId must be a valid route id" }
    }

    override val routeKey: String get() = RouteKeys.ANIME_EMBY_DETAIL
}

/**
 * Emby 直接播放路由。只携带定位剧集所需的非敏感字段；API Key 等请求头由播放层按配置实时构建，
 * 不写入可持久化的路由参数。
 */
@Serializable
@SerialName(RouteKeys.ANIME_EMBY_PLAYER)
data class AnimeEmbyPlayerRoute(
    val subjectId: Long,
    val subjectTitle: String,
    val episodeLabel: String,
    val episodeSort: Double,
    val seriesId: String,
    val episodeExternalId: String,
    val container: String = "",
) : BilumeRoute {
    init {
        require(subjectId >= 0L) { "subjectId must not be negative" }
        require(RouteValidation.isValidRouteId(seriesId)) { "seriesId must be a valid route id" }
        require(RouteValidation.isValidRouteId(episodeExternalId)) {
            "episodeExternalId must be a valid route id"
        }
        require(episodeSort.isFinite()) { "episodeSort must be finite" }
    }

    override val routeKey: String get() = RouteKeys.ANIME_EMBY_PLAYER
}
