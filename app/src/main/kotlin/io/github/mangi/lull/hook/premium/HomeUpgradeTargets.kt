package io.github.mangi.lull.hook.premium

import org.luckypray.dexkit.wrap.DexMethod
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class HomeUpgradeTargets(val host: Method, val upgradeClass: Class<*>) {
    val modelIndex = host.parameterTypes.indices.filter { index ->
        host.parameterTypes[index] != Any::class.java && host.parameterTypes[index].isAssignableFrom(upgradeClass)
    }.requireSingle("Home upgrade model parameter")
    val composerIndex = host.parameterTypes.indexOfFirst { it.name == "androidx.compose.runtime.Composer" }

    init {
        require(Modifier.isStatic(host.modifiers) && host.returnType == Void.TYPE && composerIndex > modelIndex)
        require(host.parameterTypes.drop(composerIndex + 1).isNotEmpty() &&
            host.parameterTypes.drop(composerIndex + 1).all { it == Int::class.javaPrimitiveType })
    }

    companion object {
        fun resolve(context: HookContext): HomeUpgradeTargets = resolveCachedTargets(
            context, "home-upgrade", 2,
            discover = { dexKit ->
                val upgrade = dexKit.findMethod {
                    matcher {
                        name("toString")
                        paramCount(0)
                        usingStrings("Upgrade(label=")
                    }
                }.mapNotNull { it.declaredClass }.distinct().filter { candidate ->
                    candidate.methods.any { method ->
                        "premium_upsell_upgrade" in method.usingStrings
                    }
                }.requireSingle("Home upgrade model")
                val interfaces = upgrade.interfaces.map { it.name }.toSet()
                val renderer = dexKit.findMethod {
                    matcher { returnType("void"); paramCount(5) }
                }.filter { method ->
                    val types = method.paramTypeNames
                    Modifier.isStatic(method.modifiers) && types[0] in interfaces &&
                        types.drop(1) == listOf("kotlin.jvm.functions.Function0", "androidx.compose.ui.Modifier",
                            "androidx.compose.runtime.Composer", "int") &&
                        method.usingFields.any { it.field.declaredClassName == upgrade.name }
                }.requireSingle("Home upgrade renderer")
                val host = renderer.callers.filter { method ->
                    Modifier.isStatic(method.modifiers) && method.returnTypeName == "void" &&
                        method.paramTypeNames.count { it in interfaces } == 1 &&
                        method.paramTypeNames.contains("androidx.compose.runtime.Composer")
                }.distinct().requireSingle("Home upgrade nullable host")
                mapOf("host" to host.descriptor, "model" to upgrade.name)
            },
            load = { targets, loader ->
                HomeUpgradeTargets(
                    DexMethod(targets.getValue("host")).getMethodInstance(loader).apply { isAccessible = true },
                    loader.loadClass(targets.getValue("model")),
                )
            },
        )
    }
}
