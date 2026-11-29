package com.nightlyfox.ps5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderScaleTest {

    @Test
    fun scalesAreAscendingAndInsideTheCoreLimits() {
        val factors = RenderScale.entries.map { it.factor.toFloat() }
        assertEquals(factors.sorted(), factors)
        // src/common/emulatorConfig.h: MIN_RENDER_SCALE = 0.25, MAX_RENDER_SCALE = 2.0
        assertTrue(factors.all { it >= 0.25f && it <= 2.0f })
    }

    @Test
    fun everyScaleSurvivesStorage() {
        RenderScale.entries.forEach { assertEquals(it, RenderScale.fromStorage(it.storageValue)) }
    }

    @Test
    fun nativeIsOmittedAndOthersArePassedToTheCore() {
        val one = LaunchArgs.forGame("/g", Resolution.HD_720, null, RenderScale.NATIVE)
        assertTrue("--render-scale" !in one)
        val oneAndHalf = LaunchArgs.forGame("/g", Resolution.HD_720, null, RenderScale.ONE_AND_HALF)
        assertEquals("1.5", oneAndHalf[oneAndHalf.indexOf("--render-scale") + 1])
        val twice = LaunchArgs.forGame("/g", Resolution.HD_720, null, RenderScale.DOUBLE)
        assertEquals("2.0", twice[twice.indexOf("--render-scale") + 1])
    }
}
