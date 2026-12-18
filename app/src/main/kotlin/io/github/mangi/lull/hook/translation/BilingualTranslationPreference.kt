package io.github.mangi.lull.hook.translation

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.HostComposeState
import io.github.mangi.lull.core.HostComposeStateFactory
import java.util.concurrent.atomic.AtomicBoolean

object BilingualTranslationPreference {
    private const val PREFS_NAME = "lull_translation"
    private const val KEY_BILINGUAL_TRANSLATION_ENABLED = "bilingual_translation_enabled"

    @Volatile
    private var cachedEnabled: Boolean? = null

    @Volatile
    private var stateFactory: HostComposeStateFactory? = null

    @Volatile
    private var observableState: HostComposeState<Boolean>? = null

    private val configSynced = AtomicBoolean(false)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    internal fun bindStateFactory(factory: HostComposeStateFactory) {
        stateFactory = factory
    }

    internal fun attachConfigSync() {
        if (!configSynced.compareAndSet(false, true)) return
        LullHookConfig.addChangeListener { updated ->
            syncFromRemote(updated.bilingualTranslation)
        }
    }

    private fun syncFromRemote(enabled: Boolean) {
        cachedEnabled = enabled
        val appContext = currentApplication()
        if (appContext != null) {
            runCatching {
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_BILINGUAL_TRANSLATION_ENABLED, enabled)
                    .apply()
            }
        }
        val state = observableState ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching { state.set(enabled) }
        } else {
            mainHandler.post { runCatching { state.set(enabled) } }
        }
    }

    fun isEnabled(context: Context? = null): Boolean {
        val remoteDefault = LullHookConfig.state.bilingualTranslation
        val appContext = context?.applicationContext ?: currentApplication()
        if (appContext == null) return cachedEnabled ?: remoteDefault

        val enabled = runCatching {
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.contains(KEY_BILINGUAL_TRANSLATION_ENABLED)) {
                prefs.getBoolean(KEY_BILINGUAL_TRANSLATION_ENABLED, remoteDefault)
            } else {
                remoteDefault
            }
        }.getOrElse {
            cachedEnabled ?: remoteDefault
        }
        cachedEnabled = enabled
        val state = observableState ?: synchronized(this) {
            observableState ?: stateFactory?.create(enabled)?.also { observableState = it }
        }
        // get 会登记当前 Compose scope；setEnabled 改变值后，已显示的译文也会重新生成。
        return state?.get() ?: enabled
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        cachedEnabled = enabled
        observableState?.set(enabled)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_BILINGUAL_TRANSLATION_ENABLED, enabled)
            .apply()
    }

    internal fun currentApplication(): Context? = runCatching {
        Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null) as? Context
    }.getOrNull()
}
