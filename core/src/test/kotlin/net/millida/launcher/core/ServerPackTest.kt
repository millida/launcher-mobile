package net.millida.launcher.core

import kotlinx.coroutines.runBlocking
import net.millida.launcher.core.account.MemoryVault
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.hosting.ServerPack
import net.millida.launcher.core.hosting.ServerPackFile
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The server's client pack (desktop serverPack.ts). */
class ServerPackTest {

    @Test
    fun `сборка сервера читается, чужие id отбрасываются`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"serverId":"s1","address":"fun.millida.net","pack":{"source":"modrinth","projectId":"abc","versionId":"v2","name":"Fun","versionName":"1.2"},"revision":"7"}"""))
        server.enqueue(MockResponse().setBody("""{"serverId":"../x","pack":{"source":"modrinth"}}"""))
        server.enqueue(MockResponse().setBody("""{"serverId":"s2","pack":null}"""))
        server.start()
        val pack = ServerPack(MillidaAuth(OkHttpClient(), MemoryVault(), server.url("/v2").toString().trimEnd('/')))
        val answer = pack.of("Fun.Millida.net")!!
        assertEquals("Fun 1.2", ServerPack.title(answer.pack!!))
        assertEquals("/v2/hosting/client/pack?address=fun.millida.net", server.takeRequest().path)
        assertNull(pack.of("x"))
        assertNull("нет сборки — обычный вход", pack.of("y"))
        server.shutdown()
    }

    @Test
    fun `ставится только то, что телефон умеет`() {
        assertTrue(ServerPack.installable(ServerPackFile("modrinth", "abc", "v2")))
        assertFalse("без версии не поставить точно", ServerPack.installable(ServerPackFile("modrinth", "abc", null)))
        assertTrue(ServerPack.installable(ServerPackFile("curseforge", "12345")))
        assertFalse(ServerPack.installable(ServerPackFile("curseforge", "abc")))
        assertTrue(ServerPack.installable(ServerPackFile("ftb", "1", "2")))
        assertFalse(ServerPack.installable(ServerPackFile("ftb", "../1")))
        assertFalse("без суммы загруженную не ставим", ServerPack.installable(ServerPackFile("upload")))
        assertTrue(ServerPack.installable(ServerPackFile("upload", sha512 = "a".repeat(128), size = 10)))
    }

    @Test
    fun `привязка сборки к серверу переживает перезапуск`() {
        val builds = mapOf("s1" to net.millida.launcher.core.hosting.ServerPackBuild("p1", "7"), "s2" to net.millida.launcher.core.hosting.ServerPackBuild("p2", ""))
        assertEquals(builds, ServerPack.decode(ServerPack.encode(builds)))
        assertTrue("чужие строки отбрасываются", ServerPack.decode("../x=p|1\nbad").isEmpty())
    }
}
