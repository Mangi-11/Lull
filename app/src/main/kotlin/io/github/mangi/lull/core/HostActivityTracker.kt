package io.github.mangi.lull.core

import android.app.Activity
import android.content.Context
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/** 统一追踪宿主当前前台 Activity，供多个需要同任务栈拉起模块页面的 Hook 复用。 */
internal object HostActivityTracker {
    private val installed = AtomicBoolean(false)

    @Volatile
    private var currentRef: WeakReference<Activity>? = null

    fun ensureInstalled(context: HookContext) {
        if (!installed.compareAndSet(false, true)) return
        val onResume = Activity::class.java.getDeclaredMethod("onResume")
        context.xposed.hook(onResume).intercept { chain ->
            (chain.getThisObject() as? Activity)?.let { currentRef = WeakReference(it) }
            chain.proceed()
        }
    }

    fun currentActivity(): Activity? =
        currentRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    fun currentApplication(): Context? = runCatching {
        Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null) as? Context
    }.getOrNull()
}
