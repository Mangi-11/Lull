package io.github.mangi.lull.hook.translation

import org.luckypray.dexkit.wrap.DexMethod
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class TranslationSettingsTargets(
    val dialog: Method,
    val row: Method,
    val stateFactory: HostBooleanStateFactory,
    val unit: Any,
) {
    init {
        require(Modifier.isStatic(dialog.modifiers) && dialog.returnType == Void.TYPE && dialog.parameterCount == 5)
        val types = row.parameterTypes.map { it.name }
        require(Modifier.isStatic(row.modifiers) && row.returnType == Void.TYPE && types.size == 18 &&
            types[0] == "java.lang.String" && types[1] == "androidx.compose.ui.Modifier" && types[2] == "float" &&
            types[6] == "java.lang.String" && types[9] == "boolean" && types[10] == "boolean" &&
            types[12] == "kotlin.jvm.functions.Function0" && types[13] == "kotlin.jvm.functions.Function1" &&
            types[14] == "androidx.compose.runtime.Composer" && types.drop(15) == listOf("int", "int", "int"))
    }

    companion object {
        fun resolve(context: HookContext): TranslationSettingsTargets = resolveCachedTargets(
            context, "translation-settings", 2,
            discover = { dexKit ->
                val state = dexKit.findMethod {
                    matcher { name("toString"); usingStrings("GrokTranslateSettingsSheetState(localizedSourceLanguage=") }
                }.mapNotNull { it.declaredClass }.distinct().requireSingle("Grok translation settings state")
                val dialog = dexKit.findMethod {
                    matcher {
                        returnType("void")
                        paramTypes(state.name, "kotlin.jvm.functions.Function1", "kotlin.jvm.functions.Function0",
                            "androidx.compose.runtime.Composer", "int")
                    }
                }.filter { Modifier.isStatic(it.modifiers) }.requireSingle("Grok translation settings content")
                val row = dialog.invokes.filter {
                    val types = it.paramTypeNames
                    it.returnTypeName == "void" && types.size == 18 && types[0] == "java.lang.String" &&
                        types[6] == "java.lang.String" && types[9] == "boolean" && types[10] == "boolean" &&
                        types[13] == "kotlin.jvm.functions.Function1" && types[14] == "androidx.compose.runtime.Composer"
                }.distinct().requireSingle("Grok translation switch row")
                fun stringOwner(anchor: String) = dexKit.findMethod {
                    matcher { name("toString"); usingStrings(anchor) }
                }.mapNotNull { it.declaredClass }.distinct().requireSingle(anchor)
                mapOf(
                    "dialog" to dialog.descriptor, "row" to row.descriptor,
                    "mutableState" to stringOwner("MutableState(value=").name,
                    "policy" to stringOwner("StructuralEqualityPolicy").name,
                )
            },
            load = { targets, loader ->
                fun method(key: String) = DexMethod(targets.getValue(key)).getMethodInstance(loader)
                    .apply { isAccessible = true }
                val unitClass = loader.loadClass("kotlin.Unit")
                val unit = unitClass.declaredFields.filter { Modifier.isStatic(it.modifiers) && it.type == unitClass }
                    .requireSingle("Host Unit instance").apply { isAccessible = true }.get(null)
                TranslationSettingsTargets(
                    method("dialog"), method("row"),
                    HostBooleanStateFactory(loader.loadClass(targets.getValue("mutableState")),
                        loader.loadClass(targets.getValue("policy"))),
                    checkNotNull(unit),
                )
            },
        )
    }
}
