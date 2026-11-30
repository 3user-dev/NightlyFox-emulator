package com.nightlyfox.ps5

import com.nightlyfox.ps5.library.EnvVar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceProfileTest {

    @Test
    fun unknownStorageFallsBackToBalanced() {
        assertEquals(PerformanceProfile.BALANCED, PerformanceProfile.fromStorage(null))
        assertEquals(PerformanceProfile.BALANCED, PerformanceProfile.fromStorage("nonsense"))
        assertEquals(PerformanceProfile.MAXIMUM, PerformanceProfile.fromStorage("maximum"))
    }

    @Test
    fun stabilityIsTheLightestProfile() {
        val p = PerformanceProfile.STABILITY
        assertEquals(RenderScale.HALF, p.renderScale)
        assertEquals(false, p.gpuTurbo)
        val args = p.extraArgs(forceLimit30 = false).toList()
        assertTrue(args.containsAll(listOf("--shader-threads", "1", "--gpu-memory-budget", "1536", "--vblank-frequency", "30")))
        assertTrue(p.env().any { it.key == "KYTY_STAGING_MIB" && it.value == "64" })
        assertTrue(p.env().any { it.key == "KYTY_YIELD_US" && it.value == "200" })
    }

    @Test
    fun thirtyFpsLimitIsOptionalOutsideStability() {
        val balanced = PerformanceProfile.BALANCED
        assertFalse(balanced.extraArgs(forceLimit30 = false).contains("--vblank-frequency"))
        assertTrue(balanced.extraArgs(forceLimit30 = true).contains("--vblank-frequency"))
    }

    @Test
    fun maximumAndCustomLeaveThreadsAndMemoryToTheEmulator() {
        val maximum = PerformanceProfile.MAXIMUM.extraArgs(forceLimit30 = false).toList()
        assertFalse(maximum.contains("--shader-threads"))
        assertFalse(maximum.contains("--gpu-memory-budget"))
        assertEquals(Resolution.FULL_HD_1080, PerformanceProfile.MAXIMUM.resolution)
        assertEquals(true, PerformanceProfile.MAXIMUM.gpuTurbo)

        val custom = PerformanceProfile.CUSTOM
        assertEquals(0, custom.extraArgs(forceLimit30 = false).size)
        assertTrue(custom.env().isEmpty())
        assertEquals(null, custom.resolution)
    }

    @Test
    fun gameEnvironmentWinsOverTheProfile() {
        val merged = PerformanceProfile.STABILITY.mergeEnv(listOf(EnvVar("TU_DEBUG", "noubwc")))
        assertEquals("noubwc", merged.single { it.key == "TU_DEBUG" }.value)
        assertTrue(merged.any { it.key == "KYTY_YIELD_US" })
    }
}
