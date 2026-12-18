package io.github.mangi.lull.core

import org.luckypray.dexkit.DexKitBridge

/**
 * DexKit 生命周期封装。
 *
 * DexKit 只在安装阶段读取宿主 APK 并解析目标；查询结果会立即转换成宿主 ClassLoader 下的反射对象，
 * 不把 DexKit bridge 留在运行时业务路径里。初始化失败时由各 hook 回退到结构定位。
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

    fun open(apkPath: String, xposed: io.github.libxposed.api.XposedInterface): DexKitBridge? {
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
