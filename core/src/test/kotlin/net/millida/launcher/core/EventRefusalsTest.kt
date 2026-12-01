package net.millida.launcher.core

import net.millida.launcher.core.account.MillidaRefusal
import net.millida.launcher.core.rubies.EventRefusals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

/** The event's 409s carry a machine code: it, not the Russian phrase, picks the text. */
class EventRefusalsTest {

    @Test
    fun `известный код 409 даёт свой текст`() {
        val refusal = MillidaRefusal("Финальную вещь докупить нельзя", 409, "FINAL_ITEM")
        assertEquals("Финальную вещь сезона докупить нельзя", EventRefusals.text(refusal))
    }

    @Test
    fun `чужой статус, неизвестный код и обычная ошибка не трогаются`() {
        assertNull(EventRefusals.text(MillidaRefusal("нет", 403, "NO_FRAGMENTS")))
        assertNull(EventRefusals.text(MillidaRefusal("занято", 409, "SOMETHING_ELSE")))
        assertNull(EventRefusals.text(MillidaRefusal("занято", 409, null)))
        assertNull(EventRefusals.text(IOException("http 409: FINAL_ITEM")))
    }
}

class WardrobeQuoteTest {
    @Test
    fun `одна причина у всех вещей называется, разные — общая фраза`() {
        val quote = net.millida.launcher.core.rubies.WardrobeQuote(mapOf("a" to null, "b" to null), mapOf("a" to "calendar", "b" to "calendar"))
        assertEquals("Только в календаре", quote.refusal(listOf("a", "b")))
        val mixed = net.millida.launcher.core.rubies.WardrobeQuote(mapOf("a" to null, "b" to null), mapOf("a" to "calendar", "b" to "owned"))
        assertEquals("Эта вещь уже твоя или снята с продажи", mixed.refusal(listOf("a", "b")))
        val partial = net.millida.launcher.core.rubies.WardrobeQuote(mapOf("a" to null, "b" to null), mapOf("a" to "off"))
        assertEquals("Эта вещь уже твоя или снята с продажи", partial.refusal(listOf("a", "b")))
    }
}

class PartyChatTest {
    @Test
    fun `строка чата пати чистится и обрезается, новые снизу`() {
        assertEquals("привет всем", net.millida.launcher.core.party.PartyChat.clean("  привет\u0007всем \n"))
        assertEquals(300, net.millida.launcher.core.party.PartyChat.clean("a".repeat(500)).length)
        val lines = listOf(3L, 1L, 2L).map { net.millida.launcher.core.party.PartyChatLine(id = "$it", at = it, text = "$it") }
        assertEquals(listOf("2", "3"), net.millida.launcher.core.party.PartyChat.recent(lines, 2).map { it.text })
        val party = net.millida.launcher.core.mojang.MojangJson.decodeFromString(
            net.millida.launcher.core.party.Party.serializer(),
            """{"id":"p","voice":[{"userId":"u","muted":true}],"chat":[{"id":"1","text":"hi","system":true}],"room":{"open":true}}""",
        )
        assertEquals(true, party.voice.single().muted)
        assertEquals(true, party.room?.open)
    }
}
