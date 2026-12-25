package io.github.mangi.lull.settings

import android.content.SharedPreferences
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import io.github.mangi.lull.config.LullSettingsSchema
import io.github.mangi.lull.config.LullSettingsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean

data class LullSettingsUiState(
    val isServiceConnected: Boolean = false,
    val frameworkLabel: String? = null,
    val settings: LullSettingsState = LullSettingsState(),
)

/**
 * 模块进程内唯一持有 XposedService 与 RemotePreferences 的配置仓库。
 *
 * `XposedServiceHelper.registerListener` 整个进程仅允许调用一次，因此由单例统一管理生命周期。
 */
object LullSettingsRepository {
    private val registered = AtomicBoolean(false)

    @Volatile
    private var service: XposedService? = null

    @Volatile
    private var remotePrefs: SharedPreferences? = null

    private val _uiState = MutableStateFlow(LullSettingsUiState())
    val uiState: StateFlow<LullSettingsUiState> = _uiState.asStateFlow()

    fun ensureInitialized() {
        if (!registered.compareAndSet(false, true)) return
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(boundService: XposedService) {
                service = boundService
                val prefs = runCatching {
                    boundService.getRemotePreferences(LullSettingsSchema.GROUP_NAME)
                }.getOrNull()
                remotePrefs = prefs
                val loaded = prefs?.let {
                    runCatching { LullSettingsState.fromPreferences(it) }.getOrNull()
                } ?: LullSettingsState()
                _uiState.value = LullSettingsUiState(
                    isServiceConnected = prefs != null,
                    frameworkLabel = "${boundService.frameworkName} ${boundService.frameworkVersion}",
                    settings = loaded,
                )
            }

            override fun onServiceDied(deadService: XposedService) {
                if (service !== deadService) return
                service = null
                remotePrefs = null
                _uiState.update { it.copy(isServiceConnected = false) }
            }
        })
    }

    fun setTimelineAdFilter(enabled: Boolean) = updateBoolean(
        key = LullSettingsSchema.KEY_TIMELINE_AD_FILTER,
        value = enabled,
    ) { it.copy(timelineAdFilter = enabled) }

    fun setHideHomeUpgrade(enabled: Boolean) = updateBoolean(
        key = LullSettingsSchema.KEY_HIDE_HOME_UPGRADE,
        value = enabled,
    ) { it.copy(hideHomeUpgrade = enabled) }

    fun setLocalPremium(enabled: Boolean) = updateBoolean(
        key = LullSettingsSchema.KEY_LOCAL_PREMIUM,
        value = enabled,
    ) { it.copy(localPremium = enabled) }

    fun setForceGrokTranslation(enabled: Boolean) = updateBoolean(
        key = LullSettingsSchema.KEY_FORCE_GROK_TRANSLATION,
        value = enabled,
    ) { it.copy(forceGrokTranslation = enabled) }

    fun setBilingualTranslation(enabled: Boolean) = updateBoolean(
        key = LullSettingsSchema.KEY_BILINGUAL_TRANSLATION,
        value = enabled,
    ) { it.copy(bilingualTranslation = enabled) }

    fun setSharePostImage(enabled: Boolean) = updateBoolean(
        key = LullSettingsSchema.KEY_SHARE_POST_IMAGE,
        value = enabled,
    ) { it.copy(sharePostImage = enabled) }

    fun setUnlockVideoDownload(enabled: Boolean) = updateBoolean(
        key = LullSettingsSchema.KEY_UNLOCK_VIDEO_DOWNLOAD,
        value = enabled,
    ) { it.copy(unlockVideoDownload = enabled) }

    fun toggleHiddenDrawerItem(id: String, hide: Boolean) {
        if (id in LullSettingsSchema.PROTECTED_DRAWER_ITEMS) return
        updateStringSet(
            key = LullSettingsSchema.KEY_HIDDEN_DRAWER_ITEMS,
            current = _uiState.value.settings.hiddenDrawerItems,
            id = id,
            add = hide,
        ) { settings, next -> settings.copy(hiddenDrawerItems = next) }
    }

    fun clearHiddenDrawerItems() = clearStringSet(
        key = LullSettingsSchema.KEY_HIDDEN_DRAWER_ITEMS,
    ) { it.copy(hiddenDrawerItems = emptySet()) }

    fun toggleHiddenSettingsItem(id: String, hide: Boolean) {
        updateStringSet(
            key = LullSettingsSchema.KEY_HIDDEN_SETTINGS_ITEMS,
            current = _uiState.value.settings.hiddenSettingsItems,
            id = id,
            add = hide,
        ) { settings, next -> settings.copy(hiddenSettingsItems = next) }
    }

    fun clearHiddenSettingsItems() = clearStringSet(
        key = LullSettingsSchema.KEY_HIDDEN_SETTINGS_ITEMS,
    ) { it.copy(hiddenSettingsItems = emptySet()) }

    fun toggleHiddenBottomTab(id: String, hide: Boolean) {
        if (id in LullSettingsSchema.PROTECTED_BOTTOM_TABS) return
        updateStringSet(
            key = LullSettingsSchema.KEY_HIDDEN_BOTTOM_TABS,
            current = _uiState.value.settings.hiddenBottomTabs,
            id = id,
            add = hide,
        ) { settings, next -> settings.copy(hiddenBottomTabs = next) }
    }

    fun clearHiddenBottomTabs() = clearStringSet(
        key = LullSettingsSchema.KEY_HIDDEN_BOTTOM_TABS,
    ) { it.copy(hiddenBottomTabs = emptySet()) }

    private fun updateBoolean(
        key: String,
        value: Boolean,
        transform: (LullSettingsState) -> LullSettingsState,
    ) {
        val prefs = remotePrefs ?: return
        prefs.edit().putBoolean(key, value).apply()
        _uiState.update { it.copy(settings = transform(it.settings)) }
    }

    private fun updateStringSet(
        key: String,
        current: Set<String>,
        id: String,
        add: Boolean,
        transform: (LullSettingsState, Set<String>) -> LullSettingsState,
    ) {
        val prefs = remotePrefs ?: return
        val next = if (add) current + id else current - id
        prefs.edit().putStringSet(key, HashSet(next)).apply()
        _uiState.update { it.copy(settings = transform(it.settings, next)) }
    }

    private fun clearStringSet(
        key: String,
        transform: (LullSettingsState) -> LullSettingsState,
    ) {
        val prefs = remotePrefs ?: return
        prefs.edit().putStringSet(key, HashSet()).apply()
        _uiState.update { it.copy(settings = transform(it.settings)) }
    }
}
