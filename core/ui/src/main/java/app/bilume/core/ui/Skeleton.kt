package app.bilume.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.currentBilumeWidthClass

/**
 * 视频卡片骨架，尺寸与 [VideoCard] 对齐，数据到达时布局不跳动。
 *
 * 静态 tonal 形状，不做 shimmer。
 */
@Composable
fun VideoCardSkeleton(
    modifier: Modifier = Modifier,
    layout: VideoCardLayout = VideoCardLayout.Grid,
) {
    when (layout) {
        VideoCardLayout.Grid -> BilumeCard(
            modifier = modifier,
            color = Color.Transparent,
            shape = MaterialTheme.shapes.large,
            contentPadding = PaddingValues(0.dp),
        ) {
            BilumeSkeleton(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(VideoCardDimens.CoverAspectRatio),
                shape = MaterialTheme.shapes.medium,
            )
            Column(modifier = Modifier.padding(top = 8.dp)) {
                BilumeSkeleton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp),
                    shape = MaterialTheme.shapes.extraSmall,
                )
                Spacer(Modifier.height(6.dp))
                BilumeSkeleton(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(14.dp),
                    shape = MaterialTheme.shapes.extraSmall,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BilumeSkeleton(
                        modifier = Modifier
                            .width(72.dp)
                            .height(12.dp),
                        shape = MaterialTheme.shapes.extraSmall,
                    )
                    Spacer(Modifier.weight(1f))
                    BilumeSkeleton(
                        modifier = Modifier
                            .width(48.dp)
                            .height(12.dp),
                        shape = MaterialTheme.shapes.extraSmall,
                    )
                }
            }
        }

        VideoCardLayout.List -> BilumeCard(
            modifier = modifier.fillMaxWidth(),
            color = Color.Transparent,
            shape = MaterialTheme.shapes.large,
            contentPadding = PaddingValues(0.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BilumeSkeleton(
                    modifier = Modifier
                        .width(VideoCardDimens.ListThumbnailWidth)
                        .aspectRatio(VideoCardDimens.CoverAspectRatio),
                    shape = MaterialTheme.shapes.medium,
                )
                Column(modifier = Modifier.weight(1f)) {
                    BilumeSkeleton(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(16.dp),
                        shape = MaterialTheme.shapes.extraSmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    BilumeSkeleton(
                        modifier = Modifier
                            .fillMaxWidth(0.8f)
                            .height(16.dp),
                        shape = MaterialTheme.shapes.extraSmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BilumeSkeleton(
                            modifier = Modifier
                                .width(72.dp)
                                .height(12.dp),
                            shape = MaterialTheme.shapes.extraSmall,
                        )
                        Spacer(Modifier.weight(1f))
                        BilumeSkeleton(
                            modifier = Modifier
                                .width(48.dp)
                                .height(12.dp),
                            shape = MaterialTheme.shapes.extraSmall,
                        )
                    }
                }
            }
        }
    }
}

/**
 * feed 骨架：按固定列数排布，[columns] 为 1 时使用 Compact 行式骨架，其余用网格骨架。
 *
 * 列数由调用方按 [app.bilume.core.designsystem.BilumeWidthClass] 决定（Compact 1 列、
 * Medium 2 列、Expanded 3 列、Large 4 列、XL 5 列）；不使用自适应列数。
 *
 * @param columns 固定列数，小于 1 按 1 处理。
 * @param rows 重复行数，默认 3。
 */
@Composable
fun SkeletonGrid(
    columns: Int,
    modifier: Modifier = Modifier,
    rows: Int = 3,
) {
    val columnCount = columns.coerceAtLeast(1)
    val layout = if (columnCount == 1) VideoCardLayout.List else VideoCardLayout.Grid
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        repeat(rows.coerceAtLeast(1)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
            ) {
                repeat(columnCount) {
                    VideoCardSkeleton(
                        modifier = Modifier.weight(1f),
                        layout = layout,
                    )
                }
            }
        }
    }
}

/**
 * 视频详情骨架：16:9 播放器表面占位 + 标题/UP/操作行/简介骨架。
 *
 * 播放器占位保持 16:9 且不加圆角，数据到达时不重排。
 */
@Composable
fun VideoDetailSkeleton(modifier: Modifier = Modifier) {
    val horizontalPadding = currentBilumeWidthClass.horizontalPadding
    Column(modifier = modifier.fillMaxWidth()) {
        BilumeSkeleton(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
            shape = RectangleShape,
        )
        Column(
            modifier = Modifier.padding(
                horizontal = horizontalPadding,
                vertical = BilumeSpacing.ListItemGap,
            ),
        ) {
            BilumeSkeleton(
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .height(20.dp),
                shape = MaterialTheme.shapes.small,
            )
            Spacer(Modifier.height(8.dp))
            BilumeSkeleton(
                modifier = Modifier
                    .fillMaxWidth(0.6f)
                    .height(20.dp),
                shape = MaterialTheme.shapes.small,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
            ) {
                BilumeSkeleton(modifier = Modifier.size(40.dp), shape = CircleShape)
                BilumeSkeleton(
                    modifier = Modifier
                        .width(96.dp)
                        .height(14.dp),
                    shape = MaterialTheme.shapes.extraSmall,
                )
                Spacer(Modifier.weight(1f))
                BilumeSkeleton(
                    modifier = Modifier
                        .width(72.dp)
                        .height(32.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                )
            }
            Spacer(Modifier.height(16.dp))
            BilumeSkeleton(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp),
                shape = MaterialTheme.shapes.extraSmall,
            )
            Spacer(Modifier.height(8.dp))
            BilumeSkeleton(
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .height(14.dp),
                shape = MaterialTheme.shapes.extraSmall,
            )
        }
    }
}
