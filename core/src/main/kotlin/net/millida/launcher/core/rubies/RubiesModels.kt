package net.millida.launcher.core.rubies

import kotlinx.serialization.Serializable

@Serializable
data class RubyItem(
    val code: String = "",
    val name: String = "",
    val slot: String = "",
    val rarity: String = "",
    val preview: String? = null,
    val previewUrl: String? = null,
    val variant: String = "",
    val color: String = "",
    val tintFrom: String = "",
) {
    val image: String? get() = preview?.takeIf { it.isNotBlank() } ?: previewUrl?.takeIf { it.isNotBlank() }
}

@Serializable
data class RubyBalance(val balance: Long = 0, val earned: Long = 0, val spent: Long = 0)

@Serializable
data class RubyReward(
    val kind: String = "",
    val amount: Long = 0,
    val tier: String = "",
    val rarity: String = "",
    val item: RubyItem? = null,
    val owned: Boolean = false,
    val shards: Long = 0,
    val source: String = "",
    val day: Int = 0,
    val chestId: String = "",
    /** The season's final item: «Эксклюзив». */
    val exclusive: Boolean = false,
    /** PLUS or DIAMOND: a reward only that tier takes. */
    val only: String? = null,
    /** What the item costs in the shop, in rubies; [estimated] — out of sale, priced by rarity. */
    val value: Long = 0,
    val estimated: Boolean = false,
    /** The cell where the item's fragments come together. */
    val assembles: Boolean = false,
)

@Serializable
data class TrackDay(
    val day: Int = 0,
    val free: List<RubyReward> = emptyList(),
    val plus: List<RubyReward> = emptyList(),
    val freeState: String = "",
    val plusState: String = "",
)

@Serializable
data class DailySeason(
    val day: Int = 0,
    val cells: Int = 0,
    val endsAt: String = "",
    val nextUnlockAt: String? = null,
    /** `newyear` — the winter scene and the New Year calendar (contract 24.11). */
    val theme: String? = null,
    val startsAt: String? = null,
)

@Serializable
data class PendingChest(
    val id: String = "",
    val tier: String = "",
    val source: String = "",
    val title: String = "",
    val createdAt: String = "",
    val day: Int = 0,
    /** `newyear` — a winter chest; its pool is stored in the chest itself. */
    val theme: String? = null,
)

@Serializable
data class DailyStatus(
    val claimedToday: Boolean = false,
    val streak: Int = 0,
    val cycleDay: Int = 0,
    val todayRubies: Long = 0,
    val todayChest: String? = null,
    val plus: Boolean = false,
    val track: List<TrackDay> = emptyList(),
    val season: DailySeason? = null,
    val chests: List<PendingChest> = emptyList(),
    val nextAt: String? = null,
    /** The New Year calendar v3 (01.12.2026): the fire is December days in a row, rewards sit on its milestones. */
    val ladder: DailyLadder? = null,
) {
    val newYear: Boolean get() = season?.theme == "newyear"
}

@Serializable
data class LadderStep(
    /** The fire the milestone stands on. */
    val at: Int = 0,
    val free: List<RubyReward> = emptyList(),
    val plus: List<RubyReward> = emptyList(),
    val freeState: String = "",
    val plusState: String = "",
)

@Serializable
data class LadderGap(
    val missed: Int = 0,
    /** The fire that burned out; 0 — late to the start. */
    val lost: Int = 0,
    val from: String = "",
    val to: String = "",
    val price: Long = 0,
    /** What the restore costs this player: 0 with PLUS. */
    val cost: Long = 0,
    val fire: Int = 0,
)

@Serializable
data class DailyLadder(
    val fire: Int = 0,
    val litToday: Boolean = false,
    val best: Int = 0,
    val reach: Int = 0,
    val final: Int = 0,
    val daysLeft: Int = 0,
    val steps: List<LadderStep> = emptyList(),
    val burn: LadderGap? = null,
    val restore: LadderGap? = null,
    val restoreUsed: Boolean = false,
    /** Diamond opens the whole calendar at once. */
    val diamond: Boolean = false,
)

data class DailyClaim(
    val status: DailyStatus,
    val granted: List<RubyReward>,
    val balance: Long,
)

enum class TrackRow(val wire: String) { FREE("free"), PLUS("plus") }

@Serializable
data class PityLeft(val epic: Int = 0, val legend: Int = 0)

@Serializable
data class ChestList(val pending: List<PendingChest> = emptyList(), val pityLeft: PityLeft? = null)

@Serializable
data class ChestVariant(val name: String = "", val color: String? = null, val from: String? = null)

@Serializable
data class ChestDrop(
    val kind: String = "",
    val amount: Long = 0,
    val rarity: String = "",
    val item: RubyItem? = null,
    val variant: ChestVariant? = null,
    val duplicate: Boolean = false,
    val shards: Long = 0,
    val rubies: Long = 0,
    val have: Int = 0,
    val need: Int = 0,
    val completed: Boolean = false,
    val topUp: Long = 0,
)

@Serializable
data class ChestOpenResult(
    val chestId: String = "",
    val tier: String = "",
    val hits: Int = 0,
    val drops: List<ChestDrop> = emptyList(),
    val rarity: String = "",
    val item: RubyItem? = null,
    val duplicate: Boolean = false,
    val rubies: Long = 0,
    val shards: Long = 0,
    val pity: Boolean = false,
    val pityLeft: PityLeft? = null,
)

@Serializable
data class RarityChance(
    val rarity: String = "",
    val title: String = "",
    val bp: Int = 0,
)

@Serializable
data class ShardRange(val min: Int = 0, val max: Int = 0)

@Serializable
data class RubyChance(val pct: Double = 0.0, val min: Int = 0, val max: Int = 0)

@Serializable
data class ChestOdds(
    val tier: String = "",
    val title: String = "",
    val hits: Int = 0,
    val items: Int = 0,
    val shards: ShardRange? = null,
    val chances: List<RarityChance> = emptyList(),
    val wholePct: Double = 0.0,
    val wholePayerPct: Double = 0.0,
    val rubies: RubyChance? = null,
)

@Serializable
data class ChestRules(
    val items: List<ChestOdds> = emptyList(),
    val pityAfter: Int = 0,
    val pityLegendAfter: Int = 0,
)

@Serializable
data class RubyPack(
    val code: String = "",
    val title: String = "",
    val rubies: Long = 0,
    val kopecks: Long = 0,
    val bonus: Long = 0,
    val oneTime: Boolean = false,
)

@Serializable
data class PackRules(val rubiesPerRuble: Int = 0, val items: List<RubyPack> = emptyList(), val plus: PlusRule? = null)

@Serializable
data class PlusRule(val priceKopecks: Long = 0)

@Serializable
data class RubyRules(
    val chests: ChestRules = ChestRules(),
    val packs: PackRules = PackRules(),
    /** The service's clock: the festive theme follows it, not the phone's (contract 27.11). */
    val now: String? = null,
)

@Serializable
data class FragmentProgress(val have: Int = 0, val need: Int = 0, val off: Long = 0, val topUp: Long = 0)

@Serializable
data class ShopCard(
    val item: RubyItem = RubyItem(),
    val price: Long = 0,
    val basePrice: Long = 0,
    val discountPct: Int = 0,
    val owned: Boolean = false,
    val leavesAt: String = "",
    val fragments: FragmentProgress? = null,
    val plusPrice: Long? = null,
)

@Serializable
data class ShopDayPlan(
    val featured: ShopCard? = null,
    val deal: ShopCard? = null,
    val items: List<ShopCard> = emptyList(),
    val forYou: List<ShopCard> = emptyList(),
    val refreshAt: String = "",
)

@Serializable
data class NightMarket(
    val endsAt: String = "",
    val cards: List<ShopCard> = emptyList(),
    /** `fair` — the New Year fair, 14.12–10.01. */
    val theme: String? = null,
)

@Serializable
data class ShopGift(
    val kind: String = "",
    val amount: Long = 0,
    val item: RubyItem? = null,
    val claimed: Boolean = false,
    val refreshAt: String = "",
)

@Serializable
data class ShopDay(
    val balance: Long = 0,
    val shards: Long = 0,
    val plus: Boolean = false,
    val day: ShopDayPlan = ShopDayPlan(),
    val nightMarket: NightMarket? = null,
    val packs: List<RubyPack> = emptyList(),
    val wishlist: List<String> = emptyList(),
    val gift: ShopGift? = null,
    val xray: XrayOffer? = null,
    val monthOffer: MonthOffer? = null,
    val plusTier: String? = null,
    val plusPct: Int = 0,
)

/** Where a card was bought matters: the price is checked against that shelf. */
enum class ShopSource(val wire: String) {
    DAY("day"),
    DEAL("deal"),
    FEATURED("featured"),
    FOR_YOU("forYou"),
    NIGHT("night"),

    /** Any shop item at its base price, bought from the try-on rather than from a shelf of the day. */
    WARDROBE("wardrobe"),
}

@Serializable
data class PurchaseResult(val balance: Long = 0, val granted: List<RubyItem> = emptyList())

@Serializable
data class WishResult(val wishlist: List<String> = emptyList())

/** An exact top-up is priced at 100/7 kopecks a ruby, so the kopecks come back fractional. */
@Serializable
data class PackPurchase(
    val pack: String = "",
    val rubies: Long = 0,
    val kopecks: Double = 0.0,
    val balance: Long = 0,
)

/** A ruby pack priced with a discount code by the service, the same way the purchase will charge it. */
@Serializable
data class PackPromo(
    val code: String = "",
    val percent: Int = 0,
    val pack: String = "",
    val kopecks: Long = 0,
)

data class GiftClaim(val balance: Long, val shards: Long, val granted: List<RubyReward>)

@Serializable
data class ShardDay(val earned: Long = 0, val limit: Long = 0, val resetsAt: String = "")

@Serializable
data class WorkshopFragment(val item: RubyItem = RubyItem(), val have: Int = 0, val need: Int = 0, val topUp: Long = 0)

@Serializable
data class WorkshopOffer(val item: RubyItem = RubyItem(), val cost: Long = 0, val owned: Boolean = false)

@Serializable
data class WorkshopShelf(val items: List<WorkshopOffer> = emptyList(), val rotatesAt: String = "")

@Serializable
data class Workshop(
    val shards: Long = 0,
    val cap: Long = 0,
    val today: ShardDay? = null,
    val fragments: List<WorkshopFragment> = emptyList(),
    val workshop: WorkshopShelf = WorkshopShelf(),
)

@Serializable
data class CraftFragments(val amount: Int = 0, val have: Int = 0, val need: Int = 0, val topUp: Long = 0)

@Serializable
data class CraftResult(val shards: Long = 0, val item: RubyItem = RubyItem(), val fragments: CraftFragments? = null)

@Serializable
data class WeeklyParcel(
    val hours: Double = 0.0,
    val need: Double = 0.0,
    val ready: Boolean = false,
    val choices: List<RubyItem>? = null,
    val claimedAt: String? = null,
    val resetsAt: String = "",
)

@Serializable
data class PlaytimeReward(
    val code: String = "",
    val title: String = "",
    val hours: Int = 0,
    val hoursDone: Int = 0,
    val chest: String? = null,
    val rubies: Long = 0,
    val done: Boolean = false,
    val claimed: Boolean = false,
    val granted: Boolean? = null,
)

@Serializable
data class HourItem(val hours: Int = 0, val item: RubyItem = RubyItem(), val owned: Boolean = false)

@Serializable
data class EconomyProgress(
    val hours: Double = 0.0,
    val hourItems: List<HourItem> = emptyList(),
    val points: Long = 0,
    val items: List<PlaytimeReward> = emptyList(),
    val achievements: List<EconomyAchievement> = emptyList(),
)

@Serializable
data class AchievementReward(val kind: String = "", val amount: Long = 0, val item: RubyItem? = null, val exclusive: Boolean = false)

/** An achievement of the economy; `group: newyear` are the event's (contract 24.11, section 3). */
@Serializable
data class EconomyAchievement(
    val code: String = "",
    val title: String = "",
    val points: Long = 0,
    val done: Boolean = false,
    val progress: Double? = null,
    val target: Double? = null,
    val reward: AchievementReward? = null,
    val group: String? = null,
    val startsAt: String? = null,
    val endsAt: String? = null,
    /** The model is not ready yet: «Награда придёт 14.12». */
    val rewardAt: String? = null,
)

val PLUS_TERM_MONTHS = setOf(1, 3, 12)

@Serializable
data class PlusTerm(
    val tier: String = "",
    val months: Int = 0,
    val priceKopecks: Long = 0,
    val discountPct: Int = 0,
    val available: Boolean = false,
    val availableFrom: String? = null,
)

@Serializable
data class PlusStatus(
    val active: Boolean = false,
    val paidUntil: String? = null,
    val canceled: Boolean = false,
    val priceKopecks: Long = 0,
    val shardBoost: Double = 0.0,
    val tier: String? = null,
    val rubiesOnPay: Long = 0,
    val offers: List<PlusOffer> = emptyList(),
    /** How this account pays: the ruble `gateway` or the `dollar-wallet` abroad. */
    val checkout: String? = null,
    /** Ways the service offers; `stripe` adds «Зарубежной картой». */
    val checkoutOptions: List<String> = emptyList(),
    /** 1, 3 or 12 months per tier, ruble gateway only. */
    val terms: List<PlusTerm> = emptyList(),
) {
    val stripeOffered: Boolean get() = checkoutOptions.any { it.equals("stripe", ignoreCase = true) }

    /**
     * Terms of one tier, shortest first; empty when the service sent none longer
     * than a month, or when this account does not pay through the ruble gateway
     * (the wallet and foreign cards keep the monthly plan).
     */
    fun termsOf(tier: String): List<PlusTerm> {
        if (checkout != null && checkout != "gateway") return emptyList()
        val own = terms.filter { it.tier.equals(tier, ignoreCase = true) && it.months in PLUS_TERM_MONTHS && it.priceKopecks > 0 }
            .distinctBy { it.months }
            .sortedBy { it.months }
        return if (own.any { it.months > 1 } && own.any { it.months == 1 }) own else emptyList()
    }

    /** The term a player picked, if it can be bought now; a month is the plain subscription. */
    fun chosenTerm(tier: String, months: Int): PlusTerm? =
        if (months <= 1) null else termsOf(tier).firstOrNull { it.months == months && it.available }

    /** The paid level, PLUS or DIAMOND; null without a subscription. An older service sends no tier: then it is PLUS. */
    val paidTier: String? get() = if (active) tier?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: "PLUS" else null

    fun priceOf(tier: String): Long =
        offers.firstOrNull { it.tier.equals(tier, ignoreCase = true) }?.priceKopecks?.takeIf { it > 0 }
            ?: if (tier.equals("PLUS", ignoreCase = true)) priceKopecks else 0
}
