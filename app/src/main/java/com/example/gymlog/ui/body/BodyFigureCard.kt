package com.example.gymlog.ui.body

import com.example.gymlog.ui.theme.ceramicSurface
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.gymlog.R
import com.example.gymlog.data.BodyGirths
import com.example.gymlog.data.MuscleCatalog
import com.example.gymlog.data.MuscleHeatRange
import com.example.gymlog.data.girths
import com.example.gymlog.ui.muscle.GirthCalloutOverlay
import com.example.gymlog.ui.muscle.FigureCrop
import com.example.gymlog.ui.muscle.HEATMAP_CROP
import com.example.gymlog.ui.muscle.MuscleFigure
import com.example.gymlog.ui.muscle.MuscleHeatCallouts
import com.example.gymlog.ui.muscle.muscleKey
import com.example.gymlog.ui.muscle.rememberMuscleSex
import com.example.gymlog.ui.progress.HeatRangeSwitch
import com.example.gymlog.ui.progress.MuscleHeatSheet
import com.example.gymlog.ui.progress.MuscleHeatUiState
import com.example.gymlog.ui.progress.heatColor
import com.example.gymlog.ui.progress.recoveryColor
import com.example.gymlog.ui.theme.LocalGymLogDarkTheme
import com.example.gymlog.ui.theme.dashboardCardShape
import java.time.format.DateTimeFormatter

private enum class FigureMode {
    BODY,
    MUSCLE,
}

private val FigureHeight = 460.dp

private val heatDayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

@Composable
fun BodyFigureCard(
    state: BodyRecordUiState,
    heat: MuscleHeatUiState,
    onHeatRange: (MuscleHeatRange) -> Unit,
    onEditGirths: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var mode by remember { mutableStateOf(FigureMode.BODY) }
    var selectedMuscleId by remember { mutableStateOf<String?>(null) }
    // 正/背切换提到卡片右上角的小圆圈，状态放在这里
    var muscleFront by remember { mutableStateOf(true) }
    LaunchedEffect(heat.range) { selectedMuscleId = null }
    val girths = state.history.firstOrNull()?.girths() ?: BodyGirths()
    val showMuscle = mode == FigureMode.MUSCLE
    val dark = LocalGymLogDarkTheme.current
    val recoveryMode = heat.range == MuscleHeatRange.RECOVERY
    val heatColors = remember(heat.stats, heat.recovery, recoveryMode, dark) {
        if (recoveryMode) {
            heat.recovery.map { (id, info) -> id to recoveryColor(info.state, dark) }.toMap()
        } else {
            heat.stats.mapNotNull { (id, stat) ->
                heatColor(stat.level, dark)?.let { id to it }
            }.toMap()
        }
    }
    val heatLabelPriority = remember(heat.stats) {
        heat.stats.values
            .sortedByDescending { it.score }
            .map { it.muscleId }
    }
    val heatCallouts = remember(heatColors, heatLabelPriority, muscleFront) {
        MuscleHeatCallouts.forMuscles(heatColors.keys, front = muscleFront, priority = heatLabelPriority)
    }
    val heatLabelColor = if (dark) Color(0xFFFFB4AB) else Color(0xFFB42318)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .ceramicSurface(dashboardCardShape()),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                FilterChip(
                    selected = !showMuscle,
                    onClick = {
                        mode = FigureMode.BODY
                        selectedMuscleId = null
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.girth_mode_body),
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
                FilterChip(
                    selected = showMuscle,
                    onClick = {
                        mode = FigureMode.MUSCLE
                        selectedMuscleId = null
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.girth_mode_muscle),
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
                Spacer(modifier = Modifier.weight(1f))
                // 热力图模式切正/背看不出围度，围度模式才需要那支笔
                if (showMuscle) {
                    SideToggleCircle(
                        front = muscleFront,
                        onToggle = {
                            muscleFront = !muscleFront
                            selectedMuscleId = null
                        },
                    )
                } else {
                    IconButton(
                        onClick = onEditGirths,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.girth_edit),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                MuscleFigure(
                    highlights = emptyList(),
                    sex = rememberMuscleSex(),
                    onRegionClick = {
                        if (showMuscle) selectedMuscleId = muscleKey(it)
                    },
                    // 热力图按肌群 id 着色，名称只取当前着色数据；围度模式维持原样
                    boundedHeight = if (showMuscle) null else FigureHeight,
                    showCallouts = showMuscle,
                    calloutItems = if (showMuscle) heatCallouts else null,
                    calloutColor = if (showMuscle) heatLabelColor else null,
                    calloutTextSize = 9.sp,
                    fillWidthHeight = if (showMuscle) 360.dp else null,
                    imageCrop = if (showMuscle) HEATMAP_CROP else FigureCrop.FULL,
                    lockFront = !showMuscle,
                    // 正/背改成卡片右上角的小圆圈，图内不再画切换条
                    showSwitch = false,
                    forcedFront = if (showMuscle) muscleFront else null,
                    onBackgroundClick = { selectedMuscleId = null },
                    heatColors = if (showMuscle) heatColors else null,
                )
                if (!showMuscle) {
                    GirthCalloutOverlay(
                        girths = girths,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            if (showMuscle) {
                HeatRangeSwitch(selected = heat.range, onRange = onHeatRange)
                Text(
                    text = if (recoveryMode) {
                        stringResource(
                            R.string.muscle_heat_recovery_asof,
                            heat.end.format(heatDayFormat),
                        )
                    } else {
                        stringResource(
                            R.string.muscle_heat_range,
                            heat.start.format(heatDayFormat),
                            heat.end.format(heatDayFormat),
                        )
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    val muscle = selectedMuscleId
        ?.takeIf { showMuscle }
        ?.let { MuscleCatalog.find(it) }
    if (muscle != null) {
        MuscleHeatSheet(
            name = muscle.nameZh,
            range = heat.range,
            stat = heat.stats[muscle.id],
            recovery = heat.recovery[muscle.id],
            onDismiss = { selectedMuscleId = null },
        )
    }
}

/** 卡片右上角的正/背切换：32dp 小圆圈，点一下换一面。 */
@Composable
private fun SideToggleCircle(
    front: Boolean,
    onToggle: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(
                    if (front) R.string.muscle_side_front_short else R.string.muscle_side_back_short,
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
