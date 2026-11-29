package net.millida.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeldStartTest {

    private val held = HeldStart("hydra-26-2", "go.example.net:25570", "Сервер «Имя»", 1_000_000L)

    @Test
    fun `отложенный запуск переживает перезапуск лаунчера`() {
        val cases = listOf(
            held to "сервер с портом и русским именем",
            held.copy(serverAddress = "", serverName = "") to "сборка без сервера",
            held.copy(serverName = "") to "адрес без имени",
        )
        for ((start, why) in cases) assertEquals(why, start, HeldStart.decode(start.encode()))
        assertEquals(
            "перенос строки в имени сервера не ломает запись",
            "две строки",
            HeldStart.decode(held.copy(serverName = "две\nстроки").encode())?.serverName,
        )
    }

    @Test
    fun `битая запись не запускает игру`() {
        for (raw in listOf(null, "", "a", "a\nb\nc\nне число", "\nb\nc\n1", "a\nb\nc\n1\nлишнее")) {
            assertNull("запись «$raw»", HeldStart.decode(raw))
        }
    }

    @Test
    fun `игра запускается сама только пока её ещё ждут`() {
        data class Case(val now: Long, val due: Boolean, val why: String)

        val cases = listOf(
            Case(held.readyAtMs, true, "игрок вернулся сразу"),
            Case(held.readyAtMs + HeldStart.KEEP_MS, true, "ровно час ещё ждём"),
            Case(held.readyAtMs + HeldStart.KEEP_MS + 1, false, "через час игрок пришёл уже за другим"),
            Case(held.readyAtMs - 1, false, "часы перевели назад"),
        )
        for (case in cases) assertEquals(case.why, case.due, held.due(case.now))
    }
}
