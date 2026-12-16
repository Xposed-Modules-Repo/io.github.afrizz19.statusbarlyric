package io.github.afrizz19.statusbarlyric.xposed

import android.view.Display
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AodPolicyTest {

    @Test
    fun `only doze display states count as AOD`() {
        assertTrue(AodPolicy.isDozeState(Display.STATE_DOZE))
        assertTrue(AodPolicy.isDozeState(Display.STATE_DOZE_SUSPEND))
        assertFalse(AodPolicy.isDozeState(Display.STATE_ON))
        assertFalse(AodPolicy.isDozeState(Display.STATE_OFF))
        assertFalse(AodPolicy.isDozeState(Display.STATE_UNKNOWN))
    }

    @Test
    fun `a check that has never run is due immediately`() {
        // Regression: "never" used to be Long.MIN_VALUE, and now - Long.MIN_VALUE overflows to a
        // negative number, so the display state was never read and the AOD lyric never showed.
        assertTrue(AodPolicy.isDue(nowMs = 0L, lastMs = null, intervalMs = 250L))
        assertTrue(AodPolicy.isDue(nowMs = 60_000L, lastMs = null, intervalMs = 250L))
        assertTrue(AodPolicy.isDue(nowMs = 86_400_000L, lastMs = null, intervalMs = 5_000L))
    }

    @Test
    fun `a check runs again only once its interval has passed`() {
        assertFalse(AodPolicy.isDue(nowMs = 60_100L, lastMs = 60_000L, intervalMs = 250L))
        assertFalse(AodPolicy.isDue(nowMs = 60_249L, lastMs = 60_000L, intervalMs = 250L))
        assertTrue(AodPolicy.isDue(nowMs = 60_250L, lastMs = 60_000L, intervalMs = 250L))
        assertTrue(AodPolicy.isDue(nowMs = 90_000L, lastMs = 60_000L, intervalMs = 5_000L))
    }

    @Test
    fun `AOD text shows only when enabled, dozing and there is a line`() {
        assertEquals("line", AodPolicy.aodText(enabled = true, dozing = true, line = "line"))
        assertNull(AodPolicy.aodText(enabled = false, dozing = true, line = "line"))
        assertNull(AodPolicy.aodText(enabled = true, dozing = false, line = "line"))
        assertNull(AodPolicy.aodText(enabled = true, dozing = true, line = null))
        assertNull(AodPolicy.aodText(enabled = true, dozing = true, line = "   "))
    }

    @Test
    fun `burn-in offset stays within its radii and moves every step`() {
        var previous: Pair<Int, Int>? = null
        for (step in 0L until 3L * AodPolicy.BURN_IN_STEPS) {
            val offset = AodPolicy.burnInOffset(step, maxDxPx = 15, maxDyPx = 25)
            assertTrue("dx out of range at step $step: $offset", abs(offset.first) <= 15)
            assertTrue("dy out of range at step $step: $offset", abs(offset.second) <= 25)
            if (previous != null) assertNotEquals("no movement at step $step", previous, offset)
            previous = offset
        }
    }

    @Test
    fun `burn-in offset repeats its cycle and copes with any step value`() {
        val steps = AodPolicy.BURN_IN_STEPS.toLong()
        assertEquals(AodPolicy.burnInOffset(3, 15, 25), AodPolicy.burnInOffset(3 + steps, 15, 25))
        assertEquals(AodPolicy.burnInOffset(steps - 1, 15, 25), AodPolicy.burnInOffset(-1, 15, 25))
        AodPolicy.burnInOffset(Long.MAX_VALUE, 15, 25) // no overflow or crash
    }

    @Test
    fun `top centres the view at the requested percentage`() {
        // Centre of a 100 px view at 70% of 2000 px = 1400, so the top is 1350.
        assertEquals(1350, AodPolicy.topPx(parentHeight = 2000, viewHeight = 100, positionPercent = 70, dyPx = 0))
        assertEquals(1360, AodPolicy.topPx(parentHeight = 2000, viewHeight = 100, positionPercent = 70, dyPx = 10))
    }

    @Test
    fun `top keeps the view fully on screen`() {
        assertEquals(0, AodPolicy.topPx(parentHeight = 2000, viewHeight = 400, positionPercent = 5, dyPx = -30))
        assertEquals(1600, AodPolicy.topPx(parentHeight = 2000, viewHeight = 400, positionPercent = 99, dyPx = 30))
        // A view taller than the screen is pinned to the top rather than producing a bad range.
        assertEquals(0, AodPolicy.topPx(parentHeight = 300, viewHeight = 400, positionPercent = 50, dyPx = 0))
    }
}
