# ===== Xposed / LSPosed =====
# LSPosed loads the entry class by name from assets/xposed_init via reflection,
# so R8 must not rename or strip it (or anything it reaches).
-keep class io.github.afrizz19.statusbarlyric.xposed.** { *; }

# The Xposed APIs are provided by the framework at runtime (compileOnly).
-dontwarn de.robv.android.xposed.**
-keep class de.robv.android.xposed.** { *; }

# Modern libxposed API 101+ entry point and service helper.
-dontwarn io.github.libxposed.annotation.**
-dontwarn io.github.libxposed.api.**
-adaptresourcefilecontents META-INF/xposed/java_init.list
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}
