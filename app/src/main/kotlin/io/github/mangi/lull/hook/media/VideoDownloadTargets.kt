package io.github.mangi.lull.hook.media

import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.SerializedModelLocator
import io.github.mangi.lull.core.requireSingle
import io.github.mangi.lull.core.resolveCachedTargets
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class VideoDownloadTargets(
    val videoIsDownloadable: Method,
    val gifIsDownloadable: Method,
    val videoDownloadTrigger: Method,
    val fileDownloaderStart: Method,
    val postUrlGetter: Method,
) {
    companion object {
        private const val CACHE_NAME = "video-download"
        private const val CACHE_REVISION = 2

        fun resolve(context: HookContext): VideoDownloadTargets = resolveCachedTargets(
            context = context,
            name = CACHE_NAME,
            revision = CACHE_REVISION,
            discover = ::discover,
            load = ::load,
        )

        private fun discover(dexKit: DexKitBridge): Map<String, String> {
            val videoClass = SerializedModelLocator.find(dexKit, "com.x.models.MediaContent.MediaContentVideo")
            val gifClass = SerializedModelLocator.find(dexKit, "com.x.models.MediaContent.MediaContentGif")
            val contextualPost = SerializedModelLocator.find(dexKit, "com.x.models.ContextualPost")

            val triggerMethod = dexKit.findMethod {
                matcher {
                    usingEqStrings("subscriptions_watermarked_video_download_enabled")
                }
            }.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.paramTypeNames.size == 2 &&
                    method.paramTypeNames[1] == contextualPost.name
            }.requireSingle("Video download trigger method")

            val downloaderClass = dexKit.findMethod {
                matcher {
                    usingEqStrings("DownloadedFile")
                }
            }.mapNotNull { it.declaredClass }
                .distinct()
                .filter { candidate ->
                    candidate.methods.any { method ->
                        !Modifier.isStatic(method.modifiers) &&
                            method.returnTypeName == "void" &&
                            method.paramTypeNames.size == 7 &&
                            method.paramTypeNames[0] == "java.lang.String" &&
                            method.paramTypeNames[1] == "java.lang.String" &&
                            method.paramTypeNames[2] == "java.util.Map" &&
                            method.paramTypeNames[3] == "java.lang.String" &&
                            method.paramTypeNames[4] == "java.lang.String" &&
                            method.paramTypeNames[6] == "boolean"
                    }
                }.requireSingle("File downloader class")

            val downloaderStart = downloaderClass.methods.filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnTypeName == "void" &&
                    method.paramTypeNames.size == 7 &&
                    method.paramTypeNames[0] == "java.lang.String" &&
                    method.paramTypeNames[1] == "java.lang.String" &&
                    method.paramTypeNames[2] == "java.util.Map" &&
                    method.paramTypeNames[3] == "java.lang.String" &&
                    method.paramTypeNames[4] == "java.lang.String" &&
                    method.paramTypeNames[6] == "boolean"
            }.requireSingle("File downloader start method")

            return mapOf(
                "videoClass" to videoClass.name,
                "gifClass" to gifClass.name,
                "contextualPost" to contextualPost.name,
                "triggerClass" to triggerMethod.declaredClassName,
                "triggerName" to triggerMethod.name,
                "triggerParams" to triggerMethod.paramTypeNames.joinToString(","),
                "downloaderClass" to downloaderClass.name,
                "downloaderStartName" to downloaderStart.name,
                "downloaderStartParams" to downloaderStart.paramTypeNames.joinToString(","),
            )
        }

        private fun load(targets: Map<String, String>, classLoader: ClassLoader): VideoDownloadTargets {
            val videoClass = classLoader.loadClass(targets.getValue("videoClass"))
            val gifClass = classLoader.loadClass(targets.getValue("gifClass"))
            val contextualPostClass = classLoader.loadClass(targets.getValue("contextualPost"))

            val sharedInterface = videoClass.interfaces
                .filter { it in gifClass.interfaces }
                .requireSingle("Shared video/gif media interface")

            val downloadableMethodName = sharedInterface.declaredMethods
                .filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.parameterCount == 0 &&
                        method.returnType == Boolean::class.javaPrimitiveType
                }
                .requireSingle("${sharedInterface.name} isDownloadable method")
                .name

            val videoMethod = videoClass.getDeclaredMethod(downloadableMethodName).apply { isAccessible = true }
            val gifMethod = gifClass.getDeclaredMethod(downloadableMethodName).apply { isAccessible = true }

            val triggerClass = classLoader.loadClass(targets.getValue("triggerClass"))
            val triggerParams = parseParamTypes(targets.getValue("triggerParams"), classLoader)
            val triggerMethod = triggerClass
                .getDeclaredMethod(targets.getValue("triggerName"), *triggerParams)
                .apply { isAccessible = true }

            val downloaderClass = classLoader.loadClass(targets.getValue("downloaderClass"))
            val downloaderParams = parseParamTypes(targets.getValue("downloaderStartParams"), classLoader)
            val downloaderStart = downloaderClass
                .getDeclaredMethod(targets.getValue("downloaderStartName"), *downloaderParams)
                .apply { isAccessible = true }

            val postUrlGetter = contextualPostClass.getMethod("getUrl").apply { isAccessible = true }

            return VideoDownloadTargets(
                videoIsDownloadable = videoMethod,
                gifIsDownloadable = gifMethod,
                videoDownloadTrigger = triggerMethod,
                fileDownloaderStart = downloaderStart,
                postUrlGetter = postUrlGetter,
            )
        }

        private fun parseParamTypes(encoded: String, classLoader: ClassLoader): Array<Class<*>> =
            encoded.split(',').map { typeName ->
                when (typeName) {
                    "boolean" -> Boolean::class.javaPrimitiveType!!
                    "int" -> Int::class.javaPrimitiveType!!
                    "long" -> Long::class.javaPrimitiveType!!
                    else -> classLoader.loadClass(typeName)
                }
            }.toTypedArray()
    }
}
