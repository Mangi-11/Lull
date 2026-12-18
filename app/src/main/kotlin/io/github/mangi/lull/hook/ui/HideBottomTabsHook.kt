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

/** 根据模块配置隐藏底部导航栏中的指定标签，兼容经典导航栏与玻璃态导航栏，并始终保留首页。 */
object HideBottomTabsHook : TargetHook {
    private const val TAG = "Lull/BottomTabs"

    private val registered = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))

    override val name = "HideBottomTabs"
    override val expectedHooks = 2

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        val targets = BottomTabsTargets.resolve(context)

        scope.install("classic bottom bar") {
            installFilter(context, targets, targets.classicBottomBar, targets.classicBadgesIndex, targets.classicComposerIndex)
        }
        scope.install("glass bottom bar host") {
            installFilter(context, targets, targets.glassBottomBarHost, targets.glassBadgesIndex, targets.glassComposerIndex)
        }
        return scope.result()
    }

    private fun installFilter(
        context: HookContext,
        targets: BottomTabsTargets,
        method: Method,
        badgesIndex: Int,
        composerIndex: Int,
    ) {
        if (method in registered) return
        context.xposed.hook(method).intercept { chain ->
            LullHookConfig.observeRevision()
            val hidden = LullHookConfig.state.hiddenBottomTabs
            if (hidden.isEmpty()) return@intercept chain.proceed()

            val args = chain.getArgs().toTypedArray()
            val badgesState = args[badgesIndex] ?: return@intercept chain.proceed()
            val replacement = targets.filterBadgesState(
                state = badgesState,
                hiddenTabs = hidden,
                protectedTabs = LullSettingsSchema.PROTECTED_BOTTOM_TABS,
            ) ?: return@intercept chain.proceed()

            args[badgesIndex] = replacement
            for (index in composerIndex + 1 until args.size) {
                args[index] = 0
            }
            chain.proceed(args)
        }
        registered.add(method)
        context.xposed.logI(TAG, "Registered on ${method.declaringClass.name}.${method.name}")
    }
}
