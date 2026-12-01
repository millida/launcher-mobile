package net.millida.launcher.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.millida.launcher.core.account.MemoryVault
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.rubies.ElfLetterClient
import net.millida.launcher.core.rubies.ElfLetterClosed
import net.millida.launcher.core.rubies.ElfLetterError
import net.millida.launcher.core.rubies.ElfLetterSent
import net.millida.launcher.core.rubies.ElfLetters
import net.millida.launcher.core.rubies.ElfMood
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Письмо эльфам (docs/NEW-YEAR-2026-API.md, раздел 6): чтение и отправка того же
 * `/launcher/elf-letter`, что и на ПК (src/lib/elfLetter.ts). Отказы 409 узнаём по фразе службы.
 */
class ElfLetterTest {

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

    private fun client(): ElfLetterClient {
        val vault = MemoryVault()
        vault.write(MillidaAuth.KEY_ACCESS, "token")
        return ElfLetterClient(MillidaAuth(OkHttpClient(), vault, server.url("/v2").toString().trimEnd('/')))
    }

    private fun reply(body: String, code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    }

    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `письмо ещё не отправлено — форма открыта`() = runBlocking {
        reply("""{"open":true,"endsAt":"2026-12-25T21:00:00Z","sent":null}""")
        val letter = client().letter()
        assertTrue(letter.open)
        assertEquals("2026-12-25T21:00:00Z", letter.endsAt)
        assertNull(letter.sent)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertTrue(request.path!!.endsWith("/launcher/elf-letter"))
    }

    @Test
    fun `отправленное письмо отдаёт настроение, пожелания и ответ`() = runBlocking {
        reply(
            """{"open":true,"endsAt":"2026-12-25T21:00:00Z","sent":{"mood":"naughty","wishes":["CAPE","HAT"],
               "item":{"code":"COAL","name":"Уголёк","slot":"HEAD","rarity":"COMMON","preview":"https://cdn.example/coal.png"}}}""",
        )
        val sent = client().letter().sent!!
        assertEquals(ElfMood.NAUGHTY, sent.mood)
        assertEquals(listOf("CAPE", "HAT"), sent.wishes)
        assertEquals("Уголёк", sent.item?.name)
        assertEquals("https://cdn.example/coal.png", sent.item?.preview)
    }

    @Test
    fun `ответ без вещи и пустые пожелания не роняют разбор`() {
        val letter = ElfLetters.read(json("""{"open":false,"endsAt":"","sent":{"mood":"weird","wishes":[null,"",  "BOOTS"],"item":{"name":"без кода"}}}"""))
        assertFalse(letter.open)
        assertEquals(ElfMood.GOOD, letter.sent?.mood)
        assertEquals(listOf("BOOTS"), letter.sent?.wishes)
        assertNull(letter.sent?.item)
    }

    @Test
    fun `отправка шлёт настроение и не больше трёх пожеланий`() = runBlocking {
        reply("""{"item":{"code":"SWEATER","name":"Свитер с оленями","slot":"CHEST","rarity":"RARE"},"wishlist":["A","B","C"]}""")
        val result = client().send(ElfMood.GOOD, listOf("A", "B", "C", "D"))
        assertEquals("Свитер с оленями", result.item?.name)
        assertEquals(listOf("A", "B", "C"), result.wishlist)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        val body = json(request.body.readUtf8())
        assertEquals("good", body["mood"]!!.jsonPrimitive.content)
        assertEquals(listOf("A", "B", "C"), body["wishes"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun `отправка без пожеланий шлёт пустой список`() = runBlocking {
        reply("""{"item":{"code":"COAL","name":"Уголёк"},"wishlist":[]}""")
        client().send(ElfMood.NAUGHTY, emptyList())
        val body = json(server.takeRequest().body.readUtf8())
        assertEquals("naughty", body["mood"]!!.jsonPrimitive.content)
        assertEquals(0, body["wishes"]!!.jsonArray.size)
    }

    @Test
    fun `409 с фразой ALREADY_SENT — письмо уже отправлено`() = runBlocking {
        reply("""{"message":"Письмо уже отправлено"}""", 409)
        try {
            client().send(ElfMood.GOOD, emptyList())
            fail("ждали отказ")
        } catch (refused: ElfLetterSent) {
            assertEquals("Письмо уже отправлено", refused.message)
            assertTrue(refused is ElfLetterError)
        }
    }

    @Test
    fun `409 с фразой CLOSED — почта эльфов закрыта`() = runBlocking {
        reply("""{"message":"Почта эльфов закрыта"}""", 409)
        try {
            client().send(ElfMood.NAUGHTY, listOf("CAPE"))
            fail("ждали отказ")
        } catch (refused: ElfLetterClosed) {
            assertEquals("Почта эльфов закрыта", refused.message)
        }
    }

    @Test
    fun `узнаём отказ по тексту, неизвестный текст не отказ`() {
        assertTrue(ElfLetters.conflictOf("Письмо уже отправлено") is ElfLetterSent)
        assertTrue(ElfLetters.conflictOf("http 409: CLOSED") is ElfLetterClosed)
        assertNull(ElfLetters.conflictOf("сервер ответил 409"))
        assertNull(ElfLetters.conflictOf(null))
    }
}
