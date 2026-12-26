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
    var profileResult: AppResult<ProfileSummary> = AppResult.Success(ProfileSummary(UserSummary()))
    var profileError: Throwable? = null
    var profileGate: CompletableDeferred<Unit>? = null
    val profileCalls = mutableListOf<Long>()

    override suspend fun profile(mid: Long): AppResult<ProfileSummary> {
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
    val watchLaterFlow = MutableStateFlow<List<WatchLaterItem>>(emptyList())

    var historyFlowError: Throwable? = null
    var foldersFlowError: Throwable? = null
    var watchLaterFlowError: Throwable? = null

    var historySyncGate: CompletableDeferred<Unit>? = null
    var foldersSyncGate: CompletableDeferred<Unit>? = null
    var watchLaterSyncGate: CompletableDeferred<Unit>? = null

    var syncHistoryResult: AppResult<List<HistoryItem>>? = null
    var syncFoldersResult: AppResult<List<FavoriteFolder>>? = null
    var syncWatchLaterResult: AppResult<List<WatchLaterItem>>? = null

    val calls = mutableListOf<String>()

    private fun record(call: String) {
        calls += call
        events += call
    }

    private fun <T> MutableStateFlow<List<T>>.observe(
        limit: Int,
        error: Throwable?,
    ): Flow<List<T>> = if (error != null) {
        flow { throw error }
    } else {
        map { items -> items.take(limit) }
    }

    override fun observeHistory(limit: Int): Flow<List<HistoryItem>> =
        historyFlow.observe(limit, historyFlowError)

    override suspend fun syncHistory(): AppResult<List<HistoryItem>> {
        record("syncHistory")
        historySyncGate?.await()
        val result = syncHistoryResult ?: AppResult.Success(historyFlow.value)
        if (result is AppResult.Success) {
            historyFlow.value = result.value
        }
        return result
    }

    override fun observeFavoriteFolders(limit: Int): Flow<List<FavoriteFolder>> =
        foldersFlow.observe(limit, foldersFlowError)

    override suspend fun syncFavoriteFolders(mid: Long): AppResult<List<FavoriteFolder>> {
        record("syncFavoriteFolders:$mid")
        foldersSyncGate?.await()
        val result = syncFoldersResult ?: AppResult.Success(foldersFlow.value)
        if (result is AppResult.Success) {
            foldersFlow.value = result.value
        }
        return result
    }

    override fun observeWatchLater(limit: Int): Flow<List<WatchLaterItem>> =
        watchLaterFlow.observe(limit, watchLaterFlowError)

    override suspend fun syncWatchLater(): AppResult<List<WatchLaterItem>> {
        record("syncWatchLater")
        watchLaterSyncGate?.await()
        val result = syncWatchLaterResult ?: AppResult.Success(watchLaterFlow.value)
        if (result is AppResult.Success) {
            watchLaterFlow.value = result.value
        }
        return result
    }
}

class FakeProfileOfflineRepository(
    val itemsFlow: MutableStateFlow<List<ProfileOfflineItem>> = MutableStateFlow(emptyList()),
    val loadingFlow: MutableStateFlow<Boolean> = MutableStateFlow(false),
) : ProfileOfflineRepository {
    var itemsOverride: Flow<List<ProfileOfflineItem>>? = null

    override val items: Flow<List<ProfileOfflineItem>>
        get() = itemsOverride ?: itemsFlow

    override val loading: Flow<Boolean> = loadingFlow

    /** Simulates download-state usage updates, including unfinished temporary files. */
    val usedBytesFlow = MutableStateFlow(0L)

    override val usedBytes: Flow<Long>
        get() = usedBytesError?.let { error -> flow { throw error } } ?: usedBytesFlow

    /** Simulated disk total observed by the next [refresh]. */
    var usedBytesValue: Long = 0L
    var usedBytesError: Throwable? = null

    var refreshCalls: Int = 0
        private set

    var refreshError: Throwable? = null
    var refreshItems: List<ProfileOfflineItem>? = null

    override suspend fun refresh() {
        refreshCalls += 1
        refreshError?.let { throw it }
        refreshItems?.let { itemsFlow.value = it }
        if (usedBytesError == null) usedBytesFlow.value = usedBytesValue
    }
}
