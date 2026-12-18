package io.github.mangi.lull.share

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** 轻量异步图片拉取器，避免为了单页预览引入重型图片框架。 */
internal object ShareImageLoader {
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 12_000
    private const val MAX_IMAGE_BYTES = 16 * 1024 * 1024
    private const val MAX_BITMAP_EDGE = 2048

    suspend fun loadAll(payload: SharePostPayload): Map<String, Bitmap> = coroutineScope {
        val requests = LinkedHashMap<String, Boolean>()
        payload.authorAvatarUrl?.let { requests[it] = true }
        payload.media.forEach { requests[it.url] = false }
        payload.quotedPost?.authorAvatarUrl?.let { requests[it] = true }
        payload.quotedPost?.media?.forEach { requests[it.url] = false }
        for (parent in payload.parentPosts) {
            parent.authorAvatarUrl?.let { requests[it] = true }
            parent.media.forEach { requests[it.url] = false }
            parent.quotedPost?.authorAvatarUrl?.let { requests[it] = true }
            parent.quotedPost?.media?.forEach { requests[it.url] = false }
        }

        requests.entries.map { (url, isAvatar) ->
            async(Dispatchers.IO) {
                val bitmap = loadBitmap(url, isAvatar)
                if (bitmap != null) url to bitmap else null
            }
        }.awaitAll().filterNotNull().toMap()
    }

    private suspend fun loadBitmap(rawUrl: String, isAvatar: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        val candidates = if (isAvatar) {
            val highRes = rawUrl.replace("_normal.", "_400x400.")
            if (highRes != rawUrl) listOf(highRes, rawUrl) else listOf(rawUrl)
        } else {
            listOf(rawUrl)
        }
        for (candidate in candidates) {
            val decoded = fetchAndDecode(candidate)
            if (decoded != null) return@withContext decoded
        }
        null
    }

    private fun fetchAndDecode(urlString: String): Bitmap? = runCatching {
        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Lull")
        }
        try {
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_IMAGE_BYTES) return null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            decodeBounded(bytes)
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    private fun decodeBounded(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val longestEdge = maxOf(bounds.outWidth, bounds.outHeight)
        if (longestEdge <= 0) return null
        var sampleSize = 1
        while (longestEdge / sampleSize > MAX_BITMAP_EDGE) {
            sampleSize *= 2
        }
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
    }
}
