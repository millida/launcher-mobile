package net.millida.launcher.core

import net.millida.launcher.core.packs.PackContents
import org.junit.Assert.assertEquals
import org.junit.Test

/** «Состав» lists the three folders and counts the rest (desktop pack_contents.rs). */
class PackContentsTest {

    @Test
    fun `архив каталога по папкам`() {
        val contents = PackContents.of(
            listOf("mods/jei.jar", "config/jei.toml", "shaderpacks/BSL.zip", "saves/World/level.dat", "mods/sub/x.jar", "mods/", "Mods/Big.jar", "resourcepacks/Faithful.zip", "mods/AppleSkin.jar"),
        )
        assertEquals(listOf("AppleSkin.jar", "jei.jar"), contents.mods)
        assertEquals(listOf("Faithful.zip"), contents.resourcepacks)
        assertEquals(listOf("BSL.zip"), contents.shaderpacks)
        assertEquals("конфиг, мир, вложенный мод и чужая папка", 4, contents.bundled)
    }
}
