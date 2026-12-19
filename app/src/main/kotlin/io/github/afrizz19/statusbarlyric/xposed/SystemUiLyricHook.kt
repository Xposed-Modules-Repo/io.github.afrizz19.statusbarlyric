package io.github.afrizz19.statusbarlyric.xposed

import android.util.Log
import android.widget.TextView
import io.github.afrizz19.statusbarlyric.BuildConfig
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam

/**
 * Legacy Xposed API (v82/v93) fallback entry point, kept for older LSPosed versions
 * that do not support libxposed API 101+ (`META-INF/xposed/module.prop`).
 */
class SystemUiLyricHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: LoadPackageParam) {
        if (lpparam.packageName != ClockInjector.SYSTEM_UI) return
        HookLog.setSink { msg -> XposedBridge.log(msg) }

        hookTransientStatusBar(lpparam.classLoader)

        val clockClass = ClockInjector.CLOCK_CLASSES.firstNotNullOfOrNull {
            XposedHelpers.findClassIfExists(it, lpparam.classLoader)
        }

        if (clockClass == null) {
            HookLog.log("${ClockInjector.TAG}: no Clock class found; tried ${ClockInjector.CLOCK_CLASSES}")
            return
        }

        HookLog.log(
            "${ClockInjector.TAG}: hooking ${clockClass.name} " +
                "(legacy, build=${BuildConfig.VERSION_NAME}@${BuildConfig.GIT_COMMIT})",
        )

        XposedHelpers.findAndHookMethod(
            clockClass,
            "onAttachedToWindow",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        ClockInjector.attach(param.thisObject as? TextView ?: return)
                    } catch (t: Throwable) {
                        HookLog.log("${ClockInjector.TAG}: attach failed: ${Log.getStackTraceString(t)}")
                    }
                }
            },
        )
    }

    /** Feeds [TransientStatusBar]; failures only affect the landscape overlay. */
    private fun hookTransientStatusBar(classLoader: ClassLoader) {
        for (method in TransientStatusBar.methods(classLoader)) {
            runCatching {
                XposedBridge.hookMethod(
                    method,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            TransientStatusBar.onCall(method.name, param.args.toList())
                        }
                    },
                )
            }.onFailure {
                HookLog.log("${ClockInjector.TAG}: hooking ${method.name} failed: ${Log.getStackTraceString(it)}")
            }
        }
    }
}
