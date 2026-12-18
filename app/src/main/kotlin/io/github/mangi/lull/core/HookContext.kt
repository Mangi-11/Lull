package io.github.mangi.lull.core

import android.content.pm.ApplicationInfo
import io.github.libxposed.api.XposedInterface
import org.luckypray.dexkit.DexKitBridge

data class HookContext(
    val xposed: XposedInterface,
    val classLoader: ClassLoader,
    val dexKit: DexKitBridge? = null,
    val applicationInfo: ApplicationInfo? = null,
)
