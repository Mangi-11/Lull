package io.github.mangi.lull.hook.premium

import io.github.libxposed.api.XposedInterface
import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logD
import io.github.mangi.lull.core.logI
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** 隐藏首页顶栏的 Premium“升级”入口，不改变顶栏其它内容。 */
object HideHomeUpgradeButtonHook : TargetHook {
    private const val TAG = "Lull/HideUpgrade"

    private val registeredMethods =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))
    private val loggedHidden = AtomicBoolean(false)

    override val name = "HideHomeUpgradeButton"
    override val expectedHooks = 1

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        scope.install("home upgrade button host") {
            installHook(context.xposed, HomeUpgradeTargets.resolve(context))
        }
        return scope.result()
    }

    private fun installHook(xposed: XposedInterface, targets: HomeUpgradeTargets) {
        val method = targets.host
        if (method in registeredMethods) {
            xposed.logI(TAG, "Already registered on ${method.declaringClass.simpleName}.${method.name}, skip")
            return
        }

        xposed.hook(method).intercept { chain ->
            LullHookConfig.observeRevision()
            if (!LullHookConfig.state.hideHomeUpgrade) return@intercept chain.proceed()
            val args = chain.getArgs().toTypedArray()
            if (targets.upgradeClass.isInstance(args[targets.modelIndex])) {
                args[targets.modelIndex] = null
                // R8 可能裁剪参数；清除宿主传入的 changed 标记，让 Compose 按新参数重新判断。
                for (index in targets.composerIndex + 1 until args.size) args[index] = 0
                if (loggedHidden.compareAndSet(false, true)) {
                    xposed.logD(TAG, "Hidden home upgrade button")
                }
            }
            chain.proceed(args)
        }

        registeredMethods.add(method)
        xposed.logI(TAG, "Registered on ${method.declaringClass.simpleName}.${method.name}")
    }

}
