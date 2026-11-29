package com.example.gymlog

import com.example.gymlog.data.CardioClassificationSource
import com.example.gymlog.data.CardioTrackingCatalog
import com.example.gymlog.data.RecordTemplate
import com.example.gymlog.data.TrackingType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingTypeTest {
    @Test
    fun fromStorageDefaultsToStrength() {
        assertEquals(TrackingType.STRENGTH, TrackingType.fromStorage(null))
        assertEquals(TrackingType.STRENGTH, TrackingType.fromStorage(""))
        assertEquals(TrackingType.STRENGTH, TrackingType.fromStorage("NOT_A_TYPE"))
        assertEquals(TrackingType.CARDIO_INTERVAL, TrackingType.fromStorage("CARDIO_INTERVAL"))
    }

    @Test
    fun templateDispatchIsOneToOne() {
        TrackingType.entries.forEach { type ->
            assertEquals(type.name, RecordTemplate.forTrackingType(type).name)
        }
    }

    @Test
    fun cardioCatalogHasAllTwentyNineExercises() {
        assertEquals(29, CardioTrackingCatalog.entries.size)
        assertEquals(29, CardioTrackingCatalog.byId.size)
        assertTrue(CardioTrackingCatalog.entries.none { it.trackingType == TrackingType.STRENGTH })
    }

    @Test
    fun jumpRopeIsConfirmedContinuous() {
        val entry = CardioTrackingCatalog.entries.single { it.datasetId == "ds_2612" }
        assertEquals(TrackingType.CARDIO_CONTINUOUS, entry.trackingType)
        assertEquals(CardioClassificationSource.USER_CONFIRMED, entry.source)
    }

    @Test
    fun fiveFormerUnknownActionsNowHaveConfirmedTypes() {
        // 2026-11-29 用户按运动形态定稿：两个持续、三个间歇
        assertEquals(TrackingType.CARDIO_CONTINUOUS, CardioTrackingCatalog.typeForDatasetId("ds_3360"))
        assertEquals(TrackingType.CARDIO_INTERVAL, CardioTrackingCatalog.typeForDatasetId("ds_3221"))
        assertEquals(TrackingType.CARDIO_INTERVAL, CardioTrackingCatalog.typeForDatasetId("ds_3318"))
        assertEquals(TrackingType.CARDIO_CONTINUOUS, CardioTrackingCatalog.typeForDatasetId("ds_3655"))
        assertEquals(TrackingType.CARDIO_INTERVAL, CardioTrackingCatalog.typeForDatasetId("ds_3637"))

        // 五个都已定稿，没有需要保护为 UNKNOWN 的动作了
        assertTrue(CardioTrackingCatalog.protectedUnknownIds.isEmpty())
        assertEquals(
            0,
            CardioTrackingCatalog.entries.count { it.trackingType == TrackingType.CARDIO_UNKNOWN },
        )
    }

    @Test
    fun threeStepActionsAreIntervalCardio() {
        val expected = setOf("ds_3672", "ds_3671", "ds_3638")
        expected.forEach { id ->
            assertEquals(TrackingType.CARDIO_INTERVAL, CardioTrackingCatalog.typeForDatasetId(id))
        }
        assertEquals(
            0,
            CardioTrackingCatalog.entries.count { it.trackingType == TrackingType.CARDIO_UNKNOWN },
        )
    }

    @Test
    fun suggestedEntriesAreMarkedAsSuggestions() {
        assertEquals(
            23,
            CardioTrackingCatalog.entries.count { it.source == CardioClassificationSource.SUGGESTED },
        )
    }
}
