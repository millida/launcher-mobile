package net.millida.launcher.core

import kotlinx.serialization.json.Json
import net.millida.launcher.core.support.BugAck
import net.millida.launcher.core.support.BugReplies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Replies to bug reports (desktop bugReplies.test.ts): our words, the service's version and advice. */
class BugRepliesTest {

    @Test
    fun `ответ на баг своими словами`() {
        assertEquals("Починили в версии 1.4.12 — обновись", BugReplies.text(BugAck("fixed", null, "1.4.12")))
        assertEquals("Знаем об этой проблеме, чиним. Выключи шейдеры", BugReplies.text(BugAck("ack", " Выключи шейдеры ", null)))
        assertEquals("кривая версия — без неё", "Знаем об этой проблеме, чиним", BugReplies.text(BugAck("fixed", null, "1.4<script>")))
        assertNull(BugReplies.ack(Json.parseToJsonElement("""{"kind":"other"}""")))
    }

    @Test
    fun `при старте не больше двух исправлений`() {
        val items = Json.parseToJsonElement(
            """[{"id":"a","kind":"fixed","version":"1.2"},{"id":"b","kind":"ack","version":"1.3"},{"id":"c","kind":"fixed","version":"x"},
               {"id":"d","kind":"fixed","version":"1.4.1"},{"id":"e","kind":"fixed","version":"1.5"}]""",
        )
        assertEquals(listOf("a", "d"), BugReplies.pick(items).map { it.id })
    }
}
