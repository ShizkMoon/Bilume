package app.bilume.core.player

/**
 * 时间轴标记（docs/player-engine.md §12.1、docs/technical-design.md §5.12）。
 */
data class TimelineMark(
    val startMs: Long,
    val endMs: Long,
    val kind: TimelineMarkKind,
    val label: String,
    val source: TimelineMarkSource,
)

enum class TimelineMarkKind {
    Chapter,
    HighEnergy,
    Sponsor,
    Intro,
    Outro,
    Filler,
    SelfPromo,
    Interaction,
    Preview,
    Other,
}

enum class TimelineMarkSource {
    SponsorBlock,
    ViewPoints,
    LocalDanmaku,
    Custom,
}
