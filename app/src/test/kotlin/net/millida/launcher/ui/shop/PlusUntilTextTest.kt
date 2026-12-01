package net.millida.launcher.ui.shop

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class PlusUntilTextTest {

    @Test
    fun `срок подписки в чипе называет год, когда он не текущий`() {
        data class Case(val paidUntil: String?, val now: String, val expected: String?, val why: String)

        listOf(
            Case(
                "2027-10-25T21:30:00Z",
                "2026-12-01T09:00:00Z",
                "26.10.2027",
                "годовой DIAMOND до 26.10.2027 в декабре 2026 выглядел как «до 26.10» — будто давно истёк",
            ),
            Case("2026-12-28T09:00:00Z", "2026-12-01T09:00:00Z", "28.12", "в текущем году год лишний, чип узкий"),
            Case(
                "2026-12-31T22:00:00Z",
                "2026-12-01T09:00:00Z",
                "01.01.2027",
                "год берётся по Москве, как и сама дата: по UTC это ещё 31 декабря",
            ),
            Case(null, "2026-12-01T09:00:00Z", null, "без срока чип не подписывается"),
            Case("не дата", "2026-12-01T09:00:00Z", null, "битая строка сервиса не роняет экран"),
        ).forEach { case ->
            assertEquals(case.why, case.expected, untilText(case.paidUntil, Instant.parse(case.now)))
        }
    }
}
