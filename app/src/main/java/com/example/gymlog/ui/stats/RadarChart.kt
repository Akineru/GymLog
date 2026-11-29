package com.example.gymlog.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.gymlog.R
import com.example.gymlog.data.RadarAxis
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** 真实数值区半径占画布半宽的比例。 */
private const val RADIUS_RATIO = 0.72f

/** 维度文字距中心的倍数（相对 [RADIUS_RATIO] 的半径）。 */
private const val LABEL_RATIO = 1.14f

/** 点击维度后浮层中心落在轴上的位置（相对半径）。 */
private const val TIP_RATIO = 0.4f

/** 网格圈数：4 圈即 25% / 50% / 75% / 100%，只画线不标数字。 */
private const val GRID_LEVELS = 4

/**
 * 六维力量雷达图：当前周期（实色）与可选的上一周期（描边）。
 *
 * 半径一律是 0%～100% 的比例刻度（见 [RadarAxis]），点击某个维度会弹出该维度的实际数值。
 */
@Composable
fun RadarChart(
    axes: List<RadarAxis>,
    showPrevious: Boolean,
    modifier: Modifier = Modifier,
    currentColor: Color = MaterialTheme.colorScheme.primary,
    previousColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    valueText: (Double) -> String = { it.toString() },
) {
    if (axes.isEmpty()) return
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val measurer = rememberTextMeasurer()
    val labels = axes.map { it.dimension.labelZh }
    val density = LocalDensity.current
    var chartSize by remember { mutableStateOf(IntSize.Zero) }
    var selected by remember(axes) { mutableStateOf<Int?>(null) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { chartSize = it },
        ) {
            val radius = size.minDimension / 2f * RADIUS_RATIO
            val center = Offset(size.width / 2f, size.height / 2f)
            val count = axes.size

            val gridColor = previousColor.copy(alpha = 0.18f)
            for (level in 1..GRID_LEVELS) {
                val r = radius * level / GRID_LEVELS
                drawPath(polygon(center, r, count), color = gridColor, style = Stroke(width = 1.dp.toPx()))
            }
            for (index in 0 until count) {
                drawLine(
                    color = gridColor,
                    start = center,
                    end = vertex(center, radius, index, count),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            if (showPrevious) {
                drawSeries(
                    center = center,
                    radius = radius,
                    count = count,
                    ratios = axes.map { it.previousRatio },
                    fill = previousColor.copy(alpha = 0.10f),
                    stroke = previousColor.copy(alpha = 0.55f),
                )
            }
            drawSeries(
                center = center,
                radius = radius,
                count = count,
                ratios = axes.map { it.currentRatio },
                fill = currentColor.copy(alpha = 0.22f),
                stroke = currentColor,
            )

            for (index in labels.indices) {
                val anchor = vertex(center, radius * LABEL_RATIO, index, count)
                val text = measurer.measure(labels[index], labelStyle)
                drawText(
                    textLayoutResult = text,
                    topLeft = Offset(
                        anchor.x - text.size.width / 2f,
                        anchor.y - text.size.height / 2f,
                    ),
                )
            }
        }

        // 维度点击热区：每个维度一个透明的可点区域，盖在它的标签上
        val hitSize = 64.dp
        axes.indices.forEach { index ->
            Box(
                modifier = Modifier
                    .offset {
                        val center = Offset(chartSize.width / 2f, chartSize.height / 2f)
                        val radius = min(chartSize.width, chartSize.height) / 2f * RADIUS_RATIO
                        val anchor = vertex(center, radius * LABEL_RATIO, index, axes.size)
                        val half = hitSize.toPx() / 2f
                        IntOffset((anchor.x - half).roundToInt(), (anchor.y - half).roundToInt())
                    }
                    .size(hitSize)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        selected = if (selected == index) null else index
                    },
            )
        }

        val index = selected
        if (index != null && chartSize != IntSize.Zero) {
            val radius = min(chartSize.width, chartSize.height) / 2f * RADIUS_RATIO
            val center = Offset(chartSize.width / 2f, chartSize.height / 2f)
            // 放在轴线上靠内一半的位置，不压到周围的维度文字
            val anchor = vertex(center, radius * TIP_RATIO, index, axes.size)
            val tipWidth = with(density) { 96.dp.toPx() }
            val tipHeight = with(density) { 60.dp.toPx() }
            val x = (anchor.x - tipWidth / 2f)
                .coerceIn(0f, (chartSize.width - tipWidth).coerceAtLeast(0f))
            val y = (anchor.y - tipHeight / 2f)
                .coerceIn(0f, (chartSize.height - tipHeight).coerceAtLeast(0f))
            Surface(
                modifier = Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 2.dp,
                shadowElevation = 6.dp,
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(
                        text = labels[index],
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.radar_current) + " " +
                            valueText(axes[index].currentValue),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (showPrevious) {
                        Text(
                            text = stringResource(R.string.radar_previous) + " " +
                                valueText(axes[index].previousValue),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 图例：所有时间不显示上一期。 */
@Composable
fun RadarLegend(
    showPrevious: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LegendDot(MaterialTheme.colorScheme.primary)
        Text(
            text = stringResource(R.string.radar_current),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (showPrevious) {
            LegendDot(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
            Text(
                text = stringResource(R.string.radar_previous),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color) {
    Box(
        modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color),
    )
}

private fun DrawScope.drawSeries(
    center: Offset,
    radius: Float,
    count: Int,
    ratios: List<Float>,
    fill: Color,
    stroke: Color,
) {
    val path = polygon(center, radius, count, ratios)
    drawPath(path, color = fill)
    drawPath(path, color = stroke, style = Stroke(width = 2.dp.toPx()))
}

private fun polygon(
    center: Offset,
    radius: Float,
    count: Int,
    ratios: List<Float> = List(count) { 1f },
): Path {
    val path = Path()
    for (index in 0 until count) {
        val ratio = ratios.getOrElse(index) { 0f }.coerceIn(0f, 1f)
        val point = vertex(center, radius * ratio, index, count)
        if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
    }
    path.close()
    return path
}

private fun vertex(center: Offset, radius: Float, index: Int, count: Int): Offset {
    val angle = -PI / 2 + 2 * PI * index / count
    return Offset(
        x = center.x + radius * cos(angle).toFloat(),
        y = center.y + radius * sin(angle).toFloat(),
    )
}
