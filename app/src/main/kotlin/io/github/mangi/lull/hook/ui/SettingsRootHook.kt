package io.github.mangi.lull.hook.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logE
import io.github.mangi.lull.core.logI
import java.lang.ref.WeakReference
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

    @Volatile
    private var currentActivity: WeakReference<Activity>? = null

    override val name = "SettingsRoot"
    override val expectedHooks = 3

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        val targets = SettingsRootTargets.resolve(context)

        scope.install("host activity tracker") {
            val onResume = Activity::class.java.getDeclaredMethod("onResume")
            if (onResume in registered) return@install
            context.xposed.hook(onResume).intercept { chain ->
                (chain.getThisObject() as? Activity)?.let { currentActivity = WeakReference(it) }
                chain.proceed()
            }
            registered.add(onResume)
        }

        scope.install("settings root scope") {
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
            val listRenderer = targets.listRenderer
            if (listRenderer in registered) return@install
            context.xposed.hook(listRenderer).intercept { chain ->
                if (inRootSettings.get() != true) return@intercept chain.proceed()

                LullHookConfig.observeRevision()
                val args = chain.getArgs().toTypedArray()
                val state = args[0] ?: return@intercept chain.proceed()
                val sections = targets.readSections(state) ?: return@intercept chain.proceed()
                if (sections.isEmpty()) return@intercept chain.proceed()

                val hidden = LullHookConfig.state.hiddenSettingsItems
                val appContext = currentApplication()
                val transformedSections = ArrayList<Any?>(sections.size)
                var injectedLullEntry = false

                for (section in sections) {
                    if (section == null) {
                        transformedSections.add(null)
                        continue
                    }
                    val rawItems = targets.readSectionItems(section).orEmpty()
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
                        val id = targets.resolveItemId(item)
                        if (id == null || id !in hidden) {
                            filteredItems.add(item)
                        }
                    }
                    transformedSections.add(targets.copySection(section, filteredItems))
                }

                args[0] = targets.copyState(state, transformedSections)
                for (index in targets.composerIndex + 1 until args.size) {
                    args[index] = 0
                }
                chain.proceed(args)
            }
            registered.add(listRenderer)
            context.xposed.logI(TAG, "Registered list transform on ${listRenderer.declaringClass.name}.${listRenderer.name}")
        }

        return scope.result()
    }

    private fun openModuleSettings(context: HookContext, appContext: Context?) {
        val hostActivity = currentActivity?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
        val targetContext: Context = hostActivity ?: appContext ?: currentApplication() ?: return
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

    private fun currentApplication(): Context? = runCatching {
        Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null) as? Context
    }.getOrNull()
}
