package app.bilume.feature.bangumi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.pgc.PgcRepository
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 番剧详情页状态持有者。
 *
 * 使用 `seasonId` 或 `epId` 解析 season；门禁错误单独映射为中性不可用提示。请求参数缺失时显示不可重试的
 * 参数错误提示，不伪造详情。
 */
class BangumiDetailViewModel(
    private val repository: PgcRepository,
    private val seasonId: Long? = null,
    private val epId: Long? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BangumiDetailUiState())
    val uiState: StateFlow<BangumiDetailUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        load(force = false)
    }

    fun retry() {
        load(force = true)
    }

    private fun load(force: Boolean) {
        if (loadJob?.isActive == true) {
            if (!force) return
            loadJob?.cancel()
            loadJob = null
        }
        _uiState.value = BangumiDetailUiState(content = BangumiDetailContent.Loading)
        val requestedSeason = seasonId?.takeIf { it > 0L }
        val requestedEp = epId?.takeIf { it > 0L }
        if (requestedSeason == null && requestedEp == null) {
            _uiState.value = BangumiDetailUiState(
                content = BangumiDetailContent.Error(
                    UiMessage(
                        title = "无法打开番剧详情",
                        description = "请返回番剧页重新选择番剧",
                        canRetry = false,
                        nextAction = UiNextAction.None,
                    ),
                ),
            )
            return
        }
        loadJob = viewModelScope.launch {
            val result = repository.season(seasonId = requestedSeason, epId = requestedEp)
            _uiState.value = when (result) {
                is AppResult.Success -> {
                    val detail = result.value.toBangumiDetailUi(selectedEpId = requestedEp)
                    if (detail == null) {
                        BangumiDetailUiState(content = BangumiDetailContent.Empty)
                    } else {
                        BangumiDetailUiState(content = BangumiDetailContent.Loaded(detail))
                    }
                }

                is AppResult.Failure -> failureState(result.error)
            }
        }
    }

    private fun failureState(error: AppError): BangumiDetailUiState =
        if (error.isPgcGate()) {
            BangumiDetailUiState(content = BangumiDetailContent.GateUnavailable)
        } else if (error is AppError.Unknown && error.cause is IllegalArgumentException) {
            BangumiDetailUiState(
                content = BangumiDetailContent.Error(
                    UiMessage(
                        title = "无法打开番剧详情",
                        description = "请返回番剧页重新选择番剧",
                        canRetry = false,
                        nextAction = UiNextAction.None,
                    ),
                ),
            )
        } else {
            BangumiDetailUiState(content = BangumiDetailContent.Error(error.toUiMessage()))
        }

    companion object {
        fun factory(
            repository: PgcRepository,
            seasonId: Long? = null,
            epId: Long? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { BangumiDetailViewModel(repository, seasonId, epId) }
        }
    }
}
