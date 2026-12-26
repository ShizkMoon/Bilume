package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.model.SearchResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.model.ConversationPage
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FeedPage
import app.bilume.core.model.MessageHistoryPage
import app.bilume.core.model.MessageSendResult
import app.bilume.core.model.SearchType
import app.bilume.core.model.UserSpace
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoSummary
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * [BiliApi] 的 Ktor 实现。
 *
 * - JSON 解析与模型映射在 [DispatcherProvider.default] 上执行。
 * - WBI key 缺失时自动调用 nav 获取；签名校验 -403 时刷新 nav 并重试一次，不循环。
 * - 写操作表单不重试；重试策略由 [ApiClient] 处理。
 */
class KtorBiliApi(
    private val apiClient: ApiClient,
    private val cookieJar: BiliCookieJar,
    private val wbiKeyStore: WbiKeyStore = InMemoryWbiKeyStore(),
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val onAuthRequired: (AppError, Long) -> Unit = { _, _ -> },
) : BiliApi {

    private data class FetchedEnvelope(
        val envelope: BiliEnvelope,
        val requestEpoch: Long,
    )

    private val wbiSigner = WbiSigner(wbiKeyStore)
    private val wbiRefreshFlight = SingleFlight<Unit, WbiKeys?>()
    private val cookieRefreshFlight = SingleFlight<Long, AppResult<CookieRefreshResult>>()

    // ---- 账号、启动引导与 Cookie ----

    override suspend fun nav(): AppResult<NavState> {
        val fetched = when (val raw = fetchEnvelopeRaw(apiUrl(ProtocolConfig.Paths.NAV))) {
            is AppResult.Failure -> return raw
            is AppResult.Success -> raw.value
        }
        val envelope = fetched.envelope
        val data = envelope.payloadObject
        val keys = data?.let { parseWbiKeys(it, clockMillis()) }
        if (keys != null) wbiKeyStore.save(keys)
        if (envelope.code != 0) {
            return failure(envelope, BiliCallScope.General, fetched.requestEpoch)
        }
        return parsePayload(ProtocolConfig.Paths.NAV, data) { payload ->
            parseNavState(payload ?: error("nav 缺少 data"), keys)
        }
    }

    override suspend fun fingerSpi(): AppResult<BuvidPair> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        return getPayload(
            path = ProtocolConfig.Paths.FINGER_SPI,
        ) { payload ->
            val data = payload ?: error("finger/spi 缺少 data")
            val buvid3 = data.string("b_3")
            val buvid4 = data.string("b_4")
            val issued = buildList {
                if (buvid3.isNotBlank()) {
                    add(StoredCookie(name = "buvid3", value = buvid3, domain = ProtocolConfig.COOKIE_DOMAIN, path = "/"))
                }
                if (buvid4.isNotBlank()) {
                    add(StoredCookie(name = "buvid4", value = buvid4, domain = ProtocolConfig.COOKIE_DOMAIN, path = "/"))
                }
            }
            cookieJar.putCookies(issued, requestEpoch)
            BuvidPair(buvid3 = buvid3, buvid4 = buvid4)
        }
    }

    override suspend fun genWebTicket(csrf: String?): AppResult<BiliTicketResult> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val ts = clockSeconds()
        val query = BiliTicket.params(ts, csrf.orEmpty()).map { it.key to it.value }
        val result = postFormPayload(
            path = ProtocolConfig.Paths.WEB_TICKET,
            form = emptyList(),
            query = query,
            baseUrl = ProtocolConfig.API_BASE,
        ) { data ->
            BiliTicket.parsePayload(data) ?: error("GenWebTicket 缺少 ticket")
        }
        if (result is AppResult.Success) {
            val ticket = result.value
            val createdAtSec = ticket.createdAtSec ?: ts
            val ttlSec = ticket.ttlSec ?: ProtocolConfig.BILI_TICKET_TTL_SECONDS
            cookieJar.putCookies(
                listOf(
                    StoredCookie(
                        name = "bili_ticket",
                        value = ticket.ticket,
                        domain = ProtocolConfig.COOKIE_DOMAIN,
                        path = "/",
                        expiresAtEpochMs = (createdAtSec + ttlSec) * 1000L,
                    ),
                ),
                requestEpoch,
            )
        }
        return result
    }

    override suspend fun cookieRefresh(): AppResult<CookieRefreshResult> {
        val refreshEpoch = cookieJar.authGuard.sendingEpoch()
        return cookieRefreshFlight.run(refreshEpoch) { performCookieRefresh(refreshEpoch) }
    }

    private suspend fun performCookieRefresh(refreshEpoch: Long): AppResult<CookieRefreshResult> {
        return withContext(cookieJar.authGuard.epochContext(refreshEpoch)) {
            if (cookieJar.authGuard.currentEpoch() != refreshEpoch) {
                return@withContext refreshStaleFailure()
            }
            val csrf = cookieJar.cookieValue("bili_jct").orEmpty()
            val info = when (
                val result = getPayload(
                    path = ProtocolConfig.Paths.COOKIE_INFO,
                    params = listOf("csrf" to csrf),
                    baseUrl = ProtocolConfig.PASSPORT_BASE,
                ) { data -> parseCookieRefreshInfo(data) }
            ) {
                is AppResult.Failure -> return@withContext result
                is AppResult.Success -> result.value
            }
            if (cookieJar.authGuard.currentEpoch() != refreshEpoch) {
                return@withContext refreshStaleFailure()
            }
            if (!info.refresh) {
                return@withContext AppResult.Success(CookieRefreshResult(refreshed = false, info = info))
            }

            val refreshCsrf = info.refreshCsrf ?: cookieJar.cookieValue("refresh_csrf")
            val refreshToken = info.refreshToken
            val timestamp = info.timestamp
            if (refreshCsrf.isNullOrBlank() || refreshToken.isNullOrBlank() || timestamp == null) {
                return@withContext AppResult.Failure(
                    AppError.Api(-1, "Cookie 刷新参数不完整", ApiErrorKind.Unknown),
                )
            }

            if (cookieJar.authGuard.currentEpoch() != refreshEpoch) {
                return@withContext refreshStaleFailure()
            }
            val refreshForm = listOf(
                "csrf" to csrf,
                "refresh_csrf" to refreshCsrf,
                "source" to ProtocolConfig.LOGIN_SOURCE_WEB,
                "refresh_token" to refreshToken,
                "timestamp" to timestamp.toString(),
            )
            val refreshed = when (
                val result = postFormPayload(
                    path = ProtocolConfig.Paths.COOKIE_REFRESH,
                    form = refreshForm,
                ) { data -> parseCookieRefreshInfo(data) }
            ) {
                is AppResult.Failure -> return@withContext result
                is AppResult.Success -> result.value
            }
            if (cookieJar.authGuard.currentEpoch() != refreshEpoch) {
                return@withContext refreshStaleFailure()
            }

            val confirmForm = listOf(
                "csrf" to (cookieJar.cookieValue("bili_jct") ?: csrf),
                "refresh_token" to (refreshed.refreshToken ?: refreshToken),
                "timestamp" to (refreshed.timestamp ?: timestamp).toString(),
            )
            val result = postFormPayload(
                path = ProtocolConfig.Paths.COOKIE_CONFIRM,
                form = confirmForm,
            ) { data -> parseCookieRefreshInfo(data) }
            if (result is AppResult.Failure) return@withContext result
            if (cookieJar.authGuard.currentEpoch() != refreshEpoch) {
                return@withContext refreshStaleFailure()
            }
            AppResult.Success(CookieRefreshResult(refreshed = true, info = info))
        }
    }

    private fun refreshStaleFailure(): AppResult.Failure =
        AppResult.Failure(AppError.LoginRequired)

    // ---- 扫码登录 ----

    override suspend fun qrGenerate(): AppResult<QrGenerate> = getPayload(
        path = ProtocolConfig.Paths.QR_GENERATE,
        params = listOf("source" to "main-fe-header"),
        baseUrl = ProtocolConfig.PASSPORT_BASE,
    ) { data ->
        val obj = data ?: error("qrcode/generate 缺少 data")
        QrGenerate(url = obj.string("url"), qrcodeKey = obj.string("qrcode_key"))
    }

    override suspend fun qrPoll(key: String): AppResult<QrPoll> = getPayload(
        path = ProtocolConfig.Paths.QR_POLL,
        params = listOf("qrcode_key" to key),
        baseUrl = ProtocolConfig.PASSPORT_BASE,
    ) { data -> parseQrPoll(data) }

    override suspend fun tvQrGenerate(): AppResult<QrGenerate> {
        val params = AppSign.sign(
            params = mapOf(
                "local_id" to "0",
                "platform" to "android",
                "mobi_app" to "android_hd",
            ),
            appKey = AppSign.APP_KEY_ANDROID_HD,
            appSec = AppSign.APP_SEC_ANDROID_HD,
            ts = clockSeconds(),
        )
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val transport = withContext(cookieJar.authGuard.epochContext(requestEpoch)) {
            apiClient.postForm(
                url = ProtocolConfig.PASSPORT_BASE + ProtocolConfig.Paths.TV_QR_AUTH_CODE,
                form = emptyList(),
                query = params.toList(),
                headers = appHeaders(ProtocolConfig.APP_USER_AGENT),
                includeOrigin = false,
            )
        }
        val parsed = when (transport) {
            is AppResult.Failure -> return transport
            is AppResult.Success -> parseEnvelope(transport.value, ProtocolConfig.Paths.TV_QR_AUTH_CODE)
        }
        val envelope = when (parsed) {
            is AppResult.Failure -> return parsed
            is AppResult.Success -> parsed.value
        }
        if (envelope.code != 0) {
            return failure(envelope, BiliCallScope.General, requestEpoch)
        }
        return parsePayload(ProtocolConfig.Paths.TV_QR_AUTH_CODE, envelope.payloadObject) { data ->
            val obj = data ?: error("tv qr auth_code 缺少 data")
            val url = obj.stringOrNull("url")?.takeIf { it.isNotBlank() } ?: error("tv qr auth_code 缺少 url")
            val authCode = obj.stringOrNull("auth_code")?.takeIf { it.isNotBlank() }
                ?: error("tv qr auth_code 缺少 auth_code")
            QrGenerate(url = url, qrcodeKey = authCode)
        }
    }

    override suspend fun tvQrPoll(authCode: String): AppResult<QrPoll> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val params = AppSign.sign(
            params = mapOf(
                "auth_code" to authCode,
                "local_id" to "0",
            ),
            appKey = AppSign.APP_KEY_ANDROID_HD,
            appSec = AppSign.APP_SEC_ANDROID_HD,
            ts = clockSeconds(),
        )
        val transport = withContext(cookieJar.authGuard.epochContext(requestEpoch)) {
            apiClient.postForm(
                url = ProtocolConfig.PASSPORT_BASE + ProtocolConfig.Paths.TV_QR_POLL,
                form = emptyList(),
                query = params.toList(),
                headers = appHeaders(ProtocolConfig.APP_USER_AGENT),
                includeOrigin = false,
            )
        }
        val parsed = when (transport) {
            is AppResult.Failure -> return transport
            is AppResult.Success -> parseEnvelope(transport.value, ProtocolConfig.Paths.TV_QR_POLL)
        }
        val envelope = when (parsed) {
            is AppResult.Failure -> return parsed
            is AppResult.Success -> parsed.value
        }
        val status = when (envelope.code) {
            0 -> return parsePayload(ProtocolConfig.Paths.TV_QR_POLL, envelope.payloadObject) { data ->
                val obj = data ?: error("tv qr poll 缺少 data")
                val login = parseLoginResult(obj)
                val accessToken = login.accessToken?.takeIf { it.isNotBlank() }
                    ?: error("tv qr poll 缺少 access_token")
                persistLoginCookies(obj, requestEpoch)
                QrPoll(
                    status = QrPollStatus.Success,
                    code = 0,
                    message = envelope.message,
                    refreshToken = login.refreshToken,
                    timestamp = login.timestamp,
                    accessToken = accessToken,
                )
            }
            86_038 -> QrPollStatus.Expired
            86_039, 86_101 -> QrPollStatus.NotScanned
            86_090 -> QrPollStatus.Scanned
            else -> return failure(envelope, BiliCallScope.General, requestEpoch)
        }
        return AppResult.Success(QrPoll(status = status, code = envelope.code, message = envelope.message))
    }

    // ---- 密码与短信登录 ----

    override suspend fun captcha(): AppResult<CaptchaInfo> = getPayload(
        path = ProtocolConfig.Paths.CAPTCHA,
        params = listOf("source" to ProtocolConfig.LOGIN_SOURCE_WEB),
        baseUrl = ProtocolConfig.PASSPORT_BASE,
    ) { data -> parseCaptchaInfo(data) }

    override suspend fun geetestClientConfig(
        gt: String,
        challenge: String,
    ): AppResult<GeetestClientConfig> {
        if (gt.isBlank() || challenge.isBlank()) {
            return AppResult.Failure(AppError.Parse(GEETEST_CONFIG_PATH, "极验参数为空"))
        }
        val response = when (
            val transport = apiClient.get(
                url = ProtocolConfig.GEETEST_GETTYPE_URL,
                params = listOf("gt" to gt, "challenge" to challenge),
                headers = mapOf("Referer" to ProtocolConfig.DEFAULT_REFERER),
            )
        ) {
            is AppResult.Failure -> return AppResult.Failure(sanitizeGeetestTransportError(transport.error))
            is AppResult.Success -> transport.value
        }
        if (response.body.size > ProtocolConfig.GEETEST_CONFIG_MAX_BYTES) {
            return AppResult.Failure(AppError.Parse(GEETEST_CONFIG_PATH, "极验配置响应过大"))
        }
        return withContext(dispatcherProvider.default) {
            try {
                AppResult.Success(parseGeetestClientConfig(response.bodyText(), gt, challenge))
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                AppResult.Failure(AppError.Parse(GEETEST_CONFIG_PATH, "极验配置无效"))
            }
        }
    }

    override suspend fun passwordKey(): AppResult<PasswordKey> = getPayload(
        path = ProtocolConfig.Paths.PASSWORD_KEY,
        baseUrl = ProtocolConfig.PASSPORT_BASE,
    ) { data ->
        val key = parsePasswordKey(data)
        if (key.hash.isBlank() || key.key.isBlank()) error("web/key 缺少 hash 或 key")
        key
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
        val key = if (passwordKey != null) {
            passwordKey
        } else {
            when (val result = passwordKey()) {
                is AppResult.Failure -> return result
                is AppResult.Success -> result.value
            }
        }
        val encrypted = try {
            PasswordCrypto.encryptPassword(password = password, hash = key.hash, publicKeyPem = key.key)
        } catch (throwable: Throwable) {
            return AppResult.Failure(AppError.Unknown(throwable))
        }
        val form = buildList {
            add("username" to username)
            add("password" to encrypted)
            add("keep" to if (keep) "1" else "0")
            add("token" to geetest.token)
            add("challenge" to geetest.challenge)
            add("validate" to geetest.validate)
            add("seccode" to geetest.seccode)
            if (!goUrl.isNullOrBlank()) add("go_url" to goUrl)
            if (source.isNotBlank()) add("source" to source)
        }
        return postFormPayload(ProtocolConfig.Paths.PASSWORD_LOGIN, form) { data -> parseLoginResult(data) }
    }

    override suspend fun appPasswordLogin(
        username: String,
        password: String,
        passwordKey: PasswordKey?,
    ): AppResult<LoginResult> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val key = if (passwordKey != null) {
            passwordKey
        } else {
            when (val result = passwordKey()) {
                is AppResult.Failure -> return result
                is AppResult.Success -> result.value
            }
        }
        val encrypted = try {
            PasswordCrypto.encryptPassword(password = password, hash = key.hash, publicKeyPem = key.key)
        } catch (throwable: Throwable) {
            return AppResult.Failure(AppError.Unknown(throwable))
        }
        val form = AppSign.sign(
            params = linkedMapOf(
                "actionKey" to "appkey",
                "build" to "6270200",
                "captcha" to "",
                "challenge" to "",
                "channel" to "bili",
                "device" to "phone",
                "mobi_app" to "android",
                "password" to encrypted,
                "permission" to "ALL",
                "platform" to "android",
                "seccode" to "",
                "subid" to "1",
                "username" to username,
                "validate" to "",
            ),
            appKey = AppSign.APP_KEY_ANDROID,
            appSec = AppSign.APP_SEC_ANDROID,
            ts = clockSeconds(),
        )
        return postFormPayload(
            path = ProtocolConfig.Paths.APP_PASSWORD_LOGIN,
            form = form.toList(),
            headers = appHeaders(ProtocolConfig.ANDROID_APP_USER_AGENT),
            includeOrigin = false,
        ) { data ->
            val login = parseLoginResult(data)
            persistLoginCookies(data, requestEpoch)
            login
        }
    }

    override suspend fun appAccessToken(code: String): AppResult<LoginResult> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val form = AppSign.sign(
            params = linkedMapOf(
                "build" to "6270200",
                "buvid" to cookieJar.cookieValue("buvid3").orEmpty(),
                "code" to code,
                "disable_rcmd" to "0",
                "grant_type" to "authorization_code",
                "local_id" to "0",
                "mobi_app" to "android",
                "platform" to "android",
            ),
            appKey = AppSign.APP_KEY_ANDROID,
            appSec = AppSign.APP_SEC_ANDROID,
            ts = clockSeconds(),
        )
        return postFormPayload(
            path = ProtocolConfig.Paths.APP_ACCESS_TOKEN,
            form = form.toList(),
            headers = appHeaders(ProtocolConfig.ANDROID_APP_USER_AGENT),
            includeOrigin = false,
        ) { data ->
            val login = parseLoginResult(data)
            persistLoginCookies(data, requestEpoch)
            login
        }
    }

    override suspend fun smsCountryList(): AppResult<SmsCountries> = getPayload(
        path = ProtocolConfig.Paths.SMS_COUNTRY_LIST,
        baseUrl = ProtocolConfig.PASSPORT_BASE,
    ) { data -> parseSmsCountries(data) }

    override suspend fun smsSend(
        cid: String,
        tel: String,
        geetest: GeetestResult,
        source: String,
    ): AppResult<SmsSendResult> {
        val form = listOf(
            "cid" to cid,
            "tel" to tel,
            "source" to source,
            "token" to geetest.token,
            "challenge" to geetest.challenge,
            "validate" to geetest.validate,
            "seccode" to geetest.seccode,
        )
        return postFormPayload(ProtocolConfig.Paths.SMS_SEND, form) { data ->
            val obj = data ?: error("sms/send 缺少 data")
            val captchaKey = obj.string("captcha_key")
            if (captchaKey.isBlank()) error("sms/send 缺少 captcha_key")
            SmsSendResult(captchaKey = captchaKey)
        }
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
        val form = buildList {
            add("cid" to cid)
            add("tel" to tel)
            add("code" to code)
            add("source" to source)
            add("captcha_key" to captchaKey)
            add("keep" to if (keep) "1" else "0")
            if (!goUrl.isNullOrBlank()) add("go_url" to goUrl)
        }
        return postFormPayload(ProtocolConfig.Paths.SMS_LOGIN, form) { data -> parseLoginResult(data) }
    }

    // ---- 风控二次验证 ----

    override suspend fun riskCaptcha(): AppResult<RiskCaptcha> = postFormPayload(
        path = ProtocolConfig.Paths.RISK_CAPTCHA,
        form = listOf("source" to "risk"),
    ) { data -> parseRiskCaptcha(data) }

    override suspend fun riskSmsSend(
        tmpCode: String,
        recaptchaToken: String,
        geeChallenge: String,
        geeValidate: String,
        geeSeccode: String,
    ): AppResult<RiskSmsSendResult> {
        val form = listOf(
            "tmp_code" to tmpCode,
            "sms_type" to "loginTelCheck",
            "recaptcha_token" to recaptchaToken,
            "gee_challenge" to geeChallenge,
            "gee_validate" to geeValidate,
            "gee_seccode" to geeSeccode,
        )
        return postFormPayload(ProtocolConfig.Paths.RISK_SMS_SEND, form) { data ->
            val obj = data ?: error("safecenter sms/send 缺少 data")
            val captchaKey = obj.string("captcha_key")
            if (captchaKey.isBlank()) error("safecenter sms/send 缺少 captcha_key")
            RiskSmsSendResult(captchaKey = captchaKey)
        }
    }

    override suspend fun riskTelVerify(
        tmpCode: String,
        captchaKey: String,
        code: String,
        requestId: String,
    ): AppResult<RiskTelVerify> {
        val form = listOf(
            "tmp_code" to tmpCode,
            "captcha_key" to captchaKey,
            "type" to "loginTelCheck",
            "code" to code,
            "request_id" to requestId,
            "source" to "risk",
        )
        return postFormPayload(ProtocolConfig.Paths.RISK_TEL_VERIFY, form) { data ->
            parseRiskTelVerify(data)
        }
    }

    override suspend fun exchangeCookie(code: String): AppResult<Unit> = postFormPayload(
        path = ProtocolConfig.Paths.EXCHANGE_COOKIE,
        form = listOf("code" to code, "source" to "risk"),
    ) { Unit }

    // ---- 内容接口 ----

    override suspend fun feedRecommend(key: String?, refresh: Boolean): AppResult<FeedPage> {
        val params = linkedMapOf(
            "ps" to "12",
            "fresh_type" to if (refresh) "4" else "3",
            "feed_version" to "V8",
            "web_location" to "1430650",
        )
        if (!key.isNullOrBlank()) params["key"] = key
        return wbiPayload(ProtocolConfig.Paths.FEED_RECOMMEND, params) { data ->
            parseFeedPage(data, popular = false)
        }
    }

    override suspend fun popular(page: Int): AppResult<FeedPage> = getPayload(
        path = ProtocolConfig.Paths.POPULAR,
        params = listOf("pn" to page.toString(), "ps" to "20"),
    ) { data -> parseFeedPage(data, popular = true) }

    override suspend fun videoView(bvid: String): AppResult<VideoDetail> = getPayload(
        path = ProtocolConfig.Paths.VIDEO_VIEW,
        params = listOf("bvid" to bvid),
    ) { data -> parseVideoDetail(data ?: error("view 缺少 data")) }

    override suspend fun videoRelated(bvid: String): AppResult<List<VideoSummary>> = getElementPayload(
        path = ProtocolConfig.Paths.VIDEO_RELATED,
        params = listOf("bvid" to bvid),
    ) { payload -> parseVideoRelated(payload, currentBvid = bvid) }

    override suspend fun playUrl(bvid: String, cid: Long, qn: Int): AppResult<PlayUrl> = wbiPayload(
        path = ProtocolConfig.Paths.PLAY_URL,
        params = linkedMapOf(
            "bvid" to bvid,
            "cid" to cid.toString(),
            "qn" to qn.toString(),
            "fnval" to "4048",
            "fnver" to "0",
            "fourk" to "1",
        ),
        scope = BiliCallScope.PlayUrl,
    ) { data -> parsePlayUrlData(data ?: error("playurl 缺少 data")) }

    override suspend fun playerV2(bvid: String, cid: Long): AppResult<PlayerV2Info> = wbiPayload(
        path = ProtocolConfig.Paths.PLAYER_V2,
        params = linkedMapOf("bvid" to bvid, "cid" to cid.toString()),
    ) { data -> parsePlayerV2Data(data ?: JsonObject(emptyMap())) }

    override suspend fun danmakuSegment(cid: Long, segIndex: Int, wbi: Boolean): AppResult<ByteArray> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val params = listOf(
            "type" to "1",
            "oid" to cid.toString(),
            "segment_index" to segIndex.toString(),
        )
        val transport = withContext(cookieJar.authGuard.epochContext(requestEpoch)) {
            if (wbi) {
                if (wbiKeyStore.get() == null) refreshWbiKeys()
                val signedUrl = wbiSigner.sign(
                    apiUrl(ProtocolConfig.Paths.DANMAKU_SEGMENT_WBI),
                    params.toMap(),
                    clockSeconds(),
                ) ?: return@withContext AppResult.Failure(
                    AppError.Api(-1, "WBI key 不可用", ApiErrorKind.Unknown),
                )
                apiClient.get(signedUrl)
            } else {
                apiClient.get(apiUrl(ProtocolConfig.Paths.DANMAKU_SEGMENT), params)
            }
        }
        val response = when (transport) {
            is AppResult.Failure -> return transport
            is AppResult.Success -> transport.value
        }
        if (looksLikeJson(response)) {
            val parsed = parseEnvelope(response, ProtocolConfig.Paths.DANMAKU_SEGMENT)
            val envelope = when (parsed) {
                is AppResult.Failure -> return parsed
                is AppResult.Success -> parsed.value
            }
            if (envelope.code != 0) {
                return failure(envelope, BiliCallScope.General, requestEpoch)
            }
            return AppResult.Failure(
                AppError.Parse(ProtocolConfig.Paths.DANMAKU_SEGMENT, "seg.so 返回了 JSON 而非 protobuf"),
            )
        }
        return AppResult.Success(response.body)
    }

    override suspend fun search(
        keyword: String,
        type: SearchType,
        page: Int,
    ): AppResult<SearchResult> {
        val params = linkedMapOf(
            "keyword" to keyword,
            "page" to page.toString(),
            "page_size" to "20",
        )
        val path = if (type == SearchType.All) {
            ProtocolConfig.Paths.SEARCH_ALL
        } else {
            params["search_type"] = when (type) {
                SearchType.Video -> "video"
                SearchType.User -> "bili_user"
                SearchType.All -> "all"
            }
            ProtocolConfig.Paths.SEARCH_TYPE
        }
        return wbiPayload(path, params) { data -> parseSearch(data, keyword, type, page) }
    }

    override suspend fun searchSuggest(keyword: String): AppResult<List<String>> = getPayload(
        path = ProtocolConfig.Paths.SEARCH_SUGGEST,
        params = listOf("term" to keyword),
        baseUrl = ProtocolConfig.SEARCH_SUGGEST_BASE,
    ) { data -> parseSearchSuggest(data) }

    override suspend fun dynamicFeed(offset: String?): AppResult<DynamicPage> {
        val params = mutableListOf(
            "type" to "all",
            "timezone_offset" to "-480",
        )
        if (!offset.isNullOrBlank()) params.add("offset" to offset)
        return getPayload(ProtocolConfig.Paths.DYNAMIC_FEED, params) { data -> parseDynamicPage(data) }
    }

    override suspend fun comments(
        oid: Long,
        cursor: String?,
        sort: CommentSort,
    ): AppResult<CommentPage> = comments(oid, cursor, sort, type = 1)

    override suspend fun comments(
        oid: Long,
        cursor: String?,
        sort: CommentSort,
        type: Int,
    ): AppResult<CommentPage> {
        val params = linkedMapOf(
            "oid" to oid.toString(),
            "type" to type.toString(),
            "mode" to sort.mode,
            "plat" to "1",
            "ps" to "20",
        )
        if (!cursor.isNullOrBlank()) {
            params["pagination_str"] = JsonObject(mapOf("offset" to JsonPrimitive(cursor))).toString()
        }
        return wbiPayload(ProtocolConfig.Paths.COMMENTS_MAIN, params) { data ->
            parseCommentPage(data, oid)
        }
    }

    override suspend fun replies(
        root: Long,
        cursor: String?,
        oid: Long?,
    ): AppResult<ReplyPage> = replies(root, cursor, oid, type = 1)

    override suspend fun replies(
        root: Long,
        cursor: String?,
        oid: Long?,
        type: Int,
    ): AppResult<ReplyPage> {
        val page = cursor?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val params = mutableListOf(
            "root" to root.toString(),
            "type" to type.toString(),
            "pn" to page.toString(),
            "ps" to "20",
            "sort" to "1",
        )
        if (oid != null && oid > 0L) params.add("oid" to oid.toString())
        return getPayload(ProtocolConfig.Paths.REPLIES, params) { data ->
            parseReplyPage(data, root)
        }
    }

    override suspend fun userSpace(mid: Long, page: Int): AppResult<UserSpace> {
        val user = when (
            val result = wbiPayload(
                path = ProtocolConfig.Paths.SPACE_ACC_INFO,
                params = linkedMapOf("mid" to mid.toString()),
            ) { data ->
                parseUserSpaceInfo(data ?: error("acc/info 缺少 data"), mid)
            }
        ) {
            is AppResult.Failure -> return result
            is AppResult.Success -> result.value
        }
        val videos = when (
            val result = wbiPayload(
                path = ProtocolConfig.Paths.SPACE_ARC_SEARCH,
                params = linkedMapOf(
                    "mid" to mid.toString(),
                    "pn" to page.toString(),
                    "ps" to "30",
                    "order" to "pubdate",
                    "platform" to "web",
                ),
            ) { data -> parseUserSpaceVideos(data, user) }
        ) {
            is AppResult.Failure -> return result
            is AppResult.Success -> result.value
        }
        return AppResult.Success(UserSpace(user = user, videos = videos))
    }

    override suspend fun favList(mediaId: String, page: Int): AppResult<FavoriteItemsPage> = getPayload(
        path = ProtocolConfig.Paths.FAV_ITEMS,
        params = listOf(
            "media_id" to mediaId,
            "pn" to page.toString(),
            "ps" to "20",
            "platform" to "web",
        ),
    ) { data -> parseFavoriteItems(data) }

    override suspend fun favoriteFolders(mid: Long): AppResult<List<FavoriteFolder>> = getPayload(
        path = ProtocolConfig.Paths.FAV_FOLDERS,
        params = listOf("up_mid" to mid.toString()),
    ) { data -> parseFavoriteFolders(data) }

    override suspend fun history(cursor: String?): AppResult<HistoryPage> {
        val params = mutableListOf(
            "business" to "archive",
            "ps" to "20",
        )
        if (!cursor.isNullOrBlank()) {
            val parts = cursor.split(':')
            parts.getOrNull(0)?.toLongOrNull()?.let { params.add("max" to it.toString()) }
            parts.getOrNull(1)?.toLongOrNull()?.let { params.add("view_at" to it.toString()) }
        }
        return getPayload(ProtocolConfig.Paths.HISTORY_CURSOR, params) { data -> parseHistory(data) }
    }

    override suspend fun heartbeat(
        aid: Long,
        bvid: String,
        cid: Long,
        playedTimeSec: Long,
        csrf: String?,
    ): AppResult<Unit> {
        val token = csrf?.takeIf { it.isNotBlank() } ?: cookieJar.cookieValue("bili_jct").orEmpty()
        val form = listOf(
            "aid" to aid.toString(),
            "bvid" to bvid,
            "cid" to cid.toString(),
            "played_time" to playedTimeSec.toString(),
            "csrf" to token,
        )
        return postFormPayload(
            path = ProtocolConfig.Paths.HEARTBEAT,
            form = form,
            baseUrl = ProtocolConfig.API_BASE,
        ) { Unit }
    }

    // ---- 私信（Web 旧 HTTP 接口，api.vc.bilibili.com） ----

    override suspend fun messageSessions(endTsMicros: Long?): AppResult<ConversationPage> {
        val params = buildList {
            add("session_type" to "1")
            add("group_fold" to "1")
            add("unfollow_fold" to "0")
            add("sort_rule" to "2")
            add("build" to "0")
            add("mobi_app" to "web")
            endTsMicros?.let { add("end_ts" to it.toString()) }
        }
        val parsed = when (
            val result = getImPayload(ProtocolConfig.Paths.IM_SESSIONS, params) { data ->
                BiliMessageParser.parseSessions(data)
            }
        ) {
            is AppResult.Failure -> return result
            is AppResult.Success -> result.value
        }
        val mids = parsed.sessions
            .filter { it.systemMsgType == 0 }
            .map { it.talkerId }
            .distinct()
        val cardsResult = fetchUserCardsResult(mids)
        val cardsLoaded = cardsResult is AppResult.Success
        val cards = (cardsResult as? AppResult.Success)?.value
            ?.associateBy { it.mid }
            .orEmpty()
        val page = withContext(dispatcherProvider.default) {
            BiliMessageParser.toConversationPage(parsed, cards, cardsLoaded)
        }
        return AppResult.Success(page)
    }

    override suspend fun messageHistory(
        talkerId: Long,
        beforeSeqno: Long?,
        afterSeqno: Long?,
        size: Int,
    ): AppResult<MessageHistoryPage> {
        val params = buildList {
            add("talker_id" to talkerId.toString())
            add("session_type" to "1")
            add("size" to size.toString())
            add("sender_device_id" to "1")
            add("build" to "0")
            add("mobi_app" to "web")
            beforeSeqno?.let { add("end_seqno" to it.toString()) }
            afterSeqno?.let { add("begin_seqno" to it.toString()) }
        }
        return getImPayload(ProtocolConfig.Paths.IM_MESSAGES, params) { data ->
            BiliMessageParser.parseHistory(data, talkerId)
        }
    }

    override suspend fun messageSend(receiverId: Long, text: String): AppResult<MessageSendResult> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val senderUid = cookieJar.cookieValue("DedeUserID")?.trim()?.toLongOrNull()
            ?: return imAuthFailure(-101, "未登录或登录状态缺少用户 ID", requestEpoch)
        val csrf = cookieJar.cookieValue("bili_jct")?.takeIf { it.isNotBlank() }
            ?: return imAuthFailure(-111, "缺少 CSRF token", requestEpoch)
        val form = listOf(
            "msg[sender_uid]" to senderUid.toString(),
            "msg[receiver_id]" to receiverId.toString(),
            "msg[receiver_type]" to "1",
            "msg[msg_type]" to "1",
            "msg[msg_status]" to "0",
            "msg[dev_id]" to UUID.randomUUID().toString(),
            "msg[timestamp]" to clockSeconds().toString(),
            "msg[new_face_version]" to "1",
            "msg[content]" to JsonObject(mapOf("content" to JsonPrimitive(text))).toString(),
            "from_firework" to "0",
            "build" to "0",
            "mobi_app" to "web",
            "csrf" to csrf,
            "csrf_token" to csrf,
        )
        return postImForm(ProtocolConfig.Paths.IM_SEND, form) { data ->
            BiliMessageParser.parseSendAck(data)
        }
    }

    override suspend fun messageAck(talkerId: Long, ackSeqno: Long): AppResult<Unit> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val csrf = cookieJar.cookieValue("bili_jct")?.takeIf { it.isNotBlank() }
            ?: return imAuthFailure(-111, "缺少 CSRF token", requestEpoch)
        val form = listOf(
            "talker_id" to talkerId.toString(),
            "session_type" to "1",
            "ack_seqno" to ackSeqno.toString(),
            "build" to "0",
            "mobi_app" to "web",
            "csrf" to csrf,
            "csrf_token" to csrf,
        )
        return postImForm(ProtocolConfig.Paths.IM_ACK, form) { Unit }
    }

    override suspend fun messageUnread(): AppResult<Int> {
        val singleParams = listOf(
            "unread_type" to "0",
            "show_unfollow_list" to "1",
            "show_dustbin" to "1",
            "build" to "0",
            "mobi_app" to "web",
        )
        val single = when (
            val result = getImPayload(ProtocolConfig.Paths.IM_SINGLE_UNREAD, singleParams) { data ->
                BiliMessageParser.parseSingleUnread(data)
            }
        ) {
            is AppResult.Failure -> return result
            is AppResult.Success -> result.value
        }
        val groupParams = listOf("build" to "0", "mobi_app" to "web")
        val group = getImPayload(ProtocolConfig.Paths.IM_GROUP_UNREAD, groupParams) { data ->
            BiliMessageParser.parseGroupUnread(data)
        }
        val groupUnread = (group as? AppResult.Success)?.value ?: 0
        return AppResult.Success(single + groupUnread)
    }

    override suspend fun messageUserCards(mids: List<Long>): AppResult<List<UserSummary>> =
        fetchUserCardsResult(mids)

    private suspend fun fetchUserCardsResult(mids: List<Long>): AppResult<List<UserSummary>> {
        val distinct = mids.distinct()
        if (distinct.isEmpty()) return AppResult.Success(emptyList())
        val collected = mutableListOf<UserSummary>()
        for (batch in distinct.chunked(20)) {
            val envelope = when (
                val raw = fetchImEnvelope(
                    ProtocolConfig.Paths.IM_USER_CARDS,
                    listOf("uids" to batch.joinToString(",")),
                )
            ) {
                is AppResult.Failure -> return raw
                is AppResult.Success -> raw.value
            }
            val parsed = parseImPayloadElement(ProtocolConfig.Paths.IM_USER_CARDS, envelope.payload) {
                BiliMessageParser.parseUserCards(it)
            }
            when (parsed) {
                is AppResult.Failure -> return parsed
                is AppResult.Success -> collected += parsed.value
            }
        }
        return AppResult.Success(collected)
    }

    // ---- 内部请求与解析 ----

    private fun appHeaders(userAgent: String): Map<String, String> =
        mapOf("User-Agent" to userAgent)

    private fun persistLoginCookies(data: JsonObject?, requestEpoch: Long) {
        val cookies = data?.obj("cookie_info")?.objects("cookies") ?: return
        val issued = cookies.mapNotNull { cookie ->
            val name = cookie.stringOrNull("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val value = cookie.stringOrNull("value") ?: return@mapNotNull null
            val expires = cookie.longOrNull("expires")?.takeIf { it > 0L }?.times(1_000L)
            val domain = cookie.stringOrNull("domain")?.takeIf { it.isNotBlank() }
                ?: ProtocolConfig.COOKIE_DOMAIN
            val path = cookie.stringOrNull("path")?.takeIf { it.isNotBlank() } ?: "/"
            StoredCookie(
                name = name,
                value = value,
                domain = domain,
                path = path,
                expiresAtEpochMs = expires,
            )
        }
        cookieJar.putCookies(issued, requestEpoch)
    }

    private fun apiUrl(path: String): String = ProtocolConfig.API_BASE + path

    private val imHeaders: Map<String, String> = mapOf(
        "Referer" to ProtocolConfig.MESSAGE_REFERER,
        "Origin" to ProtocolConfig.MESSAGE_ORIGIN,
    )

    private fun imAuthFailure(code: Int, message: String, requestEpoch: Long): AppResult.Failure {
        val error = AppError.Api(code, message, ApiErrorKind.Unauthorized)
        notifyAuthRequired(error, requestEpoch)
        return AppResult.Failure(error)
    }

    private fun imFailure(envelope: BiliEnvelope, requestEpoch: Long): AppResult.Failure {
        val error = BiliMessageParser.mapError(envelope.code, envelope.message)
        notifyAuthRequired(error, requestEpoch)
        return AppResult.Failure(error)
    }

    private suspend fun fetchImEnvelope(
        path: String,
        params: List<Pair<String, String>> = emptyList(),
    ): AppResult<BiliEnvelope> {
        val transport = fetchEnvelopeRaw(
            url = ProtocolConfig.VC_BASE + path,
            params = params,
            headers = imHeaders,
        )
        val fetched = when (transport) {
            is AppResult.Failure -> return transport
            is AppResult.Success -> transport.value
        }
        if (fetched.envelope.code != 0) return imFailure(fetched.envelope, fetched.requestEpoch)
        return AppResult.Success(fetched.envelope)
    }

    private suspend fun <T> getImPayload(
        path: String,
        params: List<Pair<String, String>> = emptyList(),
        transform: (JsonObject?) -> T,
    ): AppResult<T> {
        val envelope = when (val raw = fetchImEnvelope(path, params)) {
            is AppResult.Failure -> return raw
            is AppResult.Success -> raw.value
        }
        return parsePayload(path, envelope.payloadObject, transform)
    }

    private suspend fun <T> postImForm(
        path: String,
        form: List<Pair<String, String>>,
        transform: (JsonObject?) -> T,
    ): AppResult<T> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val transport = withContext(cookieJar.authGuard.epochContext(requestEpoch)) {
            apiClient.postForm(
                url = ProtocolConfig.VC_BASE + path,
                form = form,
                headers = imHeaders,
                includeOrigin = false,
            )
        }
        val parsed = when (transport) {
            is AppResult.Failure -> return transport
            is AppResult.Success -> parseEnvelope(transport.value, path)
        }
        val envelope = when (parsed) {
            is AppResult.Failure -> return parsed
            is AppResult.Success -> parsed.value
        }
        if (envelope.code != 0) return imFailure(envelope, requestEpoch)
        return parsePayload(path, envelope.payloadObject, transform)
    }

    private suspend fun <T> parseImPayloadElement(
        path: String,
        payload: JsonElement?,
        transform: (JsonElement?) -> T,
    ): AppResult<T> = withContext(dispatcherProvider.default) {
        try {
            AppResult.Success(transform(payload))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            AppResult.Failure(
                AppError.Parse(path, throwable.message ?: throwable::class.simpleName.orEmpty()),
            )
        }
    }

    private suspend fun parseEnvelope(response: RawResponse, path: String): AppResult<BiliEnvelope> =
        withContext(dispatcherProvider.default) {
            BiliEnvelopeParser.parse(response.bodyText(), path)
        }

    private suspend fun fetchEnvelopeRaw(
        url: String,
        params: List<Pair<String, String>> = emptyList(),
        headers: Map<String, String> = emptyMap(),
    ): AppResult<FetchedEnvelope> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val transport = withContext(cookieJar.authGuard.epochContext(requestEpoch)) {
            apiClient.get(url, params, headers)
        }
        return when (transport) {
            is AppResult.Failure -> transport
            is AppResult.Success -> when (val parsed = parseEnvelope(transport.value, url)) {
                is AppResult.Failure -> parsed
                is AppResult.Success -> AppResult.Success(
                    FetchedEnvelope(envelope = parsed.value, requestEpoch = requestEpoch),
                )
            }
        }
    }

    private suspend fun <T> getPayload(
        path: String,
        params: List<Pair<String, String>> = emptyList(),
        baseUrl: String = ProtocolConfig.API_BASE,
        scope: BiliCallScope = BiliCallScope.General,
        transform: (JsonObject?) -> T,
    ): AppResult<T> {
        val fetched = when (val raw = fetchEnvelopeRaw(baseUrl + path, params)) {
            is AppResult.Failure -> return raw
            is AppResult.Success -> raw.value
        }
        val envelope = fetched.envelope
        if (envelope.code != 0) return failure(envelope, scope, fetched.requestEpoch)
        return parsePayload(path, envelope.payloadObject, transform)
    }

    private suspend fun <T> getElementPayload(
        path: String,
        params: List<Pair<String, String>> = emptyList(),
        baseUrl: String = ProtocolConfig.API_BASE,
        scope: BiliCallScope = BiliCallScope.General,
        transform: (JsonElement?) -> T,
    ): AppResult<T> {
        val fetched = when (val raw = fetchEnvelopeRaw(baseUrl + path, params)) {
            is AppResult.Failure -> return raw
            is AppResult.Success -> raw.value
        }
        val envelope = fetched.envelope
        if (envelope.code != 0) return failure(envelope, scope, fetched.requestEpoch)
        return parseElementPayload(path, envelope.payload, transform)
    }

    private suspend fun <T> postFormPayload(
        path: String,
        form: List<Pair<String, String>>,
        query: List<Pair<String, String>> = emptyList(),
        baseUrl: String = ProtocolConfig.PASSPORT_BASE,
        scope: BiliCallScope = BiliCallScope.General,
        headers: Map<String, String> = emptyMap(),
        includeOrigin: Boolean = true,
        transform: (JsonObject?) -> T,
    ): AppResult<T> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val transport = withContext(cookieJar.authGuard.epochContext(requestEpoch)) {
            apiClient.postForm(
                url = baseUrl + path,
                form = form,
                query = query,
                headers = headers,
                includeOrigin = includeOrigin,
            )
        }
        val parsed = when (transport) {
            is AppResult.Failure -> return transport
            is AppResult.Success -> parseEnvelope(transport.value, path)
        }
        val envelope = when (parsed) {
            is AppResult.Failure -> return parsed
            is AppResult.Success -> parsed.value
        }
        if (envelope.code != 0) return failure(envelope, scope, requestEpoch)
        return parsePayload(path, envelope.payloadObject, transform)
    }

    private companion object {
        const val GEETEST_CONFIG_PATH = "api.geetest.com/gettype.php"
    }

    /** 极验配置请求失败只保留错误类别，不把 HTTP 响应片段带进界面或日志。 */
    private fun sanitizeGeetestTransportError(error: AppError): AppError = when (error) {
        is AppError.Api -> AppError.Api(
            code = error.code,
            message = "极验配置请求失败",
            kind = error.kind,
        )

        else -> error
    }

    private suspend fun <T> parsePayload(
        path: String,
        payload: JsonObject?,
        transform: (JsonObject?) -> T,
    ): AppResult<T> = parseElementPayload(path, payload) { element -> transform(element as? JsonObject) }

    private suspend fun <T> parseElementPayload(
        path: String,
        payload: JsonElement?,
        transform: (JsonElement?) -> T,
    ): AppResult<T> = withContext(dispatcherProvider.default) {
        try {
            AppResult.Success(transform(payload))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            AppResult.Failure(AppError.Parse(path, throwable.message ?: throwable::class.simpleName.orEmpty()))
        }
    }

    private suspend fun <T> wbiPayload(
        path: String,
        params: Map<String, String>,
        scope: BiliCallScope = BiliCallScope.General,
        transform: (JsonObject?) -> T,
    ): AppResult<T> = when (val envelope = wbiEnvelope(path, params, scope)) {
        is AppResult.Failure -> envelope
        is AppResult.Success -> parsePayload(path, envelope.value.payloadObject, transform)
    }

    private suspend fun wbiEnvelope(
        path: String,
        params: Map<String, String>,
        scope: BiliCallScope,
    ): AppResult<BiliEnvelope> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        return withContext(cookieJar.authGuard.epochContext(requestEpoch)) {
            val url = apiUrl(path)
            val first = when (val raw = signedRequest(url, params)) {
                is AppResult.Failure -> return@withContext raw
                is AppResult.Success -> raw.value
            }
            if (first.envelope.code == 0) return@withContext AppResult.Success(first.envelope)
            if (first.envelope.code == ProtocolConfig.CODE_FORBIDDEN &&
                isSignatureFailure(first.envelope.message)
            ) {
                refreshWbiKeys()
                val retried = when (val raw = signedRequest(url, params)) {
                    is AppResult.Failure -> return@withContext raw
                    is AppResult.Success -> raw.value
                }
                if (retried.envelope.code == 0) return@withContext AppResult.Success(retried.envelope)
                return@withContext failure(retried.envelope, scope, requestEpoch)
            }
            failure(first.envelope, scope, requestEpoch)
        }
    }

    private suspend fun signedRequest(url: String, params: Map<String, String>): AppResult<FetchedEnvelope> {
        if (wbiKeyStore.get() == null) refreshWbiKeys()
        val signedUrl = wbiSigner.sign(url, params, clockSeconds())
            ?: return AppResult.Failure(AppError.Api(-1, "WBI key 不可用", ApiErrorKind.Unknown))
        return fetchEnvelopeRaw(signedUrl)
    }

    private suspend fun refreshWbiKeys(): WbiKeys? =
        wbiRefreshFlight.run(Unit) { fetchWbiKeys() }

    private suspend fun fetchWbiKeys(): WbiKeys? {
        val raw = fetchEnvelopeRaw(apiUrl(ProtocolConfig.Paths.NAV))
        val envelope = (raw as? AppResult.Success)?.value?.envelope ?: return null
        val data = envelope.payloadObject ?: return null
        val keys = parseWbiKeys(data, clockMillis()) ?: return null
        wbiKeyStore.save(keys)
        return keys
    }

    private fun failure(
        envelope: BiliEnvelope,
        scope: BiliCallScope,
        requestEpoch: Long,
    ): AppResult.Failure {
        val error = BiliErrorMapper.map(envelope.code, envelope.message, scope)
            ?: AppError.Api(envelope.code, envelope.message, ApiErrorKind.Unknown)
        notifyAuthRequired(error, requestEpoch)
        return AppResult.Failure(error)
    }

    private fun notifyAuthRequired(error: AppError, requestEpoch: Long) {
        if (error.requiresAuthCallback() && cookieJar.authGuard.currentEpoch() == requestEpoch) {
            onAuthRequired(error, requestEpoch)
        }
    }

    private fun AppError.requiresAuthCallback(): Boolean = when (this) {
        is AppError.Api -> code == ProtocolConfig.CODE_NOT_LOGGED_IN || code == ProtocolConfig.CODE_CSRF_FAILED
        is AppError.Media -> kind == MediaErrorKind.LoginRequired
        else -> false
    }

    private fun isSignatureFailure(message: String): Boolean {
        val lower = message.lowercase()
        return "签名" in message || "sign" in lower || "w_rid" in lower || "wts" in lower
    }

    private fun looksLikeJson(response: RawResponse): Boolean {
        val contentType = response.contentType
        if (contentType != null && contentType.contains("json", ignoreCase = true)) return true
        val first = response.body.firstOrNull { !it.toInt().toChar().isWhitespace() } ?: return false
        return first.toInt().toChar() == '{'
    }
}
