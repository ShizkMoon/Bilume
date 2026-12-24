package app.bilume.feature.bangumi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.AnimeRule
import app.bilume.core.data.anime.RulePlayOption
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSubjectDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 从番剧详情页发起播放所需的参数。 */
data class AnimePlayRequest(
    val subjectId: Long,
    val subjectTitle: String,
    val episodeLabel: String,
    val episodeSort: Double,
    val ruleId: String,
    val ruleName: String,
    val matchedTitle: String,
    val chapterTitle: String,
    val pageUrl: String,
)

/** 番剧详情主体状态。 */
sealed interface AnimeDetailPhase {
    data object Loading : AnimeDetailPhase

    data class Success(val detail: AnimeSubjectDetail) : AnimeDetailPhase

    data class Error(val message: String) : AnimeDetailPhase
}

/** 播放源选择弹层的步骤。 */
sealed interface SourceSheetStep {
    data class PickRule(val rules: List<AnimeRule>) : SourceSheetStep

    data class Loading(val rule: AnimeRule) : SourceSheetStep

    data class Options(
        val rule: AnimeRule,
        val matchedTitle: String,
        val options: List<RulePlayOption>,
    ) : SourceSheetStep

    data class Empty(val rule: AnimeRule) : SourceSheetStep

    data class Error(val rule: AnimeRule, val message: String) : SourceSheetStep
}

/** 某个剧集上的播放源选择弹层状态。 */
data class SourceSheetState(
    val episode: AnimeEpisode,
    val episodeLabel: String,
    val step: SourceSheetStep,
)

/** 番剧详情页完整状态。 */
data class AnimeDetailUiState(
    val detailPhase: AnimeDetailPhase = AnimeDetailPhase.Loading,
    val isFollowed: Boolean = false,
    val followedEpisodeLabel: String = "",
    val sourceSheet: SourceSheetState? = null,
    val message: String? = null,
)

/**
 * 番剧详情页状态持有者。
 *
 * 详情、追番与规则各自独立加载；点击剧集只打开规则选择，选定规则后才请求片源。
 * 切换规则或关闭弹层时取消旧请求，并用令牌丢弃过期结果。
 */
class AnimeDetailViewModel(
    private val repository: AnimeRepository,
    private val bgmId: Long,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AnimeDetailUiState())
    val uiState: StateFlow<AnimeDetailUiState> = _uiState.asStateFlow()

    private var detailJob: Job? = null
    private var followJob: Job? = null
    private var sheetJob: Job? = null
    private var requestToken: Long = 0L
    private var enabledRules: List<AnimeRule> = emptyList()

    init {
        loadDetail()
        viewModelScope.launch {
            repository.observeFollowedIds()
                .catch { }
                .collect { ids ->
                    _uiState.update { it.copy(isFollowed = bgmId in ids) }
                }
        }
        viewModelScope.launch {
            repository.observeFollowed()
                .catch { }
                .collect { followed ->
                    val label = followed.firstOrNull { it.subject.id == bgmId }?.lastEpisodeLabel.orEmpty()
                    _uiState.update { it.copy(followedEpisodeLabel = label) }
                }
        }
        viewModelScope.launch {
            repository.observeRules()
                .catch { }
                .collect { rules ->
                    enabledRules = rules.filter { it.enabled }
                }
        }
    }

    fun retryDetail() {
        loadDetail()
    }

    fun toggleFollow() {
        val subject = (_uiState.value.detailPhase as? AnimeDetailPhase.Success)?.detail?.subject ?: return
        if (followJob?.isActive == true) return
        followJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.toggleFollow(subject) }) {
                is AppResult.Success -> {
                    _uiState.update { it.copy(isFollowed = result.value) }
                }

                is AppResult.Failure -> {
                    _uiState.update { it.copy(message = result.error.toAnimeMessage()) }
                }
            }
        }
    }

    /** 点击剧集：只打开规则选择，不自动联网查找片源。 */
    fun onEpisodeClick(episode: AnimeEpisode) {
        sheetJob?.cancel()
        sheetJob = null
        requestToken++
        _uiState.update {
            it.copy(
                sourceSheet = SourceSheetState(
                    episode = episode,
                    episodeLabel = animeEpisodeLabel(episode),
                    step = SourceSheetStep.PickRule(enabledRules.toList()),
                ),
            )
        }
    }

    fun selectRule(rule: AnimeRule) {
        val sheet = _uiState.value.sourceSheet ?: return
        sheetJob?.cancel()
        val token = ++requestToken
        _uiState.update { it.copy(sourceSheet = sheet.copy(step = SourceSheetStep.Loading(rule))) }
        val titles = currentSubjectTitles()
        val episode = sheet.episode
        val episodeLabel = sheet.episodeLabel
        sheetJob = viewModelScope.launch {
            val result = safeAnimeCall {
                repository.findPlayOptions(
                    rule = rule,
                    titles = titles,
                    episodeSort = episode.sort,
                    episodeTitle = episodeLabel,
                )
            }
            if (token != requestToken) return@launch
            val current = _uiState.value.sourceSheet ?: return@launch
            if (current.episode.id != episode.id) return@launch
            val step = when (result) {
                is AppResult.Success -> {
                    val options = result.value
                    if (options.isEmpty()) {
                        SourceSheetStep.Empty(rule)
                    } else {
                        SourceSheetStep.Options(
                            rule = rule,
                            matchedTitle = options.first().matchedTitle,
                            options = options,
                        )
                    }
                }

                is AppResult.Failure -> SourceSheetStep.Error(rule, result.error.toAnimeMessage())
            }
            _uiState.update { it.copy(sourceSheet = current.copy(step = step)) }
        }
    }

    /**
     * 选择一条播放线路：生成播放请求、关闭弹层，并在后台记录观看进度。
     *
     * @return 需要交给播放页的请求；弹层状态不匹配时返回 null。
     */
    fun selectOption(option: RulePlayOption): AnimePlayRequest? {
        val sheet = _uiState.value.sourceSheet ?: return null
        val options = sheet.step as? SourceSheetStep.Options ?: return null
        val subject = (_uiState.value.detailPhase as? AnimeDetailPhase.Success)?.detail?.subject ?: return null
        sheetJob?.cancel()
        sheetJob = null
        requestToken++
        val request = AnimePlayRequest(
            subjectId = subject.id,
            subjectTitle = subject.displayTitle(),
            episodeLabel = sheet.episodeLabel,
            episodeSort = sheet.episode.sort,
            ruleId = options.rule.id,
            ruleName = options.rule.name,
            matchedTitle = options.matchedTitle.ifBlank { option.matchedTitle },
            chapterTitle = option.chapterTitle,
            pageUrl = option.pageUrl,
        )
        _uiState.update { it.copy(sourceSheet = null) }
        viewModelScope.launch {
            try {
                repository.recordWatched(subject, sheet.episodeLabel)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // 播放进度记录失败不阻塞进入播放页。
            }
        }
        return request
    }

    fun backToRules() {
        sheetJob?.cancel()
        sheetJob = null
        requestToken++
        val sheet = _uiState.value.sourceSheet ?: return
        _uiState.update {
            it.copy(sourceSheet = sheet.copy(step = SourceSheetStep.PickRule(enabledRules.toList())))
        }
    }

    fun retryRule() {
        val step = _uiState.value.sourceSheet?.step ?: return
        val rule = when (step) {
            is SourceSheetStep.PickRule -> null
            is SourceSheetStep.Loading -> step.rule
            is SourceSheetStep.Options -> step.rule
            is SourceSheetStep.Empty -> step.rule
            is SourceSheetStep.Error -> step.rule
        } ?: return
        selectRule(rule)
    }

    fun dismissSheet() {
        sheetJob?.cancel()
        sheetJob = null
        requestToken++
        _uiState.update { it.copy(sourceSheet = null) }
    }

    fun onDismissMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun loadDetail() {
        detailJob?.cancel()
        _uiState.update { it.copy(detailPhase = AnimeDetailPhase.Loading) }
        detailJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.subjectDetail(bgmId) }) {
                is AppResult.Success -> {
                    _uiState.update { it.copy(detailPhase = AnimeDetailPhase.Success(result.value)) }
                }

                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(detailPhase = AnimeDetailPhase.Error(result.error.toAnimeMessage()))
                    }
                }
            }
        }
    }

    private fun currentSubjectTitles(): List<String> {
        val subject = (_uiState.value.detailPhase as? AnimeDetailPhase.Success)?.detail?.subject
            ?: return emptyList()
        return listOf(subject.nameCn, subject.name)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    companion object {
        fun factory(
            repository: AnimeRepository,
            bgmId: Long,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { AnimeDetailViewModel(repository, bgmId) }
        }
    }
}
