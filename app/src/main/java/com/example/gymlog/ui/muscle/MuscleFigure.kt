package com.example.gymlog.ui.muscle

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.gymlog.R
import com.example.gymlog.data.MuscleCatalog
import com.example.gymlog.data.MuscleHighlight
import com.example.gymlog.data.MuscleRole
import kotlinx.coroutines.launch

internal data class MuscleCallout(
    val regionId: String,
    val text: String,
    val onRight: Boolean,
)

private val frontCallouts = listOf(
    MuscleCallout("deltoid_anterior_l", "三角肌前束", onRight = false),
    MuscleCallout("deltoid_lateral_r", "三角肌中束", onRight = true),
    MuscleCallout("pectoralis_major_l", "胸大肌", onRight = false),
    MuscleCallout("biceps_brachii_l", "肱二头肌", onRight = false),
    MuscleCallout("rectus_abdominis", "腹直肌", onRight = false),
    MuscleCallout("external_oblique_r", "腹外斜肌", onRight = true),
    MuscleCallout("quadriceps_l", "股四头肌", onRight = false),
    MuscleCallout("gastrocnemius_r", "小腿三头肌", onRight = true),
)

private val backCallouts = listOf(
    MuscleCallout("trapezius", "斜方肌", onRight = false),
    MuscleCallout("deltoid_posterior_r", "三角肌后束", onRight = true),
    MuscleCallout("latissimus_dorsi_l", "背阔肌", onRight = false),
    MuscleCallout("rhomboids", "菱形肌", onRight = false),
    MuscleCallout("erector_spinae", "竖脊肌", onRight = false),
    MuscleCallout("triceps_brachii_r", "肱三头肌", onRight = true),
    MuscleCallout("gluteus_maximus_r", "臀大肌", onRight = true),
    MuscleCallout("hamstrings_l", "腘绳肌", onRight = false),
    MuscleCallout("gastrocnemius_l", "小腿三头肌", onRight = false),
)

/** 一次规划出的整张热力图标注：同一个肌群只会出现在正/背其中一边。 */
internal data class MuscleCalloutPlan(
    val front: List<MuscleCallout> = emptyList(),
    val back: List<MuscleCallout> = emptyList(),
)

/**
 * 热力图的动态标注：只按当前已着色的肌群生成，整张图里一个肌群只标一次。
 * 显示面按现有遮罩可见面 + 解剖位置偏好决定；数量过多时按传入的训练优先级截断。
 */
internal object MuscleHeatCallouts {
    /** 两面都能看到时，这些肌群优先在正面标注（区域清晰、空间更足）。 */
    private val frontPreferred = setOf(
        "deltoid_lateral",
        "external_oblique",
        "adductors",
        "forearm",
    )

    /** 两面都能看到时，这些肌群优先在背面标注。 */
    private val backPreferred = setOf(
        "trapezius",
        "triceps_brachii",
        "gluteus_medius",
        "gastrocnemius",
    )

    /** 同一面内文字放左还是放右，跟随遮罩的实际侧别。 */
    private val rightSide = setOf(
        "deltoid_lateral",
        "deltoid_posterior",
        "triceps_brachii",
        "forearm",
        "external_oblique",
        "gluteus_maximus",
        "adductors",
        "gastrocnemius",
    )

    const val MAX_LABELS = 10
    private const val MAX_PER_SIDE = 5

    fun plan(
        muscleIds: Set<String>,
        /** 训练量/频率从高到低的肌群 id；不传时按集合顺序。 */
        priority: List<String> = emptyList(),
    ): MuscleCalloutPlan {
        val specs = MuscleMaskCatalog.specs.associateBy { it.muscleId }
        val ordered = LinkedHashSet<String>().apply {
            priority.forEach { if (it in muscleIds) add(it) }
            addAll(muscleIds)
        }
        val front = mutableListOf<MuscleCallout>()
        val back = mutableListOf<MuscleCallout>()
        ordered.forEach { id ->
            if (front.size + back.size >= MAX_LABELS) return@forEach
            val spec = specs[id] ?: return@forEach
            val name = MuscleCatalog.find(id)?.nameZh ?: return@forEach
            val canFront = spec.front && front.size < MAX_PER_SIDE
            val canBack = spec.back && back.size < MAX_PER_SIDE
            if (!canFront && !canBack) return@forEach
            val preferFront = id in frontPreferred || (spec.front && !spec.back)
            val preferBack = id in backPreferred || (spec.back && !spec.front)
            val useFront = when {
                preferFront && canFront -> true
                preferBack && canBack -> false
                canFront && !canBack -> true
                canBack && !canFront -> false
                else -> id in frontPreferred
            }
            // 背面名称不超过五块，统一放右侧，跟参考图一致；正面按解剖侧分配
            val onRight = !useFront || id in rightSide
            val regionIds = MuscleCatalog.find(id)?.paintRegionIds.orEmpty()
            val sided = if (onRight) "${id}_r" else "${id}_l"
            val regionId = when {
                sided in regionIds -> sided
                regionIds.isNotEmpty() -> regionIds.first()
                else -> id
            }
            if (useFront) front += MuscleCallout(regionId, name, onRight)
            else back += MuscleCallout(regionId, name, onRight)
        }
        return MuscleCalloutPlan(front, back)
    }

    fun forMuscles(
        muscleIds: Set<String>,
        front: Boolean,
        priority: List<String> = emptyList(),
    ): List<MuscleCallout> {
        val planned = plan(muscleIds, priority)
        return if (front) planned.front else planned.back
    }
}

@Composable
internal fun MuscleFigure(
    highlights: List<MuscleHighlight>,
    onRegionClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    sex: MuscleSex = MuscleSex.MALE,
    selectedRegionId: String? = null,
    boundedHeight: Dp? = null,
    showCallouts: Boolean = boundedHeight == null,
    /** 只绘制这些肌肉（无侧 muscleId）的标注；null = 全部标注。 */
    calloutRegionIds: Set<String>? = null,
    lockFront: Boolean = false,
    forcedFront: Boolean? = null,
    showSwitch: Boolean = true,
    switchBelow: Boolean = false,
    onViewSideChange: (Boolean) -> Unit = {},
    onBackgroundClick: () -> Unit = {},
    /** 非空时按肌群 id 上色，不再使用主练/次练的红。正面和背面共用这一份。 */
    heatColors: Map<String, Color>? = null,
    /** 非空时替代内置标注，用于热力图的动态肌群名称。 */
    calloutItems: List<MuscleCallout>? = null,
    /** 热力图标注统一用红色文字、红线和红点；null 时沿用内置配色。 */
    calloutColor: Color? = null,
    calloutTextSize: TextUnit = 11.sp,
    /** 非空时标注区按整宽 + 固定高度布局，给两侧文字留出稳定空间。 */
    fillWidthHeight: Dp? = null,
    /** 并排热力图用更窄的标注留白；null 走默认留白。 */
    labelInset: Float? = null,
    /** 源图裁剪窗口；热力图用 [HEATMAP_CROP] 去掉底图透明边，其它模式用整张图。 */
    imageCrop: FigureCrop = FigureCrop.FULL,
) {
    var showFront by remember(forcedFront) { mutableStateOf(forcedFront ?: true) }
    val palette = rememberMusclePalette()
    val context = LocalContext.current
    val loader = MuscleAssetCache.forSex(sex)
    val assets by loader.assets.collectAsStateWithLifecycle()
    val loading by loader.loading.collectAsStateWithLifecycle()
    val loadErrors by loader.errors.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val frontLabel = stringResource(R.string.muscle_front)
    val backLabel = stringResource(R.string.muscle_back)
    val frontShown = forcedFront ?: if (lockFront) true else showFront
    val displaySwitch = showSwitch && !lockFront && forcedFront == null
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val compact = maxWidth < 720.dp
        val switchVisible = displaySwitch && compact
        val switchSide: (Boolean) -> Unit = { front ->
            if (showFront != front) {
                showFront = front
                onViewSideChange(front)
            }
        }
        LaunchedEffect(context, sex, frontShown, compact, lockFront) {
            if (compact || lockFront) {
                loader.loadSide(context, frontShown)
            } else {
                loader.loadSide(context, front = true)
                loader.loadSide(context, front = false)
            }
        }
        val retryCurrent: () -> Unit = {
            scope.launch { loader.retry(context, frontShown) }
        }
        Column(
            modifier = Modifier.align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (compact) {
                if (switchVisible && !switchBelow) {
                    ViewSwitch(
                        frontSelected = frontShown,
                        frontLabel = frontLabel,
                        backLabel = backLabel,
                        below = false,
                        onFront = { switchSide(true) },
                        onBack = { switchSide(false) },
                    )
                }
                val side = if (frontShown) assets.front else assets.back
                if (side == null) {
                    AssetPlaceholder(
                        loading = loading,
                        error = loadErrors[frontShown],
                        onRetry = retryCurrent,
                        modifier = figureSize(boundedHeight, showCallouts, fillWidthHeight, labelInset, imageCrop),
                    )
                } else {
                    FigureCanvas(
                        image = side.base,
                        front = frontShown,
                        masks = side.masks,
                        callouts = if (showCallouts) {
                            if (frontShown) frontCallouts else backCallouts
                        } else {
                            emptyList()
                        },
                        calloutRegionIds = calloutRegionIds,
                        calloutItems = calloutItems,
                        calloutColor = calloutColor,
                        calloutTextSize = calloutTextSize,
                        labelInset = labelInset,
                        imageCrop = imageCrop,
                        highlights = highlights,
                        palette = palette,
                        selectedRegionId = selectedRegionId,
                        showCallouts = showCallouts,
                        onRegionClick = onRegionClick,
                        onBackgroundClick = onBackgroundClick,
                        heatColors = heatColors,
                        modifier = figureSize(boundedHeight, showCallouts, fillWidthHeight, labelInset, imageCrop),
                    )
                    if (side.masks == null) {
                        MaskLoadNotice(onRetry = retryCurrent)
                    }
                }
                if (switchVisible && switchBelow) {
                    ViewSwitch(
                        frontSelected = frontShown,
                        frontLabel = frontLabel,
                        backLabel = backLabel,
                        below = true,
                        onFront = { switchSide(true) },
                        onBack = { switchSide(false) },
                    )
                }
            } else if (lockFront) {
                val side = assets.front
                if (side == null) {
                    AssetPlaceholder(
                        loading = loading,
                        error = loadErrors[true],
                        onRetry = retryCurrent,
                        modifier = figureSize(boundedHeight, showCallouts, fillWidthHeight, labelInset, imageCrop),
                    )
                } else {
                    FigureCanvas(
                        image = side.base,
                        front = true,
                        masks = side.masks,
                        callouts = if (showCallouts) frontCallouts else emptyList(),
                        calloutRegionIds = calloutRegionIds,
                        calloutItems = calloutItems,
                        calloutColor = calloutColor,
                        calloutTextSize = calloutTextSize,
                        labelInset = labelInset,
                        imageCrop = imageCrop,
                        highlights = highlights,
                        palette = palette,
                        selectedRegionId = selectedRegionId,
                        showCallouts = showCallouts,
                        onRegionClick = onRegionClick,
                        onBackgroundClick = onBackgroundClick,
                        heatColors = heatColors,
                        modifier = figureSize(boundedHeight, showCallouts, fillWidthHeight, labelInset, imageCrop),
                    )
                    if (side.masks == null) {
                        MaskLoadNotice(onRetry = retryCurrent)
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WideSide(
                        side = assets.front,
                        front = true,
                        callouts = if (showCallouts) frontCallouts else emptyList(),
                        calloutRegionIds = calloutRegionIds,
                        calloutItems = calloutItems,
                        calloutColor = calloutColor,
                        calloutTextSize = calloutTextSize,
                        labelInset = labelInset,
                        imageCrop = imageCrop,
                        highlights = highlights,
                        palette = palette,
                        selectedRegionId = selectedRegionId,
                        showCallouts = showCallouts,
                        onRegionClick = onRegionClick,
                        onBackgroundClick = onBackgroundClick,
                        heatColors = heatColors,
                        modifier = Modifier.weight(1f).aspectRatio(canvasAspect(showCallouts)),
                        loading = loading,
                        error = loadErrors[true],
                        onRetry = { scope.launch { loader.retry(context, front = true) } },
                    )
                    WideSide(
                        side = assets.back,
                        front = false,
                        callouts = if (showCallouts) backCallouts else emptyList(),
                        calloutRegionIds = calloutRegionIds,
                        calloutItems = calloutItems,
                        calloutColor = calloutColor,
                        calloutTextSize = calloutTextSize,
                        labelInset = labelInset,
                        imageCrop = imageCrop,
                        highlights = highlights,
                        palette = palette,
                        selectedRegionId = selectedRegionId,
                        showCallouts = showCallouts,
                        onRegionClick = onRegionClick,
                        onBackgroundClick = onBackgroundClick,
                        heatColors = heatColors,
                        modifier = Modifier.weight(1f).aspectRatio(canvasAspect(showCallouts)),
                        loading = loading,
                        error = loadErrors[false],
                        onRetry = { scope.launch { loader.retry(context, front = false) } },
                    )
                }
                if (assets.front?.masks == null || assets.back?.masks == null) {
                    MaskLoadNotice(
                        onRetry = {
                            scope.launch {
                                loader.retry(context, front = true)
                                loader.retry(context, front = false)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun WideSide(
    side: MuscleSideAssets?,
    front: Boolean,
    callouts: List<MuscleCallout>,
    highlights: List<MuscleHighlight>,
    palette: MusclePalette,
    selectedRegionId: String?,
    showCallouts: Boolean,
    calloutRegionIds: Set<String>? = null,
    calloutItems: List<MuscleCallout>? = null,
    calloutColor: Color? = null,
    calloutTextSize: TextUnit = 11.sp,
    labelInset: Float? = null,
    imageCrop: FigureCrop = FigureCrop.FULL,
    onRegionClick: (String) -> Unit,
    onBackgroundClick: () -> Unit,
    heatColors: Map<String, Color>? = null,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    error: String? = null,
    onRetry: () -> Unit = {},
) {
    if (side == null) {
        AssetPlaceholder(
            loading = loading,
            error = error,
            onRetry = onRetry,
            modifier = modifier,
        )
    } else {
        FigureCanvas(
            image = side.base,
            front = front,
            masks = side.masks,
            callouts = callouts,
            calloutItems = calloutItems,
            calloutColor = calloutColor,
            calloutTextSize = calloutTextSize,
            labelInset = labelInset,
            imageCrop = imageCrop,
            highlights = highlights,
            palette = palette,
            selectedRegionId = selectedRegionId,
            showCallouts = showCallouts,
            onRegionClick = onRegionClick,
            onBackgroundClick = onBackgroundClick,
            heatColors = heatColors,
            modifier = modifier,
        )
    }
}

@Composable
private fun AssetPlaceholder(
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    modifier: Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (loading || error == null) {
                CircularProgressIndicator()
            } else {
                Text(
                    text = stringResource(R.string.muscle_figure_load_failed),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.muscle_figure_retry))
                }
            }
        }
    }
}

@Composable
private fun MaskLoadNotice(onRetry: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(R.string.muscle_masks_unavailable),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onRetry) {
            Text(stringResource(R.string.muscle_figure_retry))
        }
    }
}

private fun figureSize(
    boundedHeight: Dp?,
    callouts: Boolean,
    fillWidthHeight: Dp? = null,
    labelInset: Float? = null,
    imageCrop: FigureCrop = FigureCrop.FULL,
): Modifier {
    if (fillWidthHeight != null) {
        return Modifier.fillMaxWidth().height(fillWidthHeight)
    }
    val aspect = canvasAspect(callouts, labelInset, imageCrop)
    return if (boundedHeight != null) {
        Modifier.height(boundedHeight).aspectRatio(aspect, matchHeightConstraintsFirst = true)
    } else {
        Modifier.fillMaxWidth().aspectRatio(aspect)
    }
}

@Composable
private fun ViewSwitch(
    frontSelected: Boolean,
    frontLabel: String,
    backLabel: String,
    below: Boolean,
    onFront: () -> Unit,
    onBack: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.padding(top = if (below) 8.dp else 0.dp, bottom = if (below) 0.dp else 8.dp),
    ) {
        Row(modifier = Modifier.padding(4.dp)) {
            SwitchSegment(frontLabel, frontSelected, onFront)
            SwitchSegment(backLabel, !frontSelected, onBack)
        }
    }
}

@Composable
private fun SwitchSegment(text: String, selected: Boolean, onClick: () -> Unit) {
    // 选中态用主色实底，与全 App 的「选中=主色」语言保持一致（原来是 inverseSurface 黑底）
    val background = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    val foreground = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(onClick = onClick, shape = RoundedCornerShape(50), color = background) {
        Text(
            text = text,
            color = foreground,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            // 半宽卡片里空间有限：不换行，并收窄左右内边距，避免「背面」被挤成两行
            softWrap = false,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun FigureCanvas(
    image: ImageBitmap,
    front: Boolean,
    masks: MuscleMaskStore?,
    callouts: List<MuscleCallout>,
    highlights: List<MuscleHighlight>,
    palette: MusclePalette,
    selectedRegionId: String?,
    showCallouts: Boolean,
    /** 只绘制这些肌肉（无侧 muscleId）的标注；null = 全部标注。 */
    calloutRegionIds: Set<String>? = null,
    calloutItems: List<MuscleCallout>? = null,
    calloutColor: Color? = null,
    calloutTextSize: TextUnit = 11.sp,
    labelInset: Float? = null,
    imageCrop: FigureCrop = FigureCrop.FULL,
    onRegionClick: (String) -> Unit,
    onBackgroundClick: () -> Unit,
    heatColors: Map<String, Color>? = null,
    modifier: Modifier = Modifier,
) {
    val labelSize = calloutTextSize
    val layers = remember(highlights, heatColors) {
        if (heatColors == null) MuscleMaskCatalog.layers(highlights) else emptyList()
    }
    val selectedId = remember(selectedRegionId) { selectedRegionId?.let(::muscleKey) }
    val visibleCallouts = remember(callouts, calloutRegionIds, calloutItems) {
        when {
            calloutItems != null -> calloutItems
            calloutRegionIds == null -> callouts
            else -> callouts.filter { muscleKey(it.regionId) in calloutRegionIds }
        }
    }
    val preferredLayerIds = remember(layers, selectedId, heatColors, front) {
        if (heatColors != null) {
            val trained = heatColors.keys
            buildList {
                MuscleMaskCatalog.specs
                    .filter { MuscleMaskCatalog.visible(it.muscleId, front) }
                    .map { it.muscleId }
                    .sortedBy { if (it in trained) 1 else 0 }
                    .forEach { add(it) }
                if (selectedId != null && selectedId !in this) add(selectedId)
            }
        } else {
            buildList {
                layers.forEach { add(it.muscleId) }
                if (selectedId != null && selectedId !in this) add(selectedId)
            }
        }
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Surface(
            color = palette.backdrop,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            val interaction = if (masks != null) {
                Modifier.pointerInput(masks, front, showCallouts, visibleCallouts, preferredLayerIds, imageCrop) {
                    val textPx = labelSize.toPx()
                    detectTapGestures { offset ->
                        val frame = frameFor(size.width.toFloat(), size.height.toFloat(), showCallouts, labelInset, imageCrop)
                        val labelHit = placeCallouts(
                            visibleCallouts,
                            front,
                            masks,
                            frame,
                            size.width.toFloat(),
                            size.height.toFloat(),
                            textPx,
                            calloutColor != null,
                        ).firstOrNull { offset.hits(it) }
                        if (labelHit != null) {
                            onRegionClick(labelHit.regionId)
                            return@detectTapGestures
                        }
                        val source = frame.canvasToImage(offset.x, offset.y)
                        val hit = masks.hit(
                            imageX = source.x.toInt(),
                            imageY = source.y.toInt(),
                            preferredLayerIds = preferredLayerIds,
                        )
                        if (hit != null) onRegionClick(hit) else onBackgroundClick()
                    }
                }
            } else {
                Modifier
            }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .then(interaction),
            ) {
                val frame = frameFor(size.width, size.height, showCallouts, labelInset, imageCrop)
                val dst = IntOffset(frame.left, frame.top)
                val dstSize = IntSize(frame.width, frame.height)
                val src = IntOffset(frame.crop.left, frame.crop.top)
                val srcSize = IntSize(frame.crop.width, frame.crop.height)
                drawImage(
                    image = image,
                    srcOffset = src,
                    srcSize = srcSize,
                    dstOffset = dst,
                    dstSize = dstSize,
                    filterQuality = FilterQuality.High,
                )
                if (masks != null) {
                    // 始终淡画全部肌群轮廓：无高亮时剪影有分块感，有高亮时其余肌群不糊成一片
                    MuscleMaskCatalog.specs
                        .filter { MuscleMaskCatalog.visible(it.muscleId, front) }
                        .forEach { spec ->
                            drawMask(
                                masks = masks,
                                front = front,
                                muscleId = spec.muscleId,
                                color = palette.idle,
                                alpha = CONTOUR_ALPHA,
                                dst = dst,
                                dstSize = dstSize,
                                crop = imageCrop,
                            )
                        }
                    if (heatColors != null) {
                        heatColors.forEach { (muscleId, color) ->
                            if (!MuscleMaskCatalog.visible(muscleId, front)) return@forEach
                            drawMask(
                                masks = masks,
                                front = front,
                                muscleId = muscleId,
                                color = color,
                                alpha = 1f,
                                dst = dst,
                                dstSize = dstSize,
                                crop = imageCrop,
                            )
                        }
                    } else {
                        layers.forEach { layer ->
                            if (!MuscleMaskCatalog.visible(layer.muscleId, front)) return@forEach
                            drawMask(
                                masks = masks,
                                front = front,
                                muscleId = layer.muscleId,
                                color = if (layer.role == MuscleRole.PRIMARY) palette.primary else palette.secondary,
                                alpha = MuscleMaskCatalog.OVERLAY_ALPHA,
                                dst = dst,
                                dstSize = dstSize,
                                crop = imageCrop,
                            )
                        }
                    }
                    if (selectedId != null) {
                        drawMask(
                            masks = masks,
                            front = front,
                            muscleId = selectedId,
                            color = palette.selected,
                            alpha = SELECTED_ALPHA,
                            dst = dst,
                            dstSize = dstSize,
                            crop = imageCrop,
                        )
                    }
                    if (showCallouts) {
                        drawCallouts(
                            visibleCallouts,
                            front,
                            masks,
                            highlights,
                            palette,
                            selectedRegionId,
                            frame,
                            labelSize.toPx(),
                            calloutColor,
                            calloutColor != null,
                        )
                    }
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMask(
    masks: MuscleMaskStore?,
    front: Boolean,
    muscleId: String,
    color: Color,
    alpha: Float,
    dst: IntOffset,
    dstSize: IntSize,
    crop: FigureCrop = FigureCrop.FULL,
) {
    if (masks == null) return
    if (!MuscleMaskCatalog.visible(muscleId, front)) return
    val mask = masks.bitmap(muscleId)
    if (mask.opaqueCount == 0) return
    drawImage(
        image = mask.image,
        srcOffset = IntOffset(crop.left, crop.top),
        srcSize = IntSize(crop.width, crop.height),
        dstOffset = dst,
        dstSize = dstSize,
        filterQuality = FilterQuality.High,
        colorFilter = ColorFilter.tint(color.copy(alpha = alpha), BlendMode.SrcIn),
        blendMode = BlendMode.SrcAtop,
    )
}

private data class PlacedCallout(
    val regionId: String,
    val text: String,
    val onRight: Boolean,
    val textLeft: Float,
    val textTop: Float,
    val textRight: Float,
    val textBottom: Float,
    val anchor: Offset,
    val labelY: Float,
)

/**
 * 同一侧标注按肌肉纵向位置排序后依次下推；空间不足时整体上移并压缩间距，
 * 保证文字既不被裁切也不互相重叠。
 */
internal fun spacedLabelY(values: List<Float>, minGap: Float, maxY: Float): List<Float> {
    if (values.isEmpty()) return emptyList()
    val first = minGap
    val safeMax = maxOf(maxY, first)
    val gap = if (values.size > 1) minOf(minGap, (safeMax - first) / (values.size - 1)) else 0f
    val result = FloatArray(values.size)
    result[0] = values[0].coerceIn(first, safeMax)
    for (i in 1..result.lastIndex) {
        result[i] = maxOf(values[i], result[i - 1] + gap)
    }
    val overflow = result.last() - safeMax
    if (overflow > 0f) {
        for (i in result.indices) result[i] -= overflow
    }
    for (i in result.indices) {
        result[i] = maxOf(result[i], first + i * gap)
    }
    return result.toList()
}

private fun placeCallouts(
    callouts: List<MuscleCallout>,
    front: Boolean,
    masks: MuscleMaskStore,
    frame: FigureFrame,
    canvasWidth: Float,
    canvasHeight: Float,
    textSize: Float,
    shortLeaders: Boolean = false,
): List<PlacedCallout> {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.textSize = textSize }
    val minGap = textSize * 1.7f
    val maxY = canvasHeight - textSize * 0.45f
    val ordered = callouts.mapNotNull { callout ->
        val anchor = anchorFor(masks, front, callout.regionId, callout.onRight) ?: return@mapNotNull null
        callout to frame.imageToCanvas(anchor.x, anchor.y)
    }.sortedBy { it.second.y }
    val leftIndexes = ordered.mapIndexedNotNull { index, item ->
        index.takeIf { !item.first.onRight }
    }
    val rightIndexes = ordered.mapIndexedNotNull { index, item ->
        index.takeIf { item.first.onRight }
    }
    // 肩颈附近的文字上移一点，避免压在三角肌/斜方肌的关键区域上
    val upperBand = frame.top + frame.height * 0.28f
    fun labelAnchorY(index: Int): Float {
        val y = ordered[index].second.y
        return if (shortLeaders && y < upperBand) y - textSize * 1.3f else y
    }
    val labelY = mutableMapOf<Int, Float>()
    leftIndexes.zip(spacedLabelY(leftIndexes.map(::labelAnchorY), minGap, maxY))
        .forEach { (index, y) -> labelY[index] = y }
    rightIndexes.zip(spacedLabelY(rightIndexes.map(::labelAnchorY), minGap, maxY))
        .forEach { (index, y) -> labelY[index] = y }
    return ordered.mapIndexed { index, (callout, muscle) ->
        val y = labelY.getValue(index)
        val textWidth = paint.measureText(callout.text)
        val margin = 6f
        val textX = if (shortLeaders) {
            // 热力图：文字贴近肌肉，但仍留在人体轮廓外侧一点，不压住中心区域
            val gap = textSize * 0.55f
            val bodyEdge = if (callout.onRight) {
                frame.left + frame.width * 0.96f
            } else {
                frame.left + frame.width * 0.04f
            }
            if (callout.onRight) {
                maxOf(muscle.x + gap, bodyEdge)
                    .coerceAtMost(canvasWidth - margin - textWidth)
            } else {
                minOf(muscle.x - gap - textWidth, bodyEdge - textWidth)
                    .coerceAtLeast(margin)
            }
        } else if (callout.onRight) {
            canvasWidth - margin - textWidth
        } else {
            margin
        }
        PlacedCallout(
            regionId = callout.regionId,
            text = callout.text,
            onRight = callout.onRight,
            textLeft = textX,
            textTop = y - textSize,
            textRight = textX + textWidth,
            textBottom = y + textSize * 0.45f,
            anchor = muscle,
            labelY = y,
        )
    }
}

private fun Offset.hits(callout: PlacedCallout): Boolean {
    val pad = 18f
    return x in (callout.textLeft - pad)..(callout.textRight + pad) &&
        y in (callout.textTop - pad)..(callout.textBottom + pad)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCallouts(
    callouts: List<MuscleCallout>,
    front: Boolean,
    masks: MuscleMaskStore,
    highlights: List<MuscleHighlight>,
    palette: MusclePalette,
    selectedRegionId: String?,
    frame: FigureFrame,
    textSize: Float,
    calloutColor: Color? = null,
    shortLeaders: Boolean = false,
) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = textSize
        typeface = android.graphics.Typeface.DEFAULT
    }
    placeCallouts(
        callouts,
        front,
        masks,
        frame,
        size.width,
        size.height,
        textSize,
        shortLeaders,
    ).forEach { callout ->
        val active = sameMuscle(callout.regionId, selectedRegionId)
        val tint = calloutColor ?: (if (active) palette.selected else palette.label)
        paint.color = tint.toArgb()
        val dot = calloutColor ?: when {
            active -> palette.selected
            else -> when (MuscleMaskCatalog.roleFor(callout.regionId, highlights)) {
                MuscleRole.PRIMARY -> palette.primary
                MuscleRole.SECONDARY -> palette.secondary
                null -> palette.idle
            }
        }
        if (shortLeaders) {
            // 极短、很淡的辅助线；不画横贯整个人体的长引线
            val from = if (callout.onRight) {
                Offset(callout.textLeft - 3f, callout.labelY)
            } else {
                Offset(callout.textRight + 3f, callout.labelY)
            }
            if ((from - callout.anchor).getDistance() > 4f) {
                drawLine(
                    tint.copy(alpha = tint.alpha * 0.4f),
                    from,
                    callout.anchor,
                    strokeWidth = 0.8.dp.toPx(),
                )
            }
            drawCircle(dot, radius = 2.dp.toPx(), center = callout.anchor)
        } else {
            val lineX = if (callout.onRight) callout.textLeft - 8f else callout.textRight + 8f
            val stroke = 1.6.dp.toPx()
            drawLine(calloutColor ?: palette.leader, Offset(lineX, callout.labelY), callout.anchor, strokeWidth = stroke)
            drawCircle(dot, radius = if (calloutColor != null) 2.5.dp.toPx() else 3.dp.toPx(), center = callout.anchor)
        }
        drawContext.canvas.nativeCanvas.drawText(
            callout.text,
            callout.textLeft,
            callout.labelY + textSize * 0.35f,
            paint,
        )
    }
}

private fun anchorFor(
    masks: MuscleMaskStore,
    front: Boolean,
    regionId: String,
    onRight: Boolean,
): Offset? {
    val muscleId = regionId.removeSuffix("_l").removeSuffix("_r")
    val spec = MuscleMaskCatalog.spec(muscleId) ?: return null
    if (!MuscleMaskCatalog.visible(muscleId, front)) return null
    val mask = masks.bitmap(muscleId)
    if (mask.opaqueCount == 0) return null
    return when {
        regionId.endsWith("_l") -> {
            val x = mask.leftCenterX ?: return null
            val y = mask.leftCenterY ?: return null
            Offset(x, y)
        }
        regionId.endsWith("_r") -> {
            val x = mask.rightCenterX ?: return null
            val y = mask.rightCenterY ?: return null
            Offset(x, y)
        }
        else -> {
            // 小腿三头肌这类双侧合成遮罩没有 _l/_r 区域，中心点会落在两条腿之间；
            // 按标注所在侧取对应那半边的中心，圆点才会落在真实肌肉上。
            val side = if (onRight) {
                mask.rightCenterX to mask.rightCenterY
            } else {
                mask.leftCenterX to mask.leftCenterY
            }
            val x = side.first
            val y = side.second
            if (x != null && y != null) Offset(x, y) else Offset(mask.centerX, mask.centerY)
        }
    }
}

private fun sameMuscle(regionId: String, selectedRegionId: String?): Boolean {
    if (selectedRegionId == null) return false
    return muscleKey(regionId) == muscleKey(selectedRegionId)
}

internal fun muscleKey(regionId: String): String {
    return regionId.removeSuffix("_l").removeSuffix("_r")
}

private const val SELECTED_ALPHA = 0.28f

/** 空态肌群轮廓的透明度：刚好能看出分界又不喧宾夺主。 */
private const val CONTOUR_ALPHA = 0.16f
