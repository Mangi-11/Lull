package io.github.mangi.lull.hook.translation

import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logD
import io.github.mangi.lull.core.logI
import java.lang.reflect.Executable
import java.util.Collections
import java.util.WeakHashMap

/**
 * 在官方 presenter 构造翻译 UI state 时替换译文模型。
 *
 * 通过构造参数保留宿主的布尔状态、设置状态和回调，不猜测同类型字段的排列顺序。
 * 原文只在本次 presenter 调用内可见，避免不同帖子或重入调用串用原文。
 */
object BilingualTranslationHook : TargetHook {
    private const val TAG = "Lull/BilingualTranslate"
    private val originalText = ThreadLocal<String?>()
    private val registered = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Executable, Boolean>()),
    )

    override val name = "BilingualTranslation"
    override val expectedHooks = 3

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        val targets = GrokTranslationTargets.resolve(context)
        val xposed = context.xposed
        scope.install("translation state constructor") {
            val constructor = targets.stateConstructor
            if (constructor !in registered) {
                xposed.hook(constructor).intercept { chain ->
                    val original = originalText.get() ?: return@intercept chain.proceed()
                    val state = targets.bilingualState(chain.getArg(1), original) ?: return@intercept chain.proceed()
                    val args = chain.getArgs().toTypedArray()
                    args[1] = state
                    args[3] = null
                    val result = chain.proceed(args)
                    xposed.logD(TAG, "Applied bilingual translation")
                    result
                }
                registered.add(constructor)
                xposed.logI(TAG, "Registered translation state constructor on $constructor")
            }
        }
        for ((index, presenter) in targets.presenters.withIndex()) {
            scope.install("translation presenter ${index + 1}") {
                val method = presenter.method
                if (method !in registered) {
                    xposed.hook(method).intercept { chain ->
                        val previous = originalText.get()
                        try {
                            LullHookConfig.observeRevision()
                            val instance = chain.getThisObject()
                            val text = if (instance != null && LullHookConfig.state.bilingualTranslation) {
                                presenter.originalText.read(instance)?.takeIf(String::isNotBlank)
                            } else {
                                null
                            }
                            originalText.set(text)
                            chain.proceed()
                        } finally {
                            if (previous == null) originalText.remove() else originalText.set(previous)
                        }
                    }
                    registered.add(method)
                    // 构造函数可能被 ART 内联；仅对已确认的两个调用方取消优化。
                    check(xposed.deoptimize(method)) { "Cannot deoptimize translation presenter: $method" }
                    xposed.logI(TAG, "Registered translation presenter on $method")
                }
            }
        }
        return scope.result()
    }
}
