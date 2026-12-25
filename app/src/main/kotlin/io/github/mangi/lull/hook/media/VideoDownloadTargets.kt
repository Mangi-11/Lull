package io.github.mangi.lull.hook.media

import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Map as JavaMap

internal class AuthorTrackerTarget(
    val triggerMethods: List<Method>,
    val contextualPostClass: Class<*>,
    val postStatusUrlMethod: Method,
)

internal class FilenameRenamerTarget(
    val fileDownloaderStart: Method,
    val urlParamIndex: Int,
    val mimeTypeParamIndex: Int,
    val fileNameParamIndex: Int,
    val isPrivateParamIndex: Int,
)

internal object VideoDownloadTargets {
    private const val CACHE_REVISION = 3
    private const val VIDEO_SERIAL_NAME = "com.x.models.MediaContent.MediaContentVideo"
    private const val GIF_SERIAL_NAME = "com.x.models.MediaContent.MediaContentGif"
    private const val CONTEXTUAL_POST_SERIAL_NAME = "com.x.models.ContextualPost"

    fun resolveVideoGate(context: HookContext): Method = resolveCachedTargets(
        context = context,
        name = "video-download-video-gate",
        revision = CACHE_REVISION,
        discover = ::discoverVideoGate,
        load = { targets, classLoader ->
            DexMethod(targets.getValue("videoIsDownloadable"))
                .getMethodInstance(classLoader)
                .apply { isAccessible = true }
        },
    )

    fun resolveGifGate(context: HookContext): Method = resolveCachedTargets(
        context = context,
        name = "video-download-gif-gate",
        revision = CACHE_REVISION,
        discover = ::discoverGifGate,
        load = { targets, classLoader ->
            DexMethod(targets.getValue("gifIsDownloadable"))
                .getMethodInstance(classLoader)
                .apply { isAccessible = true }
        },
    )

    fun resolveAuthorTracker(context: HookContext): AuthorTrackerTarget = resolveCachedTargets(
        context = context,
        name = "video-download-author",
        revision = CACHE_REVISION,
        discover = ::discoverAuthorTracker,
        load = ::loadAuthorTracker,
    )

    fun resolveFilenameRenamer(context: HookContext): FilenameRenamerTarget = resolveCachedTargets(
        context = context,
        name = "video-download-renamer",
        revision = CACHE_REVISION,
        discover = ::discoverFilenameRenamer,
        load = ::loadFilenameRenamer,
    )

    internal fun discover(dexKit: DexKitBridge): Map<String, String> = buildMap {
        putAll(discoverVideoGate(dexKit))
        putAll(discoverGifGate(dexKit))
        putAll(discoverAuthorTracker(dexKit))
        putAll(discoverFilenameRenamer(dexKit))
    }

    internal fun discoverVideoGate(dexKit: DexKitBridge): Map<String, String> = mapOf(
        "videoIsDownloadable" to findIsDownloadableGetter(dexKit, VIDEO_SERIAL_NAME).descriptor,
    )

    internal fun discoverGifGate(dexKit: DexKitBridge): Map<String, String> = mapOf(
        "gifIsDownloadable" to findIsDownloadableGetter(dexKit, GIF_SERIAL_NAME).descriptor,
    )

    internal fun discoverAuthorTracker(dexKit: DexKitBridge): Map<String, String> {
        val (contextualPost, _) = findSerializedModelFields(dexKit, CONTEXTUAL_POST_SERIAL_NAME)
        val triggers = dexKit.findMethod {
            matcher {
                usingEqStrings("subscriptions_watermarked_video_download_enabled")
            }
        }.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                contextualPost.name in method.paramTypeNames
        }.distinctBy { it.descriptor }
        check(triggers.isNotEmpty()) {
            "Video download trigger method taking ${contextualPost.name} not found"
        }

        val postInterfaces = contextualPost.interfaces.map { it.name }.toSet()
        val postStatusUrlMethod = dexKit.findMethod {
            matcher {
                paramCount(0)
                returnType("java.lang.String")
                usingStrings("https://x.com/unavailable/status/")
            }
        }.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                (method.declaredClassName == contextualPost.name || method.declaredClassName in postInterfaces)
        }.requireSingle("ContextualPost status URL getter")

        return buildMap {
            put("contextualPost", contextualPost.descriptor)
            put("postStatusUrlMethod", postStatusUrlMethod.descriptor)
            triggers.forEachIndexed { index, trigger ->
                put("videoDownloadTrigger.$index", trigger.descriptor)
            }
        }
    }

    internal fun discoverFilenameRenamer(dexKit: DexKitBridge): Map<String, String> {
        val downloaderStart = dexKit.findMethod {
            matcher {
                usingEqStrings("DownloadedFile")
                returnType("void")
            }
        }.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                "java.util.Map" in method.paramTypeNames &&
                method.paramTypeNames.count { it == "java.lang.String" } >= 3
        }.requireSingle("File downloader start method")

        return mapOf(
            "fileDownloaderStart" to downloaderStart.descriptor,
        )
    }

    private fun loadAuthorTracker(
        targets: Map<String, String>,
        classLoader: ClassLoader,
    ): AuthorTrackerTarget {
        val contextualPostClass = DexClass(targets.getValue("contextualPost")).getInstance(classLoader)
        val postStatusUrlMethod = DexMethod(targets.getValue("postStatusUrlMethod"))
            .getMethodInstance(classLoader)
            .apply { isAccessible = true }
        val triggerMethods = targets.entries
            .filter { it.key == "videoDownloadTrigger" || it.key.startsWith("videoDownloadTrigger.") }
            .sortedBy { it.key }
            .map { (_, descriptor) ->
                DexMethod(descriptor).getMethodInstance(classLoader).apply { isAccessible = true }
            }
        check(triggerMethods.isNotEmpty()) { "No videoDownloadTrigger methods in cache" }
        return AuthorTrackerTarget(
            triggerMethods = triggerMethods,
            contextualPostClass = contextualPostClass,
            postStatusUrlMethod = postStatusUrlMethod,
        )
    }

    private fun loadFilenameRenamer(
        targets: Map<String, String>,
        classLoader: ClassLoader,
    ): FilenameRenamerTarget {
        val method = DexMethod(targets.getValue("fileDownloaderStart"))
            .getMethodInstance(classLoader)
            .apply { isAccessible = true }
        val paramTypes = method.parameterTypes
        val headersIndex = paramTypes.indexOfFirst { JavaMap::class.java.isAssignableFrom(it) }
        check(headersIndex >= 2) { "Headers Map parameter not found after url/mimeType in ${method.name}" }

        val stringBeforeMap = (0 until headersIndex).filter { paramTypes[it] == String::class.java }
        check(stringBeforeMap.size >= 2) {
            "Expected url and mimeType String params before Map in ${method.name}"
        }
        val fileNameIndex = (headersIndex + 1 until paramTypes.size)
            .firstOrNull { paramTypes[it] == String::class.java }
            ?: error("FileName String parameter not found after Map in ${method.name}")
        val isPrivateIndex = paramTypes.indexOfLast { it == Boolean::class.javaPrimitiveType }

        return FilenameRenamerTarget(
            fileDownloaderStart = method,
            urlParamIndex = stringBeforeMap[0],
            mimeTypeParamIndex = stringBeforeMap[1],
            fileNameParamIndex = fileNameIndex,
            isPrivateParamIndex = isPrivateIndex,
        )
    }

    private fun findIsDownloadableGetter(dexKit: DexKitBridge, serialName: String): MethodData {
        val (modelClass, fieldMap) = findSerializedModelFields(dexKit, serialName)
        val downloadableField = checkNotNull(fieldMap["isDownloadable"]) {
            "'isDownloadable' property not found on $serialName (${modelClass.name})"
        }
        return modelClass.methods.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.paramCount == 0 &&
                method.returnTypeName == "boolean" &&
                method.usingFields.singleOrNull()?.let {
                    it.usingType == FieldUsingType.Read && it.field.descriptor == downloadableField.descriptor
                } == true
        }.requireSingle("$serialName isDownloadable getter")
    }

    private fun findSerializedModelFields(
        dexKit: DexKitBridge,
        serialName: String,
    ): Pair<ClassData, Map<String, FieldData>> {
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
        val serialIdx = initStrings.indexOf(serialName)
        check(serialIdx >= 0) { "$serialName missing from serializer init strings" }
        val propertyNames = initStrings.subList(serialIdx + 1, initStrings.size)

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

        val fields = buildMap(propertyNames.size) {
            for (index in propertyNames.indices) {
                put(propertyNames[index], writtenFields[index])
            }
        }
        return modelClass to fields
    }
}
