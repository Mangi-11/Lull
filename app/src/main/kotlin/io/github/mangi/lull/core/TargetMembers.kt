package io.github.mangi.lull.core

import java.lang.reflect.Field
import java.lang.reflect.Modifier

internal fun Class<*>.fieldsOfType(type: Class<*>): List<Field> = declaredFields.filter {
    !Modifier.isStatic(it.modifiers) && it.type == type
}.onEach { it.isAccessible = true }

internal fun Class<*>.fieldOfType(type: Class<*>): Field =
    fieldsOfType(type).requireSingle("${name} field of type ${type.name}")

internal fun <T> List<T>.requireSingle(description: String): T {
    check(size == 1) { "$description: expected one candidate, found $size: ${joinToString()}" }
    return single()
}
