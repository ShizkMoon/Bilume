package app.bilume.feature.bangumi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.AnimeRule
import app.bilume.core.data.anime.FollowedAnime
import app.bilume.core.data.anime.RulePlayOption
import app.bilume.core.data.anime.bestMatch
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimePlaySource
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import app.bilume.core.model.PlaySourceOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 单个来源在统一详情里的解析结果。 */
sealed interface UnifiedSourceDetailState {
    data object Loading : UnifiedSourceDetailState

    data object NotFound : UnifiedSourceDetailState

    data class Failed(val message: String) : UnifiedSourceDetailState

    data class Ready(val detail: AnimeSubjectDetail) : UnifiedSourceDetailState
}

/** 统一详情主体状态。 */
sealed interface UnifiedAnimeDetailPhase {
    data object Loading : UnifiedAnimeDetailPhase

    data object Content : UnifiedAnimeDetailPhase

    data class Error(val message: String) : UnifiedAnimeDetailPhase
}

/** 统一详情里播放路径产生的一次性事件。 */
sealed interface UnifiedAnimeDetailEffect {
    data class PlayBilibili(val bvid: String, val cid: Long) : UnifiedAnimeDetailEffect

    data class PlayEmby(val target: EmbyPlayTarget) : UnifiedAnimeDetailEffect
}

/** 统一番剧详情页完整状态。 */
data class UnifiedAnimeDetailUiState(
    val phase: UnifiedAnimeDetailPhase = UnifiedAnimeDetailPhase.Loading,
    val bgmState: UnifiedSourceDetailState = UnifiedSourceDetailState.Loading,
    val biliState: UnifiedSourceDetailState = UnifiedSourceDetailState.Loading,
    val embyState: UnifiedSourceDetailState = UnifiedSourceDetailState.Loading,
    val selectedSource: AnimePlaySource = AnimePlaySource.KAZUMI,
    val userSelectedSource: Boolean = false,
    val enabledRules: List<AnimeRule> = emptyList(),
    val embyConfigured: Boolean = false,
    val isFollowed: Boolean = false,
    val followedEpisodeLabel: String = "",
    val sourceSheet: SourceSheetState? = null,
    val playingEpisodeId: String? = null,
    val message: String? = null,
) {
    val bgmDetail: AnimeSubjectDetail?
        get() = (bgmState as? UnifiedSourceDetailState.Ready)?.detail

    val biliDetail: AnimeSubjectDetail?
        get() = (biliState as? UnifiedSourceDetailState.Ready)?.detail

    val embyDetail: AnimeSubjectDetail?
        get() = (embyState as? UnifiedSourceDetailState.Ready)?.detail

    /** 主展示与元数据优先级：Bangumi > B站 > Emby。 */
    val primaryDetail: AnimeSubjectDetail?
        get() = bgmDetail ?: biliDetail ?: embyDetail

    val primarySubject: AnimeSubject?
        get() = primaryDetail?.subject

    val playSourceOptions: List<PlaySourceOption>
        get() = listOf(
            PlaySourceOption(
                source = AnimePlaySource.KAZUMI,
                label = "Kazumi",
                available = enabledRules.isNotEmpty(),
                reason = if (enabledRules.isEmpty()) "尚未导入可用的 Kazumi 规则" else null,
            ),
            PlaySourceOption(
                source = AnimePlaySource.BILIBILI,
                label = "B站",
                available = biliDetail != null,
                reason = sourceUnavailableReason(biliState, "B站", configured = true),
            ),
            PlaySourceOption(
                source = AnimePlaySource.EMBY,
                label = "Emby",
                available = embyConfigured && embyDetail != null,
                reason = if (!embyConfigured) {
                    "尚未配置 Emby 源"
                } else {
                    sourceUnavailableReason(embyState, "Emby", configured = true)
                },
            ),
        )

    /** 当前选中来源可用的详情；Kazumi 复用主展示条目的剧集列表。 */
    val selectedDetail: AnimeSubjectDetail?
        get() = when (selectedSource) {
            AnimePlaySource.KAZUMI -> primaryDetail
            AnimePlaySource.BILIBILI -> biliDetail
            AnimePlaySource.EMBY -> embyDetail?.takeIf { embyConfigured }
        }

    val episodes: List<AnimeEpisode>
        get() = selectedDetail?.episodes.orEmpty()

    val canFollow: Boolean
        get() = bgmDetail != null
}

private fun sourceUnavailableReason(
    state: UnifiedSourceDetailState,
    label: String,
    configured: Boolean,
): String? = when (state) {
    UnifiedSourceDetailState.Loading -> "正在匹配$label 番剧"
    UnifiedSourceDetailState.NotFound -> "未匹配到$label 番剧"
    is UnifiedSourceDetailState.Failed -> "$label 详情加载失败：${state.message}"
    is UnifiedSourceDetailState.Ready -> if (configured) null else "尚未配置$label 源"
}

/**
 * 统一番剧详情状态持有者。
 *
 * 三个来源并行解析：有指定 id 直接拉详情，缺 id 时按标题搜索最佳匹配后再拉详情。
 * 展示优先级 Bangumi > B站 > Emby；播放来源顺序固定 Kazumi > B站 > Emby。
 */
class UnifiedAnimeDetailViewModel(
    private val repository: AnimeRepository,
    private val title: String,
    private val year: Int? = null,
    private val bgmId: Long? = null,
    private val biliSeasonId: Long? = null,
    private val embySeriesId: String? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(UnifiedAnimeDetailUiState())
    val uiState: StateFlow<UnifiedAnimeDetailUiState> = _uiState.asStateFlow()

    private val _effects = Channel<UnifiedAnimeDetailEffect>(Channel.BUFFERED)
    val effects: Flow<UnifiedAnimeDetailEffect> = _effects.receiveAsFlow()

    private var detailJob: Job? = null
    private var followJob: Job? = null
    private var sheetJob: Job? = null
    private var playJob: Job? = null
    private var requestToken: Long = 0L
    private var followedIds: Set<Long> = emptySet()
    private var followedList: List<FollowedAnime> = emptyList()
    private var embyConfigObserved = false
    private var embyConfigKey: String? = null
    private var rulesLoaded = false

    init {
        loadDetail()
        viewModelScope.launch {
            repository.observeFollowedIds()
                .catch { }
                .collect { ids ->
                    followedIds = ids
                    _uiState.update { applyFollowState(it) }
                }
        }
        viewModelScope.launch {
            repository.observeFollowed()
                .catch { }
                .collect { followed ->
                    followedList = followed
                    _uiState.update { applyFollowState(it) }
                }
        }
        viewModelScope.launch {
            repository.observeRules()
                .catch { }
                .collect { rules ->
                    rulesLoaded = true
                    val enabled = rules.filter { it.enabled }
                    _uiState.update { reconcileSelection(it.copy(enabledRules = enabled)) }
                }
        }
        viewModelScope.launch {
            repository.observeEmbyConfig()
                .catch { }
                .collect { config ->
                    val configured = config?.configured == true
                    val key = if (configured) "${config?.baseUrl}|${config?.userId}" else null
                    val changed = embyConfigObserved && embyConfigKey != key
                    embyConfigObserved = true
                    embyConfigKey = key
                    _uiState.update {
                        reconcileSelection(it.copy(embyConfigured = configured))
                    }
                    if (changed) loadDetail()
                }
        }
    }

    fun retryDetail() {
        loadDetail()
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    fun selectSource(source: AnimePlaySource) {
        sheetJob?.cancel()
        sheetJob = null
        requestToken++
        _uiState.update {
            it.copy(
                selectedSource = source,
                userSelectedSource = true,
                sourceSheet = null,
                message = null,
            )
        }
    }

    fun toggleFollow() {
        val subject = _uiState.value.bgmDetail?.subject ?: return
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

    fun onEpisodeClick(episode: AnimeEpisode) {
        val state = _uiState.value
        if (state.phase !is UnifiedAnimeDetailPhase.Content) return
        when (state.selectedSource) {
            AnimePlaySource.KAZUMI -> openKazumiSheet(state, episode)
            AnimePlaySource.BILIBILI -> playBilibili(state, episode)
            AnimePlaySource.EMBY -> playEmby(state, episode)
        }
    }

    private fun openKazumiSheet(state: UnifiedAnimeDetailUiState, episode: AnimeEpisode) {
        sheetJob?.cancel()
        sheetJob = null
        requestToken++
        _uiState.update {
            it.copy(
                sourceSheet = SourceSheetState(
                    episode = episode,
                    episodeLabel = animeEpisodeLabel(episode),
                    step = SourceSheetStep.PickRule(state.enabledRules.toList()),
                ),
            )
        }
    }

    private fun playBilibili(state: UnifiedAnimeDetailUiState, episode: AnimeEpisode) {
        if (state.biliDetail == null) return
        if (episode.bvid.isBlank() || episode.cid <= 0L) {
            _uiState.update { it.copy(message = "该剧集暂不支持 B站 播放") }
            return
        }
        recordWatchedIfBgm(episode, animeEpisodeLabel(episode))
        viewModelScope.launch {
            _effects.send(UnifiedAnimeDetailEffect.PlayBilibili(episode.bvid, episode.cid))
        }
    }

    private fun playEmby(state: UnifiedAnimeDetailUiState, episode: AnimeEpisode) {
        val embyDetail = state.embyDetail ?: return
        if (!state.embyConfigured) return
        if (episode.externalId.isBlank()) {
            _uiState.update { it.copy(message = "该剧集缺少 Emby 播放标识") }
            return
        }
        if (state.playingEpisodeId != null) return
        val subject = state.primarySubject ?: return
        val seriesId = embyDetail.subject.externalId.ifBlank { embySeriesId.orEmpty() }
        if (seriesId.isBlank()) {
            _uiState.update { it.copy(message = "缺少 Emby 剧集 ID") }
            return
        }
        _uiState.update { it.copy(playingEpisodeId = episode.externalId, message = null) }
        playJob?.cancel()
        playJob = viewModelScope.launch {
            when (val result = safeAnimeCall {
                repository.embyPlayRequest(episode.externalId, episode.container)
            }) {
                is AppResult.Success -> {
                    _uiState.update { it.copy(playingEpisodeId = null) }
                    recordWatchedIfBgm(episode, animeEpisodeLabel(episode))
                    _effects.send(
                        UnifiedAnimeDetailEffect.PlayEmby(
                            EmbyPlayTarget(
                                subjectId = subject.id,
                                subjectTitle = subject.displayTitle(),
                                episodeLabel = animeEpisodeLabel(episode),
                                episodeSort = episode.sort,
                                seriesId = seriesId,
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

    fun selectOption(option: RulePlayOption): AnimePlayRequest? {
        val state = _uiState.value
        val sheet = state.sourceSheet ?: return null
        val options = sheet.step as? SourceSheetStep.Options ?: return null
        val subject = state.primarySubject ?: return null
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
        recordWatchedIfBgm(sheet.episode, sheet.episodeLabel)
        return request
    }

    fun backToRules() {
        sheetJob?.cancel()
        sheetJob = null
        requestToken++
        val state = _uiState.value
        val sheet = state.sourceSheet ?: return
        _uiState.update {
            it.copy(
                sourceSheet = sheet.copy(
                    step = SourceSheetStep.PickRule(state.enabledRules.toList()),
                ),
            )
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

    private fun loadDetail() {
        detailJob?.cancel()
        sheetJob?.cancel()
        sheetJob = null
        playJob?.cancel()
        requestToken++
        _uiState.update {
            it.copy(
                phase = UnifiedAnimeDetailPhase.Loading,
                bgmState = UnifiedSourceDetailState.Loading,
                biliState = UnifiedSourceDetailState.Loading,
                embyState = UnifiedSourceDetailState.Loading,
                sourceSheet = null,
                playingEpisodeId = null,
                message = null,
                isFollowed = false,
                followedEpisodeLabel = "",
            )
        }
        detailJob = viewModelScope.launch {
            val (bgm, bili, emby) = coroutineScope {
                val bgmTask = async { resolveBangumi() }
                val biliTask = async { resolveBilibili() }
                val embyTask = async { resolveEmby() }
                Triple(bgmTask.await(), biliTask.await(), embyTask.await())
            }
            val configured = (emby as EmbyResolution).configured
            val embyState = emby.state
            val hasContent = listOf(bgm, bili, embyState).any { it is UnifiedSourceDetailState.Ready }
            val phase = if (hasContent) {
                UnifiedAnimeDetailPhase.Content
            } else {
                UnifiedAnimeDetailPhase.Error(resolveErrorMessage(bgm, bili, embyState, configured))
            }
            _uiState.update { state ->
                reconcileSelection(
                    applyFollowState(
                        state.copy(
                            phase = phase,
                            bgmState = bgm,
                            biliState = bili,
                            embyState = embyState,
                            embyConfigured = configured,
                        ),
                    ),
                )
            }
        }
    }

    private fun applyFollowState(state: UnifiedAnimeDetailUiState): UnifiedAnimeDetailUiState {
        val bgm = state.bgmDetail?.subject?.id
        return state.copy(
            isFollowed = bgm != null && bgm in followedIds,
            followedEpisodeLabel = followedList.firstOrNull { bgm != null && it.subject.id == bgm }
                ?.lastEpisodeLabel
                .orEmpty(),
        )
    }

    private fun reconcileSelection(state: UnifiedAnimeDetailUiState): UnifiedAnimeDetailUiState {
        if (state.userSelectedSource && selectedSourceUsable(state)) return state
        val default = state.playSourceOptions.firstOrNull { it.available }?.source
            ?: AnimePlaySource.KAZUMI
        val fallback = if (default == state.selectedSource) state else state.copy(selectedSource = default)
        return if (fallback.userSelectedSource) fallback.copy(userSelectedSource = false) else fallback
    }

    /**
     * 显式选择在来源可用或仍在加载时保持；只有已确定不可用（未匹配/失败/未配置）才允许回退。
     */
    private fun selectedSourceUsable(state: UnifiedAnimeDetailUiState): Boolean {
        val option = state.playSourceOptions.firstOrNull { it.source == state.selectedSource }
        if (option?.available == true) return true
        return when (state.selectedSource) {
            AnimePlaySource.KAZUMI -> !rulesLoaded
            AnimePlaySource.BILIBILI -> state.biliState is UnifiedSourceDetailState.Loading
            AnimePlaySource.EMBY -> !embyConfigObserved || state.embyState is UnifiedSourceDetailState.Loading
        }
    }

    private suspend fun resolveBangumi(): UnifiedSourceDetailState {
        val id = bgmId?.takeIf { it > 0L }
        if (id != null) {
            return when (val result = safeAnimeCall { repository.subjectDetail(id) }) {
                is AppResult.Success -> UnifiedSourceDetailState.Ready(result.value)
                is AppResult.Failure -> UnifiedSourceDetailState.Failed(result.error.toAnimeMessage())
            }
        }
        val keyword = title.trim()
        if (keyword.isEmpty()) return UnifiedSourceDetailState.NotFound
        val candidates = when (val result = safeAnimeCall { repository.searchSubjects(keyword, limit = 20) }) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> return UnifiedSourceDetailState.Failed(result.error.toAnimeMessage())
        }
        val match = bestMatch(keyword, candidates, queryYear = year) ?: return UnifiedSourceDetailState.NotFound
        return when (val result = safeAnimeCall { repository.subjectDetail(match.id) }) {
            is AppResult.Success -> UnifiedSourceDetailState.Ready(result.value)
            is AppResult.Failure -> UnifiedSourceDetailState.Failed(result.error.toAnimeMessage())
        }
    }

    private suspend fun resolveBilibili(): UnifiedSourceDetailState {
        val id = biliSeasonId?.takeIf { it > 0L }
        if (id != null) {
            return when (val result = safeAnimeCall { repository.biliSubjectDetail(id) }) {
                is AppResult.Success -> UnifiedSourceDetailState.Ready(result.value)
                is AppResult.Failure -> UnifiedSourceDetailState.Failed(result.error.toAnimeMessage())
            }
        }
        val keyword = title.trim()
        if (keyword.isEmpty()) return UnifiedSourceDetailState.NotFound
        val candidates = when (val result = safeAnimeCall { repository.biliSearch(keyword, page = 1) }) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> return UnifiedSourceDetailState.Failed(result.error.toAnimeMessage())
        }
        val match = bestMatch(keyword, candidates, queryYear = year) ?: return UnifiedSourceDetailState.NotFound
        return when (val result = safeAnimeCall { repository.biliSubjectDetail(match.id) }) {
            is AppResult.Success -> UnifiedSourceDetailState.Ready(result.value)
            is AppResult.Failure -> UnifiedSourceDetailState.Failed(result.error.toAnimeMessage())
        }
    }

    private suspend fun resolveEmby(): EmbyResolution {
        val config = try {
            repository.observeEmbyConfig().first()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
        val configured = config?.configured == true
        if (!configured) return EmbyResolution(false, UnifiedSourceDetailState.NotFound)
        val id = embySeriesId?.trim()?.takeIf { it.isNotEmpty() }
        if (id != null) {
            return EmbyResolution(
                configured = true,
                state = when (val result = safeAnimeCall { repository.embyDetail(id) }) {
                    is AppResult.Success -> UnifiedSourceDetailState.Ready(result.value)
                    is AppResult.Failure -> UnifiedSourceDetailState.Failed(result.error.toAnimeMessage())
                },
            )
        }
        val keyword = title.trim()
        if (keyword.isEmpty()) return EmbyResolution(true, UnifiedSourceDetailState.NotFound)
        val candidates = when (val result = safeAnimeCall { repository.embySearch(keyword, page = 1) }) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> {
                return EmbyResolution(true, UnifiedSourceDetailState.Failed(result.error.toAnimeMessage()))
            }
        }
        val match = bestMatch(keyword, candidates, queryYear = year)
            ?: return EmbyResolution(true, UnifiedSourceDetailState.NotFound)
        val seriesId = match.externalId.trim().ifEmpty { match.id.toString() }
        return EmbyResolution(
            configured = true,
            state = when (val result = safeAnimeCall { repository.embyDetail(seriesId) }) {
                is AppResult.Success -> UnifiedSourceDetailState.Ready(result.value)
                is AppResult.Failure -> UnifiedSourceDetailState.Failed(result.error.toAnimeMessage())
            },
        )
    }

    private fun resolveErrorMessage(
        bgm: UnifiedSourceDetailState,
        bili: UnifiedSourceDetailState,
        emby: UnifiedSourceDetailState,
        embyConfigured: Boolean,
    ): String {
        val reasons = buildList {
            when (bgm) {
                is UnifiedSourceDetailState.Failed -> add("Bangumi：${bgm.message}")
                UnifiedSourceDetailState.NotFound -> add("Bangumi：未找到匹配番剧")
                UnifiedSourceDetailState.Loading -> Unit
                is UnifiedSourceDetailState.Ready -> Unit
            }
            when (bili) {
                is UnifiedSourceDetailState.Failed -> add("B站：${bili.message}")
                UnifiedSourceDetailState.NotFound -> add("B站：未找到匹配番剧")
                UnifiedSourceDetailState.Loading -> Unit
                is UnifiedSourceDetailState.Ready -> Unit
            }
            if (!embyConfigured) {
                add("Emby：尚未配置 Emby 源")
            } else {
                when (emby) {
                    is UnifiedSourceDetailState.Failed -> add("Emby：${emby.message}")
                    UnifiedSourceDetailState.NotFound -> add("Emby：未找到匹配番剧")
                    UnifiedSourceDetailState.Loading -> Unit
                    is UnifiedSourceDetailState.Ready -> Unit
                }
            }
        }
        if (reasons.isEmpty()) return "番剧详情加载失败"
        return "番剧详情加载失败：${reasons.joinToString("；")}"
    }

    private fun currentSubjectTitles(): List<String> {
        val subject = _uiState.value.primarySubject ?: return emptyList()
        return listOf(subject.nameCn, subject.name)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun recordWatchedIfBgm(episode: AnimeEpisode, label: String) {
        val bgmSubject = _uiState.value.bgmDetail?.subject ?: return
        viewModelScope.launch {
            try {
                repository.recordWatched(bgmSubject, label)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // 观看进度记录失败不阻塞进入播放页。
            }
        }
    }

    private data class EmbyResolution(
        val configured: Boolean,
        val state: UnifiedSourceDetailState,
    )

    companion object {
        fun factory(
            repository: AnimeRepository,
            title: String,
            year: Int? = null,
            bgmId: Long? = null,
            biliSeasonId: Long? = null,
            embySeriesId: String? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                UnifiedAnimeDetailViewModel(
                    repository = repository,
                    title = title,
                    year = year,
                    bgmId = bgmId,
                    biliSeasonId = biliSeasonId,
                    embySeriesId = embySeriesId,
                )
            }
        }
    }
}
