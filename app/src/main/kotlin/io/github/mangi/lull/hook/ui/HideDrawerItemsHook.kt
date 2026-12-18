package io.github.mangi.lull.hook.ui

import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.config.LullSettingsSchema
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logD
import io.github.mangi.lull.core.logI
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

/** 根据模块配置在侧边栏渲染入口隐藏指定选项，并支持配置变更后即时生效。 */
object HideDrawerItemsHook : TargetHook {
    private const val TAG = "Lull/Drawer"

    private val registered = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))
    private val lastLoggedHiddenCount = AtomicInteger(-1)

    override val name = "HideDrawerItems"
    override val expectedHooks = 1

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        scope.install("drawer renderer") {
            val targets = DrawerItemsTargets.resolve(context)
            val renderer = targets.drawerRenderer
            if (renderer in registered) return@install

            context.xposed.hook(renderer).intercept { chain ->
                LullHookConfig.observeRevision()
                val hidden = LullHookConfig.state.hiddenDrawerItems
                if (hidden.isEmpty()) return@intercept chain.proceed()

                val args = chain.getArgs().toTypedArray()
                val rawList = args[targets.listIndex] as? List<*> ?: return@intercept chain.proceed()
                val filtered = rawList.filter { item ->
                    val id = targets.itemId(item)
                    id == null || id in LullSettingsSchema.PROTECTED_DRAWER_ITEMS || id !in hidden
                }
                if (filtered.size != rawList.size) {
                    args[targets.listIndex] = filtered
                    for (index in targets.composerIndex + 1 until args.size) {
                        args[index] = 0
                    }
                    val removed = rawList.size - filtered.size
                    if (lastLoggedHiddenCount.getAndSet(removed) != removed) {
                        context.xposed.logD(TAG, "Filtered $removed drawer items")
                    }
                }
                chain.proceed(args)
            }
            registered.add(renderer)
            context.xposed.logI(TAG, "Registered on ${renderer.declaringClass.name}.${renderer.name}")
        }
        return scope.result()
    }
}
