package io.github.mangi.lull.hook.ui

import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class BottomTabsTargets(
    val classicBottomBar: Method,
    val glassBottomBarHost: Method,
    private val badgesStateClass: Class<*>,
) {
    val classicBadgesIndex = 1
    val classicComposerIndex = classicBottomBar.parameterTypes.indexOfFirst {
        it.name == "androidx.compose.runtime.Composer"
    }
    val glassBadgesIndex = 0
    val glassComposerIndex = glassBottomBarHost.parameterTypes.indexOfFirst {
        it.name == "androidx.compose.runtime.Composer"
    }

    private val badgesCtor: Constructor<*> = badgesStateClass.declaredConstructors.filter {
        it.parameterCount == 4 &&
            it.parameterTypes[0] == Map::class.java &&
            it.parameterTypes[1] == Int::class.javaPrimitiveType &&
            it.parameterTypes[2] == Boolean::class.javaPrimitiveType &&
            it.parameterTypes[3] == LinkedHashMap::class.java
    }.requireSingle("LandingBadgesState constructor").apply { isAccessible = true }

    private val accountBadgeCountsField: Field = badgesFieldByType(Map::class.java)
    private val avatarBadgeCountField: Field = badgesFieldByType(Int::class.javaPrimitiveType!!)
    private val hasCommunityUnreadField: Field = badgesFieldByType(Boolean::class.javaPrimitiveType!!)
    private val tabDataField: Field = badgesFieldByType(LinkedHashMap::class.java)

    init {
        require(Modifier.isStatic(classicBottomBar.modifiers) && classicBottomBar.returnType == Void.TYPE &&
            classicBottomBar.parameterTypes[classicBadgesIndex] == badgesStateClass &&
            classicComposerIndex > classicBadgesIndex)
        require(Modifier.isStatic(glassBottomBarHost.modifiers) && glassBottomBarHost.returnType == Void.TYPE &&
            glassBottomBarHost.parameterTypes[glassBadgesIndex] == badgesStateClass &&
            glassComposerIndex > glassBadgesIndex)
    }

    private fun badgesFieldByType(type: Class<*>): Field = badgesStateClass.declaredFields.filter {
        !Modifier.isStatic(it.modifiers) && it.type == type
    }.requireSingle("LandingBadgesState field ${type.simpleName}").apply { isAccessible = true }

    fun filterBadgesState(state: Any, hiddenTabs: Set<String>, protectedTabs: Set<String>): Any? {
        if (!badgesStateClass.isInstance(state)) return null
        val tabData = tabDataField.get(state) as? LinkedHashMap<*, *> ?: return null
        var changed = false
        val filtered = LinkedHashMap<Any?, Any?>(tabData.size)
        for ((key, value) in tabData) {
            val tabName = (key as? Enum<*>)?.name
            if (tabName != null && tabName !in protectedTabs && tabName in hiddenTabs) {
                changed = true
                continue
            }
            filtered[key] = value
        }
        if (!changed || filtered.isEmpty()) return null
        return badgesCtor.newInstance(
            accountBadgeCountsField.get(state),
            avatarBadgeCountField.get(state),
            hasCommunityUnreadField.get(state),
            filtered,
        )
    }

    companion object {
        fun resolve(context: HookContext): BottomTabsTargets = resolveCachedTargets(
            context,
            name = "bottom-tabs",
            revision = 1,
            discover = { dexKit ->
                val badgesState = dexKit.findMethod {
                    matcher { name("toString"); usingStrings("LandingBadgesState(accountBadgeCounts=") }
                }.mapNotNull { it.declaredClass }.distinct().requireSingle("LandingBadgesState")

                val drawerState = dexKit.findMethod {
                    matcher { name("toString"); usingStrings("DrawerState(accounts=") }
                }.mapNotNull { it.declaredClass }.distinct().requireSingle("DrawerState")

                val tabType = dexKit.findMethod {
                    matcher { usingEqStrings("com.x.navigation.MainLandingArgs.TabType") }
                }.mapNotNull { it.declaredClass }.distinct().requireSingle("MainLandingArgs.TabType")

                val classicBottomBar = dexKit.findMethod {
                    matcher {
                        returnType("void")
                        paramCount(8)
                    }
                }.filter { method ->
                    val types = method.paramTypeNames
                    Modifier.isStatic(method.modifiers) &&
                        types[1] == badgesState.name &&
                        types[2] == "java.util.Map" &&
                        types[3] == tabType.name &&
                        types[6] == "androidx.compose.runtime.Composer" &&
                        types[7] == "int"
                }.requireSingle("Classic bottom bar renderer")

                val mainScreenClass = checkNotNull(classicBottomBar.declaredClass)
                val glassBottomBarHost = mainScreenClass.methods.filter { method ->
                    val types = method.paramTypeNames
                    Modifier.isStatic(method.modifiers) &&
                        method.returnTypeName == "void" &&
                        types.firstOrNull() == badgesState.name &&
                        tabType.name in types &&
                        drawerState.name in types &&
                        "androidx.compose.runtime.Composer" in types
                }.requireSingle("Glass bottom bar host")

                mapOf(
                    "classic" to classicBottomBar.descriptor,
                    "glass" to glassBottomBarHost.descriptor,
                    "badgesState" to badgesState.name,
                )
            },
            load = { targets, loader ->
                BottomTabsTargets(
                    classicBottomBar = DexMethod(targets.getValue("classic")).getMethodInstance(loader)
                        .apply { isAccessible = true },
                    glassBottomBarHost = DexMethod(targets.getValue("glass")).getMethodInstance(loader)
                        .apply { isAccessible = true },
                    badgesStateClass = loader.loadClass(targets.getValue("badgesState")),
                )
            },
        )
    }
}
