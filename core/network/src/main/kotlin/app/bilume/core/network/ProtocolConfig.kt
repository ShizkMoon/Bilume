package app.bilume.core.network

/**
 * B 站网页协议常量集中处（docs/technical-design.md §5.1）。
 *
 * 线上若捕获到新的 WBI 表、bili_ticket 密钥或端点，只需修改本文件并更新单测。
 */
object ProtocolConfig {
    const val API_BASE = "https://api.bilibili.com"
    const val SEARCH_SUGGEST_BASE = "https://s.search.bilibili.com"
    const val PASSPORT_BASE = "https://passport.bilibili.com"
    const val WWW_BASE = "https://www.bilibili.com"
    const val VC_BASE = "https://api.vc.bilibili.com"
    const val MESSAGE_REFERER = "https://message.bilibili.com/"
    const val MESSAGE_ORIGIN = "https://message.bilibili.com"
    const val COOKIE_DOMAIN = "bilibili.com"

    /**
     * 桌面网页 UA。未由本项目线上验证；缺失或使用异常 UA 易触发 -352 风控。
     */
    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"
    /** App 端（android_hd）UA，与 App 签名 appkey 配套；来源 PiliPlus/Bilby。 */
    const val APP_USER_AGENT =
        "Mozilla/5.0 BiliDroid/2.0.1 (bbcallen@gmail.com) os/android model/android_hd " +
            "mobi_app/android_hd build/2001100 channel/master innerVer/2001100 osVer/15 network/2"

    /** Android 版 UA，用于 App 密码登录与风控换票。 */
    const val ANDROID_APP_USER_AGENT =
        "Mozilla/5.0 BiliDroid/8.43.0 (bbcallen@gmail.com) os/android model/android " +
            "mobi_app/android build/8430300 channel/master innerVer/8430300 osVer/15 network/2"
    const val DEFAULT_REFERER = "https://www.bilibili.com/"
    const val DEFAULT_ORIGIN = "https://www.bilibili.com"

    /** 极验 gettype 配置接口（网页 fullpage 客户端参数）。 */
    const val GEETEST_GETTYPE_URL = "https://api.geetest.com/gettype.php"
    const val GEETEST_CONFIG_MAX_BYTES = 64 * 1024

    const val CONNECT_TIMEOUT_MS = 10_000L
    const val REQUEST_TIMEOUT_MS = 15_000L
    const val SOCKET_TIMEOUT_MS = 15_000L

    /** 媒体/CDN 请求单独的超时：流式读取允许更长，且不设整次调用总时限。 */
    const val CDN_CONNECT_TIMEOUT_MS = 10_000L
    const val CDN_READ_TIMEOUT_MS = 30_000L
    const val CDN_WRITE_TIMEOUT_MS = 15_000L
    const val CDN_CALL_TIMEOUT_MS = 0L

    /** DNS 缓存：成功 30s、失败负缓存 5s、最多 64 个 hostname（LRU）。 */
    const val DNS_SUCCESS_TTL_MS = 30_000L
    const val DNS_FAILURE_TTL_MS = 5_000L
    const val DNS_MAX_ENTRIES = 64

    const val MAX_GET_RETRIES = 2
    val GET_RETRY_BACKOFF_MS: List<Long> = listOf(300L, 900L)
    const val GET_RETRY_JITTER_MAX_MS = 100L

    /** HTTP 412/429 风控冷却：默认退避 1s 起按连续命中翻倍，Retry-After 与退避均封顶 10s。 */
    const val RISK_CONTROL_BASE_COOLDOWN_MS = 1_000L
    const val RISK_CONTROL_MAX_COOLDOWN_MS = 10_000L

    /** WBI 重排表，64 项，覆盖 0..63。来源于公开文档镜像（2026-01-25 前）。 */
    val WBI_MIXIN_KEY_ENC_TAB: List<Int> = listOf(
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
        22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
    )

    const val WBI_KEY_TTL_MS = 24L * 60L * 60L * 1000L

    const val BILI_TICKET_KEY_ID = "ec02"
    const val BILI_TICKET_HMAC_SECRET = "XgwSnGZ1p"
    const val BILI_TICKET_TTL_SECONDS = 259_200L

    const val CODE_NOT_LOGGED_IN = -101
    const val CODE_CSRF_FAILED = -111
    val LOGIN_REQUIRED_CODES: Set<Int> = setOf(CODE_NOT_LOGGED_IN, CODE_CSRF_FAILED)
    val RISK_CONTROL_CODES: Set<Int> = setOf(-352, -412, -799)
    val NOT_FOUND_CODES: Set<Int> = setOf(-404, 62_002, 62_004)
    const val CODE_FORBIDDEN = -403

    const val LOGIN_SOURCE_WEB = "main_web"
    const val LOGIN_SOURCE_MINI = "main_mini"
    const val GEETEST_SECCODE_SUFFIX = "|jordan"

    /**
     * 端点路径。api 前缀使用 [API_BASE]，passport 前缀使用 [PASSPORT_BASE]。
     */
    object Paths {
        const val NAV = "/x/web-interface/nav"
        const val FINGER_SPI = "/x/frontend/finger/spi"
        const val WEB_TICKET = "/bapis/bilibili.api.ticket.v1.Ticket/GenWebTicket"

        const val QR_GENERATE = "/x/passport-login/web/qrcode/generate"
        const val QR_POLL = "/x/passport-login/web/qrcode/poll"
        const val TV_QR_AUTH_CODE = "/x/passport-tv-login/qrcode/auth_code"
        const val TV_QR_POLL = "/x/passport-tv-login/qrcode/poll"
        const val APP_PASSWORD_LOGIN = "/x/passport-login/oauth2/login"
        const val APP_ACCESS_TOKEN = "/x/passport-login/oauth2/access_token"
        const val CAPTCHA = "/x/passport-login/captcha"
        const val PASSWORD_KEY = "/x/passport-login/web/key"
        const val PASSWORD_LOGIN = "/x/passport-login/web/login"
        const val SMS_COUNTRY_LIST = "/web/generic/country/list"
        const val SMS_SEND = "/x/passport-login/web/sms/send"
        const val SMS_LOGIN = "/x/passport-login/web/login/sms"
        const val RISK_CAPTCHA = "/x/safecenter/captcha/pre"
        const val RISK_SMS_SEND = "/x/safecenter/common/sms/send"
        const val RISK_TEL_VERIFY = "/x/safecenter/login/tel/verify"
        const val EXCHANGE_COOKIE = "/x/passport-login/web/exchange_cookie"
        const val COOKIE_INFO = "/x/passport-login/web/cookie/info"
        const val COOKIE_REFRESH = "/x/passport-login/web/cookie/refresh"
        const val COOKIE_CONFIRM = "/x/passport-login/web/confirm/refresh"

        const val FEED_RECOMMEND = "/x/web-interface/wbi/index/top/feed/rcmd"
        const val POPULAR = "/x/web-interface/popular"
        const val VIDEO_VIEW = "/x/web-interface/view"
        const val VIDEO_RELATED = "/x/web-interface/archive/related"
        const val PLAY_URL = "/x/player/wbi/playurl"
        const val PLAYER_V2 = "/x/player/wbi/v2"
        const val DANMAKU_SEGMENT = "/x/v2/dm/web/seg.so"
        const val DANMAKU_SEGMENT_WBI = "/x/v2/dm/wbi/web/seg.so"
        const val SEARCH_TYPE = "/x/web-interface/wbi/search/type"
        const val SEARCH_ALL = "/x/web-interface/wbi/search/all/v2"
        const val SEARCH_SUGGEST = "/main/suggest"
        const val DYNAMIC_FEED = "/x/polymer/web-dynamic/v1/feed/all"
        const val DYNAMIC_LIKE = "/x/dynamic/feed/dyn/thumb"
        const val COMMENTS_MAIN = "/x/v2/reply/wbi/main"
        const val REPLIES = "/x/v2/reply/reply"
        const val SPACE_ACC_INFO = "/x/space/wbi/acc/info"
        const val SPACE_ARC_SEARCH = "/x/space/wbi/arc/search"
        const val FAV_FOLDERS = "/x/v3/fav/folder/created/list-all"
        const val FAV_ITEMS = "/x/v3/fav/resource/list"
        const val HISTORY_CURSOR = "/x/web-interface/history/cursor"
        const val HEARTBEAT = "/x/click-interface/web/heartbeat"
        const val ARCHIVE_LIKE = "/x/web-interface/archive/like"
        const val COIN_ADD = "/x/web-interface/coin/add"
        const val FAV_RESOURCE_DEAL = "/x/v3/fav/resource/deal"
        const val RELATION_MODIFY = "/x/relation/modify"
        const val SHARE_ADD = "/x/web-interface/share/add"
        const val REPLY_ADD = "/x/v2/reply/add"
        const val REPLY_ACTION = "/x/v2/reply/action"
        const val REPLY_HATE = "/x/v2/reply/hate"

        // 以下端点为 T26 抓包冻结候选（docs/research-2026-12-22/login-pgc.md §4），不默认启用。
        const val PGC_SEASON = "/pgc/view/web/season"
        const val PGC_SECTION = "/pgc/web/season/section"
        const val PGC_PLAY_URL = "/pgc/player/web/v2/playurl"

        // 私信 Web 旧接口（api.vc.bilibili.com）。
        const val IM_SESSIONS = "/session_svr/v1/session_svr/get_sessions"
        const val IM_MESSAGES = "/svr_sync/v1/svr_sync/fetch_session_msgs"
        const val IM_SEND = "/web_im/v1/web_im/send_msg"
        const val IM_ACK = "/session_svr/v1/session_svr/update_ack"
        const val IM_USER_CARDS = "/account/v1/user/cards"
        const val IM_SINGLE_UNREAD = "/session_svr/v1/session_svr/single_unread"
        const val IM_GROUP_UNREAD = "/session_svr/v1/session_svr/my_group_unread"
    }
}
