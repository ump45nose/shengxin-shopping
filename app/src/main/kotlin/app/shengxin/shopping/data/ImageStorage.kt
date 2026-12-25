package app.shengxin.shopping.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

        val thumbPath = runCatching {
            val bitmap = decodeUprightBitmap(shotFile, maxDim = 1440) ?: return@runCatching null
            val crop = computeTopCenterSquareCrop(bitmap.width, bitmap.height)
            val square = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width, crop.height)
            val scaled = Bitmap.createScaledBitmap(square, 240, 240, true)
            val thumbFile = File(thumbsDir, "thumb_$id.jpg")
            FileOutputStream(thumbFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 86, out)
            }
            if (scaled !== square) scaled.recycle()
            if (square !== bitmap) square.recycle()
            bitmap.recycle()
            thumbFile.absolutePath
        }.getOrNull()

        ImportedImage(screenshotPath = shotFile.absolutePath, thumbnailPath = thumbPath)
    }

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
    }

    fun clearMediaPaths(paths: Collection<String>) {
        if (paths.isEmpty()) return
        val parentDirs = linkedSetOf<File>()
        for (rawPath in paths) {
            if (rawPath.isBlank()) continue
            val file = File(rawPath)
            val parent = file.parentFile ?: continue
            if (parent.name == SCREENSHOTS_DIR || parent.name == THUMBS_DIR) {
                runCatching { if (file.isFile) file.delete() }
                parent.parentFile?.let { parentDirs.add(it) }
            }
        }
        for (baseDir in parentDirs) {
            clearMediaDirectory(File(baseDir, SCREENSHOTS_DIR))
            clearMediaDirectory(File(baseDir, THUMBS_DIR))
        }
    }

    private fun clearMediaDirectory(dir: File) {
        if (!dir.exists() || !dir.isDirectory) return
        dir.listFiles().orEmpty().forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }
}
