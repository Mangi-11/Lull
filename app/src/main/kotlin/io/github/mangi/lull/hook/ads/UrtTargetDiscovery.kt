package io.github.mangi.lull.hook.ads

import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.SerializedModelLocator
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.DexAccessFlags
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Modifier

internal object UrtTargetDiscovery {
    private const val CACHE_NAME = "urt"
    internal const val REVISION = 7

    private class SerializedModelSchema(
        val model: ClassData,
        val serialConstructor: MethodData,
        val primaryConstructor: MethodData?,
        val orderedFields: List<FieldData>,
        val fieldsByName: Map<String, FieldData>,
    ) {
        val preferredConstructor: MethodData
            get() = primaryConstructor ?: serialConstructor

        fun field(propertyName: String): FieldData =
            checkNotNull(fieldsByName[propertyName]) {
                "Property '$propertyName' not found in ${model.name}; available=${fieldsByName.keys}"
            }
    }

    fun resolve(context: HookContext): UrtModelShape = resolveCachedTargets(
        context = context,
        name = CACHE_NAME,
        revision = REVISION,
        discover = ::discover,
        load = ::load,
    )

    internal fun discover(dexKit: DexKitBridge): Map<String, String> {
        val targets = linkedMapOf<String, String>()
        fun schema(role: String?, serialName: String): SerializedModelSchema =
            inspectSerializedModel(dexKit, serialName).also { resolved ->
                if (role != null) {
                    targets[role] = resolved.model.descriptor
                }
            }

        val post = schema("post", "com.x.models.timelines.items.UrtTimelinePost")
        val rtbAd = schema("rtbAd", "com.x.models.timelines.items.UrtTimelineRtbImageAd")
        val user = schema("user", "com.x.models.timelines.items.UrtTimelineUser")
        val trend = schema("trend", "com.x.models.timelines.items.UrtTimelineTrend")
        val module = schema("module", "com.x.models.timelines.items.UrtTimelineModule")
        val moduleItem = schema("moduleItem", "com.x.models.timelines.items.UrtTimelineModuleItem")
        val timelineTrend = schema(null, "com.x.models.TimelineTrend")
        val promotedMetadata = SerializedModelLocator.find(dexKit, "com.x.models.TimelinePromotedMetadata")
        val clientEvent = schema(null, "com.x.models.ClientEventInfo")

        val moduleItemField = moduleItem.field("item")
        val moduleItemDispensableField = moduleItem.field("isDispensable")
        val timelineItem = checkNotNull(dexKit.getClassData(moduleItemField.typeName)) {
            "Cannot load URT timeline item interface ${moduleItemField.typeName}"
        }
        targets["timelineItem"] = timelineItem.descriptor
        targets["moduleItemItem"] = moduleItemField.descriptor
        targets["moduleItemIsDispensable"] = moduleItemDispensableField.descriptor
        targets["moduleItemConstructor"] = moduleItem.preferredConstructor.descriptor

        fun promotedField(holder: SerializedModelSchema): FieldData {
            val field = holder.field("promotedMetadata")
            check(field.typeName == promotedMetadata.name) {
                "Unexpected promotedMetadata type on ${holder.model.name}: ${field.typeName}"
            }
            return field
        }

        targets["postPromotedMetadata"] = promotedField(post).descriptor
        targets["rtbAdPromotedMetadata"] = promotedField(rtbAd).descriptor
        targets["userPromotedMetadata"] = promotedField(user).descriptor
        val trendField = trend.field("timelineTrend")
        check(trendField.typeName == timelineTrend.model.name) {
            "Unexpected timelineTrend type on ${trend.model.name}: ${trendField.typeName}"
        }
        targets["trendTimelineTrend"] = trendField.descriptor
        targets["timelineTrendPromotedMetadata"] = promotedField(timelineTrend).descriptor

        val componentField = clientEvent.field("component")
        targets["clientEventInfoComponent"] = componentField.descriptor

        val moduleInnerContent = module.field("innerContent")
        val moduleEntryId = module.field("entryId")
        val moduleClientEvent = module.field("clientEventInfo")
        targets["moduleInnerContent"] = moduleInnerContent.descriptor
        targets["moduleConstructor"] = module.preferredConstructor.descriptor
        module.orderedFields.forEachIndexed { index, field ->
            targets["moduleField$index"] = field.descriptor
        }

        // 通过 UrtTimelineModule 对序列化字段 entryId / clientEventInfo 的纯读取实现反推 TimelineItem 接口方法，
        // 即使接口以后新增更多 String getter 也不会发生歧义。
        val timelineItemEntryIdGetter = resolveInterfaceGetter(
            interfaceClass = timelineItem,
            implClass = module.model,
            backingField = moduleEntryId,
            description = "TimelineItem.entryId getter",
        )
        val timelineItemClientEventGetter = resolveInterfaceGetter(
            interfaceClass = timelineItem,
            implClass = module.model,
            backingField = moduleClientEvent,
            description = "TimelineItem.clientEventInfo getter",
        )
        targets["timelineItemGetEntryId"] = timelineItemEntryIdGetter.descriptor
        targets["timelineItemGetClientEventInfo"] = timelineItemClientEventGetter.descriptor

        val moduleItems = module.model.findMethod {
            matcher {
                returnType("java.util.List")
                paramCount(0)
            }
        }.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.usingFields.any { access ->
                    access.usingType == FieldUsingType.Read &&
                        access.field.declaredClassName == module.model.name &&
                        !Modifier.isStatic(access.field.modifiers) &&
                        access.field.typeName != "java.util.List"
                } &&
                method.usingFields.none { access ->
                    access.field.declaredClassName == module.model.name &&
                        access.field.typeName == "java.util.List"
                }
        }.requireSingle("URT module lazy items accessor")
        targets["moduleItems"] = moduleItems.descriptor

        // 挂在 DefaultUrtTimelineComponent 交付 UI 前的最终列表出口（对所有 URT 时间线统一生效）。
        val component = dexKit.findClass {
            matcher { usingStrings("DefaultUrtTimelineComponent") }
        }.toList().requireSingle("DefaultUrtTimelineComponent")
        val listTransforms = component.methods.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.paramTypeNames == listOf("java.util.List") &&
                method.returnTypeName == "java.util.List"
        }
        val finalListTransform = if (listTransforms.size == 1) {
            listTransforms.single()
        } else {
            listTransforms.filter { method ->
                method.invokes.any { it.name == "entrySet" || it.declaredClassName == "java.util.Map" }
            }.requireSingle("DefaultUrtTimelineComponent final timeline list transform")
        }
        targets["collector"] = finalListTransform.descriptor

        return targets
    }

    private fun inspectSerializedModel(
        dexKit: DexKitBridge,
        serialName: String,
    ): SerializedModelSchema {
        val serializerInit = dexKit.findMethod {
            matcher {
                addAnyOf { name("<clinit>") }
                addAnyOf { name("<init>") }
                usingEqStrings(serialName)
            }
        }.filter { method ->
            method.declaredClass?.methods?.any {
                it.name == "deserialize" &&
                    it.paramTypeNames == listOf("kotlinx.serialization.encoding.Decoder")
            } == true
        }.requireSingle("$serialName serializer initializer")

        val serializer = checkNotNull(serializerInit.declaredClass) { "$serialName serializer class" }
        val propertyNames = serializerInit.usingStrings
            .dropWhile { it != serialName }
            .drop(1)
        check(propertyNames.isNotEmpty()) { "No property names registered for $serialName" }

        val deserialize = serializer.methods.filter {
            it.name == "deserialize" &&
                it.paramTypeNames == listOf("kotlinx.serialization.encoding.Decoder")
        }.requireSingle("$serialName deserialize")

        val serialCtor = deserialize.invokes.filter {
            it.isConstructor &&
                it.declaredClassName != "java.lang.Object" &&
                !it.declaredClassName.startsWith("kotlinx.serialization.")
        }.distinctBy { it.descriptor }.requireSingle("$serialName synthetic serialization constructor")

        val model = checkNotNull(serialCtor.declaredClass) { "$serialName model class" }
        val bitmaskCount = (propertyNames.size + 31) / 32
        val ctorParams = serialCtor.paramTypeNames
        check(
            ctorParams.size >= bitmaskCount + propertyNames.size &&
                ctorParams.take(bitmaskCount).all { it == "int" },
        ) { "Unexpected serialization constructor signature for $serialName: ${serialCtor.descriptor}" }

        val writtenFields = serialCtor.usingFields.filter { access ->
            access.usingType == FieldUsingType.Write &&
                access.field.declaredClassName == model.name &&
                !Modifier.isStatic(access.field.modifiers)
        }.map { it.field }.distinctBy { it.descriptor }
        check(writtenFields.size >= propertyNames.size) {
            "Insufficient written fields in ${serialCtor.descriptor}: expected ${propertyNames.size}, got ${writtenFields.size}"
        }

        val orderedFields = writtenFields.take(propertyNames.size)
        val fieldsByName = LinkedHashMap<String, FieldData>(propertyNames.size)
        for (index in propertyNames.indices) {
            val expectedType = ctorParams[bitmaskCount + index]
            val field = orderedFields[index]
            check(field.typeName == expectedType) {
                "Serialized field type mismatch at $serialName[$index] (${propertyNames[index]}): " +
                    "field=${field.typeName}, expected=$expectedType"
            }
            fieldsByName[propertyNames[index]] = field
        }

        val expectedPrimaryParams = orderedFields.map { it.typeName }
        val primaryConstructor = model.methods.filter { method ->
            method.isConstructor &&
                !DexAccessFlags.isSynthetic(method.accessFlags) &&
                method.paramTypeNames == expectedPrimaryParams
        }.singleOrNull()

        return SerializedModelSchema(
            model = model,
            serialConstructor = serialCtor,
            primaryConstructor = primaryConstructor,
            orderedFields = orderedFields,
            fieldsByName = fieldsByName,
        )
    }

    private fun resolveInterfaceGetter(
        interfaceClass: ClassData,
        implClass: ClassData,
        backingField: FieldData,
        description: String,
    ): MethodData {
        val implGetters = implClass.methods.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.paramCount == 0 &&
                method.returnTypeName == backingField.typeName &&
                method.invokes.isEmpty() &&
                method.usingFields.any { access ->
                    access.usingType == FieldUsingType.Read &&
                        access.field.descriptor == backingField.descriptor
                }
        }
        val implNames = implGetters.map { it.name }.toSet()
        return interfaceClass.methods.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.paramCount == 0 &&
                method.returnTypeName == backingField.typeName &&
                method.name in implNames
        }.requireSingle(description)
    }

    private fun load(targets: Map<String, String>, classLoader: ClassLoader): UrtModelShape {
        fun clazz(role: String) = DexClass(targets.getValue(role)).getInstance(classLoader)
        fun field(role: String) = DexField(targets.getValue(role)).getFieldInstance(classLoader)
            .apply { isAccessible = true }
        fun method(role: String) = DexMethod(targets.getValue(role)).getMethodInstance(classLoader)
            .apply { isAccessible = true }
        fun constructor(role: String) = DexMethod(targets.getValue(role)).getConstructorInstance(classLoader)
            .apply { isAccessible = true }

        val moduleFields = generateSequence(0) { it + 1 }
            .map { index -> targets["moduleField$index"] }
            .takeWhile { it != null }
            .map { descriptor ->
                DexField(descriptor!!).getFieldInstance(classLoader).apply { isAccessible = true }
            }
            .toList()

        return UrtModelShape(
            timelineItemClass = clazz("timelineItem"),
            postClass = clazz("post"),
            rtbAdClass = clazz("rtbAd"),
            userClass = clazz("user"),
            trendClass = clazz("trend"),
            moduleClass = clazz("module"),
            moduleItemClass = clazz("moduleItem"),
            timelineItemGetEntryId = method("timelineItemGetEntryId"),
            timelineItemGetClientEventInfo = method("timelineItemGetClientEventInfo"),
            postPromotedMetadata = field("postPromotedMetadata"),
            rtbAdPromotedMetadata = field("rtbAdPromotedMetadata"),
            userPromotedMetadata = field("userPromotedMetadata"),
            trendTimelineTrend = field("trendTimelineTrend"),
            timelineTrendPromotedMetadata = field("timelineTrendPromotedMetadata"),
            clientEventInfoComponent = field("clientEventInfoComponent"),
            moduleInnerContent = field("moduleInnerContent"),
            moduleFields = moduleFields,
            moduleConstructor = constructor("moduleConstructor"),
            moduleItemItem = field("moduleItemItem"),
            moduleItemIsDispensable = field("moduleItemIsDispensable"),
            moduleItemConstructor = constructor("moduleItemConstructor"),
            timelineCollect = method("collector"),
            moduleGetItems = method("moduleItems"),
        )
    }
}
