package com.example.gymlog

import com.example.gymlog.ui.muscle.COMPACT_LABEL_INSET
import com.example.gymlog.ui.muscle.HEATMAP_CROP
import com.example.gymlog.ui.muscle.MuscleHeatCallouts
import com.example.gymlog.ui.muscle.MuscleMaskCatalog
import com.example.gymlog.ui.muscle.canvasAspect
import com.example.gymlog.ui.muscle.frameFor
import com.example.gymlog.ui.muscle.spacedLabelY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MuscleFigureGeometryTest {
    @Test
    fun frameKeepsTheSourceAspectAndStaysInsideTheCanvas() {
        val frame = frameFor(width = 360f, height = 460f, callouts = false)

        assertTrue(frame.left >= 0)
        assertTrue(frame.top >= 0)
        assertTrue(frame.left + frame.width <= 360)
        assertTrue(frame.top + frame.height <= 460)
        assertEquals(
            1024f / 1536f,
            frame.width.toFloat() / frame.height,
            0.01f,
        )
        assertEquals(1024f / 1536f / 0.96f, canvasAspect(false), 0.0001f)
    }

    @Test
    fun sourceAndCanvasCoordinatesRoundTrip() {
        val frame = frameFor(width = 360f, height = 460f, callouts = false)
        val canvas = frame.imageToCanvas(512f, 768f)
        val source = frame.canvasToImage(canvas.x, canvas.y)

        assertEquals(512f, source.x, 0.01f)
        assertEquals(768f, source.y, 0.01f)
    }

    @Test
    fun calloutFrameLeavesHorizontalRoomForLabels() {
        val plain = frameFor(width = 360f, height = 460f, callouts = false)
        val callouts = frameFor(width = 360f, height = 460f, callouts = true)

        assertTrue(callouts.width < plain.width)
        assertTrue(callouts.left > plain.left)
    }

    @Test
    fun compactCalloutInsetKeepsMoreRoomForTheFigure() {
        val regular = frameFor(width = 220f, height = 280f, callouts = true)
        val compact = frameFor(
            width = 220f,
            height = 280f,
            callouts = true,
            labelInset = COMPACT_LABEL_INSET,
        )

        assertTrue(compact.width > regular.width)
        assertTrue(compact.left < regular.left)
        assertTrue(compact.left + compact.width <= 220f)
        assertTrue(canvasAspect(true, COMPACT_LABEL_INSET) < canvasAspect(true))
    }

    @Test
    fun heatmapCropMapsContentEdgesWithoutStretching() {
        val frame = frameFor(
            width = 220f,
            height = 280f,
            callouts = true,
            labelInset = COMPACT_LABEL_INSET,
            crop = HEATMAP_CROP,
        )
        val topLeft = frame.imageToCanvas(
            HEATMAP_CROP.left.toFloat(),
            HEATMAP_CROP.top.toFloat(),
        )
        val source = frame.canvasToImage(topLeft.x, topLeft.y)

        assertEquals(frame.left.toFloat(), topLeft.x, 0.01f)
        assertEquals(frame.top.toFloat(), topLeft.y, 0.01f)
        assertEquals(HEATMAP_CROP.left.toFloat(), source.x, 0.01f)
        assertEquals(HEATMAP_CROP.top.toFloat(), source.y, 0.01f)
        assertEquals(
            HEATMAP_CROP.width.toFloat() / HEATMAP_CROP.height,
            frame.width.toFloat() / frame.height,
            0.01f,
        )
        assertTrue(frame.top in 0..40)
    }

    @Test
    fun heatCalloutsAreGloballyUniqueAndUsePreferredSide() {
        val plan = MuscleHeatCallouts.plan(
            setOf(
                "quadriceps", "gluteus_maximus", "trapezius",
                "deltoid_lateral", "triceps_brachii", "biceps_brachii", "not_a_muscle",
            ),
        )
        val front = plan.front.map { it.regionId.removeSuffix("_l").removeSuffix("_r") }
        val back = plan.back.map { it.regionId.removeSuffix("_l").removeSuffix("_r") }

        assertEquals(front.size + back.size, (front + back).toSet().size)
        assertTrue("quadriceps" in front)
        assertTrue("deltoid_lateral" in front)
        assertTrue("biceps_brachii" in front)
        assertTrue("trapezius" in back)
        assertTrue("gluteus_maximus" in back)
        assertTrue("triceps_brachii" in back)
        assertTrue(front.none { it in back })
        assertTrue(plan.back.all { it.onRight })
    }

    @Test
    fun calloutPlanKeepsHighestPriorityMusclesWithinTheCap() {
        val allIds = MuscleMaskCatalog.specs.map { it.muscleId }.toSet()
        val priority = allIds.take(6)
        val plan = MuscleHeatCallouts.plan(allIds, priority)
        val shown = (plan.front + plan.back)
            .map { it.regionId.removeSuffix("_l").removeSuffix("_r") }

        assertEquals(MuscleHeatCallouts.MAX_LABELS, shown.size)
        assertEquals(shown.size, shown.toSet().size)
        priority.forEach { assertTrue(it in shown) }
    }

    @Test
    fun emptyHeatSelectionHasNoCallouts() {
        assertTrue(MuscleHeatCallouts.forMuscles(emptySet(), front = true).isEmpty())
        assertTrue(MuscleHeatCallouts.forMuscles(emptySet(), front = false).isEmpty())
    }

    @Test
    fun spacedLabelsNeverOverlapOrRunPastTheCanvas() {
        val placed = spacedLabelY(listOf(10f, 12f, 200f, 400f), minGap = 24f, maxY = 120f)

        assertEquals(4, placed.size)
        assertTrue(placed.zipWithNext().all { (a, b) -> b - a >= 23.9f })
        assertTrue(placed.all { it >= 24f && it <= 120f })
    }
}
