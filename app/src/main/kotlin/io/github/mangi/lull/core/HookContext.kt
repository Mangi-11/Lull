package io.github.mangi.lull.core

import android.content.pm.ApplicationInfo
import io.github.libxposed.api.XposedInterface
import org.luckypray.dexkit.DexKitBridge
import java.io.Closeable

class HookContext private constructor(
    val xposed: XposedInterface,
    val classLoader: ClassLoader,
    val applicationInfo: ApplicationInfo?,
    private val ownsDexKit: Boolean,
    private val dexKitLoader: () -> DexKitBridge?,
) : Closeable {
    constructor(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        dexKit: DexKitBridge? = null,
        applicationInfo: ApplicationInfo? = null,
    ) : this(
        xposed = xposed,
        classLoader = classLoader,
        applicationInfo = applicationInfo,
        ownsDexKit = false,
        dexKitLoader = { dexKit },
    )

    constructor(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        applicationInfo: ApplicationInfo?,
        dexKitLoader: () -> DexKitBridge?,
    ) : this(
        xposed = xposed,
        classLoader = classLoader,
        applicationInfo = applicationInfo,
        ownsDexKit = true,
        dexKitLoader = dexKitLoader,
    )

    private val dexKitLock = Any()

    @Volatile
    private var dexKitResolved = !ownsDexKit

    @Volatile
    private var resolvedDexKit: DexKitBridge? = if (ownsDexKit) null else dexKitLoader()

    @Volatile
    private var closed = false

    val dexKit: DexKitBridge?
        get() {
            if (dexKitResolved) return resolvedDexKit
            return synchronized(dexKitLock) {
                check(!closed) { "HookContext is already closed" }
                if (!dexKitResolved) {
                    resolvedDexKit = dexKitLoader()
                    dexKitResolved = true
                }
                resolvedDexKit
            }
        }

    internal val isDexKitOpened: Boolean
        get() = ownsDexKit && dexKitResolved && resolvedDexKit != null

    override fun close() {
        synchronized(dexKitLock) {
            if (closed) return
            closed = true
            if (ownsDexKit && dexKitResolved) {
                resolvedDexKit?.close()
                resolvedDexKit = null
            }
        }
    }
}
