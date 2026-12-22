package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.MessageKind
import app.bilume.core.model.PgcEpisode
import app.bilume.core.model.PgcRights
import app.bilume.core.model.PgcSeason
import app.bilume.core.model.PgcSection
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * T26 契约尚未冻结（docs/technical-design.md §5.1、§5.10、§5.11）。
 * 标记的接口、DTO 与解析器不得在默认装配中启用，仅用于 fixture 校验与后续冻结对齐。
 */
@RequiresOptIn(level = RequiresOptIn.Level.ERROR, message = "T26 契约尚未冻结，禁止默认启用")
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.TYPEALIAS,
    AnnotationTarget.CONSTRUCTOR,
)
annotation class T26Pending

/**
 * T26 候选契约：PGC / 私信 / 弹幕发送。端点与字段以 docs/research-2026-12-22/login-pgc.md 为线索，
 * 未冻结前不接入 [BiliApi] 与 [BiliNetwork]。
 */
@T26Pending
interface T26PendingApi {
    suspend fun pgcSeason(seasonId: Long? = null, epId: Long? = null): AppResult<PgcSeason>

    suspend fun pgcSection(seasonId: Long): AppResult<T26PgcSections>

    suspend fun pgcPlayUrl(epId: Long, qn: Int = 127): AppResult<T26PgcPlayUrl>

    suspend fun imSessions(): AppResult<List<T26ImSession>>

    suspend fun imMessages(sessionId: String, cursor: String? = null): AppResult<T26ImMessagesPage>

    suspend fun imSend(sessionId: String, text: String): AppResult<T26ImSendAck>

    suspend fun imUnread(): AppResult<T26ImUnread>

    suspend fun danmakuSend(
        cid: Long,
        message: String,
        progressMs: Long,
        mode: Int = 1,
    ): AppResult<T26DanmakuSendAck>
}

@T26Pending
data class T26PgcSections(
    val mainEpisodes: List<PgcEpisode> = emptyList(),
    val sections: List<PgcSection> = emptyList(),
)

@T26Pending
data class T26PgcPlayUrl(
    val quality: Int = 0,
    val acceptQuality: List<Int> = emptyList(),
    val supportFormats: List<SupportFormat> = emptyList(),
    val isPreview: Boolean = false,
    val isDrm: Boolean = false,
    val dash: DashInfo? = null,
    val durl: List<DurlInfo> = emptyList(),
)

@T26Pending
data class T26ImSession(
    val sessionId: String = "",
    val peerMid: Long = 0L,
    val peerName: String = "",
    val avatarUrl: String = "",
    val lastMessagePreview: String = "",
    val lastTimeSec: Long = 0L,
    val unreadCount: Int = 0,
)

@T26Pending
data class T26ImMessage(
    val msgId: String = "",
    val sessionId: String = "",
    val senderUid: Long = 0L,
    val timestampSec: Long = 0L,
    val kind: MessageKind = MessageKind.Unknown,
    val content: String = "",
    val rawType: String? = null,
)

@T26Pending
data class T26ImMessagesPage(
    val messages: List<T26ImMessage> = emptyList(),
    val nextCursor: String? = null,
    val end: Boolean = true,
)

@T26Pending
data class T26ImSendAck(
    val msgId: String? = null,
    val serverTimeSec: Long? = null,
)

@T26Pending
data class T26ImUnread(
    val unread: Int = 0,
)

@T26Pending
data class T26DanmakuSendAck(
    val dmid: Long? = null,
    val visible: Boolean? = null,
)

/**
 * 冻结前的明确失败实现：任何调用都返回 `AppError.Api(kind=Unknown)`，不伪造成功。
 */
@T26Pending
class UnfrozenT26PendingApi : T26PendingApi {
    private fun <T> notFrozen(): AppResult<T> = AppResult.Failure(
        AppError.Api(
            code = -1,
            message = "T26 契约未冻结，端点未启用",
            kind = ApiErrorKind.Unknown,
        ),
    )

    override suspend fun pgcSeason(seasonId: Long?, epId: Long?): AppResult<PgcSeason> = notFrozen()

    override suspend fun pgcSection(seasonId: Long): AppResult<T26PgcSections> = notFrozen()

    override suspend fun pgcPlayUrl(epId: Long, qn: Int): AppResult<T26PgcPlayUrl> = notFrozen()

    override suspend fun imSessions(): AppResult<List<T26ImSession>> = notFrozen()

    override suspend fun imMessages(sessionId: String, cursor: String?): AppResult<T26ImMessagesPage> = notFrozen()

    override suspend fun imSend(sessionId: String, text: String): AppResult<T26ImSendAck> = notFrozen()

    override suspend fun imUnread(): AppResult<T26ImUnread> = notFrozen()

    override suspend fun danmakuSend(
        cid: Long,
        message: String,
        progressMs: Long,
        mode: Int,
    ): AppResult<T26DanmakuSendAck> = notFrozen()
}

/**
 * T26 候选响应解析器，仅用于 fixture 校验。
 */
@T26Pending
object T26CandidateParser {
    fun parsePgcSeason(json: String): AppResult<PgcSeason> = parseResult(json, "t26.pgc.season") { payload ->
        val obj = payload as? JsonObject ?: error("PGC season 缺少 result 对象")
        PgcSeason(
            seasonId = obj.long("season_id"),
            title = obj.string("title"),
            cover = normalizeUrl(obj.stringOrNull("cover")),
            rating = obj.obj("rating")?.doubleOrNull("score") ?: obj.doubleOrNull("rating"),
            summary = obj.stringOrNull("summary") ?: obj.stringOrNull("evaluate") ?: "",
            total = obj.int("total"),
            isFinish = obj.obj("publish")?.intOrNull("is_finish") == 1 || obj.boolOrNull("is_finish") == true,
            episodes = obj.objects("episodes").map(::parsePgcEpisode),
            rights = parsePgcRights(obj.obj("rights")),
            sections = emptyList(),
        )
    }

    fun parsePgcSections(json: String): AppResult<T26PgcSections> = parseResult(json, "t26.pgc.section") { payload ->
        val obj = payload as? JsonObject ?: error("PGC section 缺少 result 对象")
        T26PgcSections(
            mainEpisodes = obj.obj("main_section")?.objects("episodes").orEmpty().map(::parsePgcEpisode),
            sections = obj.objects("section").map { section ->
                PgcSection(
                    type = section.int("type"),
                    title = section.string("title"),
                    episodes = section.objects("episodes").map(::parsePgcEpisode),
                )
            },
        )
    }

    fun parsePgcPlayUrl(json: String): AppResult<T26PgcPlayUrl> = parseResult(json, "t26.pgc.playurl") { payload ->
        val obj = payload as? JsonObject ?: error("PGC playurl 缺少 result 对象")
        val videoInfo = obj.obj("video_info") ?: error("PGC playurl 缺少 video_info")
        val play = parsePlayUrlData(videoInfo)
        T26PgcPlayUrl(
            quality = play.quality,
            acceptQuality = play.acceptQuality,
            supportFormats = play.supportFormats,
            isPreview = videoInfo.bool("is_preview"),
            isDrm = videoInfo.bool("is_drm"),
            dash = play.dash,
            durl = play.durl,
        )
    }

    fun parseImSessions(json: String): AppResult<List<T26ImSession>> = parseResult(json, "t26.im.sessions") { payload ->
        val items: List<JsonObject> = when (payload) {
            is JsonArray -> payload.mapNotNull { it as? JsonObject }
            is JsonObject -> payload.objects("session_list").ifEmpty { payload.objects("sessions") }
            else -> emptyList()
        }
        items.map { item ->
            val account = item.obj("account_info")
            val lastMsg = item.obj("last_msg")
            T26ImSession(
                sessionId = item.stringOrNull("session_id") ?: item.stringOrNull("talker_id") ?: "",
                peerMid = item.longOrNull("talker_id") ?: 0L,
                peerName = account?.stringOrNull("name") ?: item.string("name"),
                avatarUrl = normalizeUrl(account?.stringOrNull("face") ?: item.stringOrNull("avatar")),
                lastMessagePreview = extractImPreview(lastMsg),
                lastTimeSec = lastMsg?.longOrNull("timestamp") ?: item.long("timestamp"),
                unreadCount = item.intOrNull("unread_count") ?: item.obj("unread_style")?.int("count") ?: 0,
            )
        }
    }

    fun parseImMessages(json: String): AppResult<T26ImMessagesPage> = parseResult(json, "t26.im.messages") { payload ->
        val obj = payload as? JsonObject ?: error("私信消息缺少 data 对象")
        val messages = obj.objects("messages").map { item ->
            val msgType = item.longOrNull("msg_type") ?: 0L
            val rawContent = item.stringOrNull("content") ?: ""
            val kind = when (msgType) {
                1L -> MessageKind.Text
                6L, 7L, 10L -> MessageKind.Card
                else -> MessageKind.Unknown
            }
            T26ImMessage(
                msgId = item.stringOrNull("msg_key") ?: item.stringOrNull("msg_id") ?: "",
                sessionId = item.stringOrNull("session_id") ?: "",
                senderUid = item.long("sender_uid"),
                timestampSec = item.long("timestamp"),
                kind = kind,
                content = when (kind) {
                    MessageKind.Text -> rawContent
                    MessageKind.Card -> "[卡片消息]"
                    MessageKind.Unknown -> "[暂不支持的消息]"
                },
                rawType = msgType.toString(),
            )
        }
        val nextCursor = obj.stringOrNull("next_cursor") ?: obj.stringOrNull("cursor")
        val end = obj.boolOrNull("has_more")?.not() ?: (nextCursor == null)
        T26ImMessagesPage(messages = messages, nextCursor = nextCursor, end = end)
    }

    fun parseImSend(json: String): AppResult<T26ImSendAck> = parseResult(json, "t26.im.send") { payload ->
        val obj = payload as? JsonObject
        T26ImSendAck(
            msgId = obj?.stringOrNull("msg_key") ?: obj?.stringOrNull("msg_id"),
            serverTimeSec = obj?.longOrNull("ts") ?: obj?.longOrNull("timestamp"),
        )
    }

    fun parseImUnread(json: String): AppResult<T26ImUnread> = parseResult(json, "t26.im.unread") { payload ->
        val obj = payload as? JsonObject
        T26ImUnread(unread = obj?.int("unread") ?: 0)
    }

    fun parseDanmakuSend(json: String): AppResult<T26DanmakuSendAck> = parseResult(json, "t26.danmaku.send") { payload ->
        val obj = payload as? JsonObject
        T26DanmakuSendAck(
            dmid = obj?.longOrNull("dmid"),
            visible = obj?.boolOrNull("visible"),
        )
    }

    private fun parsePgcEpisode(item: JsonObject): PgcEpisode = PgcEpisode(
        epId = item.longOrNull("ep_id") ?: item.long("id"),
        cid = item.long("cid"),
        aid = item.long("aid"),
        bvid = item.stringOrNull("bvid")?.takeIf { it.isNotBlank() },
        title = item.string("title"),
        longTitle = item.string("long_title"),
        pubTime = item.long("pub_time"),
        status = item.int("status"),
        badge = item.stringOrNull("badge")?.takeIf { it.isNotBlank() },
        badgeType = item.intOrNull("badge_type"),
        badgeInfo = item.stringOrNull("badge_info")?.takeIf { it.isNotBlank() },
    )

    private fun parsePgcRights(item: JsonObject?): PgcRights = PgcRights(
        allowDemand = item?.bool("allow_demand") ?: false,
        allowDm = item?.bool("allow_dm") ?: false,
        allowDownload = item?.bool("allow_download") ?: false,
        areaLimit = item?.int("area_limit") ?: 0,
        isPreview = item?.bool("is_preview") ?: false,
    )

    private fun extractImPreview(lastMsg: JsonObject?): String {
        if (lastMsg == null) return ""
        val content = lastMsg.stringOrNull("content")
        if (content != null && content.trimStart().startsWith("{")) {
            val parsed = runCatching { BiliJson.parseToJsonElement(content) as? JsonObject }.getOrNull()
            parsed?.stringOrNull("text")?.let { return it }
        }
        return content ?: lastMsg.stringOrNull("summary") ?: ""
    }

    private fun <T> parseResult(json: String, path: String, transform: (JsonElement?) -> T): AppResult<T> {
        val envelope = when (val parsed = BiliEnvelopeParser.parse(json, path)) {
            is AppResult.Failure -> return parsed
            is AppResult.Success -> parsed.value
        }
        if (envelope.code != 0) {
            return AppResult.Failure(
                BiliErrorMapper.map(envelope.code, envelope.message)
                    ?: AppError.Api(envelope.code, envelope.message, ApiErrorKind.Unknown),
            )
        }
        return try {
            AppResult.Success(transform(envelope.payload))
        } catch (throwable: Throwable) {
            AppResult.Failure(AppError.Parse(path, throwable.message ?: throwable::class.simpleName.orEmpty()))
        }
    }
}
