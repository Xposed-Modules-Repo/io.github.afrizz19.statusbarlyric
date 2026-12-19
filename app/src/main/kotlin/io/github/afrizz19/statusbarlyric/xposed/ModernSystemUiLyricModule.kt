package io.github.afrizz19.statusbarlyric.xposed

import android.util.Log
import android.widget.TextView
import io.github.afrizz19.statusbarlyric.BuildConfig
import io.github.afrizz19.statusbarlyric.prefs.LyricPrefs
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Method

/**
 * Modern libxposed API 101+ entry point. Uses framework-hosted [getRemotePreferences]
 * instead of deprecated `XSharedPreferences` / `MODE_WORLD_READABLE`.
 */
class ModernSystemUiLyricModule : XposedModule() {

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        HookLog.setSink { msg -> log(Log.INFO, ClockInjector.TAG, msg) }
        HookLog.log(
            "${ClockInjector.TAG}: loaded via libxposed ($frameworkName API $apiVersion, " +
                "process=${param.processName}, build=${BuildConfig.VERSION_NAME}@${BuildConfig.GIT_COMMIT})",
        )
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName != ClockInjector.SYSTEM_UI || !param.isFirstPackage) return

        if ((frameworkProperties and PROP_CAP_REMOTE) != 0L) {
            runCatching { getRemotePreferences(LyricPrefs.FILE) }
                .onSuccess { HookPrefs.attachRemotePreferences(it) }
                .onFailure {
                    HookLog.log("${ClockInjector.TAG}: remote prefs unavailable: ${Log.getStackTraceString(it)}")
                }
        }

        hookTransientStatusBar(param.classLoader)

        val clockClass = ClockInjector.CLOCK_CLASSES.firstNotNullOfOrNull { name ->
            runCatching { Class.forName(name, false, param.classLoader) }.getOrNull()
        }
        if (clockClass == null) {
            HookLog.log("${ClockInjector.TAG}: no Clock class found; tried ${ClockInjector.CLOCK_CLASSES}")
            return
        }

        val onAttached = findNoArgMethod(clockClass, "onAttachedToWindow")
        if (onAttached == null) {
            HookLog.log("${ClockInjector.TAG}: onAttachedToWindow not found on ${clockClass.name}")
            return
        }

        HookLog.log("${ClockInjector.TAG}: hooking ${clockClass.name} (libxposed)")
        hook(onAttached).intercept { chain ->
            val result = chain.proceed()
            try {
                (chain.thisObject as? TextView)?.let { ClockInjector.attach(it) }
            } catch (t: Throwable) {
                HookLog.log("${ClockInjector.TAG}: attach failed: ${Log.getStackTraceString(t)}")
            }
            result
        }
    }

    /** Feeds [TransientStatusBar]; failures only affect the landscape overlay. */
    private fun hookTransientStatusBar(classLoader: ClassLoader) {
        for (method in TransientStatusBar.methods(classLoader)) {
            runCatching {
                hook(method).intercept { chain ->
                    val result = chain.proceed()
                    TransientStatusBar.onCall(method.name, chain.args)
                    result
                }
            }.onFailure {
                HookLog.log("${ClockInjector.TAG}: hooking ${method.name} failed: ${Log.getStackTraceString(it)}")
            }
        }
    }

    private fun findNoArgMethod(clazz: Class<*>, name: String): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            runCatching { current.getDeclaredMethod(name) }.getOrNull()?.let { return it }
            current = current.superclass
        }
        return null
    }
}
