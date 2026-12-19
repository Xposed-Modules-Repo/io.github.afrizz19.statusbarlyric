package io.github.afrizz19.statusbarlyric.xposed

import io.github.afrizz19.statusbarlyric.api.TimedWord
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

    /** `WindowInsets.Type.statusBars()` (Android 11+). */
    private const val STATUS_BARS_TYPE = 1
    /** `InsetsState.ITYPE_STATUS_BAR`, used in the `int[]` form on Android 12. */
    private const val ITYPE_STATUS_BAR = 0

    /**
     * Whether the `types` argument of `CommandQueue.showTransient` / `abortTransient` covers
     * the status bar: an insets type mask on Android 13+, an array of internal types on 12.
     */
    fun includesStatusBar(types: Any?): Boolean = when (types) {
        is Int -> types and STATUS_BARS_TYPE != 0
        is IntArray -> ITYPE_STATUS_BAR in types
        else -> false
    }

    /**
     * Longest the swiped-in status bar is taken to stay up. It normally hides by itself after
     * about 3 seconds and SystemUI is told; this only stops the overlay from staying hidden
     * if that message were ever missed.
     */
    const val TRANSIENT_MAX_MS = 10_000L

    /** True while a status bar shown at [shownAtMs] (null: hidden again) is still up. */
    fun transientShowing(shownAtMs: Long?, nowMs: Long, maxMs: Long = TRANSIENT_MAX_MS): Boolean =
        shownAtMs != null && nowMs - shownAtMs in 0 until maxMs

    /**
     * Word-by-word reveal: how many characters of [text], from the start, to show at
     * [positionMs]. Each word appears whole as soon as it starts and the rest of the line
     * stays hidden, so 0 means nothing has been sung yet.
     *
     * Falls back to the whole line when there is no word data, or when the word texts
     * don't join back into [text] (so the offsets can't be trusted).
     */
    fun revealedChars(text: String, words: List<TimedWord>?, positionMs: Long): Int {
        if (words.isNullOrEmpty()) return text.length
        var total = 0
        var revealed = 0
        for (w in words) {
            if (!text.startsWith(w.word, total)) return text.length
            total += w.word.length
            if (w.startMs <= positionMs) revealed = total
        }
        if (total != text.length) return text.length
        return revealed
    }
}
