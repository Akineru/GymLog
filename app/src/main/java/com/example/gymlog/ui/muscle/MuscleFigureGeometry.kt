package com.example.gymlog.ui.muscle

import androidx.compose.ui.geometry.Offset
import kotlin.math.min

/**
 * 源图坐标窗口。底图和遮罩都是 1024x1536，但四周有透明留白。
 * 热力图用 [HEATMAP_CROP] 去掉这些留白，所有绘制/命中/标注共用同一个 frame 换算。
 */
internal data class FigureCrop(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
) {
    companion object {
        val FULL = FigureCrop(0, 0, MuscleMaskCatalog.WIDTH, MuscleMaskCatalog.HEIGHT)
    }
}

/** 覆盖男女正/背面底图与全部遮罩的内容边界，再留几像素缓冲。 */
internal val HEATMAP_CROP = FigureCrop(left = 190, top = 55, width = 644, height = 1395)

/**
 * Shared source-to-canvas geometry for the base figure, every mask, hit testing
 * and the girth callouts. All image coordinates use the 1024x1536 asset canvas.
 */
internal data class FigureFrame(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val crop: FigureCrop = FigureCrop.FULL,
) {
    fun imageToCanvas(imageX: Float, imageY: Float): Offset {
        return Offset(
            x = left + (imageX - crop.left) / crop.width * width,
            y = top + (imageY - crop.top) / crop.height * height,
        )
    }

    fun canvasToImage(canvasX: Float, canvasY: Float): Offset {
        return Offset(
            x = crop.left + (canvasX - left) / width * crop.width,
            y = crop.top + (canvasY - top) / height * crop.height,
        )
    }
}

private const val LABEL_INSET = 0.16f

/** 并排热力图每侧只有半张卡片宽，收窄标注留白以保持人体图高度。 */
internal const val COMPACT_LABEL_INSET = 0.10f

private fun insetFor(callouts: Boolean, labelInset: Float?): Float =
    labelInset ?: if (callouts) LABEL_INSET else 0.02f

internal fun canvasAspect(
    callouts: Boolean,
    labelInset: Float? = null,
    crop: FigureCrop = FigureCrop.FULL,
): Float {
    val inset = insetFor(callouts, labelInset)
    val imageAspect = crop.width.toFloat() / crop.height
    return imageAspect / (1f - inset * 2f)
}

internal fun frameFor(
    width: Float,
    height: Float,
    callouts: Boolean,
    labelInset: Float? = null,
    crop: FigureCrop = FigureCrop.FULL,
): FigureFrame {
    val inset = insetFor(callouts, labelInset)
    val availW = width * (1f - inset * 2f)
    val scale = min(
        availW / crop.width,
        height / crop.height,
    )
    val dstW = (crop.width * scale).toInt().coerceAtLeast(1)
    val dstH = (crop.height * scale).toInt().coerceAtLeast(1)
    return FigureFrame(
        left = ((width - dstW) / 2f).toInt(),
        top = ((height - dstH) / 2f).toInt(),
        width = dstW,
        height = dstH,
        crop = crop,
    )
}
