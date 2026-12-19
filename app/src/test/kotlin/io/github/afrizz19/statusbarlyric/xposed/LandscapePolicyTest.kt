package io.github.afrizz19.statusbarlyric.xposed

import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LandscapePolicyTest {

    private fun text(
        enabled: Boolean = true,
        landscape: Boolean = true,
        statusBarVisible: Boolean = false,
        shadeOpen: Boolean = false,
        locked: Boolean = false,
        line: String? = "line",
        onLockAsked: () -> Unit = {},
    ) = LandscapePolicy.overlayText(
        enabled = enabled,
        landscape = landscape,
        statusBarVisible = statusBarVisible,
        shadeOpen = shadeOpen,
        isLocked = {
            onLockAsked()
            locked
        },
        line = line,
    )

    @Test
    fun `shows the line in fullscreen landscape`() {
        assertEquals("line", text())
    }

    @Test
    fun `hidden when off, in portrait, with the status bar visible, or when locked`() {
        assertNull(text(enabled = false))
        assertNull(text(landscape = false))
        // The lyric is already in the status bar then, in place of the clock.
        assertNull(text(statusBarVisible = true))
        assertNull(text(locked = true))
    }

    @Test
    fun `hidden while the notification shade is pulled down, back once it closes`() {
        // The overlay window sits above the shade, so it would cover notifications otherwise.
        assertNull(text(shadeOpen = true))
        assertEquals("line", text(shadeOpen = false))
    }

    @Test
    fun `hidden when there is no line to show`() {
        assertNull(text(line = null))
        assertNull(text(line = "  "))
    }

    @Test
    fun `lock state is only asked when everything else says show`() {
        // Asking is a binder call, made at most every 100 ms tick, so skip it when it can't matter.
        var asked = false
        text(statusBarVisible = true, onLockAsked = { asked = true })
        text(shadeOpen = true, onLockAsked = { asked = true })
        text(landscape = false, onLockAsked = { asked = true })
        text(enabled = false, onLockAsked = { asked = true })
        text(line = null, onLockAsked = { asked = true })
        assertFalse(asked)
    }

    @Test
    fun `text colour follows the lyric colour unless it would be unreadable on the dark box`() {
        assertEquals(LandscapePolicy.DEFAULT_TEXT_COLOR, LandscapePolicy.textColor(LyricPrefs.FOLLOW_CLOCK))
        assertEquals(0xFF00E5FF.toInt(), LandscapePolicy.textColor(0xFF00E5FF.toInt())) // cyan
        assertEquals(0xFFFFEB3B.toInt(), LandscapePolicy.textColor(0xFFFFEB3B.toInt())) // yellow
        // Black preset (meant for a light status bar), very dark blue, and nearly transparent white.
        assertEquals(LandscapePolicy.DEFAULT_TEXT_COLOR, LandscapePolicy.textColor(0xFF000000.toInt()))
        assertEquals(LandscapePolicy.DEFAULT_TEXT_COLOR, LandscapePolicy.textColor(0xFF101040.toInt()))
        assertEquals(LandscapePolicy.DEFAULT_TEXT_COLOR, LandscapePolicy.textColor(0x33FFFFFF))
    }

    @Test
    fun `edge offset clears the camera cutout plus a margin`() {
        assertEquals(36, LandscapePolicy.edgeOffsetPx(cutoutInsetPx = 0, marginPx = 36))
        assertEquals(156, LandscapePolicy.edgeOffsetPx(cutoutInsetPx = 120, marginPx = 36))
        assertEquals(36, LandscapePolicy.edgeOffsetPx(cutoutInsetPx = -5, marginPx = 36))
    }

    @Test
    fun `status bar type is read from both transient argument forms`() {
        // Android 13+: an insets type mask; statusBars() is bit 0, navigationBars() bit 1.
        assertTrue(LandscapePolicy.includesStatusBar(1))
        assertTrue(LandscapePolicy.includesStatusBar(1 or 2))
        assertFalse(LandscapePolicy.includesStatusBar(2))
        // Android 12: an array of internal types; ITYPE_STATUS_BAR is 0, nav bar is 1.
        assertTrue(LandscapePolicy.includesStatusBar(intArrayOf(1, 0)))
        assertFalse(LandscapePolicy.includesStatusBar(intArrayOf(1)))
        assertFalse(LandscapePolicy.includesStatusBar(null))
        assertFalse(LandscapePolicy.includesStatusBar("1"))
    }

    @Test
    fun `swiped-in status bar counts as showing until hidden or the safety limit`() {
        assertFalse(LandscapePolicy.transientShowing(shownAtMs = null, nowMs = 5_000))
        assertTrue(LandscapePolicy.transientShowing(shownAtMs = 1_000, nowMs = 1_000))
        assertTrue(LandscapePolicy.transientShowing(shownAtMs = 1_000, nowMs = 4_000))
        assertFalse(
            LandscapePolicy.transientShowing(
                shownAtMs = 1_000,
                nowMs = 1_000 + LandscapePolicy.TRANSIENT_MAX_MS,
            ),
        )
        // A clock that went backwards never pins the overlay hidden.
        assertFalse(LandscapePolicy.transientShowing(shownAtMs = 5_000, nowMs = 1_000))
    }
}
