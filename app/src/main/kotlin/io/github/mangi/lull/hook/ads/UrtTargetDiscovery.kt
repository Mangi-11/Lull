package io.github.mangi.lull.hook.ads

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.SerializedModelLocator
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import java.lang.reflect.Modifier

internal object UrtTargetDiscovery {
    fun resolve(context: HookContext): UrtModelShape = resolveCachedTargets(
        context = context,
        name = "urt",
        revision = 6,
        discover = ::discover,
        load = ::load,
    )

    private fun discover(dexKit: DexKitBridge): Map<String, String> {
        val targets = linkedMapOf<String, String>()
        fun model(role: String, serialName: String): ClassData =
            SerializedModelLocator.find(dexKit, serialName).also { targets[role] = it.name }

        model("post", "com.x.models.timelines.items.UrtTimelinePost")
        model("rtbAd", "com.x.models.timelines.items.UrtTimelineRtbImageAd")
        model("user", "com.x.models.timelines.items.UrtTimelineUser")
        model("trend", "com.x.models.timelines.items.UrtTimelineTrend")
        val module = model("module", "com.x.models.timelines.items.UrtTimelineModule")
        model("moduleItem", "com.x.models.timelines.items.UrtTimelineModuleItem")
        model("timelineTrend", "com.x.models.TimelineTrend")
        model("promotedMetadata", "com.x.models.TimelinePromotedMetadata")
        val clientEvent = model("clientEventInfo", "com.x.models.ClientEventInfo")

        // 该判断读取的是 ClientEventInfo.component。用业务常量与字段所属类型交叉确认，
        // 不依赖同类型 String 字段的排列顺序。
        val moduleComponentCheck = module.findMethod {
            matcher {
                returnType("boolean")
                paramCount(0)
                usingEqStrings("for_you_push_to_home")
            }
        }.toList().requireSingle("URT push-to-home component predicate")
        val componentField = moduleComponentCheck.usingFields.filter {
            it.usingType == FieldUsingType.Read && it.field.declaredClassName == clientEvent.name &&
                it.field.typeName == "java.lang.String" && !Modifier.isStatic(it.field.modifiers)
        }.map { it.field }.distinct().requireSingle("ClientEventInfo.component field")
        targets["component"] = componentField.descriptor

        val moduleItems = module.findMethod {
            matcher {
                returnType("java.util.List")
                paramCount(0)
            }
        }.filter { method ->
            !Modifier.isStatic(method.modifiers) && method.usingFields.any { access ->
                access.usingType == FieldUsingType.Read && access.field.declaredClassName == module.name &&
                    !Modifier.isStatic(access.field.modifiers) && access.field.typeName != "java.util.List"
            } && method.usingFields.none { access ->
                access.field.declaredClassName == module.name && access.field.typeName == "java.util.List"
            }
        }.requireSingle("URT module lazy items accessor")
        targets["moduleItems"] = moduleItems.descriptor

        // 新版 UrtTimelineModule 新增了 feedbackKeys/feedbackMetadata，分别通过 copy 与纯 getter 区分。
        val moduleListFields = module.fields.filter {
            !Modifier.isStatic(it.modifiers) && it.typeName == "java.util.List"
        }
        val innerContentField = if (moduleListFields.size == 1) {
            moduleListFields.single()
        } else {
            val moduleCopy = module.methods.filter { method ->
                Modifier.isStatic(method.modifiers) && method.returnTypeName == module.name &&
                    method.paramTypeNames.firstOrNull() == module.name &&
                    method.paramTypeNames.getOrNull(1) in setOf("java.util.List", "java.util.ArrayList")
            }.requireSingle("URT module copy helper")
            val copiedLists = moduleCopy.usingFields.filter {
                it.usingType == FieldUsingType.Read && it.field.declaredClassName == module.name &&
                    !Modifier.isStatic(it.field.modifiers) && it.field.typeName == "java.util.List"
            }.map { it.field.descriptor }.toSet()
            moduleListFields.filter { it.descriptor !in copiedLists }.requireSingle("UrtTimelineModule.innerContent field")
        }
        targets["moduleInnerContent"] = innerContentField.descriptor

        val moduleStringFields = module.fields.filter {
            !Modifier.isStatic(it.modifiers) && it.typeName == "java.lang.String"
        }
        val entryIdField = if (moduleStringFields.size == 1) {
            moduleStringFields.single()
        } else {
            module.methods.filter { method ->
                !Modifier.isStatic(method.modifiers) && method.name != "toString" &&
                    method.paramCount == 0 && method.returnTypeName == "java.lang.String" &&
                    method.invokes.isEmpty()
            }.flatMap { method ->
                method.usingFields.filter {
                    it.usingType == FieldUsingType.Read && it.field.declaredClassName == module.name &&
                        !Modifier.isStatic(it.field.modifiers) && it.field.typeName == "java.lang.String"
                }.map { it.field }
            }.distinctBy { it.descriptor }.requireSingle("UrtTimelineModule.entryId field")
        }
        targets["moduleEntryId"] = entryIdField.descriptor

        // 挂在 DefaultUrtTimelineComponent 交付 UI 前的最终列表出口（对所有 URT 时间线统一生效）。
        val component = dexKit.findClass {
            matcher { usingStrings("DefaultUrtTimelineComponent") }
        }.toList().requireSingle("DefaultUrtTimelineComponent")
        val finalListTransform = component.methods.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.paramTypeNames == listOf("java.util.List") &&
                method.returnTypeName == "java.util.List" &&
                method.invokes.any { it.name == "entrySet" }
        }.requireSingle("DefaultUrtTimelineComponent final timeline list transform")
        targets["collector"] = finalListTransform.descriptor

        return targets
    }

    private fun load(targets: Map<String, String>, classLoader: ClassLoader): UrtModelShape {
        fun clazz(role: String) = classLoader.loadClass(targets.getValue(role))
        fun method(role: String) = DexMethod(targets.getValue(role)).getMethodInstance(classLoader)
            .apply { isAccessible = true }
        return UrtModelShape(
            postClass = clazz("post"),
            rtbAdClass = clazz("rtbAd"),
            userClass = clazz("user"),
            trendClass = clazz("trend"),
            moduleClass = clazz("module"),
            moduleItemClass = clazz("moduleItem"),
            timelineTrendClass = clazz("timelineTrend"),
            promotedMetadataClass = clazz("promotedMetadata"),
            clientEventInfoClass = clazz("clientEventInfo"),
            clientEventInfoComponent = DexField(targets.getValue("component"))
                .getFieldInstance(classLoader).apply { isAccessible = true },
            moduleInnerContent = DexField(targets.getValue("moduleInnerContent"))
                .getFieldInstance(classLoader).apply { isAccessible = true },
            moduleEntryId = DexField(targets.getValue("moduleEntryId"))
                .getFieldInstance(classLoader).apply { isAccessible = true },
            timelineCollect = method("collector"),
            moduleGetItems = method("moduleItems"),
        )
    }
}
