package io.github.mangi.lull.hook.share

import android.graphics.drawable.Drawable
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.logW
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.UsingType
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class ShareSheetTargets private constructor(
    val shareSheetRootMethod: Method,
    val rootComponentParamIndex: Int,
    val shareSheetBarMethod: Method,
    val appsListParamIndex: Int,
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
    val translatedPostEntityListField: Field?,
    val parentPostLoader: ParentPostLoader?,
    val postModel: PostModelReflector,
) {
    fun createExternalAppInfo(
        packageName: String,
        activityName: String,
        label: String,
        icon: Drawable,
    ): Any {
        val paramTypes = externalAppInfoConstructor.parameterTypes
        val args = Array<Any?>(paramTypes.size) { index ->
            when (index) {
                0 -> packageName
                1 -> activityName
                2 -> label
                3 -> icon
                4 -> shareMethodTextConstant
                else -> defaultValueForType(paramTypes[index])
            }
        }
        return externalAppInfoConstructor.newInstance(*args)
    }

    private fun defaultValueForType(type: Class<*>): Any? = when (type) {
        Boolean::class.javaPrimitiveType -> false
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        Float::class.javaPrimitiveType -> 0f
        Double::class.javaPrimitiveType -> 0.0
        Byte::class.javaPrimitiveType -> 0.toByte()
        Short::class.javaPrimitiveType -> 0.toShort()
        Char::class.javaPrimitiveType -> '\u0000'
        else -> null
    }

    companion object {
        private const val TAG = "Lull/SharePostImage"
        private const val CACHE_NAME = "share-sheet"
        private const val CACHE_REVISION = 3
        private const val COMPOSER_CLASS = "androidx.compose.runtime.Composer"
        private val LIST_PARAM_TYPES = setOf(
            "java.util.ArrayList",
            "java.util.List",
            "kotlinx.collections.immutable.ImmutableList",
        )

        fun resolve(context: HookContext): ShareSheetTargets = resolveCachedTargets(
            context = context,
            name = CACHE_NAME,
            revision = CACHE_REVISION,
            discover = ::discover,
            load = { targets, classLoader -> load(targets, classLoader, context) },
        )

        internal fun discover(dexKit: DexKitBridge): Map<String, String> {
            val externalAppInfo = dexKit.findMethod {
                matcher {
                    name("toString")
                    usingStrings("ExternalAppInfo(packageName=")
                }
            }.mapNotNull { it.declaredClass }
                .distinct()
                .filter { candidate ->
                    candidate.methods.any { method ->
                        method.isConstructor && hasExternalAppInfoPrefix(method.paramTypeNames)
                    }
                }
                .requireSingle("ExternalAppInfo class")

            val externalAppInfoCtor = externalAppInfo.methods
                .filter { method ->
                    method.isConstructor &&
                        hasExternalAppInfoPrefix(method.paramTypeNames) &&
                        method.paramTypeNames.lastOrNull() != "kotlin.jvm.internal.DefaultConstructorMarker"
                }
                .minByOrNull { it.paramCount }
                ?: error("ExternalAppInfo constructor not found on ${externalAppInfo.name}")

            val shareMethodClass = checkNotNull(dexKit.getClassData(externalAppInfoCtor.paramTypeNames[4])) {
                "ShareMethod enum class not found: ${externalAppInfoCtor.paramTypeNames[4]}"
            }
            val shareMethodTextField = resolveEnumConstantField(shareMethodClass, "Text")

            val externalAppClicked = dexKit.findMethod {
                matcher {
                    name("toString")
                    usingStrings("ShareToExternalAppClicked(url=")
                }
            }.mapNotNull { it.declaredClass }
                .distinct()
                .filter { candidate ->
                    candidate.fields.any { !Modifier.isStatic(it.modifiers) && it.typeName == externalAppInfo.name }
                }
                .requireSingle("ShareToExternalAppClicked class")

            val externalAppClickedAppField = externalAppClicked.fields
                .filter { !Modifier.isStatic(it.modifiers) && it.typeName == externalAppInfo.name }
                .requireSingle("ShareToExternalAppClicked.app field")

            val shareSheetEventBase = checkNotNull(externalAppClicked.superClass) {
                "ShareToExternalAppClicked has no superclass"
            }

            val backButtonEvent = dexKit.findMethod {
                matcher {
                    name("toString")
                    usingEqStrings("BackButtonClicked")
                }
            }.mapNotNull { it.declaredClass }
                .distinct()
                .filter { it.superClass?.name == shareSheetEventBase.name }
                .requireSingle("ShareSheet BackButtonClicked class")

            val backButtonEventField = backButtonEvent.fields
                .filter { Modifier.isStatic(it.modifiers) && it.typeName == backButtonEvent.name }
                .requireSingle("BackButtonClicked singleton field")

            val recipientListMethod = dexKit.findMethod {
                matcher {
                    usingEqStrings("share_sheet_recipient_list")
                }
            }.requireSingle("XShareSheet recipient list composable")
            val recipientListParamTypes = recipientListMethod.paramTypeNames.toSet()

            val screenshotInterface = dexKit.findMethod {
                matcher {
                    name("toString")
                    usingStrings("Ready(onClick=")
                }
            }.mapNotNull { it.declaredClass }
                .distinct()
                .filter { candidate ->
                    candidate.fields.any {
                        !Modifier.isStatic(it.modifiers) && it.typeName == "kotlin.jvm.functions.Function0"
                    }
                }
                .flatMap { candidate -> candidate.interfaces.filter { it.name in recipientListParamTypes } }
                .distinct()
                .requireSingle("ShareSheet screenshot state interface")

            val shareSheetComponent = dexKit.findMethod {
                matcher {
                    usingEqStrings("XShareSheetComponent")
                }
            }.mapNotNull { it.declaredClass }.distinct().requireSingle("XShareSheetComponent class")

            val shareSheetOnEvent = shareSheetComponent.methods.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnTypeName == "void" &&
                    method.paramTypeNames == listOf(shareSheetEventBase.name)
            }.requireSingle("XShareSheetComponent onEvent method")

            val rootCandidates = dexKit.findMethod {
                matcher {
                    modifiers(Modifier.STATIC)
                    returnType("void")
                    paramCount(min = 2)
                    addUsingField {
                        declaredClass(shareSheetComponent.name)
                        usingType = UsingType.Read
                    }
                }
            }.filter { method ->
                shareSheetComponent.name in method.paramTypeNames &&
                    COMPOSER_CLASS in method.paramTypeNames
            }
            val shareSheetRoot = rootCandidates.filter { candidate ->
                rootCandidates.none { other ->
                    other.descriptor != candidate.descriptor &&
                        candidate.invokes.any { it.descriptor == other.descriptor }
                }
            }.requireSingle("XShareSheet root composable")

            val barCandidates = dexKit.findMethod {
                matcher {
                    modifiers(Modifier.STATIC)
                    returnType("void")
                    paramCount(min = 3)
                }
            }.filter { method ->
                screenshotInterface.name in method.paramTypeNames &&
                    COMPOSER_CLASS in method.paramTypeNames &&
                    method.paramTypeNames.any { paramType ->
                        paramType in LIST_PARAM_TYPES ||
                            dexKit.getClassData(paramType)?.interfaces?.any { it.name == "java.util.List" } == true
                    }
            }
            val shareSheetBar = barCandidates.filter { candidate ->
                barCandidates.none { caller ->
                    caller.descriptor != candidate.descriptor &&
                        caller.invokes.any { it.descriptor == candidate.descriptor }
                }
            }.let { roots ->
                roots.singleOrNull() ?: roots.filter { candidate ->
                    candidate.paramTypeNames.firstOrNull() in LIST_PARAM_TYPES
                }.requireSingle("XShareSheet external apps bar composable")
            }

            val contextualPost = inspectSerializedModel(dexKit, "com.x.models.ContextualPost")
            val rePostedPost = inspectSerializedModel(dexKit, "com.x.models.RePostedPost")
            val canonicalPost = inspectSerializedModel(dexKit, "com.x.models.CanonicalPost")
            val minimalUser = inspectSerializedModel(dexKit, "com.x.models.MinimalUser")
            val profileUser = inspectSerializedModel(dexKit, "com.x.models.ProfileUser")
            val inlineActionEntry = inspectSerializedModel(dexKit, "com.x.models.InlineActionEntry")
            val mediaImage = inspectSerializedModel(dexKit, "com.x.models.MediaContent.MediaContentImage")
            val mediaGif = inspectSerializedModel(dexKit, "com.x.models.MediaContent.MediaContentGif")
            val mediaVideo = inspectSerializedModel(dexKit, "com.x.models.MediaContent.MediaContentVideo")
            val noteWrapper = inspectSerializedModel(dexKit, "com.x.models.notes.NotePost")
            val notePost = inspectSerializedModel(dexKit, "com.x.models.notes.NotePostResult.NotePost")
            val entityList = inspectSerializedModel(dexKit, "com.x.models.text.PostEntityList")
            val urlEntity = inspectSerializedModel(dexKit, "com.x.models.text.UrlEntity")
            val displayTextRange = inspectSerializedModel(dexKit, "com.x.models.text.DisplayTextRange")

            val componentPostField = shareSheetComponent.fields
                .filter { !Modifier.isStatic(it.modifiers) && it.typeName == contextualPost.clazz.name }
                .requireSingle("XShareSheetComponent post field")

            val postIdField = canonicalPost.field("id")
            val postIdClass = checkNotNull(dexKit.getClassData(postIdField.typeName)) {
                "PostId class not found: ${postIdField.typeName}"
            }
            val postIdValueField = postIdClass.fields
                .filter { !Modifier.isStatic(it.modifiers) && it.typeName == "long" }
                .requireSingle("PostId numeric long field")

            val canonicalInterfaces = canonicalPost.clazz.interfaces.map { it.name }.toSet()
            val postStatusUrlMethod = dexKit.findMethod {
                matcher {
                    paramCount(0)
                    returnType("java.lang.String")
                    usingStrings("https://x.com/unavailable/status/")
                }
            }.filter { method ->
                !Modifier.isStatic(method.modifiers) && method.declaredClassName in canonicalInterfaces
            }.requireSingle("Post interface status URL getter")

            val mediaBase = checkNotNull(mediaImage.clazz.superClass) {
                "MediaContentImage has no superclass"
            }
            val aspectRatioField = mediaVideo.field("aspectRatio")
            val aspectRatioClass = checkNotNull(dexKit.getClassData(aspectRatioField.typeName)) {
                "AspectRatio class not found: ${aspectRatioField.typeName}"
            }
            val aspectRatioFloatMethod = aspectRatioClass.methods
                .filter { !Modifier.isStatic(it.modifiers) && it.paramCount == 0 && it.returnTypeName == "float" }
                .requireSingle("AspectRatio float value getter")

            val repliedPostIdField = canonicalPost.field("repliedPostId")

            return buildMap {
                put("shareSheetComponent", shareSheetComponent.descriptor)
                put("shareSheetRoot", shareSheetRoot.descriptor)
                put("shareSheetBar", shareSheetBar.descriptor)
                put("screenshotInterface", screenshotInterface.descriptor)
                put("shareSheetOnEvent", shareSheetOnEvent.descriptor)
                put("externalAppInfoConstructor", externalAppInfoCtor.descriptor)
                put("shareMethodTextField", shareMethodTextField.descriptor)
                put("externalAppClicked", externalAppClicked.descriptor)
                put("externalAppClickedAppField", externalAppClickedAppField.descriptor)
                put("backButtonEventField", backButtonEventField.descriptor)
                put("componentPostField", componentPostField.descriptor)

                put("contextualPost", contextualPost.clazz.descriptor)
                put("contextualCanonicalPostField", contextualPost.field("canonicalPost").descriptor)
                put("contextualRePostedPostField", contextualPost.field("rePostedPost").descriptor)
                put("contextualQuotedPostField", contextualPost.field("quotedPost").descriptor)
                put("contextualDisplayQuotedPostField", contextualPost.field("displayQuotedPost").descriptor)
                put("rePostedCanonicalPostField", rePostedPost.field("canonicalPost").descriptor)

                put("canonicalPost", canonicalPost.clazz.descriptor)
                put("postIdField", postIdField.descriptor)
                put("postIdValueField", postIdValueField.descriptor)
                put("postTextField", canonicalPost.field("text").descriptor)
                put("postTimestampField", canonicalPost.field("timestamp").descriptor)
                put("postMediaField", canonicalPost.field("media").descriptor)
                put("postEntityListField", canonicalPost.field("entityList").descriptor)
                put("postAuthorField", canonicalPost.field("author").descriptor)
                put("postRepliedPostIdField", repliedPostIdField.descriptor)
                put("postInlineActionsField", canonicalPost.field("inlineActionEntry").descriptor)
                put("postDisplayRangeField", canonicalPost.field("displayTextRange").descriptor)
                put("postNoteField", canonicalPost.field("notePost").descriptor)
                put("postStatusUrlMethod", postStatusUrlMethod.descriptor)

                put("minimalUser", minimalUser.clazz.descriptor)
                put("minimalUserNameField", minimalUser.field("name").descriptor)
                put("minimalUserScreenNameField", minimalUser.field("screenName").descriptor)
                put("minimalUserAvatarField", minimalUser.field("profileImageUrl").descriptor)
                put("minimalUserVerifiedField", minimalUser.field("verifiedType").descriptor)
                put("minimalUserShapeField", minimalUser.field("profileImageShape").descriptor)

                put("profileUser", profileUser.clazz.descriptor)
                put("profileUserNameField", profileUser.field("name").descriptor)
                put("profileUserScreenNameField", profileUser.field("screenName").descriptor)
                put("profileUserAvatarField", profileUser.field("profileImageUrl").descriptor)
                put("profileUserVerifiedField", profileUser.field("verifiedType").descriptor)
                put("profileUserShapeField", profileUser.field("profileImageShape").descriptor)

                put("noteResultField", noteWrapper.field("noteTweetResult").descriptor)
                put("notePost", notePost.clazz.descriptor)
                put("noteTextField", notePost.field("text").descriptor)

                put("displayRangeStartField", displayTextRange.field("startIdx").descriptor)
                put("displayRangeEndField", displayTextRange.field("endIdx").descriptor)

                put("entityListUrlsField", entityList.field("urls").descriptor)
                put("urlEntity", urlEntity.clazz.descriptor)
                put("urlEntityUrlField", urlEntity.field("url").descriptor)
                put("urlEntityDisplayUrlField", urlEntity.field("displayUrl").descriptor)

                put("inlineActionEntry", inlineActionEntry.clazz.descriptor)
                put("inlineActionTypeField", inlineActionEntry.field("actionType").descriptor)
                put("inlineActionCountField", inlineActionEntry.field("count").descriptor)

                put("mediaBase", mediaBase.descriptor)
                put("mediaImage", mediaImage.clazz.descriptor)
                put("mediaImageUrlField", mediaImage.field("imageUrl").descriptor)
                put("mediaImageAspectField", mediaImage.field("aspectRatio").descriptor)
                put("mediaGif", mediaGif.clazz.descriptor)
                put("mediaGifPreviewUrlField", mediaGif.field("previewUrl").descriptor)
                put("mediaGifAspectField", mediaGif.field("aspectRatio").descriptor)
                put("mediaVideo", mediaVideo.clazz.descriptor)
                put("mediaVideoDurationField", mediaVideo.field("durationMillis").descriptor)
                put("mediaVideoPreviewImageField", mediaVideo.field("previewImage").descriptor)
                put("mediaVideoPreviewUrlField", mediaVideo.field("previewUrl").descriptor)
                put("mediaVideoAspectField", mediaVideo.field("aspectRatio").descriptor)
                put("aspectRatioFloatMethod", aspectRatioFloatMethod.descriptor)

                discoverTranslationCache(
                    dexKit = dexKit,
                    shareSheetComponent = shareSheetComponent,
                    postIdClass = postIdClass,
                )?.let(::putAll)

                discoverParentPostLoader(
                    dexKit = dexKit,
                    shareSheetComponent = shareSheetComponent,
                    contextualPostClass = contextualPost.clazz,
                    postIdClass = postIdClass,
                    repliedPostIdField = repliedPostIdField,
                )?.let(::putAll)
            }
        }

        private fun discoverTranslationCache(
            dexKit: DexKitBridge,
            shareSheetComponent: ClassData,
            postIdClass: ClassData,
        ): Map<String, String>? = runCatching {
            val translatedPost = inspectSerializedModel(dexKit, "com.x.groktranslate.TranslatedPost")
            val translationLoaderImpl = dexKit.findMethod {
                matcher {
                    usingEqStrings("ShareCardTranslations")
                }
            }.mapNotNull { it.declaredClass }
                .distinct()
                .singleOrNull { candidate ->
                    candidate.interfaces.size == 1 &&
                        candidate.fields.any { it.typeName == "android.content.Context" }
                } ?: return@runCatching null

            val loaderInterface = translationLoaderImpl.interfaces.single()
            val componentLoaderField = shareSheetComponent.fields
                .singleOrNull { !Modifier.isStatic(it.modifiers) && it.typeName == loaderInterface.name }
                ?: return@runCatching null

            val cacheFieldAndMethod = translationLoaderImpl.fields
                .filter { !Modifier.isStatic(it.modifiers) }
                .firstNotNullOfOrNull { field ->
                    val lookup = field.type.methods.singleOrNull { method ->
                        !Modifier.isStatic(method.modifiers) &&
                            method.returnTypeName == translatedPost.clazz.name &&
                            method.paramTypeNames == listOf(postIdClass.name)
                    }
                    lookup?.let { field to it }
                } ?: return@runCatching null

            mapOf(
                "componentTranslationLoaderField" to componentLoaderField.descriptor,
                "translationCacheField" to cacheFieldAndMethod.first.descriptor,
                "translationCacheLookupMethod" to cacheFieldAndMethod.second.descriptor,
                "translatedPostTextField" to translatedPost.field("text").descriptor,
                "translatedPostEntityListField" to translatedPost.field("entityList").descriptor,
            )
        }.getOrNull()

        private fun discoverParentPostLoader(
            dexKit: DexKitBridge,
            shareSheetComponent: ClassData,
            contextualPostClass: ClassData,
            postIdClass: ClassData,
            repliedPostIdField: FieldData,
        ): Map<String, String>? = runCatching {
            val componentFieldsByType = shareSheetComponent.fields
                .filter { !Modifier.isStatic(it.modifiers) }
                .groupBy { it.typeName }

            val repliedPostsLoaderMethod = dexKit.findMethod {
                matcher {
                    returnType("java.lang.Object")
                    addUsingField(repliedPostIdField.descriptor, UsingType.Read)
                }
            }.singleOrNull { method ->
                val owner = method.declaredClass ?: return@singleOrNull false
                contextualPostClass.name in method.paramTypeNames &&
                    owner.interfaces.any { it.name in componentFieldsByType }
            } ?: return@runCatching null

            val loaderImpl = repliedPostsLoaderMethod.declaredClass ?: return@runCatching null
            val loaderInterface = loaderImpl.interfaces
                .singleOrNull { it.name in componentFieldsByType }
                ?: return@runCatching null
            val componentLoaderField = componentFieldsByType[loaderInterface.name]?.singleOrNull()
                ?: return@runCatching null
            val repoField = loaderImpl.fields
                .singleOrNull { !Modifier.isStatic(it.modifiers) }
                ?: return@runCatching null

            val repoCandidates = buildList {
                add(repoField.type)
                addAll(
                    dexKit.findClass {
                        matcher { addInterface(repoField.typeName) }
                    },
                )
                repliedPostsLoaderMethod.invokes.mapNotNullTo(this) { it.declaredClass }
            }.distinctBy { it.descriptor }

            val flowMethod = repoCandidates.flatMap { candidate ->
                candidate.methods.filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.paramTypeNames == listOf(postIdClass.name, "boolean") &&
                        method.returnTypeName != "void"
                }
            }.distinctBy { it.descriptor }.singleOrNull() ?: return@runCatching null

            val postIdCtor = postIdClass.methods
                .singleOrNull { it.isConstructor && it.paramTypeNames == listOf("long") }
                ?: return@runCatching null

            val flowReturnClass = flowMethod.returnType ?: return@runCatching null
            val flowInterfaces = collectSuperInterfaces(flowReturnClass)
            val flowCollectMethod = flowInterfaces.flatMap { flowInterface ->
                val abstractMethods = flowInterface.methods.filter { Modifier.isAbstract(it.modifiers) }
                if (abstractMethods.size != 1) return@flatMap emptyList()
                val candidate = abstractMethods.single()
                if (candidate.paramCount != 2 ||
                    candidate.paramTypeNames[1] != "kotlin.coroutines.Continuation" ||
                    candidate.returnTypeName != "java.lang.Object"
                ) {
                    return@flatMap emptyList()
                }
                val collectorType = dexKit.getClassData(candidate.paramTypeNames[0])
                    ?: return@flatMap emptyList()
                val collectorAbstracts = collectorType.methods.filter { Modifier.isAbstract(it.modifiers) }
                val isFlowCollector = Modifier.isInterface(collectorType.modifiers) &&
                    collectorAbstracts.singleOrNull()?.let { emit ->
                        emit.paramTypeNames == listOf("java.lang.Object", "kotlin.coroutines.Continuation") &&
                            emit.returnTypeName == "java.lang.Object"
                    } == true
                if (isFlowCollector) listOf(candidate) else emptyList()
            }.distinctBy { it.descriptor }.singleOrNull() ?: return@runCatching null

            mapOf(
                "componentParentLoaderField" to componentLoaderField.descriptor,
                "loaderRepositoryField" to repoField.descriptor,
                "postRepositoryFlowMethod" to flowMethod.descriptor,
                "postIdConstructor" to postIdCtor.descriptor,
                "flowCollectMethod" to flowCollectMethod.descriptor,
            )
        }.getOrNull()

        private fun load(
            targets: Map<String, String>,
            classLoader: ClassLoader,
            context: HookContext,
        ): ShareSheetTargets {
            fun cls(key: String): Class<*> = DexClass(targets.getValue(key)).getInstance(classLoader)
            fun method(key: String): Method = DexMethod(targets.getValue(key))
                .getMethodInstance(classLoader)
                .apply { isAccessible = true }
            fun ctor(key: String): Constructor<*> = DexMethod(targets.getValue(key))
                .getConstructorInstance(classLoader)
                .apply { isAccessible = true }
            fun field(key: String): Field = DexField(targets.getValue(key))
                .getFieldInstance(classLoader)
                .apply { isAccessible = true }

            val shareSheetComponentClass = cls("shareSheetComponent")
            val screenshotInterfaceClass = cls("screenshotInterface")
            val shareSheetRootMethod = method("shareSheetRoot")
            val rootComponentParamIndex = shareSheetRootMethod.parameterTypes.indexOfFirst {
                it == shareSheetComponentClass
            }
            check(rootComponentParamIndex >= 0) { "XShareSheetComponent param not found in shareSheetRoot" }

            val shareSheetBarMethod = method("shareSheetBar")
            val barParams = shareSheetBarMethod.parameterTypes
            val appsListParamIndex = barParams.indexOfFirst { List::class.java.isAssignableFrom(it) }
            check(appsListParamIndex >= 0) { "External apps list param not found in shareSheetBar" }
            val screenshotParamIndex = barParams.indexOfFirst { it == screenshotInterfaceClass }
            check(screenshotParamIndex >= 0) { "Screenshot state param not found in shareSheetBar" }
            val composerParamIndex = barParams.indexOfFirst { it.name == COMPOSER_CLASS }
            check(composerParamIndex >= 0) { "Composer param not found in shareSheetBar" }

            val shareSheetOnEventMethod = method("shareSheetOnEvent")
            val externalAppInfoConstructor = ctor("externalAppInfoConstructor")
            val shareMethodTextConstant = checkNotNull(field("shareMethodTextField").get(null)) {
                "ShareMethod.Text constant is null"
            }
            val externalAppClickedEventClass = cls("externalAppClicked")
            val externalAppClickedAppField = field("externalAppClickedAppField")
            val backButtonEventInstance = checkNotNull(field("backButtonEventField").get(null)) {
                "BackButtonClicked singleton is null"
            }
            val componentPostField = field("componentPostField")

            val postModel = PostModelReflector(
                contextualPostClass = cls("contextualPost"),
                contextualCanonicalPostField = field("contextualCanonicalPostField"),
                contextualRePostedPostField = field("contextualRePostedPostField"),
                contextualQuotedPostField = field("contextualQuotedPostField"),
                contextualDisplayQuotedPostField = field("contextualDisplayQuotedPostField"),
                rePostedCanonicalPostField = field("rePostedCanonicalPostField"),
                canonicalPostClass = cls("canonicalPost"),
                postIdField = field("postIdField"),
                postIdValueField = field("postIdValueField"),
                postTextField = field("postTextField"),
                postTimestampField = field("postTimestampField"),
                postMediaField = field("postMediaField"),
                postEntityListField = field("postEntityListField"),
                postAuthorField = field("postAuthorField"),
                postRepliedPostIdField = field("postRepliedPostIdField"),
                postInlineActionsField = field("postInlineActionsField"),
                postDisplayRangeField = field("postDisplayRangeField"),
                postNoteField = field("postNoteField"),
                postStatusUrlMethod = method("postStatusUrlMethod"),
                minimalUserClass = cls("minimalUser"),
                minimalUserNameField = field("minimalUserNameField"),
                minimalUserScreenNameField = field("minimalUserScreenNameField"),
                minimalUserAvatarField = field("minimalUserAvatarField"),
                minimalUserVerifiedField = field("minimalUserVerifiedField"),
                minimalUserShapeField = field("minimalUserShapeField"),
                profileUserClass = cls("profileUser"),
                profileUserNameField = field("profileUserNameField"),
                profileUserScreenNameField = field("profileUserScreenNameField"),
                profileUserAvatarField = field("profileUserAvatarField"),
                profileUserVerifiedField = field("profileUserVerifiedField"),
                profileUserShapeField = field("profileUserShapeField"),
                noteResultField = field("noteResultField"),
                notePostClass = cls("notePost"),
                noteTextField = field("noteTextField"),
                displayRangeStartField = field("displayRangeStartField"),
                displayRangeEndField = field("displayRangeEndField"),
                entityListUrlsField = field("entityListUrlsField"),
                urlEntityClass = cls("urlEntity"),
                urlEntityUrlField = field("urlEntityUrlField"),
                urlEntityDisplayUrlField = field("urlEntityDisplayUrlField"),
                inlineActionEntryClass = cls("inlineActionEntry"),
                inlineActionTypeField = field("inlineActionTypeField"),
                inlineActionCountField = field("inlineActionCountField"),
                mediaBaseClass = cls("mediaBase"),
                mediaImageClass = cls("mediaImage"),
                mediaImageUrlField = field("mediaImageUrlField"),
                mediaImageAspectField = field("mediaImageAspectField"),
                mediaGifClass = cls("mediaGif"),
                mediaGifPreviewUrlField = field("mediaGifPreviewUrlField"),
                mediaGifAspectField = field("mediaGifAspectField"),
                mediaVideoClass = cls("mediaVideo"),
                mediaVideoDurationField = field("mediaVideoDurationField"),
                mediaVideoPreviewImageField = field("mediaVideoPreviewImageField"),
                mediaVideoPreviewUrlField = field("mediaVideoPreviewUrlField"),
                mediaVideoAspectField = field("mediaVideoAspectField"),
                aspectRatioFloatMethod = method("aspectRatioFloatMethod"),
            )

            var componentTranslationLoaderField: Field? = null
            var translationCacheField: Field? = null
            var translationCacheLookupMethod: Method? = null
            var translatedPostTextField: Field? = null
            var translatedPostEntityListField: Field? = null
            if ("translationCacheLookupMethod" in targets) {
                runCatching {
                    componentTranslationLoaderField = field("componentTranslationLoaderField")
                    translationCacheField = field("translationCacheField")
                    translationCacheLookupMethod = method("translationCacheLookupMethod")
                    translatedPostTextField = field("translatedPostTextField")
                    translatedPostEntityListField = field("translatedPostEntityListField")
                }.onFailure { throwable ->
                    context.xposed.logW(TAG, "Failed to hydrate optional translation cache targets", throwable)
                }
            } else {
                context.xposed.logW(TAG, "Optional translation cache targets missed during discovery")
            }

            val parentPostLoader = if ("postRepositoryFlowMethod" in targets) {
                runCatching {
                    val flowCollectMethod = method("flowCollectMethod")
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

                    ParentPostLoader(
                        componentLoaderField = field("componentParentLoaderField"),
                        loaderRepositoryField = field("loaderRepositoryField"),
                        postRepositoryFlowMethod = method("postRepositoryFlowMethod"),
                        postIdConstructor = ctor("postIdConstructor"),
                        flowCollectMethod = flowCollectMethod,
                        flowCollectorInterface = flowCollectMethod.parameterTypes[0],
                        continuationInterface = flowCollectMethod.parameterTypes[1],
                        emptyCoroutineContext = emptyContext,
                        hostUnit = hostUnit,
                        contextualPostClass = postModel.contextualPostClass,
                        repliedPostIdField = postModel.postRepliedPostIdField,
                    )
                }.onFailure { throwable ->
                    context.xposed.logW(TAG, "Failed to hydrate optional parent post loader targets", throwable)
                }.getOrNull()
            } else {
                context.xposed.logW(TAG, "Optional parent post loader targets missed during discovery")
                null
            }

            return ShareSheetTargets(
                shareSheetRootMethod = shareSheetRootMethod,
                rootComponentParamIndex = rootComponentParamIndex,
                shareSheetBarMethod = shareSheetBarMethod,
                appsListParamIndex = appsListParamIndex,
                screenshotParamIndex = screenshotParamIndex,
                composerParamIndex = composerParamIndex,
                shareSheetOnEventMethod = shareSheetOnEventMethod,
                externalAppInfoConstructor = externalAppInfoConstructor,
                shareMethodTextConstant = shareMethodTextConstant,
                externalAppClickedEventClass = externalAppClickedEventClass,
                externalAppClickedAppField = externalAppClickedAppField,
                backButtonEventInstance = backButtonEventInstance,
                componentPostField = componentPostField,
                componentTranslationLoaderField = componentTranslationLoaderField,
                translationCacheField = translationCacheField,
                translationCacheLookupMethod = translationCacheLookupMethod,
                translatedPostTextField = translatedPostTextField,
                translatedPostEntityListField = translatedPostEntityListField,
                parentPostLoader = parentPostLoader,
                postModel = postModel,
            )
        }

        private fun collectSuperInterfaces(root: ClassData): List<ClassData> {
            val result = LinkedHashMap<String, ClassData>()
            val queue = ArrayDeque<ClassData>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                current.superClass?.let(queue::add)
                for (iface in current.interfaces) {
                    if (result.putIfAbsent(iface.descriptor, iface) == null) {
                        queue.add(iface)
                    }
                }
            }
            if (Modifier.isInterface(root.modifiers)) {
                result.putIfAbsent(root.descriptor, root)
            }
            return result.values.toList()
        }

        private fun hasExternalAppInfoPrefix(params: List<String>): Boolean =
            params.size >= 5 &&
                params[0] == "java.lang.String" &&
                params[1] == "java.lang.String" &&
                params[2] == "java.lang.String" &&
                params[3] == "android.graphics.drawable.Drawable"

        private fun resolveEnumConstantField(enumClass: ClassData, constantName: String): FieldData {
            val staticFields = enumClass.fields.filter {
                Modifier.isStatic(it.modifiers) && it.typeName == enumClass.name
            }
            staticFields.firstOrNull { it.name == constantName }?.let { return it }

            val clinit = enumClass.methods.singleOrNull { it.isStaticInitializer }
                ?: error("Missing <clinit> on ${enumClass.name}")
            val constantIndex = clinit.usingStrings.indexOf(constantName)
            check(constantIndex >= 0) { "Enum constant string '$constantName' not found in ${enumClass.name}.<clinit>" }
            val writtenEnumFields = clinit.usingFields
                .filter {
                    it.usingType == FieldUsingType.Write &&
                        Modifier.isStatic(it.field.modifiers) &&
                        it.field.declaredClassName == enumClass.name &&
                        it.field.typeName == enumClass.name
                }
                .map { it.field }
                .distinctBy { it.descriptor }
            check(constantIndex < writtenEnumFields.size) {
                "Enum field write index $constantIndex out of bounds (${writtenEnumFields.size}) on ${enumClass.name}"
            }
            return writtenEnumFields[constantIndex]
        }
    }
}

/**
 * 解析 kotlinx.serialization 生成的 `$serializer`，按 `<clinit>` 注册的未混淆属性名顺序映射至混淆后的模型字段。
 */
private class SerializedModelInspection(
    val serialName: String,
    val clazz: ClassData,
    private val fieldsByPropertyName: Map<String, FieldData>,
) {
    fun field(propertyName: String): FieldData = checkNotNull(fieldsByPropertyName[propertyName]) {
        "Serialized property '$propertyName' not found on $serialName (${clazz.name}); available=${fieldsByPropertyName.keys}"
    }
}

private fun inspectSerializedModel(dexKit: DexKitBridge, serialName: String): SerializedModelInspection {
    val initMethod = dexKit.findMethod {
        matcher {
            anyOf {
                add { name("<clinit>") }
                add { name("<init>") }
            }
            usingEqStrings(serialName)
        }
    }.requireSingle("$serialName serializer init")
    val serializer = checkNotNull(initMethod.declaredClass) { "$serialName serializer class missing" }

    val deserialize = serializer.methods.filter {
        it.name == "deserialize" && it.paramTypeNames == listOf("kotlinx.serialization.encoding.Decoder")
    }.requireSingle("$serialName deserialize")

    val serialize = serializer.methods.filter {
        it.name == "serialize" &&
            it.paramTypeNames == listOf("kotlinx.serialization.encoding.Encoder", "java.lang.Object")
    }.requireSingle("$serialName serialize")

    val encodedOwners = buildSet {
        serialize.usingFields
            .filter { it.usingType == FieldUsingType.Read && !Modifier.isStatic(it.field.modifiers) }
            .mapTo(this) { it.field.declaredClassName }
        serialize.invokes
            .filter { Modifier.isStatic(it.modifiers) && it.paramCount >= 2 }
            .mapNotNullTo(this) { it.paramTypeNames.firstOrNull() }
    }

    val syntheticCtor = deserialize.invokes.filter {
        it.isConstructor &&
            (encodedOwners.isEmpty() || it.declaredClassName in encodedOwners) &&
            it.paramTypeNames.firstOrNull() == "int"
    }.requireSingle("$serialName synthetic serialization constructor")

    val modelClass = checkNotNull(syntheticCtor.declaredClass) { "$serialName model class missing" }

    val initStrings = initMethod.usingStrings
    val serialNameIndex = initStrings.indexOf(serialName)
    check(serialNameIndex >= 0) { "$serialName missing from serializer init strings" }
    val propertyNames = initStrings.subList(serialNameIndex + 1, initStrings.size)

    val writtenFields = syntheticCtor.usingFields
        .filter {
            it.usingType == FieldUsingType.Write &&
                it.field.declaredClassName == modelClass.name &&
                !Modifier.isStatic(it.field.modifiers)
        }
        .map { it.field }
        .distinctBy { it.descriptor }

    check(writtenFields.size >= propertyNames.size) {
        "$serialName (${modelClass.name}) synthetic ctor writes ${writtenFields.size} fields, expected >= ${propertyNames.size}"
    }

    val fieldMap = buildMap(propertyNames.size) {
        for (index in propertyNames.indices) {
            put(propertyNames[index], writtenFields[index])
        }
    }
    return SerializedModelInspection(
        serialName = serialName,
        clazz = modelClass,
        fieldsByPropertyName = fieldMap,
    )
}

/** 封装 ContextualPost / CanonicalPost / User / Media / InlineAction 等由 `$serializer` 属性名锚定的宿主模型反射入口。 */
internal class PostModelReflector(
    val contextualPostClass: Class<*>,
    val contextualCanonicalPostField: Field,
    val contextualRePostedPostField: Field,
    val contextualQuotedPostField: Field,
    val contextualDisplayQuotedPostField: Field,
    val rePostedCanonicalPostField: Field,
    val canonicalPostClass: Class<*>,
    val postIdField: Field,
    val postIdValueField: Field,
    val postTextField: Field,
    val postTimestampField: Field,
    val postMediaField: Field,
    val postEntityListField: Field,
    val postAuthorField: Field,
    val postRepliedPostIdField: Field,
    val postInlineActionsField: Field,
    val postDisplayRangeField: Field,
    val postNoteField: Field,
    val postStatusUrlMethod: Method,
    val minimalUserClass: Class<*>,
    val minimalUserNameField: Field,
    val minimalUserScreenNameField: Field,
    val minimalUserAvatarField: Field,
    val minimalUserVerifiedField: Field,
    val minimalUserShapeField: Field,
    val profileUserClass: Class<*>,
    val profileUserNameField: Field,
    val profileUserScreenNameField: Field,
    val profileUserAvatarField: Field,
    val profileUserVerifiedField: Field,
    val profileUserShapeField: Field,
    val noteResultField: Field,
    val notePostClass: Class<*>,
    val noteTextField: Field,
    val displayRangeStartField: Field,
    val displayRangeEndField: Field,
    val entityListUrlsField: Field,
    val urlEntityClass: Class<*>,
    val urlEntityUrlField: Field,
    val urlEntityDisplayUrlField: Field,
    val inlineActionEntryClass: Class<*>,
    val inlineActionTypeField: Field,
    val inlineActionCountField: Field,
    val mediaBaseClass: Class<*>,
    val mediaImageClass: Class<*>,
    val mediaImageUrlField: Field,
    val mediaImageAspectField: Field,
    val mediaGifClass: Class<*>,
    val mediaGifPreviewUrlField: Field,
    val mediaGifAspectField: Field,
    val mediaVideoClass: Class<*>,
    val mediaVideoDurationField: Field,
    val mediaVideoPreviewImageField: Field,
    val mediaVideoPreviewUrlField: Field,
    val mediaVideoAspectField: Field,
    val aspectRatioFloatMethod: Method,
)
