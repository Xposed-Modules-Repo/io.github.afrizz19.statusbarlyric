package io.github.afrizz19.statusbarlyric.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarqueePolicyTest {

    @Test
    fun `advanceScroll progresses monotonically and clamps at end without wrapping`() {
        val lineSpan = 560f
        val contentW = 445f
        val speed = 120f // 40dp/sec @ 3x density (1220x2712 / 480dpi)
        val expectedMax = 115f

        var scroll = 0f
        var steps = 0
        while (steps < 50) {
            val step = MarqueePolicy.advanceScroll(scroll, lineSpan, contentW, dtMs = 50L, speedPxPerSec = speed)
            assertTrue("scroll must never wrap backwards", step.scrollPx >= scroll)
            scroll = step.scrollPx
            steps++
            if (step.finished) break
        }

        assertEquals(expectedMax, scroll, 0.001f)
        // Subsequent steps stay clamped at the end and never jump back to 0.
        val after = MarqueePolicy.advanceScroll(scroll, lineSpan, contentW, dtMs = 100L, speedPxPerSec = speed)
        assertEquals(expectedMax, after.scrollPx, 0.001f)
        assertTrue(after.finished)
    }

    @Test
    fun `advanceScroll finishes immediately when line fits content width`() {
        val exact = MarqueePolicy.advanceScroll(0f, lineSpanPx = 445f, contentWidthPx = 445f, dtMs = 16L, speedPxPerSec = 120f)
        assertEquals(0f, exact.scrollPx, 0.001f)
        assertTrue(exact.finished)

        val shorter = MarqueePolicy.advanceScroll(0f, lineSpanPx = 440f, contentWidthPx = 445f, dtMs = 16L, speedPxPerSec = 120f)
        assertEquals(0f, shorter.scrollPx, 0.001f)
        assertTrue(shorter.finished)
    }

    @Test
    fun `computeDrawX positions single copy from flush-start to flush-end for LTR and RTL`() {
        val contentW = 400f
        val lineSpan = 520f

        // LTR: lineLeft = 0, lineRight = 520, leftPad = 3
        val ltrStart = MarqueePolicy.computeDrawX(
            leftPadPx = 3f,
            contentWidthPx = contentW,
            lineLeftPx = 0f,
            lineRightPx = 520f,
            lineSpanPx = lineSpan,
            scrollPx = 0f,
            rtl = false,
        )
        assertEquals(3f, ltrStart, 0.001f)

        val ltrEnd = MarqueePolicy.computeDrawX(
            leftPadPx = 3f,
            contentWidthPx = contentW,
            lineLeftPx = 0f,
            lineRightPx = 520f,
            lineSpanPx = lineSpan,
            scrollPx = 999f, // over-scroll clamps cleanly at maxScroll = 120
            rtl = false,
        )
        assertEquals(3f - 120f, ltrEnd, 0.001f)
        assertEquals(3f + contentW, ltrEnd + 520f, 0.001f)

        // RTL: starts flush right, scrolls rightwards until start of string reaches leftPad.
        val rtlStart = MarqueePolicy.computeDrawX(
            leftPadPx = 3f,
            contentWidthPx = contentW,
            lineLeftPx = 0f,
            lineRightPx = 520f,
            lineSpanPx = lineSpan,
            scrollPx = 0f,
            rtl = true,
        )
        assertEquals(3f + 400f - 520f, rtlStart, 0.001f)

        val rtlEnd = MarqueePolicy.computeDrawX(
            leftPadPx = 3f,
            contentWidthPx = contentW,
            lineLeftPx = 0f,
            lineRightPx = 520f,
            lineSpanPx = lineSpan,
            scrollPx = 120f,
            rtl = true,
        )
        assertEquals(3f, rtlEnd, 0.001f)
    }

    @Test
    fun `fadingEdgeStrengths fades right only at start, both mid-scroll, and left only when settled at end`() {
        val lineSpan = 520f
        val contentW = 400f
        val fadeLen = 30f

        val start = MarqueePolicy.fadingEdgeStrengths(lineSpan, contentW, scrollPx = 0f, fadeLengthPx = fadeLen, rtl = false)
        assertEquals(0f, start.left, 0.001f)
        assertEquals(1f, start.right, 0.001f)

        val mid = MarqueePolicy.fadingEdgeStrengths(lineSpan, contentW, scrollPx = 60f, fadeLengthPx = fadeLen, rtl = false)
        assertEquals(1f, mid.left, 0.001f)
        assertEquals(1f, mid.right, 0.001f)

        val nearEnd = MarqueePolicy.fadingEdgeStrengths(lineSpan, contentW, scrollPx = 105f, fadeLengthPx = fadeLen, rtl = false)
        assertEquals(1f, nearEnd.left, 0.001f)
        assertEquals(0.5f, nearEnd.right, 0.001f)

        val settled = MarqueePolicy.fadingEdgeStrengths(lineSpan, contentW, scrollPx = 120f, fadeLengthPx = fadeLen, rtl = false)
        assertEquals(1f, settled.left, 0.001f)
        assertEquals(0f, settled.right, 0.001f)
    }

    @Test
    fun `fadingEdgeStrengths mirrors cleanly for RTL`() {
        val start = MarqueePolicy.fadingEdgeStrengths(520f, 400f, scrollPx = 0f, fadeLengthPx = 30f, rtl = true)
        assertEquals(1f, start.left, 0.001f)
        assertEquals(0f, start.right, 0.001f)

        val settled = MarqueePolicy.fadingEdgeStrengths(520f, 400f, scrollPx = 120f, fadeLengthPx = 30f, rtl = true)
        assertEquals(0f, settled.left, 0.001f)
        assertEquals(1f, settled.right, 0.001f)
    }

    @Test
    fun `fadingEdgeStrengths scales proportionally for slight overflow without abrupt jump`() {
        val subtle = MarqueePolicy.fadingEdgeStrengths(406f, 400f, scrollPx = 0f, fadeLengthPx = 30f, rtl = false)
        assertEquals(0f, subtle.left, 0.001f)
        assertEquals(0.2f, subtle.right, 0.001f)

        val fits = MarqueePolicy.fadingEdgeStrengths(400f, 400f, scrollPx = 0f, fadeLengthPx = 30f, rtl = false)
        assertEquals(0f, fits.left, 0.001f)
        assertEquals(0f, fits.right, 0.001f)
    }

    @Test
    fun `two-pass measure settling cancels speculative unconstrained pass so borderline line stays in marquee`() {
        // Reproduces Issue #16 screen recording: line width ~515px sits between Pass 1 (560px)
        // and Pass 2 (445px). After converging at decidedWidth = 445px, Pass 1 schedules a
        // layout pass, Pass 2 arrives with 445px and must cancel it rather than leaving 560px queued.
        val textWidth = 515f
        val pass1Avail = 560
        val pass2Avail = 445

        assertEquals(MarqueePolicy.LineMode.SINGLE_FIT, MarqueePolicy.chooseLineMode(textWidth, pass1Avail, marqueeEnabled = true))
        assertEquals(MarqueePolicy.LineMode.MARQUEE, MarqueePolicy.chooseLineMode(textWidth, pass2Avail, marqueeEnabled = true))

        val decidedWidth = pass2Avail
        assertTrue(MarqueePolicy.shouldScheduleLayout(hasTargetText = true, settledWidth = pass1Avail, decidedWidth = decidedWidth))
        assertFalse(MarqueePolicy.shouldScheduleLayout(hasTargetText = true, settledWidth = pass2Avail, decidedWidth = decidedWidth))
    }

    @Test
    fun `resolvePostLayoutWidth keeps capacity on normal wrap_content and clamps forced truncation`() {
        // Short line wraps smaller than knownWidth (220 == measuredWidth), keep 445 capacity.
        assertEquals(445, MarqueePolicy.resolvePostLayoutWidth(laidOutWidth = 220, measuredWidth = 220, knownWidth = 445))
        // Parent squeezed laidOutWidth (445) below measuredWidth (515), clamp to 445.
        assertEquals(445, MarqueePolicy.resolvePostLayoutWidth(laidOutWidth = 445, measuredWidth = 515, knownWidth = 560))
    }
}
