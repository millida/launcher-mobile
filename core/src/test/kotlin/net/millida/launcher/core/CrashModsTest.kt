package net.millida.launcher.core

import net.millida.launcher.core.content.ModCompat
import net.millida.launcher.core.logs.CrashMods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashModsTest {

    private fun fabric(vararg details: String): String = buildString {
        appendLine("[main/ERROR]: Incompatible mods found!")
        appendLine("net.fabricmc.loader.impl.FormattedException: Some of your mods are incompatible with the game or each other!")
        appendLine("More details:")
        details.forEach { appendLine("\t - $it") }
    }

    @Test
    fun `мод, которому нужна другая версия игры, называется виновником`() {
        val found = CrashMods.find(fabric("Mod 'MezzConfig' (mezz_config) 0.6.3 requires version 26.3 of 'Minecraft' (minecraft), but only the wrong version is present: 26.2!"))
        assertEquals(listOf("mezz_config"), found.map { it.id })
        assertEquals(ModCompat.Kind.GAME, found.single().kind)
    }

    @Test
    fun `недостающая зависимость называет мод, которому она нужна, и помечена как отсутствующая`() {
        val found = CrashMods.find(fabric("Mod 'ZakoOpt' (zakoopt) 2.0.4 requires any version of immediatelyfast, which is missing!"))
        assertEquals("zakoopt", found.single().id)
        assertTrue(found.single().missingOnly)
        assertEquals("immediatelyfast", found.single().other)
    }

    @Test
    fun `Fabric API и загрузчик никогда не виновники`() {
        val found = CrashMods.find(fabric("Mod 'Fabric API' (fabric-api) 0.92.12+1.20.1 requires version 0.16.10 or later of mod 'Fabric Loader' (fabricloader), but only the wrong version is present: 0.16.0!"))
        assertTrue(found.isEmpty())
    }

    @Test
    fun `сбой миксина называет мод по его же строке`() {
        val log = """
            [main/ERROR]: Mixin apply for mod fpsflow failed fpsflow.mixins.json:entity.EntityRenderManagerMixin from mod fpsflow -> net.minecraft.class_898: org.spongepowered.asm.mixin.injection.throwables.InvalidInjectionException
            net.fabricmc.loader.impl.FormattedException: java.lang.RuntimeException: Mixin transformation of net.minecraft.class_310 failed
        """.trimIndent()
        assertEquals(listOf("fpsflow"), CrashMods.find(log).map { it.id })
    }

    @Test
    fun `без названия мода ничего не предлагается`() {
        assertTrue(CrashMods.find("java.lang.RuntimeException: Mixin transformation of net.minecraft.class_310 failed").isEmpty())
        assertTrue(CrashMods.find("обычный лог без ошибок").isEmpty())
    }
}
