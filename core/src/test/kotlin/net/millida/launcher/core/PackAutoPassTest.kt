package net.millida.launcher.core

import net.millida.launcher.core.packs.PackAutoPass
import net.millida.launcher.core.packs.PackAutoPass.Skip
import org.junit.Assert.assertEquals
import org.junit.Test

/** The background update of catalogue builds (desktop packAutoUpdate.test.ts). */
class PackAutoPassTest {

    @Test
    fun `фон берёт только то, во что играют, и не по мобильной сети`() {
        val now = 100L * 24 * 3600 * 1000
        val day = 24 * 3600 * 1000L
        fun skip(allowed: Boolean = true, due: Boolean = true, played: Long = now - day, metered: Boolean = false, busy: Boolean = false, failed: Boolean = false) =
            PackAutoPass.skip(allowed, due, played, now, metered, busy, failed)
        assertEquals(null, skip())
        assertEquals(Skip.OFF, skip(allowed = false))
        assertEquals(Skip.CURRENT, skip(due = false))
        assertEquals("не играл две недели — гигабайты не нужны", Skip.NOT_PLAYED, skip(played = now - 15 * day))
        assertEquals(Skip.NOT_PLAYED, skip(played = 0))
        assertEquals("мобильная сеть", Skip.METERED, skip(metered = true))
        assertEquals(Skip.BUSY, skip(busy = true))
        assertEquals("уже не вышло — ждём «Играть»", Skip.FAILED, skip(failed = true))
    }
}
