package net.millida.launcher.core

import net.millida.launcher.core.profile.OldLogs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Old logs are the only thing the cleanup touches (desktop diskusage.rs). */
class OldLogsTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `удаляются только старые логи и отчёты о вылетах`() {
        val now = 1_800_000_000_000L
        val old = now - 20L * 24 * 3600 * 1000
        val root = temp.newFolder("profiles")
        fun file(path: String, at: Long, bytes: Int = 10) = File(root, path).apply { parentFile.mkdirs(); writeBytes(ByteArray(bytes)); setLastModified(at) }
        file("a/logs/2026-01-01.log.gz", old)
        file("a/crash-reports/crash.txt", old, 5)
        val fresh = file("a/logs/latest.log", now)
        val world = file("a/saves/w/level.dat", old)
        val mod = file("b/mods/x.jar", old)
        assertEquals(15L, OldLogs.size(root, now))
        assertEquals(15L, OldLogs.clean(root, now))
        assertTrue(fresh.exists() && world.exists() && mod.exists())
        assertEquals(0L, OldLogs.size(root, now))
    }
}
