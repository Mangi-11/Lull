package io.github.mangi.lull.hook.translation

import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal data class ForceGrokTranslationTargets(
    val getBoolean: Method,
    val peekBoolean: Method,
) {
    companion object {
        private val BOOLEAN_SWITCH_PARAMS = listOf("java.lang.String", "boolean")

        fun resolve(context: HookContext): ForceGrokTranslationTargets = resolveCachedTargets(
            context, "force-grok-translation", 1,
            discover = { dexKit ->
                val repository = dexKit.findMethod {
                    matcher {
                        usingStrings(":::experiment")
                    }
                }.mapNotNull { it.declaredClass }.distinct().filter { candidate ->
                    candidate.methods.any { method ->
                        method.name == "getBoolean" && method.returnTypeName == "boolean" &&
                            method.paramTypeNames == BOOLEAN_SWITCH_PARAMS
                    } && candidate.methods.any { method ->
                        method.name == "peekBoolean" && method.returnTypeName == "boolean" &&
                            method.paramTypeNames == BOOLEAN_SWITCH_PARAMS
                    }
                }.requireSingle("Feature switches repository")

                val getBoolean = repository.methods.filter {
                    it.name == "getBoolean" && it.returnTypeName == "boolean" &&
                        it.paramTypeNames == BOOLEAN_SWITCH_PARAMS
                }.requireSingle("Feature switch getBoolean")

                val peekBoolean = repository.methods.filter {
                    it.name == "peekBoolean" && it.returnTypeName == "boolean" &&
                        it.paramTypeNames == BOOLEAN_SWITCH_PARAMS
                }.requireSingle("Feature switch peekBoolean")

                mapOf(
                    "getBoolean" to getBoolean.descriptor,
                    "peekBoolean" to peekBoolean.descriptor,
                )
            },
            load = { targets, classLoader ->
                fun method(key: String) = DexMethod(targets.getValue(key)).getMethodInstance(classLoader)
                    .apply { isAccessible = true }
                ForceGrokTranslationTargets(
                    getBoolean = method("getBoolean"),
                    peekBoolean = method("peekBoolean"),
                ).also { result ->
                    val expectedParams = listOf(String::class.java, Boolean::class.javaPrimitiveType)
                    for (m in listOf(result.getBoolean, result.peekBoolean)) {
                        require(m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.toList() == expectedParams)
                        require(!Modifier.isStatic(m.modifiers))
                    }
                }
            },
        )
    }
}
