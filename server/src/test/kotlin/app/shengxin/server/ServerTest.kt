package app.shengxin.server

import io.ktor.client.plugins.websocket.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.ktor.websocket.*
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.sql.DriverManager
import java.time.Duration
import kotlin.test.*

class ServerTest {
    @get:Rule val folder = TemporaryFolder()
    private val db get() = folder.root.resolve("shengxin.db").toPath()
    private var now = 1_800_000_000_000L
    private val password = "testing123"

    private fun api(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { shopping(db, "test") { now } }
        block()
    }

    private suspend fun ApplicationTestBuilder.request(
        path: String, token: String? = null, body: String? = null,
        status: Int = 200, error: String? = null,
    ): JsonObject {
        val response = client.request("/api/v1$path") {
            if (token != null) bearerAuth(token)
            if (body != null) {
                method = HttpMethod.Post
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        assertEquals(status, response.status.value, path)
        if (status == 204) return JsonObject(emptyMap())
        val obj = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        if (error != null) {
            assertEquals(error, obj.str("error"))
            assertTrue(obj.str("message").isNotBlank())
        }
        return obj
    }

    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.list(key: String) = getValue(key).jsonArray.map { it.jsonObject }
    private fun credentials(account: String, pass: String = password) =
        """{"account":"$account","password":"$pass","nickname":"$account"}"""
    private suspend fun ApplicationTestBuilder.register(name: String) =
        request("/auth/register", body = credentials(name)).also {
            assertEquals(JsonNull, it["family"])
            assertEquals(name, it.getValue("user").jsonObject.str("account"))
        }.str("token")
    private suspend fun ApplicationTestBuilder.create(token: String, name: String = "家") =
        request("/families", token, """{"name":"$name"}""").getValue("family").jsonObject
    private suspend fun ApplicationTestBuilder.invite(token: String) =
        request("/families/invites", token, "")
    private suspend fun ApplicationTestBuilder.join(token: String, code: String) =
        request("/families/join", token, """{"code":"$code"}""").getValue("family").jsonObject

    private fun change(id: String, time: Long, name: String = "纸", table: String = "items", deleted: Boolean = false) =
        """{"table":"$table","id":"$id","clientModifiedAt":$time,"deleted":$deleted,"data":{"name":"$name"},
           "familyId":"forged","updatedBy":"forged","serverSeq":999}"""
    private fun batch(vararg rows: String) = """{"changes":[${rows.joinToString()}]}"""
    private suspend fun ApplicationTestBuilder.push(token: String, vararg rows: String) =
        request("/sync/push", token, batch(*rows)).list("results")
    private suspend fun ApplicationTestBuilder.pull(token: String, since: Long = 0, limit: Int = 500) =
        request("/sync/pull?since=$since&limit=$limit&familyId=forged", token)
    private fun JsonObject.name() = getValue("data").jsonObject.str("name")

    @Test fun credentialsSessionAndLockout() = api {
        assertEquals("test", request("/healthz").str("version"))
        for (body in listOf(credentials("A1"), credentials("test", "short"), "{}", "{")) {
            request("/auth/register", body = body, status = 400, error = "invalid_input")
        }
        val token = register("alice")
        request("/auth/register", body = credentials("alice"), status = 409, error = "account_taken")
        repeat(4) {
            request("/auth/login", body = credentials("alice", "incorrect"), status = 401, error = "bad_credentials")
        }
        val locked = request("/auth/login", body = credentials("alice", "incorrect"), status = 423, error = "locked")
        assertEquals("300", locked.str("retryAfterSeconds"))
        now += 299_999
        request("/auth/login", body = credentials("alice"), status = 423, error = "locked")
        now++
        val second = request("/auth/login", body = credentials("alice")).str("token")
        request("/auth/logout", token, "", 204)
        request("/me", token, status = 401, error = "unauthorized")
        request("/me", second)
        now += Duration.ofDays(90).toMillis()
        request("/me", second, status = 401, error = "unauthorized")
    }

    @Test fun allPrivateRoutesRequireBearer() = api {
        for (path in listOf("/me", "/invites/ABCDEF", "/sync/pull", "/sync/ws")) {
            request(path, "invalid", status = 401, error = "unauthorized")
        }
        for (path in listOf("/auth/logout", "/families", "/families/invites", "/families/join", "/sync/push")) {
            request(path, body = "{}", status = 401, error = "unauthorized")
        }
        val token = register("alice")
        request("/families/invites", token, "", 403, "not_in_family")
        request("/sync/push", token, batch(), 403, "not_in_family")
        request("/sync/pull", token, status = 403, error = "not_in_family")
        request("/sync/ws", token, status = 403, error = "not_in_family")
    }

    @Test fun reusableInvitesExpireIn48Hours() = api {
        val a = register("alice")
        val b = register("bob")
        val c = register("carol")
        val d = register("dave")
        val home = create(a)
        val invite = invite(a)
        val code = invite.str("code")
        assertTrue(code.matches(Regex("[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{6}")))
        assertEquals(now + Duration.ofHours(48).toMillis(), invite.str("expiresAt").toLong())
        val revoked = invite(a).str("code")
        DriverManager.getConnection("jdbc:sqlite:$db").use { conn ->
            conn.update("UPDATE invites SET revoked=1 WHERE code=?", revoked)
        }
        request("/invites/$revoked", b, status = 404, error = "invite_invalid")
        request("/families/join", b, """{"code":"$revoked"}""", 404, "invite_invalid")
        request("/invites/OOOOOO", b, status = 404, error = "invite_invalid")
        request("/families/join", b, """{"code":"000000"}""", 404, "invite_invalid")
        val preview = request("/invites/${code.lowercase()}", b)
        assertEquals("家", preview.str("familyName"))
        assertEquals("alice", preview.str("ownerNickname"))
        assertEquals("1", preview.str("memberCount"))
        assertEquals(home.str("id"), join(b, code.lowercase()).str("id"))
        now += Duration.ofHours(48).toMillis() - 1
        assertEquals(3, join(c, code).list("members").size)
        now++
        request("/invites/$code", d, status = 404, error = "invite_invalid")
        request("/families/join", d, """{"code":"$code"}""", 404, "invite_invalid")
    }

    @Test fun familiesIsolatedAcrossLoginMembershipPushPullAndSockets() = api {
        val a = register("alice")
        val b = register("bob")
        val c = register("carol")
        val first = create(a, "甲")
        val other = create(c, "乙")
        val code = invite(a).str("code")
        push(a, change("same", 1, "甲"))
        assertEquals(first.str("id"), join(b, code).str("id"))
        assertEquals("甲", pull(b).list("changes").single().name())
        assertTrue(pull(c).list("changes").isEmpty())
        request("/families", b, """{"name":"乙"}""", 409, "already_in_family")
        request("/families/join", c, """{"code":"$code"}""", 409, "already_in_family")
        val login = request("/auth/login", body = credentials("bob"))
        assertEquals(setOf("alice", "bob"), login.getValue("family").jsonObject.list("members").map { it.str("nickname") }.toSet())
        val me = request("/me?familyId=${first.str("id")}", c)
        assertEquals(other, me.getValue("family"))
        val ws = createClient { install(WebSockets) }
        ws.webSocket("/api/v1/sync/ws?familyId=${other.str("id")}", { bearerAuth(b) }) {
            push(c, change("same", 8, "乙"))
            assertNull(withTimeoutOrNull(300) { incoming.receive() })
            push(a, change("same", 2, "甲新"))
            val event = withTimeout(5000) { (incoming.receive() as Frame.Text).readText() }
            assertEquals(Json.parseToJsonElement("""{"type":"changed","seq":2}"""), Json.parseToJsonElement(event))
        }
        val row = pull(b).list("changes").single()
        assertEquals("甲新", row.name())
        assertEquals("alice", row.str("updatedBy"))
        assertEquals("2", row.str("serverSeq"))
        assertEquals("乙", pull(c).list("changes").single().name())
        assertEquals("1", pull(c).str("nextSince"))
    }

    @Test fun sameTimestampOnlyDeduplicatesIdenticalChanges() = api {
        val a = register("alice")
        val b = register("bob")
        create(a)
        join(b, invite(a).str("code"))
        val first = change("id", 2, "甲")
        val second = change("id", 2, "乙")
        assertEquals("1", push(a, first).single().str("serverSeq"))
        val results = push(b, first, second, second, change("id", 1, "旧"))
        assertEquals(listOf("1", "2", "2", "2"), results.map { it.str("serverSeq") })
        assertEquals(listOf("true", "true", "true", "false"), results.map { it.str("applied") })
        val row = pull(a, 1).list("changes").single()
        assertEquals("乙", row.name())
        assertEquals("bob", row.str("updatedBy"))

        val removed = change("id", 2, "乙", deleted = true)
        assertEquals(listOf("3", "3"), push(a, removed, removed).map { it.str("serverSeq") })
        assertEquals("true", pull(b, 2).list("changes").single().str("deleted"))
    }

    @Test fun conflictRetryAndPurchaseTombstone() = api {
        val a = register("alice")
        create(a)
        val first = change("id", 2)
        val results = push(a, first, first, change("id", 1, "旧"))
        assertEquals(listOf("1", "1", "1"), results.map { it.str("serverSeq") })
        assertEquals("false", results.last().str("applied"))
        assertEquals("纸", pull(a).list("changes").single().name())
        push(a, change("id", 3, "新"), change("id", 1, "原", "purchases"))
        push(a, change("id", 2, "篡改", "purchases", true))
        val rows = pull(a).list("changes")
        assertEquals(listOf("新", "原"), rows.map { it.name() })
        assertEquals("true", rows.last().str("deleted"))
        assertEquals("4", rows.last().str("serverSeq"))
    }

    @Test fun cursorAndBatchBounds() = api {
        val a = register("alice")
        create(a)
        val rows = listOf("items", "products", "evidence", "quotes", "purchases").map { change(it, 1, table = it) }
        request("/sync/push", a, batch(rows[0], change("bad", 1, table = "drafts")), 400, "invalid_input")
        request("/sync/push", a, batch(*Array(201) { rows[0] }), 400, "invalid_input")
        assertTrue(pull(a).list("changes").isEmpty())
        push(a, *rows.toTypedArray())
        val page = pull(a, 0, 2)
        assertEquals(listOf("1", "2"), page.list("changes").map { it.str("serverSeq") })
        assertEquals("true", page.str("hasMore"))
        val last = pull(a, page.str("nextSince").toLong(), 3)
        assertEquals(listOf("3", "4", "5"), last.list("changes").map { it.str("serverSeq") })
        assertEquals("false", last.str("hasMore"))
        assertEquals("5", pull(a, 5).str("nextSince"))
        request("/sync/pull?limit=501", a, status = 400, error = "invalid_input")
        request("/sync/pull?since=-1", a, status = 400, error = "invalid_input")
        val bulk = Array(200) { change("new-$it", 123) }
        assertEquals(200, push(a, *bulk).size)
        assertEquals("205", pull(a, 5).str("nextSince"))
    }

    @Test fun syncPushRejectsIncompleteVerifiedEvidenceWithoutBlockingBatch() = api {
        val a = register("alice")
        create(a)

        fun evidenceChange(
            id: String,
            time: Long,
            status: String = "VERIFIED",
            source: String = "PACKAGING",
            number: String? = "GB/T 20808-2022",
            excerpt: String? = "纸巾产品执行标准原文",
            sourceLink: String? = "https://openstd.samr.gov.cn/bzgk/gb/",
            officialOpenedAt: Long? = 1_800_000_000_000L,
            checkedBy: String? = "alice",
            checkedOn: String? = "2026-12-25",
            deleted: Boolean = false,
        ): String {
            val fields = buildList {
                add(""""productId":"prod-1"""")
                add(""""type":"执行标准"""")
                add(""""status":"$status"""")
                add(""""source":"$source"""")
                number?.let { add(""""number":"$it"""") }
                excerpt?.let { add(""""excerpt":"$it"""") }
                sourceLink?.let { add(""""sourceLink":"$it"""") }
                officialOpenedAt?.let { add(""""officialOpenedAt":$it""") }
                checkedBy?.let { add(""""checkedBy":"$it"""") }
                checkedOn?.let { add(""""checkedOn":"$it"""") }
            }.joinToString(",")
            return """{"table":"evidence","id":"$id","clientModifiedAt":$time,"deleted":$deleted,"data":{$fields}}"""
        }

        // 先写入一条合法 PENDING，验证后续不完整 VERIFIED 不会覆盖已有记录
        val pendingRes = push(a, evidenceChange("ev-existing", 10, status = "PENDING", excerpt = null, sourceLink = null, officialOpenedAt = null, checkedBy = null, checkedOn = null)).single()
        assertEquals("true", pendingRes.str("applied"))
        assertEquals("1", pendingRes.str("serverSeq"))

        // 同批含：合法 item、不完整 VERIFIED（缺 openedAt）、覆盖已有记录的不完整 VERIFIED（缺 excerpt）、完整 PACKAGING VERIFIED、完整 AI VERIFIED
        val batchResults = push(
            a,
            change("item-ok", 20, "纸巾"),
            evidenceChange("ev-no-open", 20, source = "AI", officialOpenedAt = null),
            evidenceChange("ev-existing", 20, excerpt = null),
            evidenceChange("ev-complete-pkg", 20, source = "PACKAGING"),
            evidenceChange("ev-complete-ai", 20, source = "AI"),
        )
        assertEquals(listOf("true", "false", "false", "true", "true"), batchResults.map { it.str("applied") })
        assertNull(batchResults[0]["error"])
        assertEquals("invalid_evidence", batchResults[1].str("error"))
        assertEquals("0", batchResults[1].str("serverSeq"))
        assertEquals("invalid_evidence", batchResults[2].str("error"))
        assertEquals("1", batchResults[2].str("serverSeq"))
        assertNull(batchResults[3]["error"])
        assertNull(batchResults[4]["error"])

        // 再逐个验证每个缺项或非法格式都被拒，且不分配新 seq
        val seqBefore = pull(a).str("nextSince").toLong()
        assertEquals(4L, seqBefore)
        val invalidBatch = push(
            a,
            evidenceChange("bad-num", 30, number = null),
            evidenceChange("bad-num-blank", 30, number = "   "),
            evidenceChange("bad-excerpt", 30, excerpt = ""),
            evidenceChange("bad-link-null", 30, sourceLink = null),
            evidenceChange("bad-link-scheme", 30, sourceLink = "ftp://example.org"),
            evidenceChange("bad-checker", 30, checkedBy = null),
            evidenceChange("bad-date-null", 30, checkedOn = null),
            evidenceChange("bad-date-fmt", 30, checkedOn = "2026-99-99"),
        )
        assertTrue(invalidBatch.all { it.str("applied") == "false" && it.str("error") == "invalid_evidence" && it.str("serverSeq") == "0" })
        assertEquals(seqBefore, pull(a).str("nextSince").toLong())

        // 拉取确认：仅合法记录入库，ev-existing 仍保持 PENDING，AI VERIFIED 保持 AI 来源
        val pulled = pull(a).list("changes").associateBy { it.str("id") }
        assertEquals(setOf("ev-existing", "item-ok", "ev-complete-pkg", "ev-complete-ai"), pulled.keys)
        assertEquals("PENDING", pulled.getValue("ev-existing").getValue("data").jsonObject.str("status"))
        assertEquals("VERIFIED", pulled.getValue("ev-complete-ai").getValue("data").jsonObject.str("status"))
        assertEquals("AI", pulled.getValue("ev-complete-ai").getValue("data").jsonObject.str("source"))
    }

    @Test fun rateLimitBySource() = api {
        val token = register("alice")
        repeat(20) { request("/invites/000000", token, status = 404) }
        request("/invites/000000", token, status = 429)
        repeat(19) { request("/auth/register", body = "{}", status = 400) }
        request("/auth/register", body = "{}", status = 429)
        repeat(20) { request("/auth/login", body = credentials("unknown"), status = 401) }
        request("/auth/login", body = credentials("unknown"), status = 429)
        now += 60_000
        request("/invites/000000", token, status = 404)
    }

    @Test fun storedCredentialsAndJournalMode() = api {
        val token = register("alice")
        DriverManager.getConnection("jdbc:sqlite:$db").use { conn ->
            assertEquals("wal", conn.rows("PRAGMA journal_mode") { it.getString(1) }.single())
            val hash = conn.rows("SELECT hash FROM sessions") { it.getString(1) }.single()
            assertTrue(tokenHash(token) == hash && hash != token)
            val passwordHash = conn.rows("SELECT password_hash FROM users") { it.getString(1) }.single()
            assertTrue(passwordHash.startsWith("\$2b\$10\$"))
        }
    }

    @Test fun databaseSurvivesRestartAndRotatesBackups() {
        var token = ""
        api {
            token = register("alice")
            create(token)
            push(token, change("id", 1))
        }
        api { assertEquals("纸", pull(token).list("changes").single().name()) }
        Database(db).use { store ->
            repeat(9) {
                now += Duration.ofDays(1).toMillis()
                store.backup(now)
            }
        }
        val files = folder.root.resolve("backups").listFiles()!!
        assertEquals(7, files.size)
        DriverManager.getConnection("jdbc:sqlite:${files.first()}").use { copy ->
            copy.createStatement().use { statement ->
                val result = statement.executeQuery("SELECT COUNT(*) FROM records")
                assertTrue(result.next())
                assertEquals(1, result.getInt(1))
            }
        }
    }
}
