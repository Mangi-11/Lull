package io.github.mangi.lull.hook.media

import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import io.github.libxposed.api.XposedInterface
import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logD
import io.github.mangi.lull.core.logI
import java.lang.reflect.Method
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap

/**
 * 视频下载增强：
 * 1. 忽略作者的 allow_download_status 限制，统一放行 X 视频与 GIF 的下载入口；
 * 2. 自动将下载视频重命名为 `X_<handle>_<yyyyMMdd_HHmmss>.mp4`，便于在相册与文件管理器中识别。
 */
object UnlockVideoDownloadHook : TargetHook {
    private const val TAG = "Lull/VideoDownload"
    private val STATUS_URL_HANDLE_REGEX = Regex("""https?://(?:x|twitter)\.com/([^/]+)/status/\d+""")
    private val TIMESTAMP_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)

    private val registered = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))
    private val currentDownloadHandle = ThreadLocal<String?>()

    override val name = "UnlockVideoDownload"
    override val expectedHooks = 4

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)

        scope.install("video isDownloadable gate") {
            val videoGate = VideoDownloadTargets.resolveVideoGate(context)
            installGate(context.xposed, videoGate)
        }
        scope.install("gif isDownloadable gate") {
            val gifGate = VideoDownloadTargets.resolveGifGate(context)
            installGate(context.xposed, gifGate)
        }
        scope.install("video download author tracker") {
            val trackerTarget = VideoDownloadTargets.resolveAuthorTracker(context)
            installAuthorTracker(context.xposed, trackerTarget)
        }
        scope.install("video download filename renamer") {
            val renamerTarget = VideoDownloadTargets.resolveFilenameRenamer(context)
            installFilenameRenamer(context.xposed, renamerTarget)
        }

        return scope.result()
    }

    private fun installGate(xposed: XposedInterface, method: Method) {
        if (method in registered) return
        xposed.hook(method).intercept { chain ->
            if (LullHookConfig.state.unlockVideoDownload) {
                true
            } else {
                chain.proceed()
            }
        }
        registered.add(method)
        xposed.logI(TAG, "Registered download gate on ${method.declaringClass.name}.${method.name}")
    }

    private fun installAuthorTracker(xposed: XposedInterface, target: AuthorTrackerTarget) {
        for (trigger in target.triggerMethods) {
            if (trigger in registered) continue
            val postParamIndex = trigger.parameterTypes.indexOfFirst { it == target.contextualPostClass }
            xposed.hook(trigger).intercept { chain ->
                val args = chain.getArgs()
                val post = if (postParamIndex in args.indices) {
                    args[postParamIndex]
                } else {
                    args.firstOrNull { target.contextualPostClass.isInstance(it) }
                }
                val handle = post?.let { extractHandle(target.postStatusUrlMethod, it) }
                val previous = currentDownloadHandle.get()
                currentDownloadHandle.set(handle)
                try {
                    chain.proceed()
                } finally {
                    currentDownloadHandle.set(previous)
                }
            }
            registered.add(trigger)
            xposed.logI(TAG, "Registered author tracker on ${trigger.declaringClass.name}.${trigger.name}")
        }
    }

    private fun installFilenameRenamer(xposed: XposedInterface, target: FilenameRenamerTarget) {
        val downloaderStart = target.fileDownloaderStart
        if (downloaderStart in registered) return
        xposed.hook(downloaderStart).intercept { chain ->
            if (!LullHookConfig.state.unlockVideoDownload) return@intercept chain.proceed()

            val args = chain.getArgs().toTypedArray()
            val url = args.getOrNull(target.urlParamIndex) as? String ?: return@intercept chain.proceed()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                return@intercept chain.proceed()
            }
            val mimeType = args.getOrNull(target.mimeTypeParamIndex) as? String
            val existingFileName = args.getOrNull(target.fileNameParamIndex) as? String
            val isPrivate = if (target.isPrivateParamIndex >= 0) {
                args.getOrNull(target.isPrivateParamIndex) as? Boolean ?: false
            } else {
                false
            }

            if (!isPrivate && existingFileName.isNullOrBlank() && isVideoDownload(url, mimeType)) {
                val renamed = buildReadableFileName(
                    handle = currentDownloadHandle.get(),
                    url = url,
                    mimeType = mimeType,
                )
                args[target.fileNameParamIndex] = renamed
                xposed.logD(TAG, "Renamed video download to $renamed")
                return@intercept chain.proceed(args)
            }
            chain.proceed()
        }
        registered.add(downloaderStart)
        xposed.logI(TAG, "Registered filename renamer on ${downloaderStart.declaringClass.name}.${downloaderStart.name}")
    }

    private fun extractHandle(postUrlGetter: Method, post: Any): String? {
        val url = runCatching { postUrlGetter.invoke(post) as? String }.getOrNull() ?: return null
        val raw = STATUS_URL_HANDLE_REGEX.find(url)?.groupValues?.getOrNull(1) ?: return null
        if (raw == "unavailable") return null
        return raw.filter { it.isLetterOrDigit() || it == '_' }.takeIf { it.isNotEmpty() }
    }

    private fun isVideoDownload(url: String, mimeType: String?): Boolean {
        if (mimeType != null && mimeType.startsWith("video/", ignoreCase = true)) return true
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains("video.twimg.com") || lower.substringBefore('?').endsWith(".mp4")
    }

    private fun buildReadableFileName(handle: String?, url: String, mimeType: String?): String {
        val timestamp = TIMESTAMP_FORMATTER.format(LocalDateTime.now())
        val prefix = if (!handle.isNullOrBlank()) "X_${handle}" else "X_video"
        val ext = resolveExtension(url, mimeType)
        return "${prefix}_$timestamp.$ext"
    }

    private fun resolveExtension(url: String, mimeType: String?): String {
        val lastSegment = runCatching { url.toUri().lastPathSegment }.getOrNull().orEmpty()
        val fromPath = lastSegment.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (fromPath in setOf("mp4", "mov", "webm", "m4v", "gif")) return fromPath
        val fromMime = mimeType?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() }
        return fromMime ?: "mp4"
    }
}
