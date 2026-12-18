package io.github.mangi.lull

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.mangi.lull.core.DexKitRuntime
import io.github.mangi.lull.core.HookInstaller
import io.github.mangi.lull.core.TargetHook
import io.github.mangi.lull.core.logI
import io.github.mangi.lull.hook.BilingualTranslationHook
import io.github.mangi.lull.hook.BilingualTranslationSettingsHook
import io.github.mangi.lull.hook.BilingualTranslationStatusHook
import io.github.mangi.lull.hook.GoogleAdsHook
import io.github.mangi.lull.hook.HideHomeUpgradeButtonHook
import io.github.mangi.lull.hook.LocalPremiumHook
import io.github.mangi.lull.hook.UrtTimelineItemFilterHook

class LullModule : XposedModule() {
    companion object {
        private const val TAG = "Lull"
        private const val TARGET_PACKAGE = "com.twitter.android"

        private val TARGET_HOOKS: List<TargetHook> = listOf(
            UrtTimelineItemFilterHook,
            GoogleAdsHook,
            LocalPremiumHook,
            HideHomeUpgradeButtonHook,
            BilingualTranslationHook,
            BilingualTranslationStatusHook,
            BilingualTranslationSettingsHook,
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
        val dexKit = DexKitRuntime.open(param.applicationInfo.sourceDir, this)
        try {
            HookInstaller.installAll(this, param.classLoader, TARGET_HOOKS, dexKit, param.applicationInfo)
        } finally {
            dexKit?.close()
        }
    }
}
