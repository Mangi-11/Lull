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

/** 仅调整客户端 feature switch 与本地订阅集合的读取结果，不修改订阅数据或网络请求。 */
object LocalPremiumHook : TargetHook {
    private const val TAG = "Lull/LocalPremium"
    private const val WATERMARKED_VIDEO_DOWNLOAD_KEY =
        "subscriptions_watermarked_video_download_enabled"

    private val forcedKeys = setOf(
        "subscriptions_enabled",
        "subscriptions_gating_bypass",
        "subscriptions_feature_1003",
        "subscriptions_feature_1005",
    )

    // 只放行原有的 Premium 功能标识。
    private val premiumFeatures = setOf(
        "feature/twitter_blue",
        "feature/premium_basic",
        "feature/twitter_blue_verified",
        "feature/premium_plus",
    )

    // onPackageReady 在同一进程内可能被回调多次，用它记录已注册过的方法，避免重复 hook。
    private val registeredMethods =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))
    private val deoptimizedWrappers =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))

    override val name = "LocalPremium"
    override val expectedHooks = 2

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        val targets = try {
            LocalPremiumTargets.resolve(context)
        } catch (t: Throwable) {
            scope.fail("resolve targets", t)
            return scope.result()
        }
        scope.install("feature switch gate") {
            installFeatureSwitchGate(context.xposed, targets.featureSwitches, targets.booleanWrappers)
        }
        scope.install("user preferences gate") {
            installUserPreferencesGate(context.xposed, targets.subscriptions)
        }
        return scope.result()
    }

    private fun installFeatureSwitchGate(
        xposed: XposedInterface,
        getters: List<Method>,
        booleanWrappers: List<Method>,
    ) {
        for (getter in getters) {
            if (!registeredMethods.add(getter)) continue
            xposed.hook(getter).intercept { chain ->
                val key = chain.getArg(0) as? String ?: return@intercept chain.proceed()
                val config = LullHookConfig.state
                if (config.localPremium && key in forcedKeys) {
                    xposed.logD(TAG, "Forced premium gate: $key = true")
                    return@intercept true
                }
                if (config.unlockVideoDownload && key == WATERMARKED_VIDEO_DOWNLOAD_KEY) {
                    xposed.logD(TAG, "Disabled watermarked video download: $key = false")
                    return@intercept false
                }
                chain.proceed()
            }
            xposed.logI(TAG, "Registered feature switch gate on $getter")
        }
        for (wrapper in booleanWrappers) {
            if (deoptimizedWrappers.add(wrapper)) {
                xposed.deoptimize(wrapper)
            }
        }
    }

    private fun installUserPreferencesGate(xposed: XposedInterface, method: Method) {
        if (!registeredMethods.add(method)) return
        xposed.hook(method).intercept { chain ->
            val result = chain.proceed()
            if (!LullHookConfig.state.localPremium) return@intercept result
            val features = chain.getArg(0) as? Array<*>
            if (features != null && features.any { it is String && it in premiumFeatures }) {
                xposed.logD(TAG, "Forced premium feature gate (local subscriptions)")
                true
            } else {
                result
            }
        }
        xposed.logI(TAG, "Registered local subscriptions gate on $method")
    }
}
