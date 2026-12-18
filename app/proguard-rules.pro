-dontobfuscate
-dontwarn io.github.libxposed.annotation.**
-keep,allowoptimization public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}
-assumenosideeffects class io.github.mangi.lull.core.XposedLoggerKt {
    public static void logV(...);
    public static void logD(...);
}
