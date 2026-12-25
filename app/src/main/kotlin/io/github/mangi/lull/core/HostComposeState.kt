package io.github.mangi.lull.core

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 使用宿主的 Compose Snapshot MutableState，让模块配置变化后宿主界面能够即时重组。 */
internal class HostComposeStateFactory(
    private val constructor: Constructor<*>,
    private val policy: Any,
    private val getter: Method,
    private val setter: Method,
) {
    fun <T : Any> create(initialValue: T): HostComposeState<T> =
        HostComposeState(constructor.newInstance(initialValue, policy), getter, setter)

    companion object {
        internal const val REVISION = 2
        private const val MUTABLE_STATE_ANCHOR = "MutableState(value="
        private const val STRUCTURAL_POLICY_ANCHOR = "StructuralEqualityPolicy"

        fun resolve(context: HookContext): HostComposeStateFactory = resolveCachedTargets(
            context,
            name = "host-compose-state",
            revision = REVISION,
            discover = ::discover,
            load = ::load,
        )

        internal fun discover(dexKit: DexKitBridge): Map<String, String> {
            fun toStringOwner(anchor: String): ClassData = dexKit.findMethod {
                matcher {
                    name("toString")
                    returnType("java.lang.String")
                    paramCount(0)
                    usingStrings(anchor)
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle(anchor)

            val policyClass = toStringOwner(STRUCTURAL_POLICY_ANCHOR)
            val policyStaticFields = policyClass.fields.filter {
                Modifier.isStatic(it.modifiers) && it.typeName == policyClass.name
            }
            check(policyStaticFields.isNotEmpty()) {
                "Host structural equality policy static fields not found on ${policyClass.name}"
            }

            val policyInterface = policyClass.interfaces.filter { iface ->
                iface.methods.any { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.returnTypeName == "boolean" &&
                        method.paramTypeNames == listOf("java.lang.Object", "java.lang.Object")
                }
            }.requireSingle("Host SnapshotMutationPolicy interface")
            val policyEquivalent = policyInterface.methods.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnTypeName == "boolean" &&
                    method.paramTypeNames == listOf("java.lang.Object", "java.lang.Object")
            }.requireSingle("Host SnapshotMutationPolicy.equivalent")

            val toStringStateClass = toStringOwner(MUTABLE_STATE_ANCHOR)
            val stateClass = if (!Modifier.isAbstract(toStringStateClass.modifiers)) {
                toStringStateClass
            } else {
                dexKit.findClass {
                    matcher { superClass(toStringStateClass.name) }
                }.filter { candidate ->
                    !Modifier.isAbstract(candidate.modifiers) &&
                        candidate.methods.any { ctor ->
                            ctor.isConstructor &&
                                ctor.paramCount == 2 &&
                                ctor.paramTypeNames[0] == "java.lang.Object" &&
                                (ctor.paramTypeNames[1] == policyInterface.name || ctor.paramTypeNames[1] == policyClass.name)
                        }
                }.requireSingle("Concrete host MutableState class")
            }

            val stateHierarchy = generateSequence(stateClass) { current ->
                current.superClass?.takeIf { it.name != "java.lang.Object" }
            }.toList()
            val stateHierarchyNames = stateHierarchy.map { it.name }.toSet()

            val constructor = stateClass.methods.filter { method ->
                method.isConstructor &&
                    method.paramCount == 2 &&
                    method.paramTypeNames[0] == "java.lang.Object" &&
                    (method.paramTypeNames[1] == policyInterface.name || method.paramTypeNames[1] == policyClass.name)
            }.requireSingle("Host mutable state constructor")

            val hierarchyMethods = stateHierarchy.flatMap { it.methods }

            val getterCandidates = hierarchyMethods.filter { method ->
                method.isMethod &&
                    !Modifier.isStatic(method.modifiers) &&
                    !Modifier.isAbstract(method.modifiers) &&
                    method.paramCount == 0 &&
                    method.returnTypeName == "java.lang.Object"
            }
            val getter = (
                getterCandidates.filter { method ->
                    method.usingFields.any { access ->
                        access.usingType == FieldUsingType.Read &&
                            !Modifier.isStatic(access.field.modifiers) &&
                            access.field.declaredClassName in stateHierarchyNames &&
                            access.field.typeName != policyInterface.name &&
                            access.field.typeName != policyClass.name
                    }
                }.ifEmpty {
                    getterCandidates.filter { method -> method.name == "getValue" }
                }
                ).requireSingle("Host mutable state getter")

            val setterCandidates = hierarchyMethods.filter { method ->
                method.isMethod &&
                    !Modifier.isStatic(method.modifiers) &&
                    !Modifier.isAbstract(method.modifiers) &&
                    method.paramTypeNames == listOf("java.lang.Object") &&
                    method.returnTypeName == "void"
            }
            val setter = (
                setterCandidates.filter { method ->
                    method.invokes.any { it.descriptor == policyEquivalent.descriptor }
                }.ifEmpty {
                    setterCandidates.filter { method -> method.name == "setValue" }
                }
                ).requireSingle("Host mutable state setter")

            return mapOf(
                "mutableState" to stateClass.name,
                "policy" to policyClass.name,
                "constructor" to constructor.descriptor,
                "getter" to getter.descriptor,
                "setter" to setter.descriptor,
            )
        }

        private fun load(targets: Map<String, String>, loader: ClassLoader): HostComposeStateFactory {
            val policyClass = loader.loadClass(targets.getValue("policy"))
            val policy = policyClass.declaredFields
                .filter { Modifier.isStatic(it.modifiers) && it.type == policyClass }
                .mapNotNull { it.apply { isAccessible = true }.get(null) }
                .filter { it.toString() == STRUCTURAL_POLICY_ANCHOR }
                .requireSingle("Host structural equality policy")

            val constructor = DexMethod(targets.getValue("constructor"))
                .getConstructorInstance(loader)
                .apply { isAccessible = true }
            val getter = DexMethod(targets.getValue("getter"))
                .getMethodInstance(loader)
                .apply { isAccessible = true }
            val setter = DexMethod(targets.getValue("setter"))
                .getMethodInstance(loader)
                .apply { isAccessible = true }

            return HostComposeStateFactory(
                constructor = constructor,
                policy = policy,
                getter = getter,
                setter = setter,
            )
        }
    }
}

internal class HostComposeState<T : Any>(
    private val state: Any,
    private val getter: Method,
    private val setter: Method,
) {
    @Suppress("UNCHECKED_CAST")
    fun get(): T = getter.invoke(state) as T

    fun set(value: T) {
        setter.invoke(state, value)
    }
}
