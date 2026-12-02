package com.nightlyfox.ps5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Update112Test {

    @Test
    fun thermalStepsGrowWithTemperatureAndStatus() {
        assertEquals(0, ThermalGovernor.steps(0, 35f))
        assertEquals(1, ThermalGovernor.steps(2, 30f))
        assertEquals(1, ThermalGovernor.steps(0, 41f))
        assertEquals(2, ThermalGovernor.steps(3, 30f))
        assertEquals(2, ThermalGovernor.steps(0, 44f))
        assertEquals(3, ThermalGovernor.steps(4, 30f))
        assertEquals(3, ThermalGovernor.steps(0, 47f))
    }

    @Test
    fun hotDeviceStartsOneOrMoreTiersLighter() {
        val hot = ThermalGovernor.Reading(thermalStatus = 2, batteryTempC = 36f)
        assertEquals(PerformanceProfile.PERFORMANCE, ThermalGovernor.adjust(PerformanceProfile.MAXIMUM, hot))
        val veryHot = ThermalGovernor.Reading(thermalStatus = 3, batteryTempC = 36f)
        assertEquals(PerformanceProfile.BALANCED, ThermalGovernor.adjust(PerformanceProfile.MAXIMUM, veryHot))
        assertEquals(PerformanceProfile.STABILITY, ThermalGovernor.adjust(PerformanceProfile.STABILITY, veryHot))
        assertEquals(PerformanceProfile.CUSTOM, ThermalGovernor.adjust(PerformanceProfile.CUSTOM, veryHot))
        val cool = ThermalGovernor.Reading(thermalStatus = 0, batteryTempC = 33f)
        assertEquals(PerformanceProfile.MAXIMUM, ThermalGovernor.adjust(PerformanceProfile.MAXIMUM, cool))
    }

    @Test
    fun loweringWalksTheLoadLadder() {
        assertEquals(PerformanceProfile.PERFORMANCE, PerformanceProfile.MAXIMUM.lowered(1))
        assertEquals(PerformanceProfile.BALANCED, PerformanceProfile.MAXIMUM.lowered(2))
        assertEquals(PerformanceProfile.STABILITY, PerformanceProfile.BALANCED.lowered(5))
        assertEquals(PerformanceProfile.BALANCED, PerformanceProfile.BALANCED.lowered(0))
    }

    @Test
    fun removedConsolePresetsFallBackToBalanced() {
        assertEquals(PerformanceProfile.BALANCED, PerformanceProfile.fromStorage("ps5"))
        assertEquals(PerformanceProfile.BALANCED, PerformanceProfile.fromStorage("ps5_pro"))
        assertEquals(PerformanceProfile.entries.toSet(), setOf(
            PerformanceProfile.STABILITY, PerformanceProfile.BALANCED, PerformanceProfile.PERFORMANCE,
            PerformanceProfile.MAXIMUM, PerformanceProfile.CUSTOM,
        ))
    }

    @Test
    fun shaderCoresFollowTheProfile() {
        assertTrue(PerformanceProfile.STABILITY.env().any { it.key == "KYTY_SHADER_CORES" && it.value == "little" })
        assertTrue(PerformanceProfile.BALANCED.env().any { it.key == "KYTY_SHADER_CORES" && it.value == "nonprime" })
        assertTrue(PerformanceProfile.PERFORMANCE.env().none { it.key == "KYTY_SHADER_CORES" })
    }

    @Test
    fun gameProfileDatabaseParsesTitleIds() {
        val db = GameProfileDb.parse(
            """{"games":{"ppsa17221":{"name":"Minecraft","profile":"stability","note":"ok"},"PPSA1":{"profile":"maximum"}}}""",
        )
        assertEquals(PerformanceProfile.STABILITY, db["PPSA17221"]?.profile)
        assertEquals("Minecraft", db["PPSA17221"]?.name)
        assertEquals(PerformanceProfile.MAXIMUM, db["PPSA1"]?.profile)
        assertNull(db["PPSA999"])
    }

    @Test
    fun overlayHasPsAndSettingsButtons() {
        val actions = com.nightlyfox.ps5.input.OverlayControl.entries.filter { it.kind == com.nightlyfox.ps5.input.ControlKind.ACTION }
        assertEquals(
            setOf(com.nightlyfox.ps5.input.OverlayControl.PS, com.nightlyfox.ps5.input.OverlayControl.GEAR, com.nightlyfox.ps5.input.OverlayControl.HIDE),
            actions.toSet(),
        )
        assertNull(com.nightlyfox.ps5.input.OverlayControl.PS.button)
    }
}
