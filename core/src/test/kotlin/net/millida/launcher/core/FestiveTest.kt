package net.millida.launcher.core

import net.millida.launcher.core.rubies.Festive
import net.millida.launcher.core.rubies.FestiveScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** The festive season by the service's clock (desktop festive.test.ts). */
class FestiveTest {
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    @Test
    fun `сезон по московским суткам службы`() {
        assertEquals("01.12 00:00 МСК — уже зима", FestiveScene.WINTER, Festive.scene(ms("2026-11-30T21:00:00Z"), 0, 0))
        assertNull("30.11 23:59 МСК — ещё нет", Festive.scene(ms("2026-11-30T20:59:00Z"), 0, 0))
        assertEquals(FestiveScene.NEWYEAR, Festive.scene(ms("2026-12-31T12:00:00Z"), 0, 0))
        assertEquals(FestiveScene.NEWYEAR, Festive.scene(ms("2027-01-02T12:00:00Z"), 0, 0))
        assertEquals(FestiveScene.WINTER, Festive.scene(ms("2027-01-20T12:00:00Z"), 0, 0))
        assertNull(Festive.scene(ms("2027-01-20T21:00:00Z"), 0, 0))
    }

    @Test
    fun `без службы — только подтверждённый сезон`() {
        val until = Festive.until(ms("2026-12-05T10:00:00Z"))
        assertEquals(ms("2027-01-20T21:00:00Z"), until)
        assertEquals(FestiveScene.WINTER, Festive.scene(null, until, ms("2026-12-10T10:00:00Z")))
        assertNull("перевод даты без службы тему не включает", Festive.scene(null, 0, ms("2026-12-10T10:00:00Z")))
        assertEquals(0L, Festive.until(ms("2026-11-20T10:00:00Z")))
    }
}
