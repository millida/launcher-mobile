package net.millida.launcher.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.millida.launcher.core.account.MemoryVault
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.account.Unauthorized
import net.millida.launcher.core.milli.Milli
import net.millida.launcher.core.milli.MilliClient
import net.millida.launcher.core.milli.MilliCounter
import net.millida.launcher.core.milli.MilliErrorKind
import net.millida.launcher.core.milli.MilliItem
import net.millida.launcher.core.milli.MilliMessage
import net.millida.launcher.core.milli.MilliOp
import net.millida.launcher.core.milli.MilliPack
import net.millida.launcher.core.milli.MilliPc
import net.millida.launcher.core.milli.MilliStatus
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException

/**
 * Milli on the phone speaks the desktop's contract (src/lib/milli.ts).
 *
 * | вход                                                        | вердикт                                             |
 * | ----------------------------------------------------------- | --------------------------------------------------- |
 * | ход: текст, сессия, ревизия, размер, телефон, «Принять»     | тело как у ПК, `?lang=`, текст ≤ 800                |
 * | ответ с планом, вопросом о размере, сборкой                 | читается; лишние поля сервера не ломают            |
 * | «milli_limit month» / 429 / нет сети / 401 / 503 / PLUS     | лимит месяца / лимит / связь / вход / отдых / PLUS |
 * | статус после сбоя: выключена / пустой счётчик / есть кредиты| отдыхает / лимит / ошибка как была                  |
 * | выбор: снятые галочки, базовые, шейдер без загрузчика       | базовые всегда и первыми, загрузчик шейдеров сам    |
 * | «Стоп» на старом API (404)                                  | не ошибка                                           |
 */
class MilliClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun client(): MilliClient {
        val vault = MemoryVault()
        vault.write(MillidaAuth.KEY_ACCESS, "token")
        return MilliClient(MillidaAuth(OkHttpClient(), vault, server.url("/v2").toString().trimEnd('/')))
    }

    private fun reply(body: String, code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    }

    @Test
    fun `ход уходит с телом ПК`() = runBlocking {
        reply(
            """{"sessionId":"s1","user":{"id":"u","role":"user","text":"хоррор"},
               "reply":{"id":"r","role":"assistant","text":"План","suggestions":["Ещё"],"plan":{"title":"Хоррор","themes":["Зомби"],"size":70,"mods":[{"title":"Zombies"}],"spec":{"x":1}},"action":{"kind":"opt"}},
               "status":{"enabled":true,"day":{"remaining":2},"month":{"remaining":9},"features":{"extras":true,"server":false},"future":1}}""",
        )

        val answer = client().send(
            "x".repeat(900),
            sessionId = "s1",
            requestId = "k1",
            enhanced = true,
            buildId = "b7",
            size = 70,
            sizeSaved = true,
            pc = MilliPc(ramMb = 8192, cores = 8, gpu = "Adreno 740"),
            accept = true,
        )

        val request = server.takeRequest()
        assertTrue(request.path.orEmpty(), request.path.orEmpty().startsWith("/v2/catalog/milli/messages?lang="))
        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals(MilliClient.TEXT_MAX, body["text"]?.jsonPrimitive?.content?.length)
        assertEquals("launcher", body["client"]?.jsonPrimitive?.content)
        assertEquals("s1", body["sessionId"]?.jsonPrimitive?.content)
        assertEquals("платный ход уходит со своим ключом", "k1", body["requestId"]?.jsonPrimitive?.content)
        assertEquals("b7", body["buildId"]?.jsonPrimitive?.content)
        assertEquals("70", body["size"]?.jsonPrimitive?.content)
        assertEquals("true", body["sizeSaved"]?.jsonPrimitive?.content)
        assertEquals("accept", body["action"]?.jsonPrimitive?.content)
        assertEquals("8192", body["pc"]?.jsonObject?.get("ramMb")?.jsonPrimitive?.content)
        assertEquals("Хоррор", answer.reply.plan?.title)
        assertEquals(2, answer.status?.left)
    }

    @Test
    fun `пустой ход без лишних полей`() = runBlocking {
        reply("""{"sessionId":"s","reply":{"role":"assistant","text":"Сколько модов взять? Выбери"}}""")
        val answer = client().send("привет", sessionId = null, requestId = "k2")
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals(setOf("text", "client", "requestId"), body.keys)
        assertTrue("старый сервер спрашивает размер только словами", answer.reply.asksSize)
    }

    @Test
    fun `верстак, отмена и стоп`() = runBlocking {
        reply("""{"buildId":"b8","mods":[{"projectId":"p1"}]}""")
        reply("""{"buildId":"b9"}""")
        reply("""{"message":"Not Found"}""", 404)
        val milli = client()

        val next = milli.ops("b7", listOf(MilliOp.remove("mods", "p2")))
        val back = milli.revert("b8")
        val stop = milli.cancel("s1")

        val ops = server.takeRequest()
        assertTrue(ops.path.orEmpty(), ops.path.orEmpty().startsWith("/v2/catalog/milli/packs/b7/ops?lang="))
        val op = Json.parseToJsonElement(ops.body.readUtf8()).jsonObject["ops"]!!.jsonArray.single().jsonObject
        assertEquals("remove", op["op"]?.jsonPrimitive?.content)
        assertEquals("p2", op["ref"]?.jsonPrimitive?.content)
        assertEquals("b8", next.buildId)
        assertTrue(server.takeRequest().path.orEmpty().startsWith("/v2/catalog/milli/packs/b8/revert"))
        assertEquals("b9", back.buildId)
        assertFalse("старый API без «Стоп» — не ошибка", stop.ok)
    }

    @Test
    fun `ошибки сводятся к тому, что скажет чат`() {
        val cases = listOf(
            IOException("milli_limit month") to (MilliErrorKind.LIMIT to true),
            IOException("milli_limit day") to (MilliErrorKind.LIMIT to false),
            net.millida.launcher.core.account.RateLimited("Слишком часто", null) to (MilliErrorKind.LIMIT to false),
            net.millida.launcher.core.account.RateLimited("Милли ещё думает", null) to (MilliErrorKind.BUSY to false),
            IOException("сеть", UnknownHostException("api.millida.net")) to (MilliErrorKind.OFFLINE to false),
            Unauthorized() to (MilliErrorKind.AUTH to false),
            IOException("Милли отдыхает") to (MilliErrorKind.OFF to false),
            IOException("milli_plus") to (MilliErrorKind.PLUS to false),
            IOException("что-то сломалось") to (MilliErrorKind.FAILED to false),
        )
        for ((error, want) in cases) {
            val got = Milli.error(error)
            assertEquals(error.message, want, got.kind to got.month)
        }
        assertTrue(Milli.error(IOException("x")).retry)
        assertFalse(Milli.error(IOException("milli_limit")).retry)
    }

    @Test
    fun `статус уточняет ошибку`() {
        val full = MilliStatus(enabled = true, day = MilliCounter(remaining = 3), month = MilliCounter(remaining = 10))
        val failed = Milli.error(IOException("x"))
        assertEquals(MilliErrorKind.OFF, Milli.refine(failed, full.copy(enabled = false)).kind)
        assertEquals(MilliErrorKind.LIMIT, Milli.refine(failed, full.copy(day = MilliCounter(remaining = 0))).kind)
        assertNull("кредиты снимают лимит", Milli.out(full.copy(day = MilliCounter(remaining = 0), credits = 5)))
        assertEquals("лимит без пустого счётчика — просто сбой", MilliErrorKind.FAILED, Milli.refine(Milli.error(IOException("milli_limit")), full).kind)
        assertEquals(5 + 3, full.copy(credits = 5).left)
    }

    @Test
    fun `ставим отмеченное, базовые первыми, загрузчик шейдеров сам`() {
        fun item(id: String, slug: String = id, base: Boolean = false) = MilliItem(projectId = id, slug = slug, title = id, base = base)
        val pack = MilliPack(
            buildId = "b",
            mods = listOf(item("sodium"), item("api", slug = "fabric-api", base = true), item("jei")),
            shaders = listOf(item("bsl")),
            shaderLoader = item("iris"),
            resourcepacks = listOf(item("faithful")),
        )
        val chosen = Milli.chosen(pack, off = setOf("jei", "api", "faithful"))
        assertEquals("Fabric API не снимается и идёт первым", listOf("api", "sodium", "iris"), chosen.mods.map { it.projectId })
        assertEquals(emptyList<String>(), chosen.resourcepacks.map { it.projectId })
        assertEquals(listOf("api", "sodium"), Milli.chosen(pack, off = setOf("jei", "bsl")).mods.map { it.projectId })
        assertEquals("Хоррор (1.20.1, Fabric)", Milli.withPreset("Хоррор", "1.20.1", "fabric"))
        assertEquals("Хоррор", Milli.withPreset("Хоррор", null, null))
    }

    @Test
    fun `сообщение без поля роли не падает`() {
        val message = MilliMessage(text = "Сколько модов взять?")
        assertFalse(message.asksSize)
    }
}
