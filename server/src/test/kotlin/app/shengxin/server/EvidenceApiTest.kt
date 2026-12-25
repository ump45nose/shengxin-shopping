package app.shengxin.server

import com.sun.net.httpserver.HttpServer
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.time.Duration
import java.time.Instant
import javax.imageio.ImageIO
import kotlin.test.*

class EvidenceApiTest {
    @get:Rule val folder = TemporaryFolder()
    private val db get() = folder.root.resolve("test.db").toPath()
    private var now = Instant.parse("2026-12-25T15:59:59Z").toEpochMilli()
    private val input = """{"category":"TISSUE","name":"超韧","brand":"维达","spec":{"layers":3},
        "missingTypes":["执行标准","卫生标准"],"familyId":"forged"}"""
    private val result = """{"output":[{"type":"web_search_call"},{"type":"message","content":[
        {"type":"output_text","text":"执行标准｜GB/T 20808-2022｜原话｜https://example.org/a\n卫生标准|未知|未知|未知"}]}]}"""

    private suspend fun ApplicationTestBuilder.postJson(
        path: String, body: String, token: String? = null, status: Int = 200,
    ): JsonObject {
        val response = client.post("/api/v1/$path") {
            token?.let { bearerAuth(it) }
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        assertEquals(status, response.status.value, path)
        return Json.parseToJsonElement(response.bodyAsText()).jsonObject
    }

    private suspend fun ApplicationTestBuilder.register(account: String, create: Boolean = true): String {
        val token = postJson("auth/register", """{"account":"$account","password":"testing123","nickname":"甲"}""")
            .getValue("token").jsonPrimitive.content
        if (create) postJson("families", """{"name":"家"}""", token)
        return token
    }

    private fun fake(
        code: Int = 200, body: String = result, slow: Boolean = false,
        block: suspend ApplicationTestBuilder.(MutableList<JsonObject>) -> Unit,
    ) {
        val requests = mutableListOf<JsonObject>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/responses") { exchange ->
            exchange.use {
                requests += Json.parseToJsonElement(it.requestBody.reader().readText()).jsonObject
                val bytes = body.toByteArray()
                it.sendResponseHeaders(code, bytes.size.toLong())
                if (slow) Thread.sleep(500)
                it.responseBody.write(bytes)
            }
        }
        server.start()
        try {
            val endpoint = URI("http://127.0.0.1:${server.address.port}/v1/responses")
            testApplication {
                application {
                    shopping(db, "test", LookupClient("fake", endpoint, timeout = Duration.ofMillis(if (slow) 100 else 5000))) { now }
                }
                block(requests)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test fun lookupReturnsOnlyRequestedFieldsAndSharesQuotaByFamilyAndChinaDate() {
        lateinit var token: String
        fake { requests ->
            token = register("owner")
            val member = register("member", false)
            postJson("evidence/lookup", input, status = 401)
            postJson("evidence/lookup", input, member, 403)
            postJson("evidence/lookup", input.replace("卫生标准", "随便问"), token, 400)
            val code = postJson("families/invites", "{}", token)["code"]
            postJson("families/join", """{"code":$code}""", member)
            val first = postJson("evidence/lookup", input, token)
            assertEquals(19, first.getValue("remainingToday").jsonPrimitive.int)
            val items = first.getValue("items").jsonArray
            assertEquals(2, items.size)
            assertEquals("GB/T 20808-2022", items[0].jsonObject["number"]?.jsonPrimitive?.content)
            assertEquals("https://example.org/a", items[0].jsonObject["sourceLink"]?.jsonPrimitive?.content)
            for (field in listOf("number", "excerpt", "sourceLink")) assertEquals(JsonNull, items[1].jsonObject[field])
            val request = requests.single()
            assertEquals(JsonPrimitive("gpt-5.4-mini"), request["model"])
            val tool = request.getValue("tools").jsonArray.single().jsonObject
            assertEquals(JsonPrimitive("web_search"), tool["type"])
            assertEquals(listOf("taobao.com", "tmall.com", "jd.com"),
                tool.getValue("filters").jsonObject.getValue("blocked_domains").jsonArray.map { it.jsonPrimitive.content })
            repeat(19) { postJson("evidence/lookup", input, member) }
            val quota = postJson("evidence/lookup", input, token, 429)
            assertEquals(JsonPrimitive("ai_quota"), quota["error"])
            assertEquals(JsonPrimitive(0), quota["remainingToday"])
            assertEquals(20, requests.size)
            postJson("evidence/lookup", input, register("other"))
        }
        fake {
            postJson("evidence/lookup", input, token, 429)
            now += 1000
            assertEquals(JsonPrimitive(19), postJson("evidence/lookup", input, token)["remainingToday"])
        }
    }

    @Test fun unconfigured() = testApplication {
        application { shopping(db, "test", LookupClient(null)) }
        val error = postJson("evidence/lookup", input, register("tester"), 503)
        assertEquals(JsonPrimitive("ai_not_configured"), error["error"])
    }

    @Test fun timeoutIncludesSlowBody() = fake(slow = true) {
        assertEquals(JsonPrimitive("ai_timeout"), postJson("evidence/lookup", input, register("test"), 504)["error"])
    }

    @Test fun upstreamQuota() = fake(429, """{"error":"insufficient_quota"}""") {
        val response = postJson("evidence/lookup", input, register("tester"), 429)
        assertEquals(JsonPrimitive("ai_quota"), response["error"])
        assertEquals(JsonPrimitive(0), response["remainingToday"])
    }

    @Test fun lookupAcceptsApplianceCategoryAnd3cEvidenceType() = fake(
        body = """{"output":[{"type":"message","content":[
            {"type":"output_text","text":"3C证书号｜2023010707123456｜CCC证书有效｜https://cx.cnca.cn/\n抽检·召回|未知|未知|未知"}]}]}"""
    ) {
        val token = register("appliance_tester")
        val applianceInput = """{"category":"APPLIANCE","name":"恒温电水壶","brand":"小熊","spec":{"pieces":1},
            "missingTypes":["3C证书号","抽检·召回"]}"""
        val resp = postJson("evidence/lookup", applianceInput, token)
        val items = resp.getValue("items").jsonArray
        assertEquals(2, items.size)
        assertEquals("3C证书号", items[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("2023010707123456", items[0].jsonObject["number"]?.jsonPrimitive?.content)
        assertEquals("https://cx.cnca.cn/", items[0].jsonObject["sourceLink"]?.jsonPrimitive?.content)
        assertEquals(JsonNull, items[1].jsonObject["number"])
    }

    @Test fun failuresDoNotReturnUpstreamBody() {
        for (code in listOf(200, 500)) fake(code, """{"error":"private"}""") {
            val response = postJson("evidence/lookup", input, register("user$code"), 502)
            assertEquals(JsonPrimitive("ai_failed"), response["error"])
            assertFalse("private" in response.toString())
        }
    }

    @Test fun iconsAndPhotosRequireFamilyAndSafePaths() = testApplication {
        application { shopping(db, "test", LookupClient(null)) }
        val icons = folder.newFolder("icons")
        val png = byteArrayOf(1, 2, 3)
        icons.resolve("vinda.png").writeBytes(png)
        folder.newFile("private.png").writeBytes(png)
        val owner = register("owner")
        val outsider = register("outsider")
        val solo = register("solo", false)
        suspend fun get(path: String, token: String? = owner) =
            client.get("/api/v1/$path") { token?.let { bearerAuth(it) } }
        for (path in listOf("icons/vinda.png", "media/a")) {
            assertEquals(401, get(path, null).status.value)
            assertEquals(403, get(path, solo).status.value)
        }
        for (path in listOf("icons/..%2Fprivate.png", "icons/../secrets.env", "icons/Vinda.png", "media/..%2Fa")) {
            assertTrue(get(path).status.value in listOf(400, 404))
        }
        assertContentEquals(png, get("icons/vinda.png").bodyAsBytes())
        fun jpeg(rgb: Int) = ByteArrayOutputStream().apply {
            val image = BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB)
            image.setRGB(0, 0, rgb)
            ImageIO.write(image, "jpg", this)
        }.toByteArray()
        suspend fun put(token: String, bytes: ByteArray) = client.put("/api/v1/media/a") {
            bearerAuth(token)
            contentType(ContentType.Image.JPEG)
            setBody(bytes)
        }.status.value
        val photo = jpeg(0)
        assertEquals(403, put(solo, photo))
        assertEquals(204, put(owner, photo))
        assertEquals(400, put(owner, png))
        assertEquals(413, put(owner, photo.copyOf(1024 * 1024 + 1)))
        val chunked = client.put("/api/v1/media/a") {
            bearerAuth(owner)
            contentType(ContentType.Image.JPEG)
            setBody(io.ktor.utils.io.ByteReadChannel(photo.copyOf(1024 * 1024 + 10)))
        }
        assertEquals(413, chunked.status.value)
        assertEquals(404, get("media/a?familyId=forged", outsider).status.value)
        assertEquals(204, put(outsider, jpeg(0xffffff)))
        assertContentEquals(photo, get("media/a").bodyAsBytes())
        assertContentEquals(jpeg(0xffffff), get("media/a", outsider).bodyAsBytes())
    }
}
