package io.github.afrizz19.statusbarlyric.xposed

import android.util.Log

/**
 * Framework-agnostic logging sink for SystemUI hook code so shared classes
 * ([LyricController], [LyricView], [HookPrefs], [ClockInjector]) never reference
 * `de.robv.android.xposed.XposedBridge` directly.
 */
internal object HookLog {
    private const val TAG = "StatusBarLyric16"

    @Volatile
    private var sink: ((String) -> Unit)? = null

    fun setSink(logger: (String) -> Unit) {
        sink = logger
    }

    fun log(message: String) {
        val active = sink
        if (active != null) {
            runCatching { active(message) }
        } else {
            Log.i(TAG, message)
        }
    }
}
