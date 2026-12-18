package io.github.mangi.lull.hook.translation

import org.luckypray.dexkit.wrap.DexMethod
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object TranslationStatusTarget {
    fun resolve(context: HookContext): Method = resolveCachedTargets(
        context, "translation-status", 1,
        discover = { dexKit ->
            val state = dexKit.findMethod {
                matcher {
                    name("<clinit>")
                    usingEqStrings("Idle", "Loading", "Translating", "Translated", "TranslatedReadOnly", "Error")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("Translation display state")
            val renderer = dexKit.findMethod {
                matcher {
                    returnType("void")
                    paramTypes(state.name, "androidx.compose.ui.Modifier", "java.lang.String", "boolean",
                        "kotlin.jvm.functions.Function1", "kotlin.jvm.functions.Function0",
                        "androidx.compose.runtime.Composer", "int", "int")
                }
            }.filter { Modifier.isStatic(it.modifiers) }.requireSingle("Translation action renderer")
            mapOf("renderer" to renderer.descriptor)
        },
        load = { targets, loader ->
            DexMethod(targets.getValue("renderer")).getMethodInstance(loader).apply {
                isAccessible = true
                require(Modifier.isStatic(modifiers) && returnType == Void.TYPE && parameterCount == 9 &&
                    parameterTypes[0].isEnum && parameterTypes[6].name == "androidx.compose.runtime.Composer")
            }
        },
    )
}
