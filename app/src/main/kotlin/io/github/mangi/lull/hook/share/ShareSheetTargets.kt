package io.github.mangi.lull.hook.share

import android.graphics.drawable.Drawable
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.SerializedModelLocator
import io.github.mangi.lull.core.fieldOfType
import io.github.mangi.lull.core.fieldsOfType
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.FieldUsingType
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class ShareSheetTargets private constructor(
    val shareSheetRootMethod: Method,
    val shareSheetBarMethod: Method,
    val screenshotParamIndex: Int,
    val composerParamIndex: Int,
    val shareSheetOnEventMethod: Method,
    val externalAppInfoConstructor: Constructor<*>,
    val shareMethodTextConstant: Any,
    val externalAppClickedEventClass: Class<*>,
    val externalAppClickedAppField: Field,
    val backButtonEventInstance: Any,
    val componentPostField: Field,
    val componentTranslationLoaderField: Field?,
    val translationCacheField: Field?,
    val translationCacheLookupMethod: Method?,
    val translatedPostTextField: Field?,
    val parentPostLoader: ParentPostLoader?,
    val postModel: PostModelReflector,
) {
    fun createExternalAppInfo(
        packageName: String,
        activityName: String,
        label: String,
        icon: Drawable,
    ): Any = externalAppInfoConstructor.newInstance(
        packageName,
        activityName,
        label,
        icon,
        shareMethodTextConstant,
    )

    companion object {
        private const val CACHE_NAME = "share-sheet"
        private const val CACHE_REVISION = 2
        private const val COMPOSER_CLASS = "androidx.compose.runtime.Composer"

        fun resolve(context: HookContext): ShareSheetTargets = resolveCachedTargets(
            context = context,
            name = CACHE_NAME,
            revision = CACHE_REVISION,
            discover = ::discover,
            load = ::load,
        )

        private fun discover(dexKit: DexKitBridge): Map<String, String> {
            val externalAppInfo = dexKit.findMethod {
                matcher {
                    name("toString")
                    usingStrings("ExternalAppInfo(packageName=")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("ExternalAppInfo class")

            val externalAppClicked = dexKit.findMethod {
                matcher {
                    name("toString")
                    usingStrings("ShareToExternalAppClicked(url=")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("ShareToExternalAppClicked class")

            val shareSheetEventBaseName = checkNotNull(externalAppClicked.superClass?.name) {
                "ShareToExternalAppClicked has no superclass"
            }

            val backButtonEvent = dexKit.findMethod {
                matcher {
                    name("toString")
                    usingEqStrings("BackButtonClicked")
                }
            }.mapNotNull { it.declaredClass }
                .distinct()
                .filter { it.superClass?.name == shareSheetEventBaseName }
                .requireSingle("ShareSheet BackButtonClicked class")

            val screenshotReady = dexKit.findMethod {
                matcher {
                    name("toString")
                    usingStrings("Ready(onClick=")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("ShareSheet screenshot Ready class")

            val screenshotInterfaceName = screenshotReady.interfaces
                .map { it.name }
                .requireSingle("ShareSheet screenshot state interface")

            val shareSheetComponent = dexKit.findMethod {
                matcher {
                    usingEqStrings("XShareSheetComponent")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("XShareSheetComponent class")

            val shareSheetUi = dexKit.findMethod {
                matcher {
                    usingEqStrings("share_sheet_recipient_list")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("XShareSheet UI class")

            val shareSheetRoot = shareSheetUi.methods.filter { method ->
                Modifier.isStatic(method.modifiers) &&
                    method.returnTypeName == "void" &&
                    method.paramTypeNames.firstOrNull() == shareSheetComponent.name &&
                    COMPOSER_CLASS in method.paramTypeNames
            }.requireSingle("XShareSheet root composable")

            val shareSheetBar = shareSheetUi.methods.filter { method ->
                Modifier.isStatic(method.modifiers) &&
                    method.returnTypeName == "void" &&
                    method.paramTypeNames.firstOrNull() == "java.util.ArrayList" &&
                    screenshotInterfaceName in method.paramTypeNames &&
                    COMPOSER_CLASS in method.paramTypeNames
            }.requireSingle("XShareSheet external apps bar composable")

            val contextualPost = SerializedModelLocator.find(dexKit, "com.x.models.ContextualPost")
            val canonicalPost = SerializedModelLocator.find(dexKit, "com.x.models.CanonicalPost")
            val inlineActionEntry = SerializedModelLocator.find(dexKit, "com.x.models.InlineActionEntry")
            val mediaImage = SerializedModelLocator.find(dexKit, "com.x.models.MediaContent.MediaContentImage")
            val mediaGif = SerializedModelLocator.find(dexKit, "com.x.models.MediaContent.MediaContentGif")
            val mediaVideo = SerializedModelLocator.find(dexKit, "com.x.models.MediaContent.MediaContentVideo")
            val notePost = SerializedModelLocator.find(dexKit, "com.x.models.notes.NotePostResult.NotePost")
            val entityList = SerializedModelLocator.find(dexKit, "com.x.models.text.PostEntityList")
            val urlEntity = SerializedModelLocator.find(dexKit, "com.x.models.text.UrlEntity")

            val displayTextRange = dexKit.findMethod {
                matcher {
                    name("toString")
                    usingStrings("DisplayTextRange(startIdx=")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("DisplayTextRange class")

            val noteWrapper = dexKit.findMethod {
                matcher {
                    name("toString")
                    usingStrings("NotePost(isExpandable=")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("NotePost wrapper class")

            val translationLoaderImpl = dexKit.findMethod {
                matcher {
                    usingEqStrings("ShareCardTranslations")
                }
            }.mapNotNull { it.declaredClass }
                .distinct()
                .firstOrNull { candidate ->
                    candidate.interfaces.size == 1 &&
                        candidate.fields.any { it.typeName == "android.content.Context" }
                }

            val translatedPost = dexKit.findMethod {
                matcher {
                    name("toString")
                    usingStrings("TranslatedPost(text=")
                }
            }.mapNotNull { it.declaredClass }.distinct().firstOrNull()

            // 定位回复父帖链加载器（com.x.share.impl.k）及 CanonicalPost.repliedPostId 字段
            val componentFieldTypeNames = shareSheetComponent.fields
                .filter { !Modifier.isStatic(it.modifiers) }
                .map { it.typeName }
                .toSet()
            val repliedPostsLoaderMethod = dexKit.findMethod {
                matcher {
                    paramTypes(contextualPost.name, "kotlin.coroutines.jvm.internal.ContinuationImpl")
                    returnType("java.lang.Object")
                }
            }.filter { method ->
                val owner = method.declaredClass ?: return@filter false
                owner.interfaces.any { it.name in componentFieldTypeNames } &&
                    method.usingFields.any {
                        it.usingType == FieldUsingType.Read &&
                            it.field.declaredClassName == canonicalPost.name &&
                            it.field.typeName == "java.lang.Long"
                    }
            }.singleOrNull()
            val repliedPostsLoaderImpl = repliedPostsLoaderMethod?.declaredClass
            val repliedPostsLoaderInterface = repliedPostsLoaderImpl?.interfaces
                ?.filter { it.name in componentFieldTypeNames }
                ?.singleOrNull()
            val repliedPostIdFieldName = repliedPostsLoaderMethod?.usingFields
                ?.filter {
                    it.usingType == FieldUsingType.Read &&
                        it.field.declaredClassName == canonicalPost.name &&
                        it.field.typeName == "java.lang.Long"
                }
                ?.map { it.field.name }
                ?.distinct()
                ?.singleOrNull()

            return buildMap {
                put("externalAppInfo", externalAppInfo.name)
                put("externalAppClicked", externalAppClicked.name)
                put("shareSheetEventBase", shareSheetEventBaseName)
                put("backButtonEvent", backButtonEvent.name)
                put("screenshotInterface", screenshotInterfaceName)
                put("shareSheetComponent", shareSheetComponent.name)
                put("shareSheetUi", shareSheetUi.name)
                put("shareSheetRootName", shareSheetRoot.name)
                put("shareSheetRootParams", shareSheetRoot.paramTypeNames.joinToString(","))
                put("shareSheetBarName", shareSheetBar.name)
                put("shareSheetBarParams", shareSheetBar.paramTypeNames.joinToString(","))
                put("contextualPost", contextualPost.name)
                put("canonicalPost", canonicalPost.name)
                put("inlineActionEntry", inlineActionEntry.name)
                put("mediaImage", mediaImage.name)
                put("mediaGif", mediaGif.name)
                put("mediaVideo", mediaVideo.name)
                put("noteWrapper", noteWrapper.name)
                put("notePost", notePost.name)
                put("entityList", entityList.name)
                put("urlEntity", urlEntity.name)
                put("displayTextRange", displayTextRange.name)
                if (translationLoaderImpl != null) {
                    put("translationLoaderImpl", translationLoaderImpl.name)
                    put("translationLoaderInterface", translationLoaderImpl.interfaces.single().name)
                }
                if (translatedPost != null) {
                    put("translatedPost", translatedPost.name)
                }
                if (repliedPostsLoaderImpl != null &&
                    repliedPostsLoaderInterface != null &&
                    repliedPostIdFieldName != null
                ) {
                    put("repliedPostsLoaderImpl", repliedPostsLoaderImpl.name)
                    put("repliedPostsLoaderInterface", repliedPostsLoaderInterface.name)
                    put("repliedPostIdFieldName", repliedPostIdFieldName)
                }
            }
        }

        private fun load(targets: Map<String, String>, classLoader: ClassLoader): ShareSheetTargets {
            fun cls(key: String): Class<*> = classLoader.loadClass(targets.getValue(key))

            val externalAppInfoClass = cls("externalAppInfo")
            val externalAppClickedClass = cls("externalAppClicked")
            val shareSheetEventBaseClass = cls("shareSheetEventBase")
            val backButtonEventClass = cls("backButtonEvent")
            val screenshotInterfaceClass = cls("screenshotInterface")
            val shareSheetComponentClass = cls("shareSheetComponent")
            val shareSheetUiClass = cls("shareSheetUi")
            val contextualPostClass = cls("contextualPost")

            val shareSheetRootParams = parseParamTypes(targets.getValue("shareSheetRootParams"), classLoader)
            val shareSheetRootMethod = shareSheetUiClass
                .getDeclaredMethod(targets.getValue("shareSheetRootName"), *shareSheetRootParams)
                .apply { isAccessible = true }

            val shareSheetBarParams = parseParamTypes(targets.getValue("shareSheetBarParams"), classLoader)
            val shareSheetBarMethod = shareSheetUiClass
                .getDeclaredMethod(targets.getValue("shareSheetBarName"), *shareSheetBarParams)
                .apply { isAccessible = true }

            val screenshotParamIndex = shareSheetBarParams.indexOfFirst { it == screenshotInterfaceClass }
            check(screenshotParamIndex >= 0) { "Screenshot state param not found in shareSheetBar" }
            val composerParamIndex = shareSheetBarParams.indexOfFirst { it.name == COMPOSER_CLASS }
            check(composerParamIndex >= 0) { "Composer param not found in shareSheetBar" }

            val shareSheetOnEventMethod = shareSheetComponentClass.declaredMethods.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Void.TYPE &&
                    method.parameterTypes.toList() == listOf(shareSheetEventBaseClass)
            }.requireSingle("XShareSheetComponent onEvent method").apply { isAccessible = true }

            val externalAppInfoConstructor = externalAppInfoClass.declaredConstructors.filter { ctor ->
                val params = ctor.parameterTypes
                params.size == 5 &&
                    params[0] == String::class.java &&
                    params[1] == String::class.java &&
                    params[2] == String::class.java &&
                    params[3] == Drawable::class.java
            }.requireSingle("ExternalAppInfo 5-arg constructor").apply { isAccessible = true }

            val shareMethodClass = externalAppInfoConstructor.parameterTypes[4]
            val shareMethodTextConstant = resolveEnumConstant(shareMethodClass, "Text")

            val externalAppClickedAppField = externalAppClickedClass.fieldOfType(externalAppInfoClass)
            val backButtonEventInstance = backButtonEventClass.declaredFields
                .filter { Modifier.isStatic(it.modifiers) && it.type == backButtonEventClass }
                .requireSingle("BackButtonClicked singleton field")
                .apply { isAccessible = true }
                .get(null)
                ?: error("BackButtonClicked singleton is null")

            val componentPostField = shareSheetComponentClass.fieldOfType(contextualPostClass)

            val postModel = PostModelReflector.create(
                contextualPostClass = contextualPostClass,
                canonicalPostClass = cls("canonicalPost"),
                inlineActionEntryClass = cls("inlineActionEntry"),
                mediaImageClass = cls("mediaImage"),
                mediaGifClass = cls("mediaGif"),
                mediaVideoClass = cls("mediaVideo"),
                noteWrapperClass = cls("noteWrapper"),
                notePostClass = cls("notePost"),
                entityListClass = cls("entityList"),
                urlEntityClass = cls("urlEntity"),
                displayTextRangeClass = cls("displayTextRange"),
            )

            // 可选：接入 X 内存中的 Grok 翻译缓存（用于把已翻译帖子一起带进分享图）
            var componentTranslationLoaderField: Field? = null
            var translationCacheField: Field? = null
            var translationCacheLookupMethod: Method? = null
            var translatedPostTextField: Field? = null

            val loaderInterfaceName = targets["translationLoaderInterface"]
            val loaderImplName = targets["translationLoaderImpl"]
            val translatedPostName = targets["translatedPost"]
            if (loaderInterfaceName != null && loaderImplName != null && translatedPostName != null) {
                runCatching {
                    val loaderInterface = classLoader.loadClass(loaderInterfaceName)
                    val loaderImpl = classLoader.loadClass(loaderImplName)
                    val translatedPostClass = classLoader.loadClass(translatedPostName)
                    val idType = postModel.postIdGetter.returnType

                    val cacheField = loaderImpl.declaredFields.firstOrNull { field ->
                        !Modifier.isStatic(field.modifiers) &&
                            field.type.declaredMethods.any { m ->
                                !Modifier.isStatic(m.modifiers) &&
                                    m.returnType == translatedPostClass &&
                                    m.parameterTypes.toList() == listOf(idType)
                            }
                    }?.apply { isAccessible = true }

                    if (cacheField != null) {
                        val lookup = cacheField.type.declaredMethods.first { m ->
                            !Modifier.isStatic(m.modifiers) &&
                                m.returnType == translatedPostClass &&
                                m.parameterTypes.toList() == listOf(idType)
                        }.apply { isAccessible = true }
                        val textField = translatedPostClass.fieldOfType(String::class.java)

                        componentTranslationLoaderField = shareSheetComponentClass.fieldOfType(loaderInterface)
                        translationCacheField = cacheField
                        translationCacheLookupMethod = lookup
                        translatedPostTextField = textField
                    }
                }
            }

            // 可选：接入回复父帖链加载器（复用 X 本地帖子仓库）
            val parentPostLoader = runCatching {
                val loaderImplName = targets["repliedPostsLoaderImpl"] ?: return@runCatching null
                val loaderInterfaceName = targets["repliedPostsLoaderInterface"] ?: return@runCatching null
                val repliedIdName = targets["repliedPostIdFieldName"] ?: return@runCatching null

                val loaderImplClass = classLoader.loadClass(loaderImplName)
                val loaderInterfaceClass = classLoader.loadClass(loaderInterfaceName)
                val componentLoaderField = shareSheetComponentClass.fieldOfType(loaderInterfaceClass)
                val repoField = loaderImplClass.declaredFields
                    .filter { !Modifier.isStatic(it.modifiers) }
                    .requireSingle("RepliedPostsLoader repository field")
                    .apply { isAccessible = true }

                val postIdClass = postModel.postIdGetter.returnType
                val postIdConstructor = postIdClass
                    .getDeclaredConstructor(Long::class.javaPrimitiveType!!)
                    .apply { isAccessible = true }

                val flowMethod = repoField.type.declaredMethods.filter { m ->
                    !Modifier.isStatic(m.modifiers) &&
                        m.parameterTypes.toList() == listOf(postIdClass, Boolean::class.javaPrimitiveType!!)
                }.requireSingle("PostRepository flow method").apply { isAccessible = true }

                val flowCollectMethod = flowMethod.returnType.methods.filter { m ->
                    m.name == "collect" && m.parameterCount == 2
                }.requireSingle("Flow.collect method").apply { isAccessible = true }

                val flowCollectorInterface = flowCollectMethod.parameterTypes[0]
                val continuationInterface = flowCollectMethod.parameterTypes[1]

                val emptyContextClass = classLoader.loadClass("kotlin.coroutines.EmptyCoroutineContext")
                val emptyContext = emptyContextClass.declaredFields
                    .first { Modifier.isStatic(it.modifiers) && it.type == emptyContextClass }
                    .apply { isAccessible = true }
                    .get(null)!!

                val unitClass = classLoader.loadClass("kotlin.Unit")
                val hostUnit = unitClass.declaredFields
                    .first { Modifier.isStatic(it.modifiers) && it.type == unitClass }
                    .apply { isAccessible = true }
                    .get(null)!!

                val repliedIdField = postModel.canonicalPostFieldOnContextual.type
                    .getDeclaredField(repliedIdName)
                    .apply { isAccessible = true }

                ParentPostLoader(
                    componentLoaderField = componentLoaderField,
                    loaderRepositoryField = repoField,
                    postRepositoryFlowMethod = flowMethod,
                    postIdConstructor = postIdConstructor,
                    flowCollectMethod = flowCollectMethod,
                    flowCollectorInterface = flowCollectorInterface,
                    continuationInterface = continuationInterface,
                    emptyCoroutineContext = emptyContext,
                    hostUnit = hostUnit,
                    contextualPostClass = contextualPostClass,
                    repliedPostIdField = repliedIdField,
                )
            }.getOrNull()

            return ShareSheetTargets(
                shareSheetRootMethod = shareSheetRootMethod,
                shareSheetBarMethod = shareSheetBarMethod,
                screenshotParamIndex = screenshotParamIndex,
                composerParamIndex = composerParamIndex,
                shareSheetOnEventMethod = shareSheetOnEventMethod,
                externalAppInfoConstructor = externalAppInfoConstructor,
                shareMethodTextConstant = shareMethodTextConstant,
                externalAppClickedEventClass = externalAppClickedClass,
                externalAppClickedAppField = externalAppClickedAppField,
                backButtonEventInstance = backButtonEventInstance,
                componentPostField = componentPostField,
                componentTranslationLoaderField = componentTranslationLoaderField,
                translationCacheField = translationCacheField,
                translationCacheLookupMethod = translationCacheLookupMethod,
                translatedPostTextField = translatedPostTextField,
                parentPostLoader = parentPostLoader,
                postModel = postModel,
            )
        }

        private fun resolveEnumConstant(enumClass: Class<*>, name: String): Any {
            enumClass.enumConstants?.firstOrNull { (it as? Enum<*>)?.name == name }?.let { return it }
            return enumClass.declaredFields
                .firstOrNull { Modifier.isStatic(it.modifiers) && it.type == enumClass && it.name == name }
                ?.apply { isAccessible = true }
                ?.get(null)
                ?: error("Enum constant $name not found on ${enumClass.name}")
        }

        private fun parseParamTypes(encoded: String, classLoader: ClassLoader): Array<Class<*>> {
            if (encoded.isEmpty()) return emptyArray()
            return encoded.split(',').map { loadType(it, classLoader) }.toTypedArray()
        }

        private fun loadType(name: String, classLoader: ClassLoader): Class<*> = when (name) {
            "boolean" -> Boolean::class.javaPrimitiveType!!
            "byte" -> Byte::class.javaPrimitiveType!!
            "short" -> Short::class.javaPrimitiveType!!
            "int" -> Int::class.javaPrimitiveType!!
            "long" -> Long::class.javaPrimitiveType!!
            "float" -> Float::class.javaPrimitiveType!!
            "double" -> Double::class.javaPrimitiveType!!
            "char" -> Char::class.javaPrimitiveType!!
            else -> classLoader.loadClass(name)
        }
    }
}

/** 封装 ContextualPost / CanonicalPost / Media / InlineAction 等宿主模型反射入口，全部经由类型签名解析。 */
internal class PostModelReflector private constructor(
    val contextualPostClass: Class<*>,
    val canonicalPostFieldOnContextual: Field,
    val delegatePostFieldOnContextual: Field,
    val quotedPostFieldsOnContextual: List<Field>,
    val postIdGetter: Method,
    val postTextGetter: Method,
    val postUrlGetter: Method,
    val postTimestampField: Field?,
    val postAuthorGetter: Method,
    val postNoteField: Field,
    val noteResultField: Field,
    val notePostClass: Class<*>,
    val noteTextField: Field,
    val postDisplayRangeField: Field,
    val postEntityListField: Field,
    val entityListUrlListFields: List<Field>,
    val urlEntityClass: Class<*>,
    val postListFields: List<Field>,
    val inlineActionEntryClass: Class<*>,
    val inlineActionTypeField: Field,
    val inlineActionCountField: Field,
    val mediaBaseClass: Class<*>,
    val mediaImageClass: Class<*>,
    val mediaGifClass: Class<*>,
    val mediaVideoClass: Class<*>,
    val mediaAspectRatioGetter: Method?,
    val aspectRatioFloatGetter: Method?,
    val videoPreviewImageField: Field?,
    val videoDurationField: Field?,
) {
    companion object {
        fun create(
            contextualPostClass: Class<*>,
            canonicalPostClass: Class<*>,
            inlineActionEntryClass: Class<*>,
            mediaImageClass: Class<*>,
            mediaGifClass: Class<*>,
            mediaVideoClass: Class<*>,
            noteWrapperClass: Class<*>,
            notePostClass: Class<*>,
            entityListClass: Class<*>,
            urlEntityClass: Class<*>,
            displayTextRangeClass: Class<*>,
        ): PostModelReflector {
            val postInterface = canonicalPostClass.interfaces.firstOrNull { iface ->
                iface.methods.any { it.name == "getText" && it.parameterCount == 0 } &&
                    iface.methods.any { it.name == "getUrl" && it.parameterCount == 0 }
            } ?: canonicalPostClass

            val canonicalPostField = contextualPostClass.fieldOfType(canonicalPostClass)
            val delegatePostField = contextualPostClass.fieldsOfType(postInterface).firstOrNull()
                ?: canonicalPostField

            val quotedPostInterface = contextualPostClass.interfaces.firstOrNull { it != postInterface }
            val quotedPostFields = if (quotedPostInterface != null) {
                contextualPostClass.fieldsOfType(quotedPostInterface)
            } else {
                emptyList()
            }

            val postIdGetter = postInterface.getMethod("getId").apply { isAccessible = true }
            val postTextGetter = postInterface.getMethod("getText").apply { isAccessible = true }
            val postUrlGetter = postInterface.getMethod("getUrl").apply { isAccessible = true }

            val postTimestampField = canonicalPostClass.declaredFields.firstOrNull { field ->
                !Modifier.isStatic(field.modifiers) && field.type.name.endsWith(".Instant")
            }?.apply { isAccessible = true }

            val postAuthorGetter = postInterface.methods.filter { method ->
                method.parameterCount == 0 &&
                    method.returnType.methods.any { it.name == "getName" && it.parameterCount == 0 }
            }.requireSingle("Post author getter").apply { isAccessible = true }

            val postNoteField = canonicalPostClass.fieldOfType(noteWrapperClass)
            val noteResultBase = checkNotNull(notePostClass.superclass) { "NotePost has no superclass" }
            val noteResultField = noteWrapperClass.fieldOfType(noteResultBase)
            val noteTextField = notePostClass.fieldOfType(String::class.java)

            val postDisplayRangeField = canonicalPostClass.fieldOfType(displayTextRangeClass)
            val postEntityListField = canonicalPostClass.fieldOfType(entityListClass)
            val entityListUrlListFields = entityListClass.fieldsOfType(List::class.java)

            val postListFields = canonicalPostClass.declaredFields.filter { field ->
                !Modifier.isStatic(field.modifiers) && Iterable::class.java.isAssignableFrom(field.type)
            }.onEach { it.isAccessible = true }

            val inlineActionCountField = inlineActionEntryClass.fieldOfType(java.lang.Long::class.java)
            val inlineActionTypeField = inlineActionEntryClass.declaredFields.filter { field ->
                !Modifier.isStatic(field.modifiers) &&
                    field != inlineActionCountField &&
                    field.type != Boolean::class.javaPrimitiveType
            }.requireSingle("InlineActionEntry actionType field").apply { isAccessible = true }

            val mediaBaseClass = checkNotNull(mediaImageClass.superclass) { "MediaContentImage has no superclass" }
            val mediaAspectRatioGetter = mediaBaseClass.methods.firstOrNull { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.parameterCount == 0 &&
                    method.returnType.declaredMethods.any {
                        !Modifier.isStatic(it.modifiers) &&
                            it.parameterCount == 0 &&
                            it.returnType == Float::class.javaPrimitiveType
                    }
            }?.apply { isAccessible = true }

            val aspectRatioFloatGetter = mediaAspectRatioGetter?.returnType?.declaredMethods?.firstOrNull {
                !Modifier.isStatic(it.modifiers) &&
                    it.parameterCount == 0 &&
                    it.returnType == Float::class.javaPrimitiveType
            }?.apply { isAccessible = true }

            val videoPreviewImageField = mediaVideoClass.fieldsOfType(mediaImageClass).firstOrNull()
            val videoDurationField = mediaVideoClass.fieldsOfType(Long::class.javaPrimitiveType!!).firstOrNull()

            return PostModelReflector(
                contextualPostClass = contextualPostClass,
                canonicalPostFieldOnContextual = canonicalPostField,
                delegatePostFieldOnContextual = delegatePostField,
                quotedPostFieldsOnContextual = quotedPostFields,
                postIdGetter = postIdGetter,
                postTextGetter = postTextGetter,
                postUrlGetter = postUrlGetter,
                postTimestampField = postTimestampField,
                postAuthorGetter = postAuthorGetter,
                postNoteField = postNoteField,
                noteResultField = noteResultField,
                notePostClass = notePostClass,
                noteTextField = noteTextField,
                postDisplayRangeField = postDisplayRangeField,
                postEntityListField = postEntityListField,
                entityListUrlListFields = entityListUrlListFields,
                urlEntityClass = urlEntityClass,
                postListFields = postListFields,
                inlineActionEntryClass = inlineActionEntryClass,
                inlineActionTypeField = inlineActionTypeField,
                inlineActionCountField = inlineActionCountField,
                mediaBaseClass = mediaBaseClass,
                mediaImageClass = mediaImageClass,
                mediaGifClass = mediaGifClass,
                mediaVideoClass = mediaVideoClass,
                mediaAspectRatioGetter = mediaAspectRatioGetter,
                aspectRatioFloatGetter = aspectRatioFloatGetter,
                videoPreviewImageField = videoPreviewImageField,
                videoDurationField = videoDurationField,
            )
        }
    }
}
