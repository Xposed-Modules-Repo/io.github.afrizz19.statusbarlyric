package io.github.afrizz19.statusbarlyric.xposed

/**
 * Pure geometry and layout decisions for single-pass lyric marquee rendering.
 *
 * Kept framework-free so overflow thresholds, scroll clamping, fading edges,
 * and multi-pass measure settling can be tested directly on the JVM.
 */
object MarqueePolicy {

    enum class LineMode {
        SINGLE_FIT,
        MARQUEE,
        TWO_ROW,
    }

    data class MarqueeStep(
        val scrollPx: Float,
        val finished: Boolean,
    )

    data class FadingEdges(
        val left: Float,
        val right: Float,
    )

    private const val MAX_FRAME_STEP_MS = 100L

    /** Picks single-row, single-pass marquee, or two-row layout from measured text width. */
    fun chooseLineMode(
        textWidthPx: Float,
        contentWidthPx: Int,
        marqueeEnabled: Boolean,
    ): LineMode {
        if (textWidthPx <= contentWidthPx) return LineMode.SINGLE_FIT
        return if (marqueeEnabled) LineMode.MARQUEE else LineMode.TWO_ROW
    }

    /** Total horizontal travel distance so the tail lands flush with the right (or LTR/RTL end) edge. */
    fun maxScrollPx(lineSpanPx: Float, contentWidthPx: Float): Float =
        (lineSpanPx - contentWidthPx).coerceAtLeast(0f)

    /** Advances [currentScrollPx] once toward [maxScrollPx], clamping at the end without wrapping. */
    fun advanceScroll(
        currentScrollPx: Float,
        lineSpanPx: Float,
        contentWidthPx: Float,
        dtMs: Long,
        speedPxPerSec: Float,
    ): MarqueeStep {
        val maxScroll = maxScrollPx(lineSpanPx, contentWidthPx)
        if (maxScroll <= 0f) {
            return MarqueeStep(scrollPx = 0f, finished = true)
        }
        val clampedDt = dtMs.coerceIn(0L, MAX_FRAME_STEP_MS)
        val delta = speedPxPerSec.coerceAtLeast(0f) * (clampedDt / 1000f)
        val next = (currentScrollPx + delta).coerceIn(0f, maxScroll)
        return MarqueeStep(scrollPx = next, finished = next >= maxScroll)
    }

    /** Computes the horizontal canvas draw origin for the single visible lyric copy. */
    fun computeDrawX(
        leftPadPx: Float,
        contentWidthPx: Float,
        lineLeftPx: Float,
        lineRightPx: Float,
        lineSpanPx: Float,
        scrollPx: Float,
        rtl: Boolean,
    ): Float {
        val clampedScroll = scrollPx.coerceIn(0f, maxScrollPx(lineSpanPx, contentWidthPx))
        return if (rtl) {
            leftPadPx + contentWidthPx - lineRightPx + clampedScroll
        } else {
            leftPadPx - lineLeftPx - clampedScroll
        }
    }

    /** Computes left/right fading-edge alpha strengths for a single-pass scroll. */
    fun fadingEdgeStrengths(
        lineSpanPx: Float,
        contentWidthPx: Float,
        scrollPx: Float,
        fadeLengthPx: Float,
        rtl: Boolean,
    ): FadingEdges {
        val maxScroll = maxScrollPx(lineSpanPx, contentWidthPx)
        if (maxScroll <= 0f || fadeLengthPx <= 0f) return FadingEdges(0f, 0f)

        val clampedScroll = scrollPx.coerceIn(0f, maxScroll)
        val leftOverflow = if (rtl) (maxScroll - clampedScroll).coerceAtLeast(0f) else clampedScroll
        val rightOverflow = if (rtl) clampedScroll else (maxScroll - clampedScroll).coerceAtLeast(0f)
        return FadingEdges(
            left = (leftOverflow / fadeLengthPx).coerceIn(0f, 1f),
            right = (rightOverflow / fadeLengthPx).coerceIn(0f, 1f),
        )
    }

    /**
     * Resolves the width available to the text after `onLayout`: ignores normal `WRAP_CONTENT`
     * shrinking (where `laidOutWidth == measuredWidth`), but captures tighter bounds if a parent
     * container forcibly truncated the child below what it measured.
     */
    fun resolvePostLayoutWidth(
        laidOutWidth: Int,
        measuredWidth: Int,
        knownWidth: Int,
    ): Int = if (laidOutWidth in 1 until measuredWidth) laidOutWidth else knownWidth

    /**
     * Whether a deferred re-layout is needed once all measure/layout passes of the frame settle.
     * Returning false cancels any speculative runnable queued during an earlier unconstrained pass.
     */
    fun shouldScheduleLayout(
        hasTargetText: Boolean,
        settledWidth: Int,
        decidedWidth: Int,
    ): Boolean = hasTargetText && settledWidth > 0 && settledWidth != decidedWidth
}
