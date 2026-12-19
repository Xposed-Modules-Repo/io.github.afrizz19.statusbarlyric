package io.github.afrizz19.statusbarlyric.xposed

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.text.LineBreaker
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import io.github.afrizz19.statusbarlyric.api.TimedWord
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs
import java.lang.ref.WeakReference

/**
 * EXPERIMENTAL: in landscape, while a fullscreen app (a game, say) hides the status bar,
 * shows the current lyric line in the top-left corner on a semi-transparent dark box.
 *
 * SystemUI adds a small window of its own above apps. It never takes focus or touches, so
 * taps go straight through to the app below. The window also tells us, through the standard
 * [WindowInsets] API, whether the status bar is currently visible and where the camera
 * cutout is.
 *
 * The window exists only while the setting is on. Main thread only.
 */
// One window owned by this process for as long as the setting is on, so a static strong
// reference is intended; it is removed in [setEnabled] when the setting is turned off.
@SuppressLint("StaticFieldLeak")
internal object LandscapeLyricOverlay {

    private const val TAG = ClockInjector.TAG

    /**
     * `WindowManager.LayoutParams.TYPE_SECURE_SYSTEM_OVERLAY` (hidden): above apps, allowed
     * for SystemUI, which holds INTERNAL_SYSTEM_WINDOW.
     */
    private const val TYPE_SECURE_SYSTEM_OVERLAY = 2015

    private const val TEXT_SIZE_SP = 14f
    private const val MARGIN_DP = 12f
    private const val BOX_PAD_H_DP = 12f
    private const val BOX_PAD_V_DP = 6f
    private const val BOX_RADIUS_DP = 12f
    private const val BOX_COLOR = 0x99000000.toInt() // 60% black
    private const val MAX_WIDTH_FRACTION = 0.45f
    private const val SHADE_FIND_RETRY_MS = 5_000L

    private var appContext: Context? = null
    private var windowManager: WindowManager? = null
    private var root: FrameLayout? = null
    private var box: TextView? = null
    private var addFailed = false

    /** From the window's insets: hidden while a fullscreen app has hidden the status bar. */
    private var statusBarVisible = true
    /** Padding applied for the current cutout as (left, top); null until the first insets. */
    private var appliedPadding: Pair<Int, Int>? = null
    private var loggedState: String? = null

    private var shownText: String? = null
    /** Characters of [shownText] currently visible (word-by-word reveal). */
    private var shownChars = -1
    private var shownColor = 0

    /** Weak: SystemUI may rebuild its shade window. Null until found. */
    private var shadeRef: WeakReference<ViewGroup>? = null
    /** Null until the first attempt. */
    private var lastShadeFindMs: Long? = null
    private var loggedShadeLookup = false

    fun init(context: Context) {
        if (appContext == null) appContext = context
    }

    /** Adds the window when the setting turns on and removes it when it turns off. */
    fun setEnabled(enabled: Boolean) {
        if (enabled) ensureWindow() else removeWindow()
    }

    /**
     * Shows [line] top-left when the screen is landscape and the status bar is hidden.
     * With word-by-word on, only the words of [words] that have started by [positionMs]
     * are visible.
     */
    fun update(
        line: String?,
        words: List<TimedWord>?,
        positionMs: Long,
        style: LyricPrefs.Style,
        isLocked: () -> Boolean,
    ) {
        val r = root ?: return
        val b = box ?: return
        val landscape = r.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val shadeOpen = isShadeOpen()
        // The status bar a swipe brings back is hidden from our insets; SystemUI is told instead.
        val transient = TransientStatusBar.isShowing()
        logStateOnce(landscape, shadeOpen, transient)

        val text = LandscapePolicy.overlayText(
            enabled = style.landscapeOverlay,
            landscape = landscape,
            statusBarVisible = statusBarVisible || transient,
            shadeOpen = shadeOpen,
            // A binder call, so only asked once everything else says "show".
            isLocked = isLocked,
            line = line,
        )
        if (text == null) {
            hide()
            return
        }
        val color = LandscapePolicy.textColor(style.textColor)
        if (color != shownColor) {
            shownColor = color
            b.setTextColor(color)
        }
        val chars = if (style.landscapeWord) {
            LandscapePolicy.revealedChars(text, words, positionMs)
        } else {
            text.length
        }
        if (chars == 0) {
            // Nothing sung yet: no empty box.
            hide()
            return
        }
        if (text != shownText || chars != shownChars) {
            shownText = text
            shownChars = chars
            b.text = revealed(text, chars)
        }
        if (b.visibility != View.VISIBLE) b.visibility = View.VISIBLE
    }

    /**
     * [text] with everything after the first [chars] characters drawn transparent: the
     * hidden words keep their place, so the box keeps its size and the words don't move
     * as more of the line appears.
     */
    private fun revealed(text: String, chars: Int): CharSequence {
        if (chars >= text.length) return text
        return SpannableString(text).apply {
            setSpan(
                ForegroundColorSpan(Color.TRANSPARENT),
                chars,
                text.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
    }

    fun hide() {
        val b = box ?: return
        if (b.visibility != View.GONE) b.visibility = View.GONE
        shownText = null
        shownChars = -1
    }

    /**
     * True while the notification shade is pulled down. Our window sits above the shade, so
     * without this the box would cover notifications and quick settings. If the shade window
     * can't be found the answer is false and the overlay behaves as before.
     */
    private fun isShadeOpen(): Boolean {
        val shade = shadeRef?.get()?.takeIf { it.isAttachedToWindow } ?: findShade() ?: return false
        return ShadeWindow.isShowing(shade)
    }

    private fun findShade(): ViewGroup? {
        shadeRef = null
        val now = SystemClock.uptimeMillis()
        if (!AodPolicy.isDue(now, lastShadeFindMs, SHADE_FIND_RETRY_MS)) return null
        lastShadeFindMs = now
        val shade = try {
            ShadeWindow.findRoot()
        } catch (t: Throwable) {
            if (!loggedShadeLookup) {
                loggedShadeLookup = true
                HookLog.log("$TAG: landscape overlay: shade lookup failed: ${Log.getStackTraceString(t)}")
            }
            return null
        }
        if (shade == null) {
            if (!loggedShadeLookup) {
                loggedShadeLookup = true
                HookLog.log("$TAG: landscape overlay: no '${ShadeWindow.TITLE}' window found; it stays over the pulled-down shade")
            }
            return null
        }
        shadeRef = WeakReference(shade)
        return shade
    }

    private fun logStateOnce(landscape: Boolean, shadeOpen: Boolean, transient: Boolean) {
        val state = "landscape=$landscape statusBarVisible=$statusBarVisible " +
            "swipedStatusBar=$transient shadeOpen=$shadeOpen"
        if (state != loggedState) {
            loggedState = state
            HookLog.log("$TAG: landscape overlay: $state")
        }
    }

    private fun ensureWindow() {
        if (root != null || addFailed) return
        val base = appContext ?: return
        try {
            val display = base.getSystemService(DisplayManager::class.java)
                ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
            // A window context keeps this window's resources (orientation) in step with the
            // display. Context.createWindowContext(Display, …) is API 31; this form is API 30.
            val ctx = base.createDisplayContext(display).createOverlayWindowContext()
            val wm = ctx.getSystemService(WindowManager::class.java) ?: return
            val density = ctx.resources.displayMetrics.density

            val text = createBox(ctx, density)
            val container = FrameLayout(ctx).apply {
                // The container stays visible even when the box is gone, so the window keeps
                // receiving insets and we always know whether the status bar is showing.
                addView(text, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ))
                setOnApplyWindowInsetsListener { v, insets -> onInsets(v, insets, density) }
            }

            wm.addView(container, layoutParams())
            windowManager = wm
            root = container
            box = text
            HookLog.log("$TAG: landscape overlay window added")
        } catch (t: Throwable) {
            // Don't retry every tick: log once and leave the status bar lyric as it is.
            addFailed = true
            HookLog.log("$TAG: landscape overlay unavailable: ${Log.getStackTraceString(t)}")
        }
    }

    // The overlay type is hidden from the SDK, so lint doesn't know it as a window type.
    @SuppressLint("WrongConstant")
    private fun Context.createOverlayWindowContext(): Context =
        createWindowContext(TYPE_SECURE_SYSTEM_OVERLAY, null)

    private fun removeWindow() {
        val r = root ?: return
        runCatching { windowManager?.removeViewImmediate(r) }
        root = null
        box = null
        windowManager = null
        shownText = null
        shownChars = -1
        shownColor = 0
        loggedState = null
        statusBarVisible = true
        appliedPadding = null
        shadeRef = null
        lastShadeFindMs = null
        HookLog.log("$TAG: landscape overlay window removed")
    }

    private fun onInsets(v: View, insets: WindowInsets, density: Float): WindowInsets {
        statusBarVisible = insets.isVisible(WindowInsets.Type.statusBars())
        val cutout = insets.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout())
        val margin = (MARGIN_DP * density).toInt()
        val padding = LandscapePolicy.edgeOffsetPx(cutout.left, margin) to
            LandscapePolicy.edgeOffsetPx(cutout.top, margin)
        if (padding != appliedPadding) {
            appliedPadding = padding
            v.setPadding(padding.first, padding.second, 0, 0)
        }
        return insets
    }

    private fun createBox(ctx: Context, density: Float): TextView = TextView(ctx).apply {
        visibility = View.GONE
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SIZE_SP)
        setTextColor(LandscapePolicy.DEFAULT_TEXT_COLOR)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        // Greedy line breaks, so they don't shift as the word-by-word reveal changes spans.
        breakStrategy = LineBreaker.BREAK_STRATEGY_SIMPLE
        maxWidth = (ctx.resources.displayMetrics.widthPixels.coerceAtLeast(
            ctx.resources.displayMetrics.heightPixels,
        ) * MAX_WIDTH_FRACTION).toInt()
        setPadding(
            (BOX_PAD_H_DP * density).toInt(),
            (BOX_PAD_V_DP * density).toInt(),
            (BOX_PAD_H_DP * density).toInt(),
            (BOX_PAD_V_DP * density).toInt(),
        )
        background = GradientDrawable().apply {
            setColor(BOX_COLOR)
            cornerRadius = BOX_RADIUS_DP * density
        }
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    @SuppressLint("WrongConstant") // TYPE_SECURE_SYSTEM_OVERLAY is hidden from the SDK.
    private fun layoutParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            TYPE_SECURE_SYSTEM_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "StatusBarLyricLandscape"
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            // Android 12+ blocks touches that pass through windows it doesn't trust. SystemUI's
            // own overlays are trusted; mark ours the same way so game taps are never eaten.
            runCatching { javaClass.getMethod("setTrustedOverlay").invoke(this) }
        }
}
