package io.github.mangi.lull.hook

import android.content.Context
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logI
import io.github.mangi.lull.hook.translation.TranslationSettingsTargets
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap

/** 在官方翻译设置弹窗内复用当前版本的开关行，保持宿主的样式和默认参数。 */
object BilingualTranslationSettingsHook : TargetHook {
    private const val TAG = "Lull/BilingualSettings"
    private val inDialog = ThreadLocal.withInitial { false }
    private val registered = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))

    override val name = "BilingualTranslationSettings"
    override val expectedHooks = 2

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        val targets = TranslationSettingsTargets.resolve(context)
        val xposed = context.xposed
        BilingualTranslationPreference.bindStateFactory(targets.stateFactory)
        scope.install("translation settings scope") {
            if (targets.dialog !in registered) {
                xposed.hook(targets.dialog).intercept { chain ->
                    val previous = inDialog.get()
                    inDialog.set(true)
                    try { chain.proceed() } finally { inDialog.set(previous) }
                }
                registered.add(targets.dialog)
                xposed.logI(TAG, "Registered dialog scope on ${targets.dialog}")
            }
        }
        scope.install("bilingual switch row") {
            if (targets.row !in registered) {
                xposed.hook(targets.row).intercept { chain ->
                    if (inDialog.get() != true) return@intercept chain.proceed()
                    val application = BilingualTranslationPreference.currentApplication()
                        ?: return@intercept chain.proceed()
                    val args = chain.getArgs().toTypedArray()
                    val labels = labels(application)
                    args[0] = labels.first
                    args[6] = labels.second
                    args[9] = BilingualTranslationPreference.isEnabled(application)
                    args[10] = true
                    args[13] = toggleCallback(context, application, targets)
                    // 保留宿主生成的默认参数掩码；官方调用依靠它把 null 的可选参数补成默认值。
                    chain.proceed(args)
                }
                registered.add(targets.row)
                xposed.logI(TAG, "Registered bilingual switch row on ${targets.row}")
            }
        }
        return scope.result()
    }

    private fun toggleCallback(context: HookContext, application: Context, targets: TranslationSettingsTargets): Any =
        Proxy.newProxyInstance(context.classLoader, arrayOf(targets.row.parameterTypes[13])) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    val enabled = args?.singleOrNull() as? Boolean
                    if (enabled != null) {
                        BilingualTranslationPreference.setEnabled(application, enabled)
                        context.xposed.logI(TAG, "Bilingual translation enabled: $enabled")
                    }
                    targets.unit
                }
                "equals" -> proxy === args?.singleOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Lull.BilingualTranslationToggle"
                else -> null
            }
        }

    private fun labels(context: Context): Pair<String, String> {
        val locale = context.resources.configuration.locales[0]
        if (locale.language != Locale.CHINESE.language) {
            return "Bilingual translation" to "Disable to restore the official translation display."
        }
        return if (locale.script.equals("Hant", true) || locale.country in setOf("HK", "MO", "TW")) {
            "雙語對照" to "關閉後恢復官方翻譯顯示。"
        } else {
            "双语对照" to "关闭后恢复官方翻译显示。"
        }
    }
}
