package net.millida.launcher.core.game

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VideoSettingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun options(text: String, force: Boolean): Map<String, String> {
        val dir = folder.newFolder()
        java.io.File(dir, "options.txt").writeText(text)
        VideoSettings.applySafeDefaults(dir, force)
        return java.io.File(dir, "options.txt").readLines().associate { it.substringBefore(':') to it.substringAfter(':') }
    }

    @Test
    fun `тяжёлая графика сборки 1_7_10 гасится`() {
        data class Case(val key: String, val expected: String, val why: String)

        val forced = options("fancyGraphics:true\nclouds:true\nrenderDistance:16\nmipmapLevels:4\nfboEnable:true", force = true)
        val cases = listOf(
            Case("fancyGraphics", "false", "1.7.10 не знает graphicsMode — без своего ключа красивая графика оставалась"),
            Case("clouds", "false", "облака 1.7.10 живут под clouds, не renderClouds"),
            Case("renderDistance", "6", "дальность из options.txt сборки — главный расход памяти на чанки"),
            Case("mipmapLevels", "0", "мипмапы раздувают атлас текстур сотен модов"),
            Case("fboEnable", "false", "кадр из своего буфера на GLES не выводится — серый экран цвета тумана вместо мира"),
        )
        for (case in cases) {
            assertEquals(case.why, case.expected, forced[case.key])
        }
    }

    @Test
    fun `без принуждения выбор игрока остаётся`() {
        val kept = options("fancyGraphics:true\nrenderDistance:12", force = false)
        assertEquals("игрок сам включил красивую графику — не трогаем", "true", kept["fancyGraphics"])
        assertEquals("дальность игрока не трогаем", "12", kept["renderDistance"])
        assertEquals("недостающий ключ дописан", "false", kept["clouds"])
    }

    @Test
    fun `язык игры берётся из лаунчера и не перезаписывает выбор игрока`() {
        val fresh = folder.newFolder()
        assertEquals("нет файла — язык лаунчера", true, VideoSettings.setLanguageIfUnset(fresh, "uk"))
        assertEquals("lang:uk_ua", java.io.File(fresh, "options.txt").readLines().single { it.startsWith("lang:") })
        val own = folder.newFolder()
        java.io.File(own, "options.txt").writeText("lang:de_de\nfov:70")
        assertEquals("свой язык игрока остаётся", false, VideoSettings.setLanguageIfUnset(own, "ru"))
        assertEquals("lang:de_de", java.io.File(own, "options.txt").readLines().first())
        assertEquals("ru_ru", VideoSettings.gameLang("ru"))
        assertEquals("en_us", VideoSettings.gameLang("en"))
    }

    private fun lite(text: String, distance: Int): Map<String, String> {
        val dir = folder.newFolder()
        java.io.File(dir, "options.txt").writeText(text)
        VideoSettings.applyLite(dir, distance)
        return java.io.File(dir, "options.txt").readLines().associate { it.substringBefore(':') to it.substringAfter(':') }
    }

    @Test
    fun `лёгкий режим только снижает`() {
        val big = lite("renderDistance:16\nsimulationDistance:12\nparticles:0\nentityDistanceScaling:1.0", 5)
        assertEquals("дальность режется до потолка", "5", big["renderDistance"])
        assertEquals("дальность симуляции тоже", "5", big["simulationDistance"])
        assertEquals("частицы на минимум", "2", big["particles"])
        assertEquals("дальние существа вполовину", "0.5", big["entityDistanceScaling"])

        val small = lite("renderDistance:3\nsimulationDistance:4\nparticles:2\nentityDistanceScaling:0.25", 5)
        assertEquals("меньшее значение игрока остаётся", "3", small["renderDistance"])
        assertEquals("и симуляции", "4", small["simulationDistance"])
        assertEquals("0.25", small["entityDistanceScaling"])

        val empty = lite("lang:ru_ru", 4)
        assertEquals("без записей ставится потолок", "4", empty["renderDistance"])
        assertEquals("ru_ru", empty["lang"])
    }
}
