package app.bilume.core.auth

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FeedPage
import app.bilume.core.model.SearchResult
import app.bilume.core.model.SearchType
import app.bilume.core.model.UserSpace
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoSummary
import app.bilume.core.network.BiliApi
import app.bilume.core.network.BiliTicketResult
import app.bilume.core.network.BuvidPair
import app.bilume.core.network.CaptchaInfo
import app.bilume.core.network.CommentPage
import app.bilume.core.network.CommentSort
import app.bilume.core.network.CookieRefreshResult
import app.bilume.core.network.DynamicPage
import app.bilume.core.network.FavoriteItemsPage
import app.bilume.core.network.GeetestClientConfig
import app.bilume.core.network.GeetestResult
import app.bilume.core.network.HistoryPage
import app.bilume.core.network.LoginResult
import app.bilume.core.network.NavState
import app.bilume.core.network.PasswordKey
import app.bilume.core.network.PlayUrl
import app.bilume.core.network.PlayerV2Info
import app.bilume.core.network.QrGenerate
import app.bilume.core.network.QrPoll
import app.bilume.core.network.ReplyPage
import app.bilume.core.network.RiskCaptcha
import app.bilume.core.network.RiskSmsSendResult
import app.bilume.core.network.RiskTelVerify
import app.bilume.core.network.SmsCountries
import app.bilume.core.network.SmsSendResult

internal data class PasswordLoginCall(
    val username: String,
    val password: String,
    val geetest: GeetestResult,
    val passwordKey: PasswordKey?,
    val keep: Boolean,
    val goUrl: String?,
    val source: String,
)

internal data class AppPasswordLoginCall(
    val username: String,
    val password: String,
    val passwordKey: PasswordKey?,
)

internal data class SmsSendCall(
    val cid: String,
    val tel: String,
    val geetest: GeetestResult,
    val source: String,
)

internal data class SmsLoginCall(
    val cid: String,
    val tel: String,
    val code: String,
    val captchaKey: String,
    val source: String,
    val keep: Boolean,
    val goUrl: String?,
)

/**
 * 可脚本化的 [BiliApi] fake；未配置的方法明确失败，避免测试误用未覆盖的分支。
 */
internal class FakeBiliApi : BiliApi {
    var navHandler: suspend () -> AppResult<NavState> = { notConfigured("nav") }
    var fingerSpiResult: AppResult<BuvidPair> = notConfigured("fingerSpi")
    var genWebTicketResult: AppResult<BiliTicketResult> = notConfigured("genWebTicket")
    var cookieRefreshHandler: suspend () -> AppResult<CookieRefreshResult> = { notConfigured("cookieRefresh") }
    var qrGenerateResult: AppResult<QrGenerate> = notConfigured("qrGenerate")
    var qrGenerateHandler: (suspend () -> AppResult<QrGenerate>)? = null
    var qrPollHandler: suspend (String) -> AppResult<QrPoll> = { notConfigured("qrPoll") }
    var tvQrGenerateResult: AppResult<QrGenerate> = notConfigured("tvQrGenerate")
    var tvQrGenerateHandler: (suspend () -> AppResult<QrGenerate>)? = null
    var tvQrPollHandler: suspend (String) -> AppResult<QrPoll> = { notConfigured("tvQrPoll") }
    var captchaResult: AppResult<CaptchaInfo> = notConfigured("captcha")
    var geetestClientConfigResult: AppResult<GeetestClientConfig> = notConfigured("geetestClientConfig")
    var passwordKeyResult: AppResult<PasswordKey> = notConfigured("passwordKey")
    var passwordKeyHandler: (suspend () -> AppResult<PasswordKey>)? = null
    var passwordLoginHandler: suspend (PasswordLoginCall) -> AppResult<LoginResult> = {
        notConfigured("passwordLogin")
    }
    var appPasswordLoginHandler: suspend (AppPasswordLoginCall) -> AppResult<LoginResult> = {
        notConfigured("appPasswordLogin")
    }
    var appAccessTokenHandler: suspend (String) -> AppResult<LoginResult> = {
        notConfigured("appAccessToken")
    }
    var smsCountryListResult: AppResult<SmsCountries> = notConfigured("smsCountryList")
    var smsSendHandler: suspend (SmsSendCall) -> AppResult<SmsSendResult> = { notConfigured("smsSend") }
    var smsLoginHandler: suspend (SmsLoginCall) -> AppResult<LoginResult> = { notConfigured("smsLogin") }
    var riskCaptchaResult: AppResult<RiskCaptcha> = notConfigured("riskCaptcha")
    var riskSmsSendHandler: suspend (RiskSmsSendCall) -> AppResult<RiskSmsSendResult> = {
        notConfigured("riskSmsSend")
    }
    var riskTelVerifyHandler: suspend (RiskTelVerifyCall) -> AppResult<RiskTelVerify> = {
        notConfigured("riskTelVerify")
    }
    var exchangeCookieHandler: suspend (String) -> AppResult<Unit> = { notConfigured("exchangeCookie") }

    val qrPollKeys = mutableListOf<String>()
    val tvQrPollCodes = mutableListOf<String>()
    val passwordLoginCalls = mutableListOf<PasswordLoginCall>()
    val appPasswordLoginCalls = mutableListOf<AppPasswordLoginCall>()
    val appAccessTokenCodes = mutableListOf<String>()
    val smsSendCalls = mutableListOf<SmsSendCall>()
    val smsLoginCalls = mutableListOf<SmsLoginCall>()
    val exchangeCookieCodes = mutableListOf<String>()
    val geetestClientConfigCalls = mutableListOf<Pair<String, String>>()
    var navCalls = 0
        private set
    var cookieRefreshCalls = 0
        private set
    var passwordKeyCalls = 0
        private set
    var captchaCalls = 0
        private set

    override suspend fun nav(): AppResult<NavState> {
        navCalls++
        return navHandler()
    }

    override suspend fun fingerSpi(): AppResult<BuvidPair> = fingerSpiResult

    override suspend fun genWebTicket(csrf: String?): AppResult<BiliTicketResult> = genWebTicketResult

    override suspend fun cookieRefresh(): AppResult<CookieRefreshResult> {
        cookieRefreshCalls++
        return cookieRefreshHandler()
    }

    override suspend fun qrGenerate(): AppResult<QrGenerate> =
        qrGenerateHandler?.invoke() ?: qrGenerateResult

    override suspend fun qrPoll(key: String): AppResult<QrPoll> {
        qrPollKeys += key
        return qrPollHandler(key)
    }

    override suspend fun tvQrGenerate(): AppResult<QrGenerate> =
        tvQrGenerateHandler?.invoke() ?: tvQrGenerateResult

    override suspend fun tvQrPoll(authCode: String): AppResult<QrPoll> {
        tvQrPollCodes += authCode
        return tvQrPollHandler(authCode)
    }

    override suspend fun captcha(): AppResult<CaptchaInfo> {
        captchaCalls++
        return captchaResult
    }

    override suspend fun geetestClientConfig(gt: String, challenge: String): AppResult<GeetestClientConfig> {
        geetestClientConfigCalls += gt to challenge
        return geetestClientConfigResult
    }

    override suspend fun passwordKey(): AppResult<PasswordKey> {
        passwordKeyCalls++
        return passwordKeyHandler?.invoke() ?: passwordKeyResult
    }

    override suspend fun passwordLogin(
        username: String,
        password: String,
        geetest: GeetestResult,
        passwordKey: PasswordKey?,
        keep: Boolean,
        goUrl: String?,
        source: String,
    ): AppResult<LoginResult> {
        val call = PasswordLoginCall(
            username = username,
            password = password,
            geetest = geetest,
            passwordKey = passwordKey,
            keep = keep,
            goUrl = goUrl,
            source = source,
        )
        passwordLoginCalls += call
        return passwordLoginHandler(call)
    }

    override suspend fun appPasswordLogin(
        username: String,
        password: String,
        passwordKey: PasswordKey?,
    ): AppResult<LoginResult> {
        val call = AppPasswordLoginCall(
            username = username,
            password = password,
            passwordKey = passwordKey,
        )
        appPasswordLoginCalls += call
        return appPasswordLoginHandler(call)
    }

    override suspend fun appAccessToken(code: String): AppResult<LoginResult> {
        appAccessTokenCodes += code
        return appAccessTokenHandler(code)
    }

    override suspend fun smsCountryList(): AppResult<SmsCountries> = smsCountryListResult

    override suspend fun smsSend(
        cid: String,
        tel: String,
        geetest: GeetestResult,
        source: String,
    ): AppResult<SmsSendResult> {
        val call = SmsSendCall(cid = cid, tel = tel, geetest = geetest, source = source)
        smsSendCalls += call
        return smsSendHandler(call)
    }

    override suspend fun smsLogin(
        cid: String,
        tel: String,
        code: String,
        captchaKey: String,
        source: String,
        keep: Boolean,
        goUrl: String?,
    ): AppResult<LoginResult> {
        val call = SmsLoginCall(
            cid = cid,
            tel = tel,
            code = code,
            captchaKey = captchaKey,
            source = source,
            keep = keep,
            goUrl = goUrl,
        )
        smsLoginCalls += call
        return smsLoginHandler(call)
    }

    override suspend fun riskCaptcha(): AppResult<RiskCaptcha> = riskCaptchaResult

    override suspend fun riskSmsSend(
        tmpCode: String,
        recaptchaToken: String,
        geeChallenge: String,
        geeValidate: String,
        geeSeccode: String,
    ): AppResult<RiskSmsSendResult> = riskSmsSendHandler(
        RiskSmsSendCall(tmpCode, recaptchaToken, geeChallenge, geeValidate, geeSeccode),
    )

    override suspend fun riskTelVerify(
        tmpCode: String,
        captchaKey: String,
        code: String,
        requestId: String,
    ): AppResult<RiskTelVerify> = riskTelVerifyHandler(
        RiskTelVerifyCall(tmpCode, captchaKey, code, requestId),
    )

    override suspend fun exchangeCookie(code: String): AppResult<Unit> {
        exchangeCookieCodes += code
        return exchangeCookieHandler(code)
    }

    override suspend fun feedRecommend(key: String?, refresh: Boolean): AppResult<FeedPage> =
        notConfigured("feedRecommend")

    override suspend fun popular(page: Int): AppResult<FeedPage> = notConfigured("popular")

    override suspend fun videoView(bvid: String): AppResult<VideoDetail> = notConfigured("videoView")

    override suspend fun playUrl(bvid: String, cid: Long, qn: Int): AppResult<PlayUrl> =
        notConfigured("playUrl")

    override suspend fun playerV2(bvid: String, cid: Long): AppResult<PlayerV2Info> =
        notConfigured("playerV2")

    override suspend fun danmakuSegment(cid: Long, segIndex: Int, wbi: Boolean): AppResult<ByteArray> =
        notConfigured("danmakuSegment")

    override suspend fun search(keyword: String, type: SearchType, page: Int): AppResult<SearchResult> =
        notConfigured("search")

    override suspend fun videoRelated(bvid: String): AppResult<List<VideoSummary>> =
        notConfigured("videoRelated")

    override suspend fun searchSuggest(keyword: String): AppResult<List<String>> =
        notConfigured("searchSuggest")

    override suspend fun dynamicFeed(offset: String?): AppResult<DynamicPage> = notConfigured("dynamicFeed")

    override suspend fun comments(oid: Long, cursor: String?, sort: CommentSort): AppResult<CommentPage> =
        notConfigured("comments")

    override suspend fun replies(root: Long, cursor: String?, oid: Long?): AppResult<ReplyPage> =
        notConfigured("replies")

    override suspend fun userSpace(mid: Long, page: Int): AppResult<UserSpace> = notConfigured("userSpace")

    override suspend fun favList(mediaId: String, page: Int): AppResult<FavoriteItemsPage> =
        notConfigured("favList")

    override suspend fun favoriteFolders(mid: Long): AppResult<List<FavoriteFolder>> =
        notConfigured("favoriteFolders")

    override suspend fun history(cursor: String?): AppResult<HistoryPage> = notConfigured("history")

    override suspend fun heartbeat(
        aid: Long,
        bvid: String,
        cid: Long,
        playedTimeSec: Long,
        csrf: String?,
    ): AppResult<Unit> = notConfigured("heartbeat")

    private fun <T> notConfigured(method: String): AppResult<T> =
        AppResult.Failure(AppError.Unknown(IllegalStateException("FakeBiliApi.$method 未配置")))
}

internal data class RiskSmsSendCall(
    val tmpCode: String,
    val recaptchaToken: String,
    val geeChallenge: String,
    val geeValidate: String,
    val geeSeccode: String,
)

internal data class RiskTelVerifyCall(
    val tmpCode: String,
    val captchaKey: String,
    val code: String,
    val requestId: String,
)
