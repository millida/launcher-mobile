package net.millida.launcher.core

import net.millida.launcher.core.friends.ChatSafety
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

/** The chat's swear filter and ban refusals, as on the desktop (chatProfanity.test.ts). */
class ChatSafetyTest {

    @Test
    fun `мат прячется, обычные слова нет`() {
        val cases = listOf(
            "ну ты сука" to "ну ты с***",
            "блять опять" to "б**** опять",
            "fuck this" to "f*** this",
            "с у к а" to "с у к а",
            "хуууй" to "х****",
            "x0у" to "x0у",
            "употреблять хлеб и скипидар" to "употреблять хлеб и скипидар",
            "хулиган в сукне" to "хулиган в сукне",
            "застрахуй дом" to "застрахуй дом",
            "нахуй" to "н****",
            "распиздяй" to "р********",
            "выблядок" to "в*******",
            "заебал" to "з*****",
        )
        for ((text, want) in cases) assertEquals(text, want, ChatSafety.mask(text))
    }

    @Test
    fun `корень внутри обычного слова не маскируется`() {
        val cases = listOf(
            "до корабля два рубля" to "до корабля два рубля",
            "сабля и дирижабля" to "сабля и дирижабля",
            "дебаты и ребалансировка" to "дебаты и ребалансировка",
        )
        for ((text, want) in cases) assertEquals(text, want, ChatSafety.mask(text))
    }

    @Test
    fun `отказ из-за бана показывается как есть`() {
        val ban = IOException("Отправить не вышло", IOException("сервер: Доступ к чатам ограничен до 30.11: спам"))
        assertEquals("Доступ к чатам ограничен до 30.11: спам", ChatSafety.banReason(ban))
        assertNull(ChatSafety.banReason(IOException("timeout")))
    }
}
