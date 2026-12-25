package io.github.mangi.lull.hook.ads

import android.view.View
import io.github.libxposed.api.XposedInterface
import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logD
import io.github.mangi.lull.core.logI
import io.github.mangi.lull.core.resolveCachedTargets
import io.github.mangi.lull.hook.premium.LocalPremiumTargets
import org.luckypray.dexkit.DexAccessFlags
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * 拦截 X 的 Google SSP 原生广告流水线并兜底隐藏 NativeAdView。
 *
 * 1. 新版 X（12.52+）通过 `com.x.googlessp` 与 Next-Gen GMA SDK 接入 Google 原生广告，
 *    所有入口均受 feature switch `android_x_lite_ssp_ads_enabled` 门控；开启时间线去广告时在根部关闭该开关，阻止广告请求与渲染。
 * 2. 同时对 Next-Gen GMA `com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView`
 *    （及旧版 `com.google.android.gms.ads.nativead.NativeAdView` 回退）做构造与绑定层隐藏兜底。
 */
object GoogleAdsHook : TargetHook {
    private const val TAG = "Lull/GoogleAds"
    private const val CACHE_NAME = "google-ads"
    internal const val REVISION = 1

    private const val SSP_ADS_ENABLED_KEY = "android_x_lite_ssp_ads_enabled"

    private const val NEXT_GEN_NATIVE_AD_VIEW_CLASS =
        "com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView"
    private const val LEGACY_NATIVE_AD_VIEW_CLASS =
        "com.google.android.gms.ads.nativead.NativeAdView"

    private val registeredExecutables =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Executable, Boolean>()))
    private val deoptimizedWrappers =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))

    override val name = "GoogleAds"
    override val expectedHooks = 2

    private class Targets(
        val featureSwitches: List<Method>,
        val booleanWrappers: List<Method>,
        val adViewConstructors: List<Constructor<*>>,
        val adViewSuppressors: List<Method>,
    )

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        val targets = try {
            resolveCachedTargets(
                context = context,
                name = CACHE_NAME,
                revision = REVISION,
                discover = ::discover,
                load = ::load,
            )
        } catch (t: Throwable) {
            scope.fail("resolve targets", t)
            return scope.result()
        }

        scope.install("google ssp feature switch") {
            installSspFeatureSwitchHook(context.xposed, targets.featureSwitches, targets.booleanWrappers)
        }
        scope.install("native ad view") {
            installNativeAdViewHooks(context.xposed, targets.adViewConstructors, targets.adViewSuppressors)
        }
        return scope.result()
    }

    internal fun discover(dexKit: DexKitBridge): Map<String, String> {
        val targets = LinkedHashMap(LocalPremiumTargets.featureSwitchTargets(dexKit))
        val adViewClass = dexKit.getClassData(NEXT_GEN_NATIVE_AD_VIEW_CLASS)
            ?: dexKit.getClassData(LEGACY_NATIVE_AD_VIEW_CLASS)

        if (adViewClass != null) {
            val constructors = adViewClass.methods
                .filter { it.isConstructor && !DexAccessFlags.isSynthetic(it.accessFlags) }
                .sortedBy { it.descriptor }
            constructors.forEachIndexed { index, ctor ->
                targets["nativeAdViewCtor$index"] = ctor.descriptor
            }

            val suppressors = adViewClass.methods.filter { method ->
                !method.isConstructor &&
                    !Modifier.isStatic(method.modifiers) &&
                    method.returnTypeName == "void" &&
                    (
                        (method.paramCount == 2 && method.paramTypeNames[1].endsWith(".MediaView")) ||
                            method.paramTypeNames == listOf("android.view.View", "int")
                        )
            }.sortedBy { it.descriptor }
            suppressors.forEachIndexed { index, method ->
                targets["nativeAdViewSuppress$index"] = method.descriptor
            }
        }

        return targets
    }

    private fun load(targets: Map<String, String>, classLoader: ClassLoader): Targets {
        val featureSwitches = LocalPremiumTargets.loadIndexedMethods(targets, "featureSwitch", classLoader)
        val booleanWrappers = LocalPremiumTargets.loadIndexedMethods(targets, "booleanWrapper", classLoader)
        require(featureSwitches.isNotEmpty()) { "No feature switch reader resolved for GoogleAdsHook" }

        val constructors = generateSequence(0) { it + 1 }
            .map { index -> targets["nativeAdViewCtor$index"] }
            .takeWhile { it != null }
            .map { descriptor ->
                DexMethod(descriptor!!).getConstructorInstance(classLoader).apply { isAccessible = true }
            }
            .toList()

        val suppressors = LocalPremiumTargets.loadIndexedMethods(targets, "nativeAdViewSuppress", classLoader)
        return Targets(
            featureSwitches = featureSwitches,
            booleanWrappers = booleanWrappers,
            adViewConstructors = constructors,
            adViewSuppressors = suppressors,
        )
    }

    private fun installSspFeatureSwitchHook(
        xposed: XposedInterface,
        getters: List<Method>,
        booleanWrappers: List<Method>,
    ) {
        for (getter in getters) {
            if (!registeredExecutables.add(getter)) continue
            xposed.hook(getter).intercept { chain ->
                val key = chain.getArg(0) as? String
                if (key == SSP_ADS_ENABLED_KEY && LullHookConfig.state.timelineAdFilter) {
                    xposed.logD(TAG, "Blocked Google SSP ads gate: $key = false")
                    return@intercept false
                }
                chain.proceed()
            }
            xposed.logI(TAG, "Registered Google SSP feature switch gate on $getter")
        }
        for (wrapper in booleanWrappers) {
            if (deoptimizedWrappers.add(wrapper)) {
                xposed.deoptimize(wrapper)
            }
        }
    }

    private fun installNativeAdViewHooks(
        xposed: XposedInterface,
        constructors: List<Constructor<*>>,
        suppressors: List<Method>,
    ) {
        if (constructors.isEmpty() && suppressors.isEmpty()) {
            xposed.logI(TAG, "NativeAdView not present in host APK, relying on SSP feature switch gate")
            return
        }

        for (constructor in constructors) {
            if (!registeredExecutables.add(constructor)) continue
            xposed.hook(constructor).intercept { chain ->
                val result = chain.proceed()
                if (LullHookConfig.state.timelineAdFilter) {
                    (chain.getThisObject() as? View)?.visibility = View.GONE
                }
                result
            }
        }

        for (method in suppressors) {
            if (!registeredExecutables.add(method)) continue
            xposed.hook(method).intercept { chain ->
                if (!LullHookConfig.state.timelineAdFilter) return@intercept chain.proceed()
                (chain.getThisObject() as? View)?.visibility = View.GONE
                xposed.logD(TAG, "Suppressed Google NativeAdView via ${method.name}")
                null
            }
        }

        val ownerName = constructors.firstOrNull()?.declaringClass?.name
            ?: suppressors.first().declaringClass.name
        xposed.logI(
            TAG,
            "Registered NativeAdView defense on $ownerName (ctors=${constructors.size}, methods=${suppressors.size})",
        )
    }
}
