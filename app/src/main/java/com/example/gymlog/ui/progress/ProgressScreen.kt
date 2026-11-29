package com.example.gymlog.ui.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.gymlog.R
import com.example.gymlog.data.BodyMeasurementEntity
import com.example.gymlog.data.RadarMetric
import com.example.gymlog.data.RadarStatsLogic
import com.example.gymlog.data.SessionDetail
import com.example.gymlog.data.StatsRange
import com.example.gymlog.ui.settings.SettingsTopBarAction
import com.example.gymlog.ui.stats.RadarChart
import com.example.gymlog.ui.stats.RadarLegend
import com.example.gymlog.ui.theme.GymLogCard
import com.example.gymlog.ui.theme.GymLogSpacing
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressScreen(
    sessions: List<SessionDetail>,
    measurements: List<BodyMeasurementEntity>,
    onOpenTrainingTrend: () -> Unit,
    onOpenBodyTrend: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var rangeOrdinal by rememberSaveable { mutableIntStateOf(StatsRange.DAYS_7.ordinal) }
    var metricOrdinal by rememberSaveable { mutableIntStateOf(RadarMetric.SETS.ordinal) }
    var rangeExpanded by remember { mutableStateOf(false) }
    var metricExpanded by remember { mutableStateOf(false) }
    val range = StatsRange.entries[rangeOrdinal]
    val metric = RadarMetric.entries[metricOrdinal]
    val today = LocalDate.now()

    val selection = remember(sessions, range, today) {
        RadarStatsLogic.rangeFor(range, today, sessions)
    }
    val showPrevious = selection.previous != null
    val axes = remember(sessions, selection, metric, measurements) {
        RadarStatsLogic.axes(sessions, selection, metric, measurements)
    }
    val summary = remember(sessions, selection, measurements) {
        RadarStatsLogic.summarize(sessions, selection.current, measurements)
    }
    val previousSummary = remember(sessions, selection, measurements) {
        selection.previous?.let { RadarStatsLogic.summarize(sessions, it, measurements) }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_progress)) },
                actions = { SettingsTopBarAction(onOpenSettings) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                GymLogCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GymLogSpacing.md),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.stats_radar_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            // 时间段夹在标题和筛选口径中间，占满剩余宽度并居中
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(modifier = Modifier.fillMaxWidth(0.86f)) {
                                    FilterChip(
                                        text = range.labelZh,
                                        selected = true,
                                        expanded = rangeExpanded,
                                        onClick = { rangeExpanded = true },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    DropdownMenu(
                                        expanded = rangeExpanded,
                                        onDismissRequest = { rangeExpanded = false },
                                    ) {
                                        StatsRange.entries.forEach { option ->
                                            DropdownMenuItem(
                                                text = { Text(option.labelZh) },
                                                onClick = {
                                                    rangeOrdinal = option.ordinal
                                                    rangeExpanded = false
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            Box {
                                FilterChip(
                                    text = metric.labelZh,
                                    selected = true,
                                    expanded = metricExpanded,
                                    onClick = { metricExpanded = true },
                                )
                                DropdownMenu(
                                    expanded = metricExpanded,
                                    onDismissRequest = { metricExpanded = false },
                                ) {
                                    RadarMetric.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option.labelZh) },
                                            onClick = {
                                                metricOrdinal = option.ordinal
                                                metricExpanded = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        RadarChart(
                            axes = axes,
                            showPrevious = showPrevious,
                            valueText = { radarValueText(metric, it) },
                        )
                        RadarLegend(showPrevious = showPrevious)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SummaryMetric(
                        label = stringResource(R.string.stats_summary_training),
                        value = stringResource(R.string.stats_count_times, summary.trainingCount),
                        delta = deltaText(summary.trainingCount.toDouble(), previousSummary?.trainingCount?.toDouble()) { compactCount(it.toLong()) },
                        modifier = Modifier.weight(1f),
                    )
                    SummaryMetric(
                        label = stringResource(R.string.stats_metric_sets),
                        value = stringResource(R.string.stats_count_sets, summary.setCount),
                        delta = deltaText(summary.setCount.toDouble(), previousSummary?.setCount?.toDouble()) { compactCount(it.toLong()) },
                        modifier = Modifier.weight(1f),
                    )
                    SummaryMetric(
                        label = stringResource(R.string.stats_metric_volume),
                        value = compactVolume(summary.volumeKg),
                        delta = deltaText(summary.volumeKg, previousSummary?.volumeKg) { compactVolume(it) },
                        modifier = Modifier.weight(1f),
                    )
                    SummaryMetric(
                        label = stringResource(R.string.stats_metric_duration),
                        value = stringResource(R.string.stats_minutes, (summary.durationMillis / 60_000L).toInt()),
                        delta = deltaText(summary.durationMillis.toDouble(), previousSummary?.durationMillis?.toDouble()) { compactCount((it / 60_000L).toLong()) + "分" },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            item {
                ProgressRow(
                    title = stringResource(R.string.stats_training_title),
                    icon = Icons.AutoMirrored.Filled.TrendingUp,
                    onClick = onOpenTrainingTrend,
                )
            }
            item {
                ProgressRow(
                    title = stringResource(R.string.stats_body_title),
                    icon = Icons.Filled.Accessibility,
                    onClick = onOpenBodyTrend,
                )
            }
        }
    }
}

@Composable
private fun FilterChip(
    text: String,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(text = text, style = MaterialTheme.typography.labelLarge)
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer { rotationZ = if (expanded) 180f else 0f },
            )
        }
    }
}

/** 变化量：文字 + 方向，方向决定颜色（上升绿、下降红）。 */
private data class StatDelta(val text: String, val rising: Boolean)

@Composable
private fun SummaryMetric(
    label: String,
    value: String,
    delta: StatDelta?,
    modifier: Modifier = Modifier,
) {
    GymLogCard(modifier = modifier) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            // 变化值单独占一行，窄屏下不再和标题抢宽度
            Text(
                text = delta?.text.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    delta == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    delta.rising -> if (isSystemInDarkTheme()) Color(0xFFA5D6A7) else Color(0xFF2E7D32)
                    else -> if (isSystemInDarkTheme()) Color(0xFFEF9A9A) else Color(0xFFC62828)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun deltaText(
    current: Double,
    previous: Double?,
    format: (Double) -> String,
): StatDelta? {
    if (previous == null) return null
    val diff = current - previous
    if (abs(diff) < 0.05) return null
    val rising = diff > 0
    val arrow = if (rising) "↑" else "↓"
    return StatDelta(arrow + format(abs(diff)), rising)
}

private fun compactCount(value: Long): String = value.toString()

/** 雷达图上点击维度时显示的实际数值，单位跟随当前口径。 */
private fun radarValueText(metric: RadarMetric, value: Double): String = when (metric) {
    RadarMetric.SETS -> "${value.toInt()} 组"
    RadarMetric.VOLUME -> compactVolume(value)
    RadarMetric.DURATION -> "${(value / 60_000.0).toInt()} 分钟"
}

private fun compactVolume(kg: Double): String {
    return if (kg >= 10_000.0) {
        String.format(Locale.US, "%.1fk kg", kg / 1000.0)
    } else {
        String.format(Locale.US, "%.0f kg", kg)
    }
}

@Composable
private fun ProgressRow(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    GymLogCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GymLogSpacing.md, vertical = GymLogSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = GymLogSpacing.sm),
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
