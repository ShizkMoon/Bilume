package app.bilume.feature.bangumi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.common.AppResult
import app.bilume.core.data.pgc.PgcRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 番剧页状态持有者。
 *
 * - 列表数据来自 [PgcRepository.season]，没有编造的时间表 DTO；调用方通过 [seasonIds]
 *   配置要展示的 season（通常来自用户追番列表）。未配置时调用仓库校验路径，从而在
 *   T26 门禁期间进入“番剧接口待校验，暂不可用”状态。
 * - 门禁错误单独映射；其他错误通过 core:ui 映射为可重试文案。
 * - 下拉刷新失败时保留已有列表，只设置 [BangumiUiState.refreshError]。
 */
class BangumiViewModel(
    private val repository: PgcRepository,
    private val seasonIds: List<Long> = emptyList(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(BangumiUiState())
    val uiState: StateFlow<BangumiUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        startLoad(showLoading = true, force = false)
    }

    /** 页面级重试：从头加载并显示加载态。 */
    fun retry() {
        startLoad(showLoading = true, force = true)
    }

    /** 下拉刷新：保留已有列表，失败时只显示 [BangumiUiState.refreshError]。 */
    fun refresh() {
        startLoad(showLoading = false, force = false)
    }

    private fun startLoad(showLoading: Boolean, force: Boolean) {
        if (loadJob?.isActive == true) {
            if (!force) return
            loadJob?.cancel()
            loadJob = null
        }
        val ids = seasonIds.filter { it > 0L }.distinct()
        val hadItems = _uiState.value.content is BangumiContent.Seasons
        _uiState.update { previous ->
            if (showLoading) {
                BangumiUiState(content = BangumiContent.Loading)
            } else {
                previous.copy(isRefreshing = true, refreshError = null)
            }
        }
        loadJob = viewModelScope.launch {
            val result = fetchSeasons(ids)
            _uiState.update { previous ->
                when (result) {
                    is AppResult.Success -> {
                        val items = result.value
                        if (items.isEmpty()) {
                            BangumiUiState(content = BangumiContent.Empty)
                        } else {
                            BangumiUiState(content = BangumiContent.Seasons(items))
                        }
                    }

                    is AppResult.Failure -> {
                        val message = result.error.toPgcUiMessage()
                        if (!showLoading && hadItems && previous.content is BangumiContent.Seasons) {
                            previous.copy(
                                isRefreshing = false,
                                refreshError = message,
                            )
                        } else {
                            BangumiUiState(
                                content = if (result.error.isPgcGate()) {
                                    BangumiContent.GateUnavailable
                                } else {
                                    BangumiContent.Error(message)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun fetchSeasons(ids: List<Long>): AppResult<List<BangumiItemUi>> {
        if (ids.isEmpty()) {
            return when (val result = repository.season()) {
                is AppResult.Success -> AppResult.Success(emptyList())
                is AppResult.Failure -> AppResult.Failure(result.error)
            }
        }
        val items = mutableListOf<BangumiItemUi>()
        for (id in ids) {
            when (val result = repository.season(seasonId = id)) {
                is AppResult.Success -> result.value.toBangumiItemUi(id)?.let(items::add)
                is AppResult.Failure -> return AppResult.Failure(result.error)
            }
        }
        return AppResult.Success(items.distinctBy { it.seasonId })
    }

    companion object {
        /** 创建 [BangumiViewModel] 的工厂；[seasonIds] 由应用层配置。 */
        fun factory(
            repository: PgcRepository,
            seasonIds: List<Long> = emptyList(),
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { BangumiViewModel(repository, seasonIds) }
        }
    }
}
