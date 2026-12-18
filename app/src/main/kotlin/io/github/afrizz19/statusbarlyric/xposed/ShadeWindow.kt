package io.github.afrizz19.statusbarlyric.xposed

import android.view.View
import android.view.ViewGroup
import android.view.WindowManager

/**
 * SystemUI's notification shade window, which hosts the shade, the keyguard and the AOD.
 *
 * Found through the process's own [WindowManager] bookkeeping: SystemUI is a platform app,
 * so the hidden `WindowManagerGlobal` is reachable.
 */
internal object ShadeWindow {

    /** Title SystemUI gives its notification shade window. */
    const val TITLE = "NotificationShade"

    /** The window's root view, or null if there is none. Throws if the lookup itself fails. */
    fun findRoot(): ViewGroup? {
        val globalClass = Class.forName("android.view.WindowManagerGlobal")
        val global = globalClass.getMethod("getInstance").invoke(null)
        val lock = globalClass.getDeclaredField("mLock").apply { isAccessible = true }.get(global)
        val viewsField = globalClass.getDeclaredField("mViews").apply { isAccessible = true }
        val roots = synchronized(lock!!) {
            @Suppress("UNCHECKED_CAST")
            ArrayList(viewsField.get(global) as List<View>)
        }
        return roots.firstOrNull { root ->
            (root.layoutParams as? WindowManager.LayoutParams)?.title?.toString() == TITLE
        } as? ViewGroup
    }

    /**
     * True while the window is showing. SystemUI keeps it invisible while the shade is
     * collapsed and makes it visible as soon as the shade starts to be pulled down (also for
     * the lock screen, the bouncer and heads-up notifications).
     */
    fun isShowing(root: View): Boolean =
        root.isAttachedToWindow && root.visibility == View.VISIBLE
}
