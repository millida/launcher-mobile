package net.millida.launcher.core

import net.millida.launcher.core.account.Unauthorized
import net.millida.launcher.core.rubies.DiscordReward
import net.millida.launcher.core.rubies.RubiesError
import net.millida.launcher.core.rubies.SocialTasks
import net.millida.launcher.core.rubies.TaskFailure
import net.millida.launcher.core.rubies.TaskKind
import net.millida.launcher.core.rubies.TaskOpened
import net.millida.launcher.core.rubies.TelegramReward
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * The shop's social tasks (desktop `taskRules.test.ts`).
 *
 * | вход                                                  | вердикт                                         |
 * | ----------------------------------------------------- | ----------------------------------------------- |
 * | «уже получил» / 409                                   | TAKEN — повторять бессмысленно                  |
 * | сессия Millida истекла / 401 / 403                    | AUTH — войти заново, подписка ни при чём        |
 * | таймаут / нет сети / 5xx / «не ответил»               | NET — можно сразу повторить                     |
 * | любой другой отказ службы                             | MISS — подписки ещё не видно                    |
 * | открытые шаги: свежие / старше 30 мин / из будущего   | помним / забыты / забыты                        |
 * | мусор вместо сохранённого                             | ничего не открыто                               |
 * | награды в шапке                                       | только невыполненные                            |
 */
class SocialTasksTest {

    @Test
    fun `отказ проверки сводится к тому, что сказать на плитке`() {
        val cases = listOf(
            RubiesError("Этот Telegram уже получил награду") to TaskFailure.TAKEN,
            RubiesError("Подписка не проверилась", IOException("сервер ответил 409")) to TaskFailure.TAKEN,
            Unauthorized() to TaskFailure.AUTH,
            RubiesError("Подписка не проверилась", IOException("сервер ответил 403")) to TaskFailure.AUTH,
            RubiesError("Подписка не проверилась", SocketTimeoutException("timeout")) to TaskFailure.NET,
            RubiesError("Подписка не проверилась", UnknownHostException("api.millida.net")) to TaskFailure.NET,
            RubiesError("Подписка не проверилась", IOException("сервер ответил 502")) to TaskFailure.NET,
            RubiesError("Telegram не ответил, попробуй позже") to TaskFailure.NET,
            RubiesError("Подписка не найдена") to TaskFailure.MISS,
        )
        for ((error, why) in cases) assertEquals(error.message + " / " + error.cause?.message, why, SocialTasks.claimFailure(error))
    }

    @Test
    fun `открытые шаги помнятся полчаса`() {
        val now = 10_000_000L
        val opened = mapOf(TaskKind.TELEGRAM to TaskOpened(link = true), TaskKind.DISCORD to TaskOpened(join = true))
        val saved = SocialTasks.serializeOpened(opened, now)

        assertEquals(opened, SocialTasks.parseOpened(saved, now + 60_000))
        val none = TaskKind.entries.associateWith { TaskOpened() }
        assertEquals("через полчаса человек мог забыть", none, SocialTasks.parseOpened(saved, now + SocialTasks.OPENED_TTL_MS + 1))
        assertEquals("часы ушли назад", none, SocialTasks.parseOpened(saved, now - 1))
        assertEquals(none, SocialTasks.parseOpened("{broken", now))
        assertEquals(none, SocialTasks.parseOpened(null, now))
        assertEquals(none, SocialTasks.parseOpened("""{"at":"x"}""", now))
    }

    @Test
    fun `в шапке сумма только невыполненных`() {
        assertEquals(800L, SocialTasks.totalReward(TelegramReward(available = true, amount = 300), DiscordReward(available = true, amount = 500)))
        assertEquals(500L, SocialTasks.totalReward(TelegramReward(available = true, amount = 300, claimed = true), DiscordReward(available = true, amount = 500)))
        assertEquals(0L, SocialTasks.totalReward(null, null))
    }
}
