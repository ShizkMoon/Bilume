package app.bilume.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 硬币字形：一个圆环或实心圆，中间一个字母 B。
 *
 * 与 Bilby 首页/个人页的硬币入口同形。空心是圆环加同色的字，实心是实心圆挖出底色的字；
 * 字号按 [size] 等比折算，不跟随系统字号缩放，避免 B 撑破固定尺寸的圆。
 *
 * @param tint 圆环或实心圆的颜色，也是空心时字母的颜色。
 * @param filled true 为实心圆；false 为空心圆环。
 * @param cutout 实心时字母的底色，必须是所在容器的底色。
 * @param size 字形边长；默认 20dp。
 */
@Composable
fun CoinGlyph(
    tint: Color,
    filled: Boolean,
    cutout: Color,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
) {
    val density = LocalDensity.current
    val letterSize = remember(density, size) { with(density) { (size * LetterRatio).toSp() } }
    Box(
        modifier = modifier
            .size(size)
            .then(
                if (filled) {
                    Modifier.background(tint, CircleShape)
                } else {
                    Modifier.border(size * RingRatio, tint, CircleShape)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "B",
            color = if (filled) cutout else tint,
            style = TextStyle(
                fontSize = letterSize,
                lineHeight = letterSize,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
        )
    }
}

private const val RingRatio = 0.08f
private const val LetterRatio = 0.6f
