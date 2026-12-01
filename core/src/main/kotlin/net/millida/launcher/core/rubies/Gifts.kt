package net.millida.launcher.core.rubies

import kotlinx.serialization.Serializable

/** The note under a gift: the service keeps at most this many characters (desktop GIFT_NOTE_MAX). */
const val GIFT_NOTE_MAX = 140

/** Gifts from before rubies and PLUS could be given carry no kind: they are items. */
fun giftKindOf(kind: String?): String = kind?.takeIf { it.isNotBlank() } ?: "ITEM"

/** The note as the service takes it: trimmed, empty means none, at most [GIFT_NOTE_MAX] code points. */
fun giftNote(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    return buildString {
        trimmed.codePoints().limit(GIFT_NOTE_MAX.toLong()).forEach { appendCodePoint(it) }
    }
}

@Serializable
data class GiftPerson(val userId: String = "", val nickname: String = "")

@Serializable
data class ReceivedGift(
    val id: String = "",
    val kind: String? = null,
    val from: GiftPerson? = null,
    val item: RubyItem? = null,
    val rubies: Long = 0,
    val tier: String? = null,
    val message: String? = null,
    val at: String = "",
    val opened: Boolean = false,
)

@Serializable
data class SentGift(
    val id: String = "",
    val kind: String? = null,
    val to: GiftPerson? = null,
    val item: RubyItem? = null,
    val rubies: Long = 0,
    val tier: String? = null,
    val message: String? = null,
    val price: Long = 0,
    val at: String = "",
)

@Serializable
data class GiftHistory(
    val received: List<ReceivedGift> = emptyList(),
    val sent: List<SentGift> = emptyList(),
    val unopened: Int = 0,
)

/** A gift the friend can get without a shop card: a PLUS month or a set of rubies, bought from the Millida wallet. */
@Serializable
data class FriendGiftOffer(
    val kind: String = "",
    val product: String = "",
    val title: String = "",
    val rubies: Long = 0,
    val currency: String = "RUB",
    val priceMinor: Long = 0,
)

@Serializable
data class FriendGiftOffers(val items: List<FriendGiftOffer> = emptyList())

@Serializable
data class FriendGiftSent(val id: String = "", val to: GiftPerson? = null)

/** The price a shop item costs as a gift: the service's number, the giver's own discounts do not count. */
@Serializable
data class GiftQuote(val price: Long = 0, val basePrice: Long = 0, val discountPct: Int = 0)

@Serializable
data class ShopGiftSent(
    val balance: Long = 0,
    val price: Long = 0,
    val to: GiftPerson? = null,
    val granted: List<RubyItem> = emptyList(),
)
