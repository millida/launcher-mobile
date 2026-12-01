package net.millida.launcher.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.millida.launcher.core.account.MemoryVault
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.party.PartyClient
import net.millida.launcher.core.party.PartyCodes
import net.millida.launcher.core.party.PartyLaunch
import net.millida.launcher.core.party.PartyTarget
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The party (desktop lib/party.ts tests). */
class PartyTest {

    @Test
    fun `код пати из ссылки и текста`() {
        assertEquals("ABCD2345", PartyCodes.normalize("https://millida.net/party/abcd-2345"))
        assertTrue(PartyCodes.valid("abcd-2345"))
        assertFalse("0 и 1 в алфавите нет", PartyCodes.valid("ABCD0145"))
        assertEquals("ABCD-2345", PartyCodes.pretty("ABCD2345"))
    }

    @Test
    fun `запуск лидера только свежий и новый`() {
        val launch = PartyLaunch(seq = 5, at = 1_000_000, addr = "fun.millida.net")
        assertEquals(launch, PartyCodes.launchToRun(launch, 4, 1_060_000))
        assertNull("уже видели", PartyCodes.launchToRun(launch, 5, 1_060_000))
        assertNull("старый — после перезапуска не повторяем", PartyCodes.launchToRun(launch, 0, 1_000_000 + PartyCodes.LAUNCH_FRESH_MS + 1))
        assertNull("без адреса не зовём", PartyCodes.launchToRun(launch.copy(addr = null), 0, 1_000_000))
    }

    @Test
    fun `лидер ставит цель и зовёт на сервер`() = runBlocking {
        val server = MockWebServer()
        val party = """{"party":{"id":"p","leaderId":"me","members":[{"userId":"me","nickname":"A","role":"leader"},{"userId":"f","nickname":"B"}]}}"""
        server.enqueue(MockResponse().setBody(party))
        server.enqueue(MockResponse().setBody(party))
        server.start()
        val vault = MemoryVault()
        vault.write(MillidaAuth.KEY_ACCESS, "token")
        val client = PartyClient(MillidaAuth(OkHttpClient(), vault, server.url("/v2").toString().trimEnd('/')))
        val after = client.launch(PartyTarget("server", "fun.millida.net", "1.21.1", "Fun", "1.21.1"), "fun.millida.net")!!
        val target = server.takeRequest()
        assertEquals("/v2/party/target", target.path)
        assertEquals("server", Json.parseToJsonElement(target.body.readUtf8()).jsonObject["target"]!!.jsonObject["kind"]!!.jsonPrimitive.content)
        assertEquals("/v2/party/launch", server.takeRequest().path)
        assertTrue(after.leader("me") && after.withOthers)
        server.shutdown()
    }
}
