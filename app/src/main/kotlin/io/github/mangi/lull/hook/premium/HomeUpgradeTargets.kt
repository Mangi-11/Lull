package io.github.mangi.lull.hook.premium

import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.DexAccessFlags
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.UsingType
import org.luckypray.dexkit.query.matchers.FieldMatcher
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class HomeUpgradeTargets(
    val host: Method?,
    val stateConstructor: Constructor<*>?,
    val upgradeClass: Class<*>,
) {
    val modelIndex: Int = if (host != null) {
        host.parameterTypes.indices.filter { index ->
            host.parameterTypes[index] != Any::class.java &&
                host.parameterTypes[index].isAssignableFrom(upgradeClass)
        }.requireSingle("Home upgrade Composable model parameter")
    } else {
        -1
    }

    val composerIndex: Int = host?.parameterTypes
        ?.indexOfFirst { it.name == COMPOSER_CLASS }
        ?: -1

    val stateModelIndex: Int = if (stateConstructor != null) {
        stateConstructor.parameterTypes.indices.filter { index ->
            stateConstructor.parameterTypes[index] != Any::class.java &&
                stateConstructor.parameterTypes[index].isAssignableFrom(upgradeClass)
        }.requireSingle("HomeTabbedState upgrade model parameter")
    } else {
        -1
    }

    init {
        require(host != null || stateConstructor != null) {
            "HomeUpgradeTargets requires either Composable host or HomeTabbedState constructor"
        }
        if (host != null) {
            require(
                Modifier.isStatic(host.modifiers) &&
                    host.returnType == Void.TYPE &&
                    modelIndex in 0 until composerIndex,
            ) { "Invalid home upgrade Composable host: $host" }
            val trailing = host.parameterTypes.drop(composerIndex + 1)
            require(trailing.isNotEmpty() && trailing.all { it == Int::class.javaPrimitiveType }) {
                "Invalid home upgrade Composable trailing mask ints: $host"
            }
        }
        if (stateConstructor != null) {
            require(stateModelIndex in 0 until stateConstructor.parameterCount) {
                "Invalid HomeTabbedState constructor: $stateConstructor"
            }
        }
    }

    companion object {
        private const val CACHE_NAME = "home-upgrade"
        internal const val REVISION = 3
        private const val COMPOSER_CLASS = "androidx.compose.runtime.Composer"

        fun resolve(context: HookContext): HomeUpgradeTargets = resolveCachedTargets(
            context = context,
            name = CACHE_NAME,
            revision = REVISION,
            discover = ::discover,
            load = ::load,
        )

        internal fun discover(dexKit: DexKitBridge): Map<String, String> {
            val upgradeCandidates = dexKit.findMethod {
                matcher {
                    name("toString")
                    paramCount(0)
                    usingStrings("Upgrade(label=")
                }
            }.mapNotNull { it.declaredClass }.distinct()

            val upgrade = if (upgradeCandidates.size == 1) {
                upgradeCandidates.single()
            } else {
                upgradeCandidates.filter { candidate ->
                    candidate.methods.any { "premium_upsell_upgrade" in it.usingStrings }
                }.requireSingle("Home upgrade model")
            }

            val interfaces = upgrade.interfaces.map { it.name }.toSet()
            val acceptedModelTypes = interfaces + upgrade.name

            fun isUpgradeComposable(method: MethodData, allowedTypes: Set<String>): Boolean {
                if (!Modifier.isStatic(method.modifiers) || method.returnTypeName != "void") return false
                val types = method.paramTypeNames
                val cIdx = types.indexOf(COMPOSER_CLASS)
                if (cIdx <= 0) return false
                val trailing = types.drop(cIdx + 1)
                if (trailing.isEmpty() || !trailing.all { it == "int" }) return false
                return types.take(cIdx).count { it in allowedTypes } == 1
            }

            val targets = linkedMapOf<String, String>("model" to upgrade.descriptor)

            // Tier 1: @Composable 可空外层入口（支持 observeRevision 即时重组，不固定参数总数与 $default int 数）。
            val renderers = dexKit.findMethod {
                matcher {
                    modifiers(Modifier.STATIC)
                    returnType("void")
                    addUsingField(FieldMatcher().declaredClass(upgrade.name), UsingType.Read)
                }
            }.filter { method ->
                isUpgradeComposable(method, acceptedModelTypes)
            }

            if (renderers.size == 1) {
                val renderer = renderers.single()
                val hostCandidates = renderer.callers.filter { caller ->
                    caller.descriptor != renderer.descriptor &&
                        isUpgradeComposable(caller, interfaces.ifEmpty { acceptedModelTypes })
                }.distinctBy { it.descriptor }
                if (hostCandidates.size == 1) {
                    targets["host"] = hostCandidates.single().descriptor
                }
            }

            // Tier 2: HomeTabbedState.<init> 状态构造兜底（当 Composable 渲染器被 R8 内联或拆分时自动接管）。
            val stateClasses = dexKit.findMethod {
                matcher {
                    name("toString")
                    paramCount(0)
                    usingStrings("HomeTabbedState(", "homeNavButton=")
                }
            }.mapNotNull { it.declaredClass }.distinct()

            if (stateClasses.size == 1 && interfaces.isNotEmpty()) {
                val stateCtors = stateClasses.single().methods.filter { ctor ->
                    ctor.isConstructor &&
                        !DexAccessFlags.isSynthetic(ctor.accessFlags) &&
                        ctor.paramTypeNames.count { it in interfaces } == 1
                }
                if (stateCtors.size == 1) {
                    targets["stateConstructor"] = stateCtors.single().descriptor
                }
            }

            check("host" in targets || "stateConstructor" in targets) {
                "Home upgrade targets: neither Composable host nor HomeTabbedState constructor resolved"
            }
            return targets
        }

        private fun load(targets: Map<String, String>, loader: ClassLoader): HomeUpgradeTargets {
            val upgradeClass = DexClass(targets.getValue("model")).getInstance(loader)
            val host = targets["host"]?.let { descriptor ->
                DexMethod(descriptor).getMethodInstance(loader).apply { isAccessible = true }
            }
            val stateConstructor = targets["stateConstructor"]?.let { descriptor ->
                DexMethod(descriptor).getConstructorInstance(loader).apply { isAccessible = true }
            }
            return HomeUpgradeTargets(
                host = host,
                stateConstructor = stateConstructor,
                upgradeClass = upgradeClass,
            )
        }
    }
}
