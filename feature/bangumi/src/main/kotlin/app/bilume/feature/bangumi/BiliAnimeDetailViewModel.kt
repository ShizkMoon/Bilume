package app.bilume.feature.bangumi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.model.AnimeSubjectDetail
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** B 站番剧详情主体状态。 */
sealed interface BiliAnimeDetailPhase {
    data object Loading : BiliAnimeDetailPhase

    data class Success(val detail: AnimeSubjectDetail) : BiliAnimeDetailPhase

    data class Error(val message: String) : BiliAnimeDetailPhase
}

/** B 站番剧详情页完整状态。 */
data class BiliAnimeDetailUiState(
    val detailPhase: BiliAnimeDetailPhase = BiliAnimeDetailPhase.Loading,
)

/**
 * B 站番剧详情页状态持有者。
 *
 * 仅加载详情与正片剧集；追番与规则选源由 Bangumi 详情页负责，因此不在此处处理。
 */
class BiliAnimeDetailViewModel(
    private val repository: AnimeRepository,
    private val seasonId: Long,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BiliAnimeDetailUiState())
    val uiState: StateFlow<BiliAnimeDetailUiState> = _uiState.asStateFlow()

    private var detailJob: Job? = null

    init {
        loadDetail()
    }

    fun retryDetail() {
        loadDetail()
    }

    private fun loadDetail() {
        detailJob?.cancel()
        _uiState.update { it.copy(detailPhase = BiliAnimeDetailPhase.Loading) }
        detailJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.biliSubjectDetail(seasonId) }) {
                is AppResult.Success -> {
                    _uiState.update { it.copy(detailPhase = BiliAnimeDetailPhase.Success(result.value)) }
                }

                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(detailPhase = BiliAnimeDetailPhase.Error(result.error.toAnimeMessage()))
                    }
                }
            }
        }
    }

    companion object {
        fun factory(
            repository: AnimeRepository,
            seasonId: Long,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { BiliAnimeDetailViewModel(repository, seasonId) }
        }
    }
}
