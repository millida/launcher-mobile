package net.millida.launcher.core

import net.millida.launcher.core.catalog.ContentKind
import net.millida.launcher.core.content.ContentSafety
import net.millida.launcher.core.content.MillidaAddons
import net.millida.launcher.core.profile.ProfileContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MillidaAddonsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var layout: GameLayout
    private lateinit var profileDir: File

    @Before
    fun start() {
        layout = GameLayout(tmp.newFolder("store")).also { it.ensure() }
        profileDir = layout.profileDir("build").also { it.mkdirs() }
    }

    /** The cases the desktop pins (safety.rs): an add-on is told from our mod and from strangers. */
    @Test
    fun `an add-on of the Millida mod is told from our mod and from strangers`() {
        val classes = listOf("com/example/EntitlementsMixin.class")
        val cases = listOf(
            Case(
                "the unlocker as published",
                listOf("fabric.mod.json" to """{"id":"millidaunlocker","depends":{"fabricloader":">=0.16","millida":"*"}}""") + classes.map { it to "" },
                true,
            ),
            Case("a new id does not hide the dependency", listOf("fabric.mod.json" to """{"id":"totally-not-it","suggests":{"millida":"*"}}"""), true),
            Case("Quilt lists dependencies as an array", listOf("quilt.mod.json" to """{"quilt_loader":{"id":"x","depends":[{"id":"millida"}]}}"""), true),
            Case(
                "Forge names the dependency in its own section",
                listOf("META-INF/mods.toml" to "[[mods]]\nmodId=\"addon\"\n[[dependencies.addon]]\n    modId = \"millida\"\n"),
                true,
            ),
            Case(
                "our own jar, whatever version, is never an add-on",
                listOf("fabric.mod.json" to """{"id":"millida","depends":{"millida":"*"}}""", "net/millida/core/MillidaCore.class" to ""),
                false,
            ),
            Case("an ordinary mod", listOf("fabric.mod.json" to """{"id":"sodium","depends":{"minecraft":"*"}}"""), false),
            Case("only the exact id of our mod counts", listOf("fabric.mod.json" to """{"id":"x","depends":{"millida-ish":"*"}}"""), false),
            Case("broken metadata is not an add-on", listOf("fabric.mod.json" to "{not json"), false),
        )
        for (case in cases) {
            assertEquals(case.why, case.want, MillidaAddons.patches(case.entries.map { it.first }) { name -> case.entries.firstOrNull { it.first == name }?.second })
        }
    }

    @Test
    fun `a jar on disk is read the same way`() {
        val addon = File(tmp.root, "unlocker.jar")
        ZipOutputStream(addon.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("fabric.mod.json"))
            zip.write("""{"id":"unlocker","depends":{"millida":"*"}}""".toByteArray())
            zip.closeEntry()
        }
        assertTrue(MillidaAddons.patchesJar(addon))
        assertFalse(MillidaAddons.patchesJar(File(tmp.root, "missing.jar")))
    }

    @Test
    fun `the pre-launch step turns off the add-ons and keeps the rest enabled`() {
        val mods = File(profileDir, ContentKind.MOD.folder).also { it.mkdirs() }
        writeJar(File(mods, "unlocker.jar"), "fabric.mod.json" to """{"id":"unlocker","depends":{"millida":"*"}}""")
        writeJar(File(mods, "millida.jar"), "fabric.mod.json" to """{"id":"millida","depends":{"millida":"*"}}""", "net/millida/core/MillidaCore.class" to "")
        writeJar(File(mods, "sodium.jar"), "fabric.mod.json" to """{"id":"sodium"}""")

        val report = ContentSafety(layout).disableMillidaPatches(profileDir)

        assertEquals(listOf("unlocker.jar"), report.disabled)
        assertTrue(report.failed.isEmpty())
        val enabled = ProfileContent(layout).list(profileDir, ContentKind.MOD).associate { it.name to it.enabled }
        assertEquals(mapOf("unlocker.jar.disabled" to false, "millida.jar" to true, "sodium.jar" to true), enabled)
    }

    private data class Case(val why: String, val entries: List<Pair<String, String>>, val want: Boolean)

    private fun writeJar(file: File, vararg entries: Pair<String, String>) {
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, body) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.toByteArray())
                zip.closeEntry()
            }
        }
    }
}
