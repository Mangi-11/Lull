package io.github.mangi.lull.hook.translation

import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object TranslationStatusTarget {
    private const val CACHE_NAME = "translation-status"
    internal const val REVISION = 2
    private const val COMPOSER_CLASS = "androidx.compose.runtime.Composer"

    internal class Resolved(
        val renderer: Method,
        val stateIndex: Int,
        val composerIndex: Int,
    ) {
        init {
            require(
                Modifier.isStatic(renderer.modifiers) &&
                    renderer.returnType == Void.TYPE &&
                    stateIndex in 0 until composerIndex &&
                    renderer.parameterTypes[stateIndex].isEnum,
            ) { "Invalid translation action renderer: $renderer" }
            val trailing = renderer.parameterTypes.drop(composerIndex + 1)
            require(trailing.isNotEmpty() && trailing.all { it == Int::class.javaPrimitiveType }) {
                "Invalid translation action renderer trailing mask ints: $renderer"
            }
        }
    }

    fun resolve(context: HookContext): Resolved = resolveCachedTargets(
        context = context,
        name = CACHE_NAME,
        revision = REVISION,
        discover = ::discover,
        load = ::load,
    )

    internal fun discover(dexKit: DexKitBridge): Map<String, String> {
        val state = dexKit.findMethod {
            matcher {
                name("<clinit>")
                usingEqStrings("Idle", "Translating", "Translated")
            }
        }.mapNotNull { it.declaredClass }
            .distinct()
            .filter { it.superClass?.name == "java.lang.Enum" }
            .requireSingle("Translation display state enum")

        val renderer = dexKit.findMethod {
            matcher {
                modifiers(Modifier.STATIC)
                returnType("void")
            }
        }.filter { method ->
            val types = method.paramTypeNames
            val composerIndex = types.indexOf(COMPOSER_CLASS)
            if (composerIndex <= 0) return@filter false
            val trailing = types.drop(composerIndex + 1)
            trailing.isNotEmpty() &&
                trailing.all { it == "int" } &&
                types.take(composerIndex).count { it == state.name } == 1
        }.requireSingle("Translation action renderer")

        return mapOf(
            "state" to state.descriptor,
            "renderer" to renderer.descriptor,
        )
    }

    private fun load(targets: Map<String, String>, loader: ClassLoader): Resolved {
        val stateClass = DexClass(targets.getValue("state")).getInstance(loader)
        val renderer = DexMethod(targets.getValue("renderer")).getMethodInstance(loader).apply {
            isAccessible = true
        }
        val stateIndex = renderer.parameterTypes.indexOfFirst { it == stateClass }
        val composerIndex = renderer.parameterTypes.indexOfFirst { it.name == COMPOSER_CLASS }
        return Resolved(
            renderer = renderer,
            stateIndex = stateIndex,
            composerIndex = composerIndex,
        )
    }
}
