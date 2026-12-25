package io.github.mangi.lull.hook.translation

import android.annotation.SuppressLint
import android.content.res.Resources
import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logI
import java.lang.reflect.Method
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap

/** 仅在官方翻译 action 的渲染范围内，将“显示原文”改为“隐藏翻译”。 */
object BilingualTranslationStatusHook : TargetHook {
    private const val TAG = "Lull/BilingualStatus"
    private val replaceLabel = ThreadLocal.withInitial { false }
    private val registered = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))
    @Volatile
    private var showOriginalResId = 0

    override val name = "BilingualTranslationStatus"
    override val expectedHooks = 2

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        val target = try {
            TranslationStatusTarget.resolve(context)
        } catch (t: Throwable) {
            scope.fail("resolve targets", t)
            return scope.result()
        }
        val renderer = target.renderer
        val xposed = context.xposed
        scope.install("translation action scope") {
            if (registered.add(renderer)) {
                val stateIndex = target.stateIndex
                val changedIndex = target.composerIndex + 1
                xposed.hook(renderer).intercept { chain ->
                    val previous = replaceLabel.get()
                    LullHookConfig.observeRevision()
                    val state = chain.getArg(stateIndex) as? Enum<*>
                    val enabled = LullHookConfig.state.bilingualTranslation
                    replaceLabel.set(enabled && state?.name in setOf("Translated", "Translating"))
                    try {
                        val args = chain.getArgs().toTypedArray()
                        // 偏好变更不会改变官方 displayState；仅置位首个 $changed 的强制刷新位，保留后续 $default 掩码。
                        if (changedIndex in args.indices && args[changedIndex] is Int) {
                            args[changedIndex] = (args[changedIndex] as Int) or 1
                        }
                        chain.proceed(args)
                    } finally {
                        replaceLabel.set(previous)
                    }
                }
                xposed.logI(TAG, "Registered translation action scope on $renderer")
            }
        }
        scope.install("translation action text") {
            val getText = Resources::class.java.getMethod("getText", Int::class.javaPrimitiveType)
            if (registered.add(getText)) {
                xposed.hook(getText).intercept { chain ->
                    val result = chain.proceed()
                    if (replaceLabel.get() != true) return@intercept result
                    val resources = chain.getThisObject() as? Resources ?: return@intercept result
                    val id = resolveShowOriginalId(resources)
                    if (id != 0 && chain.getArg(0) == id) hideTranslationLabel(resources) else result
                }
                xposed.logI(TAG, "Registered scoped translation resource label")
            }
        }
        return scope.result()
    }

    @SuppressLint("DiscouragedApi")
    private fun resolveShowOriginalId(resources: Resources): Int {
        val cached = showOriginalResId
        if (cached != 0) return cached
        val resolved = resources.getIdentifier("translate_show_original", "string", "com.twitter.android")
        if (resolved != 0) {
            showOriginalResId = resolved
        }
        return resolved
    }

    private fun hideTranslationLabel(resources: Resources): String {
        val locale = resources.configuration.locales[0]
        if (locale.language != Locale.CHINESE.language) return "Hide translation"
        return if (locale.script.equals("Hant", true) || locale.country in setOf("HK", "MO", "TW")) {
            "隱藏翻譯"
        } else {
            "隐藏翻译"
        }
    }
}
