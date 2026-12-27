package app.bilume.core.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MonetizationOn
import androidx.compose.material.icons.rounded.Paid
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 硬币图标：直接使用官方 Material Icons，[filled] 时换成实心硬币字形。
 */
@Composable
fun CoinGlyph(
    tint: Color,
    filled: Boolean,
    cutout: Color,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
) {
    Icon(
        imageVector = if (filled) Icons.Rounded.Paid else Icons.Rounded.MonetizationOn,
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size),
    )
}
