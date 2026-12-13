package io.github.afrizz19.statusbarlyric.xposed

import android.content.SharedPreferences
import io.github.afrizz19.statusbarlyric.BuildConfig
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs

/**
 * Reads the config app's settings from inside SystemUI.
 *
 * Uses libxposed `RemotePreferences` when attached by [ModernSystemUiLyricModule], and
 * lazily falls back to legacy `XSharedPreferences` only when running under API 82/93.
 */
object HookPrefs {

    private const val TAG = "StatusBarLyric16"

    @Volatile
    private var remotePrefs: SharedPreferences? = null

    fun attachRemotePreferences(prefs: SharedPreferences) {
        remotePrefs = prefs
        HookLog.log("$TAG: attached libxposed remote preferences")
    }

    /** Everything that affects painting, or defaults if settings are not readable yet. */
    fun style(nowMs: Long): LyricPrefs.Style {
        val remote = remotePrefs
        if (remote != null) {
            return runCatching { LyricPrefs.style(remote) }.getOrDefault(LyricPrefs.Style.DEFAULT)
        }
        val legacy = LegacyXPrefs.current(nowMs) ?: return LyricPrefs.Style.DEFAULT
        return LyricPrefs.style(legacy)
    }

    /**
     * Isolated in a nested object so `de.robv.android.xposed.XSharedPreferences` is never
     * loaded by the JVM when running under a pure libxposed API 101+ framework.
     */
    private object LegacyXPrefs {
        private const val RELOAD_MS = 1000L
        private const val RETRY_CONSTRUCT_MS = 5000L

        private var prefs: de.robv.android.xposed.XSharedPreferences? = null
        private var lastReload = 0L
        private var lastConstruct = 0L
        private var accessible = false
        private var warned = false
        private var loggedLoaded = false

        fun current(nowMs: Long): SharedPreferences? {
            var existing = prefs
            if (existing == null ||
                (!accessible && nowMs - lastConstruct >= RETRY_CONSTRUCT_MS)
            ) {
                lastConstruct = nowMs
                existing = runCatching {
                    de.robv.android.xposed.XSharedPreferences(BuildConfig.APPLICATION_ID, LyricPrefs.FILE)
                }.getOrNull()?.also {
                    prefs = it
                    lastReload = 0L
                    accessible = false
                }
            }

            if (existing == null) return null

            val reloaded = if (nowMs - lastReload >= RELOAD_MS) {
                lastReload = nowMs
                runCatching { existing.reload() }
                true
            } else {
                false
            }

            if (!accessible || reloaded) {
                val fileReadable = runCatching { existing.file?.canRead() == true }.getOrDefault(false)
                val hasEntries = if (fileReadable) {
                    true
                } else {
                    runCatching { existing.all.isNotEmpty() }.getOrDefault(false) ||
                        runCatching { existing.contains(LyricPrefs.KEY_TEXT_COLOR) }.getOrDefault(false)
                }
                accessible = fileReadable || hasEntries

                if (!accessible) {
                    if (!warned) {
                        warned = true
                        HookLog.log(
                            "$TAG: settings not readable (${existing.file}); using defaults. " +
                                "Open the app once with the module enabled.",
                        )
                    }
                    return null
                }

                if (!loggedLoaded) {
                    loggedLoaded = true
                    HookLog.log(
                        "$TAG: settings loaded (fileReadable=$fileReadable, entries=${runCatching { existing.all.size }.getOrDefault(0)})",
                    )
                }
            }

            return existing
        }
    }
}
