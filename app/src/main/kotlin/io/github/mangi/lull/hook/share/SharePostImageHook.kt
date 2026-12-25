package io.github.mangi.lull.hook.share

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstallResult
import io.github.mangi.lull.core.HookInstallScope
import io.github.mangi.lull.core.HostActivityTracker
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logE
import io.github.mangi.lull.core.logI
import io.github.mangi.lull.share.SharePostPayload
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap

/**
 * 在 X 帖子分享面板中新增独立的「分享图片」入口（保留官方「截图」不变）：
 * 1. 记录当前打开的 XShareSheetComponent；
 * 2. 在底部外部分享栏前置 Lull 的「分享图片」动作项；
 * 3. 点击时拦截外部跳转、关闭分享面板，提取帖子数据并以半透明预览页展示直角 X 风格卡片。
 */
object SharePostImageHook : TargetHook {
    private const val TAG = "Lull/SharePostImage"
    private const val MODULE_PACKAGE = "io.github.mangi.lull"
    private const val SHARE_ACTIVITY = "io.github.mangi.lull.share.SharePostActivity"
    private const val ACTION_ACTIVITY_ID = "share_post_image"
    private const val ENTRY_SIGNATURE = "packageName=$MODULE_PACKAGE, activityName=$ACTION_ACTIVITY_ID,"

    private val registered = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Method, Boolean>()))
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var activeShareComponent: WeakReference<Any>? = null

    override val name = "SharePostImage"
    override val expectedHooks = 4

    override fun install(context: HookContext): HookInstallResult {
        val scope = HookInstallScope(name, expectedHooks)
        val targets = ShareSheetTargets.resolve(context)

        scope.install("host activity tracker") {
            HostActivityTracker.ensureInstalled(context)
        }

        scope.install("share sheet root tracker") {
            val rootMethod = targets.shareSheetRootMethod
            val componentIndex = targets.rootComponentParamIndex
            if (rootMethod in registered) return@install
            context.xposed.hook(rootMethod).intercept { chain ->
                val component = chain.getArgs().getOrNull(componentIndex)
                if (component != null) {
                    activeShareComponent = WeakReference(component)
                }
                chain.proceed()
            }
            registered.add(rootMethod)
            context.xposed.logI(TAG, "Registered root tracker on ${rootMethod.declaringClass.name}.${rootMethod.name}")
        }

        scope.install("share sheet item injection") {
            val barMethod = targets.shareSheetBarMethod
            val listIndex = targets.appsListParamIndex
            val listParamType = barMethod.parameterTypes[listIndex]
            if (barMethod in registered) return@install
            context.xposed.hook(barMethod).intercept { chain ->
                LullHookConfig.observeRevision()
                if (!LullHookConfig.state.sharePostImage) return@intercept chain.proceed()

                val args = chain.getArgs().toTypedArray()
                // 仅在分享帖子（官方 screenshot 状态参数非空）时注入入口
                if (args.getOrNull(targets.screenshotParamIndex) == null) {
                    return@intercept chain.proceed()
                }
                if (!listParamType.isAssignableFrom(ArrayList::class.java)) {
                    return@intercept chain.proceed()
                }
                val originalList = args.getOrNull(listIndex) as? List<*> ?: return@intercept chain.proceed()
                if (originalList.any { it?.toString()?.contains(ENTRY_SIGNATURE) == true }) {
                    return@intercept chain.proceed()
                }

                val uiContext = HostActivityTracker.currentActivity() ?: HostActivityTracker.currentApplication()
                val injectedEntry = targets.createExternalAppInfo(
                    packageName = MODULE_PACKAGE,
                    activityName = ACTION_ACTIVITY_ID,
                    label = actionLabel(uiContext),
                    icon = ShareSheetIconDrawable(uiContext),
                )
                val updatedList = ArrayList<Any?>(originalList.size + 1)
                updatedList.add(injectedEntry)
                updatedList.addAll(originalList)
                args[listIndex] = updatedList
                for (index in targets.composerParamIndex + 1 until args.size) {
                    if (args[index] is Int) {
                        args[index] = 0
                    }
                }
                chain.proceed(args)
            }
            registered.add(barMethod)
            context.xposed.logI(TAG, "Registered bar injection on ${barMethod.declaringClass.name}.${barMethod.name}")
        }

        scope.install("share sheet click interceptor") {
            val onEventMethod = targets.shareSheetOnEventMethod
            if (onEventMethod in registered) return@install
            context.xposed.hook(onEventMethod).intercept { chain ->
                val event = chain.getArg(0)
                if (event != null && targets.externalAppClickedEventClass.isInstance(event)) {
                    val appInfo = runCatching { targets.externalAppClickedAppField.get(event) }.getOrNull()
                    if (appInfo?.toString()?.contains(ENTRY_SIGNATURE) == true) {
                        val component = chain.getThisObject() ?: activeShareComponent?.get()
                        if (component != null) {
                            handleShareImageClick(context, targets, component)
                        }
                        // 发送 BackButtonClicked 关闭 X 分享面板，阻止原外部应用跳转
                        return@intercept chain.proceed(arrayOf(targets.backButtonEventInstance))
                    }
                }
                chain.proceed()
            }
            registered.add(onEventMethod)
            context.xposed.logI(TAG, "Registered click interceptor on ${onEventMethod.declaringClass.name}.${onEventMethod.name}")
        }

        return scope.result()
    }

    private fun handleShareImageClick(
        context: HookContext,
        targets: ShareSheetTargets,
        component: Any,
    ) {
        if (!SharePostExtractor.hasParentPost(targets, component)) {
            val payload = runCatching { SharePostExtractor.extract(targets, component) }
                .onFailure { context.xposed.logE(TAG, "Failed to extract post payload", it) }
                .getOrNull() ?: return
            launchPreviewActivity(context, payload)
            return
        }

        // 回复帖需要在后台线程从 X 本地仓库读取父帖链，避免阻塞宿主主线程
        Thread {
            val payload = runCatching { SharePostExtractor.extract(targets, component) }
                .onFailure { context.xposed.logE(TAG, "Failed to extract reply post payload", it) }
                .getOrNull() ?: return@Thread
            mainHandler.post { launchPreviewActivity(context, payload) }
        }.apply {
            isDaemon = true
            name = "Lull-ShareExtract"
            start()
        }
    }

    private fun launchPreviewActivity(context: HookContext, payload: SharePostPayload) {
        runCatching {
            val hostActivity = HostActivityTracker.currentActivity()
            val targetContext: Context = hostActivity ?: HostActivityTracker.currentApplication() ?: return
            val intent = Intent().apply {
                this.component = ComponentName(MODULE_PACKAGE, SHARE_ACTIVITY)
                putExtra(SharePostPayload.EXTRA_PAYLOAD, payload.toJson())
                if (hostActivity == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            targetContext.startActivity(intent)
            context.xposed.logI(
                TAG,
                "Launched share image preview: postId=${payload.postId}, parents=${payload.parentPosts.size}, media=${payload.media.size}, quoted=${payload.quotedPost != null}, translated=${payload.translatedText != null}",
            )
        }.onFailure { throwable ->
            context.xposed.logE(TAG, "Failed to open share post image preview", throwable)
        }
    }

    private fun actionLabel(context: Context?): String {
        val locale = context?.resources?.configuration?.locales?.get(0) ?: Locale.getDefault()
        if (locale.language != Locale.CHINESE.language) return "Share card"
        return "分享卡片"
    }
}
