package app.bilume.core.danmaku

/**
 * 弹幕模式（docs/danmaku-engine.md §3.2）。
 *
 * 协议值 1–3 均为滚动弹幕，统一映射为 [Scroll]；4 底部、5 顶部、6 逆向、
 * 7 高级、8 代码、9 BAS。其余取值保留为 [Unknown]，由 [DanmakuFilter] 过滤，不参与渲染。
 */
enum class DanmakuMode(val protoValue: Int) {
    Scroll(1),
    Bottom(4),
    Top(5),
    Reverse(6),
    Advanced(7),
    Code(8),
    Bas(9),
    Unknown(0),
    ;

    val isScroll: Boolean
        get() = this == Scroll || this == Reverse

    val isFixed: Boolean
        get() = this == Bottom || this == Top

    /** 7/8/9 默认被屏蔽；即使放行，引擎也只按顶部固定文本降级绘制。 */
    val isDegradedToFixedText: Boolean
        get() = this == Advanced || this == Code || this == Bas

    companion object {
        /** 把协议 `mode` 字段映射为模型值；未知值不丢弃，返回 [Unknown]。 */
        fun fromProto(value: Int): DanmakuMode = when (value) {
            1, 2, 3 -> Scroll
            4 -> Bottom
            5 -> Top
            6 -> Reverse
            7 -> Advanced
            8 -> Code
            9 -> Bas
            else -> Unknown
        }
    }
}

/**
 * 单条弹幕（不可变，只在解码或本地插入时分配）。
 *
 * 字段语义见 docs/danmaku-engine.md §3.2 与 §4：
 * - [progressMs]：出现时间，单位毫秒。
 * - [fontSizeSp]：协议字号 18/25/36（25 号为基准）；调度时按 /25 缩放并夹在 12..36。
 * - [colorRgb]：RGB888（0xRRGGBB）；绘制用 [colorArgb]。
 * - [animationJson]：协议 `animStr` 原文，1.0 不解释，仅保留给未来高级弹幕。
 */
data class Danmaku(
    val id: Long,
    val progressMs: Int,
    val mode: DanmakuMode,
    val content: String,
    val fontSizeSp: Int = DEFAULT_FONT_SIZE_SP,
    val colorRgb: Int = DEFAULT_COLOR_RGB,
    val weight: Int = 0,
    val pool: Int = 0,
    val attr: Int = 0,
    val midHash: String = "",
    val ctimeSec: Long = 0L,
    val action: String = "",
    val idStr: String = "",
    val animationJson: String? = null,
) {
    /** 不透明 ARGB，供绘制层直接使用。 */
    val colorArgb: Int
        get() = OPAQUE_ALPHA or (colorRgb and RGB_MASK)

    val hasAnimation: Boolean
        get() = !animationJson.isNullOrEmpty()

    companion object {
        const val DEFAULT_FONT_SIZE_SP = 25
        const val DEFAULT_COLOR_RGB = 0xFFFFFF
        const val RGB_MASK = 0xFFFFFF
        const val OPAQUE_ALPHA = 0xFF000000.toInt()

        fun argbOf(rgb: Int): Int = OPAQUE_ALPHA or (rgb and RGB_MASK)
    }
}

/**
 * 显示文本长度限制：协议单条字符串可达 32KB，超长正文会放大单行布局与绘制成本。
 * 只裁剪显示用 `content`（按 Unicode 码点保留前 [MAX_CONTENT_CODE_POINTS] 个），不保留原文副本。
 */
object DanmakuDisplayLimits {
    const val MAX_CONTENT_CODE_POINTS: Int = DanmakuProtocolConfig.MAX_DISPLAY_CODE_POINTS

    /** 内容码点数是否超出显示上限；不分配对象。 */
    fun exceeds(content: String): Boolean {
        if (content.length <= MAX_CONTENT_CODE_POINTS) return false
        return content.codePointCount(0, content.length) > MAX_CONTENT_CODE_POINTS
    }

    /** 返回不超过 [MAX_CONTENT_CODE_POINTS] 码点的显示文本；未超限时返回原字符串。 */
    fun truncate(content: String): String {
        if (!exceeds(content)) return content
        val end = content.offsetByCodePoints(0, MAX_CONTENT_CODE_POINTS)
        return content.substring(0, end)
    }
}

/** 解码器内部用于回收词条的占位对象，不携带有效内容。 */
internal val PlaceholderDanmaku = Danmaku(
    id = 0L,
    progressMs = 0,
    mode = DanmakuMode.Unknown,
    content = "",
)
