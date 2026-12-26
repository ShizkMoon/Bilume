package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.model.Comment
import app.bilume.core.model.CommentKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * B 站写操作端点。所有 POST 都从 CookieJar 读取 `bili_jct` 作为 csrf，
 * 不通过构造函数或调用方传入。
 */
interface BiliWriteApi {
    suspend fun like(aid: Long, liked: Boolean): AppResult<Unit>

    suspend fun coin(aid: Long, count: Int, selectLike: Boolean = false): AppResult<Unit>

    suspend fun favorite(aid: Long, favorite: Boolean, folderId: Long? = null): AppResult<Unit>

    suspend fun modifyRelation(mid: Long, follow: Boolean): AppResult<Unit>

    suspend fun share(aid: Long): AppResult<Unit>

    suspend fun addComment(
        oid: Long,
        rootId: Long = 0L,
        parentId: Long = 0L,
        message: String,
    ): AppResult<Comment>

    /** 发表评论并指定评论区 `type`（视频 1、动态由 `basic.comment_type` 提供）。 */
    suspend fun addComment(
        oid: Long,
        rootId: Long,
        parentId: Long,
        message: String,
        type: Int,
    ): AppResult<Comment> = addComment(oid, rootId, parentId, message)

    suspend fun likeComment(oid: Long, rpid: Long, liked: Boolean): AppResult<Unit>

    suspend fun likeComment(oid: Long, rpid: Long, liked: Boolean, type: Int): AppResult<Unit> =
        likeComment(oid, rpid, liked)

    suspend fun dislikeComment(oid: Long, rpid: Long, disliked: Boolean): AppResult<Unit>

    suspend fun dislikeComment(oid: Long, rpid: Long, disliked: Boolean, type: Int): AppResult<Unit> =
        dislikeComment(oid, rpid, disliked)

    /** 动态点赞/取消点赞（`dyn/thumb`，JSON 请求体，up=1 赞/2 取消）。 */
    suspend fun likeDynamic(dynamicId: String, liked: Boolean): AppResult<Unit> =
        AppResult.Failure(AppError.Api(-1, "动态点赞端点未启用", ApiErrorKind.Unknown))
}

/**
 * Ktor/OkHttp 实现。HTTP 412/429 由 [ApiClient] 直接映射为风控/限流错误，
 * 业务响应 code 非 0 时经 [BiliErrorMapper] 分类，并在 -101/-111 时触发 [onAuthRequired]。
 */
class KtorBiliWriteApi(
    private val apiClient: ApiClient,
    private val cookieJar: BiliCookieJar,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val baseUrl: String = ProtocolConfig.API_BASE,
    private val onAuthRequired: (AppError, Long) -> Unit = { _, _ -> },
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
) : BiliWriteApi {
    private val folderCacheLock = Mutex()
    private var defaultFolderCache: CachedDefaultFolder? = null

    private data class CachedDefaultFolder(
        val mid: String,
        val folderId: Long,
        val expiresAtSec: Long,
    )

    override suspend fun like(aid: Long, liked: Boolean): AppResult<Unit> = postUnit(
        path = ProtocolConfig.Paths.ARCHIVE_LIKE,
        form = listOf(
            "aid" to aid.toString(),
            "like" to if (liked) "1" else "2",
        ),
    )

    override suspend fun coin(aid: Long, count: Int, selectLike: Boolean): AppResult<Unit> = postUnit(
        path = ProtocolConfig.Paths.COIN_ADD,
        form = listOf(
            "aid" to aid.toString(),
            "multiply" to count.toString(),
            "select_like" to if (selectLike) "1" else "0",
        ),
    )

    override suspend fun favorite(aid: Long, favorite: Boolean, folderId: Long?): AppResult<Unit> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        if (folderId == null && csrfToken() == null) {
            return failureFromAuth(csrfMissingMessage(), requestEpoch)
        }
        val targetFolder = folderId ?: when (val resolved = resolveDefaultFolderId()) {
            is AppResult.Failure -> return resolved
            is AppResult.Success -> resolved.value
                ?: return AppResult.Failure(
                    AppError.Api(-1, "未找到可用的默认收藏夹", ApiErrorKind.Unknown),
                )
        }
        val form = listOf(
            "rid" to aid.toString(),
            "type" to "2",
            if (favorite) "add_media_ids" to targetFolder.toString()
            else "del_media_ids" to targetFolder.toString(),
        )
        return postUnit(ProtocolConfig.Paths.FAV_RESOURCE_DEAL, form)
    }

    override suspend fun modifyRelation(mid: Long, follow: Boolean): AppResult<Unit> = postUnit(
        path = ProtocolConfig.Paths.RELATION_MODIFY,
        form = listOf(
            "fid" to mid.toString(),
            "act" to if (follow) "1" else "2",
            "re_src" to "11",
        ),
    )

    override suspend fun share(aid: Long): AppResult<Unit> = postUnit(
        path = ProtocolConfig.Paths.SHARE_ADD,
        form = listOf("aid" to aid.toString()),
    )

    override suspend fun addComment(
        oid: Long,
        rootId: Long,
        parentId: Long,
        message: String,
    ): AppResult<Comment> = addComment(oid, rootId, parentId, message, type = 1)

    override suspend fun addComment(
        oid: Long,
        rootId: Long,
        parentId: Long,
        message: String,
        type: Int,
    ): AppResult<Comment> {
        val form = mutableListOf(
            "type" to type.toString(),
            "oid" to oid.toString(),
            "message" to message,
        )
        if (rootId > 0L) form += "root" to rootId.toString()
        if (parentId > 0L) form += "parent" to parentId.toString()
        return postPayload(
            path = ProtocolConfig.Paths.REPLY_ADD,
            form = form,
        ) { data -> parseAddedComment(data, oid, rootId, parentId, message) }
    }

    override suspend fun likeComment(oid: Long, rpid: Long, liked: Boolean): AppResult<Unit> =
        likeComment(oid, rpid, liked, type = 1)

    override suspend fun likeComment(
        oid: Long,
        rpid: Long,
        liked: Boolean,
        type: Int,
    ): AppResult<Unit> = commentReaction(
        path = ProtocolConfig.Paths.REPLY_ACTION,
        oid = oid,
        rpid = rpid,
        type = type,
        action = if (liked) 1 else 0,
    )

    override suspend fun dislikeComment(oid: Long, rpid: Long, disliked: Boolean): AppResult<Unit> =
        dislikeComment(oid, rpid, disliked, type = 1)

    override suspend fun dislikeComment(
        oid: Long,
        rpid: Long,
        disliked: Boolean,
        type: Int,
    ): AppResult<Unit> = commentReaction(
        path = ProtocolConfig.Paths.REPLY_HATE,
        oid = oid,
        rpid = rpid,
        type = type,
        action = if (disliked) 1 else 0,
    )

    override suspend fun likeDynamic(dynamicId: String, liked: Boolean): AppResult<Unit> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val csrf = csrfToken() ?: return failureFromAuth(csrfMissingMessage(), requestEpoch)
        val path = ProtocolConfig.Paths.DYNAMIC_LIKE
        val body = buildJsonObject {
            put("dyn_id_str", JsonPrimitive(dynamicId))
            put("up", JsonPrimitive(if (liked) 1 else 2))
            put("spmid", JsonPrimitive("333.1365.0.0"))
        }.toString()
        val transport = withContext(cookieJar.authGuard.epochContext(requestEpoch)) {
            apiClient.postJson(
                url = baseUrl + path,
                body = body,
                query = listOf("csrf" to csrf),
                headers = mapOf(
                    "Origin" to "https://t.bilibili.com",
                    "Referer" to "https://t.bilibili.com/",
                ),
            )
        }
        val response = when (transport) {
            is AppResult.Failure -> return transport
            is AppResult.Success -> transport.value
        }
        val parsed = parseEnvelope(response, path)
        val envelope = when (parsed) {
            is AppResult.Failure -> return parsed
            is AppResult.Success -> parsed.value
        }
        if (envelope.code != 0) return failure(envelope, requestEpoch)
        return AppResult.Success(Unit)
    }

    private suspend fun commentReaction(
        path: String,
        oid: Long,
        rpid: Long,
        type: Int,
        action: Int,
    ): AppResult<Unit> = postUnit(
        path = path,
        form = listOf(
            "type" to type.toString(),
            "oid" to oid.toString(),
            "rpid" to rpid.toString(),
            "action" to action.toString(),
        ),
    )

    private fun csrfToken(): String? = cookieJar.cookieValue("bili_jct")?.takeIf { it.isNotBlank() }

    private fun csrfMissingMessage(): String = "未登录：缺少 bili_jct"

    private suspend fun postUnit(path: String, form: List<Pair<String, String>>): AppResult<Unit> =
        postPayload(path = path, form = form) { }

    private suspend fun <T> postPayload(
        path: String,
        form: List<Pair<String, String>>,
        transform: (JsonObject?) -> T,
    ): AppResult<T> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val csrf = csrfToken() ?: return failureFromAuth(csrfMissingMessage(), requestEpoch)
        val transport = withContext(cookieJar.authGuard.epochContext(requestEpoch)) {
            apiClient.postForm(
                url = baseUrl + path,
                form = form + ("csrf" to csrf),
            )
        }
        val response = when (transport) {
            is AppResult.Failure -> return transport
            is AppResult.Success -> transport.value
        }
        val parsed = parseEnvelope(response, path)
        val envelope = when (parsed) {
            is AppResult.Failure -> return parsed
            is AppResult.Success -> parsed.value
        }
        if (envelope.code != 0) return failure(envelope, requestEpoch)
        return parsePayload(path, envelope.payloadObject, transform)
    }

    private suspend fun resolveDefaultFolderId(): AppResult<Long?> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val mid = cookieJar.cookieValue("DedeUserID")?.takeIf { it.isNotBlank() }
            ?: return failureFromAuth("未登录：缺少 DedeUserID", requestEpoch)
        val now = clockSeconds()
        defaultFolderCache?.takeIf { it.mid == mid && now < it.expiresAtSec }?.let { cached ->
            return AppResult.Success(cached.folderId)
        }
        return folderCacheLock.withLock {
            val lockedNow = clockSeconds()
            defaultFolderCache?.takeIf { it.mid == mid && lockedNow < it.expiresAtSec }?.let { cached ->
                return@withLock AppResult.Success(cached.folderId)
            }
            when (val fetched = fetchDefaultFolderId(mid)) {
                is AppResult.Failure -> fetched
                is AppResult.Success -> {
                    val folderId = fetched.value
                    if (folderId != null) {
                        defaultFolderCache = CachedDefaultFolder(
                            mid = mid,
                            folderId = folderId,
                            expiresAtSec = clockSeconds() + DEFAULT_FOLDER_CACHE_TTL_SECONDS,
                        )
                    }
                    AppResult.Success(folderId)
                }
            }
        }
    }

    private suspend fun fetchDefaultFolderId(mid: String): AppResult<Long?> {
        val requestEpoch = cookieJar.authGuard.sendingEpoch()
        val transport = withContext(cookieJar.authGuard.epochContext(requestEpoch)) {
            apiClient.get(
                url = baseUrl + ProtocolConfig.Paths.FAV_FOLDERS,
                params = listOf("up_mid" to mid),
            )
        }
        val response = when (transport) {
            is AppResult.Failure -> return transport
            is AppResult.Success -> transport.value
        }
        val parsed = parseEnvelope(response, ProtocolConfig.Paths.FAV_FOLDERS)
        val envelope = when (parsed) {
            is AppResult.Failure -> return parsed
            is AppResult.Success -> parsed.value
        }
        if (envelope.code != 0) return failure(envelope, requestEpoch)
        val folders = envelope.payloadObject?.objects("list").orEmpty()
        val preferred = folders.firstOrNull { folder ->
            val attr = folder.longOrNull("attr") ?: folder.longOrNull("attribute") ?: 0L
            attr and 1L == 1L
        } ?: folders.firstOrNull()
        val mediaId = preferred?.stringOrNull("media_id")
            ?: preferred?.longOrNull("id")?.toString()
            ?: preferred?.longOrNull("fid")?.toString()
        return AppResult.Success(mediaId?.toLongOrNull())
    }

    private companion object {
        const val DEFAULT_FOLDER_CACHE_TTL_SECONDS = 300L
    }

    private suspend fun parseEnvelope(response: RawResponse, path: String): AppResult<BiliEnvelope> =
        withContext(dispatcherProvider.default) {
            BiliEnvelopeParser.parse(response.bodyText(), path)
        }

    private suspend fun <T> parsePayload(
        path: String,
        payload: JsonObject?,
        transform: (JsonObject?) -> T,
    ): AppResult<T> = withContext(dispatcherProvider.default) {
        try {
            AppResult.Success(transform(payload))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            AppResult.Failure(AppError.Parse(path, throwable.message ?: throwable::class.simpleName.orEmpty()))
        }
    }

    private fun failure(envelope: BiliEnvelope, requestEpoch: Long): AppResult.Failure {
        val error = BiliErrorMapper.map(envelope.code, envelope.message)
            ?: AppError.Api(envelope.code, envelope.message, ApiErrorKind.Unknown)
        notifyAuthRequired(error, requestEpoch)
        return AppResult.Failure(error)
    }

    private fun failureFromAuth(message: String, requestEpoch: Long): AppResult.Failure {
        val error = AppError.Api(ProtocolConfig.CODE_NOT_LOGGED_IN, message, ApiErrorKind.Unauthorized)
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
        else -> false
    }

    private fun parseAddedComment(
        data: JsonObject?,
        oid: Long,
        rootId: Long,
        parentId: Long,
        message: String,
    ): Comment {
        val reply = data?.obj("reply")?.takeIf { (it.longOrNull("rpid") ?: 0L) > 0L }
        if (reply != null) {
            val parsed = parseComment(reply, oid)
            return parsed.copy(
                oid = parsed.oid.takeIf { it > 0L } ?: oid,
                rootId = parsed.rootId.takeIf { it > 0L } ?: rootId,
                parentId = parsed.parentId.takeIf { it > 0L } ?: parentId,
                content = parsed.content.ifBlank { message },
            )
        }
        val rpid = data?.longOrNull("rpid")
            ?: data?.stringOrNull("rpid_str")?.toLongOrNull()
            ?: data?.obj("reply")?.longOrNull("rpid")
            ?: 0L
        return Comment(
            rpid = rpid,
            oid = oid,
            rootId = data?.longOrNull("root")?.takeIf { it > 0L } ?: rootId,
            parentId = data?.longOrNull("parent")?.takeIf { it > 0L } ?: parentId,
            content = message,
            createdAtSec = clockSeconds(),
            kind = CommentKind.Text,
        )
    }
}
