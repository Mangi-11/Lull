package io.github.mangi.lull.hook.ui

import io.github.mangi.lull.config.LullSettingsSchema
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.DexAccessFlags
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class DrawerItemsTargets private constructor() {

    /**
     * Tracks config revisions on filtered drawer lists by object identity without wrapping in a
     * custom `List` subclass, because R8 strengthens some host Composable parameters (such as
     * `MainLanding` `e0.h`) from `java.util.List` to concrete `java.util.ArrayList`.
     */
    internal object DrawerListRevisions {
        private class IdentityWeakKey : WeakReference<List<*>> {
            private val hash: Int

            constructor(referent: List<*>) : super(referent) {
                hash = System.identityHashCode(referent)
            }

            constructor(referent: List<*>, queue: ReferenceQueue<List<*>>) : super(referent, queue) {
                hash = System.identityHashCode(referent)
            }

            override fun hashCode(): Int = hash

            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (other !is IdentityWeakKey || other.hash != hash) return false
                val mine = get()
                return mine != null && mine === other.get()
            }
        }

        private val queue = ReferenceQueue<List<*>>()
        private val revisions = HashMap<IdentityWeakKey, Int>()

        @Synchronized
        fun <T : List<*>> tag(list: T, revision: Int): T {
            expunge()
            revisions[IdentityWeakKey(list, queue)] = revision
            return list
        }

        @Synchronized
        fun revisionOf(list: List<*>): Int? {
            expunge()
            return revisions[IdentityWeakKey(list)]
        }

        private fun expunge() {
            while (true) {
                val expired = queue.poll() ?: break
                revisions.remove(expired)
            }
        }
    }

    internal class ItemClassifier(private val itemIdMapper: Method) {
        private val itemBaseClass: Class<*> = itemIdMapper.parameterTypes[0]

        init {
            require(
                Modifier.isStatic(itemIdMapper.modifiers) &&
                    itemIdMapper.parameterCount == 1 &&
                    itemIdMapper.returnType == String::class.java,
            )
        }

        fun itemId(item: Any?): String? {
            if (item == null || !itemBaseClass.isInstance(item)) return null
            return runCatching { itemIdMapper.invoke(null, item) as? String }.getOrNull()
        }

        /** Runtime witness check: ensures the list actually holds non-empty host `DrawerMenuItem` entries. */
        fun isDrawerItemsList(list: List<*>): Boolean {
            if (list.isEmpty()) return false
            var recognized = false
            for (element in list) {
                if (element == null || !itemBaseClass.isInstance(element)) return false
                if (!recognized && itemId(element) != null) {
                    recognized = true
                }
            }
            return recognized
        }

        fun filterItems(rawList: List<*>, hidden: Set<String>, revision: Int): ArrayList<Any?> {
            if (hidden.isEmpty()) {
                return DrawerListRevisions.tag(ArrayList<Any?>(rawList), revision)
            }
            val filtered = ArrayList<Any?>(rawList.size)
            for (item in rawList) {
                val id = itemId(item)
                if (id == null || id in LullSettingsSchema.PROTECTED_DRAWER_ITEMS || id !in hidden) {
                    filtered.add(item)
                }
            }
            return DrawerListRevisions.tag(filtered, revision)
        }
    }

    internal class MapperTarget(
        val mapperMethod: Method,
        private val singletonField: Field?,
        private val drawerStateClass: Class<*>,
        val classifier: ItemClassifier,
    ) {
        init {
            require(mapperMethod.parameterCount == 1)
            require(Modifier.isStatic(mapperMethod.modifiers) || singletonField != null)
        }

        fun isDrawerState(candidate: Any?): Boolean =
            candidate != null && drawerStateClass.isInstance(candidate)

        fun recompute(drawerState: Any?): List<*>? {
            if (drawerState == null || !drawerStateClass.isInstance(drawerState)) return null
            val receiver = if (Modifier.isStatic(mapperMethod.modifiers)) {
                null
            } else {
                runCatching { singletonField?.get(null) }.getOrNull() ?: return null
            }
            return runCatching { mapperMethod.invoke(receiver, drawerState) as? List<*> }.getOrNull()
        }
    }

    internal class ComposableTarget(
        val method: Method,
        val drawerStateIndex: Int,
        val listIndices: IntArray,
        val composerIndex: Int,
    )

    internal class ComposableTargets(
        val composables: List<ComposableTarget>,
        val classifier: ItemClassifier,
    ) {
        init {
            require(composables.isNotEmpty())
        }
    }

    companion object {
        private const val MAPPER_CACHE_NAME = "drawer-items-mapper"
        private const val UI_CACHE_NAME = "drawer-items-ui"
        internal const val REVISION = 3

        private const val COMPOSER_TYPE = "androidx.compose.runtime.Composer"
        private const val LIST_TYPE = "java.util.List"
        private const val ARRAY_LIST_TYPE = "java.util.ArrayList"
        private const val STRING_TYPE = "java.lang.String"
        private const val FUNCTION1_TYPE = "kotlin.jvm.functions.Function1"
        private const val SYNTHETIC_OR_BRIDGE = 0x00001040

        private val KNOWN_DRAWER_IDS = setOf(
            "accounts",
            "analytics",
            "articles",
            "boost",
            "calls",
            "communities",
            "community_notes",
            "creator_studio",
            "grok",
            "grok_bot",
            "help_center",
            "history",
            "lists",
            "monetization",
            "money",
            "offline_hub",
            "premium",
            "profile",
            "settings",
            "spaces",
            "sports",
        )

        fun resolveMapper(context: HookContext): MapperTarget = resolveCachedTargets(
            context = context,
            name = MAPPER_CACHE_NAME,
            revision = REVISION,
            discover = ::discoverMapper,
            load = ::loadMapper,
        )

        fun resolveComposables(context: HookContext): ComposableTargets = resolveCachedTargets(
            context = context,
            name = UI_CACHE_NAME,
            revision = REVISION,
            discover = ::discoverComposables,
            load = ::loadComposables,
        )

        internal fun discover(dexKit: DexKitBridge): Map<String, String> =
            discoverMapper(dexKit) + discoverComposables(dexKit)

        internal fun discoverMapper(dexKit: DexKitBridge): Map<String, String> {
            val itemIdMapper = findItemIdMapper(dexKit)
            val drawerState = findDrawerStateClass(dexKit)
            val mapperMethod = findDrawerItemsMapper(dexKit, drawerState)
            val singletonField = if (Modifier.isStatic(mapperMethod.modifiers)) {
                null
            } else {
                val owner = checkNotNull(mapperMethod.declaredClass) {
                    "Missing owner class for ${mapperMethod.descriptor}"
                }
                owner.fields.filter {
                    Modifier.isStatic(it.modifiers) && it.typeName == owner.name
                }.requireSingle("Drawer items mapper singleton instance")
            }

            return buildMap {
                put("itemIdMapper", itemIdMapper.descriptor)
                put("drawerState", drawerState.descriptor)
                put("drawerItemsMapper", mapperMethod.descriptor)
                if (singletonField != null) {
                    put("drawerItemsMapperInstance", singletonField.descriptor)
                }
            }
        }

        internal fun discoverComposables(dexKit: DexKitBridge): Map<String, String> {
            val itemIdMapper = findItemIdMapper(dexKit)
            val drawerState = findDrawerStateClass(dexKit)

            val composables = dexKit.findMethod {
                matcher {
                    modifiers(Modifier.STATIC)
                    returnType("void")
                    params { countMin(4) }
                }
            }.filter { method ->
                val types = method.paramTypeNames
                if (COMPOSER_TYPE !in types || drawerState.name !in types) return@filter false
                val composerIdx = types.indexOf(COMPOSER_TYPE)
                val drawerIdx = types.indexOf(drawerState.name)
                val hasListBeforeComposer = types.take(composerIdx.coerceAtLeast(0)).any {
                    it == LIST_TYPE || it == ARRAY_LIST_TYPE
                }
                Modifier.isStatic(method.modifiers) &&
                    composerIdx > 0 &&
                    drawerIdx in 0 until composerIdx &&
                    hasListBeforeComposer &&
                    composerIdx + 1 < types.size &&
                    types.drop(composerIdx + 1).all { it == "int" }
            }.sortedBy { it.descriptor }

            check(composables.isNotEmpty()) {
                "Drawer composable hosts: expected at least one candidate, found 0"
            }

            return mapOf(
                "itemIdMapper" to itemIdMapper.descriptor,
                "drawerState" to drawerState.descriptor,
                "drawerComposables" to composables.joinToString("\n") { it.descriptor },
            )
        }

        private fun findItemIdMapper(dexKit: DexKitBridge): MethodData = dexKit.findMethod {
            matcher {
                modifiers(Modifier.STATIC)
                returnType(STRING_TYPE)
                paramCount(1)
                addAnyOf { usingEqStrings("creator_studio") }
                addAnyOf { usingEqStrings("help_center") }
                addAnyOf { usingEqStrings("monetization") }
                addAnyOf { usingEqStrings("community_notes") }
            }
        }.filter { method ->
            Modifier.isStatic(method.modifiers) &&
                method.usingStrings.count { it in KNOWN_DRAWER_IDS } >= 8
        }.requireSingle("Drawer item ID mapper")

        private fun findDrawerStateClass(dexKit: DexKitBridge): ClassData = dexKit.findMethod {
            matcher {
                name("toString")
                paramCount(0)
                usingStrings("DrawerState(accounts=")
            }
        }.mapNotNull { it.declaredClass }.distinct().requireSingle("DrawerState")

        private fun findDrawerItemsMapper(dexKit: DexKitBridge, drawerState: ClassData): MethodData {
            val functionRefClasses = dexKit.findClass {
                matcher {
                    usingStrings("drawerItems(")
                }
            }.filter { candidate ->
                candidate.interfaces.any { it.name == FUNCTION1_TYPE } ||
                    candidate.methods.any { it.name == "invoke" && it.paramCount == 1 }
            }

            if (functionRefClasses.isNotEmpty()) {
                val owner = functionRefClasses.requireSingle("DrawerItems FunctionReference class")
                return owner.methods.filter { method ->
                    method.isMethod &&
                        !Modifier.isStatic(method.modifiers) &&
                        !DexAccessFlags.isBridge(method.accessFlags) &&
                        (method.modifiers and SYNTHETIC_OR_BRIDGE) == 0 &&
                        method.paramCount == 1
                }.ifEmpty {
                    owner.methods.filter { method ->
                        method.isMethod && !Modifier.isStatic(method.modifiers) && method.paramCount == 1
                    }
                }.requireSingle("DrawerItems FunctionReference.invoke")
            }

            val directStatic = dexKit.findMethod {
                matcher {
                    modifiers(Modifier.STATIC)
                    returnType(LIST_TYPE)
                    paramTypes(drawerState.name)
                }
            }.filter { method ->
                Modifier.isStatic(method.modifiers) &&
                    method.usingFields.count { it.field.declaredClassName == drawerState.name } >= 5
            }
            if (directStatic.isNotEmpty()) {
                return directStatic.requireSingle("DrawerItems static mapper")
            }

            return dexKit.findMethod {
                matcher {
                    name("invoke")
                    paramCount(1)
                }
            }.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.usingFields.count { it.field.declaredClassName == drawerState.name } >= 8
            }.requireSingle("DrawerItems structural Function1 mapper")
        }

        private fun loadMapper(targets: Map<String, String>, loader: ClassLoader): MapperTarget {
            val classifier = ItemClassifier(
                DexMethod(targets.getValue("itemIdMapper")).getMethodInstance(loader)
                    .apply { isAccessible = true },
            )
            val mapperMethod = DexMethod(targets.getValue("drawerItemsMapper")).getMethodInstance(loader)
                .apply { isAccessible = true }
            val singletonField = targets["drawerItemsMapperInstance"]?.let {
                DexField(it).getFieldInstance(loader).apply { isAccessible = true }
            }
            val drawerStateClass = DexClass(targets.getValue("drawerState")).getInstance(loader)
            return MapperTarget(
                mapperMethod = mapperMethod,
                singletonField = singletonField,
                drawerStateClass = drawerStateClass,
                classifier = classifier,
            )
        }

        private fun loadComposables(targets: Map<String, String>, loader: ClassLoader): ComposableTargets {
            val classifier = ItemClassifier(
                DexMethod(targets.getValue("itemIdMapper")).getMethodInstance(loader)
                    .apply { isAccessible = true },
            )
            val drawerStateClass = DexClass(targets.getValue("drawerState")).getInstance(loader)
            val methods = targets.getValue("drawerComposables")
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { descriptor ->
                    val method = DexMethod(descriptor).getMethodInstance(loader).apply { isAccessible = true }
                    val paramTypes = method.parameterTypes
                    val composerIndex = paramTypes.indexOfFirst { it.name == COMPOSER_TYPE }
                    val drawerStateIndex = paramTypes.indexOfFirst { it == drawerStateClass }
                    val listIndices = (0 until composerIndex).filter {
                        List::class.java.isAssignableFrom(paramTypes[it])
                    }.toIntArray()
                    require(
                        Modifier.isStatic(method.modifiers) &&
                            method.returnType == Void.TYPE &&
                            composerIndex > 0 &&
                            drawerStateIndex in 0 until composerIndex &&
                            listIndices.isNotEmpty() &&
                            composerIndex + 1 < paramTypes.size &&
                            paramTypes.drop(composerIndex + 1).all { it == Int::class.javaPrimitiveType },
                    )
                    ComposableTarget(
                        method = method,
                        drawerStateIndex = drawerStateIndex,
                        listIndices = listIndices,
                        composerIndex = composerIndex,
                    )
                }
                .toList()
            return ComposableTargets(
                composables = methods,
                classifier = classifier,
            )
        }
    }
}
