package io.github.afrizz19.statusbarlyric.xposed

import android.annotation.SuppressLint
import android.os.SystemClock
import android.util.Log
import android.view.Display
import java.lang.reflect.Method

/**
 * Tracks the status bar that a swipe from the top edge brings back for a few seconds over a
 * fullscreen app (a "transient" status bar).
 *
 * Android hides transient bars from every window's insets, so apps don't re-layout, which
 * means [LandscapeLyricOverlay]'s own window can't see it. The system tells SystemUI through
 * `CommandQueue.showTransient` / `abortTransient`; both entry points hook those methods and
 * forward the calls to [onCall].
 */
internal object TransientStatusBar {

    const val COMMAND_QUEUE = "com.android.systemui.statusbar.CommandQueue"
    private const val SHOW = "showTransient"
    private const val ABORT = "abortTransient"

    /** When the transient status bar was last shown (uptime ms); null while hidden. */
    @Volatile
    private var shownAtMs: Long? = null
    private var loggedCall = false

    /** The `showTransient` / `abortTransient` overloads to hook, or none if the class is missing. */
    // Loading SystemUI's own class from its class loader is the point of the hook.
    @SuppressLint("PrivateApi")
    fun methods(classLoader: ClassLoader): List<Method> {
        val clazz = runCatching { Class.forName(COMMAND_QUEUE, false, classLoader) }.getOrNull()
        if (clazz == null) {
            HookLog.log("${ClockInjector.TAG}: no $COMMAND_QUEUE; landscape lyrics can't see the swiped-in status bar")
            return emptyList()
        }
        return clazz.declaredMethods.filter { it.name == SHOW || it.name == ABORT }
    }

    /** Called (on a binder thread) after `CommandQueue.[name]` ran with [args]. */
    fun onCall(name: String, args: List<Any?>) {
        try {
            if (args.getOrNull(0) != Display.DEFAULT_DISPLAY) return
            if (!LandscapePolicy.includesStatusBar(args.getOrNull(1))) return
            shownAtMs = if (name == SHOW) SystemClock.uptimeMillis() else null
            if (!loggedCall) {
                loggedCall = true
                HookLog.log("${ClockInjector.TAG}: transient status bar seen ($name)")
            }
        } catch (t: Throwable) {
            HookLog.log("${ClockInjector.TAG}: transient status bar: ${Log.getStackTraceString(t)}")
        }
    }

    /** True while the swiped-in status bar is on screen. */
    fun isShowing(nowMs: Long = SystemClock.uptimeMillis()): Boolean =
        LandscapePolicy.transientShowing(shownAtMs, nowMs)
}
