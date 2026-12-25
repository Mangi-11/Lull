package io.github.mangi.lull.hook.translation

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

internal class GrokTranslationTargets(
    val stateConstructor: Constructor<*>,
    val translationStateIndex: Int,
    val previewTextIndex: Int,
    val presenters: List<Presenter>,
    private val translatedPost: Class<*>,
    private val postConstructor: Constructor<*>,
    private val text: Field,
    private val entities: Field,
    private val poll: Field,
    private val completed: Class<*>,
    private val completedConstructor: Constructor<*>,
    private val completedContent: Field,
    private val sourceLanguage: Field,
    private val streaming: Class<*>,
    private val streamingConstructor: Constructor<*>,
    private val streamingContent: Field,
) {
    internal data class Presenter(val method: Method, val originalText: OriginalPostTextReader)

    private val postInvokerSupportsBitmask: Boolean
    private val postBitmaskCount: Int
    private val postHasTrailingMarker: Boolean
    private val completedContentFirst: Boolean

    init {
        val stateParams = stateConstructor.parameterTypes
        require(translationStateIndex in stateParams.indices) {
            "Invalid GrokTranslatePostState translationState parameter index: $translationStateIndex"
        }
        require(
            stateParams[translationStateIndex].isAssignableFrom(completed) &&
                stateParams[translationStateIndex].isAssignableFrom(streaming),
        ) { "GrokTranslatePostState parameter[$translationStateIndex] does not accept Completed/Streaming" }
        require(previewTextIndex == -1 || stateParams.getOrNull(previewTextIndex) == String::class.java) {
            "Invalid GrokTranslatePostState previewText parameter index: $previewTextIndex"
        }
        require(presenters.isNotEmpty() && presenters.all { presenter ->
            val params = presenter.method.parameterTypes.map { it.name }
            val composerIndex = params.indexOf(COMPOSER_CLASS)
            !Modifier.isStatic(presenter.method.modifiers) &&
                presenter.method.returnType == stateConstructor.declaringClass &&
                composerIndex >= 0 &&
                params.drop(composerIndex + 1).all { it == "int" }
        }) { "Invalid Grok translation presenters: $presenters" }

        val expectedPostFields = listOf(text.type, entities.type, poll.type)
        val postParams = postConstructor.parameterTypes.toList()
        if (postParams == expectedPostFields) {
            postInvokerSupportsBitmask = false
            postBitmaskCount = 0
            postHasTrailingMarker = false
        } else {
            val masks = (expectedPostFields.size + 31) / 32
            postInvokerSupportsBitmask = true
            postBitmaskCount = masks
            postHasTrailingMarker = postParams.size == masks + expectedPostFields.size + 1
            require(
                postParams.size in (masks + expectedPostFields.size)..(masks + expectedPostFields.size + 1) &&
                    postParams.take(masks).all { it == Int::class.javaPrimitiveType } &&
                    postParams.subList(masks, masks + expectedPostFields.size) == expectedPostFields,
            ) { "Invalid TranslatedPost constructor: $postConstructor" }
        }

        require(completedConstructor.parameterCount == 2) {
            "Invalid Completed constructor: $completedConstructor"
        }
        completedContentFirst = completedConstructor.parameterTypes[0].isAssignableFrom(translatedPost) &&
            completedConstructor.parameterTypes[1] == String::class.java
        if (!completedContentFirst) {
            require(
                completedConstructor.parameterTypes[0] == String::class.java &&
                    completedConstructor.parameterTypes[1].isAssignableFrom(translatedPost),
            ) { "Unexpected Completed constructor parameters: $completedConstructor" }
        }
        require(
            streamingConstructor.parameterCount == 1 &&
                streamingConstructor.parameterTypes[0].isAssignableFrom(translatedPost),
        ) { "Unexpected Streaming constructor parameters: $streamingConstructor" }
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
        val newPost = newTranslatedPost(bilingual, entities.get(content), poll.get(content))
        return if (completed.isInstance(state)) {
            val lang = sourceLanguage.get(state)
            if (completedContentFirst) {
                completedConstructor.newInstance(newPost, lang)
            } else {
                completedConstructor.newInstance(lang, newPost)
            }
        } else {
            streamingConstructor.newInstance(newPost)
        }
    }

    private fun newTranslatedPost(textValue: String, entitiesValue: Any?, pollValue: Any?): Any {
        if (!postInvokerSupportsBitmask) {
            return postConstructor.newInstance(textValue, entitiesValue, pollValue)
        }
        val totalArgs = postBitmaskCount + 3 + if (postHasTrailingMarker) 1 else 0
        val args = arrayOfNulls<Any>(totalArgs)
        for (i in 0 until postBitmaskCount) {
            args[i] = -1
        }
        args[postBitmaskCount] = textValue
        args[postBitmaskCount + 1] = entitiesValue
        args[postBitmaskCount + 2] = pollValue
        return postConstructor.newInstance(*args)
    }

    companion object {
        private const val CACHE_NAME = "grok-translation"
        internal const val REVISION = 3
        private const val COMPOSER_CLASS = "androidx.compose.runtime.Composer"

        private class SerializedSchema(
            val model: ClassData,
            val serialConstructor: MethodData,
            val primaryConstructor: MethodData?,
            val fieldsByName: Map<String, FieldData>,
        ) {
            fun field(name: String): FieldData = checkNotNull(fieldsByName[name]) {
                "Missing serialized property '$name' on ${model.name}; available=${fieldsByName.keys}"
            }
        }

        fun resolve(context: HookContext): GrokTranslationTargets = resolveCachedTargets(
            context = context,
            name = CACHE_NAME,
            revision = REVISION,
            discover = ::discover,
            load = ::load,
        )

        internal fun discover(dexKit: DexKitBridge): Map<String, String> {
            val targets = linkedMapOf<String, String>()

            val state = dexKit.findMethod {
                matcher {
                    name("toString")
                    paramCount(0)
                    usingStrings("GrokTranslatePostState(shouldShowTranslation=")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("Grok translation presenter state")

            val stateConstructor = state.methods.filter { method ->
                method.isConstructor && !DexAccessFlags.isSynthetic(method.accessFlags)
            }.requireSingle("Grok translation presenter state constructor")
            targets["stateConstructor"] = stateConstructor.descriptor

            val stateWrittenFields = stateConstructor.usingFields.filter { access ->
                access.usingType == FieldUsingType.Write &&
                    access.field.declaredClassName == state.name &&
                    !Modifier.isStatic(access.field.modifiers)
            }.map { it.field }.distinctBy { it.descriptor }
            if (stateWrittenFields.size == stateConstructor.paramCount) {
                stateWrittenFields.forEachIndexed { index, field ->
                    targets["stateField$index"] = field.descriptor
                }
            }

            // 动态定位持有 Completed / Streaming 实现类的 translationState 接口参数，不绑定固定 7 参数签名。
            val candidateInterfaces = stateConstructor.paramTypeNames.distinct().filter { typeName ->
                typeName != "java.lang.Object" &&
                    typeName != "java.lang.String" &&
                    !typeName.startsWith("kotlin.")
            }
            var resolvedCompleted: ClassData? = null
            var resolvedStreaming: ClassData? = null
            for (iface in candidateInterfaces) {
                val completedMatches = dexKit.findClass {
                    matcher { addInterface(iface); usingStrings("Completed(content=") }
                }.toList()
                val streamingMatches = dexKit.findClass {
                    matcher { addInterface(iface); usingStrings("Streaming(content=") }
                }.toList()
                if (completedMatches.size == 1 && streamingMatches.size == 1) {
                    resolvedCompleted = completedMatches.single()
                    resolvedStreaming = streamingMatches.single()
                    break
                }
            }
            val completed = checkNotNull(resolvedCompleted) {
                "Completed(content= state implementation not found for ${stateConstructor.descriptor}"
            }
            val streaming = checkNotNull(resolvedStreaming) {
                "Streaming(content= state implementation not found for ${stateConstructor.descriptor}"
            }
            targets["completed"] = completed.descriptor
            targets["streaming"] = streaming.descriptor

            // 定位可空 previewText 字段（若将来存在多个 String 参数，通过 toString 中 previewText= 紧邻读取字段精确区分）。
            val previewField = resolvePreviewTextField(state, stateWrittenFields)
            if (previewField != null) {
                targets["statePreviewTextField"] = previewField.descriptor
            }

            val translatedPost = inspectSerialized(dexKit, "com.x.groktranslate.TranslatedPost")
            val postText = translatedPost.field("text")
            val postEntities = translatedPost.field("entityList")
            val postPoll = translatedPost.field("poll")
            val postConstructor = translatedPost.primaryConstructor ?: translatedPost.serialConstructor
            targets["post"] = translatedPost.model.descriptor
            targets["postConstructor"] = postConstructor.descriptor
            targets["postText"] = postText.descriptor
            targets["postEntities"] = postEntities.descriptor
            targets["postPoll"] = postPoll.descriptor

            val completedCtor = completed.methods.filter {
                it.isConstructor && !DexAccessFlags.isSynthetic(it.accessFlags) && it.paramCount == 2
            }.requireSingle("Completed state constructor")
            val streamingCtor = streaming.methods.filter {
                it.isConstructor && !DexAccessFlags.isSynthetic(it.accessFlags) && it.paramCount == 1
            }.requireSingle("Streaming state constructor")
            val contentAllowedTypes = setOf("java.lang.Object", translatedPost.model.name)
            val completedContent = completed.fields.filter {
                !Modifier.isStatic(it.modifiers) && it.typeName in contentAllowedTypes
            }.requireSingle("Completed.content field")
            val completedSourceLang = completed.fields.filter {
                !Modifier.isStatic(it.modifiers) && it.typeName == "java.lang.String"
            }.requireSingle("Completed.postLanguage field")
            val streamingContent = streaming.fields.filter {
                !Modifier.isStatic(it.modifiers) && it.typeName in contentAllowedTypes
            }.requireSingle("Streaming.content field")

            targets["completedConstructor"] = completedCtor.descriptor
            targets["completedContent"] = completedContent.descriptor
            targets["completedSourceLanguage"] = completedSourceLang.descriptor
            targets["streamingConstructor"] = streamingCtor.descriptor
            targets["streamingContent"] = streamingContent.descriptor

            val note = inspectSerialized(dexKit, "com.x.models.notes.NotePost")
            val noteContent = inspectSerialized(dexKit, "com.x.models.notes.NotePostResult.NotePost")
            val canonicalPost = inspectSerialized(dexKit, "com.x.models.CanonicalPost")

            targets["noteResultField"] = note.field("noteTweetResult").descriptor
            targets["noteTextField"] = noteContent.field("text").descriptor

            val canonicalInterfaces = collectTransitiveInterfaces(canonicalPost.model)
            val regularTextGetter = resolvePostInterfaceGetter(
                canonicalPost = canonicalPost.model,
                interfaces = canonicalInterfaces.values,
                backingField = canonicalPost.field("text"),
                description = "Post text interface getter",
            )
            val notePostGetter = resolvePostInterfaceGetter(
                canonicalPost = canonicalPost.model,
                interfaces = canonicalInterfaces.values,
                backingField = canonicalPost.field("notePost"),
                description = "Post NotePost interface getter",
            )
            targets["regularTextGetter"] = regularTextGetter.descriptor
            targets["notePostGetter"] = notePostGetter.descriptor

            val requiredPostInterfaces = setOf(
                regularTextGetter.declaredClassName,
                notePostGetter.declaredClassName,
            )
            val postTypeCache = hashMapOf<String, Boolean>()
            fun isPostFieldType(typeName: String): Boolean = postTypeCache.getOrPut(typeName) {
                if (typeName == canonicalPost.model.name) return@getOrPut true
                val classData = dexKit.getClassData(typeName) ?: return@getOrPut false
                val supertypes = collectTransitiveInterfaces(classData).keys + typeName
                requiredPostInterfaces.all { it in supertypes }
            }

            val presenters = dexKit.findMethod {
                matcher { returnType(state.name) }
            }.filter { method ->
                val params = method.paramTypeNames
                val cIdx = params.indexOf(COMPOSER_CLASS)
                !Modifier.isStatic(method.modifiers) &&
                    cIdx >= 0 &&
                    params.drop(cIdx + 1).all { it == "int" } &&
                    method.declaredClass?.fields?.any { field ->
                        !Modifier.isStatic(field.modifiers) && isPostFieldType(field.typeName)
                    } == true
            }.sortedBy { it.descriptor }

            check(presenters.isNotEmpty()) {
                "Grok presenters: expected at least 1, found 0 for ${state.name}"
            }

            presenters.forEachIndexed { index, presenter ->
                val presenterClass = checkNotNull(presenter.declaredClass)
                val postField = presenterClass.fields.filter { field ->
                    !Modifier.isStatic(field.modifiers) && isPostFieldType(field.typeName)
                }.requireSingle("${presenterClass.name} original post field")
                targets["presenter$index"] = presenter.descriptor
                targets["presenterPostField$index"] = postField.descriptor
            }

            return targets
        }

        private fun resolvePreviewTextField(
            state: ClassData,
            constructorWrittenFields: List<FieldData>,
        ): FieldData? {
            val stringFields = state.fields.filter {
                !Modifier.isStatic(it.modifiers) && it.typeName == "java.lang.String"
            }
            if (stringFields.isEmpty()) return null
            if (stringFields.size == 1) return stringFields.single()

            val toStringMethod = state.methods.filter { it.name == "toString" && it.paramCount == 0 }.singleOrNull()
            if (toStringMethod != null && constructorWrittenFields.isNotEmpty()) {
                val propTokens = toStringMethod.usingStrings
                    .flatMap { token -> token.split(", ") }
                    .mapNotNull { segment ->
                        val eq = segment.indexOf('=')
                        if (eq > 0) segment.substring(0, eq).substringAfter('(').trim() else null
                    }
                val previewPropIdx = propTokens.indexOf("previewText")
                if (previewPropIdx in constructorWrittenFields.indices) {
                    val candidate = constructorWrittenFields[previewPropIdx]
                    if (candidate.typeName == "java.lang.String") return candidate
                }
            }
            return null
        }

        private fun collectTransitiveInterfaces(root: ClassData): Map<String, ClassData> {
            val result = linkedMapOf<String, ClassData>()
            val queue = ArrayDeque<ClassData>(root.interfaces)
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                if (result.putIfAbsent(current.name, current) == null) {
                    queue.addAll(current.interfaces)
                }
            }
            return result
        }

        private fun resolvePostInterfaceGetter(
            canonicalPost: ClassData,
            interfaces: Collection<ClassData>,
            backingField: FieldData,
            description: String,
        ): MethodData {
            val implNames = canonicalPost.methods.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.paramCount == 0 &&
                    method.returnTypeName == backingField.typeName &&
                    method.invokes.isEmpty() &&
                    method.usingFields.any { access ->
                        access.usingType == FieldUsingType.Read &&
                            access.field.descriptor == backingField.descriptor
                    }
            }.map { it.name }.toSet()

            return interfaces.flatMap { it.methods }.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.paramCount == 0 &&
                    method.returnTypeName == backingField.typeName &&
                    method.name in implNames
            }.distinctBy { it.descriptor }.requireSingle(description)
        }

        private fun inspectSerialized(dexKit: DexKitBridge, serialName: String): SerializedSchema {
            val serializerInit = dexKit.findMethod {
                matcher {
                    addAnyOf { name("<clinit>") }
                    addAnyOf { name("<init>") }
                    usingEqStrings(serialName)
                }
            }.filter { method ->
                method.declaredClass?.methods?.any {
                    it.name == "deserialize" &&
                        it.paramTypeNames == listOf("kotlinx.serialization.encoding.Decoder")
                } == true
            }.requireSingle("$serialName serializer initializer")

            val serializer = checkNotNull(serializerInit.declaredClass)
            val propertyNames = serializerInit.usingStrings.dropWhile { it != serialName }.drop(1)
            check(propertyNames.isNotEmpty()) { "No serialized properties found for $serialName" }

            val deserialize = serializer.methods.filter {
                it.name == "deserialize" &&
                    it.paramTypeNames == listOf("kotlinx.serialization.encoding.Decoder")
            }.requireSingle("$serialName deserialize")

            val serialCtor = deserialize.invokes.filter {
                it.isConstructor &&
                    it.declaredClassName != "java.lang.Object" &&
                    !it.declaredClassName.startsWith("kotlinx.serialization.")
            }.distinctBy { it.descriptor }.requireSingle("$serialName serialization constructor")

            val model = checkNotNull(serialCtor.declaredClass)
            val bitmaskCount = (propertyNames.size + 31) / 32
            val ctorParams = serialCtor.paramTypeNames
            check(
                ctorParams.size >= bitmaskCount + propertyNames.size &&
                    ctorParams.take(bitmaskCount).all { it == "int" },
            ) { "Unexpected serialization constructor for $serialName: ${serialCtor.descriptor}" }

            val orderedFields = serialCtor.usingFields.filter { access ->
                access.usingType == FieldUsingType.Write &&
                    access.field.declaredClassName == model.name &&
                    !Modifier.isStatic(access.field.modifiers)
            }.map { it.field }.distinctBy { it.descriptor }.take(propertyNames.size)
            check(orderedFields.size == propertyNames.size) {
                "Insufficient written fields for $serialName: expected ${propertyNames.size}, got ${orderedFields.size}"
            }

            val fieldsByName = LinkedHashMap<String, FieldData>(propertyNames.size)
            for (index in propertyNames.indices) {
                check(orderedFields[index].typeName == ctorParams[bitmaskCount + index]) {
                    "Type mismatch at $serialName[$index] (${propertyNames[index]})"
                }
                fieldsByName[propertyNames[index]] = orderedFields[index]
            }

            val expectedTypes = orderedFields.map { it.typeName }
            val primaryCtor = model.methods.filter {
                it.isConstructor && !DexAccessFlags.isSynthetic(it.accessFlags) && it.paramTypeNames == expectedTypes
            }.singleOrNull()
            return SerializedSchema(model, serialCtor, primaryCtor, fieldsByName)
        }

        private fun load(targets: Map<String, String>, loader: ClassLoader): GrokTranslationTargets {
            fun clazz(key: String) = DexClass(targets.getValue(key)).getInstance(loader)
            fun field(key: String) = DexField(targets.getValue(key)).getFieldInstance(loader)
                .apply { isAccessible = true }
            fun method(key: String) = DexMethod(targets.getValue(key)).getMethodInstance(loader)
                .apply { isAccessible = true }
            fun constructor(key: String) = DexMethod(targets.getValue(key)).getConstructorInstance(loader)
                .apply { isAccessible = true }

            val stateConstructor = constructor("stateConstructor")
            val completed = clazz("completed")
            val streaming = clazz("streaming")

            val translationStateIndex = stateConstructor.parameterTypes.indices.filter { index ->
                val type = stateConstructor.parameterTypes[index]
                type != Any::class.java &&
                    type.isAssignableFrom(completed) &&
                    type.isAssignableFrom(streaming)
            }.requireSingle("GrokTranslatePostState translationState parameter")

            val previewDescriptor = targets["statePreviewTextField"]
            val stringParamIndices = stateConstructor.parameterTypes.indices.filter {
                stateConstructor.parameterTypes[it] == String::class.java
            }
            val previewTextIndex = when {
                stringParamIndices.size == 1 -> stringParamIndices.single()
                previewDescriptor != null -> {
                    (0 until stateConstructor.parameterCount).firstOrNull { index ->
                        targets["stateField$index"] == previewDescriptor
                    } ?: -1
                }
                else -> -1
            }

            val regularTextGetter = method("regularTextGetter")
            val notePostGetter = method("notePostGetter")
            val noteResultField = field("noteResultField")
            val noteTextField = field("noteTextField")

            val presenters = generateSequence(0) { it + 1 }
                .map { index ->
                    val methodDesc = targets["presenter$index"] ?: return@map null
                    val postFieldDesc = targets.getValue("presenterPostField$index")
                    val presenterMethod = DexMethod(methodDesc).getMethodInstance(loader).apply { isAccessible = true }
                    val postField = DexField(postFieldDesc).getFieldInstance(loader).apply { isAccessible = true }
                    Presenter(
                        method = presenterMethod,
                        originalText = OriginalPostTextReader(
                            postField = postField,
                            regularTextGetter = regularTextGetter,
                            notePostGetter = notePostGetter,
                            noteResultField = noteResultField,
                            noteTextField = noteTextField,
                        ),
                    )
                }
                .takeWhile { it != null }
                .filterNotNull()
                .toList()

            return GrokTranslationTargets(
                stateConstructor = stateConstructor,
                translationStateIndex = translationStateIndex,
                previewTextIndex = previewTextIndex,
                presenters = presenters,
                translatedPost = clazz("post"),
                postConstructor = constructor("postConstructor"),
                text = field("postText"),
                entities = field("postEntities"),
                poll = field("postPoll"),
                completed = completed,
                completedConstructor = constructor("completedConstructor"),
                completedContent = field("completedContent"),
                sourceLanguage = field("completedSourceLanguage"),
                streaming = streaming,
                streamingConstructor = constructor("streamingConstructor"),
                streamingContent = field("streamingContent"),
            )
        }
    }
}
