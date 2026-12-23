package io.github.afrizz19.statusbarlyric.prefs

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.afrizz19.statusbarlyric.api.ProviderOrder
import java.util.Locale

/**
 * Settings shared between the config UI (this app's process) and the hook (SystemUI's
 * process). LSPosed bridges them: `xposedsharedprefs` in the manifest makes this app's
 * preference file world-readable, so the hook can read it with `XSharedPreferences`.
 */
object LyricPrefs {

    const val FILE = "lyric_settings"

    /** ARGB colour of the lyric text, or [FOLLOW_CLOCK]. */
    const val KEY_TEXT_COLOR = "text_color"

    const val KEY_SHADOW_ON = "shadow_on"
    const val KEY_SHADOW_COLOR = "shadow_color"
    const val KEY_SHADOW_RADIUS = "shadow_radius_dp"
    const val KEY_SHADOW_DX = "shadow_dx_dp"
    const val KEY_SHADOW_DY = "shadow_dy_dp"

    const val KEY_OUTLINE_ON = "outline_on"
    const val KEY_OUTLINE_COLOR = "outline_color"
    const val KEY_OUTLINE_WIDTH = "outline_width_dp"

    /** Milliseconds added to the playback position. Positive = show lines earlier. */
    const val KEY_SYNC_OFFSET = "sync_offset_ms"

    /** [MODE_LINE] or [MODE_WORD]. */
    const val KEY_LYRIC_MODE = "lyric_mode"

    /** ARGB colour of the not-yet-sung part in word mode, or [DERIVE_DIM]. */
    const val KEY_WORD_DIM_COLOR = "word_dim_color"

    /** Alpha applied to the lyric colour when the dim colour is [DERIVE_DIM]. */
    const val KEY_WORD_DIM_ALPHA = "word_dim_alpha"

    /** Interpolate the highlight between ticks instead of stepping at the tick rate. */
    const val KEY_WORD_SMOOTH = "word_smooth"

    /** Maximum width of the lyric view as a percentage of screen width. */
    const val KEY_MAX_WIDTH_PERCENT = "max_width_percent"

    /** Scroll overflowing lines horizontally instead of wrapping onto two rows. */
    const val KEY_MARQUEE = "marquee_on"

    /** Hide lyrics and keep the clock visible while the lock screen is showing. */
    const val KEY_HIDE_ON_LOCK_SCREEN = "hide_on_lock_screen"

    /** Skip common video players and web browsers so videos do not look up lyrics. */
    const val KEY_IGNORE_VIDEO_APPS = "ignore_video_apps"

    /** Comma- or whitespace-separated package names excluded from lyrics lookup. */
    const val KEY_BLOCKED_PACKAGES = "blocked_packages"

    /** Comma-separated lyrics provider ids, in the order they are tried. */
    const val KEY_PROVIDER_ORDER = "provider_order"

    /** EXPERIMENTAL: also show the current line on the Always-on display. */
    const val KEY_AOD_ENABLED = "aod_enabled"

    /** Vertical centre of the AOD lyric, as a percentage of screen height from the top. */
    const val KEY_AOD_POSITION_PERCENT = "aod_position_percent"

    /** EXPERIMENTAL: in landscape with the status bar hidden, show the line top-left over apps. */
    const val KEY_LANDSCAPE_OVERLAY = "landscape_overlay_enabled"
    /** EXPERIMENTAL: in that landscape box, reveal each word only as it is sung. */
    const val KEY_LANDSCAPE_WORD = "landscape_word_enabled"

    /** Sentinel: use whatever colour the status bar clock currently has. */
    const val FOLLOW_CLOCK = 0

    /** Sentinel: derive the unsung colour from the lyric colour at [KEY_WORD_DIM_ALPHA]. */
    const val DERIVE_DIM = 0

    /** Whole lines, exactly as before. */
    const val MODE_LINE = 0

    /** Per-word karaoke highlight, sourced from lrcmux. */
    const val MODE_WORD = 1

    private const val BLACK = 0xFF000000.toInt()

    const val DEF_SHADOW_RADIUS = 2f
    const val DEF_SHADOW_DX = 0f
    const val DEF_SHADOW_DY = 1f
    const val DEF_OUTLINE_WIDTH = 1f
    const val DEF_SYNC_OFFSET = 0
    const val DEF_WORD_DIM_ALPHA = 0.45f
    const val DEF_MAX_WIDTH_PERCENT = 62
    const val DEF_IGNORE_VIDEO_APPS = true

    /** lrcmux first, then BetterLyrics, then LRCLIB. */
    const val DEF_PROVIDER_ORDER = "lrcmux,betterlyrics,lrclib"

    /** Range offered by the offset slider, in ms. */
    const val SYNC_OFFSET_MIN = -1500
    const val SYNC_OFFSET_MAX = 1500

    /** Below the AOD clock and notification icons, above the lock icon on most layouts. */
    const val DEF_AOD_POSITION_PERCENT = 70

    /** Range offered by the AOD position slider, as % of screen height. */
    const val AOD_POSITION_PERCENT_MIN = 15
    const val AOD_POSITION_PERCENT_MAX = 90

    /** Range offered by the max-width slider, as % of screen width. */
    const val MAX_WIDTH_PERCENT_MIN = 20
    const val MAX_WIDTH_PERCENT_MAX = 80

    /** Swatches offered in the config UI. */
    val PRESETS = listOf(
        0xFFFFFFFF.toInt(), // white
        0xFF000000.toInt(), // black
        0xFFFF5252.toInt(), // red
        0xFFFF9800.toInt(), // orange
        0xFFFFEB3B.toInt(), // yellow
        0xFF4CAF50.toInt(), // green
        0xFF00E5FF.toInt(), // cyan
        0xFF448AFF.toInt(), // blue
        0xFFB388FF.toInt(), // purple
        0xFFFF80AB.toInt(), // pink
    )

    /**
     * True when [of] got a world-readable file, i.e. LSPosed is active for this module
     * and SystemUI can read the settings. False means changes stay inside the app.
     */
    @Volatile
    var sharedWithHook: Boolean = false
        private set

    /**
     * Returns the SharedPreferences visible to SystemUI: libxposed `RemotePreferences` on
     * API 101+ frameworks, falling back to `MODE_WORLD_READABLE` on legacy LSPosed (v93),
     * and finally `MODE_PRIVATE` when the module is inactive.
     */
    @SuppressLint("WorldReadableFiles")
    @Suppress("DEPRECATION")
    fun of(context: Context): SharedPreferences {
        val remote = io.github.afrizz19.statusbarlyric.StatusBarLyricApp.remotePreferences
        if (remote != null) {
            sharedWithHook = true
            // One-time seed/migration into RemotePreferences so upgrades keep existing settings.
            if (!remote.contains(KEY_TEXT_COLOR)) {
                val local = runCatching { context.getSharedPreferences(FILE, Context.MODE_PRIVATE) }.getOrNull()
                if (local != null && local.contains(KEY_TEXT_COLOR)) {
                    save(remote, style(local))
                } else {
                    setTextColor(remote, FOLLOW_CLOCK)
                }
            }
            return remote
        }
        return (runCatching { context.getSharedPreferences(FILE, Context.MODE_WORLD_READABLE) }
            .onSuccess { sharedWithHook = true }
            .onFailure { sharedWithHook = false }
            .getOrElse { context.getSharedPreferences(FILE, Context.MODE_PRIVATE) })
            .also {
                // The file isn't written to disk until the first edit, and until it
                // exists the hook has nothing to read. Seed it on first launch.
                if (!it.contains(KEY_TEXT_COLOR)) setTextColor(it, FOLLOW_CLOCK)
            }
    }

    fun textColor(prefs: SharedPreferences): Int =
        prefs.getInt(KEY_TEXT_COLOR, FOLLOW_CLOCK)

    fun setTextColor(prefs: SharedPreferences, color: Int) {
        prefs.edit { putInt(KEY_TEXT_COLOR, color) }
    }

    /**
     * Everything that affects how the lyric is painted, read in one go. Distances are
     * in dp — the hook converts them using the status bar's own density.
     *
     * [textColor] is the **sung** colour in word mode, so a track with no word data
     * (drawn entirely sung) looks exactly like line mode does today.
     */
    data class Style(
        val textColor: Int,
        val shadowOn: Boolean,
        val shadowColor: Int,
        val shadowRadiusDp: Float,
        val shadowDxDp: Float,
        val shadowDyDp: Float,
        val outlineOn: Boolean,
        val outlineColor: Int,
        val outlineWidthDp: Float,
        val syncOffsetMs: Int,
        val mode: Int,
        val wordDimColor: Int,
        val wordDimAlpha: Float,
        val wordSmooth: Boolean,
        val maxWidthPercent: Int = DEF_MAX_WIDTH_PERCENT,
        val marquee: Boolean = false,
        val hideOnLockScreen: Boolean = false,
        val ignoreVideoApps: Boolean = DEF_IGNORE_VIDEO_APPS,
        val blockedPackagesRaw: String = "",
        val providerOrder: String = DEF_PROVIDER_ORDER,
        val aodEnabled: Boolean = false,
        val aodPositionPercent: Int = DEF_AOD_POSITION_PERCENT,
        val landscapeOverlay: Boolean = false,
        val landscapeWord: Boolean = false,
    ) {
        companion object {
            val DEFAULT = Style(
                textColor = FOLLOW_CLOCK,
                shadowOn = false,
                shadowColor = BLACK,
                shadowRadiusDp = DEF_SHADOW_RADIUS,
                shadowDxDp = DEF_SHADOW_DX,
                shadowDyDp = DEF_SHADOW_DY,
                outlineOn = false,
                outlineColor = BLACK,
                outlineWidthDp = DEF_OUTLINE_WIDTH,
                syncOffsetMs = DEF_SYNC_OFFSET,
                mode = MODE_LINE,
                wordDimColor = DERIVE_DIM,
                wordDimAlpha = DEF_WORD_DIM_ALPHA,
                wordSmooth = false,
                maxWidthPercent = DEF_MAX_WIDTH_PERCENT,
                marquee = false,
                hideOnLockScreen = false,
                ignoreVideoApps = DEF_IGNORE_VIDEO_APPS,
                blockedPackagesRaw = "",
                providerOrder = DEF_PROVIDER_ORDER,
                aodEnabled = false,
                aodPositionPercent = DEF_AOD_POSITION_PERCENT,
                landscapeOverlay = false,
                landscapeWord = false,
            )
        }
    }

    fun clampMaxWidthPercent(percent: Int): Int =
        percent.coerceIn(MAX_WIDTH_PERCENT_MIN, MAX_WIDTH_PERCENT_MAX)

    fun clampAodPositionPercent(percent: Int): Int =
        percent.coerceIn(AOD_POSITION_PERCENT_MIN, AOD_POSITION_PERCENT_MAX)

    fun maxWidthPx(screenWidthPx: Int, maxWidthPercent: Int): Int =
        (screenWidthPx * (clampMaxWidthPercent(maxWidthPercent) / 100f)).toInt().coerceAtLeast(1)

    /**
     * Resolves the unsung colour for a given sung colour: the explicit setting when there
     * is one, else the sung colour faded to [Style.wordDimAlpha].
     */
    fun dimColorFor(style: Style, sungColor: Int): Int {
        if (style.wordDimColor != DERIVE_DIM) return style.wordDimColor
        val alpha = (((sungColor ushr 24) and 0xFF) * style.wordDimAlpha)
            .toInt().coerceIn(0, 255)
        return (alpha shl 24) or (sungColor and 0x00FFFFFF)
    }

    fun style(prefs: SharedPreferences): Style = Style(
        textColor = prefs.getInt(KEY_TEXT_COLOR, FOLLOW_CLOCK),
        shadowOn = prefs.getBoolean(KEY_SHADOW_ON, false),
        shadowColor = prefs.getInt(KEY_SHADOW_COLOR, BLACK),
        shadowRadiusDp = prefs.getFloat(KEY_SHADOW_RADIUS, DEF_SHADOW_RADIUS),
        shadowDxDp = prefs.getFloat(KEY_SHADOW_DX, DEF_SHADOW_DX),
        shadowDyDp = prefs.getFloat(KEY_SHADOW_DY, DEF_SHADOW_DY),
        outlineOn = prefs.getBoolean(KEY_OUTLINE_ON, false),
        outlineColor = prefs.getInt(KEY_OUTLINE_COLOR, BLACK),
        outlineWidthDp = prefs.getFloat(KEY_OUTLINE_WIDTH, DEF_OUTLINE_WIDTH),
        syncOffsetMs = prefs.getInt(KEY_SYNC_OFFSET, DEF_SYNC_OFFSET),
        mode = prefs.getInt(KEY_LYRIC_MODE, MODE_LINE),
        wordDimColor = prefs.getInt(KEY_WORD_DIM_COLOR, DERIVE_DIM),
        wordDimAlpha = prefs.getFloat(KEY_WORD_DIM_ALPHA, DEF_WORD_DIM_ALPHA),
        wordSmooth = prefs.getBoolean(KEY_WORD_SMOOTH, false),
        maxWidthPercent = clampMaxWidthPercent(
            prefs.getInt(KEY_MAX_WIDTH_PERCENT, DEF_MAX_WIDTH_PERCENT)
        ),
        marquee = prefs.getBoolean(KEY_MARQUEE, false),
        hideOnLockScreen = prefs.getBoolean(KEY_HIDE_ON_LOCK_SCREEN, false),
        ignoreVideoApps = prefs.getBoolean(KEY_IGNORE_VIDEO_APPS, DEF_IGNORE_VIDEO_APPS),
        blockedPackagesRaw = prefs.getString(KEY_BLOCKED_PACKAGES, "").orEmpty(),
        providerOrder = ProviderOrder.upgradeLegacy(
            prefs.getString(KEY_PROVIDER_ORDER, DEF_PROVIDER_ORDER) ?: DEF_PROVIDER_ORDER,
        ),
        aodEnabled = prefs.getBoolean(KEY_AOD_ENABLED, false),
        aodPositionPercent = clampAodPositionPercent(
            prefs.getInt(KEY_AOD_POSITION_PERCENT, DEF_AOD_POSITION_PERCENT)
        ),
        landscapeOverlay = prefs.getBoolean(KEY_LANDSCAPE_OVERLAY, false),
        landscapeWord = prefs.getBoolean(KEY_LANDSCAPE_WORD, false),
    )

    fun save(prefs: SharedPreferences, style: Style) {
        prefs.edit {
            putInt(KEY_TEXT_COLOR, style.textColor)
            putBoolean(KEY_SHADOW_ON, style.shadowOn)
            putInt(KEY_SHADOW_COLOR, style.shadowColor)
            putFloat(KEY_SHADOW_RADIUS, style.shadowRadiusDp)
            putFloat(KEY_SHADOW_DX, style.shadowDxDp)
            putFloat(KEY_SHADOW_DY, style.shadowDyDp)
            putBoolean(KEY_OUTLINE_ON, style.outlineOn)
            putInt(KEY_OUTLINE_COLOR, style.outlineColor)
            putFloat(KEY_OUTLINE_WIDTH, style.outlineWidthDp)
            putInt(KEY_SYNC_OFFSET, style.syncOffsetMs)
            putInt(KEY_LYRIC_MODE, style.mode)
            putInt(KEY_WORD_DIM_COLOR, style.wordDimColor)
            putFloat(KEY_WORD_DIM_ALPHA, style.wordDimAlpha)
            putBoolean(KEY_WORD_SMOOTH, style.wordSmooth)
            putInt(KEY_MAX_WIDTH_PERCENT, clampMaxWidthPercent(style.maxWidthPercent))
            putBoolean(KEY_MARQUEE, style.marquee)
            putBoolean(KEY_HIDE_ON_LOCK_SCREEN, style.hideOnLockScreen)
            putBoolean(KEY_IGNORE_VIDEO_APPS, style.ignoreVideoApps)
            putString(KEY_BLOCKED_PACKAGES, style.blockedPackagesRaw)
            putString(KEY_PROVIDER_ORDER, style.providerOrder)
            putBoolean(KEY_AOD_ENABLED, style.aodEnabled)
            putInt(KEY_AOD_POSITION_PERCENT, clampAodPositionPercent(style.aodPositionPercent))
            putBoolean(KEY_LANDSCAPE_OVERLAY, style.landscapeOverlay)
            putBoolean(KEY_LANDSCAPE_WORD, style.landscapeWord)
        }
    }

    fun parsePackageList(raw: String): Set<String> {
        if (raw.isBlank()) return emptySet()
        return raw.split(',', ';', ' ', '\n', '\r', '\t')
            .asSequence()
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    /** Parses `#RGB`, `#RRGGBB` or `#AARRGGBB`; null if it isn't a colour. */
    fun parseHex(input: String): Int? {
        val hex = input.trim().removePrefix("#")
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val expanded = when (hex.length) {
            3 -> "FF" + hex.map { "$it$it" }.joinToString("")
            6 -> "FF$hex"
            8 -> hex
            else -> return null
        }
        val value = expanded.toLongOrNull(16) ?: return null
        return value.toInt()
    }

    fun toHex(color: Int): String = String.format(Locale.US, "#%08X", color)
}
