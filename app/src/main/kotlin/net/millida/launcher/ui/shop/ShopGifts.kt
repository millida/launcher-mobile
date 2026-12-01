package net.millida.launcher.ui.shop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.millida.launcher.Area
import net.millida.launcher.GiftRefusal
import net.millida.launcher.LauncherViewModel
import net.millida.launcher.Screen
import net.millida.launcher.ShopState
import net.millida.launcher.UiState
import net.millida.launcher.core.friends.Friend
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.rubies.FriendGiftOffer
import net.millida.launcher.core.rubies.GIFT_NOTE_MAX
import net.millida.launcher.core.rubies.GiftQuote
import net.millida.launcher.core.rubies.ReceivedGift
import net.millida.launcher.core.rubies.RubyItem
import net.millida.launcher.core.rubies.ShopCard
import net.millida.launcher.core.rubies.ShopSource
import net.millida.launcher.core.rubies.giftKindOf
import net.millida.launcher.ui.MAvatar
import net.millida.launcher.ui.MBottomSheet
import net.millida.launcher.ui.MButtonSize
import net.millida.launcher.ui.MChip
import net.millida.launcher.ui.MErrorCard
import net.millida.launcher.ui.MField
import net.millida.launcher.ui.MFaintNote
import net.millida.launcher.ui.MIcon
import net.millida.launcher.ui.MIcons
import net.millida.launcher.ui.MListRow
import net.millida.launcher.ui.MPrimaryButton
import net.millida.launcher.ui.MSecHead
import net.millida.launcher.ui.MSecondaryButton
import net.millida.launcher.ui.MSkeleton
import net.millida.launcher.ui.MTextButton
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.groupDigits
import net.millida.launcher.ui.millida

/**
 * What the player gives away: a shop item from its sale sheet (desktop «Подарить» on
 * the item), or PLUS and rubies from the friend offers (desktop GiftFor). Offers can
 * open with one preselected, as the PLUS page does (desktop giftPlus).
 */
internal sealed interface GiftWant {
    data class Item(val card: ShopCard, val source: ShopSource) : GiftWant
    data class Offers(val kind: String = "", val product: String = "") : GiftWant
}

/** The friend who gets the gift. */
internal data class GiftFriend(val userId: String, val nickname: String)

/**
 * One gift from start to end: the friend first (desktop GiftPicker), then the sheet
 * for what is given. [onShort] takes the missing rubies and opens the packs.
 */
@Composable
internal fun GiftFlow(
    want: GiftWant,
    state: UiState,
    model: LauncherViewModel,
    onDone: () -> Unit,
    onShort: (Long) -> Unit = {},
) {
    var friend by remember(want) { mutableStateOf<GiftFriend?>(null) }
    val chosen = friend
    if (chosen == null) {
        FriendPickSheet(
            sub = when (want) {
                is GiftWant.Item -> want.card.item.name
                is GiftWant.Offers -> tr("Подарок")
            },
            state = state,
            model = model,
            onPick = { friend = it },
            onDismiss = onDone,
        )
        return
    }
    when (want) {
        is GiftWant.Item -> ItemGiftSheet(want, chosen, model, onShort, onDone)
        is GiftWant.Offers -> OffersGiftSheet(want, chosen, model, onDone)
    }
}

@Composable
private fun FriendPickSheet(
    sub: String,
    state: UiState,
    model: LauncherViewModel,
    onPick: (GiftFriend) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = millida
    val friends: List<Friend> = state.friends
    val loading = Area.FRIENDS in state.loading
    var query by remember { mutableStateOf("") }
    // The friends list the app already keeps; it is asked for only when it is still empty.
    LaunchedEffect(Unit) { if (friends.isEmpty()) model.loadFriends() }
    val shown = friends.filter { it.nickname.contains(query.trim(), ignoreCase = true) }
    MBottomSheet(onDismiss = onDismiss, title = tr("Кому подарить")) {
        Text(sub, style = MillidaType.small, color = colors.fgSubtle, maxLines = 1)
        Spacer(Modifier.height(10.dp))
        when {
            friends.isEmpty() && loading -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MSkeleton(height = 56.dp)
                MSkeleton(height = 56.dp)
            }
            friends.isEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Добавь друзей"), style = MillidaType.rowTitle, color = colors.fg)
                MFaintNote(tr("Подарки можно дарить только друзьям"))
                MSecondaryButton(
                    tr("К друзьям"),
                    onClick = {
                        onDismiss()
                        model.open(Screen.FRIENDS)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    icon = MIcons.users,
                )
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = tr("Найти друга по нику"),
                    leadingIcon = MIcons.search,
                    clearable = true,
                )
                if (shown.isEmpty()) {
                    MFaintNote(tr("Друг с таким ником не найден"))
                } else {
                    shown.forEach { friend ->
                        MListRow(
                            title = friend.nickname,
                            leading = { MAvatar(friend.avatarUrl, size = 36.dp) },
                            onClick = { onPick(GiftFriend(friend.userId, friend.nickname)) },
                        )
                    }
                }
            }
        }
    }
}

/** A shop item to a friend: the price the service quotes, the note, and one key for this sheet. */
@Composable
private fun ItemGiftSheet(
    want: GiftWant.Item,
    friend: GiftFriend,
    model: LauncherViewModel,
    onShort: (Long) -> Unit,
    onDone: () -> Unit,
) {
    val shop by model.shop.state.collectAsStateWithLifecycle()
    val item = want.card.item
    var quote by remember { mutableStateOf<GiftQuote?>(null) }
    var checked by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    // One key per sheet: a double tap is one gift, and a resend of this sheet replays the same answer.
    LaunchedEffect(item.code) {
        quote = model.shop.giftQuote(item.code)
        checked = true
    }
    val price = quote?.price ?: 0L
    val balance = shop.balance
    MBottomSheet(onDismiss = onDone, title = tr("Подарить «{item}» другу {nick}", item.name, friend.nickname)) {
        Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
            ItemArt(item, side = 120.dp)
        }
        Spacer(Modifier.height(10.dp))
        GiftNoteField(note) { note = it }
        Spacer(Modifier.height(12.dp))
        if (checked && quote == null) MFaintNote(tr("Не удалось узнать цену подарка"))
        MPrimaryButton(
            text = if (quote != null) tr("Подарить за {price}", groupDigits(price)) else tr("Подарить"),
            onClick = {
                if (balance != null && price > balance) {
                    onShort(price - balance)
                } else {
                    model.shop.giftItem(want.card, want.source, friend.userId, friend.nickname, note, quote?.price)
                }
                onDone()
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = quote != null,
            icon = MIcons.ruby,
            size = MButtonSize.Large,
        )
        MSecondaryButton(tr("Отмена"), onClick = onDone, modifier = Modifier.fillMaxWidth(), size = MButtonSize.Large)
    }
}

/**
 * PLUS or rubies to a friend, from the Millida wallet (desktop GiftFor). The sheet stays open until the service
 * answers: a short wallet says how much is missing and turns the button into the top-up, a refusal shows its reason.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OffersGiftSheet(
    want: GiftWant.Offers,
    friend: GiftFriend,
    model: LauncherViewModel,
    onDone: () -> Unit,
) {
    val shop by model.shop.state.collectAsStateWithLifecycle()
    var offers by remember { mutableStateOf<List<FriendGiftOffer>?>(null) }
    var checked by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(if (want.kind.isEmpty()) null else offerKey(want.kind, want.product)) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var refusal by remember { mutableStateOf<GiftRefusal?>(null) }
    LaunchedEffect(Unit) {
        offers = model.shop.giftOffers()
        checked = true
    }
    val list = offers
    val choice = list?.firstOrNull { offerKey(it.kind, it.product) == picked }
    val wallet = shop.walletKopecks
    // The wallet is short for this offer: the top-up is offered here, not after a refusal.
    val missing = if (choice != null && choice.currency == "RUB" && wallet != null && choice.priceMinor > wallet) choice.priceMinor - wallet else null
    val topUp = missing != null || refusal?.wallet == true
    MBottomSheet(onDismiss = onDone, title = tr("Подарок для {nick}", friend.nickname)) {
        if (wallet != null) MFaintNote(tr("На балансе {sum}", rubles(wallet)))
        Spacer(Modifier.height(8.dp))
        when {
            !checked -> MSkeleton(height = 96.dp)
            list == null -> MFaintNote(tr("Не удалось загрузить подарки"))
            else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                list.forEach { offer ->
                    val key = offerKey(offer.kind, offer.product)
                    MChip(
                        text = offerTitle(offer) + " · " + offerPrice(offer),
                        selected = key == picked,
                        onClick = {
                            picked = key
                            refusal = null
                        },
                        icon = if (offer.kind == "PLUS") MIcons.crown else MIcons.ruby,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        GiftNoteField(note) { note = it }
        Spacer(Modifier.height(12.dp))
        val problem = refusal
        when {
            problem != null -> Text(problem.text, style = MillidaType.small, color = millida.danger, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            missing != null -> MFaintNote(tr("Не хватает {sum} на балансе Millida — пополни и повтори", rubles(missing)), textAlign = TextAlign.Center)
        }
        MPrimaryButton(
            text = when {
                choice == null -> tr("Выбери подарок")
                topUp -> tr("Пополнить")
                else -> tr("Подарить за {price}", offerPrice(choice))
            },
            onClick = {
                if (choice == null || busy) return@MPrimaryButton
                if (topUp) {
                    refusal = null
                    model.shop.openWalletTopUp()
                } else {
                    busy = true
                    refusal = null
                    model.shop.giftOffer(
                        choice,
                        friend.userId,
                        friend.nickname,
                        note,
                        onSent = onDone,
                        onRefused = { why ->
                            busy = false
                            refusal = why
                        },
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = choice != null,
            loading = busy,
            size = MButtonSize.Large,
        )
        Spacer(Modifier.height(6.dp))
        MFaintNote(tr("Списывается с баланса Millida, без привязки карты и автопродления"))
    }
}

@Composable
private fun GiftNoteField(text: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MField(
            value = text,
            onValueChange = { onChange(clipGiftNote(it)) },
            placeholder = tr("Записка другу — по желанию"),
            clearable = true,
        )
        MFaintNote("${GIFT_NOTE_MAX - text.codePointCount(0, text.length)}", textAlign = TextAlign.End)
    }
}

/**
 * The gifts block of the shop (desktop GiftsBlock): what waits to be opened first, what
 * was sent, and a way to give rubies or PLUS. Opening a gift shows the shared reveal.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GiftsBlock(
    shop: ShopState,
    model: LauncherViewModel,
    onOffers: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sent by remember { mutableStateOf(false) }
    val data = shop.gifts.data
    val error = shop.gifts.error
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MSecHead(tr("Подарки"), icon = MIcons.gift)
        when {
            data == null && error != null -> MErrorCard(error, { model.shop.loadGifts() })
            data == null -> MSkeleton(height = 72.dp)
            else -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MChip(
                        text = tr("Полученные"),
                        selected = !sent,
                        onClick = { sent = false },
                        count = data.unopened.takeIf { it > 0 },
                    )
                    MChip(text = tr("Отправленные"), selected = sent, onClick = { sent = true })
                }
                if (!sent) {
                    if (data.received.isEmpty()) {
                        MFaintNote(tr("Подарков пока нет"))
                    } else {
                        // Unopened first: they are the ones that wait for the player.
                        data.received.sortedBy { it.opened }.forEach { gift ->
                            ReceivedGiftRow(gift, busy = shop.isBusy("gift-open:${gift.id}"), onOpen = { model.shop.openGift(gift) })
                        }
                    }
                } else {
                    if (data.sent.isEmpty()) {
                        MFaintNote(tr("Ты ещё ничего не дарил"))
                    } else {
                        data.sent.forEach { gift ->
                            MListRow(
                                title = giftLabel(gift.kind, gift.item, gift.rubies, gift.tier),
                                subtitle = listOfNotNull(
                                    gift.to?.nickname?.let { "${tr("для")} $it" },
                                    gift.message?.let { "«$it»" },
                                ).joinToString(" · ").ifEmpty { null },
                                leading = { GiftThumb(gift.item, gift.kind, opened = true) },
                            )
                        }
                    }
                }
            }
        }
        MSecondaryButton(tr("Подарить рубины или PLUS"), onClick = onOffers, modifier = Modifier.fillMaxWidth(), icon = MIcons.gift)
    }
}

@Composable
private fun ReceivedGiftRow(gift: ReceivedGift, busy: Boolean, onOpen: () -> Unit) {
    val from = gift.from?.nickname?.takeIf { it.isNotBlank() } ?: tr("Друг")
    val note = gift.message?.let { "«$it»" }
    val sub = listOfNotNull("${tr("от")} $from", note.takeIf { gift.opened }).joinToString(" · ")
    if (gift.opened) {
        MListRow(
            title = giftLabel(gift.kind, gift.item, gift.rubies, gift.tier),
            subtitle = sub,
            leading = { GiftThumb(gift.item, gift.kind, opened = true) },
        )
    } else {
        MListRow(
            title = tr("Подарок ждёт"),
            subtitle = sub,
            leading = { GiftThumb(null, gift.kind, opened = false) },
            trailing = {
                MPrimaryButton(tr("Открыть"), onClick = onOpen, size = MButtonSize.Small, loading = busy)
            },
        )
    }
}

@Composable
private fun GiftThumb(item: RubyItem?, kind: String?, opened: Boolean) {
    val colors = millida
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        when {
            !opened -> MIcon(MIcons.gift, size = 28.dp, color = colors.accent)
            giftKindOf(kind) == "RUBIES" -> MIcon(MIcons.ruby, size = 28.dp, color = colors.accent)
            giftKindOf(kind) == "PLUS" -> MIcon(MIcons.crown, size = 28.dp, color = colors.accent)
            item != null -> ItemArt(item, side = 40.dp)
            else -> MIcon(MIcons.gift, size = 28.dp, color = colors.accent)
        }
    }
}

private fun giftLabel(kind: String?, item: RubyItem?, rubies: Long, tier: String?): String = when (giftKindOf(kind)) {
    "RUBIES" -> tr("Рубины: {n}", groupDigits(rubies))
    "PLUS" -> if (tier == "DIAMOND") tr("PLUS Diamond на месяц") else tr("PLUS на месяц")
    else -> item?.name?.takeIf { it.isNotBlank() } ?: tr("Подарок")
}

private fun offerKey(kind: String, product: String): String = "$kind:$product"

private fun offerTitle(offer: FriendGiftOffer): String = when (offer.kind) {
    "PLUS" -> if (offer.product == "DIAMOND") tr("PLUS Diamond на месяц") else tr("PLUS на месяц")
    else -> tr("Рубины: {n}", groupDigits(offer.rubies))
}

private fun offerPrice(offer: FriendGiftOffer): String =
    if (offer.currency == "RUB") {
        rubles(offer.priceMinor)
    } else {
        val minor = offer.priceMinor % 100
        "${offer.priceMinor / 100}.${minor.toString().padStart(2, '0')} ${offer.currency}"
    }

/** Keeps the note within the service's limit in code points; spaces at the end stay while typing. */
private fun clipGiftNote(text: String): String = buildString {
    text.codePoints().limit(GIFT_NOTE_MAX.toLong()).forEach { appendCodePoint(it) }
}
