package io.github.mangi.lull.hook.ads

import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 仅保存由 DexKit 序列化契约验证后的宿主成员，过滤与复制路径不做启发式字段搜索。 */
internal class UrtModelShape(
    val timelineItemClass: Class<*>,
    val postClass: Class<*>,
    val rtbAdClass: Class<*>,
    val userClass: Class<*>,
    val trendClass: Class<*>,
    val moduleClass: Class<*>,
    val moduleItemClass: Class<*>,
    val timelineItemGetEntryId: Method,
    val timelineItemGetClientEventInfo: Method,
    val postPromotedMetadata: Field,
    val rtbAdPromotedMetadata: Field,
    val userPromotedMetadata: Field,
    val trendTimelineTrend: Field,
    val timelineTrendPromotedMetadata: Field,
    val clientEventInfoComponent: Field,
    val moduleInnerContent: Field,
    private val moduleFields: List<Field>,
    private val moduleConstructor: Constructor<*>,
    val moduleItemItem: Field,
    val moduleItemIsDispensable: Field,
    private val moduleItemConstructor: Constructor<*>,
    val timelineCollect: Method,
    val moduleGetItems: Method,
) {
    private val innerContentIndex: Int = moduleFields.indexOf(moduleInnerContent)
    private val moduleInvoker = ModelConstructorInvoker(moduleConstructor, moduleFields)
    private val moduleItemFields = listOf(moduleItemItem, moduleItemIsDispensable)
    private val moduleItemInvoker = ModelConstructorInvoker(moduleItemConstructor, moduleItemFields)

    init {
        require(listOf(postClass, userClass, trendClass, moduleClass).all(timelineItemClass::isAssignableFrom)) {
            "URT models do not implement resolved TimelineItem interface ${timelineItemClass.name}"
        }
        require(
            timelineItemGetEntryId.declaringClass.isAssignableFrom(timelineItemClass) &&
                timelineItemGetEntryId.parameterCount == 0 &&
                timelineItemGetEntryId.returnType == String::class.java,
        ) { "Invalid TimelineItem entryId getter" }
        require(
            timelineItemGetClientEventInfo.declaringClass.isAssignableFrom(timelineItemClass) &&
                timelineItemGetClientEventInfo.parameterCount == 0 &&
                timelineItemGetClientEventInfo.returnType == clientEventInfoComponent.declaringClass,
        ) { "Invalid TimelineItem clientEventInfo getter" }
        require(
            clientEventInfoComponent.type == String::class.java &&
                !Modifier.isStatic(clientEventInfoComponent.modifiers),
        ) { "Invalid ClientEventInfo.component field" }
        require(
            moduleInnerContent.declaringClass == moduleClass &&
                moduleInnerContent.type == List::class.java &&
                !Modifier.isStatic(moduleInnerContent.modifiers) &&
                innerContentIndex >= 0,
        ) { "Invalid UrtTimelineModule.innerContent field" }
        require(moduleFields.isNotEmpty() && moduleFields.distinct().size == moduleFields.size) {
            "Invalid UrtTimelineModule serialized field list"
        }
        require(
            moduleItemItem.declaringClass == moduleItemClass &&
                moduleItemItem.type == timelineItemClass &&
                moduleItemIsDispensable.declaringClass == moduleItemClass &&
                moduleItemIsDispensable.type == Boolean::class.javaPrimitiveType,
        ) { "Invalid UrtTimelineModuleItem fields" }
        require(
            moduleGetItems.declaringClass == moduleClass &&
                moduleGetItems.parameterCount == 0 &&
                moduleGetItems.returnType == List::class.java &&
                !Modifier.isStatic(moduleGetItems.modifiers),
        ) { "Invalid URT module items accessor" }
        require(
            !Modifier.isStatic(timelineCollect.modifiers) &&
                timelineCollect.returnType == List::class.java &&
                timelineCollect.parameterTypes.toList() == listOf(List::class.java),
        ) { "Invalid URT timeline list transform" }
    }

    fun copyModule(module: Any, items: List<*>): Any =
        moduleInvoker.newInstance { index ->
            if (index == innerContentIndex) items else moduleFields[index].get(module)
        }

    fun copyModuleItem(item: Any, nestedItem: Any): Any =
        moduleItemInvoker.newInstance { index ->
            if (index == 0) nestedItem else moduleItemIsDispensable.getBoolean(item)
        }

    /** 兼容 Kotlin data class 主构造器与 kotlinx.serialization 合成 `(seenBitmask..., fields..., marker?)` 构造器。 */
    private class ModelConstructorInvoker(
        private val constructor: Constructor<*>,
        fields: List<Field>,
    ) {
        private val fieldCount = fields.size
        private val bitmaskCount: Int
        private val hasTrailingMarker: Boolean

        init {
            val params = constructor.parameterTypes.toList()
            val fieldTypes = fields.map { it.type }
            if (params == fieldTypes) {
                bitmaskCount = 0
                hasTrailingMarker = false
            } else {
                val masks = (fieldCount + 31) / 32
                require(
                    params.size in (masks + fieldCount)..(masks + fieldCount + 1) &&
                        params.take(masks).all { it == Int::class.javaPrimitiveType } &&
                        params.subList(masks, masks + fieldCount) == fieldTypes,
                ) { "Constructor $constructor does not match serialized fields $fieldTypes" }
                bitmaskCount = masks
                hasTrailingMarker = params.size == masks + fieldCount + 1
                if (hasTrailingMarker) {
                    require(!params.last().isPrimitive) {
                        "Unexpected primitive trailing serialization marker on $constructor"
                    }
                }
            }
        }

        inline fun newInstance(valueAt: (Int) -> Any?): Any {
            val totalArgs = bitmaskCount + fieldCount + if (hasTrailingMarker) 1 else 0
            val args = arrayOfNulls<Any>(totalArgs)
            for (i in 0 until bitmaskCount) {
                args[i] = -1
            }
            for (i in 0 until fieldCount) {
                args[bitmaskCount + i] = valueAt(i)
            }
            return constructor.newInstance(*args)
        }
    }
}
