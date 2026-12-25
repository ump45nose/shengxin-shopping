package app.shengxin.shopping.sync

import android.content.Context
import app.shengxin.shopping.data.ImageStorage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

interface ProductMediaIo {
    fun encodeForUpload(localPath: String): ByteArray?
    fun saveDownloaded(productId: String, bytes: ByteArray): String?
    fun fileExists(localPath: String?): Boolean
}

class AndroidProductMediaIo(private val context: Context) : ProductMediaIo {
    private val appContext = context.applicationContext

    override fun encodeForUpload(localPath: String): ByteArray? =
        ImageStorage.encodeProductPhotoJpeg(File(localPath))

    override fun saveDownloaded(productId: String, bytes: ByteArray): String? =
        ImageStorage.saveDownloadedProductPhoto(appContext, productId, bytes)

    override fun fileExists(localPath: String?): Boolean =
        !localPath.isNullOrBlank() && File(localPath).isFile
}

class BrandIconCache(
    context: Context,
    private val apiClient: ShengxinApiClient,
    private val sessionStore: SessionStore,
    private val missingTtlMs: Long = 5 * 60_000L,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val appContext = context.applicationContext
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<String?>>()
    private val missingUntil = ConcurrentHashMap<String, Long>()

    fun peekCachedPath(fileName: String?): String? {
        val file = ImageStorage.brandIconFile(appContext, fileName) ?: return null
        return file.takeIf { it.isFile && it.length() > 0L }?.absolutePath
    }

    suspend fun getOrFetchPath(fileName: String?): String? {
        if (fileName.isNullOrBlank()) return null
        val targetFile = ImageStorage.brandIconFile(appContext, fileName) ?: return null
        if (targetFile.isFile && targetFile.length() > 0L) {
            return targetFile.absolutePath
        }
        val missingDeadline = missingUntil[fileName]
        if (missingDeadline != null && clock() < missingDeadline) {
            return null
        }

        val session = sessionStore.session.value
        if (session == null || !session.hasValidToken || session.family == null) {
            return null
        }

        val created = CompletableDeferred<String?>()
        val existing = inFlight.putIfAbsent(fileName, created)
        if (existing != null) {
            return existing.await()
        }

        return try {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = apiClient.downloadBrandIcon(
                        baseUrl = sessionStore.serverUrl.value,
                        token = session.token,
                        fileName = fileName,
                    )
                    if (bytes == null) {
                        missingUntil[fileName] = clock() + missingTtlMs
                        null
                    } else {
                        missingUntil.remove(fileName)
                        ImageStorage.saveBrandIcon(appContext, fileName, bytes)
                    }
                }.getOrNull()
            }
            created.complete(saved)
            saved
        } finally {
            inFlight.remove(fileName, created)
        }
    }

    fun clearMissingCache() {
        missingUntil.clear()
    }
}
