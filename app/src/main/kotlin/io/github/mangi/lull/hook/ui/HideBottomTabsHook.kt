package io.github.mangi.lull.hook.ui

import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.config.LullSettingsSchema
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logI
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/** 根据模块配置隐藏底部导航栏中的指定标签，独立适配玻璃态导航栏与经典导航栏，并始终保留首页。 */
object HideBottomTabsHook : TargetHook {
    private const val TAG = "Lull/BottomTabs"

    private val registered = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))

    override val name = "HideBottomTabs"
    override val expectedHooks = 2

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)

        scope.install("glass bottom bar") {
            installFilter(context, BottomTabsTargets.resolveGlass(context))
        }
        scope.install("classic bottom bar") {
            installFilter(context, BottomTabsTargets.resolveClassic(context))
        }
        return scope.result()
    }

    private fun installFilter(
        context: HookContext,
        target: BottomTabsTargets.BarTarget,
    ) {
        val method = target.method
        if (method in registered) return
        context.xposed.hook(method).intercept { chain ->
            LullHookConfig.observeRevision()
            val hidden = LullHookConfig.state.hiddenBottomTabs
            if (hidden.isEmpty()) return@intercept chain.proceed()

            val args = chain.getArgs().toTypedArray()
            val modifiedParamIndex = target.transformArgs(
                args = args,
                hiddenTabs = hidden,
                protectedTabs = LullSettingsSchema.PROTECTED_BOTTOM_TABS,
            )
            if (modifiedParamIndex < 0) return@intercept chain.proceed()

            clearComposableChangedSlot(args, target.composerIndex, modifiedParamIndex)
            chain.proceed(args)
        }
        registered.add(method)
        context.xposed.logI(TAG, "Registered on ${method.declaringClass.name}.${method.name}")
    }

    private fun clearComposableChangedSlot(args: Array<Any?>, composerIndex: Int, paramIndex: Int) {
        val trailingInts = args.size - (composerIndex + 1)
        if (paramIndex !in 0 until composerIndex || trailingInts <= 0) return
        val chunk = paramIndex / 10
        val maxDefaultInts = (composerIndex + 31) / 32
        if (chunk == 0 || chunk < trailingInts - maxDefaultInts) {
            val changedIndex = composerIndex + 1 + chunk
            val current = args[changedIndex] as? Int ?: return
            val slotMask = 0b111 shl ((paramIndex % 10) * 3 + 1)
            args[changedIndex] = current and slotMask.inv()
        }
    }
}
