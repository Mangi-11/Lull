package io.github.mangi.lull.hook.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.HostActivityTracker
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logE
import io.github.mangi.lull.core.logI
import java.lang.reflect.Method
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap

/**
 * 在 X 根设置页中：
 * 1. 按模块配置过滤要隐藏的官方设置条目；
 * 2. 在列表顶部注入原生的 Lull 入口，点击以同任务栈方式打开模块设置页，完全使用系统 Activity 转场与预测性返回动画。
 */
object SettingsRootHook : TargetHook {
    private const val TAG = "Lull/SettingsRoot"
    private const val MODULE_PACKAGE = "io.github.mangi.lull"
    private const val SETTINGS_ACTIVITY = "io.github.mangi.lull.settings.SettingsActivity"

    private val inRootSettings = ThreadLocal.withInitial { false }
    private val registered = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))

    override val name = "SettingsRoot"
    override val expectedHooks = 3

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        val targetsResult by lazy { runCatching { SettingsRootTargets.resolve(context) } }

        scope.install("host activity tracker") {
            HostActivityTracker.ensureInstalled(context)
        }

        scope.install("settings root scope") {
            val targets = targetsResult.getOrThrow()
            val rootRenderer = targets.rootRenderer
            if (rootRenderer in registered) return@install
            context.xposed.hook(rootRenderer).intercept { chain ->
                val previous = inRootSettings.get()
                inRootSettings.set(true)
                try {
                    chain.proceed()
                } finally {
                    inRootSettings.set(previous)
                }
            }
            registered.add(rootRenderer)
            context.xposed.logI(TAG, "Registered root scope on ${rootRenderer.declaringClass.name}.${rootRenderer.name}")
        }

        scope.install("settings list transform") {
            val targets = targetsResult.getOrThrow()
            val listRenderer = targets.listRenderer
            if (listRenderer in registered) return@install
            context.xposed.hook(listRenderer).intercept { chain ->
                if (inRootSettings.get() != true) return@intercept chain.proceed()

                LullHookConfig.observeRevision()
                val args = chain.getArgs().toTypedArray()
                val state = args.getOrNull(targets.stateIndex) ?: return@intercept chain.proceed()
                val sections = targets.readSections(state) ?: return@intercept chain.proceed()
                if (sections.isEmpty()) return@intercept chain.proceed()

                val hidden = LullHookConfig.state.hiddenSettingsItems
                val appContext = HostActivityTracker.currentApplication()
                val transformedSections = ArrayList<Any?>(sections.size)
                var injectedLullEntry = false

                for (section in sections) {
                    if (section == null) {
                        transformedSections.add(null)
                        continue
                    }
                    val rawItems = targets.readSectionItems(section)
                    if (rawItems == null) {
                        transformedSections.add(section)
                        continue
                    }
                    val filteredItems = ArrayList<Any?>(rawItems.size + 1)
                    if (!injectedLullEntry) {
                        val icon = targets.resolveIcon(appContext, targets.firstIcon(rawItems))
                        val entry = targets.createEntryItem(
                            classLoader = context.classLoader,
                            title = "Lull",
                            value = entrySubtitle(appContext),
                            icon = icon,
                            onClick = { openModuleSettings(context, appContext) },
                        )
                        filteredItems.add(entry)
                        injectedLullEntry = true
                    }
                    for (item in rawItems) {
                        val id = targets.resolveItemId(item, appContext)
                        if (id == null || id !in hidden) {
                            filteredItems.add(item)
                        }
                    }
                    transformedSections.add(targets.copySection(section, filteredItems))
                }

                args[targets.stateIndex] = targets.copyState(state, transformedSections)
                clearComposableChangedSlot(args, targets.composerIndex, targets.stateIndex)
                chain.proceed(args)
            }
            registered.add(listRenderer)
            context.xposed.logI(TAG, "Registered list transform on ${listRenderer.declaringClass.name}.${listRenderer.name}")
        }

        return scope.result()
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

    private fun openModuleSettings(context: HookContext, appContext: Context?) {
        val hostActivity = HostActivityTracker.currentActivity()
        val targetContext: Context = hostActivity ?: appContext ?: HostActivityTracker.currentApplication() ?: return
        runCatching {
            val intent = Intent().apply {
                component = ComponentName(MODULE_PACKAGE, SETTINGS_ACTIVITY)
                if (hostActivity == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            targetContext.startActivity(intent)
        }.onFailure { throwable ->
            context.xposed.logE(TAG, "Failed to open Lull settings activity", throwable)
        }
    }

    private fun entrySubtitle(context: Context?): String {
        val locale = context?.resources?.configuration?.locales?.get(0) ?: Locale.getDefault()
        if (locale.language != Locale.CHINESE.language) return "Module settings"
        return if (locale.script.equals("Hant", true) || locale.country in setOf("HK", "MO", "TW")) {
            "模組設定"
        } else {
            "模块设置"
        }
    }
}
