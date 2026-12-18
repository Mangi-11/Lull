package io.github.mangi.lull.hook.translation

import io.github.mangi.lull.core.requireSingle
import java.lang.reflect.Constructor
import java.lang.reflect.Modifier

/** 使用宿主的 Snapshot state，让开关与当前正在显示的翻译一起重组。 */
internal class HostBooleanStateFactory(stateClass: Class<*>, policyClass: Class<*>) {
    private val constructor: Constructor<*> = stateClass.declaredConstructors.filter {
        it.parameterCount == 2 && it.parameterTypes[0] == Any::class.java &&
            it.parameterTypes[1].isAssignableFrom(policyClass)
    }.requireSingle("Host mutable state constructor").apply { isAccessible = true }
    private val policy = policyClass.declaredFields.filter {
        Modifier.isStatic(it.modifiers) && it.type == policyClass
    }.mapNotNull { it.apply { isAccessible = true }.get(null) }
        .filter { it.toString() == "StructuralEqualityPolicy" }
        .requireSingle("Host structural equality policy")

    fun create(value: Boolean): HostBooleanState = HostBooleanState(constructor.newInstance(value, policy))
}

internal class HostBooleanState(private val state: Any) {
    private val getter = state.javaClass.getMethod("getValue").apply { isAccessible = true }
    private val setter = state.javaClass.getMethod("setValue", Any::class.java).apply { isAccessible = true }

    fun get(): Boolean = getter.invoke(state) as Boolean
    fun set(value: Boolean) { setter.invoke(state, value) }
}
