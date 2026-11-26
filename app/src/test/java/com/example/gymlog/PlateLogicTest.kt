package com.example.gymlog

import com.example.gymlog.data.PlateBar
import com.example.gymlog.data.PlateLogic
import com.example.gymlog.data.WeightLogic
import com.example.gymlog.data.WeightMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlateLogicTest {
    @Test
    fun totalAddsBothSides() {
        assertEquals(100.0, PlateLogic.totalKg(20.0, listOf(25.0, 15.0)), 0.0)
        assertEquals(20.0, PlateLogic.totalKg(20.0, emptyList()), 0.0)
        assertEquals(0.0, PlateLogic.totalKg(0.0, emptyList()), 0.0)
    }

    @Test
    fun halfKiloPlatesKeepDecimal() {
        assertEquals(21.0, PlateLogic.totalKg(20.0, listOf(0.5)), 0.0)
        assertEquals("21", PlateLogic.totalText(20.0, listOf(0.5)))
        assertEquals("102.5", PlateLogic.totalText(20.0, listOf(25.0, 15.0, 1.25)))
    }

    @Test
    fun addPlateKeepsHeaviestFirst() {
        val plates = PlateLogic.addPlate(PlateLogic.addPlate(listOf(10.0), 25.0), 2.5)
        assertEquals(listOf(25.0, 10.0, 2.5), plates)
    }

    @Test
    fun removePlateDropsExactIndex() {
        val plates = listOf(25.0, 15.0, 15.0)
        assertEquals(listOf(25.0, 15.0), PlateLogic.removePlate(plates, 1))
        assertEquals(listOf(15.0, 15.0), PlateLogic.removePlate(plates, 0))
    }

    @Test
    fun countOfMatchesIdenticalPlates() {
        assertEquals(2, PlateLogic.countOf(listOf(25.0, 15.0, 15.0), 15.0))
        assertEquals(0, PlateLogic.countOf(listOf(25.0), 5.0))
    }

    @Test
    fun plateModeStoresAndReadsTotalWeight() {
        val stored = WeightLogic.storedWeightKg(WeightMode.PLATE, "100", "")
        assertTrue(stored.isSuccess)
        assertEquals(100.0, stored.getOrNull()!!, 0.0)
        // 配重片不吃体重
        assertEquals(100.0, WeightLogic.effectiveKg(WeightMode.PLATE, 100.0, 73.2), 0.0)
    }

    @Test
    fun plateModeNeedsWeightText() {
        assertTrue(WeightLogic.storedWeightKg(WeightMode.PLATE, "", "").isFailure)
    }

    @Test
    fun plateModeSurvivesStorageRoundTrip() {
        assertEquals(WeightMode.PLATE, WeightMode.fromStorage("PLATE"))
    }

    @Test
    fun barOptionsCoverWBarAndShortBarSeparately() {
        assertEquals(10.0, PlateBar.W.kg, 0.0)
        assertEquals(10.0, PlateBar.SHORT.kg, 0.0)
        assertEquals(6, PlateBar.OPTIONS.size)
        assertEquals(PlateBar.OLYMPIC, PlateBar.DEFAULT)
    }

    @Test
    fun barIdRoundTripKeepsWBarDistinctFromShortBar() {
        assertEquals(PlateBar.W, PlateBar.fromId("W"))
        assertEquals(PlateBar.SHORT, PlateBar.fromId("SHORT"))
        // 老草稿只有杆重，10 kg 归短杆（更早就有的一档）
        assertEquals(PlateBar.SHORT, PlateBar.fromKg(10.0))
        assertEquals(PlateBar.OLYMPIC, PlateBar.fromKg(20.0))
        assertEquals(PlateBar.NONE, PlateBar.fromKg(0.0))
        // 找不到的类型和重量都退回默认奥杆
        assertEquals(PlateBar.OLYMPIC, PlateBar.fromId("NOPE"))
        assertEquals(PlateBar.OLYMPIC, PlateBar.fromKg(70.0))
    }

    @Test
    fun customBarUsesTypedWeight() {
        assertEquals(22.5, PlateBar.kgOf(PlateBar.CUSTOM, 22.5), 0.0)
        assertEquals(20.0, PlateBar.kgOf(PlateBar.OLYMPIC, 99.0), 0.0)
        assertEquals(60.0, PlateLogic.totalKg(PlateBar.kgOf(PlateBar.CUSTOM, 10.0), listOf(25.0)), 0.0)
    }

    @Test
    fun matchKgSkipsCustom() {
        assertNull(PlateBar.matchKg(22.5))
        assertEquals(PlateBar.NONE, PlateBar.matchKg(0.0))
        assertEquals(PlateBar.SHORT, PlateBar.matchKg(10.0))
    }

    @Test
    fun wBarTotalUsesTenKiloBar() {
        assertEquals(60.0, PlateLogic.totalKg(PlateBar.W.kg, listOf(25.0)), 0.0)
    }

    /** 已保存的场次只有一个总重量：重新打开时必须还原出同一个总重，不能静默改值。 */
    @Test
    fun barForTotalNeverChangesSavedTotal() {
        listOf(0.0, 10.0, 15.0, 20.0, 22.5, 60.0, 102.5, 177.5).forEach { total ->
            val (bar, customKg) = PlateLogic.barForTotal(total)
            assertEquals("total=$total", total, PlateBar.kgOf(bar, customKg), 0.0)
        }
        assertEquals(PlateBar.OLYMPIC, PlateLogic.barForTotal(20.0).first)
        // 10 kg 在 W 杆和短杆之间只能选一个：按重量回溯一律给短杆
        assertEquals(PlateBar.SHORT, PlateLogic.barForTotal(10.0).first)
        assertEquals(PlateBar.CUSTOM to 22.5, PlateLogic.barForTotal(22.5))
    }

    /** 数据库列是 TEXT：每侧片子靠这段编解码往返，小数和顺序都不能丢。 */
    @Test
    fun perSideTextRoundTrip() {
        val plates = listOf(25.0, 15.0, 2.5, 1.25, 0.5)
        val text = PlateLogic.encodePerSide(plates)
        assertEquals("25,15,2.5,1.25,0.5", text)
        assertEquals(plates, PlateLogic.decodePerSide(text))
        assertEquals(plates, PlateLogic.decodePerSide(PlateLogic.encodePerSide(plates)))
    }

    @Test
    fun perSideTextHandlesEmptyAndGarbage() {
        assertEquals("", PlateLogic.encodePerSide(emptyList()))
        assertTrue(PlateLogic.decodePerSide(null).isEmpty())
        assertTrue(PlateLogic.decodePerSide("").isEmpty())
        assertTrue(PlateLogic.decodePerSide(" , ").isEmpty())
        // 脏数据不能把整组读崩，也不能变出负数片
        assertEquals(listOf(25.0, 15.0), PlateLogic.decodePerSide("25,乱码,15,-5,0"))
    }

    @Test
    fun fromIdOrNullKeepsUnknownIdsOut() {
        assertEquals(PlateBar.OLYMPIC, PlateBar.fromIdOrNull("OLYMPIC"))
        assertNull(PlateBar.fromIdOrNull(null))
        assertNull(PlateBar.fromIdOrNull(""))
        assertNull(PlateBar.fromIdOrNull("BARBELL"))
    }
}
