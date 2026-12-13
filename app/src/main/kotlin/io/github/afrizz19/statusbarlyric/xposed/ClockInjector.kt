package io.github.afrizz19.statusbarlyric.xposed

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible

/**
 * Shared SystemUI clock-attachment logic used by both the modern libxposed API 101+
 * module ([ModernSystemUiLyricModule]) and the legacy API 82/93 hook ([SystemUiLyricHook]).
 */
internal object ClockInjector {
    const val TAG = "StatusBarLyric16"
    const val SYSTEM_UI = "com.android.systemui"
    private const val STATUS_BAR_CLOCK_ID = "clock"

    val CLOCK_CLASSES = listOf(
        "com.android.systemui.statusbar.policy.Clock",
        "com.android.systemui.statusbar.views.Clock",
    )

    fun attach(clock: TextView) {
        // SystemUI has several Clock instances (status bar, keyguard, quick settings).
        // Only the status bar one is called "clock".
        val idName = runCatching {
            clock.resources.getResourceEntryName(clock.id)
        }.getOrNull()
        if (idName != STATUS_BAR_CLOCK_ID) return

        val parent = clock.parent as? ViewGroup ?: return

        if (LyricController.isMotionLayoutParent(parent)) {
            LyricController.observeQsHeader(parent)
            HookLog.log(
                "$TAG: observing ${parent.javaClass.name} as QS header " +
                    "(parentId=${runCatching { parent.resources.getResourceEntryName(parent.id) }.getOrNull()})",
            )
            return
        }

        // Idempotent: onAttachedToWindow fires again after every SystemUI relayout.
        if (parent.findViewWithTag<View>(LyricView.TAG_LYRIC) != null) return

        val lyricView = LyricView.create(clock)
        parent.addView(lyricView, parent.indexOfChild(clock) + 1)

        HookLog.log(
            "$TAG: injected into ${parent.javaClass.name} " +
                "(clockVisible=${clock.isVisible}, " +
                "composeSibling=${!clock.isVisible && LyricController.findComposeClockSibling(parent) != null}, " +
                "parentId=${runCatching { parent.resources.getResourceEntryName(parent.id) }.getOrNull()})",
        )
        LyricController.start(clock.context.applicationContext ?: clock.context, lyricView, clock)
    }
}
