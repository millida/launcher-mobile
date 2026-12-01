package net.millida.launcher.core.rubies

import net.millida.launcher.core.cosmetics.CosmeticItem
import net.millida.launcher.core.cosmetics.WornCosmetic
import net.millida.launcher.core.cosmetics.defaultVariant
import net.millida.launcher.core.i18n.tr

/**
 * What the try-on costs, as the desktop wardrobe counts it (Skins.tsx,
 * fittingBill): only pieces sold for rubies and not owned yet. PLUS pieces and
 * pieces a channel hands out stay on the figure but are not on the bill.
 */
data class WardrobeBill(
    val items: List<CosmeticItem>,
    val total: Long,
    /** The service's quote per piece (`shop/quote`); empty until asked. Only a quoted bill is sold. */
    val prices: Map<String, Long> = emptyMap(),
) {

    val isEmpty: Boolean get() = items.isEmpty()

    val isQuoted: Boolean get() = items.isNotEmpty() && items.all { it.id in prices }

    /**
     * The bill at the service's prices: a piece without a quote (owned, not sold,
     * no answer) leaves the bill, so what the player confirms is what `expect` carries.
     */
    fun quoted(quotes: Map<String, Long?>): WardrobeBill {
        val kept = items.filter { payablePrice(quotes[it.id]) }
        val prices = kept.associate { it.id to (quotes[it.id] ?: 0L) }
        return WardrobeBill(kept, prices.values.sum(), prices)
    }

    /** Unknown balance is not a shortfall: the service checks it and answers anyway. */
    fun shortfall(balance: Long?): Long = if (balance == null) 0L else (total - balance).coerceAtLeast(0L)

    companion object {
        fun of(fitting: List<CosmeticItem>, owned: Set<String>): WardrobeBill {
            val items = fitting.filter { it.onSale && it.id !in owned }.distinctBy { it.id }
            return WardrobeBill(items, items.sumOf { (it.priceRubies ?: 0).toLong() })
        }

        /** The set after a purchase: bought pieces take their slots, everything else stays as worn. */
        fun dressAfter(worn: List<WornCosmetic>, bought: List<CosmeticItem>): List<WornCosmetic> {
            val slots = bought.map { it.slot }.toSet()
            return worn.filterNot { it.slot in slots } +
                bought.distinctBy { it.slot }.map { WornCosmetic(it.id, it.slot, defaultVariant(it.variants)?.name.orEmpty()) }
        }
    }
}

/** `shop/quote` for the wardrobe: prices, and why a piece has none. */
data class WardrobeQuote(val prices: Map<String, Long?>, val why: Map<String, String> = emptyMap()) {
    /** The refusal to show when nothing in [codes] is sold (desktop ShopKit): one reason for all, or the general one. */
    fun refusal(codes: List<String>): String {
        val reasons = codes.mapNotNull { why[it] }.toSet()
        return when (reasons.singleOrNull()?.takeIf { reasons.size == 1 && codes.all { code -> why[code] != null } }) {
            "owned" -> tr("Уже есть у тебя")
            "calendar" -> tr("Только в календаре")
            "off" -> tr("Снята с продажи")
            else -> tr("Эта вещь уже твоя или снята с продажи")
        }
    }
}
