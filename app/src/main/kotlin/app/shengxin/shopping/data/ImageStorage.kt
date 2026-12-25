package app.shengxin.shopping.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class CropRect(val left: Int, val top: Int, val width: Int, val height: Int)

data class ImportedImage(
    val screenshotPath: String,
    val thumbnailPath: String?,
)

// 取截图上部居中的正方形作为清单项主图；竖图适当跳过顶部状态栏区域（约 12%）
fun computeTopCenterSquareCrop(width: Int, height: Int): CropRect {
    require(width > 0 && height > 0)
    val size = minOf(width, height)
    return if (height > width) {
        val idealTop = (height * 0.12f).toInt()
        val top = idealTop.coerceIn(0, (height - size).coerceAtLeast(0))
        CropRect(left = 0, top = top, width = size, height = size)
    } else {
        val left = ((width - size) / 2).coerceAtLeast(0)
        CropRect(left = left, top = 0, width = size, height = size)
    }
}

object ImageStorage {
    const val SCREENSHOTS_DIR = "screenshots"
    const val THUMBS_DIR = "thumbs"
    const val PACKAGING_DIR = "packaging"
    const val PRODUCT_MEDIA_DIR = "product_media"
    const val BRAND_ICONS_DIR = "brand_icons"
    const val CAMERA_CACHE_DIR = "camera"
    const val MAX_UPLOAD_MEDIA_BYTES = 1024 * 1024
    private val SAFE_ICON_NAME = Regex("^[a-z0-9-]+\\.png$")
    private val SAFE_PRODUCT_ID = Regex("^[a-zA-Z0-9_-]{1,160}$")

    suspend fun importSharedImage(context: Context, uri: Uri): ImportedImage? = withContext(Dispatchers.IO) {
        val shotsDir = File(context.filesDir, SCREENSHOTS_DIR).apply { mkdirs() }
        val thumbsDir = File(context.filesDir, THUMBS_DIR).apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val shotFile = File(shotsDir, "shot_$id.jpg")

        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(shotFile).use { output -> input.copyTo(output) }
                true
            } ?: false
        }.getOrDefault(false)
        if (!copied || !shotFile.exists() || shotFile.length() == 0L) return@withContext null

        val thumbPath = createSquareThumbnail(shotFile, thumbsDir, "thumb_$id.jpg", sizePx = 320)
        ImportedImage(screenshotPath = shotFile.absolutePath, thumbnailPath = thumbPath)
    }

    suspend fun importPackagingPhoto(context: Context, uri: Uri): ImportedImage? = withContext(Dispatchers.IO) {
        val pkgDir = File(context.filesDir, PACKAGING_DIR).apply { mkdirs() }
        val thumbsDir = File(context.filesDir, THUMBS_DIR).apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val tempFile = File(pkgDir, "raw_$id.tmp")
        val finalFile = File(pkgDir, "pkg_$id.jpg")

        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                true
            } ?: false
        }.getOrDefault(false)
        if (!copied || !tempFile.exists() || tempFile.length() == 0L) {
            runCatching { tempFile.delete() }
            return@withContext null
        }

        val savedPath = runCatching {
            val bitmap = decodeUprightBitmap(tempFile, maxDim = 2048) ?: return@runCatching null
            try {
                FileOutputStream(finalFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
            } finally {
                bitmap.recycle()
            }
            finalFile.absolutePath
        }.getOrNull()
        runCatching { tempFile.delete() }
        if (savedPath == null || !finalFile.exists() || finalFile.length() == 0L) {
            runCatching { finalFile.delete() }
            return@withContext null
        }

        val thumbPath = createSquareThumbnail(finalFile, thumbsDir, "pkg_thumb_$id.jpg", sizePx = 480)
        ImportedImage(screenshotPath = savedPath, thumbnailPath = thumbPath)
    }

    fun createCameraCaptureTarget(context: Context): Pair<Uri, File> {
        val dir = File(context.cacheDir, CAMERA_CACHE_DIR).apply { mkdirs() }
        val file = File(dir, "capture_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return uri to file
    }

    fun encodeProductPhotoJpeg(file: File): ByteArray? {
        if (!file.isFile || file.length() <= 0L) return null
        val bitmap = decodeUprightBitmap(file, maxDim = 1080) ?: return null
        return try {
            for (quality in listOf(86, 76, 66, 54, 42)) {
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                val bytes = out.toByteArray()
                if (bytes.isNotEmpty() && bytes.size <= MAX_UPLOAD_MEDIA_BYTES) {
                    return bytes
                }
            }
            null
        } finally {
            bitmap.recycle()
        }
    }

    fun saveDownloadedProductPhoto(context: Context, productId: String, bytes: ByteArray): String? {
        if (!SAFE_PRODUCT_ID.matches(productId) || bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val dir = File(context.applicationContext.filesDir, PRODUCT_MEDIA_DIR).apply { mkdirs() }
        val target = File(dir, "$productId.jpg")
        val temp = File(dir, "$productId.tmp")
        return runCatching {
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            target.absolutePath
        }.getOrNull()
    }

    fun brandIconFile(context: Context, fileName: String?): File? {
        if (fileName.isNullOrBlank() || !SAFE_ICON_NAME.matches(fileName)) return null
        val dir = File(context.applicationContext.cacheDir, BRAND_ICONS_DIR)
        return File(dir, fileName)
    }

    fun saveBrandIcon(context: Context, fileName: String, bytes: ByteArray): String? {
        val target = brandIconFile(context, fileName) ?: return null
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "$fileName.tmp")
        return runCatching {
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            target.absolutePath
        }.getOrNull()
    }

    private fun createSquareThumbnail(sourceFile: File, thumbsDir: File, fileName: String, sizePx: Int): String? =
        runCatching {
            val bitmap = decodeUprightBitmap(sourceFile, maxDim = 1440) ?: return@runCatching null
            val crop = computeTopCenterSquareCrop(bitmap.width, bitmap.height)
            val square = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width, crop.height)
            val scaled = Bitmap.createScaledBitmap(square, sizePx, sizePx, true)
            val thumbFile = File(thumbsDir, fileName)
            FileOutputStream(thumbFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 86, out)
            }
            if (scaled !== square) scaled.recycle()
            if (square !== bitmap) square.recycle()
            bitmap.recycle()
            thumbFile.absolutePath
        }.getOrNull()

    fun decodeUprightBitmap(file: File, maxDim: Int = 1080): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null

        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return raw
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }

    fun clearAllLocalMedia(context: Context) {
        val baseDir = context.applicationContext.filesDir
        clearMediaDirectory(File(baseDir, SCREENSHOTS_DIR))
        clearMediaDirectory(File(baseDir, THUMBS_DIR))
        clearMediaDirectory(File(baseDir, PACKAGING_DIR))
        clearMediaDirectory(File(baseDir, PRODUCT_MEDIA_DIR))
        clearMediaDirectory(File(context.applicationContext.cacheDir, CAMERA_CACHE_DIR))
    }

    fun clearMediaPaths(paths: Collection<String>) {
        if (paths.isEmpty()) return
        val managedDirs = setOf(SCREENSHOTS_DIR, THUMBS_DIR, PACKAGING_DIR, PRODUCT_MEDIA_DIR)
        val parentDirs = linkedSetOf<File>()
        for (rawPath in paths) {
            if (rawPath.isBlank()) continue
            val file = File(rawPath)
            val parent = file.parentFile ?: continue
            if (parent.name in managedDirs) {
                runCatching { if (file.isFile) file.delete() }
                parent.parentFile?.let { parentDirs.add(it) }
            }
        }
        for (baseDir in parentDirs) {
            for (dirName in managedDirs) {
                clearMediaDirectory(File(baseDir, dirName))
            }
        }
    }

    private fun clearMediaDirectory(dir: File) {
        if (!dir.exists() || !dir.isDirectory) return
        dir.listFiles().orEmpty().forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }
}
