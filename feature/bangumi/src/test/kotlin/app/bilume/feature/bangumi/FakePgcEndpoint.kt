package app.bilume.feature.bangumi

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.data.pgc.PgcEndpoint
import app.bilume.core.data.pgc.PgcPlayStream
import app.bilume.core.data.pgc.PgcRepository
import app.bilume.core.data.pgc.PgcSections
import app.bilume.core.model.PgcSeason
import kotlinx.coroutines.CoroutineDispatcher

internal val testPgcGateError: AppError = AppError.Api(
    code = -1,
    message = "T26 契约未冻结，端点未启用",
    kind = ApiErrorKind.Unknown,
)

internal class FakePgcEndpoint : PgcEndpoint {
    var seasonHandler: suspend (Long?, Long?) -> AppResult<PgcSeason> = { _, _ ->
        AppResult.Failure(testPgcGateError)
    }
    var sectionsHandler: suspend (Long) -> AppResult<PgcSections> = { _ ->
        AppResult.Failure(testPgcGateError)
    }
    var playUrlHandler: suspend (Long, Int) -> AppResult<PgcPlayStream> = { _, _ ->
        AppResult.Failure(testPgcGateError)
    }
    var seasonCalls: Int = 0
    var lastSeasonId: Long? = null
    var lastEpId: Long? = null

    override suspend fun season(seasonId: Long?, epId: Long?): AppResult<PgcSeason> {
        seasonCalls++
        lastSeasonId = seasonId
        lastEpId = epId
        return seasonHandler(seasonId, epId)
    }

    override suspend fun sections(seasonId: Long): AppResult<PgcSections> {
        return sectionsHandler(seasonId)
    }

    override suspend fun playUrl(epId: Long, qn: Int): AppResult<PgcPlayStream> {
        return playUrlHandler(epId, qn)
    }
}

internal class TestPgcDispatcherProvider(
    private val dispatcher: CoroutineDispatcher,
) : DispatcherProvider {
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
}

internal fun testPgcRepository(
    endpoint: PgcEndpoint,
    dispatcher: CoroutineDispatcher,
): PgcRepository = PgcRepository(
    endpoint = endpoint,
    dispatcherProvider = TestPgcDispatcherProvider(dispatcher),
)
