package app.shengxin.server

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.utils.io.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption.*
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream

internal val iconName = Regex("[a-z0-9-]+\\.png")
private val productId = Regex("[a-zA-Z0-9_-]{1,160}")
private const val maxBytes = 1024 * 1024

internal fun Path.photo(family: String, id: String?): Path {
    if (id == null || !productId.matches(id)) invalid()
    return resolve("media").resolve(family).resolve("$id.jpg")
}

internal suspend fun ApplicationCall.sendImage(file: Path, type: ContentType) {
    val bytes = withContext(Dispatchers.IO) {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw ApiError(404, "not_found", "图片不存在")
        Files.readAllBytes(file)
    }
    response.header(HttpHeaders.CacheControl, "private, no-store")
    respondBytes(bytes, type)
}

internal suspend fun ApplicationCall.savePhoto(file: Path) {
    if (!request.contentType().match(ContentType.Image.JPEG)) invalid()
    val bytes = receiveChannel().readRemaining(maxBytes + 1L).readByteArray()
    if (bytes.size > maxBytes) throw ApiError(413, "too_large", "图片不能超过 1 MB")
    withContext(Dispatchers.IO) {
        validateJpeg(bytes)
        Files.createDirectories(file.parent)
        val temp = Files.createTempFile(file.parent, "photo-", ".tmp")
        try {
            Files.write(temp, bytes)
            Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }
    respond(HttpStatusCode.NoContent)
}

private fun validateJpeg(bytes: ByteArray) {
    val reader = ImageIO.getImageReadersByFormatName("JPEG").next()
    try {
        MemoryCacheImageInputStream(bytes.inputStream()).use {
            reader.input = it
            // 解码前限制像素，避免小文件展开后耗尽容器内存。
            if (reader.getWidth(0).toLong() * reader.getHeight(0) > 16_000_000) invalid()
            reader.read(0, reader.defaultReadParam.apply { setSourceSubsampling(4, 4, 0, 0) })
        }
    } catch (_: IOException) {
        invalid()
    } finally {
        reader.dispose()
    }
}
