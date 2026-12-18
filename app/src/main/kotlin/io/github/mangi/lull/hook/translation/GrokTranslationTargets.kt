package io.github.mangi.lull.hook.translation

import org.luckypray.dexkit.wrap.DexMethod
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.SerializedModelLocator
import io.github.mangi.lull.core.fieldOfType
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class GrokTranslationTargets(
    val stateConstructor: Constructor<*>,
    val presenters: List<Presenter>,
    private val translatedPost: Class<*>,
    private val completed: Class<*>,
    private val streaming: Class<*>,
) {
    internal data class Presenter(val method: Method, val originalText: OriginalPostTextReader)

    private val postConstructor = translatedPost.declaredConstructors.filter { constructor ->
        !constructor.isSynthetic && constructor.parameterCount == 3 &&
            constructor.parameterTypes[0] == String::class.java && constructor.parameterTypes[2] == List::class.java
    }.requireSingle("Translated post constructor").apply { isAccessible = true }
    private val text = translatedPost.fieldOfType(String::class.java)
    private val entities = translatedPost.fieldOfType(postConstructor.parameterTypes[1])
    private val poll = translatedPost.fieldOfType(List::class.java)
    private val completedContent = completed.fieldOfType(Any::class.java)
    private val sourceLanguage = completed.fieldOfType(String::class.java)
    private val streamingContent = streaming.fieldOfType(Any::class.java)
    private val completedConstructor = completed.getDeclaredConstructor(Any::class.java, String::class.java)
    private val streamingConstructor = streaming.getDeclaredConstructor(Any::class.java)

    init {
        val types = stateConstructor.parameterTypes
        require(types.size == 7 && types[0] == Boolean::class.javaPrimitiveType &&
            types[2] == Boolean::class.javaPrimitiveType && types[3] == String::class.java &&
            types[4] == Boolean::class.javaPrimitiveType && types[6].name == "kotlin.jvm.functions.Function1")
        require(types[1].isAssignableFrom(completed) && types[1].isAssignableFrom(streaming))
        require(presenters.size == 2 && presenters.all { presenter ->
            presenter.method.returnType == stateConstructor.declaringClass &&
                presenter.method.parameterTypes.map { it.name } in VALID_PRESENTER_PARAMS
        })
    }

    fun bilingualState(state: Any?, original: String): Any? {
        val content = when {
            completed.isInstance(state) -> completedContent.get(state)
            streaming.isInstance(state) -> streamingContent.get(state)
            else -> return null
        }
        if (!translatedPost.isInstance(content)) return null
        val translated = text.get(content) as? String ?: return null
        val bilingual = BilingualTextFormatter.build(translated, original, trimTranslatedStart = true) ?: return null
        val newPost = postConstructor.newInstance(bilingual, entities.get(content), poll.get(content))
        return if (completed.isInstance(state)) {
            completedConstructor.newInstance(newPost, sourceLanguage.get(state))
        } else {
            streamingConstructor.newInstance(newPost)
        }
    }

    companion object {
        private val VALID_PRESENTER_PARAMS = setOf(
            listOf("androidx.compose.runtime.Composer"),
            listOf("androidx.compose.runtime.Composer", "int"),
        )

        fun resolve(context: HookContext): GrokTranslationTargets = resolveCachedTargets(
            context, "grok-translation", 2,
            discover = { dexKit ->
                val state = dexKit.findMethod {
                    matcher { name("toString"); usingStrings("GrokTranslatePostState(shouldShowTranslation=") }
                }.mapNotNull { it.declaredClass }.distinct().requireSingle("Grok translation presenter state")
                val constructor = state.methods.filter { it.isConstructor && it.paramCount == 7 }
                    .requireSingle("Grok translation presenter state constructor")
                val stateInterface = constructor.paramTypeNames[1]
                fun translationState(prefix: String) = dexKit.findClass {
                    matcher { addInterface(stateInterface); usingStrings(prefix) }
                }.toList().requireSingle(prefix)
                val presenters = dexKit.findMethod {
                    matcher { returnType(state.name) }
                }.filter {
                    !Modifier.isStatic(it.modifiers) && it.paramTypeNames in VALID_PRESENTER_PARAMS
                }.sortedBy { it.descriptor }
                check(presenters.size == 2) { "Grok presenters: expected 2, found ${presenters.size}: $presenters" }
                mapOf(
                    "stateConstructor" to constructor.descriptor,
                    "presenter0" to presenters[0].descriptor,
                    "presenter1" to presenters[1].descriptor,
                    "post" to SerializedModelLocator.find(dexKit, "com.x.groktranslate.TranslatedPost").name,
                    "completed" to translationState("Completed(content=").name,
                    "streaming" to translationState("Streaming(content=").name,
                    "note" to SerializedModelLocator.find(dexKit, "com.x.models.notes.NotePost").name,
                    "noteContent" to SerializedModelLocator.find(dexKit, "com.x.models.notes.NotePostResult.NotePost").name,
                )
            },
            load = { targets, loader ->
                fun clazz(key: String) = loader.loadClass(targets.getValue(key))
                val note = clazz("note")
                val noteContent = clazz("noteContent")
                val presenters = (0..1).map { index ->
                    val method = DexMethod(targets.getValue("presenter$index")).getMethodInstance(loader)
                        .apply { isAccessible = true }
                    val postField = method.declaringClass.declaredFields.filter { field ->
                        !Modifier.isStatic(field.modifiers) && field.type.methods.any {
                            it.name == "getText" && it.parameterCount == 0 && it.returnType == String::class.java
                        } && field.type.methods.any { it.parameterCount == 0 && it.returnType == note }
                    }.requireSingle("${method.declaringClass.name} original post")
                    Presenter(method, OriginalPostTextReader.resolve(postField, note, noteContent))
                }
                GrokTranslationTargets(
                    DexMethod(targets.getValue("stateConstructor")).getConstructorInstance(loader)
                        .apply { isAccessible = true },
                    presenters, clazz("post"), clazz("completed"), clazz("streaming"),
                )
            },
        )
    }
}
