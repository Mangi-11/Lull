package io.github.mangi.lull.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.lull.BuildConfig
import io.github.mangi.lull.R
import io.github.mangi.lull.config.BottomTabHideOption
import io.github.mangi.lull.config.DrawerHideOption
import io.github.mangi.lull.config.SettingsHideOption

private const val GITHUB_URL = "https://github.com/Mangi-11/Lull"
private const val GITHUB_DISPLAY_LABEL = "Mangi-11/Lull"

enum class SettingsPage(val key: String) {
    ROOT("root"),
    DRAWER_ITEMS("drawer_items"),
    SETTINGS_ITEMS("settings_items"),
    BOTTOM_TABS("bottom_tabs"),
    ;

    companion object {
        fun fromKey(key: String?): SettingsPage = entries.firstOrNull { it.key == key } ?: ROOT
    }
}

@Composable
fun LullSettingsScreen(
    page: SettingsPage,
    uiState: LullSettingsUiState,
    onBack: () -> Unit,
    onOpenPage: (SettingsPage) -> Unit,
) {
    when (page) {
        SettingsPage.ROOT -> RootSettingsPage(
            uiState = uiState,
            onBack = onBack,
            onOpenPage = onOpenPage,
        )
        SettingsPage.DRAWER_ITEMS -> DrawerHidePage(
            uiState = uiState,
            onBack = onBack,
        )
        SettingsPage.SETTINGS_ITEMS -> SettingsHidePage(
            uiState = uiState,
            onBack = onBack,
        )
        SettingsPage.BOTTOM_TABS -> BottomTabsHidePage(
            uiState = uiState,
            onBack = onBack,
        )
    }
}

@Composable
private fun RootSettingsPage(
    uiState: LullSettingsUiState,
    onBack: () -> Unit,
    onOpenPage: (SettingsPage) -> Unit,
) {
    val palette = LocalSettingsPalette.current
    val context = LocalContext.current
    val settings = uiState.settings
    val editable = uiState.isServiceConnected

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        SettingsTopAppBar(
            title = stringResource(R.string.app_name),
            onBack = onBack,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding(),
        ) {
            if (!editable) {
                SettingsStatusBanner(
                    title = stringResource(R.string.settings_service_inactive_title),
                    body = stringResource(R.string.settings_service_inactive_body),
                )
            }

            SettingsSectionLabel(stringResource(R.string.settings_section_general))

            SettingsSwitchRow(
                icon = SettingsIcons.ShieldFilter,
                title = stringResource(R.string.settings_timeline_ad_filter_title),
                subtitle = stringResource(R.string.settings_timeline_ad_filter_subtitle),
                checked = settings.timelineAdFilter,
                enabled = editable,
                onCheckedChange = LullSettingsRepository::setTimelineAdFilter,
            )
            SettingsSwitchRow(
                icon = SettingsIcons.Sparkle,
                title = stringResource(R.string.settings_hide_home_upgrade_title),
                subtitle = stringResource(R.string.settings_hide_home_upgrade_subtitle),
                checked = settings.hideHomeUpgrade,
                enabled = editable,
                onCheckedChange = LullSettingsRepository::setHideHomeUpgrade,
            )
            SettingsSwitchRow(
                icon = SettingsIcons.VerifiedBadge,
                title = stringResource(R.string.settings_local_premium_title),
                subtitle = stringResource(R.string.settings_local_premium_subtitle),
                checked = settings.localPremium,
                enabled = editable,
                onCheckedChange = LullSettingsRepository::setLocalPremium,
            )
            SettingsSwitchRow(
                icon = SettingsIcons.Globe,
                title = stringResource(R.string.settings_force_grok_translation_title),
                subtitle = stringResource(R.string.settings_force_grok_translation_subtitle),
                checked = settings.forceGrokTranslation,
                enabled = editable,
                onCheckedChange = LullSettingsRepository::setForceGrokTranslation,
            )
            SettingsSwitchRow(
                icon = SettingsIcons.Translate,
                title = stringResource(R.string.settings_bilingual_translation_title),
                subtitle = stringResource(R.string.settings_bilingual_translation_subtitle),
                checked = settings.bilingualTranslation,
                enabled = editable,
                onCheckedChange = LullSettingsRepository::setBilingualTranslation,
            )
            SettingsSwitchRow(
                icon = SettingsIcons.ImageCard,
                title = stringResource(R.string.settings_share_post_image_title),
                subtitle = stringResource(R.string.settings_share_post_image_subtitle),
                checked = settings.sharePostImage,
                enabled = editable,
                onCheckedChange = LullSettingsRepository::setSharePostImage,
            )
            SettingsSwitchRow(
                icon = SettingsIcons.Download,
                title = stringResource(R.string.settings_unlock_video_download_title),
                subtitle = stringResource(R.string.settings_unlock_video_download_subtitle),
                checked = settings.unlockVideoDownload,
                enabled = editable,
                onCheckedChange = LullSettingsRepository::setUnlockVideoDownload,
            )

            SettingsHairlineDivider()
            SettingsSectionLabel(stringResource(R.string.settings_section_interface))

            SettingsNavigationRow(
                icon = SettingsIcons.Sidebar,
                title = stringResource(R.string.settings_hide_drawer_title),
                value = hiddenCountSummary(settings.hiddenDrawerItems.size),
                enabled = editable,
                onClick = { onOpenPage(SettingsPage.DRAWER_ITEMS) },
            )
            SettingsNavigationRow(
                icon = SettingsIcons.Sliders,
                title = stringResource(R.string.settings_hide_settings_title),
                value = hiddenCountSummary(settings.hiddenSettingsItems.size),
                enabled = editable,
                onClick = { onOpenPage(SettingsPage.SETTINGS_ITEMS) },
            )
            SettingsNavigationRow(
                icon = SettingsIcons.BottomBar,
                title = stringResource(R.string.settings_hide_bottom_tabs_title),
                value = hiddenCountSummary(settings.hiddenBottomTabs.size),
                enabled = editable,
                onClick = { onOpenPage(SettingsPage.BOTTOM_TABS) },
            )

            SettingsHairlineDivider()
            SettingsSectionLabel(stringResource(R.string.settings_section_about))

            SettingsNavigationRow(
                icon = SettingsIcons.CodeRepo,
                title = stringResource(R.string.settings_github_title),
                value = GITHUB_DISPLAY_LABEL,
                enabled = true,
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_URL)))
                    }
                },
            )

            Spacer(modifier = Modifier.height(28.dp))
            Text(
                text = uiState.frameworkLabel?.let { "Lull ${BuildConfig.VERSION_NAME} · $it" }
                    ?: "Lull ${BuildConfig.VERSION_NAME}",
                color = palette.secondaryText,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun DrawerHidePage(
    uiState: LullSettingsUiState,
    onBack: () -> Unit,
) {
    val hidden = uiState.settings.hiddenDrawerItems
    HideChecklistPage(
        title = stringResource(R.string.settings_hide_drawer_title),
        hint = stringResource(R.string.settings_hide_drawer_hint),
        hasSelections = hidden.isNotEmpty(),
        enabled = uiState.isServiceConnected,
        onBack = onBack,
        onReset = LullSettingsRepository::clearHiddenDrawerItems,
        items = DrawerHideOption.entries.map { option ->
            HideRowModel(
                id = option.id,
                icon = option.icon(),
                label = stringResource(option.labelRes()),
                checked = option.id in hidden,
            )
        },
        onToggle = LullSettingsRepository::toggleHiddenDrawerItem,
    )
}

@Composable
private fun SettingsHidePage(
    uiState: LullSettingsUiState,
    onBack: () -> Unit,
) {
    val hidden = uiState.settings.hiddenSettingsItems
    HideChecklistPage(
        title = stringResource(R.string.settings_hide_settings_title),
        hint = stringResource(R.string.settings_hide_settings_hint),
        hasSelections = hidden.isNotEmpty(),
        enabled = uiState.isServiceConnected,
        onBack = onBack,
        onReset = LullSettingsRepository::clearHiddenSettingsItems,
        items = SettingsHideOption.entries.map { option ->
            HideRowModel(
                id = option.id,
                icon = option.icon(),
                label = stringResource(option.labelRes()),
                checked = option.id in hidden,
            )
        },
        onToggle = LullSettingsRepository::toggleHiddenSettingsItem,
    )
}

@Composable
private fun BottomTabsHidePage(
    uiState: LullSettingsUiState,
    onBack: () -> Unit,
) {
    val hidden = uiState.settings.hiddenBottomTabs
    HideChecklistPage(
        title = stringResource(R.string.settings_hide_bottom_tabs_title),
        hint = stringResource(R.string.settings_hide_bottom_tabs_hint),
        hasSelections = hidden.isNotEmpty(),
        enabled = uiState.isServiceConnected,
        onBack = onBack,
        onReset = LullSettingsRepository::clearHiddenBottomTabs,
        items = BottomTabHideOption.entries.map { option ->
            HideRowModel(
                id = option.id,
                icon = option.icon(),
                label = stringResource(option.labelRes()),
                checked = option.id in hidden,
            )
        },
        onToggle = LullSettingsRepository::toggleHiddenBottomTab,
    )
}

private data class HideRowModel(
    val id: String,
    val icon: ImageVector,
    val label: String,
    val checked: Boolean,
)

@Composable
private fun HideChecklistPage(
    title: String,
    hint: String,
    hasSelections: Boolean,
    enabled: Boolean,
    onBack: () -> Unit,
    onReset: () -> Unit,
    items: List<HideRowModel>,
    onToggle: (String, Boolean) -> Unit,
) {
    val palette = LocalSettingsPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        SettingsTopAppBar(
            title = title,
            onBack = onBack,
            actionLabel = if (hasSelections && enabled) stringResource(R.string.settings_reset_all) else null,
            onActionClick = onReset,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding(),
        ) {
            Text(
                text = hint,
                color = palette.secondaryText,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            )
            for (item in items) {
                SettingsSwitchRow(
                    icon = item.icon,
                    title = item.label,
                    checked = item.checked,
                    enabled = enabled,
                    onCheckedChange = { checked -> onToggle(item.id, checked) },
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun hiddenCountSummary(count: Int): String = if (count == 0) {
    stringResource(R.string.settings_hidden_none)
} else {
    stringResource(R.string.settings_hidden_count, count)
}

private fun DrawerHideOption.labelRes(): Int = when (this) {
    DrawerHideOption.PREMIUM -> R.string.drawer_item_premium
    DrawerHideOption.MONEY -> R.string.drawer_item_money
    DrawerHideOption.CALLS -> R.string.drawer_item_calls
    DrawerHideOption.COMMUNITIES -> R.string.drawer_item_communities
    DrawerHideOption.HISTORY -> R.string.drawer_item_history
    DrawerHideOption.LISTS -> R.string.drawer_item_lists
    DrawerHideOption.SPACES -> R.string.drawer_item_spaces
    DrawerHideOption.CREATOR_STUDIO -> R.string.drawer_item_creator_studio
    DrawerHideOption.AUTOMATE_WORK -> R.string.drawer_item_automate_work
    DrawerHideOption.GROK -> R.string.drawer_item_grok
    DrawerHideOption.HELP_CENTER -> R.string.drawer_item_help_center
    DrawerHideOption.ARTICLES -> R.string.drawer_item_articles
    DrawerHideOption.MONETIZATION -> R.string.drawer_item_monetization
    DrawerHideOption.COMMUNITY_NOTES -> R.string.drawer_item_community_notes
    DrawerHideOption.BOOST -> R.string.drawer_item_boost
    DrawerHideOption.ANALYTICS -> R.string.drawer_item_analytics
    DrawerHideOption.SPORTS -> R.string.drawer_item_sports
    DrawerHideOption.OFFLINE_HUB -> R.string.drawer_item_offline_hub
}

private fun DrawerHideOption.icon(): ImageVector = when (this) {
    DrawerHideOption.PREMIUM -> SettingsIcons.VerifiedBadge
    DrawerHideOption.MONEY, DrawerHideOption.MONETIZATION -> SettingsIcons.Money
    DrawerHideOption.CALLS -> SettingsIcons.Phone
    DrawerHideOption.COMMUNITIES, DrawerHideOption.COMMUNITY_NOTES -> SettingsIcons.Group
    DrawerHideOption.HISTORY, DrawerHideOption.OFFLINE_HUB -> SettingsIcons.Bookmark
    DrawerHideOption.LISTS, DrawerHideOption.ARTICLES -> SettingsIcons.ListDoc
    DrawerHideOption.SPACES -> SettingsIcons.MicSpaces
    DrawerHideOption.CREATOR_STUDIO, DrawerHideOption.BOOST, DrawerHideOption.ANALYTICS -> SettingsIcons.Rocket
    DrawerHideOption.AUTOMATE_WORK -> SettingsIcons.Bot
    DrawerHideOption.GROK -> SettingsIcons.Grok
    DrawerHideOption.HELP_CENTER -> SettingsIcons.HelpCircle
    DrawerHideOption.SPORTS -> SettingsIcons.Sparkle
}

private fun SettingsHideOption.labelRes(): Int = when (this) {
    SettingsHideOption.ACCOUNT -> R.string.x_settings_item_account
    SettingsHideOption.SECURITY -> R.string.x_settings_item_security
    SettingsHideOption.PRIVACY -> R.string.x_settings_item_privacy
    SettingsHideOption.NOTIFICATIONS -> R.string.x_settings_item_notifications
    SettingsHideOption.SUBSCRIPTION -> R.string.x_settings_item_subscription
    SettingsHideOption.TIMELINE -> R.string.x_settings_item_timeline
    SettingsHideOption.CHAT -> R.string.x_settings_item_chat
    SettingsHideOption.MONEY -> R.string.x_settings_item_money
    SettingsHideOption.EXPLORE -> R.string.x_settings_item_explore
    SettingsHideOption.SPACES -> R.string.x_settings_item_spaces
    SettingsHideOption.ACCESSIBILITY -> R.string.x_settings_item_accessibility
    SettingsHideOption.APPEARANCE -> R.string.x_settings_item_appearance
    SettingsHideOption.LANGUAGES -> R.string.x_settings_item_languages
    SettingsHideOption.STORAGE_AND_DATA -> R.string.x_settings_item_storage_and_data
    SettingsHideOption.ADDITIONAL_RESOURCES -> R.string.x_settings_item_additional_resources
}

private fun SettingsHideOption.icon(): ImageVector = when (this) {
    SettingsHideOption.ACCOUNT -> SettingsIcons.Person
    SettingsHideOption.SECURITY -> SettingsIcons.Lock
    SettingsHideOption.PRIVACY -> SettingsIcons.ShieldFilter
    SettingsHideOption.NOTIFICATIONS -> SettingsIcons.Bell
    SettingsHideOption.SUBSCRIPTION -> SettingsIcons.VerifiedBadge
    SettingsHideOption.TIMELINE -> SettingsIcons.Timeline
    SettingsHideOption.CHAT -> SettingsIcons.Chat
    SettingsHideOption.MONEY -> SettingsIcons.Money
    SettingsHideOption.EXPLORE -> SettingsIcons.Search
    SettingsHideOption.SPACES -> SettingsIcons.MicSpaces
    SettingsHideOption.ACCESSIBILITY -> SettingsIcons.Accessibility
    SettingsHideOption.APPEARANCE -> SettingsIcons.Appearance
    SettingsHideOption.LANGUAGES -> SettingsIcons.Globe
    SettingsHideOption.STORAGE_AND_DATA -> SettingsIcons.Storage
    SettingsHideOption.ADDITIONAL_RESOURCES -> SettingsIcons.MoreDots
}

private fun BottomTabHideOption.labelRes(): Int = when (this) {
    BottomTabHideOption.EXPLORE -> R.string.bottom_tab_explore
    BottomTabHideOption.GROK -> R.string.bottom_tab_grok
    BottomTabHideOption.NOTIFICATIONS -> R.string.bottom_tab_notifications
    BottomTabHideOption.DM -> R.string.bottom_tab_dm
}

private fun BottomTabHideOption.icon(): ImageVector = when (this) {
    BottomTabHideOption.EXPLORE -> SettingsIcons.Search
    BottomTabHideOption.GROK -> SettingsIcons.Grok
    BottomTabHideOption.NOTIFICATIONS -> SettingsIcons.Bell
    BottomTabHideOption.DM -> SettingsIcons.Chat
}
