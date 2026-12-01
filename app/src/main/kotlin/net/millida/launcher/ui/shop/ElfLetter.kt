package net.millida.launcher.ui.shop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import net.millida.launcher.Container
import net.millida.launcher.core.cosmetics.CosmeticItem
import net.millida.launcher.core.hub.HubTileCopy
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.rubies.ElfLetter
import net.millida.launcher.core.rubies.ElfLetterClient
import net.millida.launcher.core.rubies.ElfLetterClosed
import net.millida.launcher.core.rubies.ElfLetterSent
import net.millida.launcher.core.rubies.ElfLetters
import net.millida.launcher.core.rubies.ElfMood
import net.millida.launcher.core.rubies.ElfSent
import net.millida.launcher.core.rubies.RubyItem
import net.millida.launcher.ui.MBottomSheet
import net.millida.launcher.ui.MButtonRow
import net.millida.launcher.ui.MButtonSize
import net.millida.launcher.ui.MCard
import net.millida.launcher.ui.MDialog
import net.millida.launcher.ui.MField
import net.millida.launcher.ui.MHeroCard
import net.millida.launcher.ui.MHeroTone
import net.millida.launcher.ui.MIcon
import net.millida.launcher.ui.MIcons
import net.millida.launcher.ui.MPrimaryButton
import net.millida.launcher.ui.MRarityFrame
import net.millida.launcher.ui.MSkeletonRow
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.Rarity
import net.millida.launcher.ui.millida
import net.millida.launcher.ui.character.art

/** Сколько вещей показывать без поиска (как на ПК): зимние первыми. */
private const val WISHES_SHOWN = 24

data class ElfLetterState(
    /** null — письмо ещё не прочитано или входа нет: карточка и плитка не показываются. */
    val letter: ElfLetter? = null,
    val sheetOpen: Boolean = false,
    val sending: Boolean = false,
    /** Вещь-ответ эльфов после отправки: показывается в диалоге «Ответ эльфов». */
    val answer: RubyItem? = null,
)

/**
 * Письмо эльфам (ТЗ нового года, раздел 6): письмо, окно и ответ. Одно на аккаунт; служба решает,
 * открыто ли письмо, и отказывает 409, если уже отправлено или почта закрыта.
 */
class ElfLetterModel(
    private val container: Container,
    private val scope: CoroutineScope,
    private val notice: (String, Boolean) -> Unit,
) {
    private val client = ElfLetterClient(container.millidaAuth)
    private val mutable = MutableStateFlow(ElfLetterState())
    val state: StateFlow<ElfLetterState> = mutable.asStateFlow()

    /** Тихо перечитывает письмо для плитки и карточки; без входа писем нет. */
    fun refresh(): Job = scope.launch {
        if (!container.millidaAuth.signedIn()) {
            mutable.update { it.copy(letter = null) }
            return@launch
        }
        val letter = readLetter()
        mutable.update { it.copy(letter = letter) }
    }

    /** Открывает окно письма; не вышло — текст службы и окно закрывается. */
    fun openSheet(): Job = scope.launch {
        mutable.update { it.copy(sheetOpen = true) }
        try {
            val letter = withContext(Dispatchers.IO) { client.letter() }
            mutable.update { it.copy(letter = letter) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mutable.update { it.copy(sheetOpen = false) }
            notice(failure.message ?: tr("Письмо сейчас не открыть"), true)
        }
    }

    fun closeSheet() = mutable.update { it.copy(sheetOpen = false) }

    fun dismissAnswer() = mutable.update { it.copy(answer = null) }

    /** Отправка: письмо уходит, окно закрывается, ответ эльфов показывается отдельно. */
    fun send(mood: ElfMood, wishes: List<String>): Job = scope.launch {
        if (mutable.value.sending) return@launch
        mutable.update { it.copy(sending = true) }
        try {
            val result = withContext(Dispatchers.IO) { client.send(mood, wishes) }
            mutable.update { current ->
                current.copy(
                    sending = false,
                    sheetOpen = false,
                    answer = result.item,
                    letter = current.letter?.copy(sent = ElfSent(mood, wishes.take(ElfLetters.WISHES_MAX), result.item)),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mutable.update { it.copy(sending = false) }
            // 409: письмо ушло с другого ПК или почту закрыли — показываем то, что знает служба.
            if (failure is ElfLetterSent || failure is ElfLetterClosed) {
                val fresh = readLetter()
                if (fresh != null) mutable.update { it.copy(letter = fresh) }
            }
            notice(failure.message ?: tr("Письмо не ушло, попробуй ещё раз"), true)
        }
    }

    private suspend fun readLetter(): ElfLetter? = try {
        withContext(Dispatchers.IO) { client.letter() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        null
    }
}

/**
 * Окно письма и диалог ответа — монтируется один раз на экран (лобби и магазин).
 * [catalog] — вещи гардероба: из `cosmeticWardrobe.state.value.catalog.items`, им нужен загруженный каталог.
 */
@Composable
fun ElfLetterOverlay(model: ElfLetterModel, catalog: List<CosmeticItem>) {
    val state by model.state.collectAsState()
    if (state.sheetOpen) ElfLetterSheet(model = model, catalog = catalog, onDismiss = model::closeSheet)
    state.answer?.let { item -> ElfLetterAnswer(item = item, onDismiss = model::dismissAnswer) }
}

/** «Письмо эльфам»: настроение, до трёх вещей «под ёлку» и «Отправить эльфам». */
@Composable
fun ElfLetterSheet(model: ElfLetterModel, catalog: List<CosmeticItem>, onDismiss: () -> Unit) {
    val state by model.state.collectAsState()
    val letter = state.letter
    var mood by remember { mutableStateOf<ElfMood?>(null) }
    var wishes by remember { mutableStateOf(emptyList<String>()) }
    var query by remember { mutableStateOf("") }
    val shown = remember(catalog, query) { elfWishCandidates(catalog, query) }

    MBottomSheet(onDismiss = onDismiss, title = tr("Письмо эльфам")) {
        when {
            letter == null -> MSkeletonRow()
            letter.sent != null -> ElfSentView(letter.sent!!)
            !letter.open -> Text(
                tr("Эльфы больше не принимают письма. Ждём тебя в следующем году!"),
                style = MillidaType.small,
                color = millida.fgSubtle,
            )
            else -> {
                Text(tr("Каким ты был в этом году?"), style = MillidaType.rowTitle, color = millida.fg)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MoodOption(ElfMood.GOOD, selected = mood == ElfMood.GOOD) { mood = ElfMood.GOOD }
                    MoodOption(ElfMood.NAUGHTY, selected = mood == ElfMood.NAUGHTY) { mood = ElfMood.NAUGHTY }
                }
                Spacer(Modifier.height(14.dp))
                Text(tr("Что хочешь под ёлку?"), style = MillidaType.rowTitle, color = millida.fg)
                Text(
                    tr("До {n} вещей, они попадут в «Хочу»", ElfLetters.WISHES_MAX),
                    style = MillidaType.small,
                    color = millida.fgSubtle,
                )
                Spacer(Modifier.height(8.dp))
                MField(value = query, onValueChange = { query = it }, placeholder = tr("Найти вещь"), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                MButtonRow {
                    shown.forEach { item ->
                        val on = item.id in wishes
                        WishTile(
                            item = item,
                            on = on,
                            enabled = on || wishes.size < ElfLetters.WISHES_MAX,
                            onClick = { wishes = if (on) wishes - item.id else wishes + item.id },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                MPrimaryButton(
                    tr("Отправить эльфам"),
                    onClick = { mood?.let { model.send(it, wishes) } },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = mood != null && !state.sending,
                    icon = MIcons.send,
                    loading = state.sending,
                )
            }
        }
    }
}

/** Карточка в ленте магазина: только пока письмо открыто и ещё не отправлено. */
@Composable
fun ElfLetterCard(model: ElfLetterModel, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val letter = model.state.collectAsState().value.letter
    LaunchedEffect(Unit) { if (letter == null) model.refresh() }
    if (letter == null || !letter.open || letter.sent != null) return
    MCard(modifier = modifier.fillMaxWidth(), onClick = onOpen, contentPadding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MIcon(MIcons.gift, size = 36.dp, color = millida.accentText)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("Письмо эльфам"), style = MillidaType.rowTitle, color = millida.fg, maxLines = 1)
                Text(
                    tr("Расскажи, каким ты был, и попроси до трёх вещей. Эльфы ответят подарком"),
                    style = MillidaType.small,
                    color = millida.fgSubtle,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("До"), style = MillidaType.small, color = millida.fgSubtle)
            Spacer(Modifier.width(6.dp))
            SecClock(letter.endsAt) { model.refresh() }
            Spacer(Modifier.weight(1f))
            MPrimaryButton(tr("Написать"), onClick = onOpen, size = MButtonSize.Small)
        }
    }
}

/** Плитка «Письмо эльфам» в лобби: видна, пока письмо открыто и не отправлено (как на ПК, ElfTile.tsx). */
@Composable
fun ElfLetterTile(model: ElfLetterModel, modifier: Modifier = Modifier, height: Dp = 96.dp) {
    LaunchedEffect(Unit) { model.refresh() }
    val letter = model.state.collectAsState().value.letter
    if (letter == null || !letter.open || letter.sent != null) return
    val copy = HubTileCopy.elfLetter()
    MHeroCard(
        title = copy.title,
        modifier = modifier,
        subtitle = copy.subtitle,
        tone = MHeroTone.Shop,
        height = height,
        alert = copy.alert,
        onClick = { model.openSheet() },
        art = {
            Box(Modifier.align(Alignment.Center)) {
                MIcon(MIcons.gift, size = 44.dp, color = millida.accentText)
            }
        },
    )
}

/** Диалог «Ответ эльфов»: вещь, которую прислали в ответ на письмо. */
@Composable
fun ElfLetterAnswer(item: RubyItem, onDismiss: () -> Unit) {
    MDialog(
        title = tr("Ответ эльфов"),
        onDismiss = onDismiss,
        body = { ElfItemRow(item) },
        actions = { MPrimaryButton(tr("Закрыть"), onClick = onDismiss) },
    )
}

@Composable
private fun ElfSentView(sent: ElfSent) {
    Text(tr("Письмо уже у эльфов. Их ответ:"), style = MillidaType.rowTitle, color = millida.fg)
    Spacer(Modifier.height(10.dp))
    sent.item?.let { ElfItemRow(it) }
}

@Composable
private fun ElfItemRow(item: RubyItem) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ItemArt(item, side = 72.dp)
        Spacer(Modifier.width(12.dp))
        Text(item.name, style = MillidaType.rowTitle, color = millida.fg, maxLines = 2)
    }
}

@Composable
private fun MoodOption(mood: ElfMood, selected: Boolean, onPick: () -> Unit) {
    val good = mood == ElfMood.GOOD
    MCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onPick,
        background = if (selected) millida.surface2 else millida.surface,
        contentPadding = 12.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MIcon(if (good) MIcons.gift else MIcons.flame, size = 28.dp, color = millida.accentText)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (good) tr("Хорошим") else tr("Плохишом"), style = MillidaType.rowTitle, color = millida.fg)
                Text(
                    if (good) tr("Ответ — свитер с оленями") else tr("Ответ — уголёк на лицо"),
                    style = MillidaType.small,
                    color = millida.fgSubtle,
                )
            }
            if (selected) MIcon(MIcons.check, size = 18.dp, color = millida.accentText)
        }
    }
}

@Composable
private fun WishTile(item: CosmeticItem, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val rarity = Rarity.values().firstOrNull { it.name.equals(item.rarity, ignoreCase = true) }
    val live = enabled || on
    Box(Modifier.alpha(if (live) 1f else 0.4f)) {
        MRarityFrame(
            rarity = rarity,
            selected = on,
            onClick = if (live) onClick else null,
            contentPadding = 6.dp,
        ) {
            ItemArt(item.art(), side = 56.dp)
            if (on) {
                Box(Modifier.align(Alignment.TopEnd).padding(2.dp)) {
                    MIcon(MIcons.check, size = 14.dp, color = millida.accentText)
                }
            }
        }
    }
}

/** Вещи для «Хочу»: магазинный канал, не для персонала, с картинкой; зимние — первыми. */
internal fun elfWishCandidates(catalog: List<CosmeticItem>, query: String): List<CosmeticItem> {
    val pool = catalog.filter { it.channel == "SHOP" && !it.staffOnly && it.preview.isNotBlank() }
    val q = query.trim().lowercase()
    if (q.isNotEmpty()) return pool.filter { it.name.lowercase().contains(q) }.take(WISHES_SHOWN)
    return (pool.filter { "winter" in it.tags } + pool.filter { "winter" !in it.tags }).take(WISHES_SHOWN)
}
