package io.github.mangi.lull.core

import android.content.pm.ApplicationInfo
import io.github.libxposed.api.XposedInterface
import org.json.JSONObject
import org.luckypray.dexkit.DexKitBridge
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** 缓存只保存成员描述符；宿主 dex 或定位规则变化后必须重新发现。 */
private class HostTargetCache(
    private val applicationInfo: ApplicationInfo,
    private val xposed: XposedInterface,
    private val name: String,
    private val revision: Int,
) {
    private val file = File(applicationInfo.dataDir, "cache/lull/$name-targets.json")

    private val fingerprint: String by lazy {
        val paths = listOf(applicationInfo.sourceDir) + applicationInfo.splitSourceDirs.orEmpty()
        val identity = buildString {
            append("$name-rules-$revision\n")
            for (path in paths.sorted()) {
                append(path).append('\n')
                ZipFile(path).use { zip ->
                    zip.entries().asSequence().filter { it.name.endsWith(".dex") }
                        .sortedBy { it.name }.forEach { entry ->
                            append(entry.name).append(':').append(entry.size).append(':').append(entry.crc).append('\n')
                        }
                }
            }
        }
        MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    fun read(): Map<String, String>? {
        if (!file.isFile) return null
        return try {
            check(file.length() <= 64 * 1024) { "$name target cache exceeds size limit" }
            val json = JSONObject(file.readText())
            if (json.getString("fingerprint") != fingerprint) return null
            val targets = json.getJSONObject("targets")
            targets.keys().asSequence().associateWith { targets.getString(it) }
        } catch (exception: Exception) {
            xposed.logW(TAG, "Cannot read $name target cache, rescanning", exception)
            null
        }
    }

    fun write(targets: Map<String, String>) {
        var temporary: File? = null
        try {
            val directory = checkNotNull(file.parentFile)
            check(directory.isDirectory || directory.mkdirs()) { "Cannot create $name cache directory" }
            val json = JSONObject().put("fingerprint", fingerprint).put("targets", JSONObject(targets))
            temporary = File.createTempFile("$name-", ".tmp", directory)
            temporary.writeText(json.toString())
            check(temporary.renameTo(file)) { "Cannot replace $name target cache" }
        } catch (exception: Exception) {
            xposed.logW(TAG, "Cannot write $name target cache", exception)
        } finally {
            temporary?.delete()
        }
    }

    private companion object {
        const val TAG = "Lull/Targets"
    }
}

internal fun <T> resolveCachedTargets(
    context: HookContext,
    name: String,
    revision: Int,
    discover: (DexKitBridge) -> Map<String, String>,
    load: (Map<String, String>, ClassLoader) -> T,
): T {
    val tag = "Lull/Targets"
    val cache = context.applicationInfo?.let { HostTargetCache(it, context.xposed, name, revision) }
    cache?.read()?.let { targets ->
        try {
            return load(targets, context.classLoader).also {
                context.xposed.logI(tag, "Target cache hit: $name")
            }
        } catch (exception: Exception) {
            context.xposed.logW(tag, "Invalid target cache: $name, rescanning", exception)
        }
    }
    val dexKit = checkNotNull(context.dexKit) { "DexKit is required to discover $name targets" }
    val started = System.nanoTime()
    val targets = discover(dexKit)
    val result = load(targets, context.classLoader)
    cache?.write(targets)
    context.xposed.logI(tag, "Resolved $name targets in ${(System.nanoTime() - started) / 1_000_000}ms")
    return result
}
