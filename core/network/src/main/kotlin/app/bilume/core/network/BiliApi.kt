package app.bilume.core.network

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.SearchResult
import app.bilume.core.model.ConversationPage
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.FeedPage
import app.bilume.core.model.MessageHistoryPage
import app.bilume.core.model.MessageSendResult
import app.bilume.core.model.SearchType
import app.bilume.core.model.UserSpace
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoSummary

/**
 * B 站网页 API 对外契约（docs/technical-design.md §5.1）。
 *
 * - 返回 core:model 模型或 [AppResult]；内部 DTO 与 BiliEnvelope 不暴露。
 * - 错误统一映射为 `AppError`：账号接口 -101/-111 → `AppError.Api(Unauthorized)` 且
 *   `AppError.loginRequired == true`；playurl -101/-111 → `AppError.Media(LoginRequired)`，
 *   不表示全局登出。
 * - 写操作不做自动重试；幂等 GET 由 [ApiClient] 重试最多 2 次。
 * - T26 未冻结的 PGC / 弹幕发送契约见 [T26PendingApi]，默认不启用。
 */
interface BiliApi {
    // ---- 账号、启动引导与 Cookie ----

    /**
     * 刷新登录态、用户信息与 WBI key。即使返回 -101（未登录）也会先更新 [WbiKeyStore]。
     * -101 按账号接口规则返回 `AppError.Api(Unauthorized)`（`loginRequired=true`）。
     */
    suspend fun nav(): AppResult<NavState>

    /** 获取 buvid3/buvid4（`/x/frontend/finger/spi`），并写入 Cookie。 */
    suspend fun fingerSpi(): AppResult<BuvidPair>

    /** 生成 bili_ticket（`GenWebTicket`，key_id=ec02），并写入 Cookie。 */
    suspend fun genWebTicket(csrf: String? = null): AppResult<BiliTicketResult>

    /** Cookie 刷新链：info → refresh（必要时）→ confirm；失败时由调用方转退出。 */
    suspend fun cookieRefresh(): AppResult<CookieRefreshResult>

    // ---- 扫码登录（AUTH-01） ----

    suspend fun qrGenerate(): AppResult<QrGenerate>

    suspend fun qrPoll(key: String): AppResult<QrPoll>

    /** TV 端二维码申请（App 签名，query 参数）。 */
    suspend fun tvQrGenerate(): AppResult<QrGenerate>

    /** TV 端二维码轮询：状态码在根 `code`（0/86039/86090/86038），成功时写入全部 Cookie。 */
    suspend fun tvQrPoll(authCode: String): AppResult<QrPoll>

    // ---- 密码与短信登录（AUTH-07/08） ----

    /** 极验参数：`token`、`geetest.gt`、`geetest.challenge`。 */
    suspend fun captcha(): AppResult<CaptchaInfo>

    /** RSA 公钥与 20s 有效盐 `hash`。 */
    suspend fun passwordKey(): AppResult<PasswordKey>

    /**
     * 极验 fullpage 客户端配置：请求 gettype.php 并归一化为可直接交给 WebView 的 JSON。
     * 默认实现返回失败，未接入极验配置的旧实现保持可编译。
     */
    suspend fun geetestClientConfig(gt: String, challenge: String): AppResult<GeetestClientConfig> =
        AppResult.Failure(AppError.Unknown(null))

    /**
     * 密码登录。`password` 为明文，内部用 [passwordKey]（为 null 时先取 `/web/key`）
     * 以 `Base64(RSA/ECB/PKCS1Padding(hash + password))` 加密后提交。
     */
    suspend fun passwordLogin(
        username: String,
        password: String,
        geetest: GeetestResult,
        passwordKey: PasswordKey? = null,
        keep: Boolean = false,
        goUrl: String? = null,
        source: String = ProtocolConfig.LOGIN_SOURCE_WEB,
    ): AppResult<LoginResult>

    /**
     * App 密码登录（无验证码首试）。`password` 为明文，内部用 [passwordKey]（为 null 时
     * 先取 `/web/key`）加密后按 appkey 签名提交。成功时写入 `cookie_info.cookies`。
     */
    suspend fun appPasswordLogin(
        username: String,
        password: String,
        passwordKey: PasswordKey? = null,
    ): AppResult<LoginResult>

    /** App 风控验证后用 code 换取 token 与 Cookie（`/x/passport-login/oauth2/access_token`）。 */
    suspend fun appAccessToken(code: String): AppResult<LoginResult>

    suspend fun smsCountryList(): AppResult<SmsCountries>

    suspend fun smsSend(
        cid: String,
        tel: String,
        geetest: GeetestResult,
        source: String = ProtocolConfig.LOGIN_SOURCE_WEB,
    ): AppResult<SmsSendResult>

    suspend fun smsLogin(
        cid: String,
        tel: String,
        code: String,
        captchaKey: String,
        source: String = ProtocolConfig.LOGIN_SOURCE_WEB,
        keep: Boolean = false,
        goUrl: String? = null,
    ): AppResult<LoginResult>

    // ---- 登录环境风控二次验证（AUTH-10，§5.9） ----

    suspend fun riskCaptcha(): AppResult<RiskCaptcha>

    suspend fun riskSmsSend(
        tmpCode: String,
        recaptchaToken: String,
        geeChallenge: String,
        geeValidate: String,
        geeSeccode: String,
    ): AppResult<RiskSmsSendResult>

    suspend fun riskTelVerify(
        tmpCode: String,
        captchaKey: String,
        code: String,
        requestId: String,
    ): AppResult<RiskTelVerify>

    suspend fun exchangeCookie(code: String): AppResult<Unit>

    // ---- 内容接口 ----

    /**
     * 首页推荐流（WBI）。`key` 为上一页返回的下一页 key；`refresh=true` 表示下拉刷新。
     */
    suspend fun feedRecommend(key: String? = null, refresh: Boolean = true): AppResult<FeedPage>

    suspend fun popular(page: Int = 1): AppResult<FeedPage>

    suspend fun videoView(bvid: String): AppResult<VideoDetail>

    /** 相关推荐（匿名 GET，无 WBI）；已过滤空 bvid、重复项与当前视频自身。 */
    suspend fun videoRelated(bvid: String): AppResult<List<VideoSummary>>

    /**
     * 取流（WBI）：`fnval=4048`、`fnver=0`、`fourk=1`。
     * -101/-111 返回 `AppError.Media(LoginRequired)`，由播放器按游客或降档清晰度处理。
     */
    suspend fun playUrl(bvid: String, cid: Long, qn: Int = 64): AppResult<PlayUrl>

    /** 字幕列表与 `view_points` 章节（WBI）。 */
    suspend fun playerV2(bvid: String, cid: Long): AppResult<PlayerV2Info>

    /**
     * 弹幕 6 分钟分段 protobuf 字节。默认请求 `/x/v2/dm/web/seg.so`；
     * `wbi=true` 时使用 `/x/v2/dm/wbi/web/seg.so` 并 WBI 签名。
     */
    suspend fun danmakuSegment(cid: Long, segIndex: Int, wbi: Boolean = false): AppResult<ByteArray>

    /** 搜索（WBI）；[SearchType.All] 使用 search/all/v2 聚合，其余使用 search/type。 */
    suspend fun search(
        keyword: String,
        type: SearchType = SearchType.All,
        page: Int = 1,
    ): AppResult<SearchResult>

    /** 搜索联想（匿名 GET，无 WBI）；返回去重后的建议文本。 */
    suspend fun searchSuggest(keyword: String): AppResult<List<String>>

    suspend fun dynamicFeed(offset: String? = null): AppResult<DynamicPage>

    /** 主评论游标分页（WBI）；置顶评论 `isPinned=true`，未知内容保留占位。 */
    suspend fun comments(
        oid: Long,
        cursor: String? = null,
        sort: CommentSort = CommentSort.Hot,
    ): AppResult<CommentPage>

    /** 与 [comments] 相同，但显式指定评论区类型（视频为 1，动态由 `basic.comment_type` 提供）。 */
    suspend fun comments(
        oid: Long,
        cursor: String?,
        sort: CommentSort,
        type: Int,
    ): AppResult<CommentPage> = comments(oid, cursor, sort)

    /**
     * 子回复分页。`cursor` 为下一页页码字符串；`oid` 缺失时不上送该参数。
     */
    suspend fun replies(
        root: Long,
        cursor: String? = null,
        oid: Long? = null,
    ): AppResult<ReplyPage>

    /** 与 [replies] 相同，但显式指定评论区类型。 */
    suspend fun replies(
        root: Long,
        cursor: String?,
        oid: Long?,
        type: Int,
    ): AppResult<ReplyPage> = replies(root, cursor, oid)

    /** 用户空间资料与第一页投稿（WBI，两次请求合并）。 */
    suspend fun userSpace(mid: Long, page: Int = 1): AppResult<UserSpace>

    /** 收藏夹内容（`media_id` + 页码）。 */
    suspend fun favList(mediaId: String, page: Int = 1): AppResult<FavoriteItemsPage>

    /** 收藏夹列表（`up_mid`）。 */
    suspend fun favoriteFolders(mid: Long): AppResult<List<FavoriteFolder>>

    /** 观看历史（`cursor` 形如 `max:view_at`，来自上一页 [HistoryPage.nextCursor]）。 */
    suspend fun history(cursor: String? = null): AppResult<HistoryPage>

    /** 播放心跳（写操作，不自动重试）；`csrf` 为 null 时读取 Cookie `bili_jct`。 */
    suspend fun heartbeat(
        aid: Long,
        bvid: String,
        cid: Long,
        playedTimeSec: Long,
        csrf: String? = null,
    ): AppResult<Unit>

    // ---- 私信（Web 旧 HTTP 接口，api.vc.bilibili.com） ----

    /**
     * 会话列表一页；[endTsMicros] 为上一页最后一个会话的 `session_ts` 微秒值。
     * 名称与头像通过用户卡片补全，卡片请求失败时退回会话自带的 `account_info`。
     */
    suspend fun messageSessions(endTsMicros: Long? = null): AppResult<ConversationPage> =
        AppResult.Failure(AppError.Unknown(null))

    /**
     * 会话历史消息，按时间正序返回。
     * [beforeSeqno] 对应 `end_seqno`（取更早一段，不含自身），
     * [afterSeqno] 对应 `begin_seqno`（取更新一段，不含自身）。
     */
    suspend fun messageHistory(
        talkerId: Long,
        beforeSeqno: Long? = null,
        afterSeqno: Long? = null,
        size: Int = 20,
    ): AppResult<MessageHistoryPage> = AppResult.Failure(AppError.Unknown(null))

    /**
     * 发送文本私信；`csrf` 读取 Cookie `bili_jct`，发送者 uid 读取 `DedeUserID`。
     * 表单包含 `msg[dev_id]`（每次请求新生成 UUID）与 `msg[content]` 的 JSON 包装。
     */
    suspend fun messageSend(receiverId: Long, text: String): AppResult<MessageSendResult> =
        AppResult.Failure(AppError.Unknown(null))

    /** 更新会话已读序列号（`update_ack`）；`csrf` 读取 Cookie `bili_jct`。 */
    suspend fun messageAck(talkerId: Long, ackSeqno: Long): AppResult<Unit> =
        AppResult.Failure(AppError.Unknown(null))

    /** 私信未读总数：`single_unread` 各项之和，加上尽力而为的 `my_group_unread`。 */
    suspend fun messageUnread(): AppResult<Int> = AppResult.Failure(AppError.Unknown(null))

    /** 批量补全用户卡片（`uids` 逗号分隔，每批最多 20 个）。 */
    suspend fun messageUserCards(mids: List<Long>): AppResult<List<UserSummary>> =
        AppResult.Failure(AppError.Unknown(null))
}
