package io.github.mangi.lull.hook.ui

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
import java.util.concurrent.atomic.AtomicInteger

/**
 * 根据模块配置隐藏侧边栏选项，并支持配置变更后即时生效：
 * 1. 数据层拦截 `(DrawerState) -> List` 映射器，统一覆盖移动端抽屉与平板/折叠屏侧栏；
 * 2. Compose 宿主层订阅 `LullHookConfig.observeRevision()`，配置切换后即时重算并刷新界面。
 */
object HideDrawerItemsHook : TargetHook {
    private const val TAG = "Lull/Drawer"

    private val registered = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))
    private val lastLoggedHiddenCount = AtomicInteger(-1)

    @Volatile
    private var installedMapperTarget: DrawerItemsTargets.MapperTarget? = null

    override val name = "HideDrawerItems"
    override val expectedHooks = 2

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)

        scope.install("drawer items mapper") {
            val mapperTarget = DrawerItemsTargets.resolveMapper(context)
            installedMapperTarget = mapperTarget
            val mapperMethod = mapperTarget.mapperMethod
            if (mapperMethod in registered) return@install

            context.xposed.hook(mapperMethod).intercept { chain ->
                val rawArg = chain.getArgs().firstOrNull()
                if (!mapperTarget.isDrawerState(rawArg)) return@intercept chain.proceed()

                val rawList = chain.proceed() as? List<*> ?: return@intercept null
                val revision = LullHookConfig.observeRevision()
                val hidden = LullHookConfig.state.hiddenDrawerItems
                if (hidden.isEmpty() || !mapperTarget.classifier.isDrawerItemsList(rawList)) {
                    return@intercept rawList
                }

                val filtered = mapperTarget.classifier.filterItems(rawList, hidden, revision)
                logFilteredCountIfChanged(context, rawList.size - filtered.size)
                filtered
            }
            registered.add(mapperMethod)
            context.xposed.logI(
                TAG,
                "Registered mapper on ${mapperMethod.declaringClass.name}.${mapperMethod.name}",
            )
        }

        scope.install("drawer live refresh") {
            val composableTargets = DrawerItemsTargets.resolveComposables(context)
            val classifier = composableTargets.classifier
            var newlyRegistered = 0

            for (composable in composableTargets.composables) {
                val method = composable.method
                if (method in registered) continue

                context.xposed.hook(method).intercept { chain ->
                    val revision = LullHookConfig.observeRevision()
                    val hidden = LullHookConfig.state.hiddenDrawerItems
                    val args = chain.getArgs().toTypedArray()

                    val paramTypes = method.parameterTypes
                    var modified = false
                    for (listIndex in composable.listIndices) {
                        val currentList = args.getOrNull(listIndex) as? List<*> ?: continue
                        if (!classifier.isDrawerItemsList(currentList)) continue

                        val taggedRevision = DrawerItemsTargets.DrawerListRevisions.revisionOf(currentList)
                        val alreadyCurrent = if (taggedRevision != null) {
                            taggedRevision == revision
                        } else {
                            hidden.isEmpty()
                        }
                        if (alreadyCurrent) continue

                        val drawerState = args.getOrNull(composable.drawerStateIndex)
                        val recomputed = installedMapperTarget?.recompute(drawerState)
                        val replacement = if (recomputed != null && classifier.isDrawerItemsList(recomputed)) {
                            DrawerItemsTargets.DrawerListRevisions.tag(
                                recomputed as? ArrayList<*> ?: ArrayList<Any?>(recomputed),
                                revision,
                            )
                        } else {
                            classifier.filterItems(currentList, hidden, revision)
                        }

                        if (replacement != currentList && paramTypes[listIndex].isInstance(replacement)) {
                            args[listIndex] = replacement
                            clearComposableChangedSlot(args, composable.composerIndex, listIndex)
                            modified = true
                        } else {
                            DrawerItemsTargets.DrawerListRevisions.tag(currentList, revision)
                        }
                    }

                    if (modified) chain.proceed(args) else chain.proceed()
                }
                registered.add(method)
                newlyRegistered += 1
            }

            if (newlyRegistered > 0) {
                context.xposed.logI(TAG, "Registered $newlyRegistered drawer composable host(s)")
            }
        }

        return scope.result()
    }

    private fun logFilteredCountIfChanged(context: HookContext, removed: Int) {
        if (removed >= 0 && lastLoggedHiddenCount.getAndSet(removed) != removed) {
            context.xposed.logD(TAG, "Filtered $removed drawer items")
        }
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
}
