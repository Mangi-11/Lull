package io.github.mangi.lull.hook.translation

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

/**
 * 强制放行客户端的 Grok 翻译与自动翻译 Feature Switches。
 *
 * 在部分地区出口（如港澳节点）下，X 的 `/1.1/help/settings.json` 会将 `grok_translations_*`
 * 显式下发为 `false`，导致 GraphQL 查询跳过 `grok_auto_translation`（通过 `peekBoolean`）
 * 且前端隐藏翻译 UI（通过 `getBoolean`）。本 Hook 同时拦截两个读取入口以恢复翻译功能。
 */
object ForceGrokTranslationHook : TargetHook {
    private const val TAG = "Lull/ForceGrokTranslate"

    private val forcedKeys = setOf(
        "grok_translations_post_auto_translation_is_enabled",
        "grok_translations_post_translation_is_enabled",
        "grok_translations_bio_auto_translation_is_enabled",
        "grok_translations_android_bio_auto_translation_is_enabled",
        "grok_translations_bio_translation_is_enabled",
        "grok_translations_community_note_auto_translation_is_enabled",
        "grok_translations_community_note_translation_is_enabled",
        "grok_translations_notification_auto_translation_is_enabled",
        "grok_translations_poll_translation_is_enabled",
    )

    private val registeredMethods =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))

    override val name = "ForceGrokTranslation"
    override val expectedHooks = 2

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        val targets = ForceGrokTranslationTargets.resolve(context)
        scope.install("feature switch getBoolean gate") {
            installGate(context.xposed, targets.getBoolean)
        }
        scope.install("feature switch peekBoolean gate") {
            installGate(context.xposed, targets.peekBoolean)
        }
        return scope.result()
    }

    private fun installGate(xposed: XposedInterface, getter: Method) {
        if (getter in registeredMethods) return
        xposed.hook(getter).intercept { chain ->
            val result = chain.proceed()
            if (!LullHookConfig.state.forceGrokTranslation) return@intercept result
            val key = chain.getArg(0) as? String
            if (key in forcedKeys) {
                xposed.logD(TAG, "Forced Grok translation switch: $key = true")
                true
            } else {
                result
            }
        }
        registeredMethods.add(getter)
        xposed.logI(TAG, "Registered Grok translation switch gate on $getter")
    }
}
