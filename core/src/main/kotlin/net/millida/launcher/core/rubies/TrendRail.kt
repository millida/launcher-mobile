package net.millida.launcher.core.rubies

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import net.millida.launcher.core.cosmetics.CosmeticItem
import net.millida.launcher.core.cosmetics.TREND_TAG
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * Catalogue items sold from the wardrobe source at the price the service
 * quotes, the same number the purchase carries as `expect` (desktop Today.tsx,
 * `catalogCards`). An item without a quote is not offered; an owned one stays
 * with «Надеть».
 */
fun quotedCards(items: List<CosmeticItem>, owned: Set<String>, quotes: Map<String, Long?>?): List<ShopCard> =
    items.filter { it.onSale }.mapNotNull { item ->
        val mine = item.id in owned
        val price = if (mine) (item.priceRubies ?: 0).toLong() else quotes?.get(item.id)?.takeIf { payablePrice(it) } ?: return@mapNotNull null
        ShopCard(
            item = RubyItem(code = item.id, name = item.name, slot = item.slot, rarity = item.rarity.ifEmpty { "COMMON" }, preview = item.preview.ifBlank { null }),
            price = price,
            basePrice = price,
            owned = mine,
        )
    }

/** «В тренде» in the shop: the catalogue's TREND items. */
fun trendCards(items: List<CosmeticItem>, owned: Set<String>, quotes: Map<String, Long?>?): List<ShopCard> =
    quotedCards(items.filter { TREND_TAG in it.tags }, owned, quotes)

/** The codes a rail asks the service to price. */
fun quoteCodes(items: List<CosmeticItem>, owned: Set<String>): List<String> =
    items.filter { it.onSale && it.id !in owned }.map { it.id }

fun trendCodes(items: List<CosmeticItem>, owned: Set<String>): List<String> = quoteCodes(items.filter { TREND_TAG in it.tags }, owned)

/** A shop collection as on the site («Флорида»): items in the service's order, until [to]. */
data class ShopCollection(val id: String, val title: String, val description: String, val items: List<String>, val to: String?, val order: Double)

object ShopCollections {
    /** A collection with fewer pieces than this is not a shelf worth showing. */
    const val MIN_ITEMS = 3

    fun parse(raw: JsonElement?, now: Instant = Instant.now()): List<ShopCollection> {
        val list = ((raw as? JsonObject)?.get("collections") as? JsonArray).orEmpty()
        return list.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val id = row.text("id") ?: return@mapNotNull null
            val to = row.text("to")?.takeIf { parse(it) != null }
            if (to != null && !parse(to)!!.isAfter(now)) return@mapNotNull null
            ShopCollection(
                id = id,
                title = row.text("title") ?: id,
                description = row.text("description").orEmpty(),
                items = (row["items"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content },
                to = to,
                order = (row["order"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            )
        }.sortedBy { it.order }
    }

    /** The collection's pieces from the catalogue, one per item (a colourway counts for its base), in the service's order. */
    fun members(collection: ShopCollection, catalog: List<CosmeticItem>): List<CosmeticItem> {
        val rank = collection.items.withIndex().associate { (index, code) -> code to index }
        fun place(item: CosmeticItem): Int? = rank[item.id] ?: rank[item.baseId.ifEmpty { item.id }]
        val seen = HashSet<String>()
        return catalog.filter { item ->
            val base = item.baseId.ifEmpty { item.id }
            place(item) != null && seen.add(base)
        }.sortedBy { place(it) }
    }

    private fun parse(iso: String): Instant? = try {
        Instant.parse(iso)
    } catch (broken: DateTimeParseException) {
        null
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
}
