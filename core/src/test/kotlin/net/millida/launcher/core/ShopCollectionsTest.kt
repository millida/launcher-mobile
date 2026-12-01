package net.millida.launcher.core

import kotlinx.serialization.json.Json
import net.millida.launcher.core.cosmetics.CosmeticItem
import net.millida.launcher.core.rubies.ShopCollections
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** Shop collections (desktop collectionData.test.ts). */
class ShopCollectionsTest {

    @Test
    fun `коллекции по порядку службы, закончившиеся не показываются`() {
        val raw = Json.parseToJsonElement(
            """{"collections":[{"id":"b","title":"Флорида","items":["HAT","CAPE~red"],"order":2},
               {"id":"a","order":1,"items":[]},{"id":"old","to":"2026-01-01T00:00:00Z"},{"title":"без id"}]}""",
        )
        val list = ShopCollections.parse(raw, Instant.parse("2026-11-27T00:00:00Z"))
        assertEquals(listOf("a", "b"), list.map { it.id })
        assertEquals("без названия — id", "a", list[0].title)
    }

    @Test
    fun `состав из каталога, расцветка считается за свою вещь`() {
        val collection = ShopCollections.parse(Json.parseToJsonElement("""{"collections":[{"id":"c","items":["WINGS","HAT"]}]}"""))[0]
        val catalog = listOf(
            CosmeticItem(id = "HAT", name = "Hat", slot = "HAT"),
            CosmeticItem(id = "WINGS~gold", name = "Wings", slot = "WINGS", baseId = "WINGS"),
            CosmeticItem(id = "WINGS~red", name = "Wings", slot = "WINGS", baseId = "WINGS"),
            CosmeticItem(id = "CAP", name = "Cap", slot = "HAT"),
        )
        assertEquals(listOf("WINGS~gold", "HAT"), ShopCollections.members(collection, catalog).map { it.id })
    }
}
