package io.github.mangi.lull.core

import org.luckypray.dexkit.DexAccessFlags
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Modifier

internal class SerializedModel(
    val serialName: String,
    val clazz: ClassData,
    val deserializationConstructor: MethodData,
    val fields: Map<String, FieldData>,
) {
    val primaryConstructor: MethodData? by lazy {
        val expectedParams = fields.values.map { it.typeName }
        clazz.methods.filter { method ->
            method.isConstructor &&
                !DexAccessFlags.isSynthetic(method.accessFlags) &&
                method.paramTypeNames == expectedParams
        }.singleOrNull()
    }

    val preferredConstructor: MethodData
        get() = primaryConstructor ?: deserializationConstructor

    fun field(propertyName: String): FieldData = checkNotNull(fields[propertyName]) {
        "Serialized property '$propertyName' not found on $serialName (${clazz.name}); available=${fields.keys}"
    }
}

/**
 * 用 `kotlinx.serialization` 的序列化名称及编码、解码双方的成员关系确认混淆后的模型与字段映射。
 *
 * 同时兼容 R8 将 `Model.write$Self` 内联进 `$serializer.serialize` 或保留独立静态调用的两种形态，
 * 以及 `serialName` 出现在 `<clinit>`、`<init>` 或延迟初始化辅助方法中的情况。
 */
internal object SerializedModelLocator {
    private const val DECODER_TYPE = "kotlinx.serialization.encoding.Decoder"
    private const val ENCODER_TYPE = "kotlinx.serialization.encoding.Encoder"
    private const val COMPOSITE_ENCODER_TYPE = "kotlinx.serialization.encoding.CompositeEncoder"
    private const val SERIAL_DESCRIPTOR_TYPE = "kotlinx.serialization.descriptors.SerialDescriptor"

    fun find(dexKit: DexKitBridge, serialName: String): ClassData {
        val serializer = findSerializer(dexKit, serialName)
        return resolveModelFromSerializer(dexKit, serializer, serialName)
    }

    fun findSerializer(dexKit: DexKitBridge, serialName: String): ClassData {
        val methodsUsingSerialName = dexKit.findMethod {
            matcher {
                usingEqStrings(serialName)
            }
        }
        val directInitSerializers = methodsUsingSerialName
            .filter { it.isStaticInitializer || it.isConstructor }
            .mapNotNull { it.declaredClass }
            .distinct()
            .filter(::isKSerializerClass)
        if (directInitSerializers.isNotEmpty()) {
            return directInitSerializers.requireSingle("$serialName serializer")
        }

        val helperSerializers = methodsUsingSerialName
            .flatMap { method ->
                val owner = method.declaredClass
                if (owner != null && isKSerializerClass(owner)) {
                    listOf(owner)
                } else {
                    method.callers.mapNotNull { it.declaredClass }.filter(::isKSerializerClass)
                }
            }
            .distinct()
        return helperSerializers.requireSingle("$serialName serializer")
    }

    fun findDeserializationConstructor(dexKit: DexKitBridge, serialName: String): MethodData {
        val serializer = findSerializer(dexKit, serialName)
        val model = resolveModelFromSerializer(dexKit, serializer, serialName)
        val deserializeMethods = collectSerializerDelegates(
            serializer = serializer,
            roots = serializer.methods.filter(::isDeserializeMethod),
        )
        return findDeserializationConstructor(model, deserializeMethods, serialName)
    }

    /**
     * 一次性解析 `$serializer` 对应的宿主模型类、反序列化构造器及 `SerialDescriptor` `0..N-1`
     * 属性名到实例字段的有序映射。
     */
    fun inspect(dexKit: DexKitBridge, serialName: String): SerializedModel {
        val serializer = findSerializer(dexKit, serialName)
        val model = resolveModelFromSerializer(dexKit, serializer, serialName)
        val deserializeMethods = collectSerializerDelegates(
            serializer = serializer,
            roots = serializer.methods.filter(::isDeserializeMethod),
        )
        val serializeMethods = collectSerializerDelegates(
            serializer = serializer,
            roots = serializer.methods.filter(::isSerializeMethod),
        )
        val deserializationCtor = findDeserializationConstructor(model, deserializeMethods, serialName)
        val hierarchyClasses = model.hierarchyNames().toSet()
        val encodedFieldDescriptors = collectEncodedFields(serializeMethods)
            .filter { it.declaredClassName in hierarchyClasses }
            .map { it.descriptor }
            .toSet()

        val ctorWrittenFields = collectConstructorWrittenFields(deserializationCtor)
        val serializedFields = if (encodedFieldDescriptors.isNotEmpty()) {
            ctorWrittenFields.filter { it.descriptor in encodedFieldDescriptors }
        } else {
            ctorWrittenFields
        }

        val fieldCount = serializedFields.size
        check(matchesDeserializationCtorArity(deserializationCtor, fieldCount)) {
            "$serialName deserialization ctor ${deserializationCtor.descriptor} does not match $fieldCount serialized fields"
        }

        val rawElementNames = extractRegisteredElementNames(serializer, serialName)
        check(rawElementNames.size >= fieldCount) {
            "$serialName descriptor registered ${rawElementNames.size} strings after serialName, expected at least $fieldCount"
        }
        val elementNames = rawElementNames.take(fieldCount)
        check(elementNames.distinct().size == fieldCount) {
            "$serialName descriptor contains duplicate element names: $elementNames"
        }

        val fields = LinkedHashMap<String, FieldData>(fieldCount).apply {
            for (index in 0 until fieldCount) {
                put(elementNames[index], serializedFields[index])
            }
        }
        return SerializedModel(
            serialName = serialName,
            clazz = model,
            deserializationConstructor = deserializationCtor,
            fields = fields,
        )
    }

    fun findSerializedFieldMap(dexKit: DexKitBridge, serialName: String): Map<String, FieldData> =
        inspect(dexKit, serialName).fields

    private fun resolveModelFromSerializer(
        dexKit: DexKitBridge,
        serializer: ClassData,
        serialName: String,
    ): ClassData {
        val deserializeMethods = collectSerializerDelegates(
            serializer = serializer,
            roots = serializer.methods.filter(::isDeserializeMethod),
        )
        check(deserializeMethods.isNotEmpty()) { "$serialName deserialize: expected at least one method" }

        val serializeMethods = collectSerializerDelegates(
            serializer = serializer,
            roots = serializer.methods.filter(::isSerializeMethod),
        )
        check(serializeMethods.isNotEmpty()) { "$serialName serialize: expected at least one method" }

        val encodedOwners = collectEncodedOwners(serializeMethods)
        val decodedCandidates = collectDecodedCandidates(dexKit, deserializeMethods)

        if (encodedOwners.isNotEmpty()) {
            val matched = decodedCandidates.filter { candidate ->
                candidate.hierarchyNames().any { it in encodedOwners }
            }
            if (matched.isNotEmpty()) {
                return matched.requireSingle("$serialName decoded model")
            }
        }

        return decodedCandidates.requireSingle("$serialName decoded model")
    }

    private fun findDeserializationConstructor(
        model: ClassData,
        deserializeMethods: List<MethodData>,
        serialName: String,
    ): MethodData {
        val modelCtors = deserializeMethods
            .flatMap { it.invokes }
            .filter { it.isConstructor && it.declaredClassName == model.name }
            .distinct()
        val bitmaskCtors = modelCtors.filter { it.paramTypeNames.firstOrNull() == "int" }
        return (bitmaskCtors.ifEmpty { modelCtors })
            .requireSingle("$serialName deserialization constructor")
    }

    private fun extractRegisteredElementNames(
        serializer: ClassData,
        serialName: String,
    ): List<String> {
        val initCandidates = serializer.methods.filter { it.isStaticInitializer || it.isConstructor } +
            serializer.methods.filter { !it.isStaticInitializer && !it.isConstructor }
        for (method in initCandidates) {
            val strings = method.usingStrings
            val index = strings.indexOf(serialName)
            if (index >= 0) {
                return strings.subList(index + 1, strings.size)
            }
        }
        val delegated = serializer.methods
            .flatMap { it.invokes }
            .filter { serialName in it.usingStrings }
            .distinct()
            .requireSingle("$serialName descriptor initializer in ${serializer.name}")
        val strings = delegated.usingStrings
        return strings.subList(strings.indexOf(serialName) + 1, strings.size)
    }

    private fun collectConstructorWrittenFields(ctor: MethodData): List<FieldData> {
        val owner = ctor.declaredClass ?: return emptyList()
        val superClassName = owner.superClass?.name
        val superFields = if (superClassName != null && superClassName != "java.lang.Object") {
            ctor.invokes.filter {
                it.isConstructor && it.declaredClassName == superClassName
            }.singleOrNull()?.let(::collectConstructorWrittenFields).orEmpty()
        } else {
            emptyList()
        }
        val ownFields = ctor.usingFields
            .filter {
                it.usingType == FieldUsingType.Write &&
                    !Modifier.isStatic(it.field.modifiers) &&
                    it.field.declaredClassName == owner.name
            }
            .map { it.field }
            .distinctBy { it.descriptor }
        return superFields + ownFields
    }

    private fun matchesDeserializationCtorArity(ctor: MethodData, elementCount: Int): Boolean {
        val seenMaskCount = if (elementCount == 0) 1 else (elementCount + 31) / 32
        val validCount = ctor.paramCount == seenMaskCount + elementCount ||
            ctor.paramCount == seenMaskCount + elementCount + 1
        return validCount && ctor.paramTypeNames.take(seenMaskCount).all { it == "int" }
    }

    private fun collectSerializerDelegates(
        serializer: ClassData,
        roots: List<MethodData>,
    ): List<MethodData> {
        val delegates = roots.flatMap { root ->
            root.invokes.filter {
                it.declaredClassName == serializer.name && !it.isConstructor && !it.isStaticInitializer
            }
        }
        return (roots + delegates).distinct()
    }

    internal fun collectEncodedOwners(serializeMethods: List<MethodData>): Set<String> {
        val owners = LinkedHashSet<String>()
        for (method in serializeMethods) {
            if (method.paramCount == 2 && method.paramTypeNames[0] == ENCODER_TYPE) {
                val targetType = method.paramTypeNames[1]
                if (!isFrameworkOrSerializationType(targetType)) {
                    owners += targetType
                }
            }
        }
        collectEncodedFields(serializeMethods).mapTo(owners) { it.declaredClassName }
        for (helper in collectWriteSelfHelpers(serializeMethods)) {
            val firstParam = helper.paramTypeNames.firstOrNull()
            if (firstParam != null && !isFrameworkOrSerializationType(firstParam)) {
                owners += firstParam
            }
        }
        return owners
    }

    private fun collectEncodedFields(serializeMethods: List<MethodData>): List<FieldData> {
        val sources = (serializeMethods + collectWriteSelfHelpers(serializeMethods)).distinct()
        return sources
            .flatMap { it.usingFields }
            .filter { it.usingType == FieldUsingType.Read && !Modifier.isStatic(it.field.modifiers) }
            .map { it.field }
            .distinctBy { it.descriptor }
    }

    private fun collectWriteSelfHelpers(serializeMethods: List<MethodData>): List<MethodData> {
        val discovered = LinkedHashMap<String, MethodData>()
        val queue = ArrayDeque<MethodData>(serializeMethods)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (invoked in current.invokes) {
                val isWriteSelf = Modifier.isStatic(invoked.modifiers) &&
                    invoked.paramCount >= 2 &&
                    !isFrameworkOrSerializationType(invoked.paramTypeNames[0]) &&
                    (
                        COMPOSITE_ENCODER_TYPE in invoked.paramTypeNames ||
                            SERIAL_DESCRIPTOR_TYPE in invoked.paramTypeNames ||
                            invoked.declaredClassName == invoked.paramTypeNames[0]
                        )
                if (isWriteSelf && discovered.putIfAbsent(invoked.descriptor, invoked) == null) {
                    queue.add(invoked)
                }
            }
        }
        return discovered.values.toList()
    }

    private fun collectDecodedCandidates(
        dexKit: DexKitBridge,
        deserializeMethods: List<MethodData>,
    ): List<ClassData> {
        val candidates = LinkedHashSet<ClassData>()
        for (method in deserializeMethods) {
            val returnTypeName = method.returnTypeName
            if (!isFrameworkOrSerializationType(returnTypeName)) {
                (method.returnType ?: dexKit.getClassData(returnTypeName))?.let(candidates::add)
            }
        }
        val invokedCtors = deserializeMethods
            .flatMap { it.invokes }
            .filter { it.isConstructor && !isFrameworkOrSerializationType(it.declaredClassName) }
        val preferredCtors = invokedCtors
            .filter { it.paramTypeNames.firstOrNull() == "int" }
            .ifEmpty { invokedCtors }
        for (ctor in preferredCtors) {
            (ctor.declaredClass ?: dexKit.getClassData(ctor.declaredClassName))?.let(candidates::add)
        }
        return candidates.toList()
    }

    private fun ClassData.hierarchyNames(): Sequence<String> =
        generateSequence(this) { current ->
            current.superClass?.takeIf { it.name != "java.lang.Object" }
        }.map { it.name }

    private fun isKSerializerClass(clazz: ClassData): Boolean =
        clazz.methods.any(::isDeserializeMethod) && clazz.methods.any(::isSerializeMethod)

    private fun isDeserializeMethod(method: MethodData): Boolean =
        method.name == "deserialize" && method.paramTypeNames == listOf(DECODER_TYPE)

    private fun isSerializeMethod(method: MethodData): Boolean =
        method.name == "serialize" && method.paramCount == 2 && method.paramTypeNames[0] == ENCODER_TYPE

    private fun isFrameworkOrSerializationType(typeName: String): Boolean =
        typeName == "void" ||
            typeName == "boolean" ||
            typeName == "byte" ||
            typeName == "short" ||
            typeName == "char" ||
            typeName == "int" ||
            typeName == "long" ||
            typeName == "float" ||
            typeName == "double" ||
            typeName.startsWith("java.") ||
            typeName.startsWith("kotlin.") ||
            typeName.startsWith("kotlinx.serialization.") ||
            typeName.startsWith("android.") ||
            typeName.startsWith("androidx.")
}
