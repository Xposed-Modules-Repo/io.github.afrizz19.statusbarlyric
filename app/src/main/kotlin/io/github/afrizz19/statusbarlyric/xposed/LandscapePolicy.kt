package io.github.afrizz19.statusbarlyric.xposed

import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs

/**
 * Pure decisions for the experimental landscape overlay ([LandscapeLyricOverlay]), kept free
 * of views so they can be unit-tested without a device.
 */
internal object LandscapePolicy {

    /** Text colour when the lyric follows the clock: the overlay always sits on a dark box. */
    const val DEFAULT_TEXT_COLOR = 0xFFFFFFFF.toInt()

    /**
     * The text to show in the top-left overlay, or null to hide it.
     *
     * Only in landscape and only while the status bar is hidden (a fullscreen game or app):
     * whenever the status bar is visible the lyric is already in it, in place of the clock.
     * Hidden while the notification shade is pulled down, so it never covers notifications
     * or quick settings, and back as soon as the shade closes. Never over the lock screen.
     */
    fun overlayText(
        enabled: Boolean,
        landscape: Boolean,
        statusBarVisible: Boolean,
        shadeOpen: Boolean,
        isLocked: () -> Boolean,
        line: String?,
    ): String? {
        val text = line?.takeIf { it.isNotBlank() } ?: return null
        if (!enabled || !landscape || statusBarVisible || shadeOpen) return null
        return if (isLocked()) null else text
    }

    /**
     * The overlay's text colour: the user's lyric colour, or white when it follows the clock
     * or would be hard to read on the dark box (too dark or too transparent, e.g. the black
     * preset, which suits a light status bar).
     */
    fun textColor(styleColor: Int): Int {
        if (styleColor == LyricPrefs.FOLLOW_CLOCK) return DEFAULT_TEXT_COLOR
        val alpha = (styleColor ushr 24) and 0xFF
        val r = (styleColor shr 16) and 0xFF
        val g = (styleColor shr 8) and 0xFF
        val b = styleColor and 0xFF
        // Perceived brightness, 0..255 (ITU-R BT.601 weights).
        val brightness = (299 * r + 587 * g + 114 * b) / 1000
        return if (alpha < MIN_ALPHA || brightness < MIN_BRIGHTNESS) DEFAULT_TEXT_COLOR else styleColor
    }

    private const val MIN_ALPHA = 0x99
    private const val MIN_BRIGHTNESS = 110

    /**
     * Offset of the box from the screen edge: [marginPx], or more when the camera cutout
     * reaches further in on that side, so the box never sits behind the punch hole.
     */
    fun edgeOffsetPx(cutoutInsetPx: Int, marginPx: Int): Int =
        maxOf(cutoutInsetPx, 0) + marginPx
}
