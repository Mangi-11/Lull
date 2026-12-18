package io.github.mangi.lull.share

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** 负责将渲染好的帖子卡片位图保存至相册或通过系统分享发出。 */
internal object ShareImageExporter {
    private const val GALLERY_SUBDIR = "Lull"
    private const val CACHE_SUBDIR = "shared_images"
    private const val MAX_CACHED_FILES = 6

    suspend fun saveToGallery(context: Context, bitmap: Bitmap, postId: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val fileName = buildFileName(postId)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(
                            MediaStore.Images.Media.RELATIVE_PATH,
                            "${Environment.DIRECTORY_PICTURES}/$GALLERY_SUBDIR",
                        )
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = checkNotNull(
                        resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values),
                    ) { "MediaStore insert returned null" }
                    try {
                        resolver.openOutputStream(uri)?.use { stream ->
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                                "Failed to encode PNG"
                            }
                        } ?: error("Cannot open MediaStore output stream")
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                        uri
                    } catch (throwable: Throwable) {
                        resolver.delete(uri, null, null)
                        throw throwable
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                    val dir = File(pictures, GALLERY_SUBDIR).apply { mkdirs() }
                    val file = File(dir, fileName)
                    FileOutputStream(file).use { stream ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                            "Failed to encode PNG"
                        }
                    }
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
                    Uri.fromFile(file)
                }
            }
        }

    suspend fun prepareShareIntent(
        context: Context,
        bitmap: Bitmap,
        postId: String,
        chooserTitle: String,
    ): Result<Intent> = withContext(Dispatchers.IO) {
        runCatching {
            val cacheDir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
            pruneOldCacheFiles(cacheDir)
            val file = File(cacheDir, buildFileName(postId))
            FileOutputStream(file).use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    "Failed to encode PNG"
                }
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("Lull post image", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Intent.createChooser(sendIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    private fun buildFileName(postId: String): String {
        val safeId = postId.filter { it.isLetterOrDigit() }.ifEmpty { "post" }
        return "Lull_${safeId}_${System.currentTimeMillis()}.png"
    }

    private fun pruneOldCacheFiles(dir: File) {
        val existing = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        existing.drop(MAX_CACHED_FILES).forEach { runCatching { it.delete() } }
    }
}
