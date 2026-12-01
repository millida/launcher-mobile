package net.millida.launcher.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import net.millida.launcher.core.loader.LoaderKind
import net.millida.launcher.core.mojang.MojangJson
import net.millida.launcher.core.packs.FtbPacks
import net.millida.launcher.core.packs.PackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** FTB packs (desktop ftb.rs tests): only client files from known hosts, inside the build. */
class FtbPacksTest {

    private fun json(text: String): JsonObject = MojangJson.parseToJsonElement(text).jsonObject

    private fun file(path: String, url: String, serverOnly: Boolean = false, name: String = "a.jar") =
        json("""{"path":"$path","name":"$name","url":"$url","sha1":"${"a".repeat(40)}","size":5,"serveronly":$serverOnly}""")

    @Test
    fun `файлы берутся только с известных адресов и внутри сборки`() {
        val ok = FtbPacks.fileOf(file("./mods/", "https://edge.forgecdn.net/files/1/2/a.jar"))!!
        assertEquals("mods/a.jar", ok.path)
        assertNull("серверные файлы в клиентскую сборку не идут", FtbPacks.fileOf(file("./mods/", "https://edge.forgecdn.net/x", serverOnly = true)))
        assertTrue("чужой адрес", runCatching { FtbPacks.fileOf(file("./mods/", "https://evil.example/a.jar")) }.isFailure)
        assertTrue("путь наружу", runCatching { FtbPacks.fileOf(file("../../", "https://edge.forgecdn.net/x")) }.isFailure)
        assertNull("файлы лаунчера сборка не пишет", FtbPacks.fileOf(file("./", "https://edge.forgecdn.net/x", name = "millida-settings.json")))
    }

    @Test
    fun `новейший релиз по времени, загрузчик и игра из манифеста`() {
        val pack = json("""{"id":7,"name":"Stoneblock","versions":[{"id":1,"name":"1.10","type":"release","released":100},{"id":2,"name":"1.9","type":"release","released":200},{"id":3,"name":"2.0b","type":"beta","released":300}]}""")
        val version = FtbPacks.latestRelease(pack)!!
        assertEquals("2", version["id"].toString())
        val manifest = json("""{"targets":[{"type":"game","name":"minecraft","version":"1.20.1"},{"type":"modloader","name":"forge","version":"47.2.0"}],"files":[{"path":"./mods/","name":"a.jar","url":"https://edge.forgecdn.net/a.jar","sha1":"${"b".repeat(40)}"}]}""")
        val plan = FtbPacks.plan(7, pack, version, manifest)
        assertEquals("1.20.1", plan.gameVersion)
        assertEquals(LoaderKind.FORGE, plan.loader)
        assertEquals(PackSource.FTB, plan.source)
        assertEquals(listOf("mods/a.jar"), plan.files.map { it.path })
        assertTrue("неизвестный загрузчик", runCatching { FtbPacks.loaderOf(json("""{"targets":[{"type":"modloader","name":"liteloader","version":"1"}]}""")) }.isFailure)
    }
}
