package app.bilume.feature.profile

import app.bilume.core.auth.AuthRepository
import app.bilume.core.auth.AuthResult
import app.bilume.core.auth.AuthSession
import app.bilume.core.auth.AuthState
import app.bilume.core.auth.QrLoginMode
import app.bilume.core.auth.QrLoginState
import app.bilume.core.auth.QrLoginTicket
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.UserSummary
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.network.CaptchaInfo
import app.bilume.core.network.GeetestResult
import app.bilume.core.network.RiskCaptcha
import app.bilume.core.network.RiskSmsSendResult
import app.bilume.core.network.RiskTelVerify
import app.bilume.core.network.SmsCountries
import app.bilume.core.network.SmsSendResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

class FakeProfileAuthRepository(
    initialState: AuthState = AuthState.Guest,
    val events: MutableList<String> = mutableListOf(),
) : AuthRepository {
    val state = MutableStateFlow(initialState)
    override val authState: StateFlow<AuthState> = state

    var restoreAction: suspend () -> Unit = {}
    var restoreError: Throwable? = null
    var logoutError: Throwable? = null
    var handleAuthErrorResult: Boolean = false
    val handledAuthErrors = mutableListOf<AppError>()
    var restoreCalls: Int = 0
        private set

    fun emit(state: AuthState) {
        this.state.value = state
    }

    override suspend fun restore() {
        restoreCalls += 1
        events += "restore"
        restoreError?.let { throw it }
        restoreAction()
    }

    override suspend fun logout() {
        events += "logout"
        logoutError?.let { throw it }
        state.value = AuthState.Guest
    }

    override suspend fun handleAuthError(error: AppError, expectedEpoch: Long): Boolean {
        events += "handleAuthError"
        handledAuthErrors += error
        if (handleAuthErrorResult) {
            state.value = AuthState.Guest
        }
        return handleAuthErrorResult
    }

    override suspend fun requestQrLogin(mode: QrLoginMode): AppResult<QrLoginTicket> =
        throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun pollQrLogin(key: String, mode: QrLoginMode): QrLoginState =
        throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun awaitQrLogin(
        ticket: QrLoginTicket,
        pollIntervalMs: Long,
        timeoutMs: Long,
        onState: suspend (QrLoginState) -> Unit,
    ): QrLoginState = throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun getCaptcha(): AppResult<CaptchaInfo> =
        throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun loginByPassword(
        username: String,
        password: String,
        geetest: GeetestResult?,
        keep: Boolean,
        goUrl: String?,
    ): AuthResult<AuthSession> = throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun getSmsCountries(): AppResult<SmsCountries> =
        throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun sendSmsCode(
        cid: String,
        tel: String,
        geetest: GeetestResult?,
        source: String,
    ): AuthResult<SmsSendResult> = throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun loginBySms(
        cid: String,
        tel: String,
        code: String,
        captchaKey: String,
        source: String,
        keep: Boolean,
        goUrl: String?,
    ): AuthResult<AuthSession> = throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun refreshCookieIfNeeded(): AppResult<Unit> =
        throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun refreshToken(): AppResult<Unit> =
        throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun riskCaptcha(): AppResult<RiskCaptcha> =
        throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun riskSmsSend(
        tmpCode: String,
        recaptchaToken: String,
        geeChallenge: String,
        geeValidate: String,
        geeSeccode: String,
    ): AppResult<RiskSmsSendResult> =
        throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun riskTelVerify(
        tmpCode: String,
        captchaKey: String,
        code: String,
        requestId: String,
    ): AppResult<RiskTelVerify> =
        throw UnsupportedOperationException("Not used in profile tests")

    override suspend fun exchangeRiskCookie(code: String): AuthResult<AuthSession> =
        throw UnsupportedOperationException("Not used in profile tests")

    override fun toString(): String = "FakeProfileAuthRepository(state=${authState.value})"
}

class FakeProfileUserRepository : ProfileUserRepository {
    var profileResult: AppResult<UserSummary> = AppResult.Success(UserSummary())
    var profileError: Throwable? = null
    var profileGate: CompletableDeferred<Unit>? = null
    val profileCalls = mutableListOf<Long>()

    override suspend fun profile(mid: Long): AppResult<UserSummary> {
        profileCalls += mid
        profileGate?.await()
        profileError?.let { throw it }
        return profileResult
    }
}

class FakeProfileLibraryRepository(
    val events: MutableList<String> = mutableListOf(),
) : ProfileLibraryRepository {
    val historyFlow = MutableStateFlow<List<HistoryItem>>(emptyList())
    val foldersFlow = MutableStateFlow<List<FavoriteFolder>>(emptyList())
    val favoriteItemsFlows = mutableMapOf<String, MutableStateFlow<List<FavoriteItem>>>()
    val watchLaterFlow = MutableStateFlow<List<WatchLaterItem>>(emptyList())

    var historyFlowError: Throwable? = null
    var favoriteItemsFlowError: Throwable? = null

    var historySyncGate: CompletableDeferred<Unit>? = null
    var syncHistoryResult: AppResult<List<HistoryItem>>? = null
    var syncFoldersResult: AppResult<List<FavoriteFolder>>? = null
    var syncFavoriteItemsResult: AppResult<List<FavoriteItem>>? = null
    var syncWatchLaterResult: AppResult<List<WatchLaterItem>>? = null

    var deleteHistoryResult: AppResult<Unit> = AppResult.Success(Unit)
    var clearHistoryResult: AppResult<Unit> = AppResult.Success(Unit)
    var unfavoriteResult: AppResult<Unit> = AppResult.Success(Unit)
    var removeWatchLaterResult: AppResult<Unit> = AppResult.Success(Unit)
    var addWatchLaterResult: AppResult<Unit> = AppResult.Success(Unit)
    var clearUserCachesResult: AppResult<Unit> = AppResult.Success(Unit)
    var clearUserCachesGate: CompletableDeferred<Unit>? = null

    val calls = mutableListOf<String>()

    fun itemsFlow(mediaId: String): MutableStateFlow<List<FavoriteItem>> =
        favoriteItemsFlows.getOrPut(mediaId) { MutableStateFlow(emptyList()) }

    private fun record(call: String) {
        calls += call
        events += call
    }

    override fun observeHistory(limit: Int): Flow<List<HistoryItem>> {
        val error = historyFlowError
        return if (error != null) {
            flow { throw error }
        } else {
            historyFlow.map { items -> items.take(limit) }
        }
    }

    override suspend fun historyPage(limit: Int, offset: Int): List<HistoryItem> =
        historyFlow.value.drop(offset).take(limit)

    override suspend fun syncHistory(): AppResult<List<HistoryItem>> {
        record("syncHistory")
        historySyncGate?.await()
        val result = syncHistoryResult ?: AppResult.Success(historyFlow.value)
        if (result is AppResult.Success) {
            historyFlow.value = result.value
        }
        return result
    }

    override suspend fun deleteHistory(bvid: String): AppResult<Unit> {
        record("deleteHistory:$bvid")
        val result = deleteHistoryResult
        if (result is AppResult.Success) {
            historyFlow.value = historyFlow.value.filterNot { it.bvid == bvid }
        }
        return result
    }

    override suspend fun clearHistory(): AppResult<Unit> {
        record("clearHistory")
        val result = clearHistoryResult
        if (result is AppResult.Success) {
            historyFlow.value = emptyList()
        }
        return result
    }

    override fun observeFavoriteFolders(limit: Int): Flow<List<FavoriteFolder>> =
        foldersFlow.map { folders -> folders.take(limit) }

    override suspend fun syncFavoriteFolders(mid: Long): AppResult<List<FavoriteFolder>> {
        record("syncFavoriteFolders:$mid")
        val result = syncFoldersResult ?: AppResult.Success(foldersFlow.value)
        if (result is AppResult.Success) {
            foldersFlow.value = result.value
        }
        return result
    }

    override fun observeFavoriteItems(
        mediaId: String,
        limit: Int,
        offset: Int,
    ): Flow<List<FavoriteItem>> {
        val base = itemsFlow(mediaId)
        val error = favoriteItemsFlowError
        return if (error != null) {
            flow { throw error }
        } else {
            base.map { items -> items.drop(offset).take(limit) }
        }
    }

    override suspend fun favoriteItemsPage(
        mediaId: String,
        limit: Int,
        offset: Int,
    ): List<FavoriteItem> = itemsFlow(mediaId).value.drop(offset).take(limit)

    override suspend fun syncFavoriteItems(mediaId: String): AppResult<List<FavoriteItem>> {
        record("syncFavoriteItems:$mediaId")
        val result = syncFavoriteItemsResult
            ?: AppResult.Success(itemsFlow(mediaId.toString()).value)
        if (result is AppResult.Success) {
            itemsFlow(mediaId.toString()).value = result.value
        }
        return result
    }

    override suspend fun unfavorite(item: FavoriteItem): AppResult<Unit> {
        record("unfavorite:${item.mediaId}:${item.bvid}")
        val result = unfavoriteResult
        if (result is AppResult.Success) {
            val flow = itemsFlow(item.mediaId)
            flow.value = flow.value.filterNot { it.bvid == item.bvid }
        }
        return result
    }

    override fun observeWatchLater(limit: Int): Flow<List<WatchLaterItem>> =
        watchLaterFlow.map { items -> items.take(limit) }

    override suspend fun syncWatchLater(): AppResult<List<WatchLaterItem>> {
        record("syncWatchLater")
        val result = syncWatchLaterResult ?: AppResult.Success(watchLaterFlow.value)
        if (result is AppResult.Success) {
            watchLaterFlow.value = result.value
        }
        return result
    }

    override suspend fun removeWatchLater(bvid: String): AppResult<Unit> {
        record("removeWatchLater:$bvid")
        val result = removeWatchLaterResult
        if (result is AppResult.Success) {
            watchLaterFlow.value = watchLaterFlow.value.filterNot { it.bvid == bvid }
        }
        return result
    }

    override suspend fun addWatchLater(item: WatchLaterItem): AppResult<Unit> {
        record("addWatchLater:${item.bvid}")
        val result = addWatchLaterResult
        if (result is AppResult.Success) {
            val current = watchLaterFlow.value
            if (current.none { it.bvid == item.bvid }) {
                watchLaterFlow.value = listOf(item) + current
            }
        }
        return result
    }

    override suspend fun clearUserCaches(): AppResult<Unit> {
        record("clearUserCaches")
        clearUserCachesGate?.await()
        val result = clearUserCachesResult
        if (result is AppResult.Success) {
            historyFlow.value = emptyList()
            foldersFlow.value = emptyList()
            favoriteItemsFlows.values.forEach { it.value = emptyList() }
            watchLaterFlow.value = emptyList()
        }
        return result
    }
}
