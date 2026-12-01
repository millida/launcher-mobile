package net.millida.launcher.core

import net.millida.launcher.core.catalog.ContentKind
import net.millida.launcher.core.loader.LoaderKind
import net.millida.launcher.core.profile.ContentFile
import net.millida.launcher.core.profile.ModList
import net.millida.launcher.core.profile.Profile
import org.junit.Assert.assertEquals
import org.junit.Test

/** The copied mod list (desktop modList.test.ts). */
class ModListTest {

    private fun mod(name: String, title: String = "", version: String = "", enabled: Boolean = true) =
        ContentFile(name = name, kind = ContentKind.MOD, sizeBytes = 1, enabled = enabled, modId = "", title = title, version = version)

    @Test
    fun `список модов с версиями сверху и выключенными отдельно`() {
        val profile = Profile(id = "p", name = "Моя", gameVersion = "1.20.1", loader = LoaderKind.FABRIC, loaderVersion = "0.15.11")
        val text = ModList.format(profile, listOf(mod("sodium.jar", "Sodium", "0.5.8"), mod("dungeons-and-taverns-3.0.3.f.jar"), mod("jei.jar.disabled", "JEI", enabled = false)))
        assertEquals(
            "Minecraft 1.20.1 · Fabric 0.15.11 · 2 мода\n\nDungeons and taverns\nSodium — 0.5.8\n\nВыключены:\nJEI",
            text,
        )
    }
}
