package io.github.mangi.lull.core

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldUsingType
import java.lang.reflect.Modifier

/** 用序列化名称及编码、解码双方的成员关系确认模型。 */
internal object SerializedModelLocator {
    fun find(dexKit: DexKitBridge, serialName: String): ClassData {
        val serializer = dexKit.findMethod {
            matcher {
                name("<clinit>")
                usingEqStrings(serialName)
            }
        }.mapNotNull { it.declaredClass }.distinct().requireSingle("$serialName serializer")
        val deserialize = serializer.methods.filter {
            it.name == "deserialize" && it.paramTypeNames == listOf("kotlinx.serialization.encoding.Decoder")
        }.requireSingle("$serialName deserialize")
        val serialize = serializer.methods.filter {
            it.name == "serialize" && it.paramTypeNames ==
                listOf("kotlinx.serialization.encoding.Encoder", "java.lang.Object")
        }.requireSingle("$serialName serialize")
        val encodedOwners = serialize.usingFields.filter {
            it.usingType == FieldUsingType.Read && !Modifier.isStatic(it.field.modifiers)
        }.map { it.field.declaredClassName }.toSet()
        return deserialize.invokes.filter {
            it.isConstructor && it.declaredClassName in encodedOwners
        }.mapNotNull { it.declaredClass }.distinct().requireSingle("$serialName decoded model")
    }

}
