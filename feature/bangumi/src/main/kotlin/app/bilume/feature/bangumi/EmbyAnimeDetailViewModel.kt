package app.bilume.feature.bangumi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSubjectDetail
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 点击 Emby 可播放剧集后交给播放路由的非敏感字段集合。 */
data class EmbyPlayTarget(
    val subjectId: Long,
    val subjectTitle: String,
    val episodeLabel: String,
    val episodeSort: Double,
    val seriesId: String,
    val episodeExternalId: String,
    val container: String = "",
)

/** Emby 详情页一次性事件。 */
sealed interface EmbyDetailEffect {
    data class Play(val target: EmbyPlayTarget) : EmbyDetailEffect
}

/** Emby 详情主体状态。 */
sealed interface EmbyAnimeDetailPhase {
    data object Loading : EmbyAnimeDetailPhase

    data class Success(val detail: AnimeSubjectDetail) : EmbyAnimeDetailPhase

    data class Error(val message: String) : EmbyAnimeDetailPhase
}

/** Emby 详情页完整状态。 */
data class EmbyAnimeDetailUiState(
    val detailPhase: EmbyAnimeDetailPhase = EmbyAnimeDetailPhase.Loading,
    val playingEpisodeId: String? = null,
    val message: String? = null,
)

/**
 * Emby 番剧详情页状态持有者。
 *
 * 详情通过 [AnimeRepository.embyDetail] 加载；点击剧集先用 [AnimeRepository.embyPlayRequest]
 * 校验播放地址是否可用，成功才发出 [EmbyDetailEffect.Play]，失败留在本页提示原因。
 */
class EmbyAnimeDetailViewModel(
    private val repository: AnimeRepository,
    private val seriesId: String,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EmbyAnimeDetailUiState())
    val uiState: StateFlow<EmbyAnimeDetailUiState> = _uiState.asStateFlow()

    private val _effects = Channel<EmbyDetailEffect>(Channel.BUFFERED)
    val effects: Flow<EmbyDetailEffect> = _effects.receiveAsFlow()

    private var detailJob: Job? = null
    private var playJob: Job? = null

    init {
        loadDetail()
    }

    fun retryDetail() {
        loadDetail()
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    fun onEpisodeClick(episode: AnimeEpisode) {
        val subject = (_uiState.value.detailPhase as? EmbyAnimeDetailPhase.Success)?.detail?.subject
            ?: return
        if (!episode.playable || episode.externalId.isBlank()) return
        if (_uiState.value.playingEpisodeId != null) return
        _uiState.update { it.copy(playingEpisodeId = episode.externalId, message = null) }
        playJob?.cancel()
        playJob = viewModelScope.launch {
            when (val result = safeAnimeCall {
                repository.embyPlayRequest(episode.externalId, episode.container)
            }) {
                is AppResult.Success -> {
                    _uiState.update { it.copy(playingEpisodeId = null) }
                    _effects.send(
                        EmbyDetailEffect.Play(
                            EmbyPlayTarget(
                                subjectId = subject.id,
                                subjectTitle = subject.displayTitle(),
                                episodeLabel = animeEpisodeLabel(episode),
                                episodeSort = episode.sort,
                                seriesId = subject.externalId.ifBlank { seriesId },
                                episodeExternalId = episode.externalId,
                                container = episode.container,
                            ),
                        ),
                    )
                }

                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            playingEpisodeId = null,
                            message = result.error.toAnimeMessage(),
                        )
                    }
                }
            }
        }
    }

    private fun loadDetail() {
        detailJob?.cancel()
        _uiState.update { it.copy(detailPhase = EmbyAnimeDetailPhase.Loading) }
        detailJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.embyDetail(seriesId) }) {
                is AppResult.Success -> {
                    _uiState.update { it.copy(detailPhase = EmbyAnimeDetailPhase.Success(result.value)) }
                }

                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(detailPhase = EmbyAnimeDetailPhase.Error(result.error.toAnimeMessage()))
                    }
                }
            }
        }
    }

    companion object {
        fun factory(
            repository: AnimeRepository,
            seriesId: String,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { EmbyAnimeDetailViewModel(repository, seriesId) }
        }
    }
}
