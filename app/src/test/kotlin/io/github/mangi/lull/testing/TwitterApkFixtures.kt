package io.github.mangi.lull.testing

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.io.File
import java.util.zip.ZipFile

internal data class TwitterApkVersion(
    val versionTag: String,
    val directory: File,
    val apkFiles: List<File>,
)

internal object TwitterApkFixtures {
    private val defaultSharedReferences = File("/Users/mangi/AndroidStudioProjects/Lull/references")

    @Volatile
    private var nativeLoaded: Boolean? = null

    @Synchronized
    fun ensureDexKitNativeLoaded(): Boolean {
        nativeLoaded?.let { return it }
        val loaded = runCatching {
            System.loadLibrary("dexkit")
            true
        }.getOrElse {
            val libraryFileName = System.mapLibraryName("dexkit")
            val candidateDirs = listOfNotNull(
                System.getProperty("lull.dexkitNativeDir")?.takeIf { it.isNotBlank() }?.let(::File),
                File("references/tools/dexkit-2.3.1-macos-arm64"),
                File("../references/tools/dexkit-2.3.1-macos-arm64"),
                File(defaultSharedReferences, "tools/dexkit-2.3.1-macos-arm64"),
            )
            val dylib = candidateDirs
                .map { File(it, libraryFileName) }
                .firstOrNull { it.isFile }
            if (dylib != null) {
                runCatching {
                    System.load(dylib.absolutePath)
                    true
                }.getOrDefault(false)
            } else {
                false
            }
        }
        nativeLoaded = loaded
        return loaded
    }

    fun assumeAvailableAndListVersions(): List<TwitterApkVersion> {
        assumeTrue(
            "Skipping offline APK DexKit regression test: host libdexkit native library not found",
            ensureDexKitNativeLoaded(),
        )
        val apksRoot = listOfNotNull(
            System.getProperty("lull.twitterApksDir")?.takeIf { it.isNotBlank() }?.let(::File),
            File("references/apks/twitter"),
            File("../references/apks/twitter"),
            File(defaultSharedReferences, "apks/twitter"),
        ).firstOrNull { it.isDirectory }

        assumeTrue(
            "Skipping offline APK DexKit regression test: references/apks/twitter directory not found",
            apksRoot != null,
        )

        val versions = apksRoot!!.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedBy { it.name }
            ?.mapNotNull { versionDir ->
                val baseApk = File(versionDir, "base.apk")
                if (!baseApk.isFile) return@mapNotNull null
                val splitApks = versionDir.listFiles()
                    ?.filter { it.isFile && it.name.startsWith("split_") && it.name.endsWith(".apk") }
                    ?.sortedBy { it.name }
                    .orEmpty()
                TwitterApkVersion(
                    versionTag = versionDir.name,
                    directory = versionDir,
                    apkFiles = listOf(baseApk) + splitApks,
                )
            }
            .orEmpty()

        assumeTrue(
            "Skipping offline APK DexKit regression test: no X APK versions found under ${apksRoot.absolutePath}",
            versions.isNotEmpty(),
        )
        return versions
    }

    /**
     * Reads all `.dex` entries across `base.apk` + `split_*.apk` in deterministic order
     * (matching Android `PathClassLoader` + `HostTargetCache` multi-APK coverage).
     */
    fun <T> withMultiDexBridge(version: TwitterApkVersion, block: (DexKitBridge, Int) -> T): T {
        val dexEntries = ArrayList<ByteArray>(20)
        for (apk in version.apkFiles) {
            ZipFile(apk).use { zip ->
                val dexZipEntries = zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.endsWith(".dex") }
                    .sortedWith(compareBy({ dexIndexOrder(it.name) }, { it.name }))
                    .toList()
                for (entry in dexZipEntries) {
                    dexEntries += zip.getInputStream(entry).use { it.readBytes() }
                }
            }
        }
        check(dexEntries.isNotEmpty()) { "No .dex entries found in ${version.versionTag}" }
        return DexKitBridge.create(dexEntries.toTypedArray()).use { bridge ->
            assertTrue(
                "DexKitBridge failed to initialize for ${version.versionTag}",
                bridge.isValid && bridge.getDexNum() == dexEntries.size,
            )
            block(bridge, dexEntries.size)
        }
    }

    fun assertDiscoveredTargetsResolvable(
        dexKit: DexKitBridge,
        versionTag: String,
        contractName: String,
        targets: Map<String, String>,
    ) {
        assertTrue("[$versionTag/$contractName] discovered map must not be empty", targets.isNotEmpty())
        for ((key, rawValue) in targets) {
            assertTrue("[$versionTag/$contractName] blank value for key '$key'", rawValue.isNotBlank())
            val segments = if ('\n' in rawValue) {
                rawValue.lines().map { it.trim() }.filter { it.isNotEmpty() }
            } else if (',' in rawValue) {
                rawValue.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            } else {
                listOf(rawValue)
            }
            for (value in segments) {
                assertSingleTargetResolvable(dexKit, versionTag, contractName, key, value)
            }
        }
    }

    private fun assertSingleTargetResolvable(
        dexKit: DexKitBridge,
        versionTag: String,
        contractName: String,
        key: String,
        value: String,
    ) {
        val context = "[$versionTag/$contractName] key='$key' value='$value'"
        when {
            "->" in value && "(" in value -> {
                val parsed = DexMethod(value)
                if (!isPlatformClass(parsed.className)) {
                    assertNotNull("$context method descriptor missing in APK dex", dexKit.getMethodData(value))
                }
            }

            "->" in value && ":" in value -> {
                val parsed = DexField(value)
                if (!isPlatformClass(parsed.className)) {
                    assertNotNull("$context field descriptor missing in APK dex", dexKit.getFieldData(value))
                }
            }

            value.startsWith("L") && value.endsWith(";") -> {
                val parsed = DexClass(value)
                if (!isPlatformClass(parsed.typeName)) {
                    assertNotNull("$context class descriptor missing in APK dex", dexKit.getClassData(value))
                }
            }

            isScalarMetadata(value) -> Unit

            '.' in value -> {
                if (!isPlatformClass(value)) {
                    assertNotNull("$context class name missing in APK dex", dexKit.getClassData(value))
                }
            }
        }
    }

    private fun isScalarMetadata(value: String): Boolean =
        value == "true" || value == "false" || value.toLongOrNull() != null

    private fun isPlatformClass(className: String): Boolean =
        className.startsWith("android.") ||
            className.startsWith("java.") ||
            className.startsWith("javax.") ||
            className.startsWith("dalvik.")

    private fun dexIndexOrder(entryName: String): Int {
        if (entryName == "classes.dex") return 1
        val digits = entryName.removePrefix("classes").removeSuffix(".dex")
        return digits.toIntOrNull() ?: Int.MAX_VALUE
    }
}
