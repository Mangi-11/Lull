package io.github.mangi.lull.hook.premium

import io.github.libxposed.api.XposedInterface
import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logD
import io.github.mangi.lull.core.logI
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** 隐藏首页顶栏的 Premium“升级”入口，不改变顶栏其它内容。 */
object HideHomeUpgradeButtonHook : TargetHook {
    private const val TAG = "Lull/HideUpgrade"
    private const val COMPOSE_SLOTS_PER_CHANGED_INT = 10

    private val registeredExecutables =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Executable, Boolean>()))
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
        val host = targets.host
        if (host != null) {
            installComposableHostHook(xposed, host, targets)
        } else {
            val stateConstructor = checkNotNull(targets.stateConstructor) {
                "Missing HomeTabbedState fallback constructor"
            }
            installStateConstructorHook(xposed, stateConstructor, targets)
        }
    }

    private fun installComposableHostHook(
        xposed: XposedInterface,
        method: Method,
        targets: HomeUpgradeTargets,
    ) {
        if (!registeredExecutables.add(method)) {
            xposed.logI(TAG, "Already registered on ${method.declaringClass.simpleName}.${method.name}, skip")
            return
        }

        xposed.hook(method).intercept { chain ->
            LullHookConfig.observeRevision()
            if (!LullHookConfig.state.hideHomeUpgrade) return@intercept chain.proceed()
            val args = chain.getArgs().toTypedArray()
            val modelIndex = targets.modelIndex
            if (targets.upgradeClass.isInstance(args[modelIndex])) {
                args[modelIndex] = null
                // 仅清除 modelIndex 对应的 3-bit $changed 槽位，不破坏末尾可能存在的 $default 掩码。
                val changedIndex = targets.composerIndex + 1 + (modelIndex / COMPOSE_SLOTS_PER_CHANGED_INT)
                if (changedIndex < args.size && args[changedIndex] is Int) {
                    val slotShift = 1 + 3 * (modelIndex % COMPOSE_SLOTS_PER_CHANGED_INT)
                    args[changedIndex] = (args[changedIndex] as Int) and (0b111 shl slotShift).inv()
                }
                if (loggedHidden.compareAndSet(false, true)) {
                    xposed.logD(TAG, "Hidden home upgrade button (Composable host)")
                }
            }
            chain.proceed(args)
        }

        xposed.logI(TAG, "Registered Composable host on ${method.declaringClass.simpleName}.${method.name}")
    }

    private fun installStateConstructorHook(
        xposed: XposedInterface,
        constructor: Constructor<*>,
        targets: HomeUpgradeTargets,
    ) {
        if (!registeredExecutables.add(constructor)) {
            xposed.logI(TAG, "Already registered on ${constructor.declaringClass.simpleName}.<init>, skip")
            return
        }

        xposed.hook(constructor).intercept { chain ->
            if (!LullHookConfig.state.hideHomeUpgrade) return@intercept chain.proceed()
            val args = chain.getArgs().toTypedArray()
            val modelIndex = targets.stateModelIndex
            if (targets.upgradeClass.isInstance(args[modelIndex])) {
                args[modelIndex] = null
                if (loggedHidden.compareAndSet(false, true)) {
                    xposed.logD(TAG, "Hidden home upgrade button (HomeTabbedState fallback)")
                }
                return@intercept chain.proceed(args)
            }
            chain.proceed()
        }

        xposed.logI(TAG, "Registered HomeTabbedState fallback on ${constructor.declaringClass.simpleName}.<init>")
    }
}
