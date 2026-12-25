package app.shengxin.shopping.sync

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * 严格按 stage-2.md 接口契约实现的内存假服务器（MockWebServer），用于 W2.3 同步与鉴权测试。
 */
class FakeShengxinServer {
    private val gson = Gson()
    private val server = MockWebServer()

    private data class AccountRow(
        val id: String,
        val account: String,
        val password: String,
        val nickname: String,
        var familyId: String? = null,
        var failedAttempts: Int = 0,
        var lockedUntilMs: Long = 0L,
    )

    private data class FamilyRow(
        val id: String,
        val name: String,
        val ownerId: String,
        var seq: Long = 0L,
        val records: MutableMap<Pair<String, String>, StoredRecord> = linkedMapOf(),
    )

    data class StoredRecord(
        val table: String,
        val id: String,
        val clientModifiedAt: Long,
        val deleted: Boolean,
        val data: JsonObject,
        val serverSeq: Long,
        val updatedBy: String,
    )

    private data class InviteRow(
        val code: String,
        val familyId: String,
        val expiresAt: Long,
    )

    private val lock = Any()
    private val usersById = linkedMapOf<String, AccountRow>()
    private val usersByAccount = linkedMapOf<String, AccountRow>()
    private val tokens = linkedMapOf<String, String>() // token -> userId
    private val families = linkedMapOf<String, FamilyRow>()
    private val invites = linkedMapOf<String, InviteRow>()
    private val wsClients = CopyOnWriteArrayList<Pair<String, WebSocket>>() // familyId to ws
    private val icons = linkedMapOf<String, ByteArray>()
    private val productMedia = linkedMapOf<Pair<String, String>, ByteArray>() // (familyId, productId) -> jpeg

    @Volatile var nowMs: Long = 1_800_000_000_000L
    @Volatile var offlineErrorCode: Int? = null
    @Volatile var lookupHandler: ((JsonObject) -> MockResponse)? = null
    val failNextPushResponses = AtomicInteger(0)
    val failPushAfterApplyCount = AtomicInteger(0)
    val pushRequestCount = AtomicInteger(0)
    val pullRequestCount = AtomicInteger(0)
    val wsConnectCount = AtomicInteger(0)
    val iconRequestCount = AtomicInteger(0)
    val mediaPutCount = AtomicInteger(0)
    val mediaGetCount = AtomicInteger(0)
    val lookupRequestCount = AtomicInteger(0)

    fun putBrandIcon(fileName: String, bytes: ByteArray) = synchronized(lock) {
        icons[fileName] = bytes
    }

    fun getStoredMedia(familyId: String, productId: String): ByteArray? = synchronized(lock) {
        productMedia[familyId to productId]
    }

    private val validTables = setOf("items", "products", "quotes", "evidence", "purchases")
    private val inviteAlphabet = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    private val inviteCounter = AtomicInteger(0)

    val baseUrl: String
        get() = server.url("").toString().trimEnd('/')

    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = handle(request)
        }
        server.start()
    }

    fun shutdown() {
        wsClients.forEach { (_, ws) -> runCatching { ws.close(1000, "shutdown") } }
        wsClients.clear()
        server.shutdown()
    }

    fun getFamilyRecords(familyId: String): List<StoredRecord> = synchronized(lock) {
        families[familyId]?.records?.values?.sortedBy { it.serverSeq }.orEmpty()
    }

    fun getFamilySeq(familyId: String): Long = synchronized(lock) {
        families[familyId]?.seq ?: 0L
    }

    fun revokeToken(token: String) = synchronized(lock) {
        tokens.remove(token)
    }

    private fun handle(request: RecordedRequest): MockResponse {
        val rawPath = request.path ?: return jsonError(404, "not_found", "路径不存在")
        val path = rawPath.substringBefore('?')
        val query = rawPath.substringAfter('?', "")

        offlineErrorCode?.let { code ->
            return jsonError(code, "unavailable", "服务暂不可用")
        }

        if (request.method == "GET" && path == "/api/v1/healthz") {
            return jsonOk(JsonObject().apply {
                addProperty("ok", true)
                addProperty("version", "fake-test")
            })
        }

        if (request.method == "POST" && path == "/api/v1/auth/register") {
            return handleRegister(request.body.readUtf8())
        }

        if (request.method == "POST" && path == "/api/v1/auth/login") {
            return handleLogin(request.body.readUtf8())
        }

        if (path == "/api/v1/sync/ws") {
            return handleWebSocket(request)
        }

        val user = authenticate(request) ?: return jsonError(401, "unauthorized", "请先登录")

        return when {
            request.method == "POST" && path == "/api/v1/auth/logout" -> {
                val bearer = request.getHeader("Authorization")?.removePrefix("Bearer ")?.trim()
                synchronized(lock) { tokens.remove(bearer) }
                MockResponse().setResponseCode(204)
            }
            request.method == "GET" && path == "/api/v1/me" -> handleMe(user)
            request.method == "POST" && path == "/api/v1/families" -> handleCreateFamily(user, request.body.readUtf8())
            request.method == "POST" && path == "/api/v1/families/invites" -> handleCreateInvite(user)
            request.method == "GET" && path.startsWith("/api/v1/invites/") -> {
                val code = path.removePrefix("/api/v1/invites/").uppercase()
                handlePreviewInvite(code)
            }
            request.method == "POST" && path == "/api/v1/families/join" -> handleJoinFamily(user, request.body.readUtf8())
            request.method == "POST" && path == "/api/v1/evidence/lookup" -> handleEvidenceLookup(user, request.body.readUtf8())
            request.method == "GET" && path.startsWith("/api/v1/icons/") -> handleGetIcon(user, path.removePrefix("/api/v1/icons/"))
            request.method == "PUT" && path.startsWith("/api/v1/media/") -> handlePutMedia(user, path.removePrefix("/api/v1/media/"), request)
            request.method == "GET" && path.startsWith("/api/v1/media/") -> handleGetMedia(user, path.removePrefix("/api/v1/media/"))
            request.method == "POST" && path == "/api/v1/sync/push" -> handlePush(user, request.body.readUtf8())
            request.method == "GET" && path == "/api/v1/sync/pull" -> handlePull(user, query)
            else -> jsonError(404, "not_found", "接口不存在")
        }
    }

    private fun handleEvidenceLookup(user: AccountRow, body: String): MockResponse {
        lookupRequestCount.incrementAndGet()
        synchronized(lock) {
            if (usersById[user.id]?.familyId == null) {
                return jsonError(403, "not_in_family", "请先加入家庭")
            }
        }
        val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
            ?: return jsonError(400, "invalid_input", "参数错误")
        lookupHandler?.let { return it(obj) }
        val missing = obj.getAsJsonArray("missingTypes") ?: JsonArray()
        val items = JsonArray()
        for (el in missing) {
            items.add(JsonObject().apply {
                addProperty("type", el.asString)
                add("number", JsonNull.INSTANCE)
                add("excerpt", JsonNull.INSTANCE)
                add("sourceLink", JsonNull.INSTANCE)
            })
        }
        return jsonOk(JsonObject().apply {
            add("items", items)
            addProperty("remainingToday", 19)
        })
    }

    private fun handleGetIcon(user: AccountRow, fileName: String): MockResponse {
        iconRequestCount.incrementAndGet()
        synchronized(lock) {
            if (usersById[user.id]?.familyId == null) {
                return jsonError(403, "not_in_family", "请先加入家庭")
            }
            if (!fileName.matches(Regex("^[a-z0-9-]+\\.png$"))) {
                return jsonError(400, "invalid_input", "非法文件名")
            }
            val bytes = icons[fileName] ?: return jsonError(404, "not_found", "图标不存在")
            return MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/png")
                .setBody(okio.Buffer().write(bytes))
        }
    }

    private fun handlePutMedia(user: AccountRow, productId: String, request: RecordedRequest): MockResponse {
        mediaPutCount.incrementAndGet()
        val famId = synchronized(lock) { usersById[user.id]?.familyId }
            ?: return jsonError(403, "not_in_family", "请先加入家庭")
        if (!productId.matches(Regex("^[a-zA-Z0-9_-]{1,160}$"))) {
            return jsonError(400, "invalid_input", "非法商品 ID")
        }
        val contentType = request.getHeader("Content-Type").orEmpty()
        if (!contentType.startsWith("image/jpeg", ignoreCase = true)) {
            return jsonError(400, "invalid_input", "仅支持 JPEG")
        }
        val bytes = request.body.readByteArray()
        if (bytes.size > 1024 * 1024) {
            return jsonError(413, "too_large", "图片不能超过 1 MB")
        }
        synchronized(lock) {
            productMedia[famId to productId] = bytes
        }
        return MockResponse().setResponseCode(204)
    }

    private fun handleGetMedia(user: AccountRow, productId: String): MockResponse {
        mediaGetCount.incrementAndGet()
        val famId = synchronized(lock) { usersById[user.id]?.familyId }
            ?: return jsonError(403, "not_in_family", "请先加入家庭")
        val bytes = synchronized(lock) { productMedia[famId to productId] }
            ?: return jsonError(404, "not_found", "图片不存在")
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "image/jpeg")
            .setBody(okio.Buffer().write(bytes))
    }

    private fun handleRegister(body: String): MockResponse {
        val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
            ?: return jsonError(400, "invalid_input", "参数格式错误")
        val account = obj.get("account")?.asString.orEmpty()
        val password = obj.get("password")?.asString.orEmpty()
        val nickname = obj.get("nickname")?.asString?.trim().orEmpty()
        if (!account.matches(Regex("^[a-z0-9_]{3,32}$")) || password.length < 8 || nickname.length !in 1..16) {
            return jsonError(400, "invalid_input", "账号、密码或昵称不符合要求")
        }
        synchronized(lock) {
            if (account in usersByAccount) {
                return jsonError(409, "account_taken", "账号已注册")
            }
            val user = AccountRow(UUID.randomUUID().toString(), account, password, nickname)
            usersById[user.id] = user
            usersByAccount[account] = user
            val token = "tok_${UUID.randomUUID()}"
            tokens[token] = user.id
            return jsonOk(JsonObject().apply {
                addProperty("token", token)
                add("user", userJson(user))
                add("family", JsonNull.INSTANCE)
            })
        }
    }

    private fun handleLogin(body: String): MockResponse {
        val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
            ?: return jsonError(400, "invalid_input", "参数格式错误")
        val account = obj.get("account")?.asString.orEmpty()
        val password = obj.get("password")?.asString.orEmpty()
        synchronized(lock) {
            val user = usersByAccount[account]
                ?: return jsonError(401, "bad_credentials", "账号或密码错误")
            if (user.lockedUntilMs > nowMs) {
                val retry = (user.lockedUntilMs - nowMs + 999) / 1000
                return jsonError(423, "locked", "登录失败次数过多，请稍后再试", retryAfterSeconds = retry)
            }
            if (user.password != password) {
                user.failedAttempts += 1
                if (user.failedAttempts >= 5) {
                    user.failedAttempts = 0
                    user.lockedUntilMs = nowMs + 5 * 60 * 1000L
                    return jsonError(423, "locked", "登录失败次数过多，请稍后再试", retryAfterSeconds = 300)
                }
                return jsonError(401, "bad_credentials", "账号或密码错误 · 还可试 ${5 - user.failedAttempts} 次")
            }
            user.failedAttempts = 0
            user.lockedUntilMs = 0L
            val token = "tok_${UUID.randomUUID()}"
            tokens[token] = user.id
            return jsonOk(JsonObject().apply {
                addProperty("token", token)
                add("user", userJson(user))
                val fam = user.familyId?.let { families[it] }
                if (fam != null) add("family", familyJson(fam)) else add("family", JsonNull.INSTANCE)
            })
        }
    }

    private fun handleMe(user: AccountRow): MockResponse = synchronized(lock) {
        val latest = usersById[user.id] ?: user
        jsonOk(JsonObject().apply {
            add("user", userJson(latest))
            val fam = latest.familyId?.let { families[it] }
            if (fam != null) add("family", familyJson(fam)) else add("family", JsonNull.INSTANCE)
        })
    }

    private fun handleCreateFamily(user: AccountRow, body: String): MockResponse {
        val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
            ?: return jsonError(400, "invalid_input", "参数错误")
        val name = obj.get("name")?.asString?.trim().orEmpty()
        if (name.isEmpty()) return jsonError(400, "invalid_input", "请填写家庭名")
        synchronized(lock) {
            val current = usersById[user.id]!!
            if (current.familyId != null) return jsonError(409, "already_in_family", "已加入家庭")
            val fam = FamilyRow(UUID.randomUUID().toString(), name, current.id)
            families[fam.id] = fam
            current.familyId = fam.id
            return jsonOk(JsonObject().apply { add("family", familyJson(fam)) })
        }
    }

    private fun handleCreateInvite(user: AccountRow): MockResponse = synchronized(lock) {
        val current = usersById[user.id]!!
        val famId = current.familyId ?: return jsonError(403, "not_in_family", "请先创建或加入家庭")
        val idx = inviteCounter.incrementAndGet()
        val code = buildString {
            var n = idx + 123456
            repeat(6) {
                append(inviteAlphabet[n % inviteAlphabet.length])
                n = n / inviteAlphabet.length + 7
            }
        }
        val expiresAt = nowMs + 48L * 3600_000L
        invites[code] = InviteRow(code, famId, expiresAt)
        jsonOk(JsonObject().apply {
            addProperty("code", code)
            addProperty("expiresAt", expiresAt)
        })
    }

    private fun handlePreviewInvite(code: String): MockResponse = synchronized(lock) {
        val inv = invites[code] ?: return jsonError(404, "invite_invalid", "邀请码无效或已过期")
        if (inv.expiresAt <= nowMs) return jsonError(404, "invite_invalid", "邀请码无效或已过期")
        val fam = families[inv.familyId] ?: return jsonError(404, "invite_invalid", "邀请码无效或已过期")
        val owner = usersById[fam.ownerId]?.nickname.orEmpty()
        val count = usersById.values.count { it.familyId == fam.id }
        jsonOk(JsonObject().apply {
            addProperty("familyName", fam.name)
            addProperty("ownerNickname", owner)
            addProperty("memberCount", count)
        })
    }

    private fun handleJoinFamily(user: AccountRow, body: String): MockResponse {
        val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
            ?: return jsonError(400, "invalid_input", "参数错误")
        val code = obj.get("code")?.asString?.trim()?.uppercase().orEmpty()
        synchronized(lock) {
            val current = usersById[user.id]!!
            if (current.familyId != null) return jsonError(409, "already_in_family", "已加入家庭")
            val inv = invites[code] ?: return jsonError(404, "invite_invalid", "邀请码无效或已过期")
            if (inv.expiresAt <= nowMs) return jsonError(404, "invite_invalid", "邀请码无效或已过期")
            val fam = families[inv.familyId] ?: return jsonError(404, "invite_invalid", "邀请码无效或已过期")
            current.familyId = fam.id
            return jsonOk(JsonObject().apply { add("family", familyJson(fam)) })
        }
    }

    private fun handlePush(user: AccountRow, body: String): MockResponse {
        pushRequestCount.incrementAndGet()
        if (failNextPushResponses.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) {
            return jsonError(503, "unavailable", "模拟网络中断")
        }
        val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
            ?: return jsonError(400, "invalid_input", "参数错误")
        val changesArr = obj.getAsJsonArray("changes") ?: return jsonError(400, "invalid_input", "缺少 changes")
        if (changesArr.size() > 200) return jsonError(400, "invalid_input", "单次最多推送 200 条")

        val resultsArr = JsonArray()
        var notifySeq: Long? = null
        val famId: String

        synchronized(lock) {
            val current = usersById[user.id]!!
            famId = current.familyId ?: return jsonError(403, "not_in_family", "请先加入家庭")
            val fam = families[famId]!!

            for (el in changesArr) {
                val c = el.asJsonObject
                val table = c.get("table")?.asString.orEmpty()
                if (table !in validTables) return jsonError(400, "invalid_input", "非法表名")
                val id = c.get("id")?.asString.orEmpty()
                val modAt = c.get("clientModifiedAt").asLong
                val deleted = c.get("deleted")?.asBoolean == true
                val data = c.get("data")?.asJsonObject ?: JsonObject()

                val key = table to id
                val existing = fam.records[key]
                val (applied, seq) = when {
                    existing != null &&
                        existing.clientModifiedAt == modAt &&
                        existing.deleted == deleted &&
                        existing.data == data -> {
                        // 同时间同内容重复推送不分配新序号，返回原序号
                        true to existing.serverSeq
                    }
                    existing != null && existing.clientModifiedAt > modAt -> {
                        // 旧改动不覆盖新改动
                        false to existing.serverSeq
                    }
                    existing != null && table == "purchases" -> {
                        // purchases 只追加：已存在 id 只能改 deleted
                        fam.seq += 1
                        fam.records[key] = existing.copy(
                            clientModifiedAt = modAt,
                            deleted = deleted,
                            serverSeq = fam.seq,
                            updatedBy = current.nickname,
                        )
                        notifySeq = fam.seq
                        true to fam.seq
                    }
                    else -> {
                        fam.seq += 1
                        fam.records[key] = StoredRecord(
                            table = table,
                            id = id,
                            clientModifiedAt = modAt,
                            deleted = deleted,
                            data = data.deepCopy(),
                            serverSeq = fam.seq,
                            updatedBy = current.nickname,
                        )
                        notifySeq = fam.seq
                        true to fam.seq
                    }
                }
                resultsArr.add(JsonObject().apply {
                    addProperty("table", table)
                    addProperty("id", id)
                    addProperty("applied", applied)
                    addProperty("serverSeq", seq)
                })
            }
        }

        notifySeq?.let { seq ->
            val msg = """{"type":"changed","seq":$seq}"""
            wsClients.filter { it.first == famId }.forEach { (_, ws) ->
                ws.send(msg)
            }
        }

        if (failPushAfterApplyCount.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) {
            return jsonError(502, "gateway_timeout", "响应在途中丢失")
        }

        return jsonOk(JsonObject().apply { add("results", resultsArr) })
    }

    private fun handlePull(user: AccountRow, query: String): MockResponse {
        pullRequestCount.incrementAndGet()
        val params = query.split('&')
            .filter { it.contains('=') }
            .associate { it.substringBefore('=') to it.substringAfter('=') }
        val since = params["since"]?.toLongOrNull() ?: 0L
        val limit = (params["limit"]?.toIntOrNull() ?: 500).coerceIn(1, 500)

        synchronized(lock) {
            val current = usersById[user.id]!!
            val famId = current.familyId ?: return jsonError(403, "not_in_family", "请先加入家庭")
            val fam = families[famId]!!
            val matching = fam.records.values
                .filter { it.serverSeq > since }
                .sortedBy { it.serverSeq }
            val page = matching.take(limit)
            val hasMore = matching.size > limit
            val nextSince = page.lastOrNull()?.serverSeq ?: since

            val arr = JsonArray()
            for (r in page) {
                arr.add(JsonObject().apply {
                    addProperty("table", r.table)
                    addProperty("id", r.id)
                    addProperty("clientModifiedAt", r.clientModifiedAt)
                    addProperty("deleted", r.deleted)
                    add("data", r.data.deepCopy())
                    addProperty("serverSeq", r.serverSeq)
                    addProperty("updatedBy", r.updatedBy)
                })
            }
            return jsonOk(JsonObject().apply {
                add("changes", arr)
                addProperty("nextSince", nextSince)
                addProperty("hasMore", hasMore)
            })
        }
    }

    private fun handleWebSocket(request: RecordedRequest): MockResponse {
        val user = authenticate(request) ?: return jsonError(401, "unauthorized", "请先登录")
        val famId = synchronized(lock) { usersById[user.id]?.familyId }
            ?: return jsonError(403, "not_in_family", "请先加入家庭")

        return MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                wsConnectCount.incrementAndGet()
                wsClients.add(famId to webSocket)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                wsClients.removeIf { it.second === webSocket }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                wsClients.removeIf { it.second === webSocket }
            }
        })
    }

    private fun authenticate(request: RecordedRequest): AccountRow? {
        val auth = request.getHeader("Authorization") ?: return null
        if (!auth.startsWith("Bearer ")) return null
        val token = auth.removePrefix("Bearer ").trim()
        return synchronized(lock) {
            val uid = tokens[token] ?: return null
            usersById[uid]
        }
    }

    private fun userJson(user: AccountRow): JsonObject = JsonObject().apply {
        addProperty("id", user.id)
        addProperty("account", user.account)
        addProperty("nickname", user.nickname)
    }

    private fun familyJson(fam: FamilyRow): JsonObject = JsonObject().apply {
        addProperty("id", fam.id)
        addProperty("name", fam.name)
        val members = JsonArray()
        usersById.values.filter { it.familyId == fam.id }.forEach { m ->
            members.add(JsonObject().apply {
                addProperty("userId", m.id)
                addProperty("nickname", m.nickname)
            })
        }
        add("members", members)
    }

    private fun jsonOk(obj: JsonObject): MockResponse = MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(gson.toJson(obj))

    private fun jsonError(
        code: Int,
        error: String,
        message: String,
        retryAfterSeconds: Long? = null,
    ): MockResponse {
        val obj = JsonObject().apply {
            addProperty("error", error)
            addProperty("message", message)
            retryAfterSeconds?.let { addProperty("retryAfterSeconds", it) }
        }
        return MockResponse()
            .setResponseCode(code)
            .addHeader("Content-Type", "application/json; charset=utf-8")
            .setBody(gson.toJson(obj))
    }
}
