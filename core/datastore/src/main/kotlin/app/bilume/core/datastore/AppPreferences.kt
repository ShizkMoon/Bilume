package app.bilume.core.datastore

/**
 * 设置领域模型（SET-01..SET-08、DAN-05、VID-08/12/16）。默认值即产品默认。
 *
 * [DataStoreSettingsRepository] 在写入与读取时调用 [sanitized]，把越界或损坏的值夹回合法范围。
 */
data class AppPreferences(
    val appearance: AppearancePreferences = AppearancePreferences(),
    val playback: PlaybackPreferences = PlaybackPreferences(),
    val subtitles: SubtitlePreferences = SubtitlePreferences(),
    val danmaku: DanmakuPreferences = DanmakuPreferences(),
    val privacy: PrivacyPreferences = PrivacyPreferences(),
    val storage: StoragePreferences = StoragePreferences(),
    val timeline: TimelinePreferences = TimelinePreferences(),
    val home: HomePreferences = HomePreferences(),
    val download: DownloadPreferences = DownloadPreferences(),
) {
    fun sanitized(): AppPreferences = AppPreferences(
        appearance = appearance,
        playback = playback.sanitized(),
        subtitles = subtitles.sanitized(),
        danmaku = danmaku.sanitized(),
        privacy = privacy,
        storage = storage.sanitized(),
        timeline = timeline.sanitized(),
        home = home.sanitized(),
        download = download,
    )
}

enum class ThemeMode { System, Light, Dark }

enum class ContrastLevel { Standard, Medium, High }

/** 默认画质；[qn] 与 B 站 playurl 的清晰度编号一致，[Auto] 为自动选择最高可用画质。 */
enum class VideoQuality(val qn: Int) {
    Auto(0),
    P360(16),
    P480(32),
    P720(64),
    P1080(80),
    P1080Plus(112),
    P4K(120),
}

enum class CodecPreference { Auto, Avc, Hevc, Av1 }

data class AppearancePreferences(
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    val contrast: ContrastLevel = ContrastLevel.Standard,
)

data class PlaybackPreferences(
    val defaultQuality: VideoQuality = VideoQuality.Auto,
    val codecPreference: CodecPreference = CodecPreference.Auto,
    val autoplay: Boolean = true,
    val autoNext: Boolean = true,
    /** 离开播放页进入后台时自动进入画中画。 */
    val pipAutoEnter: Boolean = false,
    /** 播放器手势总开关（VID-07）。 */
    val gesturesEnabled: Boolean = true,
    /** 记住倍速：离开播放页后保留最近一次倍速。 */
    val rememberSpeed: Boolean = false,
    /** 最近一次播放倍速，范围 0.5..2.0。 */
    val lastSpeed: Float = 1f,
) {
    fun sanitized(): PlaybackPreferences {
        val safeSpeed = lastSpeed.finiteOr(DEFAULT_SPEED).coerceIn(MIN_SPEED, MAX_SPEED)
        if (safeSpeed == lastSpeed) return this
        return copy(lastSpeed = safeSpeed)
    }

    companion object {
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2f
        const val DEFAULT_SPEED = 1f
    }
}

enum class SubtitlePosition { Bottom, Top }

data class SubtitlePreferences(
    /** 字幕默认关闭（VID-08）。 */
    val enabled: Boolean = false,
    /** 上次使用的字幕语言；null 表示按 zh-Hans/zh-CN/ai-zh 优先选择。 */
    val preferredLanguage: String? = null,
    val fontScale: Float = 1f,
    /** 字幕背景不透明度，0 表示无背景。 */
    val backgroundOpacity: Float = 0.6f,
    val position: SubtitlePosition = SubtitlePosition.Bottom,
) {
    fun sanitized(): SubtitlePreferences {
        val safeFontScale = if (fontScale.isFinite()) {
            fontScale.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
        } else {
            1f
        }
        val safeBackground = if (backgroundOpacity.isFinite()) {
            backgroundOpacity.coerceIn(0f, 1f)
        } else {
            DEFAULT_BACKGROUND_OPACITY
        }
        val safeLanguage = preferredLanguage?.trim()?.takeIf { it.isNotEmpty() }
        if (safeFontScale == fontScale &&
            safeBackground == backgroundOpacity &&
            safeLanguage == preferredLanguage
        ) {
            return this
        }
        return copy(
            preferredLanguage = safeLanguage,
            fontScale = safeFontScale,
            backgroundOpacity = safeBackground,
        )
    }

    companion object {
        const val MIN_FONT_SCALE = 0.75f
        const val MAX_FONT_SCALE = 2f
        const val DEFAULT_BACKGROUND_OPACITY = 0.6f
    }
}

/**
 * 弹幕类型；[protoValue] 与协议模式及 `core:danmaku` 的 `DanmakuMode.protoValue` 一致。
 */
enum class DanmakuType(val protoValue: Int) {
    Scroll(1),
    Bottom(4),
    Top(5),
    Reverse(6),
    Advanced(7),
    Code(8),
    Bas(9),
}

/**
 * 弹幕设置（DAN-05、SET-03、docs/danmaku-engine.md §9）。与 `DanmakuConfig` 字段一一对应，
 * 供播放器弹幕层与设置页共用同一数据源。
 */
data class DanmakuPreferences(
    val enabled: Boolean = true,
    /** 不透明度，0.2..1.0。 */
    val opacity: Float = 1f,
    /** 字号缩放，0.75..1.5；基准 16sp 对应协议 25 号。 */
    val fontScale: Float = 1f,
    /** 速度倍率，0.5..1.5。 */
    val speed: Float = 1f,
    /** 显示区域占可播放高度的比例，0.25（1/4）、0.5（1/2）、0.75（3/4）、1.0（全屏）。 */
    val areaFraction: Float = DEFAULT_AREA_FRACTION,
    /** 屏蔽的模式；默认屏蔽高级/代码/BAS。 */
    val blockedTypes: Set<DanmakuType> = DEFAULT_BLOCKED_TYPES,
    /** 屏蔽的颜色（RGB888，低 24 位有效）。 */
    val blockedColors: Set<Int> = emptySet(),
    /** 关键词屏蔽，忽略大小写子串匹配，最多 100 条。 */
    val blockedKeywords: List<String> = emptyList(),
    /** 正则屏蔽，最多 20 条、单条不超过 64 字符。 */
    val blockedRegex: List<String> = emptyList(),
    /** 最低权重（0..10），低于该值的条目被过滤。 */
    val minWeight: Int = 0,
    /** 放行的弹幕池；默认仅放行普通池 0。 */
    val allowedPools: Set<Int> = DEFAULT_ALLOWED_POOLS,
    val shadow: Boolean = true,
) {
    fun sanitized(): DanmakuPreferences {
        val safeOpacity = opacity.finiteOr(1f).coerceIn(MIN_OPACITY, MAX_OPACITY)
        val safeFontScale = fontScale.finiteOr(1f).coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
        val safeSpeed = speed.finiteOr(1f).coerceIn(MIN_SPEED, MAX_SPEED)
        val safeArea = areaFraction.finiteOr(DEFAULT_AREA_FRACTION).coerceIn(MIN_AREA_FRACTION, MAX_AREA_FRACTION)
        val safeWeight = minWeight.coerceIn(MIN_WEIGHT, MAX_WEIGHT)
        val safeColors = blockedColors.filter { it in 0..MAX_RGB }.toSet()
        val safeKeywords = blockedKeywords
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_KEYWORDS)
        val safeRegex = blockedRegex
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= MAX_REGEX_LENGTH }
            .distinct()
            .take(MAX_REGEX)
        val safePools = allowedPools.filter { it >= 0 }.toSet()
        if (safeOpacity == opacity &&
            safeFontScale == fontScale &&
            safeSpeed == speed &&
            safeArea == areaFraction &&
            safeWeight == minWeight &&
            safeColors == blockedColors &&
            safeKeywords == blockedKeywords &&
            safeRegex == blockedRegex &&
            safePools == allowedPools
        ) {
            return this
        }
        return copy(
            opacity = safeOpacity,
            fontScale = safeFontScale,
            speed = safeSpeed,
            areaFraction = safeArea,
            blockedTypes = blockedTypes,
            blockedColors = safeColors,
            blockedKeywords = safeKeywords,
            blockedRegex = safeRegex,
            minWeight = safeWeight,
            allowedPools = safePools,
        )
    }

    companion object {
        const val MIN_OPACITY = 0.2f
        const val MAX_OPACITY = 1f
        const val MIN_FONT_SCALE = 0.75f
        const val MAX_FONT_SCALE = 1.5f
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 1.5f
        const val MIN_AREA_FRACTION = 0.25f
        const val DEFAULT_AREA_FRACTION = 0.75f
        const val MAX_AREA_FRACTION = 1f
        const val MIN_WEIGHT = 0
        const val MAX_WEIGHT = 10
        const val MAX_KEYWORDS = 100
        const val MAX_REGEX = 20
        const val MAX_REGEX_LENGTH = 64
        const val MAX_RGB = 0xFFFFFF

        val DEFAULT_BLOCKED_TYPES: Set<DanmakuType> = setOf(
            DanmakuType.Advanced,
            DanmakuType.Code,
            DanmakuType.Bas,
        )
        val DEFAULT_ALLOWED_POOLS: Set<Int> = setOf(0)
    }
}

/** 离线下载行为设置。 */
data class DownloadPreferences(
    /** 仅在 Wi-Fi 等不计费网络下载；关闭后蜂窝网络也允许下载。 */
    val wifiOnly: Boolean = true,
)

data class PrivacyPreferences(
    val searchHistoryEnabled: Boolean = true,
    val playbackHistoryEnabled: Boolean = true,
    /** CDN 优选总开关（VID-15、SET-08）；蜂窝网络永不主动探测为硬规则，不由此开关控制。 */
    val cdnOptimizationEnabled: Boolean = true,
)

/** 需要清理的数据域；通过 [SettingsRepository.requestCacheClear] 触发。 */
enum class CacheClearTarget {
    ImageCache,
    VideoCache,
    TimelineMarks,
    SearchHistory,
    PlaybackHistory,
    LocalData,
}

data class StoragePreferences(
    val imageCacheLimitMb: Int = DEFAULT_IMAGE_CACHE_LIMIT_MB,
    val videoCacheLimitMb: Int = DEFAULT_VIDEO_CACHE_LIMIT_MB,
    /**
     * 每个清理目标的单调递增代数；持久化保存清理触发，消费者记录已处理代数后响应新值。
     * 仅包含已触发过的目标。
     */
    val clearGenerations: Map<CacheClearTarget, Long> = emptyMap(),
) {
    fun sanitized(): StoragePreferences {
        val safeImage = imageCacheLimitMb.coerceIn(MIN_CACHE_LIMIT_MB, MAX_CACHE_LIMIT_MB)
        val safeVideo = videoCacheLimitMb.coerceIn(MIN_CACHE_LIMIT_MB, MAX_CACHE_LIMIT_MB)
        val safeGenerations = clearGenerations
            .filterValues { it > 0L }
            .toMap()
        if (safeImage == imageCacheLimitMb &&
            safeVideo == videoCacheLimitMb &&
            safeGenerations == clearGenerations
        ) {
            return this
        }
        return copy(
            imageCacheLimitMb = safeImage,
            videoCacheLimitMb = safeVideo,
            clearGenerations = safeGenerations,
        )
    }

    companion object {
        const val DEFAULT_IMAGE_CACHE_LIMIT_MB = 128
        const val DEFAULT_VIDEO_CACHE_LIMIT_MB = 256
        const val MIN_CACHE_LIMIT_MB = 0
        const val MAX_CACHE_LIMIT_MB = 8192
    }
}

/** 自动跳过的 SponsorBlock 分类；默认全部关闭（SET-08、VID-16）。 */
enum class SkipCategory {
    Sponsor,
    SelfPromo,
    Intro,
    Outro,
    Filler,
    Interaction,
    Preview,
}

data class TimelinePreferences(
    /** 空降标记总开关，默认开启；仅显示标记。 */
    val marksEnabled: Boolean = true,
    /** SponsorBlock 兼容节点 URL；默认留空，不内置任何第三方节点。 */
    val sponsorBlockNodeUrl: String = "",
    /** 自动跳过分类，默认全关（opt-in）。 */
    val autoSkipCategories: Set<SkipCategory> = emptySet(),
) {
    fun sanitized(): TimelinePreferences {
        val safeUrl = sponsorBlockNodeUrl.trim()
        if (safeUrl == sponsorBlockNodeUrl) return this
        return copy(sponsorBlockNodeUrl = safeUrl)
    }
}

enum class HomeTab { Recommend, Popular }

data class HomePreferences(
    val tabOrder: List<HomeTab> = DEFAULT_TAB_ORDER,
) {
    fun sanitized(): HomePreferences {
        val normalized = LinkedHashSet<HomeTab>()
        for (tab in tabOrder) {
            normalized += tab
        }
        for (tab in DEFAULT_TAB_ORDER) {
            normalized += tab
        }
        val order = normalized.toList()
        if (order == tabOrder) return this
        return copy(tabOrder = order)
    }

    companion object {
        val DEFAULT_TAB_ORDER: List<HomeTab> = listOf(HomeTab.Recommend, HomeTab.Popular)
    }
}

private fun Float.finiteOr(default: Float): Float = if (isFinite()) this else default
