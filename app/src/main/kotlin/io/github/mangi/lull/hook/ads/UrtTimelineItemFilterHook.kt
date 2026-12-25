package io.github.mangi.lull.hook.ads

import io.github.libxposed.api.XposedInterface
import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logD
import io.github.mangi.lull.core.logI
import io.github.mangi.lull.core.logW
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 过滤新版 Kotlin serialization URT 时间线模型。
 *
 * 根据序列化契约发现模型，在专用时间线协程入口过滤列表，并处理模块内部延迟展开的条目。
 */
object UrtTimelineItemFilterHook : TargetHook {
    private const val TAG = "Lull/UrtTimeline"

    private const val COMPONENT_WHO_TO_FOLLOW = "suggest_who_to_follow"

    private val promotedTweetPrefixes = setOf("promotedTweet-", "promoted-tweet-")
    private val promotionPrefixes = setOf("superhero-", "rtb-image-ad-")
    private val premiumUpsellIds = setOf(
        "messageprompt-ads-sharing-x-premium-upsell-candidate",
        "messageprompt-generic-non-premium-inline-prompt",
        "messageprompt-premium-announcement-inline-prompt",
        "messageprompt-premium-grok2-upsell-prompt",
        "messageprompt-premium-plus-upsell-prompt",
    )

    private val registeredMethods =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))
    private val loggedTransformError = AtomicBoolean(false)

    override val name = "UrtTimelineItemFilter"
    override val expectedHooks = 2

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        val shape = try {
            UrtTargetDiscovery.resolve(context)
        } catch (t: Throwable) {
            scope.fail("resolve model shape", t)
            return scope.result()
        }

        scope.install("timeline flow") {
            installTimelineFlowHook(context.xposed, shape)
        }
        scope.install("module items") {
            installModuleItemsHook(context.xposed, shape)
        }
        return scope.result()
    }

    private fun installTimelineFlowHook(
        xposed: XposedInterface,
        shape: UrtModelShape,
    ) {
        val emitMethod = shape.timelineCollect
        val flowFilterClass = emitMethod.declaringClass

        if (!registeredMethods.add(emitMethod)) {
            xposed.logI(TAG, "Already registered on ${flowFilterClass.name}.${emitMethod.name}, skip")
            return
        }

        xposed.hook(emitMethod).intercept { chain ->
            val result = chain.proceed()
            if (!LullHookConfig.state.timelineAdFilter) return@intercept result
            val items = result as? List<*> ?: return@intercept result
            val filtered = try {
                filterTimelineItems(items, shape)
            } catch (t: Throwable) {
                if (loggedTransformError.compareAndSet(false, true)) {
                    xposed.logW(TAG, "Timeline filter aborted on unexpected model shape; keeping original list", t)
                }
                return@intercept result
            }
            if (filtered.changed) {
                xposed.logD(
                    TAG,
                    "Filtered new URT timeline items: removed=${filtered.removed}, kept=${filtered.items.size}",
                )
                filtered.items
            } else {
                result
            }
        }
        xposed.logI(TAG, "Registered timeline flow on ${flowFilterClass.name}.${emitMethod.name}")
    }

    private fun installModuleItemsHook(xposed: XposedInterface, shape: UrtModelShape) {
        val getItemsMethod = shape.moduleGetItems

        if (!registeredMethods.add(getItemsMethod)) {
            xposed.logI(TAG, "Already registered on ${shape.moduleClass.simpleName}.${getItemsMethod.name}, skip")
            return
        }

        xposed.hook(getItemsMethod).intercept { chain ->
            val result = chain.proceed()
            if (!LullHookConfig.state.timelineAdFilter) return@intercept result
            val items = result as? List<*> ?: return@intercept result
            val filtered = try {
                filterModuleItems(items, shape)
            } catch (t: Throwable) {
                if (loggedTransformError.compareAndSet(false, true)) {
                    xposed.logW(TAG, "Module items filter aborted on unexpected model shape; keeping original list", t)
                }
                return@intercept items
            }
            if (!filtered.changed) return@intercept items

            xposed.logD(
                TAG,
                "Filtered new URT module items: removed=${filtered.removed}, kept=${filtered.items.size}",
            )
            filtered.items
        }
        xposed.logI(TAG, "Registered module items on ${shape.moduleClass.simpleName}.${getItemsMethod.name}")
    }

    private fun filterTimelineItems(items: List<*>, shape: UrtModelShape): ListFilterResult {
        var changed = false
        var removed = 0
        val out = ArrayList<Any?>(items.size)

        for (item in items) {
            val filtered = filterTimelineItem(item, shape)
            if (filtered.remove) {
                changed = true
                removed += filtered.removed.coerceAtLeast(1)
                continue
            }
            out.add(filtered.value)
            changed = changed || filtered.changed
            removed += filtered.removed
        }

        return if (changed) ListFilterResult(out, changed = true, removed = removed) else ListFilterResult(items, false, 0)
    }

    private fun filterModuleItems(items: List<*>, shape: UrtModelShape): ListFilterResult {
        var changed = false
        var removed = 0
        val out = ArrayList<Any?>(items.size)

        for (moduleItem in items) {
            if (!shape.moduleItemClass.isInstance(moduleItem)) {
                out.add(moduleItem)
                continue
            }

            val nestedItem = shape.moduleItemItem.get(moduleItem)
            val filtered = filterTimelineItem(nestedItem, shape)
            if (filtered.remove) {
                changed = true
                removed += filtered.removed.coerceAtLeast(1)
                continue
            }

            if (filtered.changed && filtered.value != null) {
                out.add(shape.copyModuleItem(moduleItem!!, filtered.value))
                changed = true
            } else {
                out.add(moduleItem)
            }
            removed += filtered.removed
        }

        return if (changed) ListFilterResult(out, changed = true, removed = removed) else ListFilterResult(items, false, 0)
    }

    private fun filterTimelineItem(item: Any?, shape: UrtModelShape): ItemFilterResult {
        // RTB 图像广告实现了独立模型接口，不一定属于普通 TimelineItem 接口。
        if (item != null && shape.rtbAdClass.isInstance(item) && shape.rtbAdPromotedMetadata.get(item) != null) {
            return ItemFilterResult.remove()
        }
        if (item == null || !shape.timelineItemClass.isInstance(item)) {
            return ItemFilterResult.keep(item)
        }

        val entryId = readEntryId(item, shape)
        if (entryId != null && matchPromotionEntry(entryId) != null) {
            return ItemFilterResult.remove()
        }

        if (shape.postClass.isInstance(item) && shape.postPromotedMetadata.get(item) != null) {
            return ItemFilterResult.remove()
        }
        if (shape.rtbAdClass.isInstance(item) && shape.rtbAdPromotedMetadata.get(item) != null) {
            return ItemFilterResult.remove()
        }
        if (shape.userClass.isInstance(item) && shape.userPromotedMetadata.get(item) != null) {
            return ItemFilterResult.remove()
        }
        if (shape.trendClass.isInstance(item)) {
            val trend = shape.trendTimelineTrend.get(item)
            if (trend != null && shape.timelineTrendPromotedMetadata.get(trend) != null) {
                return ItemFilterResult.remove()
            }
        }

        if (!shape.moduleClass.isInstance(item)) {
            return ItemFilterResult.keep(item)
        }

        if (readComponent(item, shape) == COMPONENT_WHO_TO_FOLLOW) {
            return ItemFilterResult.remove()
        }

        val innerContent = shape.moduleInnerContent.get(item) as? List<*> ?: return ItemFilterResult.keep(item)
        val filtered = filterModuleItems(innerContent, shape)
        if (!filtered.changed) return ItemFilterResult.keep(item)
        if (filtered.items.isEmpty()) return ItemFilterResult.remove(filtered.removed.coerceAtLeast(1))

        val replacement = shape.copyModule(item, filtered.items)
        return ItemFilterResult(value = replacement, remove = false, changed = true, removed = filtered.removed)
    }

    private fun readEntryId(item: Any, shape: UrtModelShape): String? =
        try {
            shape.timelineItemGetEntryId.invoke(item) as? String
        } catch (_: Throwable) {
            null
        }

    private fun readComponent(item: Any, shape: UrtModelShape): String? {
        val clientEventInfo = shape.timelineItemGetClientEventInfo.invoke(item) ?: return null
        return shape.clientEventInfoComponent.get(clientEventInfo) as? String
    }

    private fun matchPromotionEntry(entryId: String): String? = when {
        promotedTweetPrefixes.any { entryId.startsWith(it) } -> "promoted timeline entry"
        entryId in premiumUpsellIds -> "premium upsell prompt"
        promotionPrefixes.any { entryId.startsWith(it) } -> "promotion entry"
        else -> null
    }

    private data class ListFilterResult(
        val items: List<*>,
        val changed: Boolean,
        val removed: Int,
    )

    private data class ItemFilterResult(
        val value: Any?,
        val remove: Boolean,
        val changed: Boolean,
        val removed: Int,
    ) {
        companion object {
            fun keep(value: Any?) = ItemFilterResult(value, remove = false, changed = false, removed = 0)
            fun remove(removed: Int = 1) = ItemFilterResult(null, remove = true, changed = true, removed = removed)
        }
    }

}
