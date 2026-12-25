package io.github.mangi.lull.hook.ui

import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.DexAccessFlags
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class BottomTabsTargets private constructor() {

    internal class BadgesModel(
        val badgesStateClass: Class<*>,
        private val tabTypeClass: Class<*>,
        private val badgesCtor: Constructor<*>,
        private val badgesFields: List<Field>,
        private val tabDataIndex: Int,
    ) {
        init {
            require(badgesFields.size == badgesCtor.parameterCount && tabDataIndex in badgesFields.indices)
            require(tabTypeClass.isEnum)
        }

        fun filterBadgesState(state: Any, hiddenTabs: Set<String>, protectedTabs: Set<String>): Any? {
            if (!badgesStateClass.isInstance(state)) return null
            val tabData = badgesFields[tabDataIndex].get(state) as? Map<*, *> ?: return null
            if (tabData.isEmpty()) return null
            var changed = false
            val filtered = LinkedHashMap<Any?, Any?>(tabData.size)
            for ((key, value) in tabData) {
                if (key != null && tabTypeClass.isInstance(key)) {
                    val tabName = (key as Enum<*>).name
                    if (tabName !in protectedTabs && tabName in hiddenTabs) {
                        changed = true
                        continue
                    }
                }
                filtered[key] = value
            }
            if (!changed || filtered.isEmpty()) return null
            val args = Array<Any?>(badgesFields.size) { index ->
                if (index == tabDataIndex) filtered else badgesFields[index].get(state)
            }
            return badgesCtor.newInstance(*args)
        }

        fun filterTabList(rawList: List<*>, hiddenTabs: Set<String>, protectedTabs: Set<String>): List<*>? {
            if (rawList.isEmpty() || !rawList.all { it != null && tabTypeClass.isInstance(it) }) return null
            var changed = false
            val filtered = ArrayList<Any?>(rawList.size)
            for (item in rawList) {
                val tabName = (item as Enum<*>).name
                if (tabName !in protectedTabs && tabName in hiddenTabs) {
                    changed = true
                    continue
                }
                filtered.add(item)
            }
            if (!changed || filtered.isEmpty()) return null
            return filtered
        }
    }

    internal class BarTarget(
        val method: Method,
        private val badgesModel: BadgesModel,
    ) {
        val composerIndex: Int = method.parameterTypes.indexOfFirst { it.name == COMPOSER_TYPE }
        val badgesIndex: Int = method.parameterTypes.take(composerIndex.coerceAtLeast(0))
            .indexOfFirst { it == badgesModel.badgesStateClass }
        val tabListIndex: Int = if (badgesIndex >= 0) {
            -1
        } else {
            method.parameterTypes.take(composerIndex.coerceAtLeast(0))
                .indexOfFirst { List::class.java.isAssignableFrom(it) }
        }

        init {
            require(
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == Void.TYPE &&
                    composerIndex > 0 &&
                    (badgesIndex in 0 until composerIndex || tabListIndex in 0 until composerIndex) &&
                    composerIndex + 1 < method.parameterCount &&
                    method.parameterTypes.drop(composerIndex + 1).all { it == Int::class.javaPrimitiveType },
            )
        }

        fun transformArgs(
            args: Array<Any?>,
            hiddenTabs: Set<String>,
            protectedTabs: Set<String>,
        ): Int {
            if (badgesIndex >= 0) {
                val current = args.getOrNull(badgesIndex) ?: return -1
                val replacement = badgesModel.filterBadgesState(current, hiddenTabs, protectedTabs) ?: return -1
                args[badgesIndex] = replacement
                return badgesIndex
            }
            if (tabListIndex >= 0) {
                val current = args.getOrNull(tabListIndex) as? List<*> ?: return -1
                val replacement = badgesModel.filterTabList(current, hiddenTabs, protectedTabs) ?: return -1
                args[tabListIndex] = replacement
                return tabListIndex
            }
            return -1
        }
    }

    companion object {
        private const val GLASS_CACHE_NAME = "bottom-tabs-glass"
        private const val CLASSIC_CACHE_NAME = "bottom-tabs-classic"
        internal const val REVISION = 2

        private const val COMPOSER_TYPE = "androidx.compose.runtime.Composer"
        private const val MODIFIER_TYPE = "androidx.compose.ui.Modifier"
        private const val FUNCTION3_TYPE = "kotlin.jvm.functions.Function3"
        private const val LIST_TYPE = "java.util.List"
        private const val MAP_TYPE = "java.util.Map"
        private const val LINKED_HASH_MAP_TYPE = "java.util.LinkedHashMap"
        private const val DEFAULT_CTOR_MARKER_TYPE = "kotlin.jvm.internal.DefaultConstructorMarker"
        private const val SYNTHETIC_MODIFIER = 0x00001000

        fun resolveGlass(context: HookContext): BarTarget = resolveCachedTargets(
            context = context,
            name = GLASS_CACHE_NAME,
            revision = REVISION,
            discover = ::discoverGlass,
            load = { targets, loader -> loadBarTarget(targets, "glass", loader) },
        )

        fun resolveClassic(context: HookContext): BarTarget = resolveCachedTargets(
            context = context,
            name = CLASSIC_CACHE_NAME,
            revision = REVISION,
            discover = ::discoverClassic,
            load = { targets, loader -> loadBarTarget(targets, "classic", loader) },
        )

        internal fun discover(dexKit: DexKitBridge): Map<String, String> =
            discoverGlass(dexKit) + discoverClassic(dexKit)

        private data class DiscoveredBadgesModel(
            val badgesState: ClassData,
            val tabType: ClassData,
            val drawerState: ClassData,
            val badgesCtor: MethodData,
            val badgesFields: List<FieldData>,
            val tabDataField: FieldData,
        ) {
            fun toTargetEntries(): Map<String, String> = mapOf(
                "badgesState" to badgesState.descriptor,
                "tabType" to tabType.descriptor,
                "badgesCtor" to badgesCtor.descriptor,
                "badgesFields" to badgesFields.joinToString("\n") { it.descriptor },
                "tabDataField" to tabDataField.descriptor,
            )
        }

        private fun discoverBadgesModel(dexKit: DexKitBridge): DiscoveredBadgesModel {
            val badgesState = dexKit.findMethod {
                matcher {
                    name("toString")
                    paramCount(0)
                    usingStrings("LandingBadgesState(accountBadgeCounts=")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("LandingBadgesState")

            val drawerState = dexKit.findMethod {
                matcher {
                    name("toString")
                    paramCount(0)
                    usingStrings("DrawerState(accounts=")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("DrawerState")

            val tabType = dexKit.findMethod {
                matcher {
                    usingEqStrings("com.x.navigation.MainLandingArgs.TabType")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("MainLandingArgs.TabType")

            val badgesCtor = badgesState.methods.filter { method ->
                method.isConstructor &&
                    !isSyntheticMember(method) &&
                    method.paramCount >= 2 &&
                    method.paramTypeNames.any { it == LINKED_HASH_MAP_TYPE || it == MAP_TYPE }
            }.requireSingle("LandingBadgesState primary constructor")

            val badgesFields = alignConstructorFields(badgesCtor, "LandingBadgesState")
            val tabDataField = badgesFields.singleOrNull { it.typeName == LINKED_HASH_MAP_TYPE }
                ?: badgesFields.last { it.typeName == MAP_TYPE }

            return DiscoveredBadgesModel(
                badgesState = badgesState,
                tabType = tabType,
                drawerState = drawerState,
                badgesCtor = badgesCtor,
                badgesFields = badgesFields,
                tabDataField = tabDataField,
            )
        }

        internal fun discoverGlass(dexKit: DexKitBridge): Map<String, String> {
            val model = discoverBadgesModel(dexKit)

            val hostCandidates = model.tabDataField.readers
                .distinctBy { it.descriptor }
                .filter { method ->
                    val types = method.paramTypeNames
                    val composerIdx = types.indexOf(COMPOSER_TYPE)
                    if (composerIdx <= 0 || method.returnTypeName != "void" || !Modifier.isStatic(method.modifiers)) {
                        return@filter false
                    }
                    val beforeComposer = types.take(composerIdx)
                    model.badgesState.name in beforeComposer &&
                        model.tabType.name in beforeComposer &&
                        model.drawerState.name in beforeComposer &&
                        FUNCTION3_TYPE in beforeComposer &&
                        composerIdx + 1 < types.size &&
                        types.drop(composerIdx + 1).all { it == "int" }
                }

            val glassTarget = if (hostCandidates.isNotEmpty()) {
                hostCandidates.requireSingle("Glass bottom bar host")
            } else {
                dexKit.findMethod {
                    matcher {
                        modifiers(Modifier.STATIC)
                        returnType("void")
                        params { countMin(6) }
                    }
                }.filter { method ->
                    val types = method.paramTypeNames
                    if (COMPOSER_TYPE !in types || FUNCTION3_TYPE !in types) return@filter false
                    val composerIdx = types.indexOf(COMPOSER_TYPE)
                    val beforeComposer = types.take(composerIdx.coerceAtLeast(0))
                    Modifier.isStatic(method.modifiers) &&
                        composerIdx > 0 &&
                        model.badgesState.name !in beforeComposer &&
                        MAP_TYPE in beforeComposer &&
                        MODIFIER_TYPE in beforeComposer &&
                        beforeComposer.count { it == LIST_TYPE } == 1 &&
                        beforeComposer.count { it == model.tabType.name } == 1 &&
                        composerIdx + 1 < types.size &&
                        types.drop(composerIdx + 1).all { it == "int" }
                }.requireSingle("Glass bottom bar renderer")
            }

            return model.toTargetEntries() + ("glass" to glassTarget.descriptor)
        }

        internal fun discoverClassic(dexKit: DexKitBridge): Map<String, String> {
            val model = discoverBadgesModel(dexKit)

            val classicBottomBar = model.tabDataField.readers
                .distinctBy { it.descriptor }
                .filter { method ->
                    val types = method.paramTypeNames
                    val composerIdx = types.indexOf(COMPOSER_TYPE)
                    if (composerIdx <= 0 || method.returnTypeName != "void" || !Modifier.isStatic(method.modifiers)) {
                        return@filter false
                    }
                    val beforeComposer = types.take(composerIdx)
                    model.badgesState.name in beforeComposer &&
                        MAP_TYPE in beforeComposer &&
                        model.tabType.name in beforeComposer &&
                        model.drawerState.name !in beforeComposer &&
                        composerIdx + 1 < types.size &&
                        types.drop(composerIdx + 1).all { it == "int" }
                }
                .requireSingle("Classic bottom bar renderer")

            return model.toTargetEntries() + ("classic" to classicBottomBar.descriptor)
        }

        private fun loadBarTarget(
            targets: Map<String, String>,
            methodKey: String,
            loader: ClassLoader,
        ): BarTarget {
            val badgesStateClass = DexClass(targets.getValue("badgesState")).getInstance(loader)
            val tabTypeClass = DexClass(targets.getValue("tabType")).getInstance(loader)
            val badgesCtor = DexMethod(targets.getValue("badgesCtor")).getConstructorInstance(loader)
                .apply { isAccessible = true }
            val badgesFields = targets.getValue("badgesFields")
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { DexField(it).getFieldInstance(loader).apply { isAccessible = true } }
                .toList()
            val tabDataField = DexField(targets.getValue("tabDataField")).getFieldInstance(loader)
            val tabDataIndex = badgesFields.indexOfFirst { it == tabDataField }
            require(tabDataIndex >= 0) { "Missing tabDataField in LandingBadgesState constructor fields" }

            val badgesModel = BadgesModel(
                badgesStateClass = badgesStateClass,
                tabTypeClass = tabTypeClass,
                badgesCtor = badgesCtor,
                badgesFields = badgesFields,
                tabDataIndex = tabDataIndex,
            )
            val method = DexMethod(targets.getValue(methodKey)).getMethodInstance(loader)
                .apply { isAccessible = true }
            return BarTarget(method = method, badgesModel = badgesModel)
        }

        private fun isSyntheticMember(method: MethodData): Boolean =
            DexAccessFlags.isSynthetic(method.accessFlags) ||
                (method.modifiers and SYNTHETIC_MODIFIER) != 0 ||
                DEFAULT_CTOR_MARKER_TYPE in method.paramTypeNames

        private fun alignConstructorFields(ctor: MethodData, label: String): List<FieldData> {
            val written = ctor.usingFields
                .filter {
                    it.usingType == FieldUsingType.Write &&
                        !Modifier.isStatic(it.field.modifiers) &&
                        it.field.declaredClassName == ctor.declaredClassName
                }
                .map { it.field }
                .distinctBy { it.descriptor }
            val paramTypes = ctor.paramTypeNames
            check(written.size == paramTypes.size) {
                "$label constructor ${ctor.descriptor} wrote ${written.size} fields, expected ${paramTypes.size}"
            }
            if (written.map { it.typeName } == paramTypes) {
                return written
            }
            val byType = written.groupByTo(HashMap()) { it.typeName }
            return paramTypes.map { paramType ->
                val bucket = byType[paramType]
                check(!bucket.isNullOrEmpty()) {
                    "$label constructor ${ctor.descriptor} missing field of type $paramType"
                }
                check(bucket.size == 1) {
                    "$label constructor ${ctor.descriptor} has ambiguous permuted fields of type $paramType"
                }
                bucket.single()
            }
        }
    }
}
