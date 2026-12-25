package io.github.mangi.lull.testing

import io.github.mangi.lull.core.HostComposeStateFactory
import io.github.mangi.lull.core.SerializedModelLocator
import io.github.mangi.lull.hook.ads.GoogleAdsHook
import io.github.mangi.lull.hook.ads.UrtTargetDiscovery
import io.github.mangi.lull.hook.media.VideoDownloadTargets
import io.github.mangi.lull.hook.premium.HomeUpgradeTargets
import io.github.mangi.lull.hook.premium.LocalPremiumTargets
import io.github.mangi.lull.hook.share.ShareSheetTargets
import io.github.mangi.lull.hook.translation.GrokTranslationTargets
import io.github.mangi.lull.hook.translation.TranslationStatusTarget
import io.github.mangi.lull.hook.ui.BottomTabsTargets
import io.github.mangi.lull.hook.ui.DrawerItemsTargets
import io.github.mangi.lull.hook.ui.SettingsRootTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.wrap.DexMethod

/**
 * Offline multi-APK DexKit regression harness across every X APK bundle under `references/apks/twitter/`.
 *
 * Scans `base.apk` + all `split_*.apk` `.dex` entries via `DexKitBridge.create(Array<ByteArray>)`,
 * validating `discover(dexKit)` descriptor contracts and `SerializedModelLocator` model/field resolution
 * without requiring an Android device or `ClassLoader`.
 */
class TwitterTargetDiscoveryRegressionTest {

    internal data class TargetDiscoveryContract(
        val name: String,
        val discover: (DexKitBridge) -> Map<String, String>,
        val requiredKeys: Set<String> = emptySet(),
        val verify: (versionTag: String, dexKit: DexKitBridge, targets: Map<String, String>) -> Unit = { _, _, _ -> },
    )

    companion object {
        /**
         * Registry of all target discovery contracts (including decoupled stage sub-contracts)
         * validated against every stored X APK version.
         */
        internal val TARGET_CONTRACTS: List<TargetDiscoveryContract> = listOf(
            TargetDiscoveryContract(
                name = "host-compose-state",
                discover = HostComposeStateFactory::discover,
                requiredKeys = setOf("mutableState", "policy", "constructor", "getter", "setter"),
                verify = { versionTag, _, targets ->
                    val ctor = DexMethod(targets.getValue("constructor"))
                    val getter = DexMethod(targets.getValue("getter"))
                    val setter = DexMethod(targets.getValue("setter"))
                    assertEquals("[$versionTag] state constructor owner", targets["mutableState"], ctor.className)
                    assertTrue("[$versionTag] constructor flag", ctor.isConstructor)
                    assertEquals("[$versionTag] constructor arity", 2, ctor.paramTypeNames.size)
                    assertEquals("[$versionTag] constructor value param", "java.lang.Object", ctor.paramTypeNames[0])
                    assertEquals("[$versionTag] getter params", emptyList<String>(), getter.paramTypeNames)
                    assertEquals("[$versionTag] getter return", "java.lang.Object", getter.returnTypeName)
                    assertEquals("[$versionTag] setter params", listOf("java.lang.Object"), setter.paramTypeNames)
                    assertEquals("[$versionTag] setter return", "void", setter.returnTypeName)
                },
            ),
            TargetDiscoveryContract(
                name = "urt",
                discover = UrtTargetDiscovery::discover,
                requiredKeys = setOf(
                    "timelineItem",
                    "post",
                    "rtbAd",
                    "user",
                    "trend",
                    "module",
                    "moduleItem",
                    "moduleItemItem",
                    "moduleItemIsDispensable",
                    "moduleItemConstructor",
                    "postPromotedMetadata",
                    "rtbAdPromotedMetadata",
                    "userPromotedMetadata",
                    "trendTimelineTrend",
                    "timelineTrendPromotedMetadata",
                    "clientEventInfoComponent",
                    "moduleInnerContent",
                    "moduleConstructor",
                    "moduleField0",
                    "timelineItemGetEntryId",
                    "timelineItemGetClientEventInfo",
                    "moduleItems",
                    "collector",
                ),
            ),
            TargetDiscoveryContract(
                name = "google-ads",
                discover = GoogleAdsHook::discover,
                requiredKeys = setOf("featureSwitch0"),
                verify = { versionTag, _, targets ->
                    assertTrue(
                        "[$versionTag/google-ads] expected NativeAdView defense targets",
                        "nativeAdViewCtor0" in targets || "nativeAdViewSuppress0" in targets,
                    )
                },
            ),
            TargetDiscoveryContract(
                name = "premium",
                discover = LocalPremiumTargets::discover,
                requiredKeys = setOf("featureSwitch0", "subscriptions"),
            ),
            TargetDiscoveryContract(
                name = "home-upgrade",
                discover = HomeUpgradeTargets::discover,
                requiredKeys = setOf("model"),
                verify = { versionTag, _, targets ->
                    assertTrue(
                        "[$versionTag/home-upgrade] expected Tier-1 Composable host or Tier-2 HomeTabbedState ctor",
                        "host" in targets || "stateConstructor" in targets,
                    )
                },
            ),
            TargetDiscoveryContract(
                name = "drawer-items",
                discover = DrawerItemsTargets::discover,
                requiredKeys = setOf("itemIdMapper", "drawerState", "drawerItemsMapper", "drawerComposables"),
            ),
            TargetDiscoveryContract(
                name = "drawer-items-mapper",
                discover = DrawerItemsTargets::discoverMapper,
                requiredKeys = setOf("itemIdMapper", "drawerState", "drawerItemsMapper"),
            ),
            TargetDiscoveryContract(
                name = "drawer-items-ui",
                discover = DrawerItemsTargets::discoverComposables,
                requiredKeys = setOf("itemIdMapper", "drawerState", "drawerComposables"),
            ),
            TargetDiscoveryContract(
                name = "settings-root",
                discover = SettingsRootTargets::discover,
                requiredKeys = setOf(
                    "rootRenderer",
                    "listRenderer",
                    "listState",
                    "stateCtor",
                    "stateFields",
                    "listSection",
                    "sectionCtor",
                    "sectionFields",
                    "listItem",
                    "itemCtor",
                    "itemTitleField",
                    "itemIconField",
                    "itemNavTargetField",
                    "literalCtor",
                    "iconCtor",
                    "navConfig",
                    "navConfigField",
                    "navArgs",
                    "navArgsField",
                    "navPremium",
                    "kSerializerClass",
                    "kSerializerDescriptorGetter",
                    "serialDescriptorNameGetter",
                    "unitField",
                ),
            ),
            TargetDiscoveryContract(
                name = "bottom-tabs",
                discover = BottomTabsTargets::discover,
                requiredKeys = setOf(
                    "badgesState",
                    "tabType",
                    "badgesCtor",
                    "badgesFields",
                    "tabDataField",
                    "glass",
                    "classic",
                ),
            ),
            TargetDiscoveryContract(
                name = "bottom-tabs-glass",
                discover = BottomTabsTargets::discoverGlass,
                requiredKeys = setOf("badgesState", "tabType", "badgesCtor", "badgesFields", "tabDataField", "glass"),
            ),
            TargetDiscoveryContract(
                name = "bottom-tabs-classic",
                discover = BottomTabsTargets::discoverClassic,
                requiredKeys = setOf("badgesState", "tabType", "badgesCtor", "badgesFields", "tabDataField", "classic"),
            ),
            TargetDiscoveryContract(
                name = "grok-translation",
                discover = GrokTranslationTargets::discover,
                requiredKeys = setOf(
                    "stateConstructor",
                    "completed",
                    "streaming",
                    "post",
                    "postConstructor",
                    "postText",
                    "postEntities",
                    "postPoll",
                    "completedConstructor",
                    "completedContent",
                    "completedSourceLanguage",
                    "streamingConstructor",
                    "streamingContent",
                    "noteResultField",
                    "noteTextField",
                    "regularTextGetter",
                    "notePostGetter",
                    "presenter0",
                    "presenterPostField0",
                ),
            ),
            TargetDiscoveryContract(
                name = "translation-status",
                discover = TranslationStatusTarget::discover,
                requiredKeys = setOf("state", "renderer"),
            ),
            TargetDiscoveryContract(
                name = "share-sheet",
                discover = ShareSheetTargets::discover,
                requiredKeys = setOf(
                    "shareSheetComponent",
                    "shareSheetRoot",
                    "shareSheetBar",
                    "screenshotInterface",
                    "shareSheetOnEvent",
                    "externalAppInfoConstructor",
                    "shareMethodTextField",
                    "externalAppClicked",
                    "externalAppClickedAppField",
                    "backButtonEventField",
                    "componentPostField",
                    "contextualPost",
                    "canonicalPost",
                    "postStatusUrlMethod",
                    "minimalUser",
                    "profileUser",
                    "notePost",
                    "urlEntity",
                    "inlineActionEntry",
                    "mediaBase",
                    "mediaImage",
                    "mediaGif",
                    "mediaVideo",
                    "aspectRatioFloatMethod",
                    "translationCacheLookupMethod",
                    "postRepositoryFlowMethod",
                    "flowCollectMethod",
                ),
            ),
            TargetDiscoveryContract(
                name = "video-download",
                discover = VideoDownloadTargets::discover,
                requiredKeys = setOf(
                    "videoIsDownloadable",
                    "gifIsDownloadable",
                    "contextualPost",
                    "postStatusUrlMethod",
                    "videoDownloadTrigger.0",
                    "fileDownloaderStart",
                ),
            ),
            TargetDiscoveryContract(
                name = "video-download-video-gate",
                discover = VideoDownloadTargets::discoverVideoGate,
                requiredKeys = setOf("videoIsDownloadable"),
            ),
            TargetDiscoveryContract(
                name = "video-download-gif-gate",
                discover = VideoDownloadTargets::discoverGifGate,
                requiredKeys = setOf("gifIsDownloadable"),
            ),
            TargetDiscoveryContract(
                name = "video-download-author",
                discover = VideoDownloadTargets::discoverAuthorTracker,
                requiredKeys = setOf("contextualPost", "postStatusUrlMethod", "videoDownloadTrigger.0"),
            ),
            TargetDiscoveryContract(
                name = "video-download-renamer",
                discover = VideoDownloadTargets::discoverFilenameRenamer,
                requiredKeys = setOf("fileDownloaderStart"),
            ),
        )

        /** All 24 `kotlinx.serialization` models anchored by Lull hooks. */
        private val SERIALIZED_MODELS: List<String> = listOf(
            "com.x.models.timelines.items.UrtTimelinePost",
            "com.x.models.timelines.items.UrtTimelineRtbImageAd",
            "com.x.models.timelines.items.UrtTimelineUser",
            "com.x.models.timelines.items.UrtTimelineTrend",
            "com.x.models.timelines.items.UrtTimelineModule",
            "com.x.models.timelines.items.UrtTimelineModuleItem",
            "com.x.models.TimelineTrend",
            "com.x.models.TimelinePromotedMetadata",
            "com.x.models.ClientEventInfo",
            "com.x.models.ContextualPost",
            "com.x.models.RePostedPost",
            "com.x.models.CanonicalPost",
            "com.x.models.MinimalUser",
            "com.x.models.ProfileUser",
            "com.x.models.InlineActionEntry",
            "com.x.models.MediaContent.MediaContentImage",
            "com.x.models.MediaContent.MediaContentGif",
            "com.x.models.MediaContent.MediaContentVideo",
            "com.x.models.notes.NotePost",
            "com.x.models.notes.NotePostResult.NotePost",
            "com.x.models.text.PostEntityList",
            "com.x.models.text.UrlEntity",
            "com.x.models.text.DisplayTextRange",
            "com.x.groktranslate.TranslatedPost",
        )

        /** Expected property -> Java type invariants verified via `findSerializedFieldMap` across X versions. */
        private val EXPECTED_MODEL_FIELD_TYPES: Map<String, Map<String, String?>> = mapOf(
            "com.x.models.timelines.items.UrtTimelineModule" to mapOf(
                "innerContent" to "java.util.List",
                "sortIndex" to "long",
                "entryId" to "java.lang.String",
                "clientEventInfo" to null,
            ),
            "com.x.models.ClientEventInfo" to mapOf(
                "component" to "java.lang.String",
                "element" to "java.lang.String",
            ),
            "com.x.models.CanonicalPost" to mapOf(
                "id" to null,
                "text" to "java.lang.String",
                "media" to null,
                "entityList" to null,
                "author" to null,
                "repliedPostId" to "java.lang.Long",
                "inlineActionEntry" to null,
                "displayTextRange" to null,
                "notePost" to null,
                "quotedStatusId" to null,
            ),
            "com.x.models.MediaContent.MediaContentVideo" to mapOf(
                "durationMillis" to "long",
                "previewImage" to null,
                "variants" to null,
                "isDownloadable" to "boolean",
                "previewUrl" to "java.lang.String",
            ),
            "com.x.models.MediaContent.MediaContentGif" to mapOf(
                "variants" to null,
                "isDownloadable" to "boolean",
            ),
            "com.x.models.InlineActionEntry" to mapOf(
                "actionType" to null,
                "count" to "java.lang.Long",
                "isEnabled" to "boolean",
            ),
            "com.x.models.text.UrlEntity" to mapOf(
                "displayUrl" to "java.lang.String",
                "expandedUrl" to "java.lang.String",
                "url" to "java.lang.String",
                "startIdx" to "int",
                "endIdx" to "int",
            ),
            "com.x.models.text.DisplayTextRange" to mapOf(
                "startIdx" to "int",
                "endIdx" to "int",
            ),
            "com.x.models.MinimalUser" to mapOf(
                "name" to "java.lang.String",
                "screenName" to "java.lang.String",
                "profileImageUrl" to "java.lang.String",
            ),
            "com.x.models.ProfileUser" to mapOf(
                "name" to "java.lang.String",
                "screenName" to "java.lang.String",
                "profileImageUrl" to "java.lang.String",
            ),
            "com.x.groktranslate.TranslatedPost" to mapOf(
                "text" to "java.lang.String",
                "entityList" to null,
                "poll" to "java.util.List",
            ),
        )
    }

    @Test
    fun `all registered target contracts and serialized models resolve across all stored X APKs`() {
        val versions = TwitterApkFixtures.assumeAvailableAndListVersions()
        for (version in versions) {
            TwitterApkFixtures.withMultiDexBridge(version) { dexKit, dexCount ->
                val splitNames = version.apkFiles.drop(1).map { it.name }
                println(
                    "Verifying ${version.versionTag}: dexes=$dexCount (base.apk + ${splitNames.size} splits)",
                )
                // Split APKs with dex (such as split_c2pa.apk) must be indexed alongside base.apk.
                if (version.apkFiles.any { it.name == "split_c2pa.apk" }) {
                    val c2paClasses = dexKit.findClass {
                        searchPackages("org.contentauth.c2pa")
                    }
                    assertTrue(
                        "[${version.versionTag}] expected split_c2pa.apk classes to be indexed in multi-DEX bridge",
                        c2paClasses.isNotEmpty(),
                    )
                }

                for (contract in TARGET_CONTRACTS) {
                    val startedNs = System.nanoTime()
                    val discovered = contract.discover(dexKit)
                    val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000
                    for (requiredKey in contract.requiredKeys) {
                        assertTrue(
                            "[${version.versionTag}/${contract.name}] missing required key '$requiredKey' in $discovered",
                            requiredKey in discovered,
                        )
                    }
                    TwitterApkFixtures.assertDiscoveredTargetsResolvable(
                        dexKit = dexKit,
                        versionTag = version.versionTag,
                        contractName = contract.name,
                        targets = discovered,
                    )
                    contract.verify(version.versionTag, dexKit, discovered)
                    println("  [OK] ${contract.name} (${discovered.size} keys, ${elapsedMs}ms): $discovered")
                }

                verifySerializedModels(version.versionTag, dexKit)
            }
        }
    }

    private fun verifySerializedModels(versionTag: String, dexKit: DexKitBridge) {
        val startedNs = System.nanoTime()
        for (serialName in SERIALIZED_MODELS) {
            val modelClass = SerializedModelLocator.find(dexKit, serialName)
            assertNotNull("[$versionTag] model class null for $serialName", dexKit.getClassData(modelClass.name))

            val deserializationCtor = SerializedModelLocator.findDeserializationConstructor(dexKit, serialName)
            assertEquals(
                "[$versionTag] deserialization ctor owner for $serialName",
                modelClass.name,
                deserializationCtor.declaredClassName,
            )

            val fieldMap = SerializedModelLocator.findSerializedFieldMap(dexKit, serialName)
            assertTrue("[$versionTag] empty serialized field map for $serialName", fieldMap.isNotEmpty())
            for ((propName, fieldData) in fieldMap) {
                assertNotNull(
                    "[$versionTag] field descriptor missing in dex for $serialName.$propName",
                    dexKit.getFieldData(fieldData.descriptor),
                )
            }

            EXPECTED_MODEL_FIELD_TYPES[serialName]?.forEach { (expectedProp, expectedType) ->
                val field = fieldMap[expectedProp]
                assertNotNull(
                    "[$versionTag] $serialName missing expected property '$expectedProp' in ${fieldMap.keys}",
                    field,
                )
                if (expectedType != null) {
                    assertEquals(
                        "[$versionTag] $serialName.$expectedProp unexpected field type",
                        expectedType,
                        field!!.typeName,
                    )
                }
            }
        }
        val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000
        println("  [OK] SerializedModelLocator (${SERIALIZED_MODELS.size} models + field maps, ${elapsedMs}ms)")
    }
}
