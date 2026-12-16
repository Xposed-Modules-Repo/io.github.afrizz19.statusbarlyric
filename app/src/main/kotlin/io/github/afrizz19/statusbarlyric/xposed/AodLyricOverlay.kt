package io.github.afrizz19.statusbarlyric.xposed

import android.content.Context
import android.hardware.display.DisplayManager
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs
import java.lang.ref.WeakReference

/**
 * EXPERIMENTAL: shows the current lyric line on the Always-on display.
 *
 * The status bar is hidden on AOD. The AOD clock is drawn by SystemUI inside its
 * notification shade window, whose internal layout differs a lot between Android versions
 * and ROMs, so instead of hooking a particular keyguard view this adds one plain
 * [TextView] as the top-most child of that window's root and shows it only while the
 * display is dozing.
 *
 * To stay friendly to an OLED panel and the battery on AOD: whole lines only (no karaoke
 * sweep, no animation), a redraw only when the line changes, a softer white, and a small
 * position shift every [AodPolicy.BURN_IN_SHIFT_MS].
 *
 * Only works where SystemUI itself draws the AOD (AOSP, Pixel and most custom ROMs). OEM
 * AOD apps (Samsung, MIUI/HyperOS, ColorOS) draw it in a separate app this never sees.
 *
 * Main thread only.
 */
internal object AodLyricOverlay {

    private const val TAG = ClockInjector.TAG
    private const val TAG_VIEW = "status_bar_lyric_aod"

    /** Title SystemUI gives its notification shade window, which hosts the keyguard and AOD. */
    private const val SHADE_WINDOW_TITLE = "NotificationShade"

    private const val TEXT_SIZE_SP = 18f
    private const val TEXT_COLOR = 0xD9FFFFFF.toInt() // ~85% white: easier on OLED than pure white
    private const val SIDE_PADDING_DP = 32f
    private const val BURN_IN_DX_DP = 6f
    private const val BURN_IN_DY_DP = 10f

    private const val STATE_CHECK_MS = 250L
    private const val FIND_RETRY_MS = 5_000L

    private var displayManager: DisplayManager? = null
    private var display: Display? = null
    /** Null until the first check. */
    private var lastStateCheckMs: Long? = null
    private var dozing = false
    private var loggedState: Int? = null

    /** Weak, like [LyricController]'s slots: SystemUI may rebuild its shade window. */
    private var viewRef: WeakReference<TextView>? = null
    /** Null until the first attempt. */
    private var lastFindAttemptMs: Long? = null
    private var loggedMissingShade = false
    private var loggedLookupError = false
    private var shownText: String? = null
    private var shiftStep = 0L
    private var lastShiftMs = 0L

    fun init(context: Context) {
        if (displayManager != null) return
        displayManager = context.getSystemService(DisplayManager::class.java)
        display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
    }

    /** True while the default display is in an AOD state. Re-read at most every [STATE_CHECK_MS]. */
    fun isDozing(nowMs: Long): Boolean {
        if (AodPolicy.isDue(nowMs, lastStateCheckMs, STATE_CHECK_MS)) {
            lastStateCheckMs = nowMs
            val state = runCatching { display?.state }.getOrNull() ?: Display.STATE_UNKNOWN
            dozing = AodPolicy.isDozeState(state)
            if (state != loggedState) {
                loggedState = state
                HookLog.log("$TAG: AOD display state=$state (dozing=$dozing)")
            }
        }
        return dozing
    }

    /** Shows [text] on AOD, or hides the AOD lyric when null. */
    fun update(text: String?, style: LyricPrefs.Style, nowMs: Long) {
        if (text == null) {
            hide()
            return
        }
        val v = ensureView(nowMs) ?: return

        if (text != shownText) {
            shownText = text
            v.text = text
        }
        if (v.visibility != View.VISIBLE) {
            v.visibility = View.VISIBLE
            lastShiftMs = nowMs
        }
        if (nowMs - lastShiftMs >= AodPolicy.BURN_IN_SHIFT_MS) {
            lastShiftMs = nowMs
            shiftStep++
        }
        position(v, style.aodPositionPercent)
    }

    fun hide() {
        val v = viewRef?.get() ?: return
        if (v.visibility != View.GONE) v.visibility = View.GONE
        shownText = null
    }

    private fun position(v: TextView, positionPercent: Int) {
        val parent = v.parent as? View ?: return
        // Heights are only known after a layout pass; the next tick (100 ms) corrects it.
        if (parent.height <= 0 || v.height <= 0) return
        val density = v.resources.displayMetrics.density
        val (dx, dy) = AodPolicy.burnInOffset(
            step = shiftStep,
            maxDxPx = (BURN_IN_DX_DP * density).toInt(),
            maxDyPx = (BURN_IN_DY_DP * density).toInt(),
        )
        val top = AodPolicy.topPx(parent.height, v.height, positionPercent, dy).toFloat()
        // Only touch properties that changed: every change is a frame on the AOD.
        if (v.translationY != top) v.translationY = top
        if (v.translationX != dx.toFloat()) v.translationX = dx.toFloat()
    }

    /** Our view inside the shade window, creating or re-creating it as needed. */
    private fun ensureView(nowMs: Long): TextView? {
        viewRef?.get()?.let { if (it.isAttachedToWindow) return it }
        viewRef = null
        shownText = null

        if (!AodPolicy.isDue(nowMs, lastFindAttemptMs, FIND_RETRY_MS)) return null
        lastFindAttemptMs = nowMs

        val root = findShadeRoot()
        if (root == null) {
            if (!loggedMissingShade) {
                loggedMissingShade = true
                HookLog.log("$TAG: AOD lyric: no '$SHADE_WINDOW_TITLE' window found; AOD lyrics unavailable on this ROM")
            }
            return null
        }

        root.findViewWithTag<TextView>(TAG_VIEW)?.let {
            viewRef = WeakReference(it)
            return it
        }

        val created = createView(root.context)
        val params = if (root is FrameLayout) {
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            )
        } else {
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        root.addView(created, params)
        viewRef = WeakReference(created)
        HookLog.log("$TAG: AOD lyric attached to ${root.javaClass.name}")
        return created
    }

    private fun createView(context: Context): TextView = TextView(context).apply {
        tag = TAG_VIEW
        visibility = View.GONE
        gravity = Gravity.CENTER
        setTextColor(TEXT_COLOR)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SIZE_SP)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        val side = (SIDE_PADDING_DP * resources.displayMetrics.density).toInt()
        setPadding(side, 0, side, 0)
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        // Draw above the keyguard's own children, without casting a shadow.
        outlineProvider = null
        translationZ = 1000f
    }

    /**
     * The root view of SystemUI's notification shade window, found through the process's
     * own [WindowManager] bookkeeping (SystemUI is a platform app, so the hidden
     * `WindowManagerGlobal` is reachable).
     */
    private fun findShadeRoot(): ViewGroup? = try {
        val globalClass = Class.forName("android.view.WindowManagerGlobal")
        val global = globalClass.getMethod("getInstance").invoke(null)
        val lock = globalClass.getDeclaredField("mLock").apply { isAccessible = true }.get(global)
        val viewsField = globalClass.getDeclaredField("mViews").apply { isAccessible = true }
        val roots = synchronized(lock!!) {
            @Suppress("UNCHECKED_CAST")
            ArrayList(viewsField.get(global) as List<View>)
        }
        roots.firstOrNull { root ->
            (root.layoutParams as? WindowManager.LayoutParams)?.title?.toString() == SHADE_WINDOW_TITLE
        } as? ViewGroup
    } catch (t: Throwable) {
        if (!loggedLookupError) {
            loggedLookupError = true
            HookLog.log("$TAG: AOD lyric: window lookup failed: ${Log.getStackTraceString(t)}")
        }
        null
    }
}
