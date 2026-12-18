package io.github.mangi.lull.core

import java.lang.reflect.Constructor
import java.lang.reflect.Modifier

/** 使用宿主的 Compose Snapshot MutableState，让模块配置变化后宿主界面能够即时重组。 */
internal class HostComposeStateFactory(stateClass: Class<*>, policyClass: Class<*>) {
    private val constructor: Constructor<*> = stateClass.declaredConstructors.filter {
        it.parameterCount == 2 && it.parameterTypes[0] == Any::class.java &&
            it.parameterTypes[1].isAssignableFrom(policyClass)
    }.requireSingle("Host mutable state constructor").apply { isAccessible = true }

    private val policy = policyClass.declaredFields.filter {
        Modifier.isStatic(it.modifiers) && it.type == policyClass
    }.mapNotNull { it.apply { isAccessible = true }.get(null) }
        .filter { it.toString() == "StructuralEqualityPolicy" }
        .requireSingle("Host structural equality policy")

    fun <T : Any> create(initialValue: T): HostComposeState<T> =
        HostComposeState(constructor.newInstance(initialValue, policy))

    companion object {
        fun resolve(context: HookContext): HostComposeStateFactory = resolveCachedTargets(
            context,
            name = "host-compose-state",
            revision = 1,
            discover = { dexKit ->
                fun stringOwner(anchor: String) = dexKit.findMethod {
                    matcher { name("toString"); usingStrings(anchor) }
                }.mapNotNull { it.declaredClass }.distinct().requireSingle(anchor)
                mapOf(
                    "mutableState" to stringOwner("MutableState(value=").name,
                    "policy" to stringOwner("StructuralEqualityPolicy").name,
                )
            },
            load = { targets, loader ->
                HostComposeStateFactory(
                    loader.loadClass(targets.getValue("mutableState")),
                    loader.loadClass(targets.getValue("policy")),
                )
            },
        )
    }
}

internal class HostComposeState<T : Any>(private val state: Any) {
    private val getter = state.javaClass.getMethod("getValue").apply { isAccessible = true }
    private val setter = state.javaClass.getMethod("setValue", Any::class.java).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    fun get(): T = getter.invoke(state) as T

    fun set(value: T) {
        setter.invoke(state, value)
    }
}
