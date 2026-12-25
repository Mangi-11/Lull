package io.github.mangi.lull.hook.premium

import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class LocalPremiumTargets(
    val featureSwitches: List<Method>,
    val booleanWrappers: List<Method>,
    val subscriptions: Method,
) {
    init {
        require(featureSwitches.isNotEmpty()) { "No feature switch reader resolved" }
        for (method in featureSwitches) {
            require(
                !Modifier.isStatic(method.modifiers) &&
                    (method.returnType == Any::class.java || method.returnType == Boolean::class.javaPrimitiveType) &&
                    method.parameterTypes.toList() == listOf(String::class.java, Boolean::class.javaPrimitiveType),
            ) { "Invalid feature switch method: $method" }
        }
        for (wrapper in booleanWrappers) {
            require(
                !Modifier.isStatic(wrapper.modifiers) &&
                    wrapper.returnType == Boolean::class.javaPrimitiveType &&
                    wrapper.parameterTypes.toList() == listOf(String::class.java, Boolean::class.javaPrimitiveType),
            ) { "Invalid feature switch boolean wrapper: $wrapper" }
        }
        require(
            !Modifier.isStatic(subscriptions.modifiers) &&
                subscriptions.returnType == Boolean::class.javaPrimitiveType &&
                subscriptions.parameterTypes.toList() == listOf(Array<String>::class.java),
        ) { "Invalid local subscriptions method: $subscriptions" }
    }

    companion object {
        private const val CACHE_NAME = "premium"
        internal const val REVISION = 3

        fun resolve(context: HookContext): LocalPremiumTargets = resolveCachedTargets(
            context = context,
            name = CACHE_NAME,
            revision = REVISION,
            discover = ::discover,
            load = ::load,
        )

        internal fun featureSwitchTargets(dexKit: DexKitBridge): Map<String, String> {
            val flagLookupParams = listOf("java.lang.String", "boolean")
            val repository = dexKit.findMethod {
                matcher {
                    usingStrings(":::experiment")
                }
            }.mapNotNull { it.declaredClass }.distinct().filter { candidate ->
                candidate.methods.any { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.paramTypeNames == flagLookupParams &&
                        (method.returnTypeName == "java.lang.Object" || method.returnTypeName == "boolean")
                }
            }.requireSingle("Feature switches repository")

            val valueGetters = repository.methods.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnTypeName == "java.lang.Object" &&
                    method.paramTypeNames == flagLookupParams
            }.sortedBy { it.descriptor }

            val booleanGetters = repository.methods.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnTypeName == "boolean" &&
                    method.paramTypeNames == flagLookupParams
            }.sortedBy { it.descriptor }

            val targets = linkedMapOf<String, String>()
            if (valueGetters.size == 1) {
                // getFeatureSwitchValue(String, boolean): Object 统一承载所有 get* 与 peek* 读取。
                targets["featureSwitch0"] = valueGetters.single().descriptor
                booleanGetters.forEachIndexed { index, wrapper ->
                    targets["booleanWrapper$index"] = wrapper.descriptor
                }
            } else {
                check(booleanGetters.isNotEmpty()) {
                    "Feature switch boolean readers not found on ${repository.name}"
                }
                booleanGetters.forEachIndexed { index, getter ->
                    targets["featureSwitch$index"] = getter.descriptor
                }
            }
            return targets
        }

        internal fun discover(dexKit: DexKitBridge): Map<String, String> {
            val targets = LinkedHashMap(featureSwitchTargets(dexKit))
            val subscriptionCandidates = dexKit.findMethod {
                matcher {
                    returnType("boolean")
                    paramTypes("java.lang.String[]")
                    usingEqStrings("subscriptions")
                }
            }.filter { method ->
                !Modifier.isStatic(method.modifiers)
            }.toList()

            val subscriptions = if (subscriptionCandidates.size == 1) {
                subscriptionCandidates.single()
            } else {
                subscriptionCandidates.filter { method ->
                    method.declaredClass?.methods?.any { sibling ->
                        "subscriptions" in sibling.usingStrings &&
                            sibling.invokes.any { it.name == "putStringSet" }
                    } == true
                }.requireSingle("Local subscription feature membership")
            }
            targets["subscriptions"] = subscriptions.descriptor
            return targets
        }

        internal fun loadIndexedMethods(
            targets: Map<String, String>,
            prefix: String,
            classLoader: ClassLoader,
        ): List<Method> = generateSequence(0) { it + 1 }
            .map { index -> targets["$prefix$index"] }
            .takeWhile { it != null }
            .map { descriptor ->
                DexMethod(descriptor!!).getMethodInstance(classLoader).apply { isAccessible = true }
            }
            .toList()

        private fun load(targets: Map<String, String>, classLoader: ClassLoader): LocalPremiumTargets {
            val featureSwitches = loadIndexedMethods(targets, "featureSwitch", classLoader)
            val booleanWrappers = loadIndexedMethods(targets, "booleanWrapper", classLoader)
            val subscriptions = DexMethod(targets.getValue("subscriptions"))
                .getMethodInstance(classLoader)
                .apply { isAccessible = true }
            return LocalPremiumTargets(
                featureSwitches = featureSwitches,
                booleanWrappers = booleanWrappers,
                subscriptions = subscriptions,
            )
        }
    }
}
