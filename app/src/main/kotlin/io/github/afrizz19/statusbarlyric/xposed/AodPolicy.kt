package io.github.afrizz19.statusbarlyric.xposed

import android.view.Display
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure decisions for the experimental Always-on display lyric ([AodLyricOverlay]), kept
 * free of views so they can be unit-tested without a device.
 */
internal object AodPolicy {

    /** How often the AOD lyric moves, to spread wear on OLED pixels. */
    const val BURN_IN_SHIFT_MS = 60_000L

    /** Positions the burn-in shift cycles through, evenly spaced around an ellipse. */
    const val BURN_IN_STEPS = 8

    /**
     * True for the display states Android uses for the Always-on display. `DOZE_SUSPEND`
     * is AOD with the CPU allowed to sleep; some displays then only refresh occasionally.
     */
    fun isDozeState(displayState: Int): Boolean =
        displayState == Display.STATE_DOZE || displayState == Display.STATE_DOZE_SUSPEND

    /**
     * True when [intervalMs] has passed since [lastMs], or there was no previous run.
     *
     * "Never" must be null, not a sentinel such as `Long.MIN_VALUE`: `now - Long.MIN_VALUE`
     * overflows to a negative number, so the check would never come due.
     */
    fun isDue(nowMs: Long, lastMs: Long?, intervalMs: Long): Boolean =
        lastMs == null || nowMs - lastMs >= intervalMs

    /** The text to show on AOD, or null to hide it. */
    fun aodText(enabled: Boolean, dozing: Boolean, line: String?): String? =
        if (enabled && dozing) line?.takeIf { it.isNotBlank() } else null

    /**
     * Burn-in offset for shift number [step]: walks [BURN_IN_STEPS] points of an ellipse
     * with radii [maxDxPx] and [maxDyPx], so the text never sits on the same pixels for
     * more than [BURN_IN_SHIFT_MS] and never drifts further than the radii.
     */
    fun burnInOffset(step: Long, maxDxPx: Int, maxDyPx: Int): Pair<Int, Int> {
        val index = Math.floorMod(step, BURN_IN_STEPS.toLong()).toInt()
        val angle = 2.0 * Math.PI * index / BURN_IN_STEPS
        return (maxDxPx * cos(angle)).roundToInt() to (maxDyPx * sin(angle)).roundToInt()
    }

    /**
     * Top edge for a view of [viewHeight] whose centre should sit at [positionPercent] of
     * [parentHeight], moved by [dyPx] and kept fully inside the parent.
     */
    fun topPx(parentHeight: Int, viewHeight: Int, positionPercent: Int, dyPx: Int): Int {
        val centre = parentHeight * positionPercent / 100
        val top = centre - viewHeight / 2 + dyPx
        val maxTop = (parentHeight - viewHeight).coerceAtLeast(0)
        return top.coerceIn(0, maxTop)
    }
}
