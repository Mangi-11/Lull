package io.github.mangi.lull.hook.premium

import org.luckypray.dexkit.wrap.DexMethod
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal data class LocalPremiumTargets(val featureSwitch: Method, val subscriptions: Method) {
    companion object {
        fun resolve(context: HookContext): LocalPremiumTargets = resolveCachedTargets(
            context, "premium", 2,
            discover = { dexKit ->
                val repository = dexKit.findMethod {
                    matcher {
                        usingStrings(":::experiment")
                    }
                }.mapNotNull { it.declaredClass }.distinct().filter { candidate ->
                    candidate.methods.any { method ->
                        method.name == "getBoolean" && method.returnTypeName == "boolean" &&
                            method.paramTypeNames == listOf("java.lang.String", "boolean")
                    }
                }.requireSingle("Feature switches repository")
                val getter = repository.methods.filter {
                    it.name == "getBoolean" && it.returnTypeName == "boolean" &&
                        it.paramTypeNames == listOf("java.lang.String", "boolean")
                }.requireSingle("Feature switch boolean getter")
                val subscriptions = dexKit.findMethod {
                    matcher {
                        returnType("boolean")
                        paramTypes("java.lang.String[]")
                        usingEqStrings("subscriptions")
                    }
                }.filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.declaredClass?.methods?.any { sibling ->
                            sibling.usingStrings.contains("subscriptions") &&
                                sibling.invokes.any { it.name == "putStringSet" }
                        } == true
                }.toList().requireSingle("Local subscription feature membership")
                mapOf("featureSwitch" to getter.descriptor, "subscriptions" to subscriptions.descriptor)
            },
            load = { targets, classLoader ->
                fun method(key: String) = DexMethod(targets.getValue(key)).getMethodInstance(classLoader)
                    .apply { isAccessible = true }
                LocalPremiumTargets(method("featureSwitch"), method("subscriptions")).also { result ->
                    require(result.featureSwitch.returnType == Boolean::class.javaPrimitiveType &&
                        result.featureSwitch.parameterTypes.toList() == listOf(String::class.java, Boolean::class.javaPrimitiveType))
                    require(result.subscriptions.returnType == Boolean::class.javaPrimitiveType &&
                        result.subscriptions.parameterTypes.toList() == listOf(Array<String>::class.java))
                    require(!Modifier.isStatic(result.featureSwitch.modifiers) && !Modifier.isStatic(result.subscriptions.modifiers))
                }
            },
        )
    }
}
