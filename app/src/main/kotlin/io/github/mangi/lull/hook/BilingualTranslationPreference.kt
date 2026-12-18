package io.github.mangi.lull.hook

import android.content.Context
import io.github.mangi.lull.hook.translation.HostBooleanState
import io.github.mangi.lull.hook.translation.HostBooleanStateFactory

object BilingualTranslationPreference {
    private const val PREFS_NAME = "lull_translation"
    private const val KEY_BILINGUAL_TRANSLATION_ENABLED = "bilingual_translation_enabled"

    @Volatile
    private var cachedEnabled: Boolean? = null

    @Volatile
    private var stateFactory: HostBooleanStateFactory? = null

    @Volatile
    private var observableState: HostBooleanState? = null

    internal fun bindStateFactory(factory: HostBooleanStateFactory) {
        stateFactory = factory
    }

    fun isEnabled(context: Context? = null): Boolean {
        val appContext = context?.applicationContext ?: currentApplication()
        if (appContext == null) return cachedEnabled ?: true

        val enabled = runCatching {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_BILINGUAL_TRANSLATION_ENABLED, true)
        }.getOrElse {
            cachedEnabled ?: true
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
