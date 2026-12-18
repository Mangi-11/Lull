package io.github.mangi.lull.hook.ui

import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class DrawerItemsTargets(
    val itemIdMapper: Method,
    val drawerRenderer: Method,
) {
    val listIndex = 1
    val composerIndex = drawerRenderer.parameterTypes.indexOfFirst {
        it.name == "androidx.compose.runtime.Composer"
    }

    init {
        require(Modifier.isStatic(itemIdMapper.modifiers) && itemIdMapper.parameterCount == 1 &&
            itemIdMapper.returnType == String::class.java)
        require(Modifier.isStatic(drawerRenderer.modifiers) && drawerRenderer.returnType == Void.TYPE &&
            drawerRenderer.parameterCount > composerIndex && composerIndex > listIndex &&
            drawerRenderer.parameterTypes[listIndex] == List::class.java &&
            drawerRenderer.parameterTypes.drop(composerIndex + 1).all { it == Int::class.javaPrimitiveType })
    }

    fun itemId(item: Any?): String? {
        if (item == null || !itemIdMapper.parameterTypes[0].isInstance(item)) return null
        return runCatching { itemIdMapper.invoke(null, item) as? String }.getOrNull()
    }

    companion object {
        fun resolve(context: HookContext): DrawerItemsTargets = resolveCachedTargets(
            context,
            name = "drawer-items",
            revision = 1,
            discover = { dexKit ->
                val itemIdMapper = dexKit.findMethod {
                    matcher {
                        returnType("java.lang.String")
                        paramCount(1)
                        usingEqStrings("creator_studio", "help_center", "grok_bot", "communities", "spaces")
                    }
                }.filter { Modifier.isStatic(it.modifiers) }.requireSingle("Drawer item ID mapper")

                val drawerUiClass = dexKit.findMethod {
                    matcher { usingEqStrings("DrawerOfferPillAlpha") }
                }.mapNotNull { it.declaredClass }.distinct().requireSingle("Drawer UI class")

                val drawerRenderer = drawerUiClass.methods.filter { method ->
                    val types = method.paramTypeNames
                    Modifier.isStatic(method.modifiers) &&
                        method.returnTypeName == "void" &&
                        types.size >= 20 &&
                        types.getOrNull(1) == "java.util.List" &&
                        "androidx.compose.runtime.Composer" in types
                }.requireSingle("Drawer content renderer")

                mapOf(
                    "mapper" to itemIdMapper.descriptor,
                    "renderer" to drawerRenderer.descriptor,
                )
            },
            load = { targets, loader ->
                DrawerItemsTargets(
                    itemIdMapper = DexMethod(targets.getValue("mapper")).getMethodInstance(loader)
                        .apply { isAccessible = true },
                    drawerRenderer = DexMethod(targets.getValue("renderer")).getMethodInstance(loader)
                        .apply { isAccessible = true },
                )
            },
        )
    }
}
