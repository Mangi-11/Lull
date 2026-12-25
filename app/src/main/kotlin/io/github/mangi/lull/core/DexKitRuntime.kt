package io.github.mangi.lull.core

import io.github.libxposed.api.XposedInterface
import org.luckypray.dexkit.DexKitBridge

/**
 * DexKit 生命周期封装。
 *
 * DexKit 只在缓存未命中的安装阶段按需读取宿主 ClassLoader（覆盖 base + split dex）并解析目标；
 * 查询结果会立即转换成宿主 ClassLoader 下的反射对象，不把 DexKit bridge 留在运行时业务路径里。
 */
object DexKitRuntime {
    private const val TAG = "Lull/DexKit"

    @Volatile
    private var libraryLoaded = false

    @Synchronized
    private fun loadLibrary() {
        if (libraryLoaded) return
        System.loadLibrary("dexkit")
        libraryLoaded = true
    }

    fun open(
        classLoader: ClassLoader,
        apkPath: String? = null,
        xposed: XposedInterface,
    ): DexKitBridge? {
        val fromClassLoader = runCatching {
            loadLibrary()
            val bridge = DexKitBridge.create(classLoader, false)
            if (!bridge.isValid || bridge.getDexNum() <= 0) {
                bridge.close()
                error("ClassLoader bridge reported zero dex files")
            }
            xposed.logI(TAG, "DexKit bridge ready (classLoader): dexes=${bridge.getDexNum()}")
            bridge
        }
        fromClassLoader.getOrNull()?.let { return it }

        val failure = fromClassLoader.exceptionOrNull()
        if (!apkPath.isNullOrBlank()) {
            xposed.logW(
                TAG,
                "ClassLoader DexKit init failed, falling back to apkPath: ${failure?.javaClass?.name}: ${failure?.message}",
                failure,
            )
            return open(apkPath, xposed)
        }

        xposed.logE(
            TAG,
            "DexKit unavailable, using structural fallback: ${failure?.javaClass?.name}: ${failure?.message}",
            failure,
        )
        return null
    }

    fun open(apkPath: String, xposed: XposedInterface): DexKitBridge? {
        return runCatching {
            loadLibrary()
            DexKitBridge.create(apkPath).also { bridge ->
                xposed.logI(TAG, "DexKit bridge ready: dexes=${bridge.getDexNum()}")
            }
        }.onFailure { throwable ->
            xposed.logE(
                TAG,
                "DexKit unavailable, using structural fallback: ${throwable.javaClass.name}: ${throwable.message}",
                throwable,
            )
        }.getOrNull()
    }
}
