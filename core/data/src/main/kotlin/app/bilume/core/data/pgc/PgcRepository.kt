package app.bilume.core.data.pgc

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.common.runCatchingApp
import app.bilume.core.data.playback.PlaybackMediaBuild
import app.bilume.core.data.playback.PlaybackMediaFactory
import app.bilume.core.model.PgcEpisode
import app.bilume.core.model.PgcSeason
import app.bilume.core.model.PgcSection
import app.bilume.core.network.PlayUrl
import app.bilume.core.network.T26Pending
import app.bilume.core.network.T26PendingApi
import app.bilume.core.network.UnfrozenT26PendingApi
import app.bilume.core.player.PlayableMedia
import kotlinx.coroutines.withContext

data class PgcSections(
    val mainEpisodes: List<PgcEpisode> = emptyList(),
    val sections: List<PgcSection> = emptyList(),
)

data class PgcPlayStream(
    val media: PlayableMedia,
    val durationMs: Long,
    val quality: Int,
    val isPreview: Boolean,
    val isDrm: Boolean,
)

/**
 * PGC 端点端口（T26 契约未冻结）。默认实现委托 [UnfrozenT26PendingApi]，所有调用返回
 * `AppError.Api(-1, "T26 契约未冻结，端点未启用", Unknown)`；冻结后只需替换本端口实现。
 */
interface PgcEndpoint {
    suspend fun season(seasonId: Long?, epId: Long?): AppResult<PgcSeason>

    suspend fun sections(seasonId: Long): AppResult<PgcSections>

    suspend fun playUrl(epId: Long, qn: Int): AppResult<PgcPlayStream>
}

/**
 * T26 候选契约适配器：当前 [UnfrozenT26PendingApi] 不会发起任何网络请求，只返回类型化失败。
 * 冻结后替换 [pending] 的真实实现即可，不修改 [PgcRepository]。
 */
@OptIn(T26Pending::class)
class T26PendingPgcEndpoint(
    private val pending: T26PendingApi = UnfrozenT26PendingApi(),
) : PgcEndpoint {
    override suspend fun season(seasonId: Long?, epId: Long?): AppResult<PgcSeason> =
        pending.pgcSeason(seasonId, epId)

    override suspend fun sections(seasonId: Long): AppResult<PgcSections> =
        when (val result = pending.pgcSection(seasonId)) {
            is AppResult.Success -> AppResult.Success(
                PgcSections(
                    mainEpisodes = result.value.mainEpisodes,
                    sections = result.value.sections,
                ),
            )
            is AppResult.Failure -> AppResult.Failure(result.error)
        }

    override suspend fun playUrl(epId: Long, qn: Int): AppResult<PgcPlayStream> =
        when (val result = pending.pgcPlayUrl(epId, qn)) {
            is AppResult.Failure -> AppResult.Failure(result.error)
            is AppResult.Success -> {
                val value = result.value
                if (value.isDrm) {
                    return AppResult.Failure(AppError.Media(code = 0, kind = MediaErrorKind.DrmUnsupported))
                }
                val playUrl = PlayUrl(
                    quality = value.quality,
                    acceptQuality = value.acceptQuality,
                    timelengthMs = value.dash?.durationMs
                        ?: value.durl.maxOfOrNull { it.lengthMs }
                        ?: 0L,
                    supportFormats = value.supportFormats,
                    dash = value.dash,
                    durl = value.durl,
                    isPreview = value.isPreview,
                )
                when (val build = PlaybackMediaFactory.build(playUrl)) {
                    is PlaybackMediaBuild.Ready -> AppResult.Success(
                        PgcPlayStream(
                            media = build.media,
                            durationMs = build.durationMs,
                            quality = value.quality,
                            isPreview = value.isPreview,
                            isDrm = false,
                        ),
                    )
                    is PlaybackMediaBuild.Failed -> AppResult.Failure(build.error)
                }
            }
        }
}

/**
 * 番剧仓库（docs/technical-design.md §5.10）。T26 冻结前默认不启用任何未核实端点。
 */
@OptIn(T26Pending::class)
class PgcRepository(
    private val endpoint: PgcEndpoint = T26PendingPgcEndpoint(),
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
) {
    suspend fun season(seasonId: Long? = null, epId: Long? = null): AppResult<PgcSeason> {
        if ((seasonId == null || seasonId <= 0L) && (epId == null || epId <= 0L)) {
            return AppResult.Failure(invalidArgument("seasonId 或 epId 必须提供"))
        }
        return withContext(dispatcherProvider.io) {
            runCatchingApp {
                when (val result = endpoint.season(seasonId, epId)) {
                    is AppResult.Success -> result.value
                    is AppResult.Failure -> throw app.bilume.core.common.AppException(result.error)
                }
            }
        }
    }

    suspend fun sections(seasonId: Long): AppResult<PgcSections> {
        if (seasonId <= 0L) return AppResult.Failure(invalidArgument("seasonId 必须大于 0"))
        return withContext(dispatcherProvider.io) {
            runCatchingApp {
                when (val result = endpoint.sections(seasonId)) {
                    is AppResult.Success -> result.value
                    is AppResult.Failure -> throw app.bilume.core.common.AppException(result.error)
                }
            }
        }
    }

    suspend fun playUrl(epId: Long, qn: Int = DEFAULT_PGC_QN): AppResult<PgcPlayStream> {
        if (epId <= 0L) return AppResult.Failure(invalidArgument("epId 必须大于 0"))
        return withContext(dispatcherProvider.io) {
            runCatchingApp {
                when (val result = endpoint.playUrl(epId, qn.coerceAtLeast(1))) {
                    is AppResult.Success -> result.value
                    is AppResult.Failure -> throw app.bilume.core.common.AppException(result.error)
                }
            }
        }
    }

    companion object {
        const val DEFAULT_PGC_QN: Int = 127

        private fun invalidArgument(message: String): AppError =
            AppError.Unknown(IllegalArgumentException(message))
    }
}
