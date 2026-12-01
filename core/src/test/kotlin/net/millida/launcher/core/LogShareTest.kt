package net.millida.launcher.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.millida.launcher.core.logs.LogShare
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * A shared log names nobody (desktop sharelog.rs).
 *
 * | вход                                          | вердикт                                  |
 * | --------------------------------------------- | ---------------------------------------- |
 * | токен, Session ID, путь памяти, IP            | спрятаны; 127.0.0.1 остаётся             |
 * | ответ со своей ссылкой / чужой / http         | ссылка / нет / нет                       |
 * | 429 / отказ с текстом / пустой лог            | «Слишком часто» / текст службы / «пустой»|
 */
class LogShareTest {

    @Test
    fun `журнал уходит без того, что называет игрока`() {
        val log = "Session ID is token:abc --accessToken eyJ.x connect 93.184.216.34:25565 local 127.0.0.1 /storage/emulated/0/Android/data/x"
        val out = LogShare.redact(log)
        assertFalse(out, "abc" in out || "eyJ" in out || "93.184" in out || "emulated/0" in out)
        assertTrue(out, "127.0.0.1" in out)
    }

    @Test
    fun `ссылка только на свой адрес`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"url":"https://logs.millida.net/AbC"}"""))
        server.enqueue(MockResponse().setBody("""{"url":"https://evil.example/AbC"}"""))
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"message":["content too large"]}"""))
        server.start()
        val share = LogShare(OkHttpClient(), server.url("/v2/logs").toString())

        assertEquals("https://logs.millida.net/AbC", share.share("[main] crash"))
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("millida-launcher", body["source"]?.jsonPrimitive?.content)
        assertTrue(runCatching { share.share("x") }.isFailure)
        assertEquals("Слишком часто — попробуй позже", runCatching { share.share("x") }.exceptionOrNull()?.message)
        assertEquals("content too large", runCatching { share.share("x") }.exceptionOrNull()?.message)
        assertTrue(runCatching { share.share("  ") }.exceptionOrNull() is IOException)
        assertNull(LogShare.shareUrl(Json.parseToJsonElement("""{"url":"http://logs.millida.net/a"}""").jsonObject))
        server.shutdown()
    }
}
