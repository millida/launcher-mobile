package net.millida.launcher.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import net.millida.launcher.core.hosting.PlayedServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A friend's server from /hosting/played-servers (desktop FriendServers.tsx). */
class PlayedServerTest {

    @Test
    fun `сервер друга читается, чужая картинка и строка без id отбрасываются`() {
        val row = Json.parseToJsonElement(
            """{"id":"s1","name":"","address":"fun.millida.net","version":"1.21.1","status":"RUNNING","playersOnline":3,"maxPlayers":20,
               "icon":"http://evil/x.png","owner":"Kirill","paidByOwner":true,"role":"member"}""",
        ).jsonObject
        val server = PlayedServer.of(row)!!
        assertEquals("без имени — адрес", "fun.millida.net", server.name)
        assertTrue(server.running && server.paidByOwner)
        assertNull("только https-картинки", server.icon)
        assertNull(PlayedServer.of(Json.parseToJsonElement("""{"name":"x"}""").jsonObject))
    }
}
