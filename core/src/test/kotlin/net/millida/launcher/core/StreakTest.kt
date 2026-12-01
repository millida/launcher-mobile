package net.millida.launcher.core

import kotlinx.serialization.json.Json
import net.millida.launcher.core.mojang.MojangJson
import net.millida.launcher.core.rubies.DailyLadder
import net.millida.launcher.core.rubies.DailyStatus
import net.millida.launcher.core.rubies.LadderStep
import net.millida.launcher.core.rubies.RubyReward
import net.millida.launcher.core.rubies.Streak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The New Year calendar v3 (desktop streak.ts). */
class StreakTest {

    private fun step(at: Int, free: String, plus: String = "locked", value: Long = 0) =
        LadderStep(at, listOf(RubyReward(kind = "ITEM", value = value)), listOf(RubyReward(kind = "RUBIES", amount = 50)), free, plus)

    @Test
    fun `огонёк, вехи и финал`() {
        val ladder = DailyLadder(
            fire = 4, litToday = false, final = 21,
            steps = listOf(step(3, "claimed"), step(5, "future", value = 300), step(21, "future")),
        )
        assertEquals("сегодняшний вход ещё не засчитан — веха 5 завтра", 0, Streak.daysTo(ladder, 5))
        assertEquals(5, Streak.nextStep(ladder)?.at)
        assertEquals(Streak.Goal.Ahead(16), Streak.goal(ladder))
        assertEquals(Streak.Goal.Lost, Streak.goal(ladder.copy(steps = listOf(step(21, "missed")))))
        assertEquals(300L to false, Streak.value(ladder.steps[1].free))
        assertEquals(listOf(3 to true), Streak.ready(ladder.copy(steps = listOf(step(3, "claimed", "ready")))))
        assertEquals("у подписчика сгорает и строка PLUS", 2, Streak.lost(ladder.copy(steps = listOf(step(7, "missed", "missed"))), own = true).size)
    }

    @Test
    fun `ответ службы с календарём читается`() {
        val status = MojangJson.decodeFromString(
            DailyStatus.serializer(),
            """{"season":{"day":1,"cells":31,"theme":"newyear"},"ladder":{"fire":1,"litToday":true,"final":21,"daysLeft":30,
               "steps":[{"at":3,"free":[{"kind":"ITEM","value":150,"estimated":true,"exclusive":false}],"plus":[],"freeState":"future","plusState":"locked"}],
               "restore":{"missed":2,"lost":0,"from":"a","to":"b","price":200,"cost":0,"fire":3},"restoreUsed":false}}""",
        )
        assertTrue(status.newYear)
        assertEquals(0L, status.ladder?.restore?.cost)
        assertEquals(150L to true, Streak.value(status.ladder!!.steps.single().free))
        Json.parseToJsonElement("{}")
    }
}
