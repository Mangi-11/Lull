package io.github.mangi.lull.hook.ui

import android.annotation.SuppressLint
import android.content.Context
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.DexAccessFlags
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.StringMatchType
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
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap

internal class SettingsRootTargets(
    val rootRenderer: Method,
    val listRenderer: Method,
    private val listStateClass: Class<*>,
    private val stateCtor: Constructor<*>,
    private val stateFields: List<Field>,
    private val stateSectionsIndex: Int,
    private val sectionCtor: Constructor<*>,
    private val sectionFields: List<Field>,
    private val sectionItemsIndex: Int,
    private val listItemClass: Class<*>,
    private val itemCtor: Constructor<*>,
    private val itemTitleField: Field,
    private val itemIconField: Field,
    private val itemNavTargetField: Field,
    private val literalCtor: Constructor<*>,
    private val resourceClass: Class<*>?,
    private val resourceIdField: Field?,
    private val iconCtor: Constructor<*>,
    private val navConfigClass: Class<*>,
    private val navConfigField: Field,
    private val navArgsClass: Class<*>,
    private val navArgsField: Field,
    private val navPremiumClass: Class<*>,
    private val kSerializerClass: Class<*>,
    private val kSerializerDescriptorGetter: Method,
    private val serialDescriptorNameGetter: Method,
    private val unit: Any,
) {
    val stateIndex: Int = listRenderer.parameterTypes.indexOfFirst { it == listStateClass }
    val composerIndex: Int = listRenderer.parameterTypes.indexOfFirst { it.name == COMPOSER_TYPE }

    private val function0Class: Class<*> = itemCtor.parameterTypes[5]
    private val serialNameCache = ConcurrentHashMap<Class<*>, String>()

    @Volatile
    private var cachedResourceMapPkg: String? = null

    @Volatile
    private var cachedResourceIdToSettingId: Map<Int, String> = emptyMap()

    init {
        require(
            Modifier.isStatic(listRenderer.modifiers) &&
                listRenderer.returnType == Void.TYPE &&
                stateIndex in 0 until composerIndex &&
                composerIndex + 1 < listRenderer.parameterCount &&
                listRenderer.parameterTypes.drop(composerIndex + 1).all { it == Int::class.javaPrimitiveType },
        )
        require(stateFields.size == stateCtor.parameterCount && stateSectionsIndex in stateFields.indices)
        require(sectionFields.size == sectionCtor.parameterCount && sectionItemsIndex in sectionFields.indices)
        require(itemCtor.parameterCount >= 8 && function0Class.name == FUNCTION0_TYPE)
    }

    fun readSections(state: Any): List<Any?>? {
        if (!listStateClass.isInstance(state)) return null
        return stateFields[stateSectionsIndex].get(state) as? List<*>
    }

    fun readSectionItems(section: Any): List<Any?>? {
        if (section.javaClass != sectionCtor.declaringClass) return null
        return sectionFields[sectionItemsIndex].get(section) as? List<*>
    }

    fun copySection(section: Any, newItems: List<Any?>): Any {
        val args = Array<Any?>(sectionFields.size) { index ->
            if (index == sectionItemsIndex) newItems else sectionFields[index].get(section)
        }
        return sectionCtor.newInstance(*args)
    }

    fun copyState(state: Any, newSections: List<Any?>): Any {
        val args = Array<Any?>(stateFields.size) { index ->
            if (index == stateSectionsIndex) newSections else stateFields[index].get(state)
        }
        return stateCtor.newInstance(*args)
    }

    fun firstIcon(items: List<Any?>): Any? = items.firstNotNullOfOrNull { item ->
        if (item != null && listItemClass.isInstance(item)) itemIconField.get(item) else null
    }

    // Host package resources must be looked up dynamically by stable name at runtime.
    @SuppressLint("DiscouragedApi")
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
        val paramTypes = itemCtor.parameterTypes
        val ctorArgs = Array<Any?>(paramTypes.size) { index ->
            when (index) {
                0 -> literalCtor.newInstance(title)
                1 -> null
                2 -> icon
                3 -> literalCtor.newInstance(value)
                4 -> false
                5 -> clickProxy
                else -> defaultParameterValue(paramTypes[index])
            }
        }
        return itemCtor.newInstance(*ctorArgs)
    }

    fun resolveItemId(item: Any?, context: Context? = null): String? {
        if (item == null || !listItemClass.isInstance(item)) return null
        resolveItemIdFromNavigation(item)?.let { return it }
        return resolveItemIdFromTitleResource(item, context)
    }

    private fun resolveItemIdFromNavigation(item: Any): String? {
        val target = itemNavTargetField.get(item) ?: return null
        if (navPremiumClass.isInstance(target)) return "subscription"
        if (navArgsClass.isInstance(target)) {
            val navArgs = navArgsField.get(target) ?: return null
            resolveSerialName(navArgs)?.let { serialName ->
                SERIAL_NAME_TO_ID[serialName]?.let { return it }
            }
            val text = navArgs.toString()
            return when {
                text.startsWith("PaymentRootArgs") -> "money"
                text.startsWith("ExploreSettingsArgs") -> "explore"
                else -> null
            }
        }
        if (navConfigClass.isInstance(target)) {
            val config = navConfigField.get(target) ?: return null
            val serialName = resolveSerialName(config) ?: return null
            return SERIAL_NAME_TO_ID[serialName]
        }
        return null
    }

    private fun resolveItemIdFromTitleResource(item: Any, context: Context?): String? {
        val resClass = resourceClass ?: return null
        val resIdField = resourceIdField ?: return null
        val appContext = context ?: return null
        val title = itemTitleField.get(item) ?: return null
        if (!resClass.isInstance(title)) return null
        val resId = runCatching { resIdField.getInt(title) }.getOrNull() ?: return null
        if (resId == 0) return null
        return resourceIdMap(appContext)[resId]
    }

    // Host package string IDs shift across X builds and are resolved by stable resource name.
    @SuppressLint("DiscouragedApi")
    private fun resourceIdMap(context: Context): Map<Int, String> {
        val pkg = context.packageName
        if (cachedResourceMapPkg == pkg && cachedResourceIdToSettingId.isNotEmpty()) {
            return cachedResourceIdToSettingId
        }
        val resources = context.resources
        val resolved = buildMap {
            for ((resName, settingId) in TITLE_RESOURCE_TO_ID) {
                val id = resources.getIdentifier(resName, "string", pkg)
                if (id != 0) {
                    put(id, settingId)
                }
            }
        }
        if (resolved.isNotEmpty()) {
            cachedResourceIdToSettingId = resolved
            cachedResourceMapPkg = pkg
        }
        return resolved
    }

    private fun resolveSerialName(model: Any): String? {
        val clazz = model.javaClass
        serialNameCache[clazz]?.let { return it.ifEmpty { null } }
        val resolved = runCatching {
            val serializer = obtainKSerializer(model, clazz) ?: return@runCatching null
            val descriptor = kSerializerDescriptorGetter.invoke(serializer) ?: return@runCatching null
            serialDescriptorNameGetter.invoke(descriptor) as? String
        }.getOrNull()
        serialNameCache[clazz] = resolved.orEmpty()
        return resolved
    }

    private fun obtainKSerializer(instance: Any, clazz: Class<*>): Any? {
        clazz.methods.firstOrNull { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.parameterCount == 0 &&
                kSerializerClass.isAssignableFrom(method.returnType)
        }?.let { method ->
            method.isAccessible = true
            return method.invoke(instance)
        }

        for (field in clazz.declaredFields) {
            if (!Modifier.isStatic(field.modifiers) || field.type.isPrimitive || field.type == clazz) continue
            field.isAccessible = true
            val companion = field.get(null) ?: continue
            val companionSerializer = companion.javaClass.methods.firstOrNull { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.parameterCount == 0 &&
                    kSerializerClass.isAssignableFrom(method.returnType)
            } ?: continue
            companionSerializer.isAccessible = true
            return companionSerializer.invoke(companion)
        }
        return null
    }

    private fun defaultParameterValue(type: Class<*>): Any? = when (type) {
        Boolean::class.javaPrimitiveType -> false
        Byte::class.javaPrimitiveType -> 0.toByte()
        Short::class.javaPrimitiveType -> 0.toShort()
        Char::class.javaPrimitiveType -> '\u0000'
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        Float::class.javaPrimitiveType -> 0f
        Double::class.javaPrimitiveType -> 0.0
        else -> null
    }

    companion object {
        private const val CACHE_NAME = "settings-root"
        internal const val REVISION = 2

        private const val COMPOSER_TYPE = "androidx.compose.runtime.Composer"
        private const val FUNCTION0_TYPE = "kotlin.jvm.functions.Function0"
        private const val LIST_TYPE = "java.util.List"
        private const val STRING_TYPE = "java.lang.String"
        private const val KSERIALIZER_TYPE = "kotlinx.serialization.KSerializer"
        private const val SERIAL_DESCRIPTOR_TYPE = "kotlinx.serialization.descriptors.SerialDescriptor"
        private const val UNIT_TYPE = "kotlin.Unit"
        private const val DEFAULT_CTOR_MARKER_TYPE = "kotlin.jvm.internal.DefaultConstructorMarker"

        private val SERIAL_NAME_TO_ID = mapOf(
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
            "com.x.navigation.PaymentRootArgs" to "money",
            "com.x.navigation.ExploreSettingsArgs" to "explore",
        )

        private val TITLE_RESOURCE_TO_ID = mapOf(
            "settings_root_account_title" to "account",
            "settings_root_security_title" to "security",
            "settings_privacy_and_safety_title" to "privacy",
            "settings_notifications_title" to "notifications",
            "settings_root_subscription_title" to "subscription",
            "settings_root_timeline_title" to "timeline",
            "settings_root_chat_title" to "chat",
            "settings_root_money_title" to "money",
            "settings_root_explore_title" to "explore",
            "settings_spaces_title" to "spaces",
            "settings_accessibility_pref_title" to "accessibility",
            "settings_appearance_title" to "appearance",
            "settings_languages_item_title" to "languages",
            "settings_storage_and_data_title" to "storage_and_data",
            "settings_additional_resources_item_title" to "additional_resources",
        )

        fun resolve(context: HookContext): SettingsRootTargets = resolveCachedTargets(
            context = context,
            name = CACHE_NAME,
            revision = REVISION,
            discover = ::discover,
            load = ::load,
        )

        internal fun discover(dexKit: DexKitBridge): Map<String, String> {
            fun ownerByToString(anchor: String): ClassData = dexKit.findMethod {
                matcher {
                    name("toString")
                    paramCount(0)
                    usingStrings(anchor)
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle(anchor)

            val listState = ownerByToString("SettingsListState(onBackClicked=")
            val listSection = ownerByToString("SettingsListSection(title=")
            val listItem = ownerByToString("SettingsListItem(title=")
            val icon = ownerByToString("Icon(drawableRes=")
            val navConfig = ownerByToString("NavigateToConfig(config=")
            val navArgs = ownerByToString("NavigateToNavigationArgs(args=")
            val navPremium = ownerByToString("NavigateToPremium(")

            val stateCtor = listState.methods.filter { method ->
                method.isConstructor &&
                    !isSyntheticMember(method) &&
                    method.paramTypeNames.count { it == LIST_TYPE } == 1
            }.requireSingle("SettingsListState primary constructor")
            val stateFields = alignConstructorFields(stateCtor, "SettingsListState")

            val sectionCtor = listSection.methods.filter { method ->
                method.isConstructor &&
                    !isSyntheticMember(method) &&
                    method.paramTypeNames.count { it == LIST_TYPE } == 1
            }.requireSingle("SettingsListSection primary constructor")
            val sectionFields = alignConstructorFields(sectionCtor, "SettingsListSection")

            val itemCtor = listItem.methods.filter { method ->
                val params = method.paramTypeNames
                method.isConstructor &&
                    !isSyntheticMember(method) &&
                    params.size >= 8 &&
                    params[0] == params[1] &&
                    params[0] == params[3] &&
                    params[2] == icon.name &&
                    params[4] == "boolean" &&
                    params[5] == FUNCTION0_TYPE
            }.requireSingle("SettingsListItem primary constructor")

            val textBaseName = itemCtor.paramTypeNames[0]
            val navTargetBaseName = itemCtor.paramTypeNames[6]

            val itemIconField = listItem.fields.filter {
                !Modifier.isStatic(it.modifiers) && it.typeName == icon.name
            }.requireSingle("SettingsListItem.icon")

            val itemNavTargetField = listItem.fields.filter {
                !Modifier.isStatic(it.modifiers) && it.typeName == navTargetBaseName
            }.requireSingle("SettingsListItem.navigationTarget")

            val itemTitleField = listItem.methods.filter {
                it.name == "toString" && it.paramCount == 0
            }.flatMap { it.usingFields }
                .firstOrNull {
                    it.usingType == FieldUsingType.Read &&
                        it.field.declaredClassName == listItem.name &&
                        it.field.typeName == textBaseName
                }?.field
                ?: alignConstructorFields(itemCtor, "SettingsListItem")[0]

            val literal = dexKit.findMethod {
                matcher {
                    name("toString")
                    paramCount(0)
                    addUsingString("Literal(text=", StringMatchType.StartsWith)
                }
            }.mapNotNull { it.declaredClass }.distinct().filter { candidate ->
                candidate.isDirectSubtypeOf(textBaseName)
            }.requireSingle("Literal text for SettingsListItem")

            val literalCtor = literal.methods.filter { method ->
                method.isConstructor &&
                    !isSyntheticMember(method) &&
                    method.paramTypeNames == listOf(STRING_TYPE)
            }.requireSingle("Literal text constructor")

            val resource = dexKit.findMethod {
                matcher {
                    name("toString")
                    paramCount(0)
                    addUsingString("Resource(id=", StringMatchType.StartsWith)
                }
            }.mapNotNull { it.declaredClass }.distinct().filter { candidate ->
                candidate.isDirectSubtypeOf(textBaseName) &&
                    candidate.fields.count { !Modifier.isStatic(it.modifiers) && it.typeName == "int" } == 1
            }.singleOrNull()

            val resourceIdField = resource?.fields?.filter {
                !Modifier.isStatic(it.modifiers) && it.typeName == "int"
            }?.singleOrNull()

            val iconCtor = icon.methods.filter { method ->
                method.isConstructor &&
                    !isSyntheticMember(method) &&
                    method.paramTypeNames == listOf("int", "boolean")
            }.requireSingle("Icon constructor")

            val navConfigField = navConfig.fields.filter {
                !Modifier.isStatic(it.modifiers)
            }.requireSingle("NavigateToConfig.config")

            val navArgsField = navArgs.fields.filter {
                !Modifier.isStatic(it.modifiers)
            }.requireSingle("NavigateToNavigationArgs.args")

            val stateSectionsField = stateFields[stateCtor.paramTypeNames.indexOf(LIST_TYPE)]
            fun isListRenderer(method: MethodData): Boolean {
                val types = method.paramTypeNames
                val composerIdx = types.indexOf(COMPOSER_TYPE)
                val stateIdx = types.indexOf(listState.name)
                return Modifier.isStatic(method.modifiers) &&
                    method.returnTypeName == "void" &&
                    stateIdx in 0 until composerIdx &&
                    types.count { it == listState.name } == 1 &&
                    composerIdx + 1 < types.size &&
                    types.drop(composerIdx + 1).all { it == "int" }
            }
            val listRenderer = stateSectionsField.readers
                .filter(::isListRenderer)
                .distinctBy { it.descriptor }
                .ifEmpty {
                    dexKit.findMethod {
                        matcher {
                            modifiers(Modifier.STATIC)
                            returnType("void")
                            params { countMin(3) }
                        }
                    }.filter(::isListRenderer)
                }
                .requireSingle("SettingsList renderer")

            val rootClasses = dexKit.findMethod {
                matcher {
                    returnType(LIST_TYPE)
                    paramCount(0)
                    usingEqStrings("subscriptions_enabled")
                }
            }.mapNotNull { it.declaredClass }.distinct()

            val rootClass = rootClasses.filter { candidate ->
                candidate.methods.any { method ->
                    method.invokes.any { it.descriptor == listRenderer.descriptor }
                } || listRenderer.callers.any { caller ->
                    candidate.name in caller.paramTypeNames
                }
            }.requireSingle("Settings root class")

            val rootRenderer = rootClass.methods.filter { method ->
                method.invokes.any { it.descriptor == listRenderer.descriptor } &&
                    COMPOSER_TYPE in method.paramTypeNames
            }.ifEmpty {
                listRenderer.callers.filter { caller ->
                    rootClass.name in caller.paramTypeNames &&
                        COMPOSER_TYPE in caller.paramTypeNames
                }.distinct()
            }.requireSingle("Settings root renderer")

            val kSerializerClass = checkNotNull(dexKit.getClassData(KSERIALIZER_TYPE)) {
                "Missing $KSERIALIZER_TYPE"
            }
            val kSerializerDescriptorGetter = kSerializerClass.methods.filter {
                !Modifier.isStatic(it.modifiers) &&
                    it.paramCount == 0 &&
                    it.returnTypeName == SERIAL_DESCRIPTOR_TYPE
            }.requireSingle("KSerializer.descriptor")

            val serialDescriptorClass = checkNotNull(dexKit.getClassData(SERIAL_DESCRIPTOR_TYPE)) {
                "Missing $SERIAL_DESCRIPTOR_TYPE"
            }
            val serialDescriptorNameGetter = serialDescriptorClass.methods.filter {
                !Modifier.isStatic(it.modifiers) &&
                    it.paramCount == 0 &&
                    it.returnTypeName == STRING_TYPE
            }.requireSingle("SerialDescriptor.serialName")

            val unitClass = checkNotNull(dexKit.getClassData(UNIT_TYPE)) {
                "Missing $UNIT_TYPE"
            }
            val unitField = unitClass.fields.filter {
                Modifier.isStatic(it.modifiers) && it.typeName == UNIT_TYPE
            }.requireSingle("kotlin.Unit singleton")

            return buildMap {
                put("rootRenderer", rootRenderer.descriptor)
                put("listRenderer", listRenderer.descriptor)
                put("listState", listState.descriptor)
                put("stateCtor", stateCtor.descriptor)
                put("stateFields", stateFields.joinToString("\n") { it.descriptor })
                put("listSection", listSection.descriptor)
                put("sectionCtor", sectionCtor.descriptor)
                put("sectionFields", sectionFields.joinToString("\n") { it.descriptor })
                put("listItem", listItem.descriptor)
                put("itemCtor", itemCtor.descriptor)
                put("itemTitleField", itemTitleField.descriptor)
                put("itemIconField", itemIconField.descriptor)
                put("itemNavTargetField", itemNavTargetField.descriptor)
                put("literalCtor", literalCtor.descriptor)
                if (resource != null && resourceIdField != null) {
                    put("resourceClass", resource.descriptor)
                    put("resourceIdField", resourceIdField.descriptor)
                }
                put("iconCtor", iconCtor.descriptor)
                put("navConfig", navConfig.descriptor)
                put("navConfigField", navConfigField.descriptor)
                put("navArgs", navArgs.descriptor)
                put("navArgsField", navArgsField.descriptor)
                put("navPremium", navPremium.descriptor)
                put("kSerializerClass", kSerializerClass.descriptor)
                put("kSerializerDescriptorGetter", kSerializerDescriptorGetter.descriptor)
                put("serialDescriptorNameGetter", serialDescriptorNameGetter.descriptor)
                put("unitField", unitField.descriptor)
            }
        }

        private fun load(targets: Map<String, String>, loader: ClassLoader): SettingsRootTargets {
            val stateCtor = DexMethod(targets.getValue("stateCtor")).getConstructorInstance(loader)
                .apply { isAccessible = true }
            val stateFields = parseFieldList(targets.getValue("stateFields"), loader)
            val stateSectionsIndex = stateCtor.parameterTypes.indexOfFirst { it == List::class.java }

            val sectionCtor = DexMethod(targets.getValue("sectionCtor")).getConstructorInstance(loader)
                .apply { isAccessible = true }
            val sectionFields = parseFieldList(targets.getValue("sectionFields"), loader)
            val sectionItemsIndex = sectionCtor.parameterTypes.indexOfFirst { it == List::class.java }

            val resourceClass = targets["resourceClass"]?.let { DexClass(it).getInstance(loader) }
            val resourceIdField = targets["resourceIdField"]?.let {
                DexField(it).getFieldInstance(loader).apply { isAccessible = true }
            }

            val unitField = DexField(targets.getValue("unitField")).getFieldInstance(loader)
                .apply { isAccessible = true }

            return SettingsRootTargets(
                rootRenderer = DexMethod(targets.getValue("rootRenderer")).getMethodInstance(loader)
                    .apply { isAccessible = true },
                listRenderer = DexMethod(targets.getValue("listRenderer")).getMethodInstance(loader)
                    .apply { isAccessible = true },
                listStateClass = DexClass(targets.getValue("listState")).getInstance(loader),
                stateCtor = stateCtor,
                stateFields = stateFields,
                stateSectionsIndex = stateSectionsIndex,
                sectionCtor = sectionCtor,
                sectionFields = sectionFields,
                sectionItemsIndex = sectionItemsIndex,
                listItemClass = DexClass(targets.getValue("listItem")).getInstance(loader),
                itemCtor = DexMethod(targets.getValue("itemCtor")).getConstructorInstance(loader)
                    .apply { isAccessible = true },
                itemTitleField = DexField(targets.getValue("itemTitleField")).getFieldInstance(loader)
                    .apply { isAccessible = true },
                itemIconField = DexField(targets.getValue("itemIconField")).getFieldInstance(loader)
                    .apply { isAccessible = true },
                itemNavTargetField = DexField(targets.getValue("itemNavTargetField")).getFieldInstance(loader)
                    .apply { isAccessible = true },
                literalCtor = DexMethod(targets.getValue("literalCtor")).getConstructorInstance(loader)
                    .apply { isAccessible = true },
                resourceClass = resourceClass,
                resourceIdField = resourceIdField,
                iconCtor = DexMethod(targets.getValue("iconCtor")).getConstructorInstance(loader)
                    .apply { isAccessible = true },
                navConfigClass = DexClass(targets.getValue("navConfig")).getInstance(loader),
                navConfigField = DexField(targets.getValue("navConfigField")).getFieldInstance(loader)
                    .apply { isAccessible = true },
                navArgsClass = DexClass(targets.getValue("navArgs")).getInstance(loader),
                navArgsField = DexField(targets.getValue("navArgsField")).getFieldInstance(loader)
                    .apply { isAccessible = true },
                navPremiumClass = DexClass(targets.getValue("navPremium")).getInstance(loader),
                kSerializerClass = DexClass(targets.getValue("kSerializerClass")).getInstance(loader),
                kSerializerDescriptorGetter = DexMethod(targets.getValue("kSerializerDescriptorGetter"))
                    .getMethodInstance(loader).apply { isAccessible = true },
                serialDescriptorNameGetter = DexMethod(targets.getValue("serialDescriptorNameGetter"))
                    .getMethodInstance(loader).apply { isAccessible = true },
                unit = checkNotNull(unitField.get(null)),
            )
        }

        private fun parseFieldList(encoded: String, loader: ClassLoader): List<Field> =
            encoded.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { DexField(it).getFieldInstance(loader).apply { isAccessible = true } }
                .toList()

        private fun ClassData.isDirectSubtypeOf(baseTypeName: String): Boolean =
            superClass?.name == baseTypeName || interfaces.any { it.name == baseTypeName }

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

        private const val SYNTHETIC_MODIFIER = 0x00001000
    }
}
