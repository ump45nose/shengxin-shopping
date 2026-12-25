package app.shengxin.server

import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.plugins.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.util.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.nio.file.Path
import java.sql.Connection
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

fun main() {
    val host = if (System.getenv("LISTEN_HOST") == "container") {
        java.net.InetAddress.getLocalHost().hostAddress
    } else "127.0.0.1"
    embeddedServer(CIO, host = host, port = 18330) {
        shopping(Path.of("/data/shengxin.db"), System.getenv("GIT_SHA") ?: "dev",
            LookupClient(System.getenv("OPENAI_API_KEY"), proxy = System.getenv("HTTPS_PROXY")))
    }.start(wait = true)
}

internal class ApiError(
    val status: Int, val code: String, override val message: String, val retry: Long? = null,
) : RuntimeException(message)

internal fun unauthorized() = ApiError(401, "unauthorized", "登录已失效，请重新登录")
internal fun invalid(): Nothing = throw ApiError(400, "invalid_input", "输入格式不正确")

private suspend fun ApplicationCall.errorResponse(error: ApiError) {
    respond(HttpStatusCode.fromValue(error.status), buildJsonObject {
        put("error", error.code)
        put("message", error.message)
        if (error.code == "ai_quota") put("remainingToday", 0)
        error.retry?.let { put("retryAfterSeconds", it) }
    })
}

private class RateLimit {
    private val attempts = mutableMapOf<Pair<String, String>, ArrayDeque<Long>>()

    @Synchronized
    fun check(call: ApplicationCall, operation: String, now: Long) {
        val cutoff = now - 60_000
        attempts.entries.removeIf { it.value.last() <= cutoff }
        val times = attempts.getOrPut(call.request.local.remoteAddress to operation) { ArrayDeque() }
        while (times.isNotEmpty() && times.first() <= cutoff) times.removeFirst()
        if (times.size >= 20) throw ApiError(429, "rate_limited", "操作太频繁，请稍后再试")
        times.addLast(now)
    }
}

private val publicPaths = setOf("/api/v1/healthz", "/api/v1/auth/register", "/api/v1/auth/login")
private val sessionKey = AttributeKey<String>("sessionHash")
private val subscriptionKey = AttributeKey<String>("subscriptionFamily")

internal fun Application.shopping(
    dbPath: Path, version: String, lookup: LookupClient = LookupClient(null),
    clock: () -> Long = System::currentTimeMillis,
) {
    val database = Database(dbPath)
    val rateLimit = RateLimit()
    val subscribers = Subscribers()
    val backupJob = launch(Dispatchers.IO) {
        while (isActive) {
            try {
                database.backup(clock())
            } catch (e: Exception) {
                log.error("数据库备份失败，稍后重试 ({})", e.javaClass.simpleName)
            }
            delay(1.hours)
        }
    }
    monitor.subscribe(ApplicationStopped) {
        backupJob.cancel()
        lookup.close()
        database.close()
    }
    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    install(WebSockets) {
        pingPeriod = 30.seconds
        timeout = 30.seconds
        maxFrameSize = 65536
    }
    install(StatusPages) {
        exception<ApiError> { call, cause -> call.errorResponse(cause) }
        exception<BadRequestException> { call, _ -> call.errorResponse(ApiError(400, "invalid_input", "输入格式不正确")) }
        exception<UnsupportedMediaTypeException> { call, _ ->
            call.errorResponse(ApiError(400, "invalid_input", "请使用 JSON 格式"))
        }
        exception<Exception> { call, cause ->
            if (cause is CancellationException) throw cause
            call.application.log.error("请求处理失败 ({})", cause.javaClass.simpleName)
            call.errorResponse(ApiError(500, "internal_error", "服务暂时不可用"))
        }
    }

    suspend fun <T> ApplicationCall.authenticated(block: Connection.(Identity) -> T): T =
        withContext(Dispatchers.IO) {
            database.transaction { block(authorize(attributes[sessionKey], clock())) }
        }

    val bearer = createRouteScopedPlugin("Session") {
        onCall { call ->
            if (call.request.path() in publicPaths) {
                return@onCall
            }
            val header = call.request.headers[HttpHeaders.Authorization] ?: throw unauthorized()
            if (!header.startsWith("Bearer ", ignoreCase = true)) throw unauthorized()
            call.attributes.put(sessionKey, tokenHash(header.substring(7)))
            // 握手升级之前校验订阅权限，拒绝时仍能返回 HTTP 401/403。
            if (call.request.path().endsWith("/sync/ws")) {
                call.attributes.put(subscriptionKey, call.authenticated { it.requireFamily() })
            }
        }
    }

    routing {
        route("/api/v1") {
            install(bearer)
            get("/healthz") {
                call.respond(buildJsonObject { put("ok", true); put("version", version) })
            }
            post("/auth/register") {
                rateLimit.check(call, "register", clock())
                val input = call.receive<Registration>()
                call.respond(withContext(Dispatchers.IO) { database.register(input, clock()) })
            }
            post("/auth/login") {
                rateLimit.check(call, "login", clock())
                val input = call.receive<Login>()
                call.respond(withContext(Dispatchers.IO) { database.login(input, clock()) })
            }
            post("/auth/logout") {
                call.authenticated { update("DELETE FROM sessions WHERE hash=?", call.attributes[sessionKey]) }
                call.respond(HttpStatusCode.NoContent)
            }
            get("/me") {
                call.respond(call.authenticated { Me(it.user, it.familyId?.let { id -> family(id) }) })
            }
            post("/families") {
                val input = call.receive<FamilyName>()
                call.respond(call.authenticated { createFamily(it, input.name) })
            }
            post("/families/invites") {
                call.respond(call.authenticated { invite(it.requireFamily(), clock()) })
            }
            get("/invites/{code}") {
                rateLimit.check(call, "invite", clock())
                val code = call.parameters["code"] ?: invalid()
                call.respond(call.authenticated { preview(code, clock()) })
            }
            post("/families/join") {
                rateLimit.check(call, "join", clock())
                val input = call.receive<Join>()
                call.respond(call.authenticated { join(it, input.code, clock()) })
            }
            post("/evidence/lookup") {
                val family = call.authenticated { it.requireFamily() }
                val input = call.receive<LookupInput>()
                input.validate()
                lookup.ensureConfigured()
                val remaining = withContext(Dispatchers.IO) {
                    database.transaction { reserveLookup(family, clock()) }
                }
                val start = System.nanoTime()
                val items = lookup.lookup(input)
                log.info("补查耗时 {} ms，返回 {} 条", (System.nanoTime() - start) / 1_000_000, items.size)
                call.respond(LookupResponse(items, remaining))
            }
            get("/icons/{file}") {
                call.authenticated { it.requireFamily() }
                val file = call.pathParameters["file"] ?: invalid()
                if (!iconName.matches(file)) invalid()
                call.sendImage(dbPath.parent.resolve("icons").resolve(file), ContentType.Image.PNG)
            }
            put("/media/{productId}") {
                val family = call.authenticated { it.requireFamily() }
                call.savePhoto(dbPath.parent.photo(family, call.pathParameters["productId"]))
            }
            get("/media/{productId}") {
                val family = call.authenticated { it.requireFamily() }
                call.sendImage(dbPath.parent.photo(family, call.pathParameters["productId"]), ContentType.Image.JPEG)
            }
            post("/sync/push") {
                val input = call.receive<Push>()
                val (family, result) = call.authenticated { it.requireFamily() to push(it, input.changes) }
                result.second?.let { subscribers.changed(family, it) }
                call.respond(result.first)
            }
            get("/sync/pull") {
                val query = call.request.queryParameters
                val since = (query["since"] ?: "0").toLongOrNull() ?: invalid()
                val limit = (query["limit"] ?: "500").toIntOrNull() ?: invalid()
                call.respond(call.authenticated { pull(it.requireFamily(), since, limit) })
            }
            get("/sync/ws") { invalid() }
            webSocket("/sync/ws") {
                val family = call.attributes[subscriptionKey]
                val channel = subscribers.subscribe(family)
                val sender = launch {
                    try {
                        for (seq in channel) {
                            if (call.authenticated { it.requireFamily() } != family) break
                            send(Frame.Text("""{"type":"changed","seq":$seq}"""))
                        }
                    } catch (_: ApiError) {
                        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "unauthorized"))
                    }
                }
                try {
                    for (ignored in incoming) { /* 单向通知 */ }
                } finally {
                    subscribers.unsubscribe(family, channel)
                    sender.cancel()
                }
            }
        }
    }
}
