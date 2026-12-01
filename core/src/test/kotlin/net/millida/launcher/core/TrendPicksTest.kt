package net.millida.launcher.core

import kotlinx.serialization.json.Json
import net.millida.launcher.core.cosmetics.CosmeticCatalog
import net.millida.launcher.core.cosmetics.CosmeticItem
import net.millida.launcher.core.cosmetics.CosmeticSections
import net.millida.launcher.core.cosmetics.EmoteBubble
import net.millida.launcher.core.cosmetics.EmoteBubble.Mood
import net.millida.launcher.core.cosmetics.TREND_TAG
import net.millida.launcher.core.rubies.trendCards
import net.millida.launcher.core.rubies.trendCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «В тренде» (desktop bd36bf56): catalogue picks in the wardrobe, the shop and the lobby.
 *
 * | вход                                               | вердикт                                          |
 * | -------------------------------------------------- | ------------------------------------------------ |
 * | `tags` в каталоге: строки / мусор / нет            | метки / пропущены / пусто                        |
 * | чип «В тренде»                                     | только эмоции с меткой TREND                     |
 * | полка магазина: цена службы / нет цены / своя      | продаётся по ней / не показана / «Надеть»        |
 * | настроение по коду: NELUBOV («любовь» по слову)    | грусть из таблицы, а не по названию              |
 */
class TrendPicksTest {

    private fun emote(id: String, tags: List<String> = listOf(TREND_TAG), price: Int? = 200, access: String = "PURCHASE") =
        CosmeticItem(id = id, name = id, slot = "EMOTE", access = access, priceRubies = price, tags = tags)

    @Test
    fun `метки каталога читаются, мусор пропускается`() {
        val items = CosmeticCatalog.parseItems(
            Json.parseToJsonElement(
                """[{"id":"MOG","slot":"EMOTE","tags":["TREND"," ",5]},{"id":"WAVE","slot":"EMOTE"},{"id":"X","slot":"EMOTE","tags":"TREND"}]""",
            ),
        )
        assertEquals(listOf(listOf("TREND"), emptyList(), emptyList()), items.map { it.tags })
    }

    @Test
    fun `чип в тренде держит только помеченные эмоции`() {
        val chip = CosmeticSections.ALL.flatMap { it.chips }.single { it.key == TREND_TAG }
        assertTrue(chip.holds(emote("MOG")))
        assertFalse("без метки — в обычных эмоциях", chip.holds(emote("WAVE", tags = emptyList())))
        assertFalse("метка не делает плащ эмоцией", chip.holds(emote("MOG").copy(slot = "CAPE")))
        val emotes = CosmeticSections.ALL.flatMap { it.chips }.single { it.key == "EMOTE" }
        assertTrue("обычный чип эмоций показывает и тренды", emotes.holds(emote("MOG")))
    }

    @Test
    fun `полка магазина продаёт по цене службы`() {
        val items = listOf(emote("MOG"), emote("NELUBOV"), emote("OWN"), emote("PLAIN", tags = emptyList()), emote("PLUS", access = "PLUS", price = null))
        val owned = setOf("OWN")
        assertEquals("спрашиваем только то, что можно купить", listOf("MOG", "NELUBOV"), trendCodes(items, owned))

        val cards = trendCards(items, owned, mapOf("MOG" to 150L, "NELUBOV" to null))
        assertEquals(listOf("MOG", "OWN"), cards.map { it.item.code })
        assertEquals("цена службы, а не каталога", 150L, cards[0].price)
        assertTrue("своя — «Надеть»", cards[1].owned)
        assertEquals("без ответа службы продавать нечего", listOf("OWN"), trendCards(items, owned, null).map { it.item.code })
    }

    @Test
    fun `настроение тренда из таблицы по коду`() {
        assertEquals(Mood.SAD, EmoteBubble.mood("Нелюбовь love", "NELUBOV"))
        assertEquals(Mood.COOL, EmoteBubble.mood("Возьми телефон", "TAKE_PHONE"))
        assertEquals("неизвестный код — по названию, как раньше", Mood.LOVE, EmoteBubble.mood("kiss", "SOMETHING"))
    }
}
