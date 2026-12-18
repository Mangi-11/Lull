package io.github.mangi.lull.hook.ads

import io.github.mangi.lull.core.fieldOfType
import io.github.mangi.lull.core.fieldsOfType
import io.github.mangi.lull.core.requireSingle
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 仅保存已经验证的宿主成员，过滤路径不再访问 DexKit。 */
internal class UrtModelShape(
    val postClass: Class<*>,
    val rtbAdClass: Class<*>,
    val userClass: Class<*>,
    val trendClass: Class<*>,
    val moduleClass: Class<*>,
    val moduleItemClass: Class<*>,
    timelineTrendClass: Class<*>,
    promotedMetadataClass: Class<*>,
    clientEventInfoClass: Class<*>,
    val clientEventInfoComponent: Field,
    val moduleInnerContent: Field,
    private val moduleEntryId: Field,
    val timelineCollect: Method,
    val moduleGetItems: Method,
) {
    val timelineItemClass = postClass.interfaces.filter { candidate ->
        listOf(userClass, trendClass, moduleClass).all(candidate::isAssignableFrom) &&
            candidate.methods.count { it.parameterCount == 0 && it.returnType == String::class.java } == 1 &&
            candidate.methods.count { it.parameterCount == 0 && it.returnType == clientEventInfoClass } == 1
    }.requireSingle("URT timeline item interface")

    val timelineItemGetEntryId = timelineItemClass.getter(String::class.java)
    val timelineItemGetClientEventInfo = timelineItemClass.getter(clientEventInfoClass)
    val postPromotedMetadata = postClass.fieldOfType(promotedMetadataClass)
    val rtbAdPromotedMetadata = rtbAdClass.fieldOfType(promotedMetadataClass)
    val userPromotedMetadata = userClass.fieldOfType(promotedMetadataClass)
    val trendTimelineTrend = trendClass.fieldOfType(timelineTrendClass)
    val timelineTrendPromotedMetadata = timelineTrendClass.fieldOfType(promotedMetadataClass)
    val moduleItemItem = moduleItemClass.fieldOfType(timelineItemClass)
    val moduleItemIsDispensable = moduleItemClass.fieldOfType(Boolean::class.javaPrimitiveType!!)

    private val moduleConstructor = moduleClass.declaredConstructors.filter { constructor ->
        val types = constructor.parameterTypes
        !constructor.isSynthetic && types.size >= 7 &&
            types[0] == List::class.java && types[4] == Long::class.javaPrimitiveType &&
            types[5] == String::class.java && types[6] == clientEventInfoClass
    }.requireSingle("URT module constructor").apply { isAccessible = true }

    // 按类型及语义锚点将主构造参数映射到实例字段；同类型多字段（List/String）通过 innerContent/entryId 显式区分。
    private val moduleFields: List<Field> = run {
        val types = moduleConstructor.parameterTypes
        val otherLists = moduleClass.fieldsOfType(List::class.java).filter { it != moduleInnerContent }
        val otherStrings = moduleClass.fieldsOfType(String::class.java).filter { it != moduleEntryId }
        types.mapIndexed { index, type ->
            when {
                index == 0 && type == List::class.java -> moduleInnerContent
                index == 5 && type == String::class.java -> moduleEntryId
                type == List::class.java -> otherLists.requireSingle("${moduleClass.name} secondary List field")
                type == String::class.java -> otherStrings.requireSingle("${moduleClass.name} secondary String field")
                else -> moduleClass.fieldOfType(type)
            }
        }
    }
    private val moduleItemConstructor: Constructor<*> = moduleItemClass
        .getDeclaredConstructor(timelineItemClass, Boolean::class.javaPrimitiveType!!)
        .apply { isAccessible = true }

    init {
        require(clientEventInfoComponent.declaringClass == clientEventInfoClass &&
            clientEventInfoComponent.type == String::class.java &&
            !Modifier.isStatic(clientEventInfoComponent.modifiers)) { "Invalid client event component field" }
        require(moduleInnerContent.declaringClass == moduleClass &&
            moduleInnerContent.type == List::class.java &&
            !Modifier.isStatic(moduleInnerContent.modifiers)) { "Invalid URT module innerContent field" }
        require(moduleEntryId.declaringClass == moduleClass &&
            moduleEntryId.type == String::class.java &&
            !Modifier.isStatic(moduleEntryId.modifiers)) { "Invalid URT module entryId field" }
        require(moduleFields.distinct().size == moduleFields.size) { "Duplicate URT module constructor field mapping" }
        require(moduleGetItems.declaringClass == moduleClass && moduleGetItems.parameterCount == 0 &&
            moduleGetItems.returnType == List::class.java && !Modifier.isStatic(moduleGetItems.modifiers)) {
            "Invalid URT module items accessor"
        }
        require(!Modifier.isStatic(timelineCollect.modifiers) &&
            timelineCollect.returnType == List::class.java &&
            timelineCollect.parameterTypes.toList() == listOf(List::class.java)
        ) { "Invalid URT timeline list transform" }
    }

    fun copyModule(module: Any, items: List<*>): Any {
        val arguments = moduleFields.map { it.get(module) }.toTypedArray()
        arguments[0] = items
        return moduleConstructor.newInstance(*arguments)
    }

    fun copyModuleItem(item: Any, nestedItem: Any): Any =
        moduleItemConstructor.newInstance(nestedItem, moduleItemIsDispensable.getBoolean(item))
}

private fun Class<*>.getter(type: Class<*>): Method = methods.filter {
    !Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType == type
}.requireSingle("${name} getter of ${type.name}").apply { isAccessible = true }
