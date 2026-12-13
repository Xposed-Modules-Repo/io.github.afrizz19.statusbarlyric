package io.github.afrizz19.statusbarlyric

import android.app.Application
import android.content.SharedPreferences
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Registers the modern libxposed service listener at app start so [LyricPrefs] can use
 * framework-hosted remote preferences whenever the user runs an API 101+ framework.
 */
class StatusBarLyricApp : Application(), XposedServiceHelper.OnServiceListener {

    override fun onCreate() {
        super.onCreate()
        runCatching { XposedServiceHelper.registerListener(this) }
    }

    override fun onServiceBind(service: XposedService) {
        val remote = if ((service.frameworkProperties and XposedService.PROP_CAP_REMOTE) != 0L) {
            runCatching { service.getRemotePreferences(LyricPrefs.FILE) }.getOrNull()
        } else {
            null
        }
        remotePreferences = remote
        serviceBound = true
        for (listener in listeners) listener(remote)
    }

    override fun onServiceDied(service: XposedService) {
        remotePreferences = null
        serviceBound = false
        for (listener in listeners) listener(null)
    }

    companion object {
        @Volatile
        var remotePreferences: SharedPreferences? = null
            private set

        @Volatile
        var serviceBound: Boolean = false
            private set

        private val listeners = CopyOnWriteArraySet<(SharedPreferences?) -> Unit>()

        fun addRemotePrefsListener(listener: (SharedPreferences?) -> Unit) {
            listeners.add(listener)
        }

        fun removeRemotePrefsListener(listener: (SharedPreferences?) -> Unit) {
            listeners.remove(listener)
        }
    }
}
