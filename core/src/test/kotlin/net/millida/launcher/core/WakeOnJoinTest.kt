package net.millida.launcher.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import net.millida.launcher.core.account.MemoryVault
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.hosting.WakeOnJoin
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A sleeping server that wakes on join (desktop wakeInfo.ts). */
class WakeOnJoinTest {

    @Test
    fun `спящий сервер, который просыпается от входа`() {
        assertTrue(WakeOnJoin.wakes(Json.parseToJsonElement("""{"status":"sleeping","joinStartsServer":true}""").jsonObject))
        assertFalse(WakeOnJoin.wakes(Json.parseToJsonElement("""{"status":"sleeping","joinStartsServer":false}""").jsonObject))
        assertFalse(WakeOnJoin.wakes(Json.parseToJsonElement("""{"status":"online","joinStartsServer":true}""").jsonObject))
    }

    @Test
    fun `один вопрос на адрес за сеанс`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"status":"sleeping","joinStartsServer":true}"""))
        server.start()
        val wake = WakeOnJoin(MillidaAuth(OkHttpClient(), MemoryVault(), server.url("/v2").toString().trimEnd('/')))
        assertTrue(wake.wakes("Play.Example.net"))
        assertTrue(wake.wakes("play.example.net"))
        assertEquals(1, server.requestCount)
        assertEquals("/v2/hosting/client/join-info?address=play.example.net", server.takeRequest().path)
        server.shutdown()
    }
}
