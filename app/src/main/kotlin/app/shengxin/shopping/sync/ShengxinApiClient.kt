package app.shengxin.shopping.sync

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

data class HealthzResponse(
    val ok: Boolean,
    val version: String,
)

data class AuthResponse(
    val token: String,
    val user: UserInfo,
    val family: FamilyInfo?,
)

data class MeResponse(
    val user: UserInfo,
    val family: FamilyInfo?,
)

class ApiException(
    val httpCode: Int,
    val errorCode: String,
    override val message: String,
    val retryAfterSeconds: Long? = null,
    val remainingAttempts: Int? = null,
    val remainingToday: Int? = null,
) : Exception(message)

data class EvidenceLookupItemDto(
    val type: String,
    val number: String?,
    val excerpt: String?,
    val sourceLink: String?,
)

data class EvidenceLookupResponseDto(
    val items: List<EvidenceLookupItemDto>,
    val remainingToday: Int,
)

class NetworkException(
    override val message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

fun normalizeServerUrl(raw: String): String? {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) return null
    val parsed = trimmed.toHttpUrlOrNull() ?: return null
    if (parsed.scheme != "http" && parsed.scheme != "https") return null
    if (parsed.host.isBlank()) return null
    return trimmed
}

fun toWebSocketSyncUrl(baseUrl: String): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    val wsBase = when {
        trimmed.startsWith("https://", ignoreCase = true) -> "wss://" + trimmed.substring("https://".length)
        trimmed.startsWith("http://", ignoreCase = true) -> "ws://" + trimmed.substring("http://".length)
        else -> trimmed
    }
    return "$wsBase/api/v1/sync/ws"
}

class ShengxinApiClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val jpegMediaType = "image/jpeg".toMediaType()
    private val emptyBody = ByteArray(0).toRequestBody(null)
    private val lookupHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .readTimeout(70, TimeUnit.SECONDS)
            .callTimeout(75, TimeUnit.SECONDS)
            .build()
    }

    suspend fun healthz(baseUrl: String): HealthzResponse = withContext(Dispatchers.IO) {
        val obj = executeJson(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/healthz")
                .get()
                .build()
        )
        HealthzResponse(
            ok = obj.get("ok")?.takeIf { !it.isJsonNull }?.asBoolean == true,
            version = obj.get("version")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
        )
    }

    suspend fun register(
        baseUrl: String,
        account: String,
        password: String,
        nickname: String,
    ): AuthResponse = withContext(Dispatchers.IO) {
        val payload = JsonObject().apply {
            addProperty("account", account)
            addProperty("password", password)
            addProperty("nickname", nickname)
        }
        val obj = executeJson(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/auth/register")
                .post(gson.toJson(payload).toRequestBody(jsonMediaType))
                .build()
        )
        parseAuthResponse(obj)
    }

    suspend fun login(
        baseUrl: String,
        account: String,
        password: String,
    ): AuthResponse = withContext(Dispatchers.IO) {
        val payload = JsonObject().apply {
            addProperty("account", account)
            addProperty("password", password)
        }
        val obj = executeJson(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/auth/login")
                .post(gson.toJson(payload).toRequestBody(jsonMediaType))
                .build()
        )
        parseAuthResponse(obj)
    }

    suspend fun logout(baseUrl: String, token: String): Unit = withContext(Dispatchers.IO) {
        executeNoContent(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/auth/logout")
                .header("Authorization", "Bearer $token")
                .post(emptyBody)
                .build()
        )
    }

    suspend fun me(baseUrl: String, token: String): MeResponse = withContext(Dispatchers.IO) {
        val obj = executeJson(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/me")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
        )
        MeResponse(
            user = parseUser(obj.getAsJsonObject("user")),
            family = parseNullableFamily(obj.get("family")),
        )
    }

    suspend fun createFamily(baseUrl: String, token: String, name: String): FamilyInfo = withContext(Dispatchers.IO) {
        val payload = JsonObject().apply { addProperty("name", name) }
        val obj = executeJson(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/families")
                .header("Authorization", "Bearer $token")
                .post(gson.toJson(payload).toRequestBody(jsonMediaType))
                .build()
        )
        parseFamily(obj.getAsJsonObject("family"))
    }

    suspend fun createInvite(baseUrl: String, token: String): InviteInfo = withContext(Dispatchers.IO) {
        val obj = executeJson(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/families/invites")
                .header("Authorization", "Bearer $token")
                .post(emptyBody)
                .build()
        )
        InviteInfo(
            code = obj.get("code").asString,
            expiresAt = SyncCodec.parseEpochMillis(obj.get("expiresAt")) ?: 0L,
        )
    }

    suspend fun previewInvite(baseUrl: String, token: String, code: String): InvitePreview = withContext(Dispatchers.IO) {
        val clean = code.trim().uppercase()
        val obj = executeJson(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/invites/$clean")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
        )
        InvitePreview(
            familyName = obj.get("familyName").asString,
            ownerNickname = obj.get("ownerNickname").asString,
            memberCount = obj.get("memberCount").asInt,
        )
    }

    suspend fun joinFamily(baseUrl: String, token: String, code: String): FamilyInfo = withContext(Dispatchers.IO) {
        val payload = JsonObject().apply { addProperty("code", code.trim().uppercase()) }
        val obj = executeJson(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/families/join")
                .header("Authorization", "Bearer $token")
                .post(gson.toJson(payload).toRequestBody(jsonMediaType))
                .build()
        )
        parseFamily(obj.getAsJsonObject("family"))
    }

    suspend fun push(
        baseUrl: String,
        token: String,
        changes: List<SyncChangeDto>,
    ): List<PushResultDto> = withContext(Dispatchers.IO) {
        val changesArray = JsonArray()
        for (c in changes) {
            changesArray.add(JsonObject().apply {
                addProperty("table", c.table)
                addProperty("id", c.id)
                addProperty("clientModifiedAt", c.clientModifiedAt)
                addProperty("deleted", c.deleted)
                add("data", c.data)
            })
        }
        val bodyObj = JsonObject().apply { add("changes", changesArray) }
        val obj = executeJson(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/sync/push")
                .header("Authorization", "Bearer $token")
                .post(gson.toJson(bodyObj).toRequestBody(jsonMediaType))
                .build()
        )
        val arr = obj.getAsJsonArray("results") ?: JsonArray()
        arr.map { el ->
            val r = el.asJsonObject
            PushResultDto(
                table = r.get("table").asString,
                id = r.get("id").asString,
                applied = r.get("applied").asBoolean,
                serverSeq = r.get("serverSeq").asLong,
                error = r.get("error")?.takeIf { !it.isJsonNull }?.asString,
            )
        }
    }

    suspend fun pull(
        baseUrl: String,
        token: String,
        since: Long,
        limit: Int = 200,
    ): PullResponseDto = withContext(Dispatchers.IO) {
        val boundedLimit = limit.coerceIn(1, 500)
        val obj = executeJson(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/sync/pull?since=$since&limit=$boundedLimit")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
        )
        val arr = obj.getAsJsonArray("changes") ?: JsonArray()
        val changes = arr.map { el ->
            val c = el.asJsonObject
            SyncChangeDto(
                table = c.get("table").asString,
                id = c.get("id").asString,
                clientModifiedAt = SyncCodec.parseEpochMillis(c.get("clientModifiedAt")) ?: 0L,
                deleted = c.get("deleted")?.takeIf { !it.isJsonNull }?.asBoolean == true,
                data = c.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject(),
                serverSeq = c.get("serverSeq")?.takeIf { !it.isJsonNull }?.asLong,
                updatedBy = c.get("updatedBy")?.takeIf { !it.isJsonNull }?.asString,
            )
        }
        PullResponseDto(
            changes = changes,
            nextSince = obj.get("nextSince")?.takeIf { !it.isJsonNull }?.asLong ?: since,
            hasMore = obj.get("hasMore")?.takeIf { !it.isJsonNull }?.asBoolean == true,
        )
    }

    suspend fun evidenceLookup(
        baseUrl: String,
        token: String,
        brand: String,
        name: String,
        spec: app.shengxin.shopping.data.SpecEmbedded,
        category: app.shengxin.core.Category,
        missingTypes: List<String>,
    ): EvidenceLookupResponseDto = withContext(Dispatchers.IO) {
        val typesArray = JsonArray().apply {
            missingTypes.forEach { add(it) }
        }
        val payload = JsonObject().apply {
            addProperty("brand", brand.trim().take(100))
            addProperty("name", name.trim().take(200))
            add("spec", SyncCodec.encodeSpec(spec))
            addProperty("category", category.name)
            add("missingTypes", typesArray)
        }
        val obj = executeJson(
            request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/evidence/lookup")
                .header("Authorization", "Bearer $token")
                .post(gson.toJson(payload).toRequestBody(jsonMediaType))
                .build(),
            client = lookupHttpClient,
        )
        val arr = obj.getAsJsonArray("items") ?: JsonArray()
        val items = arr.mapNotNull { el ->
            if (!el.isJsonObject) return@mapNotNull null
            val itemObj = el.asJsonObject
            val type = itemObj.get("type")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            EvidenceLookupItemDto(
                type = type,
                number = itemObj.get("number")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotEmpty() },
                excerpt = itemObj.get("excerpt")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotEmpty() },
                sourceLink = itemObj.get("sourceLink")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
        val remaining = obj.get("remainingToday")?.takeIf { !it.isJsonNull }?.asInt ?: 0
        EvidenceLookupResponseDto(items = items, remainingToday = remaining)
    }

    suspend fun downloadBrandIcon(
        baseUrl: String,
        token: String,
        fileName: String,
    ): ByteArray? = withContext(Dispatchers.IO) {
        executeBytesOrNull(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/icons/$fileName")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
        )
    }

    suspend fun uploadProductMedia(
        baseUrl: String,
        token: String,
        productId: String,
        jpegBytes: ByteArray,
    ): Unit = withContext(Dispatchers.IO) {
        executeNoContent(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/media/$productId")
                .header("Authorization", "Bearer $token")
                .put(jpegBytes.toRequestBody(jpegMediaType))
                .build()
        )
    }

    suspend fun downloadProductMedia(
        baseUrl: String,
        token: String,
        productId: String,
    ): ByteArray? = withContext(Dispatchers.IO) {
        executeBytesOrNull(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/media/$productId")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
        )
    }

    fun openSyncWebSocket(
        baseUrl: String,
        token: String,
        listener: WebSocketListener,
    ): WebSocket {
        val request = Request.Builder()
            .url(toWebSocketSyncUrl(baseUrl))
            .header("Authorization", "Bearer $token")
            .build()
        return httpClient.newWebSocket(request, listener)
    }

    private suspend fun executeJson(request: Request, client: OkHttpClient = httpClient): JsonObject {
        val response = try {
            client.newCall(request).awaitResponse()
        } catch (e: IOException) {
            throw NetworkException(friendlyNetworkError(e), e)
        }
        response.use { res ->
            val raw = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw parseApiError(res.code, raw)
            }
            if (raw.isBlank()) return JsonObject()
            return try {
                JsonParser.parseString(raw).asJsonObject
            } catch (e: Exception) {
                throw NetworkException("服务器返回格式异常", e)
            }
        }
    }

    private suspend fun executeBytesOrNull(request: Request): ByteArray? {
        val response = try {
            httpClient.newCall(request).awaitResponse()
        } catch (e: IOException) {
            throw NetworkException(friendlyNetworkError(e), e)
        }
        response.use { res ->
            if (res.code == 404) return null
            if (!res.isSuccessful) {
                val raw = res.body?.string().orEmpty()
                throw parseApiError(res.code, raw)
            }
            return res.body?.bytes()?.takeIf { it.isNotEmpty() }
        }
    }

    private suspend fun executeNoContent(request: Request) {
        val response = try {
            httpClient.newCall(request).awaitResponse()
        } catch (e: IOException) {
            throw NetworkException(friendlyNetworkError(e), e)
        }
        response.use { res ->
            if (!res.isSuccessful) {
                val raw = res.body?.string().orEmpty()
                throw parseApiError(res.code, raw)
            }
        }
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation {
            runCatching { cancel() }
        }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response) { _, res, _ ->
                        res.close()
                    }
                } else {
                    response.close()
                }
            }
        })
    }

    private fun parseApiError(code: Int, raw: String): ApiException {
        val obj = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()
        val errorCode = obj?.get("error")?.takeIf { !it.isJsonNull }?.asString ?: "http_$code"
        val retryAfter = obj?.get("retryAfterSeconds")?.takeIf { !it.isJsonNull }?.asLong
        val remaining = obj?.get("remainingAttempts")?.takeIf { !it.isJsonNull }?.asInt
        val remainingToday = obj?.get("remainingToday")?.takeIf { !it.isJsonNull }?.asInt
        val serverMsg = obj?.get("message")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val message = when {
            errorCode == "locked" && retryAfter != null -> {
                val mins = (retryAfter + 59) / 60
                if (serverMsg.contains("分钟") || serverMsg.contains("秒")) serverMsg
                else "尝试次数过多 · 请 ${if (retryAfter >= 60) "${mins} 分钟" else "${retryAfter} 秒"}后再试"
            }
            errorCode == "bad_credentials" && remaining != null -> {
                if (serverMsg.contains("还可试")) serverMsg
                else "账号或密码错误 · 还可试 $remaining 次"
            }
            serverMsg.isNotEmpty() -> serverMsg
            code == 429 -> "操作太频繁，请稍后再试"
            code == 401 -> "登录已失效，请重新登录"
            code >= 500 -> "服务器开小差了（$code）"
            else -> "请求失败（$code）"
        }
        return ApiException(
            httpCode = code,
            errorCode = errorCode,
            message = message,
            retryAfterSeconds = retryAfter,
            remainingAttempts = remaining,
            remainingToday = remainingToday,
        )
    }

    private fun parseAuthResponse(obj: JsonObject): AuthResponse = AuthResponse(
        token = obj.get("token").asString,
        user = parseUser(obj.getAsJsonObject("user")),
        family = parseNullableFamily(obj.get("family")),
    )

    private fun parseUser(obj: JsonObject): UserInfo = UserInfo(
        id = obj.get("id").asString,
        account = obj.get("account").asString,
        nickname = obj.get("nickname").asString,
    )

    private fun parseNullableFamily(element: JsonElement?): FamilyInfo? {
        if (element == null || element.isJsonNull || !element.isJsonObject) return null
        return parseFamily(element.asJsonObject)
    }

    private fun parseFamily(obj: JsonObject): FamilyInfo {
        val membersArr = obj.getAsJsonArray("members") ?: JsonArray()
        val members = membersArr.map { el ->
            val m = el.asJsonObject
            FamilyMember(
                userId = m.get("userId").asString,
                nickname = m.get("nickname").asString,
            )
        }
        return FamilyInfo(
            id = obj.get("id").asString,
            name = obj.get("name").asString,
            members = members,
        )
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .pingInterval(30, TimeUnit.SECONDS)
            .build()

        fun friendlyNetworkError(e: Throwable): String = when (e) {
            is SocketTimeoutException -> "连接超时"
            is ConnectException -> "无法连接服务器"
            is UnknownHostException -> "找不到服务器"
            is UnknownServiceException -> "该地址仅支持 HTTPS"
            is SSLException -> "安全连接失败"
            else -> "网络连接失败"
        }
    }
}
