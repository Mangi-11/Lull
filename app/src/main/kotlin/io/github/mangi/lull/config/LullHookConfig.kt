package io.github.mangi.lull.config

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import io.github.libxposed.api.XposedInterface
import io.github.mangi.lull.core.HostComposeState
import io.github.mangi.lull.core.HostComposeStateFactory
import io.github.mangi.lull.core.logI
import io.github.mangi.lull.core.logW
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * 宿主进程内的只读配置中心。
 *
 * 通过 libxposed RemotePreferences 实时接收设置页变更，并通过宿主 Snapshot State 通知 Compose 界面即时重组。
 */
object LullHookConfig {
    private const val TAG = "Lull/Config"

    @Volatile
    var state: LullSettingsState = LullSettingsState()
        private set

    @Volatile
    private var boundPrefs: SharedPreferences? = null

    @Volatile
    private var stateFactory: HostComposeStateFactory? = null

    @Volatile
    private var revisionState: HostComposeState<Int>? = null

    private val revisionCounter = AtomicInteger(0)
    private val listeners = CopyOnWriteArrayList<(LullSettingsState) -> Unit>()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        val updated = runCatching { LullSettingsState.fromPreferences(prefs) }.getOrNull() ?: return@OnSharedPreferenceChangeListener
        state = updated
        bumpRevision()
        for (listener in listeners) {
            runCatching { listener(updated) }
        }
        boundXposed?.logI(TAG, "Config updated (key=$key)")
    }

    @Volatile
    private var boundXposed: XposedInterface? = null

    fun attach(xposed: XposedInterface) {
        boundXposed = xposed
        if (boundPrefs != null) return
        val prefs = runCatching {
            xposed.getRemotePreferences(LullSettingsSchema.GROUP_NAME)
        }.onFailure { throwable ->
            xposed.logW(TAG, "RemotePreferences unavailable, using default config", throwable)
        }.getOrNull() ?: return

        synchronized(this) {
            if (boundPrefs != null) return
            boundPrefs = prefs
            state = runCatching { LullSettingsState.fromPreferences(prefs) }.getOrElse { LullSettingsState() }
            prefs.registerOnSharedPreferenceChangeListener(prefListener)
        }
        xposed.logI(TAG, "Attached RemotePreferences: $state")
    }

    internal fun bindStateFactory(factory: HostComposeStateFactory) {
        stateFactory = factory
    }

    fun addChangeListener(listener: (LullSettingsState) -> Unit) {
        listeners.addIfAbsent(listener)
    }

    /** 在宿主 Composable 内调用以订阅配置版本；配置更新后触发宿主界面即时重组。 */
    fun observeRevision(): Int {
        val current = revisionCounter.get()
        val observable = revisionState ?: synchronized(this) {
            revisionState ?: stateFactory?.create(current)?.also { revisionState = it }
        }
        return runCatching { observable?.get() }.getOrNull() ?: current
    }

    private fun bumpRevision() {
        val next = revisionCounter.incrementAndGet()
        val observable = revisionState ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching { observable.set(next) }
        } else {
            mainHandler.post { runCatching { observable.set(next) } }
        }
    }
}
