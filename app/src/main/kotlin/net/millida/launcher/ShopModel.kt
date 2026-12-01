package net.millida.launcher

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.millida.launcher.core.account.Unauthorized
import net.millida.launcher.core.cabinet.SignInRequired
import net.millida.launcher.core.cosmetics.CosmeticsClient
import net.millida.launcher.core.friends.FriendsErrors
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.rubies.ChestDrop
import net.millida.launcher.core.rubies.ChestGone
import net.millida.launcher.core.rubies.ChestList
import net.millida.launcher.core.rubies.ChestOpenResult
import net.millida.launcher.core.rubies.CraftResult
import net.millida.launcher.core.rubies.CreatorClient
import net.millida.launcher.core.rubies.CreatorError
import net.millida.launcher.core.rubies.CreatorStatus
import net.millida.launcher.core.rubies.DailyStatus
import net.millida.launcher.core.rubies.FriendGiftOffer
import net.millida.launcher.core.rubies.GiftHistory
import net.millida.launcher.core.rubies.GiftQuote
import net.millida.launcher.core.rubies.ReceivedGift
import net.millida.launcher.core.rubies.giftKindOf
import net.millida.launcher.core.rubies.EconomyProgress
import net.millida.launcher.core.rubies.PackQuest
import net.millida.launcher.core.rubies.PendingChest
import net.millida.launcher.core.rubies.PlaytimeReward
import net.millida.launcher.core.rubies.PlusStatus
import net.millida.launcher.core.rubies.PurchaseResult
import net.millida.launcher.core.rubies.RewardOwnership
import net.millida.launcher.core.rubies.RubiesClient
import net.millida.launcher.core.rubies.RubiesError
import net.millida.launcher.core.rubies.RubyItem
import net.millida.launcher.core.rubies.RubyPack
import net.millida.launcher.core.rubies.RubyReward
import net.millida.launcher.core.rubies.RubyRules
import net.millida.launcher.core.rubies.ShopCard
import net.millida.launcher.core.rubies.ShopDay
import net.millida.launcher.core.rubies.ShopSource
import net.millida.launcher.core.rubies.TrackRow
import net.millida.launcher.core.rubies.WalletShort
import net.millida.launcher.core.rubies.WeeklyAny
import net.millida.launcher.core.rubies.WeeklyPath
import net.millida.launcher.core.rubies.WelcomeGift
import net.millida.launcher.core.rubies.Workshop
import net.millida.launcher.core.rubies.WorkshopOffer
import net.millida.launcher.core.rubies.CaseContents
import net.millida.launcher.core.rubies.CaseMode
import net.millida.launcher.core.rubies.CaseOpened
import net.millida.launcher.core.rubies.CaseReward
import net.millida.launcher.core.rubies.CasesDay
import net.millida.launcher.core.rubies.DiscordReward
import net.millida.launcher.core.rubies.Festive
import net.millida.launcher.core.rubies.LauncherStats
import net.millida.launcher.core.rubies.MilliLimits
import net.millida.launcher.core.rubies.PackPromo
import net.millida.launcher.core.rubies.PlayChests
import net.millida.launcher.core.rubies.SetColorway
import net.millida.launcher.core.rubies.SetsDay
import net.millida.launcher.core.rubies.ShopCase
import net.millida.launcher.core.rubies.ShopSet
import net.millida.launcher.core.rubies.SocialTasks
import net.millida.launcher.core.rubies.Streak
import net.millida.launcher.core.rubies.TaskFailure
import net.millida.launcher.core.rubies.TaskKind
import net.millida.launcher.core.rubies.TaskOpened
import net.millida.launcher.core.rubies.TaskStep
import net.millida.launcher.core.rubies.TelegramReward
import net.millida.launcher.core.rubies.UnseenChests
import net.millida.launcher.core.rubies.WardrobeQuote
import net.millida.launcher.core.rubies.Wishes
import net.millida.launcher.core.rubies.chestItemCode
import net.millida.launcher.core.rubies.discordInvite
import net.millida.launcher.core.rubies.freshRequestId
import net.millida.launcher.core.rubies.normalizePromo
import net.millida.launcher.core.rubies.payablePrice
import net.millida.launcher.core.rubies.telegramLink
import net.millida.launcher.ui.PlusTier
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class ShopLoad<T>(val data: T? = null, val loading: Boolean = false, val error: String? = null)

enum class ShopSection { DAILY, CHESTS, STORE, WORKSHOP, WEEKLY, PROGRESS, PLUS, QUESTS, CREATOR, SETS, CASES, PLAY }

sealed interface DailyTarget {
    data class Cell(val day: Int, val row: TrackRow) : DailyTarget
    data object All : DailyTarget
}

data class RevealCard(
    val kind: String,
    val amount: Long = 0,
    val tier: String = "",
    val rarity: String = "",
    val item: RubyItem? = null,
    val plus: Boolean = false,
    val have: Int = 0,
    val need: Int = 0,
    val gain: Int = 0,
    val completed: Boolean = false,
    val duplicate: Boolean = false,
    val shards: Long = 0,
    val topUp: Long = 0,
)

data class RewardReveal(
    val serial: Long,
    val kicker: String,
    val cards: List<RevealCard>,
    val chests: List<PendingChest> = emptyList(),
)

data class ChestOpening(
    val serial: Long,
    val queue: List<PendingChest>,
    val started: Boolean = false,
    val result: ChestOpenResult? = null,
    val error: String? = null,
    val opened: Int = 0,
    val fresh: Boolean = false,
    val attempt: Int = 0,
) {
    val chest: PendingChest get() = queue.first()
    val left: Int get() = queue.size - 1
    val waiting: Boolean get() = started && result == null && error == null
    val cards: List<RevealCard> get() = result?.drops.orEmpty().map(::dropCard)
}

data class ShopLink(val serial: Long, val url: String)

/**
 * One case opening. [key] is the service's replay key: a retry resends it, so
 * a lost answer never charges twice; "again" is a new run with a new key.
 */
data class CaseRun(
    val serial: Long,
    val case: ShopCase,
    val mode: CaseMode,
    val key: String,
    val attempt: Int = 0,
    val result: CaseOpened? = null,
    val error: String? = null,
) {
    val waiting: Boolean get() = result == null && error == null
    val cards: List<RevealCard> get() = result?.openList.orEmpty().flatMap { open -> open.rewards.map(::caseCard) }
    val fresh: List<RubyItem>
        get() = result?.openList.orEmpty().flatMap { it.rewards }
            .filter { (it.kind == CaseOpened.KIND_ITEM || it.kind == CaseOpened.KIND_CHEAP) && !it.dup }
            .mapNotNull { it.item }
}

/** Busy key of the wardrobe's purchase, so the try-on bar shows it running. */
const val WARDROBE_PURCHASE = "wardrobe-purchase"

data class ShopState(
    val signedIn: Boolean = false,
    /** Bumped to bring the season pass into view (the lobby opens the New Year calendar once a day). */
    val passFocus: Int = 0,
    val loadedAt: Long = 0,
    val balance: Long? = null,
    val shards: Long? = null,
    val walletKopecks: Long? = null,
    val rules: RubyRules? = null,
    val daily: ShopLoad<DailyStatus> = ShopLoad(),
    val chests: ShopLoad<ChestList> = ShopLoad(),
    val store: ShopLoad<ShopDay> = ShopLoad(),
    val workshop: ShopLoad<Workshop> = ShopLoad(),
    val weekly: ShopLoad<WeeklyAny> = ShopLoad(),
    val progress: ShopLoad<EconomyProgress> = ShopLoad(),
    val plus: ShopLoad<PlusStatus> = ShopLoad(),
    val quests: ShopLoad<List<PackQuest>> = ShopLoad(),
    val creator: ShopLoad<CreatorStatus> = ShopLoad(),
    val sets: ShopLoad<SetsDay> = ShopLoad(),
    val cases: ShopLoad<CasesDay> = ShopLoad(),
    /** Gifts sent and received; the unopened ones add to the badge. */
    val gifts: ShopLoad<GiftHistory> = ShopLoad(),
    val play: ShopLoad<PlayChests> = ShopLoad(),
    val playAt: Long = 0,
    val telegram: TelegramReward? = null,
    val discord: DiscordReward? = null,
    val caseRun: CaseRun? = null,
    val milli: MilliLimits? = null,
    val stats: LauncherStats? = null,
    val busy: Set<String> = emptySet(),
    val reveal: RewardReveal? = null,
    val opening: ChestOpening? = null,
    val link: ShopLink? = null,
    val walletShort: Boolean = false,
    val rulesFailed: Boolean = false,
    val completedFragments: Set<String> = emptySet(),
    val welcome: RewardReveal? = null,
    /** The pack price with the player's promo code, as the service counted it. */
    val packPromo: PackPromo? = null,
    val promoError: String? = null,
    /** The social tasks: what the player opened, how a check ended, and a paid tile folding away. */
    val taskOpened: Map<TaskKind, TaskOpened> = emptyMap(),
    val taskFail: Map<TaskKind, TaskFail> = emptyMap(),
    val taskDone: Map<TaskKind, TaskDone> = emptyMap(),
    /** The service's wardrobe prices for the «В тренде» rail; null until asked. */
    val trendQuotes: Map<String, Long?>? = null,
    /** The shop's collections as on the site («Флорида»); their pieces are priced with the trend rail. */
    val collections: List<net.millida.launcher.core.rubies.ShopCollection> = emptyList(),
    /** The PLUS term picked in the plan cards: 1, 3 or 12 months. */
    val plusMonths: Int = 1,
) {
    fun taskStep(kind: TaskKind): TaskStep {
        val opened = taskOpened[kind] ?: TaskOpened()
        return when (kind) {
            TaskKind.TELEGRAM -> SocialTasks.step(telegram, opened)
            TaskKind.DISCORD -> SocialTasks.step(discord, opened)
        }
    }

    /** A failure is shown only on the step it happened on: a new step makes it stale. */
    fun taskFailure(kind: TaskKind): TaskFailure? = taskFail[kind]?.takeIf { it.at == taskStep(kind) }?.why

    /** The bonus answer and the chest list both carry unopened chests: one list, oldest first. */
    val pendingChests: List<PendingChest>
        get() {
            val seen = HashSet<String>()
            return (daily.data?.chests.orEmpty() + chests.data?.pending.orEmpty())
                .filter { it.id.isNotBlank() && seen.add(it.id) }
                .sortedBy { it.createdAt }
        }

    val dailyReady: Int
        get() {
            val status = daily.data ?: return 0
            // The New Year calendar v3 keeps its rewards on the fire's milestones, not on the cells.
            status.ladder?.let { return Streak.ready(it).size }
            return status.track.count { it.freeState == "ready" } + status.track.count { it.plusState == "ready" }
        }

    val badge: Int get() = dailyReady + pendingChests.size + (gifts.data?.unopened ?: 0)

    val promoChecking: Boolean get() = PROMO_BUSY in busy

    /** The subscription level the whole app shows: the shop's own word first, then the PLUS status, then the old flag. */
    val tier: PlusTier?
        get() = PlusTier.of(store.data?.plusTier)
            ?: PlusTier.of(plus.data?.paidTier)
            ?: if (store.data?.plus == true || daily.data?.plus == true) PlusTier.PLUS else null

    fun isBusy(key: String): Boolean = key in busy
}

class ShopModel(
    private val container: Container,
    private val scope: CoroutineScope,
    private val notice: (String, Boolean) -> Unit,
    private val onSessionLost: () -> Unit,
    private val onInventoryChanged: () -> Unit,
) {
    private val client = RubiesClient(container.millidaAuth)
    private val cosmetics = CosmeticsClient(container.millidaAuth)
    private val unseen = UnseenChests(container.vault) { container.millidaAuth.userId() }

    /** Chests replayed in this run: a replay that fails again waits for the next start, not for the next list. */
    private val offered = ConcurrentHashMap.newKeySet<String>()
    private val creators = CreatorClient(container.millidaAuth)
    private val mutable = MutableStateFlow(ShopState())
    val state: StateFlow<ShopState> = mutable.asStateFlow()

    private val tickets = ConcurrentHashMap<String, Long>()
    private val contents = ConcurrentHashMap<String, CaseContents>()
    private val ticketSeq = AtomicLong()
    private val serials = AtomicLong()

    @Volatile
    private var payLink: ShopLink? = null

    @Volatile
    private var payLinkAt = 0L

    @Volatile
    private var payTier: PlusTier = PlusTier.PLUS

    /** Which way the cached payment link pays: gateway or stripe, and the months. */
    @Volatile
    private var payWay: String = ""

    /** The promo code the player applied this session; see [applyPackPromo]. */
    @Volatile
    private var promoCode: String? = null

    @Volatile
    private var awaitingPayment = false

    @Volatile
    private var primedAt = 0L

    @Volatile
    private var welcomeTried = false

    /** Only what the badge needs, so a ready bonus or an unopened chest shows before the shop is opened. */
    fun prime(signedIn: Boolean) {
        if (!signedIn) {
            signOut()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val current = mutable.value
        val latest = maxOf(current.loadedAt, primedAt)
        if (current.signedIn && latest != 0L && now - latest <= STALE_MS) return
        primedAt = now
        mutable.update { it.copy(signedIn = true) }
        loadDaily()
        loadChests()
        loadPlus()
        loadGifts()
        claimWelcomeOnce()
    }

    fun open(signedIn: Boolean) {
        if (!signedIn) {
            signOut()
            loadRules()
            return
        }
        val current = mutable.value
        if (current.taskOpened.isEmpty()) restoreOpened()
        val stale = SystemClock.elapsedRealtime() - current.loadedAt > STALE_MS
        if (!current.signedIn || current.loadedAt == 0L || stale) refresh()
    }

    /**
     * The PLUS page: the status for the button, the rules for the whole-item
     * chance and the pack prices, Milli's limits and the launcher's reach. Each
     * line the page cannot get is simply not drawn.
     */
    fun openPlus(signedIn: Boolean) {
        if (signedIn) {
            mutable.update { it.copy(signedIn = true) }
            loadPlus()
            if (mutable.value.daily.data == null) loadDaily()
        }
        if (mutable.value.rules == null) loadRules()
        quiet("milli", { client.milliLimits() }) { s, v -> s.copy(milli = v.takeIf { it.known }) }
        quiet("stats", { client.launcherStats() }) { s, v -> s.copy(stats = v.takeIf { it.downloads >= 0 }) }
    }

    fun refresh() {
        mutable.update { it.copy(signedIn = true, loadedAt = SystemClock.elapsedRealtime()) }
        loadBalance()
        loadWallet()
        loadDaily()
        loadChests()
        loadStore()
        loadWorkshop()
        loadWeekly()
        loadPlus()
        loadQuests()
        loadCreator()
        loadSets()
        loadCases()
        loadGifts()
        loadPlay()
        loadSocial()
        quiet("collections", { cosmetics.collections() }) { s, v -> s.copy(collections = v) }
        // The New Year achievements come with the economy progress.
        loadProgress()
        if (mutable.value.rules == null) loadRules()
    }

    /** Back from the browser: a payment or a wallet top-up may have landed while we were away. */
    fun resume() {
        val current = mutable.value
        if (!current.signedIn) return
        if (awaitingPayment) {
            awaitingPayment = false
            loadPlus()
            loadDaily()
            loadBalance()
            loadWallet()
            loadSocial()
            return
        }
        if (SystemClock.elapsedRealtime() - current.loadedAt > STALE_MS) refresh() else loadSocial()
    }

    /**
     * The play-chest timer while the shop is on screen: a quiet re-read every
     * minute, so the countdown follows the service and not just the local clock
     * (desktop 4f1dd1c8). A failure keeps what is shown.
     */
    fun pollPlay() {
        if (!mutable.value.signedIn || mutable.value.play.data == null) return
        quiet("play", { client.playChests() }) { s, v -> s.copy(play = ShopLoad(data = v), playAt = SystemClock.elapsedRealtime()) }
    }

    fun retry(section: ShopSection) {
        when (section) {
            ShopSection.DAILY -> loadDaily()
            ShopSection.CHESTS -> {
                loadChests()
                if (mutable.value.rules == null) loadRules()
            }
            ShopSection.STORE -> {
                loadStore()
                loadBalance()
                if (mutable.value.rules == null) loadRules()
            }
            ShopSection.WORKSHOP -> loadWorkshop()
            ShopSection.WEEKLY -> loadWeekly()
            ShopSection.PROGRESS -> loadProgress()
            ShopSection.PLUS -> loadPlus()
            ShopSection.QUESTS -> loadQuests()
            ShopSection.CREATOR -> loadCreator()
            ShopSection.SETS -> loadSets()
            ShopSection.CASES -> loadCases()
            ShopSection.PLAY -> loadPlay()
        }
    }

    /** «Восстановить»: the burned-out fire comes back, once a season, for rubies or free with PLUS. */
    fun restoreFire() {
        perform("daily", tr("Не удалось вернуть огонёк")) {
            val claim = io { client.restoreFire() }
            retire("daily")
            mutable.update { s -> s.copy(daily = ShopLoad(claim.status), balance = claim.balance.takeIf { it > 0 } ?: s.balance) }
            loadBalance()
            notice(tr("Огонёк снова горит"), false)
        }
    }

    /**
     * The New Year calendar opens by itself once a day while it holds a reward
     * (desktop calendarAuto): true means "open it now"; the day is remembered.
     */
    suspend fun calendarDue(): Boolean {
        val state = mutable.value
        if (!state.signedIn || state.daily.data?.newYear != true || state.dailyReady == 0) return false
        val today = Festive.mskDay(System.currentTimeMillis()).toString()
        val seen = io { runCatching { container.vault.read(KEY_CALENDAR_AUTO) }.getOrNull() }
        if (seen == today) return false
        io { runCatching { container.vault.write(KEY_CALENDAR_AUTO, today) } }
        return true
    }

    fun focusPass() = mutable.update { it.copy(passFocus = it.passFocus + 1) }

    /** «Огонёк погас» is shown once per burn; the burn's start is remembered for the account. */
    fun fireOutSeen(from: String): Boolean = from.isNotEmpty() && runCatching { container.vault.read(KEY_FIRE_OUT) }.getOrNull() == from

    fun markFireOutSeen(from: String) {
        scope.launch { io { runCatching { container.vault.write(KEY_FIRE_OUT, from) } } }
    }

    fun claimDaily(target: DailyTarget) {
        perform("daily", tr("Награда не забралась — повтори")) {
            val claim = io {
                when (target) {
                    is DailyTarget.Cell -> client.claimDaily(target.day, target.row)
                    DailyTarget.All -> client.claimAll()
                }
            }
            retire("daily")
            val chestIds = claim.granted.filter { it.kind == RewardKind.CHEST }.map { it.chestId }.filter { it.isNotBlank() }
            val cards = claim.granted.sortedBy { if (it.source == "plus") 1 else 0 }.map(::rewardCard)
            mutable.update { s ->
                s.copy(
                    daily = ShopLoad(claim.status),
                    balance = claim.balance,
                    reveal = reveal(KICKER_DAILY, cards, claim.status.chests.filter { it.id in chestIds }),
                )
            }
            if (cards.isEmpty()) notice(tr("Здесь уже всё забрано — новая клетка откроется завтра"), false)
            if (claim.granted.any { it.kind == RewardKind.SHARDS || it.kind == RewardKind.FRAGMENTS }) loadWorkshop()
            if (claim.granted.any { it.kind == RewardKind.ITEM }) onInventoryChanged()
        }
    }

    fun openChests(list: List<PendingChest>) {
        if (list.isEmpty()) return
        mutable.update { s -> if (s.opening != null) s else s.copy(opening = ChestOpening(serials.incrementAndGet(), list)) }
    }

    fun startOpening() {
        var target: ChestOpening? = null
        mutable.update { s ->
            val current = s.opening
            if (current == null || current.started) {
                target = null
                s
            } else {
                val next = current.copy(started = true)
                target = next
                s.copy(opening = next)
            }
        }
        sendChest(target ?: return)
    }

    /**
     * The service did not answer in time: the same chest is asked again. Whichever
     * answer comes first is shown; a late failure of an older attempt is ignored.
     */
    fun retryOpening() {
        var target: ChestOpening? = null
        mutable.update { s ->
            val current = s.opening
            if (current == null || !current.started || current.result != null) {
                target = null
                s
            } else {
                val next = current.copy(attempt = current.attempt + 1, error = null)
                target = next
                s.copy(opening = next)
            }
        }
        sendChest(target ?: return)
    }

    private fun sendChest(opening: ChestOpening) {
        val chest = opening.chest
        scope.launch {
            try {
                // Marked before the request: an answer lost on the way still leaves a trace to replay.
                io { unseen.mark(chest) }
                val result = io { client.openChest(chest.id) }
                io { unseen.forget(chest.id) }
                verifyGrants(chest.id, result.drops)
                val fresh = result.drops.any { isFresh(it) }
                var detached = false
                mutable.update { s ->
                    val trimmed = s.withoutChest(chest.id)
                    val current = trimmed.opening
                    if (current == null || current.serial != opening.serial) {
                        detached = true
                        trimmed
                    } else if (current.result != null) {
                        detached = false
                        trimmed
                    } else {
                        detached = false
                        trimmed.copy(opening = current.copy(result = result, error = null, opened = current.opened + 1, fresh = current.fresh || fresh))
                    }
                }
                if (detached) settleDetached(result.drops.map(::dropCard), fresh)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "сундук ${chest.id} не открылся: ${error.message}")
                val lost = error.isSessionLost()
                if (lost) onSessionLost()
                if (error is ChestGone) io { unseen.forget(chest.id) }
                val text = textOf(error, tr("Сундук не открылся — попробуй ещё раз"))
                var detached = false
                mutable.update { s ->
                    val base = if (error is ChestGone) s.withoutChest(chest.id) else s
                    val current = base.opening
                    if (current == null || current.serial != opening.serial) {
                        detached = true
                        base
                    } else if (current.result != null || current.attempt != opening.attempt) {
                        detached = false
                        base
                    } else {
                        detached = false
                        base.copy(opening = current.copy(error = text))
                    }
                }
                if (detached && !lost && mutable.value.signedIn) {
                    notice(text, true)
                    loadChests()
                }
            }
        }
    }

    private fun settleDetached(cards: List<RevealCard>, fresh: Boolean) {
        if (!mutable.value.signedIn) return
        val shown = reveal(KICKER_CHEST, cards)
        var placed = false
        mutable.update { s ->
            placed = s.reveal == null
            if (placed) s.copy(reveal = shown) else s
        }
        if (!placed) notice(tr("Сундук открылся — награда уже у тебя"), false)
        loadBalance()
        loadWorkshop()
        loadStore()
        loadChests()
        if (fresh) onInventoryChanged()
    }

    /**
     * The ownership read may lag the committed chest for a moment: three looks
     * 0/1/2 s apart, then the player is told what to quote to support. A failed
     * read says nothing about the grant and stays silent.
     */
    private fun verifyGrants(chestId: String, drops: List<ChestDrop>) {
        if (RewardOwnership.grantedCodes(drops).isEmpty()) return
        scope.launch {
            for (retry in 0 until GRANT_CHECKS) {
                if (retry > 0) delay(GRANT_STEP_MS * retry)
                val owned = try {
                    io { cosmetics.owned() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    return@launch
                }
                val missing = RewardOwnership.missing(drops, owned.codes)
                if (missing.isEmpty()) return@launch
                if (retry == GRANT_CHECKS - 1) {
                    Log.w(TAG, "сундук $chestId: вещи нет в гардеробе: $missing")
                    notice(tr("Вещь пока не появилась в гардеробе. Напиши в поддержку: сундук {id}, вещь {code}", chestId, missing.joinToString(", ")), true)
                }
            }
        }
    }

    /**
     * A chest opened while its answer was lost, which the service no longer
     * lists: opening it again shows the rewards it already stored.
     */
    private fun replayUnseen(pending: List<PendingChest>) {
        if (mutable.value.opening != null || !mutable.value.signedIn) return
        scope.launch {
            val due = io { UnseenChests.toReplay(unseen.read(), pending, offered) }
            if (due.isEmpty()) return@launch
            offered.addAll(due.map { it.id })
            openChests(due)
        }
    }

    fun nextChest() {
        val current = mutable.value.opening ?: return
        if (current.waiting) return
        val rest = current.queue.drop(1)
        if (rest.isEmpty()) {
            closeOpening()
            return
        }
        mutable.update {
            it.copy(opening = ChestOpening(serials.incrementAndGet(), rest, opened = current.opened, fresh = current.fresh))
        }
    }

    /** A roll in flight is detached, not cancelled: its chest leaves the lists so it cannot be tapped twice. */
    fun closeOpening() {
        var closed: ChestOpening? = null
        mutable.update { s ->
            val current = s.opening
            closed = current
            when {
                current == null -> s
                current.waiting -> s.copy(opening = null).withoutChest(current.chest.id)
                else -> s.copy(opening = null)
            }
        }
        val current = closed ?: return
        if (current.opened > 0) {
            loadBalance()
            loadWorkshop()
            loadStore()
            if (!current.waiting) loadChests()
            if (current.fresh) onInventoryChanged()
        }
    }

    fun buy(card: ShopCard, source: ShopSource) {
        val code = card.item.code
        if (!payablePrice(card.price)) {
            notice(tr("Цена этой вещи ещё не пришла — обновляю магазин"), true)
            loadStore()
            return
        }
        perform("buy:$code", tr("Покупка не прошла — повтори")) {
            val result = purchase(code, source, card.price)
            val granted = result.granted.ifEmpty { listOf(card.item) }
            mutable.update { s -> s.copy(reveal = reveal(KICKER_BOUGHT, granted.map { itemCard(it) })) }
            loadStore()
            onInventoryChanged()
        }
    }

    /**
     * The try-on bill, bought from the wardrobe at the shop's base price. Pieces
     * go one by one, as on the desktop: the service charges and grants each in
     * one transaction, so a refused piece must not undo the ones already paid
     * for. [onBought] gets the codes the service confirmed, and only those.
     */
    fun buyFromWardrobe(items: List<RubyItem>, prices: Map<String, Long>, onBought: (List<String>) -> Unit) {
        if (items.isEmpty()) return
        perform(WARDROBE_PURCHASE, tr("Покупка не прошла — повтори")) {
            val bought = ArrayList<String>()
            val refused = ArrayList<String>()
            for (item in items) {
                try {
                    purchase(item.code, ShopSource.WARDROBE, prices[item.code])
                    bought.add(item.code)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    Log.w(TAG, "гардероб: ${item.code} не купилась: ${error.message}")
                    if (error.isSessionLost()) {
                        onSessionLost()
                        refused.add(textOf(error, ""))
                        break
                    }
                    refused.add("${item.name} (${textOf(error, tr("отказ")).replaceFirstChar { it.lowercase() }})")
                }
            }
            if (bought.isNotEmpty()) {
                loadStore()
                onInventoryChanged()
                onBought(bought)
            }
            if (refused.isNotEmpty()) notice(tr("Не удалось купить: {0}", refused.joinToString(", ")), true)
        }
    }

    /**
     * The service's wardrobe prices (`shop/quote`): the number it will accept as
     * `expect`. Null when the quote did not come; the caller does not sell then.
     */
    suspend fun quoteWardrobe(codes: List<String>): Map<String, Long?>? = quoteWardrobeWhy(codes)?.prices

    /** [quoteWardrobe] with the service's reasons for what is not sold. */
    suspend fun quoteWardrobeWhy(codes: List<String>): WardrobeQuote? {
        if (codes.isEmpty()) return WardrobeQuote(emptyMap())
        return try {
            io { client.quoteWardrobeWhy(codes) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w(TAG, "гардероб: цена не пришла: ${error.message}")
            if (error.isSessionLost()) onSessionLost()
            null
        }
    }

    /** Prices the trending rail: only quoted items are sold, at the number the purchase will send. */
    fun quoteTrend(codes: List<String>) {
        if (!mutable.value.signedIn || codes.isEmpty()) return
        quiet("trend", { client.quoteWardrobe(codes) }) { s, v -> s.copy(trendQuotes = v) }
    }

    /** Reads the balance alone, for a screen that shows a price outside the shop. */
    fun refreshBalance() {
        loadBalance()
    }

    private suspend fun purchase(code: String, source: ShopSource, expect: Long?): PurchaseResult {
        val result = io { client.buy(code, source, expect) }
        mutable.update { s -> s.copy(balance = result.balance, store = s.store.copy(data = s.store.data?.markOwned(code))) }
        return result
    }

    fun loadGifts() = load("gifts", { client.giftHistory() }, { it.gifts }, { s, v -> s.copy(gifts = v) })

    /**
     * Opening a received gift: the list shows it opened, the badge drops it, and the
     * reveal shows what it was. The rubies or PLUS it brought are read back from the wallet.
     */
    fun openGift(gift: ReceivedGift) {
        val id = gift.id
        perform("gift-open:$id", tr("Подарок не открылся — попробуй ещё раз")) {
            val opened = io { client.openGift(id) }
            val kind = giftKindOf(opened.kind)
            val cards = when (kind) {
                "RUBIES" -> listOf(RevealCard(RewardKind.RUBIES, amount = opened.rubies))
                "PLUS" -> listOf(RevealCard(RewardKind.PLUS, tier = opened.tier.orEmpty(), plus = true))
                else -> listOfNotNull(opened.item?.let(::itemCard))
            }
            val from = (opened.from ?: gift.from)?.nickname?.takeIf { it.isNotBlank() } ?: tr("Друг")
            mutable.update { s ->
                val history = s.gifts.data?.let { old ->
                    old.copy(
                        received = old.received.map { if (it.id == id) opened else it },
                        unopened = (old.unopened - 1).coerceAtLeast(0),
                    )
                }
                s.copy(gifts = s.gifts.copy(data = history ?: s.gifts.data), reveal = reveal(tr("Подарок от {nick}", from), cards))
            }
            when (kind) {
                "RUBIES" -> loadBalance()
                "PLUS" -> loadPlus()
                else -> onInventoryChanged()
            }
        }
    }

    /** The price of a shop item as a gift, or null when the service did not answer. */
    suspend fun giftQuote(code: String): GiftQuote? = soft("цена подарка") { client.giftQuote(code) }

    /** The PLUS and rubies a friend can get, or null when the list did not come. */
    suspend fun giftOffers(): List<FriendGiftOffer>? = soft("подарки друзьям") { client.giftOffers() }

    /**
     * One request id per gift (what, to whom, the note) until the service confirms it:
     * an answer lost on the way and the sheet opened again resend the same gift, not a second one.
     */
    private val giftKeys = ConcurrentHashMap<String, String>()

    private fun giftKey(what: String, friendId: String, message: String?): Pair<String, String> {
        val key = what + "\u0000" + friendId + "\u0000" + message.orEmpty()
        return key to giftKeys.getOrPut(key) { freshRequestId() }
    }

    /** A shop item to a friend at the price the service quoted; [expect] is that price, as the player saw it. */
    fun giftItem(card: ShopCard, source: ShopSource, friendId: String, friendNick: String, message: String?, expect: Long?) {
        val (key, requestId) = giftKey("item:" + card.item.code, friendId, message)
        perform("gift:${card.item.code}:$friendId", tr("Не удалось подарить. Попробуй ещё раз")) {
            val sent = io { client.giftItem(card.item.code, friendId, source, requestId, message, expect) }
            giftKeys.remove(key)
            mutable.update { s -> s.copy(balance = sent.balance) }
            notice(tr("Подарок отправлен {name}", sent.to?.nickname?.takeIf { it.isNotBlank() } ?: friendNick), false)
            loadGifts()
        }
    }

    /**
     * PLUS or rubies to a friend, paid from the Millida wallet. The sheet that asked stays open until the service
     * answers: [onSent] when the gift is confirmed, [onRefused] with the reason it came back with, so the sheet can
     * say what is missing and offer the top-up right there.
     */
    fun giftOffer(
        offer: FriendGiftOffer,
        friendId: String,
        friendNick: String,
        message: String?,
        onSent: () -> Unit = {},
        onRefused: (GiftRefusal) -> Unit = {},
    ) {
        val (key, requestId) = giftKey("offer:" + offer.kind + ":" + offer.product, friendId, message)
        val fallback = tr("Не удалось подарить. Попробуй ещё раз")
        perform(
            "gift:${offer.kind}:${offer.product}:$friendId",
            fallback,
            refused = { error ->
                if (error.isSessionLost()) onSessionLost()
                loadWallet()
                onRefused(GiftRefusal(textOf(error, fallback), wallet = error is WalletShort))
                true
            },
        ) {
            val sent = io { client.giftOffer(offer, friendId, requestId, message) }
            giftKeys.remove(key)
            loadWallet()
            notice(tr("Подарок отправлен {name}", sent.to?.nickname?.takeIf { it.isNotBlank() } ?: friendNick), false)
            loadGifts()
            onSent()
        }
    }

    private suspend fun <T> soft(what: String, block: suspend () -> T): T? = try {
        io(block)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Log.w(TAG, "магазин: $what не пришло: ${error.message}")
        if (error.isSessionLost()) onSessionLost()
        null
    }

    fun wish(code: String, on: Boolean) {
        val key = "wish:$code"
        if (!take(key)) return
        mutable.update { s -> s.copy(store = s.store.copy(data = s.store.data?.withWish(code, on))) }
        launchTaken(key, tr("«Хочу» не сохранилось — повтори"), rollback = {
            mutable.update { s -> s.copy(store = s.store.copy(data = s.store.data?.withWish(code, !on))) }
        }) {
            val list = io { client.wish(code, on) }
            mutable.update { s -> s.copy(store = s.store.copy(data = s.store.data?.copy(wishlist = list))) }
            if (on) notice(tr("Добавлено в «Хочу»"), false)
        }
    }

    fun claimGift() {
        perform("gift", tr("Подарок не забрался — повтори")) {
            val claim = io { client.claimGift() }
            mutable.update { s ->
                s.copy(
                    balance = claim.balance,
                    shards = claim.shards,
                    store = s.store.copy(data = s.store.data?.let { day -> day.copy(gift = day.gift?.copy(claimed = true)) }),
                    reveal = reveal(KICKER_GIFT, claim.granted.map(::rewardCard)),
                )
            }
            if (claim.granted.isEmpty()) notice(tr("Подарок уже забран — новый завтра"), false)
            loadStore()
            if (claim.granted.any { it.kind == RewardKind.SHARDS }) loadWorkshop()
            if (claim.granted.any { it.kind == RewardKind.ITEM }) onInventoryChanged()
        }
    }

    /**
     * Prices [pack] with a promo code. The code outlives the sheet for the
     * session: a player short of money tops up on the site and comes back to
     * the pack, and typing it again there is where the discount got lost.
     * A remembered code that no longer fits is dropped quietly.
     */
    fun applyPackPromo(pack: RubyPack, code: String, quiet: Boolean = false) {
        val clean = normalizePromo(code) ?: return
        if (!take(KEY_PROMO)) return
        mutable.update { it.copy(promoError = null) }
        scope.launch {
            try {
                val promo = io { client.previewPackPromo(pack.code, clean) }
                promoCode = promo.code
                mutable.update { it.copy(packPromo = promo, promoError = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (error.isSessionLost()) onSessionLost()
                if (quiet) {
                    promoCode = null
                } else {
                    mutable.update { it.copy(promoError = textOf(error, tr("Промокод не подходит"))) }
                }
            } finally {
                mutable.update { it.copy(busy = it.busy - KEY_PROMO) }
            }
        }
    }

    /** The pack sheet opened: a code remembered from earlier in the session is tried on this pack. */
    fun packSheetOpened(pack: RubyPack) {
        mutable.update { s -> s.copy(packPromo = s.packPromo?.takeIf { it.pack == pack.code }, promoError = null) }
        val remembered = promoCode ?: return
        if (mutable.value.packPromo == null) applyPackPromo(pack, remembered, quiet = true)
    }

    fun hasPromoCode(): Boolean = promoCode != null

    fun clearPackPromo() {
        promoCode = null
        mutable.update { it.copy(packPromo = null, promoError = null) }
    }

    fun dismissPromoError() = mutable.update { it.copy(promoError = null) }

    fun buyPack(pack: RubyPack) {
        val promo = mutable.value.packPromo?.takeIf { it.pack == pack.code }
        perform("pack:${pack.code}", tr("Пакет не оплатился — повтори")) {
            val bought = io { client.buyPack(pack.code, promo?.code) }
            // December's month offer brings an item: the wardrobe learns about it.
            onInventoryChanged()
            if (promo != null) clearPackPromo()
            mutable.update { s ->
                s.copy(balance = bought.balance, reveal = reveal(KICKER_CREDITED, listOf(RevealCard(RewardKind.RUBIES, amount = bought.rubies))))
            }
            loadWallet()
        }
    }

    fun topUp(rubies: Int) {
        perform("topup", tr("Рубины не докупились — повтори")) {
            val bought = io { client.topUp(rubies.coerceAtLeast(RubiesClient.EXACT_MIN_RUBIES)) }
            mutable.update { s ->
                s.copy(balance = bought.balance, reveal = reveal(KICKER_CREDITED, listOf(RevealCard(RewardKind.RUBIES, amount = bought.rubies))))
            }
            loadWallet()
        }
    }

    fun craft(offer: WorkshopOffer) {
        val code = offer.item.code
        perform("craft:$code", tr("Осколки не обменялись — повтори")) {
            val made = io { client.craft(code) }
            mutable.update { s ->
                s.copy(
                    shards = made.shards,
                    workshop = s.workshop.copy(data = s.workshop.data?.copy(shards = made.shards)),
                    reveal = reveal(KICKER_WORKSHOP, listOf(craftCard(made, offer))),
                )
            }
            loadWorkshop()
            loadStore()
        }
    }

    fun claimWeekly(item: RubyItem) {
        perform("weekly", tr("Посылка не забралась — повтори")) {
            val granted = io { client.claimWeekly(item.code) }
            mutable.update { s -> s.copy(reveal = reveal(KICKER_WEEKLY, listOf(itemCard(granted.takeIf { it.code.isNotBlank() } ?: item)))) }
            loadWeekly()
            onInventoryChanged()
        }
    }

    fun claimWeeklyStep(at: Int) {
        perform("weekly", tr("Награда недели не забралась — повтори")) {
            val claim = io { client.claimWeeklyStep(at) }
            val granted = claim.granted
            val prize = granted.item
            val card = if (granted.kind == RewardKind.ITEM && prize != null) {
                itemCard(prize)
            } else {
                RevealCard(RewardKind.SHARDS, amount = granted.amount)
            }
            mutable.update { s ->
                s.copy(
                    weekly = ShopLoad(WeeklyAny.Path(claim.path)),
                    balance = claim.balance,
                    shards = claim.shards,
                    reveal = reveal(KICKER_WEEKLY_PATH, listOf(card)),
                )
            }
            loadWorkshop()
            if (granted.kind == RewardKind.ITEM) onInventoryChanged()
        }
    }

    /** The price was on the button and confirmed; the path moves only after the service takes the payment. */
    /** «Взять» the gold colourway of a workshop item (desktop EventFeed pickWeeklyGold). */
    fun pickWeeklyGold(item: RubyItem) {
        perform("weekly", tr("Награда не забралась — повтори")) {
            val result = io { client.pickWeeklyGold(item.code) }
            val got = result.granted.takeIf { it.code.isNotBlank() } ?: item
            mutable.update { s -> s.copy(weekly = ShopLoad(WeeklyAny.Path(result.path)), reveal = reveal(KICKER_WEEKLY, listOf(itemCard(got)))) }
            onInventoryChanged()
        }
    }

    fun boostWeekly(path: WeeklyPath) {
        val boost = path.boost ?: return
        if (!boost.available || boost.missing <= 0) return
        perform("weekly-boost", tr("Звёзды не докупились — повтори")) {
            val result = io { client.boostWeekly(boost.missing) }
            mutable.update { s ->
                s.copy(
                    weekly = ShopLoad(WeeklyAny.Path(result.path)),
                    balance = result.balance,
                    reveal = reveal(KICKER_WEEKLY_PATH, listOf(RevealCard(RewardKind.STARS, amount = boost.missing.toLong()))),
                )
            }
        }
    }

    fun claimQuest(quest: PackQuest) {
        perform("quest:${quest.code}", tr("Награда не забралась — повтори")) {
            val claim = io { client.claimQuest(quest.code) }
            val updated = claim.quest.takeIf { it.code.isNotBlank() }
            if (updated != null) {
                mutable.update { s ->
                    s.copy(quests = s.quests.copy(data = s.quests.data?.map { if (it.code == updated.code) updated else it }))
                }
            } else {
                loadQuests()
            }
            val got = claim.item
            notice(if (got != null) tr("Получено: {name}", got.name) else tr("Задание выполнено"), false)
            loadWorkshop()
            onInventoryChanged()
        }
    }

    /**
     * "Докупить фрагменты": one purchase for the chest summary, the started items
     * and the newcomer gift. The item is the player's only after the service answers.
     */
    fun completeFragments(item: RubyItem, celebrate: Boolean, price: Long? = null) {
        val code = item.code
        perform("fragments:$code", tr("Фрагменты не докупились — повтори")) {
            val result = io { client.completeFragments(code, price) }
            val got = result.granted.firstOrNull() ?: item
            mutable.update { s ->
                s.copy(
                    balance = result.balance,
                    completedFragments = s.completedFragments + code,
                    reveal = if (celebrate && s.reveal == null) reveal(KICKER_FRAGMENTS, listOf(itemCard(got))) else s.reveal,
                )
            }
            loadWorkshop()
            loadProgress()
            loadStore()
            onInventoryChanged()
        }
    }

    fun setCreator(code: String, onError: (String) -> Unit, onDone: () -> Unit) {
        val live = mutable.value.creator.data?.live == true
        if (!take(KEY_CREATOR)) return
        scope.launch {
            try {
                val answer = io { creators.set(code, live) }
                mutable.update { s -> s.copy(creator = ShopLoad(CreatorStatus(live = true, current = answer.support))) }
                onDone()
                val bonus = answer.bonus?.takeIf { it.tier.isNotBlank() }
                val shown = if (bonus != null) {
                    reveal(tr("Ты поддерживаешь {name}", answer.name), listOf(RevealCard(RewardKind.CHEST, tier = bonus.tier)))
                } else {
                    reveal(KICKER_CREATOR, listOf(RevealCard(RewardKind.CREATOR, item = RubyItem(name = answer.name, previewUrl = answer.avatarUrl))))
                }
                mutable.update { s -> if (s.reveal == null) s.copy(reveal = shown) else s }
                if (bonus != null) {
                    loadDaily()
                    loadChests()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "магазин: код автора не принят: ${error.message}")
                if (error.isSessionLost()) onSessionLost()
                onError(if (error is CreatorError) error.message.orEmpty() else textOf(error, CREATOR_FALLBACK))
            } finally {
                mutable.update { it.copy(busy = it.busy - KEY_CREATOR) }
            }
        }
    }

    fun clearCreator() {
        perform(KEY_CREATOR, CREATOR_FALLBACK) {
            io { creators.clear() }
            mutable.update { s -> s.copy(creator = ShopLoad(CreatorStatus(live = true, current = null))) }
        }
    }

    fun becomeCreator() {
        mutable.update { it.copy(link = ShopLink(serials.incrementAndGet(), CreatorClient.CREATORS_URL)) }
    }

    fun tellShort(text: String) = notice(text, true)

    fun dismissWelcome(serial: Long) = mutable.update { if (it.welcome?.serial == serial) it.copy(welcome = null) else it }

    /**
     * Once per device, like the desktop splash: a newcomer gets half the
     * fragments of an item. The mark is written only after the service answered,
     * so a dropped connection does not lose the gift.
     */
    private fun claimWelcomeOnce() {
        if (welcomeTried || container.vault.read(WELCOME_KEY) != null) return
        welcomeTried = true
        scope.launch {
            try {
                val gift = io { client.claimWelcome() }
                container.vault.write(WELCOME_KEY, "1")
                val card = welcomeCard(withCatalogArt(gift)) ?: return@launch
                mutable.update { s -> s.copy(welcome = reveal(KICKER_WELCOME, listOf(card))) }
                loadWorkshop()
                onInventoryChanged()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "магазин: подарок новичку не забрался: ${error.message}")
                if (error.isSessionLost()) onSessionLost()
            }
        }
    }

    /** The welcome answer names the item but may not carry its picture: the catalogue knows it by code. */
    private suspend fun withCatalogArt(gift: WelcomeGift): WelcomeGift {
        val item = gift.item ?: return gift
        if (item.image != null) return gift
        return try {
            val catalog = io { net.millida.launcher.core.cosmetics.CosmeticsClient(container.millidaAuth).catalog() }
            gift.copy(item = itemWithCatalogArt(item, catalog))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            gift
        }
    }

    fun claimProgress(reward: PlaytimeReward) {
        perform("progress:${reward.code}", tr("Награда не забралась — повтори")) {
            val updated = io { client.claimProgress(reward.code) }
            val granted = updated.granted != false
            val cards: List<RevealCard> = if (!granted) {
                emptyList()
            } else {
                buildList {
                    chestTierOfName(updated.chest)?.let { add(RevealCard(RewardKind.CHEST, tier = it)) }
                    if (updated.rubies > 0) add(RevealCard(RewardKind.RUBIES, amount = updated.rubies))
                }
            }
            if (!granted) notice(tr("Эта награда уже получена"), false)
            mutable.update { s ->
                s.copy(
                    progress = s.progress.copy(
                        data = s.progress.data?.let { p -> p.copy(items = p.items.map { if (it.code == updated.code) updated else it }) },
                    ),
                    reveal = reveal(KICKER_PLAYTIME, cards),
                )
            }
            loadChests()
            loadDaily()
            if (updated.rubies > 0) loadBalance()
        }
    }

    /** A fresh unpaid link of the same tier is reused for a while: a new subscription per tap left a trail of "awaiting payment". */
    fun pickPlusTerm(months: Int) = mutable.update { it.copy(plusMonths = months) }

    fun subscribePlus(tier: PlusTier = PlusTier.PLUS, stripe: Boolean = false) {
        val months = if (stripe) 1 else mutable.value.plus.data?.chosenTerm(tier.name, mutable.value.plusMonths)?.months ?: 1
        val way = (if (stripe) "stripe" else "gateway") + ":" + months
        val cached = payLink
        if (cached != null && payTier == tier && payWay == way && SystemClock.elapsedRealtime() - payLinkAt < PAY_LINK_TTL_MS) {
            awaitingPayment = true
            mutable.update { it.copy(link = ShopLink(serials.incrementAndGet(), cached.url)) }
            return
        }
        perform("plus", tr("Подписка не оформилась — повтори")) {
            val url = io { client.subscribePlus(tier.name, stripe, months) }
            val link = ShopLink(serials.incrementAndGet(), url)
            payLink = link
            payTier = tier
            payWay = way
            payLinkAt = SystemClock.elapsedRealtime()
            awaitingPayment = true
            mutable.update { it.copy(link = link) }
        }
    }

    /** A payment link is waiting in the browser: the button says "open the payment" instead of starting another. */
    fun paymentWaiting(tier: PlusTier): Boolean =
        payLink != null && payTier == tier && SystemClock.elapsedRealtime() - payLinkAt < PAY_LINK_TTL_MS

    fun buySet(set: ShopSet, way: SetColorway) {
        if (!payablePrice(way.price)) {
            notice(tr("Цена набора ещё не пришла — обновляю магазин"), true)
            loadSets()
            return
        }
        perform("set:${set.id}", tr("Набор не купился — повтори")) {
            try {
                val bought = io { client.buySet(set.id, way.name, way.price) }
                val granted = bought.granted.ifEmpty { way.items.filterNot { it.owned }.map { it.item } }
                mutable.update { s -> s.copy(balance = bought.balance, reveal = reveal(KICKER_BOUGHT, granted.map { itemCard(it) })) }
                onInventoryChanged()
            } finally {
                loadSets()
                loadStore()
            }
        }
    }

    fun openCase(case: ShopCase, mode: CaseMode) {
        var run: CaseRun? = null
        mutable.update { s ->
            if (s.caseRun != null) {
                run = null
                s
            } else {
                val next = CaseRun(serials.incrementAndGet(), case, mode, freshRequestId())
                run = next
                s.copy(caseRun = next)
            }
        }
        sendCase(run ?: return)
    }

    fun retryCase() {
        var run: CaseRun? = null
        mutable.update { s ->
            val current = s.caseRun
            if (current == null || current.result != null) {
                run = null
                s
            } else {
                val next = current.copy(attempt = current.attempt + 1, error = null)
                run = next
                s.copy(caseRun = next)
            }
        }
        sendCase(run ?: return)
    }

    /** "Ещё раз": the same case the same way, except a free first case is followed by a paid one. */
    fun againCase() {
        var run: CaseRun? = null
        mutable.update { s ->
            val current = s.caseRun
            if (current?.result == null) {
                run = null
                s
            } else {
                val mode = if (current.mode == CaseMode.FREE) CaseMode.ONE else current.mode
                val case = s.cases.data?.cases?.firstOrNull { it.id == current.case.id } ?: current.case
                val next = CaseRun(serials.incrementAndGet(), case, mode, freshRequestId())
                run = next
                s.copy(caseRun = next)
            }
        }
        sendCase(run ?: return)
        loadCases()
    }

    fun closeCase() {
        var closed: CaseRun? = null
        mutable.update { s ->
            closed = s.caseRun
            s.copy(caseRun = null)
        }
        val run = closed ?: return
        if (run.result != null) settleCase(run.case.paidInShards, run.fresh.isNotEmpty())
    }

    private fun sendCase(run: CaseRun) {
        scope.launch {
            try {
                val opened = io { client.openCase(run.case.id, run.key, run.mode) }
                var attached = false
                mutable.update { s ->
                    val current = s.caseRun
                    attached = current != null && current.serial == run.serial
                    val counted = s.copy(balance = opened.balance, shards = opened.shards ?: s.shards)
                    if (attached && current != null && current.result == null) counted.copy(caseRun = current.copy(result = opened, error = null)) else counted
                }
                if (!attached) {
                    notice(tr("Ящик открыт — награда уже у тебя"), false)
                    settleCase(run.case.paidInShards, true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "ящик ${run.case.id} не открылся: ${error.message}")
                if (error.isSessionLost()) onSessionLost()
                val text = textOf(error, tr("Ящик не открылся — повтори"))
                var attached = false
                mutable.update { s ->
                    val current = s.caseRun
                    attached = current != null && current.serial == run.serial
                    if (attached && current != null && current.result == null && current.attempt == run.attempt) {
                        s.copy(caseRun = current.copy(error = text))
                    } else {
                        s
                    }
                }
                if (!attached && mutable.value.signedIn) {
                    notice(text, true)
                    loadCases()
                }
            }
        }
    }

    private fun settleCase(shards: Boolean, inventory: Boolean) {
        loadCases()
        loadSets()
        loadBalance()
        if (shards) loadWorkshop()
        if (inventory) onInventoryChanged()
    }

    /** A play chest is claimed first, then opened like any other: the service hands back its id. */
    fun claimPlayChest() {
        perform("play", tr("Сундук не забрался, попробуй позже")) {
            try {
                val claim = io { client.claimPlayChest() }
                mutable.update { s -> s.copy(play = ShopLoad(claim.view), playAt = SystemClock.elapsedRealtime()) }
                if (claim.chestId.isNotBlank()) {
                    val chest = PendingChest(id = claim.chestId, tier = "COMMON", source = "play", title = claim.chest, createdAt = Instant.now().toString())
                    openChests(listOf(chest))
                }
            } catch (failed: Throwable) {
                if (failed !is CancellationException) loadPlay()
                throw failed
            }
        }
    }

    /**
     * The tile's main button, by step: link the account, open the channel or
     * server, or check. Opening is remembered (half an hour), the service
     * cannot see a followed link.
     */
    fun goTask(kind: TaskKind) {
        val state = mutable.value
        val step = state.taskStep(kind)
        if (step == TaskStep.HIDDEN || state.busy.any { it == kind.wire || it == KEY_TASK_LINK }) return
        mutable.update { it.copy(taskFail = it.taskFail - kind) }
        when (step) {
            TaskStep.CHECK -> claimTask(kind)
            TaskStep.LINK, TaskStep.LINK_WAIT -> if (kind == TaskKind.TELEGRAM) {
                val bot = telegramLink(state.telegram?.botUrl) ?: return failTask(kind, TaskFailure.NET, step)
                openChecked(bot)
                markOpened(kind, link = true)
            } else {
                linkDiscord(step)
            }
            TaskStep.JOIN -> {
                val url = joinUrl(kind) ?: return failTask(kind, TaskFailure.NET, step)
                openChecked(url)
                markOpened(kind, join = true)
            }
            TaskStep.HIDDEN -> Unit
        }
    }

    /** «Подписаться» / «Вступить» next to «Проверить»: the channel again, the step stays. */
    fun openTask(kind: TaskKind) {
        joinUrl(kind)?.let(::openChecked)
    }

    /** «Другой аккаунт»: the subscription is not seen on the linked Telegram, so the link starts over. */
    fun relinkTelegram() {
        if (!take(TaskKind.TELEGRAM.wire)) return
        launchTaken(TaskKind.TELEGRAM.wire, tr("Не получилось отвязать Telegram, попробуй ещё раз"), rollback = {}) {
            io { client.unlinkTelegram() }
            mutable.update { s ->
                s.copy(
                    telegram = s.telegram?.copy(linked = false, linkedAs = null),
                    taskFail = s.taskFail - TaskKind.TELEGRAM,
                )
            }
            markOpened(TaskKind.TELEGRAM, reset = true)
            loadSocial()
        }
    }

    private fun claimTask(kind: TaskKind) {
        if (!take(kind.wire)) return
        scope.launch {
            try {
                val (granted, amount, balance) = when (kind) {
                    TaskKind.TELEGRAM -> io { client.claimTelegram() }.let { answer ->
                        mutable.update { it.copy(telegram = answer) }
                        Triple(answer.granted, answer.amount, answer.balance)
                    }
                    TaskKind.DISCORD -> io { client.claimDiscord() }.let { answer ->
                        mutable.update { it.copy(discord = answer) }
                        Triple(answer.granted, answer.amount, answer.balance)
                    }
                }
                // The tile says «Начислено» itself; the balance in the head moves, no second banner.
                mutable.update { s -> s.copy(balance = balance ?: s.balance, taskDone = s.taskDone + (kind to TaskDone(if (granted) amount else 0))) }
                if (granted) delay(TASK_DONE_MS)
                mutable.update { s -> s.copy(taskDone = s.taskDone + (kind to TaskDone(if (granted) amount else 0, gone = true))) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "задание ${kind.wire} не проверилось: ${error.message}")
                val why = SocialTasks.claimFailure(error)
                if (why == TaskFailure.AUTH && error.isSessionLost()) onSessionLost()
                failTask(kind, why, TaskStep.CHECK)
                // The service may have said «link first»: a fresh view moves the tile back to linking.
                loadSocial()
            } finally {
                mutable.update { it.copy(busy = it.busy - kind.wire) }
            }
        }
    }

    /** The Discord account link is the site's OAuth page; the reward is checked when the player comes back. */
    private fun linkDiscord(step: TaskStep) {
        if (!take(KEY_TASK_LINK)) return
        scope.launch {
            try {
                val url = io { client.discordLinkUrl() }
                openChecked(url)
                markOpened(TaskKind.DISCORD, link = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (error.isSessionLost()) onSessionLost()
                failTask(TaskKind.DISCORD, TaskFailure.LINK, step)
            } finally {
                mutable.update { it.copy(busy = it.busy - KEY_TASK_LINK) }
            }
        }
    }

    private fun joinUrl(kind: TaskKind): String? = when (kind) {
        TaskKind.TELEGRAM -> telegramLink(mutable.value.telegram?.channelUrl)
        TaskKind.DISCORD -> discordInvite(mutable.value.discord?.inviteUrl)
    }

    private fun failTask(kind: TaskKind, why: TaskFailure, at: TaskStep) {
        mutable.update { it.copy(taskFail = it.taskFail + (kind to TaskFail(why, at))) }
    }

    private fun markOpened(kind: TaskKind, link: Boolean = false, join: Boolean = false, reset: Boolean = false) {
        var saved: Map<TaskKind, TaskOpened> = emptyMap()
        mutable.update { s ->
            val was = s.taskOpened[kind] ?: TaskOpened()
            val next = if (reset) TaskOpened() else TaskOpened(link = was.link || link, join = was.join || join)
            saved = s.taskOpened + (kind to next)
            s.copy(taskOpened = saved)
        }
        val text = SocialTasks.serializeOpened(saved, System.currentTimeMillis())
        scope.launch { io { runCatching { container.vault.write(KEY_TASKS_OPENED, text) } } }
    }

    private fun restoreOpened() {
        scope.launch {
            val raw = io { runCatching { container.vault.read(KEY_TASKS_OPENED) }.getOrNull() }
            val opened = SocialTasks.parseOpened(raw, System.currentTimeMillis())
            mutable.update { s -> if (s.taskOpened.isEmpty()) s.copy(taskOpened = opened) else s }
        }
    }

    /** One request per case a session; a failure is not remembered, so «Повторить» asks again. */
    suspend fun caseContents(id: String): CaseContents {
        contents[id]?.let { return it }
        val loaded = io { client.caseContents(id) }
        contents[id] = loaded
        return loaded
    }

    /** Opens a link the caller has already checked against its own hosts. */
    fun openChecked(url: String) {
        mutable.update { it.copy(link = ShopLink(serials.incrementAndGet(), url)) }
    }

    fun managePlus() {
        awaitingPayment = true
        mutable.update { it.copy(link = ShopLink(serials.incrementAndGet(), PLUS_MANAGE_URL)) }
    }

    fun openWalletTopUp() {
        awaitingPayment = true
        mutable.update { it.copy(walletShort = false, link = ShopLink(serials.incrementAndGet(), container.wallet.topUpUrl())) }
    }

    fun dismissWalletShort() = mutable.update { it.copy(walletShort = false) }

    fun consumeLink(serial: Long) = mutable.update { if (it.link?.serial == serial) it.copy(link = null) else it }

    fun dismissReveal(serial: Long) = mutable.update { if (it.reveal?.serial == serial) it.copy(reveal = null) else it }

    private fun signOut() {
        tickets.clear()
        contents.clear()
        welcomeTried = false
        offered.clear()
        promoCode = null
        payLink = null
        payTier = PlusTier.PLUS
        awaitingPayment = false
        primedAt = 0L
        if (mutable.value != ShopState()) mutable.value = ShopState()
    }

    private fun loadBalance() = quiet("balance", { client.balance() }) { s, v -> s.copy(balance = v.balance) }

    /** The money view is what purchases are checked with; the cabinet wallet stays as the fallback for an older service. */
    private fun loadWallet() = quiet("wallet", {
        try {
            client.money().balance.kopecks
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (older: RubiesError) {
            container.wallet.balance().availableKopecks
        }
    }) { s, v -> s.copy(walletKopecks = v) }

    private fun loadSets() = load("sets", { client.sets() }, { it.sets }, { s, v -> s.copy(sets = v) })

    private fun loadCases() = load("cases", { client.cases() }, { it.cases }, { s, v -> s.copy(cases = v) })

    private fun loadPlay() = load(
        "play",
        { client.playChests() },
        { it.play },
        { s, v -> s.copy(play = v) },
        also = { s, _ -> s.copy(playAt = SystemClock.elapsedRealtime()) },
    )

    private fun loadSocial() {
        // A failed background refresh keeps the task on screen: hiding it mid-step lost the player's place (desktop 1c655626).
        quiet("telegram", { client.telegram() }) { s, v -> s.copy(telegram = v) }
        quiet("discord", { client.discord() }) { s, v -> s.copy(discord = v) }
    }

    private fun loadRules() {
        mutable.update { it.copy(rulesFailed = false) }
        quiet("rules", { client.rules() }, onError = { it.copy(rulesFailed = true) }) { s, v -> s.copy(rules = v) }
    }

    private fun loadDaily() = load("daily", { client.daily() }, { it.daily }, { s, v -> s.copy(daily = v) })

    private fun loadChests() = load("chests", { client.chests() }, { it.chests }, { s, v -> s.copy(chests = v) }, after = { replayUnseen(mutable.value.pendingChests) })

    private fun loadStore() = load(
        "store",
        { client.shop() },
        { it.store },
        { s, v -> s.copy(store = v) },
        also = { s, day ->
            announceWishes(day)
            s.copy(balance = day.balance, shards = day.shards)
        },
    )

    /** Announced in this run: the store reloads many times a day, the notice comes once per item. */
    private val wishToasted = ConcurrentHashMap.newKeySet<String>()

    /** «Из «Хочу» на витрине»: once per item and shop day (desktop giftState.setDay). */
    private fun announceWishes(day: ShopDay) {
        scope.launch {
            val seen = io { runCatching { container.vault.read(KEY_WISH_SEEN) }.getOrNull() }
            val loud = Wishes.fresh(day, seen).filter { wishToasted.add(it.code) }
            if (loud.isEmpty()) return@launch
            notice(tr("Из «Хочу» на витрине: {list}", loud.joinToString(", ") { it.name }), false)
            io { runCatching { container.vault.write(KEY_WISH_SEEN, Wishes.seenRecord(day, seen, loud.map { it.code })) } }
        }
    }

    private fun loadWorkshop() = load(
        "workshop",
        { client.workshop() },
        { it.workshop },
        { s, v -> s.copy(workshop = v) },
        also = { s, shop -> s.copy(shards = shop.shards) },
    )

    private fun loadWeekly() = load("weekly", { client.weekly() }, { it.weekly }, { s, v -> s.copy(weekly = v) })

    private fun loadQuests() = load("quests", { client.quests() }, { it.quests }, { s, v -> s.copy(quests = v) })

    private fun loadCreator() = load("creator", { creators.load() }, { it.creator }, { s, v -> s.copy(creator = v) })

    /** The big moment of a fresh PLUS; when another reveal holds the screen the line says it instead. */
    private fun celebratePlus() {
        val shown = reveal(KICKER_PLUS, listOf(RevealCard(RewardKind.PLUS)))
        var placed = false
        mutable.update { s ->
            placed = s.reveal == null
            if (placed) s.copy(reveal = shown) else s
        }
        if (!placed) notice(tr("PLUS подключён — забирай награды золотой строки"), false)
    }

    private fun loadProgress() = load("progress", { client.progress() }, { it.progress }, { s, v -> s.copy(progress = v) })

    private fun loadPlus() {
        val before = mutable.value.plus.data?.active
        load(
            "plus",
            { client.plus() },
            { it.plus },
            { s, v -> s.copy(plus = v) },
            after = { status ->
                if (before == false && status.active) {
                    celebratePlus()
                    loadDaily()
                }
            },
        )
    }

    private fun <T> load(
        key: String,
        read: suspend () -> T,
        get: (ShopState) -> ShopLoad<T>,
        put: (ShopState, ShopLoad<T>) -> ShopState,
        also: (ShopState, T) -> ShopState = { s, _ -> s },
        after: (T) -> Unit = {},
    ): Job {
        val ticket = retire(key)
        mutable.update { put(it, get(it).copy(loading = true)) }
        return scope.launch {
            try {
                val value = io { read() }
                var fresh = false
                mutable.update { s ->
                    fresh = tickets[key] == ticket
                    if (fresh) also(put(s, ShopLoad(data = value)), value) else s
                }
                if (fresh) after(value)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "магазин: $key не загрузился: ${error.message}")
                if (error.isSessionLost()) onSessionLost()
                val text = textOf(error, LOAD_FALLBACK)
                mutable.update { s -> if (tickets[key] == ticket) put(s, get(s).copy(loading = false, error = text)) else s }
            }
        }
    }

    /** Figures the page can live without for a moment: a failure is logged, the screen keeps its last value. */
    private fun <T> quiet(
        key: String,
        read: suspend () -> T,
        onError: (ShopState) -> ShopState = { it },
        apply: (ShopState, T) -> ShopState,
    ): Job {
        val ticket = retire(key)
        return scope.launch {
            try {
                val value = io { read() }
                mutable.update { s -> if (tickets[key] == ticket) apply(s, value) else s }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "магазин: $key не загрузился: ${error.message}")
                if (error.isSessionLost()) onSessionLost()
                mutable.update { s -> if (tickets[key] == ticket) onError(s) else s }
            }
        }
    }

    private fun retire(key: String): Long {
        val ticket = ticketSeq.incrementAndGet()
        tickets[key] = ticket
        return ticket
    }

    private fun take(key: String): Boolean {
        var taken = false
        mutable.update { s ->
            taken = key !in s.busy
            if (taken) s.copy(busy = s.busy + key) else s
        }
        return taken
    }

    private fun perform(key: String, fallback: String, refused: ((Throwable) -> Boolean)? = null, block: suspend () -> Unit) {
        if (!take(key)) return
        launchTaken(key, fallback, rollback = {}, refused = refused, block = block)
    }

    /** [refused] answers an error itself when it returns true: the error is then not shown as a notice. */
    private fun launchTaken(
        key: String,
        fallback: String,
        rollback: () -> Unit,
        refused: ((Throwable) -> Boolean)? = null,
        block: suspend () -> Unit,
    ) {
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "магазин: $key не удалось: ${error.message}")
                rollback()
                when {
                    refused?.invoke(error) == true -> Unit
                    error is WalletShort -> mutable.update { it.copy(walletShort = true) }
                    else -> {
                        if (error.isSessionLost()) onSessionLost()
                        notice(textOf(error, fallback), true)
                    }
                }
            } finally {
                mutable.update { it.copy(busy = it.busy - key) }
            }
        }
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    private fun reveal(kicker: String, cards: List<RevealCard>, chests: List<PendingChest> = emptyList()): RewardReveal? =
        if (cards.isEmpty()) null else RewardReveal(serials.incrementAndGet(), kicker, cards, chests)

    private companion object {
        const val TAG = "millida-shop"
        const val STALE_MS = 60_000L
        const val PAY_LINK_TTL_MS = 15 * 60_000L
        const val GRANT_CHECKS = 3
        const val GRANT_STEP_MS = 1_000L
        const val PLUS_MANAGE_URL = "https://millida.net/profile#plus"
        val LOAD_FALLBACK: String get() = tr("Не загрузилось — нажми «Повторить»")
        val KICKER_DAILY: String get() = tr("Бонус за вход")
        val KICKER_BOUGHT: String get() = tr("Куплено")
        val KICKER_GIFT: String get() = tr("Подарок дня")
        val KICKER_CREDITED: String get() = tr("Начислено")
        val KICKER_WORKSHOP: String get() = tr("Мастерская")
        val KICKER_WEEKLY: String get() = tr("Посылка недели")
        val KICKER_PLAYTIME: String get() = tr("Награда за игру")
        val KICKER_CHEST: String get() = tr("Сундук")
        val KICKER_FRAGMENTS: String get() = tr("Фрагменты докуплены")
        val KICKER_WEEKLY_PATH: String get() = tr("Недельный путь")
        val KICKER_WELCOME: String get() = tr("Подарок")
        val KICKER_PLUS: String get() = tr("Подписка")
        val KICKER_CREATOR: String get() = tr("Код автора")
        const val KEY_CREATOR = "creator"
        const val KEY_PROMO = PROMO_BUSY
        const val KEY_TASK_LINK = "discord-link"
        const val KEY_TASKS_OPENED = "shop-tasks-opened"
        const val KEY_FIRE_OUT = "nyfire-out"
        const val KEY_WISH_SEEN = "wish-seen"
        const val KEY_CALENDAR_AUTO = "nycal-auto"
        const val TASK_DONE_MS = 1_700L
        val CREATOR_FALLBACK: String get() = tr("Не получилось, попробуй позже")
        const val WELCOME_KEY = "shop-welcome-claimed"
    }
}

internal const val PROMO_BUSY = "pack-promo"

data class TaskFail(val why: TaskFailure, val at: TaskStep)

/** A task that paid: «Начислено» with the sum, then the tile folds ([gone]). */
data class TaskDone(val amount: Long, val gone: Boolean = false)

object RewardKind {
    const val RUBIES = "RUBIES"
    const val SHARDS = "SHARDS"
    const val CHEST = "CHEST"
    const val FRAGMENTS = "FRAGMENTS"
    const val ITEM = "ITEM"
    const val STARS = "STARS"
    const val PLUS = "PLUS"
    const val CREATOR = "CREATOR"
}

/** An item without a picture takes the catalogue's one (and its slot and colours); unknown codes stay as they are. */
internal fun itemWithCatalogArt(item: RubyItem, catalog: net.millida.launcher.core.cosmetics.CosmeticCatalog): RubyItem {
    val known = catalog.byId(item.code) ?: return item
    return item.copy(
        name = item.name.ifBlank { known.name },
        slot = item.slot.ifBlank { known.slot },
        rarity = item.rarity.ifBlank { known.rarity },
        preview = known.preview.ifEmpty { null },
        color = item.color.ifBlank { known.tint },
        tintFrom = item.tintFrom.ifBlank { known.tintFrom },
    )
}

/** The newcomer card: fragments with their bar, or the whole item when the service gave it outright. */
internal fun welcomeCard(gift: WelcomeGift): RevealCard? {
    if (!gift.fresh) return null
    val item = gift.item ?: return null
    val fragments = gift.fragments
    return if (fragments != null && fragments.need > 0) {
        RevealCard(
            kind = RewardKind.FRAGMENTS,
            amount = fragments.have.toLong(),
            rarity = item.rarity,
            item = item,
            have = fragments.have,
            need = fragments.need,
            gain = fragments.have,
            topUp = fragments.topUp,
        )
    } else {
        itemCard(item)
    }
}

private fun isFresh(drop: ChestDrop): Boolean =
    (drop.kind == RewardKind.ITEM && !drop.duplicate && drop.item != null) || (drop.kind == RewardKind.FRAGMENTS && drop.completed)

/** A variant in a drop carries its colours next to the item: the card needs them on the item to repaint the preview. */
private fun dropCard(drop: ChestDrop): RevealCard {
    val variant = drop.variant
    val item = drop.item?.let { base ->
        val coded = base.copy(code = chestItemCode(base.code, variant?.name))
        if (variant?.from.isNullOrBlank() || variant?.color.isNullOrBlank()) {
            coded
        } else {
            coded.copy(color = variant?.color.orEmpty(), tintFrom = variant?.from.orEmpty())
        }
    }
    return RevealCard(
        kind = drop.kind,
        amount = drop.amount,
        rarity = drop.rarity.ifEmpty { item?.rarity.orEmpty() },
        item = item,
        have = drop.have,
        need = drop.need,
        gain = if (drop.kind == RewardKind.FRAGMENTS) drop.amount.toInt() else 0,
        completed = drop.completed,
        duplicate = drop.duplicate,
        shards = drop.shards,
        topUp = if (drop.kind == RewardKind.FRAGMENTS && item != null && !drop.completed) drop.topUp else 0,
    )
}

private fun rewardCard(reward: RubyReward): RevealCard {
    val plus = reward.source == "plus"
    if (reward.kind == RewardKind.ITEM && reward.item == null && reward.shards > 0) {
        return RevealCard(RewardKind.SHARDS, amount = reward.shards, plus = plus)
    }
    return RevealCard(
        kind = reward.kind,
        amount = reward.amount,
        tier = reward.tier,
        rarity = reward.rarity.ifEmpty { reward.item?.rarity.orEmpty() },
        item = reward.item,
        plus = plus,
        gain = if (reward.kind == RewardKind.FRAGMENTS) reward.amount.toInt() else 0,
    )
}

private fun itemCard(item: RubyItem): RevealCard = RevealCard(RewardKind.ITEM, rarity = item.rarity, item = item)

/** A case reward on the shared reveal card: a duplicate says what it turned into, fragments show their bar. */
internal fun caseCard(reward: CaseReward): RevealCard {
    val item = reward.item
    return when (reward.kind) {
        CaseOpened.KIND_RUBIES -> RevealCard(RewardKind.RUBIES, amount = reward.amount)
        CaseOpened.KIND_SHARDS -> RevealCard(RewardKind.SHARDS, amount = reward.amount)
        CaseOpened.KIND_FRAGMENTS -> if (item == null) {
            RevealCard(RewardKind.SHARDS, amount = reward.amount)
        } else {
            val have = reward.frag?.have ?: 0
            val need = reward.frag?.need ?: 0
            RevealCard(
                kind = RewardKind.FRAGMENTS,
                amount = reward.amount,
                rarity = item.rarity,
                item = item,
                have = have,
                need = need,
                gain = reward.amount.toInt(),
                completed = need in 1..have,
            )
        }
        else -> if (item == null) {
            RevealCard(RewardKind.SHARDS, amount = reward.amount)
        } else {
            RevealCard(RewardKind.ITEM, rarity = item.rarity, item = item, duplicate = reward.dup, shards = if (reward.dup) reward.amount else 0L)
        }
    }
}

/** The workshop trades shards for fragments, never the whole item: the card shows the bar and the top-up price. */
internal fun craftCard(made: CraftResult, offer: WorkshopOffer): RevealCard {
    val item = made.item.takeIf { it.code.isNotBlank() } ?: offer.item
    val fragments = made.fragments
    if (fragments == null || fragments.need <= 0) return itemCard(item)
    val completed = fragments.have >= fragments.need
    return RevealCard(
        kind = RewardKind.FRAGMENTS,
        amount = fragments.amount.toLong(),
        rarity = item.rarity,
        item = item,
        have = fragments.have,
        need = fragments.need,
        gain = fragments.amount,
        completed = completed,
        topUp = if (completed) 0 else fragments.topUp,
    )
}

/** The playtime service names the chest in words; the art needs its tier. */
internal fun chestTierOfName(name: String?): String? {
    val word = name?.trim()?.lowercase().orEmpty()
    return when {
        word.isEmpty() -> null
        word.startsWith("легенд") -> "LEGEND"
        word.startsWith("эпич") -> "EPIC"
        word.startsWith("редк") -> "RARE"
        else -> "COMMON"
    }
}

private fun ShopState.withoutChest(id: String): ShopState = copy(
    daily = daily.copy(data = daily.data?.let { it.copy(chests = it.chests.filterNot { chest -> chest.id == id }) }),
    chests = chests.copy(data = chests.data?.let { it.copy(pending = it.pending.filterNot { chest -> chest.id == id }) }),
)

private fun ShopCard.ownedIf(code: String): ShopCard = if (item.code == code) copy(owned = true) else this

private fun ShopDay.markOwned(code: String): ShopDay = copy(
    day = day.copy(
        featured = day.featured?.ownedIf(code),
        deal = day.deal?.ownedIf(code),
        items = day.items.map { it.ownedIf(code) },
        forYou = day.forYou.map { it.ownedIf(code) },
    ),
    nightMarket = nightMarket?.let { night -> night.copy(cards = night.cards.map { it.ownedIf(code) }) },
)

private fun ShopDay.withWish(code: String, on: Boolean): ShopDay =
    copy(wishlist = if (on) wishlist.filterNot { it == code } + code else wishlist.filterNot { it == code })


private fun Throwable.isSessionLost(): Boolean =
    generateSequence(this) { current -> current.cause?.takeIf { it !== current } }
        .take(8)
        .any { it is Unauthorized || it is SignInRequired }

/** Why a gift did not go: the text the player reads, and whether the wallet is the reason (then the top-up is offered). */
data class GiftRefusal(val text: String, val wallet: Boolean)

private fun textOf(error: Throwable, fallback: String): String = when {
    error.isSessionLost() -> tr("Вход Millida истёк — войди заново")
    error is RubiesError -> error.message?.takeIf { it.isNotBlank() } ?: fallback
    else -> FriendsErrors.text(error, fallback)
}
