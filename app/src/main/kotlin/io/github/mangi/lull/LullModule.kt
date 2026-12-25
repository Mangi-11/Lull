package io.github.mangi.lull

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.mangi.lull.config.LullHookConfig
import io.github.mangi.lull.core.DexKitRuntime
import io.github.mangi.lull.core.HookContext
import io.github.mangi.lull.core.HookInstaller
import io.github.mangi.lull.core.HostComposeStateFactory
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logI
import io.github.mangi.lull.core.logW
import io.github.mangi.lull.hook.ads.GoogleAdsHook
import io.github.mangi.lull.hook.ads.UrtTimelineItemFilterHook
import io.github.mangi.lull.hook.media.UnlockVideoDownloadHook
import io.github.mangi.lull.hook.premium.HideHomeUpgradeButtonHook
import io.github.mangi.lull.hook.premium.LocalPremiumHook
import io.github.mangi.lull.hook.share.SharePostImageHook
import io.github.mangi.lull.hook.translation.BilingualTranslationHook
import io.github.mangi.lull.hook.translation.BilingualTranslationStatusHook
import io.github.mangi.lull.hook.ui.HideBottomTabsHook
import io.github.mangi.lull.hook.ui.HideDrawerItemsHook
import io.github.mangi.lull.hook.ui.SettingsRootHook

class LullModule : XposedModule() {
    companion object {
        private const val TAG = "Lull"
        private const val TARGET_PACKAGE = "com.twitter.android"

        private val TARGET_HOOKS: List<TargetHook> = listOf(
            UrtTimelineItemFilterHook,
            GoogleAdsHook,
            LocalPremiumHook,
            HideHomeUpgradeButtonHook,
            HideDrawerItemsHook,
            SettingsRootHook,
            HideBottomTabsHook,
            BilingualTranslationHook,
            BilingualTranslationStatusHook,
            SharePostImageHook,
            UnlockVideoDownloadHook,
        )
    }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        logI(
            TAG,
            "onModuleLoaded: ${param.processName}, framework: $frameworkName($frameworkVersionCode), API $apiVersion",
        )
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName != TARGET_PACKAGE) return
        logI(TAG, "onPackageReady: ${param.packageName}")
        LullHookConfig.attach(this)
        HookContext(
            xposed = this,
            classLoader = param.classLoader,
            applicationInfo = param.applicationInfo,
            dexKitLoader = {
                DexKitRuntime.open(
                    classLoader = param.classLoader,
                    apkPath = param.applicationInfo.sourceDir,
                    xposed = this,
                )
            },
        ).use { context ->
            runCatching { HostComposeStateFactory.resolve(context) }
                .onSuccess { LullHookConfig.bindStateFactory(it) }
                .onFailure { logW(TAG, "Host Compose state unavailable; live UI refresh disabled", it) }
            HookInstaller.installAll(context, TARGET_HOOKS)
        }
    }
}
