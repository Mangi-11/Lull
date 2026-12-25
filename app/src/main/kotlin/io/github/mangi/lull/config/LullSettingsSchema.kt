package io.github.mangi.lull.config

import android.content.SharedPreferences

/**
 * 模块设置页与宿主进程共享的配置契约。
 *
 * 所有键名和条目 ID 都与 X 的稳定业务标识对应，不依赖混淆短名或资源整数 ID。
 */
object LullSettingsSchema {
    const val GROUP_NAME = "lull_settings"

    const val KEY_TIMELINE_AD_FILTER = "timeline_ad_filter"
    const val KEY_HIDE_HOME_UPGRADE = "hide_home_upgrade"
    const val KEY_LOCAL_PREMIUM = "local_premium"
    const val KEY_FORCE_GROK_TRANSLATION = "force_grok_translation"
    const val KEY_BILINGUAL_TRANSLATION = "bilingual_translation"
    const val KEY_SHARE_POST_IMAGE = "share_post_image"
    const val KEY_UNLOCK_VIDEO_DOWNLOAD = "unlock_video_download"

    const val KEY_HIDDEN_DRAWER_ITEMS = "hidden_drawer_items"
    const val KEY_HIDDEN_SETTINGS_ITEMS = "hidden_settings_items"
    const val KEY_HIDDEN_BOTTOM_TABS = "hidden_bottom_tabs"

    /** 不允许隐藏的核心入口，避免用户锁死个人资料、设置页或首页。 */
    val PROTECTED_DRAWER_ITEMS = setOf("profile", "settings")
    val PROTECTED_BOTTOM_TABS = setOf("HOME")
}

data class LullSettingsState(
    val timelineAdFilter: Boolean = true,
    val hideHomeUpgrade: Boolean = true,
    val localPremium: Boolean = true,
    val forceGrokTranslation: Boolean = true,
    val bilingualTranslation: Boolean = true,
    val sharePostImage: Boolean = true,
    val unlockVideoDownload: Boolean = true,
    val hiddenDrawerItems: Set<String> = emptySet(),
    val hiddenSettingsItems: Set<String> = emptySet(),
    val hiddenBottomTabs: Set<String> = emptySet(),
) {
    companion object {
        fun fromPreferences(prefs: SharedPreferences): LullSettingsState = LullSettingsState(
            timelineAdFilter = prefs.getBoolean(LullSettingsSchema.KEY_TIMELINE_AD_FILTER, true),
            hideHomeUpgrade = prefs.getBoolean(LullSettingsSchema.KEY_HIDE_HOME_UPGRADE, true),
            localPremium = prefs.getBoolean(LullSettingsSchema.KEY_LOCAL_PREMIUM, true),
            forceGrokTranslation = prefs.getBoolean(LullSettingsSchema.KEY_FORCE_GROK_TRANSLATION, true),
            bilingualTranslation = prefs.getBoolean(LullSettingsSchema.KEY_BILINGUAL_TRANSLATION, true),
            sharePostImage = prefs.getBoolean(LullSettingsSchema.KEY_SHARE_POST_IMAGE, true),
            unlockVideoDownload = prefs.getBoolean(LullSettingsSchema.KEY_UNLOCK_VIDEO_DOWNLOAD, true),
            hiddenDrawerItems = prefs.getStringSet(LullSettingsSchema.KEY_HIDDEN_DRAWER_ITEMS, null)
                ?.toSet()?.minus(LullSettingsSchema.PROTECTED_DRAWER_ITEMS) ?: emptySet(),
            hiddenSettingsItems = prefs.getStringSet(LullSettingsSchema.KEY_HIDDEN_SETTINGS_ITEMS, null)
                ?.toSet() ?: emptySet(),
            hiddenBottomTabs = prefs.getStringSet(LullSettingsSchema.KEY_HIDDEN_BOTTOM_TABS, null)
                ?.toSet()?.minus(LullSettingsSchema.PROTECTED_BOTTOM_TABS) ?: emptySet(),
        )
    }
}

/** 侧边栏可隐藏选项（顺序与 X 侧边栏视觉顺序保持一致）。 */
enum class DrawerHideOption(val id: String) {
    PREMIUM("premium"),
    MONEY("money"),
    CALLS("calls"),
    COMMUNITIES("communities"),
    HISTORY("history"),
    LISTS("lists"),
    SPACES("spaces"),
    CREATOR_STUDIO("creator_studio"),
    AUTOMATE_WORK("grok_bot"),
    GROK("grok"),
    HELP_CENTER("help_center"),
    ARTICLES("articles"),
    MONETIZATION("monetization"),
    COMMUNITY_NOTES("community_notes"),
    BOOST("boost"),
    ANALYTICS("analytics"),
    SPORTS("sports"),
    OFFLINE_HUB("offline_hub"),
}

/** X 根设置页可隐藏选项（顺序与 X 设置页视觉顺序保持一致）。 */
enum class SettingsHideOption(val id: String) {
    ACCOUNT("account"),
    SECURITY("security"),
    PRIVACY("privacy"),
    NOTIFICATIONS("notifications"),
    SUBSCRIPTION("subscription"),
    TIMELINE("timeline"),
    CHAT("chat"),
    MONEY("money"),
    EXPLORE("explore"),
    SPACES("spaces"),
    ACCESSIBILITY("accessibility"),
    APPEARANCE("appearance"),
    LANGUAGES("languages"),
    STORAGE_AND_DATA("storage_and_data"),
    ADDITIONAL_RESOURCES("additional_resources"),
}

/** 底部导航栏可隐藏 Tab（始终保留首页 HOME）。 */
enum class BottomTabHideOption(val id: String) {
    EXPLORE("EXPLORE"),
    GROK("GROK"),
    NOTIFICATIONS("NOTIFICATIONS"),
    DM("DM"),
}
