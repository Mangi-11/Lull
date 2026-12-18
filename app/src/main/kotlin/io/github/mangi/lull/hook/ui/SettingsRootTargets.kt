package io.github.mangi.lull.hook.ui

import android.content.Context
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap

internal class SettingsRootTargets(
    val rootRenderer: Method,
    val listRenderer: Method,
    private val listStateClass: Class<*>,
    private val listSectionClass: Class<*>,
    private val listItemClass: Class<*>,
    private val literalClass: Class<*>,
    private val iconClass: Class<*>,
    private val navConfigClass: Class<*>,
    private val navArgsClass: Class<*>,
    private val navPremiumClass: Class<*>,
    private val serialDescriptorNameGetter: Method,
    private val unit: Any,
) {
    val composerIndex = listRenderer.parameterTypes.indexOfFirst {
        it.name == "androidx.compose.runtime.Composer"
    }

    private val stateCtor: Constructor<*> = listStateClass.declaredConstructors.filter {
        it.parameterCount == 3 && it.parameterTypes[2] == List::class.java
    }.requireSingle("SettingsListState constructor").apply { isAccessible = true }

    private val stateOnBackField: Field = stateFieldByType(stateCtor.parameterTypes[0])
    private val stateTitleField: Field = stateFieldByType(stateCtor.parameterTypes[1])
    private val stateSectionsField: Field = stateFieldByType(List::class.java)

    private val sectionCtor: Constructor<*> = listSectionClass.declaredConstructors.filter {
        it.parameterCount == 3 && it.parameterTypes[2] == List::class.java
    }.requireSingle("SettingsListSection constructor").apply { isAccessible = true }

    private val sectionIdFields: List<Field> = listSectionClass.declaredFields.filter {
        !Modifier.isStatic(it.modifiers) && it.type == sectionCtor.parameterTypes[0]
    }.onEach { it.isAccessible = true }
    private val sectionItemsField: Field = listSectionClass.declaredFields.filter {
        !Modifier.isStatic(it.modifiers) && it.type == List::class.java
    }.requireSingle("SettingsListSection.items").apply { isAccessible = true }

    private val itemCtor: Constructor<*> = listItemClass.declaredConstructors.filter {
        it.parameterCount == 8 &&
            it.parameterTypes[2] == iconClass &&
            it.parameterTypes[4] == Boolean::class.javaPrimitiveType &&
            it.parameterTypes[5].name == "kotlin.jvm.functions.Function0"
    }.requireSingle("SettingsListItem constructor").apply { isAccessible = true }

    private val itemIconField: Field = listItemClass.declaredFields.filter {
        !Modifier.isStatic(it.modifiers) && it.type == iconClass
    }.requireSingle("SettingsListItem.icon").apply { isAccessible = true }

    private val itemNavTargetField: Field = listItemClass.declaredFields.filter {
        !Modifier.isStatic(it.modifiers) && it.type == itemCtor.parameterTypes[6]
    }.requireSingle("SettingsListItem.navigationTarget").apply { isAccessible = true }

    private val literalCtor: Constructor<*> = literalClass.declaredConstructors.filter {
        it.parameterCount == 1 && it.parameterTypes[0] == String::class.java
    }.requireSingle("Literal text constructor").apply { isAccessible = true }

    private val iconCtor: Constructor<*> = iconClass.declaredConstructors.filter {
        it.parameterCount == 2 &&
            it.parameterTypes[0] == Int::class.javaPrimitiveType &&
            it.parameterTypes[1] == Boolean::class.javaPrimitiveType
    }.requireSingle("Icon constructor").apply { isAccessible = true }

    private val navConfigField: Field = navConfigClass.declaredFields.filter {
        !Modifier.isStatic(it.modifiers)
    }.requireSingle("NavigateToConfig.config").apply { isAccessible = true }

    private val navArgsField: Field = navArgsClass.declaredFields.filter {
        !Modifier.isStatic(it.modifiers)
    }.requireSingle("NavigateToNavigationArgs.args").apply { isAccessible = true }

    private val function0Class: Class<*> = itemCtor.parameterTypes[5]
    private val configSerialNameCache = ConcurrentHashMap<Class<*>, String>()

    init {
        require(Modifier.isStatic(listRenderer.modifiers) && listRenderer.returnType == Void.TYPE &&
            listRenderer.parameterCount >= 6 &&
            listRenderer.parameterTypes[0] == listStateClass &&
            composerIndex > 0)
        require(sectionIdFields.size == 2)
    }

    private fun stateFieldByType(type: Class<*>): Field = listStateClass.declaredFields.filter {
        !Modifier.isStatic(it.modifiers) && it.type == type
    }.requireSingle("SettingsListState field ${type.simpleName}").apply { isAccessible = true }

    fun readSections(state: Any): List<Any?>? = stateSectionsField.get(state) as? List<*>

    fun readSectionItems(section: Any): List<Any?>? = sectionItemsField.get(section) as? List<*>

    fun copySection(section: Any, newItems: List<Any?>): Any = sectionCtor.newInstance(
        sectionIdFields[0].get(section),
        sectionIdFields[1].get(section),
        newItems,
    )

    fun copyState(state: Any, newSections: List<Any?>): Any = stateCtor.newInstance(
        stateOnBackField.get(state),
        stateTitleField.get(state),
        newSections,
    )

    fun firstIcon(items: List<Any?>): Any? = items.firstNotNullOfOrNull { item ->
        if (item != null && listItemClass.isInstance(item)) itemIconField.get(item) else null
    }

    fun resolveIcon(context: Context?, fallback: Any?): Any? {
        if (context != null) {
            val resources = context.resources
            val pkg = context.packageName
            val candidates = arrayOf("ic_vector_sparkle_stroke", "ic_vector_settings_stroke", "ic_vector_filter_lines")
            for (name in candidates) {
                val resId = resources.getIdentifier(name, "drawable", pkg)
                if (resId != 0) {
                    return runCatching { iconCtor.newInstance(resId, false) }.getOrNull()
                }
            }
        }
        return fallback
    }

    fun createEntryItem(
        classLoader: ClassLoader,
        title: String,
        value: String,
        icon: Any?,
        onClick: () -> Unit,
    ): Any {
        val clickProxy = Proxy.newProxyInstance(classLoader, arrayOf(function0Class)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    onClick()
                    unit
                }
                "equals" -> proxy === args?.singleOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Lull.OpenSettingsAction"
                else -> null
            }
        }
        return itemCtor.newInstance(
            literalCtor.newInstance(title),
            null,
            icon,
            literalCtor.newInstance(value),
            false,
            clickProxy,
            null,
            null,
        )
    }

    fun resolveItemId(item: Any?): String? {
        if (item == null || !listItemClass.isInstance(item)) return null
        val target = itemNavTargetField.get(item) ?: return null
        if (navPremiumClass.isInstance(target)) return "subscription"
        if (navArgsClass.isInstance(target)) {
            val text = navArgsField.get(target)?.toString() ?: return null
            return when {
                text.startsWith("PaymentRootArgs(") -> "money"
                text == "ExploreSettingsArgs" -> "explore"
                else -> null
            }
        }
        if (navConfigClass.isInstance(target)) {
            val config = navConfigField.get(target) ?: return null
            val serialName = resolveConfigSerialName(config) ?: return null
            return CONFIG_SERIAL_TO_ID[serialName]
        }
        return null
    }

    private fun resolveConfigSerialName(config: Any): String? {
        val clazz = config.javaClass
        configSerialNameCache[clazz]?.let { return it.ifEmpty { null } }
        val resolved = runCatching {
            val serializerMethod = clazz.getMethod("serializer")
            val serializer = serializerMethod.invoke(config) ?: return@runCatching null
            val descriptor = serializer.javaClass.getMethod("getDescriptor").invoke(serializer)
                ?: return@runCatching null
            serialDescriptorNameGetter.invoke(descriptor) as? String
        }.getOrNull()
        configSerialNameCache[clazz] = resolved.orEmpty()
        return resolved
    }

    companion object {
        private val CONFIG_SERIAL_TO_ID = mapOf(
            "com.x.settings.SettingsConfig.Account.Root" to "account",
            "com.x.settings.SettingsConfig.Security.Root" to "security",
            "com.x.settings.SettingsConfig.Privacy.Root" to "privacy",
            "com.x.settings.SettingsConfig.Notifications.Root" to "notifications",
            "com.x.settings.SettingsConfig.Timeline" to "timeline",
            "com.x.settings.SettingsConfig.Privacy.ChatSettings" to "chat",
            "com.x.settings.SettingsConfig.Spaces" to "spaces",
            "com.x.settings.SettingsConfig.Accessibility.AccessibilitySettings" to "accessibility",
            "com.x.settings.SettingsConfig.Accessibility.Appearance" to "appearance",
            "com.x.settings.SettingsConfig.Accessibility.Languages" to "languages",
            "com.x.settings.SettingsConfig.Accessibility.StorageAndData" to "storage_and_data",
            "com.x.settings.SettingsConfig.AdditionalResources.Root" to "additional_resources",
        )

        fun resolve(context: HookContext): SettingsRootTargets = resolveCachedTargets(
            context,
            name = "settings-root",
            revision = 1,
            discover = { dexKit ->
                fun ownerByToString(anchor: String) = dexKit.findMethod {
                    matcher { name("toString"); usingStrings(anchor) }
                }.mapNotNull { it.declaredClass }.distinct().requireSingle(anchor)

                val listState = ownerByToString("SettingsListState(onBackClicked=")
                val listSection = ownerByToString("SettingsListSection(title=")
                val listItem = ownerByToString("SettingsListItem(title=")
                val textBaseName = listItem.methods.filter {
                    it.isConstructor && it.paramCount == 8
                }.requireSingle("SettingsListItem 8-arg constructor").paramTypeNames[0]
                val literal = dexKit.findMethod {
                    matcher { name("toString"); usingStrings("Literal(text=") }
                }.mapNotNull { it.declaredClass }.distinct().filter { candidate ->
                    candidate.superClass?.name == textBaseName ||
                        candidate.interfaces.any { it.name == textBaseName }
                }.requireSingle("Literal text for SettingsListItem")
                val icon = ownerByToString("Icon(drawableRes=")
                val navConfig = ownerByToString("NavigateToConfig(config=")
                val navArgs = ownerByToString("NavigateToNavigationArgs(args=")
                val navPremium = ownerByToString("NavigateToPremium(referringPage=settings)")

                val listRenderer = dexKit.findMethod {
                    matcher {
                        returnType("void")
                        paramTypes(
                            listState.name,
                            "kotlin.jvm.functions.Function1",
                            "androidx.compose.ui.Modifier",
                            "kotlin.jvm.functions.Function1",
                            "androidx.compose.runtime.Composer",
                            "int",
                        )
                    }
                }.filter { Modifier.isStatic(it.modifiers) }.requireSingle("SettingsList renderer")

                val rootClass = dexKit.findMethod {
                    matcher {
                        returnType("java.util.List")
                        paramCount(0)
                        usingEqStrings("subscriptions_enabled")
                    }
                }.mapNotNull { it.declaredClass }.distinct().filter { candidate ->
                    candidate.methods.any { method ->
                        method.invokes.any { it.descriptor == listRenderer.descriptor }
                    }
                }.requireSingle("Settings root class")

                val rootRenderer = rootClass.methods.filter { method ->
                    method.invokes.any { it.descriptor == listRenderer.descriptor } &&
                        "androidx.compose.runtime.Composer" in method.paramTypeNames
                }.requireSingle("Settings root renderer")

                mapOf(
                    "rootRenderer" to rootRenderer.descriptor,
                    "listRenderer" to listRenderer.descriptor,
                    "listState" to listState.name,
                    "listSection" to listSection.name,
                    "listItem" to listItem.name,
                    "literal" to literal.name,
                    "icon" to icon.name,
                    "navConfig" to navConfig.name,
                    "navArgs" to navArgs.name,
                    "navPremium" to navPremium.name,
                )
            },
            load = { targets, loader ->
                val serialDescriptorClass = loader.loadClass("kotlinx.serialization.descriptors.SerialDescriptor")
                val serialNameGetter = serialDescriptorClass.declaredMethods.filter {
                    it.parameterCount == 0 && it.returnType == String::class.java
                }.requireSingle("SerialDescriptor.serialName").apply { isAccessible = true }

                val unitClass = loader.loadClass("kotlin.Unit")
                val unit = unitClass.declaredFields.filter {
                    Modifier.isStatic(it.modifiers) && it.type == unitClass
                }.requireSingle("Host Unit instance").apply { isAccessible = true }.get(null)

                SettingsRootTargets(
                    rootRenderer = DexMethod(targets.getValue("rootRenderer")).getMethodInstance(loader)
                        .apply { isAccessible = true },
                    listRenderer = DexMethod(targets.getValue("listRenderer")).getMethodInstance(loader)
                        .apply { isAccessible = true },
                    listStateClass = loader.loadClass(targets.getValue("listState")),
                    listSectionClass = loader.loadClass(targets.getValue("listSection")),
                    listItemClass = loader.loadClass(targets.getValue("listItem")),
                    literalClass = loader.loadClass(targets.getValue("literal")),
                    iconClass = loader.loadClass(targets.getValue("icon")),
                    navConfigClass = loader.loadClass(targets.getValue("navConfig")),
                    navArgsClass = loader.loadClass(targets.getValue("navArgs")),
                    navPremiumClass = loader.loadClass(targets.getValue("navPremium")),
                    serialDescriptorNameGetter = serialNameGetter,
                    unit = checkNotNull(unit),
                )
            },
        )
    }
}
